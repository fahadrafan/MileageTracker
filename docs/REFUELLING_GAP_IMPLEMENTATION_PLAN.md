# Fuel Garage — Refuelling Gap implementation plan

**Status:** Requirements agreed; implementation blocked pending iOS migration sign-off.
**Platforms:** Android and iOS together, shared Kotlin and Compose Multiplatform.
**Related:** [2.0 roadmap](FUEL_GARAGE_2.0_ROADMAP.md), [iOS migration](IOS_MIGRATION_PLAN.md), [backup and restore](backup-restore.md).

## 1. Purpose and scope

Allow users to declare missing or uncertain refuelling history without fabricating purchases or invalidating unaffected mileage. Typical cases include forgotten entries, lending a vehicle and servicing. Preserve offline-first operation, existing records, normal entry workflow and shared business rules. No lending/pause mode, estimated missing purchases, coverage percentage (anywhere in UI), maintenance alerts or automatic mechanical diagnosis.

This is a documentation-only plan. Do not begin production code, schema changes or feature implementation branches before Gate 0 in the roadmap is signed off. Link implementation issues/PRs to the existing gate tracking issue (create it if absent); record Android/iOS build, physical-device CRUD, migration and backup evidence. Phase 7 completion was reported by the owner, not independently certified. Rebase the implementation plan against the accepted post-migration baseline and coordinate schema/backup ownership with Workstreams 1, 3 and 5; do not reorder the existing workstreams without approval.

## 2. Current baseline and impact

On iOS-Migration, shared/src/commonMain/kotlin/com/example/mileagetracker/utils/MileageCalculator.kt sorts fuel entries by odometer, accumulates partial refills between full tanks, and returns verified records. Its average is arithmetic; empty results currently use zero. Statistics currently divide all recorded spending by observed distance. BackupData.kt serializes vehicles, fuel entries and settings without gaps. Extend these shared contracts rather than create a second calculator. Audit every caller of verified/estimated mileage, statistics, history, vehicle cards and charts; ensure both fuel and gap changes trigger reactive recomputation. Existing Android-only paths in the roadmap are historical baseline references, not implementation targets.

## 3. User flows

- Add/edit fuel: optional Refuelling Gap control inside Additional inputs, off by default for new entries. Explain that missing refuelling occurred BEFORE this entry. A full tank saved with a gap is the new baseline. Save fuel and gap atomically; editing must not duplicate markers.
- History: Add Refuelling Gap action, independent of fuel purchase. Select vehicle and placement between existing entries, or after latest/before first entry where applicable. Exact date and start/end odometer optional; no fake fuel entry, zero purchase or invented date. Display distinct markers in chronological history without changing fuel-entry numbering. Allow edit, move and remove.
- Optional predefined reasons: forgot to record, vehicle used by someone else, servicing, other; optional notes. No reason required. Approximate missed fuel must not enter verified calculations or recorded purchase totals.
- Multiple gaps remain distinct; overlapping excluded intervals count only once.
- Remove gap: confirm that missing data has been recovered or marker was erroneous; explain that mileage may change. Recalculate automatically. No requirement to add a missing entry if marker itself was erroneous.
- Delete associated fuel entry: explicitly offer Delete entry, keep gap / Delete entry and gap / Cancel. Warn that removing the gap may include incomplete intervals. Preserve by default; if placement cannot be preserved unambiguously, require placement clarification before commit. If several markers are affected, identify them and explicitly confirm scope. Vehicle deletion follows existing confirmation and cascades its gaps.
- Retrospective edits, deletion and restore recompute from history, never from a stored recovery counter. Do not silently clear markers when fuel is added.

### Additional inputs — shared expandable section

Preserve the current primary fuel inputs, their order and existing save workflow. Below the current inputs (including Full tank) and above the save actions, show a full-width tappable row labelled **Additional inputs** with a right chevron when collapsed and a down chevron when expanded. Expand inline with a smooth layout animation; do not navigate to a separate screen or open a modal. Keep the existing visual style on both platforms.

- New Add Fuel form starts collapsed; optional fields remain off/empty by default. Edit Fuel starts expanded when existing optional data is present, otherwise collapsed. After initialisation respect the user's manual expansion choice.
- Place Refuelling Gap inside this section; reveal its optional reason and notes only when selected. Future receipt attachments (up to five under the roadmap) and other approved optional inputs reuse the same section. Do not introduce receipt controls before their workstream is implemented.
- Receipt OCR belongs within receipt attachment controls; odometer OCR remains beside the primary odometer field; UPI remains in the save action area. Existing primary inputs remain visible.
- Collapsing changes presentation only: preserve values, attachments, pending edits and validation state; never clear or save merely because the section toggles. A subtle populated indicator on the collapsed row signals optional data (including existing attachments or an active gap); no indicator for empty/default values.
- Validate optional data even when collapsed. If save fails due to an optional field, expand the section, show the existing validation message and focus/scroll to the relevant control. A Mark refuelling gap action from anomaly review expands the section and reveals the relevant controls for explicit confirmation.
- Use one reusable shared Compose Multiplatform component (proposed name `AdditionalInputsSection`), with form state owned by the existing screen/ViewModel rather than the expandable content. Support accessible expanded/collapsed semantics, full-row touch target, keyboard/screen-reader navigation, dark theme, font scaling and reduced motion. Preserve draft state across normal screen recreation in accordance with the existing form lifecycle.

## 4. Proposed shared data model and ordering contract

Separate RefuellingGap domain/entity with stable ID, vehicle FK, optional associated fuel entry ID, placement boundary, optional date, optional start/end odometer, nullable reason code and notes. Add DAO/repository and transactional service for combined fuel/gap mutations. Vehicle deletion cascades; fuel-entry deletion must not cascade gaps implicitly. Persist placement independently of optional descriptive metadata.

Proposed engineering default: represent a gap as a break between ordered fuel events, with stable left/right anchors (nullable at timeline edges), and explicit before-entry semantics for an associated entry. Preserve an independent placement when detaching an association. Validate same-vehicle references, finite nonnegative odometers, chronological bounds, start <= end, and stable deterministic ordering. Use existing chronology validation and define a tie-break for equal odometers/dates (stable IDs after chronological keys); never let an equal-odometer ambiguity create a verified interval. For insertions into a marked boundary, retain conservative exclusion until the user clarifies placement or removes the marker. For moved/deleted anchors, preserve the break or require explicit re-placement; never silently bridge missing history. Optional date/odometer metadata cannot override the selected boundary. A standalone gap before any fuel or after the latest fuel must be representable. Define and test these rules before freezing the schema; exact column names and schema version depend on the post-iOS baseline.

Use a non-destructive Room migration with exported schemas and migration fixtures from all supported released versions. Existing records migrate unchanged with no declared gaps. No destructive fallback. Gap notes remain local and part of user-controlled backups.

## 5. Calculation contract

Use a single ordered event stream per vehicle. On gap event discard pending baseline and accumulated partial fuel; preserve completed valid intervals. First subsequent full tank establishes baseline, second completes a verified interval if no intervening gap. Partial refills between these two are included. Another gap resets recovery. A gap attached to a full tank is processed immediately before that full tank. Retrospective gaps invalidate every intersecting full-to-full interval; later unaffected intervals remain valid. No need for new fills if historical recovery is already complete.

For each valid interval:
- distance = end odometer - start odometer;
- litres = sum of purchases after start through end inclusive;
- cost = sum of amounts paid over the same purchases;
- mileage = distance / litres.
Require finite positive distance and litres and valid purchase inputs. Exclude invalid intervals rather than emitting zero-valued verified records. Include stable start/end IDs and end date in results. Do not bridge gaps in charts or estimated-mileage helpers.

Average = arithmetic mean of valid interval mileage values, unchanged in weighting. Last verified = latest valid interval, with its end date; retain during recovery. Missing last/average is unavailable (display em dash, not 0). Cost/km for ALL vehicles = sum of valid interval costs / sum of valid interval distances, not mean of ratios; unavailable if denominator absent. This intentionally changes existing dashboard cost/km values, even without gaps; document in release notes. Starting baseline purchase is excluded from interval cost but included in recorded spending. Total recorded expenses and purchased litres include all known purchases, even in excluded intervals; label incomplete history when declared gaps exist, and do not describe purchased litres as measured consumption. Total distance remains observed odometer span including unrecorded usage; proposed default retain existing fuel-entry min/max semantics and treat optional gap odometers as descriptive until an explicit product decision changes the distance contract. No tracking coverage metric exposed.

Example (price 100 per litre): full at 10000, full at 10250 with 5 L, gap, partial at 10400, full at 10600 (baseline), partial at 10700 with 2 L, full at 10900 with 4 L. Valid intervals: 250/5 = 50 and 300/6 = 50 km/L; average 50; verified cost/km = 1100/550 = 2; observed distance 900; excluded interval 10250–10600. Baseline and excluded purchases still count in recorded expenses.

## 6. Suspicious mileage suggestion

On add/edit preview of a newly completed valid interval, compare candidate against median of at least five other valid historical intervals for that vehicle, strictly preceding the candidate (exclude candidate and gap-affected/invalid intervals). Trigger when absolute relative deviation exceeds 40%, not at equality. Use unrounded canonical units, median > 0. For retrospective edits that affect several intervals, proposed default show one consolidated suggestion for affected candidates, with placement review; never repeatedly warn on dashboard load or restore. Options: Review entry, Mark refuelling gap, Continue anyway. Mark gap requires explicit placement confirmation and saves atomically with the entry; no automatic invalidation. Continue saves valid data unchanged. Existing chronology errors remain blocking independently. No maintenance advice, diagnosis or efficiency-drop alert. Test 5-record minimum, even/odd median, exact boundary, both directions, edits and duplicate taps.

## 7. Dashboard and tooltip specification

Replace proposed recovery banner with always-visible contextual circled i icons next to Last Verified Mileage and Average Mileage. No permanent recovery banner or coverage percentage. Last verified date remains visible; historical values do not change merely because recovery starts.

| Last Verified Mileage state | Icon | Title | Message |
|---|---|---|---|
| Gap, awaiting baseline | Amber | Gap recorded | Some refuelling information is missing. Fill your tank completely to establish a new mileage baseline. |
| First full tank after gap | Blue | First full tank | A new mileage baseline has been established. Your verified mileage will update after your next full-tank refill. |
| Valid latest mileage, no active recovery | Green | Verified mileage | This is your verified mileage, calculated between two full-tank refuelling entries. |
| No valid mileage and no active recovery | Grey | Mileage not yet available | Record two full-tank refuelling entries to calculate your first verified mileage. |

Amber/blue take precedence even when no prior verified value exists; show em dash in that case. Derive state from latest break and subsequent valid history. If a purported second full tank cannot produce a valid interval, do not falsely report recovery. Green after recovery does not mean missing history is restored.

| Average Mileage state | Icon | Title | Message |
|---|---|---|---|
| At least one valid interval | Green | Average mileage | This is the average of all your verified mileage records for this vehicle. |
| No valid intervals | Grey | Average mileage not yet available | Your average mileage will appear once your first verified mileage interval is completed. |

Append “Intervals affected by refuelling gaps are excluded.” to the green average message when declared gaps exist. Average never uses amber or blue, even during active recovery. No valid records means grey and em dash.

Visual reference from owner: compact rounded speech bubble with small triangular pointer anchored directly to the tapped i, preferably above it, floating over dashboard without dimming or layout shift. Subtle matching border/tint, adaptive position below if needed, clamp to safe screen edges, fade in/out. Proposed reusable shared component FGInfoTooltip; theme tokens rather than hardcoded colors. Single tap opens, tap again/outside dismisses, opening other tooltip closes previous. Default auto-dismiss 10 seconds; reopen restarts timer; accessibility settings may extend timeout. Dismiss on navigation, vehicle switch or state change; cancel old timers. No auto-open on dashboard load. Accessible label includes metric and state, adequate touch target, screen reader announcement, readable contrast, font scaling, reduced-motion support. Test actual Android and iOS popup placement, safe areas, rotation and dark mode; conceptual design is not a tested native implementation.

## 8. Backup, restore and compatibility

Extend shared BackupData and mappers with gap records and versioned placement references. Select next unused payload version after Gate 0 and coordinate with ZIP workstream; do not invent a competing format. Older supported backups restore with empty gaps, preserving all original data. New backups round-trip gaps, associations, optional fields and reasons across platforms. Validate versions before mutation; reject duplicate IDs, dangling/cross-vehicle references, invalid boundaries and malformed numbers. Preserve ID mapping on restore. Restore gaps and fuel/vehicle rows in the same database transaction, with existing settings/files rollback protocol where applicable. Snapshot consistent data during export. New payload must be rejected safely by old apps, not silently stripped; verify against actual released binaries. If old versions accept unknown payload versions, block incompatible export/release until a safe compatibility strategy is approved; cannot retroactively fix installed binaries. Test legacy JSON and any supported ZIP format, corrupt/unsupported data, rollback, and process death. No legacy lossy export in scope.

## 9. Delivery phases (post-gate)

| Phase | Work | Estimate |
|---|---|---:|
| 0 | Revalidate baseline, gate evidence, ADR for placement/versioning and test fixtures | 2–4 h |
| 1 | Shared model, Room migration, repository and atomic CRUD | 4–7 h |
| 2 | Gap-aware calculator, statistics, reactive callers and anomaly detection | 5–8 h |
| 3 | Add/edit/history workflows, shared Additional inputs section, deletion and correction | 5–8 h |
| 4 | Shared dashboard tooltips and accessibility | 3–5 h |
| 5 | Backup compatibility and rollback integration | 3–6 h |
| 6 | Regression, device validation and release notes | 5–8 h |

Planning estimate 27–46 engineering hours, not a commitment; excludes unfinished migration, other roadmap workstreams and unexpected compatibility fixes. Each phase requires review and passing tests before dependent work. Release Android/iOS together only after both pass; no partial platform rollout without approval.

### 9.1 Mandatory instructions for implementation agents

These instructions apply to every human or coding agent implementing this plan, including resumed sessions.

- Read the entire plan, linked roadmap, migration gate evidence and applicable repository instructions before changing code. Do not treat merging this documentation PR as authorisation to implement.
- At session start, inspect the current branch, checklist, prior commits/PRs and recorded evidence. Reconcile discrepancies; do not assume a checked task remains valid after subsequent changes.
- Follow the approved phase sequence and dependencies. Do not start dependent implementation until the preceding phase exit checklist is complete and reviewed. Stop at the post-iOS gate until sign-off is recorded.
- Tick a task by changing `- [ ]` to `- [x]` only when its implementation and applicable verification are complete. Update this document in the same commit or PR as the work; never mark a task complete merely because code was written, a test was planned, or a PR was opened.
- Leave blocked, skipped, partially implemented or unverified tasks unchecked. Record the reason, remaining work and required evidence. If verification later fails, reopen the checkbox and update the phase status.
- Record test commands, results, relevant commit/PR links and device evidence in the phase evidence log below. Distinguish automated tests from manual checks; never claim a test ran when it did not. Do not put private user data in evidence.
- Keep the phase tracker and Section 10 acceptance checklist consistent with the phase tasks. Mark a phase Complete only after all applicable tasks and its exit review pass. Any scope exception requires explicit owner approval recorded in the log; do not silently waive a requirement.
- At handoff or session end, commit the accurate checklist state, summarize blockers and deviations, and identify the next unchecked task. Do not merge or release without the repository's required review and release approvals.

### 9.2 Implementation progress tracker

Allowed status values: Not started, In progress, Blocked, Complete. The gate blocks implementation until approved; initial statuses below record that no implementation has started.

| Phase | Status | Evidence / blocker |
|---|---|---|
| 0 — Architecture validation | Not started | Await Gate 0 sign-off |
| 1 — Database and repository | Not started | Depends on Phase 0 |
| 2 — Mileage calculation engine | Not started | Depends on Phase 1 |
| 3 — Add, edit and history UI | Not started | Depends on Phase 2 |
| 4 — Dashboard and tooltips | Not started | Depends on Phase 3 |
| 5 — Backup and restore | Not started | Depends on Phase 4 |
| 6 — Testing and release | Not started | Depends on Phase 5 |

### 9.3 Phase 0 — Architecture validation

- [ ] Verify and link Gate 0 sign-off, accepted shared architecture, Android/iOS builds, physical-device CRUD and migration/backup evidence.
- [ ] Revalidate current shared source, callers, schemas and supported released versions; establish regression baseline.
- [ ] Review and approve placement, ordering, insertion, detachment and ambiguity ADR; resolve engineering defaults in Section 11.
- [ ] Agree roadmap sequencing, schema and backup ownership/version coordination with other workstreams.
- [ ] Prepare calculation, chronology, migration and backup fixtures and test strategy for both platforms.
- [ ] Phase exit: record evidence, resolve blocking decisions and obtain review before Phase 1.

### 9.4 Phase 1 — Database and repository

- [ ] Implement shared RefuellingGap domain model, entity, DAO and repository with stable IDs and vehicle isolation.
- [ ] Implement approved boundary/anchor representation, optional metadata and validation.
- [ ] Implement atomic combined fuel/gap create, edit, move, detach and delete operations; preserve markers by default and cascade vehicle deletion only as specified.
- [ ] Add non-destructive Room migration, export and commit schema snapshots; preserve existing records without inferred gaps.
- [ ] Add migration tests from supported released schemas and repository tests for edge boundaries, cross-vehicle references, duplicate taps, concurrent mutations and anchor changes.
- [ ] Phase exit: verify persistence and migration tests, record evidence and obtain review.

### 9.5 Phase 2 — Mileage calculation engine

- [ ] Extend the existing shared calculator to consume ordered fuel/gap events; preserve unaffected intervals and reset baseline on gaps.
- [ ] Implement valid full-to-full intervals with partial purchases, stable IDs/end date and finite positive distance/litres checks.
- [ ] Preserve arithmetic average, last verified mileage/date and unavailable state; derive recovery state from history.
- [ ] Correct cost/km for all vehicles using matching verified interval costs/distances; preserve known expenses, purchased litres and agreed observed distance semantics.
- [ ] Update chart/estimated-mileage and statistics callers; prevent bridging gaps and ensure reactive recomputation on fuel/gap changes.
- [ ] Implement advisory median anomaly logic (minimum five preceding valid records, deviation strictly greater than 40%, no automatic invalidation).
- [ ] Test normal, retrospective, overlapping, repeated and edge gaps, invalid intervals, partial fills, multiple vehicles, cost/km fixtures and anomaly threshold boundaries.
- [ ] Phase exit: pass shared calculation and regression tests; record evidence and obtain review.

### 9.6 Phase 3 — Add, edit and history UI

- [ ] Implement or reuse shared AdditionalInputsSection below primary inputs and above save actions, with inline chevron expansion and no unimplemented controls.
- [ ] Implement default collapse, edit auto-expansion with existing data, populated indicator, retained draft state, accessibility and hidden-error expansion.
- [ ] Add optional gap control, conditional reason/notes and explicit before-entry semantics; integrate atomic save.
- [ ] Implement standalone and retrospective history placement, optional metadata, distinct markers and unchanged fuel-entry numbering.
- [ ] Implement gap edit/move/removal confirmation and associated fuel deletion keep/delete/cancel flow; clarify ambiguous placement.
- [ ] Wire anomaly review, mark gap (expand section and confirm placement) and continue actions without duplicate saves.
- [ ] Verify form validation, navigation, recreation, history refresh, accessibility and Android/iOS parity; preserve existing primary workflow.
- [ ] Phase exit: pass workflow tests and record UI evidence/review.

### 9.7 Phase 4 — Dashboard and tooltips

- [ ] Implement reactive per-vehicle dashboard state, last verified date, unavailable em dash and incomplete-history messaging without coverage or permanent banner.
- [ ] Implement Last Verified Mileage four-colour state matrix and exact tooltip messages from Section 7.
- [ ] Implement Average Mileage green/grey only, including excluded-interval message when gaps exist.
- [ ] Implement reusable anchored FGInfoTooltip with pointer, adaptive placement, theme tint, one-open rule, tap/outside dismissal, 10-second timeout and lifecycle cancellation.
- [ ] Verify screen reader labels, touch targets, contrast, font scaling, reduced motion, accessibility timeout, rotation and safe areas.
- [ ] Test both platforms, including recovery without prior verified records, vehicle switching and no false recovery.
- [ ] Phase exit: pass dashboard tests and record physical-device evidence/review.

### 9.8 Phase 5 — Backup and restore

- [ ] Extend versioned shared backup payload and mappers with gap IDs, placement and optional metadata; coordinate existing JSON/ZIP contracts.
- [ ] Export a consistent snapshot and validate supported versions, duplicate IDs, references, boundaries and numbers before live mutation.
- [ ] Restore vehicle/fuel/gap data transactionally with applicable settings/files rollback and preserve ID mapping.
- [ ] Verify legacy backups restore with empty gaps and new backups round-trip across Android/iOS.
- [ ] Verify actual released old binaries safely reject unsupported payloads; if not, block incompatible export/release pending approved strategy.
- [ ] Test corrupt data, unsupported versions, rollback, process death and reactive refresh after restore.
- [ ] Phase exit: pass compatibility and failure-injection tests; record evidence and obtain review.

### 9.9 Phase 6 — Testing and release

- [ ] Execute and reconcile every Section 10 acceptance and regression item; reopen any failed earlier task.
- [ ] Run shared and platform regression suites and Android/iOS builds; record commands and results.
- [ ] Validate core workflows on physical Android and iOS devices, including accessibility, themes, tooltips, migration and backup interchange.
- [ ] Review data integrity, unresolved blockers and approved deviations; confirm no coverage display, fabricated purchases or unintended feature changes.
- [ ] Prepare release notes explaining gap recovery, excluded intervals and corrected cost/km.
- [ ] Obtain required owner/release review and confirm both platforms are ready together; do not release without approval.
- [ ] Phase exit: record final evidence, complete the tracker and handoff/release status accurately.

### 9.10 Phase evidence and handoff log

Append dated entries as work progresses; no implementation evidence exists yet. Use this template (repeat per phase/session):

| Field | Entry |
|---|---|
| Phase / date / agent | Pending |
| Tasks completed / reopened | Pending |
| Commit or PR links | Pending |
| Tests run and results | Pending |
| Device / manual evidence | Pending |
| Blockers / approved deviations | Pending |
| Next unchecked task | Pending |
| Exit review / approval | Pending |

## 10. Acceptance and regression checklist

- [ ] Gate 0 sign-off linked; architecture and placement ADR accepted; no premature implementation.
- [ ] Existing gap-free mileage/average fixtures unchanged for valid inputs; cost/km deliberately corrected and documented.
- [ ] Standalone, associated partial/full, retrospective, multiple, overlapping and edge-of-history gaps work; unknown dates/odometers accepted.
- [ ] First full tank is baseline only; second valid full tank restores mileage; intervening partials counted; new gap resets; no false recovery from zero distance.
- [ ] Historical valid intervals preserved, affected intervals excluded once, removal recalculates, charts do not bridge.
- [ ] Edit/delete/insert anchors, equal readings, multiple vehicles, concurrent mutations and duplicate taps cannot silently lose a gap; keep/delete/cancel options verified.
- [ ] Known expenses, observed distance and verified cost/km match fixtures; no invented purchases or coverage display.
- [ ] Anomaly detection median and threshold tested; review/mark/continue paths nonblocking; no automatic gap creation.
- [ ] Both icons match state matrix, including no prior mileage during recovery; average only green/grey; date and em dash correct.
- [ ] Tooltip pointer, timer, outside tap, one-open rule, lifecycle, accessibility, theme and screen-edge behavior tested on physical Android/iOS.
- [ ] Reactive dashboard/history update after fuel or gap CRUD and restore, including vehicle switching.
- [ ] Non-destructive migrations and schema snapshots tested from supported releases; backup round-trip, old restore, old-app rejection and failure injection pass.
- [ ] Additional inputs defaults collapsed for new entries, auto-expands on edit with optional data, toggles chevrons inline, retains values and shows populated indicator when collapsed; hidden validation errors and anomaly Mark gap action expand the section. Verify accessibility and Android/iOS parity; no future-feature placeholders.
- [ ] Existing fuel form, validation, settings/units, history numbering and unrelated features pass regression.
- [ ] Release notes explain changed cost/km and gap semantics; both platform builds and device evidence reviewed.

## 11. Risks and decisions to validate

Placement ambiguity is the largest integrity risk: fail conservatively and require explicit clarification. Atomic mutations and restore prevent orphan markers. Version negotiation with already released apps is a release blocker if safe rejection cannot be demonstrated. Anomaly detection can produce false positives; advisory only. Popup behavior differs by platform; device evidence required. Avoid permanent warning on valid averages. Coordinate with attachment/backup schema changes and avoid parallel migration numbering.

Engineering defaults proposed here (not separately approved): anchor representation/tie-break, conservative insertion policy, exact anomaly comparison window and consolidated retrospective prompt, retaining fuel-entry-only distance span, phase estimates and component naming. Review these at Phase 0; they do not override agreed product requirements. No builds or runtime tests were performed for this documentation PR.
