# ADR 001: Refuelling gap placement and persistence

- **Status:** Proposed for the initial implementation; owner review pending. Validate with migration and ordering tests before release.
- **Scope:** Android feature, persisted in the existing shared Room database. iOS parity and distribution remain deferred.

## Context

A gap is a break in known refuelling history, not a fuel purchase. It must remain identifiable when associated fuel rows are edited or deleted, and must never silently join intervals across missing data.

## Decisions

1. Persist a gap with a stable ID, vehicle ID, optional left and right fuel-entry anchor IDs, optional associated-entry ID, and optional date, odometer bounds, reason and notes.
2. Anchor IDs are soft references rather than fuel-entry foreign keys. Deleting a fuel entry therefore cannot cascade-delete its gap. Vehicle ownership is a real foreign key with cascade deletion.
3. A gap is processed immediately before its right anchor. A null left anchor means before the first event; a null right anchor means after the last. A gap with neither anchor is valid on an empty history. An associated gap must use its entry as the right anchor.
4. Fuel events are ordered by odometer then stable fuel-entry ID. Gaps remain at their selected boundary when a fuel row is inserted between their anchors, conservatively excluding the newly inserted event from a verified interval across that break.
5. Moving or deleting an anchor must not guess a replacement boundary. A mutation that makes placement ambiguous must require the caller to supply an explicit new placement before it commits. Keeping a gap during fuel deletion detaches the association while retaining the marker; removing it requires explicit user choice.
6. Optional date and odometer values describe the uncertain period only; they do not override the selected boundary. Validate finite, nonnegative odometer metadata and `start <= end`.
7. Combined fuel-entry and gap changes use one Room write transaction. Gap-only edits and removals also recalculate from the event history; no recovery counter or derived mileage is persisted.
8. Schema migration is non-destructive from database version 4 to 5. Existing users receive no inferred gaps. Backup payload versioning remains coordinated with the canonical backup workstream; do not export a gap-bearing payload until its compatibility contract is finalized.

## Consequences

- Multiple gaps can share a boundary and are processed deterministically by stable gap ID; overlapping descriptive odometer ranges do not create duplicate exclusions because calculations consume boundary events.
- Fuel deletion requires an explicit keep-gap / delete-gap / cancel decision in the UI. The repository must not silently choose for the user.
- A standalone gap cannot claim a precise place in an empty timeline beyond being its sole event; inserting the first fuel event later requires explicit placement if the intended ordering is unclear.
- This ADR defines storage and ordering behavior; it does not replace existing fuel chronology validation or `MileageCalculator`.

## Verification required

Add and run migration and ordering tests for database v4, edge anchors, insertion within a marked boundary, equal odometers, moved/deleted anchors, multiple same-boundary gaps, and explicit detachment. Record Android device and backup compatibility evidence before release.
