# ADR-002: Compose Canvas 2.5D for Adventure Alpha

- Status: Accepted
- Date: 2026-12-14

## Context
The repo already has Compose Canvas rendering through `Drone3DRenderer.kt` and `OfflinePerspectiveMapCanvas.kt`. A full engine migration would add build size, RAM/CPU cost, and migration risk before the game loop is validated.

## Decision
Adventure Alpha renders through a new `app/game/render/GameWorldRenderer.kt` using Compose Canvas and a stylized 2.5D projection. LibGDX or another 3D engine is deferred until a benchmark shows Canvas is insufficient.

## Consequences
- No mesh/scene graph in Alpha; entities are original procedural shapes/sprites.
- Reduced-quality mode can cap particles and entity draw calls without changing gameplay logic.
- Engine swap should replace only the renderer adapter, not `:game` rules.
