# Performance Notes

## Architectural Targets
- Fixed simulation at **60 Hz** (`FixedTimestepAccumulator`, `MAX_SIM_STEPS_PER_FRAME = 3`) decoupled from render FPS.
- Dynamic thermal & battery hysteresis (`ThermalQualityController`: switches `MAX` -> `ECO` at thermal >= moderate or power-save, recovers after 60 s cool).
- Target frame budget: <= 16.6 ms (60 FPS) with minimal ART GC churn (`PerfProfiler` monitors stage ms, draw calls, tris, GC/min, KB/s alloc rate).

## Active Optimizations

### 1. Simulation & Collision Broad-Phase (`DungeonSimulation.kt`, `SimEntities.kt`)
- **2.0 m Collision Spatial Grid (`ensureCollisionSpatialGrid()`)**:
  - Previously `canStandWithoutProps()` and `canStepTo()` scanned every obstacle (~1,500+ on Level 1), prop, chest, and standing torch and invoked `terrainHeightAtSim()` on each check — causing hundreds of full-map O(N) scans per step when wolves engaged (`hasLineClear`, `PackBrain`, `computeEnemySteeringInto`, `moveEnemyWithCollision`), multiplied up to 3x during fixed-step catch-up.
  - Now builds a 2.0 m grid (`colObsBuckets`, `colBrazierBuckets`, `colPropBuckets`, `colChestBuckets`) with cached base heights (`colObsBaseY`, `colObsAlwaysSolidL1`, `colPropBaseY`, `colChestBaseY`) rebuilt only when `generationId` or collection sizes change (`o.alive` / `p.alive` still checked dynamically per element).
  - Prewarmed at level load (`startSandbox()`, `loadFloorInternal()`).
- **Prewarmed NavGrid**: `ensureLevel1NavGrid(EnemyKind.HOUND.radius)` is called in `loadFloorInternal()` so wolves never trigger a first-time grid-build hitch when losing line-of-sight.
- **Zero-alloc Bounding Extents**: `ObstacleSim.fillBoundingHalfExtents(out2: FloatArray)` eliminates per-obstacle `Pair<Float, Float>` heap allocations during grid construction.
- **Linear Group Activation**: `updateGroupActivation()` aggregates per-group alive/combat/aggro/returning flags in a single O(enemies) pass into primitive scratch arrays (`grpAliveScratch`, `grpInCombatScratch`, `grpAnyAggroScratch`, `grpAnyReturningScratch`), avoiding O(groups x enemies) scans.
- **Distance Activation & Spatial Neighbors**: `GroupSpawn` activates within 30 m (`groupActivateRadiusM`), collapses beyond 40 m (`groupDeactivateRadiusM`), caps out-of-combat >18 m updates at 4 Hz (`npcIdleHz`), and queries neighbors via 8.0 m `EnemySpatialGrid`.

### 2. Wolf Pack AI (`PackBrain.kt`)
- Runs at **5 Hz** per pack (`packDecisionHz = 5.0f`).
- **Zero-Alloc Slot Resolution**: `resolveSlotPosition()` writes results into primitive fields (`resolvedSlotX`, `resolvedSlotZ`, `resolvedSlotAng`) using index loops instead of allocating `Triple` or `FloatArray` per candidate angle.
- **Slot Recalculation Threshold**: `updateSlotPositions()` caches `lastSlotCenterX/Z` and skips obstacle probes when `ringCenter` shifts `< 0.08f` m (unless slot count changes).

### 3. Rendering, Meshes & Shadows (`EnemyMeshSet.kt`, `EnemyRenderer.kt`, `IsometricGLRenderer.kt`, `Shaders.kt`, `MeshBuilder.kt`, `BatchedGlMesh.kt`)
- **Wolf Mesh & Draw-Call Reduction**:
  - Rigid cranium, snout, and both ears merged into a single VBO `houndHead` (`buildHoundHeadCombined()` via `appendLoft`), saving 3 draw calls per wolf per pass.
  - Loft segment counts tuned (`houndBody` 12 segs, `houndHead` 12/10/6, `houndLeg` 8, `houndTail` 6, `houndCollar` 10): cuts per-wolf geometry from 1,136 tris to ~624 tris (~45% reduction).
  - `drawHound()` keeps `houndCollar` on `textures.houndTex` (dark iron tint) instead of switching to `rustedIron` mid-wolf, eliminating 3-unit texture rebinds (`houndTex` + normal + ORM) per wolf.
  - Shadow pass (`lit.activeShadowProgram != null`) skips sub-texel `houndCollar` and `houndTail`. Total wolf draw calls reduced from 11 -> 8 (lit) and 11 -> 6 (shadow).
- **Renderer Frame & Shadow Optimization (`IsometricGLRenderer.kt`)**:
  - Cached `cryptGateObsIdx` / `storeDoorObsIdx` eliminate per-frame full `floor.obstacles` scan for wall light mask updates.
  - `renderShadowPass()` culls `crypt*` and `store*` meshes outside `ShadowMap.DEFAULT_HALF_EXTENT + 2.5f` around the hero (saves up to 10 draw calls when fighting in woods).
  - `nearbyMovingCaster` adds jitter deadzones (`> 0.006f` m, `> 0.025f` rad, `vx^2+vz^2 > 0.0004f`) and throttles enemy-only shadow rebuilds to 30 Hz (`(frameCounter and 1) == 0` when hero is stationary).
  - Duplicate post-cache `enemyCullSq` check removed from visible enemy render loop (frustum test kept).
- **GL Attribute State Deduplication**: `LitProgram.aColorConstReady` skips redundant `glDisableVertexAttribArray(prog.aColor)` + `glVertexAttrib3f(1,1,1)` calls across `GlMesh.drawLit()` once set for the pass (invalidated on `resetFrameState()` and after `BatchedGlMesh.drawLit()`).

### 4. Level 2 Catacombs Optimization (`CatacombWallLayout.kt`, `CatacombMeshBuilder.kt`, `DungeonSimulation.kt`, `IsometricGLRenderer.kt`)
- **Static Spawn-Locked Category Walls + Low Caps (`CatacombWallLayout`, `CatacombMeshBuilder`)**: Computed once per floor load in `prepareCpuData()` (zero per-frame cutaway updates, `setCutMode(0)`, `GL_CULL_FACE` active). Splits visible 16x16 wall geometry into 4 category VBOs (`wallHighMesh`, `wallLowMesh`, `wallOuterCornerMesh`, `wallInnerCornerMesh`) + `wallLowCapMesh` (`< 2.5 m` edges only; zero caps on `2.5 m` walls), allowing live debug category tint switching (`debugShowWallCategories`) with zero VBO rebuilds.
- **Spatial Buckets per 16x16 Chunk**: `CatacombMeshSet` caches `brazierBuckets`, `dynamicObsBuckets`, and `propBuckets` (`chunkRangeForRadius()`) so `updateEnvTorchLightSlots()`, opaque rendering, and selective shadow casting never scan the full 96x96 map.
- **Level 1-Parity Dynamic Lighting & Selective Shadows**: Catacombs now respects `dbg.maxDynamicLights - 1` (default 4 env torches + 1 player), `dbg.envTorchRadiusCells`, `dbg.perfLightShaderOpt`, `dbg.perfShadowsEnabled`, and `dbg.perfShadowOpt` (stationary-hero cache + 30 Hz enemy-only shadow rebuilds), reusing `SharedEnvTorchFire.computeFrame()` batched flames.
- **Async 512px Wall-Light Mask Rebake & Snapshot Safety**: Door open/break (`stateVersion`) snapshots closed blockers on the GL thread (`snapshotCatacombBlockers()`) and rebakes `WallLightMaskBuilder.bakeCatacombFromSnapshot()` at `512x512` (`~0.19 m/texel`, 256 KB `GL_R8`) on `meshBuildExecutor`, uploading via `glTexSubImage2D` (`PendingCatacombMask`) with retry on transient failure.
- **Shader Ray-March Optimization (`Shaders.kt`)**: Skips `sampleLightWallOcclusion()` when `att <= 0.025`, lowers max steps `14 -> 10` (`dWall * 0.90`, min step `0.20`), and widens `smoothstep(0.02, 0.12, dWall)`.
- **LOS Torch Slot Priority & Lightweight Flame-Only Torches**: `updateEnvTorchLightSlots()` prioritizes visible unoccluded torches via `hasFastCatacombTileLos()` so hidden neighbors don't steal the 4 dynamic slots; `drawBatchedEnvTorchFlames()` stamps up to 12 extra visible lit torches as flame-only quads reusing the single computed `SharedEnvTorchFire` template, skipping `terrainHeightAtSim()` on flat Catacombs.
- **Fog of War Disabled on Catacombs**: `updateCatacombFog()` reveals all rooms once and early-outs; `drawBuildingFogOfWar()` and `isHiddenInCatacombRoom()` overhead removed.
- **Distance-Activated `GroupSpawn`s**: Catacomb enemies spawn lazily via `GroupSpawn` rather than instantiating 60+ active AI actors on floor entry.
- **GPU Vertex Skinning for Catacombs Enemies (`SkinnedLitProgram`, `SkinnedShadowProgram`, `SkinnedGlMesh`, `EnemySkinnedCache`, `SkinnedBoneMath`)**: Behind runtime flag `perfEnemySkinned` (default `true`, toggled in debug UI; Level 1 remains untouched on legacy `LitProgram`), merges all 11 `EnemyKind` archetypes into 1 shared `SkinnedGlMesh` VBO per kind + 1 `1024x1024` 4x4 PBR atlas (albedo/normal/ORM) and evaluates 16-bone `uBoneMatrices[16]` matrices via zero-alloc scratch arrays, collapsing enemy cost from ~12–16 DC (bipeds) / 6–8 DC (hounds) to **1 draw call per visible enemy** in both lit and shadow passes (plus zero mid-loop texture rebinds).
- **GPU Vertex Skinning for Hero (`HeroSkinnedCache`, `HeroSkinnedBoneMath`, `PERF_HERO_SKINNED`)**: Behind runtime flag `perfHeroSkinned` (default `true`, toggled in debug UI), reuses `SkinnedLitProgram`, `SkinnedShadowProgram`, `SkinnedGlMesh`, `SkinnedBoneMath`, and `EnemySkinnedCache.SkinnedAcc` with one shared `1024x1024` 4x4 PBR atlas (all 16 `HeroTextures`, ~12 MB VRAM incl. normal/ORM + mips) and a unified 16-bone hero VBO rebuilt only on `HeroSkinnedKey` change (durability wear quantized in 5% steps). Reduces hero draw cost to **1 DC lit + 1 DC shadow** (from ~70–85+ legacy emits on Garrison armor + shield + weapon). Simplification: `capeLower` shares bone 15 (`capeTop`) to stay within `MAX_BONES = 16`.
- **Exact Catacombs Draw-Call Accounting**: `PerfProfiler` subtracts `STAGE_SHADOW`, `STAGE_TRANSPARENT`, `STAGE_FOG`, and `STAGE_OVERLAYS` from residual `Other` so all named categories sum identically to `totalDrawCalls` / `totalTriangles`.
- **Note on 30 FPS Lock**: `ThermalQualityController` / `EffectiveQualityProfile.ECO` caps `targetFps = 30` under moderate thermal throttling or battery saver; vsync quantization also drops 60 -> 30 FPS when frame time exceeds 16.6 ms.

### 5. Pre-Existing Rendering Optimizations
- Flat 4-quad floor around crypt stairwell, chunked static world batching (`StaticBatchChunk`), single-batch `SharedEnvTorchFire` (max 4 map flames in FOV), 512x512 2x2 PCF `ShadowMap`, `sampleSize = 2` normal maps.

### 6. OpenGL ES 3.0 Migration, Memory & Async Loading (2026-12-27)
- **Strict OpenGL ES 3.0 Core**: All 13 GL files migrated to `GLES30` + GLSL `#version 300 es` (`in`/`out`, `fragColor`, `texture()`, core derivatives). `GlDiagnostics` inspects `GL_MAJOR_VERSION` + `glGetStringi(GL_EXTENSIONS, i)` at startup; zero silent ES 2.0 fallback.
- **VAO & Resource Lifecycle**: Cached VAOs in `GlMesh`, `TerrainGlMesh`, `BatchedGlMesh`, `WeaponTrailRenderer`, and `IsometricGLRenderer` (`envFlameVaoId`), tracked atomically in `GlResourceTracker` and cleanly deleted on `dispose()`.
- **Eliminated Duplicate GPU Terrain Buffer**: `CemeteryMeshSet` reuses a single `sharedTerrainMesh` for both `terrainMesh` and `terrainChunks[0]`.
- **Single-Channel Masks**: `GlTextureHelper.uploadLuminanceMask` / `updateLuminanceMask` use `GL_R8` / `GL_RED` / `GL_UNSIGNED_BYTE` (color/SDF RGBA masks use `GL_RGBA8`).
- **Async Catacombs Loading & Chunked GPU Uploads**:
  - `GameViewModel` runs `DungeonGenerator.generate(2, ...)` on `Dispatchers.Default` via `LocationLoadStateMachine` (deduplication, epoch cancellation, max 3 attempts -> explicit `FAILED`).
  - `IsometricGLRenderer` disposes old floor meshes immediately on transition, runs `CatacombMeshBuilder.prepareCpuData()` on a background daemon thread (`mog-mesh-builder`), and uploads chunks on the GL thread within a `4.5 ms/frame` budget (`uploadPreparedChunk()` nulls each chunk's CPU arrays right after VBO upload).
- **Hot-Path Simulation Optimizations**:
  - `DungeonFloor.sampleVerticalAt()` uses `colObsBuckets` + `colObsBaseY` (zero-allocation direct array params) instead of scanning all 1,500+ obstacles on every hero/enemy step.
  - `updateProjectiles()` queries `colBrazierBuckets`, `colObsBuckets`, `colChestBuckets` and skips broken (`!o.alive`) obstacles.
  - `updateCatacombFog()` uses cached `cachedCatDoorById` and early-outs when fog is settled and hero cell / `stateVersion` are unchanged.
  - `hasCatacombSight()` uses `cachedClosedSolidDoors` flat array + segment AABB reject.
  - Hoisted `packIsBlockedFn` eliminates per-step lambda allocations during `PackBrain` updates.

### 7. Maximum Optimization Pass: Batching, Tessellation, Removal of Outlines/Telegraphs & Sim Loop Cleanup (2026-12-28)
- **Removed Visual Overhead (`IsometricGLRenderer.kt`)**: Removed loot outline/sheen rings & beacons and visual enemy attack indicator sectors/cones (`drawEnemyTelegraph`, `drawSector`, `coneFill*`, `coneRim*`) plus the `!e.telegraphActive` culling override; `EnemySim.telegraph*` combat hitboxes and animations remain intact.
- **Transparent Sprite Batching (`SharedEnvTorchFire.kt`, `IsometricGLRenderer.kt`)**: Added `TransparentSpriteBatcher(1024)` to collapse `STAGE_TRANSPARENT` contact shadows, decals, smoke/dust/mist particles, hero torch flame, and ember sprites (with distance + frustum culling) from `41 DC` down to a few batched flushes (also applied in `renderGreyboxFrame`).
- **Merged Catacomb Chunk Walls (`CatacombMeshBuilder.kt`, `IsometricGLRenderer.kt`)**: Added `wallMergedMesh: BatchedGlMesh?` packing `high/low/outer/inner/lowCap` stride-8 data into stride-11 (`lowCap` tinted `0.78, 0.78, 0.80`), reducing opaque/shadow chunk walls from 5 DCs/chunk to 1 DC/chunk while preserving category meshes for `showWallCats`.
- **Batched Wall Torches & Loot Drops (`EnvironmentPropRenderer.kt`, `HeroRenderer.kt`)**: Collapsed `drawWallTorch()` to 3 cached `BatchedGlMesh` calls (`cylSegs = 8`) instead of `10 DC / 360 Tri`; cached batched meshes for dropped gold, iron, bandage, and crypt key, plus `22f` distance + frustum culling on `lootDrops`.
- **Hero & Garrison Armor Poly Reduction (`HeroMeshSet.kt`, `GarrisonArmorMeshSet.kt`)**: Reduced default `buildLoft*` `smoothSubdiv` `2 -> 1`, halved loft/armor/shield/cape radial segments (mace head `42 -> 21` keeping 7-flange symmetry) without altering bone transforms, UVs, or weapon anchors.
- **Real Wall-Clock FPS (`PerfProfiler.kt`, `Level1DebugPanel.kt`, `IsometricGLRenderer.kt`)**: `endFrame` now records real paced wall-clock `avgFrameMs`, `p95FrameMs`, and `currentFps` separately from `renderCpuMs` (`ren=%.1fms` in `CATA DIAG`), removing the misleading CPU-only `240 FPS` readout.
- **Simulation Hot-Path Cleanup (`DungeonSimulation.kt`)**:
  - `activeObstacleAnims` tracks only shaking/breaking obstacles instead of scanning all `floor.obstacles` every tick (`O(active)` vs `O(N)`).
  - `updateGroupActivation` adds an `O(1)` idle fast-path when `enemies` and `activeGroupCount` are empty and hero moves `< 0.35 m`.
  - `updateTorchAmbience` throttles nearest-brazier audio scan to `10 Hz` (or torch toggle) and uses `distSq` before `sqrt` (and `distSq` for ember spawning).
  - `updateCatacombFog` checks settled early-exit before `ensureCatacombDoorCache`.
  - Replaced `.iterator()` loops in `updateProjectiles`, `updateLootDrops`, `updateParticles`, `updateSlashEffects`, `updateDelayedVfx`, `updateGroundDecals`, and `updateWorldTexts` with allocation-free reverse `downTo 0` loops.

### 8. Location 1 Enemy Visuals & Motion Trails (`Shaders.kt`, `HoundTrailRenderer.kt`)
- **Zero-Geometry Emissive Hound Eyes**: Uses shader uniform `uHoundEyeMode` + local vertex coordinates inside `LitProgram.FRAGMENT_SRC` for both legacy and skinned `HOUND` draws (disabled on shadow pass), adding 0 extra triangles and 0 draw calls.
- **Zero-Alloc Batched Hound Trail (`HoundTrailRenderer`)**: Pre-allocates `MAX_SLOTS = 28`, `MAX_POINTS = 8` primitive rings and one dynamic VBO/VAO (`MAX_VERTS = 1176`). `recordMovingHound` skips stationary hounds (`speedSq <= 0.55^2`) with no buffer writes; all active hounds emit 1 batched `GL_TRIANGLES` draw call in the existing additive pass (no shadow rendering).

### 9. High-Detail Textured Props & Actor Fidelity (`HeroMeshSet.kt`, `EnemyMeshSet.kt`, `EnvironmentPropRenderer.kt`, `StaticBatchChunk.kt`, `CatacombMeshBuilder.kt`, `HeroRenderer.kt`)
- **Zero Additional Runtime Allocations / Preserved Batching**: Complex props (coopered barrels, plank-braced crates, vaulted half-cylinder chest lids, sculpted multi-ring rock boulders & rubble clusters, hilted rack swords, fletched crossbow bolts, minted coin stacks, raw iron ore clusters, cylindrical-bow crypt keys, fluted pillars, and cylindrical iron fence/cell bars) are baked once into static chunks (`StaticBatchChunk`, `CatacombMeshBuilder`) or lazy cached `BatchedGlMesh` instances (`EnvironmentPropRenderer`, `HeroRenderer`).
- **Actor Skinned & Legacy Budget**: Restored `smoothSubdiv = 2` and higher radial/ring resolution across `HeroMeshSet` and `EnemyMeshSet` (plus cylindrical shafts in `HeroSkinnedCache`/`EnemySkinnedCache`) while retaining 1-DC GPU vertex skinning (`perfHeroSkinned`, `perfEnemySkinned`) so draw call counts stay flat (`1 DC lit + 1 DC shadow` per skinned character).
- **4x5 Skinned Character PBR Atlases (`1024x1280` NPOT, GLES 3.0 native)**: Expanding `EnemySkinnedCache` (20 slots) and `HeroSkinnedCache` (17 slots) from `4x4` (`1024x1024`) to `4x5` (`1024x1280`) adds ~+25% atlas VRAM (`~15 MB` per atlas incl. albedo/normal/ORM + mips) while keeping **zero mid-draw texture rebinds** and **1 draw call per visible skinned actor**; `shovelTex` accounting corrected to `512x512`. Seven `512x512` `textures/characters/*` PBR pairs are loaded once into `TextureAtlas` for legacy/dropped rendering.

## Remaining Future Device-Level Items
- Convert PNG textures in `app/src/main/assets/` to compressed ETC2/ASTC (KTX2).
- Verify hardware GLES 3.0 execution, R8 (`assembleRelease`), peak RAM, and 60 FPS frame times on target Android devices via `PerfProfiler` Logcat (`GamePerf` / `IronVowGL3`).
