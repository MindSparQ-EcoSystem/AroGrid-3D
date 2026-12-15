# ADR-006: Local-only Adventure Alpha

- Status: Accepted
- Date: 2026-12-14

## Context
Accounts, cloud saves, leaderboards, and multiplayer add backend scope, privacy obligations, and network dependency. The project is offline-first and free/open-source.

## Decision
Adventure Alpha has no accounts, cloud save, leaderboards, or multiplayer. All progress is local via Room.

## Consequences
- Faster delivery and simpler tests.
- No backend or secrets in Alpha.
- Later online features require a separate opt-in ADR and privacy review.
