# Adventure Game Mode — Phase A implementation notes

Branch: `feature/adventure-phase-a`  
Status: implemented locally on the feature branch; not merged to `main`.

## What landed

A pure Kotlin `:game` module keeps Adventure rules testable without touching the existing Drone Simulation stack.

| File | Purpose |
| --- | --- |
| `game/build.gradle.kts` | JVM module, coroutines, JUnit, and `checkAdventureBoundary` guard |
| `game/src/main/kotlin/com/mindsparq/agame/model/GameModels.kt` | Local-meter world, checkpoint, collectible, player, altitude, landing phase, session snapshot |
| `game/src/main/kotlin/com/mindsparq/agame/core/GameSessionEngine.kt` | Ordered checkpoints, trigger rules, one-shot pickups, tasks, score, lives, pause/resume, authoritative landing evaluation |
| `game/src/main/kotlin/com/mindsparq/agame/core/GameClock.kt` | Fixed-step session clock |
| `game/src/main/kotlin/com/mindsparq/agame/physics/FlightPhysics.kt` | Pure smoothed XY + altitude integration with inertia and world clamps |
| `game/src/main/kotlin/com/mindsparq/agame/physics/LandingSequence.kt` | Landing state machine, touchdown validation, and guidance text |
| `game/src/main/kotlin/com/mindsparq/agame/world/TrainingValleyWorld.kt` | Deterministic original 5-checkpoint Training Valley layout |
| `game/src/test/kotlin/com/mindsparq/agame/**/*Test.kt` | Session rules, physics, landing sequence, clock and seeded random tests |
| `app/src/main/java/com/example/data/AeroGridDatabase.kt` | Explicit, non-destructive `MIGRATION_4_5` for `adventure_saves` |
| `app/src/test/java/com/example/data/AdventureMigrationTest.kt` | Robolectric migration safety tests (legacy data preserved, idempotent migration) |
| `app/src/main/java/com/example/viewmodel/AdventureViewModel.kt` | App adapter: input -> pure physics -> engine, save/restore, landing guidance |
| `app/src/main/java/com/example/ui/game/AdventureGameScreen.kt` | Compose HUD, projected Canvas scene, altitude and landing guidance |

## Implemented rules

- Checkpoints unlock strictly in order; only the current checkpoint can trigger.
- `GATE`/`FINAL` triggers on entering the radius.
- `LANDING` requires pad radius, horizontal speed, vertical speed and altitude thresholds from `LandingSequence`.
- `TASK`/`COMBAT` require `completeTask(taskId)` first.
- `COLLECTION` requires its listed collectible ids.
- `REPAIR` restores one life, capped at `maxLives`.
- Collectibles score once only; duplicate proximity is ignored.
- `applyDamage()` reduces lives; zero lives transitions to `DEFEAT`.
- All checkpoints completed transitions to `VICTORY`.
- `pause()` clears accumulated time; `resume()` continues without a catch-up burst.
- `TrainingValleyWorld.build(seed)` is deterministic: same seed, same level.
- Flight input is smoothed with acceleration/deceleration; altitude is clamped to `[0, 80]` m.

## Separation guarantees

`:game` uses only `GameVec2` local meters. It contains no `GeoPoint`, `Location`, `LocationManager`, MapLibre, `DronePhysicsEngine`, MAVLink, serial, or Bluetooth dependency. The Gradle `checkAdventureBoundary` task fails the build if that changes.

Room change is limited to adding `adventure_saves` in migration `4 -> 5`; existing simulator, offline-region, and GPS-history tables are preserved.

## Verification

```bash
./gradlew :game:test :game:checkAdventureBoundary --offline
./gradlew :app:testDebugUnitTest --offline
./gradlew :app:assembleDebug --offline
```

Expected: all unit tests pass, boundary guard passes, migration tests pass, and the existing app still assembles.

## Remaining work

See `docs/ADVENTURE_GAME_COMPLETE_IMPLEMENTATION_SPEC.md` for the full Phase B–J backlog. Highlights: pause/settings/victory UX polish, richer mission actions, power-ups, progression/unlocks, better 3D assets/audio, and device smoke/performance checks.
