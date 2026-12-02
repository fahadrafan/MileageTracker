# Fuel Garage — iOS / Kotlin Multiplatform Migration Plan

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

### Phase 0 — Baseline audit and migration design

**Purpose:** Establish exactly what is being migrated before changing the build.

Tasks:
- [ ] Confirm the current `main` branch and record the baseline commit.
- [ ] Inventory all Kotlin files and classify them as common candidate, Android-only, or requiring redesign.
- [ ] Inventory every Android/JVM import in data, domain, ViewModel, navigation and UI packages.
- [ ] Inventory all Gradle plugins and dependencies; verify stable KMP/CMP support and version compatibility.
- [ ] Review Room schema history, database version 3, entity definitions, converters and all migration code.
- [ ] Determine whether any released/installed app versions have database schemas older than version 3.
- [ ] Inspect the current backup JSON schema, version 1, and representative backup files.
- [ ] Inventory all settings keys and their stored values.
- [ ] Record existing Android screen screenshots/prototypes as visual parity references.
- [ ] Decide iOS bundle identifier, display name and signing ownership before release configuration.
- [ ] Document MacBook/Xcode setup and minimum supported iOS version.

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

### Phase 1 — Protect the Android baseline

**Purpose:** Make the current Android behaviour measurable and safe to refactor.

Tasks:
- [ ] Create/verify a known-good Android baseline build.
- [ ] Run current unit tests and record baseline results.
- [ ] Add unit tests for mileage calculations and verified mileage records.
- [ ] Add tests for total distance, total fuel, total spend, cost per km and empty-entry cases.
- [ ] Add chronology validation tests: duplicate odometer, invalid ordering, insertion between readings and edit-mode exceptions.
- [ ] Add fuel calculator tests for all three input combinations and last-edited-field behaviour.
- [ ] Add tests for dynamic entry numbering/order; ensure numbers are not persisted.
- [ ] Add backup version 1 serialization/deserialization tests and malformed/unsupported backup tests.
- [ ] Add CSV escaping and date-format tests.
- [ ] Capture representative Android screenshots for Home, Dashboard, History, Fuel Entry and Settings in light/dark themes.
- [ ] Add a manual regression checklist for vehicle and fuel-entry CRUD.
- [ ] Investigate and document the current destructive Room fallback before changing it.
- [ ] Enable Room schema export and commit a current schema snapshot, after confirming the correct schema export configuration.
- [ ] Reconstruct and test any required migrations from historical database versions. Do not invent migrations from the current entity classes alone.
- [ ] Replace destructive fallback only when explicit migration coverage is available and tested.

**Deliverables:**
- Reliable domain regression test suite.
- Android visual reference set.
- Exported current Room schema and migration assessment.
- Documented Android baseline build/test results.

**Exit criteria:**
- Core business rules have automated regression coverage.
- Existing Android data has a documented preservation path.
- Android still builds and passes its baseline tests.

**Critical gate:** No KMP database migration begins until the Room schema and existing-user migration strategy are understood.

### Phase 2 — KMP/CMP project foundation

**Purpose:** Prove the build architecture without moving the existing application all at once.

Tasks:
- [ ] Create a dedicated migration branch from the stable Android baseline.
- [ ] Add the `:shared` KMP module and configure common, Android and iOS source sets.
- [ ] Add Compose Multiplatform and the Compose compiler plugin using compatible stable versions.
- [ ] Configure iOS targets for Apple Silicon device and simulator architectures.
- [ ] Keep `:app` as the Android application module.
- [ ] Add the Xcode `iosApp` project and link the generated shared framework.
- [ ] Implement the smallest possible shared Compose screen as a proof of concept.
- [ ] Confirm the Android host can display that shared screen.
- [ ] Confirm the iOS simulator can display the same shared screen.
- [ ] Add a shared unit test and run it on the available targets.
- [ ] Add a basic CI workflow for Android compilation and shared tests; add macOS/iOS build validation when the Xcode project is ready.
- [ ] Document exact local setup commands for Android Studio, Xcode and Gradle.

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
- [ ] Move or recreate domain-only models in `commonMain`.
- [ ] Remove Room annotations from domain models if persistence/domain separation requires distinct database entities and domain models.
- [ ] Move the three-way fuel calculator into common code.
- [ ] Move chronology validation into common code.
- [ ] Move `MileageCalculator` into common code without changing its formulas or semantics.
- [ ] Replace JVM-only date/time calls in shared domain code.
- [ ] Keep persisted date values in the existing epoch-millisecond representation unless a separately reviewed migration is justified.
- [ ] Add common tests for every moved rule.
- [ ] Update Android code to consume the shared implementation.
- [ ] Delete old duplicate implementations only after Android tests prove parity.

**Deliverables:**
- Shared domain module/package.
- Shared unit tests.
- Android app consuming the shared domain implementation.

**Exit criteria:**
- One authoritative implementation for each business rule.
- All domain regression tests pass.
- Android output matches the pre-migration baseline for representative data.
- No Android framework dependency exists in the migrated common domain code.

### Phase 4 — Shared persistence and preferences

**Purpose:** Provide durable, offline storage on both platforms without losing Android data.

#### Database tasks
- [ ] Validate Room KMP against the exact selected Kotlin/AGP versions.
- [ ] Configure the Android and iOS SQLite drivers.
- [ ] Move Room entities, DAOs, converters and database declaration into the appropriate shared source set.
- [ ] Provide platform-specific database construction and file-path configuration.
- [ ] Preserve the Android database filename `fuel_garage.db`.
- [ ] Preserve the existing database schema and foreign-key behaviour.
- [ ] Add explicit migration paths for supported prior database versions.
- [ ] Ensure no production path silently drops a user's database.
- [ ] Keep database creation and migration logic out of Compose screens.
- [ ] Add database tests for CRUD, foreign keys, cascades, ordering and transactions on Android and iOS.
- [ ] Verify database close/reopen and app restart behaviour on both platforms.

#### Preferences tasks
- [ ] Validate Preferences DataStore KMP and its platform file configuration.
- [ ] Preserve existing keys and values for theme, distance unit, fuel unit and currency.
- [ ] If DataStore KMP is unsuitable, retain Android DataStore behind the shared repository contract and provide an iOS implementation using an appropriate local store.
- [ ] Test default values and invalid/unknown stored values.
- [ ] Test settings persistence across app restarts.

#### Restore and backup tasks
- [ ] Preserve backup JSON version 1 field names and meanings.
- [ ] Parse and validate backup content before replacing live data.
- [ ] Define failure behaviour for database restore and settings restore; do not assume a Room transaction includes a separate preferences store.
- [ ] Ensure replace-style restore cannot leave partial or inconsistent state.
- [ ] Add cross-platform backup fixtures and round-trip tests.
- [ ] Verify an Android-created backup restores on iOS and an iOS-created backup restores on Android.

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
- [ ] Move reusable Compose components into common UI.
- [ ] Move the current Fuel Garage theme into common UI while preserving the established light/dark palette.
- [ ] Keep the existing Android UI screenshots/prototypes as acceptance references.
- [ ] Audit Android-specific Compose APIs and replace or isolate them.
- [ ] Move ViewModels to a stable multiplatform-compatible lifecycle implementation, or use common state holders where that is simpler and more reliable.
- [ ] Preserve StateFlow-driven UI state and existing validation messages.
- [ ] Select a multiplatform-compatible navigation implementation and preserve route/argument behaviour.
- [ ] Recreate Android navigation/back behaviour on iOS where appropriate.
- [ ] Keep system bars, status bar, keyboard and safe-area behaviour platform-aware.
- [ ] Preserve keyboard-aware scrolling and form behaviour on both platforms.
- [ ] Preserve empty states and the existing onboarding FAB behaviour.
- [ ] Verify light and dark theme parity.
- [ ] Avoid introducing iOS-only visual redesign unless required by usability or platform conventions.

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
- [ ] Retain Android document picker / Storage Access Framework.
- [ ] Retain Android share sheet.
- [ ] Verify Android backup import/export and CSV export after UI migration.
- [ ] Verify app startup, permissions, notifications (if any) and edge-to-edge behaviour.

#### iOS
- [ ] Implement iOS Files/document picker integration for JSON import and JSON/CSV export.
- [ ] Implement iOS share sheet.
- [ ] Define app display name and bundle identifier.
- [ ] Add app icon and launch/splash configuration.
- [ ] Configure supported iOS deployment target and device orientations.
- [ ] Verify keyboard, date selection, back navigation, safe areas and system bars.
- [ ] Verify local database storage and backup file access.
- [ ] Verify the app works fully offline.
- [ ] Configure signing, provisioning and TestFlight distribution.

#### Shared export/import
- [ ] Keep JSON serialization and CSV generation in shared code where possible.
- [ ] Keep file picking, file writing and sharing in platform adapters.
- [ ] Test CSV escaping, date formatting, units and currency labels.
- [ ] Test large backup files and invalid-file feedback.

**Exit criteria:**
- Backup, restore, CSV export and sharing work on both platforms.
- iOS app can be installed and exercised on a physical iPhone.
- No Android framework class leaks into the iOS application.

### Phase 7 — Cross-platform QA, release readiness and documentation

**Purpose:** Establish feature parity and release confidence.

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
- [ ] JSON backup and restore.
- [ ] CSV export and share.
- [ ] Offline use and restart persistence.
- [ ] Light and dark themes.
- [ ] Locale/time-zone and date-boundary cases.

#### Cross-platform data compatibility

- [ ] Android JSON backup → iOS restore.
- [ ] iOS JSON backup → Android restore.
- [ ] Restore backup containing multiple vehicles and many entries.
- [ ] Restore backup with unknown optional fields.
- [ ] Reject malformed and unsupported backup versions safely.
- [ ] Confirm database IDs/foreign keys remain consistent after restore.
- [ ] Confirm statistics are recalculated, not persisted.
- [ ] Confirm no data is lost after app upgrade or database migration.

#### Device coverage

- [ ] Android emulator and physical Android device.
- [ ] iPhone simulator in small and large form factors.
- [ ] At least one physical iPhone.
- [ ] Light and dark appearance.
- [ ] Large text/accessibility sizing.
- [ ] Keyboard open/close and form scrolling.
- [ ] App background/foreground and process restart.
- [ ] Fresh install and upgrade from an existing Android installation.

#### Release readiness
- [ ] Android release build and regression tests pass.
- [ ] iOS archive and TestFlight build succeed.
- [ ] Privacy policy accurately describes local storage, backup files and sharing.
- [ ] App Store privacy declarations match actual app behaviour.
- [ ] App Store screenshots, description, keywords and support details are prepared.
- [ ] Play Store listing remains accurate for Android.
- [ ] Versioning and release notes are aligned across platforms.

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

**Overall planning estimate:** approximately 10–16 weeks of active development, with possible variation if database migration or library compatibility requires an alternative.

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

## 10. MacBook and development environment setup

The MacBook becomes the primary environment for iOS builds and simulator testing. Android Studio can continue to be used for both Android and shared Kotlin work.

Initial setup checklist:
- [ ] Install a current stable Xcode version compatible with the selected KMP toolchain.
- [ ] Install Xcode command-line tools and accept the license.
- [ ] Install Android Studio and required Android SDK/platform/build tools.
- [ ] Install/configure the JDK required by the selected Gradle/AGP versions.
- [ ] Verify Git, GitHub authentication and repository access.
- [ ] Clone the repository and run the current Android build before making changes.
- [ ] Open the generated `iosApp` project in Xcode once Phase 2 creates it.
- [ ] Configure an iOS simulator runtime.
- [ ] Configure Apple Developer signing only when device/TestFlight distribution is needed.
- [ ] Record reproducible setup/build/test commands in project documentation.

The exact Xcode, JDK, Kotlin, Compose and Gradle versions must be selected as a compatible set, not independently upgraded.

---

## 11. Definition of done

The migration is complete when all of the following are true:

- [ ] Fuel Garage builds and runs as an Android application.
- [ ] Fuel Garage builds and runs as an iOS application.
- [ ] Both platforms use the same shared Compose UI for the primary screens.
- [ ] Both platforms use the same mileage engine, fuel calculator and chronology rules.
- [ ] Both platforms remain fully usable offline.
- [ ] Android users retain existing database contents after upgrades.
- [ ] Android and iOS can exchange version 1 JSON backups in both directions.
- [ ] CSV export and file sharing work on both platforms.
- [ ] Theme, units and currency preferences persist on both platforms.
- [ ] Light/dark visual parity is reviewed and accepted.
- [ ] Automated shared tests and platform-specific regression tests pass.
- [ ] Physical iPhone testing is complete.
- [ ] Play Store and App Store release configurations are documented.
- [ ] Privacy disclosures accurately reflect the app's local-first behaviour.

---

## 12. Immediate next actions

The first implementation work should be limited to Phase 0 and Phase 1.

1. Review and approve this migration plan.
2. Confirm the new MacBook has Xcode installed and can build the current repository's Android app.
3. Create the source-file/dependency migration inventory.
4. Resolve the Room schema-export and destructive-fallback risk.
5. Add regression tests around mileage, chronology, fuel calculations and backup compatibility.
6. Only then create the KMP/CMP proof-of-concept branch.

**Do not move all screens, change the database engine, or rewrite the navigation in the first migration PR.** The safest first technical milestone is a minimal shared module that builds on both platforms while the existing Android app continues to work.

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
