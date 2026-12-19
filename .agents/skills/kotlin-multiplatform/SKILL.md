---
name: kotlin-multiplatform
description: Kotlin, shared modules, coroutines, StateFlow, MVVM and platform boundaries. Use when implementing, debugging or reviewing these tasks in Fuel Garage.
---

# kotlin-multiplatform

Read repository-root AGENTS.md and applicable approved requirements before work. If requirements conflict, stop and ask the owner; this skill does not override approval gates.

## Workflow

Inspect shared/commonMain, androidMain, iosMain and AppContainer before editing. Keep UI presentation-only; use existing repository and ViewModel patterns. Prefer structured concurrency, immutable state and existing manual DI. Put Android-only APIs in Android source sets; use existing abstractions rather than introducing expect/actual unnecessarily. Preserve iOS behavior and check shared API compatibility. Avoid new dependencies without approval.

## Completion

Report relevant skills used, affected files, verification commands and results, unresolved risks and applicable checklist updates. Never mark unverified work complete.
