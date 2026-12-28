# Fuel Garage — Shared Add, View and Edit Fuel screen

**Status** — Owner approved both entry points and return to refreshed details on 28 December 2026. Implemented locally. Android device verification and sign-off remain open.

The [repository cleanup guide](REPOSITORY_CLEANUP.md) describes the current Add and Edit helpers. Reuse them for writable modes and keep View independent of draft recovery, validation, saves and payment launches.

Let someone tap a fuel entry, read the complete record and zoom a receipt without entering Edit. Keep the common form compact enough to reach the main actions with fewer scrolls.

## Layout reference

<img src="generated_images/exec-fd249193-b815-4cfb-8a7b-07d4a273ec98.png" width="320" alt="Add Fuel with date beside odometer, amount beside price, full-width quantity, and Full Tank on its own line">

Use this mockup for Add and Edit. View groups the date and odometer, amount and price, and quantity and Full Tank status in a read-only Material 3 card. Separate Refuel Details and Fuel Details with a divider, place units beside the values and stack pairs when space is limited. Values, units and payment actions are illustrative.

| Section | Layout |
| --- | --- |
| Refuel Details | Refill Date with calendar on the left and Odometer on the right. Allow the date to use spare odometer width before stacking. Left-align the distance driven and Last Reading hints below the full row when available. |
| Fuel Details | Keep the calculator hint in Add and Edit. Pair Amount Paid with Fuel Price in equal columns. |
| Fuel Quantity | Span the full width below Amount Paid and Fuel Price. |
| Full Tank | Give the switch and label their own left-aligned row below Fuel Quantity. |
| Additional inputs | Keep the full-width expandable section for receipts and refuelling gap details. |
| Actions | Show the existing actions for the active mode below the section. |

Keep Material 3 typography, spacing, touch targets and theme colours. Use the vehicle currency and selected units, including miles and both gallon variants. Keep each error or warning with its field. Allow helper text to wrap. If either field cannot fit its label, value and controls at the available width or font scale, stack that pair in reading order. Keep the screen scrollable with the keyboard open. Preserve focus order and entered text when the layout changes.

## Mode behaviour

| | Add | View | Edit |
| --- | --- | --- | --- |
| Title | Add Fuel | Fuel Entry Details | Edit Fuel Entry |
| Initial data | Existing vehicle defaults and optional initial odometer | Saved entry | Saved entry and any valid restored picker draft |
| Fields, date, Full Tank and gap controls | Editable | Read-only | Editable |
| Calculator and save validation | Existing behaviour | Inactive | Existing behaviour |
| Receipts | Add, preview, zoom, remove | Preview, zoom, pan, close | Add, preview, zoom, remove |
| Top-bar action | Existing behaviour | Edit | Existing behaviour |
| Bottom actions | Cancel and Save, plus Save & UPI when eligible | None | Discard and Update |

In View, keep values legible with normal contrast. Hide entry instructions, attachment management and payment controls. Do not open the keyboard, date picker or gap selector. Show saved gap reason and notes. Expand Additional inputs on initial load when receipts or a gap exist. Allow collapse and reopening without changing the entry. Omit the section in View when empty.

## Navigation

| Interaction | Destination or outcome |
| --- | --- |
| Tap a History fuel card, including the paperclip | Open View for that entry. Leave standalone gap cards unchanged. |
| Use the History overflow menu | Keep direct Edit and Delete. Menu taps must not also open View. |
| Tap a Dashboard Recent Fills row | Open View. Preserve the Full Tank tooltip and View All action. |
| Tap Edit in View | Push the existing Edit destination for the same vehicle and entry. |
| Update successfully from View | Return to View and refresh fields, photos and gap details from storage. |
| Discard or go Back from Edit | Return to the previous destination with saved data intact. Direct History edits still return to History. |
| Go Back in View | Close an open preview first, then return to the originating list at its previous position. |

View renders saved values as plain text, including the date and Full Tank status. Only Add and Edit compose the interactive date field. Each destination owns its ViewModel. A successful Edit signals the previous View through its saved state. Direct edits from History have no View result.

## Implementation checklist

Add and Edit already share [FuelEntryScreen.kt](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryScreen.kt) and [FuelEntryViewModel.kt](../shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryViewModel.kt). Keep one screen and one ViewModel class. Give each navigation destination its own instance so editing cannot mutate the underlying View.

### 1. Establish one mode per destination

- [x] In [AppNavigation.kt](../shared/src/commonMain/kotlin/com/example/mileagetracker/navigation/AppNavigation.kt), retain AddFuel and EditFuel. Add a typed ViewFuel route with vehicle and entry IDs. Pass IDs only. Derive the immutable mode from the destination when constructing the ViewModel.
- [x] Define `enum class FuelEntryMode { ADD, VIEW, EDIT }` alongside `FuelEntryUiState`. Replace the screen's `isEditMode` argument and the ViewModel's current `editingEntryId != null` mode check with this single source of truth. Update constructors and test callers. Keep entry identity separate from mode.
- [x] Extract the common saved-entry read and display mapping from `loadEntryForEdit`. Reuse existing repository, attachment metadata, gap lookup and unit conversion logic. Preserve original unrounded values for Edit. Keep defaults, restoration and validation specific to the appropriate writable mode.
- [x] Expose loading, ready and unavailable states for existing entries. If an entry is missing or belongs to another vehicle, offer Back and prevent Edit or Update. Never fall through to the new-entry save path.
- [x] Reject writes, picker launches, attachment removal and payment requests in View at the ViewModel boundary. Require Add for UPI before applying existing eligibility checks. A false Edit flag alone would also admit View.

### 2. Share the compact form and receipt viewer

- [x] In `FuelEntryScreen.kt`, group the shared fields by section and apply the layout above. Use existing `FGTopBar` actions for Edit. Keep the ViewModel responsible for calling `FuelCalculator` and `FuelEntryValidator`.
- [x] In `ui/components/fields/RefuelDateField.kt` and the shared form, handle read-only values without active trailing buttons, focus-loss mutations, clickable switch rows or dropdowns. Reuse `FGOutlinedTextField` where suitable.
- [x] Make the removal callback optional in `AttachmentPicker.kt`, `AttachmentPicker.android.kt` and `AttachmentPicker.ios.kt`. Hide Remove when absent. In View, skip picker registration and thumbnail removal controls. Preserve Android pinch-to-zoom and panning. Keep the iOS declaration compatible with its existing capabilities.
- [x] Keep the existing scroll to the action row when expanding Additional inputs in Add and Edit. In View, scroll to the revealed content if needed. Never target a missing button row.

### 3. Connect navigation and protect drafts

- [x] Wire the card callback in `ui/history/HistoryScreen.kt` and the row callback in `ui/dashboard/DashboardScreen.kt`. Give each an accessible click label. Avoid duplicate navigation on rapid taps.
- [x] On successful Update, signal the previous View destination through its saved state and consume the result once to reload the matching entry. Load fresh on recreation. Failed or cancelled updates stay in Edit until the user leaves. Avoid duplicate back-stack pops.
- [x] Keep `FuelPickerDraft`, the picker saved state and staged-file cleanup scoped to Add or Edit. View reads committed files only. Preserve recovery of earlier unsaved photos across camera and gallery recreation, plus existing confirmation before removing saved images.

No schema, backup, migration, chronology, mileage, payment policy or new dependency changes are planned. Keep the existing fuel calculator and refuelling gap rules.

## PR #34 review decisions

The owner approved the following scope after reviewing commit `b5f05a7`.

| Finding | Decision and rationale |
| --- | --- |
| 1. View formatting | Keep two decimal places and use the device locale for saved odometer and quantity values, consistent with currency. The values are already in the selected units. Keep the editable strings in input format. |
| 2. Recent Fills | Retain the original compact rows and divider spacing. The owner compared several layouts on a phone and rejected the added 48 dp minimum row height. Verify taps near dividers and confirm the Full Tank tooltip opens independently of View. |
| 3. Gap details | View shows the linked gap reason and notes in this PR. The [gap dialog follow-up](refuelling-gap/FUEL_ENTRY_GAP_DIALOG_PLAN.md) covers the optional gap date and odometer range alongside Add and Edit support. |
| 4. Cancel and Discard | The owner requested red Cancel and Discard labels app-wide. Only Delete Vehicle and Delete Fuel Entry use default Cancel and red Delete. These two exceptions are intentional. Keep the existing gap removal dialog unchanged. |
| 5. Loading and unavailable entries | Respect safe drawing insets. Keep loading minimal and the unavailable message and Back action scrollable on short screens. |
| 6. Attachment preview | Skip an empty gallery, bound the initial and current pages, and disable removal while scrolling or waiting for the pager to settle on a valid index. |
| 7. UPI eligibility | The screen and ViewModel use the same Add-only eligibility check, including during confirmation and save. INR, the feature setting and launcher availability remain required. |

## Verification and sign-off

### Local verification on 28 December 2026

- [x] Compiled shared Android, app and instrumentation test sources directly with Kotlin 2.2.10 and the Compose and serialization compiler plugins, using cached dependencies and existing generated Room sources.
- [x] Ran 151 app and shared host tests through JUnit 4.13.2 after the PR #34 changes. All passed, including German and US formatting in `SavedReadingTest` and Add-only UPI checks in `FuelEntryModeTest`.
- [x] Added device coverage for navigation through both lists, Update, Discard, read-only controls, missing or mismatched entries, and isolation of saved and staged receipts. Compiled the new Back navigation and shrinking gallery tests. Connected execution remains pending.
- [ ] Build the debug APK and run the Gradle suites below. The sandbox denied the wrapper lock and Gradle socket creation. Direct compilation does not verify APK packaging or code generation.
- [ ] Run the connected tests and manual checks below. ADB could not start its local listener. Owner screenshots showed stacked fields on the phone and excess Recent Fills spacing. The owner confirmed the revised fuel form and restored Recent Fills spacing on the phone. Check the new View summary card on the phone and emulator, including large font scales. The iOS preview signature was updated but no iOS build was run.


The navigation regression is in `FuelEntryUpiUiTest`. Saved versus staged receipt checks and invalid destination tests are in `AttachmentFlowTest`. Keep `AdditionalInputsSectionTest` and `FullTankBadgeTest` in the device regression run.

Run the Android build and host tests, then the device suites with an emulator or phone connected.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :shared:testAndroidHostTest
./gradlew :shared:connectedAndroidDeviceTest :app:connectedDebugAndroidTest
```

| Manual check | Steps | Expected result |
| --- | --- | --- |
| View without edits | Open a History entry with a receipt and gap. Tap fields, switches and gap details. Open a middle photo. Swipe left and right, pinch to zoom and pan. Double-tap to reset after pinching. Double-tap a detail to zoom to 2×, then double-tap again to fit and resume swiping. Repeat in Add and Edit. Check the counter and close the preview. | Saved values remain readable and unchanged. No keyboard, picker, Remove, payment or bottom actions appear. |
| Edit and discard | From View, edit an amount, mark a saved photo for removal and add a new one. Discard. Repeat with Back. | Original values and photos remain. No staged photo leaks into View. |
| Edit and update | Change a value and receipt. Swipe from a staged photo to a saved one and verify Remove targets the visible photo. Cancel the removal warning, then retry and confirm. | Cancellation leaves Edit open. Success returns to refreshed details. Back shows the correct list and paperclip. |
| Other entry points | Try direct Edit, Delete, a gap card and the Dashboard row and badge. | Each action opens only its intended destination, dialog or tooltip. |
| First fill recovery | On a fresh install add a vehicle. Enter the first fill and capture a receipt. Repeat with a prior unsaved photo, gallery and Edit. Exercise activity recreation while away. | Fields, calculator order and photos survive. Update or Save commits once. Verify on the OnePlus 12R. |
| Form regression | Try all three calculator input pairs, duplicate odometer, an inserted reading, gap changes and eligible/ineligible UPI. Expand Additional inputs with the keyboard open. | Existing calculations, warnings, blocking rules and payment visibility hold. Bottom actions remain reachable. |
| Layout and accessibility | Check narrow width, large text, dark theme, miles, both gallon units and a non-INR currency. Try TalkBack and rotate. | No clipped labels, overlapping errors or lost input. Focus follows reading order. On the reference phone at default size, collapsed actions fit with the keyboard closed. |

Record the tested build, devices, font scales, test results and any remaining issues in the implementation PR before sign-off.
