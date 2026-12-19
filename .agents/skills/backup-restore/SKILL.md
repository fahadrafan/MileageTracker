---
name: backup-restore
description: JSON and ZIP backups, restore, attachments, scheduling, retention and Drive. Use when implementing, debugging or reviewing these tasks in Fuel Garage.
---

# backup-restore

Read repository-root AGENTS.md and applicable approved requirements before work. If requirements conflict, stop and ask the owner; this skill does not override approval gates.

## Workflow

Read docs/backup-restore.md and docs/FUEL_GARAGE_2.0_ROADMAP.md; distinguish implemented formats from planned ones. Validate version, archive paths, size limits, checksums and references before mutation. Preserve legacy backups; stage files and settings, use transaction/rollback strategy, verify restore and upload before deleting retained copies. Handle offline retry, collisions and interrupted work; test corrupt archives and partial failures. Do not introduce mandatory cloud dependency.

## Completion

Report relevant skills used, affected files, verification commands and results, unresolved risks and applicable checklist updates. Never mark unverified work complete.
