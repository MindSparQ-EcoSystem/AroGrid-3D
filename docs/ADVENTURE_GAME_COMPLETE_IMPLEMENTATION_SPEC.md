# AroGrid-3D Adventure Game — Complete Implementation Specification

Date: 2026-12-15  
Branch: `feature/adventure-phase-a` (feature branch only; do not merge to `main` without review)

## 1. Goal

Transform AroGrid-3D into a **3D Drone Adventure Game** while keeping the existing **Drone Simulation** intact.

Core experience:
- Explore a 3D world (local game coordinates only).
- Complete ordered checkpoint missions (Gate / Landing / Task / Collection / Combat).
- Collect items for score/rewards.
- Complete missions with clear HUD guidance.
- Progression/save locally.

## 2. Non-Negotiable Constraints

- Do **not** break existing Drone Simulation flow.
- Adventure mode must stay separate from real GPS/MapLibre/simulator/flight-controller hardware APIs.
- `:game` core remains pure Kotlin/JVM (no Android/GPS/MapLibre/hardware imports). Enforced by `:game:checkAdventureBoundary`.
- No heavy game engine for first playable iterations.
- No destructive migration for existing simulator data.

## 3. Current Code Audit (evidence-based)

### Implemented (present in code)

- **Mode separation:** `MainActivity` has `SIMULATION` / `ADVENTURE` entry and renders `AdventureGameScreen` separately.
- **Pure game core (`:game`)**: `GameModels.kt`, `GameSessionEngine.kt`, `TrainingValleyWorld.kt`.
  - Ordered checkpoints, one-time collectibles, task gate, score/lives, pause/resume, victory/defeat.
  - Basic enemies (patrol/chase), collision damage, projectile fire/hit/HP/defeat.
  - Local meter coordinates (`GameVec2`), deterministic world seed.
- **App adapter/UI:** `AdventureViewModel.kt`, `AdventureGameScreen.kt`.
  - 3D-perspective projected Canvas scene (not MapLibre, not simulator renderer).
  - Checkpoint markers, collectibles, enemies, projectiles, player marker.
  - Joystick movement, Start/Pause/Resume/Reset, context-aware Fire/Task action.
- **Persistence:** `AdventureSaveEntity` (`adventure_saves`) + DAO/repo + DB migration `4 -> 5` (`MIGRATION_4_5`).
- **Tests:**
  - `game/src/test/.../GameSessionEngineTest.kt` covers checkpoints, landing speed rule, task gate, collectibles, lives/defeat, enemy collision, projectile defeat.
  - `app/src/test/.../AdventureModeUiTest.kt` Robolectric Compose smoke test for Adventure screen.
  - `app/src/test/.../AdventureMigrationTest.kt` verifies migration `4 -> 5` preserves legacy data.
  - `:game:checkAdventureBoundary` passes.

### Partial / Prototype

- 3D is a **3D-projected Canvas prototype**, not a full 3D engine/model pipeline.
- Landing uses a pure `LandingSequence` state machine (approach/align/hover/descend/touchdown/landed) with radius + horizontal speed + vertical speed + altitude validation.
- 3-axis flight uses pure `FlightPhysics` with smoothed acceleration/deceleration and world/altitude clamps.
- Combat is basic (projectile + collision), not full combat/AI/boss.
- HUD is simplified but still prototype-level; no full pause/settings/garage/mission-select flow.
- Save stores core session fields but not full power-up/enemy runtime nuances beyond restore-safe defaults.

### Missing (planned)

- ~~Real landing state machine and vertical altitude control.~~ Implemented in `game/physics`.
- Context-aware minimal HUD with pause menu/settings/restart/exit structure.
- Full mission system (task types validated by gameplay actions, not only button press).
- Collectible/power-up managers with timed effects (boost/shield/magnet/repair).
- Progression (XP/coins/unlocks/garage/profile).
- More worlds/levels and level selection.
- Better 3D assets/audio/VFX/perf tuning.
- Migration tests and instrumented UI tests on device CI/manual matrix.

## 4. Target Architecture

```text
app/
  ui/game/          Adventure UI (Compose) + renderer adapter
  viewmodel/        AdventureViewModel (input adapter/state bridge only)
  data/             Room entities/dao/repo/migrations (sim + adventure separated)
game/ (pure Kotlin)
  core/             session/rules/tick/events
  model/            world/checkpoint/collectible/enemy/player/projectile/save models
  world/            level definitions (seeded)
  physics/          FlightPhysics + LandingSequence (pure, no Android deps)
  checkpoint/      checkpoint evaluators (next)
  collectible/      pickup/powerup managers (next)
  mission/          mission objectives (next)
  enemy/           enemy behaviors/combat (next)
  progression/      XP/coins/unlocks (next)
  save/             snapshot mapping (next)
```

Rules:
- ViewModel maps input -> engine commands.
- Engine owns game rules/state transitions.
- Renderer draws immutable snapshots.
- No Android types in `:game`.

## 5. Phase Plan (A -> J)

### Phase A — Audit & Cleanup (in progress)
- [x] Audit existing code and keep simulation/adventure separated.
- [x] Remove tracked `game/build` artifacts from git; keep `game/build/` ignored.
- [x] Replace destructive DB migration with explicit `MIGRATION_4_5` for `adventure_saves`.
- [x] Keep boundary check (`:game:checkAdventureBoundary`).
- [x] Add migration/unit tests for DB migration safety (Robolectric `AdventureMigrationTest`).
- [x] Update old phase docs to match actual code.

### Phase B — Professional UI/UX
- [x] Context-aware controls started (Fire shown only when relevant; guidance text by checkpoint type).
- [x] Minimal HUD (top status + objective; bottom joystick + max 2-3 contextual actions).
- [ ] Pause menu (Resume/Restart/Settings/Exit).
- [ ] Victory/Defeat screens with rewards summary.
- [ ] Responsive portrait/landscape + 44dp touch targets/accessibility pass.

### Phase C — Drone Movement & Physics
- [x] 3-axis control (XY + altitude), smooth accel/decel/inertia.
- [x] Hover stabilization / brake (smoothed neutral input coasts to a stop).
- [x] Frame-rate independent movement; [ ] camera follow polish.

### Phase D — Checkpoint & Landing
- [x] Ordered checkpoint trigger rules in core.
- [x] Real landing flow: APPROACH -> ALIGN -> HOVER -> DESCEND -> TOUCHDOWN -> LANDED.
- [x] Landing validation: radius + horizontal speed + vertical speed + altitude.
- [x] Landing guidance UI (phase, altitude, vertical speed).

### Phase E — Collectibles & Rewards
- [x] Basic collectible pickup/score (one-time).
- [ ] Separate CollectibleManager / PowerUpManager.
- [ ] Timed effects (boost/shield/magnet/repair) with cooldowns.

### Phase F — Mission & World System
- [x] Training Valley seeded level prototype.
- [ ] Mission objective engine by action type (not button-only task completion).
- [ ] Level selection/progression.

### Phase G — Enemy & Boss
- [x] Basic patrol/chase + projectile hit.
- [ ] Enemy damage model polish, dodge/shield interactions.
- [ ] Boss/mini-boss.

### Phase H — Progression & Save
- [x] Local session save/restore (Room).
- [ ] Player profile, XP, coins, upgrades, unlocks, achievements.
- [ ] Safe schema migrations for future versions.

### Phase I — Visual Quality & Audio
- [ ] Improved 3D visuals/assets/particles.
- [ ] Audio cues/music.
- [ ] Low-quality/perf mode.

### Phase J — QA, Performance & Release
- [x] JVM unit tests + boundary check + Robolectric UI smoke test.
- [x] Debug APK builds.
- [ ] Device smoke checklist automated where possible.
- [ ] Performance/battery profiling and release hardening.

## 6. Alpha Acceptance (Training Valley)

Alpha is done when one level is fully playable end-to-end:
1. Start mission.
2. Pass gate.
3. Collect required items.
4. Complete real landing challenge.
5. Complete task station via gameplay action.
6. Avoid/handle enemy threat.
7. Reach final gate and get rewards.
8. Save/restore works after restart.
9. Existing Drone Simulation still works.

## 7. Immediate Next Implementation Steps

1. [x] Add altitude (`z`) + vertical control + landing state machine in `:game` (with tests).
2. [x] Update ViewModel/UI for altitude/landing guidance and context-aware actions.
3. [x] Add Room migration test for `4->5`.
4. [x] Run full JVM/Robolectric tests + debug APK build. [ ] Install/smoke on device.
5. [ ] Open PR from `feature/adventure-phase-a` after review.
