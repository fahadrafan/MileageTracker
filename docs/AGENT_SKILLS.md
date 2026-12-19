# Fuel Garage agent skills

The canonical source is `.agents/skills/`. Current Codex, Antigravity and OpenCode versions support this shared location; no duplicated definitions or symlinks are needed. Open the repository root, enable workspace trust where required and restart/reload the client after pulling changes. Consult [Codex](https://developers.openai.com/codex/skills), [Antigravity](https://antigravity.google/docs/skills) and [OpenCode](https://opencode.ai/docs/skills/) for version-specific discovery and permissions.

## Routing

| Task | Skills |
| --- | --- |
| Shared architecture | kotlin-multiplatform |
| Compose changes | compose-material3, android-ui-ux |
| Database or migration | room-database, testing-and-regression |
| Mileage or refuelling gaps | fuel-garage-mileage-engine, testing-and-regression |
| Backup or restore | backup-restore, security-and-privacy, room-database |
| Camera, OCR, UPI, scheduling | android-platform-integration, security-and-privacy |
| Review or Copilot feedback | code-review, testing-and-regression |
| Build, PR, CI | github-ci-cd |
| Roadmap or phased delivery | roadmap-execution plus relevant technical skills |

## Verification per client

- [ ] Codex: list skills using /skills; explicitly select a relevant skill.
- [ ] Antigravity: check available workspace skills and select a relevant skill.
- [ ] OpenCode: ask for available skills and load a relevant skill using its skill tool.
- [ ] In each client, ask for a read-only mileage-gap review; verify it reports the mileage engine and regression skills, references approved plans, and does not edit files.

If discovery fails, read AGENTS.md and the matching canonical SKILL.md files directly. For older clients, use their documented local skill import mechanism or update the client; do not commit divergent copies. Edit canonical files only. These instructions guide agents but cannot guarantee compliance; review handoffs and test evidence.

No third-party skill scripts are installed. These are project-authored instructions.
