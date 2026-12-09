# 07 交接：圖知「合併 ZIP v1」

- 寫於：2026-12-09（台北時間），總管（01）
- 分支：`tuzhi-latest-for-07`（從 main 分出；main 沒動）
- 原始碼：本分支 `android_app/` ＝ 圖知最新版 **themetest5**（2026-12-08 01:18 完工）

---

## 1. 背景（當作第一次看）

- 圖知是 Android 照片打包 App：使用者選照片 → 產出一本「相簿」ZIP，裡面有原照片（`originals/`）、PDF、JSON、README。原照片不會被修改。
- 圖知最早由 02 Codex 做；近期由技術長在總管電腦的副本上做後續（themetest1～5）。
- 最新版是**主題測試版**：debug 組態加了 `applicationIdSuffix '.themetest'`，套件名 `tw.ai_lab.screenshotbatch.themetest`，App 名稱「圖知 主題測試」，可和正式圖知並存安裝。versionName `0.1.11-beta12-themetest5`，debug versionCode 16。
- 已完成的前置步驟：
  - 第 1 步（themetest4）：相簿名稱、JSON 補欄位、ZIP 內照片 STORED。
  - 第 2 步（themetest5）：PDF 改自寫（照片 JPEG q90、頁尾 4 倍點陣）、完成提示改用相簿名、快取清理。
- 第 3 步就是這次的「合併 ZIP v1」。

## 2. 建置

需求：JDK 17、Android SDK Platform 36＋Build Tools 36、Gradle 8.13（用專案內 gradlew）。

```
git clone -b tuzhi-latest-for-07 https://github.com/work597066/photo-batch-app-releases.git
cd photo-batch-app-releases/android_app
sh gradlew :app:assembleDebug
```

APK 在 `app/build/outputs/apk/debug/`。

**⚠️ 缺一個建置依賴：** `android_app/settings.gradle` 引入共用模組 `../../app-modules/api`（`:app-modules-api`，Kotlin 介面草案 7 個檔，沒有網址、金鑰）。依規定這份共用模組原始碼沒有放上 GitHub，所以照上面 clone 會在 Gradle 設定階段失敗。處理方式請等 99 決定；不要自己改 settings.gradle 繞過。

`local.properties` 沒有上傳。需要時自己建一行 `sdk.dir=<你的 Android SDK 路徑>`。

## 3. 現況（themetest5 已經有的東西，合併要沿用）

- 相簿名稱規則（`AlbumName.java`）：用使用者在「照片統一名稱」填的名字；清掉檔名禁用字元、最多 20 字；沒填 → `圖知_yyyyMMdd`（第一張拍攝日；都沒時間用打包當天）。
- 檔名：ZIP、ZIP 頂層資料夾、PDF、JSON 都只用相簿名稱，**不加日期、不加序號**。照片＝`名稱_001.副檔名`（副檔名保留原寫法；1000 張起 4 位）。
- 日期範圍、張數：放在 JSON（`date_range`、`photo_count`）。PDF 封面目前**沒有**，還沒定稿。
- ZIP：照片 STORED（不壓縮，與原檔逐位元組相同）；PDF／JSON／README DEFLATED。先寫 `.part`，完成才改名。
- JSON 已有（第 1 步新增）：根層 `format_version`(2)、`package_type`("tuzhi_album")、`album_name`、`album_name_is_default`、`photo_count`、`undated_count`、`date_range{first,last}`、`set_id`(UUID)、`merged_from`([])、`photo_number_digits`、`time_zone`、`app_version`；每張 `sha256`、`capture_time_local`（不含時區偏移，可直接字串排序）、`time_source_layer`、`origin_set_id`、`origin_file_name` 等。
- 拍攝時間四層：EXIF → 檔名 → MediaStore → 最後修改；都沒有的排最後，保持原順序。
- 快取清理：完成的舊包超過 24 小時才刪、最近一包永遠保留；半成品超過 1 小時才刪。

## 4. 要做：合併 ZIP v1

**目的：** 使用者可以把多個圖知 ZIP（例如日本之旅每天一包）合成一本「日本之旅」。99 說過，合併做不到，這個產品可能夭折。

**已定的規則（99 定）：**
1. 合併後的 ZIP、內層資料夾、PDF、JSON 檔名＝使用者給的名字（沒給就 `圖知_YYYYMMDD`），不加日期、不加序號。
2. 日期範圍、張數放在內容裡（JSON；PDF 封面待定）。
3. 去重：用每個 ZIP 的 JSON 裡的指紋（sha256）；sha256 完全相同才算重複。
4. 重新依拍攝時間排序（用 JSON 的牆上時間，不做時區換算）。
5. 原照片保持 STORED、不壓縮、與原檔相同。
6. 手機儲存同名 ZIP 時可能自動加「(1)」——99 已接受。

**v1 範圍（技術長評估的最小第一版）：**
1. 只認新格式的圖知 ZIP：有 JSON、`package_type` = "tuzhi_album"。不是的 → 拒絕並說明「這個包不是新格式，這版先不合併」，不硬猜。
2. 多選 ZIP；選擇器不給多選時，用「再加一個」一個一個加。
3. 串流解開到暫存，邊寫邊算 sha256，和 JSON 比對。JSON 和實際檔案不符 → 以實際檔案為準並提示；JSON 有列但檔案不在 → 略過並提示。
4. 依 `capture_time_local` 重排，重新編號。沒時間的排最後。
5. sha256 去重（留一張），結果寫「已略過 N 張完全相同的照片」。
6. 重做 PDF 與 JSON，另存新 ZIP；**原本的包完全不動**。新 JSON：新的 `set_id`，`merged_from` 寫來源包的 `set_id` 等資訊（不放檔案路徑）。
7. 冪等：同一個已合併的包再合一次，結果內容不變、不重複。
8. 安全：ZIP 內路徑一律只取檔名最後一段（防 Zip Slip）；JSON 解析失敗當「不是圖知包」。
9. 空間：開始前估算（約 2.5～3 倍輸入大小），不夠先講清楚。全程可取消，取消就清乾淨。

**理想／退一步：**
| 項目 | 理想 | 退一步 |
|---|---|---|
| 選多個 ZIP | 系統選擇器多選 | 「再加一個」逐個加 |
| 空間不足 | 動手前估算並提示 | 失敗時明講「空間不足」 |
| 沒時間的照片 | 排最後，JSON 標記 | 結果頁寫「有 N 張沒有拍攝時間」 |
| 疑似重複（時間＋寬高相同但 sha 不同） | 只提示，不自動刪 | v1 不做 |
| 中途被殺 | 進度記錄可續做 | 不做續做，重來；合併時保持螢幕 |
| 合併結果太大 | 自動拆成獨立檔「(1／3)」，各自可開 | 不拆，超過先擋下請使用者分兩次 |

**不做（之後版本）：** 舊格式／沒 JSON 的圖知 ZIP（v2）；一般 ZIP（v3）；自動拆分（v2.5）。

**已知問題（技術長評估）：**
- 評估時（12/07）最大風險是 PDF 大張數會爆大小和記憶體。themetest5 已改自寫 PDF，桌面 300 張：PDF 368 MB（雜訊假圖）、記憶體不隨張數增加。**Redmi 實機還沒驗證。**
- 照片原檔不壓縮，合併後的包可能上 GB。LINE 傳檔上限官方沒公布，要實測。
- 不同手機時區設定不同時，牆上時間排序最多差數小時；只能提示，不自動修。
- 選擇器多選上限：HyperOS 3 寫最多 100 個；使用者的 Redmi 是 HyperOS 2，不確定，需實機。

## 5. 不可以改

- **畫面**：主畫面、設定頁（「照片統一名稱」欄位）、版面、文字——99 還在想，未定。不要動。
- **合併的入口和結果頁畫面也未定。** v1 先做合併核心（讀包、比對、去重、排序、重做 PDF／JSON、寫新 ZIP）和單元測試；要不要加畫面、加在哪，等 99 定。
- PDF 封面：沒有定稿，不要新增。
- 主題／橫幅測試碼、`.themetest` 後綴：保留原樣。
- 原照片 STORED、與原檔相同：不能改成壓縮。
- 已有的相簿名稱規則、JSON 既有欄位：不改、不刪（可新增欄位）。

## 6. 驗收

- debug APK 建得起來，套件名 `tw.ai_lab.screenshotbatch.themetest`，可和正式圖知並存安裝。versionCode 要比 16 高才能覆蓋 themetest5。
- 單元測試全過（themetest5 時是 75 條），另加合併測試：
  1. 兩包不同照片 → 依拍攝時間交錯排序、重新編號。
  2. 兩包有同一張（sha256 相同）→ 只留一張。
  3. 合併後再合併同一包 → 張數不變。
  4. 不是圖知的 ZIP／壞 JSON → 拒絕並說明。
  5. 合併後照片 STORED，sha256 與來源包相同。
  6. 原本的包沒被改。
  7. 檔名＝使用者給的名字，不加日期序號；JSON 有日期範圍、張數、`merged_from`。
- 回報：做了什麼、測試結果、卡在哪、需要 99 決定的事。

## 7. 規矩

- 只在 `tuzhi-latest-for-07` 或自己的分支工作。不合併到 main、不開 PR（除非 99 說）。
- 不發布、不出 release、不改 `update.json`。
- AGENTS.md 只看不改（99 自己負責整理）。
- 金鑰、密碼、token 不放 GitHub、不放聊天。
- 進度回報在 Notion 任務卡，或回報 99。方向由 99 和總管定，07 負責安裝。
