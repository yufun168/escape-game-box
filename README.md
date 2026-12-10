# 密室遊戲盒

Anita 的密室逃脫遊戲合集。手機 App（Android，不上架）打開就是遊戲選單，新遊戲放上這個網站後會自動出現在 App 裡，不用重裝。

- 網頁版（也能直接玩）：https://yufun168.github.io/escape-game-box/
- 下載 App：https://github.com/yufun168/escape-game-box/releases/latest

## 結構
- `site/shell/index.html`：選單頁
- `site/games/<id>/`：每款遊戲（目前都是單一 index.html）
- `site/games.src.json`：遊戲清單（標題、介紹、顏色、存檔 key）。`tools/build_manifest.py` 會加上每個檔案的 sha256 產生 `games.json`
- `android/`：App 外殼（WebView）。啟動時下載 `games.json`，sha256 不同的檔案就下載並驗證後存在手機裡，離線也能玩
- `.github/workflows/pages.yml`：`site/` 有變動就發布網站
- `.github/workflows/apk.yml`：`android/` 或選單有變動就打包 APK 並發 Release

## 新增一款遊戲
1. 把遊戲放到 `site/games/<id>/index.html`（`<id>` 用英文小寫）
2. 在 `site/games.src.json` 的 `games` 最前面加一筆（`saveKey` 要填遊戲的 localStorage key，不能和其他遊戲重複）
3. push 到 main。網站自動更新，App 下次打開就會下載

只改遊戲內容也一樣：覆蓋檔案後 push 即可。只有改 `android/` 的程式時才需要把 `app.versionCode` 加 1 並重新安裝 APK。
**設計文件（含解答）不要放進這個公開倉庫。**
