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

### 4. Level 2 Catacombs Optimization (`CatacombGenerator.kt`, `CatacombMeshBuilder.kt`, `IsometricGLRenderer.kt`)
- **16x16 Spatial Chunking & Cutaway Split**: `CatacombMeshBuilder` partitions the 96x96 maze into 6x6 = 36 `CatacombChunkGeometry` batches (floor, camera-side `1.0m` lower walls, `2.5m` cone-cut upper walls) culled by frustum + distance each frame, avoiding per-cell draw calls.
- **Distance-Activated `GroupSpawn`s**: Catacomb enemies spawn lazily via `GroupSpawn` (grouped by `EnemyKind`) rather than instantiating 60+ active AI actors on floor entry.
- **Cached Wall-Light Occlusion Mask**: `WallLightMaskBuilder.bakeCatacomb()` runs at floor load and re-bakes only when `CatacombData.stateVersion` increments (door opened/broken), preventing per-frame mask regeneration.

### 5. Pre-Existing Rendering Optimizations
- Flat 4-quad floor around crypt stairwell, chunked static world batching (`StaticBatchChunk`), single-batch `SharedEnvTorchFire` (max 4 map flames in FOV), 512x512 2x2 PCF `ShadowMap`, `sampleSize = 2` normal maps.

## Remaining Future Device-Level Items (From README Roadmap)
- Convert PNG textures in `app/src/main/assets/` to compressed ETC2/ASTC (KTX2).
- Evaluate OpenGL ES 3.0 migration (VAO, UBO, `GL_DEPTH_COMPONENT` shadow FBO, indexed EBO / instancing).
- Verify R8 (`assembleRelease`) and profile real device GPU/CPU via `PerfProfiler` Logcat (`GamePerf`).
