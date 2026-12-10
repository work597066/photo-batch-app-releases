# 抓圖「白車的禮物」程式改良規格（交 Grok Bot 開發APP技術長實作）

文件來源：03 Claude Code，2026-12-02。依據：Notion 卡 SMARTGIFT-20261201 第 4 節 Redmi 試航觀察。
抓圖原始碼在技術長電腦上，不在本 repo；本文件只定規格與驗收方式，程式碼範例為示意（Kotlin），名稱請依現有程式調整。
不得寫入程式碼、commit 或訊息的東西：伺服器網址、權杖、簽章金鑰與密碼。

---

## 一、提示音：說明文字與預設值由同一個設定產生

**問題**：設定頁說明寫「預設關閉」，白車版實際「預設開啟」。原因推測是說明文字寫死在字串裡，預設值另在品牌設定，兩處各改各的。

**規則**：預設值只存一處；說明文字從它算出來，不再寫死「開／關」。

```kotlin
// 1) 唯一來源：品牌設定（沒有品牌包時用內建值）
data class BrandConfig(
    val code: String = "default",
    val displayName: String? = null,
    val albumName: String? = null,
    val soundDefaultOn: Boolean = false,   // 白車包設 true
)

// 2) 讀取設定值時，用同一個欄位當預設
val soundOn = prefs.getBoolean(KEY_SOUND, brand.soundDefaultOn)

// 3) 說明文字由同一個欄位產生
// strings.xml：<string name="sound_hint">截圖提示音（預設%1$s）</string>
//              <string name="state_on">開啟</string> <string name="state_off">關閉</string>
val hint = getString(R.string.sound_hint,
    getString(if (brand.soundDefaultOn) R.string.state_on else R.string.state_off))
```

**驗收（單元測試，JVM 即可）**：

| 情況 | 期望預設值 | 期望說明文字 |
| --- | --- | --- |
| 沒有品牌包 | 關 | 「預設關閉」 |
| 白車包（soundDefaultOn=true） | 開 | 「預設開啟」 |
| 品牌包缺這個欄位 | 關 | 「預設關閉」 |

另加一條：在原始碼中搜尋「預設關閉」「預設開啟」，只能出現在測試裡，不可出現在畫面字串（防止再寫死）。

---

## 二、交件前自動檢查（已做好：`tools/release-check/check_apk.py`）

**目的**：步驟 15 的教訓「交件前先驗是正確那艘船」。把人工確認改成機器對照，不符就擋下。

**做法**：每次交件準備一份「交件單」JSON（範本 `expect/smart_gift.example.json`），執行：

```
python3 tools/release-check/check_apk.py <APK> tools/release-check/expect/<交件單>.json
```

輸出一張「期望／實際／結果」對照表；全部通過才可交件（結束代碼 0），任一項不符結束代碼 1。

| 檢查項目 | 讀哪裡 | 對應的錯誤 |
| --- | --- | --- |
| 套件名稱、版號、版名 | APK 內 AndroidManifest | 拿錯版本、debug 版 |
| 簽章憑證 SHA-256 | APK 簽章區塊（v2/v3，或 v1） | 換錯金鑰，裝不上手機上的舊版 |
| 不可帶入的類別（如 license、trial、activat） | classes*.dex | 誤帶授權模組（步驟 15） |
| 品牌、flavor、授權模組旗標、提示音預設 | `assets/release-info.properties` | 品牌包或 flavor 用錯 |

**技術長要補的一件事**：建置時把建置資訊寫進 APK，供檢查讀取（不含任何秘密）：

```kotlin
// app/build.gradle.kts（示意）：每個 variant 產生 assets/release-info.properties
// 內容：brand=<modules.brand>  flavor=<flavor 名>  licenseModule=<true/false>
//       soundDefaultOn=<品牌包值>  versionName=<版名>
```

**可選**：包成 Gradle task `verifyRelease`，在 `assembleRelease` 之後自動執行；Python 不方便時，可照同樣的檢查項目改寫成 Kotlin。

**已驗證（本 repo 現有 APK）**：

| APK | 結果 |
| --- | --- |
| PhotoBatch-0.1.11-beta12.apk（正式版） | 6 項全部通過 |
| PhotoBatch-0.1.10-beta11-debug.apk（拿錯船） | 4 項不符：套件名 .debug、版號、版名、簽章，被擋下 |
| 假 APK：塞入 LicenseModule 類別、flavor=trial | 授權類別與 flavor 皆被抓到 |

測試：`python3 -m unittest -v tools/release-check/test_check_apk.py`（5 項全過）。

---

## 三、品牌包維持「只是一個資料夾」＋預留美術自動產圖接點

**原則**：新增一個品牌 = 新增 `app-modules/brands/<代號>/` 一個資料夾，`modules.properties` 改一行 `modules.brand=<代號>`。不改任何 Kotlin 程式。沒有品牌包時，App 與原本相同。

**資料夾固定結構**（檔名就是接點，美術產圖程式只要輸出這些檔案）：

```
app-modules/brands/smart_gift/
├── brand.json              # 文字設定（下表），程式只讀這份
├── icon/launcher_light.png # 1024×1024 桌面捷徑（淺）
├── icon/launcher_dark.png  # 1024×1024 桌面捷徑（深）
├── icon/monochrome.png     # 1024×1024 單色圖示（Android 13 主題圖示）
├── badge/badge_40dp.png    # 頂列徽章，160×160（4x），透明底
├── splash/splash.png       # 開場畫面（預留，沒有就不顯示）
├── sound/shot.ogg          # 拍照提示音
├── sound/record.ogg        # 錄影提示音
└── art-source/             # 美術原始素材（去背車圖等），不打進 APK
```

`brand.json` 欄位：

| 欄位 | 例 | 沒填時 |
| --- | --- | --- |
| `schemaVersion` | 1 | 必填 |
| `code` | smart_gift | 必填，要等於資料夾名 |
| `displayName` | 白車的禮物 | 顯示 App 原名 |
| `albumName` | 白車的禮物 | 用原本相簿名 |
| `soundDefaultOn` | true | false |
| `assets` | `{"launcherLight": "icon/launcher_light.png", ...}` | 用上面固定路徑 |

**美術自動產圖接點**：美術端的產圖程式（之後另一條討論串做）只要：
1. 讀 `art-source/` 的去背素材；
2. 依上面的尺寸輸出到固定路徑；
3. 跑一個品牌包檢查（尺寸、透明底、檔案是否齊全、`brand.json` 格式），通過才交給技術長。

程式這邊不需要知道圖是人畫的還是程式產的。品牌包檢查可沿用本資料夾的做法，再加一支 `check_brand_pack.py`（等美術素材到位後做）。

---

## 交件流程（建議順序）

1. 技術長改好一、二、三，於自己電腦跑單元測試。
2. 建置 APK → 跑 `check_apk.py` 對照交件單 → 對照表貼回 Notion 工作卡。
3. 全部通過才交給 tsai 實機測試；發版前仍先問 tsai。
