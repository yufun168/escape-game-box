package tw.anita.gamebox;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fetches games.json from the game website, downloads every file whose sha256 differs from
 * the copy on the phone, checks each download against its sha256, and only then publishes the
 * new games.json so the menu shows the new games. Anything that fails is retried next launch.
 */
class Updater {
    interface Done { void done(String state, int changed); }

    private final Context ctx;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean shellChanged = false;

    Updater(Context c) { ctx = c.getApplicationContext(); }

    static File overlayDir(Context c) { return new File(c.getFilesDir(), "site"); }

    boolean shellChanged() { return shellChanged; }

    void run(Done cb) {
        if (!running.compareAndSet(false, true)) return;
        new Thread(() -> {
            String state;
            int changed = 0;
            try {
                changed = update();
                state = changed > 0 ? "updated" : "latest";
            } catch (Exception e) {
                state = "offline";
            } finally {
                running.set(false);
            }
            cb.done(state, changed);
        }, "game-updater").start();
    }

    private int update() throws Exception {
        String base = BuildConfig.SITE_URL;
        byte[] manifestBytes = get(base + "games.json?t=" + System.currentTimeMillis());
        JSONObject m = new JSONObject(new String(manifestBytes, StandardCharsets.UTF_8));

        List<JSONObject> files = new ArrayList<>();
        JSONObject shell = m.optJSONObject("shell");
        if (shell != null) addFiles(files, shell.optJSONArray("files"));
        JSONArray games = m.getJSONArray("games");
        for (int i = 0; i < games.length(); i++) addFiles(files, games.getJSONObject(i).optJSONArray("files"));

        File dir = overlayDir(ctx);
        int changedItems = 0;
        boolean shellTouched = false;
        boolean allOk = true;
        for (JSONObject f : files) {
            String path = f.getString("path");
            String want = f.getString("sha256");
            if (path.contains("..") || path.startsWith("/")) continue;
            if (want.equalsIgnoreCase(localSha(path))) continue;
            try {
                byte[] data = get(base + encodePath(path) + "?v=" + want.substring(0, 12));
                if (!want.equalsIgnoreCase(sha256(data))) { allOk = false; continue; }
                write(new File(dir, path), data);
                changedItems++;
                if (path.startsWith("shell/")) shellTouched = true;
            } catch (IOException e) {
                allOk = false;
            }
        }

        File localManifest = new File(dir, "games.json");
        boolean manifestDiffers = !sha256(manifestBytes).equalsIgnoreCase(localSha("games.json"));
        if (allOk && manifestDiffers) {
            write(localManifest, manifestBytes);
        }
        shellChanged = shellTouched;
        if (!allOk && changedItems == 0) throw new IOException("downloads failed");
        // A changed list (new title, order, etc.) counts as news even if no game file changed.
        return changedItems > 0 ? changedItems : (allOk && manifestDiffers ? 1 : 0);
    }

    private static void addFiles(List<JSONObject> out, JSONArray arr) throws Exception {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) out.add(arr.getJSONObject(i));
    }

    private static String encodePath(String p) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String seg : p.split("/")) {
            if (sb.length() > 0) sb.append('/');
            sb.append(java.net.URLEncoder.encode(seg, "UTF-8").replace("+", "%20"));
        }
        return sb.toString();
    }

    /** sha256 of the file the WebView would serve now (downloaded copy first, then bundled copy). */
    private String localSha(String path) {
        try {
            File f = new File(overlayDir(ctx), path);
            InputStream in = f.isFile() ? new FileInputStream(f) : ctx.getAssets().open("site/" + path);
            try (InputStream s = in) { return sha256(readAll(s)); }
        } catch (Exception e) {
            return "";
        }
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        c.setRequestProperty("Cache-Control", "no-cache");
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) { return readAll(in); }
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    private static void write(File target, byte[] data) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("mkdir " + parent);
        File tmp = new File(target.getPath() + ".part");
        try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(data); o.getFD().sync(); }
        if (!tmp.renameTo(target)) {
            target.delete();
            if (!tmp.renameTo(target)) throw new IOException("rename " + target);
        }
    }

    static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
