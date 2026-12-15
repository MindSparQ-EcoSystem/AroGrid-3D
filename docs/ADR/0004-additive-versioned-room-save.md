# ADR-004: Additive versioned Room save

- Status: Accepted
- Date: 2026-12-14

## Context
The app database is already versioned and contains simulator, offline-region, and GPS-history data. Game progress must not corrupt those rows.

## Decision
Migrate Room 4 → 5 by adding new game tables only: `game_profile`, `game_level_save`, `game_achievement`. Do not alter existing simulator table columns or semantics. `GameSave.kt` is a versioned DTO mapped by `RoomGameRepository.kt`.

## Consequences
- Explicit migration test must compare pre/post simulator row counts.
- Unknown future save fields default safely.
- Progress remains on-device and user-controlled.
