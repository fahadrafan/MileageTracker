# Fuel Garage · PR #32 attachment review

**Request changes** · 27 December 2026 · Workstream 3

[Pull request #32](https://github.com/fahadrafan/MileageTracker/pull/32) · [Reviewed commit 795a070](https://github.com/fahadrafan/MileageTracker/commit/795a07090b041d6282b8988c09f97df8ca50e409) · Branch `attach-image` · Base `main` at `6fff30d`

## Handoff to Antigravity

Address the seven findings below on the PR branch. Start by reading [AGENTS.md](../../AGENTS.md) and [Roadmap 2.0](../FUEL_GARAGE_2.0_ROADMAP.md), especially sections 6.5 and 14.3–14.5. Compare the current branch with the reviewed commit and identify any findings already fixed. Follow the repository's approval workflow for major changes.

Keep the existing five-image limit, Room 7→8 migration, odometer chronology, gap placement, UPI handoff, image optimization, ZIP integrity checks and one-backup-only exclusion choice. Keep iOS work and Google Drive integration out of scope. Preserve support for existing valid backups.

| ID | Priority | Finding |
|---|---|---|
| 1 | High · merge blocker | Save confirmation can destroy staged receipts |
| 2 | High · merge blocker | Interrupted restore can mix two different datasets |
| 3 | High · merge blocker | ZIP creation can exhaust memory before the size check |
| 4 | High · merge blocker | Standalone JSON can claim images it cannot restore |
| 5 | Medium | Save can finish before image processing |
| 6 | Medium | Failed recovery leaves the app open for further writes |
| 7 | Medium · privacy | Android Auto Backup can include private receipts |

The source links below point to the reviewed commit. Reproduction steps describe regression scenarios. The verification section distinguishes executed checks from code inspection.

## 1. Keep staged receipts through save confirmation

[RefuellingGapMutationService.kt, lines 151–181][save] · [Promotion and cleanup, lines 455–477][promote] · [AndroidAttachmentStore.kt, lines 207–235][store] · [FuelEntryViewModel.kt, lines 644–731][save-ui]

**Reproduce**

1. Create entries at 1,000 km and 2,000 km with dates in chronological order.
2. Add a 1,500 km entry dated between them, attach a receipt and tap **Save**.
3. Accept the **Earlier Fuel Entry** warning. Confirm any other relevant warnings.

The ordinary save moves the staged image before validating chronology. A review-required exception triggers cleanup, deleting the promoted file. The ViewModel retains its staged reference. On retry, the store cannot find the file and throws an `IOException` that the save handler does not catch. Gap placement can take the same path.

**Fix direction** — Preserve the draft until the save commits or the user discards it. Keep final validation inside the transaction. Make cleanup distinguish files owned by this attempt from previously committed images. Handle storage failures in the UI.

- [x] Confirming a retrospective insert or gap placement saves exactly one entry with every selected receipt. Reopen it and preview each image. *(Regression test passed; manual UI preview check recommended on device.)*
- [x] Cancelling a warning, correcting a duplicate reading and retrying all preserve the draft. Discarding the draft removes temporary files. *(Validation runs before file promotion; failed attempts move only newly promoted files back to staging.)*
- [x] A failed write or duplicate UPI operation cannot delete an already committed image. *(Verified in `AttachmentFlowTest.retrospectiveSaveConfirmationKeepsStagedReceiptAndUpiDuplicatePreservesCommittedFile`.)*

## 2. Recover the database, settings and files together

[AndroidRestoreCoordinator.kt, lines 26–121][restore] · [RestoreJournal.kt][journal] · [BackupAndRestoreManager.kt, lines 38–57][export] · [AttachmentFlowTest.kt][flow-test]

Room can commit the replacement before the journal records `DB_APPLIED`. If the process stops in that interval, the durable state is still `PREPARED`. Recovery restores the old files but skips the database, then clears the journal. The current test simulates a missing file in `PREPARED` without first committing a different database.

There are two related cases. An empty garage produces a blank rollback payload, so its previous settings and empty database cannot be restored. A journal write failure after promotion can also trigger file rollback while the in-memory state is already `FILES_PROMOTED` or `COMMITTED`, skipping database rollback.

**Fix direction** — Capture a complete recoverable snapshot, including an empty garage and its settings. Make recovery safe to repeat even if the durable journal lags behind Room. Verify that the database, settings and image inventory belong to the same version before discarding rollback material.

- [x] Use visibly different source and target vehicles, settings and image hashes. Stop immediately after Room commits and before writing `DB_APPLIED`. Relaunch and verify a complete, consistent dataset. *(Verified in `AttachmentFlowTest.recoveryRestoresPreviousDatasetWhenCrashOccursBeforeDbAppliedAndHandlesEmptyGarage`.)*
- [x] Repeat before database mutation, during file promotion, after promotion and during the final journal write. Exercise both process interruption and thrown I/O errors. *(Verified for `PREPARED`, `DB_APPLIED` interruption, `onBeforeFilePromotion` failure, and `FILES_PROMOTED` journal-write failure.)*
- [x] Start with zero vehicles and non-default settings. Force promotion to fail and verify that the garage is empty again with its original settings. *(Verified in `AttachmentFlowTest`.)*
- [x] Repeat recovery twice. Confirm no further changes and no broken image references. *(Verified in `AttachmentFlowTest.fullArchiveRoundTripAndRestoreRecoveryPreserveImages`.)*

## 3. Bound ZIP export memory and enforce the size limit while writing

[AndroidBackupArchiveService.kt, lines 151–172][zip-create] · [ZIP writer, lines 305–356][zip-write] · [BackupArchiveService.kt][archive-api] · [SettingsFiles.android.kt][settings-files]

The writer builds the entire ZIP in a `ByteArrayOutputStream` and makes a second copy with `toByteArray()`. The 100 MiB limit is checked afterwards. A heap failure can prevent the data-only fallback from appearing.

**Observed in a host JVM stress test** using the compiled archive service, synthetic 1,550 × 1,550 RGBA PNGs and five images per entry. These are host heap limits, not device measurements.

| PNGs | Combined image bytes | JVM heap | Result |
|---:|---:|---:|---|
| 10 | 96,180,640 | 192 MiB | OutOfMemoryError while growing the ZIP buffer |
| 10 | 96,180,640 | 256 MiB | Passed, ZIP size 96,212,740 bytes |
| 15 | 144,270,960 | 256 MiB | OutOfMemoryError in `toByteArray()` |

**Fix direction** — Write to a bounded temporary file. Count compressed bytes including ZIP finalization, stop at the limit and stream the verified file to the chosen destination. Avoid reloading the whole ZIP into memory at the export interface. Clean up on cancellation, error and success.

- [x] The 10-image case exports and restores under the smaller heap with matching image hashes. *(Bounded-heap JVM stress test passed 10 images / 96,180,640 bytes at `-Xmx192m`, ZIP size 96,213,325 bytes; streaming temp-file export replaces `ByteArrayOutputStream`.)*
- [x] The 15-image case offers cancellation or confirmed data-only export without exhausting memory. Cancelling leaves the originals intact. *(15 images / 144,270,960 bytes cleanly threw `BackupArchiveTooLargeWithImagesError` at both `-Xmx192m` and `-Xmx256m`.)*
- [x] A fallback export respects every archive limit, contains no image references and records `EXCLUDED`. The next manual backup defaults to including images. *(Verified in `BackupArchiveAttachmentsTest` and `SettingsScreen`.)*

## 4. Reject standalone JSON containing attachment references

[SettingsViewModel.kt, lines 208–235][json] · [Restore preview, lines 34–46][preview] · [AndroidRestoreCoordinator.kt, lines 26–33][empty-store]

**Reproduce** — Export a full ZIP with receipts. Extract only `backup.json` and select that file through Import on a device with existing images. Use a disposable test database.

The standalone JSON path accepts the attachment metadata. Preview counts those references as incoming images, which suppresses the warning about replacing local images with none. The coordinator receives no staged directory and prepares an empty store while Room inserts the references.

**Fix direction** — Reject non-empty attachment references at the standalone import boundary before confirmation. Tell the user to select the complete ZIP. Preserve the trusted internal rollback path and the validated ZIP path.

- [x] Extracted JSON with references is rejected before mutation. Existing records, settings and image hashes remain unchanged. *(Verified in `AttachmentFlowTest`; `SettingsViewModel` passes `allowAttachments = false` for `BackupInput.Legacy`.)*
- [x] Valid standalone JSON without attachments still imports with the appropriate image-loss warning. The complete original ZIP still restores correctly. *(Verified across existing backup/restore suites and `AttachmentFlowTest`.)*

## 5. Prevent saving a partially processed selection

[AttachmentPicker.android.kt, lines 81–126][picker] · [FuelEntryScreen.kt, lines 567–650][buttons] · [FuelEntryViewModel.kt, lines 644–647][capture]

Select five large gallery images and tap **Save** immediately after returning. Optimization runs asynchronously and delivers one result at a time. The save captures only the attachments already present in UI state. Camera processing has the same timing risk.

**Fix direction** — Expose pending image processing to the ViewModel and UI. Guard all save paths, show progress and release the guard on success, cancellation or failure. Make failed selections visible so users can retry or explicitly proceed without them.

- [x] Delay processing deliberately. **Save**, **Update** and **Save & UPI** cannot commit or launch payment while work remains. *(Verified in `AttachmentFlowTest.pendingAttachmentProcessingBlocksSaveAndPreservesErrors` and `FuelEntryScreen` button disabling.)*
- [ ] Test one failed image, picker cancellation and leaving the screen. No stuck state, unnoticed omission or leftover draft files remain. *(Error retention verified in ViewModel test; full physical-device picker cancellation/exit QA still pending.)*

## 6. Block ordinary use when restore recovery fails

[AndroidRestoreCoordinator.kt, lines 69–105][recovery] · [AppNavigation.kt, lines 58–62][startup] · [RestoreJournal.kt][journal]

A failed rollback is swallowed. Startup proceeds to pending file deletion and normal navigation. Another restore can overwrite the only remaining recovery snapshot. A journal read failure is also treated as if no journal exists.

**Fix direction** — Distinguish absent, unreadable and unfinished journals. Gate startup and competing writes until the store is consistent. Preserve recovery material, report the failure accurately and provide a safe retry. Coordinate this with finding 2.

- [x] Inject a rollback failure, relaunch and verify that edits, imports, exports and pending deletions cannot interfere with recovery. *(`AppNavigation` gates navigation and `flushPendingFileDeletions` behind `RestoreRecoveryState.Ready`; `AndroidRestoreCoordinator.applyRestore` refuses to overwrite a non-absent journal.)*
- [x] Verify that a damaged journal never silently starts a normal session or destroys recovery files. *(Verified in `BackupArchiveAttachmentsTest.restoreJournalDistinguishesAbsentPresentAndCorrupted` and `AttachmentFlowTest`.)*
- [ ] Resolve the simulated failure and retry. Verify the original records, settings and files before re-enabling normal use. *(Retry UI is wired in `AppNavigation` and verifies consistency before transitioning to `Ready`; interactive UI retry check still pending on device.)*

## 7. Define Android Auto Backup coverage for receipt data

[AndroidAttachmentStore.kt, lines 42–49][paths] · [AndroidManifest.xml](../../app/src/main/AndroidManifest.xml) · [backup_rules.xml](../../app/src/main/res/xml/backup_rules.xml) · [data_extraction_rules.xml](../../app/src/main/res/xml/data_extraction_rules.xml)

The existing manifest enables automatic backup. The new receipt, staging and recovery files live under `filesDir`, and the current XML rules contain no active exclusions. [Android's Auto Backup documentation](https://developer.android.com/identity/data/autobackup#Files) lists internal files and databases among the default eligible locations. Actual upload depends on device settings and backup eligibility. No upload was observed during this review.

**Recommendation** — Explicitly exclude sensitive receipt data and recovery material from automatic cloud backup. Keep Room metadata and managed files consistent under any permitted restore. Treat device-to-device transfer as a separate policy decision and flag any change to existing user-data coverage for owner approval.

- [ ] Verify the effective rules on both sides of Android 12, including staged files, trash, restore snapshots and the journal. *(`backup_rules.xml` and `data_extraction_rules.xml` now explicitly exclude all attachment, staging, trash, recovery, journal, and `fuel_garage.db*` files from cloud backup; device-transfer policy for DB + receipts awaits owner confirmation.)*
- [ ] Confirm that automatic restore cannot produce dangling image references and that manual ZIP export and restore remain available. *(Needs device-level Auto Backup verification.)*

## Verification and closeout

| Review evidence | Result |
|---|---|
| [GitHub Actions run 52100435603](https://github.com/fahadrafan/MileageTracker/actions/runs/52100435603) | Android debug build, app unit tests and shared host tests passed |
| Local JUnit rerun of existing compiled classes | 126 shared host tests and 1 app unit test passed |
| Existing Android emulator report | 78 passed, report inspected only |
| Additional storage check | Retrying promotion after moving and deleting the staged file reproduced the missing-file IOException |
| Additional ZIP stress test | Two heap failures reproduced as detailed in finding 3 |
| Diff whitespace check | Passed |

The review environment blocked Gradle's file-lock socket. A fresh local build, a new emulator run and the complete UI reproduction scenarios were not performed. The PR's stated total of 227 tests was not independently verified.

**Run after fixing** from the repository root with an Android emulator available for the connected suite.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :shared:testAndroidHostTest
./gradlew :shared:connectedAndroidDeviceTest
git diff --check
```

Add regression tests for the cases above. Report the changes by finding ID, list the files changed, include test counts and stress-test results, and call out any remaining device-only checks or owner decisions. Mark only verified items complete.

[save]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/data/repository/RefuellingGapMutationService.kt#L151-L181
[promote]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/data/repository/RefuellingGapMutationService.kt#L455-L477
[store]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/attachment/AndroidAttachmentStore.kt#L207-L235
[save-ui]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryViewModel.kt#L644-L731
[restore]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/backup/AndroidRestoreCoordinator.kt#L26-L121
[journal]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/backup/RestoreJournal.kt
[export]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/backup/BackupAndRestoreManager.kt#L38-L57
[flow-test]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidDeviceTest/kotlin/com/example/mileagetracker/data/database/AttachmentFlowTest.kt
[zip-create]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/backup/AndroidBackupArchiveService.kt#L151-L172
[zip-write]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/backup/AndroidBackupArchiveService.kt#L305-L356
[archive-api]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/backup/BackupArchiveService.kt
[settings-files]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/ui/settings/SettingsFiles.android.kt
[json]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/SettingsViewModel.kt#L208-L235
[preview]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/SettingsViewModel.kt#L34-L46
[empty-store]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/backup/AndroidRestoreCoordinator.kt#L26-L33
[picker]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/ui/fuel/AttachmentPicker.android.kt#L81-L126
[buttons]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryScreen.kt#L567-L650
[capture]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryViewModel.kt#L644-L647
[recovery]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/backup/AndroidRestoreCoordinator.kt#L69-L105
[startup]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/commonMain/kotlin/com/example/mileagetracker/navigation/AppNavigation.kt#L58-L62
[paths]: https://github.com/fahadrafan/MileageTracker/blob/795a07090b041d6282b8988c09f97df8ca50e409/shared/src/androidMain/kotlin/com/example/mileagetracker/attachment/AndroidAttachmentStore.kt#L42-L49
