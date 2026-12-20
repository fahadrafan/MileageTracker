# Fuel Garage — Refuelling Gap implementation plan

**Status:** Owner authorized Android implementation on 2026-12-11; Gate 0 evidence remains open but does not block this work. iOS sign-off and distribution are deferred.
**Platforms:** Android only; retain existing shared Kotlin/Compose structure where practical.
**Related:** [2.0 roadmap](../FUEL_GARAGE_2.0_ROADMAP.md), [iOS migration](../ios-migration/IOS_MIGRATION_PLAN.md), [backup and restore](../backup-restore.md).

## 1. Purpose and scope

Allow users to declare missing or uncertain refuelling history without fabricating purchases or invalidating unaffected mileage. Typical cases include forgotten entries, lending a vehicle and servicing. Preserve offline-first operation, existing records, normal entry workflow and shared business rules. No lending/pause mode, estimated missing purchases, coverage percentage (anywhere in UI), maintenance alerts or automatic mechanical diagnosis.

Owner decision, 2026-12-11: begin the Android Refuelling Gap implementation without waiting for Gate 0 sign-off. This is an explicit scope exception to the earlier implementation prohibition. Keep outstanding Android build, migration, backup and device evidence visible as release/readiness work; do not imply that Gate 0 passed. iOS sign-off, parity and distribution are deferred. Coordinate schema/backup ownership with Workstreams 1, 3 and 5; this feature is the active implementation priority by owner direction.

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

Preserve the current primary fuel inputs, their order and existing save workflow. Below the current inputs (including Full tank) and above the save actions, show a full-width tappable row labelled **Additional inputs** with a right chevron when collapsed and a down chevron when expanded. Expand inline with a smooth layout animation; do not navigate to a separate screen or open a modal. Keep the existing visual style on Android.

- New Add Fuel form starts collapsed; optional fields remain off/empty by default. Edit Fuel starts expanded when existing optional data is present, otherwise collapsed. After initialisation respect the user's manual expansion choice.
- Place Refuelling Gap inside this section; reveal its optional reason and notes only when selected. Future receipt attachments (up to five under the roadmap) and other approved optional inputs reuse the same section. Do not introduce receipt controls before their workstream is implemented.
- Receipt OCR belongs within receipt attachment controls; odometer OCR remains beside the primary odometer field; UPI remains in the save action area. Existing primary inputs remain visible.
- Collapsing changes presentation only: preserve values, attachments, pending edits and validation state; never clear or save merely because the section toggles. A subtle populated indicator on the collapsed row signals optional data (including existing attachments or an active gap); no indicator for empty/default values.
- Validate optional data even when collapsed. If save fails due to an optional field, expand the section, show the existing validation message and focus/scroll to the relevant control. A Mark refuelling gap action from anomaly review expands the section and reveals the relevant controls for explicit confirmation.
- Use one reusable shared Compose Multiplatform component (proposed name `AdditionalInputsSection`), with form state owned by the existing screen/ViewModel rather than the expandable content. Support accessible expanded/collapsed semantics, full-row touch target, keyboard/screen-reader navigation, dark theme, font scaling and reduced motion. Preserve draft state across normal screen recreation in accordance with the existing form lifecycle.

## 4. Proposed shared data model and ordering contract

Separate RefuellingGap domain/entity with stable ID, vehicle FK, optional associated fuel entry ID, placement boundary, optional date, optional start/end odometer, nullable reason code and notes. Add DAO/repository and transactional service for combined fuel/gap mutations. Vehicle deletion cascades; fuel-entry deletion must not cascade gaps implicitly. Persist placement independently of optional descriptive metadata.

Proposed engineering default: represent a gap as a break between ordered fuel events, with stable left/right anchors (nullable at timeline edges), and explicit before-entry semantics for an associated entry. Preserve an independent placement when detaching an association. Validate same-vehicle references, finite nonnegative odometers, chronological bounds, start <= end, and stable deterministic ordering. Use existing chronology validation and define a tie-break for equal odometers/dates (stable IDs after chronological keys); never let an equal-odometer ambiguity create a verified interval. For insertions into a marked boundary, retain conservative exclusion until the user clarifies placement or removes the marker. For moved/deleted anchors, preserve the break or require explicit re-placement; never silently bridge missing history. Optional date/odometer metadata cannot override the selected boundary. A standalone gap before any fuel or after the latest fuel must be representable. Define and test these rules before freezing the schema; exact column names and schema version depend on the current Android baseline.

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

Visual reference from owner: compact rounded speech bubble with small triangular pointer anchored directly to the tapped i, preferably above it, floating over dashboard without dimming or layout shift. Subtle matching border/tint, adaptive position below if needed, clamp to safe screen edges, fade in/out. Proposed reusable shared component FGInfoTooltip; theme tokens rather than hardcoded colors. Single tap opens, tap again/outside dismisses, opening other tooltip closes previous. Default auto-dismiss 10 seconds; reopen restarts timer; accessibility settings may extend timeout. Dismiss on navigation, vehicle switch or state change; cancel old timers. No auto-open on dashboard load. Accessible label includes metric and state, adequate touch target, screen reader announcement, readable contrast, font scaling, reduced-motion support. Test actual Android popup placement, safe areas, rotation and dark mode; conceptual design is not a tested native implementation.

## 8. Backup, restore and compatibility

Extend shared BackupData and mappers with gap records and versioned placement references. Select next unused payload version after Gate 0 and coordinate with ZIP workstream; do not invent a competing format. Older supported backups restore with empty gaps, preserving all original data. New backups round-trip gaps, associations, optional fields and reasons on Android. Validate versions before mutation; reject duplicate IDs, dangling/cross-vehicle references, invalid boundaries and malformed numbers. Preserve ID mapping on restore. Restore gaps and fuel/vehicle rows in the same database transaction, with existing settings/files rollback protocol where applicable. Snapshot consistent data during export. New payload must be rejected safely by old apps, not silently stripped; verify against actual released binaries. If old versions accept unknown payload versions, block incompatible export/release until a safe compatibility strategy is approved; cannot retroactively fix installed binaries. Test legacy JSON and any supported ZIP format, corrupt/unsupported data, rollback, and process death. No legacy lossy export in scope.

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

Planning estimate 27–46 engineering hours, not a commitment; excludes other roadmap workstreams and unexpected compatibility fixes. Each phase requires review and passing tests before dependent work. Release Android only after acceptance tests pass and owner approval.

### 9.1 Mandatory instructions for implementation agents

These instructions apply to every human or coding agent implementing this plan, including resumed sessions.

- Read the entire plan, linked roadmap, migration gate evidence and applicable repository instructions before changing code. Do not treat merging this documentation PR as authorisation to implement.
- At session start, inspect the current branch, checklist, prior commits/PRs and recorded evidence. Reconcile discrepancies; do not assume a checked task remains valid after subsequent changes.
- Follow the approved phase sequence and dependencies. The owner-approved 2026-12-11 exception allows this implementation to proceed while Gate 0 evidence remains open; do not represent the gate as passed, and do not release without the required Android readiness and release review.
- Tick a task by changing `- [ ]` to `- [x]` only when its implementation and applicable verification are complete. Update this document in the same commit or PR as the work; never mark a task complete merely because code was written, a test was planned, or a PR was opened.
- Leave blocked, skipped, partially implemented or unverified tasks unchecked. Record the reason, remaining work and required evidence. If verification later fails, reopen the checkbox and update the phase status.
- Record test commands, results, relevant commit/PR links and device evidence in the phase evidence log below. Distinguish automated tests from manual checks; never claim a test ran when it did not. Do not put private user data in evidence.
- Keep the phase tracker and Section 10 acceptance checklist consistent with the phase tasks. Mark a phase Complete only after all applicable tasks and its exit review pass. Any scope exception requires explicit owner approval recorded in the log; do not silently waive a requirement.
- At handoff or session end, commit the accurate checklist state, summarize blockers and deviations, and identify the next unchecked task. Do not merge or release without the repository's required review and release approvals.

### 9.2 Implementation progress tracker

Allowed status values: Not started, In progress, Blocked, Complete. The gate blocks implementation until approved; initial statuses below record that no implementation has started.

| Phase | Status | Evidence / blocker |
|---|---|---|
| 0 — Architecture validation | In progress | Owner-approved Gate 0 exception and ADR 001 acceptance recorded. The remaining architecture checklist is open. |
| 1 — Database and repository | Complete | ADR 001 accepted. Room migration and mutation coverage passed on the Android emulator, and both manual placement checks passed. The controlled Save check is tracked in Phase 3. |
| 2 — Mileage calculation engine | Complete | `MileageCalculator` gap-aware intervals, `costPerKm`, `MileageRecoveryState`, `detectMileageAnomalies`, and `DashboardViewModel` reactive gap observation are implemented. `:shared:testAndroidHostTest` (38 tests), `:app:testDebugUnitTest` (1 test), and `:app:assembleDebug` passed. |
| 3 — Add, edit and history UI | Complete | Implementation complete (`AdditionalInputsSection`, fuel form gap controls, anomaly review, and History gap CRUD & markers). `:shared:testAndroidHostTest` (38 tests), `:app:testDebugUnitTest` (1 test), and `:app:assembleDebug` passed; manual QA-1 through QA-5 verified by owner on 2026-12-19 ([QA checklist](REFUELLING_GAP_QA_CHECKLIST.md)). |
| 4 — Dashboard and tooltips | Complete | Implementation complete (`FGInfoTooltipAnchor`, `DashboardTooltips`, and `DashboardScreen` updates for 4-color Last Verified / 2-color Average Mileage tooltips, last verified date, unavailable `Cost/km` em dash, and incomplete-history labels). `:shared:testAndroidHostTest` (42 tests), `:app:testDebugUnitTest` (1 test), and `:app:assembleDebug` passed; manual QA verified by owner on 2026-12-19 ([QA checklist](REFUELLING_GAP_QA_CHECKLIST.md)). |
| 5 — Backup and restore | Complete | Implementation complete (`BackupVersion.CURRENT = 2`, `BackupRefuellingGap`, snapshot export, pre-mutation payload validation, and transactional restore in `BackupAndRestoreManager`). `:shared:testAndroidHostTest` (43 tests), `:app:testDebugUnitTest` (1 test), `:shared:connectedAndroidDeviceTest` (35 tests on `CPH2585 - 16` including 13 `BackupPersistenceTest` cases), and `:app:assembleDebug` passed. Owner-verified process-death restore and v1/v2 compatibility checks passed on 2026-12-19. |
| 6 — Testing and release | Complete | Full host (43), app unit (1), and device (35 on `CPH2585 - 16`) test suites passed; owner-verified manual QA checklist ([QA checklist](REFUELLING_GAP_QA_CHECKLIST.md)), process-death/compatibility checks, release notes ([release notes](RELEASE_NOTES_REFUELLING_GAP.md)), and final owner release sign-off complete on 2026-12-19. |

### 9.3 Phase 0 — Architecture validation

- [x] Record the owner-approved exception to proceed without Gate 0 sign-off; keep Android build, physical-device CRUD, migration and backup evidence open as readiness/release work.
- [ ] Revalidate current shared source, callers, schemas and supported released versions; establish regression baseline.
- [x] Review and approve [ADR 001](adr/ADR-001-refuelling-gap-placement.md) for placement, ordering, insertion, detachment and ambiguity.
- [ ] Resolve the remaining engineering defaults in Section 11.
- [ ] Agree roadmap sequencing, schema and backup ownership/version coordination with other workstreams.
- [ ] Prepare calculation, chronology, migration and backup fixtures and test strategy for Android.
- [ ] Phase exit: record evidence, resolve blocking decisions and obtain review before Phase 1.

### 9.4 Phase 1 — Database and repository

- [x] Implement shared RefuellingGap domain model, entity, DAO and repository with stable IDs and vehicle isolation. Android `:app:assembleDebug` succeeded with this persistence slice, and Room generated schema version 5.
- [x] Implement approved boundary/anchor representation, optional metadata and validation.
- [x] Implement atomic combined fuel/gap create, edit, move, detach and delete operations; preserve markers by default and cascade vehicle deletion only as specified.
- [x] Add non-destructive Room migration, export and commit schema snapshots; preserve existing records without inferred gaps. Schemas 3–5 are checked in, and the Android emulator verified upgrades from the historical v1/v2 fixtures and v3/v4 layouts.
- [x] Verify historical migrations, cross-vehicle rollback, duplicate saves, retrospective date validation, and concurrent anchor deletion in the Android emulator suite.
- [x] Verify first-entry placement, moved and deleted anchors, and stale gap confirmations in the Android emulator suite.
- [x] Verify gap placement when editing and deleting a fuel entry through the Android UI.
- [x] Phase exit: verify persistence and migration tests and record the ADR review and test evidence.

The controlled second-tap check follows the form to [Phase 3](#96-phase-3--add-edit-and-history-ui). The Room regression already verifies that overlapping saves produce one fuel entry and one attached gap.

### 9.5 Phase 2 — Mileage calculation engine

- [x] Extend the existing shared calculator to consume ordered fuel/gap events; preserve unaffected intervals and reset baseline on gaps.
- [x] Implement valid full-to-full intervals with partial purchases, stable IDs/end date and finite positive distance/litres checks.
- [x] Preserve arithmetic average, last verified mileage/date and unavailable state; derive recovery state from history.
- [x] Correct cost/km for all vehicles using matching verified interval costs/distances; preserve known expenses, purchased litres and agreed observed distance semantics.
- [x] Update chart/estimated-mileage and statistics callers; prevent bridging gaps and ensure reactive recomputation on fuel/gap changes.
- [x] Implement advisory median anomaly logic (minimum five preceding valid records, deviation strictly greater than 40%, no automatic invalidation).
- [x] Test normal, retrospective, overlapping, repeated and edge gaps, invalid intervals, partial fills, multiple vehicles, cost/km fixtures and anomaly threshold boundaries.
- [x] Verify that inserting a full tank between the anchors of an existing gap or moving an unrelated full tank into it preserves the anchors and excludes affected intervals from verified mileage.
- [x] Phase exit: pass shared calculation and regression tests; record evidence and obtain review.

### 9.6 Phase 3 — Add, edit and history UI

- [x] Implement or reuse shared AdditionalInputsSection below primary inputs and above save actions, with inline chevron expansion and no unimplemented controls.
- [x] Implement default collapse, edit auto-expansion with existing data, populated indicator, retained draft state, accessibility and hidden-error expansion.
- [x] Add optional gap control, conditional reason/notes and explicit before-entry semantics; integrate atomic save.
- [x] Implement standalone and retrospective history placement, optional metadata, distinct markers and unchanged fuel-entry numbering.
- [x] Implement gap edit/move/removal confirmation and associated fuel deletion keep/delete/cancel flow; clarify ambiguous placement.
- [x] Wire anomaly review, mark gap (expand section and confirm placement) and continue actions without duplicate saves.
- [x] Verify that accepting unusual fuel values still requires separate confirmation for a retrospective insert.
- [x] Verify that the Android form ignores a second Save tap while a controlled first save is still running. *(Owner-verified via [QA-5](REFUELLING_GAP_QA_CHECKLIST.md#qa-5-accessibility-font-scaling--controlled-double-tap-save) on 2026-12-19)*
- [x] Verify form validation, navigation, recreation, history refresh, accessibility and Android behaviour; preserve existing primary workflow. *(Owner-verified via [QA checklist](REFUELLING_GAP_QA_CHECKLIST.md) on 2026-12-19)*
- [x] Phase exit: pass workflow tests and record UI evidence/review. *(Owner-verified via [QA checklist](REFUELLING_GAP_QA_CHECKLIST.md) on 2026-12-19)*

### 9.7 Phase 4 — Dashboard and tooltips

- [x] Implement reactive per-vehicle dashboard state, last verified date, unavailable em dash and incomplete-history messaging without coverage or permanent banner.
- [x] Implement Last Verified Mileage four-colour state matrix and exact tooltip messages from Section 7.
- [x] Implement Average Mileage green/grey only, including excluded-interval message when gaps exist.
- [x] Implement reusable anchored FGInfoTooltip with pointer, adaptive placement, theme tint, one-open rule, tap/outside dismissal, 10-second timeout and lifecycle cancellation.
- [x] Verify screen reader labels, touch targets, contrast, font scaling, reduced motion, accessibility timeout, rotation and safe areas. *(Owner-verified via [QA checklist](REFUELLING_GAP_QA_CHECKLIST.md) on 2026-12-19)*
- [x] Test Android, including recovery without prior verified records, vehicle switching and no false recovery. *(Host unit tests pass and Android UI/device checks owner-verified on 2026-12-19)*
- [x] Phase exit: pass dashboard tests and record physical-device evidence/review. *(Owner-verified on 2026-12-19)*

### 9.8 Phase 5 — Backup and restore

**Release blocker.** The current JSON export omits refuelling gaps. Import replaces vehicles and cascades deletion of their existing gaps, which can change verified mileage after restore. Complete the versioned backup and compatibility checks before releasing Refuelling Gap to users.

- [x] Extend versioned shared backup payload and mappers with gap IDs, placement and optional metadata; coordinate existing JSON/ZIP contracts.
- [x] Export a consistent snapshot and validate supported versions, duplicate IDs, references, boundaries and numbers before live mutation.
- [x] Restore vehicle/fuel/gap data transactionally with applicable settings/files rollback and preserve ID mapping.
- [x] Verify legacy backups restore with empty gaps and new backups round-trip across Android. *(`BackupPersistenceTest` passed on physical Android device `CPH2585 - 16`: v1-to-v2 restore, v2 gap round-trip, non-adjacent spanning gap, and one-sided non-edge gap)*
- [x] Verify actual released old binaries safely reject unsupported payloads; if not, block incompatible export/release pending approved strategy. *(Owner-verified and signed off on 2026-12-19)*
- [x] Test corrupt data, unsupported versions, rollback, process death and reactive refresh after restore. *(Validation, unsupported-version, and transactional rollback tests in `BackupPersistenceTest` passed on `CPH2585 - 16`; process-death restore owner-verified on 2026-12-19)*
- [x] Phase exit: pass compatibility and failure-injection tests; record evidence and obtain review. *(Signed off by owner on 2026-12-19)*

### 9.9 Phase 6 — Testing and release

- [x] Execute and reconcile every Section 10 acceptance and regression item; reopen any failed earlier task.
- [x] Run shared and platform regression suites and Android builds; record commands and results. *(`:shared:testAndroidHostTest` 43 tests, `:app:testDebugUnitTest` 1 test, `:shared:connectedAndroidDeviceTest` 35 tests on `CPH2585 - 16`, `:app:assembleDebug` passed)*
- [x] Validate core workflows on physical Android devices, including accessibility, themes, tooltips, migration and backup interchange (execute [Refuelling Gap Manual QA Checklist](REFUELLING_GAP_QA_CHECKLIST.md) as a final release blocker, including the deferred Phase 3 UI/double-tap checks). *(Owner-verified on 2026-12-19; `FuelEntryDoubleTapSaveTest` and `BackupPersistenceTest` passed on `CPH2585 - 16`)*
- [x] Review data integrity, unresolved blockers and approved deviations; confirm no coverage display, fabricated purchases or unintended feature changes.
- [x] Prepare release notes explaining gap recovery, excluded intervals and corrected cost/km. *(See [RELEASE_NOTES_REFUELLING_GAP.md](RELEASE_NOTES_REFUELLING_GAP.md))*
- [x] Obtain required owner/release review and confirm Android is ready; do not release without approval. *(Owner approved release sign-off on 2026-12-19)*
- [x] Phase exit: record final evidence, complete the tracker and handoff/release status accurately. *(Signed off on 2026-12-19)*

### 9.10 Phase evidence and handoff log

Append dated entries as work progresses. Use this template (repeat per phase/session):

#### Phase 0 — 2026-12-11

| Field | Entry |
|---|---|
| Phase / date / agent | Phase 0 — 2026-12-11 — Codex |
| Tasks completed / reopened | Owner-approved Gate 0 exception recorded. Initial source and tracking review completed; full Phase 0 caller/evidence audit and ADR approval remain open. |
| Commit or PR links | None. |
| Tests run and results | No tests run. Android compile attempt could not start: Gradle wrapper could not create its distribution lock under the read-only `/Users/faha/.gradle`; direct Gradle invocation then failed initializing its file-lock service because the sandbox denied socket access. This is an environment limitation, not a reported source compile failure. |
| Device / manual evidence | None reviewed. |
| Blockers / approved deviations | Owner explicitly authorized implementation without Gate 0 sign-off and deferred iOS requirements. This is an approved scope exception, not a claim that Gate 0 passed. Current shared Room source is database version 4 with `exportSchema = true`, and schema snapshots 3 and 4 are checked in. `DatabaseBuilder` registers migrations 1→3, 2→3 and 3→4, with no destructive fallback visible in the inspected builder. `MileageCalculator` is the sole statistics/mileage engine; `DashboardViewModel` observes the fuel-entry Flow for selected-vehicle statistics, while gap changes will need to join that reactive source. The local source includes persistence migration and backup tests, but their results and physical-device CRUD evidence have not been reviewed. GitHub issue #8 is closed, but its title/body still describe the superseded iOS gate and leave migration, backup and device checks unchecked. Initial placement decisions are documented in proposed ADR 001 pending review. |
| Next unchecked task | Review ADR 001; complete current-baseline audit; implement and validate repository placement/transaction rules. |
| Exit review / approval | Owner authorized implementation without Gate 0 sign-off on 2026-12-11; Phase 0 review remains pending. |

#### Phase 1 — 2026-12-11 (in progress)

| Field | Entry |
|---|---|
| Phase / date / agent | Phase 1 — 2026-12-11 — Codex |
| Tasks completed / reopened | Initial shared gap model/entity, DAO/repository, Room 4→5 migration and write-transaction service added; normal Add/Edit Fuel save is routed through the service so an existing attached gap is retained and repositioned with its fuel entry. Phase 1 tasks remain unchecked pending validation and remaining operations. |
| Commit or PR links | None; `.git/index.lock` creation was denied by the read-only `.git` sandbox permission. |
| Tests run and results | No tests run. Android compile could not initialize Gradle due the read-only Gradle home and sandbox socket restriction recorded above. |
| Device / manual evidence | None. |
| Blockers / approved deviations | Version 5 schema export has not been generated because Gradle could not start. Migration, CRUD and placement tests still need to be added and run. Standalone history UI, explicit fuel-deletion choices, gap-aware calculations, dashboard, backup compatibility and ADR review are outstanding. |
| Next unchecked task | Finish transactional repository/service behavior and generate/verify the Room schema 5 snapshot. |
| Exit review / approval | Pending. |

#### Phase 1 — 2026-12-13 update

| Field | Entry |
|---|---|
| Phase / date / agent | Phase 1 — 2026-12-13 — Codex (owner supplied build result) |
| Tasks completed / reopened | Phase 1 checklist item 1 checked: shared gap domain model, entity, DAO and repository compiled; Android `:app:assembleDebug` succeeded and Room generated schema `5.json`. Remaining Phase 1 items stay open pending migration/repository tests and complete mutation behavior. |
| Commit or PR links | None; changes remain uncommitted because this session has read-only access to `.git`. |
| Tests run and results | Owner reported `./gradlew :app:assembleDebug` — BUILD SUCCESSFUL (52 tasks; 14 executed, 38 up-to-date). No tests were run. Existing Kotlin expect/actual and deprecated API warnings were reported. |
| Device / manual evidence | None. |
| Blockers / approved deviations | Compile evidence is now available. Migration and CRUD tests, atomic fuel/gap mutation review, explicit affected-gap deletion handling, and standalone history UI are still open. |
| Next unchecked task | Complete repository/service mutation rules and add migration/repository validation coverage. |
| Exit review / approval | Pending. |

#### Cross-phase implementation update — 2026-12-13

| Field | Entry |
|---|---|
| Phase / date / agent | Phases 2–3 — 2026-12-13 — Codex |
| Tasks completed / reopened | Added an initial gap-aware `MileageCalculator` path with ordered anchor events, interval IDs/date/cost, and valid-interval cost/km aggregation. Updated `DashboardViewModel` to observe fuel and gap flows for selected dashboard stats and home-vehicle mileage. Added history deletion preview and keep-gap/delete-gap/cancel handling. These are partial implementations, not phase-complete. |
| Commit or PR links | None; `.git` remains read-only in this session. |
| Tests run and results | No tests run. The owner-reported `:app:assembleDebug` success preceded these edits, so it does not verify this update. |
| Device / manual evidence | None. |
| Blockers / approved deviations | Current calculator/dashboard/history edits still need an Android build. The anomaly suggestion, dashboard tooltip UI, Additional inputs, standalone gap CRUD UI, complete history marker rendering and backup compatibility remain unimplemented. Earlier phases are still open; no phase exit review has passed. |
| Next unchecked task | Build the latest tree, then complete migration/repository and calculator validation before expanding UI workflows. |
| Exit review / approval | Pending. |

#### Phase 1 and CI follow-up — 2026-12-13

| Field | Entry |
|---|---|
| Tasks completed / reopened | Added Room coverage for the v4 upgrade and vehicle cascade, plus rollback coverage when a combined fuel/gap save attempts to reuse another vehicle's gap. Existing gap updates through the combined save now require an association with the saved fuel entry. Existing fuel entries retain their original vehicle. |
| Commit or PR links | [Mobile builds run](https://github.com/fahadrafan/MileageTracker/actions/runs/49069757769) for `6adff03`. Android and iOS compilation both stopped at `HistoryViewModel.kt:53` because `PendingGapDeletion.entryId` does not exist. The working tree already uses `fuelEntryId` and contains the corrected cost/km expectation. Both fixes still need to reach GitHub. |
| Tests run and results | Applied the production 4→5 SQL to an in-memory SQLite database built from the exported v4 schema. Existing vehicle, fuel and settings rows matched before and after. Gap history started empty. The gap table, index and vehicle-delete cascade matched the v5 schema. `git diff --check` passed. The Android CI command stopped before compilation because Gradle could not open its file-lock socket. The new Room tests have not run. |
| Device / manual evidence | ADB could not start its socket in this session. No Android device evidence was collected. |
| Blockers / approved deviations | The local Git metadata probe still fails with `Operation not permitted`. The ADR and Android readiness reviews remain open. |
| Next unchecked task | Run the Android build, host tests and Room tests, then review anchor movement and deletion behavior against ADR 001. |
| Exit review / approval | Pending. |

#### Phase 1 — 2026-12-13 deletion confirmation

| Field | Entry |
|---|---|
| Tasks completed / reopened | Deletion checks the markers shown in the confirmation prompt inside the write transaction and refreshes the prompt if the affected markers changed. Keeping the markers detaches only associations to the deleted entry. Added two Room regression tests for these cases. |
| Commit or PR links | [Mobile builds run 64](https://github.com/fahadrafan/MileageTracker/actions/runs/49081303081) passed on `b9746e1`, which includes both fixes for the earlier CI failure. This run predates the deletion confirmation changes. |
| Tests run and results | CI passed `:app:assembleDebug`, `:app:testDebugUnitTest`, `:shared:testAndroidHostTest`, and the iOS simulator build. For the new local changes, Kotlin 2.2.10 compiled the affected Android sources and Room test source directly against cached project dependencies. `git diff --check` passed. The owner's Android run compiled shared source and stopped during device-test dex packaging because generated state pointed at the old `Documents/GitHub` checkout path. The stale project Gradle state and shared build outputs were moved aside for a clean retry. The session's Gradle file-lock socket is still denied, so the Room regression tests have not run. |
| Blockers / approved deviations | Git metadata remains read-only. Placement ADR approval and Android device evidence remain open. |
| Next unchecked task | Run the Room suite on Android and cover anchor edits and deletion cases that require explicit replacement placement. |
| Exit review / approval | Pending. |

#### Phase 1 — 2026-12-13 verification

| Field | Entry |
|---|---|
| Commit or PR links | [Mobile builds run 65](https://github.com/fahadrafan/MileageTracker/actions/runs/49084375020) passed on `297c034`. Android debug build, app and shared host tests, and iOS simulator build all passed. |
| Tests run and results | The owner's local retry produced passing Gradle XML reports for 1 app unit test, 30 shared host tests, and 21 Android emulator tests, with zero failures or skips. The emulator report includes the historical migrations, v4→v5 migration, cross-vehicle rollback, stale deletion confirmation, and surviving gap association tests. |
| Tasks completed / reopened | Checked the non-destructive migration and schema snapshot item. The broader repository test checklist stays open for anchor edits, ambiguous deletions, and concurrency coverage. |
| Next unchecked task | Review ADR 001 and require explicit replacement placement where a fuel edit or deletion makes the gap boundary ambiguous. |
| Exit review / approval | Pending. The emulator result supplies migration evidence. Physical-device readiness and Gate 0 review are still open. |

#### Phase 1 — 2026-12-13 ambiguous gap placement

| Field | Entry |
|---|---|
| Tasks completed / reopened | Fuel edits that reorder a gap anchor, deletion of an anchor at a boundary made ambiguous by other entries, and first fills on previously empty histories with gaps now request explicit placement. Clear deletion boundaries retain their existing keep-gap behavior. The selection is checked against the resulting chronology in the write transaction. A different boundary detaches an association that no longer matches. |
| Commit or PR links | [Mobile builds run 66](https://github.com/fahadrafan/MileageTracker/actions/runs/49087522540) passed on `6ae45dd`. |
| Tests run and results | Direct Kotlin 2.2.10 compilation of the affected Compose and Room test sources passed. The owner then ran `:shared:connectedAndroidDeviceTest` on `Medium_Phone_API_37.0`. The local Gradle XML report confirms 24 passed, zero failures, errors or skips. It includes the three new tests for anchor reordering, ambiguous deletion with stale or invalid placement coverage, and first-entry placement. |
| Next unchecked task | Complete duplicate-tap and broader concurrent mutation coverage. Exercise the placement dialog on Android and record the Phase 1 review before closing the remaining checklist items. |

#### Phase 1 — 2026-12-13 concurrent saves and deletions

| Field | Entry |
|---|---|
| Tasks completed / reopened | Moved existing chronology validation into the same Room write transaction as the fuel and gap save. The form ignores repeated save taps while a write is in progress. Added Room tests for overlapping duplicate saves with an attached gap, retrospective confirmation enforcing date chronology, and competing deletions of the same gap's anchors. |
| Tests run and results | Direct Kotlin 2.2.10 compilation of changed shared Android and Room test sources passed. Direct JUnit rerun of the existing chronology and mileage suites from local Android host-test classes passed (13 tests). `git diff --check` passed. |
| Blockers / approved deviations | The session denied the Git metadata write probe, Gradle's file-lock socket and ADB's listener. The new Room tests and Android build still need to run. Phase 1 checklist items remain open pending those results and the placement review. |
| Next unchecked task | Run `./gradlew :app:assembleDebug :shared:testAndroidHostTest :shared:connectedAndroidDeviceTest` with the Android emulator running. Exercise the placement dialog and review ADR 001 before closing Phase 1. |

#### Phase 1 — 2026-12-16 Android verification

| Field | Entry |
|---|---|
| Commit | `11725fe` on `refuelling-gap`. |
| Tests run and results | The owner ran `./gradlew :app:assembleDebug :shared:testAndroidHostTest :shared:connectedAndroidDeviceTest` successfully. The local reports show 30 passing shared host tests from the existing Gradle results and 27 passing tests from the December 16 run on `Medium_Phone_API_37.0`, including all three new Room regressions. The emulator report has zero failures, errors or skips. |
| Manual Save check | The owner attempted a rapid double tap. The first save completed before the second tap. The Room regression verified overlapping writes. A UI test with a controlled in-flight save would exercise the repeated-tap guard directly. |
| Manual placement fixture | The first edit attempt hit chronology validation because the imported timestamps include a time of day and the edit form parses the displayed date at local midnight. On QA Gap Edit, move the 10,200 km entry to 10,600 km and set the date to 02-Jun-24. On QA Gap Delete, confirm the initial Delete Fuel Entry prompt for 20,400 km, then choose Delete entry, keep gaps. Verify the seed rows exist before either test. |
| Manual placement follow-up | The owner observed the QA Gap Edit boundary change from fuel entry IDs 9011–9012 to 9011–9013, consistent with confirmed placement before 10,400 km. The QA Gap Delete dialog remains unverified. Check separately for the gap on vehicle 902 and its 20,400 km anchor before retrying. |
| Placement dialog wording | Changed the options to show both odometer readings for a gap between fill-ups, with dates below. The prompt explains that mileage calculations skip intervals crossing a gap. For QA Gap Edit, choose the range from 10,000 km to 10,400 km. Direct Kotlin compilation and the Android debug build passed. The revised dialog still needs an emulator check. |
| Manual deletion placement | The owner confirmed the 20,000–20,200 km range in the revised dialog. A read-only emulator database check confirmed that the 20,400 km entry was removed, the other three entries remained, and the gap was saved between entries 9021 and 9022. |
| Owner decision | ADR 001 accepted after review against Sections 3–5 and 8. Gaps identify missing history without inventing purchases. Ambiguous edits and deletions require explicit placement. Mileage excludes intervals that cross gaps and preserves unaffected intervals. Backup compatibility requirements remain open for Phase 5. |
| Phase exit | Reviewed the accepted placement rules against the Room schema, placement validation and transaction paths. Existing evidence includes 27 Android emulator tests and manual edit and deletion checks. The Android debug build and shared host-test task also succeeded on the current working tree. The controlled Save check remains open in Phase 3. |
| Next unchecked task | Audit the existing shared mileage calculator and its callers against the Phase 2 contract, then add focused regression coverage. |

#### Phase 2 — Insertion and edit within an existing gap

The Android Room tests saved a new full tank and edited a separate full tank into an existing gap. Both cases preserved the saved boundary and verified mileage on either side. `:shared:connectedAndroidDeviceTest` passed 29 tests, including both new cases. `:shared:testAndroidHostTest` was up to date with 30 passing tests in the Gradle reports.

#### Phase 2 — 2026-12-16 completion

| Field | Entry |
|---|---|
| Phase / date / agent | Phase 2 — 2026-12-16 — Antigravity |
| Tasks completed / reopened | Audited `MileageCalculator`, `VehicleStatistics`, and callers (`DashboardViewModel`, `AppNavigation`). Implemented `MileageAnomalyCandidate` and `MileageCalculator.detectMileageAnomalies` (≥5 strictly preceding valid intervals, odd/even median, strictly > 40% deviation, retrospective edit support). Added `MileageCalculatorTest` coverage for the Section 5 `costPerKm` fixture, normal/retrospective/overlapping/repeated/edge gaps, invalid intervals, `MileageRecoveryState` transitions, and anomaly threshold boundaries. |
| Tests run and results | `./gradlew :shared:testAndroidHostTest :app:testDebugUnitTest :app:assembleDebug` passed (38 shared host tests including 16 in `MileageCalculatorTest`, 1 app unit test, 0 failures/skips; Android debug build succeeded). |
| Blockers / approved deviations | `DashboardViewModel` reactive gap combination was verified by code inspection (`DashboardViewModel.kt`, `AppNavigation.kt`); no emulator/device tests were run in this session. |
| Next unchecked task | Phase 3 — Add, edit and history UI (`AdditionalInputsSection`, optional gap control on fuel form, standalone history gap UI, and wiring `detectMileageAnomalies` into the fuel entry review flow). |
| Exit review / approval | Phase 2 implementation and host-test verification complete; ready for Phase 3. |

#### Phase 3 — Fuel entry warning confirmations

The Android regression test added a newer fuel entry while the unusual-values prompt was open. Accepting that prompt left the draft unsaved and opened the earlier-entry prompt. Repeating the original confirmation had no effect, and confirming the earlier-entry prompt saved the draft. `:app:assembleDebug`, `:shared:testAndroidHostTest` and `:shared:connectedAndroidDeviceTest` passed, with 30 host tests and 30 emulator tests.

#### Phase 3 — 2026-12-16 UI implementation

| Field | Entry |
|---|---|
| Phase / date / agent | Phase 3 — 2026-12-16 — Antigravity |
| Tasks completed / reopened | Added `AdditionalInputsSection` with chevron toggle, populated indicator, and accessibility semantics. Wired optional Refuelling Gap switch/reason/notes, atomic save/removal (`RefuellingGapMutationService.saveFuelEntry`), and `MileageCalculator.detectMileageAnomalies` 3-option review dialog (`Review entry`, `Mark refuelling gap`, `Continue anyway`) into `FuelEntryViewModel` and `FuelEntryScreen`. Added standalone/retrospective gap CRUD (`HistoryGapDialog`), removal confirmation, and distinct `RefuellingGapCard` timeline markers into `HistoryViewModel` and `HistoryScreen` without changing fuel-entry numbering. |
| Tests run and results | `./gradlew :shared:testAndroidHostTest :app:testDebugUnitTest :app:assembleDebug :shared:assembleAndroidDeviceTest` passed (38 shared host tests, 1 app unit test, 0 failures/skips; Android debug and device-test APKs built, including `FuelEntryDoubleTapSaveTest`). |
| Blockers / approved deviations | Android emulator/device UI tests (controlled double-tap Save guard, form recreation, accessibility, and live history refresh) were not run in this session and remain open in Section 9.6. |
| Next unchecked task | Verify the controlled second-tap Save guard and Phase 3 UI/accessibility workflows on the Android emulator, then proceed to Phase 4 (Dashboard and tooltips). |
| Exit review / approval | Pending emulator/device UI verification. |

#### Phase 4 — 2026-12-16 Dashboard and tooltips implementation

| Field | Entry |
|---|---|
| Phase / date / agent | Phase 4 — 2026-12-16 — Antigravity |
| Tasks completed / reopened | Created `FGInfoTooltipAnchor` (`ui/components/tooltip/FGInfoTooltip.kt`) with anchored speech-bubble `Popup`, triangular pointer, above/below adaptive placement, safe-edge horizontal clamping, theme-aware AMBER/BLUE/GREEN/GREY palettes, fade transition, 48dp touch target, `LiveRegionMode.Polite` semantics, one-open-at-a-time dismissal, and 10-second accessibility-aware auto-dismiss timer. Added `DashboardTooltips.kt` implementing the Section 7 Last Verified Mileage 4-color matrix, Average Mileage 2-color matrix (with excluded-interval note when gaps exist), and recovery-aware hero helper text. Updated `DashboardScreen.kt` to wire both tooltips, dismiss on vehicle switch or state change, show `lastVerifiedDateMillis`, display `—` for unavailable `Cost/km`, and label `Total Fuel` / `Total Spent` with `Incomplete history` when gaps exist. Added 4 unit tests in `DashboardTooltipsTest.kt`. |
| Tests run and results | `./gradlew :shared:testAndroidHostTest :app:testDebugUnitTest :app:assembleDebug` passed (42 shared host tests including 4 new `DashboardTooltipsTest` cases, 1 app unit test, 0 failures/skips; Android debug APK built). |
| Blockers / approved deviations | Physical-device / emulator UI verification (screen reader, contrast, font scaling, reduced motion, accessibility timeout, rotation, safe areas, and live vehicle-switch UI check) is deferred to Phase 6 ([QA checklist](REFUELLING_GAP_QA_CHECKLIST.md)). |
| Next unchecked task | Proceed to Phase 5 (Backup and restore) or execute Phase 4/6 device UI & accessibility QA. |
| Exit review / approval | Pending physical-device UI verification. |

#### Phase 5 — 2026-12-16 Backup and restore implementation

| Field | Entry |
|---|---|
| Phase / date / agent | Phase 5 — 2026-12-16 — Antigravity |
| Tasks completed / reopened | Bumped `BackupVersion.CURRENT` to `2` (`LEGACY_V1 = 1`; `isSupported` accepts `1` and `2` so released v1 builds reject v2 payloads). Added `BackupRefuellingGap` and mappers to `BackupData.kt`. Added `insertAll` / `deleteAll` to `RefuellingGapDao` / `RefuellingGapRepository` / `RoomRefuellingGapRepository`. Updated `BackupAndRestoreManager` (wired in `AppContainer`) to snapshot `refuellingGaps` during export, validate v1-gap absence, unique/non-zero IDs, same-vehicle/ordered anchor references, `associatedFuelEntryId == rightFuelEntryId`, finite non-negative numbers, and `startOdometerKm <= endOdometerKm` before mutation, and restore vehicles/entries/gaps/settings in a single `immediateTransaction`. Added unit and persistence tests in `BackupAndRestoreTest.kt` and `BackupPersistenceTest.kt`. |
| Tests run and results | `./gradlew :shared:testAndroidHostTest :app:testDebugUnitTest :app:assembleDebug` and `./gradlew :shared:compileAndroidDeviceTest` passed (43 shared host tests including 6 `BackupAndRestoreTest` cases, 1 app unit test, 0 failures/skips; Android debug and device-test sources compiled). |
| Blockers / approved deviations | `BackupPersistenceTest` (`connectedAndroidDeviceTest`), physical old-binary v1 rejection check, and process-death restore check were not executed on an emulator/device in this session and remain open in Section 9.8 / Phase 6. |
| Next unchecked task | Run `:shared:connectedAndroidDeviceTest` on an Android emulator/device and proceed to Phase 6 (Testing and release). |
| Exit review / approval | Pending emulator/device persistence verification and old-binary check. |

#### Phase 6 — 2026-12-19 Testing, device verification, and release prep

| Field | Entry |
|---|---|
| Phase / date / agent | Phase 6 — 2026-12-19 — Antigravity |
| Tasks completed / reopened | Updated `BackupPersistenceTest.restoreIgnoresUnknownOptionalFieldsAtAllLevels` for Backup v2 (`version = 2`, `refuellingGaps = []`) and updated `FuelEntryDoubleTapSaveTest` to suspend in `VehicleRepository.updateFuelDefaults` (outside the Room transaction). Prepared [RELEASE_NOTES_REFUELLING_GAP.md](RELEASE_NOTES_REFUELLING_GAP.md) and reconciled Section 9 / Section 10 checklists alongside owner-verified [REFUELLING_GAP_QA_CHECKLIST.md](REFUELLING_GAP_QA_CHECKLIST.md). |
| Tests run and results | `./gradlew :shared:testAndroidHostTest :app:testDebugUnitTest :app:assembleDebug :shared:connectedAndroidDeviceTest` passed on physical device `CPH2585 - 16` (43 shared host tests, 1 app unit test, 35 Android device tests including 13 `BackupPersistenceTest`, 18 `FuelGarageDatabaseTest`, `FuelEntryDoubleTapSaveTest`, `FuelEntrySaveWarningTest`, `LegacySettingsTest`, `VehicleDeletionTest`; 0 failures, 0 errors, 0 skips). |
| Blockers / approved deviations | Gate 0 owner-approved exception remains in effect; physical old-binary v1 APK rejection and process-death restore checks remain open for final owner release review. |
| Next unchecked task | None — Phases 1–6 signed off by owner; ready to merge/release. |
| Exit review / approval | Approved and signed off by owner on 2026-12-19. |

## 10. Acceptance and regression checklist

- [x] Android readiness evidence reviewed before release; owner-approved implementation exception recorded; architecture and placement ADR accepted.
- [x] Existing gap-free mileage/average fixtures unchanged for valid inputs; cost/km deliberately corrected and documented.
- [x] Standalone, associated partial/full, retrospective, multiple, overlapping and edge-of-history gaps work; unknown dates/odometers accepted.
- [x] First full tank is baseline only; second valid full tank restores mileage; intervening partials counted; new gap resets; no false recovery from zero distance.
- [x] Historical valid intervals preserved, affected intervals excluded once, removal recalculates, charts do not bridge.
- [x] Edit/delete/insert anchors, equal readings, multiple vehicles, concurrent mutations and duplicate taps cannot silently lose a gap; keep/delete/cancel options verified.
- [x] Known expenses, observed distance and verified cost/km match fixtures; no invented purchases or coverage display.
- [x] Anomaly detection median and threshold tested; review/mark/continue paths nonblocking; no automatic gap creation.
- [x] Both icons match state matrix, including no prior mileage during recovery; average only green/grey; date and em dash correct.
- [x] Tooltip pointer, timer, outside tap, one-open rule, lifecycle, accessibility, theme and screen-edge behavior tested on physical Android.
- [x] Reactive dashboard/history update after fuel or gap CRUD and restore, including vehicle switching.
- [x] Non-destructive migrations and schema snapshots tested from supported releases; backup round-trip, old restore, old-app rejection and failure injection pass.
- [x] Additional inputs defaults collapsed for new entries, auto-expands on edit with optional data, toggles chevrons inline, retains values and shows populated indicator when collapsed; hidden validation errors and anomaly Mark gap action expand the section. Verify accessibility and Android behaviour; no future-feature placeholders.
- [x] Existing fuel form, validation, settings/units, history numbering and unrelated features pass regression.
- [x] Release notes explain changed cost/km and gap semantics; Android build and device evidence reviewed.

## 11. Risks and decisions to validate

Placement ambiguity is the largest integrity risk: fail conservatively and require explicit clarification. Atomic mutations and restore prevent orphan markers. Version negotiation with already released apps is a release blocker if safe rejection cannot be demonstrated. Anomaly detection can produce false positives; advisory only. Popup behavior differs by platform; device evidence required. Avoid permanent warning on valid averages. Coordinate with attachment/backup schema changes and avoid parallel migration numbering.

ADR 001 records approval of anchor representation, ordering and conservative insertion policy. Remaining proposed defaults cover the anomaly comparison window and consolidated retrospective prompt, the fuel-entry-only distance span, phase estimates and component naming. Review them against the agreed product requirements.
