# Project Map

## Overview
- **Project**: IronVow (`Железный Обет`, repo slug `ShenFRusH/MOG`) — offline 3D isometric dark-medieval action-RPG / roguelite for Android.
- **App ID / Namespace**: `applicationId = "com.aistudio.ironvow.krmxqv"`, `namespace = "com.example"`.
- **Tech Stack**: Kotlin (`2.4.21`), Jetpack Compose (BOM `2026.06.01`), OpenGL ES 2.0 (`GLSurfaceView`), Room (`2.7.0` with KSP), Moshi (`1.15.2` codegen), Coroutines (`1.10.2`), Robolectric + JUnit4 unit tests.
- **Secondary Web Preview**: Root Vite + React + TypeScript app (`src/App.tsx`, `src/data/changelog.ts`) displaying release/audit notes. Does not affect the Android APK build.

## Directory Layout
- `app/src/main/java/com/example/`
  - `MainActivity.kt` — single-activity Compose host, permissions, immersive edge-to-edge UI.
  - `game/` — **Pure Kotlin simulation & generation** (strictly zero `com.example.gl` or `android.opengl` imports):
    - `DungeonSimulation.kt` — core 60 Hz fixed-step simulation, combat, physics/collision, spatial grids, group activation, enemy AI, A* navgrid, HUD snapshot emission.
    - `SimEntities.kt` — `HeroSim`, `EnemySim`, `ObstacleSim`, `PropSim`, `ChestSim`, `DungeonFloor`, `Level1Data`, `GraveColliderSpec`, `overlapsRotatedBox()`.
    - `PackBrain.kt` — 5 Hz wolf pack FSM (`REST -> ALERT -> SURROUND <-> ATTACK -> RETURN`), slot assignment, attack tokens, obstacle dodging.
    - `GroupSpawn.kt` — `GroupSpawn`, `GroupMemberSpawn`, `EnemySpatialGrid` (8 m neighbor buckets).
    - `Level1Config.kt` — `Level1Config` (zero-arg class avoiding >255-word JVM constructor limit), `LEVEL1_CONFIG` singleton, `Level1RuntimeDebugState`.
    - `CatacombConfig.kt` — modular Level 2 Catacombs config structs (`<= 20` fields/class: `CatacombGenParams`, `CatacombRoomParams`, `CatacombEnemyParams`, `CatacombLootParams`, `CatacombDebugConfig`) and data models (`CatacombData`, `CatacombRoomData`, `CatacombDoorData`, `CatacombStairMeta`, `CatacombStressReport`).
    - `CatacombRooms.kt` — multi-variant interior room populators (`STORAGE`, `RUBBLE`, `LATRINE`, `GREAT_HALL`, `OFFICER_OFFICE`) with 1.5 m walkable clearance BFS validation (`findUnreachableInteractableOrExit`).
    - `Level1CemeteryGenerator.kt`, `CatacombGenerator.kt`, `DungeonGenerator.kt` — procedural Level 1 cemetery, Level 2 Catacombs (`96x96`, seed retry + 500-seed stress runner), and fallback arena generators.
    - `CutawayController.kt` — camera-to-hero cone cutaway and building roof fade controller.
    - `MotionDatabase.kt`, `TrajectoryPredictor.kt`, `LocomotionProfile.kt`, `ArmCollisionSolver.kt` — motion matching locomotion and procedural arm collision avoidance.
    - `LootAndPerks.kt`, `InputState.kt`, `PerformanceControl.kt` — gear/stats/perks, input state, `QualityMode`, `FixedTimestepAccumulator`, `ThermalQualityController`.
  - `gl/` — **OpenGL ES 2.0 renderer, procedural/OBJ meshes, shaders, profiling**:
    - `IsometricGLRenderer.kt` — main `GLSurfaceView.Renderer` (fixed-step sim stepping, interpolation, frustum/distance culling, shadow map pass, terrain pass, lit PBR pass, cutaway/fog/unlit/overlay passes, Level 1 & Level 2 mesh switching).
    - `Shaders.kt` — `LitProgram` (Cook-Torrance GGX PBR + normal/ORM + 2x2 PCF shadows + cone cutaway), `UnlitProgram`, `BatchedFlameProgram`, `TerrainProgram`, `GroundFogProgram`.
    - `ShadowMap.kt` — 512x512 24-bit RGB packed depth shadow FBO (`ShadowProgram`, `DEFAULT_HALF_EXTENT = 7.2f`).
    - `MeshBuilder.kt`, `CatacombMeshBuilder.kt`, `BatchedGlMesh.kt`, `BatchedMeshBuilder.kt`, `StaticBatchChunk.kt` — `GlMesh` (32 B vertex stride), `BatchedGlMesh` (44 B stride), `TerrainGlMesh` (48 B stride), `CemeteryMeshSet`, `CatacombMeshSet` (16x16 culled chunks, 1.0m/2.5m cutaway walls, exit shaft & physical stairs), `GreyboxMeshSet`.
    - `HeroMeshSet.kt`, `HeroRenderer.kt`, `HeroAnimator.kt`, `MotionMatchingAnimator.kt`, `HeroTextures.kt`, `GarrisonArmorMeshSet.kt`, `GarrisonArmorTextures.kt` — articulated hero meshes & animations.
    - `EnemyMeshSet.kt`, `EnemyRenderer.kt`, `EnvironmentPropRenderer.kt`, `WeaponTrailRenderer.kt` — NPC/wolf/prop/Catacomb obstacle meshes & renderers.
    - `FenceMeshCache.kt`, `TreeMeshCache.kt`, `Level1SpatialGrid.kt`, `TerrainChunk.kt`, `TerrainChunkUtils.kt` — chunked spatial culling & instanced/merged geometry.
    - `StaticFogMaskBuilder.kt`, `WallLightMaskBuilder.kt`, `SharedEnvTorchFire.kt`, `PbrMapGenerator.kt`, `ProceduralTextures.kt`, `AssetLoader.kt` — SDF fog collision & wall light occlusion masks (`bakeLevel1` & `bakeCatacomb`), batched torch fire, PBR texture synthesis & `.obj` loader.
    - `PerfMath.kt`, `PerfProfiler.kt`, `DeviceTelemetry.kt` — zero-alloc frustum/shadow helpers, 7-stage frame profiler, thermal/ADPF/soak telemetry.
  - `data/` — `AppDatabase.kt`, `GameDao.kt`, `Entities.kt`, `GameRepository.kt`, `DevTuningRepository.kt`, `AppJson.kt`.
  - `audio/` — `SoundSynth.kt` (`SoundPool` pre-synthesized WAV effects with 38 ms cooldown, `AudioFocus`, `torch_fire_loop.ogg`).
  - `model/` — `GameModels.kt` (UI snapshots, `EnemyKind`, `WeaponKind`, `ArmorSetId`, `HudSnapshot`, `InteractPrompt`, `CatacombMapSnapshot`, `PerfMetricsSnapshot`, `Level1DebugSnapshot`), `DevTuningConfig.kt`.
  - `ui/` — Jetpack Compose screens (`MainMenuScreen`, `CampScreen`, `ForgeScreen`, `ChronicleScreen`, `GameScreen`, `GameOverlays`, `InventoryOverlay`, `InventoryItemDetailDialog`, `SettingsScreen`) and components (`Level1DebugPanel`, `CatacombUnifiedDebugContent`, `CatacombMapDialog`, `DevMenuSheet`, `UpdateDialog`, `SpeedGraphCard`, `OrnateInventoryChrome`, `GothicComponents`, `GearItemIcon`), theme (`Color`, `Theme`, `Type`).
  - `update/` — `AppUpdateManager.kt` (GitHub Releases JSON + Atom/HTML fallback, CDN allow-list, `StatFs` check, SHA-256 cert verification).
  - `viewmodel/` — `GameViewModel.kt`.
- `app/src/main/assets/` — PBR material/object PNG textures (`albedo` / `normal`).
- `app/src/main/res/` — `strings.xml`, mipmaps, `cormorant_garamond.ttf`, `inter.ttf`, `torch_fire_loop.ogg`, XML configs.
- `app/src/test/java/com/example/` — unit tests (`DungeonAndRpgTest`, `PbrAndShadowTest`, `StaticFogMaskBuilderTest`, `AssetLoaderObjTest`, `GameModelsJsonTest`, `InventoryLogicTest`, `AppUpdateManagerTest`).
- `scripts/check-kotlin.mjs` — fast Node-based Kotlin & Android XML static preflight check (`npm run lint`).
- `.github/workflows/` — `build-apk.yml`, `generate-debug-keystore.yml`.
