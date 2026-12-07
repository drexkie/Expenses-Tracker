# Expense Tracker

A lightweight, offline-first Android app for tracking daily cash flow and expenses in Philippine Pesos (**₱**), built with **Kotlin**, **Jetpack Compose (Material 3)**, and **Room**.

[![Build & Release APK](https://github.com/drexkie/Expenses-Tracker/actions/workflows/build.yml/badge.svg)](https://github.com/drexkie/Expenses-Tracker/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/drexkie/Expenses-Tracker)](https://github.com/drexkie/Expenses-Tracker/releases/latest)

## Features

- **Balance & Cash-In Tracking:** Record expenses and cash additions with live balance updates.
- **Period Totals:** View spending totals for **Today**, **This Week** (Monday start), and **This Month**.
- **Smart Auto-Categorization:** Detects categories (`Food`, `Fare`, `Bills`, `Shopping`, `Load`, `Others`) using whole-word English & Filipino keywords, plus remembers your custom rules.
- **Spending Summary Charts:** Toggle between interactive **Donut** and **Bar** category breakdowns with Cash In, Spent, and Net flow totals.
- **Search & Filtering:** Live search by item or category, filter chips, month picker, and exact-date picker.
- **Daily Auto-Deduction:** Optional recurring daily deduction that automatically catches up across missed days.
- **10:00 PM Daily Review:** Background notification via WorkManager summarizing today's spending, additions, and current balance.
- **Backup, Restore & Export:** Save/restore full JSON backups, export CSV files for Excel/Google Sheets, or share plain-text summaries.
- **In-App Updates:** Checks GitHub Releases using semantic versioning, downloads the latest signed APK with live progress, and launches the Android installer.
- **Dark & Light Themes:** Toggleable Material 3 theme with matching dark splash screen and full-bleed adaptive icon.
- **Compact & Fast:** Local SQLite storage via Room with off-main-thread filtering and R8 code/resource shrinking (~2 MB release APK).

## Requirements

- **Android:** 8.0 Oreo (API 26) or higher (`targetSdk 35`)

## Download & Install

1. Download the latest `Expense-Tracker.apk` from [GitHub Releases](https://github.com/drexkie/Expenses-Tracker/releases/latest).
2. Open the APK on your Android device and allow **Install unknown apps** if prompted.
3. For future updates, open **Settings → Check for Updates → Download & Install** directly inside the app (install over the existing version—do not uninstall—to keep your saved data).

## Tech Stack

- **Language:** Kotlin 2.0.21
- **UI:** Jetpack Compose + Material 3 (`compose-bom:2024.12.01`)
- **Architecture:** `AndroidViewModel` + Kotlin `StateFlow` / Coroutines
- **Database:** Room 2.6.1 (KSP `2.0.21-1.0.28`) with automatic one-time migration from `SharedPreferences`
- **Background Work:** AndroidX WorkManager 2.10.0
- **Networking:** OkHttp 4.12.0
- **Build & CI:** Gradle 8.11.1, AGP 8.7.3, R8 minification & resource shrinking, GitHub Actions

## Project Structure

```text
app/src/main/java/com/andrex/expensetracker/
├── MainActivity.kt         # Activity entry point, top bar, screen layout & dialog host
├── ExpenseViewModel.kt     # UI state, off-main-thread filtering, Room actions & migration
├── ExpenseDatabase.kt      # Room entity, DAO, and database singleton
├── TrackerComponents.kt    # Reusable Compose UI (balance card, entry bar, search, list)
├── TrackerDialogs.kt       # Category picker, add/edit/delete, What's New & tutorial dialogs
├── SummaryDialog.kt        # Donut & Bar category spending summary charts
├── SettingsDialog.kt       # Preferences, backup/export actions & in-app updater UI
├── BackupLaunchers.kt      # SAF file pickers for JSON backup/restore, CSV export & share
├── TrackerLogic.kt         # Keyword rules, backup/CSV helpers, date/version utilities
├── UpdateManager.kt        # GitHub release checker & APK downloader/installer
├── DailyReviewWorker.kt    # 10:00 PM daily summary notification worker
├── DataModels.kt           # Legacy model reference
└── StorageManager.kt       # Legacy SharedPreferences/Gson helper reference
```

## Building Locally

1. Clone the repository:
   ```bash
   git clone https://github.com/drexkie/Expenses-Tracker.git
   cd Expenses-Tracker
   ```
2. Open in **Android Studio** (JDK 17, Android SDK 35) or run:
   ```bash
   gradle assembleDebug
   ```
3. *(Optional)* For signed local release builds, create a `keystore.properties` file in the project root (do **not** commit it):
   ```properties
   storeFile=app/release.jks
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=YOUR_KEY_ALIAS
   keyPassword=YOUR_KEY_PASSWORD
   ```
   Then run `gradle assembleRelease`.

## Automated CI Releases (GitHub Actions)

Every push to `main` (or manual workflow run) optimizes adaptive launcher icons, increments `versionName` (`v1.0.x`) and `versionCode`, builds a shrunk & signed release APK, pushes the Git tag, and publishes `Expense-Tracker.apk` to GitHub Releases.

Required repository secrets (**Settings → Secrets and variables → Actions**):

| Secret | Description |
| --- | --- |
| `KEYSTORE_BASE64` | Base64-encoded `.jks` release keystore |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Signing key alias |
| `SIGNING_KEY_PASSWORD` | Signing key password |

> The workflow refuses to publish if a signed `app-release.apk` is not produced.

## Data Privacy

All financial logs and settings are stored **locally on your device**. Network access is used solely to check GitHub Releases for app updates and release notes.
