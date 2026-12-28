# Fuel Garage 🚗⛽

An offline-first, privacy-friendly **Android and iOS** application for tracking vehicle fuel fills, calculating mileage, and monitoring fuel expenses.

Built with **Kotlin Multiplatform**, **Compose Multiplatform**, **Material Design 3**, and **Room KMP**.

---

## 📱 Project Overview

Fuel Garage helps vehicle owners:

- Track fuel fill-ups across multiple vehicles (cars and motorcycles)
- Calculate fuel efficiency automatically (verified full-tank and estimated mileage)
- Monitor fuel expenses, cost per km, and distance travelled
- Maintain complete fuel history with monthly grouping and odometer-based entry numbering
- Use an intelligent three-way fuel calculator (amount, price, quantity)
- Export and restore version 1 JSON backups and export CSV files via native file pickers and share sheets

Fuel Garage is intentionally **offline-first** with no accounts, no cloud sync, no analytics, and no sign-in required.

---

# 🚀 Project Status & Documentation

Fuel Garage's core offline-first v1.0 feature set (vehicle management, fuel logging, 3-way fuel calculator, chronology validation, dashboard, history, settings, JSON backup/restore, and CSV export) is implemented in a shared **Kotlin Multiplatform + Compose Multiplatform** codebase supporting both **Android** and **iOS**.

- **iOS Migration & Release Readiness:** [docs/ios-migration/IOS_MIGRATION_PLAN.md](docs/ios-migration/IOS_MIGRATION_PLAN.md)
- **Fuel Garage 2.0 (Post-iOS Roadmap):** [docs/FUEL_GARAGE_2.0_ROADMAP.md](docs/FUEL_GARAGE_2.0_ROADMAP.md)
- [Repository cleanup and troubleshooting guide](docs/REPOSITORY_CLEANUP.md) for fuel entry, attachments, UPI, Settings and restore regressions.
- **Product Roadmap:** [ROADMAP.md](ROADMAP.md)
- **Backup & Restore Format:** [docs/backup-restore.md](docs/backup-restore.md)
- **Changelog:** [CHANGELOG.md](CHANGELOG.md)

---

# 🎯 Product Vision

Create the most practical mileage and fuel tracking application for daily vehicle owners with:

- Simple fuel logging
- Accurate mileage tracking
- Clean, information-dense Material 3 UI
- Offline-first architecture
- No unnecessary complexity

---

# 📦 Technology Stack

- **Language**: Kotlin Multiplatform (`commonMain`, `androidMain`, `iosMain`) + Swift (`iosApp`)
- **UI**: Compose Multiplatform, Material Design 3
- **Architecture**: MVVM, StateFlow, Repository Pattern, manual `AppContainer` DI
- **Database**: Room KMP (`fuel_garage.db`, schema version 3)
- **Serialization**: `kotlinx.serialization` JSON (version 1 backup format)

---

# 🗂 Repository Structure

- `app/` — Android application host (`com.example.mileagetracker`)
- `shared/` — Kotlin Multiplatform & Compose Multiplatform shared module
- `iosApp/` — Xcode project (`FuelGarage.xcodeproj`) and iOS host
- `docs/` — Architecture, backup/restore, and iOS migration documentation

---

# 🛠 Build & Test Commands

Run shared and Android unit tests:

```sh
./gradlew :app:testDebugUnitTest :shared:testAndroidHostTest
```

Run shared tests on the iOS simulator:

```sh
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
./gradlew :shared:iosSimulatorArm64Test
```

Build the Android release APK:

```sh
./gradlew :app:assembleRelease
```

Build the iOS simulator app:

```sh
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
xcodebuild -project iosApp/FuelGarage.xcodeproj -scheme FuelGarage \
  -configuration Debug -destination 'generic/platform=iOS Simulator' ARCHS=arm64 build
```

---

# 🧮 Mileage Calculation Logic

## First Fuel Entry

Mileage cannot be calculated.

Display: `—`

## Subsequent Entries

- **Distance Travelled**: `Current Odometer - Previous Odometer`
- **Mileage**: `Distance / Fuel Quantity`
- Verified mileage is calculated across full-tank cycles (`fullTank == true`). Derived statistics are always calculated on demand in `MileageCalculator.kt` and never persisted.

---

# 📋 Core Features

- **Vehicle Management**: Add, edit, and delete vehicles with validation and name formatting.
- **Fuel Entry**: Intelligent 3-way calculator (Amount + Price, Amount + Quantity, Price + Quantity), live calculation, hard chronology validation (duplicate/lower odometer), and soft warning for out-of-order inserts.
- **Dashboard**: Hero mileage card, summary statistics grid, and recent fills.
- **History**: Odometer-ordered entries with monthly grouping, dynamic entry numbers, and edit/delete actions.
- **Settings**: Theme (Light/Dark/System), distance unit, fuel unit, currency, JSON backup/restore, and CSV export.

---

# 🔮 Future Ideas (Post-iOS / Fuel Garage 2.0)

Planned enhancements after the iOS migration is stabilized (see [docs/FUEL_GARAGE_2.0_ROADMAP.md](docs/FUEL_GARAGE_2.0_ROADMAP.md) and [ROADMAP.md](ROADMAP.md)):

- **Backup Enhancements**: Timestamped `.zip` backup archives (`backup.json`, `manifest.json`, `attachments/`), scheduled weekly backups, local staging/retry, and combined retention.
- **UPI App Launch**: Optional Save and Pay Using UPI flow (INR-only).
- **Receipt Attachments**: Up to 5 optimized images per fuel entry via camera or gallery.
- **OCR Scanning**: Receipt and odometer value extraction with mandatory user review.
- **Advanced Google Drive Backup**: Manual and automatic Drive backup/restore management across Android and iOS.
- **Insights & History**: Insights screen (charts and trends), History search/filtering, and About screen.

---

## Copilot review workflow

Review each suggestion against Fuel Garage's product requirements, explain the proposed change and its impact, and get explicit approval from the project owner before editing. This applies to both required fixes and optional improvements. [Full review workflow](AGENTS.md#copilot-review-suggestions)

## License

This project is currently under active development and not yet released publicly.

---

Built with ❤️ using Kotlin Multiplatform and Compose Multiplatform.
