# Fuel Garage • Android attachment QA

Follow-up to TC01–TC16 · [Roadmap §6.7](../FUEL_GARAGE_2.0_ROADMAP.md#67-phone-qa-follow-ups)

**Run status** — The owner reported all 20 Android phone cases passed on 27 December 2026 and subsequently verified the TC35 dialog change. The owner also verified the TC37 first-fill camera fix and the TC38 auto-scroll adjustment.

| Build / commit | Phone / Android version | Tester / date | Theme / font size |
|---|---|---|---|
| Unspecified | Android phone | Owner · 27 December 2026 | Unspecified |

## Prepare the phone

1. Install a build containing the local attachment changes. With one test device connected, run `./gradlew :app:installDebug` from the project root. The earlier TC01–TC16 build predates these changes.
2. Use only disposable test vehicles **QA Car** and **QA Spare**. Use km, litres and INR. Leave QA Spare empty until TC35. If the phone contains real records, make a full backup with images first. Do not clear app storage.
3. Have five distinguishable test images in Gallery. Use **A** for a tall receipt with small text, **B** for a wide image and **C**, **D**, **E** for easily recognised pictures. Reuse A and B across entries to check that deleting one copy leaves the others intact.
4. Run the cases in order. For each fill, enter ₹1,000 and ₹100/L, check the calculated 10 L and leave Refuelling Gap off. Tap **Save**. Use the dates below relative to today. Select images under **Additional inputs → Gallery**. Wait for processing to finish.
5. Save the first three rows now. **Run TC17 while adding the fourth row**, then save it. Identify entries by odometer throughout the run because entry numbers change after deletion.

| QA Car | Date | Odometer | Full Tank | Saved images |
|---|---|---:|---|---|
| Oldest | 3 days ago | 1,000 km | Off | A, B |
| Second | 2 days ago | 1,150 km | Off | C |
| Third | Yesterday | 1,300 km | On | None |
| Latest | Today | 1,450 km | On | A, B, C |

**Starting totals after TC17** — QA Car has 4 entries and 6 images. Its three Recent Fills contain 4 images. QA Spare has 0 images. Note the Dashboard mileage and spend for comparison after image-only edits.

**Navigation** — Open **QA Car → Recent Fills → View All** for History. Use the fuel entry’s **⋮ → Edit** or **⋮ → Delete**. The thumbnail × and the full-screen **Remove** button both change the draft. **Cancel** in a warning returns to the draft. **Discard** on the edit screen abandons the entire draft.

## Preview and indicators

### TC17 · Zoom before saving

1. In **Add Fuel** for 1,450 km, attach A, B and C. Open A before saving.
2. Pinch outward around one line of text, drag to both ends of the receipt, then pinch inward. Try dragging at the smallest size.
3. Close A, open B, then close it and tap **Save**.

**Expected** — Small print enlarges smoothly. Zoom stops at an upper limit and never shrinks below fit. At fit the image recentres and stays still. Dragging cannot lose the image off-screen. Close and Remove stay accessible. B opens fitted. The saved entry has exactly three images. The designed range is 1×–5×. There is no numeric zoom readout, so verify the visible limits by gesture.

### TC18 · History paperclips

1. Open **View All** and compare all four entries with the setup table.
2. Check the entry number, Full Tank chip, date and menu on each card.

**Expected** — One paperclip each at 1,000, 1,150 and 1,450 km. None at 1,300 km. The 1,450 km card shows both the clip and Full Tank. Three images still produce only one clip. The clip is an indicator, with no separate tap action.

### TC19 · Recent Fills and small screens

1. Return to Dashboard and inspect all three rows. Increase Android font size by one or two steps and repeat in dark theme. Check History too. Restore your settings afterwards.
2. If using TalkBack, focus each paperclip in both lists.

**Expected** — Today shows F and a paperclip side by side, yesterday shows F alone and two days ago shows only a clip. Both F badges line up vertically, as do both paperclips. The row with both indicators stays the same height as the other rows at normal font size. The oldest entry is absent from Recent Fills. No overlap or clipped values. The F tooltip still opens. TalkBack announces “3 attached images” and “1 attached image” for the respective clips. Record TalkBack separately if skipped.

**Layout retest pending.** The original TC19 pass covered the stacked layout. Check the new alignment against the same three fills.

### TC20 · Zoom a saved image

1. Edit 1,450 km. Open B, zoom in and drag left and right.
2. Close it while zoomed. Reopen B, then open A. Exit with **Discard**.

**Expected** — Each preview starts fitted. The toolbar stays still during gestures. No image is removed or altered. Reopening the entry shows A, B and C.

## Update and removal

### TC21 · Remove only a newly added image

1. Edit 1,300 km. Attach D, then remove it with × before saving. Tap **Update**.
2. Reopen the entry and check both lists.

**Expected** — No image-removal warning. Zero attachments and no paperclip. QA Car still has 6 saved images.

### TC22 · Cancel versus Discard

1. Edit 1,150 km. Remove C with ×, switch Full Tank on and tap **Update**.
2. Read the warning. Tap **Cancel**. Tap **Update** again, dismiss the warning with Android Back, then tap **Discard** on the editor.
3. Reopen the entry.

**Expected** — No prompt at ×. Update shows **Remove attached image?** with red text mentioning **1 saved image** and buttons **Remove and Update** and **Cancel**. Cancel and Back keep the draft at 0/5 with Full Tank on. The next Update warns again. Discard restores C and the original Full Tank off state when reopened.

### TC23 · Confirm removal of the last image

1. Edit 1,150 km. Open C full-screen and tap **Remove**. Tap **Update → Remove and Update**.
2. Check History and Recent Fills. Reopen the entry.

**Expected** — The same singular warning appears only on Update. The entry remains at 1,150 km with 0 images. Its clip disappears from both lists without restarting. The 1,450 km copy of C still opens. QA Car now has **5 images**.

### TC24 · Add back an image

1. Edit 1,150 km, attach C again and tap **Update**.
2. Check both lists and reopen the entry.

**Expected** — No removal prompt. Both clips return immediately. Exactly one C is saved here. QA Car returns to **6 images**.

### TC25 · Replace images at the five-image limit

1. Edit 1,450 km. Add D and E to reach 5/5. Try to add a sixth image.
2. Remove saved A and B, then remove newly added E. Leave saved C and new D. Tap **Update**.
3. Tap **Cancel**. Check the draft, tap **Update** again and confirm **Remove and Update**. Reopen the entry.

**Expected** — At 5/5, Camera and Gallery are disabled. Both become available again after a removal. One **Remove attached images?** dialog reports **2 saved images**, even though three thumbnails were removed and the net count fell by one. Cancel retains C and D. Confirmation saves exactly C and D. QA Car now has **5 images**. Both A and B still open at 1,000 km.

### TC26 · Invalid entry must not delete an image

1. Edit 1,450 km. Remove D, clear the odometer and tap **Update**.
2. Check the validation message, then **Discard** and reopen.

**Expected** — The odometer error prevents saving. No removal is committed. Both C and D still open. There are still 5 images across QA Car.

### TC27 · Restart and check for unintended changes

1. Close Fuel Garage from Recents and reopen. Check History, Recent Fills and each attachment.
2. Compare the Dashboard figures to the starting values. Open the original source images in Gallery.

**Expected** — In ascending odometer order the counts are **2, 1, 0, 2**. The 1,450 km entry contains C and D. Clips match the counts. Mileage, spend, entry count and odometers are unchanged. Gallery originals remain intact.

## Deletion warnings and cancellation

**Do these checks before confirming any entry or vehicle deletion.** If earlier tests failed, restore the expected counts before continuing.

### TC28 · Entry with no images

1. Open **⋮ → Delete** on 1,300 km. Read the dialog and tap **Cancel**.

**Expected** — The regular date, odometer and irreversible-action warning appear. There is no red image warning after counts load. The entry remains.

### TC29 · Single and multiple image warnings

1. Open **Delete** on 1,150 km. Check the wording and cancel.
2. Repeat on 1,450 km. Dismiss with Android Back and reopen the images.

**Expected** — The first dialog shows **1 attached image** in red. The second reads “Deleting this entry will also permanently delete 2 attached images from Fuel Garage.” Neither cancellation removes an entry or image. If “Checking for attached images…” appears, Delete must be disabled until it finishes. Fast loading may skip this visible state.

### TC30 · Vehicle warning from both screens

1. On Home, open **QA Car → ⋮ → Delete** using the vehicle card menu. Read the count and cancel.
2. Open QA Car’s Dashboard and tap **Delete** in the top bar. Cancel again.
3. Switch to QA Spare and check the Delete dialog on both screens. Cancel both.

**Expected** — Both QA Car dialogs warn in red about **5 attached images**, including the 2 on the oldest entry outside Recent Fills. Neither shows just 3. QA Spare never inherits QA Car’s warning. Delete is disabled while counts load. Nothing is deleted.

## Gap interaction and final cleanup

### TC31 · Two warnings in one edit

1. Edit 1,450 km, turn **Refuelling Gap** on, choose **Servicing** and update. Reopen and verify the saved gap and C, D.
2. Turn the gap off and remove D. Tap **Update**. Accept **Remove refuelling gap?** with **Remove and Update**.
3. At the image warning, tap **Cancel**, then **Discard**. Reopen the entry.

**Expected** — The gap warning appears first, followed by a separate red warning for **1 saved image**. Accepting the first warning alone commits neither change. The saved gap and both images remain after Discard.

### TC32 · Cancel deletion after the gap prompt

1. Choose **Delete** on the 1,450 km fuel entry, not the gap card. Check the red count and tap **Delete**.
2. On **Refuelling gaps use this entry**, tap **Cancel**. Reopen the entry.

**Expected** — The first prompt warns about 2 images. The second offers **Delete entry, keep gaps**, **Delete entry and gaps** and **Cancel**. Cancelling keeps the fill, the Servicing gap, C and D. QA Car still has 5 images.

### TC33 · Confirm removal alongside a gap

1. Edit 1,450 km, turn the saved gap off, remove D and tap **Update**. This time accept both warnings. Reopen the entry and check History.

**Expected** — The gap disappears. C remains, D is gone and the paperclip remains. QA Car now has **4 images**. Mileage may recalculate because the gap changed.

### TC34 · Confirm entry deletion

1. Choose **Delete** on 1,450 km. Verify **1 attached image** and confirm.
2. Return to Dashboard. Reopen the other entries and inspect the QA Car vehicle deletion warning. Cancel that warning.

**Expected** — Only 1,450 km disappears. The oldest fill enters Recent Fills. The remaining counts are **2, 1, 0** and the vehicle warning reports **3 images**. The 1,150 km copy of C still opens.

### TC35 · Confirm vehicle deletion from Dashboard

1. On QA Spare, add a fill today at 500 km with ₹1,000 at ₹100/L and image E. Check that its vehicle warning reports 1 and cancel.
2. Return to **QA Car**. Verify the selected name and the red count of **3**. Confirm vehicle deletion from Dashboard.
3. Restart the app and open QA Spare.

**Expected** — QA Car and its entries are gone. QA Spare and its one image E remain available. The original Gallery files still open.

### TC36 · Confirm vehicle deletion from Home

1. From the **QA Spare** card menu on Home, tap **Delete**. Check for the singular red warning, then confirm.
2. Restart and check the vehicle list.

**Expected** — QA Spare disappears and neither QA vehicle returns. Unrelated vehicles remain untouched. This phone check verifies visible records. Physical file cleanup requires the automated storage tests.

## TC35 follow-up check

- [x] On the updated build, open **Delete** for the same test vehicle from Home and Dashboard. Tap **Cancel** each time. Compare the title, vehicle name, deletion summary, red image count and buttons. They should match. Repeat with a vehicle without attachments and verify that neither dialog shows the red warning.

## TC37 · First fill loses the draft on return from Camera

**Original first-fill scenario passed on OnePlus 12R (owner retest).** The additional restart scenarios below remain separate checks. Use a fresh test installation or an empty emulator. Do not clear real app data.

1. With no vehicles in the garage, create the first vehicle and open **Add Fuel**.
2. Enter 1,000 km, ₹1,000 and ₹100/L. Check that the calculated quantity is 10 L.
3. Open **Additional inputs → Camera**, take the first picture and accept it.
4. Check the form before saving. Save once and reopen the entry from History.

**Expected** — The draft retains all values and shows the captured photo exactly once. Saving creates one entry with one viewable image.

**Observed** — A brief “Checking data consistency...” screen appeared. Add Fuel reopened with empty fields and no photo.

**Repeat with Android process recreation** — Connect only a disposable test emulator. With Fuel Garage in the background and Camera or Gallery still open, run the following from a terminal.

```sh
adb shell pidof com.example.mileagetracker
adb shell am kill --user current com.example.mileagetracker
adb shell pidof com.example.mileagetracker
```

If the old process is still present, mark the forced restart check inconclusive. Otherwise accept the photo or selection through the picker. Check the process ID again after returning. A new process may briefly show the startup consistency check. The pass condition is that the draft survives and each accepted photo appears once. Avoid force-stop, clearing storage or swiping away the task, as those actions may discard saved state.

| Retest | Action while the draft is open | Expected result |
|---|---|---|
| First fill | Run TC37 with the restart above. | All fields and the camera photo return. Save once and verify one fill and one photo. |
| Second photo | Attach A, launch Camera, restart and accept B. | A and B open. Removing an unsaved photo still needs no warning. |
| Gallery | Stage A, restart while choosing B and C from Gallery. | A, B and C each appear once. |
| Cancellation | Change the amount, toggle Full Tank and fill gap notes. Restart during Camera or Gallery and cancel the picker. | Text, switches and existing photos remain. No new photo appears. The next picker launch works. |
| Edit | Remove a saved image, add an unsaved replacement and change the odometer. Restart in the picker, return and tap Update. | The pending removal warning counts only the saved image. Cancel and Discard leave the original record untouched. |
| Calculator | Enter price then quantity, restart in the picker and edit quantity again. | Amount recalculates using the original price. |

## TC38 · Reveal Additional inputs on expansion

**Passed on phone (owner retest).** Expanding Additional inputs now brings the action buttons into view without another swipe.

1. In **Add Fuel**, enter the odometer, amount and price. Leave the keyboard open and position the collapsed **Additional inputs** header near the bottom of the visible form.
2. Tap the header without swiping. The keyboard should close and the form should reveal the entire **Cancel / Save** row. With UPI enabled for an INR vehicle, verify that **Save**, **Save & UPI** and the separate **Cancel** button are all visible. The values entered above should remain unchanged.
3. Collapse and reopen the section with plenty of room below it. Check that the form stays still when everything fits.
4. In **Edit Fuel Entry**, open a fill with attachments, collapse the section and expand it again. Both **Discard** and **Update** should be fully visible. Return from Camera or Gallery with the section already open and check that the expansion scroll does not repeat.
5. With large text or a short landscape window, check that a section taller than the available space remains manually scrollable.

## Run record

| Case | Scenario | Pass / Fail / Blocked | Actual result or evidence |
|---|---|---|---|
| TC17 | Zoom before saving | Pass |  |
| TC18 | History paperclips | Pass |  |
| TC19 | Recent Fills and small screens | Pass |  |
| TC20 | Zoom a saved image | Pass |  |
| TC21 | Remove only a newly added image | Pass |  |
| TC22 | Cancel versus Discard | Pass |  |
| TC23 | Confirm removal of the last image | Pass |  |
| TC24 | Add back an image | Pass |  |
| TC25 | Replace images at the five-image limit | Pass |  |
| TC26 | Invalid entry must not delete an image | Pass |  |
| TC27 | Restart and check for unintended changes | Pass |  |
| TC28 | Entry with no images | Pass |  |
| TC29 | Single and multiple image warnings | Pass |  |
| TC30 | Vehicle warning from both screens | Pass |  |
| TC31 | Two warnings in one edit | Pass |  |
| TC32 | Cancel deletion after the gap prompt | Pass |  |
| TC33 | Confirm removal alongside a gap | Pass |  |
| TC34 | Confirm entry deletion | Pass |  |
| TC35 | Confirm vehicle deletion from Dashboard | Pass | Vehicle deletion from Home and Dashboard shows different warnings. Not a blocker for this but requires consistent messages |
| TC36 | Confirm vehicle deletion from Home | Pass |  |

Record any skipped accessibility or loading checks. Optional cropping belongs to a future release and is outside this run.
