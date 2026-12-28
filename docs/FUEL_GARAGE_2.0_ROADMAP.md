# Fuel Garage 2.0 — Android Enhancement Roadmap

> **Status** — Refuelling Gap complete on Android · Workstream 1 acceptance passed locally · Gate 0 review pending
> **Implementation gate:** Android baseline and data-safety readiness (Gate 0); iOS completion is not required.
> **Platforms:** Android only for all future features. Existing iOS implementation is frozen and retained.
> **Scope rule:** Owner decision, 2026-12-11: defer iOS development and distribution to prioritize Android. Resume only with explicit owner approval. Preserve existing iOS source and project configuration; avoid unnecessary shared-code breakage, but iOS parity, builds, device testing and release are not gates for Android. This decision supersedes earlier cross-platform requirements and iOS migration dependencies in related plans.

---

## 1. Product direction

Fuel Garage 2.0 adds practical data protection, easier fuel-entry capture, and scanning capabilities while preserving the product's existing principles:

- Offline-first and privacy-conscious.
- No mandatory Fuel Garage account, Firebase dependency, or application backend.
- Existing fuel calculations and chronology rules remain the source of truth.
- No unnecessary redesign of stable screens.
- Reuse existing shared business rules and data contracts where practical; new functionality targets Android only.
- All new features must preserve existing user data and support migration/restore safely.

### Explicitly excluded

- Mileage efficiency drop alerts and related maintenance warnings.
- Automatic diagnosis or claims that a mileage change identifies a mechanical fault.
- General cloud synchronization or multi-device live sync.
- Maintenance reminders, subscriptions, fleet features, and other unapproved additions.

## 2. Delivery order and release gate

The following is the approved order. Feature implementation and release target Android after Gate 0.

| Order | Workstream | Delivery intent |
|---|---|---|
| 0 | Android baseline readiness | Verify Android build, data safety and regression coverage. |
| 1 | Local backup and restore enhancements | Manual ZIP export, validation, safe replacement and legacy JSON restore. |
| 2 | UPI app launch | Separate Save and Open UPI App action, INR-only, Android launch behaviour. |
| 3 | Attachments and backup integration | Up to five images per fuel entry, camera and gallery, optimized storage, and optional image inclusion in backups. |
| 4 | OCR scanning | Receipt and odometer extraction with mandatory user review. |
| 5 | Google Drive backup | Manual upload and restore, weekly scheduling, authorization, upload retries and retention. Design review deferred. |

**Owner decision — 20 December 2026.** Deliver local backup and restore before attachments. Workstream 3 adds images to the same archive format. Each manual backup starts with **Include images** on. Exclusion requires confirmation and applies only to that backup. All Google Drive work moves to Workstream 5 for further discussion, including weekly uploads.

### Refuelling Gap — completed on Android, 20 December 2026

Refuelling Gap is complete on `main`. [PR #28](https://github.com/fahadrafan/MileageTracker/pull/28) merged the final fixes, including placement review when a new fuel entry conflicts with a recorded gap.

- Drivers can record missing fills in Add or Edit Fuel and manage gaps in Fuel History. Conflicting changes require review before saving.
- Verified mileage and cost per kilometre exclude intervals that cross gaps. Dashboard tooltips explain when verified mileage resumes. The arithmetic average of verified mileage remains unchanged.
- JSON backup v2 preserves gap placement and details. Version 1 backups still restore with no gaps.

**Verification** — 134 automated tests passed across 72 host tests, 47 Android device tests and 15 Compose UI tests. See the [implementation plan](refuellling-gap/REFUELLING_GAP_IMPLEMENTATION_PLAN.md), [release notes](refuellling-gap/RELEASE_NOTES_REFUELLING_GAP.md) and [defect checklist](refuellling-gap/REFUELLING_GAP_DEFECT_RESOLUTION_PLAN.md).

**Gate 0** — The owner approved Refuelling Gap ahead of Gate 0 on 11 December 2026. The [Workstream 1 results](#45-acceptance-criteria) provide Android build, backup and device evidence. The separate baseline review remains open. The Android reinstall and restore policy (DEF-09) remains deferred.

### Shared Add Fuel / Edit Fuel layout

All optional additional data inputs must use a single reusable inline **Additional inputs** section below the existing primary inputs and above save actions. The row shows a right chevron when collapsed and a down chevron when expanded. New forms default collapsed; edit forms with existing optional data initially expand. Preserve entered values on collapse, show a subtle populated indicator, and expand to reveal optional validation errors. Use accessible shared Compose Multiplatform UI, smooth expansion and consistent Android behaviour. Preserve the existing primary form layout.

Refuelling Gap established this reusable section for the gap switch, reason and notes. Workstream 3 will extend it with receipt attachments. Receipt OCR is part of attachment controls; odometer OCR remains beside the odometer input; UPI remains in the save action area. Do not expose controls for unimplemented features. See the detailed Refuelling Gap plan for state and interaction acceptance criteria. Each relevant workstream must test collapse/expand, retained data, edit initial state, validation, accessibility and Android behaviour.

## 3. Current repository baseline and constraints

The plan was reviewed against the current repository documentation and implementation on `main`.

### Existing architecture and behaviour

- Android currently uses Kotlin, Jetpack Compose, MVVM, StateFlow, Room, repositories, and DataStore.
- The documented architecture is UI → ViewModel → Repository → Room.
- The existing backup implementation is `shared/src/commonMain/kotlin/com/example/mileagetracker/backup/BackupAndRestoreManager.kt`.
- JSON backup v2 includes vehicles, fuel entries, refuelling gaps and settings.
- Existing restore replaces vehicles, fuel entries, refuelling gaps and settings in one Room transaction. Android uses legacy DataStore preferences only to initialize missing Room settings.
- Existing backup documentation describes a storage-agnostic JSON engine and Android Storage Access Framework integration.
- The current fuel-entry entity is `shared/src/commonMain/kotlin/com/example/mileagetracker/data/entity/FuelEntry.kt`.
- Room uses schema v6 with `exportSchema = true`. Snapshots for versions 3, 4, 5 and 6 are checked in.
- The iOS migration plan already identifies database migration safety, JVM/Android framework coupling, and backup/restore portability as risks to resolve during migration.
- Each vehicle stores its own currency code; `app_settings.currency` provides the default currency for newly added vehicles (including INR).

### Non-negotiable migration safeguards

1. Do not replace or duplicate the existing mileage engine. Shared code must continue to use the established mileage calculation semantics.
2. Do not bypass existing fuel-entry validation or odometer chronology validation when data comes from UPI-assisted entry, attachments, or OCR.
3. Do not introduce destructive database migration as a shortcut. Resolve the existing schema-export/migration concerns against the current Android baseline before adding attachment tables or other persistent fields.
4. Preserve compatibility with JSON backup versions 1 and 2. Existing users must be able to restore legacy JSON backups after the new archive format is introduced.
5. Keep file storage, camera, gallery, payment launching, background scheduling, OCR engines, and cloud-provider SDKs behind platform-specific interfaces.
6. Respect Android background scheduling and payment-app discovery limitations.

## 4. Workstream 1 — Local backup and restore enhancements

### 4.1 Scope

- Create and restore a single portable ZIP through the Android document picker, entirely offline.
- Reuse the current JSON engine for vehicles, fuel entries, refuelling gaps and settings. Keep standalone JSON v1 and v2 readable.
- Stage and validate the archive locally. Keep image controls and attachment file handling in Workstream 3. Scheduling, authorization, upload queues, retry and cloud retention belong to Workstream 5.

### 4.2 Archive layout

```text
fuel_garage_backup_YYYYMMDDHHmm.zip
├── backup.json
└── manifest.json
```

- `backup.json` contains the versioned app data. The package version is independent of the JSON payload version.
- `manifest.json` records the package version, creation time, payload version, integrity checks and image inventory (Section 14.3). Workstream 1 writes an empty inventory and records that no images existed.
- Workstream 3 adds `attachments/<stable-attachment-id>.jpg` or `.png` and the corresponding payload references when images are included. Omit the directory when there are no files. Never store absolute device paths.
- A reader that cannot restore an archive's attachments or payload version must reject it before replacing data. Never silently strip images.

### 4.3 Filename and timestamp rules

- Use the exact lowercase prefix `fuel_garage_backup_`.
- Use `yyyyMMddHHmm` for the timestamp.
- Use the device's local time zone for the human-readable filename unless implementation review identifies a timestamp collision/ordering concern; record the final rule in tests and documentation.
- The manifest must store an unambiguous timestamp (including UTC offset or UTC instant), independently of the filename.
- Handle two backups created in the same minute without overwriting either archive (for example, a deterministic collision suffix).
- Use `.zip` for the archive extension. Keep `backup.json` as the JSON payload inside the ZIP.

### 4.4 Compatibility and restore

- Accept standalone JSON v1 and v2. Preserve v2 gap details and placement.
- Validate the complete ZIP, versions, paths, sizes, checksums and record relationships before any live change (Section 14.3).
- Explain that restore replaces existing data and require confirmation. Restore records and settings in one Room transaction. Section 14.4 extends recovery to managed files once attachments exist.
- Clean up incomplete temporary exports without overwriting a previous backup. Apply no automatic retention to user-exported local files.

### 4.5 Acceptance criteria

- [x] Manual ZIP export and restore work offline without a Drive connection or image controls.
- [x] Timestamped filenames never overwrite another backup, including same-minute exports.
- [x] The ZIP contains only `backup.json` and `manifest.json`. The manifest records zero images and a valid payload checksum.
- [x] Standalone JSON v1 and v2 restore, including gap details and placement in v2.
- [x] A local ZIP round trip preserves all vehicles, fuel entries, gaps and settings.
- [x] Corrupt, oversized or unsupported archives are rejected before replacement.
- [x] Cancellation and failed or interrupted restores leave the original data recoverable.

**24 December 2026 · Workstream 1 passed all seven acceptance criteria on the local PR #29 changes.**

#### Automated verification

The Gradle XML reports show 177 passes, zero failures, zero errors and zero skips. The owner also confirmed that the debug build and installation passed.

| Suite | Passed | Environment |
|---|---:|---|
| `:shared:testAndroidHostTest` | 104 | JVM |
| `:app:testDebugUnitTest` | 1 | JVM |
| `:shared:connectedAndroidDeviceTest` | 56 | CPH2585, Android 16 |
| `:app:connectedDebugAndroidTest` | 16 | CPH2585, Android 16 |

- The device suite passed `cancelledSlowPreparationCannotReplaceNewerPreview`, ZIP and legacy JSON round trips, chronology rejection and transaction rollback. A separate controlled ViewModel check confirmed that a cancelled 10-entry import could not replace the newer 20-entry preview. A second confirmation was rejected.
- Host tests covered the stored ZIP fallback, incomplete and inconsistent archive records, unsupported file types, the 20 MiB JSON limit, staging cleanup and export protection. Direct Kotlin compilation also passed for the iOS simulator ARM64 library.

#### Owner-reported manual checks

| Cases | Coverage | Result |
|---|---|---|
| TC01–TC03 | JSON v1, JSON v2 with a gap, offline ZIP round trip and settings | Pass |
| TC04–TC05 | Same-minute exports and existing backup protection | Pass |
| TC06–TC08 | Cancellation, rotation during import and double-tap confirmation | Pass |
| TC09–TC10 | Image exclusion confirmation and restart after interruption during validation | Pass |
| TC11 | CNG and EV restrictions when adding or editing vehicles | Pass |

**Additional device coverage outside TC01–TC11**

- [ ] Check low storage with a controlled test device or emulator.
- [ ] Verify that a provider reporting an unknown size or failing mid-write leaves existing backups intact.

#### Implementation

- Archive contract, manifest and limits: `shared/src/commonMain/kotlin/com/example/mileagetracker/backup/BackupArchive*.kt`.
- Android ZIP codec, validation and local-time naming: `shared/src/androidMain/kotlin/com/example/mileagetracker/backup/AndroidBackupArchiveService.kt`.
- Two-phase restore (`prepareRestore` validates without writing, `applyRestore` replaces all four tables in one Room transaction): `BackupAndRestoreManager.kt`.
- Settings export offers ZIP + CSV; import accepts ZIP or legacy JSON and confirms the validated contents before replacing data. Archives whose manifest reports `imageStatus: "excluded"` highlight the missing-images warning and require a second **Restore Without Images?** confirmation; cancelling returns to the first dialog with nothing written. iOS keeps the JSON/CSV flow and reports ZIP unavailable.
- Restore re-applies the odometer chronology rules from `ChronologyValidator`: duplicate odometers and dates that go backwards as odometer increases reject the backup before confirmation, while equal dates on increasing odometers remain valid. Android stages imports in private cache with a 100 MiB ZIP limit and a 20 MiB standalone JSON limit. Each preview owns its validated records and is single-use.
- See [Backup and Restore](backup-restore.md) for format limits and file handling.

## 5. Workstream 2 — UPI app launch

### 5.1 Agreed user experience

- Add a distinct **Save and Open UPI App** action alongside the existing **Save Without UPI** action.
- UPI option is available only when the selected vehicle's currency is INR.
- **Opt-in Settings toggle (owner decision, 27 December 2026):** Default **OFF** (`false`), stored in `app_settings` inside the existing `v6 → v7` migration and exported as an optional JSON backup field (defaulting to `false` for older backups). Shown on Android in Settings → **Regional** below **Default Currency** whenever Default Currency is `INR` **or** any existing vehicle uses `INR`. Title: **Save and Open UPI App**. Subtitle: *"Show a shortcut on Add Fuel to open a UPI app after saving for INR vehicles."* When OFF, Add Fuel shows only the normal **Cancel** / **Save** flow. Revisit default ON if/when the in-app QR scanner ([UPI QR Scanner Plan](UPI_QR_SCANNER_PLAN.md)) ships.
- Before leaving Fuel Garage, show a confirmation that the fuel entry will be saved before opening the UPI payment app selection/launch experience.
- After confirmation, save the fuel entry using the existing validation and chronology rules, then attempt to launch a compatible UPI payment app.
- If no compatible app is available or launch fails, keep the saved fuel entry and show a clear message. Never discard the entry because payment launch failed.
- Fuel Garage does not verify payment completion and does not store a paid/unpaid status based on the external app result.
- Do not claim that a payment succeeded when an app was merely opened or selected.

### 5.2 Platform behaviour

- Android: implement the supported UPI intent/deep-link launch and allow Android to present compatible installed payment handlers where supported.
- Keep payment launch behind a shared payment-launch contract with an Android implementation.
- No Fuel Garage payment processing, merchant settlement, payment credentials, or payment verification is in scope.

### 5.3 Data integrity and edge cases

- Save must complete successfully before attempting external app launch.
- Prevent double-taps or app-return events from inserting duplicate fuel entries.
- If save validation fails, do not launch a UPI app.
- If app launch fails, retain the saved entry and explain that the entry was saved but payment was not initiated.
- If the user cancels or returns from the payment app, do not change the saved fuel entry.
- Existing edit-entry flow should not accidentally invoke the new-payment action unless explicitly designed and approved.

### 5.4 Acceptance criteria

- [x] Both save actions are visible and clearly differentiated.
- [x] UPI action is available only for INR.
- [x] Confirmation appears before the UPI handoff.
- [x] Fuel entry is persisted before attempting the handoff.
- [x] Existing validation and chronology checks still apply.
- [x] No compatible app / launch failure leaves the saved entry intact and displays an accurate message.
- [x] Returning from or cancelling the payment app does not create a duplicate entry or imply payment success.
- [x] Android behaviour is documented and tested.

#### Implementation notes and verification (26 December 2026)

- **Shared contract & eligibility:** `shared/src/commonMain/kotlin/com/example/mileagetracker/domain/payment/PaymentAppLauncher.kt` defines `PaymentAppLauncher`, `UpiApp`, `UpiAppLaunchRequest`, `UpiLaunchResult`, `UpiPaymentEligibility` (Add Fuel only, vehicle currency `INR`, launcher available), and UUID-v4 `generateUpiOperationId()`.
- **App-home-screen launch (Option 2):** Because NPCI requires a payee VPA (`pa`) in `upi://pay`, real-device testing showed `pa`-less `upi://pay` links failing in GPay (*"Something went wrong"*) and other UPI apps (*"UPI ID is invalid"*). `AndroidPaymentAppLauncher` instead uses `ACTION_VIEW` + `upi://pay` (declared in `<queries>` in `app/src/main/AndroidManifest.xml` with both `scheme="upi"` and `scheme="upi" host="pay"`, plus explicit `<package>` entries for curated UPI apps) only to **discover** installed UPI apps, then launches the selected app's home screen via `getLaunchIntentForPackage(...)`. `UpiAppPickerDialog` shows installed curated apps first (GPay, PhonePe, CRED, Paytm, BHIM, Amazon, WhatsApp) with a **More UPI apps** toggle for remaining UPI/bank apps, a **Skip** button, and real app icons; when one app is installed, it opens directly; when none are installed, it records `LAUNCH_FAILED` and keeps the saved entry. `iosMain` provides a `null` launcher via `rememberPaymentAppLauncher()`.
- **Future enhancement:** In-app UPI QR scanning with prefilled amount is documented in [UPI QR Scanner Plan](UPI_QR_SCANNER_PLAN.md).
- **Atomic Room persistence (v6 → v7):** Added local-only `upi_handoff_operations` table (`UpiHandoffOperation`, `UpiHandoffDao`, `Migration(6, 7)`, schema snapshot `shared/schemas/com.example.mileagetracker.data.database.FuelGarageDatabase/7.json`) with cascade delete on `vehicleId` and `fuelEntryId`, excluded from JSON/ZIP/CSV backups. `RefuellingGapMutationService.saveFuelEntryForUpi(...)` inserts the fuel entry and `SAVED_PENDING_LAUNCH` record in one `immediateTransaction` and returns the existing entry without inserting a duplicate when called with the same `operationId`.
- **Add Fuel & resume reconciliation:** `FuelEntryViewModel` runs all validations and review prompts (inline fields, unusual-value warnings, mileage anomalies, chronology checks, and gap placement via `RefuellingGapMutationService.validateFuelEntry(...)`) **before** showing the **Save and Open UPI App?** disclaimer dialog, without writing until the disclaimer is confirmed. When enabled in Settings, Add Fuel uses a compact **Option B** layout: side-by-side **Save** (outlined) | **Save & UPI ↗** (primary, accessibility label `"Save and Open UPI App"`), plus a compact **Cancel** link below. It disables save/cancel actions while saving, clears pending UPI state when any warning/anomaly/gap/disclaimer dialog is cancelled, keeps `operationId` active while the in-app picker is open so returning does not trigger a duplicate recovery dialog, avoids storing an Activity reference in ViewModel, and keeps the user on a neutral post-save outcome dialog. `AppNavigation` reconciles leftover `SAVED_PENDING_LAUNCH` operations on launch/resume with **Open UPI App** / **Dismiss** without auto-launching or re-saving.
- **Automated verification (211 passed, 0 failed):** `:shared:testAndroidHostTest` (121), `:app:testDebugUnitTest` (1), `:shared:connectedAndroidDeviceTest` (67 on `CPH2585` Android 16 and 67 on `Medium_Phone_API_37.0`), `:app:connectedDebugAndroidTest` (22 on clean `Medium_Phone_API_37.0`). `:app:assembleDebug` and `:app:installDebug` succeeded.
- **Owner-reported physical-device QA (27 December 2026, `CPH2585`, Android 16):** TC01–TC12 all passed (default OFF setting, Option A visibility, compact Option B layout and gating, validation/warning order before disclaimer, disclaimer cancellation, curated picker + **More UPI apps**, clean home-screen launches for GPay/PhonePe/CRED, skip flow, double-tap & app-switch while picker open, backup/restore preserving toggle, process-death/resume check, and dark-theme/readability).
- **Follow-up fix included during QA:** Updated `FuelEntryViewModel.validateInputs()` to also reject non-positive (`<= 0`) `amountPaid`, `fuelPrice`, and `fuelQuantity` for regular **Save** / **Update** (matching **Save & UPI ↗**).

## 6. Workstream 3 — Receipt and image attachments

### 6.1 Agreed requirements

- Allow multiple attachments per fuel entry, with a maximum of five.
- Support both camera capture and gallery/photo-library selection.
- Allow the user to preview and remove attachments before/after saving.
- Optimize/compress large images to reduce storage use.
- OCR source photographs must remain associated with the fuel entry as attachments.
- Include attachment metadata and files in full ZIP backups. Allow confirmed exclusion for one manual backup under Section 6.5.

### 6.2 Storage architecture

- Do not store image binary data directly in Room or another relational database.
- Store image files in app-managed private storage using stable generated IDs and safe file names.
- Store attachment metadata and the owning fuel-entry relationship in the database.
- Use a dedicated attachment repository/service and platform-specific file-storage adapters.
- Avoid persisting transient camera/gallery content URIs as the only reference; copy selected/captured content into managed storage.
- Use stable IDs in backup JSON and ZIP entries so restore does not depend on original device paths.
- Deleting a fuel entry must clean up its attachments safely, including rollback/error handling.
- Editing a fuel entry must preserve attachments unless the user explicitly removes them.

### 6.3 Image optimization and OCR source retention

- Apply a documented size/dimension/quality policy to large images before permanent storage.
- Keep the captured/scanned image as an attachment and use the same stored attachment as the OCR source.
- The phrase “retain the original scanned photograph” means the scan remains available to the user as an attachment; compression may optimize the stored image and does not promise byte-for-byte preservation of the camera's original file.
- If preserving the byte-identical original is required later, treat it as a separate storage policy decision because it increases local and backup size. Do not silently store two full-resolution copies.

### 6.4 Database and migration work

- Introduce attachment metadata only after the current Android database strategy and non-destructive migration requirements are settled.
- Define foreign-key/cascade behaviour and file cleanup ordering.
- Add schema snapshots and explicit migration tests before shipping any schema change.
- Ensure Android upgrades preserve existing vehicles and fuel entries.

### 6.5 Manual backup and restore with images

**Include images** starts on for every new manual backup, even after a previous exclusion, cancellation, failure or app restart. Keep the choice only for the current operation. Never store it in settings, export it as a preference or apply it to automatic backups.

1. By default, include every stored image and its fuel-entry association. Stream the optimized files into the ZIP.
2. When the user switches **Include images** off, ask **Exclude images from this backup?** Explain that vehicles, fuel entries, gaps and settings remain in the backup. Images on this device stay untouched, but this backup cannot recover them.
3. **Keep images**, Back or dismissal leaves the switch on. **Exclude images** turns it off for this backup only. Turning it off again requires fresh confirmation.
4. For a confirmed data-only backup, omit both image files and attachment references. Record the exclusion in the manifest. Never modify the source entries or files.
5. If images cause the archive to exceed Section 14.3 limits, offer cancellation or the same confirmed data-only export. Validate the smaller archive against all limits too. Never silently drop images, truncate records or report an incomplete backup as successful.

**Restore warning.** If images were deliberately excluded, say so before replacement and explain that the backup cannot recover them. Whenever a restore would replace existing images with none, explicitly warn that those images will be lost. This includes older ZIPs and legacy JSON. Offer **Cancel** and **Restore anyway** before any live change. Missing files promised by the manifest indicate a corrupt backup and must block restore.

### 6.6 Acceptance criteria

- [x] A fuel entry accepts up to five images.
- [x] Camera and gallery/photo-library paths work on Android.
- [x] Images remain available after app restart.
- [x] Images can be previewed and removed.
- [x] Fuel-entry deletion removes associated files without orphaning records.
- [x] Image compression follows a tested size/quality policy.
- [x] Existing entries and database upgrades remain safe.
- [x] A full ZIP round trip preserves all images and their fuel-entry associations, including five on one entry.
- [x] The next manual backup defaults to inclusion after a confirmed exclusion, cancellation, failure or restart.
- [x] Cancelling or dismissing the exclusion dialog keeps images on. Only explicit confirmation excludes them.
- [x] A data-only ZIP preserves all non-image data, leaves source images untouched and contains no dangling references.
- [x] Oversized backups never silently omit images. The confirmed data-only fallback also respects all limits.
- [x] Restore distinguishes deliberate exclusion, no original images and corrupt archives. Replacement warnings cover legacy files and cancellation leaves current data and images intact.

#### Verification (27 December 2026)

- **Automated verification (237 passed, 0 failed):** `:shared:testAndroidHostTest` (129), `:app:testDebugUnitTest` (1), `:shared:connectedAndroidDeviceTest` (85 on `Medium_Phone_API_37.0`), `:app:connectedDebugAndroidTest` (22 on `Medium_Phone_API_37.0`). `:app:assembleDebug` and `git diff --check` passed. Bounded-heap JVM ZIP stress test passed 10 images (96,180,640 bytes) at `-Xmx192m` (`ZIP_BYTES=96,213,325`) and cleanly rejected 15 images (144,270,960 bytes) with `BackupArchiveTooLargeWithImagesError` at `-Xmx192m` and `-Xmx256m`.
- **Owner-reported manual QA (27 December 2026):** TC01–TC16 all passed on a physical Android device. The following enhancements came from that session.

### 6.7 Phone QA follow-ups

**Manual QA on 27 December 2026.** The owner reported all 20 [Android follow-up cases](ATTACHMENT_PHONE_QA.md#run-record) passed (TC17–TC36). Together with TC01–TC16, all 36 manual attachment cases passed.

- [x] **Edit fuel entry.** On Update, confirm the number of previously saved images marked for removal, even when adding replacements. Removing a newly added, unsaved image needs no confirmation. Cancelling or failing the update must leave saved images intact. Check both thumbnail and full-screen removal, including edits that also trigger refuelling gap warnings.
- [x] **Delete fuel entry.** When images are attached, add a red warning with the image count to the existing confirmation. Keep the normal dialog for entries without images. Preserve the existing refuelling gap choices.
- [x] **Delete vehicle.** From both Home and Dashboard, verify the red warning counts all images for that vehicle, including entries outside Recent Fills. Check a second vehicle without attachments. Delete must stay disabled until the count is available.
- [x] **History and Recent Fills.** Show a small paperclip on entries with images. Announce the image count to screen readers. Check that the Full Tank indicator and fuel values remain readable on small screens and with enlarged text.
- [x] **Android preview.** Pinch from 1× to 5× and drag to read a receipt in Add and Edit. Keep the image within reach, reset the view for each image and keep Close and Remove accessible. Test both portrait and landscape images.

**TC35 follow-up verified by the owner.** Home and Dashboard now share the same Delete Vehicle dialog, including the vehicle name, deletion summary and conditional red image warning. The two new Compose tests compiled.

- [x] **[TC37 device retest](review-files/ATTACHMENT_PHONE_QA.md#tc37--first-fill-loses-the-draft-on-return-from-camera)** — The first fill lost its draft and photo on a OnePlus 12R. Add and Edit now capture inputs and private photo references in navigation saved state before launching Camera or Gallery. Recovery loads the original record and draft before accepting picker results. Android startup removes partial files immediately and expires abandoned completed drafts and camera files older than 24 hours. No image bytes enter saved state.

**TC37 verification** — Direct Kotlin compilation passed for the shared Android code and device tests. All 138 host and app unit tests passed, including five new recovery and cleanup tests. Gradle and ADB could not open local sockets in this session. The owner confirmed that the original first-fill camera scenario now works on the OnePlus 12R. Automated device execution remains pending.

- [x] **[TC38 auto-scroll](review-files/ATTACHMENT_PHONE_QA.md#tc38--reveal-additional-inputs-on-expansion)** — Tapping Additional inputs clears text focus and scrolls to the full action group after expansion, including the separate Cancel button in the UPI layout. An open draft keeps its scroll position on restoration. The owner confirmed the buttons are visible without another swipe. The updated Compose checks compiled but have not run on a device.

**Automated verification on 27 December 2026.** Room generation succeeded and the exported version 8 schema was byte-identical. The shared Android sources and device tests compiled directly with Kotlin 2.2.10. All 133 host and app unit tests passed through JUnit, including three zoom and pan tests. A separate SQLite check covered vehicle isolation, rollback and cascading deletion. The Gradle build and connected tests remain pending because the session blocked local sockets for Gradle and ADB.

### 6.8 Future enhancement — optional cropping (after initial release)

- [ ] Offer **Crop** before saving an image from the camera or gallery. Allow the user to save without cropping or cancel a crop and return to the uncropped preview. Apply an accepted crop only to the app's copy. Leave the source photo untouched and use the chosen image for storage, backup and future OCR.

### 6.9 Repository cleanup — 28 December 2026

After PR #32, the cleanup separated fuel-entry validation, attachment drafts, save preparation and UPI handoff. Settings now has dedicated dialogs. Export and rollback share a snapshot reader, and the recovery target and restore write share one unit conversion path. The database schema and backup formats are unchanged.

The [cleanup and troubleshooting guide](REPOSITORY_CLEANUP.md) maps symptoms to source files and regression tests. Local Gradle reports recorded 261 passing tests, including 117 on the Android emulator.

## 7. Workstream 4 — OCR scanning

### 7.1 Agreed scope

Two entry points are required:

1. **Scan receipt** — extract:
   - Fuel quantity.
   - Total amount.
   - Price per litre.
   - Transaction date.
   - Fuel station name (optional/best effort).
2. **Scan odometer** — extract the dashboard odometer reading.

Initial recognition priority is English text and common Indian receipt/numeric formats. Additional languages are explicitly deferred.

Users may scan a newly captured image or choose an existing image from the gallery/photo library.

### 7.2 User flow and safety

- OCR proposes values; it never silently saves a fuel entry.
- Always show a review/edit step before values are applied.
- Users can correct individual fields and ignore an extraction.
- Reuse the existing fuel-entry validation, calculation, and chronology rules after OCR values are applied.
- Odometer OCR must not bypass duplicate-odometer or chronology hard blocks.
- Receipt date and numeric parsing must handle Indian formatting variations and ambiguous separators conservatively.
- If a field is uncertain or not found, leave it blank rather than inventing a value.
- Retain the scanned photograph as a fuel-entry attachment after the user accepts the scan workflow; the user must be able to remove it.

### 7.3 Technical direction

- Prefer an on-device OCR implementation to support the app's offline-first/privacy approach.
- Evaluate Google ML Kit for text recognition as the initial candidate.
- Use an Android on-device OCR engine behind a small interface where useful.
- Do not make a common business/domain module depend directly on Android ML Kit, UIKit, or other platform APIs.
- Receipt parsing is a separate layer from raw text recognition; OCR text must not be treated as structured truth.
- Tesseract is an alternative only if evaluation shows it better meets offline, language, size, accuracy, and maintenance requirements.

### 7.4 Acceptance criteria

- [ ] Receipt scan can propose quantity, amount, price per litre, and date.
- [ ] Station name is optional and may be left blank.
- [ ] Odometer scan proposes a numeric reading.
- [ ] Camera and gallery/photo-library images are supported.
- [ ] User review is mandatory before values are applied/saved.
- [ ] Low-confidence or ambiguous values are not silently accepted.
- [ ] Existing validation and chronology rules remain authoritative.
- [ ] Accepted scan image remains attached to the entry.
- [ ] English and common Indian numeric/receipt formats are tested on real samples.
- [ ] No network connection is required for the core OCR path once the selected on-device model is available.

## 8. Workstream 5 — Google Drive backup

**Deferred for design review.** The following requirements and Section 14.6 retain the proposed Drive behaviour for that review. No Drive implementation is required for Workstreams 1–4. Decide how scheduled backups handle images and size limits separately. A one-time manual exclusion never changes scheduled behaviour.

### 8.1 Scope for review

- Support both manual and automatic Google Drive backup.
- Support restoring a selected Drive backup.
- Weekly backups become due every seven days. See Section 14.6 for scheduling and retry rules.
- Use the same ZIP package, timestamp naming, validation, and combined three-backup retention policy.
- Drive integration must remain optional; users who do not connect Drive must still be able to use Fuel Garage locally and use supported file-based backup/restore paths.

### 8.2 Account, authorization, and privacy

- Use explicit user consent and the minimum practical Google Drive permissions.
- Do not introduce a Fuel Garage account or application backend solely for Drive access.
- Keep OAuth tokens in platform-appropriate secure storage; never place credentials or tokens in backup archives or logs.
- Handle sign-out, revoked permissions, expired credentials, account switching, and unavailable Drive service.
- Explain what is uploaded and when. Do not upload user data before the user enables/connects the feature.
- Select the Drive storage model and OAuth scopes during implementation design, comparing user-visible Drive files/folder access with app-managed backup storage. The choice must support the agreed manual restore/discovery experience and least-privilege access on Android.

### 8.3 Manual and automatic operations

- Manual backup: apply the same per-backup image choice and confirmation as local export (Section 6.5), then report the upload result.
- Manual restore: user can browse/select a prior backup, validate it, review the replacement and image warnings from Section 6.5, and restore it.
- Automatic backup: scheduler creates a local archive and uploads it when platform background execution and network/authentication conditions permit.
- Retry transient failures and preserve pending local archives.
- Provide last-successful-backup time, pending upload state, and reconnection/error guidance.
- Retention is applied only to verified successful cloud backups; pending local copies are protected.

### 8.4 Acceptance criteria

- [ ] User can connect/disconnect Drive on Android.
- [ ] Manual ZIP uploads default to including images and support confirmed one-time exclusion.
- [ ] User can select and restore a Drive backup.
- [ ] Automatic backup becomes due after seven days within Android scheduling limits.
- [ ] Retries reuse the same archive and operation ID without creating duplicate backups.
- [ ] Retention never deletes a pending or only recoverable copy.
- [ ] Offline and transient failures preserve the local archive and retry.
- [ ] Authorization failure is surfaced without data loss.
- [ ] Latest three successful weekly/manual Drive backups are retained together.
- [ ] Restore validates archive content before replacing data.
- [ ] No Drive access is required for core offline fuel tracking.
- [ ] Privacy disclosures and in-app copy accurately describe Drive data handling.

## 9. Android architecture guidance

Retain the existing multiplatform structure where practical; Android is the only active target. Do not require new iOS adapters or parity work.

### Shared responsibilities (target)

- Backup domain models, version rules, archive manifest contract, validation rules, and restore orchestration where technically appropriate.
- Attachment metadata model and fuel-entry relationship.
- Fuel-entry validation and chronology rules.
- UPI eligibility rule (selected vehicle's currency is INR) and payment-launch request model.
- OCR result models and field mapping/review rules.
- Shared tests and backup fixtures.

### Android responsibilities

| Capability | Android implementation |
|---|---|
| Camera/gallery | Android camera/photo picker APIs |
| Private file storage | App files directory |
| Background work | WorkManager and app-resume due checks |
| Payment handoff | UPI intent/deep-link handlers |
| OCR engine | On-device ML Kit candidate |
| Google authorization | Google OAuth/Drive integration |

### Suggested contracts (names illustrative, not a required API)

- `BackupArchiveService`: build, inspect, validate, and restore an archive.
- `AttachmentStore`: import, read, optimize, and delete managed image files.
- `PaymentAppLauncher`: determine support where permitted and launch a UPI payment request.
- `TextRecognitionService`: recognize text from an image and return structured OCR candidates.
- `CloudBackupProvider`: list, upload, download, and delete backup archives.
- `BackupScheduler`: platform-specific scheduling and due-work execution.

Keep these interfaces small. Do not create abstractions that have no second implementation or clear maintainability benefit.

## 10. Testing strategy

### Regression tests before feature work

- Existing mileage calculation fixtures.
- Fuel calculator behaviour.
- Odometer chronology hard blocks and soft warnings.
- Legacy JSON v1 import fixtures and v2 export/import fixtures with refuelling gaps.
- Replace-style restore and invalid/unsupported backup handling.
- Existing Android database upgrade path and shared-code behaviour used by Android.

### Feature tests

- Archive structure, checksum validation, path traversal rejection, corrupt ZIP, missing attachment, duplicate attachment ID, and unsupported versions.
- Restore rollback and interruption tests for the Room transaction, then for file promotion and crash recovery in Workstream 3.
- Weekly due calculation, retry/backoff, idempotency, offline queue, revoked Drive access, and retention.
- UPI INR/non-INR gating, save-before-launch order, invalid fuel data, no installed app, launch failure, user cancellation, and duplicate tap protection.
- Attachment count limit, compression, permission denial, process interruption, entry deletion and full backup/restore.
- Consecutive manual backups with exclusion followed by default inclusion, dialog dismissal, oversize fallback, restore warnings and missing referenced files.
- OCR extraction fixtures for varied receipts, Indian numeric formats, low-confidence values, wrong dashboard readings, and mandatory review.
- Android archive interoperability across supported Android versions and devices.

### Device testing

- Android physical devices across supported Android versions.
- Test low storage, no network, revoked permissions, app force-close/relaunch, and interrupted uploads/restores.

## 11. Delivery gates

A workstream is not complete when code compiles alone. It must meet the acceptance criteria, preserve existing data, and pass Android regression tests.

1. **Gate 0 — Android ready:** Android baseline build, core CRUD, migration and backup regression evidence reviewed; persistence strategy documented.
2. **Gate 1 — Local backup and restore:** offline ZIP round trips, legacy JSON compatibility, validation, safe staging and rollback are tested.
3. **Gate 2 — UPI:** save-before-launch semantics and platform-specific fallbacks are tested.
4. **Gate 3 — Attachments:** verify migrations, file recovery, full and data-only backups, per-backup reset, exclusion confirmation and restore warnings.
5. **Gate 4 — OCR:** real-world sample accuracy and mandatory review are accepted.
6. **Gate 5 — Google Drive:** review the Drive design, then verify manual upload/restore, weekly scheduling, offline queue, retry, retention, authorization and privacy.

Do not start the next workstream if a data-loss or restore-integrity issue remains open in the previous workstream.

## 12. Open implementation decisions (defer until the relevant workstream)

These are technical choices to validate against current platform APIs and the current Android architecture; they do not change the approved product scope:

- Exact Google Drive storage model and least-privilege OAuth scopes that support both automatic upload and user-driven restore.
- Scheduled Drive image inclusion and oversized-backup handling, independent of manual export choices (Workstream 5).
- Local staging cleanup after verified cloud upload, while ensuring no sole recoverable copy is deleted.
- Final image compression thresholds and whether byte-identical originals are needed. Current scope retains the scanned image as an attachment but allows storage optimization.
- Final Android OCR engine and confidence thresholds, based on sample testing.
- Final effort/schedule estimates against the current Android baseline.

## 13. Definition of done for Fuel Garage 2.0

- [ ] All approved workstreams are delivered on Android.
- [ ] Existing users' data survives all database and file migrations.
- [ ] JSON v1 and v2 backups remain restorable with gap placements preserved.
- [ ] New ZIP archives are portable between supported Android devices.
- [ ] Manual backups include images by default every time. Exclusion requires confirmation and restores warn about image loss.
- [ ] Weekly Drive backups are staged safely and retried when possible.
- [ ] Combined cloud retention keeps the latest three successful backups.
- [ ] UPI launch is INR-only, saves before handoff, and never implies payment verification.
- [ ] Up to five camera/gallery attachments can be managed per fuel entry.
- [ ] Receipt and odometer OCR always require user review.
- [ ] Existing mileage and chronology logic remains unchanged and authoritative.
- [ ] Offline fuel tracking remains fully functional without Drive authorization.
- [ ] Privacy disclosures reflect camera, photo, OCR, and Google Drive behaviour.
- [ ] Automated tests and physical-device regression tests pass on Android.

---

**Planning note:** Re-estimate each workstream against the current Android baseline; exclude iOS implementation and release effort.

---

## 14. Risk review decisions and implementation safeguards

These safeguards govern implementation. Section 14.6 remains a proposal pending the Workstream 5 design review. Record any change to an approved requirement before implementation.

### 14.1 Workstream ownership and sequencing

| Workstream | Owns |
|---|---|
| 1 — Local backup and restore | ZIP format, manifest, checksums, validation, local staging, manual export and transactional restore |
| 3 — Attachments | Image files and references, per-backup confirmation, restore warnings and recovery across Room and files |
| 5 — Google Drive | Authorization and account management, manual upload, browsing and restore, weekly scheduling, pending uploads, retry and combined cloud retention |

Use one archive implementation across all three workstreams. Workstream 5 adds one upload queue and one cloud retention policy. Any replacement of these shared components requires an architecture decision record and migration tests.

### 14.2 Android implementation gate and project tracking

- Supersede the former iOS sign-off dependency. Update any existing gate tracking issue and remove obsolete blocked-by-iOS labels before implementation.
- Link implementation issues and PRs to Android Gate 0 evidence: current Android build, core CRUD, migration and backup regression tests, and accepted persistence boundaries.
- Owner sign-off on Android readiness is required; no iOS completion or Apple membership is required.
- Agents must tick acceptance checkboxes only after completing and verifying the corresponding work; record evidence in the relevant PR.

### 14.3 ZIP package limits, manifest and integrity

Adopt the following initial safety limits for the first implementation. They are product limits, not claims about platform maximums; they may be changed only through a documented decision and compatibility tests.

| Limit | Initial maximum |
|---|---:|
| Compressed ZIP archive | 100 MiB |
| Uncompressed total archive contents | 250 MiB |
| `backup.json` | 20 MiB |
| `manifest.json` | 1 MiB |
| Attachments per fuel entry | 5 |
| Individual stored attachment | 10 MiB |
| Total uncompressed attachments in one archive | 200 MiB |
| ZIP entries | 1,000 |

The validator must enforce limits while streaming/decompressing, not only trust ZIP-reported sizes. Reject encrypted entries, absolute paths, parent-directory traversal, symbolic links, duplicate normalized paths, unsupported compression methods, unexpected top-level paths, excessive entry counts, and suspicious compression ratios. Do not extract untrusted paths directly to arbitrary filesystem locations.

Use **SHA-256** for the integrity digest of every payload and attachment. Checksums detect corruption; they are not a digital signature and must not be described as proof of sender authenticity.

The manifest is UTF-8 JSON with a versioned schema. Its required fields are:

- `packageFormatVersion` (integer; initially 1).
- `createdAt` (RFC 3339 UTC instant).
- `createdAtOffset` (original local UTC offset, for display/audit only).
- `appVersion` and `platform` (diagnostic metadata only).
- `backupPayload`: path, payload schema version, uncompressed byte length and SHA-256.
- `imageStatus` records whether images were included, deliberately excluded or absent at the source. It describes this archive only. Workstream 1 writes the absent state.
- `attachments`: array of stable attachment ID, normalized archive path, media type, byte length and SHA-256.
- `entryCount` / `attachmentCount` (validation aids; must match actual contents).

Included images require matching files, inventory and payload references. Use the absent state when the source has no images. Reserve excluded for a confirmed omission of existing images. Both excluded and absent states require zero attachments, an empty inventory and no file references. Reject contradictory states.

The manifest must not contain account tokens, OAuth credentials, device identifiers, absolute paths or unnecessary personal data. Reject duplicate attachment IDs, duplicate paths, invalid IDs, missing references, unreferenced attachment files and checksum/length mismatches. Unknown optional fields may be ignored; unsupported package or payload versions must be rejected with a clear message.

### 14.4 Atomic restore and recovery protocol

**Workstream 1.** Validate the entire backup and obtain replacement confirmation before changing live data. Replace vehicles, entries, gaps and settings in one Room transaction. A failed transaction rolls back all four together.

**Workstream 3.** Extend the same restore operation to cover files. Apply this protocol even for legacy or data-only restores when the device already has images.

1. Validate the archive or legacy JSON, all records, settings, relationships and referenced files. Stage incoming images in an isolated directory on the managed store's filesystem using safe generated names. For a restore without images, prepare an empty target store.
2. Show the replacement and image warnings in Section 6.5. Cancellation discards staging and leaves all live data unchanged.
3. Prevent concurrent edits, imports, attachment deletion and backup jobs. Secure a recoverable snapshot of the database (including settings) and attachment directory before the first live mutation.
4. Maintain a durable restore journal with an operation ID and states for prepared, database applied, files promoted and committed. Apply database changes in one Room transaction. Promote staged files using same-filesystem atomic rename where supported.
5. Mark committed only after the database, settings and files match the target. Then clean up rollback material asynchronously.
6. On failure, restore the previous complete state before normal use. If rollback fails, preserve snapshots, keep the app in a recoverable restore-required state and provide a clear recovery path.

On launch, inspect unfinished operations and complete only a provably safe commit or roll back. Test failures at every boundary, including process termination before and after file promotion. Document Android filesystem guarantees.

### 14.5 Attachment lifecycle and storage limits

- The five-image maximum is enforced by the domain/service layer, not only by UI controls.
- Initial import policy: normalize supported images to JPEG where transparency is not semantically required; preserve PNG when transparency is required. Apply orientation correction and remove unnecessary metadata such as GPS location before permanent storage.
- Initial optimization target: longest edge no greater than 2,048 px and JPEG quality target 82, with a maximum stored file size of 10 MiB. If the optimized image remains above the limit, ask the user to choose a smaller image; do not silently degrade it repeatedly.
- Keep the optimized user-visible attachment as the OCR source. Byte-identical camera originals are not retained in this release scope.
- Import is staged: copy and validate the source, optimize, write to a temporary file, verify the output, atomically promote it, then insert metadata. On failure, remove the temporary file and do not create a metadata row.
- Deletion is also recoverable: mark/remove the database relationship and file through a journaled cleanup process. A failed file deletion must be retried and surfaced diagnostically; it must not leave a visible attachment pointing to a missing file.
- Fuel-entry deletion must not irreversibly remove files until the database operation is committed. Use a recoverable trash/staging location or equivalent two-phase cleanup.
- Enforce available-storage checks and show attachment size before/after optimization. Never promise unlimited storage.

### 14.6 Workstream 5 — Drive scheduling, retention and pending-queue limits

- Persist the last successful scheduled backup time and pending upload state. Stage locally even when offline. Use network constraints and retry with backoff for uploads. Show last success, pending, failure and reconnection guidance in Settings.
- Order verified backups by manifest creation time in UTC. Apply retention only to Drive backups.

- Seven days is a due interval, not an exact execution guarantee. Android WorkManager is best-effort; check for due work on app launch/resume on Android.
- A scheduled run creates one immutable archive and stable backup operation ID before upload. Retries reuse that archive and ID; they must not regenerate different contents under the same operation ID.
- A Drive upload counts as successful only after the provider confirms completion and the uploaded object is re-read or otherwise integrity-verified against the manifest.
- Retention deletes only older cloud backups after a newer upload is confirmed and verified. Manual and scheduled backups share one ordered pool of the latest three successful cloud backups.
- Never count a pending, failed, partial or unverified upload as a successful retained backup.
- A pending local archive is never deleted while it is the only recoverable copy. If authorization is revoked, pause retries that require user interaction, expose a reconnect action and retain the queue.
- To prevent unbounded storage growth, allow at most three pending scheduled archives. If this limit is reached while Drive remains unavailable/revoked, preserve those archives, pause creation of additional scheduled archives, and show a persistent storage/backup warning until the user reconnects or explicitly resolves the queue. Do not silently discard pending archives. Manual Drive backup must report insufficient queue/storage capacity rather than overwrite a pending archive.
- Once a cloud copy is verified, retain the local copy until the restore/retention bookkeeping is committed; then it may be cleaned according to a documented staging cleanup policy. Cleanup must be idempotent and recoverable.
- Test failures between upload completion, verification, retention deletion and local cleanup. The system must prefer temporary excess storage over loss of the only valid backup.

### 14.7 Timestamp and filename collision policy

Keep the requested local-time filename form `fuel_garage_backup_yyyyMMddHHmm.zip`. Resolve same-minute collisions by appending a deterministic sequence suffix before the extension: `_01`, `_02`, etc. Select the next unused name atomically within the destination. The manifest `createdAt` remains the authoritative UTC instant; `createdAtOffset` records the local offset used for display. Tests must cover daylight-saving transitions, timezone changes, clock rollback and simultaneous backup requests. Never overwrite an existing archive.

### 14.8 UPI handoff idempotency and user messaging

- Generate a unique pending-save operation ID when the user confirms **Save and Open UPI App**.
- Persist the fuel entry and the operation's completed-save state before launching the external app. The launch request must reference that operation ID.
- Disable repeated launch/save actions while the operation is in progress. On app resume, reconcile the pending operation and never insert a second entry for the same operation ID.
- If the process dies after save but before launch, retain the saved entry and show a recoverable "Entry saved; payment app was not opened" state. Do not automatically launch payment on restart without a fresh user action.
- If the process dies after launch, returning to the app must not repeat the save or infer payment status.
- UI must state that Fuel Garage only opens an external UPI app; it cannot confirm, track or guarantee payment. No payment-success state, receipt status or paid marker is introduced.
- Test cancellation, back navigation, app switching, duplicate taps, process death at each handoff boundary, and launch failure on Android.

### 14.9 OCR confidence, parsing and fallback

- OCR output is a candidate, never a saved value. Mandatory review remains in force regardless of confidence.
- Use field-level confidence where the platform engine exposes a calibrated score. A candidate below 0.85 is marked **Uncertain**; missing, malformed or ambiguous candidates remain blank. Do not treat uncalibrated confidence scores as probabilities.
- If the OCR engine does not provide a reliable confidence score, use parser validation and mark the result **Review carefully** rather than inventing a numeric confidence.
- Numeric parsing must be locale-aware but conservative. Recognize tested Indian formats (for example, `1,234.56` and `1.234,56` only when context makes the convention unambiguous). If separators are ambiguous, leave the field blank and show the raw OCR text for manual entry.
- Do not infer a missing decimal point, quantity, date or odometer digit. Never auto-correct a plausible but uncertain number without showing the original candidate.
- A parsing failure must not block manual entry. Users can dismiss OCR and continue with the existing form.
- Before any OCR accuracy claim is used in product copy, test a representative, consented corpus of real receipts and dashboard photographs across supported devices, lighting, blur, glare, print formats and Indian numeric conventions. Report measured per-field results internally; do not promise a percentage in the UI without evidence.
- Store no OCR image or recognized text outside the user's attachment/data lifecycle, and do not send images to a server in the initial offline-first scope.

### 14.10 Shared architecture and evidence gates

"Shared architecture accepted" means all of the following evidence is reviewed and recorded:

- Approved module/source-set diagram and explicit shared-versus-platform ownership for every capability in Section 9.
- Accepted contracts and data models for archive, attachment, payment launch and OCR. Defer Drive-specific contracts to Workstream 5.
- A working Android proof-of-concept for the selected persistence and file-storage boundaries.
- Documented database schema export and non-destructive migration plan, with migration tests from every supported released schema.
- Demonstrated serialization fixtures and Android restore test plan.
- Document UPI and OCR limitations and validate on Android devices. Review scheduling and OAuth limitations in Workstream 5.
- Architecture decision record(s), owners, unresolved decisions and acceptance evidence linked from the Gate 0 tracking issue.

### 14.11 Room schema export prerequisite

Before attachment tables or any other Room schema change is implemented:

1. Keep Room schema export enabled and retain the checked-in schema directory.
2. Verify the [Room v5 snapshot](../shared/schemas/com.example.mileagetracker.data.database.FuelGarageDatabase/5.json) against the current build and commit a generated snapshot for each subsequent schema version.
3. Establish the historical schema snapshots and migration chain for every released database version that must be supported. Do not reconstruct a historical schema by guessing from current entities.
4. Add automated migration tests using representative on-disk databases for each supported starting version.
5. Remove destructive migration fallback from production paths only when explicit migration coverage is complete; otherwise fail safely and preserve the existing database rather than dropping it.
6. Make schema snapshots and migration tests required checks for every future database-changing PR.

Schema export is enabled. Gate 0 still requires review of migration coverage and data preservation.

## 15. Review disposition

The revised sequence keeps local backup and restore independent of Google Drive. Review the deferred Drive decisions before implementing Workstream 5. Values such as archive/image limits and the initial OCR confidence marker are explicit starting defaults for implementation and must be validated with representative data and device testing before release. Any change requires a documented decision and updated acceptance tests.

