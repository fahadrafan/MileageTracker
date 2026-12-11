# Fuel Garage — iOS / Kotlin Multiplatform Migration Plan

> **Paused — owner decision (2026-12-11):** This plan is retained as historical and future reference only. Existing iOS implementation is frozen; do not resume migration, new features, signing or distribution without explicit owner approval. Android development is not blocked by any milestone in this plan. See [Android roadmap](FUEL_GARAGE_2.0_ROADMAP.md).


**Status:** Proposed — architecture and sequencing plan only  
**Repository:** `fahadrafan/MileageTracker`  
**Target platforms:** Android and iOS  
**Recommended approach:** Kotlin Multiplatform (KMP) + Compose Multiplatform (CMP)  
**Product requirement:** Keep the iOS app visually and functionally as close as practical to the existing Fuel Garage Android app.

---

## 1. Executive summary

Fuel Garage is now a substantially complete, locally stored Android product. The next major engineering objective is to make it available on iPhone without maintaining two independent implementations of its business rules and primary UI.

The recommended direction is to introduce a Kotlin Multiplatform shared module and move reusable application logic and Compose UI into it incrementally. The existing Android application remains the Android host and continues to be buildable throughout the migration. A native iOS application target hosts the shared Compose UI and supplies the platform integrations that cannot or should not be shared.

This is a **gradual migration**, not a rewrite and not a big-bang conversion.

The first deliverable is a safe multiplatform foundation. iOS feature work should begin only after the shared domain and persistence layers have passed their acceptance tests.

### Goals

- Deliver an iPhone version with the same Fuel Garage visual identity, screens, calculations, validation rules and offline-first behaviour.
- Reuse Kotlin business logic and, where technically appropriate, Compose UI across Android and iOS.
- Maintain one authoritative implementation of mileage calculations, chronology validation, fuel calculations and backup format rules.
- Preserve existing Android users' vehicles, fuel entries and settings.
- Keep Android development and releases viable during migration.
- Avoid introducing accounts, cloud storage, analytics or synchronisation as part of this migration.
- Establish repeatable Android and iOS build, test and release workflows.

### Non-goals

- Redesigning the existing Android UI.
- Replacing Kotlin with Flutter, React Native or a fully separate Swift implementation.
- Building automatic cloud synchronisation.
- Adding new product features such as maintenance tracking, Insights or history search as migration requirements.
- Changing the meaning of mileage, entry numbering, chronology or backup data.
- Requiring an iPhone user to create an account.

---

## 2. Current repository baseline

The plan is based on inspection of the current `main` branch and the existing project documentation and source files.

### Current build configuration

| Area | Current implementation |
|---|---|
| Gradle modules | Single application module: `:app` |
| Android Gradle Plugin | 9.2.1 |
| Kotlin | 2.2.10 |
| UI | Jetpack Compose, Material 3 |
| Architecture | MVVM, StateFlow, repositories |
| Persistence | Room 2.7.1 |
| Preferences | Preferences DataStore 1.1.1 |
| Serialization | kotlinx.serialization JSON |
| Coroutines | kotlinx.coroutines |
| Android minimum SDK | 29 |
| Database filename | `fuel_garage.db` |
| Room database version | 3 |
| Backup format | Versioned JSON; current version 1 |

Dependency and plugin versions must be revalidated against the stable KMP/CMP compatibility matrix when implementation begins. This plan intentionally does not prescribe speculative plugin version numbers.

### Relevant current files

| Current file | Migration significance |
|---|---|
| `app/build.gradle.kts` | Android-only application module and current dependency declarations |
| `settings.gradle.kts` | Currently includes only `:app` |
| `gradle/libs.versions.toml` | Central dependency and plugin versions |
| `data/entity/Vehicle.kt` | Vehicle persistence model and enums |
| `data/entity/FuelEntry.kt` | Fuel-entry persistence model and vehicle foreign key |
| `data/database/FuelGarageDatabase.kt` | Room database; schema version 3 |
| `data/database/DatabaseProvider.kt` | Android Room construction |
| `data/preferences/UserPreferencesRepository.kt` | Settings repository currently coupled to Android Context |
| `data/preferences/DataStoreManager.kt` | Android Context-backed DataStore delegate |
| `data/repository/VehicleRepository.kt` | Vehicle data access |
| `data/repository/FuelRepository.kt` | Fuel-entry data access |
| `utils/MileageCalculator.kt` | Central mileage/statistics calculation engine |
| `ui/fuel/FuelEntryViewModel.kt` | Fuel-entry state, calculations, date parsing and validation coordination |
| `ui/fuel/validation/` | Chronology validation rules |
| `navigation/AppNavigation.kt` | Android Navigation Compose and Android application wiring |
| `backup/BackupAndRestoreManager.kt` | JSON/CSV generation and restore orchestration |
| `ui/settings/SettingsScreen.kt` | Android file picker, URI and share-sheet integration |
| `di/AppContainer.kt` | Current manual dependency container |

### Important migration risks identified in the current code

1. **Database destructive fallback:** `DatabaseProvider.kt` currently calls `fallbackToDestructiveMigration(true)`. This can drop and recreate tables when Room cannot find a migration path. It must not remain an unexamined safety net during migration.
2. **Schema history is not exported:** `FuelGarageDatabase.kt` currently has database version 3 and `exportSchema = false`. Historical schema snapshots and migration paths must be established before changing database construction.
3. **Android framework coupling:** settings, navigation, file handling, date formatting and some ViewModel code currently import Android/JVM APIs.
4. **Backup code has JVM date dependencies:** `BackupAndRestoreManager.kt` uses `java.time`. These calls need a common-compatible implementation if the backup logic moves to shared code.
5. **Restore consistency:** restore currently combines Room operations with a DataStore settings update. Room's transaction does not automatically make a separate preferences store transaction atomic. The cross-platform restore design must define and test failure behaviour for both data and settings.
6. **Platform file APIs:** the settings UI uses Android `Intent`, `Uri` and `ActivityResultContracts`. These belong behind platform-specific adapters, not in common UI/domain code.
7. **Date behaviour:** the current fuel-entry flow uses `SimpleDateFormat` and `java.util.Date`. Shared date parsing/formatting must preserve the existing stored epoch-millisecond values and intended local-date behaviour.

These are explicit audit items, not reasons to abandon KMP.

---

## 3. Target architecture

### 3.1 Proposed repository structure

The target structure is intentionally conservative. Keep the existing Android application module as the Android host, introduce one shared KMP module, and add the Xcode iOS application project.

```text
MileageTracker/
├── app/                              # Existing Android application host
│   └── src/main/
│       ├── AndroidManifest.xml
│       └── ...                       # Android application entry point
│
├── shared/                           # New KMP + Compose Multiplatform module
│   └── src/
│       ├── commonMain/
│       │   └── kotlin/...            # Shared domain, data, UI and theme
│       ├── commonTest/
│       │   └── kotlin/...            # Shared unit tests
│       ├── androidMain/
│       │   └── kotlin/...            # Android platform implementations
│       ├── androidUnitTest/
│       ├── iosMain/
│       │   └── kotlin/...            # iOS platform implementations
│       └── iosTest/
│
├── iosApp/                           # Xcode project and iOS app entry point
│   ├── iosApp/
│   └── Configuration/
│
├── docs/
├── UIPrototypeImages/
├── gradle/
├── settings.gradle.kts
└── ...
```

The exact source-set and plugin arrangement will be confirmed against the stable Kotlin, Compose Multiplatform, Android Gradle Plugin and Xcode toolchain versions selected for implementation.

### 3.2 Responsibility boundaries

**Android host (`:app`)**
- Android manifest, launcher activity and application configuration.
- Android-specific startup and platform wiring.
- Android-specific file picker/share implementation where required.
- Android packaging, signing and Play Store configuration.
- It must continue to launch the shared application UI.

**Shared module (`:shared`)**
- Domain models and enums.
- Mileage/statistics calculations.
- Fuel calculator logic.
- Chronology and input validation rules.
- Repository contracts and reusable repository logic.
- Shared persistence definitions where the selected libraries support KMP.
- Shared ViewModels/state holders and UI state.
- Compose screens, components, typography, shapes, colours and design tokens.
- Shared navigation where supported by the selected stable navigation library.
- Backup/restore data models, JSON validation and CSV/JSON content generation.

**iOS host (`iosApp`)**
- iOS application entry point and Xcode project settings.
- App icon, launch configuration, bundle identifier and signing.
- iOS-specific database driver construction.
- iOS document picker, Files integration and share sheet adapters.
- iOS lifecycle, permissions and system integrations.
- App Store packaging and release.

### 3.3 Architecture principles

- Keep the existing MVVM + repository separation.
- Keep UI presentation separate from business rules.
- Keep dependency injection simple initially; the existing manual container is adequate as a starting point.
- Prefer common Kotlin code for business rules and shared UI.
- Use `expect/actual` only for genuine platform boundaries, not as a default for every class.
- Keep platform APIs out of `commonMain`.
- Do not add a second implementation of the mileage engine.
- Do not store derived mileage, statistics or entry numbers.
- Do not change chronology semantics or backup JSON semantics as a side effect of migration.

---

## 4. Technology decisions

| Concern | Recommended direction | Decision notes |
|---|---|---|
| Cross-platform language | Kotlin Multiplatform | Reuse existing Kotlin and coroutine-based logic |
| Shared UI | Compose Multiplatform | Required to preserve near-identical UI |
| UI design system | Shared Compose Material 3 theme and components | Existing Fuel Garage prototypes remain the visual reference |
| Database | Evaluate Room KMP first | Existing Room entities/DAOs should be reused if migration and iOS driver validation succeed |
| Database fallback | SQLDelight only if Room KMP proof-of-concept fails a documented requirement | Avoid changing persistence technology without a concrete reason |
| Preferences | Evaluate Preferences DataStore KMP | Preserve current preference keys and values; otherwise use a shared repository contract with platform stores |
| Async/state | Kotlin coroutines and StateFlow | Keep state behaviour consistent |
| ViewModels | Use a stable multiplatform lifecycle ViewModel if compatible; otherwise use common state holders with explicit lifecycle ownership | Do not let AndroidX-only APIs leak into common code |
| Date/time | kotlinx-datetime or another verified common date API | Preserve epoch-millisecond persistence and local date semantics |
| Serialization | kotlinx.serialization | Preserve backup version 1 compatibility |
| Navigation | Prefer a stable multiplatform-compatible Navigation Compose solution | Validate deep links/back behaviour on both platforms |
| Dependency injection | Existing manual composition/container initially | Avoid adding DI framework complexity during migration |
| File operations | Shared content-generation services + platform file adapters | Android SAF and iOS Files/share sheet remain platform-specific |

### Technology selection gate

Before broad migration, create a small technical proof of concept that demonstrates all of the following on both platforms:

- The shared module builds for Android and iOS.
- A Compose Multiplatform screen renders on an iOS simulator.
- A shared Kotlin unit test executes.
- The chosen Room KMP configuration can open a database on Android and iOS.
- Existing entity types and a simple DAO query work.
- A shared preference can be read and written on both platforms.
- The iOS framework can be linked by the Xcode project.

If Room KMP or another chosen dependency fails a required acceptance criterion, document the issue and compare alternatives before committing to a rewrite.

---

## 5. Migration phases

Phases are sequential where data safety or architecture requires it. Some documentation, UI inventory and test preparation can run alongside ordinary Android work.

### Maintaining the checklist

Update the checklist in the same PR that completes a task or closes a phase. Check an item when its full scope is verified and record the evidence nearby, such as a commit, CI run, test result, screenshot, or device record. Record local verification as such until the change merges.

At phase closeout, review each task and exit criterion. Move unfinished work to the next phase that can complete it as an unchecked item. Merge it into an existing check when the scopes overlap, keeping every platform and scenario covered. Leave a handoff note in the original phase with what remains, why it moved, any prerequisites, and a link to the receiving checklist. In the receiving phase, link back to the handoff, then check the item there and record evidence once it passes. If the final phase has unfinished release criteria, keep them open there. A completed implementation slice can carry acceptance checks into a later phase.

### Phase 0 — Baseline audit and migration design

**Purpose:** Establish exactly what is being migrated before changing the build.

Tasks:
- [x] Confirm the current `main` branch and record the baseline commit.
- [ ] Inventory all Kotlin files and classify them as common candidate, Android-only, or requiring redesign.
- [ ] Inventory every Android/JVM import in data, domain, ViewModel, navigation and UI packages.
- [ ] Inventory all Gradle plugins and dependencies; verify stable KMP/CMP support and version compatibility.
- [x] Review Room schema history, database version 3, entity definitions, converters and all migration code.
- [ ] Determine whether any released/installed app versions have database schemas older than version 3.
- [x] Inspect the current backup JSON schema, version 1, and representative backup files.
- [x] Inventory all settings keys and their stored values.
- [x] Record existing Android screen screenshots/prototypes as visual parity references.
- [ ] Decide iOS bundle identifier, display name and signing ownership before release configuration.
- [x] Document MacBook/Xcode setup and minimum supported iOS version.

The pre-KMP Android baseline is [`286c06b`](https://github.com/fahadrafan/MileageTracker/commit/286c06b7073336d1fb205ed1463a71d695169719), the parent of the first KMP commit. GitHub `main` was at [`d7bbd89`](https://github.com/fahadrafan/MileageTracker/commit/d7bbd89e2fd116c14d0760a5f2563e8a3500ade9) when checked on December 3, 2026.

- Git history contains database declarations for versions 1, 2 and 3, and an exported Room schema for version 3. GitHub lists no releases. Installed builds and releases distributed elsewhere remain unverified.
- The [version 1 backup fixture](../shared/src/persistenceTest/kotlin/com/example/mileagetracker/data/database/BackupPersistenceTest.kt) covers a vehicle, a fuel entry and all four settings. The serializer and restore engine use the same schema.
- Android settings store enum names. `theme_mode` accepts `SYSTEM`, `LIGHT`, and `DARK`. `distance_unit` accepts `KM` and `MILES`. `fuel_unit` accepts `LITRES` and `GALLONS`. `currency` accepts `INR`, `USD`, `EUR`, `GBP`, `JPY`, `CNY`, `AUD`, `CAD`, `SGD`, `AED`, and `CHF`.
- Existing [Android prototypes](../UIPrototypeImages/) are visual references. Phase 1 tracks the separate light and dark screenshot set for the running app.
- The Xcode target uses bundle identifier `com.example.mileagetracker.ios`, display name Fuel Garage, and minimum iOS version 17.2. Release signing ownership still needs confirmation.

**Deliverables:**
- Source-file migration inventory.
- Dependency compatibility matrix.
- Database and backup compatibility assessment.
- UI parity checklist.
- Confirmed minimum iOS deployment target and toolchain.

**Exit criteria:**
- No unknown critical dependency or data migration risk remains.
- Database history and existing-user data preservation strategy are agreed.
- The exact first proof-of-concept scope is approved.

**Open items**

| Item | Why it remains open | Where to finish it |
|---|---|---|
| Released and installed Android schema versions | Git history and migration fixtures establish versions 1–3. GitHub release history cannot establish which builds were distributed elsewhere or remain installed. | Phase 4 data-preservation review when distribution or install records are available, then Phase 7 upgrade QA with representative installed builds. |
| iOS signing ownership | The Xcode bundle identifier and display name are set. The release signing team and provisioning ownership still need confirmation. | [Phase 7 release readiness](#release-readiness) after the Phase 6 deferral. |

### Phase 1 — Protect the Android baseline

**Purpose:** Make the current Android behaviour measurable and safe to refactor.

Tasks:
- [x] Create/verify a known-good Android baseline build.
- [x] Run current unit tests and record baseline results.
- [x] Add unit tests for mileage calculations and verified mileage records.
- [x] Add tests for total distance, total fuel, total spend, cost per km and empty-entry cases.
- [x] Add chronology validation tests: duplicate odometer, invalid ordering, insertion between readings and edit-mode exceptions.
- [x] Add fuel calculator tests for all three input combinations and last-edited-field behaviour.
- [x] Add tests for dynamic entry numbering/order; ensure numbers are not persisted.
- [ ] Add backup version 1 serialization/deserialization tests and malformed/unsupported backup tests.
- [ ] Add CSV escaping and date-format tests.
- [x] Capture representative Android screenshots for Home, Dashboard, History, Fuel Entry and Settings in light/dark themes.
- [x] Add a manual regression checklist for vehicle and fuel-entry CRUD.
- [x] Investigate and document the current destructive Room fallback before changing it.
- [x] Enable Room schema export and commit a current schema snapshot, after confirming the correct schema export configuration.
- [x] Reconstruct and test any required migrations from historical database versions. Do not invent migrations from the current entity classes alone.
- [x] Replace destructive fallback only when explicit migration coverage is available and tested.

The archived baseline at `286c06b` passed `:app:assembleDebug` and `:app:testDebugUnitTest` on December 3, 2026. Its only unit test was `ExampleUnitTest.addition_isCorrect`. Mileage, chronology, and fuel calculator regression tests were added in the shared module during Phase 3.

Phase 2 committed the version 3 Room schema in `1cc5780`. The Phase 4 working tree preserves that snapshot byte for byte, reconstructs versions 1–3 from Git history, and passes the upgrade fixtures on Android and iOS. The database builder in that working tree has removed destructive fallback.

The statistics suite covers populated and empty entries, including cost per kilometre. The shared persistence suite verifies the History numbering after an entry is inserted, reordered by an edit, or deleted. The backup suite exercises version 1 serialization, version support and invalid vehicle references. Malformed JSON and unsupported versions still need tests that call the restore entry point.

**Deliverables:**
- Reliable domain regression test suite.
- Android visual reference set.
- Exported current Room schema and migration assessment.
- Documented Android baseline build/test results.

**Exit criteria:**
- Core business rules have automated regression coverage.
- Existing Android data has a documented preservation path.
- Android still builds and passes its baseline tests.

**Open items**

| Item | Why it remains open | Where to finish it |
|---|---|---|
| Backup error cases | Phase 6 verified malformed JSON and unsupported versions at the shared Settings entry point. | [Phase 7 installed-app invalid-file QA](#cross-platform-data-compatibility). |
| CSV escaping and dates | Phase 6 verified escaping, local dates and numeric output in the shared CSV path. | [Phase 7 installed-app CSV export and sharing](#functional-regression-matrix). |

#### Manual Android CRUD regression checklist

Use an emulator or test installation with disposable data. Run the scenarios against the Android baseline and repeat them during Phase 5 screen validation and Phase 7 release QA.

1. Create two vehicles and confirm both appear in Home. Edit one vehicle's name, registration, and fuel type, then reopen it and confirm the saved values.
2. Add two fuel entries to one vehicle. Check their values and odometer order in History. Edit an entry and verify the change in History and Dashboard.
3. Delete one fuel entry and confirm History renumbers the remaining entry and Dashboard updates. Leave the other entry in place for the vehicle deletion test.
4. Close and relaunch the app. Confirm both vehicles and the remaining fuel entry are present. Delete the vehicle with the entry, then confirm the other vehicle and its data are unaffected. Check the deleted vehicle and entry are absent from a fresh test backup.

**Critical gate:** No KMP database migration begins until the Room schema and existing-user migration strategy are understood.

### Phase 2 — KMP/CMP project foundation

**Purpose:** Prove the build architecture without moving the existing application all at once.

Tasks:
- [x] Create a dedicated migration branch from the stable Android baseline.
- [x] Add the `:shared` KMP module and configure common, Android and iOS source sets.
- [x] Add Compose Multiplatform and the Compose compiler plugin using compatible stable versions.
- [x] Configure iOS targets for Apple Silicon device and simulator architectures.
- [x] Keep `:app` as the Android application module.
- [x] Add the Xcode `iosApp` project and link the generated shared framework.
- [x] Implement the smallest possible shared Compose screen as a proof of concept.
- [x] Confirm the Android host can display that shared screen.
- [x] Confirm the iOS simulator can display the same shared screen.
- [x] Add a shared unit test and run it on the available targets.
- [x] Add CI jobs for Android compilation and shared tests and for the macOS iOS-simulator build.
- [x] Verify the hosted Android and iOS CI jobs. Both passed on the push and pull request runs for [PR #11](https://github.com/fahadrafan/MileageTracker/pull/11/checks) at `82152d9`.
- [x] Make the iOS simulator build a required check for shared/iOS-affecting changes.
- [x] Document exact local setup commands for Android Studio, Xcode and Gradle.

**Phase 5 update:** GitHub lists `ios` from GitHub Actions as a required check on `main`. [Phase 5 validation](ios-migration-phase-5/README.md#required-ios-build) records the effective rule and the open failure-case check.

**Deliverables:**
- Buildable KMP/CMP skeleton.
- Android host still launchable.
- iOS simulator proof of concept.
- Documented developer setup.

**Exit criteria:**
- Android debug build succeeds.
- iOS simulator build and launch succeed.
- Shared common tests execute.
- No production feature has been removed or rewritten yet.

### Phase 3 — Extract shared domain and business logic

**Purpose:** Move the most valuable, least platform-dependent rules first.

Recommended order:

1. Shared models and enums.
2. Fuel calculation logic.
3. Chronology validation models and rules.
4. Mileage calculation and statistics.
5. Shared validation/result types.
6. Shared date/time abstractions.
7. Repository interfaces and use-case boundaries.

Tasks:
- [x] Move or recreate domain-only models in `commonMain`.
- [x] Separate domain models from Room entities and map between them at the Android repository boundary.
- [x] Move the three-way fuel calculator into common code.
- [x] Move chronology validation into common code.
- [x] Point the existing common `MileageCalculator` at the Room-free domain model while preserving its formulas.
- [x] Compare epoch milliseconds in shared date validation and keep locale-sensitive parsing and formatting in the Android UI.
- [x] Keep persisted date values in the existing epoch-millisecond representation.
- [x] Add common regression tests for fuel calculations, chronology, refuel dates and mileage.
- [x] Update Android to consume the shared rules and the vehicle and fuel repository interfaces.
- [x] Remove the Android copies of the migrated rules and the duplicate `FuelType` enum.

**Deliverables:**
- Shared domain module/package.
- Shared unit tests.
- Android app consuming the shared domain implementation.

**Exit criteria:**
- One authoritative implementation for each business rule.
- All domain regression tests pass.
- Android output matches the pre-migration baseline for representative data.
- No Android framework dependency exists in the migrated common domain code.

Local verification passed for the Android debug build, Android app unit tests, shared tests on Android and the iOS simulator, and the Xcode iOS simulator build. The regenerated Room v3 schema matched the Phase 2 schema byte for byte.

The Phase 3 task checklist is complete and the implementation merged in PR #12. Full Android screen parity, including the outstanding statistics and History cases in Phase 1, is verified during Phase 5.

### Phase 4 — Shared persistence and preferences

**Purpose:** Provide durable, offline storage on both platforms without losing Android data.

#### Database tasks
- [x] Validate Room KMP against the exact selected Kotlin/AGP versions.
- [x] Configure the Android and iOS SQLite drivers.
- [x] Move Room entities, DAOs, converters and database declaration into the appropriate shared source set.
- [x] Provide platform-specific database construction and file-path configuration.
- [x] Preserve the Android database filename `fuel_garage.db`.
- [x] Preserve the existing database schema and foreign-key behaviour.
- [x] Add explicit migration paths for supported prior database versions.
- [x] Ensure no production path silently drops a user's database.
- [x] Keep database creation and migration logic out of Compose screens.
- [x] Add database tests for CRUD, foreign keys, cascades, ordering and transactions on Android and iOS.
- [x] Verify database close/reopen on Android and iOS.
- [x] Verify persistence after restarting the full apps once the iOS screens use shared storage.

The Android upgrade keeps `fuel_garage.db`. Version 4 adds only the settings table to version 3. Migrations also handle the historical version 1 and 2 layouts, including both `litres` and `fuelQuantity`. Older rows that contain only total cost and litres derive fuel price as cost divided by quantity, or zero when quantity is zero. A legacy database with orphaned fuel entries fails migration and retains its original tables and rows.

#### Preferences tasks
- [x] Store settings in shared Room so they can commit with restored vehicles and fuel entries.
- [x] Preserve existing keys and values for theme, distance unit, fuel unit and currency.
- [x] Read existing Android Preferences DataStore settings on first access and seed the shared settings row once.
- [x] Test default values and invalid/unknown stored values.
- [x] Verify settings persist after reopening the database on both platforms.

#### Restore and backup tasks
- [x] Preserve backup JSON version 1 field names and meanings.
- [x] Parse and validate backup content before replacing live data.
- [x] Define failure behaviour for database restore and settings restore; do not assume a Room transaction includes a separate preferences store.
- [x] Ensure replace-style restore cannot leave partial or inconsistent state.
- [x] Add cross-platform backup fixtures and round-trip tests.
- [x] Round-trip the same version 1 backup fixture on Android and iOS and compare the exported data.

The shared restore engine validates IDs and vehicle references before writing. Vehicles, fuel entries and settings commit in one SQLite transaction. Existing Android preferences supply the first Room settings row when needed. The old preferences file remains available for that import.

**Deliverables:**
- Shared data/repository layer where supported.
- Android and iOS database initialization.
- Preferences implementation on both platforms.
- Cross-platform backup compatibility tests.

**Exit criteria:**
- Existing Android installations retain all vehicles and fuel entries.
- No destructive migration path is used as a substitute for a real migration.
- Data created on either platform can be backed up and restored on the other.
- Offline CRUD and settings work without network access.

**Open verification**

- Android and iOS retained the test vehicle, fuel entry, and preferences after relaunching the full app in [Phase 5](ios-migration-phase-5/README.md#simulator-validation).
- The shared version 1 fixture round-trips on both platforms. Phase 6 implemented the iOS picker and [handed off actual file exchange](#phase-6-handoff-to-phase-7) to [Phase 7](#cross-platform-data-compatibility), which covers both directions on emulators or simulators and physical devices.
- The Android upgrade tests cover known historical layouts. The record of distributed or installed versions is still open in Phase 0, and the existing-installation upgrade run is tracked in Phase 7.

### Phase 5 — Move UI and application state to Compose Multiplatform

**Purpose:** Reuse the existing Fuel Garage interface and preserve its visual identity.

Recommended migration order:
1. Shared theme, colours, typography, shapes and spacing.
2. Reusable UI components and cards.
3. Home/vehicle list.
4. Dashboard.
5. History.
6. Fuel Entry and calculator interactions.
7. Settings.
8. About and other remaining screens.

Tasks:
- [x] Move reusable Compose components into common UI.
- [x] Move the current Fuel Garage theme into common UI while preserving the established light/dark palette.
- [x] Keep the existing Android UI screenshots/prototypes as acceptance references.
- [x] Audit Android-specific Compose APIs and replace or isolate them.
- [x] Move ViewModels to a stable multiplatform-compatible lifecycle implementation, or use common state holders where that is simpler and more reliable.
- [x] Preserve StateFlow-driven UI state and existing validation messages.
- [x] Select a multiplatform-compatible navigation implementation and preserve route/argument behaviour.
- [ ] Recreate Android navigation/back behaviour on iOS where appropriate.
- [x] Keep system bars, status bar, keyboard and safe-area behaviour platform-aware.
- [ ] Preserve keyboard-aware scrolling and form behaviour on both platforms.
- [x] Preserve empty states and the existing onboarding FAB behaviour.
- [ ] Verify light and dark theme parity.
- [x] Avoid introducing iOS-only visual redesign unless required by usability or platform conventions.

**Work carried into Phase 5**

- The [Phase 5 audit](ios-migration-phase-5/README.md) records source classification, platform imports, dependency compatibility and the light/dark Android captures.
- Dashboard cost-per-kilometre and History renumbering have regression coverage. Manual CRUD and restart checks are recorded in the Phase 5 validation notes.
- The `ios` job is required on `main`. Observing a failing PR check remains open.

The [existing prototypes](../UIPrototypeImages/) and [light/dark Android captures](ios-migration-phase-5/README.md#android-visual-baseline) document the original design. Both production hosts now open the shared theme, navigation and screens. Settings shows the backup controls where the host supplies a document and share adapter. There is no existing About destination to migrate.

**Visual parity acceptance:**
- Same information hierarchy, card layouts, typography intent, colour tokens, spacing and iconography.
- Same labels, units, calculations and empty-state messaging.
- Equivalent light and dark appearance.
- Platform-specific safe areas, keyboard handling and system navigation work correctly.
- Any intentional platform difference is documented rather than accidental.

**Exit criteria:**
- All existing primary screens render from shared Compose UI on Android and iOS.
- Android visual regression review is approved.
- iPhone visual review is approved at small and large supported screen sizes.
- Core screen navigation and state survive configuration/lifecycle changes appropriately.

### Phase 6 — Platform integrations and app packaging

**Purpose:** Complete the functions that require operating-system-specific APIs.

#### Android
- [x] Retain Android document picker / Storage Access Framework.
- [x] Retain Android share sheet.

#### iOS
- [x] Implement iOS Files/document picker integration for JSON import and JSON/CSV export.
- [x] Implement iOS share sheet.
- [x] Define app display name and bundle identifier.
- [x] Add app icon and launch/splash configuration.
- [x] Configure supported iOS deployment target and device orientations.

#### Shared export/import
- [x] Keep JSON serialization and CSV generation in shared code where possible.
- [x] Keep file picking, file writing and sharing in platform adapters.
- [x] Test CSV escaping, local date formatting, and the effect of changing distance, fuel, and currency preferences.
- [x] Test large backup restore and error messages at the shared Settings entry point.

**Implementation notes**

- iOS supports iOS 17.2 and later, with portrait and landscape on iPhone and all four orientations on iPad. Its app icon uses the Android launcher artwork and its launch background follows the device appearance.
- The Files adapter uses security-scoped, coordinated reads for imports. Exports use a temporary copy for Files and the share sheet. The Fuel Garage Documents folder is available under On My iPhone or iPad, and the Room database stays in private Application Support.
- CSV retains its existing columns and numeric values. The header identifies the odometer column as kilometres. Fuel and monetary fields use the recorded numbers and have no per-entry fuel unit or currency metadata. The JSON backup retains the unit and currency preferences.

**Validation**

- `:shared:iosSimulatorArm64Test` passed all 41 tests. The new tests verify a JSON backup with 6,000 fuel entries, preserve existing data on malformed JSON and unsupported versions, and check CSV escaping, local dates, and numeric output across preference changes.
- The Xcode simulator build (`xcodebuild ... -destination 'generic/platform=iOS Simulator' ARCHS=arm64 build`) succeeded with the icon, launch configuration, iOS 17.2 deployment target, and orientation settings in the built app. Fuel Garage launched on the iPhone 17e simulator and its import picker displayed the local Fuel Garage folder.
- Android debug builds and tests passed: `:app:testDebugUnitTest` (1/1), `:shared:testAndroidHostTest` (29/29), `:app:connectedDebugAndroidTest` (2/2 on `Medium_Phone_API_37.0`), and `:shared:connectedAndroidDeviceTest` (14/14 on `Medium_Phone_API_37.0`).
- Verified zero `android.*` / `java.*` imports in `shared/src/commonMain`, `shared/src/iosMain`, and `iosApp`, and zero `com.google.android` or `-android` artifacts in `:shared`'s `iosArm64CompileKlibraries` dependency graph.

#### Phase 6 handoff to Phase 7

Phase 6 implementation and automated test validation are complete. Full manual/installed-app device acceptance remains open and is tracked in Phase 7.

- Backup and sharing were implemented, and the iPhone simulator picker displayed the local Fuel Garage folder. Finish installed-app JSON and CSV exports, restore, sharing, offline use, backup file access, and database persistence in the [functional regression matrix](#functional-regression-matrix). Verify both transfer directions using actual exported files in [cross-platform data compatibility](#cross-platform-data-compatibility).
- Run Android startup, permissions, notifications if applicable, and edge-to-edge checks, and finish iOS keyboard, date selection, back navigation, safe areas, system bars, and orientation checks under [device coverage](#device-coverage).
- The owner deferred signing, provisioning, and TestFlight. Track signing prerequisites under [release readiness](#release-readiness) and physical iPhone install and smoke testing under [device coverage](#device-coverage).

### Phase 7 — Cross-platform QA, release readiness and documentation

**Purpose:** Establish feature parity and release confidence.

The [Phase 6 handoff](#phase-6-handoff-to-phase-7) records the implementation evidence, the unfinished acceptance checks, and the reason signing was deferred.

#### Functional regression matrix

- [ ] Add, edit and delete vehicles.
- [ ] Add, edit and delete fuel entries.
- [ ] Three-way fuel calculator: amount + price, amount + quantity, price + quantity.
- [ ] Last-edited-field calculation behaviour.
- [ ] Full-tank and partial-fill mileage rules.
- [ ] Duplicate odometer hard validation.
- [ ] Impossible chronology hard validation.
- [ ] Insert-between-readings soft warning and correction flow.
- [ ] Dynamic entry numbering based on odometer chronology.
- [ ] History ordering and monthly grouping.
- [ ] Dashboard statistics and recent fills.
- [ ] Theme, distance unit, fuel unit and currency preferences.
- [ ] Empty states and first-entry onboarding behaviour.
- [ ] Export, share, and restore version 1 JSON backups through the native file pickers and share sheets on Android and iOS. Verify iOS Files access to local backups.
- [ ] Save and share CSV exports through the native file pickers and share sheets on Android and iOS.
- [ ] Use the installed apps offline on both platforms and verify vehicles, fuel entries, and preferences persist through a cold restart. Confirm the iOS Room database stays in private Application Support.
- [ ] Light and dark themes.
- [ ] Locale/time-zone and date-boundary cases.

#### Cross-platform data compatibility

- [ ] Android JSON backup → iOS restore through the documented first-run transfer journey. Use a file exported by the installed Android app and verify the transfer on the emulator and simulator, then repeat on physical devices.
- [ ] iOS JSON backup → Android restore through the reverse file-based transfer journey. Use a file exported by the installed iOS app and verify the transfer on the simulator and emulator, then repeat on physical devices.
- [x] Restore backup containing multiple vehicles and many entries.
- [x] Restore backup with unknown optional fields.
- [x] Reject malformed and unsupported backup versions safely.
- [x] Confirm database IDs/foreign keys remain consistent after restore.
- [x] Confirm statistics are recalculated, not persisted.
- [ ] Confirm no data is lost after app upgrade or database migration.

#### Device coverage

- [ ] Android emulator and physical Android device.
- [ ] iPhone simulator in small and large form factors.
- [ ] Install and exercise Fuel Garage on at least one physical iPhone after provisioning is available.
- [ ] Verify Android startup, app permissions, notifications if applicable, and edge-to-edge behaviour.
- [ ] Verify iOS date selection, back navigation including edge swipe, safe areas, system bars, and supported orientations.
- [ ] Light and dark appearance.
- [ ] Large text/Dynamic Type, VoiceOver, focus order and accessibility sizing.
- [ ] Keyboard open/close and form scrolling.
- [ ] App background/foreground and process restart.
- [ ] Fresh install and upgrade from an existing Android installation.

#### Release readiness
- [x] Android release build and regression tests pass.
- [ ] Confirm the Apple Developer signing team and provisioning ownership. Configure signing and provisioning for physical iPhone testing and App Store Connect distribution.
- [ ] iOS archive and TestFlight build succeed.
- [x] Confirm the iOS build contains no Android framework dependencies.
- [ ] Privacy policy accurately describes local storage, backup files and sharing.
- [ ] App Store privacy declarations match actual app behaviour.
- [ ] App Store screenshots, description, keywords and support details are prepared.
- [ ] Play Store listing remains accurate for Android.
- [ ] Versioning and release notes are aligned across platforms.

**Phase 7 automated verification (so far)**

- `:app:assembleRelease` succeeded locally (including `lintVitalRelease`), `:app:testDebugUnitTest` passed (1/1), `:shared:testAndroidHostTest` passed (30/30), and `:shared:iosSimulatorArm64Test` passed (45/45).
- `xcodebuild -project iosApp/FuelGarage.xcodeproj -scheme FuelGarage -configuration Debug -destination 'generic/platform=iOS Simulator' ARCHS=arm64 build` succeeded locally on macOS.
- `BackupPersistenceTest` now verifies multi-vehicle/many-entry restores (preserving IDs, foreign keys, and recalculated statistics), unknown optional fields at all JSON levels, and rejection of malformed JSON, unsupported versions, duplicate/zero IDs, empty vehicles, and unknown enums without mutating existing data. `PlatformFormattingTest` adds year-boundary and compact local-date round-trips.

**Open verification**

- Physical file transfers between installed Android and iOS apps (`Android JSON -> iOS`, `iOS JSON -> Android`), installed-app database upgrade checks, and the full interactive functional regression matrix still need emulator/simulator and physical-device runs.
- Small/large iPhone, physical-device, accessibility, appearance, keyboard, process restart, and fresh-install/upgrade checks need device runs.
- Signing, provisioning, iOS archive, and TestFlight remain deferred; store listings, privacy policy/disclosures, and coordinated versioning/release notes remain open.

**Exit criteria:**
- All critical functional and data compatibility tests pass.
- No known data-loss issue remains.
- Physical-device testing is complete.
- Store review requirements and privacy disclosures are ready.

---

## 6. Workstream sequencing and estimated effort

These are planning ranges for one developer using AI assistance, with access to the new MacBook. They are estimates, not commitments. Actual duration depends on the dependency compatibility proof-of-concept, the state of historical database migrations and the amount of Android-specific UI coupling found during audit.

| Phase | Estimated active effort | Primary output |
|---|---:|---|
| 0. Baseline audit | 3–5 days | Migration inventory and decisions |
| 1. Android safety baseline | 4–7 days | Regression tests and data safety |
| 2. KMP/CMP foundation | 4–7 days | Shared module and iOS proof-of-concept |
| 3. Shared domain | 4–8 days | Common business logic |
| 4. Persistence/preferences | 1–2 weeks | Cross-platform local data |
| 5. Shared UI | 2–4 weeks | Existing screens on both platforms |
| 6. Platform integrations | 4–8 days | Files, sharing and app packaging |
| 7. QA and release readiness | 1–2 weeks | Tested Android/iOS release candidates |

**Overall planning estimate:** approximately 10–16 weeks of active development as an initial hypothesis only. Re-estimate after Phases 0–2 using verified schema history, test coverage, the iOS proof of concept, CI setup and physical-device findings. Include explicit contingency; do not treat this range as a delivery commitment.

Android bug fixes and small stabilisation tasks can continue during the early phases. Avoid starting large Android-only features that would immediately need to be moved into shared code.

---

## 7. Branching and pull-request strategy

Do not perform the migration as one large PR.

Recommended approach:
- Keep `main` buildable and releasable.
- Use a long-lived migration branch only while the KMP foundation is being established.
- Merge small, reviewable PRs into the migration branch.
- Merge migration slices into `main` only when Android remains stable and the slice has passed its acceptance criteria.
- Use feature flags or temporary wiring only when needed; remove transitional code after both hosts use the shared implementation.
- Keep the documentation and architecture decisions updated with each major phase.
- Never merge an unverified database migration merely to unblock UI work.

Suggested PR sequence:
1. Migration audit, baseline tests and architecture decisions.
2. KMP/CMP skeleton and iOS simulator proof-of-concept.
3. Shared domain models and business logic.
4. Room KMP and preferences migration.
5. Shared UI theme and reusable components.
6. Shared Home/Dashboard/History screens.
7. Shared Fuel Entry and Settings screens.
8. iOS file and sharing integrations.
9. Cross-platform QA and release configuration.

Each PR must state:
- Scope and files affected.
- Android build/test results.
- iOS build/test results where applicable.
- Database/backup compatibility impact.
- Screenshots for UI changes.
- Rollback or recovery notes for persistence changes.

### Copilot review suggestions

Assess each Copilot suggestion against the original product requirements. Explain the proposed change, which platforms and workflows it affects, and whether it changes any requirement. Ask the project owner for explicit approval before editing, even when the suggestion preserves the requirements or the owner initially asks to address the comments. Implement only the approved items. [Project-wide Copilot review workflow](../AGENTS.md#copilot-review-suggestions)

---

## 8. Data safety and rollback policy

Data preservation is a release-blocking requirement.

1. Preserve the Android database filename and existing schema unless a reviewed migration explicitly requires a change.
2. Never use destructive database fallback as a migration strategy.
3. Test migrations with representative databases from every supported prior schema version.
4. Keep backup JSON version 1 readable on both platforms.
5. Before any database migration is shipped, test upgrade behaviour from an existing installed Android build.
6. Keep restore validation separate from the act of replacing live data.
7. Define what happens if database restore succeeds but preferences restoration fails, and test the recovery behaviour.
8. Do not introduce automatic cloud sync or background data transfer.
9. Keep the previous Android release available as a rollback path until the new Android build is verified.
10. A rollback must never require users to clear app data or reinstall in a way that deletes their database.

---

## 9. Risks and mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| KMP plugin/dependency incompatibility | Build instability | Prove the exact toolchain in Phase 2 before broad migration |
| Room KMP/iOS driver issue | Persistence rewrite or delay | Room proof-of-concept first; SQLDelight only as a documented fallback |
| Existing Android DB migration gaps | Data loss | Export schema, reconstruct migration history and test real upgrade paths |
| Android-only APIs spread through UI | Larger migration effort | Inventory imports and isolate platform APIs |
| UI differences on iOS | Poor parity | Use shared Compose UI and screenshot-based review |
| Date/time locale differences | Incorrect dates or grouping | Common date model, explicit timezone rules and regression tests |
| Backup incompatibility | User data transfer failure | Versioned cross-platform fixtures and bidirectional restore tests |
| iOS lifecycle differences | State loss or unexpected behaviour | Lifecycle-aware state ownership and physical-device testing |
| Xcode/signing/release setup | App Store delays | Configure early and validate a basic TestFlight build before final QA |
| Scope creep | Schedule expansion | Keep new features out of the migration scope |

---



### 9.1 Expanded risk controls and release-blocking gates

The following controls make the risks above testable. They are mandatory acceptance criteria, not optional recommendations.

| Risk | Required control | Release-blocking evidence |
|---|---|---|
| Android database upgrade can lose user data | Establish the complete set of schema versions that have shipped or remain installed in the supported population. Keep the existing Android database file and data in place; do not infer historical schemas from current entities. Remove destructive fallback only after explicit migration paths exist. | Exported schema snapshots; migration graph; representative on-device database fixtures for every supported starting version; automated upgrade tests asserting every vehicle, fuel entry, ID, relationship and setting survives. |
| A failed migration can leave data unrecoverable | Take a recoverable pre-upgrade database snapshot before a risky migration where operationally feasible; define safe failure behaviour and diagnostics. A backup is an additional recovery aid, never permission to ship destructive migration behaviour. | Failure-injection tests for migration exceptions, interrupted upgrades and reopen/retry; documented user recovery path; proof the previous database is not silently deleted. |
| Restore spans Room and a separate preferences store | Validate the complete backup before mutation. Snapshot database, settings and managed files; coordinate replacement through a durable journal with explicit states; block normal writes during restore; recover or roll back after process death. | Failure-injection tests at every boundary, including database success/settings failure, file promotion failure, app termination and rollback failure. Last known-good state must remain recoverable. |
| Android-to-iPhone transfer is not discoverable | Provide a first-run “Transfer from Android” journey and an equivalent Settings entry. Explain that transfer is a one-time file-based import, not sync. | Tested end-to-end journey on real Android and iPhone devices, including file sharing, Files/iCloud Drive or another user-selected transfer route, import confirmation and post-import record counts. |
| Backup JSON compatibility is only syntactic | Treat version 1 JSON as a public compatibility contract. Validate IDs, foreign keys, duplicate IDs, enum values, settings, date values, required fields, unknown optional fields and unsupported versions. | Checked-in fixtures produced by real released Android builds; malformed/edge-case fixtures; bidirectional Android↔iOS round-trip tests; clear rejection without modifying live data. |
| Timeline assumes too much unverified behaviour | Treat Phase 0, Phase 1 and the iOS proof of concept as discovery work. Re-estimate after evidence exists; do not convert the original 10–16 week range into a delivery commitment. | Updated estimate with remaining work, known blockers and contingency approved after Phase 2; explicit estimate confidence and assumptions. |
| Shared Compose UI masks iOS usability gaps | Validate keyboard, safe areas, navigation/back behaviour, accessibility text scaling, VoiceOver, focus order, touch targets, lifecycle and file-picker flows—not just screenshots. | Accessibility and usability checklist completed on simulator and physical iPhone at supported screen sizes and large text settings; documented intentional platform differences. |
| Date/time conversion changes calendar dates | Keep existing epoch-millisecond storage until separately approved. Define whether each field represents a local calendar date or an instant; use explicit timezone conversion at boundaries. | Tests for midnight boundaries, timezone changes, daylight-saving transitions where applicable, device timezone changes, CSV export and backup/restore on different timezone settings. |
| iOS build failures surface late | Add macOS CI as soon as the Xcode project exists; build the simulator target on every relevant PR and keep signing-dependent device/archive checks separate. | Green macOS simulator build and shared tests before broad code extraction; documented signing/TestFlight release check later. |
| Backup files expose private data or leak through temporary storage | Inventory every field in the archive; exclude credentials, device identifiers and unnecessary metadata. Use app-private temporary/staging directories, safe filenames, cleanup and accurate privacy disclosures. | Backup content review, temporary-file cleanup tests, attachment metadata/EXIF review, and privacy disclosure review against actual platform behaviour. |

#### 9.1.1 Android database preservation protocol

Before changing Room construction, schema or database location:

1. Identify every database schema version that has shipped to users or can still exist on supported installations. Use release history, tagged builds, Play distribution history and actual schema exports as evidence.
2. Enable Room schema export and commit the schema generated from the current version 3 source/build. Do not fabricate older schema snapshots from current entity definitions.
3. For every supported old version, obtain a representative database created by that version or an equivalent verified fixture. Record its provenance.
4. Implement explicit migration paths and test both schema correctness and data preservation. Assertions must cover row counts, primary keys, foreign keys, enum values, nullable fields, ordering and representative calculations.
5. Test upgrade from the currently installed Android app without clearing storage, uninstalling, or relying on a fresh install.
6. Remove destructive fallback only when all supported paths are covered. If a path is unknown or unsupported, fail safely and preserve the old database; never silently drop it.
7. Treat restore-from-backup as a secondary user recovery option, not as a substitute for upgrade safety.

If historical schema evidence cannot be recovered, stop the persistence migration and document the unresolved installed-user exposure. Do not guess a migration.

#### 9.1.2 Cross-platform restore protocol

A restore must be treated as a coordinated replacement across independent stores, not as one Room transaction:

1. Read the entire backup into isolated staging and validate its format/version, size, all records, settings, relationships, duplicate IDs, enum values and attachment references.
2. Reject invalid or unsupported data before touching live state. Unknown optional JSON fields may be ignored only when the version contract allows it; unknown enum values and unsupported required semantics must be rejected clearly.
3. Create a recoverable snapshot of current database, preferences and attachment files.
4. Acquire a restore lock that prevents edits, imports, backup creation and attachment deletion while replacement is in progress.
5. Apply database replacement transactionally, promote staged files using platform-supported atomic operations, and apply settings only after their prior values are safely journaled.
6. Persist a durable restore journal with operation ID and states such as prepared, database-applied, files-promoted, settings-applied and committed.
7. Mark committed only after all stores agree. Clean rollback material asynchronously after commit.
8. On failure or next-launch recovery, roll back to the previous complete state unless a commit can be proven complete. If rollback fails, preserve all snapshots and enter a recoverable restore-required state; do not allow normal writes to compound inconsistency.

The same logical guarantees apply on Android and iOS. Platform-specific filesystem limitations must be documented and tested rather than hidden behind a claim of universal atomicity.

#### 9.1.3 Android-to-iPhone first-run transfer journey

Accounts and cloud synchronisation remain out of scope. Therefore Android data does not appear automatically on a newly installed iPhone. The app must explain and support a user-driven, one-time transfer:

**Android source**
- In Android Settings, provide a clearly named “Move data to iPhone” action.
- Generate a portable backup using the agreed cross-platform format. During the initial migration, preserve JSON version 1 import compatibility; if a ZIP package becomes the canonical format, support the legacy JSON path and document the package version.
- Show the backup creation result, file name, size and a concise instruction to share/save it to a user-accessible destination such as Files-compatible cloud storage, local transfer or another sharing app.
- Do not claim the file was transferred until the Android share/export operation completes.

**iPhone destination**
- On first launch with no local records, offer “Import from Android” alongside the normal empty state. Keep the same action available later in Settings.
- Open the iOS document picker and allow the user to select the exported backup from Files or a user-selected provider.
- Validate and preview the backup before replacing or creating local records: vehicle count, fuel-entry count, settings and backup date. Do not expose unnecessary personal data in the preview.
- Require explicit confirmation before import. If the iPhone already contains data, explain that restore replaces current data and offer a safe pre-restore export/snapshot.
- Show a completion summary with imported counts and any settings applied. If validation or restore fails, retain the iPhone's existing data and provide a clear next step.

**Acceptance tests**
- Android export → transfer using at least two realistic user-selected routes → iPhone import on a physical device.
- Import from Files/iCloud Drive and from a common share target where supported.
- Cancelled picker, missing file, unsupported version, corrupt archive, low storage, duplicate import and interrupted restore.
- Verify vehicles, fuel entries, IDs/relationships, units, currency, theme and dates after import.
- Test the reverse iPhone → Android journey with the same fixture set.
- Clearly state in onboarding and Settings that this is a manual one-time transfer; subsequent changes are not synchronised.

#### 9.1.4 Backup compatibility contract and fixture matrix

Backup version 1 is a compatibility contract, not merely a JSON decoder input. Maintain versioned, immutable fixtures from representative released Android app versions and use the same fixture corpus on both platforms.

Required cases include:
- Smallest valid backup; multiple vehicles; large fuel-entry histories; full-tank and partial-fill entries.
- Existing IDs and valid vehicle references; duplicate IDs; missing vehicle references; orphan fuel entries.
- Every supported enum value, plus unknown/unsupported enum values.
- Missing required fields, null optional fields, unknown optional JSON fields, malformed JSON and unsupported schema versions.
- Empty settings, known settings, unknown setting values and invalid units/currency.
- Date values around local midnight, timezone changes and daylight-saving boundaries.
- Duplicate records, invalid numeric values, negative values where prohibited, overflow/large values and inconsistent counts.
- Large files, truncated files, checksum/length mismatch and attachment-reference mismatch if the package includes attachments.

For every accepted fixture, assert the imported records and settings, then export again and verify semantic equivalence. For every rejected fixture, assert that live database, settings and files remain unchanged. Preserve original IDs where valid; never silently regenerate IDs in a way that breaks references.

#### 9.1.5 Date and timezone semantics

The existing persisted date representation is epoch milliseconds. Before moving date code into commonMain, classify each date field as either:
- a **calendar date** (the user-selected day, independent of timezone), or
- an **instant** (a point on the UTC timeline).

Do not treat these concepts interchangeably. Preserve the current user-visible day and CSV output for existing records. Define one shared conversion boundary and test:
- entries near midnight in positive and negative UTC offsets;
- export on a device whose timezone differs from the timezone used when the entry was created;
- timezone changes between entry creation and viewing/export;
- daylight-saving gaps/overlaps on applicable zones;
- Android backup restored on iOS and vice versa.

Do not change stored epoch values or reinterpret historical dates without a separately reviewed data migration and compatibility decision.

#### 9.1.6 iOS usability, accessibility and device acceptance

“Near-identical UI” means matching Fuel Garage's hierarchy and visual language while still behaving correctly on iOS. It does not mean forcing Android system conventions onto iPhone.

The iOS acceptance checklist must include:
- Safe-area and notch/home-indicator handling on supported device sizes.
- Keyboard appearance, focus movement, form scrolling, dismissal and validation visibility.
- Back navigation and cancellation behaviour appropriate to iOS.
- Dynamic Type/large text, VoiceOver labels and reading order, focus order, contrast and minimum touch targets.
- Light/dark appearance, orientation and lifecycle/background-resume behaviour.
- Document picker, Files permissions and share sheet cancellation/failure.
- Physical-device checks in addition to simulator screenshots.

Record any intentional platform-specific difference and its reason. Screenshot parity alone cannot pass this gate.

#### 9.1.7 Early macOS/iOS CI

As soon as the Xcode project is introduced in Phase 2:
- Add a macOS GitHub Actions workflow that selects the documented Xcode version and builds the iOS simulator target.
- Run shared common tests and Android compilation on relevant PRs; keep the iOS simulator build as a required check for shared/iOS-affecting changes.
- Cache Gradle/Xcode dependencies where safe, but do not let cache state mask reproducibility.
- Keep code signing, provisioning and TestFlight upload out of ordinary PR checks; add a separate protected release workflow when credentials are configured.
- Record the exact local and CI build commands in the developer setup guide.
- Test the workflow with a clean checkout, not only a warmed developer machine.

#### 9.1.8 Re-estimation and contingency

The original 10–16 week range is a preliminary planning hypothesis, not a commitment. It must be re-estimated after:
1. Phase 0 confirms the real released database history, platform coupling and backup behaviour.
2. Phase 1 establishes the actual regression-test baseline and data fixtures.
3. Phase 2 proves the selected Kotlin/Gradle/AGP/Room/Xcode combination on the MacBook and iOS simulator.

The revised estimate must separate active engineering effort from elapsed calendar time, include time for historical schema recovery, failure-injection tests, physical-device access, CI/signing and App Store preparation, and state explicit contingency. If any critical dependency or migration history remains unknown, mark the estimate low-confidence rather than compressing the schedule.


## 10. MacBook and development environment setup

The MacBook becomes the primary environment for iOS builds and simulator testing. Android Studio can continue to be used for both Android and shared Kotlin work.

Initial setup checklist:
- [ ] Install a current stable Xcode version compatible with the selected KMP toolchain.
- [ ] Install Xcode command-line tools and accept the license.
- [x] Install Android Studio and required Android SDK/platform/build tools.
- [x] Install/configure the JDK required by the selected Gradle/AGP versions.
- [ ] Verify Git, GitHub authentication and repository access.
- [x] Clone the repository and run the current Android build before making changes.
- [x] Open the generated `iosApp` project in Xcode once Phase 2 creates it.
- [x] Configure an iOS simulator runtime.
- [ ] Configure Apple Developer signing only when device/TestFlight distribution is needed.
- [x] Record reproducible setup/build/test commands in project documentation.

Android Studio, SDK platforms 36 and 36.1, the Gradle JDKs, and the iOS simulator runtime are present. The archived baseline built in this checkout, and Phase 4 built and launched the Xcode simulator app. Xcode works with an explicit `DEVELOPER_DIR`. Keep the stable-Xcode and command-line setup checks open until the selected default toolchain and license are verified. Repository reads work. Authenticated GitHub access for repository administration remains unverified. Apple Developer signing is tracked under [Phase 7 release readiness](#release-readiness).

The exact Xcode, JDK, Kotlin, Compose and Gradle versions must be selected as a compatible set, not independently upgraded.

---

## 11. Definition of done

The migration is complete when all of the following are true:

- [x] Fuel Garage builds and runs as an Android application.
- [x] Fuel Garage builds and runs as an iOS application.
- [x] Both platforms use the same shared Compose UI for the primary screens.
- [x] Both platforms use the same mileage engine, fuel calculator and chronology rules.
- [x] Both platforms remain fully usable offline.
- [ ] Android users retain existing database contents after upgrades.
- [ ] Android and iOS can exchange version 1 JSON backups in both directions.
- [ ] CSV export and file sharing work on both platforms.
- [x] Theme, units and currency preferences persist on both platforms.
- [ ] Light/dark visual parity is reviewed and accepted.
- [x] Automated shared tests and platform-specific regression tests pass.
- [ ] Physical iPhone testing is complete.
- [ ] Play Store and App Store release configurations are documented.
- [ ] Privacy disclosures accurately reflect the app's local-first behaviour.

Phases 0–6 implementation and Phase 7 automated validation (`:app:assembleRelease`, `:app:testDebugUnitTest`, `:shared:testAndroidHostTest`, `:shared:iosSimulatorArm64Test`, and iOS simulator `xcodebuild`) are complete. Keep the remaining acceptance boxes open until installed-app device/simulator QA, bidirectional file-transfer verification, Android upgrade testing, store/privacy documentation, and deferred signing/physical iPhone testing are completed.

---

## 12. Immediate next actions

The shared UI merged in Phase 5, and Phase 6 platform integrations/packaging are complete. Automated Phase 7 compatibility and release-build checks are verified.

1. Run the installed-app functional regression matrix, light/dark visual parity review, and Android ↔ iOS file-transfer / CSV checks on the Android emulator/device and iPhone simulator (including small/large sizes, edge-swipe back navigation, keyboard/date behaviour, and accessibility).
2. Verify an in-place Android upgrade from an existing installed build without data loss.
3. Complete the privacy policy, store privacy disclosures, store assets, and coordinated versioning/release notes.
4. Configure Apple Developer signing/provisioning, run physical iPhone testing, and archive for TestFlight when ready (currently deferred).
5. Observe a failing `ios` CI check blocking an applicable PR under the active `main` ruleset.

---

## 13. Reference documentation

Use official documentation and re-check version compatibility when each implementation phase begins:

- [Kotlin Multiplatform documentation](https://kotlinlang.org/docs/multiplatform.html)
- [Compose Multiplatform documentation](https://kotlinlang.org/docs/multiplatform/compose-multiplatform.html)
- [Recommended KMP project structure](https://kotlinlang.org/docs/multiplatform/multiplatform-project-recommended-structure.html)
- [Android Kotlin Multiplatform guidance](https://developer.android.com/kotlin/multiplatform)
- [Room KMP documentation](https://developer.android.com/kotlin/multiplatform/room)
- [DataStore documentation](https://developer.android.com/topic/libraries/architecture/datastore)
- [Apple Xcode documentation](https://developer.apple.com/documentation/xcode)
- [Apple App Store review guidelines](https://developer.apple.com/app-store/review/guidelines/)

---

**Final architectural recommendation:** Kotlin Multiplatform + Compose Multiplatform, with a shared Kotlin domain/data/UI module, the existing Android application retained as its host, and a new Xcode iOS host. Proceed incrementally, with database safety and shared business-rule tests ahead of UI migration.

## Running the Phase 2 shared screen locally

Open the repository root in Android Studio. Install Android SDK platforms 36 and 36.1, select JDK 21 for Gradle, and start an Android emulator. From the repository root, run:

```sh
./gradlew :app:installDebug :app:testDebugUnitTest :shared:testAndroidHostTest
adb shell am start -n com.example.mileagetracker/.SharedScreenActivity
```

Run the common tests on the iPhone simulator with `./gradlew :shared:iosSimulatorArm64Test` after setting `DEVELOPER_DIR` as shown below.

The debug activity displays the shared Fuel Garage introduction. The ordinary Android launcher opens the vehicle tracker.

The app targets iOS 17.2 or later. On a Mac with Xcode and an iOS simulator runtime installed, open `iosApp/FuelGarage.xcodeproj`, select the FuelGarage scheme and an iPhone simulator, and press Run. The target builds the Kotlin framework through Gradle before compiling the Swift host. The first build needs internet access to resolve Gradle and Kotlin/Native dependencies. To build the Apple Silicon simulator target from the repository root:

```sh
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
xcodebuild -project iosApp/FuelGarage.xcodeproj -scheme FuelGarage \
  -configuration Debug -destination 'generic/platform=iOS Simulator' ARCHS=arm64 build
```
