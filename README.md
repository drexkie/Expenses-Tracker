# Moxie Ledger — Offline Android Expense Tracker (₱)

**Moxie Ledger** is a free, open-source, **offline-first Android expense tracker** and daily budget app built for **Philippine Pesos (₱)** using **Kotlin**, **Jetpack Compose (Material 3)**, and **Room**. No ads, no account required, and your data stays privately on your phone.

[![Build & Release APK](https://github.com/drexkie/Expenses-Tracker/actions/workflows/build.yml/badge.svg)](https://github.com/drexkie/Expenses-Tracker/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/drexkie/Expenses-Tracker)](https://github.com/drexkie/Expenses-Tracker/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)

🌐 **Website:** https://drexkie.github.io/Expenses-Tracker/

## Download & Install (APK)

1. Go to the **[Latest Release](https://github.com/drexkie/Expenses-Tracker/releases/latest)** page and download **`Expense-Tracker.apk`** (~2 MB).
2. Open the downloaded file on your Android phone (enable *Install unknown apps* if prompted).
3. Future updates can be installed directly inside the app via **Settings → Check for Updates**.

## Screenshots

| Home Screen | Spending Charts | Settings & Backup |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.jpg" alt="Moxie Ledger Android expense tracker home screen" width="230"> | <img src="docs/screenshots/charts.jpg" alt="Moxie Ledger donut, pie, and bar spending charts" width="230"> | <img src="docs/screenshots/settings.jpg" alt="Moxie Ledger settings, backup, and support menu" width="230"> |

## Features

- **100% Free & Offline:** Works without an internet connection, login, subscription, or ads.
- **Balance & Cash-In Tracking:** Log daily expenses and cash additions with live balance updates in Philippine Pesos (**₱**).
- **Net Period Totals:** Instant color-coded totals for **Today**, **This Week** (Monday rollover), and **This Month** (green for net added, red for net deduction, neutral for `₱0.00`).
- **Smart Auto-Categorization:** Detects `Food`, `Fare`, `Bills`, `Shopping`, `Load`, and `Others` using whole-word **English & Filipino** keywords, and remembers your custom rules.
- **Spending Summary Charts:** Switch between interactive **Donut**, **Pie**, and **Bar** charts (with automatic `Cash In` preview when no expenses are logged yet) plus Cash In, Spent, and Net totals.
- **Search & Filters:** Live search by item or category, category filter chips, month picker, and exact-date picker.
- **Daily Auto-Deduction:** Optional recurring daily deduction that automatically catches up across missed days.
- **10:00 PM Daily Review:** Scheduled WorkManager notification summarizing daily spending, cash added, and remaining balance.
- **Backup, Restore & Export:** Export/import full **JSON** backups, export **CSV** for Excel or Google Sheets, or share plain-text summaries.
- **In-App APK Updater:** Checks GitHub Releases via semantic versioning, downloads signed APKs with live progress, and launches the installer.
- **Dark & Light Themes:** Material 3 theme toggle with matching splash screen and full-bleed adaptive icon.
- **Built-In Support Options:** Optional donation links and saveable/shareable Philippines InstaPay QR codes under **Settings**.
- **Fast & Lightweight:** Local SQLite database via Room, off-main-thread filtering, and R8 shrinking.

## Requirements & Tech Stack

- **Android:** 8.0 Oreo (`minSdk 26`) or higher — targets Android 15 (`targetSdk 35`)
- **Language & UI:** Kotlin `2.0.21`, Jetpack Compose, Material 3
- **Architecture & Storage:** Room `2.6.1` (KSP), ViewModel + StateFlow
- **Background & Network:** WorkManager `2.10.0`, OkHttp `4.12.0`
- **Build System:** Gradle `8.11.1`, Android Gradle Plugin `8.7.3`, JDK 17

## Project Structure

```text
Expenses-Tracker/
├── .github/workflows/
│   └── build.yml                   # Automated signed APK build & GitHub Release CI
├── docs/                           # GitHub Pages website (SEO landing page)
│   ├── index.html
│   ├── robots.txt
│   ├── sitemap.xml
│   └── screenshots/                # App screenshots (home, charts, settings)
├── app/
│   ├── build.gradle.kts            # App dependencies, R8 shrinking & signing config
│   ├── proguard-rules.pro          # Keep rules for Room, OkHttp, Gson & Compose
│   └── src/main/
│       ├── AndroidManifest.xml     # App permissions, theme & FileProvider config
│       ├── java/com/andrex/expensetracker/
│       │   ├── MainActivity.kt         # App entry point & main screen layout
│       │   ├── ExpenseViewModel.kt     # StateFlow UI state, Room migration & filtering
│       │   ├── ExpenseDatabase.kt      # Room entities, DAO & database instance
│       │   ├── TrackerLogic.kt         # Categorization, rollover, net totals & backups
│       │   ├── TrackerComponents.kt    # Reusable Material 3 cards, chips & rows
│       │   ├── TrackerDialogs.kt       # Add/edit entry, date picker & update dialogs
│       │   ├── SummaryDialog.kt        # Canvas Donut, Pie & Bar summary charts
│       │   ├── SettingsDialog.kt       # Preferences, theme, backup, support & reset
│       │   ├── SupportDialog.kt        # Donation links & GCash/MariBank QR viewer
│       │   ├── BackupLaunchers.kt      # JSON backup/restore & CSV export launchers
│       │   ├── DailyReviewWorker.kt    # 10:00 PM daily notification worker
│       │   ├── UpdateManager.kt        # GitHub Releases check & atomic APK downloader
│       │   ├── DataModels.kt           # Legacy data models (reference/migration)
│       │   └── StorageManager.kt       # Legacy SharedPreferences helper (reference)
│       └── res/
│           ├── drawable/               # Adaptive icon foreground & InstaPay QR images
│           ├── mipmap-anydpi-v26/      # Adaptive launcher icon configs
│           ├── values/                 # Icon background color & Material 3 themes
│           └── xml/file_paths.xml      # FileProvider cache path for APK/QR sharing
├── build.gradle.kts                # Root Gradle plugins
├── gradle.properties               # Gradle & JVM settings
├── settings.gradle.kts             # Project module & repository configuration
├── LICENSE                         # GNU GPL v3.0 license
└── README.md
```

## Building from Source

```bash
git clone https://github.com/drexkie/Expenses-Tracker.git
cd Expenses-Tracker
gradle assembleDebug
```

Automated signed release APKs are built via GitHub Actions (`.github/workflows/build.yml`) using repository secrets: `KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, and `SIGNING_KEY_PASSWORD`.

## Support Development

**Moxie Ledger** is 100% free with no locked features. Optional donations help cover the **Google Play Store** registration fee and future updates—thank you!

- **Ko-fi:** https://ko-fi.com/drexsouiey
- **Buy Me a Coffee:** https://buymeacoffee.com/drexsouiey
- **PayPal:** https://www.paypal.me/AndrexJudeJDagolsapo

<details>
<summary><strong>Philippines QR Codes (GCash / MariBank — InstaPay)</strong></summary>

<br>

| GCash | MariBank |
| :---: | :---: |
| <img src="app/src/main/res/drawable/qr_gcash.jpg" alt="GCash InstaPay QR code" width="220"> | <img src="app/src/main/res/drawable/qr_maribank.jpg" alt="MariBank InstaPay QR code" width="220"> |

</details>

## Frequently Asked Questions

**Does Moxie Ledger work offline?**
Yes. All entries are stored locally on your device using Android's Room (SQLite) database. Internet is only used if you manually check for updates or open a support link.

**Is it safe and private?**
Yes. There are no accounts, ads, cloud servers, or analytics trackers. You can export your data anytime to JSON or CSV.

**Why does Android warn me when installing the APK?**
Because Moxie Ledger is currently distributed directly from GitHub Releases while funding its upcoming Google Play Store release. Every release APK is built automatically from this public source code via GitHub Actions.

## License

This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see the [LICENSE](LICENSE) file for details.
