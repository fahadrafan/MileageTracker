# Backup and Restore

The shared `BackupAndRestoreManager` exports and restores version 1 JSON on
Android and iOS. The JSON contains vehicles, fuel entries and user settings.
Export reads all three from a single database snapshot.

Restore checks the version, vehicle and entry IDs, and fuel-entry references
before writing. It replaces existing entries, vehicles and settings in one
Room transaction. A failed write rolls back all three.

On Android, the app reads settings from the existing `user_preferences`
DataStore file when it first creates its Room settings row. Both platforms
then read and write settings in Room. The settings keys and serialized values
are compatible with earlier version 1 backups.

Android uses the existing document picker for JSON and CSV. The shared engine
accepts and returns strings so the iOS document picker can use the same engine
when it is added.
