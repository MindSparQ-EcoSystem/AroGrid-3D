# Adventure Game Mode — Phase A implementation notes

Branch: `feature/adventure-phase-a`  
Status: implemented locally, not pushed and not committed.

## What landed

A pure Kotlin `:game` module was added so Adventure rules can be developed and tested without touching the existing Drone Simulation stack.

| File | Purpose |
| --- | --- |
| `game/build.gradle.kts` | JVM module, coroutines, JUnit, and `checkAdventureBoundary` guard |
| `game/src/main/kotlin/com/mindsparq/agame/model/GameModels.kt` | Local-meter world, checkpoint, collectible, player, and session snapshot models |
| `game/src/main/kotlin/com/mindsparq/agame/core/GameSessionEngine.kt` | Ordered checkpoints, trigger rules, one-shot pickups, tasks, score, lives, pause/resume |
| `game/src/main/kotlin/com/mindsparq/agame/core/GameEngine.kt` | Fixed-step session clock and replayable event flow |
| `game/src/main/kotlin/com/mindsparq/agame/world/TrainingValleyWorld.kt` | Deterministic original 5-checkpoint Training Valley layout |
| `game/src/test/kotlin/com/mindsparq/agame/core/GameSessionEngineTest.kt` | 8 Phase A rule tests |
| `app/build.gradle.kts` | Adds `implementation(project(":game"))` only; no simulator behavior changed |

## Implemented rules

- Checkpoints unlock strictly in order; only the current checkpoint can trigger.
- `GATE`/`FINAL` triggers on entering the radius.
- `LANDING` additionally requires speed at or below `maxSpeedMps`.
- `TASK`/`COMBAT` require `completeTask(taskId)` first.
- `COLLECTION` requires its listed collectible ids.
- `REPAIR` restores one life, capped at `maxLives`.
- Collectibles score once only; duplicate proximity is ignored.
- Score is accumulated automatically from pickups and checkpoint rewards.
- `applyDamage()` reduces lives; zero lives transitions to `DEFEAT`.
- All checkpoints completed transitions to `VICTORY`.
- `pause()` clears accumulated time; `resume()` continues without a catch-up burst.
- `TrainingValleyWorld.build(seed)` is deterministic: same seed, same level.

## Separation guarantees

`:game` uses only `GameVec2` local meters. It contains no `GeoPoint`, `Location`, `LocationManager`, MapLibre, `DronePhysicsEngine`, MAVLink, serial, or Bluetooth dependency. The Gradle `checkAdventureBoundary` task fails the build if that changes.

Room was **not** modified in Phase A. Existing simulator, offline-region, and GPS-history tables remain untouched.

## Verification

Run:

```bash
./gradlew :game:test :game:checkAdventureBoundary --offline
./gradlew :app:assembleDebug --offline
```

Expected: all game unit tests pass, boundary guard passes, and the existing app still assembles.

## Not yet done

Phase B/C UI work is intentionally out of this package:

- Compose Adventure mode entry from `MainActivity.kt`.
- Game HUD and Canvas renderer.
- Touch-stick adapter feeding `GameSessionEngine.updatePlayer()`.
- Visible gate/landing/collectible markers.
- Enemy AI and fictional combat.
- Room game-save tables and migration v5.
