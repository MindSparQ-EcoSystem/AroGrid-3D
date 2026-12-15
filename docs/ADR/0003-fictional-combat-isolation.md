# ADR-003: Fictional combat isolation

- Status: Accepted
- Date: 2026-12-14

## Context
The game proposal includes projectiles, hits, shields, and enemy drones. AroGrid-3D also contains real drone simulation/navigation concepts. These must never be confused.

## Decision
`GameCombatController` emits only in-memory game events (`ProjectileFired`, `Hit`, `ShieldChanged`). There is no MAVLink, serial, Bluetooth, flight-controller, or real GPS path from game code. HUD copy labels combat as game-only/fictional.

## Consequences
- CI must fail if `:game` imports hardware/location packages.
- Combat tests are pure JVM tests over event streams.
- Real drone users cannot accidentally issue a game attack command.
