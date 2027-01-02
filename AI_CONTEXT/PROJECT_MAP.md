# Project Map

## Overview
- **Project**: IronVow (`Железный Обет`, repo slug `ShenFRusH/MOG`) — offline 3D isometric dark-medieval action-RPG / roguelite for Android.
- **App ID / Namespace**: `applicationId = "com.aistudio.ironvow.krmxqv"`, `namespace = "com.example"`.
- **Tech Stack**: Kotlin (`2.4.21`), Jetpack Compose (BOM `2026.06.01`), OpenGL ES 3.0 (`GLSurfaceView`, GLSL ES 3.00), Room (`2.7.0` with KSP), Moshi (`1.15.2` codegen), Coroutines (`1.10.2`), Robolectric + JUnit4 unit tests.
- **Secondary Web Preview**: Root Vite + React + TypeScript app (`src/App.tsx`, `src/data/changelog.ts`) displaying release/audit notes. Does not affect the Android APK build.

## Directory Layout
- `app/src/main/java/com/example/`
  - `MainActivity.kt` — single-activity Compose host, permissions, immersive edge-to-edge UI.
  - `game/` — **Pure Kotlin simulation & generation** (strictly zero `com.example.gl` or `android.opengl` imports):
    - `DungeonSimulation.kt` — core 60 Hz fixed-step simulation, combat, centralized `applyHeroHpDamage` invulnerability gate, spatial grids, group activation, enemy AI, A* navgrid, async floor transition hook, HUD snapshot emission.
    - `LocationLoadStateMachine.kt` — thread-safe state machine (`preparing -> generating -> building -> uploading -> ready | failed`) with epoch cancellation, `(floor, seed)` deduplication, bounded retry count, and timing telemetry.
    - `SimEntities.kt` — `HeroSim`, `EnemySim`, `ObstacleSim`, `PropSim`, `ChestSim`, `DungeonFloor` (with optional spatial-bucketed `sampleVerticalAt`), `Level1Data`, `GraveColliderSpec`, `overlapsRotatedBox()`.
    - `PackBrain.kt` — 5 Hz wolf pack FSM (`REST -> ALERT -> SURROUND <-> ATTACK -> RETURN`), slot assignment, attack tokens, obstacle dodging.
    - `GroupSpawn.kt` — `GroupSpawn`, `GroupMemberSpawn`, `EnemySpatialGrid` (8 m neighbor buckets).
    - `Level1Config.kt` — `Level1Config` (zero-arg class avoiding >255-word JVM constructor limit), `LEVEL1_CONFIG` singleton, `Level1RuntimeDebugState`.
    - `CatacombConfig.kt` — modular Level 2 Catacombs config structs (`<= 20` fields/class: `CatacombGenParams`, `CatacombRoomParams`, `CatacombEnemyParams`, `CatacombLootParams`, `CatacombDebugConfig`) and data models (`CatacombData`, `CatacombRoomData`, `CatacombDoorData`, `CatacombStairMeta`, `CatacombStressReport`).
    - `CatacombWallLayout.kt` — pure-Kotlin spawn-locked static wall height (`2.5 m` / `1.2 m` / `1.5 m`), normal orientation, `(D, turnSign)` corridor turn ramp/step, junction `min` solver, and low-wall `< 2.5 m` cap flag generator.
    - `CatacombRooms.kt` — multi-variant interior room populators (`STORAGE`, `RUBBLE`, `LATRINE`, `GREAT_HALL`, `OFFICER_OFFICE`) with 1.5 m walkable clearance BFS validation (`findUnreachableInteractableOrExit`).
    - `Level1CemeteryGenerator.kt`, `CatacombGenerator.kt`, `DungeonGenerator.kt` — procedural Level 1 cemetery, Level 2 Catacombs (`96x96`, seed retry + 500-seed stress runner), and fallback arena generators.
    - `CutawayController.kt` — camera-to-hero cone cutaway and building roof fade controller.
    - `MotionDatabase.kt`, `TrajectoryPredictor.kt`, `LocomotionProfile.kt`, `ArmCollisionSolver.kt` — motion matching locomotion and procedural arm collision avoidance.
    - `LootAndPerks.kt`, `InputState.kt`, `PerformanceControl.kt` — gear/stats/perks, input state, `QualityMode`, `FixedTimestepAccumulator`, `ThermalQualityController`.
  - `gl/` — **OpenGL ES 3.0 renderer, procedural/OBJ meshes, shaders, diagnostics, profiling**:
    - `GlDiagnostics.kt` — runtime ES 3.0 capability check (`glGetStringi`), shader/FBO/GL error logging, and `GlResourceTracker` atomic live GPU counters.
    - `IsometricGLRenderer.kt` — main `GLSurfaceView.Renderer` (strict ES 3.0 gating, `envFlameVaoId`, async background Catacomb CPU mesh build + time-budgeted chunk upload, fixed-step sim stepping, interpolation, culling, shadow/terrain/lit/cutaway/fog/unlit/overlay passes).
    - `Shaders.kt` — GLSL `#version 300 es` programs: `LitProgram`, `SkinnedLitProgram`, `UnlitProgram`, `BatchedFlameProgram`, `TerrainProgram`, `GroundFogProgram`.
    - `ShadowMap.kt` — 512x512 24-bit RGB packed depth shadow FBO (`#version 300 es` `ShadowProgram` & `SkinnedShadowProgram`, `GL_RGBA8` + `GL_DEPTH_COMPONENT24`, strict `EGL_OPENGL_ES3_BIT_KHR` config chooser).
    - `MeshBuilder.kt`, `CatacombMeshBuilder.kt`, `BatchedGlMesh.kt`, `SkinnedGlMesh.kt`, `BatchedMeshBuilder.kt`, `StaticBatchChunk.kt` — GLES 3.0 VAO-backed meshes (including 56 B dual-bone `SkinnedGlMesh`), single shared Level 1 terrain GPU buffer, split CPU-prep (`prepareCpuData` / `prepareStaticBatchChunksCpu`) and incremental GL upload (`uploadPreparedChunk` / `uploadStaticBatchChunk`).
    - `HeroMeshSet.kt`, `HeroRenderer.kt`, `HeroAnimator.kt`, `MotionMatchingAnimator.kt`, `HeroTextures.kt`, `HeroSkinnedBoneMath.kt`, `HeroSkinnedCache.kt`, `GarrisonArmorMeshSet.kt`, `GarrisonArmorTextures.kt` — articulated hero meshes, animations, and 16-bone GPU skinning cache (`PERF_HERO_SKINNED`).
    - `EnemyMeshSet.kt`, `EnemyRenderer.kt`, `EnemySkinnedCache.kt`, `SkinnedBoneMath.kt`, `EnvironmentPropRenderer.kt`, `WeaponTrailRenderer.kt`, `HoundTrailRenderer.kt` — NPC/wolf/prop/Catacomb obstacle meshes, GPU-skinned enemy atlas + 16-bone pose evaluator (`PERF_ENEMY_SKINNED`), zero-alloc additive hound motion trails, & renderers (with VAO + `dispose()`).
    - `FenceMeshCache.kt`, `TreeMeshCache.kt`, `Level1SpatialGrid.kt`, `TerrainChunk.kt`, `TerrainChunkUtils.kt` — chunked spatial culling & instanced/merged geometry.
    - `StaticFogMaskBuilder.kt`, `WallLightMaskBuilder.kt`, `SharedEnvTorchFire.kt`, `PbrMapGenerator.kt`, `ProceduralTextures.kt`, `AssetLoader.kt` — SDF fog collision (`GL_RGBA8`) & single-channel wall light masks (`GL_R8`/`GL_RED`), batched torch fire, PBR texture synthesis & `.obj` loader.
    - `PerfMath.kt`, `PerfProfiler.kt`, `DeviceTelemetry.kt` — zero-alloc frustum/shadow helpers, 7-stage frame profiler with GLES 3.0/GPU resource/transition timings, `peakMemMb` thermal/ADPF/soak telemetry.
  - `data/` — `AppDatabase.kt`, `GameDao.kt`, `Entities.kt`, `GameRepository.kt`, `DevTuningRepository.kt`, `AppJson.kt`.
  - `audio/` — `SoundSynth.kt` (`SoundPool` pre-synthesized WAV effects with 38 ms cooldown, `AudioFocus`, `torch_fire_loop.ogg`).
  - `model/` — `GameModels.kt` (UI snapshots, `EnemyKind`, `WeaponKind`, `ArmorSetId`, `HudSnapshot`, `InteractPrompt`, `CatacombMapSnapshot`, `PerfMetricsSnapshot`, `Level1DebugSnapshot`), `DevTuningConfig.kt`.
  - `ui/` — Jetpack Compose screens (`MainMenuScreen`, `CampScreen`, `ForgeScreen`, `ChronicleScreen`, `GameScreen`, `GameOverlays`, `InventoryOverlay`, `InventoryItemDetailDialog`, `SettingsScreen`) and components (`Level1DebugPanel`, `CatacombUnifiedDebugContent`, `CatacombMapDialog`, `DevMenuSheet`, `UpdateDialog`, `SpeedGraphCard`, `OrnateInventoryChrome`, `GothicComponents`, `GearItemIcon`), theme (`Color`, `Theme`, `Type`).
  - `update/` — `AppUpdateManager.kt` (GitHub Releases JSON + Atom/HTML fallback, CDN allow-list, `StatFs` check, SHA-256 cert verification).
  - `viewmodel/` — `GameViewModel.kt`.
- `app/src/main/assets/` — PBR material/object PNG textures (`albedo` / `normal`), `textures/characters/` (7 `512x512` character PBR pairs derived from turnaround sheets), and `objects/enemies/` (hound, gravedigger, armored guard, split-UV shovel PBR pairs + sculpted `gravedigger_shovel.obj`).
- `src/assets/images/` — 6 Nano Banana character turnaround reference sheets (`hero_origins`, `cemetery_enemies`, `brigands_cultists`, `guards_elites`, `warden_corvus`, `inquisitor_gregor`).
- `app/src/main/res/` — `strings.xml`, mipmaps, `cormorant_garamond.ttf`, `inter.ttf`, `torch_fire_loop.ogg`, XML configs.
- `app/src/test/java/com/example/` — unit tests (`DungeonAndRpgTest`, `PbrAndShadowTest`, `StaticFogMaskBuilderTest`, `AssetLoaderObjTest`, `GameModelsJsonTest`, `InventoryLogicTest`, `AppUpdateManagerTest`, `game/CatacombWallLayoutTest`, `gl/EnemySkinningTest`, `gl/HeroSkinningTest`).
- `scripts/check-kotlin.mjs` — fast Node-based Kotlin & Android XML static preflight check (`npm run lint`).
- `.github/workflows/` — `build-apk.yml`, `generate-debug-keystore.yml`.
