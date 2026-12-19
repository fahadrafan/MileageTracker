---
name: fuel-garage-mileage-engine
description: Mileage calculations, full-tank cycles, missing fuel, odometer chronology and statistics. Use when implementing, debugging or reviewing these tasks in Fuel Garage.
---

# fuel-garage-mileage-engine

Read repository-root AGENTS.md and applicable approved requirements before work. If requirements conflict, stop and ask the owner; this skill does not override approval gates.

## Workflow

Read docs/REFUELLING_GAP_IMPLEMENTATION_PLAN.md and docs/REFUELLING_GAP_QA_CHECKLIST.md. Locate MileageCalculator.kt and keep it the sole calculation authority. Use odometer order, not date; preserve duplicate validation and insertion warnings. Never persist derived values. Follow approved verified/estimated and gap recovery rules; test first fill, partial/full cycles, edits, deletes, gaps, zero/invalid quantities and vehicle isolation. Do not invent missing fuel or verified results.

## Completion

Report relevant skills used, affected files, verification commands and results, unresolved risks and applicable checklist updates. Never mark unverified work complete.
