# Fuel Garage — Refuelling Gap Manual QA Checklist (Release Blocker)

**Status:** Open — execute on a physical Android device or emulator after all implementation phases are complete, before release approval.  
**Related:** [Refuelling Gap implementation plan](REFUELLING_GAP_IMPLEMENTATION_PLAN.md) (Section 9.6 & Section 9.9 Phase 6).

---

## Preconditions

1. Install the latest debug or release-candidate build on an Android device or emulator:
   ```bash
   ./gradlew :app:installDebug
   ```
2. Launch **Fuel Garage** and ensure you have at least one vehicle (e.g. **QA Car**) with no existing entries, or create a fresh vehicle for each test group.

---

## QA-1: `AdditionalInputsSection` Collapse, Draft Retention & Edit Auto-Expansion

**Goal:** Verify inline chevron expansion, populated indicator dot, draft state preservation, and Edit auto-expansion.

1. Open **QA Car** → tap **Add Fuel**.
   - **Expected:** `Additional inputs` row appears below **Full Tank** and above **Cancel / Save**, collapsed by default with a right chevron (`>`), and **no** populated indicator dot.
2. Tap **Additional inputs**.
   - **Expected:** Section expands inline with a smooth animation; chevron changes to down (`v`). **Refuelling Gap** switch is OFF.
3. Toggle **Refuelling Gap** ON.
   - **Expected:** Helper text *"Missing refuelling occurred before this entry."* is visible; **Reason (optional)** dropdown and **Notes (optional)** field appear.
4. Select **Reason** = `Servicing` and enter **Notes** = `60k service`.
5. Tap **Additional inputs** to collapse it.
   - **Expected:** Section collapses; chevron returns to right (`>`); a small colored populated indicator dot appears next to `Additional inputs`.
6. Tap **Additional inputs** to expand it again.
   - **Expected:** **Refuelling Gap** is still ON, **Reason** = `Servicing`, and **Notes** = `60k service`.
7. Rotate the device (or background and resume the app).
   - **Expected:** Entered values and the expanded state are preserved.
8. Fill in valid primary fields (e.g. Odometer `10000`, Amount `500`, Price `100`, **Full Tank** ON) and tap **Save**.
   - **Expected:** Navigates back; entry is saved.
9. Open **History** → tap `⋮` → **Edit** on the saved entry.
   - **Expected:** `Additional inputs` starts **expanded** automatically, with **Refuelling Gap** ON, **Reason** = `Servicing`, and **Notes** = `60k service`.
10. Toggle **Refuelling Gap** OFF and tap **Update**.
    - **Expected:** Navigates back; the attached gap is removed from **History** and Dashboard mileage recalculates.

---

## QA-2: Advisory Anomaly Review Flow

**Goal:** Verify the 5-record minimum, >40% deviation prompt, and **Mark refuelling gap** / **Continue anyway** / **Review entry** actions without duplicate saves.

1. On a vehicle, add **6 consecutive full-tank entries** at regular ~20 km/L intervals (e.g. `1000`, `1200`, `1400`, `1600`, `1800`, `2000` km, each `10 L` at `100/L`).
   - **Expected:** All 5 intervals save without any anomaly dialog.
2. Tap **Add Fuel**, enter Odometer `2500`, Amount `1000`, Price `100`, Quantity `10 L` (50 km/L, >40% above 20 km/L median), **Full Tank** ON, and tap **Save**.
   - **Expected:** **Unusual Mileage** dialog appears showing `50.0 km/L` vs typical `20.0 km/L`, with three actions: **Mark refuelling gap**, **Continue anyway**, and **Review entry**.
3. Tap **Review entry**.
   - **Expected:** Dialog closes; you remain on the Add Fuel form; nothing is saved yet.
4. Tap **Save** again, then tap **Mark refuelling gap**.
   - **Expected:** Dialog closes; `Additional inputs` expands automatically with **Refuelling Gap** toggled ON; the entry is **not** saved automatically.
5. Tap **Save** now to confirm.
   - **Expected:** Entry and attached gap save atomically as one record each (no duplicate entries in History).
6. *(Optional)* Repeat with a new anomalous entry and tap **Continue anyway**.
   - **Expected:** Entry saves once without a gap; no duplicate entry is created.

---

## QA-3: History Standalone & Retrospective Gap CRUD + Numbering

**Goal:** Verify adding/editing/moving/removing gaps in History without altering fuel-entry numbering.

1. On a vehicle with **no fuel entries**, open **History** → tap **Add Gap** in the top bar.
   - **Expected:** **Add Refuelling Gap** dialog opens with **Placement** = `Standalone (no fuel entries)`.
2. Leave date/odometers blank, optionally select a reason, and tap **Add Gap**.
   - **Expected:** A distinct **Refuelling Gap** card appears in History; the empty fuel-entry prompt remains intact.
3. Add 3 fuel entries (`1000 km`, `1200 km`, `1400 km`). Open **History**.
   - **Expected:** Fuel entries are numbered `#1` (`1000 km`), `#2` (`1200 km`), `#3` (`1400 km`) regardless of any gap markers.
4. Tap **Add Gap**, choose **Placement** = `1,000 km – 1,200 km`, enter Date `15-Jun-24`, Start Odometer `1050`, End Odometer `1150`, Reason `Forgot to record`, Notes `Highway stop`, and tap **Add Gap**.
   - **Expected:** **Refuelling Gap** card appears between `#2` (`1200 km`) and `#1` (`1000 km`) showing reason, date, odometer range, and notes. Fuel entry numbers remain `#1`, `#2`, `#3`.
5. Tap `⋮` on the gap card → **Edit / Move**, change Placement to `1,200 km – 1,400 km`, and tap **Save**.
   - **Expected:** Gap card moves between `#3` (`1400 km`) and `#2` (`1200 km`); Dashboard mileage updates reactively.
6. Tap `⋮` on the gap card → **Remove**.
   - **Expected:** **Remove Refuelling Gap?** confirmation dialog appears explaining that mileage will recalculate automatically.
7. Tap **Remove**.
   - **Expected:** Gap card disappears; Dashboard mileage recalculates.

---

## QA-4: Fuel Deletion with Attached/Anchored Gaps

**Goal:** Verify keep/delete/cancel choices and ambiguous placement prompt when deleting an anchor entry.

1. Create fuel entries `#1` (`1000 km`), `#2` (`1200 km`), `#3` (`1400 km`), and a gap between `1,200 km – 1,400 km`.
2. Delete `#2` (`1200 km`) from History.
   - **Expected:** Initial **Delete Fuel Entry?** confirmation appears, followed by **Refuelling gaps use this entry** with **Delete entry, keep gaps**, **Delete entry and gaps**, and **Cancel**.
3. Tap **Cancel**.
   - **Expected:** Both entry `#2` and the gap remain unchanged.
4. Delete `#2` again and tap **Delete entry, keep gaps**.
   - **Expected:** Entry `#2` is deleted and the gap is preserved between `1,000 km – 1,400 km`.

---

## QA-5: Accessibility, Font Scaling & Controlled Double-Tap Save

**Goal:** Verify screen-reader announcements, large text layout, and double-tap Save protection.

1. Enable **TalkBack** and set **Display / Font size** to **Largest** in Android Settings.
2. Open **Add Fuel** and navigate to `Additional inputs` with TalkBack.
   - **Expected:** TalkBack announces `"Additional inputs"`, `"Collapsed"` / `"Expanded"`, and `"Additional inputs, populated"` when collapsed with gap data; no text overlaps or clips on small screens.
3. Run the instrumentation test suite on an emulator/device to verify the controlled in-flight double-tap Save guard and Room regressions:
   ```bash
   ./gradlew :shared:connectedAndroidDeviceTest
   ```
   - **Expected:** All tests pass with 0 failures and 0 skips.
