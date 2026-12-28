# Repository cleanup and troubleshooting

**28 December 2026 · Android · Branch `cleanup`**

The comparison point is [`f6689d4`](https://github.com/fahadrafan/MileageTracker/commit/f6689d408279083055cd7dcd286f1639ab36cf4c), the merge of [PR #32](https://github.com/fahadrafan/MileageTracker/pull/32) **before** this cleanup. The refactor moved responsibilities out of two large files and removed duplicate backup conversions. The Room schema, backup formats and dependencies stayed the same.

## Start with the symptom

Reproduce with a disposable garage. Record Add or Edit, the vehicle currency, display units, full-tank and gap flags, saved versus newly staged images, and the last dialog accepted or dismissed. For a restore, record the backup version, image inclusion choice and selected legacy units. Avoid logging real receipts, backup contents or payment details.

| Symptom | Inspect first | Regression check |
| --- | --- | --- |
| A value changes while typing or after an unchanged edit | [FuelEntryViewModel](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryViewModel.kt) calls [FuelCalculator](../shared/src/commonMain/kotlin/com/example/mileagetracker/domain/fuel/FuelCalculator.kt) for live edits. [FuelEntryValidator](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryValidator.kt) compares text with `OriginalFuelValues` to preserve unrounded stored values. | [FuelEntryHelpersTest](../shared/src/androidHostTest/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryHelpersTest.kt) covers unchanged fields, one changed field and simultaneous validation errors. |
| A camera or gallery round trip loses the first fill, edit or photo | [FuelAttachmentDrafts](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelAttachmentDrafts.kt) owns picker state and file cleanup. [FuelPickerDraft](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelPickerDraft.kt) captures inputs, calculator order and file references. Check the vehicle and entry IDs before applying a restored draft. | [AttachmentFlowTest](../shared/src/androidDeviceTest/kotlin/com/example/mileagetracker/data/database/AttachmentFlowTest.kt) runs `recreatedPickerRestoresFirstFillAndEditWithoutLosingStagedFiles`. See also [phone QA TC37](review-files/ATTACHMENT_PHONE_QA.md#tc37--first-fill-loses-the-draft-on-return-from-camera). |
| Removing a photo prompts at the wrong time or a retry loses a receipt | Inspect `FuelAttachmentDrafts.removeAttachment` and `changes`, then [FuelEntrySaveService.removalWarning](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntrySaveService.kt). Only saved image IDs enter the removal list. Cancelling a warning must leave the saved files intact. | `AttachmentFlowTest.updateConfirmsOnlySavedRemovalsAndKeepsReplacementsOnCancel` and `FuelEntryHelpersTest.stagedImageRemovalNeverQueuesDeletionOfASavedPhoto`. |
| Save repeats, skips a warning or rejects a gap | Check `saveBlocked`, `confirmedWarnings` and `persistEntry` in the ViewModel. Follow the selected gap and expected currency into [RefuellingGapMutationService](../shared/src/commonMain/kotlin/com/example/mileagetracker/data/repository/RefuellingGapMutationService.kt), which owns the final transaction. | [FuelEntrySaveWarningTest](../shared/src/androidDeviceTest/kotlin/com/example/mileagetracker/data/database/FuelEntrySaveWarningTest.kt) and [FuelEntryDoubleTapSaveTest](../shared/src/androidDeviceTest/kotlin/com/example/mileagetracker/data/database/FuelEntryDoubleTapSaveTest.kt). |
| UPI launches twice, opens before saving or leaves a pending operation | [FuelUpiHandoff](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelUpiHandoff.kt) owns confirmation, operation ID, app selection and acknowledgement. Compare the active ID with the persisted handoff status and [startup recovery](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/UpiRecoveryController.kt). | [FuelEntryUpiFlowTest](../shared/src/androidDeviceTest/kotlin/com/example/mileagetracker/data/database/FuelEntryUpiFlowTest.kt) and [UpiRecoveryControllerTest](../shared/src/androidDeviceTest/kotlin/com/example/mileagetracker/data/database/UpiRecoveryControllerTest.kt). |
| ZIP unexpectedly omits images or remembers an earlier exclusion | [SettingsExportDialogs](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/SettingsExportDialogs.kt) owns the current format's confirmation and oversized fallback. Trace `includeImages` through [SettingsViewModel](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/SettingsViewModel.kt). | [SettingsBackupDialogTest](../app/src/androidTest/java/com/example/mileagetracker/SettingsBackupDialogTest.kt) excludes images, cancels, reopens and checks that exclusion requires confirmation again. |
| Restore loses images, changes units twice or fails after restart | Check [SettingsRestoreDialogs](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/SettingsRestoreDialogs.kt) for the selected units and image-loss confirmation. Check the recovery target and committed data as described below. | [BackupRestoreFlowTest](../shared/src/persistenceTest/kotlin/com/example/mileagetracker/data/database/BackupRestoreFlowTest.kt) and `AttachmentFlowTest.fullArchiveRoundTripAndRestoreRecoveryPreserveImages`. |

## What moved and what stayed in place

| Original file | Lines before → after | Responsibility after cleanup |
| --- | --- | --- |
| `FuelEntryViewModel.kt` | 1,341 → 683 | Owns the form state, edit identity, calculator, warning decisions and save job. Coordinates the four fuel helpers above. |
| [SettingsScreen.kt](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/SettingsScreen.kt) | 1,415 → 326 | Owns navigation, file picker integration and the shared busy flag. Delegates to export and restore dialogs, [currency](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/CurrencySettingsDialogs.kt), [measurements](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/MeasurementSettingsDialogs.kt) and [shared components](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/settings/SettingsComponents.kt). |
| [BackupAndRestoreManager.kt](../shared/src/commonMain/kotlin/com/example/mileagetracker/backup/BackupAndRestoreManager.kt) | 632 → 576 | Shares the snapshot read transaction and legacy conversions across callers. Keeps portable exports and local recovery data separate. |

These counts describe the original files at cleanup time. Including the nine new production files, the net change was **+180 production lines**. Use the function names above when tracing later revisions.

### Save and recovery boundaries

1. The ViewModel loads the original entry before restoring a picker draft. A pending picker can outlive the Activity. Check explicit abandonment, late staging callbacks and `markCommitted` before changing cleanup timing.
2. Validation and unusual-value review precede mileage anomaly and removal reviews. Confirming one warning does not authorize another. [MileageCalculator](../shared/src/commonMain/kotlin/com/example/mileagetracker/utils/MileageCalculator.kt) remains responsible for mileage and anomaly detection. Odometer chronology and duplicate checks still apply on retry.
3. For UPI, `FuelSaveResult.ConfirmUpi` means validation reached the confirmation step. Only `Committed` permits completing the save. A retry of the same confirmed request reuses its operation ID. A failed app launch leaves the saved entry intact.

### Backup checks

- `withSnapshot` reads the garage in one Room transaction. `exportSnapshotData` allows an empty garage. `exportInternalSnapshot` also captures local UPI rows for rollback. Portable exports must never include those rows.
- `exportJson` requires a vehicle. Settings passes `includeImages = false` for standalone JSON. ZIP passes the user's choice. If a ZIP contains metadata but a photo is missing, compare the manifest and archive files with the attachment references before changing the snapshot reader.
- `materializeTargetSnapshot` and `applyRestore` both call `normalizeRestore`. The target is the expected database state used by [AndroidRestoreCoordinator](../shared/src/androidMain/kotlin/com/example/mileagetracker/backup/AndroidRestoreCoordinator.kt) during recovery. The user-facing preview shows counts and choices. A legacy backup with measurements still needs explicit source units before writing.
- `legacyBackupWithConfirmedSourceUnitsNormalizesMeasurementsOnce` compares the target with both exported snapshots after restoring miles and Imperial gallons. If it fails, compare odometer, fuel quantity, price, vehicle defaults and both gap bounds before investigating the recovery journal.

## Verification and reproduction

The local Gradle XML reports dated **28 December 2026, 18:03–18:04 IST** recorded **261 passed, 0 failed, 0 errors and 0 skipped**. Both connected suites ran on `Medium_Phone_API_37.0` (Android 17). A debug APK was present. These reports cover the emulator and JVM. They do not establish a physical-device or iOS retest of the cleanup.

| Gradle task | Passed | Local report directory |
| --- | ---: | --- |
| `:shared:testAndroidHostTest` | 143 | `shared/build/test-results/testAndroidHostTest/` |
| `:app:testDebugUnitTest` | 1 | `app/build/test-results/testDebugUnitTest/` |
| `:shared:connectedAndroidDeviceTest` | 89 | `shared/build/outputs/androidTest-results/connected/androidMain/` |
| `:app:connectedDebugAndroidTest` | 28 | `app/build/outputs/androidTest-results/connected/debug/` |

From the repository root, run the relevant suite first. To repeat the full check with an Android emulator connected, run

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :shared:testAndroidHostTest \
  :shared:connectedAndroidDeviceTest :app:connectedDebugAndroidTest
```

For a suspected regression, compare the same fixture and device with the pre-cleanup revision. The following commands are read-only and include staged and unstaged tracked changes in the comparison.

```sh
git status --short
git diff --stat f6689d4 -- shared/src app/src
git log --oneline f6689d4..HEAD -- shared/src app/src
```

Later features will appear in that range too. Narrow the comparison to the affected files and the first failing revision. Record the failing test, device, units, reproduction steps and observed state before attributing the problem to the cleanup.
