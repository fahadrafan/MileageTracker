# Fuel Garage 2.0 — Post-iOS Enhancement Roadmap

> **Status:** Approved scope / planning document  
> **Implementation gate:** Begin only after the iOS migration is complete, both platforms are stable, and the shared architecture is accepted.  
> **Platforms:** Android and iOS, with platform-specific implementations behind shared contracts where practical.  
> **Scope rule:** This document records the agreed feature requirements. It is not authorization to begin implementation before the iOS milestone is complete.

---

## 1. Product direction

Fuel Garage 2.0 adds practical data protection, easier fuel-entry capture, and scanning capabilities while preserving the product's existing principles:

- Offline-first and privacy-conscious.
- No mandatory Fuel Garage account, Firebase dependency, or application backend.
- Existing fuel calculations and chronology rules remain the source of truth.
- No unnecessary redesign of stable screens.
- Shared business rules and data contracts across Android and iOS; platform APIs remain behind platform-specific adapters.
- All new features must preserve existing user data and support migration/restore safely.

### Explicitly excluded

- Mileage efficiency drop alerts and related maintenance warnings.
- Automatic diagnosis or claims that a mileage change identifies a mechanical fault.
- General cloud synchronization or multi-device live sync.
- Maintenance reminders, subscriptions, fleet features, and other unapproved additions.

## 2. Delivery order and release gate

The following is the approved order. Some technical foundations may be designed earlier, but feature implementation and release are post-iOS.

| Order | Workstream | Delivery intent |
|---|---|---|
| 0 | iOS migration and stabilization | Complete the existing iOS migration plan first. |
| 1 | Backup enhancements | Timestamped archive format, scheduled backup, local staging/queue, Drive upload retry, and combined retention. |
| 2 | UPI app launch | Separate Save and Pay Using UPI action, INR-only, Android/iOS-specific launch behaviour. |
| 3 | Receipt attachments | Up to five images per fuel entry, camera and gallery, optimized storage. |
| 4 | OCR scanning | Receipt and odometer extraction with mandatory user review. |
| 5 | Advanced Google Drive backup | Complete manual backup/restore and mature automatic Drive management on both platforms. |

**Dependency note:** Workstream 1 includes the minimum Drive connection/upload capability required for the agreed weekly Drive backup. Workstream 5 is the later completion of the broader manual + automatic Drive experience, including restore, account lifecycle, conflict/error handling, and user-facing backup management. This separation avoids postponing the selected weekly Drive destination while still keeping the advanced Drive work as the final workstream.

### Refuelling Gap — additional post-iOS enhancement

See the [Refuelling Gap implementation plan](REFUELLING_GAP_IMPLEMENTATION_PLAN.md) for agreed requirements, shared calculation changes, dashboard tooltips, migration and acceptance tests. This enhancement is subject to the same Gate 0 tracking issue and implementation prohibition as Workstreams 1–5. Its relative delivery order remains to be agreed; coordinate schema and backup changes with Workstreams 1, 3 and 5. The advisory entry-time anomaly suggestion is limited to missing-refuelling review, not the excluded maintenance or efficiency-drop alerts. The plan explicitly corrects cost/km for all vehicles while preserving the arithmetic verified-mileage average.

### Shared Add Fuel / Edit Fuel layout

All optional additional data inputs must use a single reusable inline **Additional inputs** section below the existing primary inputs and above save actions. The row shows a right chevron when collapsed and a down chevron when expanded. New forms default collapsed; edit forms with existing optional data initially expand. Preserve entered values on collapse, show a subtle populated indicator, and expand to reveal optional validation errors. Use accessible shared Compose Multiplatform UI, smooth expansion and identical Android/iOS behaviour. Preserve the existing primary form layout.

Refuelling Gap (including conditional reason/notes) and receipt attachments belong inside this section. Receipt OCR is part of attachment controls; odometer OCR remains beside the odometer input; UPI remains in the save action area. Whichever relevant workstream lands first establishes the reusable section; later workstreams extend it rather than create separate panels. Do not expose controls for unimplemented features. See the detailed Refuelling Gap plan for state and interaction acceptance criteria. Each relevant workstream must test collapse/expand, retained data, edit initial state, validation, accessibility and platform parity.

## 3. Current repository baseline and constraints

The plan was reviewed against the current repository documentation and implementation on `main`.

### Existing architecture and behaviour

- Android currently uses Kotlin, Jetpack Compose, MVVM, StateFlow, Room, repositories, and DataStore.
- The documented architecture is UI → ViewModel → Repository → Room.
- The existing backup implementation is `app/src/main/java/com/example/mileagetracker/backup/BackupAndRestoreManager.kt`.
- Existing backup export is versioned JSON and includes vehicles, fuel entries, and settings.
- Existing restore replaces vehicle and fuel data transactionally; settings are restored through DataStore.
- Existing backup documentation describes a storage-agnostic JSON engine and Android Storage Access Framework integration.
- The current fuel-entry entity is `app/src/main/java/com/example/mileagetracker/data/entity/FuelEntry.kt`.
- The current Room database is version 3 and currently has `exportSchema = false`.
- The iOS migration plan already identifies database migration safety, JVM/Android framework coupling, and backup/restore portability as risks to resolve during migration.
- Currency is an application setting and currently includes INR among the supported currencies.

### Non-negotiable migration safeguards

1. Do not replace or duplicate the existing mileage engine. Shared code must continue to use the established mileage calculation semantics.
2. Do not bypass existing fuel-entry validation or odometer chronology validation when data comes from UPI-assisted entry, attachments, or OCR.
3. Do not introduce destructive database migration as a shortcut. Resolve the existing schema-export/migration concerns in the iOS migration work before adding attachment tables or other persistent fields.
4. Preserve compatibility with existing JSON backup version 1. Existing users must be able to restore legacy JSON backups after the new archive format is introduced.
5. Keep file storage, camera, gallery, payment launching, background scheduling, OCR engines, and cloud-provider SDKs behind platform-specific interfaces.
6. Do not assume that Android background scheduling, iOS background execution, or payment-app discovery behave identically.

## 4. Workstream 1 — Backup enhancements

### 4.1 Agreed requirements

- Backup archive is a ZIP containing structured JSON and an attachments directory.
- Filename pattern retains the agreed timestamped basename:
  - Example: `fuel_garage_backup_202612021823.zip`
  - The originally discussed `.json` extension changes to `.zip` because the selected package contains multiple files.
- The archive contains a versioned JSON payload, initially named `backup.json`.
- Weekly backup cadence: every seven days.
- Destination: Google Drive.
- If Drive or network access is unavailable, create/retain a local staged backup and retry upload automatically when connectivity and Drive authorization are available.
- Keep the latest three backups combined across weekly and manual backups; do not maintain separate three-item pools.
- A pending backup must not be deleted merely to satisfy retention before its upload has succeeded.

### 4.2 Proposed archive layout

```text
fuel_garage_backup_YYYYMMDDHHmm.zip
├── backup.json
├── manifest.json
└── attachments/
    ├── <stable-attachment-id-1>.jpg
    └── <stable-attachment-id-2>.jpg
```

- `backup.json`: versioned app data (vehicles, fuel entries, settings, and attachment metadata).
- `manifest.json`: package-format version, creation timestamp, payload version, attachment inventory, and integrity metadata/checksums.
- `attachments/`: image files referenced by stable attachment IDs from the JSON payload.
- The ZIP must not contain absolute device paths or depend on the source device's directory layout.

The archive is one portable restore unit. A restore must validate the manifest, supported versions, referenced files, and archive paths before replacing any live data.

### 4.3 Filename and timestamp rules

- Use the exact lowercase prefix `fuel_garage_backup_`.
- Use `yyyyMMddHHmm` for the timestamp.
- Use the device's local time zone for the human-readable filename unless implementation review identifies a cross-platform collision/ordering concern; record the final rule in tests and documentation.
- The manifest must store an unambiguous timestamp (including UTC offset or UTC instant), independently of the filename.
- Handle two backups created in the same minute without overwriting either archive (for example, a deterministic collision suffix).
- Use `.zip` for the archive extension. Keep `backup.json` as the JSON payload inside the ZIP.

### 4.4 Weekly scheduling and retry behaviour

- Persist the last successful scheduled backup time and pending upload state.
- Treat seven days as the due interval, not as a promise that the OS will execute at an exact wall-clock minute.
- Android: use WorkManager with network constraints and retry/backoff.
- iOS: use the platform background task mechanism where permitted. iOS may defer background execution; therefore, also check whether a backup is due when the app next becomes active.
- On a due run, generate a consistent archive locally first, then enqueue/upload it to Drive.
- Retry transient network/service failures automatically.
- If authorization expires or access is revoked, retain the local pending archive and request user action to reconnect; do not spin indefinitely or discard the archive.
- Make jobs idempotent so retries do not create duplicate cloud backups for the same scheduled backup.
- Expose last successful backup time and a useful pending/failed/reconnect status in Settings.

### 4.5 Retention policy

- Retain the latest three successful backups in the combined weekly + manual Drive backup history.
- Sort using the manifest creation timestamp, not filename text alone.
- Delete older cloud backups only after a newer backup has uploaded and passed integrity verification.
- A local pending archive is protected until the corresponding Drive upload is confirmed.
- Define cleanup for temporary local staging files and completed local copies during implementation; temporary cleanup must never remove the only recoverable copy.
- Manual and scheduled backups share the same three-item cloud retention pool.

### 4.6 Compatibility and restore

- Continue accepting the existing standalone JSON backup version 1.
- New ZIP backups carry an explicit package version separate from the JSON payload version.
- Validate archive entries against path traversal, unexpected files, duplicate IDs, missing referenced images, oversized payloads, and checksum mismatches.
- Restore must stage and validate all data/files before changing the live database.
- Preserve replace-style restore semantics and transaction safety for database records.
- Define recovery behaviour for failures that occur while restoring files and database data; database and attachment state must not be left partially replaced.
- Settings are currently stored separately from Room. The cross-platform restore design must explicitly handle failure between data restore and settings restore rather than assuming one transaction covers both.
- Test old JSON → new app restore, new ZIP → Android restore, and new ZIP → iOS restore.

### 4.7 Acceptance criteria

- [ ] Correct timestamped ZIP filename is produced without overwriting a same-minute backup.
- [ ] ZIP includes a valid manifest, versioned JSON, and all referenced attachment files.
- [ ] Existing JSON v1 backups still restore.
- [ ] Weekly backup becomes due after seven days.
- [ ] Offline/Drive-unavailable backup is staged locally and retried later.
- [ ] Revoked authorization preserves the pending backup and prompts for reconnection.
- [ ] Successful uploads are idempotent.
- [ ] Combined weekly/manual Drive history retains the latest three successful backups.
- [ ] Retention never deletes a pending or only recoverable copy.
- [ ] Android and iOS can restore the same archive.
- [ ] Restore failures leave existing user data recoverable.

## 5. Workstream 2 — UPI app launch

### 5.1 Agreed user experience

- Add a distinct **Save and Pay Using UPI** action alongside the existing **Save Without UPI** action.
- UPI option is available only when the app's selected currency is INR.
- Before leaving Fuel Garage, show a confirmation that the fuel entry will be saved before opening the UPI payment app selection/launch experience.
- After confirmation, save the fuel entry using the existing validation and chronology rules, then attempt to launch a compatible UPI payment app.
- If no compatible app is available or launch fails, keep the saved fuel entry and show a clear message. Never discard the entry because payment launch failed.
- Fuel Garage does not verify payment completion and does not store a paid/unpaid status based on the external app result.
- Do not claim that a payment succeeded when an app was merely opened or selected.

### 5.2 Platform behaviour

- Android: implement the supported UPI intent/deep-link launch and allow Android to present compatible installed payment handlers where supported.
- iOS: implement a platform-appropriate UPI URL/deep-link handoff. Do not promise an Android-identical installed-app chooser; validate the supported iOS handoff and fallback behaviour during implementation.
- Keep payment launch behind a shared payment-launch contract with platform-specific implementations.
- No Fuel Garage payment processing, merchant settlement, payment credentials, or payment verification is in scope.

### 5.3 Data integrity and edge cases

- Save must complete successfully before attempting external app launch.
- Prevent double-taps or app-return events from inserting duplicate fuel entries.
- If save validation fails, do not launch a UPI app.
- If app launch fails, retain the saved entry and explain that the entry was saved but payment was not initiated.
- If the user cancels or returns from the payment app, do not change the saved fuel entry.
- Existing edit-entry flow should not accidentally invoke the new-payment action unless explicitly designed and approved.

### 5.4 Acceptance criteria

- [ ] Both save actions are visible and clearly differentiated.
- [ ] UPI action is available only for INR.
- [ ] Confirmation appears before the UPI handoff.
- [ ] Fuel entry is persisted before attempting the handoff.
- [ ] Existing validation and chronology checks still apply.
- [ ] No compatible app / launch failure leaves the saved entry intact and displays an accurate message.
- [ ] Returning from or cancelling the payment app does not create a duplicate entry or imply payment success.
- [ ] Android and iOS behaviour is documented and tested independently.

## 6. Workstream 3 — Receipt and image attachments

### 6.1 Agreed requirements

- Allow multiple attachments per fuel entry, with a maximum of five.
- Support both camera capture and gallery/photo-library selection.
- Allow the user to preview and remove attachments before/after saving.
- Optimize/compress large images to reduce storage use.
- OCR source photographs must remain associated with the fuel entry as attachments.
- Attachment metadata and image files must be included in the ZIP backup/restore format.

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

- Introduce attachment metadata only after the iOS migration's database strategy and non-destructive migration requirements are settled.
- Define foreign-key/cascade behaviour and file cleanup ordering.
- Add schema snapshots and explicit migration tests before shipping any schema change.
- Ensure Android upgrades preserve existing vehicles and fuel entries.

### 6.5 Acceptance criteria

- [ ] A fuel entry accepts up to five images.
- [ ] Camera and gallery/photo-library paths work on both platforms.
- [ ] Images remain available after app restart.
- [ ] Images can be previewed and removed.
- [ ] Fuel-entry deletion removes associated files without orphaning records.
- [ ] Image compression follows a tested size/quality policy.
- [ ] Existing entries and database upgrades remain safe.
- [ ] ZIP backup and restore preserve all attachments and their associations.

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
- Keep OCR behind a shared interface. The final engine may differ by platform (for example, ML Kit on Android and a validated iOS-native/on-device option) if that produces a more reliable and maintainable cross-platform implementation.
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

## 8. Workstream 5 — Advanced Google Drive backup

### 8.1 Agreed requirements

- Support both manual and automatic Google Drive backup.
- Support restoring a selected Drive backup.
- Weekly backups use the seven-day cadence defined in Workstream 1.
- Use the same ZIP package, timestamp naming, validation, and combined three-backup retention policy.
- Drive integration must remain optional; users who do not connect Drive must still be able to use Fuel Garage locally and use supported file-based backup/restore paths.

### 8.2 Account, authorization, and privacy

- Use explicit user consent and the minimum practical Google Drive permissions.
- Do not introduce a Fuel Garage account or application backend solely for Drive access.
- Keep OAuth tokens in platform-appropriate secure storage; never place credentials or tokens in backup archives or logs.
- Handle sign-out, revoked permissions, expired credentials, account switching, and unavailable Drive service.
- Explain what is uploaded and when. Do not upload user data before the user enables/connects the feature.
- Select the Drive storage model and OAuth scopes during implementation design, comparing user-visible Drive files/folder access with app-managed backup storage. The choice must support the agreed manual restore/discovery experience and least-privilege access on both platforms.

### 8.3 Manual and automatic operations

- Manual backup: user can initiate an archive upload and receive an accurate success/failure result.
- Manual restore: user can browse/select a prior backup, validate it, review the replacement warning, and restore it.
- Automatic backup: scheduler creates a local archive and uploads it when platform background execution and network/authentication conditions permit.
- Retry transient failures and preserve pending local archives.
- Provide last-successful-backup time, pending upload state, and reconnection/error guidance.
- iOS background execution is OS-scheduled and cannot guarantee an exact run time every seven days. The app must run a due-backup check when opened/resumed, in addition to requesting permitted background execution.
- Retention is applied only to verified successful cloud backups; pending local copies are protected.

### 8.4 Acceptance criteria

- [ ] User can connect/disconnect Drive on both platforms.
- [ ] Manual ZIP backup upload works.
- [ ] User can select and restore a Drive backup.
- [ ] Automatic weekly Drive backup works within platform scheduling limits.
- [ ] Offline and transient failures preserve the local archive and retry.
- [ ] Authorization failure is surfaced without data loss.
- [ ] Latest three successful weekly/manual Drive backups are retained together.
- [ ] Restore validates archive content before replacing data.
- [ ] No Drive access is required for core offline fuel tracking.
- [ ] Privacy disclosures and in-app copy accurately describe Drive data handling.

## 9. Cross-platform architecture guidance

The iOS migration plan is the architectural prerequisite. This roadmap does not mandate moving every platform API into common code.

### Shared responsibilities (target)

- Backup domain models, version rules, archive manifest contract, validation rules, and restore orchestration where technically appropriate.
- Attachment metadata model and fuel-entry relationship.
- Fuel-entry validation and chronology rules.
- UPI eligibility rule (selected currency is INR) and payment-launch request model.
- OCR result models and field mapping/review rules.
- Shared tests and backup fixtures.

### Platform-specific responsibilities

| Capability | Android implementation | iOS implementation |
|---|---|---|
| Camera/gallery | Android camera/photo picker APIs | AVFoundation/Photos or approved system pickers |
| Private file storage | App files directory | App sandbox |
| Background work | WorkManager | BackgroundTasks / app-resume due checks |
| Payment handoff | UPI intent/deep-link handlers | Supported UPI URL/deep-link handoff |
| OCR engine | ML Kit candidate | Validated iOS on-device OCR engine |
| Google authorization | Google OAuth/Drive integration | Google OAuth/Drive integration with iOS redirect handling |

### Suggested contracts (names illustrative, not a required API)

- `BackupArchiveService`: build, inspect, validate, and restore an archive.
- `AttachmentStore`: import, read, optimize, and delete managed image files.
- `PaymentAppLauncher`: determine support where permitted and launch a UPI payment request.
- `TextRecognitionService`: recognize text from an image and return structured OCR candidates.
- `CloudBackupProvider`: list, upload, download, and delete backup archives.
- `BackupScheduler`: platform-specific scheduling and due-work execution.

Keep these interfaces small. Do not create abstractions that have no second implementation or clear cross-platform benefit.

## 10. Testing strategy

### Regression tests before feature work

- Existing mileage calculation fixtures.
- Fuel calculator behaviour.
- Odometer chronology hard blocks and soft warnings.
- Existing JSON backup v1 export/import fixtures.
- Replace-style restore and invalid/unsupported backup handling.
- Existing Android database upgrade path and iOS shared-data behaviour.

### Feature tests

- Archive structure, checksum validation, path traversal rejection, corrupt ZIP, missing attachment, duplicate attachment ID, and unsupported versions.
- Restore rollback/failure injection, including file/database/settings failure boundaries.
- Weekly due calculation, retry/backoff, idempotency, offline queue, revoked Drive access, and retention.
- UPI INR/non-INR gating, save-before-launch order, invalid fuel data, no installed app, launch failure, user cancellation, and duplicate tap protection.
- Attachment count limit, compression, permission denial, process interruption, entry deletion, and backup/restore.
- OCR extraction fixtures for varied receipts, Indian numeric formats, low-confidence values, wrong dashboard readings, and mandatory review.
- Cross-platform archive interoperability: create on Android and restore on iOS; create on iOS and restore on Android.

### Device testing

- Android physical devices across supported Android versions.
- Physical iPhone(s), not simulator-only validation, for camera, photo access, UPI handoff, Drive OAuth, and background scheduling.
- Test low storage, no network, revoked permissions, app force-close/relaunch, and interrupted uploads/restores.

## 11. Delivery gates

A workstream is not complete when code compiles alone. It must meet the acceptance criteria, preserve existing data, and pass cross-platform regression tests.

1. **Gate 0 — iOS stable:** iOS migration plan's definition of done is met; shared architecture and persistence strategy are documented.
2. **Gate 1 — Backup foundation:** legacy JSON compatibility, ZIP archive validation, safe local staging, and weekly Drive retry are tested.
3. **Gate 2 — UPI:** save-before-launch semantics and platform-specific fallbacks are tested.
4. **Gate 3 — Attachments:** database migrations, file lifecycle, and cross-platform archive restore are verified.
5. **Gate 4 — OCR:** real-world sample accuracy and mandatory review are accepted.
6. **Gate 5 — Advanced Drive:** manual upload/restore, automatic operation, retention, OAuth lifecycle, and privacy behaviour are complete.

Do not start the next workstream if a data-loss or restore-integrity issue remains open in the previous workstream.

## 12. Open implementation decisions (defer until the relevant workstream)

These are technical choices to validate against current platform APIs and the completed iOS architecture; they do not change the approved product scope:

- Exact Google Drive storage model and least-privilege OAuth scopes that support both automatic upload and user-driven restore.
- How the timestamp filename resolves same-minute collisions and how local time is represented across devices.
- Local staging cleanup after verified cloud upload, while ensuring no sole recoverable copy is deleted.
- Final image compression thresholds and whether byte-identical originals are needed. Current scope retains the scanned image as an attachment but allows storage optimization.
- Exact iOS UPI deep-link/return behaviour and whether a chooser-like experience is available; do not claim parity until verified.
- Final OCR engine per platform and confidence thresholds, based on sample testing.
- Final effort/schedule estimates after the iOS migration is complete and the shared architecture is known.

## 13. Definition of done for Fuel Garage 2.0

- [ ] All approved workstreams are delivered on Android and iOS.
- [ ] Existing users' data survives all database and file migrations.
- [ ] Existing JSON v1 backups remain restorable.
- [ ] New ZIP archives are portable between Android and iOS.
- [ ] Weekly backups are staged safely and retried when possible.
- [ ] Combined cloud retention keeps the latest three successful backups.
- [ ] UPI launch is INR-only, saves before handoff, and never implies payment verification.
- [ ] Up to five camera/gallery attachments can be managed per fuel entry.
- [ ] Receipt and odometer OCR always require user review.
- [ ] Existing mileage and chronology logic remains unchanged and authoritative.
- [ ] Offline fuel tracking remains fully functional without Drive authorization.
- [ ] Privacy disclosures reflect camera, photo, OCR, and Google Drive behaviour.
- [ ] Automated tests and physical-device regression tests pass on both platforms.

---

**Planning note:** The earlier Android-oriented effort estimate should not be treated as a delivery estimate for this cross-platform scope. Re-estimate each workstream after the iOS migration is stable and the actual shared/platform-specific boundaries are known.

---

## 14. Risk review decisions and implementation safeguards

This section resolves the cross-cutting risks identified during roadmap review. These requirements are normative for implementation; an implementation PR must not silently choose a different behaviour.

### 14.1 Workstream ownership and sequencing

The workstreams have the following non-overlapping ownership:

| Capability | Workstream 1 — Backup foundation | Workstream 5 — Advanced Drive |
|---|---|---|
| ZIP format, manifest, checksums and validation | Owns the canonical format and validator | Reuses; does not create another format |
| Local archive staging and pending-upload queue | Owns local staging and retryable upload foundation | Reuses and hardens lifecycle/account management |
| Weekly scheduled Drive upload | Owns minimum viable weekly upload and retry | Owns final cross-platform operational maturity |
| Manual Drive backup upload | Not in scope | Owns |
| Browse/list/download/restore from Drive | Not in scope | Owns |
| Drive connect/disconnect, account switching and full OAuth lifecycle UI | Only the minimum authorization needed for weekly upload | Owns complete lifecycle and management UX |
| Combined three-successful-backup cloud retention | Defines the shared policy and safe deletion contract | Completes and operates the same policy for manual + scheduled backups |

There must be one shared archive implementation, one upload queue/state model, and one retention policy. Workstream 5 must extend or complete Workstream 1 rather than reimplement it. Any new abstraction or replacement requires an architecture decision record and migration tests.

### 14.2 Post-iOS implementation gate and project tracking

The post-iOS gate is a hard project-level dependency, not merely a roadmap note.

- Create and keep a GitHub tracking issue titled **"Fuel Garage 2.0 implementation gate — wait for iOS migration sign-off"** open until Gate 0 is accepted.
- Link every Fuel Garage 2.0 implementation issue and PR to that tracking issue.
- Label those issues/PRs as post-iOS / blocked-by-iOS-migration where repository labels are available.
- No feature implementation branch, implementation PR, or release work for Workstreams 1–5 may begin before Gate 0 is explicitly checked off in the tracking issue.
- Architecture research, compatibility checks, test-fixture planning and documentation may happen earlier, but must not introduce production feature code or schema changes.
- Gate 0 sign-off requires the iOS migration definition of done, working Android and iOS builds, accepted shared architecture/persistence decisions, bidirectional legacy backup compatibility tests, and physical-device validation of core local CRUD.
- The roadmap owner must update the tracking issue with links to test evidence and the accepted architecture decisions before unblocking Workstream 1.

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
- `attachments`: array of stable attachment ID, normalized archive path, media type, byte length and SHA-256.
- `entryCount` / `attachmentCount` (validation aids; must match actual contents).

The manifest must not contain account tokens, OAuth credentials, device identifiers, absolute paths or unnecessary personal data. Reject duplicate attachment IDs, duplicate paths, invalid IDs, missing references, unreferenced attachment files and checksum/length mismatches. Unknown optional fields may be ignored; unsupported package or payload versions must be rejected with a clear message.

### 14.4 Atomic restore and recovery protocol

A restore is a staged replacement operation. It must never start mutating live data while archive validation or file extraction is still in progress.

1. Validate the complete archive, manifest, payload, checksums, limits and all attachment references without changing live data.
2. Extract attachments into a new isolated staging directory on the same filesystem as the managed attachment store. Use generated safe filenames only.
3. Parse and validate all records and settings. Validate foreign-key relationships and duplicate IDs before commit.
4. Create a recoverable snapshot of the current database, settings and attachment directory (or an equivalent rollback journal) before the first live mutation.
5. Enter a restore operation protected against concurrent edits, imports, attachment deletion and backup jobs.
6. Apply database changes in one Room transaction. Promote staged attachment files using same-filesystem atomic rename where supported; do not expose partially copied files as committed attachments.
7. Apply settings only after their snapshot is secured. Because Room and DataStore/other preference stores do not share a transaction, maintain a durable restore journal with operation ID and explicit states (prepared, database-applied, files-promoted, settings-applied, committed).
8. Mark the operation committed only after database, attachment files and settings all match the target restore. Then remove rollback material asynchronously.
9. If any step fails, restore the previous database, settings and attachment directory from the journal/snapshot before allowing normal app use. If automatic rollback itself fails, keep the app in a recoverable restore-required state, preserve all snapshots, and provide a clear recovery path; never delete the last known-good copy.

Crash recovery on next launch must inspect an unfinished journal and either complete a provably safe commit or roll back to the previous complete state. Do not guess. Add failure-injection tests at every boundary, including process termination between file promotion and settings application.

The same logical protocol must be implemented on Android and iOS, using platform-specific atomic file operations where needed. Document any filesystem guarantee that differs by platform.

### 14.5 Attachment lifecycle and storage limits

- The five-image maximum is enforced by the domain/service layer, not only by UI controls.
- Initial import policy: normalize supported images to JPEG where transparency is not semantically required; preserve PNG when transparency is required. Apply orientation correction and remove unnecessary metadata such as GPS location before permanent storage.
- Initial optimization target: longest edge no greater than 2,048 px and JPEG quality target 82, with a maximum stored file size of 10 MiB. If the optimized image remains above the limit, ask the user to choose a smaller image; do not silently degrade it repeatedly.
- Keep the optimized user-visible attachment as the OCR source. Byte-identical camera originals are not retained in this release scope.
- Import is staged: copy and validate the source, optimize, write to a temporary file, verify the output, atomically promote it, then insert metadata. On failure, remove the temporary file and do not create a metadata row.
- Deletion is also recoverable: mark/remove the database relationship and file through a journaled cleanup process. A failed file deletion must be retried and surfaced diagnostically; it must not leave a visible attachment pointing to a missing file.
- Fuel-entry deletion must not irreversibly remove files until the database operation is committed. Use a recoverable trash/staging location or equivalent two-phase cleanup.
- Enforce available-storage checks and show attachment size before/after optimization. Never promise unlimited storage.

### 14.6 Backup scheduling, retention and pending-queue limits

- Seven days is a due interval, not an exact execution guarantee. Android WorkManager and iOS BackgroundTasks are best-effort; check for due work on app launch/resume on both platforms.
- A scheduled run creates one immutable archive and stable backup operation ID before upload. Retries reuse that archive and ID; they must not regenerate different contents under the same operation ID.
- A Drive upload counts as successful only after the provider confirms completion and the uploaded object is re-read or otherwise integrity-verified against the manifest.
- Retention deletes only older cloud backups after a newer upload is confirmed and verified. Manual and scheduled backups share one ordered pool of the latest three successful cloud backups.
- Never count a pending, failed, partial or unverified upload as a successful retained backup.
- A pending local archive is never deleted while it is the only recoverable copy. If authorization is revoked, pause retries that require user interaction, expose a reconnect action and retain the queue.
- To prevent unbounded storage growth, allow at most three pending scheduled archives. If this limit is reached while Drive remains unavailable/revoked, preserve those archives, pause creation of additional scheduled archives, and show a persistent storage/backup warning until the user reconnects or explicitly resolves the queue. Do not silently discard pending archives. Manual backup must report insufficient queue/storage capacity rather than overwrite a pending archive.
- Once a cloud copy is verified, retain the local copy until the restore/retention bookkeeping is committed; then it may be cleaned according to a documented staging cleanup policy. Cleanup must be idempotent and recoverable.
- Test failures between upload completion, verification, retention deletion and local cleanup. The system must prefer temporary excess storage over loss of the only valid backup.

### 14.7 Timestamp and filename collision policy

Keep the requested local-time filename form `fuel_garage_backup_yyyyMMddHHmm.zip`. Resolve same-minute collisions by appending a deterministic sequence suffix before the extension: `_01`, `_02`, etc. Select the next unused name atomically within the destination. The manifest `createdAt` remains the authoritative UTC instant; `createdAtOffset` records the local offset used for display. Tests must cover daylight-saving transitions, timezone changes, clock rollback and simultaneous backup requests. Never overwrite an existing archive.

### 14.8 UPI handoff idempotency and user messaging

- Generate a unique pending-save operation ID when the user confirms **Save and Pay Using UPI**.
- Persist the fuel entry and the operation's completed-save state before launching the external app. The launch request must reference that operation ID.
- Disable repeated launch/save actions while the operation is in progress. On app resume, reconcile the pending operation and never insert a second entry for the same operation ID.
- If the process dies after save but before launch, retain the saved entry and show a recoverable "Entry saved; payment app was not opened" state. Do not automatically launch payment on restart without a fresh user action.
- If the process dies after launch, returning to the app must not repeat the save or infer payment status.
- UI must state that Fuel Garage only opens an external UPI app; it cannot confirm, track or guarantee payment. No payment-success state, receipt status or paid marker is introduced.
- Test cancellation, back navigation, app switching, duplicate taps, process death at each handoff boundary, and launch failure independently on Android and iOS.

### 14.9 OCR confidence, parsing and fallback

- OCR output is a candidate, never a saved value. Mandatory review remains in force regardless of confidence.
- Use field-level confidence where the platform engine exposes a calibrated score. A candidate below 0.85 is marked **Uncertain**; missing, malformed or ambiguous candidates remain blank. Do not compare uncalibrated confidence scores across different platform engines as if they were equivalent.
- If the OCR engine does not provide a reliable confidence score, use parser validation and mark the result **Review carefully** rather than inventing a numeric confidence.
- Numeric parsing must be locale-aware but conservative. Recognize tested Indian formats (for example, `1,234.56` and `1.234,56` only when context makes the convention unambiguous). If separators are ambiguous, leave the field blank and show the raw OCR text for manual entry.
- Do not infer a missing decimal point, quantity, date or odometer digit. Never auto-correct a plausible but uncertain number without showing the original candidate.
- A parsing failure must not block manual entry. Users can dismiss OCR and continue with the existing form.
- Before any OCR accuracy claim is used in product copy, test a representative, consented corpus of real receipts and dashboard photographs across supported devices, lighting, blur, glare, print formats and Indian numeric conventions. Report measured per-field results internally; do not promise a percentage in the UI without evidence.
- Store no OCR image or recognized text outside the user's attachment/data lifecycle, and do not send images to a server in the initial offline-first scope.

### 14.10 Shared architecture and evidence gates

"Shared architecture accepted" means all of the following evidence is reviewed and recorded:

- Approved module/source-set diagram and explicit shared-versus-platform ownership for every capability in Section 9.
- Accepted contracts and data models for archive, attachment, payment launch, OCR and cloud backup.
- A working Android and iOS proof-of-concept for the selected persistence and file-storage boundaries.
- Documented database schema export and non-destructive migration plan, with migration tests from every supported released schema.
- Demonstrated cross-platform serialization fixtures and bidirectional restore test plan.
- Documented platform scheduling, OAuth, UPI and OCR limitations; no parity assumption without a device test.
- Architecture decision record(s), owners, unresolved decisions and acceptance evidence linked from the Gate 0 tracking issue.

### 14.11 Room schema export prerequisite

Before attachment tables or any other Room schema change is implemented:

1. Set Room schema export to enabled and configure a checked-in schema directory.
2. Generate and commit the schema snapshot for the current database version 3 from the actual current source/build.
3. Establish the historical schema snapshots and migration chain for every released database version that must be supported. Do not reconstruct a historical schema by guessing from current entities.
4. Add automated migration tests using representative on-disk databases for each supported starting version.
5. Remove destructive migration fallback from production paths only when explicit migration coverage is complete; otherwise fail safely and preserve the existing database rather than dropping it.
6. Make schema snapshots and migration tests required checks for every future database-changing PR.

The current `exportSchema = false` state is a blocking prerequisite, not a minor documentation cleanup.

## 15. Review disposition

The risks raised in review are accepted. The decisions above resolve the required ownership, sequencing, integrity and platform-behaviour rules. Values such as archive/image limits and the initial OCR confidence marker are explicit starting defaults for implementation and must be validated with representative data and device testing before release. Any change requires a documented decision and updated acceptance tests.

