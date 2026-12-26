# Backup and Restore

Fuel Garage exports and restores backups locally and offline. No account,
network connection, or Google Drive access is required.

## Backup ZIP (Android)

On Android, **Settings → Export Backup → Export Backup ZIP** creates one
portable archive named `fuel_garage_backup_yyyyMMddHHmm.zip` using the device's
local time. Exports in the same minute receive deterministic `_01`, `_02`, …
suffixes before `.zip`. Choose a new, empty document. If the provider cannot
confirm its size or provide seekable read/write access, choose another location.

The ZIP contains exactly two files:

```text
fuel_garage_backup_202612201430.zip
├── backup.json
└── manifest.json
```

- `backup.json` is the versioned JSON payload (currently schema version 3,
  including refuelling gaps, per-vehicle currency, `mileageUnit`, and
  unambiguous `US_GALLONS`/`IMPERIAL_GALLONS` preferences with canonical km,
  litres, and price-per-litre measurements). Version 1 and version 2 payloads
  remain readable. The ZIP package format version is independent of the payload
  schema version.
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

Exports use Deflate by default. If the result would exceed the compression
ratio limit, Fuel Garage stores both entries uncompressed in a standard ZIP
and rechecks the limits. The reader checks the end record, central directory,
local headers, file types and actual decompressed sizes. It rejects ZIP64,
multi-disk archives, links and special files.

Archives with unexpected paths, path traversal, duplicate names, encrypted
entries, unsupported compression methods, checksum/length mismatches,
entry-count mismatches, unsupported package/payload versions, or image
inventory/state contradictions are rejected. Archives that reference image
attachments (`attachments/…`, `imageStatus: "included"`, non-empty attachment
inventory) are rejected by Workstream 1 because it cannot restore images.
Archives with `imageStatus: "excluded"` and no attachments are data-only and can
be restored.

## Legacy JSON

Standalone JSON is limited to 20 MiB of UTF-8 on Android and iOS. Version 1
restores without gaps. Version 2 preserves gap details and placement. Version 3
adds explicit per-vehicle currency, `mileageUnit`, and unambiguous fuel unit
preferences with canonical measurements. iOS continues to load the selected
document as text before checking its size and parsing it. Android accepts both
standalone JSON and ZIP files.

## Restore safety

Export reads vehicles, fuel entries, refuelling gaps, and settings from one
database snapshot. On Android, the provider must report an empty destination.
Fuel Garage opens it without requesting truncation and rechecks the same
descriptor before writing. If a write fails, the app attempts to roll back
the partial write on that descriptor. It never deletes a user-selected URI.
An empty or partial document may remain after a provider failure or process exit.

Import reads the selected file, fully validates the archive (or legacy JSON)
and payload relationships, and then shows a confirmation with counts of what
will be restored. Restore re-applies the same odometer chronology rules used
when saving fuel entries: duplicate odometers or dates that decrease as the
odometer increases reject the backup before confirmation, while equal dates on
increasing odometers remain valid.

Android streams the selection to private cache storage, enforcing the 100 MiB
ZIP or 20 MiB JSON limit during copying even if the provider reports no size.
The app removes the staged file on success, failure or cancellation and clears
orphaned imports on the next launch. The ZIP payload is parsed once. Each
confirmation refers to its own validated records and can be applied only once.
Dismissing the first preview releases those records. No live data changes
before confirmation. When an
archive reports `imageStatus: "excluded"`, the warning is highlighted and
tapping Restore opens a second **Restore Without Images?** confirmation.
Cancelling it returns to the first dialog with the validated backup still
in memory and the database unchanged. Restore replaces existing fuel entries, vehicles,
refuelling gaps, and settings inside one Room transaction. A failure or cancellation before commit rolls back all four together. CSV files are viewing-only and cannot be restored.

## Platform notes

Android uses the existing document picker (Storage Access Framework) and
`java.util.zip` for the archive codec. The settings reader seeds Room settings
from the legacy `user_preferences` DataStore file the first time a Room
settings row is created; both platforms then read and write settings in Room,
and the settings keys/values are compatible with version 1 backups. iOS keeps
the existing JSON/CSV settings flows and reports ZIP backup as unavailable.
