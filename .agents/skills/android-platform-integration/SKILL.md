---
name: android-platform-integration
description: Android WorkManager, camera, photo picker, OCR, UPI, permissions and native APIs. Use when implementing, debugging or reviewing these tasks in Fuel Garage.
---

# android-platform-integration

Read repository-root AGENTS.md and applicable approved requirements before work. If requirements conflict, stop and ask the owner; this skill does not override approval gates.

## Workflow

Read approved roadmap scope first. Use existing platform abstractions and Android source sets. Prefer system pickers and least privilege; handle cancellation, missing handlers, process death and offline conditions. For scheduled backups use persistent constrained work with idempotency; do not promise exact timing. OCR requires user review; UPI launch is not proof of payment. Keep iOS unchanged unless approved.

## Completion

Report relevant skills used, affected files, verification commands and results, unresolved risks and applicable checklist updates. Never mark unverified work complete.
