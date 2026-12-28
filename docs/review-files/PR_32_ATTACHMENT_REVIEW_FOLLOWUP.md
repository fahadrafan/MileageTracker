# Fuel Garage PR #32 · Follow-up review

**Request changes** · 27 December 2026 · [PR #32](https://github.com/fahadrafan/MileageTracker/pull/32)

This review covers the 26 tracked local modifications on `attach-image` over `795a070`. At review time the GitHub PR still pointed to that original commit. Its CI result does not verify the local fixes. Line numbers refer to the local files reviewed. See the [first review](PR_32_ATTACHMENT_REVIEW.md) and [Roadmap sections 14.4–14.5](../FUEL_GARAGE_2.0_ROADMAP.md).

## Original findings

| ID | Assessment | Evidence and gaps |
|---|---|---|
| 1 | Original retry defect addressed | Validation precedes promotion. The duplicate UPI path checks the operation first. The compiled store passed promotion, rollback, retry and duplicate checks. The existing device report includes a passing retrospective-save test. |
| 2 | Partial | Clean PREPARED recovery worked twice. The empty-garage device test passed in the existing report. Incomplete snapshots and extra files still break recovery. See A and B. |
| 3 | Original memory defect addressed | File-based export, inspection and all 10 image hashes passed at 192 MiB. Oversize rejection and confirmed data-only export worked in the service. |
| 4 | Settings import addressed | Standalone JSON now passes `allowAttachments = false`. Make rejection the default for public string-based restore APIs too, since `BackupAndRestoreManager.restore(jsonText)` still defaults to accepting references. No current Settings bypass was found. |
| 5 | Partial | Save, Update and Save & UPI are guarded during processing. Picker cancellation and recreation still need work. See F. |
| 6 | Partial | RecoveryRequired blocks navigation once observed. Initial startup, active restore and a persistently unreadable journal remain problematic. See C and D. |
| 7 | Cloud exclusions packaged | The debug APK contains the legacy and Android 12+ exclusions for the database, receipts and recovery material. Android 12+ device transfer still allows the live database and receipts together. Confirm that policy and test on devices. |

## Merge blockers

### A. Recovery can erase the last good copy of a receipt

[AndroidRestoreCoordinator.kt, lines 194–247][coord] · [AndroidAttachmentStore.kt, lines 311–363][store]

**Reproduced with the compiled coordinator and file store, using a database stand-in.** Start with a PREPARED journal, one receipt in the previous metadata, an intact live receipt and an existing rollback directory missing that receipt. A crash before promotion can leave the live file intact.

The coordinator checks only that the directory exists. The store deletes every live file before reading the rollback copy. The first recovery attempt changed the live file count from one to zero, restored one metadata row and returned RecoveryRequired. Retry could not recover the receipt.

- [x] Validate every required rollback file by name, size and SHA-256 before changing the live store. Check the original snapshot before the first database mutation too. *(`AndroidAttachmentStore.verifyReferencedFilesIn` + `snapshotReferencedAttachments` run before mutating Room in `AndroidRestoreCoordinator.applyRestore`.)*
- [x] If a needed file is intact in the live store, preserve it. Never destroy a usable copy when the rollback source is incomplete. Stage and verify the replacement before switching stores. *(Implemented in `restoreReferencedFilesSafely`; verified in `AttachmentFlowTest.incompleteSnapshotPreservesLiveReceiptAndOrphanDoesNotBlockRecovery`.)*
- [x] Test a missing file, a corrupt file and an unreadable directory. Verify the live receipt hash is unchanged after two failed attempts. *(Missing rollback file, corrupt rollback+live files, and repeated `RecoveryRequired` attempts verified in `AttachmentFlowTest.incompleteSnapshotPreservesLiveReceiptAndOrphanDoesNotBlockRecovery`; unreadable directory handled via `canRead()` / `runCatching`.)*

### B. One unreferenced image can permanently block recovery

[RefuellingGapMutationService.kt, lines 468–497][save] · [AndroidAttachmentStore.kt, lines 270–280 and 311–325][store] · [AndroidRestoreCoordinator.kt, lines 234–245][coord]

A process stop after a file moves into permanent storage but before Room commits can leave an unreferenced file. Startup cleans only staging and trash. Snapshot creation copies every managed filename, but recovery requires exact equality with the database inventory.

**Reproduced in the host harness.** With a valid referenced image and one extra image, both recovery attempts restored the same two files, compared them against one reference and returned RecoveryRequired. The journal remained present. The same clean fixture without the extra file returned Ready on both attempts.

- [x] Build rollback inventory from referenced records. Safely quarantine or reconcile unreferenced files after accounting for pending deletions and active journals. *(`snapshotReferencedAttachments` copies only referenced files; `quarantineUnreferencedFiles` moves orphans into `attachments_quarantine/` while respecting `pending_file_deletions`.)*
- [x] Simulate interruption after promotion and before metadata commit, then interrupt a restore. Verify recovery completes twice and preserves all referenced images. *(Verified in `AttachmentFlowTest.incompleteSnapshotPreservesLiveReceiptAndOrphanDoesNotBlockRecovery`.)*

### C. Startup recovery and active restore are not mutually exclusive

[AndroidRestoreCoordinator.kt, lines 29–45 and 165–192][coord] · [AppNavigation.kt, lines 68–88 and 133–141][nav] · [SettingsScreen.kt, lines 89–114, 140–170 and 265–320][settings]

**Confirmed initial state, remaining race identified by inspection.** A newly constructed coordinator reported Ready even with a corrupt or unfinished journal. The first composition can enter normal navigation and schedule deletion cleanup from that initial value. Recovery starts in another effect. During a user-initiated restore, the coordinator stays Ready. The Settings flag restricts file actions but leaves navigation and preference writes available. Activity recreation can start another recovery against a live restore. The journal existence check is separate from the subsequent writes.

- [x] Start in a checking state and finish recovery before normal navigation, UPI reconciliation or deletion cleanup. Serialize restore and recovery in a shared owner that survives screen recreation. *(`AndroidRestoreCoordinator` starts in `Recovering`, guards restore/recovery with one `Mutex` on `AppContainer`, and runs all heavy work on `Dispatchers.IO`; verified initial state and concurrent mutex rejection in `AttachmentFlowTest`.)*
- [x] Prevent overlapping edits, preference mutations, cleanup and backup work during replacement. Keep blocking file copies, JSON decoding and hashing off the main thread, including recovery and retry. *(`AppNavigation` renders a non-unmounting blocking `Restoring` overlay with `BackHandler` and pointer interception while `applyRestore` holds the mutex; I/O runs on `Dispatchers.IO`.)*
- [ ] Pause after the Room commit, then rotate, navigate back, try a settings change and trigger a second recovery. Verify only one operation owns the journal and no competing writes slip through. *(Concurrent mutex + reopened-DB `PREPARED` recovery verified in `AttachmentFlowTest.reopenedDatabaseRecoversPreparedJournalPreservesUpiAndSerializesOperations`; interactive rotation/back/settings-tap manual UI QA remains pending.)*

## Other findings

### D. A corrupted journal leaves no working recovery action · Medium

[RestoreJournal.kt, lines 50–59 and 87–91][journal] · [AndroidRestoreCoordinator.kt, lines 165–191][coord] · [AppNavigation.kt, lines 103–130][nav]

**Reproduced.** A malformed journal produced RecoveryRequired twice. Retry only rereads the same bytes. Also, `clear()` ignores the result of deleting the journal and then removes the snapshots. If journal deletion fails, the next launch can see a journal with no recovery material.

- [x] Handle permanent corruption separately from transient I/O errors. Preserve recovery evidence and provide a safe recovery or export path. Keep snapshots if journal removal fails. Never silently reset user data. *(`RestoreJournalReadResult.Corrupted(isPermanent)` distinguishes `SerializationException`/`IllegalArgumentException` from `IOException`; `clear()` deletes `journalFile` first and keeps snapshots if unlink fails; `recoverFromSavedSnapshot()` quarantines corrupt journal before restoring a verified snapshot.)*
- [x] Test an unreadable journal, failed deletion and successful recovery after a transient failure. *(Permanent corruption + quarantine + `clear()` keeping snapshots on unlink failure verified in `BackupArchiveAttachmentsTest`; `recoverFromSavedSnapshot()` verified in `AttachmentFlowTest.reopenedDatabaseRecoversPreparedJournalPreservesUpiAndSerializesOperations`.)*

### E. Rollback drops pending UPI handoffs · Medium

[BackupAndRestoreManager.kt, lines 42–79 and 327–342][manager] · [UpiHandoffOperation.kt, lines 8–22][upi]

The internal snapshot omits UPI operations. Deleting entries or vehicles cascades into the handoff table. Re-inserting the prior records does not restore the pending operation. This also matters when PREPARED recovery rewrites an otherwise unchanged database.

**Verified in SQLite using the project's exported Room v8 schema.** Replacing and reinserting one vehicle and one fuel entry changed the pending handoff count from one to zero. The fuel entry itself remained. This affects the recovery prompt and operation history, not proof of payment.

- [x] Preserve local handoff state in internal rollback material or avoid rewriting an already intact database. Keep handoffs out of portable backups. *(`InternalRestoreSnapshot` persists `upiOperations` exclusively inside local recovery snapshots — never in portable JSON/ZIP/CSV — and `rollbackToPreviousSafely` skips rewriting DB when canonical state already matches.)*
- [x] Force rollback with a pending operation and verify the original ID, status and entry link survive exactly once. Never launch a payment automatically. *(Verified in `AttachmentFlowTest.reopenedDatabaseRecoversPreparedJournalPreservesUpiAndSerializesOperations`.)*

### F. Picker recreation can lose a capture or abandon staged images · Medium

[AttachmentPicker.android.kt, lines 69–148][picker] · [FuelEntryViewModel.kt, lines 1060–1069][vm]

**Code inspection, device reproduction pending.** The camera file is held in Compose `remember` and deleted on disposal. Recreating the activity while the camera is open can lose the pending path. The returned result is then ignored. Gallery or camera processing can also finish writing a staged file after the UI coroutine is cancelled, before the ViewModel receives it. That file is absent from draft cleanup until a later startup.

- [x] Keep the pending capture identity across recreation. Clean up unclaimed files on cancellation and report failed or interrupted selections. *(`pendingCameraFileName` and `onDiscardCameraFile` live on `FuelEntryViewModel`; image staging runs on `viewModelScope`; `onAttachmentStaged` discards files arriving after `onCleared()`. Unit test verified in `AttachmentFlowTest.viewModelCleanupDiscardsUnclaimedCameraAndLateStagedFiles`.)*
- [ ] Rotate during capture, cancel a large multi-select import, and leave mid-optimization. Check the resulting draft, pending count and staging directory. *(Pending manual physical-device QA.)*

## Verification limits and next checks

- Reran 128 compiled shared host tests and one compiled app test with JUnit. All passed. The existing connected Android XML report recorded 81 passing tests. The latest Fuel Entry screen edit postdates that report.
- On a 192 MiB host JVM, 10 PNGs totaling 96,180,640 bytes yielded a 96,212,740-byte ZIP. Inspection verified the payload and all image hashes. Fifteen PNGs totaling 144,270,960 bytes raised the intended size error. Data-only export recorded EXCLUDED and all 15 originals remained.
- Recovery probes used the actual compiled Android coordinator, journal and file store with an in-memory stand-in for the database manager. They are not full Android process-death tests. The UPI probe used an in-memory SQLite database with the exported v8 schema.
- The test at [AttachmentFlowTest.kt, lines 387–404][test] throws an exception caught by the running coordinator. It verifies in-process rollback. Add a separate test that leaves a durable PREPARED journal with the target database already applied, reopens the database and creates a new coordinator.
- The local environment blocked Gradle's lock socket and ADB startup. Fresh builds, Android lifecycle tests and real backup/transfer behavior remain unverified. The local diff passed `git diff --check`.

After addressing the findings, run the following from the repository root and record the test results. Confirm GitHub's PR head contains the changes before relying on CI.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :shared:testAndroidHostTest
./gradlew :shared:connectedAndroidDeviceTest
git diff --check
```

[coord]: ../../shared/src/androidMain/kotlin/com/example/mileagetracker/backup/AndroidRestoreCoordinator.kt
[store]: ../../shared/src/androidMain/kotlin/com/example/mileagetracker/attachment/AndroidAttachmentStore.kt
[save]: ../../shared/src/commonMain/kotlin/com/example/mileagetracker/data/repository/RefuellingGapMutationService.kt
[nav]: ../../shared/src/commonMain/kotlin/com/example/mileagetracker/navigation/AppNavigation.kt
[settings]: ../../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/SettingsScreen.kt
[journal]: ../../shared/src/androidMain/kotlin/com/example/mileagetracker/backup/RestoreJournal.kt
[manager]: ../../shared/src/commonMain/kotlin/com/example/mileagetracker/backup/BackupAndRestoreManager.kt
[upi]: ../../shared/src/commonMain/kotlin/com/example/mileagetracker/data/entity/UpiHandoffOperation.kt
[picker]: ../../shared/src/androidMain/kotlin/com/example/mileagetracker/ui/fuel/AttachmentPicker.android.kt
[vm]: ../../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryViewModel.kt
[test]: ../../shared/src/androidDeviceTest/kotlin/com/example/mileagetracker/data/database/AttachmentFlowTest.kt
