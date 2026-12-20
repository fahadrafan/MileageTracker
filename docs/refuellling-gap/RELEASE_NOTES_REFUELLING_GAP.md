# Fuel Garage — Release Notes (Refuelling Gap)

## What's New

### Refuelling Gap Tracking
- **Mark missing refuelling history** directly inside **Add / Edit Fuel** under the new collapsible **Additional inputs** section (with optional reason and notes).
- **Add, edit, move, or remove standalone gaps** from **History** without affecting fuel-entry numbering or fabricating fuel purchases.
- **Safe deletion & edits:** Deleting an entry anchored by a refuelling gap lets you keep the gap, delete both, or cancel; ambiguous placements prompt for confirmation before saving.
- **Unusual mileage review:** When a newly completed interval differs by more than 40% from your typical verified mileage (with at least 5 prior verified records), Fuel Garage offers **Mark refuelling gap**, **Review entry**, or **Continue anyway**.

### Mileage Recovery & Excluded Intervals
- Intervals that cross a refuelling gap are **excluded** from verified mileage and average mileage so missing history does not skew your stats.
- Historical verified intervals before a gap remain preserved.
- After a gap, your **first full-tank** fill establishes a new baseline, and your **second full-tank** fill resumes verified mileage calculation.
- **Dashboard info tooltips:** Tap the `i` icon next to **Last Verified** or **Average Mileage** for contextual status details (gap recorded, baseline established, verified, or unavailable).

### Corrected Cost/km Calculation
- **Cost/km** is now calculated strictly from verified full-tank intervals (`sum of verified interval costs / sum of verified interval distances`), and displays `—` when no verified intervals exist.
- This ensures **Cost/km** accurately reflects measured fuel consumption (even when no gaps are recorded), while **Total Fuel** and **Total Spent** continue to include all recorded purchases and are labelled `Incomplete history` when gaps exist.

### Backup & Restore (v2)
- JSON backups now use **version 2** to preserve refuelling gaps, placements, reasons, and notes.
- Existing **version 1** backups continue to restore cleanly with empty gaps.
- Older app versions that only support version 1 will safely reject version 2 backups rather than silently stripping gap data.
