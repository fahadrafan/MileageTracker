# Changelog

## Unreleased

### Added

- Backup and restore backend with versioned JSON format.
- Local backup ZIP export and restore on Android (`fuel_garage_backup_yyyyMMddHHmm.zip`) with `backup.json`, `manifest.json`, SHA-256 integrity checks and archive size/entry/compression limits.
- Legacy backup JSON import remains supported on Android and iOS; version 1 and 2 payloads restore with refuelling gaps preserved.
- Validated restore preview showing vehicle, fuel entry and gap counts before replacement.
- Android Storage Access Framework export/import flow.
- Backup JSON export for full app restore.
- CSV export for spreadsheet-friendly vehicle and fuel-entry data.
- Post-export sharing through Android share sheet.
- Import guidance explaining which backup files can be restored.
- Settings backup/export screen with backup and CSV choices.
- Fuel history empty state matching the vehicle empty state style.
- Dashboard recent-fills empty state.

### Changed

- Android Settings export now offers Backup ZIP (recommended) and CSV; CSV remains view/analyze only and legacy JSON export remains on iOS.
- Restore validates the complete ZIP or legacy JSON before showing confirmation and replaces vehicles, fuel entries, gaps and settings in one Room transaction.
- Archives whose manifest reports `imageStatus: "excluded"` highlight the missing-images warning and require a second **Restore Without Images?** confirmation; cancelling it returns to the first confirmation without writing.
- Incomplete exports are cleaned up instead of left half-written; previous backups are never overwritten.
- Settings option dialogs now use clean rows with checkmarks instead of radio buttons.
- Settings option dialogs now include row separators for clearer selection.
- Export flow now uses confirmation dialogs before creating files.
- CSV export is clearly described as view/analyze only, not restore-capable.

### Fixed

- Restore now enforces odometer chronology rules: duplicate odometers and dates that go backwards as odometer increases reject the backup before confirmation, while equal dates on increasing odometers remain valid.
- Android backup import now checks the document's declared size when available and reads through a bounded stream capped at the 100 MiB archive limit, so oversized files are rejected without being loaded into memory.
- Backup exports created in the same minute no longer reuse a file name (`_01`, `_02`, … suffixes).

### Verified

- `:app:compileDebugKotlin`
- `:app:testDebugUnitTest` — 1 test passes.
- `:shared:testAndroidHostTest` — 94 tests pass, including archive naming/DST collisions, manifest schema, checksum/length/entry-count checks, corrupt/duplicate/traversal/encrypted/unsupported entries, tampering, archive limits, chronology validation (duplicate odometers, backwards dates, equal dates, unsorted input) and bounded input reading (at-limit acceptance and oversize rejection without reading the rest).
- `:shared:connectedAndroidDeviceTest` — 55 tests pass, including ZIP round trip, legacy v1/v2 JSON restore, cancel-before-apply, rollback, and chronology rejection for legacy JSON and ZIP archives.
- `:app:connectedDebugAndroidTest` — 16 instrumentation tests pass.
- `:shared:compileAndroidDeviceTest`
- `:shared:compileKotlinIosSimulatorArm64`
- Physical Android phone (24 December 2026): exported a same-minute `_01` ZIP containing only `backup.json` and `manifest.json`; verified the excluded-images flow — highlighted warning, second **Restore Without Images?** confirmation, **Cancel** returns to the first dialog with data unchanged, **Restore Anyway** restores, and a normal ZIP shows only one confirmation.

## v0.1.0

### Added

- Vehicle management.
- Fuel entry system.
- Room database.
- Mileage calculation.
- Dashboard metrics.
- Fuel history.
- Edit and delete support for vehicles and fuel entries.
- Vehicle and odometer chronology validation.
- Settings for theme, distance unit, fuel unit, and currency.
