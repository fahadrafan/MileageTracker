---
name: room-database
description: Room KMP schemas, DAO queries, migrations and transactions. Use when implementing, debugging or reviewing these tasks in Fuel Garage.
---

# room-database

Read repository-root AGENTS.md and applicable approved requirements before work. If requirements conflict, stop and ask the owner; this skill does not override approval gates.

## Workflow

Inspect current schema, exported schemas and migrations. Never use destructive migration for user data. Preserve IDs, foreign keys and vehicle isolation; validate odometer constraints. Never persist derived mileage, statistics or entry numbers. Test upgrades from supported versions and rollback/failure paths; coordinate database and attachment changes explicitly.

## Completion

Report relevant skills used, affected files, verification commands and results, unresolved risks and applicable checklist updates. Never mark unverified work complete.
