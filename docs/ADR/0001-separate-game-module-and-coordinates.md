# ADR-001: Separate game module and coordinate system

- Status: Accepted
- Date: 2026-12-14

## Context
AroGrid-3D already has a real GPS/MapLibre/DEM simulation stack. The proposed Adventure mode needs local-meter coordinates, fictional combat, and its own physics. Sharing mutable state or package boundaries risks hardware/GPS coupling.

## Decision
Create a pure Kotlin `:game` module. Game state uses `GameVec2(xMeters, yMeters)` and altitude in meters, never `GeoPoint`, `Location`, `LatLng`, or DEM samples.

## Consequences
- Game rules are JVM-testable without Android lifecycle.
- CI must guard against `:game` importing location, offline-map, MapLibre, or hardware packages.
- `DronePhysicsEngine` ideas may be reused, but its code/state is not imported.
