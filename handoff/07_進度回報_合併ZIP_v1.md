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
