# Backup and Restore

Fuel Garage exports and restores backups locally and offline. No account,
network connection, or Google Drive access is required.

## Backup ZIP (Android)

On Android, **Settings → Export Backup → Export Backup ZIP** creates one
portable archive named `fuel_garage_backup_yyyyMMddHHmm.zip` using the device's
local time. Exports in the same minute receive deterministic `_01`, `_02`, …
suffixes before `.zip`. The Android document picker creates a new document for
each export and never replaces an existing backup.

The ZIP contains exactly two files:

```text
fuel_garage_backup_202612201430.zip
├── backup.json
└── manifest.json
```

- `backup.json` is the existing versioned JSON payload (schema version 2,
  including refuelling gaps). The ZIP package format version is independent of
  the payload schema version.
- `manifest.json` records the package format version (1), an RFC 3339 UTC
  `createdAt`, the original local UTC offset (`createdAtOffset`), diagnostic
  `appVersion`/`platform`, the payload path/schema/length/SHA-256, `imageStatus`,
  the attachment inventory, and `entryCount`/`attachmentCount`. Workstream 1
  writes `imageStatus: "absent"`, an empty `attachments` list, and
  `attachmentCount: 0`.

SHA-256 digests detect accidental corruption and mismatched files. They are not
a digital signature and do not prove who created the archive.

### Archive limits

Validated while streaming, before any data is replaced:

| Limit | Maximum |
|---|---:|
| Compressed ZIP archive | 100 MiB |
| Uncompressed archive contents | 250 MiB |
| `backup.json` | 20 MiB |
| `manifest.json` | 1 MiB |
| ZIP entries | 1,000 |
| Compression ratio | 200× above a 1 MiB floor |

Archives with unexpected paths, path traversal, duplicate names, encrypted
entries, unsupported compression methods, checksum/length mismatches,
entry-count mismatches, unsupported package/payload versions, or image
inventory/state contradictions are rejected. Archives that reference image
attachments (`attachments/…`, `imageStatus: "included"`, non-empty attachment
inventory) are rejected by Workstream 1 because it cannot restore images.
Archives with `imageStatus: "excluded"` and no attachments are data-only and can
be restored.

## Legacy JSON

Standalone JSON backups remain restorable on Android and iOS. Version 1 backups
restore with no gaps; version 2 backups preserve gap details and placement.
Users on Android can import either a ZIP or a legacy JSON file; iOS keeps the
JSON import/export flow and CSV export.

## Restore safety

Export reads vehicles, fuel entries, refuelling gaps, and settings from one
database snapshot. Incomplete or failed exports are deleted rather than left
half-written, and previous backups are never overwritten.

Import reads the selected file, fully validates the archive (or legacy JSON)
and payload relationships, and then shows a confirmation with counts of what
will be restored. Restore re-applies the same odometer chronology rules used
when saving fuel entries: duplicate odometers or dates that decrease as the
odometer increases reject the backup before confirmation, while equal dates on
increasing odometers remain valid. On Android, the selected document is checked
against its declared size when available and read through a bounded stream
capped at the 100 MiB archive limit, so an oversized file is rejected without
being loaded into memory. Nothing is written before confirmation. When an
archive reports `imageStatus: "excluded"`, the warning is highlighted and
tapping Restore opens a second **Restore Without Images?** confirmation;
cancelling it returns to the first dialog with the validated backup still
staged and nothing written. Restore replaces existing fuel entries, vehicles,
refuelling gaps, and settings inside one Room transaction; a failed or
cancelled restore rolls back all four together and leaves the original data
unchanged. CSV files are viewing-only and cannot be restored.

## Platform notes

Android uses the existing document picker (Storage Access Framework) and
`java.util.zip` for the archive codec. The settings reader seeds Room settings
from the legacy `user_preferences` DataStore file the first time a Room
settings row is created; both platforms then read and write settings in Room,
and the settings keys/values are compatible with version 1 backups. iOS keeps
the existing JSON/CSV settings flows and reports ZIP backup as unavailable.
