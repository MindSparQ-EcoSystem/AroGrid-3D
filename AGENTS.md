# MindSparQ DevOS — Agent Instructions

## Before working
1. Read this file, README.md, PROJECT_STATE.md, DECISIONS.md and TASKS.md.
2. Inspect the existing architecture and actual source code.
3. Start with a read-only audit before modifying unfamiliar systems.
4. Separate verified facts, assumptions, hypotheses and recommendations.

## Engineering rules
- Preserve existing functionality and architecture.
- Never rewrite a project unnecessarily.
- Make small, testable changes.
- Never invent features, test results or deployment status.
- Never commit credentials, API keys, private data or populated .env files.
- Use environment variables and safe example placeholders.
- Verify tests, builds, lint and type checks before reporting success.
- Consider accessibility, security, privacy, performance and localization.
- Maintain compatibility unless a breaking change is approved.

## Approval boundaries
Explicit approval is required before:
- Production deployment.
- Publishing releases.
- Merging pull requests.
- Deleting or migrating production data.
- Changing DNS, billing or paid services.
- Destructive operations or major architecture changes.

## Cross-agent continuity
Update PROJECT_STATE.md, DECISIONS.md and TASKS.md after meaningful work.

Master Skills Library:
https://github.com/MindSparQ-EcoSystem/MindSparQ_AI_Developer_Skills_Package

Read the existing project documentation before choosing a technology.
