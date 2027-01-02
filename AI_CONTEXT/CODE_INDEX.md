# Code Index

## `com.example.game`

### `Level1Config.kt`
- `class Level1Config` — zero-argument configuration class (converted from `data class` to avoid JVM >255 parameter-word `ClassFormatError`). Houses Level 1 layout, pack activation, `PackBrain`, lighting, fog, cutaway, vertical locomotion, and motion matching constants.
  - Group/NPC activation: `groupActivateRadiusM = 30.0f`, `groupDeactivateRadiusM = 40.0f`, `npcFullAiRadiusM = 18.0f`, `npcFullAiHz = 10.0f`, `npcIdleHz = 4.0f`, `groupLeashRadiusM = 25.0f`, `groupLeashTimeoutSec = 6.0f`, `spatialGridCellM = 8.0f`.
  - Wolf pack & layout balance: `packSizeMin = 3`, `packSizeMax = 5`, `graveShovelChance = 0.05f`, `cratesPerGraveBlock = 3`, `packDecisionHz = 6.0f`, `packAlertSec = 0.20f`, `packRingRadiusM = 2.60f`, `packSlotMinRadiusM = 1.80f`, `packSlotObstacleAngleDeg = 20.0f`, `packSlotReassignSec = 1.80f`, `packAttackPauseMinSec = 0.00f`, `packAttackPauseMaxSec = 0.18f`, `packArcThresholdDeg = 45.0f`, `packBrakeGain = 4.5f`, `packSlotStopDistM = 0.25f`, `packSlotResumeDistM = 0.60f`, `packWolfMinSepM = 0.80f`, `packPathCooldownSec = 0.45f`, `packRingCenterSmoothRate = 7.5f`, `showPackDebug = false`, `houndTrailEnabled = true`, `houndTrailPoints = 7`, `houndTrailDurationSec = 0.32f`, `houndTrailAlpha = 0.72f`.
  - Crypt staircase: `cryptStairStepHeight = 0.20f`, `cryptStairStepLength = 0.25f`, `cryptStairStepCount = 14`.
  - Torch & debug defaults: `heroTorchIntensity = 1.5f` (shared across `Level1Config.kt`, `CatacombConfig.kt`, and `Level1RuntimeDebugState`), `mmShowTrajectoryDebug = false`.
  - Constants: `LEVEL1_CONFIG: Level1Config`.
- `data class Level1RuntimeDebugState` — mutable/copyable runtime sliders exposed in `Level1DebugPanel.kt` (filtered by active `floorNumber`).

### `SimEntities.kt`
- `class ObstacleSim`
  - `fillBoundingHalfExtents(out2: FloatArray)` — zero-alloc writer setting `out2[0] = hx`, `out2[1] = hz` (accounting for fence masks, `subBoxes`, and `rotY`).
  - `boundingHalfExtents(): Pair<Float, Float>` — delegates to `fillBoundingHalfExtents`.
  - `overlapsCircle(cx: Float, cz: Float, r: Float): Boolean`.
- `class EnemySim` (includes `wolfRetreatTimer`, `wolfSteerX`, `wolfSteerZ`, `wolfSteerInit`, `patrolWaypointsX/Z`, `patrolWaypointIdx`, `patrolMoving`, `activeWindupSec`, `isFeint`, `feintTriggerFrac`, `feintStepTimer`, `chainRemaining`, `lastAttackShape`), `class GraveShovelSim(id, graveX, graveZ, shovelX, shovelZ, yawDeg, dug)`, `class HeroSim`, `class PropSim`, `class ChestSim`, `class DungeonFloor` (includes `graveShovels`, `sampleVerticalAt` descending stairwell cutout).
- `data class CryptData` (includes `stairStepCount`, `stairStepHeight`, `stairStepLength`, `stairBottomZ`, `stairTriggerDepthFrac`), `data class StairSurface` (includes `isDescending`).
- `overlapsRotatedBox(px, pz, r, bx, bz, yawRad, halfW, halfD): Boolean`.

### `GroupSpawn.kt`
- `class GroupMemberSpawn(..., patrolWaypointsX, patrolWaypointsZ, patrolWaypointIdx)` — lightweight persistent state for collapsed NPCs/wolves; dead members never respawn and crypt keys & patrol waypoints persist.
- `class GroupSpawn(groupId, kind, homeX, homeZ, packId, members, active, leashOutTimer, returningHome)` — materialized when hero is within `groupActivateRadiusM` (including `minMemberDistSq` for patrolling guards), collapsed beyond `groupDeactivateRadiusM` if not in combat.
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
  - AI & grouping: `updateGroupActivation(dt: Float)` (single linear pass with primitive scratch arrays + `minMemberDistSq`), `updateEnemies(dt: Float, audioQueue)` (`GRAVEDIGGER` 10–14 m active patrol + hero-vector search bias + windup jitter 0.80..1.30 + 20% feints; `ARMORED_GUARD` landmark patrol + shape windup/cooldown timings `CIRCLE/LINE/CONE` + 15% feints + 25% non-`CIRCLE` combo chains), `smoothWolfMove(...)`, `beginEnemyWindup(...)` (also exposed via `forceTriggerWindupForTest` for unit tests).
  - Loot & interactions: `onEnemyKilled(...)` (species-specific loot tables), `InteractPrompt.DigGrave` handling in `computeInteractPromptInternal()` / `triggerInteract()`.
  - Crypt stair trigger & collision: automatic transition deep inside the descending crypt stairwell (`hero.y <= floorZ - stairDrop * stairTriggerDepthFrac`) fades to black and calls `loadFloorInternal(2)` (`Biome.CATACOMBS`).
  - Catacombs (Level 2) APIs: `updateCatacombConfig(cfg)`, `jumpToLevel2(newSeed, cfg)`, `regenerateLevel2(newSeed, cfg)`, `getCatacombMapSnapshot()`, `updateCatacombFog(dt, instant)`, `hasCatacombSight(...)`, plus `OpenCatacombDoor`, `UnlockCatacombExit`, `SearchWardrobe`, `SearchWeaponRack`, `OpenSafe`, destructible doors (`200f`), barricades (`120f`), dummies (`60f`), and automatic `level2Ended` on exit stair descent.
  - Spatial collision grid (2.0 m cells): `ensureCollisionSpatialGrid()`, called inside `startSandbox()`, `loadFloorInternal()`, and `canStandWithoutProps(...)` / `canStepTo(...)`. Also prewarms `ensureLevel1NavGrid(EnemyKind.HOUND.radius)` in `loadFloorInternal()`.
  - Optimization helpers: `activeObstacleAnims` + `trackObstacleAnim(o)` (replaces full obstacle scan in `updateObstacles`), idle fast-path cache in `updateGroupActivation`, 10 Hz `distSq`-culled `updateTorchAmbience`, early-exit-first `updateCatacombFog`, and reverse `downTo 0` removal loops replacing `.iterator()`.

### `CatacombConfig.kt`, `CatacombRooms.kt`, `CatacombGenerator.kt`, `CatacombWallLayout.kt`
- `CatacombGenParams`, `CatacombRoomParams`, `CatacombEnemyParams`, `CatacombLootParams`, `CatacombLightingParams` (18 fields), `CatacombDebugConfig` (`CATACOMB_DEFAULT_CONFIG`, `buildChangesSnippet(seed, level1State, godMode)`): strictly `<= 20` fields per class; `CatacombData` carries `spawnYaw` (default `PI`); `CatacombStairMeta` exposes `tAt(wx, wz)` and `heightAt(wx, wz)`.
- `CatacombRoomType` (`START`, `STORAGE`, `RUBBLE`, `PRISON`, `LATRINE`, `GREAT_HALL`, `OFFICER_OFFICE`, `EXIT_ALCOVE`), `CatacombDoorKind` (`WOOD_UNLOCKED`, `STORAGE_LOCKED`, `PRISON_BAR_GATE`, `EXIT_KEY_LOCKED`).
- `CatacombRooms.populateRoom(...)` & `findUnreachableInteractableOrExit(...)`: 3+ variants per room type enforcing `>= 1.5 m` unobstructed paths.
- `CatacombGenerator.generate(seed, tuning, cfg)`, `generateWithReport(...)`, `run500SeedStressTest(...)`: deterministic 96x96 Catacomb layout with `GroupSpawn` patrols (`populationMultiplier`, `strongShareScale`), 12 m spawn safe zone, BFS reachability without Exit Door, and `< 2000 ms` timing guard.
- `CatacombWallLayout` (`CatacombWallCategory`, `CatacombWallSide`, `CatacombWallFaceSpec`, `computeSpawnAxes(spawnYaw)`, `build(floor, cat)`): pure-Kotlin spawn-locked wall solver (`+X/-Y` = 2.5 m inward, `-X/+Y` = 1.2 m outward, general `(D, turnSign)` inner 3 m ramp 2.5→1.2 m & outer 1.5 m→2.5 m sharp corner jump, `min` junction continuity, and `needsCap` for `< 2.5 m`).

## `com.example.gl`

### `CatacombMeshBuilder.kt` & `WallLightMaskBuilder.kt`
- `CatacombChunkMesh(cx, cz, ..., floorMesh, wallHighMesh, wallLowMesh, wallOuterCornerMesh, wallInnerCornerMesh, wallLowCapMesh, wallMergedMesh, staticStoneMesh, staticWoodMesh, staticIronMesh, stairsMesh)` — static spawn-oriented category walls (`2.5 m` / `1.2 m` / `1.5 m` / ramped inner corners) plus `0.22 m` top caps strictly on `< 2.5 m` walls (zero caps on `2.5 m`), and `wallMergedMesh: BatchedGlMesh?` merging all 5 wall meshes into 1 DC per chunk (falling back to individual meshes when debug category coloring is enabled).
- `CatacombMeshSet` — adds `cellSize`, `brazierBuckets`, `dynamicObsBuckets`, `propBuckets`, and `chunkRangeForRadius(wx, wz, radius, out4)`.
- `CatacombMeshBuilder.prepareCpuData(floor, cat, pillarMaskInsetM)` / `buildSpatialBuckets(...)`: builds 16x16 culled chunks driven by `CatacombWallLayout` (12-seg cylindrical pillars with plinth/capital, organic `addRockPolyhedron` rubble, 8-seg cylindrical prison bars, exit shaft & stairs) and bakes `512x512` wall-light SDF (`WallLightMaskBuilder.LEVEL1_RESOLUTION`).
- `WallLightMaskBuilder.snapshotCatacombBlockers(floor, pillarInsetM)` / `bakeCatacomb(floor, cat, resolution, pillarInsetM)` / `bakeCatacombFromSnapshot(...)`: rasterizes wall/closed-door/pillar occlusion texture asynchronously on `meshBuildExecutor` when `cat.stateVersion` or `pillarMaskInsetM` changes.

### `IsometricGLRenderer.kt`, `BatchedMeshBuilder.kt` & `EnvironmentPropRenderer.kt`
- `class IsometricGLRenderer` (`GLSurfaceView.Renderer`)
  - Drives fixed-timestep simulation (`FixedTimestepAccumulator`), pose interpolation, `CutawayController`, dynamic torch slots (`updateEnvTorchLightSlots` with both Cemetery `spatialGrid` and Catacomb `brazierBuckets`), single-pass enemy visibility cache (`visibleEnemyIndices`), shadow pass (with `perfShadowOpt` stationary cache + 30 Hz throttle for both Level 1 and Catacombs), terrain pass, lit PBR pass, and unlit VFX pass (step/trajectory debug overlays removed; blood particles textured with `textures.debris`).
  - Level 2 rendering: `moonIntensity = 0f` underground, dynamic chunk culling with backface culling ON and `setCutMode(0)`, Level 1-parity light budget (`dbg.maxDynamicLights - 1`, `dbg.envTorchRadiusCells`, `dbg.perfLightShaderOpt`), async `PendingCatacombMask` rebake + `glTexSubImage2D` upload, and Catacomb fog-of-war pass removed (`isHiddenInCatacombRoom()` returns `false`).
- `ColorVertexAcc` (`BatchedMeshBuilder.kt`): `addCylinder(...)` (closed top & bottom caps), `addRockPolyhedron(t, segs, rings, r, g, b, seed, uStart, uEnd)`, cylindrical iron gate/fence bars, and higher-segment bare trees.
- `EnvironmentPropRenderer`: lazy cached `BatchedGlMesh` assemblies for wall torches, coopered barrels (`drawBarrel`), plank-braced crates (`drawCrate`), vaulted half-cylinder chest lids (`drawChest`), sculpted rock boulders/rubble, hilted rack swords, and fletched crossbow bolts (`drawProjectileBolt`).

### `Shaders.kt`, `MeshBuilder.kt`, `BatchedGlMesh.kt`, `SkinnedGlMesh.kt`, `ShadowMap.kt`
- `class LitProgram` — manages PBR uniforms, cutaway uniforms, `uOccParams`/`uFillScale`, `uHoundEyeMode` (shader-only emissive red hound eyes with fog blend, zero extra geometry), material normal/ORM lookup, `invalidateMaterialCache()`, and `aColorConstReady: Boolean` state cache.
- `class SkinnedLitProgram` — GLES 3.0 vertex-skinned PBR shader (`uBoneMatrices[16]`, `uHoundEyeMode`, 84 vertex uniform vec4s <= 128) reusing `LitProgram.FRAGMENT_SRC`, with `registerMaterial`, `draw`, `activeShadowProgram: SkinnedShadowProgram?`, `invalidateMaterialCache`, `resetFrameState`, `resetDrawCalls`, and `setCutMode/setCutBoxes/setCutCone/setWallLightMask`.
- `class SkinnedShadowProgram` — depth-only skinned shadow shader (`uBoneMatrices[16]`, `uMvp`) reusing `ShadowProgram.FRAGMENT_SRC`.
- `class GlMesh(data: FloatArray)` — 32 B vertex stride; `drawLit(prog: LitProgram)` checks `!prog.aColorConstReady` before disabling/setting `aColor`.
- `class BatchedGlMesh(data: FloatArray)` — 44 B vertex stride; `drawLit(prog: LitProgram)` resets `prog.aColorConstReady = false` after disabling `aColor`.
- `class SkinnedGlMesh(data: FloatArray)` — 56 B vertex stride (`14` floats: `pos(3), normal(3), uv(2), color(3), bone1(1), bone2(1), weight(1)`) with cached `litVaoId` & `shadowVaoId`, `drawSkinnedLit`, `drawSkinnedShadow`, `dispose()`.

### `EnemyMeshSet.kt`, `EnemyRenderer.kt`, `EnemySkinnedCache.kt`, `SkinnedBoneMath.kt`, `HoundTrailRenderer.kt`
- `class EnemyMeshSet` — 23 sculpted procedural enemy meshes (`buildRawParts(): EnemyRawParts`, `internal`), including `gravediggerHat`, `tatteredMantle`, `looterCap`, `helmArmetVisor`, `miterGreathelm`, `miterCrest`, `inquisitorStole`, upgraded `hound*` (preserving emissive eye coordinates), `crownGreathelm`, and weapons; `houndHead` is a single combined VBO (`buildHoundHeadCombined()`).
- `class HeroMeshSet` — adds `EnemyHeroRawParts.nose`, `EnemyHeroRawParts.hoodCowl` (`GlMesh hoodCowl`), sculpted pointed `helmExecutioner`, and `internal buildEnemyRawParts()` / `internal buildHeroRawParts()` sharing geometry builders cleanly with `SkinnedGlMesh` assembly.
- `class HeroTextures(lit, context = null)` — adds `scoutLeather` (disk-backed `crossbowman_leather_{albedo,normal}.png` + JVM fallback), disk-backed `brigandine` (`hero_brigandine_{albedo,normal}.png`), `loadCharacterNormalBitmap(assetPath, targetSize)`, and `internal buildEnemyAtlasSources(slotSize)` / `internal buildHeroAtlasSources(slotSize)`.
- `object SkinnedBoneMath` — pure-Kotlin column-major 4x4 bone matrix evaluator (`TOTAL_BONE_FLOATS = 256`, `computeEnemyModelMatrix`, `computeBoneMatrices`, `computeBipedBoneMatrices`, `computeHoundBoneMatrices`, `applyDualBoneSkinningCpu`).
- `class EnemySkinnedCache(context, heroTex, skinnedLit)` — builds 1 shared `1024x1280` 4x5 PBR atlas (20 slots, `0..19`, albedo + disk-baked/generated normal + ORM) and 1 shared `SkinnedGlMesh` per `EnemyKind` (all 11 kinds) with rest-space transforms, calibrated tints matching `EnemyRenderer`, sculpted `gravedigger_shovel.obj`, and dual-bone seam weights; exposes parameterized `internal class SkinnedAcc(initialFloats, atlasCols, atlasWidth, atlasHeight, slotSize)` reused by `HeroSkinnedCache`.
- `class EnemyRenderer` — `draw(..., skinnedLit, skinnedCache, useSkinned)` dispatches to 1-DC GPU skinning when `useSkinned == true` (Catacombs/greybox with `dbg.perfEnemySkinned`) or legacy `push/pop` mirrored 1:1 with `EnemySkinnedCache` textures/tints/headgear/mantles/stoles, toggling `setHoundEyeMode` for `HOUND` non-shadow passes and animating walking gait in `IDLE` when patrolling.
- `class HoundTrailRenderer` — allocation-free (`MAX_SLOTS = 28`, `MAX_POINTS = 8`) additive long-exposure motion ribbon for moving `HOUND`s (`speedSq > SPEED_THRESH_SQ`, skipped when stationary) drawn in 1 batched `GL_TRIANGLES` VBO draw call in `STAGE_TRANSPARENT`.

### `HeroSkinnedBoneMath.kt`, `HeroSkinnedCache.kt`, `HeroRenderer.kt`
- `data class HeroSkinnedKey` (`wearTierOf`, `fromEquipment`) — equipment/origin/quantized durability wear tier (5% steps)/`holdingTorch`/`holdingFlask` cache key.
- `object HeroSkinnedBoneMath` — pure-Kotlin 16-bone hero evaluator (`BONE_COUNT = 16`, `isBuckler`, `computeHeroBones`, `weaponTrailLocalAnchors`) reusing `SkinnedBoneMath`.
- `class HeroSkinnedCache(heroTex, skinnedLit)` — builds 1 shared `1024x1280` 4x5 PBR atlas (17 slots, including `SLOT_SCOUT_LEATHER = 16`, with disk-baked normal maps for `SLOT_BRIGANDINE` & `SLOT_SCOUT_LEATHER`), reuses rectangular `EnemySkinnedCache.SkinnedAcc`, wires `SCOUT_LEATHER` hoodCowl/cloak/baldric, rebuilds unified `SkinnedGlMesh` only on `HeroSkinnedKey` change (disposing previous mesh), `dispose()`.
- `class HeroRenderer` — `draw(..., skinnedLit, skinnedCache, useSkinned)` dispatches to 1-DC GPU skinning (zero-alloc scratch buffers + bone-transformed weapon trail & torch tip anchors) when `perfHeroSkinned == true`, and mirrors `SCOUT_LEATHER` (`scoutLeather`, `hoodCowl`, crossed baldric straps, cloak) 1:1 in both legacy `draw()` and `drawDroppedGear()`.

### `SharedEnvTorchFire.kt`, `EnvironmentPropRenderer.kt`, `HeroRenderer.kt`
- `internal class TransparentSpriteBatcher(maxQuads = 1024)` (`SharedEnvTorchFire.kt`): `initGl()`, `dispose()`, `begin()`, `addGroundQuad(...)`, `addVerticalQuad(...)`, `flush(prog, vpMatrix, texId, perfProfiler)` — batches transparent contact shadows, decals, particles, and flames into minimal draw calls.
- `EnvironmentPropRenderer`: lazy cached `wallTorchIronMesh`, `wallTorchWoodMesh`, `wallTorchLinenMesh` (`drawWallTorch` collapsed to 3 `BatchedGlMesh` DCs) + `dispose()`.
- `HeroRenderer`: lazy cached `droppedGoldSmallMesh`, `droppedGoldMidMesh`, `droppedGoldBigMesh`, `droppedIronMesh`, `droppedBandageLinenMesh`, `droppedBandageStrapMesh`, `droppedCryptKeyMesh` + `dispose()`.

### `PerfProfiler.kt` & `PerfMath.kt`
- `class PerfProfiler` — 120-frame rolling window, 7 stages (`STAGE_PREP`..`STAGE_OVERLAYS`), draw/tri counters, zero-alloc Catacomb category breakdown (`Chunks`, `Obs`, `Enemies`, `Torch`, `Props`, `Hero`, `Loot`, `PP`, plus `Shadow`/`Trn`/`Fog`/`Ovl`/residual `Other` so `sum == totalDrawCalls`), `CATA` logcat line, GC/alloc tracking; `endFrame(nowMs, logcatEnabled, wallFrameMs, realFps)` separates real wall-clock FPS/p95 from `renderCpuMs`.
- `object PerfMath` — `extractFrustumPlanes`, `isSphereInFrustum`, `shouldRebuildShadowMap`.

## `com.example.ui` & `com.example.viewmodel`
- `GameViewModel`: manages `catacombConfig`, `catacombMapSnapshot`, `locationLoadStateMachine`, `gles3UnsupportedReason`, `setGodMode`, `retryLocationLoad`, async `jumpToLevel2`/`regenerateLevel2`, `openCatacombMap`, `refreshCatacombMap`, `closeCatacombMap`, `runCatacomb500SeedStressTest`.
- `Level1DebugPanel.kt` & `DevMenuSheet.kt`: location-bound unified Russian debug UI (`CatacombUnifiedDebugContent` adapts sections & diagnostics by active `floorNumber` — `0` Полигон, `1` Кладбище, `2` Катакомбы — showing active location chip, hiding trajectory controls, and syncing hero torch default `1.5f`).
- `GameScreen.kt` & `MainActivity.kt`: Level 2 officer key HUD pill, Russian interaction prompts, async loading/retry overlay (`hud.loadStatus`), explicit OpenGL ES 3.0 unsupported overlay (`gles3UnsupportedReason`), debug GLES 3.0/peakMem/transition timing row, `Level1DebugPanel` & `DevTuningOverlay` wired with `floorNumber = hud.floor` & `perfMetrics = hud.perfMetrics`, `CatacombMapDialog` wiring, and `GameOverlay.Settings` rendering `SettingsScreen(liveCameraPreview = true)` cleanly over the paused live 3D level (hiding HUD, vignette, damage flash, floating texts, and Level 1 intro note).
- `SettingsScreen.kt` & `GameOverlays.kt`: Added `liveCameraPreview` bottom-docked translucent mode (`Камера` / `Прочее` tabs, sheet height toggle, «На паузе» badge, all 7 `DevTuningConfig` camera sliders with active portrait/landscape FOV highlight and «Сбросить камеру»), standalone fallback camera section, and «Настройки» button in `PauseOverlay`.
- `GameViewModel.kt` & `IsometricGLRenderer.kt`: `openSettingsFrom(from)` now pauses the loaded level and opens `GameOverlay.Settings` on `ScreenRoute.GAME` (restoring `MENU`/`CAMP` or `PauseOverlay` on `exitSettings()`); added `updateCameraTuning`/`persistCameraTuning`/`resetCameraTuning`; wired `DevTuningConfig.cameraSmoothUnits` into `followTau` for `LocomotionProfile.criticallyDampedStep`.

## Optimization & GLES 3.0 Additions (2026-12-27)
- `com.example.gl.GlDiagnostics` / `GlResourceTracker` (`GlDiagnostics.kt`): `inspectContext()`, `hasExtension()`, `recordShaderLog()`, `recordFboStatus()`, `checkGlError()`, atomic resource counters.
- `com.example.game.LocationLoadStateMachine` (`LocationLoadStateMachine.kt`): `beginRequest()`, `isCurrent()`, `enterGenerating()`, `recordGenerationDone()`, `enterBuilding()`, `recordBuildDone()`, `updateUploadProgress()`, `markReady()`, `canRetry()`, `markFailed()`, `cancelActive()`.
- `CatacombMeshBuilder`: `prepareCpuData(floor, cat, pillarMaskInsetM)`, `uploadPreparedChunk(chunk)` (frees CPU arrays immediately), synchronous `build(floor, cat, pillarMaskInsetM)` wrapper.
- `StaticBatchChunk.kt`: `prepareStaticBatchChunksCpu(...)`, `uploadStaticBatchChunk(prepared)`, synchronous `buildStaticBatchChunks(...)` wrapper.
- `DungeonFloor.sampleVerticalAt(...)`: optional `obsBuckets`, `obsBaseYs`, `colGridW`, `colGridH`, `colInvCell` params for zero-alloc broad-phase filtering.
- `DungeonSimulation`: `asyncLevelTransitionHandler`, `currentRunSeed()`, `installGeneratedFloor(..., resetHeroStats, newRunSeed)`, `applyHeroHpDamage(amount, lethal, deathCause)`, `ensureCatacombDoorCache(cat)`, hoisted `packIsBlockedFn`.
- `ArmCollisionSolver` (`ArmCollisionSolver.kt`): `TORCH_WALL_CLEARANCE_M = 0.30f`, `TORCH_WALL_SMOOTH_TAU_SEC = 0.15f`, `updateTorchPitchClearance()`, `clampTorchTipToWalls()`, `resetTorchWallClearance()`.
- `HeroAnimator` (`HeroAnimator.kt`): `clampTorchTip()`, `resetTorchWallClearance()`.
- `HeroRenderer` (`HeroRenderer.kt`): `overrideTorchTip(x, y, z)`.
