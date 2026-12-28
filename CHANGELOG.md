# Changelog

## Unreleased

### Added

- Backup and restore backend with versioned JSON format.
- Local backup ZIP export and restore on Android (`fuel_garage_backup_yyyyMMddHHmm.zip`) with `backup.json`, `manifest.json`, SHA-256 integrity checks and archive size/entry/compression limits.
- Android and iOS restore legacy JSON v1 without gaps and preserve gap placement in v2.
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

- Split fuel-entry validation, photo drafts, saving and UPI handoff into separate helpers. Separated Settings dialogs and shared backup snapshot and restore conversion logic. See the [repository cleanup and troubleshooting guide](docs/REPOSITORY_CLEANUP.md) for the code map and regression tests.
- Android Settings export now offers Backup ZIP (recommended) and CSV; CSV remains view/analyze only and legacy JSON export remains on iOS.
- Restore validates the complete ZIP or legacy JSON before showing confirmation and replaces vehicles, fuel entries, gaps and settings in one Room transaction.
- Archives whose manifest reports `imageStatus: "excluded"` highlight the missing-images warning and require a second **Restore Without Images?** confirmation; cancelling it returns to the first confirmation without writing.
- Android exports require an empty, seekable destination. Failed writes attempt to return the opened file to its original empty state without deleting picker documents.
- Add Vehicle offers Petrol and Diesel. Edit Vehicle also keeps the original CNG or EV option for legacy vehicles.
- Settings option dialogs now use clean rows with checkmarks instead of radio buttons.
- Settings option dialogs now include row separators for clearer selection.
- Export flow now uses confirmation dialogs before creating files.
- CSV export is clearly described as view/analyze only, not restore-capable.

### Fixed

- Restore now enforces odometer chronology rules: duplicate odometers and dates that go backwards as odometer increases reject the backup before confirmation, while equal dates on increasing odometers remain valid.
- Each restore confirmation applies only its own validated backup, once. Earlier cancelled preparations cannot replace the preview.
- Android stages imports in private cache and removes temporary files after processing or on the next launch. ZIP imports are bounded at 100 MiB. Android and iOS enforce 20 MiB for standalone JSON.
- Highly compressible exports use stored ZIP entries when needed to satisfy the restore limit. Import validates the end record and central directory against local records, rejects links and special files, and parses the payload once.
- Backup exports created in the same minute no longer reuse a file name (`_01`, `_02`, … suffixes).

### Verification after PR #29 review

- On 24 December 2026, Gradle recorded 177 passing tests with no failures, errors or skips. The JVM suites passed 104 shared host tests and 1 app unit test. A CPH2585 running Android 16 passed 56 shared device tests and 16 app instrumentation tests.
- The device suite confirmed that a cancelled import cannot replace a newer preview. The controlled ViewModel check also blocked a second confirmation.
- The owner confirmed the debug build, installation and all 11 manual checks passed. See the [Workstream 1 results](docs/FUEL_GARAGE_2.0_ROADMAP.md#45-acceptance-criteria) for coverage and remaining device edge cases.
- Direct Kotlin compilation passed for the iOS simulator ARM64 library.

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
