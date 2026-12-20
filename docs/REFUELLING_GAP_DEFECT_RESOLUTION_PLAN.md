# Fuel Garage defect resolution

The owner approved the revised plan on 19 December 2026. Work starts from
`47242f8` on `refuelling-gap`. The [original sign-off](REFUELLING_GAP_IMPLEMENTATION_PLAN.md)
remains intact. Checked implementation items indicate code changes. Verification
and owner sign-off are tracked separately.

## Phase 1 — History, dialogs and vehicle menu

- [x] DEF-01 Show “No fuel entries yet” before all standalone gaps. Preserve the populated timeline and onboarding button.
- [x] DEF-02 Use “Refuelling Gap Recorded” on History cards only.
- [x] DEF-03 Ask “When did you miss a refuel?” for one standalone gap and the first new fuel entry. Require an explicit Before or After choice. Keep detailed review for multiple gaps and existing entries.
- [x] DEF-07 Shorten the removal prompt while explaining when to remove a gap and that mileage will update.
- [x] DEF-10 Start newly selected reasons and placements at the first character. Retain single-line scrolling, the full value and existing dialog size. Limit the change to gap dropdowns.
- [x] DEF-12 Match the Fuel History pencil and bin icons in My Vehicles. Preserve the existing edit and delete actions.

The first-entry dialog uses the same [placement contract](adr/ADR-001-refuelling-gap-placement.md)
and existing persistence path. Only a pending first entry has a single proposed
row with ID zero. A deletion leaving one saved entry still uses the detailed dialog.

### Verification on 19 December 2026

- [x] Compiled the shared common and Android sources with the local Kotlin 2.2.10 compiler, Compose and serialization plugins, cached dependencies and existing generated Room and resource files.
- [x] Ran the host suite directly with JUnit 4.13.2. All 43 shared tests and 1 app unit test passed.
- [x] Compiled five Android tests in `GapPlacementDialogTest.kt` and one in `HistoryGapDialogTest.kt`. These cover placement choices, cancellation, detailed reviews and the long reason selection.
- [x] Run the Gradle build and device tests.

```sh
./gradlew :shared:testAndroidHostTest :app:testDebugUnitTest :app:assembleDebug
./gradlew :shared:connectedAndroidDeviceTest :app:connectedDebugAndroidTest
```

### Phase 1 device QA

Use disposable test vehicles. Repeat the narrow-screen checks with increased font size and dark theme.

- [x] With no fills, add one gap and then a second. The empty state stays first, all cards are reachable, and each card has working edit and remove actions. Check the onboarding button.
- [x] With one gap, start the first fill. Confirm is disabled until selection. Cancel preserves the draft and does not save. Check Before and After on separate vehicles and verify the resulting History positions.
- [x] With multiple gaps, verify each requires placement. Check populated history ordering, month headings, entry numbers and the unchanged Add Fuel switch label.
- [x] Cancel gap removal and verify the marker remains. Confirm removal and verify only the chosen gap disappears and mileage updates.
- [x] In Add/Edit Gap and Add/Edit Fuel, select “Vehicle used by someone else”. Check that the beginning is visible, swipe to the end without opening the menu, then save and reopen. Check long placement labels too.
- [x] Compare My Vehicles and Fuel History menus. Verify pencil and bin alignment, edit navigation and delete cancellation.

## Phase 2 — Dates and odometer boundaries

- [x] DEF-04 Share date parsing, formatting, validation and calendar behaviour across fuel and gap forms. Keep gap dates optional. Reject invalid and future dates.
- [x] DEF-05 Bound supplied gap dates by the adjacent fuel dates, inclusive, without an arbitrary minimum year.
- [x] DEF-06 Preselect the valid local calendar date and month when opening the picker. Preserve drafts on cancel.
- [x] DEF-11 Check supplied gap odometers against adjacent readings, inclusive. Retain finite, nonnegative, start ≤ end validation.

Apply bounds on creation and relevant edits, using only available neighbours.
Preserve existing inconsistent records, unrelated edits, restore compatibility
and the selected placement. Add boundary and time zone tests.

### Implementation notes

- Fuel and gap forms share the date field and parser. They accept six- and eight-digit dates, reject invalid or future dates on blur and save, and preserve the year when a two-digit display would change the century.
- The picker converts local dates to UTC calendar days and back. Gap bounds apply to calendar days and include both endpoints. Existing timestamps and fractional gap readings survive unrelated edits.
- History validates the selected placement before saving. The Room mutation service checks the current entries again in the transaction. Explicit placement reviews also check the selected bounds. Editing a fuel entry preserves its attached gap's date and odometers.
- The original [placement decision](adr/ADR-001-refuelling-gap-placement.md) still governs ordering. The approved extension checks optional details against the chosen placement. It never infers placement from a date or reading. Backup import and the database schema are unchanged.

### Verification on 19 December 2026

- [x] Direct Kotlin 2.2.10 compilation of shared common and Android code using the local Compose and serialization plugins and existing Room and resource outputs.
- [x] All 54 host tests passed separately in Asia/Kolkata, America/Los_Angeles, Pacific/Kiritimati and UTC. Ten new tests cover the reported 1998 and 5,046 km examples, inclusive bounds, invalid input, edit compatibility, historical years and calendar conversion.
- [x] Compiled the shared Android device and persistence tests and both gap UI test classes. Added two Room tests and three Compose tests in this phase.
- [x] Checked the working diff for whitespace errors.
- [x] Run the Gradle and device commands listed in Phase 1. 

### Phase 2 device QA

- [x] Create entries at 2,718 km on 19-Oct-2026 and 2,772 km on 30-Oct-2026. Choose the gap between them. Enter 12061998 and 5046. Both fields should show errors and the draft should stay open. Test each boundary, both values blank and only one reading supplied.
- [x] Check before-first, after-last and standalone gaps. Accept a genuine 1998 date without a conflicting lower bound. Reject tomorrow, invalid dates, negative readings and reversed ranges.
- [x] Open Edit Fuel and Edit Gap on past dates. Verify the selected day and month, change the selection, cancel and reopen. Check direct save of six- and eight-digit dates. Clearing a gap date is allowed. Clearing a fuel date is blocked.
- [x] Edit only the notes on an old inconsistent gap. Verify date, fractional odometers and placement are retained. Change the placement and verify conflicting details must be corrected or cleared.
- [x] Add the first fill after a standalone gap with a known reading. Verify conflicting placements cannot be confirmed. Confirm a valid placement and check History.

## Phase 3 — Dashboard

- [x] DEF-08 Keep the F badge unchanged. Show “Full Tank fill” using the existing green speech bubble with pointer, shared dismissal behaviour and only one open tooltip.

### Implementation and verification on 19 December 2026

- The existing F badge anchors a compact green “Full Tank fill” bubble. Its accessible label includes the refuel date. Partial fills retain the empty badge slot.
- Full-tank rows and both mileage cards share one active tooltip. Each full-tank row uses its entry ID. A dismissed row cannot close a different row's bubble. Reopening restarts the shared ten-second timeout, which accessibility settings can extend.
- [x] Compared badge text, typography, colours, shape, border and padding against the original source. Confirmed the full-tank visibility condition remains in place.
- [x] Direct Kotlin 2.2.10 compilation of shared common and Android code passed with cached dependencies and generated Room and resource files.
- [x] All 57 host tests passed in each of Asia/Kolkata, America/Los_Angeles, Pacific/Kiritimati and UTC. Three new tests check the green title-only content, switching between rows and mileage cards, and closing and reopening a badge.
- [x] Compiled the shared device and persistence suite and the three defect-related Compose test classes, including two new interaction tests in `FullTankBadgeTest.kt`.
- [x] Run the Gradle build and Android device tests from Phase 1. 

### Phase 3 device QA

- [x] Check two full fills and one partial fill in Recent Fills. Only the full fills should show the original F badge. Tap each F and verify the green bubble points at that row without moving the layout.
- [x] Switch between the F badges, Last Verified and Average Mileage. Verify only one bubble is visible. Tap the same badge, the bubble itself and outside it to dismiss.
- [x] Verify the default ten-second timeout and restart on reopening. Switch vehicles, background the app and navigate away. Verify the previous bubble stays closed.
- [x] Check the pointer, screen edges, large text, light and dark themes, and screen reader labels.

## Owner review and History chip follow-up — 19 December 2026

- [x] The owner confirmed the eleven implemented fixes from Phases 1–3. DEF-09 remains deferred.
- [x] Updated the Fuel History FULL TANK chip to use the green tooltip's background, border and accent colours. The original 28 dp height, padding, shape, typography and non-interactive behaviour remain unchanged. The Dashboard F badge is unchanged.
- [x] Direct Kotlin compilation passed. All 57 host tests passed in each of the four time zones. Calculated label contrast is 4.90:1 in light mode and 6.32:1 in dark mode.
- [x] Visually check the new chip in light and dark themes on Android.

## Phase 4 — Regression and sign-off

- [x] Run host, Android device and backup regression tests and build the debug APK.
- [x] Complete small-screen, larger-text and dark-theme QA. Verify chronology, mileage recovery and manual backup round trips.
- [x] Record results and obtain owner sign-off.

## Deferred

- [ ] DEF-09 Leave Android backup, restore and transfer settings unchanged pending the owner's decision.
