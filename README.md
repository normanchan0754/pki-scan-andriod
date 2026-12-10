# Norman PKI Scanner — Android 原生版

由 Zalo Mini App 版（[pki-scan-tool](https://github.com/normanchan0754/pki-scan-tool)）改寫的純 Android App，**不依賴 Zalo**。
技術：Kotlin + Jetpack Compose + Google Code Scanner（ML Kit）。

## 功能（與 Zalo 版相同）
- 紅色「+」連續掃描 QR / 條碼，掃描間隔可在設定調整（預設 800 ms）
- 依部門設定解析：`splitChar`、`specialChar`、`Key Position`、`QTY Position`、`Info`、`deleteDuplicates`、`scantype`
- 分享：短按以文字分享（Android 分享選單），長按以 CSV（multipart/form-data）上傳到部門設定的 `SERVER`
  - 欄位：`file`、`DeptId`、`userId`、`process`；標頭 `Authorization: Bearer <API Key>`
  - 伺服器回傳 `download_url` / `url` 時自動以瀏覽器開啟
- 設定頁：從遠端 URL 載入部門 JSON，或掃描 QR Code 載入（支援 `depts + common` 與 `barcodeDept` 兩種格式）
- 介面語言：英文、繁體中文、越南文（跟隨系統語言）
- 資料保存在本機（SharedPreferences），關閉 App 不會遺失

## 與 Zalo 版的差異
| Zalo 版 | Android 版 |
|---|---|
| `zmp-sdk scanQRCode` | Google Code Scanner（不需相機權限，需 Google Play 服務） |
| `getStorage / setStorage` | SharedPreferences |
| `openShareSheet` | Android 分享選單 |
| `downloadFile` | 以瀏覽器開啟下載連結 |
| 程式碼內建預設 API Key | **已移除**，改由使用者在設定頁輸入 |
| LZ-String 壓縮的 QR 設定 | 暫不支援（只接受純 JSON） |

## 建置
1. 用 Android Studio（Koala 或更新版本）開啟此資料夾。
2. 第一次開啟時 Android Studio 會自動下載 Gradle 8.7 及相依套件；若提示缺少 Gradle Wrapper，選擇「Use Gradle wrapper」或在終端機執行 `gradle wrapper`。
3. 連接手機後按 ▶ Run，或選 **Build → Build APK(s)** 產生 APK。

需求：minSdk 24（Android 7.0）、JDK 17。
