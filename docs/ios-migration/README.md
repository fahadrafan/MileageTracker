# Phase 5 implementation and validation

The migration starts from Phase 4 merge `c8d0589` (PR #13). The Android reference captures use its production UI, a disposable emulator account, a synthetic vehicle and a fuel entry. The Android app continues to use the same application ID and database file.

## Android visual baseline

| Screen | Light | Dark |
| --- | --- | --- |
| Home | [Light](android-baseline/home-light.png) | [Dark](android-baseline/home-dark.png) |
| Dashboard | [Light](android-baseline/dashboard-light.png) | [Dark](android-baseline/dashboard-dark.png) |
| History | [Light](android-baseline/history-light.png) | [Dark](android-baseline/history-dark.png) |
| Fuel Entry | [Light](android-baseline/fuel-entry-light.png) | [Dark](android-baseline/fuel-entry-dark.png) |
| Settings | [Light](android-baseline/settings-light.png) | [Dark](android-baseline/settings-dark.png) |

## Source inventory

Paths in this table are relative to the original `com.example.mileagetracker` package. It covers the Android production Kotlin files at the start of Phase 5.

| Original Kotlin files | Phase 5 destination | Android or JVM dependencies |
| --- | --- | --- |
| `FuelGarageApplication.kt`, `MainActivity.kt` | Android application and activity | `android.app.Application`, `android.os.Bundle`, `android.graphics.Color`, `androidx.activity` content and edge-to-edge APIs. Theme collection moved to the shared root. |
| `data/repository/SampleDataSeeder.kt` | Android sample data | Uses repository models and Kotlin random generation. The production shared root opens with the user's own local data. |
| `navigation/AppNavigation.kt` | Common navigation | Replaced `LocalContext` and the application cast with the host's `AppContainer`. Navigation Compose and ViewModel Compose use their multiplatform variants. Typed routes carry vehicle ID, entry ID and optional initial odometer. |
| `ui/components/buttons/{FGPrimaryButton,FGSecondaryButton}.kt`, `cards/FGCard.kt`, `dialogs/FGDialog.kt`, `empty/FGEmptyState.kt`, `fields/{FGDropdownField,FGOutlinedTextField,FGSwitch}.kt`, `screen/FGScreen.kt`, `section/FGSectionHeader.kt`, `topbar/FGTopBar.kt` | Common components | Compose UI, Material 3 and the existing Material icons have common APIs. |
| `ui/theme/{Color,FGTypography,Shape,Theme,Type}.kt`, `tokens/{FGCardDefaults,FGComponentSize,FGElevation,FGIconSize,FGRadius,FGScreenDefaults,FGSpacing}.kt` | Common theme and tokens | Pure Compose types. |
| `ui/theme/Font.kt` | Common declaration with Android and iOS font loaders | Android resource IDs and Android font constructor stay in `androidMain`. Xcode bundles the same four Inter files for iOS. |
| `ui/home/{HomeScreen,HomeUiState,VehicleCard,VehicleCardUi}.kt`, `ui/vehicle/{VehicleDialog,VehicleValidationDialog}.kt` | Common screens and cards | `VehicleCard` receives its distance unit from the shared settings state. |
| `ui/dashboard/{DashboardScreen,DashboardUiState,DashboardViewModel,DashboardViewModelFactory}.kt` | Common screen, state and ViewModel | `java.text.SimpleDateFormat` and `java.util.Date`/`Locale` moved behind formatters. Destination-scoped initializers replace the JVM factory. |
| `ui/history/{HistoryScreen,HistoryViewModel}.kt` | Common screen and ViewModel | `java.text` and `java.util` date formatting moved behind formatters. The JVM factory is replaced by the destination initializer. |
| `ui/fuel/{FuelEntryScreen,FuelEntryUiState,FuelEntryViewModel,FuelEntryViewModelFactory}.kt` | Common screen, state and ViewModel | `java.time`, `java.text`, `java.util`, JVM string formatting and system time moved behind platform adapters. ViewModel initialization replaces the JVM factory. The date picker converts its UTC day into local midnight. |
| `ui/settings/{SettingsScreen,SettingsViewModel}.kt` | Common preferences and backup UI, Android document and share adapter | `Intent`, `Uri`, `LocalContext`, and Activity Result contracts moved to `androidMain`. Locale-sensitive date conversion moved behind formatters. The iOS backup section becomes available with the Files and share sheet adapter in Phase 6. |
| `utils/Formatters.kt` | Common display formatting | Android retains locale-aware `String.format`. iOS uses Foundation number and date formatters. Calculator fields use a decimal representation that Kotlin can parse in any locale. |

The original Android example tests and debug Compose proof-of-concept activity remain in their existing source sets.

## Dependency compatibility

| Dependency | Version | Role and targets |
| --- | --- | --- |
| Gradle and Android Gradle Plugin | 9.6.0 and 9.5.3 | Existing Android application and KMP Android library build. JDK 21 runs Gradle and the JVM bytecode target remains 11. |
| Kotlin, Compose compiler and serialization plugin | 2.2.10 | Existing shared Android, iOS device and iOS simulator build. |
| Compose Multiplatform Foundation, Material 3 and back handler | 1.8.2 | Shared UI. Both Android modules use Compose BOM `2026.02.01` so the UI library compiles against the same Android Material 3 versions that the app packages. |
| Compose Material Icons Extended | 1.7.3 | Shared versions of the existing Material icons. |
| Multiplatform Navigation Compose | 2.9.0 | Common Compose graph and persisted destination arguments. The Android dependency graph retains AndroidX Navigation 2.9.8. |
| Multiplatform Lifecycle Compose and ViewModel Compose | 2.9.4 | Common lifecycle-aware collection and destination-scoped ViewModels. |
| Coroutines and serialization JSON | 1.10.2 and 1.9.0 | Existing flows, suspend APIs and backup JSON. `kotlinx-coroutines-android` remains Android-only. |
| KSP, Room and SQLite | 2.3.6, 2.7.1 and 2.5.0 | Existing shared Room storage and migrations. The iOS binaries link system `libsqlite3`. |
| Android Preferences DataStore | 1.1.1 | Android-only one-time import of legacy settings. |
| Android Activity Compose, Core KTX and tests | 1.8.0, 1.10.1 and the versions pinned in the catalog | Android host, Activity Result contracts and Android test tooling. Espresso 3.7.0 supports the emulator input API used by the vehicle form regression. |
| Simulator and Android QA | Xcode 27.2, iOS 27.2, Android API 37 | Deployment minimums remain iOS 17.2 and Android API 29. |

The Compose resources Gradle plugin at 1.8.2 calls an Android KMP variant API removed in AGP 9.5.3. Android packages the original fonts as library resources and Xcode copies them into the app bundle. The font family, weights and typography stay shared. Artifact and API references are available in the [Compose Multiplatform 1.8.2 release](https://github.com/JetBrains/compose-multiplatform/releases/tag/v1.8.2), [Navigation Compose guide](https://kotlinlang.org/docs/multiplatform/compose-navigation-routing.html), and [Multiplatform ViewModel guide](https://kotlinlang.org/docs/multiplatform/compose-viewmodel.html).

## Required iOS build

The [Required iOS simulator build ruleset](https://github.com/fahadrafan/MileageTracker/rules/28741761) is active on `main`. GitHub's effective branch rules list check `ios`, restricted to the GitHub Actions app. The Mobile builds workflow already runs that job on every push and pull request. The expected failure case remains to be observed on an open PR.

## Simulator validation

- iPhone 17e, iOS 27.2. Visited all five shared screens. Created a synthetic vehicle and fuel entry, verified the calculator's 20.00 L result, opened the edit route with the stored values, and verified Dashboard totals and History numbering. After terminating and relaunching the app, the vehicle, entry and manually selected dark theme were still visible.
- On iPhone 17e, selecting December 3 in the calendar populated December 3 in the form. Future dates appeared disabled. The numeric keyboard left the focused field visible and the lower form remained scrollable. System bars and the keyboard follow the selected theme. The onscreen Back and Cancel controls returned to the expected destinations. The edge swipe still needs an acceptance check.
- iPhone 18 Pro Max, iOS 27.2. Launched the app and inspected the light Home layout and safe areas. The full visual review on this size remains open.
- `:shared:iosSimulatorArm64Test` passed all 37 tests, including History renumbering, calendar-date conversion, and the Phase 4 database and backup tests.
- Android API 37 emulator. Upgraded the Phase 4 app in place in the test account and verified that the vehicle and fuel entry were still available. All ten migrated screenshots matched their corresponding Phase 4 captures pixel for pixel below the status bar.
- Android `:app:assembleDebug`, `:app:testDebugUnitTest`, `:shared:testAndroidHostTest`, and `:shared:connectedAndroidDeviceTest` passed. The test counts were 1 app unit test, 28 shared host tests, and 10 emulator tests.
- On Android, added a second fuel entry, changed its full-tank flag, and deleted it. History returned to a single numbered entry. Dark theme and Gallons remained selected after a cold relaunch with the emulator set to light. System Back from the export chooser returned to Settings.
- The final Android APK passed a vehicle create, registration edit, and delete smoke check. The launcher regression `VehicleDialogTest` passed on API 37. It checks that the form renders both dropdowns with the Android app's runtime Material 3 version. [AndroidX Test release notes](https://developer.android.com/jetpack/androidx/releases/test#espresso-3.7.0)
