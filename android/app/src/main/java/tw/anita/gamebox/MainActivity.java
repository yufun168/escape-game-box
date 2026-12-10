package tw.anita.gamebox;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;


import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * A full-screen WebView that shows the game menu and the games.
 *
 * Everything is served from https://appassets.androidplatform.net/site/... so every game
 * shares one origin and its localStorage saves stay on the phone across updates.
 * A file downloaded by {@link Updater} (in filesDir/site) wins over the copy bundled in the APK.
 */
public class MainActivity extends Activity {
    static final String HOST = "appassets.androidplatform.net";
    static final String MENU = "https://" + HOST + "/site/shell/index.html";

    /**
     * Games make their sound with WebAudio. A context that starts (or is left) "suspended" stays
     * silent in a WebView, so remember every AudioContext and resume it on each tap and when the
     * app comes back to the foreground.
     */
    static final String AUDIO_SHIM =
            "(function(){var O=window.AudioContext||window.webkitAudioContext;if(!O||O.__box)return;var L=[];"
          + "function R(){for(var i=0;i<L.length;i++){var c=L[i];if(c.state==='suspended'||c.state==='interrupted'){try{c.resume()}catch(e){}}}}"
          + "function W(o){var c=o===undefined?new O():new O(o);L.push(c);R();return c}"
          + "W.prototype=O.prototype;W.__box=true;window.AudioContext=W;window.webkitAudioContext=W;window.__boxResumeAudio=R;"
          + "['pointerdown','touchstart','touchend','click','keydown'].forEach(function(t){document.addEventListener(t,R,true)});"
          + "document.addEventListener('visibilitychange',function(){if(!document.hidden)R()});})();";

    private WebView web;
    private Updater updater;
    private volatile String lastState = "";
    private volatile int lastChanged = 0;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        resetOverlayIfAppChanged();

        setVolumeControlStream(AudioManager.STREAM_MUSIC);   // volume keys change game sound, not the ringer
        updater = new Updater(this);
        web = new WebView(this);
        web.setBackgroundColor(0xFF120F17);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);                 // ignore the phone's font-size setting so layouts stay as designed
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/site/", this::serveSite)
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                return loader.shouldInterceptRequest(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                if (req.isForMainFrame()) {            // links leaving the box open in the browser
                    try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { }
                    return true;
                }
                return false;
            }

            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) v.evaluateJavascript(AUDIO_SHIM, null);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (url != null && url.startsWith(MENU) && !lastState.isEmpty()) pushState();
            }
        });
        web.addJavascriptInterface(new Bridge(), "Box");
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, AUDIO_SHIM, java.util.Collections.singleton("https://" + HOST));
        }

        if (saved != null) web.restoreState(saved);
        else web.loadUrl(MENU);

        checkUpdates();
    }

    /** Serve /site/<path> from downloaded files first, then from the APK's bundled assets. */
    private WebResourceResponse serveSite(String path) {
        if (path.isEmpty() || path.contains("..")) return null;
        String clean = path;
        int q = clean.indexOf('?');
        if (q >= 0) clean = clean.substring(0, q);
        try {
            InputStream in;
            File f = new File(Updater.overlayDir(this), clean);
            if (f.isFile()) in = new FileInputStream(f);
            else in = getAssets().open("site/" + clean);
            WebResourceResponse r = new WebResourceResponse(mime(clean), mime(clean).startsWith("text/") || clean.endsWith(".json") ? "utf-8" : null, in);
            java.util.Map<String, String> h = new java.util.HashMap<>();
            h.put("Cache-Control", "no-cache");
            r.setResponseHeaders(h);
            return r;
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null);
        }
    }

    static String mime(String p) {
        String l = p.toLowerCase();
        if (l.endsWith(".html") || l.endsWith(".htm")) return "text/html";
        if (l.endsWith(".js")) return "text/javascript";
        if (l.endsWith(".css")) return "text/css";
        if (l.endsWith(".json")) return "application/json";
        if (l.endsWith(".svg")) return "image/svg+xml";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return "image/jpeg";
        if (l.endsWith(".webp")) return "image/webp";
        if (l.endsWith(".gif")) return "image/gif";
        if (l.endsWith(".mp3")) return "audio/mpeg";
        if (l.endsWith(".ogg")) return "audio/ogg";
        if (l.endsWith(".wav")) return "audio/wav";
        if (l.endsWith(".m4a")) return "audio/mp4";
        if (l.endsWith(".woff2")) return "font/woff2";
        if (l.endsWith(".woff")) return "font/woff";
        if (l.endsWith(".ttf")) return "font/ttf";
        return "application/octet-stream";
    }

    /** A newer APK bundles newer games, so drop downloads made by the older one. Saves are untouched. */
    private void resetOverlayIfAppChanged() {
        SharedPreferences p = getSharedPreferences("box", MODE_PRIVATE);
        int was = p.getInt("apk", -1);
        if (was != BuildConfig.VERSION_CODE) {
            Updater.deleteTree(Updater.overlayDir(this));
            p.edit().putInt("apk", BuildConfig.VERSION_CODE).apply();
        }
    }

    void checkUpdates() {
        setState("checking", 0);
        updater.run((state, changed) -> runOnUiThread(() -> {
            setState(state, changed);
            if ("updated".equals(state) && isOnMenu() && updater.shellChanged()) web.reload();
        }));
    }

    private void setState(String state, int changed) {
        lastState = state;
        lastChanged = changed;
        if (isOnMenu()) pushState();
    }

    private void pushState() {
        web.evaluateJavascript("window.onBoxUpdate&&window.onBoxUpdate('" + lastState + "'," + lastChanged + ")", null);
    }

    private boolean isOnMenu() {
        String u = web == null ? null : web.getUrl();
        return u != null && u.startsWith(MENU);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!isOnMenu()) web.loadUrl(MENU);   // back from any game = back to the menu (games save as you play)
        else super.onBackPressed();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
    }

    private void immersive() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.evaluateJavascript("window.__boxResumeAudio&&window.__boxResumeAudio()", null);
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    /** Exposed to the menu page as window.Box. */
    class Bridge {
        @JavascriptInterface public int appVersionCode() { return BuildConfig.VERSION_CODE; }
        @JavascriptInterface public String appVersionName() { return BuildConfig.VERSION_NAME; }
        @JavascriptInterface public String lastState() { return lastState; }
        @JavascriptInterface public int lastChanged() { return lastChanged; }
        @JavascriptInterface public void checkUpdates() { runOnUiThread(MainActivity.this::checkUpdates); }
    }
}
