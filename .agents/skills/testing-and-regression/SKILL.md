---
name: testing-and-regression
description: Unit, integration, UI, migration and regression tests. Use when implementing, debugging or reviewing these tasks in Fuel Garage.
---

# testing-and-regression

Read repository-root AGENTS.md and applicable approved requirements before work. If requirements conflict, stop and ask the owner; this skill does not override approval gates.

## Workflow

Reproduce bugs with a failing test where feasible. Cover normal, boundary, invalid and failure cases; use deterministic fixtures and avoid real user data. Run ./gradlew :app:testDebugUnitTest :shared:testAndroidHostTest and targeted tests as applicable; inspect current Gradle tasks before assuming availability. For shared changes assess iOS compatibility and run existing checks when available. Never claim unrun tests passed; report exact commands and blockers.

## Completion

Report relevant skills used, affected files, verification commands and results, unresolved risks and applicable checklist updates. Never mark unverified work complete.
