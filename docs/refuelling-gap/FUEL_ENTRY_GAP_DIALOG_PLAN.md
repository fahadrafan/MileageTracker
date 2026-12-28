# Record refuelling gap details from Add and Edit Fuel

**Status — Proposed follow-up.** Start after the [fuel entry modes work](../FUEL_ENTRY_MODES_IMPLEMENTATION_PLAN.md) is merged and the owner approves the implementation scope. All tasks below are open.

## Goal

A driver who missed a fill should be able to record everything they know while entering the next fill. Today the fuel form accepts a reason and notes. Adding a date or odometer range requires a second trip to History. Reuse the History dialog so the driver can complete the gap before saving the fuel entry.

Keep the [existing gap rules](../refuellling-gap/REFUELLING_GAP_IMPLEMENTATION_PLAN.md) and [regression checklist](../refuellling-gap/REFUELLING_GAP_QA_CHECKLIST.md) as references. The older documents live in the directory spelled `refuellling-gap`.

## Proposed interaction

| Action | Expected result |
| --- | --- |
| Turn on Refuelling Gap in Add or Edit | Open **Add Refuelling Gap**. Offer optional reason, date, starting odometer, ending odometer and notes. |
| Apply | Validate the available details, enable the switch and show a compact summary with **Edit gap details**. Apply changes only the fuel form draft. |
| Apply with no details | Keep the gap enabled and show “Gap before this fill” with the edit action. No field is mandatory. |
| Cancel, tap outside or press Back | Restore the state from before opening the dialog. A newly enabled switch returns to off. Cancelling an edit retains the previously applied details. |
| Edit gap details | Open **Edit Refuelling Gap** with the applied draft. Allow individual optional values to be cleared. |
| Turn off, then on again | Hide the summary while off. Reopen the retained draft when switched on again during the same form session. |
| Edit a fuel entry with a saved gap | Load the complete associated gap without automatically opening the dialog. Preserve the existing removal confirmation if the user updates with the switch off. |
| Save, Update or Save & UPI | Save the fuel entry and applied gap together. Keep the existing confirmation, validation and payment sequence. |
| Discard or leave the fuel form | Drop unsaved gap changes. Leave the saved fuel entry and gap intact. |
| Open View | Show only populated gap details, or the gap marker when empty. No switch, editing action or dialog. Refresh after a successful Update. |

Replace the inline reason and notes editors with the summary. Use the vehicle’s selected display units and existing date formatting. Keep the dialog scrollable with the keyboard open.

**Anomaly warning integration — proposed for confirmation.** Open the same dialog from **Mark Refuelling Gap**. Apply returns to the fuel form with Additional inputs expanded. Cancel returns to the warning without accepting it. Neither action automatically saves or launches a payment app.

## Placement and validation

- In the fuel form, show a read-only placement immediately before the proposed fuel entry. History retains its selectable placement and standalone gap workflow.
- Derive neighbours by odometer, excluding the original entry when editing. For a new 3,500 km entry following 3,000 km, show “Between 3,000 km and 3,500 km”. For a first fill, show “Before this fill” without inventing a lower bound.
- Allow opening the dialog before the fuel odometer or date is complete. Validate entered values against known bounds and defer unresolved placement checks until the parent fields are available.
- Reuse `GapBounds`, `GapNeighbours`, existing input parsing and unit conversion. Preserve the original precision of unchanged readings. Keep duplicate odometer checks, chronology warnings and placement reviews intact.
- Recheck against the latest history and final fuel values before committing. If a gap ends at 3,400 km and the fuel reading changes from 3,500 to 3,300 km, block the write, explain the conflict and let the user reopen the draft. Never silently clamp or discard a value.
- For an existing gap whose anchors change, retain the current placement review. Validate the proposed details against the selected placement and preserve unrelated gaps.

## Implementation checklist

- [ ] **Dialog** — Adapt `HistoryGapDialog.kt` to share its fields and validation between History and the fuel form. Keep History’s placement picker and save actions unchanged. Use **Apply** and **Cancel** in the fuel form.
- [ ] **Form state** — In `FuelEntryUiState.kt` and `FuelEntryViewModel.kt`, distinguish the saved gap, the applied draft, the switch state and temporary dialog edits. Load all saved fields. Keep View read-only.
- [ ] **Presentation** — In `FuelEntryScreen.kt`, connect the switch, summary, edit action and read-only details. Include the anomaly action if approved.
- [ ] **Recovery** — Extend `FuelPickerDraft.kt` and check `FuelAttachmentDrafts.kt`. Preserve applied values, explicit clears and a retained disabled draft across camera or gallery recreation. Default missing fields safely for older drafts. Never restore drafts in View.
- [ ] **Save** — Pass complete gap details through `FuelEntrySaveService.kt`. Review `RefuellingGapMutationService.kt`, particularly `withSavedDetails`, which currently restores saved date and odometer values. Distinguish an unchanged field from an intentional clear. Cover both ordinary saves and placement reviews. Validate the final proposed gap before writing and keep the operation transactional.
- [ ] **Regression coverage** — Extend the existing tests below and record results before sign-off.

No Room schema change, migration, backup format change, new dependency, mileage formula change or payment policy change is planned.

## Verification

| Coverage | Checks |
| --- | --- |
| Dialog and form | Extend `HistoryGapDialogTest` and fuel Compose tests for both entry modes, empty Apply, cancel, reopen, toggle off/on, explicit clears, View and the unchanged History picker. |
| Chronology | Extend `GapBoundsTest` and persistence coverage for first fill, retrospective insertion, moved entries, changed dates, one-sided bounds, kilometres and miles. |
| Save and recovery | Exercise `FuelEntrySaveWarningTest`, `FuelEntryUpiFlowTest` and `AttachmentFlowTest`. Verify cancellation, retries, no duplicate gaps, rollback on failure, unchanged precision and picker recreation with staged receipts. |
| Manual phone QA | Test large text, dark theme, keyboard scrolling, anomaly handling, Edit from View, discard and refresh. Confirm the same gap details in History and after backup/restore. |

Run after implementation with an Android emulator or phone connected.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :shared:testAndroidHostTest
./gradlew :shared:connectedAndroidDeviceTest :app:connectedDebugAndroidTest
```
