# ADR-005: Deterministic seeded level generation

- Status: Accepted
- Date: 2026-12-14

## Context
Checkpoint, collectible, and enemy placement must be reproducible for tests, fair scoring, and later daily challenges.

## Decision
Level layouts derive from `SeededRandom(levelSeed)`. No unseeded RNG in `:game` gameplay logic.

## Consequences
- Replays with the same seed are identical.
- Tests can assert exact spawn counts and ordering.
- Daily/random modes later are seed-policy changes, not engine changes.
