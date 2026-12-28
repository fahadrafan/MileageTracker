# PR #34 Review Findings — Enhance Fuel Entry Screen

**Branch:** `fuel-entry-screen-enhancements`  
**Head reviewed:** `b5f05a7`  
**Destination:** `main`  
**Review date:** 28 December 2026  
**Reviewer:** OpenCode DeepSeek V4.1 Flash

This document records the review findings for PR #34 and the proposed fixes. Line references refer to the reviewed commit. Items marked **Owner decision** need confirmation before changing behaviour or design. Items marked **Fix** can be implemented directly.

## Summary

The mode split (`FuelEntryMode` and `FuelEntryLoadState`), View-mode write protection, read-only rendering, receipt paging/zoom, and Update → refreshed View flow are sound. The ViewModel boundary guards are comprehensive and well covered by the new tests.

The findings below are follow-up fixes and scope clarifications, not blockers for the core View/Edit architecture.

## Verification already run

These commands were run on the reviewed commit and passed:

```sh
./gradlew :shared:testAndroidHostTest --offline
./gradlew :app:assembleDebug :app:compileDebugAndroidTestKotlin --offline
./gradlew :shared:compileAndroidDeviceTest --offline
```

Still outstanding before merge or sign-off:

- Connected device tests and manual checks from `docs/FUEL_ENTRY_MODES_IMPLEMENTATION_PLAN.md`
- Device verification of the receipt double-tap/pager gesture combination
- Device verification that tapping the Dashboard Full Tank tooltip does not also open View
- Confirmation of the owner decisions below

---

## 1. View summary mixes locale-formatted currency with input-formatted numbers — Fix

**Priority:** Medium  
**File:** `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryScreen.kt:768-782`

### Problem

`SavedFuelSummary` formats amount and price using `formatCurrency` (device default locale), but odometer and fuel quantity reuse `state.odometer` and `state.fuelQuantity`. Those state values were generated with `formatDecimal(..., forInput = true)`, which forces `Locale.ROOT` so text fields always contain dot decimals.

In locales that use a comma decimal separator, the read-only View card can display mixed separators in the same card, for example:

- Amount Paid: `€500,00`
- Odometer: `1000.00 km`
- Fuel Quantity: `5.00 L`

This is display-only data rendered through input formatting.

### Proposed fix

Format View values from saved raw values using display formatters, or parse the displayed state values and format them with display formatting.

Preferred approach:

1. Keep raw saved values available for View rendering, or pass the saved entry display data through the state rather than parsing input strings.
2. Render:
   - Odometer with `formatDistance` / `formatDecimal(..., default locale)` using the `distanceUnit`
   - Fuel quantity with `formatFuel` / `formatDecimal(..., default locale)` using the `fuelUnit`
   - Amount and price with `formatCurrency` (already locale-aware)
3. Keep the existing input strings (`state.odometer`, etc.) untouched for Add/Edit fields.

If the intended display precision is two decimals for odometer and quantity, keep two decimals but use the default locale formatter. If matching History/Dashboard is desired, consider `formatWholeDistance` for odometer; confirm display precision in the same change as the formatting fix.

### Tests to update/add

- Update `FuelEntryUpiUiTest` expected strings if the displayed precision changes.
- Add a host test or formatter test that verifies View display values use the same decimal separator as `formatCurrency` under a comma-decimal locale (if test environment can set locale) or at minimum verifies View uses display formatting rather than input strings.

---

## 2. Dashboard Recent Fills clickable rows are too small — Fix

**Priority:** Medium  
**File:** `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/dashboard/DashboardScreen.kt:782-785`

### Problem

The Recent Fills row was previously static text. It now has `.clickable(...)` but no vertical padding or minimum height. Its rendered height is approximately one `bodyMedium` line (around 20–24 dp), and adjacent rows are separated by only a divider with 8 dp vertical padding. This is below the 48 dp Material 3 touch-target guidance and makes accidental taps likely.

### Proposed fix

Give the clickable row a minimum touch target and visible spacing, for example:

- Add `.heightIn(min = 48.dp)` and/or vertical padding to the clickable `Row`.
- Recheck divider spacing after the row height change so the Recent Fills list does not become excessively tall.
- Preserve the existing Full Tank badge and its tooltip tap area and the `View All` button behaviour.

### Tests to check

- Existing Full Tank tooltip and Dashboard layout tests.
- Manual check: tapping the badge toggles the tooltip without opening View; tapping elsewhere in the row opens View.

---

## 3. View does not show complete saved gap details — Owner decision

**Priority:** Medium  
**Files:**
- `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryScreen.kt:454-459`
- `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryViewModel.kt:595-596`
- `shared/src/commonMain/kotlin/com/example/mileagetracker/domain/model/RefuellingGap.kt:10-12`

### Problem

`RefuellingGap` already stores `dateMillis`, `startOdometerKm`, and `endOdometerKm`, in addition to `reason` and `notes`. Gaps created or edited from History can contain those values. View currently renders only reason and notes, so a History-created gap appears incomplete inside “Fuel Entry Details”.

The new follow-up document `docs/refuelling-gap/FUEL_ENTRY_GAP_DIALOG_PLAN.md` says View should eventually show only populated gap details. This PR does not show the existing date/range values yet.

### Proposed fix

Confirm with the owner whether this PR should:

- **Option A (recommended if View is intended to be the complete record):** In View, map and render populated gap fields read-only:
  - Date, when `gap.dateMillis != null`
  - Starting odometer, when `gap.startOdometerKm != null`
  - Ending odometer, when `gap.endOdometerKm != null`
  - Reason and notes as today, omitting empty fields
  - Use the same unit conversion and display formatting as History
- **Option B:** Keep current scope and record explicitly that View gap details are completed by the follow-up gap-dialog work.

Do not add editable gap controls in View. Do not change save or gap mutation rules.

### If Option A is chosen

- Extend `FuelEntryUiState` or the saved mapping used by View with the additional gap values, keeping Edit untouched.
- Update `FuelEntryScreen` View rendering.
- Extend `AttachmentFlowTest` or navigation coverage with a gap containing date and odometer bounds.
- Ensure refresh-after-Update reloads the extra gap fields.

---

## 4. Cancel styling is app-wide, inconsistent, and reverses destructive emphasis — Owner decision

**Priority:** Low, design/scope  
**Files:**
- `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/components/buttons/FGCancelButton.kt:14-23`
- `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/vehicle/VehicleDeletionDialog.kt:38-47`
- `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/history/HistoryScreen.kt:128-143`

### Problem

The PR introduces `FGCancelButton`, which colors every `Cancel` button with `MaterialTheme.colorScheme.error`. It then applies this across settings, restore/export, vehicle, gap, date-picker, and fuel dialogs.

Issues:

1. **Design semantics:** Material 3 typically keeps dismiss actions neutral while destructive confirmation uses error color. In `VehicleDeletionDialog`, both `Delete` and `Cancel` are now red, reducing the visual difference between destructive and safe actions.
2. **Partial migration:** Some dialogs still use plain `TextButton` for Cancel:
   - `VehicleDeletionDialog.kt:47`
   - `HistoryScreen.kt:142`
   Some destructive actions are also not error-colored, such as the History gap `Remove` action (`HistoryScreen.kt:234` area). The app is therefore inconsistent even within the new convention.
3. **Scope:** This is an app-wide visual change across unrelated screens, not described in the PR title/description or the fuel entry plan. It makes the fuel-entry change harder to review and revert.

### Proposed fix

Confirm intended design first.

- **If Cancel should stay neutral (recommended for Material 3):**
  - Delete or neutralize `FGCancelButton`'s error `contentColor` (use neutral/text button colors).
  - Use `FGCancelButton` consistently only as a shared neutral dismiss button, migrating remaining plain Cancel buttons to it.
  - Keep error color on destructive confirm actions (`Delete`, `Remove and Update`, etc.), including the History delete and gap remove confirms.

- **If red Cancel is intentional:**
  - Migrate the remaining Cancel buttons listed above to `FGCancelButton`.
  - Apply error color consistently to destructive confirms.
  - Consider moving the global dialog styling change to a separate commit/PR or clearly listing it in the PR description.

Do not introduce a custom design language or gradients. Keep Material 3 typography, spacing, and dynamic theme colors.

---

## 5. Loading and unavailable states bypass Scaffold and insets — Fix

**Priority:** Low  
**File:** `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryScreen.kt:95-107`

### Problem

The new `LOADING` and `UNAVAILABLE` early returns render full-screen `Box` content before the `Scaffold`. With edge-to-edge enabled, those states do not get the app's top bar or safe-area handling. The unavailable screen is only centred text plus a plain Back button, which differs from the rest of the app.

### Proposed fix

Wrap the loading and unavailable states in a minimal `Scaffold` with `FGTopBar` or apply safe-drawing padding and include a consistent Back action. For example, reuse the screen's `leaveEntry` navigation guard. Keep loading content minimal so it does not flash controls.

### Tests to check

- Existing `AttachmentFlowTest` UNAVAILABLE assertions remain unchanged at ViewModel level.
- Add or extend Compose coverage for the unavailable screen showing Back and returning through `onBack` if practical.

---

## 6. Preview dialog assumes a non-empty, in-bounds image list — Fix

**Priority:** Low  
**File:** `shared/src/androidMain/kotlin/com/example/mileagetracker/ui/fuel/AttachmentPicker.android.kt:296-298`

### Problem

`AttachmentPreviewDialog` reads `images[current].subtitle`. If the list is empty, or if the attachment list changes while the dialog is open and `current` falls out of bounds, this throws. The fuel screen normally guards the initial open, but the composable is public and data can change asynchronously.

### Proposed fix

- Guard empty images before reading `images[current]`, e.g. return early or call `onDismiss` if the list is empty.
- Use `images.getOrNull(current)` for title/subtitle/remove safety.
- Keep pager page count and initial page clamped to the current list size.
- Do not change removal semantics: Remove still targets the visible page only, and remains disabled while the pager is scrolling.

### Tests to check

- Existing `AttachmentPreviewTest`.
- Optional unit/Compose test for a one-image list and removal still targeting the visible item.

---

## 7. Redundant `isEditMode` argument in UPI eligibility checks — Fix (cleanup)

**Priority:** Minor  
**Files:**
- `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryViewModel.kt:231,247,298`
- `shared/src/commonMain/kotlin/com/example/mileagetracker/ui/fuel/FuelEntryScreen.kt:87-92`

### Problem

After `if (mode != FuelEntryMode.ADD) return`, calls like:

```kotlin
UpiPaymentEligibility.isEligible(state.currency, mode != FuelEntryMode.ADD, ...)
```

always pass `false` for `isEditMode`. It works today, but it is misleading and could hide a mode bug if the surrounding guard changes later. The screen also combines `mode == ADD` with a separate `isEditMode` value that is guaranteed false in that branch.

### Proposed fix

Either:

- Pass `isEditMode = false` explicitly in the ADD-only ViewModel paths, or
- Refactor eligibility to accept `FuelEntryMode` / `allowUpi` so Add/Edit/View policy is expressed once.

Keep existing eligibility rules unchanged: UPI remains Add-only for INR with launcher and feature enabled, hidden in Edit and View.

### Tests to check

- Existing `UpiPaymentTest`, `FuelEntryUpiFlowTest`, and `FuelEntryUpiUiTest`.

---

## Suggested implementation order

1. Owner decisions on items 3 and 4.
2. Fix 1 (View formatting) and 2 (Dashboard touch target).
3. Fix 5, 6, 7 cleanup.
4. Run host tests, debug APK build, Compose/instrumentation test compilation, then connected device suites and the manual checklist in `docs/FUEL_ENTRY_MODES_IMPLEMENTATION_PLAN.md`.
5. Update the implementation plan checklist with verification evidence after device sign-off.
