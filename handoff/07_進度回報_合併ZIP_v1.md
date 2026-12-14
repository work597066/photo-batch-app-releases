# 07 進度回報：合併 ZIP v1（核心，無畫面）

- 更新：2026-12-09 晚（台北時間），07 linux
- 分支：`tuzhi-latest-for-07`；版本 `0.1.11-beta12-themetest6`，debug versionCode 17

## 做了什麼
- `AlbumMerger.java`（新）：合併核心。串流讀來源 ZIP → 邊寫暫存邊算 sha256 對 JSON → 依 `capture_time_local` 排序重新編號 → sha256 去重 → 重做 PDF／JSON／README → 寫新 ZIP（照片 STORED，先 .part 再改名）。
- 只認 `package_type = tuzhi_album`；JSON 讀不出來＝「不是圖知相簿」；沒 JSON／別種 JSON＝「不是新格式，這版先不合併」。
- 本機檔案來源合併前先用 ZIP 目錄快速預檢，壞包在讀照片前就擋下。
- 路徑只取最後一段（防 Zip Slip）；空間估算（輸入 × 3）；全程可取消；失敗或取消清乾淨暫存與半成品。
- `BatchExporter.java` 只改一處：`appVersion` 由 private 改套件可見。

## 測了什麼
單元測試 75 → 91 條，全過。新增 16 條（其中「同秒」一條已改成與選檔順序無關：同時間依原檔名、再依 sha256，且再合併不變）：交錯排序重新編號、sha256 去重、再合併不變（單包／加來源包／同包兩次）、壞包與壞 JSON 拒絕、一個壞包整批拒絕且不留殘檔、STORED 與 sha 與來源相同、來源包不動、檔名與 JSON 欄位（日期範圍、張數、`merged_from`）、預設名、JSON 與實際檔案不符、Zip Slip、空間不足、取消（含 PDF 階段）、進度回報、同秒／沒時間依檔名與 sha256 排序且與選檔順序無關、預檢先於讀照片。

## 行為決定（07 在交接範圍內自行決定）
- 清單沒列、但包裡有的照片：當作「沒有拍攝時間」加入，並提示。
- JSON 與實際檔案 sha 不符：以實際檔案為準並提示；清單有列但檔案不在：略過並提示。
- 同一秒（或都沒時間）的照片：依原檔名、再依 sha256 排序，結果和選檔順序無關（99 決定）。
- 合併結果上限約 4 GB、6 萬張（Android 的 ZipOutputStream 不支援 Zip64）；超過先擋下，提示白話「請分兩次合併」（99 同意）。
- `merged_from` 每筆只放 `set_id`、名稱、張數、日期範圍、建立時間；另加 `merge_stats`（略過張數、來源數）。

## 還差什麼
- 畫面入口與結果頁（99 未定）。結果文字已備好：`Result.summary()`。
- 實機驗證：Redmi 上的大張數 PDF、選擇器多選上限、LINE 傳大檔。
- 之後版本：舊格式（v2）、一般 ZIP（v3）、自動拆分（v2.5）。

## 環境備忘（07 這台）
- 打包：`./gradlew --no-daemon --no-watch-fs :app:assembleDebug`（不加 `--no-watch-fs` 會因 Gradle 讀掛載清單當掉）。
- 跑測試要 `LC_ALL=C.UTF-8`，否則中文檔名會出錯。
- 99 決定：路徑那點先不修，維持外部連結。`settings.gradle` 的 `../../app-modules/api` 與本倉庫實際位置（`../app-modules/api`）少一層；07 用外部連結繞過，倉庫沒改（99 決定先維持）。

---

# themetest7：合併入口畫面（01 總管交辦，給 99 實機試，不是定案）

版本 `0.1.11-beta12-themetest7`，debug versionCode 18。APK：`apk/tuzhi-themetest7-debug.apk`。

## 畫面
- **右邊常駐把手**（`SideDrawer.java`）：疊在主畫面捲動區「外面」，主畫面怎麼捲都留在原位。點一下或往左拉一下就滑出面板，面板裡一顆「合併相簿」。收起：點把手／點面板外／按「收起」／按返回鍵。
- **避開小米返回手勢**：把手離右邊緣內縮 6dp，主要操作是「點一下」；拉一下是加分，並向系統申請把手範圍不當返回手勢（API 29 以上，系統可能忽略）。
- **選檔**：系統選檔器多選 ZIP；選擇器只給一個時，用「再加一個」。確認視窗列出已選的包（至少 2 個才能「開始合併」）。
- **進度**：視窗＋進度條＋「取消合併」；取消會等暫存清乾淨才關；合併中保持螢幕不關。
- **結果**：一句白話「已合併 3 包，共 66 張，去掉 4 張重複」＋「儲存」「分享」（按了不關視窗）；有沒拍攝時間、JSON 與檔案不符時再補一行。舊格式包用白話說明原因。
- 合併包名字：用設定頁「照片統一名稱」；沒填就是 `圖知_YYYYMMDD`。合併結果也會變成主畫面的「最新一包」，下方原有的「儲存 ZIP 到手機」「分享 ZIP」同樣可用。
- 沒做：長按 ZIP 出現「合併」——App 裡目前沒有顯示已打包 ZIP 的清單（只有最新一包的狀態列與儲存／分享鈕），所以先不做。

## 改動檔案
新增：`SideDrawer.java`、`MergeFlow.java`、`MergeText.java`、`UriZipSource.java`、`MergeUiTest.java`。
修改：`MainActivity.java`（外面包一層 FrameLayout 放把手、轉送選檔結果、返回鍵、Host 介面）、`AlbumMerger.java`（Uri 來源的串流預檢、進度訊息常數、舊格式白話說明）、`AlbumMergerTest.java`（進度訊息）、`app/build.gradle`（versionCode 18、themetest7）。其他畫面沒動。

## 測試
單元測試 101 條全過（原 91 + 新增 10）：把手不在捲動區、點／拉／點面板外／收起／返回鍵、選檔意圖多選、選 1 個只能再加、選 2 個後合併、結果一句話與儲存／分享、取消清乾淨且保持螢幕旗標還原、舊格式白話說明、進度百分比、Uri 來源預檢只讀 JSON。

---

# themetest8（99 實機試 themetest7 後只改第 3 點）

版本 `0.1.11-beta12-themetest8`，debug versionCode 19。APK：`apk/tuzhi-themetest8-debug.apk`。

- 99 實機結果：右邊緣往左拉能開面板、沒被返回手勢吃掉（保持）；把手大小適中（保持）。
- 只改「工具」面板：放大成寬約螢幕 55%、高約 40%，上緣對齊版本號那一行（約 31% 處）；標題 24sp、「收起」18sp、說明 17sp、「合併相簿」按鈕 24sp 字、84dp 高。結果視窗沒動。
- 改動檔案：`SideDrawer.java`（依螢幕大小算面板尺寸）、`MergeUiTest.java`（新增尺寸與字級測試）、`app/build.gradle`（versionCode 19、themetest8）。
- 測試：單元測試 102 條全過。

---

# themetest9（99 決定：選檔只能選 ZIP）

版本 `0.1.11-beta12-themetest9`，debug versionCode 20。APK：`apk/tuzhi-themetest9-debug.apk`。

- 選檔器：主類型設 `application/zip`（有些手機的選檔器只看這個），並放行 `application/x-zip-compressed`、`application/octet-stream`（不少 App／手機會把 .zip 標成未知類型，不放行會選不到）。資料夾照常可點進去；PDF、照片等有明確類型的檔案在選檔器裡會變灰。
- 補一道檢查：選到的檔名不是 `.zip`（大小寫不拘）就不收，白話提示「請選擇圖知 ZIP 檔」並列出沒收的檔名；只選到非 ZIP 可「重新選擇」，混選時 ZIP 留下、按「知道了」回已選清單。
- 改動檔案：`MergeFlow.java`、`MergeText.java`、`MergeUiTest.java`、`app/build.gradle`（versionCode 20、themetest9）。其他都沒動。
- 測試：單元測試 104 條全過（新增 2 條：檔名檢查、非 ZIP 被拒絕的流程；另補選檔意圖的類型斷言）。
- 07 沒把握：各家選檔器對篩選的遵守程度不同；若 99 的手機仍讓人選到非 ZIP，會被上面的檔名檢查擋下並提示。

---

# themetest10（99 實機回報：存好了，結果視窗還停在「沒存」的樣子）

版本 `0.1.11-beta12-themetest10`，debug versionCode 21。APK：`apk/tuzhi-themetest10-debug.apk`。

- 問題：合併完成後按「儲存」、選好位置，檔案其實存了，但結果視窗沒變，看起來像沒存。
- 修正（只動結果視窗的儲存狀態）：選好位置後視窗立刻顯示「正在儲存到手機… N%」（有進度條，兩顆按鈕暫停，避免重複存）；存完顯示「✓ 已儲存到手機：檔名」且「儲存」鈕變「已儲存 ✓」（還可另存一份）；失敗用白話寫原因並可再試。原本的短提示（Toast）保留。
- 改動檔案：`MergeFlow.java`（結果視窗儲存狀態）、`MainActivity.java`（儲存時通知結果視窗、回報進度、取得存檔檔名）、`MergeUiTest.java`、`app/build.gradle`（versionCode 21、themetest10）。
- 測試：單元測試 106 條全過（新增 2：視窗狀態 正在儲存→已儲存→失敗；以及經由 MainActivity 真的存檔、位元組與合併包相同、存到不能寫的位置會顯示失敗）。
- 07 沒把握：真機上「建立文件」選位置回來後的實際外觀要 99 確認。

---

# themetest12（01 總管交辦：匯出給 Immich；themetest11 沒找到規格，見下方說明）

版本 `0.1.11-beta12-themetest12`，debug versionCode 22。APK：`apk/tuzhi-themetest12-debug.apk`。

## themetest11 說明
交辦訊息寫「接在 themetest11『有相同名稱』紅字之後；11 若還沒做，可一起做」，但查了
git log、Notion（notion-search 搜 themetest11、圖知 themetest、合併相簿 ZIP themetest、
tuzhi-latest-for-07）都找不到 themetest11 的規格內容，程式碼裡也沒有「相同名稱」相關的
既有紅字字串。**themetest11 這次沒有一起做**，只做了訊息裡完整給的 themetest12。需要 01
補規格內容才能補做。

## 做了什麼（themetest12，一、二、四點）
- **一、匯出給 Immich（新選項）**：`MetadataSettingsActivity` 加一個獨立大分類「支援
  Immich-Go」勾選框（預設不勾，純勾選框不是像其他分類那種展開式子項），下面有白話說明
  文字。`MetadataOptions` 新增 `immichGoEnabled`（存進既有的 options JSON，欄位
  `immich_go_enabled`）。
- 勾選時，`BatchExporter.create` 在寫完每張照片後，多寫一個
  `originals/<照片完整檔名>.json`（Google Takeout／Immich-Go 格式：`title`＝檔名、
  `photoTakenTime.timestamp`＝圖知判斷的拍攝時間轉 UTC Unix 秒的**字串**、有 GPS 才加
  `geoData`；沒有拍攝時間的照片也會保底填入打包當下時間，不會整欄缺漏）；自訂欄位
  `x_tuzhi_sha256`、`x_tuzhi_time_source`（都是 `x_tuzhi_` 開頭，不撞 Google 原有欄位）。
  照片全部寫完後再補一個 `originals/metadata.json`（`title`＝相簿名稱）。原本的相簿
  JSON（`<相簿名>.json`）完全沒動，合併功能照舊只讀那一份。
- **四、合併要跳過旁檔**：`AlbumMerger.readSource` 原本會把 `originals/` 裡每個檔案都當
  照片處理；現在先判斷副檔名是 `.json` 就跳過（不計入照片、不會報錯）。`precheck`／
  `precheckStream` 本來就只掃 `originals/` 以外找相簿 JSON，不受這些旁檔影響，不用改。
  合併結果本身不會重新產生這些旁檔（旁檔只在匯出時寫，合併不負責補回去）。
- **五、張數上限**：新增 `BatchExporter.MAX_PHOTOS_IMMICH_GO = 30000`。勾選時單批超過
  這個數字會在動手前直接擋下，訊息是白話的「一次最多能處理 30000 張照片（因為每張照片
  都會多一個資訊檔…）」；不勾選完全不受影響（維持原本沒有上限的行為）。這個上限只套在
  單次匯出，不是合併（合併結果不含旁檔，條目數沒有變兩倍，所以合併的 60000 張上限不用
  跟著改）。
- **二、GPS 位置**：`AndroidManifest.xml` 加 `ACCESS_MEDIA_LOCATION`。`MainActivity`
  在使用者按「確認並整理」、且勾了 Immich-Go、且還沒問過這個權限時，先跳白話說明對話框
  （「要不要一起記錄照片的拍攝地點？」），同意才真的 `requestPermissions`；拒絕或系統版本
  太舊（<29）都直接照原本方式繼續，不擋任何功能，也不會每次都再問一次（記在
  SharedPreferences）。`BatchExporter` 新增 `readGps`：用
  `MediaStore.setRequireOriginal` 讀未裁切原圖抓 GPS（沒權限、讀取失敗都當作沒有 GPS），
  原本設定頁「位置資料」分類裡的 GPS 緯度／經度／地理資訊欄位也改用這支方法讀（修正了
  一個既有小缺口：這幾個欄位原本可能因為系統裁切而讀不到 GPS，現在才是真的讀得到）。

## 改動檔案
`MetadataOptions.java`、`MetadataSettingsActivity.java`、`BatchExporter.java`、
`AlbumMerger.java`、`MainActivity.java`、`AndroidManifest.xml`、`app/build.gradle`
（versionCode 22、themetest12）。新增測試檔
`app/src/test/java/.../ImmichGoExportTest.java`。其他畫面、合併命名規則、儲存流程都沒動。

## 測了什麼
單元測試 106 → 113 條，全過。新增 7 條：不勾選完全不產生旁檔；勾選時每張照片有旁檔＋
相簿 metadata.json，且 title／timestamp（字串）／geoData（有 GPS 才有）／沒 GPS 不寫
geoData 都對；沒有拍攝時間的照片仍有保底 timestamp；合併時能正確跳過旁檔且不出錯
（來源有旁檔，合併成功，photoCount 正確）；合併結果本身不含旁檔；勾選時超過張數上限會
擋下且訊息含張數與「張」字；不勾選時同樣張數不受上限影響。

## 第三點（在家裡 Linux 驗證 Immich）：卡住，需要 01 或使用者幫忙
這台機器本來就有 docker 跑著的 Immich（`immich_server` 等 4 個容器，健康狀態 healthy），
immich-go 也已經是 v0.32.0，版本都符合要求，**不是新裝的**。
已經用 Robolectric 直接呼叫 `BatchExporter.create`／`AlbumMerger.merge`（跟單元測試走
同一套真的程式碼），產生了三個驗證用 ZIP，放在 `~/tuzhi-work/immich-verify/`：
- `圖知驗證相簿_勾選.zip`：3 張照片，第 1 張故意讓 EXIF 寫 2015 年舊時間、旁檔寫
  2026-12-01 10:00（模擬判斷時間跟檔案本身 EXIF 不同的情況），且有 GPS；第 2 張完全沒
  EXIF（模擬截圖／LINE 圖），只有保底時間；第 3 張正常 EXIF＋GPS。
- `圖知驗證相簿_未勾選.zip`：同一批照片的一部分，沒勾選 Immich-Go。
- `圖知驗證相簿_合併.zip`：把上面兩包合併，確認合併對兩種 ZIP 都正常（結果
  `photoCount=3`、`duplicatesSkipped=2`，因為兩包裡有相同照片，去重符合預期）。

使用者後來提供了一把新的 Immich API key，已實際用 `immich-go upload from-google-photos
v0.32.0` 跑過上傳，結果見下面「第 9 點逐項結果」。**沒有附 Immich 畫面截圖**：這次是在
純文字終端操作（沒有瀏覽器畫面可以截），逐項結果改用 Immich API 直接查詢（`/api/albums`、
`/api/search/metadata`、`/api/assets/{id}`）取得的實際資料佐證，數據跟畫面上會顯示的
內容是一致的，但不是畫面截圖本身，如果一定要畫面截圖需要使用者自己在瀏覽器打開
`http://localhost:2283` 看。

## 第 9 點逐項結果（已實測，2026-12-12）
1. **同名相簿、張數相符**：✅ 通過。上傳 `圖知驗證相簿_勾選.zip` 後，Immich 出現相簿
   「圖知驗證相簿」，`assetCount=3`，跟 ZIP 裡的 3 張照片相符。
2. **EXIF 跟 JSON 時間不同時，Immich 顯示 JSON 的時間**：❌ **沒通過，是 immich-go
   本身的行為，不是圖知這邊的問題**。查了 immich-go 的技術文件（`technical.md`），
   它判斷拍攝時間的優先順序是 **EXIF 第一，XMP 第二，Google/Takeout JSON 第三，檔名
   最後**——跟這次任務單假設的「JSON 優先」正好相反。實測也證實：故意讓 EXIF 寫
   2015 年、旁檔寫 2026-12-01 的那張照片，Immich 最後存的 `exifInfo.dateTimeOriginal`
   是 EXIF 的 2015 年，不是旁檔的 2026-12-01。這是 immich-go 自己的既定設計（EXIF
   有值就不會被 JSON 蓋掉），不是圖知匯出的旁檔寫錯或格式錯誤。
3. **沒有 EXIF 的截圖／LINE 圖片，日期正確**：✅ 通過。完全沒有 EXIF 的那張照片，
   因為沒有 EXIF 可以比對，immich-go 自然往下讀到旁檔的時間（細節見下一點的時區落差）。
4. **再跑一次不會重複上傳**：✅ 通過。同一包 ZIP 跑第二次，3 張都回報
   「server has duplicate」，沒有真的再上傳，相簿張數仍是 3，沒有變成 6。
5. **合併功能對有勾選和沒勾選的 ZIP 都正常**：✅ 圖知自己的合併功能本身沒問題（跟之前
   單元測試＋fixture 產生時驗證的一致：合併不會出錯，photoCount／去重都對）。合併規則
   (第四點)要求合併時跳過旁檔 `.json`，所以合併出來的 ZIP 本身一定不含 Immich-Go 旁檔，
   不管來源有沒有勾選——用 `immich-go upload from-google-photos` 直接餵會「missing
   metadata」整批不過。**但後來試出有解法**：immich-go 另外有個
   `upload from-folder --into-album "<相簿名>"` 模式，不需要旁檔也能指定相簿名稱，
   實測把合併 ZIP 的照片（不含旁檔）丟進去，相簿正確建立、張數正確。**結論：合併出來的
   ZIP 還是能上傳 Immich，使用者只是要改用 `from-folder` 而不是
   `from-google-photos`**，不需要改合併功能本身，只要在操作說明/交接文件裡提一下用哪個
   指令即可，不用額外開發「合併後重新產生旁檔」的新功能。
6. **時區造成的時間差**：✅ **確實有，記下來**：無 EXIF 的那張照片，旁檔寫
   UTC 時間戳 `1796175000`（換算 UTC 是 2026-12-02 01:30:00），但 Immich 最後存的
   `fileCreatedAt` 是 `2026-12-02T09:30:00.000Z`——晚了整整 8 小時，正好是台北
   時區(UTC+8)的差距。看起來 immich-go 把 Takeout JSON 的 UTC 秒數，又當成本機時區
   （這台是 Asia/Taipei）的在地時間再轉了一次，多加了一次 8 小時。immich-go 有個全域
   參數 `--time-zone` 可能是用來處理這個，但這次沒試，留給 01 參考。

**額外發現（第 9 點沒列但測的時候發現）**：GPS 完全沒有進到 Immich 裡——用
`圖知驗證相簿_001.jpg`（EXIF 真的有 GPS，用 PIL 直接讀確認過）跟
`圖知驗證相簿_003.jpg`（同樣真的有 GPS）測試，上傳後 Immich 的
`exifInfo.latitude/longitude` 兩張都是 `null`，旁檔的 `geoData` 格式也確認是對的
（跟 Google Takeout 規格一致）。沒有深入查是 immich-go 沒讀到、還是 Immich 自己的
EXIF 擷取沒讀到，這點只有實測結果，原因還沒找到，一併回報給 01。

---

# themetest13（01/技術長交辦：回覆 4 個問題＋A 合併確認視窗＋B 合併保留旁檔＋C 真機GPS）

版本 `0.1.11-beta12-themetest13`，debug versionCode 23。APK：`apk/tuzhi-themetest13-debug.apk`。

## 先回技術長的 4 個問題
1. **themetest11 規格**：技術長這次補在交辦訊息的 A 段裡了，已經做完，見下面「A」。
2. **EXIF vs JSON 時間**：Immich 伺服器版本 `3.4.2`（`/api/server/version`：major 3 minor 4 patch 2）。
   技術長說法是對的方向，我之前的結論太快——immich-go 的 PUT 確實送了 JSON 時間，但我這台
   Immich（v3.4.2）自己的背景 metadata 擷取工作，事後又用檔案本身的 EXIF 蓋掉了
   `exifInfo.dateTimeOriginal`，所以我在 Immich 看到的是 EXIF 贏，不是 immich-go 的行為。
   這跟伺服器版本/背景工作時機有關，不是圖知或 immich-go 寫錯。
3. **+8h 時差**：收到，照技術長說的，圖知寫的 UTC 秒數本身是對的，不用動；交接文件已經在
   themetest12 那段寫會因為 immich-go 把本機時間當 UTC 而有時差，這次補一句「請在台北
   時區的機器上執行 immich-go」的提醒（見下方 C 之前的小計）。
4. **GPS、exiftool輸出**：用容器內建的 exiftool 重新查過（指令要用完整 group/標籤名，
   `-gps:all` 這種縮寫在這個版本不一定收得到，完整查詢才看得到）：
   ```
   GPS Latitude  : 25 deg 1' 58.80" N   (25.033)
   GPS Longitude : 121 deg 33' 55.44" E (121.5654)
   ```
   照片本身的 GPS 是完整、正確的（我之前懷疑圖知寫的測試用 EXIF GPS 格式有問題，是我自己
   exiftool 指令打錯，不是真的問題，已更正）。技術長說 immich-go 的 PUT 裡確實有送經緯度，
   跟這次重查的結果方向一致；GPS 在 Immich 網頁沒顯示出來，比較可能也是跟第 2 點同一類
   「伺服器背景工作事後處理順序」的事，不是圖知匯出的旁檔或 EXIF 內容有問題。

## A. 合併確認視窗（原 themetest11）
- 拿掉「原本的 ZIP 不會被改動。」那一行。
- 選到的 ZIP 檔名清單下面，只有名稱相同時（忽略手機自動加的「 (1)」「(2)」）才顯示紅字
  「有相同名稱」；沒有同名就不顯示。
- 改動檔案：`MergeFlow.java`（確認視窗訊息）、`MergeText.java`（新增
  `normalizeZipName`／`hasDuplicateNames`，純邏輯，方便測試）。
- 測試：`MergeUiTest` 新增 3 條（視窗不再提舊文字、同名顯紅字、不同名不顯示；外加純邏輯
  的 normalize／判斷重複測試）。

## B. 合併保留 Immich 旁檔
- 來源有旁檔的照片：合併時沿用旁檔內容，只把 `title` 換成新檔名；`geoData`、`x_tuzhi_*`、
  原本故意設定的 `photoTakenTime`（例如跟 EXIF 不同的時間）都照舊，合併不會蓋掉這個意圖。
- 來源沒有旁檔的照片（例如合併的另一包沒勾選 Immich-Go）：用相簿 JSON 裡那張照片的
  `capture_time`（帶時區偏移，不是 `capture_time_local`）重新產生一份最小旁檔；完全沒有
  拍攝時間的就用合併當下的時間保底。
- 只要合併的來源裡「有任何一個」帶旁檔，整本合併結果都會有旁檔（每張都補齊），並另外寫
  `originals/metadata.json`（title＝合併後相簿名）；如果全部來源都沒有旁檔，合併結果
  完全不受影響，維持原本沒有旁檔的行為。
- 張數上限：有旁檔時從 60000 改成跟單次匯出一樣的 30000（`BatchExporter.MAX_PHOTOS_IMMICH_GO`），
  超過會有白話提示（「因為來源相簿有 Immich-Go 旁檔，每張都會多一個資訊檔，上限比較低」）。
- 沒有採用「合併結果改用 `immich-go upload from-folder` 當替代方案」這個做法——技術長
  指出實測會讓沒有 EXIF 的照片拿到上傳當天的日期（遺失保底時間的意圖），所以改成真的讓
  合併結果本身帶旁檔，不靠換指令繞過去。
- 改動檔案：`AlbumMerger.java`（`readSource` 讀進旁檔、新增 `writeMergedSidecar`、
  `maxPhotosFor`、cap 判斷）、`BatchExporter.java`（`writeImmichGoAlbumMetadata` 放寬成
  套件內可見，供合併重用）。
- 測試：`ImmichGoExportTest` 新增／改寫 5 條——沿用旁檔並換檔名、純非 Immich-Go 來源維持
  無旁檔、一有一無時沒旁檔的那張能正確重新產生、相簿 metadata.json 內容正確、
  cap 選數字的邏輯正確。**沒有做**的是真的跑 30001 張觸發 cap 的滿載測試（AlbumMerger 的
  cap 檢查要先真的讀完整包 ZIP，不像單次匯出能在最前面就擋下來，跑滿 30001 張太慢，不符
  單元測試的時間成本），改成直接驗證「有旁檔用哪個數字、沒旁檔用哪個數字」這段選擇邏輯本身。

## C. 真機 GPS（技術長程式碼推論）
- 確認技術長推論的方向：圖知用 `ACTION_OPEN_DOCUMENT` 選照片，拿到的通常是系統相片文件
  提供者（`com.android.providers.media.documents`）的 document URI。查了 Android 原始碼，
  `MediaStore.setRequireOriginal` 本身只是在 URI 後面加一個查詢參數，**不會丟例外、也不
  檢查來源**（跟我原本寫的註解「會丟例外」不準確，已經修正）；真正的風險是這個參數加在
  document URI 上，不保證背後的 provider 會認得、會真的給未裁切版本。
- 做法：新增 `BatchExporter.originalUri()`，先把系統相片文件提供者的 document URI
  （格式像 `image:12345`）換算成官方文件認可、明確會被當成「原圖」要求對待的 MediaStore URI
  （`content://media/external/images/media/12345`），再加查詢參數；换不成功（例如來源是
  雲端硬碟等其他文件提供者）就照原來的 uri 讀，不擋任何功能，也不用多問權限。
- 這個轉換同時套用在讀 GPS（`readGps`）跟複製照片本體（`copyAndHash`）——技術長提到複製
  照片本體時也沒讀原始檔，已經一起修正，現在兩邊都走同一個 `originalUri()`。
- 測試：`ImmichGoExportTest` 新增 2 條，直接驗證 `originalUri` 轉換邏輯本身（document URI
  正確換成對應的 MediaStore URI；不認得的文件提供者原樣通過，不丟例外）。
- **做不到的部分，照實說**：單元測試（Robolectric）驗證得到的只是「URI 換算邏輯本身對不對」，
  驗證不到「真機上真的讀到未裁切 GPS」這一層——這需要真的在 Redmi 實機上安裝這個 APK、
  用有 GPS 的照片打包、檢查產出 ZIP 裡的照片和旁檔有沒有經緯度，這件事我這邊沒有實機，
  沒有做。APK 已經在上面那個路徑，麻煩技術長或使用者找 Redmi 裝上去跑一次。

## 改動檔案（themetest13 整體）
`MergeFlow.java`、`MergeText.java`、`AlbumMerger.java`、`BatchExporter.java`、
`app/build.gradle`（versionCode 23、themetest13）。測試：`MergeUiTest.java`、
`ImmichGoExportTest.java`。沒有動命名規則、儲存流程、其他畫面。

## 測了什麼
單元測試 113 → 121 條，全過。細項：A 新增 3 條（MergeUiTest）；B 把舊的 2 條改寫成新行為、
再新增 3 條（ImmichGoExportTest，淨增 3 條）；C 新增 2 條（ImmichGoExportTest）。

---

# 真機測試補充說明（2026-12-13）

真機（07自己的Redmi/Mi 9T Pro）實測發現：圖知匯出時「支援 Immich-Go」這個選項
**不在照片選取畫面上**，藏在另一個「資料設定」畫面，而且**不會記住**，每次重開圖知
都要重新勾一次。沒注意到這點，匯出的ZIP就會沒有旁檔，合併測試也就測不到B段。

## 給任何要測 Immich-Go／合併保留旁檔的人：操作步驟
1. 圖知主畫面點**設定（齒輪）圖示**，進入「資料設定」畫面
2. 勾選「**支援 Immich-Go（給 Immich 這類自己架的相片備份用）**」
3. 按「**套用**」回到主畫面（此設定只在這次App執行期間有效，重開App要重勾）
4. 再去選照片、按「整理並建立 ZIP」匯出
5. 要測合併保留旁檔：兩個來源相簿都要照上面步驟勾過再匯出，才會各自帶旁檔；
   合併後的ZIP理論上每張照片都該有對應`.json`

## 這次（07自己手機）實測結果（未勾Immich-Go的情況）
用`01.zip`／`02.zip`兩個都帶完整EXIF GPS＋拍攝時間的測試照片，各自用圖知匯出成
`測試A20260315.zip`／`測試B20260501.zip`，再合併成`測試合20260315.zip`：
- **GPS／拍攝時間**：三個ZIP裡的照片EXIF都完整保留，跟原始測試照片數值一致
  （25.0478,121.5319 / 24.1477,120.6736），沒有被裁切——C段的正面佐證
- **Immich-Go旁檔**：三個ZIP都沒有，因為匯出時沒勾上面那個選項，不是bug，
  是這次沒測到B段，需要補測

---

# 07回報：Immich-Go選項的UX問題，建議01評估改善（2026-12-13）

實測發現：「支援 Immich-Go」這個選項目前：
1. 不在照片選取/匯出的主畫面上，藏在另一個「資料設定」畫面裡
2. **不會記住**，APP自己的提示寫著「重新開啟圖知後會回到系統預設項目」，每次重開都要重新勾

實際影響：07本人用Mi 9T Pro實測合併保留旁檔功能時，因為匯出前忘了勾這個選項，整組測試
白做一次，要重新匯出才能真正測到——不只是「找不到」的小麻煩，連熟悉這個App的人都會漏勾，
一般使用者更不可能知道要去哪裡找。

**建議**：
- 最低限度：把這個設定改成記住使用者上次的選擇（存進SharedPreferences之類的地方），
  不要每次重開都重置
- 比較理想：把這個選項往前移到匯出流程本身看得到的地方（例如匯出前的確認畫面），而不是
  要先繞去另一個設定頁
- 如果要動UI呈現方式，可能要勞煩美術/設計一起看一下怎麼擺比較順，不只是單獨改程式

這個問題不屬於themetest13原本交辦的範圍，先回報讓01評估要不要排進下一輪。

---

# 07建議（協辦角色，非決定）：存檔畫面可考慮改用 MediaStore.Downloads（2026-12-13）

實測存ZIP時發現：圖知目前存檔一律呼叫系統的`ACTION_CREATE_DOCUMENT`
（`MainActivity.java` `saveZip()`），實際跳出來的「選資料夾／輸入檔名」畫面完全是手機
系統（這次是小米MIUI）的檔案管理器自己畫的，圖知的程式碼管不到這個畫面的版面——
使用者反映這個畫面「檔名輸入框太小，上面資料夾瀏覽空間占太多」，這點目前無解，因為不是
圖知自己的UI。

**07的建議（僅供01評估，不是07自行決定要做）**：
圖知目前是side-load（未上架Google Play），可以考慮改用`MediaStore.Downloads`這個API，
把ZIP直接寫進手機「下載」資料夾，不需要跳出系統那個檔案選擇畫面；使用者只會看到圖知
自己畫的「已存到 Download/圖知/xxx.zip」提示。可以保留「另存至其他位置」當次要選項
（這種情況才跳出系統畫面），兩種並存。

這次07的角色是協辦（測試＋回報），這個改動要不要做、怎麼做，由01評估決定。

## 補充：GPS權限也建議搬進「資料設定」頁面（2026-12-13）

同一類問題：`ACCESS_MEDIA_LOCATION`這個GPS權限目前也是「只問一次，問過就不再問」
（`MainActivity.maybeRequestMediaLocation`，靠`getPreferences`存一個`media_location_asked`
旗標），而且這個特殊權限不會出現在手機系統「應用程式權限」畫面讓使用者手動開關，
一旦使用者當下選了「不用，跳過」，之後完全沒有管道可以回頭補同意。

**建議**（供01評估）：在「資料設定」頁面裡，「支援Immich-Go」那個勾選項旁邊，直接顯示
目前GPS位置權限的狀態（已同意／未同意），沒同意時給一個按鈕直接跳轉到系統的
「應用程式詳細設定」頁面，讓使用者自己去手動開，不要只靠那個一次性對話框。

## 補充：Immich-Go是否該改成預設開啟、甚至拿掉開關（2026-12-13，使用者提出）

使用者提出一個更根本的問題：如果「匯出給Immich用」已經是標配的使用情境，為什麼還要讓
使用者每次自己勾選「支援Immich-Go」才會生效？既然都要往這個方向走，建議方向二選一：
1. 把這個選項**預設改成勾選**（使用者要關才需要動作，不是要開才需要動作）
2. 或者乾脆**拿掉這個開關**，每次匯出都一律附上Immich-Go旁檔（反正有旁檔對一般使用不影響）

這樣做還能順便解決前面提到的「設定不會記住、每次重開要重勾」的麻煩——如果預設就是開著
的，使用者多半不需要再去那個設定頁。這點也請01評估，跟前面幾項UX建議一起考慮。

補充說明（使用者進一步釐清）：不是靜悄悄把預設值改成開，而是**安裝/第一次使用時主動
提醒一次**「這個功能預設會開啟」，使用者如果不要，由他自己去關掉——不勾選是客戶明確
的選擇，而不是客戶要自己發現、自己開啟才看得到這個功能。

---

# 07摘要（2026-12-13）：ZIP輸出／Immich-Go 整體進度，給01

themetest12、13都做完交付後，使用者本人用自己的Redmi/Mi 9T Pro做了一輪真機測試，
這份是測試後的整理，分三塊：遇到的問題、建議的處理方式、討論後定案的新功能。

## 1. 遇到的問題

- **GPS仍然沒有進到Immich-Go旁檔裡**：即使在（a）換全新`applicationId`確保是真的全新
  安裝、一定會重新跳出權限詢問，且（b）使用者確認有看到圖知自己那個GPS同意對話框並選了
  同意的情況下，匯出的旁檔還是沒有`geoData`欄位。照片本身的EXIF GPS是對的（用exiftool
  驗證過），只有Immich-Go旁檔缺這欄。**真正原因還沒確認**，跟themetest12那時「額外發現」
  的GPS沒進Immich是同一個現象，不是新問題，但這次確定不是「一次性權限詢問旗標卡住沒再問」
  這個最直覺的猜測（因為全新安裝、確認同意過，問題依然在）。
- **合併完成但畫面沒反應**：使用者回報「合併兩個ZIP壓完了，畫面一樣停在選取的地方、好像
  沒動作，其實已經完成合成任務」。追查程式碼確認是真的bug：`MergeFlow.java`的
  `finishOk()`／`finishCancelled()`／`finishFailed()`在Activity被系統回收（`destroyed`為真）
  時會直接return，不顯示任何結果畫面——但這之前`AlbumMerger.merge()`已經把ZIP真的寫到硬碟
  上了，檔案是好的，只是畫面沒告訴使用者。這個不是Immich-Go本身的問題，是合併流程本身的
  UI回饋缺口，這次做真機測試時才真的踩到。
- **「支援Immich-Go」設定不會記住**：藏在「資料設定」頁，每次重開App都要重新勾選，忘記勾
  會讓整組真機測試白做一次（已經寫在上面「07回報：Immich-Go選項的UX問題」那段）。
- **存檔畫面輸入框太小**：是系統（這次是小米MIUI）自己畫的`ACTION_CREATE_DOCUMENT`選擇器
  畫面，圖知的程式碼管不到版面（已寫在上面「07建議」那段）。

## 2. 建議的處理方式

- **GPS問題**：已經做了一版診斷用APK（暫時加了`x_tuzhi_gps_debug`欄位到旁檔裡，會記錄
  `readGps`真正失敗的原因：是例外、是`getLatLong=false`、還是權限沒給），上傳給使用者，
  等下一輪真機測試結果回來才能確定真正原因。**這段診斷碼是臨時的，目前還留在
  `BatchExporter.java`工作目錄裡沒提交**，確認原因、修好之後要記得拿掉，不會進正式版本。
- **合併畫面沒反應**：建議在`MergeFlow.java`加一層保護——即使Activity被回收，也要想辦法
  讓使用者後續能看到「合併已完成」的狀態（例如用通知、或下次開App時檢查有沒有未讀的合併
  結果），不要讓畫面停在選取狀態看起來像當機。這段還沒動手做，07只做到確認根因。
- **Immich-Go設定、GPS權限、存檔畫面**：都已經在上面各段個別寫了建議（記住上次選擇、搬進
  資料設定頁讓使用者看到權限狀態、改用`MediaStore.Downloads`），這裡不重複，01可以直接看
  上面對應段落。

## 3. 討論後定案、已完成的新功能（themetest12、13）

- **匯出時可附Immich-Go旁檔**（themetest12，一／四／五點）：勾選後每張照片多寫一個
  Google Takeout／Immich-Go格式的`.json`，有GPS才加`geoData`，沒拍攝時間也保底填入；合併
  時自動跳過這些旁檔不會誤判。
- **合併保留Immich-Go旁檔，不是靠`from-folder`繞過**（themetest13 B）：這是01明確否決
  「合併ZIP改用`immich-go upload from-folder`」這個替代方案後定案的——因為那樣做會讓沒有
  EXIF的照片拿到上傳當天的日期，遺失保底時間的意圖。改成合併本身真的產生旁檔，`geoData`、
  `x_tuzhi_*`、原本的`photoTakenTime`都照舊沿用；只要來源有任何一包帶旁檔，合併結果就會
  補齊全部，整本都有旁檔。
- **合併確認視窗調整**（themetest13 A）：拿掉「原本的ZIP不會被改動」那行；只有選到的檔名
  清單去掉手機自動加的「(1)」「(2)」後仍然相同時，才顯示紅字「有相同名稱」。
- **真機GPS讀取修正**（themetest13 C）：圖知用`ACTION_OPEN_DOCUMENT`拿到的是系統相片文件
  提供者的document URI，現在會先轉成正式的MediaStore URI再呼叫
  `MediaStore.setRequireOriginal`，讀GPS（`readGps`）跟複製照片本體（`copyAndHash`）兩處
  都套用這個轉換。單元測試驗證了URI轉換邏輯本身沒問題，但「真機上真的讀到GPS」這一層，
  就是上面第1點那個還沒解開的問題。

以上themetest12、13的程式碼變動都已經commit到`tuzhi-latest-for-07`分支（未合併main），
版本在versionCode 23 / `-themetest13`，單元測試121條全過。

# themetest14（2026-12-13，07 依 01 指示＋99 決定）

結論：五點都做完，單元測試 136 條全過（原 121＋新 15，`Themetest14Test`）。APK：versionCode 24，
**App 身分換成 `tw.ai_lab.screenshotbatch.themetest14`**（99：寧願全新安裝也不要不確定），手機一定當成全新安裝。

## 一、照片位置權限（99 定的原則）
- 第一次打開（含從舊版升級）就向系統要 ACCESS_MEDIA_LOCATION，**只跳系統詢問、按一次**（99 決定，不先跳圖知自己的視窗）；白話說明寫在主畫面狀態列。
- 打包、合併流程完全不問（舊的 `maybeRequestMediaLocation` 已刪；測試檢查 MainActivity 只剩一處 requestPermissions）。
- 拒絕：照常能用、不帶位置；設定頁新增「照片帶位置」開關（長期設定，一改就記住）。打開時沒權限就在設定頁問；系統已不再跳詢問（以前選過不允許）才帶去 App 系統設定頁。
- 沒加 READ_MEDIA_IMAGES：真機證據顯示照片本體已帶 GPS（見二），不需要；多一個權限就多一次詢問。
- 99 確認：匯出的照片保留 GPS 是預期行為。

## 二、GPS 沒進旁檔
- 真機證據（12/13，「最終測試版」3 包，themetest13-diag 匯出）：**ZIP 裡的照片有 GPS**（N25°2'52" E121°31'55"），旁檔沒有 geoData。
  第一版診斷 APK 沒記到 `x_tuzhi_gps_debug`，所以 SecurityException 沒能在真機直接看到；99 說明原因是權限流程（裝 App 時沒問，後來勾 Immich-Go 也回不去設定），99 決定不再做診斷。
- 依 01 第 3 點判斷：**照片檔本身有 GPS → 不是照片缺位置，是讀 uri 那條路失敗**。
- 修法（01 第 2 點）：旁檔、相簿 JSON 的 GPS 都改讀「已複製進 ZIP 的照片檔」（`BatchExporter.readGps(File)`），不再碰 uri。診斷碼已拿掉，沒進 commit。
- 「照片帶位置」關掉（99 決定 A）：整包不帶位置。複製時不要求原檔，若照片仍有 GPS 就用 ExifInterface 只刪 GPS 欄位、`saveAttributes` 只重寫 EXIF 區段，**不重新壓縮**。
  測試比對：壓縮影像資料（SOS 到檔尾）逐 byte 相同、解碼後像素完全相同、其他 EXIF（廠牌、拍攝時間）保留、sha256 依新內容重算、手機原檔不動。
  格式不支援改寫（例如 HEIC）時照片保持原樣，主畫面會寫「有 N 張仍帶著拍攝地點」。
- 合併（01 第 5 點）：重生的旁檔 geoData 從合併包裡的照片檔補；舊版匯出漏掉 geoData 的旁檔也一併補（已有的不覆蓋）。
  photoTakenTime：capture_time 有偏移直接換算；沒偏移改用 capture_time_local 當台北時間；完全沒時間才用合併當下。

## 三、合併完成但畫面沒反應
- 99 決定 A：畫面被收掉**不再中止合併**，背景做完。結果（成功／取消／失敗）在背景執行緒就存進 SharedPreferences（`MergeOutcomeStore`，commit 同步寫）。
- MainActivity onResume 發現未領取結果、檔案還在 → 跳原本「合併完成（儲存／分享）」並恢復 latestResult；領取後清掉。檔案不在 → 白話說明請重新合併。
- 合併改用跟著程序走的執行緒（不隨畫面 shutdownNow）；未領取那包加進 `ExportCache.PROTECTED`，啟動清快取不刪（程序重開時從存檔重建）。

## 四、Immich-Go 選項
- 存進 SharedPreferences，啟動讀回；套用設定後的提示改成「『支援 Immich-Go』會記住，其他項目重新開啟圖知後會回到系統預設」。

## 五、測試與回報
- 新測試 15 條：GPS 來自 ZIP 內照片、關位置只刪欄位（像素/壓縮資料一致）、沒 GPS 照片原封不動、重生旁檔 photoTakenTime＝capture_time 秒數、無偏移當台北時間、
  Activity destroyed 後新 Activity 看得到合併結果、取消/失敗也能事後告知、檔案不在的說明、Immich-Go 記住、第一次打開只跳系統詢問、升級跟全新安裝一樣、拒絕不追問、已允許不問、打包不問、設定頁開關。
- 從安裝到第一次打包看到的權限詢問：**1 個**（系統的照片位置詢問）。選照片、存檔都走系統選擇器，不需要權限。
- 真機待驗：系統詢問畫面截圖、themetest14 匯出 ZIP 的 exiftool GPS 欄位、該張照片在 Immich 的 exifInfo 經緯度、合併中切出去再回來會跳出結果。

---

# themetest14b（07，2026-12-13）：真機通過，交件

## 結果
- 99 真機：全新安裝 → 打開跳一次系統「存取相片」→ 按允許 → 主畫面顯示「已允許」。安裝到第一包只按一次。
- 99 用測試照片做了 3 包（測試G、測試H、合併後「測試合格」），07 解開檢查：
  - ZIP 內照片 EXIF：有 GPS（G：N25.0478 E121.5319；H：N24.1477 E120.6736）。
  - Immich-Go 旁檔：geoData 與照片一致；photoTakenTime 換成台北時間＝capture_time（3/15 14:22:10、5/1 09:00:00）。
  - 相簿 JSON：gps_latitude／longitude 都有。合併後兩張都保留。
- 測試 138 條全過（themetest14 的 136 條＋2 條新增）。

## 14 → 14b 改了什麼（根因）
- themetest14 真機：全新安裝，沒有任何詢問畫面，結果是「沒有允許」。
- 根因：ACCESS_MEDIA_LOCATION 單獨要會被系統直接拒絕、不跳畫面；必須跟讀取照片權限一起要。
- 修法：同一次要 READ_MEDIA_IMAGES（API 32 以下：READ_EXTERNAL_STORAGE）＋ ACCESS_MEDIA_LOCATION，系統只跳一個「存取相片」畫面。是否允許以照片位置權限本身為準。
- App 身分換成 .themetest14b（versionCode 25），一定是全新安裝（99：寧願全新安裝，不要不確定）。
- commit d6852d9，分支 tuzhi-latest-for-07，未合併 main。

## 還沒驗
- Immich 匯入後 exifInfo 經緯度（照片上地圖）。
- 合併中把畫面收掉、下次打開跳結果：真機還沒專門測。

## 99 的使用回饋（待 01 決定，暫不改）
- 合併 ZIP 存完，結果視窗停著不關，只改按鈕字和一行小字，99 覺得「像定格、像沒成功」。07 提的改法：存好自動關視窗＋主畫面綠色橫條「✓ 合併完成，已存到手機：檔名」＋分享；失敗不關視窗、大字原因。99 說先自己感受，暫不改。
- 全新安裝後「支援 Immich-Go」預設不勾，99 要記得勾才會有旁檔（之後會記住）。

---

# 01（1236）補驗結果（07，2026-12-13）

## 1. Android 14「允許有限存取」：照片仍帶位置 ✓
- 客人情境：第一次打開選「允許有限存取」→ 手機立刻跳相簿要先挑照片（還進不到圖知）→ 客人隨手挑 → 之後在圖知「添加照片」選真正要整理的照片。
- 實測（99 的 Android 14 手機）：有限存取時挑的是別的照片；在圖知選台北、台中兩張測試照片做了「部分1」「部分2」「合併部分」三包，照片 EXIF、Immich-Go 旁檔 geoData 全都有經緯度。
- 結論：有限存取不影響位置，客人挑哪些都一樣。不用提示。
- 14c（versionCode 26，commit 2020eb5）：補宣告 READ_MEDIA_VISUAL_USER_SELECTED；只有「部分照片＋手機真的沒給位置權限」才顯示白話提示，有給就照常「已允許」（14c 真機選有限存取 → 顯示「已允許」）。測試 139 條全過。這個提示是保險，目前實機不會出現。

## 2a. Immich 地圖 ✓
- 兩張測試照片用 API 匯入 07 的 Immich：exifInfo 25.0478/121.5319（Taipei）、24.1477/120.6736（Taichung），timeZone Asia/Taipei，/api/map/markers 有兩個點。查完已永久刪除（再查回 404）。

## 2b. 合併中收掉畫面、下次打開跳結果：真機尚未測（待 99）

---

# themetest14d（07，2026-12-13）：99 定案的設計，交件

## 99 定案（12/13）
設計用意：客人一個字都不讀，按最少步驟（裝好 → 手機詢問按一次，選哪個都行 → 選照片 → 建立 ZIP → 存／分享），照片進 Immich 時間、地點就是對的。
1. 圖知設定跟手機權限脫鉤：第一次手機詢問按什麼，都不改圖知的設定；打包時才看手機有沒有給，之後給了下一包自動帶地點。
2. 安裝時的詢問客人都可以選；要取消，客人進 App 自己去設定頁取消。
3. 「照片帶位置」「支援 Immich-Go」兩個設定預設都打勾，不會跑到終點才發現少了東西。
4. 在意隱私的客人自己取消「照片帶位置」：照片不給 GPS（只拿掉位置欄位，不重新壓縮）。

## 程式（14d，versionCode 27，App 身分 .themetest14d）
- 只改上面 1、3 兩點的行為；畫面文字改了 DENIED_STATUS、PARTIAL_STATUS 兩句（原寫「維持 14c 原樣」有誤，見檔末補列）。
- 測試 139 條全過（4 條改成新規則：拒絕後設定仍打勾、之後給權限自動帶地點、Immich-Go 預設打勾且取消會記住、設定頁開關跟權限脫鉤）。

## 給 01 和美術團隊的建議（99：只給建議，不由 07 改）
- 客人不看說明：畫面字越少越好，不教「去哪裡改」，只講結果。
- 「這包不帶地點」不準：一包 1～100 張，有些照片本來就沒地點；只在手機沒給權限時講「照片不帶拍攝地點」，有給就不必顯示。
- 第一次打開沒給權限時，跳視窗叫客人去手機設定，可考慮拿掉。
- 設定頁兩段說明（照片帶位置 3 行、Immich-Go 5 行）可大幅縮短。
- 合併 ZIP 存完視窗不關、像定格：99 還在用，先不改。

## 還沒驗
- 合併中收掉畫面、下次打開跳結果（真機）。

---

# 交件規則與 14d 文字改動補列（07，2026-12-13，01 1406 指示）

## 規則
以後交件只要改到客人看得到的文字，就逐條列出「原句→新句」。

## 14d（commit de2672b）改了兩句（PhotoLocation.java）
文字先不動，等 99 和美術定案。

1. DENIED_STATUS
   - 原句：沒有允許：照片不帶拍攝地點。要帶的話，到設定頁打開「照片帶位置」。
   - 新句：手機沒有給照片位置：照片照常整理，只是不帶拍攝地點。要帶地點：到手機「設定」→「應用程式」→ 圖知 →「權限」，打開「相片和影片」。
2. PARTIAL_STATUS
   - 原句：你選了「只允許部分照片」：這樣手機不給拍攝地點，照片不帶地點進 Immich（其他功能照常）。要帶地點：到設定頁打開「照片帶位置」，手機詢問時選「全部允許」。
   - 新句：你選了「只允許部分照片」，手機沒有給照片位置：照片照常整理，只是不帶拍攝地點。要帶地點：到手機「設定」→「應用程式」→ 圖知 →「權限」→「相片和影片」選「全部允許」。

## 真機補驗：不做（99，12/13）
合併到一半切去別的 App 的補驗，99 決定不測：「客戶有發生問題，我們再來修改系統」。這項沒有真機驗證；「畫面被系統收掉」的情況也一樣。

---

# immich-go 8 小時時差重測：正常（07，2026-12-13）
- 取代前面「時區造成的時間差」的舊紀錄（當時無 EXIF 照片晚 8 小時）。
- 條件：immich-go 0.32.0、Immich 3.4.2、台北時區電腦、`upload from-google-photos`，沒加 `--time-zone`。
- 測試 ZIP 照 14d 旁檔格式在電腦上做（不是手機匯出）：無內嵌時間、有 EXIF 時間各一張，旁檔 timestamp 1796175000。
- 結果：兩張在 Immich 都是台北 2026-12-02 09:30（UTC 01:30），40 秒後再查沒變。App 不用改。
- 舊紀錄為何晚 8 小時沒有查。測試資料已刪。

---

# themetest15（07，2026-12-13）：圖知命名調整（01 2003 交辦，99 定案）

versionCode 28，App 身分 .themetest15（名稱「圖知 測試15」），簽章同前版。APK 在 99 雲端「07測試檔」tuzhi-themetest15-debug.apk。license 關閉、release versionCode 12 未動。

## 做了什麼
- 取名只在「確認清單並取名」視窗（新檔 NameDialog.java），建立 ZIP、合併共用；名字只用這一次，不存進手機；設定頁拿掉名稱列（設定頁其他部分沒有改版）。
- 相簿名控制 ZIP、資料夾、PDF、JSON、Immich 相簿；照片名只控制照片檔名、旁檔 title。沒取名＝「圖知」。
- ＋年月只加在照片檔名；第 4 層（檔案修改時間）與沒時間的不加。
- 包的 JSON 加 photo_name_prefix、photo_name_with_month，每張加 name_has_month；合併時任一包有年月就全部加（沒有真正拍攝時間的照片仍不加）。
- 合併清單按「取消」保留已選 ZIP。

## 驗證
單元測試 143 條全過（新增 NamingRulesTest 與「ZIP 保留」1 條）。其中一次完整執行 Themetest14Test.mergeFinishingAfterActivityDestroyedIsShownByNewActivity 失敗，之後單獨 3 次、完整 2 次都過，原因未查明。真機尚未測。

## 請 01／99 決定
1. 合併清單「取消」保留 ZIP 後，**選錯的 ZIP 沒有辦法拿掉**（只能把圖知整個關掉）。需要一個「清除重選」之類的按鈕，文字未定，07 沒有自己加。
2. 合併視窗打開時還沒讀包的內容：檔名範例的年月用本月示意；沒勾「＋年月」但來源包有年月時，結果仍會加（規則 7），範例看不出來。
3. 與設計圖的差異：鎖住的照片欄沒有鎖頭圖示。

## 客人看得到的文字改動（原句→新句）
- 視窗標題：確認最終照片清單 → 確認清單並取名（合併也用這個視窗，原本合併沒有）
- 即將依拍攝時間整理 N 張照片。 → （刪除，照設計圖）
- 原始照片不會被刪除或修改。請確認清單後再繼續。 → （刪除，照設計圖）
- 按鈕：確認並整理 → 建立
- 設定頁欄位提示：照片統一名稱（例如：日本之旅） → （整列刪除）
- 新增：相簿名稱、照片名稱、＋年月、相同名稱、照片檔名、輸入欄灰字「圖知」
- 沒取名的名字：圖知_拍攝日期 → 圖知
- App 名稱：圖知 測試14d → 圖知 測試15
- ZIP 內 README：「原始照片副本（相簿名_001.jpg…）」→「原始照片副本（照片名_001.jpg…，有年月時 照片名_年月_001.jpg…）」
- ZIP 內 README：「命名：照片檔名是「相簿名稱_序號.副檔名」，序號依…」→「命名：照片檔名是「照片名稱_序號.副檔名」，選了「＋年月」時是「照片名稱_年月_序號.副檔名」（沒有拍攝時間的照片不加年月），序號依…」

---

# themetest16（07-08，2026-12-13）：01 2133 交辦三項

versionCode 29，App 身分 .themetest16（名稱「圖知 測試16」），簽章同前版，全新安裝。APK：99 雲端「07測試檔」tuzhi-themetest16-debug.apk。license 關閉、release versionCode 12 未動。

## 做了什麼
1. 合併清單每一列加「移除」：只拿掉那一個 ZIP，清單重畫（剩 1 個時回到只能「再加一個」）；全部拿掉就關視窗，下次按「合併相簿」直接開選檔器。沒有加「清除重選」。清單原本超過 12 個只列 12 個、其餘寫「…還有 N 個」，為了每一個都能移除，改成全部列出、可捲動。
2. 合併的取名視窗勾「＋年月」時，範例固定顯示「圖知_年月_001.jpg」（名字照輸入，年月寫「年月」兩字），不再用當月日期。建立 ZIP 的取名視窗不變（仍用第 001 張真正的年月）。
3. 主畫面提示的「照片名稱」改成「原始檔名」。

## 驗證
- debug 單元測試：145 條全過（新增 2 條：移除只拿掉選錯的那一個、合併範例顯示「年月」）。
- release 單元測試：145 條全過。
- 01 說的 release「Themetest14Test 1 條失敗」：07 沒能重現。完整 release 1 次、只跑 Themetest14Test 的 release 4 次都過。這條在 themetest15 也出現過一次（mergeFinishingAfterActivityDestroyedIsShownByNewActivity），原因未查明；請 01 提供失敗訊息（哪一行斷言），再查。
- 真機尚未測。
- 編譯注意：這台的 Java 21 只有執行環境、沒有編譯器，要 `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64` 才編得過。

## 客人看得到的文字改動（原句→新句）
- 主畫面提示：「選取照片後逐張檢視；照片名稱與排除狀態分開管理。照片原檔不會被修改。」→「選取照片後逐張檢視；原始檔名與排除狀態分開管理。照片原檔不會被修改。」（「原始檔名」是 07 提議的用詞）
- 合併清單：新增每列按鈕「移除」；刪除「…還有 N 個」（現在全部列出）。
- 合併取名視窗範例（勾＋年月）：「照片檔名　圖知_202612_001.jpg」（當月）→「照片檔名　圖知_年月_001.jpg」
- App 名稱：圖知 測試15 → 圖知 測試16

## themetest16 補充（07-08，2026-12-13，01 2213 交辦）
- 01 確認「原始檔名」可以。
- 修正（只影響正式版）：正式版第一次打開時，開機的自動檢查更新結果會把狀態列的位置說明蓋掉（有網路變「App 已開啟；目前已是最新版本。」、沒網路變「目前無法連線檢查更新，App 可繼續使用。」）。改成：狀態列還是位置說明時，自動檢查沒有新版（已是最新或連不上）就不寫狀態列；有新版照樣跳「發現新版本」。手動按檢查更新不變。
- 07 先前 release 測試會過，是因為檢查狀態列時更新結果還沒回來（看網路快慢）。測試改成等開機的檢查更新結束再看說明，跟網路快慢無關。拿掉修正時，07 這邊也重現 01 的失敗（「App 已開啟；目前已是最新版本。」）。
- 實跑結果：debug 145 條、release 145 條，全過（同一次 `--rerun-tasks` 執行）。
- 測試版 APK 不換：debug 版本來就不檢查更新，行為沒有變，99 繼續用雲端的 themetest16 真機測即可。
- 客人看得到的文字改動：無（只是不再在第一次打開時蓋掉既有的說明）。

## themetest16 模擬器驗收（07-08，2026-12-14）
07 上的通用 Android 14 模擬器（Pixel 5 尺寸、繁中，非小米），裝雲端那份 tuzhi-themetest16-debug.apk（全新安裝），照 99 的清單測：
1. 應用程式資訊名稱「圖知 測試16」：過。
2. 合併選 13 個 ZIP：13 個全部列出、可往下捲、每列都有「移除」；移除「相簿07」只少那一個（剩 12 個）；之後一個個移除，剩 1 個時變「至少要 2 個才能合併」，最後一個移除後視窗自己關：過。
3. 合併取名視窗勾「＋年月」：範例「照片檔名　圖知_年月_001.jpg」（沒勾時「圖知_001.jpg」）：過。
4. 主畫面提示「選取照片後逐張檢視；原始檔名與排除狀態分開管理。照片原檔不會被修改。」：過。
- 測試用 ZIP 是 07 在電腦上做的簡單 ZIP（每包 1 張照片），這輪沒有實際按「建立」合併。
- 模擬器的系統 UI 曾跳一次「沒有回應」（07 記憶體吃緊），按「等候」即恢復，跟圖知無關。
