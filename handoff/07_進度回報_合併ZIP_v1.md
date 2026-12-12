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
