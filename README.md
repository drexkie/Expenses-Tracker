# Moxie Ledger — Offline Android Expense Tracker (₱)

**Moxie Ledger** is a free, open-source, **offline-first Android expense tracker** and daily budget app built for **Philippine Pesos (₱)** using **Kotlin**, **Jetpack Compose (Material 3)**, and **Room**. No ads, no account required, and your data stays privately on your phone.

[![Build & Release APK](https://github.com/drexkie/Expenses-Tracker/actions/workflows/build.yml/badge.svg)](https://github.com/drexkie/Expenses-Tracker/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/drexkie/Expenses-Tracker)](https://github.com/drexkie/Expenses-Tracker/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)

🌐 **Website:** https://drexkie.github.io/Expenses-Tracker/

## Download & Install (APK)

1. Go to the **[Latest Release](https://github.com/drexkie/Expenses-Tracker/releases/latest)** page and download **`Moxie-Ledger.apk`** (~2 MB).
2. Open the downloaded file on your Android phone (enable *Install unknown apps* if prompted).
3. Future updates can be installed directly inside the app via **Settings → Check for Updates**.

## Screenshots

| Home Screen | Spending Charts | Settings & Backup |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.jpg" alt="Moxie Ledger Android expense tracker home screen" width="230"> | <img src="docs/screenshots/charts.jpg" alt="Moxie Ledger donut, pie, and bar spending charts" width="230"> | <img src="docs/screenshots/settings.jpg" alt="Moxie Ledger settings, backup, and support menu" width="230"> |

## Features

- **100% Free & Offline:** Works without an internet connection, login, subscription, or ads.
- **Unified Balance & Cash-In Tracking:** Log daily expenses and cash additions with transactional Room balance updates and **Undo** on delete.
- **Net Period Totals:** Instant color-coded totals for **Today**, **This Week** (Monday rollover), and **This Month** (green for net added, red for net deduction, neutral for `₱0.00`).
- **Smart Auto-Categorization:** Detects `Food`, `Fare`, `Bills`, `Shopping`, `Load`, and `Others` using whole-word **English & Filipino** keywords, and lets you manage saved custom rules.
- **Monthly Budgets & Category Caps:** Track overall monthly spending with a live progress bar plus optional per-category monthly spending caps.
- **Recurring Bills & Daily Auto-Deduction:** Schedule daily, weekly, or monthly bills and optional daily auto-deductions that catch up across missed days.
- **Spending Summary & Trends:** Switch between **Donut**, **Pie**, **Bar**, and **6-Month Cash In vs. Spending Trends** charts with Cash In, Spent, and Net totals.
- **Search & Filters:** Live search by item or category, category filter chips, month picker, exact-date picker, and active filter totals banner.
- **Home Screen Widget & App Shortcuts:** View your current balance and today's spending from the home screen, or jump straight to **Add Expense** / **+ Cash**.
- **10:00 PM Daily Review:** Scheduled WorkManager notification summarizing daily spending, cash added, and remaining balance (after processing due bills/deductions).
- **Backup, Restore & CSV Import/Export:** Save/restore full **JSON** backups (with automatic pre-restore/pre-reset snapshots), import/export **CSV** files (with duplicate protection and formula-injection escaping), and share plain-text or file-attached summaries.
- **In-App APK Updater:** Checks GitHub Releases via semantic versioning, verifies the APK signer matches the installed app, downloads with live progress, and launches the installer.
- **Dark & Light Themes:** Material 3 theme toggle with matching splash screen and full-bleed adaptive icon.
- **Built-In Support Options:** Optional donation links and saveable/shareable Philippines InstaPay QR codes under **Settings**.
- **Fast & Lightweight:** Local SQLite database via Room, off-main-thread filtering, `org.json` serialization, and R8 shrinking.

## Requirements & Tech Stack

- **Android:** 8.0 Oreo (`minSdk 26`) or higher — targets Android 15 (`targetSdk 35`, `compileSdk 35`)
- **Language & UI:** Kotlin `2.0.21`, Jetpack Compose BOM `2024.12.01`, Material 3
- **Architecture & Storage:** Room `2.6.1` (KSP), ViewModel + StateFlow, `org.json`
- **Background & Network:** WorkManager `2.10.0`, Coroutines `1.9.0`, OkHttp `4.12.0`
- **Testing & Build:** JUnit `4.13.2`, Gradle `8.11.1`, Android Gradle Plugin `8.7.3`, JDK 17

## Project Structure

```text
Expenses-Tracker/
├── .github/workflows/
│   └── build.yml                   # Automated unit tests, signed APK build & GitHub Release CI
├── docs/                           # GitHub Pages website (SEO landing page)
│   ├── index.html
│   ├── robots.txt
│   ├── sitemap.xml
│   └── screenshots/                # App screenshots (home, charts, settings)
├── app/
│   ├── build.gradle.kts            # App dependencies, R8 shrinking & signing config
│   ├── proguard-rules.pro          # Keep rules for Room, OkHttp, workers & models
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml # App permissions, widget, shortcuts & FileProvider config
│       │   ├── java/com/andrex/expensetracker/
│       │   │   ├── MainActivity.kt           # App entry point, scaffold & dialog wiring
│       │   │   ├── ExpenseViewModel.kt       # StateFlow UI state & transactional actions
│       │   │   ├── ExpenseDatabase.kt        # Room entities, DAOs, migrations & instance
│       │   │   ├── LedgerMaintenance.kt      # Mutex-guarded seeding, due bills, CSV & restore
│       │   │   ├── TrackerModels.kt          # Shared constants, data models & UI state
│       │   │   ├── TrackerLogic.kt           # IDs, categorization, period math & UI projection
│       │   │   ├── TrackerComponents.kt      # Balance card, entry row, filters & logs feed
│       │   │   ├── TrackerDialogs.kt         # Category picker, add cash, edit & tutorial dialogs
│       │   │   ├── BudgetsAndBillsDialogs.kt # Per-category caps & recurring bills dialogs
│       │   │   ├── CustomRulesDialog.kt      # Saved auto-category keyword rules manager
│       │   │   ├── SummaryDialog.kt          # Spending summary modal & period filters
│       │   │   ├── SummaryCharts.kt          # Canvas Donut, Pie, Bar & 6-month trend views
│       │   │   ├── SettingsDialog.kt         # Theme, budgets, backups, updater & reset
│       │   │   ├── SupportDialog.kt          # Donation links & GCash/MariBank QR viewer
│       │   │   ├── BackupSerializer.kt       # JSON & CSV serialization/parsing helpers
│       │   │   ├── BackupRepository.kt       # MediaStore, tracked URIs & auto-snapshot storage
│       │   │   ├── BackupLaunchers.kt        # SAF launchers, backup picker & log sharing
│       │   │   ├── DailyReviewWorker.kt      # 10:00 PM CoroutineWorker review notification
│       │   │   ├── MoxieWidgetProvider.kt    # Home screen balance & quick-action widget
│       │   │   └── UpdateManager.kt          # GitHub Releases check & verified APK downloader
│       │   └── res/
│       │       ├── drawable/                 # Adaptive icon, widget shapes, stat icon & QR images
│       │       ├── layout/                   # Home screen widget layout
│       │       ├── mipmap-anydpi-v26/        # Adaptive launcher icon configs
│       │       ├── values/                   # Strings, icon background & Material 3 themes
│       │       └── xml/                      # FileProvider paths, widget metadata & app shortcuts
│       └── test/java/com/andrex/expensetracker/
│           └── LedgerLogicAndBackupTest.kt   # Unit tests for logic, CSV, IDs & UI state
├── build.gradle.kts                # Root Gradle plugins
├── gradle.properties               # Gradle & JVM settings
├── settings.gradle.kts             # Project module & repository configuration
├── LICENSE                         # GNU GPL v3.0 license
└── README.md
