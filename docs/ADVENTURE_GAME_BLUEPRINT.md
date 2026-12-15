# AroGrid-3D — Drone Adventure Game Mode Blueprint

> Status: **Design / pre-implementation**  
> Scope: file-level implementation plan for Phase A–J  
> Rule: **Simulation and Adventure are separate modes.** Nothing in Adventure may command real drone hardware, MAVLink, or the phone’s live GPS/telemetry path.

---

## १. संक्षेप (Nepali summary)

AroGrid-3D लाई केवल real-world drone simulator नराखेर **3D Simulation + Adventure + Mission + Combat** मिश्रित प्लेटफर्म बनाउने लक्ष्य हो। पहिलो खेल्न मिल्ने संस्करण **Adventure Alpha** हुनेछ: एउटा training valley, ५ checkpoints, ३ collectibles, २ enemy types, fictional energy projectile, shield/dodge, mini-boss, score/XP र local save।

यो Blueprint ले अहिलेको Kotlin/Compose/Room/MapLibre आर्किटेक्चरलाई नबिगारी नयाँ `:game` module कसरी जोड्ने भन्ने ठोस फाइल-स्तर योजना दिन्छ।

---

## 2. Concept brief

### One paragraph
The player flies a customizable drone through original, seeded 3D mission worlds. Each level is a short arcade challenge: pass ordered checkpoints, complete station tasks, collect rewards, survive or defeat AI enemy drones with clearly fictional energy projectiles, and finish a boss mission. Progress is saved locally. The experience is intentionally separate from the existing realistic simulator and real-device navigation stack.

### Explicit requirements (from the proposal)
- Checkpoints: navigation gates, landing points, task stations, collection points, combat zones, repair stations, bonus checkpoints, final gate.
- Collectibles/power-ups with duration, cooldown, HUD countdown, and one-time pickup semantics.
- Enemy drones with multiple AI states, including boss multi-phase mission.
- Fictional game combat only: target lock, energy projectile, hit detection, shield, dodge, cooldown, score/combo, victory/defeat.
- Drone classes and upgrades: Explorer, Speedster, Defender, Collector, Combat, Heavy.
- Five world themes; Nepal-inspired geography allowed as inspiration but not shared with real GPS/DEM mode.
- Local save with Room; XP, coins, unlocks, achievements.
- Separate Simulation and Adventure modes; no hardware coupling.
- First playable target: one complete level (Adventure Alpha).

### Assumptions (not blocking)
- Single-player, offline-first, no accounts, no leaderboards in Alpha.
- Touch controls on Android phone/tablet are the primary input.
- Rendering for Alpha stays in Compose Canvas as a stylized 2.5D projection; a full engine migration is deferred until a benchmark proves it necessary.
- Assets for Alpha are original procedural shapes/generated art with a provenance record; no art from the linked commercial games is copied.
- Game worlds use local coordinates in meters, not latitude/longitude.

---

## 3. Player value and core loop

### Pillars
1. **Flight first** — controls must feel smooth, readable, and skill-based.
2. **Clear objectives** — the next checkpoint, timer, and reward are always obvious.
3. **Separate fantasy** — arcade combat is clearly game-only and never implies real weapon behavior.
4. **Local ownership** — progress stays on-device; no cloud dependency.

### Core loop (6 steps)
1. Launch Adventure Level from Game Home.
2. Fly through an ordered checkpoint chain.
3. Complete checkpoint task (gate, landing, collection, combat, repair, bonus).
4. Collect rewards and manage energy/shield/power-ups while avoiding or defeating enemies.
5. Clear the boss/final gate.
6. Bank score/XP/coins, unlock upgrades, replay for time/score.

---

## 4. Mode separation contract (non-negotiable)

| Concern | Simulation / Navigation | Adventure Game |
| --- | --- | --- |
| Position source | Real GPS / `LocationManager` / telemetry | Local `GameVec2` world meters |
| Physics | `DronePhysicsEngine` flight model | `GameFlightPhysics` fixed-step arcade model |
| Combat | Not present | `GameCombatController`, fictional only |
| Enemies | Not present | AI-controlled game objects |
| Power-ups | Not present | Game-only timed effects |
| Health | Hardware/battery-style status | `GameHealth` state |
| Checkpoints | Flight waypoints / rings | Game triggers with objectives |
| Persistence | Flight logs / offline regions / GPS history | Versioned game save tables |
| Map | MapLibre + DEM + offline regions | Full-screen game Canvas |

### Hard dependency boundary
The `:game` module **must not import**:
- `com.example.location.*`
- `com.example.data.offline.*`
- `com.example.ui.map.MapLibreDroneViewport`
- `com.example.engine.DronePhysicsEngine`
- any MAVLink/flight-controller/serial/Bluetooth class, now or later.

Add a CI check that fails if the `:game` source tree references those packages.

---

## 5. Existing repository map and reuse decisions

### Existing code to reuse as reference, not couple to
| Existing file | What it gives us | Decision |
| --- | --- | --- |
| `app/src/main/java/com/example/engine/DroneModels.kt` | `GeoPoint`, `JoystickInput`, `CameraFollowMode`, `FlightState`, checkpoint game models | Reuse concepts and naming style; define game-local equivalents in `:game`. Do not share mutable state. |
| `app/src/main/java/com/example/engine/DronePhysicsEngine.kt` | dt-independent smoothing, flight states, guided landing, ring/checkpoint trigger patterns | Study for feel; implement separate `GameFlightPhysics` with local coordinates. |
| `app/src/main/java/com/example/ui/map/Drone3DRenderer.kt` | Compose Canvas projection, projected drone, rings, trail, FPV HUD | Reuse as a visual reference and possibly extract pure drawing helpers; do not overload it with game state. |
| `app/src/main/java/com/example/ui/map/OfflinePerspectiveMapCanvas.kt` | Slippy-map projection, camera tilt/bearing, touch gestures | Reuse camera math ideas; Adventure uses its own local-meter projection. |
| `app/src/main/java/com/example/ui/hud/DualJoysticks.kt` / `Mode2DualJoysticks` | Touch stick handling and drawing | Adapt gesture inputs through `GameInputMapper`; keep simulator sticks unchanged. |
| `app/src/main/java/com/example/viewmodel/FlightViewModel.kt` | Flow-based UI state, sheet/mode switching, transient banners | Mirror the pattern in a separate `GameViewModel`; do not store game state in `FlightUiState`. |
| `app/src/main/java/com/example/MainActivity.kt` | Compose entry, permissions, top-level screen wiring | Add a top-level App Mode switch; keep existing cockpit screen intact. |
| `app/src/main/java/com/example/data/AeroGridDatabase.kt` / `DroneDao.kt` / `DroneEntities.kt` | Room version 4 and migration patterns | Add new game entities via an additive migration to version 5; never repurpose simulator tables. |

### Why a separate Gradle module
- Game rules become JVM-testable without Robolectric or Android lifecycle.
- Prevents accidental imports of GPS/MapLibre/hardware classes.
- Lets simulator and game evolve independently.
- CI can run `:game:test` fast.

---

## 6. Proposed repository layout

```text
AroGrid-3D/
├── settings.gradle.kts                  # add include(":game")
├── game/                                # NEW pure Kotlin module
│   ├── build.gradle.kts
│   └── src/
│       ├── main/kotlin/com/mindsparq/agame/
│       │   ├── core/
│       │   │   ├── GameEngine.kt             # fixed-step tick, state machine
│       │   │   ├── GameSession.kt            # active level, run score, timer
│       │   │   ├── GameState.kt              # RUNNING/PAUSED/VICTORY/DEFEAT
│       │   │   ├── GameEvent.kt              # sealed events for UI/audio/save
│       │   │   ├── GameClock.kt              # dt provider
│       │   │   └── SeededRandom.kt           # deterministic level layout
│       │   ├── world/
│       │   │   ├── WorldDefinition.kt
│       │   │   ├── LevelDefinition.kt
│       │   │   ├── WorldManager.kt
│       │   │   ├── EnvironmentManager.kt     # wind, weather, reduced-quality flag
│       │   │   └── GameVec2.kt               # local meters
│       │   ├── drone/
│       │   │   ├── PlayerDrone.kt
│       │   │   ├── DroneController.kt
│       │   │   ├── GameFlightPhysics.kt
│       │   │   ├── DroneClass.kt
│       │   │   └── DroneStats.kt
│       │   ├── mission/
│       │   │   ├── MissionEngine.kt
│       │   │   ├── MissionDefinition.kt
│       │   │   ├── ObjectiveTracker.kt
│       │   │   └── RewardManager.kt
│       │   ├── checkpoint/
│       │   │   ├── CheckpointManager.kt
│       │   │   ├── CheckpointTrigger.kt      # radius + altitude band + one-shot
│       │   │   ├── CheckpointType.kt
│       │   │   └── TaskStation.kt
│       │   ├── collectible/
│       │   │   ├── CollectibleManager.kt
│       │   │   ├── PowerUpManager.kt
│       │   │   ├── PowerUpEffect.kt
│       │   │   └── InventoryManager.kt
│       │   ├── enemy/
│       │   │   ├── EnemyDrone.kt
│       │   │   ├── EnemyAI.kt
│       │   │   ├── EnemyState.kt
│       │   │   └── BossController.kt
│       │   ├── combat/
│       │   │   ├── GameCombatController.kt  # fictional only
│       │   │   ├── ProjectileSystem.kt
│       │   │   ├── HitDetection.kt
│       │   │   ├── ShieldSystem.kt
│       │   │   └── CooldownManager.kt
│       │   ├── progression/
│       │   │   ├── PlayerProfile.kt
│       │   │   ├── XPManager.kt
│       │   │   ├── UpgradeManager.kt
│       │   │   └── AchievementManager.kt
│       │   ├── input/
│       │   │   └── GameInput.kt
│       │   └── data/
│       │       ├── GameSave.kt               # versioned snapshot
│       │       ├── GameRepository.kt         # interface
│       │       └── GameEventBus.kt           # Kotlin Flow / shared flow
│       └── test/kotlin/com/mindsparq/agame/  # pure JVM unit tests
│
├── app/
│   ├── src/main/java/com/example/
│   │   ├── game/                        # NEW Android/Compose adapter layer
│   │   │   ├── AdventureApp.kt           # root composable for game mode
│   │   │   ├── GameViewModel.kt          # UI state <-> GameEngine bridge
│   │   │   ├── GameInputMapper.kt        # Compose sticks/buttons -> GameInput
│   │   │   ├── ui/GameHud.kt
│   │   │   ├── ui/MissionPanel.kt
│   │   │   ├── ui/PauseMenu.kt
│   │   │   ├── ui/VictoryDefeatScreen.kt
│   │   │   ├── ui/GameHomeScreen.kt
│   │   │   ├── ui/WorldSelectScreen.kt
│   │   │   ├── ui/LevelSelectScreen.kt
│   │   │   ├── ui/GarageScreen.kt
│   │   │   ├── ui/MissionBriefingScreen.kt
│   │   │   ├── ui/UpgradeShopScreen.kt
│   │   │   ├── ui/AchievementScreen.kt
│   │   │   └── render/GameWorldRenderer.kt # Compose Canvas adapter
│   │   ├── data/game/                   # NEW Room implementation of :game data
│   │   │   ├── GameSaveEntity.kt
│   │   │   ├── GameProgressDao.kt
│   │   │   └── RoomGameRepository.kt
│   │   ├── MainActivity.kt              # MODIFY: AppMode switch only
│   │   └── data/AeroGridDatabase.kt     # MODIFY: version 5 + game entities/DAO
│   └── build.gradle.kts                 # MODIFY: implementation(project(":game"))
│
└── docs/
    ├── ADVENTURE_GAME_BLUEPRINT.md      # this file
    └── ADR/                             # architecture decision records
```

---

## 7. Data and state model

### Game world coordinates
- `GameVec2(xMeters, yMeters)` + `altitudeMeters`.
- Local north/up is `+y`; local east/right is `+x` (document it in `GameVec2.kt`).
- Screen projection is a renderer concern, never stored in game state.
- No `GeoPoint`, `LatLng`, `Location`, or DEM sample inside `:game`.

### Core state (owned by `GameEngine`)
```kotlin
data class GameSnapshot(
    val session: GameSession,
    val player: PlayerDrone,
    val checkpoints: List<CheckpointRuntime>,
    val collectibles: List<CollectibleRuntime>,
    val enemies: List<EnemyRuntime>,
    val projectiles: List<ProjectileRuntime>,
    val activePowerUps: List<ActivePowerUp>,
    val mission: MissionRuntime,
    val score: Int,
    val combo: Int,
    val state: GameState
)
```
UI receives snapshots via `StateFlow<GameSnapshot>` from `GameViewModel`. UI sends intents only: `GameIntent.Start`, `Pause`, `Resume`, `Input(GameInput)`, `Fire`, `Shield`, `Boost`, `Dodge`, `Lock(targetId)`.

### Fixed timestep
- `GameEngine.tick(dtMs)` accumulates dt and steps at 60 Hz (configurable in `GameClock`).
- Renderer interpolates between previous and current snapshot for smoothness.
- Pause clears accumulated time; background lifecycle calls `Pause` and saves.

### Save schema
Room v5 adds additive tables only:
- `game_profile` — selected drone class, coins, total XP, unlocked levels.
- `game_level_save` — level id, best score, best timeMs, completed, bossDefeated.
- `game_achievement` — id, unlockedAt.
- Existing simulator tables keep their current columns and semantics.

`GameSave.kt` in `:game` is a versioned DTO (`schemaVersion = 1`). `RoomGameRepository.kt` maps entities to/from it. Unknown future fields are ignored with explicit defaults.

---

## 8. Feature matrix and priorities

| ID | Feature | Priority | Module/file owner | Complexity |
| --- | --- | --- | --- | --- |
| A1 | Mode switch Simulation ↔ Adventure | P0 | `app/game/AdventureApp.kt`, `MainActivity.kt` | S |
| A2 | Pause/resume/background-safe state | P0 | `core/GameEngine.kt`, `GameViewModel.kt` | S |
| A3 | Seeded run generation | P0 | `core/SeededRandom.kt`, `world/LevelDefinition.kt` | S |
| B1 | Touch sticks → game input | P0 | `input/GameInput.kt`, `GameInputMapper.kt` | M |
| B2 | Local-meter flight physics + camera | P0 | `drone/GameFlightPhysics.kt`, `render/GameWorldRenderer.kt` | M |
| C1 | Ordered checkpoints, one-shot triggers | P0 | `checkpoint/CheckpointManager.kt` | M |
| C2 | Gate / landing / task / repair tasks | P1 | `checkpoint/TaskStation.kt`, `mission/ObjectiveTracker.kt` | M |
| D1 | Fruits/energy/crystals pickup once | P0 | `collectible/CollectibleManager.kt` | S |
| D2 | Timed power-ups + HUD countdown | P1 | `collectible/PowerUpManager.kt`, `ui/GameHud.kt` | M |
| E1 | Scout/Patrol/Chase AI states | P0 | `enemy/EnemyAI.kt` | M |
| E2 | Guard/Swarm/Elite + boss phases | P1 | `enemy/BossController.kt` | L |
| F1 | Fictional projectile + hit/cooldown | P0 | `combat/GameCombatController.kt` | M |
| F2 | Shield + dodge + energy management | P1 | `combat/ShieldSystem.kt`, `GameInput.kt` | M |
| G1 | Mission chain + boss unlock | P1 | `mission/MissionEngine.kt` | M |
| H1 | XP/coins/upgrades/local save | P0 | `progression/*`, `data/game/*` | M |
| I1 | HUD, menus, victory/defeat | P0 | `app/game/ui/*` | M |
| I2 | Audio manager + effects | P2 | `app/game/audio/*` | M |
| J1 | Tests, CI, reduced-quality mode | P0 | `game/src/test`, CI config | M |

P0 = Adventure Alpha vertical slice. P1 = after validation. P2 = stretch.

---

## 9. Phase plan mapped to files

### Phase A — Game foundation
**Deliverables**
- `:game` module compiles independently.
- `AppMode.SIMULATION / ADVENTURE` switch in `MainActivity.kt`.
- `GameEngine`, `GameSession`, `GameState`, `GameEvent`, `SeededRandom`.
- `GameViewModel` with `StateFlow<GameSnapshot>`.
- Pause/resume on lifecycle and back gesture.

**Acceptance**
- Switching modes does not mutate `FlightViewModel` state.
- `GameEngine.tick()` is deterministic for a fixed seed and dt sequence.
- Pause stops ticks; resume continues without dt spike.

**Tests**: `GameEngineTest.kt`, `GameSessionTest.kt`.

### Phase B — Drone controller and camera
**Deliverables**
- `GameInput`, `GameInputMapper`, `GameFlightPhysics`, `PlayerDrone`, `DroneStats`.
- `GameWorldRenderer.kt` draws a stable follow-camera 2.5D scene.
- Touch sticks and boost/dodge buttons.

**Acceptance**
- 60 Hz step is frame-rate independent.
- Camera follows with damping and no jitter on 30/60/120 fps.
- No real GPS/telemetry import in `:game`.

**Tests**: `GameFlightPhysicsTest.kt`, `GameInputMapperTest.kt`.

### Phase C — World and checkpoints
**Deliverables**
- `WorldDefinition`, `LevelDefinition` for Training Valley.
- `CheckpointManager`, `CheckpointTrigger`, `CheckpointType`.
- 5 seeded checkpoints with ordered unlock.

**Acceptance**
- Checkpoint fires once only.
- Next checkpoint stays locked until current objective completes.
- Landing checkpoint requires low vertical speed and inside pad radius.

**Tests**: `CheckpointManagerTest.kt`.

### Phase D — Collectibles
**Deliverables**
- Apple, Golden Fruit, Energy Crystal, Blue Orb, Lightning, Repair Kit, Magnet, Star.
- `CollectibleManager`, `PowerUpManager`, `InventoryManager`.

**Acceptance**
- Pickup updates score/inventory exactly once.
- Power-up expires and HUD countdown reaches zero.
- Max concurrent power-ups enforced.

**Tests**: `CollectibleManagerTest.kt`, `PowerUpManagerTest.kt`.

### Phase E — Enemy AI
**Deliverables**
- `EnemyDrone`, `EnemyState`, `EnemyAI` with IDLE/PATROL/DETECT/CHASE/ATTACK/EVADE/RETREAT/DESTROYED.
- Scout and Chase enemies for Alpha.

**Acceptance**
- All Alpha states reachable in tests.
- Patrol stays inside authored route bounds.
- Retreat triggers below health threshold.

**Tests**: `EnemyAiStateTest.kt`.

### Phase F — Game combat
**Deliverables**
- `GameCombatController`, `ProjectileSystem`, `HitDetection`, `ShieldSystem`, `CooldownManager`.
- Target lock indicator and fictional energy projectile only.

**Acceptance**
- Cooldown prevents spam fire.
- Projectile hit reduces enemy health once.
- Shield absorbs damage and expires.
- `:game` has zero imports from hardware/location packages (CI grep test).

**Tests**: `GameCombatControllerTest.kt`, `NoHardwareDependencyTest.kt`.

### Phase G — Missions and boss
**Deliverables**
- `MissionEngine`, `ObjectiveTracker`, `RewardManager`, `BossController`.
- Mini-boss with two phases for Alpha.

**Acceptance**
- Mission progress survives pause/resume and app background.
- Boss defeat unlocks final gate and victory screen.

**Tests**: `MissionEngineTest.kt`, `BossControllerTest.kt`.

### Phase H — Progression
**Deliverables**
- `PlayerProfile`, `XPManager`, `UpgradeManager`, `AchievementManager`.
- Room v5 game tables and `RoomGameRepository`.

**Acceptance**
- XP/coins match event log exactly.
- Upgrade changes game stats only.
- Migration v4→v5 keeps all simulator rows intact.

**Tests**: `XpManagerTest.kt`, `UpgradeManagerTest.kt`, `RoomGameRepositoryTest.kt`.

### Phase I — UI/UX and audio
**Deliverables**
- Game Home, World Select, Level Select, Garage, Mission Briefing, Gameplay HUD, Pause, Inventory, Upgrade Shop, Achievements, Victory/Defeat, Settings.
- HUD: health, shield, energy, score, XP, mission, checkpoint progress, timer, mini-map, enemy indicators, power-up countdown.

**Acceptance**
- Usable at 720p and on compact landscape.
- All primary controls reachable one-handed.
- Touch targets ≥ 44 dp.

**Tests**: Compose UI tests for critical buttons and HUD state.

### Phase J — Testing and optimization
**Deliverables**
- `:game:test` in CI.
- Reduced-quality mode flag in `EnvironmentManager`.
- Background pause + save.
- Performance smoke on a low-memory device.

**Acceptance**
- Stable frame target on reference device; exact target set after benchmark.
- Reduced-quality mode disables particles/shadows first, never gameplay logic.
- No game save corruption on forced app stop.

---

## 10. Adventure Alpha — 10-minute vertical slice

**World 1: Training Valley** (Nepal-inspired hills, original layout)
- 5 ordered checkpoints: Gate, Landing Pad, Collection Point, Combat Zone, Final Gate.
- 3 collectible types: Apple, Energy Crystal, Blue Orb.
- 2 enemy types: Scout, Chase.
- Fictional energy projectile + shield + dodge.
- Mini-boss with two phases.
- Score, XP, coins, local save.
- Victory and defeat screens.

**Success test**
A player can start the level, fly, clear all checkpoints, collect items, avoid/defeat enemies, beat the mini-boss, see results, close the app, reopen it, and see saved progress.

---

## 11. UI screen list

1. Game Home
2. World Selection
3. Level Selection
4. Drone Garage / Customization
5. Mission Briefing
6. Live Gameplay HUD
7. Pause Menu
8. Inventory
9. Upgrade Shop
10. Achievements
11. Victory / Defeat
12. Game Settings

Navigation is owned by `AdventureApp.kt` using a Compose `when(gameUiState.screen)`. `GameViewModel` exposes `navigateTo(screen)` and handles back.

---

## 12. Asset and provenance plan

Alpha uses original procedural geometry drawn in Compose plus simple generated sprites/particles. No asset from the linked commercial games or screenshots is copied.

| Asset kind | Alpha source | Later source | License record |
| --- | --- | --- | --- |
| Drone/enemy icons | Original vector shapes | glTF/GLB original or CC0 | `docs/ASSET_LICENSES.md` |
| World props | Seeded procedural shapes | Original GLB modules | same |
| Sounds | Original synth / generated | CC0/generated | same |
| Fonts | System font | Bundled OFL font | same |

Simulation map attributions (OSM ODbL, OpenFreeMap, Copernicus DEM, MapLibre) remain in Simulation Mode only; they are not reused as game art.

---

## 13. Architecture decision records (ADRs)

### ADR-001 — Separate game module and coordinate system
**Decision:** `:game` is pure Kotlin with local-meter coordinates.  
**Why:** prevents GPS/hardware coupling and enables fast JVM tests.  
**Consequence:** no direct reuse of `DronePhysicsEngine` code; reuse ideas only.

### ADR-002 — Compose Canvas 2.5D for Alpha
**Decision:** start with `GameWorldRenderer.kt` on Compose Canvas; benchmark before LibGDX/Unity.  
**Why:** avoids migration cost and RAM/CPU overhead.  
**Consequence:** no true mesh/scene graph in Alpha; if benchmark fails, replace renderer only.

### ADR-003 — Fictional combat isolation
**Decision:** `GameCombatController` emits game events only; no MAVLink/flight-controller path exists.  
**Why:** safety and clarity.  
**Consequence:** enforced by CI dependency check.

### ADR-004 — Additive versioned Room save
**Decision:** migrate DB 4→5 with new game tables; never alter simulator tables.  
**Why:** protect existing offline/GPS/flight data.  
**Consequence:** explicit migration test required.

### ADR-005 — Deterministic seeded levels
**Decision:** level layouts come from `SeededRandom(levelSeed)`.  
**Why:** reproducible tests and fair scoring.  
**Consequence:** daily/random modes later are just different seeds.

### ADR-006 — Local-only Alpha
**Decision:** no accounts, cloud save, leaderboards, or multiplayer.  
**Why:** offline-first and privacy-friendly.  
**Consequence:** progression is device-local; later backend is opt-in.

---

## 14. CI and quality checklist

- `./gradlew :game:test` on every PR.
- `./gradlew :app:testDebugUnitTest :app:assembleDebug` on every PR.
- Grep guard: fail if `:game/src/main` imports `com.example.location`, `com.example.data.offline`, `MapLibre`, `LocationManager`, `MAVLink`, ` Serial`, or `Bluetooth`.
- Room migration test v4→v5.
- Compose UI smoke test for mode switch, pause, and victory/defeat.
- Static check for unused assets and license inventory.
- Performance smoke with reduced-quality mode toggled.

---

## 15. Risks and mitigations

| Risk | Mitigation |
| --- | --- |
| Compose Canvas becomes slow with many enemies/particles | Cap entity counts; reduced-quality mode; benchmark before engine switch. |
| Game state accidentally mutates simulator state | Separate module, separate ViewModel, top-level AppMode switch, CI import guard. |
| Save migration breaks existing offline data | Additive-only v5 migration with row-count test. |
| Combat misunderstood as real capability | UI copy says “Game-only / fictional”; no hardware path; ADR-003. |
| Scope explosion across 5 worlds | P0 is one level only; worlds 2–5 are P1/P2. |
| Copied protected art from references | Original/generated assets and license log only. |

---

## 16. Open decisions (defaults recorded, no blocking)

| Decision | Default until validated |
| --- | --- |
| Full 3D engine | Defer; benchmark Compose Canvas first. |
| GLB models vs procedural shapes | Procedural for Alpha; GLB after renderer decision. |
| Audio | Simple generated SFX; no music licensing in Alpha. |
| Difficulty tuning | One “Normal” preset; add Easy/Hard after playtest. |
| Nepal world names | Use original fictional names inspired by terrain, not real landmarks in Alpha. |

---

## 17. Immediate next implementation order

1. `settings.gradle.kts` + `game/build.gradle.kts` + minimal `:game` module.
2. `core/GameEngine.kt`, `GameState.kt`, `GameEvent.kt`, `SeededRandom.kt` with tests.
3. `MainActivity.kt` AppMode switch + `app/game/AdventureApp.kt` shell.
4. `input/GameInput.kt` + `GameInputMapper.kt` + `GameFlightPhysics.kt`.
5. `render/GameWorldRenderer.kt` with one drone and follow camera.
6. `checkpoint/CheckpointManager.kt` with 5 seeded gates.
7. Collectibles, enemy AI, combat, mission/boss.
8. Room v5 save, progression, UI polish, CI guard.

This order keeps the existing simulator untouched until the Adventure loop is playable.

---

## 18. Phase A implementation status (2026-12-14)

Phase A foundation is implemented locally on `feature/adventure-phase-a` (not pushed):

- `:game` module added with pure-Kotlin models, `GameSessionEngine`, deterministic `TrainingValleyWorld`, and 18 unit tests.
- `GameSessionEngine` enforces ordered one-shot checkpoints, landing speed limits, task/collection gates, one-shot collectibles, score, lives, pause/resume, and victory/defeat.
- `checkAdventureBoundary` Gradle task enforces that `:game` never imports GPS/MapLibre/simulator/hardware APIs.
- `app/build.gradle.kts` depends on `:game`; simulator source and Room schema are unchanged.

See `docs/ADVENTURE_GAME_PHASE_A.md` for the file list, verification commands, and remaining Phase B/C work.
