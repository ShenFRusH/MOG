# Code Index

## `com.example.game`

### `Level1Config.kt`
- `class Level1Config` — zero-argument configuration class (converted from `data class` to avoid JVM >255 parameter-word `ClassFormatError`). Houses Level 1 layout, pack activation, `PackBrain`, lighting, fog, cutaway, vertical locomotion, and motion matching constants.
  - Group/NPC activation: `groupActivateRadiusM = 30.0f`, `groupDeactivateRadiusM = 40.0f`, `npcFullAiRadiusM = 18.0f`, `npcFullAiHz = 10.0f`, `npcIdleHz = 4.0f`, `groupLeashRadiusM = 25.0f`, `groupLeashTimeoutSec = 6.0f`, `spatialGridCellM = 8.0f`.
  - Wolf pack & layout balance: `wolvesPerTreeBlock = 5`, `graveShovelChance = 0.05f`, `cratesPerGraveBlock = 3`, `packDecisionHz = 6.0f`, `packAlertSec = 0.20f`, `packRingRadiusM = 2.60f`, `packSlotMinRadiusM = 1.80f`, `packSlotObstacleAngleDeg = 20.0f`, `packSlotReassignSec = 1.80f`, `packAttackPauseMinSec = 0.00f`, `packAttackPauseMaxSec = 0.18f`, `packArcThresholdDeg = 45.0f`, `packBrakeGain = 4.5f`, `packSlotStopDistM = 0.25f`, `packSlotResumeDistM = 0.60f`, `packWolfMinSepM = 0.80f`, `packPathCooldownSec = 0.45f`, `packRingCenterSmoothRate = 7.5f`, `showPackDebug = false`.
  - Crypt staircase: `cryptStairStepHeight = 0.20f`, `cryptStairStepLength = 0.25f`, `cryptStairStepCount = 14`.
  - Constants: `LEVEL1_CONFIG: Level1Config`.
- `data class Level1RuntimeDebugState` — mutable/copyable runtime sliders exposed in `Level1DebugPanel.kt`.

### `SimEntities.kt`
- `class ObstacleSim`
  - `fillBoundingHalfExtents(out2: FloatArray)` — zero-alloc writer setting `out2[0] = hx`, `out2[1] = hz` (accounting for fence masks, `subBoxes`, and `rotY`).
  - `boundingHalfExtents(): Pair<Float, Float>` — delegates to `fillBoundingHalfExtents`.
  - `overlapsCircle(cx: Float, cz: Float, r: Float): Boolean`.
- `class EnemySim` (includes `wolfRetreatTimer`, `wolfSteerX`, `wolfSteerZ`, `wolfSteerInit`), `class GraveShovelSim(id, graveX, graveZ, shovelX, shovelZ, yawDeg, dug)`, `class HeroSim`, `class PropSim`, `class ChestSim`, `class DungeonFloor` (includes `graveShovels`, `sampleVerticalAt` descending stairwell cutout).
- `data class CryptData` (includes `stairStepCount`, `stairStepHeight`, `stairStepLength`, `stairBottomZ`, `stairTriggerDepthFrac`), `data class StairSurface` (includes `isDescending`).
- `overlapsRotatedBox(px, pz, r, bx, bz, yawRad, halfW, halfD): Boolean`.

### `GroupSpawn.kt`
- `class GroupMemberSpawn(slotIndex, enemyId, homeX, homeZ, x, z, yaw, hp, maxHp, alive, carriesCryptKey, aggroRadius, packId, rngSeed)` — lightweight persistent state for collapsed NPCs/wolves; dead members never respawn and crypt keys persist.
- `class GroupSpawn(groupId, kind, homeX, homeZ, packId, members, active, leashOutTimer, returningHome)` — materialized when hero is within `groupActivateRadiusM`, collapsed beyond `groupDeactivateRadiusM` if not in combat.
- `class EnemySpatialGrid(cellSizeM = 8.0f)`
  - `configure(worldWidthM, worldHeightM, cellM)`, `clear()`, `insert(enemyIndex, x, z)`, `forEachNearby(x, z, radius, action)`, `bucketIndicesFor(x, z, radius, out)`.

### `PackBrain.kt`
- `enum class PackState { REST, ALERT, SURROUND, ATTACK, RETURN }`
- `enum class WolfRole { NONE, RING, ATTACKER }`
- `data class PackTuning(...)`
- `class PackBrain(packId, groupId, homeX, homeZ)`
  - Coordinates one wolf pack at 5 Hz.
  - Key methods: `triggerAlert(...)`, `beginReturn()`, `releaseToken(e, pauseMinSec, pauseMaxSec, rng)`, `reset()`, `isInCombat()`, `update(dt, heroX, heroZ, heroYaw, cfg, isBlocked, rng, onBark)`.
  - Zero-alloc slot helpers: primitive fields `resolvedSlotX/Z/Ang`, `assignedSlotX/Z/Ang`, and `lastSlotCenterX/Z` cache (skips obstacle queries when `ringCenter` shifts `< 0.08f` m).

### `DungeonSimulation.kt`
- `class DungeonSimulation(val input: InputState)`
  - Public state: `floor: DungeonFloor`, `hero: HeroSim`, `packBrains: HashMap<Int, PackBrain>`, `enemySpatialGrid: EnemySpatialGrid`, `runEnded: Boolean` (`private set`).
  - Key lifecycle & loop: `startSandbox()`, `startNewRun(chosenOrigin, upgrades)`, `loadFloorInternal(...)`, `step(rawDt: Float)`.
  - AI & grouping: `updateGroupActivation(dt: Float)` (single linear pass with primitive scratch arrays), `updateEnemies(dt: Float, audioQueue)`, `smoothWolfMove(...)` (exponential steering, velocity & yaw smoothing).
  - Loot & interactions: `onEnemyKilled(...)` (species-specific loot tables), `InteractPrompt.DigGrave` handling in `computeInteractPromptInternal()` / `triggerInteract()`.
  - Crypt stair trigger & collision: automatic transition deep inside the descending crypt stairwell (`hero.y <= floorZ - stairDrop * stairTriggerDepthFrac`); `canStandWithoutProps()` allows up/down walking on discrete descending stairs (`stepRise <= maxStepUpHeightM`) while blocking sideways drops off crypt ledges.
  - Spatial collision grid (2.0 m cells): `ensureCollisionSpatialGrid()`, called inside `startSandbox()`, `loadFloorInternal()`, and `canStandWithoutProps(...)` / `canStepTo(...)`. Also prewarms `ensureLevel1NavGrid(EnemyKind.HOUND.radius)` in `loadFloorInternal()`.

## `com.example.gl`

### `IsometricGLRenderer.kt`
- `class IsometricGLRenderer` (`GLSurfaceView.Renderer`)
  - Drives fixed-timestep simulation (`FixedTimestepAccumulator`), pose interpolation, `CutawayController`, dynamic torch slots (`updateEnvTorchLightSlots`), single-pass enemy visibility cache (`visibleEnemyIndices`), shadow pass, terrain pass, lit PBR pass, ground fog pass, and unlit VFX pass.
  - Caches `cryptGateObsIdx` & `storeDoorObsIdx` on `builtGenerationId` change instead of scanning `floor.obstacles` every frame.
  - `renderShadowPass(...)` culls distant `crypt*` / `store*` meshes against `ShadowMap.DEFAULT_HALF_EXTENT + 2.5f`; throttles enemy-only shadow rebuilds to 30 Hz with jitter deadzone (`> 0.006f` m, `> 0.025f` rad, `vx^2+vz^2 > 0.0004f`).

### `Shaders.kt`, `MeshBuilder.kt`, `BatchedGlMesh.kt`
- `class LitProgram` — manages PBR uniforms, cutaway uniforms, material normal/ORM lookup, and `aColorConstReady: Boolean` state cache (reset in `resetFrameState()`).
- `class GlMesh(data: FloatArray)` — 32 B vertex stride; `drawLit(prog: LitProgram)` checks `!prog.aColorConstReady` before disabling/setting `aColor`.
- `class BatchedGlMesh(data: FloatArray)` — 44 B vertex stride; `drawLit(prog: LitProgram)` resets `prog.aColorConstReady = false` after disabling `aColor`.

### `EnemyMeshSet.kt` & `EnemyRenderer.kt`
- `class EnemyMeshSet` — holds shared procedural enemy meshes; `houndHead` is a single combined VBO (`buildHoundHeadCombined()` via `appendLoft` merging cranium + rotated snout + L/R ears); `houndSnout` and `houndEar` removed.
- `class EnemyRenderer` — `draw(...)` dispatches quadruped (`drawHound`) or biped rendering; `drawHound` skips `houndCollar` and `houndTail` during shadow passes (`lit.activeShadowProgram != null`) and renders `houndCollar` on `textures.houndTex` with dark iron tint (`8` draw calls lit, `6` shadow).

### `PerfProfiler.kt` & `PerfMath.kt`
- `class PerfProfiler` — 120-frame rolling window, 7 stages (`STAGE_PREP`..`STAGE_OVERLAYS`), draw/tri counters, GC/alloc tracking.
- `object PerfMath` — `extractFrustumPlanes`, `isSphereInFrustum`, `shouldRebuildShadowMap`.
