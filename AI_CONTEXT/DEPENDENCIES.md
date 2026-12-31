# Dependencies & Module Boundaries

## Strict Package Boundary Rules
Enforced by `scripts/check-kotlin.mjs` (section 7a):
- `com.example.game` MUST NOT import `com.example.gl.*` or `android.opengl.*`.
- Coordinate systems:
  - `game/` uses ground `(x, z)` or `(x, y)` (in `Level1Data` / `Level1Config`, ground is `(x, y)` and vertical up is `+Z`).
  - `gl/` converts generator coordinates `(x, y, zUp)` to OpenGL `(x, yUp = zUp, z = y)`.

## Runtime Data Flow
1. **`MainActivity` -> `GameViewModel`**:
   - Initializes `GameRepository` (Room DB), `DevTuningRepository`, `SoundSynth`, `DungeonSimulation`.
   - `AppUpdateManager` runs network/APK update checks against `ShenFRusH/MOG` releases.
2. **`IsometricGLRenderer` (GL Thread) <-> `DungeonSimulation` (Synchronized via `simulation.lock`)**:
   - `IsometricGLRenderer.onDrawFrame()` advances `FixedTimestepAccumulator` at 60 Hz (`step(dt)`, max 3 steps/frame), snaps prev state for interpolation, consumes queued `AudioEvent`s via `SoundSynth`, and emits `HudSnapshot` (throttled) to `GameScreen`.
   - Reads `floor`, `hero`, `packBrains`, `groupSpawns`, and `level1` state to render terrain, static batches, trees/fences, enemies, hero, shadow map, cutaway, and ground fog.
3. **`DungeonSimulation` Internal Dependencies**:
   - `Level1CemeteryGenerator`, `CatacombGenerator` (via `CatacombRooms` + `CatacombConfig`), and `DungeonGenerator` produce `DungeonFloor` with lightweight `GroupSpawn` records (`GroupMemberSpawn`) rather than eagerly creating all `EnemySim` instances.
   - `updateGroupActivation()` materializes `GroupSpawn` into `floor.enemies` + `PackBrain` (`packBrains[packId]`), and collapses inactive out-of-combat groups back to `GroupMemberSpawn`.
   - `PackBrain` manages wolf pack FSM, ring slot resolution via `canStand()` callback, and attack token arbitration.
   - `PerfControl`: `FixedTimestepAccumulator`, `ThermalQualityController`, `EffectiveQualityProfile`.
4. **Rendering & Shader Dependencies**:
   - `MeshBuilder` constructs `CemeteryMeshSet` (flat 4-quad terrain mesh around crypt stairwell, `Level1SpatialGrid`, `StaticBatchChunk`, `FenceMeshCache`, `TreeMeshCache`, crypt/storehouse meshes, `StaticFogMaskBuilder` RGBA SDF texture, `WallLightMaskBuilder` luminance SDF mask).
   - `CatacombMeshBuilder` constructs `CatacombMeshSet` (16x16 culled chunks, 1.0m camera-side / 2.5m upper walls, exit stairs, per-room fog overlays) and coordinates with `WallLightMaskBuilder.bakeCatacomb()` on `CatacombData.stateVersion` changes.
   - `TextureAtlas` + `PbrMapGenerator` register material albedo/normal/ORM triplets on `LitProgram`.
   - `GlMesh` / `BatchedGlMesh` coordinate vertex attribute `aColor` state via `LitProgram.aColorConstReady`.
   - `EnemyRenderer` depends on `EnemyMeshSet`, `HeroMeshSet`, `HeroTextures`, `TextureAtlas`, `LitProgram`, and optionally (`useSkinned = !isLevel1 && dbg.perfEnemySkinned`) `SkinnedBoneMath`, `EnemySkinnedCache`, and `SkinnedLitProgram`; `HoundTrailRenderer` draws inside `IsometricGLRenderer`'s additive `STAGE_TRANSPARENT` pass via `BatchedFlameProgram` and `TextureAtlas.radialGlow`.
   - `EnemySkinnedCache` depends on `HeroMeshSet.buildEnemyRawParts()`, `EnemyMeshSet.buildRawParts()`, `HeroTextures.buildEnemyAtlasSources()`, `PbrMapGenerator`, `AssetLoader`, `SkinnedBoneMath`, `SkinnedGlMesh`, and registers its 4x4 PBR atlas on `SkinnedLitProgram` (reusing `LitProgram.FRAGMENT_SRC`, paired with `SkinnedShadowProgram` reusing `ShadowProgram.FRAGMENT_SRC`).
   - `HeroRenderer` depends on `HeroMeshSet`, `HeroTextures`, `TextureAtlas`, `LitProgram`, and optionally (`useSkinned = dbg.perfHeroSkinned`) `HeroSkinnedBoneMath`, `HeroSkinnedCache`, `SkinnedBoneMath`, and `SkinnedLitProgram`.
   - `HeroSkinnedCache` reuses `EnemySkinnedCache.SkinnedAcc`, `SkinnedGlMesh`, `SkinnedLitProgram`, and `SkinnedShadowProgram`, sourcing geometry from `HeroMeshSet.buildHeroRawParts()` and textures from `HeroTextures.buildHeroAtlasSources()`.
   - `EnvironmentPropRenderer` renders Level 1 props/grave shovels and Level 2 dynamic Catacomb furniture/doors/safes.
5. **UI Layer (`ui/`)**:
   - `GameViewModel` coordinates `LocationLoadStateMachine` (`preparing -> generating -> building -> uploading -> ready | failed`) with `DungeonSimulation.asyncLevelTransitionHandler` / `installGeneratedFloor()` and `IsometricGLRenderer` async chunk uploads.
   - `IsometricGLRenderer` uses `GlDiagnostics` + `GlResourceTracker` strictly on GLES 3.0 (`EGL_OPENGL_ES3_BIT_KHR`); surfaces `onGles3Unsupported` cleanly without ES 2.0 fallback.
   - `Level1DebugPanel` & `DevMenuSheet` share `CatacombUnifiedDebugContent` (`CatacombDebugConfig` controls + «Неуязвимость» toggle bound to `DevTuningConfig.godMode`) and launch `CatacombMapDialog`.
   - UI strings belong in `app/src/main/res/values/strings.xml` (verified by `check-kotlin.mjs` for all `R.string.*` references).
