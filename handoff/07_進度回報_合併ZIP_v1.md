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
