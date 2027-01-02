# Technical Changelog

## 2027-01-01 — Nano Banana Character Reference Sheets, 512x512 PBR Textures & Sculpted Character Models
### Summary
Generated 6 dark-medieval Nano Banana character turnaround reference sheets, authored 11 seamless `512x512` PBR texture pairs (`*_albedo.png` + tangent-space `*_normal.png`) plus a sculpted split-UV `gravedigger_shovel.obj`, expanded `EnemyMeshSet` (23 parts) and `HeroMeshSet` (`hoodCowl`, pointed `helmExecutioner`, shared `EnemyHeroRawParts.nose`), and wired all textures and silhouettes 1:1 across both legacy `LitProgram` and 1-DC GPU-skinned `4x5 (1024x1280)` `SkinnedLitProgram` atlases.

### Assets & Code Changes
- **Reference Sheets (`src/assets/images/`)**: `hero_origins_reference_1798874816449.jpg`, `cemetery_enemies_reference_1798874816721.jpg`, `brigands_cultists_reference_1798874817578.jpg`, `guards_elites_reference_1798874818784.jpg`, `warden_corvus_reference_1798874819558.jpg`, `inquisitor_gregor_reference_1798874821030.jpg`.
- **Textures & OBJ**: Updated `app/src/main/assets/objects/enemies/{hound,gravedigger,armored_guard,shovel}_{albedo,normal}.png` and `gravedigger_shovel.obj`; added `app/src/main/assets/textures/characters/{looter_gambeson,crossbowman_leather,zealot_robe,executioner_apron,warden_plate,inquisitor_plate,hero_brigandine}_{albedo,normal}.png`.
- `app/src/main/java/com/example/gl/EnemyMeshSet.kt` & `HeroMeshSet.kt`: Added 7 enemy parts (`gravediggerHat`, `tatteredMantle`, `looterCap`, `helmArmetVisor`, `miterGreathelm`, `miterCrest`, `inquisitorStole`), upgraded hound/hood/robe/apron/helm/weapon silhouettes (preserving emissive hound eye coords), added `HeroMeshSet.hoodCowl`, moved `nose` to `EnemyHeroRawParts`, and upgraded `helmExecutioner`.
- `app/src/main/java/com/example/gl/ProceduralTextures.kt`, `HeroTextures.kt`, `IsometricGLRenderer.kt`: Loaded all 7 `textures/characters/*` PBR pairs into `TextureAtlas`, added disk-backed `brigandine` & `scoutLeather` loading (`HeroTextures(lit, context)` with JVM fallbacks), and corrected `shovelTex` VRAM accounting to `512x512`.
- `app/src/main/java/com/example/gl/EnemySkinnedCache.kt`, `EnemyRenderer.kt`, `HeroSkinnedCache.kt`, `HeroRenderer.kt`: Parameterized `SkinnedAcc` for rectangular `4x5 (1024x1280)` atlases; stamped all new character PBR textures & disk-baked normal maps; calibrated vertex tints for pre-colored textures; wired `SCOUT_LEATHER` (`scoutLeather`, `hoodCowl`, crossed baldric straps, Ranger cloak) and all 23 enemy parts 1:1 across skinned, legacy, and dropped-gear render paths.
- `app/src/test/java/com/example/AssetLoaderObjTest.kt`: Added JVM tests for `gravedigger_shovel.obj` split UV bands and finite stride-8 buffers across all `EnemyMeshSet.buildRawParts()` and new `HeroMeshSet` parts.

### Verification
- `compile_applet` & `lint_applet` (`tsc --noEmit && node scripts/check-kotlin.mjs && node --test scripts/check-kotlin.test.mjs`): Executed after final edits.
- Gradle APK build (`./gradlew :app:assembleDebug`) & `:app:testDebugUnitTest`: Unavailable in container (missing Android SDK/JDK/Gradle).

## 2027-01-01 — Location-Bound Debug Menu, Torch Brightness 1.5, Removed Step/Trajectory Indicators & Detailed Textured Models
### Summary
Bound debug menu settings cleanly to the active location (`floorNumber`), raised default hero torch brightness to `1.5f`, removed step (`activeFootLock`) and trajectory indicators, and upgraded low-poly/untextured actors, gear, loot, weapons, projectiles, particles, and environment props to sculpted/cylindrical textured geometry while preserving GPU skinning and static/prop batching.

### Code Changes
- `app/src/main/java/com/example/game/CatacombConfig.kt`, `app/src/main/java/com/example/game/Level1Config.kt`: Set default `heroTorchIntensity = 1.5f` and `mmShowTrajectoryDebug = false`.
- `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`, `DevMenuSheet.kt`, `GameScreen.kt`, `MainActivity.kt`, `app/src/main/res/values/strings.xml`: Bound debug panel and dev tuning sheet to active `floorNumber` (`0` = Полигон, `1` = Кладбище, `2` = Катакомбы) and removed trajectory debug toggle.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Removed ground trajectory & `activeFootLock` step indicator rendering; routed dynamic barrels/crates and crossbow bolts through batched `EnvironmentPropRenderer` helpers; textured `ParticleKind.BLOOD` with `textures.debris`.
- `app/src/main/java/com/example/gl/MeshBuilder.kt`, `BatchedMeshBuilder.kt`, `StaticBatchChunk.kt`, `CatacombMeshBuilder.kt`, `EnvironmentPropRenderer.kt`: Closed bottom cylinder caps; added `addRockPolyhedron` organic stone sculpting; upgraded fence/gate/cell bars, barrels, crates, vaulted chest lids, weapon rack swords, crossbow bolts, catacomb pillars, boulders, rubble clusters, and bare trees to detailed batched textured geometry.
- `app/src/main/java/com/example/gl/HeroMeshSet.kt`, `EnemyMeshSet.kt`, `HeroSkinnedCache.kt`, `EnemySkinnedCache.kt`, `HeroRenderer.kt`, `EnemyRenderer.kt`: Restored higher-segment loft/radial counts (`smoothSubdiv = 2`), added enemy raw `cylinder`, replaced boxy weapon shafts/hafts/training-dummy posts and faceted warhammer poll with cylindrical/beveled geometry, upgraded dropped loot meshes (minted coins, rock iron ore, curved crypt key, 16-seg bandages), and removed remaining `textures.white` bindings from hero eyes and executioner visor.

### Verification
- `compile_applet` & `lint_applet` (`tsc --noEmit && node scripts/check-kotlin.mjs && node --test scripts/check-kotlin.test.mjs`): Run after final edits.
- Gradle APK build (`./gradlew :app:assembleDebug`): Unavailable in container (missing Android SDK/JDK/Gradle).

## 2026-12-31 — 10-Build CI Failure Audit & Preflight Checker Hardening
### Summary
Audited the last 10 failed `Build Debug APK` GitHub Actions runs (`#97, #90, #89, #81, #80, #78, #75, #71, #69, #58`) and hardened local Kotlin static preflight verification (`scripts/check-kotlin.mjs`) with an automated `node:test` regression suite (`scripts/check-kotlin.test.mjs`) wired into `npm run lint`.

### Code Changes
- `scripts/check-kotlin.mjs`: Refactored to export `runKotlinChecks(rootDir)`; auto-enrolled uniquely declared project classes into member resolution; added `?` nullable & variable-alias propagation (`val pm = perfMetrics`); added cross-file `private` / `private set` (`INVISIBLE_REFERENCE`) checks; added `NON_PUBLIC_CALL_FROM_PUBLIC_INLINE` checks; generalized exhaustive expression-`when` checks across all project `enum`/`sealed` declarations; added `++`/`--` on function-typed parameters, expanded Compose `return@<lambda>` D8 guards, and unique function arity + swapped positional domain-argument checks.
- `scripts/check-kotlin.test.mjs` *(new)*: Added 11 `node:test` cases covering clean baseline fixtures, all 10 historical CI failure classes, and live repository verification.
- `package.json` & `AI_CONTEXT/BUILD_RULES.md`: Added `"test"` script, chained `check-kotlin.test.mjs` into `"lint"`, and documented expanded preflight rules.

### Verification
- `compile_applet`, `lint_applet` (`tsc --noEmit && node scripts/check-kotlin.mjs && node --test scripts/check-kotlin.test.mjs`), and standalone `node --test scripts/check-kotlin.test.mjs`: Executed after final edits.
- Gradle APK build (`./gradlew :app:assembleDebug`) & `:app:testDebugUnitTest`: Unavailable in sandbox container (verified on GitHub Actions CI upon push).

## 2026-12-31 — CI APK Build & Unit Test Compilation Fix
### Summary
Fixed Kotlin compilation errors blocking GitHub Actions `:app:assembleDebug` and unit test compilation introduced in the Location 1 overhaul, and hardened `scripts/check-kotlin.mjs` so missing `kotlin.math` extension imports are caught preflight.

### Code Changes
- `app/src/main/java/com/example/game/Level1CemeteryGenerator.kt`: Added missing `import kotlin.math.roundToInt` required by `.roundToInt()` at line 1552 (`guardWaypointsX` placement) — root cause of the `:app:compileDebugKotlin` APK build failure on GitHub Actions.
- `app/src/main/java/com/example/game/DungeonSimulation.kt`: Added `internal fun forceTriggerWindupForTest(e: EnemySim, excludeShape: EnemyAttackShape? = null, allowSpecial: Boolean = true)` delegating to `beginEnemyWindup(...)`.
- `app/src/test/java/com/example/DungeonAndRpgTest.kt`: Replaced non-existent `sim.spawnEnemy(...)` calls with `DungeonGenerator.spawnEnemy(...)` and placed sandbox patrol test coordinates in open floor space.
- `scripts/check-kotlin.mjs`: Added `MATH_EXTENSION_SYMBOLS` check (`roundToInt`, `roundToLong`, `pow`, `nextUp`, `nextDown`, `truncate`, `withSign`) to catch missing `kotlin.math.*` imports on dot-receiver calls.

### Verification
- `compile_applet`, `lint_applet`, and `node scripts/check-kotlin.mjs`: Verified clean after fixes.
- Gradle APK build (`./gradlew :app:assembleDebug`): Unavailable in sandbox container; verified via GitHub Actions CI upon push.

## 2026-12-31 — Location 1 «Cemetery» Overhaul: Variable Packs, Hound Trails, Smarter AI & Level Variation (`v1.3.8`)
### Summary
Implemented the 5-part Location 1 difficulty/variety update while preserving XP, baseline enemy stats (other than `ARMORED_GUARD.baseDamage` `17 -> 26`), `EXECUTIONER` behavior, and 3–5 minute pacing; bumped `app.versionPatch` `7 -> 8`.

### Code Changes
- `gradle.properties`: Bumped `app.versionPatch=7` -> `8`.
- `app/src/main/java/com/example/model/GameModels.kt`: Raised `EnemyKind.ARMORED_GUARD.baseDamage` from `17` to `26`.
- `app/src/main/java/com/example/game/Level1Config.kt` & `CatacombConfig.kt`: Replaced `wolvesPerTreeBlock` with `packSizeMin = 3` / `packSizeMax = 5`; added `houndTrailEnabled = true`, `houndTrailPoints = 7`, `houndTrailDurationSec = 0.32f`, `houndTrailAlpha = 0.72f` to `Level1RuntimeDebugState` and `toConfigKotlinSnippet()` / `buildChangesSnippet()`.
- `app/src/main/java/com/example/game/Level1CemeteryGenerator.kt`: Independent random pack size (`3..5`) per tree block; seed-varied Crypt row (`sy in 0..1`) & column keeping `>= 44 m` from spawn, south facing, and `>= 3` clear front cells; `1–2` reachable fenced decoy dead-end alcoves inside `EMPTY` sectors (torch + boulder + optional non-critical yard chest); BFS-routed `ARMORED_GUARD` patrol waypoints between Storehouse and Crypt.
- `app/src/main/java/com/example/game/GroupSpawn.kt`, `SimEntities.kt`, `DungeonGenerator.kt`, `DungeonSimulation.kt`: Added persistent patrol waypoints & feint/combo state; active `GRAVEDIGGER` `IDLE` patrol (`10..14 m`, `0.70 * moveSpeed`, 3–6 s wait), hero movement vector search bias (`+4.5 m`), windup jitter (`0.80..1.30x`), and `20%` feint cancels; `ARMORED_GUARD` waypoint patrol, shape-scaled timings (`CIRCLE` `1.32/1.35`, `LINE` `1.00/1.00`, `CONE` `0.74/0.82`), `15%` feints, and `25%` non-`CIRCLE` combo chains; preserved `EXECUTIONER`.
- `app/src/main/java/com/example/gl/Shaders.kt`, `EnemyRenderer.kt`, `SkinnedBoneMath.kt`, `HoundTrailRenderer.kt` *(new)*, `IsometricGLRenderer.kt`: Shader-only emissive red `HOUND` eyes (`uHoundEyeMode`, zero extra vertices), `IDLE` patrol walking gait, and allocation-free 1-DC additive long-exposure trail ribbons (`HoundTrailRenderer`) skipped on stationary hounds and omitted from shadows.
- `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`: Added Hound Trail toggle/points/duration/alpha sliders & reset wiring in `secAi`.
- `app/src/main/java/com/example/viewmodel/GameViewModel.kt` & `app/src/test/java/com/example/DungeonAndRpgTest.kt`: Updated Location 1 invariants for variable pack size, `cryptSy in 0..1`, decoy alcoves, guard patrols, `GRAVEDIGGER` patrol/jitter, and `ARMORED_GUARD` shape timings/chains/feints.

### Verification
- `compile_applet`, `lint_applet`, & `node scripts/check-kotlin.mjs`: Executed after final edits.
- Gradle APK build (`assembleDebug`) & Android device runtime test: Unavailable in container (requires GitHub Actions CI + Android device).

## 2026-12-28 — Mobile Optimization Pass, Removal of Loot Outlines & Attack Indicators
### Summary
Performed a broad CPU/GPU optimization pass targeting the Level 2 Catacombs profiling baseline (`50 FPS`, `119 DC`, `35,100 Tri`, `sim 1.61 ms`, `Trn 41 DC`, `Chunks 41 DC`, `Torch 10 DC`, `Hero 29,238 Tri`), removed loot sheen/outlines and visual enemy attack indicator sectors/cones (preserving `EnemySim.telegraph*` combat logic), and fixed the CPU-only FPS readout in `PerfProfiler`.

### Code Changes
- `app/src/main/java/com/example/gl/SharedEnvTorchFire.kt`: Added `TransparentSpriteBatcher(1024)` for batched ground/billboard transparent quads.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Removed `coneFill*`/`coneRim*`, `drawEnemyTelegraph`, `drawSector`, loot sheen/beacons, and `!e.telegraphActive` culling override; switched `STAGE_TRANSPARENT` & `renderGreyboxFrame` to `TransparentSpriteBatcher` with distance/frustum culling; switched Catacomb wall opaque/shadow passes to `wallMergedMesh`; added `22f` + frustum culling for `lootDrops`; passed real wall-clock FPS/frame time to `PerfProfiler.endFrame`.
- `app/src/main/java/com/example/gl/CatacombMeshBuilder.kt`: Added `wallMergedMesh: BatchedGlMesh?` merging 5 wall meshes into 1 DC/chunk (`lowCap` tinted `0.78, 0.78, 0.80`) while preserving category meshes for debug coloring.
- `app/src/main/java/com/example/gl/EnvironmentPropRenderer.kt` & `HeroRenderer.kt`: Cached batched meshes for wall torches (3 DCs, `cylSegs = 8`) and dropped gold/iron/bandage/crypt key with `dispose()` cleanup.
- `app/src/main/java/com/example/gl/HeroMeshSet.kt` & `GarrisonArmorMeshSet.kt`: Lowered default loft `smoothSubdiv` (`2 -> 1`) and radial segment/column counts across hero body, armor, cape, helms, shields, and mace head (`42 -> 21`).
- `app/src/main/java/com/example/gl/PerfProfiler.kt` & `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`: Tracked real wall-clock FPS/p95 separately from `renderCpuMs` (`ren=%.1fms`).
- `app/src/main/java/com/example/game/DungeonSimulation.kt`: Added `activeObstacleAnims`, `updateGroupActivation` idle fast-path, `10 Hz` `distSq` `updateTorchAmbience`, early-exit-first `updateCatacombFog`, and reverse `downTo 0` loops replacing `.iterator()` allocations.

### Verification
- `compile_applet` & `lint_applet`: Executed after final edits.
- Gradle APK build (`assembleDebug`) & Android device FPS verification: Unavailable in container (requires GitHub Actions CI + Android device).

## 2026-12-28 — Live In-Game Camera Settings on Paused Level
### Summary
Updated Settings mode so entering Settings from Menu, Camp, or the in-game Pause overlay always opens the currently loaded 3D level paused (`simulation.paused = true`, torch audio paused, inputs cleared) with live camera controls visible over the unobstructed 3D viewport. Wired `DevTuningConfig.cameraSmoothUnits` into `IsometricGLRenderer` so every camera slider drives the live renderer immediately and persists via `DevTuningRepository`.

### Code Changes
- `app/src/main/java/com/example/model/GameModels.kt`: Added `GameOverlay.Settings`.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Wired `cfg.cameraSmoothUnits` into `followTau` (preserving default `0.15f` at `20` u.e.).
- `app/src/main/java/com/example/viewmodel/GameViewModel.kt`: Updated `openSettingsFrom` / `exitSettings` / `closeOverlay` to open the loaded level paused with `GameOverlay.Settings` and restore prior route/`PauseOverlay`; added `updateCameraTuning`, `persistCameraTuning`, and `resetCameraTuning`.
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`: Added `liveCameraPreview` bottom-docked translucent mode (`Камера` / `Прочее` tabs, height toggle, «На паузе» badge, all 7 live camera sliders with active FOV orientation badge, «Сбросить камеру») and included Camera settings in standalone fallback mode.
- `app/src/main/java/com/example/ui/screens/GameOverlays.kt`: Added «Настройки» button (`pause_settings_button`) in `PauseOverlay`.
- `app/src/main/java/com/example/ui/screens/GameScreen.kt` & `app/src/main/java/com/example/MainActivity.kt`: Wired `GameOverlay.Settings` and hid HUD, vignette, damage flash, floating numbers, and Level 1 note while Settings is open.
- `app/src/main/res/values/strings.xml`: Added Russian strings for camera settings and pause menu entry.

### Verification
- `compile_applet` & `lint_applet`: Executed after final edits.
- Gradle APK build (`assembleDebug`) & Android device runtime check: Requires GitHub Actions CI + Android device verification.

## 2026-12-28 — Static Directional Wall Heights, Corridor Turn Transitions & Low Wall Caps (`v1.3.7-catacombs`)
### Summary
Replaced both dynamic cutaway walls and the previous passage-face-only/black-void experiment on Level 2 (Catacombs) with a static spawn-locked wall architecture (`CatacombWallLayout` + `CatacombMeshBuilder`): `+X/-Y` straight walls at `2.5 m` (inward normal, no top cap), `-X/+Y` straight walls at `1.2 m` (outward normal, reversed winding, `0.22 m` top cap), general `(incomingDir D, turnSign)` corridor turn rules across all 4 axes (3 m smooth `2.5→1.2 m` inner corner ramp, `1.5 m` outer corner approach with sharp `2.5 m` corner jump), `min`-candidate junction continuity across T-junctions/4-way crosses/dead-ends, unchanged physical tile collision, and a live «Показать категории стен» debug toggle. Kept `HeroSkinnedBoneMath.kt` hero visibility fix intact and bumped `app.versionPatch` (`6` -> `7`).

### Code Changes
- `gradle.properties`: Bumped `app.versionPatch=6` -> `7`.
- `app/src/main/java/com/example/game/CatacombWallLayout.kt` *(new)*: Pure-Kotlin wall solver (`computeSpawnAxes`, `build`, `CatacombWallCategory`, `CatacombWallSide`, `CatacombWallFaceSpec`).
- `app/src/main/java/com/example/game/CatacombConfig.kt` & `Level1Config.kt`: Added `CatacombData.spawnYaw`, `Level1RuntimeDebugState.debugShowWallCategories`, and diff snippet export.
- `app/src/main/java/com/example/model/GameModels.kt`: Restored `Biome.CATACOMBS` `fogR/G/B = (0.02f, 0.02f, 0.025f)`.
- `app/src/main/java/com/example/gl/CatacombMeshBuilder.kt`: Emits per-category wall VBOs (`wallHighMesh`, `wallLowMesh`, `wallOuterCornerMesh`, `wallInnerCornerMesh`) and `wallLowCapMesh` strictly for `< 2.5 m` edges + low convex corner squares.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Restored `biome.fog*` clear color and wired per-category rendering, debug category tinting, and shadow pass.
- `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`: Added «Показать категории стен» switch and color legend.
- `app/src/test/java/com/example/game/CatacombWallLayoutTest.kt` *(new)*: Unit tests for spawn axes, straight walls, all 8 corridor turn `(D, turnSign)` cases, T-junctions/dead-ends, low-wall caps, collision grid, and debug diff.

### Verification
- `compile_applet` & `lint_applet`: Executed after final edits.
- Gradle unit tests (`CatacombWallLayoutTest`, `HeroSkinningTest`) & APK build (`assembleDebug`): Require GitHub Actions CI + Android device verification.

## 2026-12-28 — GPU Vertex Skinning for Catacombs Enemies (`PERF_ENEMY_SKINNED`, `v1.3.3-catacombs`)
### Summary
Implemented 1-draw-call GPU dual-bone vertex skinning for all 11 enemy archetypes on Level 2 (Catacombs) & greybox mode behind runtime toggle `perfEnemySkinned` (default `true`), leaving Level 1 rendering, `HeroRenderer`/`HeroAnimator`, AI, collisions, and animation formulas unchanged. Also completed `PerfMetricsSnapshot` / `PerfProfiler` Catacomb actor subcategory wiring (`Chests`, `Shovels`, `Hero`, `ProjPart`, `Loot`, `Ui`) and bumped `app.versionPatch` (`2` -> `3`).

### Code Changes
- `gradle.properties`: Bumped `app.versionPatch=2` -> `3`.
- `app/src/main/java/com/example/gl/SkinnedGlMesh.kt` *(new)*: 56-byte strided VBO + cached `litVaoId`/`shadowVaoId` supporting 2 bones + blend weight per vertex.
- `app/src/main/java/com/example/gl/SkinnedBoneMath.kt` *(new)*: Pure-Kotlin 16-bone column-major matrix evaluator matching `EnemyRenderer` formulas 1:1.
- `app/src/main/java/com/example/gl/EnemySkinnedCache.kt` *(new)*: Single `1024x1024` 4x4 PBR atlas (albedo + normal + ORM) + 1 shared `SkinnedGlMesh` per `EnemyKind` with baked tints and dual-bone seam weights.
- `app/src/main/java/com/example/gl/Shaders.kt` & `app/src/main/java/com/example/gl/ShadowMap.kt`: Added `SkinnedLitProgram` (reusing `LitProgram.FRAGMENT_SRC`, 84 vertex uniform vec4s) and `SkinnedShadowProgram` (reusing `ShadowProgram.FRAGMENT_SRC`), plus `LitProgram.invalidateMaterialCache()`.
- `app/src/main/java/com/example/gl/MeshBuilder.kt`, `HeroMeshSet.kt`, `EnemyMeshSet.kt`, `HeroTextures.kt`: Exposed `internal` raw geometry & scaled material source builders without duplicating existing definitions.
- `app/src/main/java/com/example/gl/EnemyRenderer.kt` & `IsometricGLRenderer.kt`: Routed Catacomb & greybox enemy lit/shadow passes through `SkinnedLitProgram`/`SkinnedShadowProgram` when `perfEnemySkinned == true`; added missing Catacomb actor subcategory counters (`Hero`, `Loot`, `ProjPart`, etc.).
- `app/src/main/java/com/example/game/Level1Config.kt`, `CatacombConfig.kt`, `model/GameModels.kt`, `gl/PerfProfiler.kt`, `ui/components/Level1DebugPanel.kt`: Added `perfEnemySkinned` flag, UI toggle (`Скиннинг врагов (1 DC)`), diff export, and `PerfMetricsSnapshot` subcategory fields.
- `app/src/test/java/com/example/gl/EnemySkinningTest.kt` *(new)*: Unit tests for bone matrices, dual-bone blending, `EnemyKind` model scales, shader uniform budget, and debug diff output.

### Verification
- `compile_applet` & `lint_applet`: Executed after final edits.
- Gradle APK build & on-device Catacombs FPS/visual inspection: Requires GitHub Actions CI build + Android device testing.

## 2026-12-27 — Catacombs Perf Profiler Refinement & Enemy Rendering Cost Audit
### Summary
Refined Catacomb diagnostics in `Level1DebugPanel` and `PerfProfiler` by replacing the generic «Other» category with explicit subcategories (Chests, Shovels, Hero, Projectiles/Particles, Loot, UI3D) and adding `stagesSum` verification against frame time. Analyzed enemy rendering complexity and outlined a batching/merging plan.

### Code Changes
- `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`: Expanded `CatacombPerfDiagCard` to display explicit per-category breakdown, `stagesSum` next to `avg`, and `drawCallsPerEnemy` / `triPerEnemy`.

### Verification
- `compile_applet`: Build succeeded.
- `lint_applet`: `[check-kotlin] Verified 92 Kotlin files, 2 singleton(s), 282 class/object defs, and 11 XML files: OK`.
### Summary
Added Step A diagnostic visibility inside `Level1DebugPanel` (shown when `floorNumber == 2`) and `GamePerf` logcat output without altering Level 1 behavior or introducing `PERF_CATA_*` optimizations yet. Bumped `app.versionPatch` from `0` to `1` (`1.3.1-catacombs`).

### Code Changes
- `gradle.properties`: Bumped `app.versionPatch=0` -> `1`.
- `app/src/main/java/com/example/model/GameModels.kt`: Added 17 Catacomb draw/tri/visible breakdown fields to `PerfMetricsSnapshot` and `lastStepAiUpdates` / `lastStepPathCalcs` to `Level1DebugSnapshot`.
- `app/src/main/java/com/example/gl/PerfProfiler.kt`: Added zero-alloc Catacomb breakdown counters (`inCatacombsFrame`, chunks, torches, dynamic obstacles, props, enemies, derived other), `CATA ...` logcat line, and snapshot population; fixed `Log.i(...)` closing parenthesis.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Set `perfProfiler.inCatacombsFrame = isCatacombs` and measured `lit.drawCalls`/`lit.triangleCount` deltas and visible counts for Catacomb chunks, wall torches, dynamic obstacles, props, and enemies.
- `app/src/main/java/com/example/game/DungeonSimulation.kt`: Wired `lastStepAiUpdates` and `lastStepPathCalcs` into both `Level1DebugSnapshot` instantiations.
- `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`: Added defaulted `floorNumber`, `perfMetrics`, and `level1Snapshot` parameters and compact Russian `CatacombPerfDiagCard` (FPS, `visibleObjects`, total DC/Tri/lights, category breakdown, CPU stage timings, active/collapsed groups, AI/path counts, and «Копировать» button).
- `app/src/main/java/com/example/ui/screens/GameScreen.kt`: Passed `floorNumber = hud.floor` and `perfMetrics = hud.perfMetrics` to `Level1DebugPanel`.

### Verification
- `compile_applet`: Build succeeded.
- `lint_applet`: `[check-kotlin] Verified 92 Kotlin files, 2 singleton(s), 282 class/object defs, and 11 XML files: OK`.
- Runtime device metrics & Gradle APK build: Unavailable in container (requires GitHub Actions CI + Android device).

## 2026-12-27 — Permanent Application of Catacombs & AI Debug Tuning Diffs
### Summary
Applied all user-tuned parameters from the debug diff (Catacomb lighting, generation, room counts, enemy population, Level 1 debug/AI settings, and god mode) as the new permanent code defaults across `CatacombConfig.kt`, `Level1Config.kt`, and `DevTuningConfig.kt`.

### Code Changes
- `app/src/main/java/com/example/game/CatacombConfig.kt`: Updated default values in `CatacombGenParams` (`corridorWidth = 2`, `maxTurns = 3`, torch spacing), `CatacombRoomParams` (storage, rubble, latrine, prison counts), `CatacombEnemyParams` (patrols, weak/strong enemy counts, latrine chance), and `CatacombLightingParams` (`heroTorchIntensity = 0.797f`, `ambientScale = 1.399f`, `exposure = 0.803f`, `minBrightness = 0.0f`, fog start/end, shadow strength/hysteresis, fill light, SDF occlusion parameters, extra flames, and pillar inset/offset).
- `app/src/main/java/com/example/game/Level1Config.kt`: Updated `Level1RuntimeDebugState` defaults (`maxDynamicLights = 4`, `perfShadowsEnabled = false`, AI polling Hz, and activation/leash radii).
- `app/src/main/java/com/example/model/DevTuningConfig.kt`: Set `godMode = true` by default.

### Verification
- `compile_applet` & `lint_applet`: Build and Kotlin static check succeeded (`92` files, `OK`).
- Gradle APK build: Requires GitHub Actions CI.

## 2026-12-27 — Level 2 Catacombs Lighting Fine-Tuning Debug Controls & Copy Changes Button
### Summary
Exposed all Level 2 Catacombs lighting, SDF wall occlusion, shadow, extra-flame, atmosphere, and wall/torch-generation parameters in the shared debug menu with live runtime updates, plus a «Копировать изменения» button that copies a Locale.US Kotlin snippet of only changed values for permanent hardcoding.

### Code Changes
- `app/src/main/java/com/example/game/CatacombConfig.kt`: Added `CatacombLightingParams` (18 fields, `<= 20`), attached `lighting` to `CatacombDebugConfig`, and added `buildChangesSnippet(seed, level1State, godMode)` (Locale.US decimal dots, emits only diffs vs defaults with `// regen` hints).
- `app/src/main/java/com/example/game/CatacombRooms.kt`: Replaced hardcoded `0.54f` Great Hall pillar torch offset with `cfg.lighting.pillarTorchOffsetM.coerceIn(0.46f, 0.72f)`.
- `app/src/main/java/com/example/gl/WallLightMaskBuilder.kt` & `app/src/main/java/com/example/gl/CatacombMeshBuilder.kt`: Added optional `pillarInsetM` / `pillarMaskInsetM` parameter to `snapshotCatacombBlockers()`, `bakeCatacomb()`, `prepareCpuData()`, and `build()`.
- `app/src/main/java/com/example/gl/Shaders.kt`: Added `uOccParams` (`minAtt`, `smoothLo`, `smoothHi`, `maxSteps`) and `uFillScale` (`<0` keeps auto formula) uniforms in `LitProgram` and `FRAGMENT_SRC`.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Wired all 18 `CatacombLightingParams` live into lighting, `beginLitPass()`, `updateEnvTorchLightSlots()`, `updateDominantShadowLight()`, `drawBatchedEnvTorchFlames()` (`maxExtraEnvFlames = 24`), and automatic async wall-light mask rebake on `pillarMaskInsetM` change.
- `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`: Added «Копировать изменения» chip (`LocalClipboardManager` + 2.2s green confirmation), `playerTorchRadiusCells` slider in `«Свет и тени (производительность)»`, and new collapsible section «Тонкая настройка света (Катакомбы)» covering all 18 lighting params + 4 `gen` wall/torch sliders + «Сброс света».

### Verification
- `compile_applet`: Build succeeded.
- `lint_applet`: `[check-kotlin] Verified 92 Kotlin files, 2 singleton(s), 282 class/object defs, and 11 XML files: OK`.
- Gradle APK build & on-device visual check: Unavailable locally (requires GitHub Actions CI build).

## 2026-12-27 — Level 2 Catacombs Lighting Audit Fixes (10 Items)
### Summary
Fixed the 10 highest-impact lighting issues identified in the Catacombs audit while preserving single-torch `SharedEnvTorchFire` calculation and dynamic light budget parity with Level 1.

### Code Changes
- `app/src/main/java/com/example/game/CatacombGenerator.kt` & `app/src/main/java/com/example/game/CatacombRooms.kt`: Mounted corridor, start-room, prison, storage, rubble, great hall, and office torches only on verified solid full-height (`2.5m`, non-cutaway) walls away from doorways/cell bars; shifted Great Hall pillar sconces outward (`0.54f`).
- `app/src/main/java/com/example/gl/WallLightMaskBuilder.kt` & `app/src/main/java/com/example/gl/CatacombMeshBuilder.kt`: Restored async `512px` Catacomb wall-light mask (`~0.19 m/texel`), inset pillar SDF cores (`0.10f`), and added `snapshotCatacombBlockers()` + `bakeCatacombFromSnapshot()` for thread-safe async rebakes.
- `app/src/main/java/com/example/gl/SharedEnvTorchFire.kt`: Added `stampFlameOnlyInstance()` reusing the canonical single-torch template without ground glow quads.
- `app/src/main/java/com/example/gl/Shaders.kt`: Skipped `sampleLightWallOcclusion()` when `att <= 0.025`, reduced ray-march iterations (`14 -> 10`, `min step 0.20`, `0.90 * dWall`), widened `smoothstep(0.02, 0.12, dWall)` to match SDF texel spacing, and attenuated unshadowed `fillDiff` underground when `uMoonIntensity <= 0.001`.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Snapshotted blockers on GL thread & reset `catacombMaskQueuedVersion = -1` on failure/obsolete gen; aligned `playerRadM`, torch intensity (`1.52f`), and `Biome.CATACOMBS` ambient/fog colors; added fast tile LOS priority (`hasFastCatacombTileLos`) in `updateEnvTorchLightSlots()`; stamped up to `12` lightweight flame-only visible lit torches beyond active light slots; treated Catacombs as flat `y = 0f` in `drawBatchedEnvTorchFlames()`; added hysteresis + downward fallback in `updateDominantShadowLight()`.

### Verification
- `compile_applet` & `lint_applet`: Executed after edits.
- Gradle APK build & on-device lighting/FPS check: Requires CI rebuild and device testing.

## 2026-12-27 — Catacombs Performance, Single-Height Walls, Fog Removal & AI Debug Controls
### Summary
Removed double-layered cutaway walls (keeping only screen-facing `1.0m` walls and far `2.5m` walls with backface culling ON), disabled fog of war on Catacombs, aligned Catacombs dynamic lighting & shadow optimization with Level 1 (including spatial brazier/obstacle/prop buckets and async 256px wall-light mask rebakes), and added Russian enemy AI / logic polling frequency and lighting performance sections to the debug menu.

### Code Changes
- `app/src/main/java/com/example/gl/CatacombMeshBuilder.kt`: Removed `wallUpperCutMesh`/`wallUpperCutData`/`wallUpperAccs`; added 16x16 `brazierBuckets`, `dynamicObsBuckets`, `propBuckets`, `chunkRangeForRadius()`, and `buildSpatialBuckets()`; lowered Catacomb wall-light mask bake resolution from `512` to `WallLightMaskBuilder.DUNGEON_RESOLUTION` (`256`).
- `app/src/main/java/com/example/game/DungeonSimulation.kt`: Updated `updateCatacombFog()` to mark all rooms revealed (`fogAlpha = 0f`) once per floor load/`stateVersion` and return immediately.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Added async `PendingCatacombMask` rebake on `meshBuildExecutor` (`glTexSubImage2D` upload); populated `CatacombMeshSet` spatial buckets; switched Catacombs to `dbg.maxDynamicLights - 1`, `dbg.envTorchRadiusCells`, `dbg.perfLightShaderOpt`, `dbg.perfNormalMapsEnabled`, `dbg.perfShadowsEnabled`, `dbg.perfShadowOpt`, and `dbg.torchWallOcclusionEnabled`; removed `wallUpperCutMesh`, cutaway cone uniforms, `glDisable(GL_CULL_FACE)`, and `drawBuildingFogOfWar()`; forced `isHiddenInCatacombRoom()` to return `false`; added selective dynamic-obstacle shadow pass using `dynamicObsBuckets`.
- `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`: Added `level1DebugState`/`onUpdateLevel1DebugState` parameters, `DebugSwitchRow`, collapsible section «ИИ врагов и частота опроса» (full/idle Hz, radii, leash, pack Hz/pause/ring, staggered AI, pack debug, reset chip), and «Свет и тени (производительность)».
- `app/src/main/java/com/example/ui/components/DevMenuSheet.kt` & `app/src/main/java/com/example/MainActivity.kt`: Wired `level1DebugState` and `viewModel::updateLevel1DebugState` through `DevTuningOverlay` into `CatacombUnifiedDebugContent`.

### Verification
- `grep` check confirmed zero remaining `wallUpperCut` / `wallUpperAccs` references in `app/src/`.
- `compile_applet` & `lint_applet`: Executed after edits.
- Gradle APK build & on-device 60 FPS check: Requires CI rebuild and device testing (container lacks JDK/Android SDK/Gradle).

## 2026-12-27 — Fix Catacombs Generation Crash (`Random range is empty: [1, 1).`)
### Summary
Fixed deterministic `IllegalArgumentException: Random range is empty: [1, 1).` during Level 2 Catacombs generation when attaching a 3-cell-wide room (latrine, `lw = rng.nextInt(3, 5)`) to a north/south corridor.

### Code Changes
- `app/src/main/java/com/example/game/CatacombGenerator.kt`: Replaced `rng.nextInt(1, (if (doorHoriz) rw else rh) - 2)` with a span-safe `when` (`wallSpan <= 2 -> 0`, `wallSpan == 3 -> rng.nextInt(0, 2)`, `else -> rng.nextInt(1, wallSpan - 2)`), keeping the 2-cell doorway strictly inside the room wall.

### Verification
- `grep` audit of all non-literal two-arg `nextInt(from, until)` calls across `app/src/main/java/`.
- `compile_applet` & `lint_applet`: Executed after edit.
- Gradle APK build & on-device Level 2 entry test: Requires CI rebuild and test on device.

## 2026-12-27 — Fix CI Run #81 `:app:dexBuilderDebug` (`$$$$$NON_LOCAL_RETURN$$$$$`) Failure
### Summary
Removed the labeled `return@key` inside `IsometricGameView()` (`key(initialMsaaSamples) { ... }`), the sole labeled return inside an inline `@Composable` lambda in the project, which triggered an invalid synthetic non-local return marker (`$$$$$NON_LOCAL_RETURN$$$$$`) during Kotlin/Compose compilation and caused D8 to fail on `IsometricGLRendererKt.class`.

### Code Changes
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Moved `supportsGles3` check outside `key(initialMsaaSamples)`, replaced `if (!supportsGles3) { ... return@key }` with an explicit `if / else`, and extracted the GLES 3.0 rendering subtree into `private @Composable fun IsometricGles3SurfaceView(...)` while preserving `setEGLContextClientVersion(3)`, `MsaaEglConfigChooser`, `remember`, `DisposableEffect`, and single renderer/`GLSurfaceView` ownership.
- `scripts/check-kotlin.mjs`: Added static preflight check `7j` forbidding `return@key`, `return@remember`, `return@LaunchedEffect`, `return@DisposableEffect`, and `return@SideEffect`.

### Verification
- `compile_applet` & `lint_applet`: Executed after edits.
- Gradle `./gradlew clean assembleDebug` & GitHub Actions push/re-run: Unavailable locally (no JDK, Android SDK, Gradle, or `.git` repository in container).

## 2026-12-27 — Fix CI Run #80 `:app:compileDebugKotlin` Visibility Errors
### Summary
Resolved all 5 `INVISIBLE_REFERENCE` errors in GitHub Actions Run `#80` (commit `e0f8655d3826ffdf4b8a1f659a3ad15edd3a88d7`) where `GameViewModel.kt` accessed `DungeonSimulation`'s `private`/`private set` properties (`runSeed`, `sandboxMode`, `runEnded`).

### Code Changes
- `app/src/main/java/com/example/game/DungeonSimulation.kt`: Added `currentRunSeed(): Long` (synchronized read) and extended `installGeneratedFloor(...)` with optional `resetHeroStats: Boolean = false` and `newRunSeed: Long? = null` to atomically update `runSeed`, `sandboxMode`, `runEnded`, and hero vitals under `synchronized(lock)`.
- `app/src/main/java/com/example/viewmodel/GameViewModel.kt`: Replaced direct `simulation.runSeed`, `simulation.sandboxMode = ...`, and `simulation.runEnded = ...` accesses in `startAsyncLevel2Load()` and `regenerateLevel2()` with `simulation.currentRunSeed()` and `installGeneratedFloor(...)` parameters.

### Verification
- `compile_applet` & `lint_applet`: Executed after edits.
- Gradle APK build (`./gradlew :app:assembleDebug`): Not run locally (no JDK/Android SDK in container); requires CI re-run.

## 2026-12-27 — Full OpenGL ES 3.0 Migration, Async Loading, Optimization & Invulnerability Toggle
### Summary
Migrated the entire Android OpenGL renderer from ES 2.0 to strict OpenGL ES 3.0 (`GLSL #version 300 es`, zero `GLES20` remaining, zero silent ES 2.0 fallback), decoupled Level 2 Catacomb generation/mesh-building/GPU uploads into an async epoch-cancelled state machine with `4.5 ms/frame` chunked uploads, eliminated duplicate terrain GPU copy, migrated single-channel masks to `GL_R8`, optimized collision/projectile/fog/sight/pack hot paths, centralized `godMode` HP gating while preserving combat reactions, and added a «Неуязвимость» toggle in the debug menu.

### Key Files Modified / Added
- Added: `GlDiagnostics.kt`, `LocationLoadStateMachine.kt`, `AI_CONTEXT/TECH_NOTES_RU.md`.
- Migrated to GLES 3.0: `AndroidManifest.xml`, `ShadowMap.kt`, `Shaders.kt`, `PbrMapGenerator.kt`, `BatchedGlMesh.kt`, `MeshBuilder.kt`, `CatacombMeshBuilder.kt`, `StaticBatchChunk.kt`, `WeaponTrailRenderer.kt`, `EnvironmentPropRenderer.kt`, `EnemyRenderer.kt`, `HeroRenderer.kt`, `ProceduralTextures.kt`, `HeroTextures.kt`, `WallLightMaskBuilder.kt`, `IsometricGLRenderer.kt`, `scripts/check-kotlin.mjs`.
- Async loading / optimization / godMode / telemetry / UI: `GameModels.kt`, `DeviceTelemetry.kt`, `PerfProfiler.kt`, `SimEntities.kt`, `DungeonSimulation.kt`, `GameViewModel.kt`, `Level1DebugPanel.kt`, `DevMenuSheet.kt`, `MainActivity.kt`, `GameScreen.kt`.
- Tests: `PbrAndShadowTest.kt` (GLSL ES 3.00 & strict EGL ES 3.0 config tests), `DungeonAndRpgTest.kt` (`LocationLoadStateMachine`, `godMode` lightning survival, `sampleVerticalAt` spatial parity).

### Verification
- `compile_applet` & `lint_applet`: Executed after final edits.
- Gradle APK build (`./gradlew :app:assembleDebug`), `:app:testDebugUnitTest`, hardware GLES 3.0 execution, and real-device 60 FPS measurements: Not run locally (no JDK/Android SDK/device in container).

## 2026-12-27 — Fix CI Run #78 `:app:compileDebugKotlin` Failures
### Summary
Resolved all Kotlin compiler errors reported in GitHub Actions Run `#78` (commit `76d592c8aca29eb2f3fee8ffc6e03f07a4500cde`) and added corresponding static preflight guards to `scripts/check-kotlin.mjs`.

### Code Changes
- `app/src/main/java/com/example/game/CatacombGenerator.kt`: Fixed `placePrisonBranch` ID allocation from `nextRoomId++` / `nextDoorId++` / `nextObsId++` on `() -> Int` lambda parameters to `nextRoomId()` / `nextDoorId()` / `nextObsId()`.
- `app/src/main/java/com/example/game/CatacombConfig.kt`: Implemented `tAt(wx, wz)` and `heightAt(wx, wz)` on `CatacombStairMeta` so `DungeonSimulation.kt` and `DungeonAndRpgTest.kt` exit-stair elevation/trigger queries compile and match stair geometry.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Passed missing `cat` argument at 4 `isHiddenInUnenteredRoom(...)` calls in the lit item/chest pass, and fixed swapped argument order `(o.x, o.z, cat)` in `isHiddenInCatacombRoom(...)` inside the shadow pass.
- `app/src/main/java/com/example/gl/StaticBatchChunk.kt` & `app/src/main/java/com/example/gl/StaticFogMaskBuilder.kt`: Added all 17 `ObstacleKind.CATACOMB_*` branches to make `when` expressions exhaustive.
- `scripts/check-kotlin.mjs`: Added `CatacombStairMeta`/`CatacombDebugConfig`/`CatacombMapSnapshot` to `CHECKED_MEMBER_TYPES`, plus checks for non-exhaustive `ObstacleKind` `when` blocks and `++`/`--` on function-typed parameters.

### Verification
- `compile_applet` & `lint_applet`: Executed after final edits.
- Gradle APK build (`./gradlew :app:assembleDebug`) & Android unit tests (`:app:testDebugUnitTest`): Not run locally (no JDK/Android SDK in container).

## 2026-12-27 — Level 2 «Катакомбы» (v1.3.0)
### Summary
Implemented procedural Level 2 «Катакомбы» (`Biome.CATACOMBS`, `floorNumber == 2`, version `1.3.0`) connected seamlessly from Level 1 Crypt's descending staircase without altering Level 1 cemetery gameplay or `signingConfigs`. Includes deterministic `96x96` dungeon generation with 3-4 turn spine + dead-end branches, 6 room archetypes with >= 3 variants each and 1.5 m clearance validation, distance-activated `GroupSpawn` patrols & garrisons, destructible barricades/dummies/locked storage doors, Officer Office safe/key gating, Prison bar-sight & per-room fog-of-war, physical `0.20x0.25m` exit stairs, OpenGL chunked 3D cutaway rendering + wall-occlusion masks, cleaned Russian debug menu (`CatacombUnifiedDebugContent`), interactive Canvas top-down map (`CatacombMapDialog`), and automated 500-seed & simulation unit tests.

### Code Changes
- **New files**:
  - `app/src/main/java/com/example/game/CatacombConfig.kt` — compact modular configs (`<= 20` fields/class) and Catacomb entities/reports.
  - `app/src/main/java/com/example/game/CatacombRooms.kt` — room variant templates and BFS >= 1.5 m clearance verification.
  - `app/src/main/java/com/example/game/CatacombGenerator.kt` — deterministic 96x96 generator, validator, and 500-seed stress harness.
  - `app/src/main/java/com/example/gl/CatacombMeshBuilder.kt` — 16x16 chunked mesh builder, 1.0m/2.5m wall split, exit shaft & physical stairs, fog quads.
- **Modified files**:
  - `gradle.properties`: Bumped `app.versionMajor=1, app.versionMinor=3, app.versionPatch=0, app.versionStage=catacombs`.
  - `app/src/main/java/com/example/game/DungeonGenerator.kt` & `DungeonSimulation.kt`: Routed `floorNumber == 2` to `CatacombGenerator`, connected Level 1 crypt fade transition -> Level 2, added room FoW + Prison bar-sight (`0.50f`), doors/wardrobes/weapon racks/safes/Officer Key interactions, exit stair descent -> `level2Ended`, and `getCatacombMapSnapshot()`.
  - `app/src/main/java/com/example/game/SimEntities.kt` & `app/src/main/java/com/example/model/GameModels.kt`: Added Catacomb obstacle kinds (`200/120/60` HP destructibles), `HeroSim.hasCatacombKey` / `level2Ended`, `InteractPrompt` subtypes, and `CatacombMapSnapshot` DTOs.
  - `app/src/main/java/com/example/gl/WallLightMaskBuilder.kt`, `EnvironmentPropRenderer.kt`, `IsometricGLRenderer.kt`: Added Catacomb wall-occlusion baking/rebaking, dynamic obstacles & shadow pass, `moonIntensity = 0f`, chunk culling, and room fog overlays.
  - `app/src/main/res/values/strings.xml`, `app/src/main/java/com/example/viewmodel/GameViewModel.kt`, `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`, `DevMenuSheet.kt`, `GameScreen.kt`, `MainActivity.kt`: Added Russian prompts/badges/end screen, cleaned debug drawer & `CatacombMapDialog`.
  - `app/src/test/java/com/example/DungeonAndRpgTest.kt`: Updated Level 1 crypt descent test for Level 2 transition and added 5 Catacomb tests (determinism, structure/safe-zone, 500-seed stress, FoW/bars, destructibles/key/exit).

## 2026-12-26 — Physical Descending Crypt Staircase & Duplicate Block Cleanup
### Summary
Replaced the flat-walked Level 1 crypt staircase with a real physical 3D descending staircase (14 steps, exact `0.20m` rise × `0.25m` tread length, descending from `0.00m` to `-2.80m`) with terrain cutout, distinct dark risers and cut-stone treads, grounded step-by-step physics, sideways ledge guard, and automatic fade-to-black transition triggered deep inside the staircase (without creating the next location). Also removed 5 accidental duplicate blocks introduced prior to resuming.

### Code Changes
- `app/src/main/java/com/example/game/Level1Config.kt`: Added `cryptStairStepHeight = 0.20f`, `cryptStairStepLength = 0.25f`, `cryptStairStepCount = 14`.
- `app/src/main/java/com/example/game/SimEntities.kt`: Extended `CryptData` with stair step dimensions, `stairBottomZ`, and `stairTriggerDepthFrac = 0.72f`; added `StairSurface.isDescending`; updated `DungeonFloor.sampleVerticalAt()` so descending stairwells and the crypt lower shaft cut below `terrainHeightAtSim` (`0f`); removed duplicate `class GraveShovelSim`.
- `app/src/main/java/com/example/game/Level1CemeteryGenerator.kt`: Computed `stairTopY`/`stairBottomY`/`stairBottomZ` from exact step dimensions and registered `StairSurface` in `DungeonFloor.stairs`.
- `app/src/main/java/com/example/game/CutawayController.kt` & `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Added `heroFloorYOverride` (passed as `hero.supportGroundY`) so cutaway cone tracks descending hero elevation; deepened `cryptPitWalls` tint for subterranean contrast; removed duplicate `graveShovels` shadow-pass loop.
- `app/src/main/java/com/example/game/DungeonSimulation.kt`: Updated Level 1 crypt stair transition to require descending deep inside the stairwell (`inStairX && inDeepZ && deepEnoughY`); allowed smooth up/down walking on discrete descending stairs while blocking sideways ledge drops in `canStandWithoutProps()`; removed duplicate `DigGrave`, `wolfRetreatTimer`, and Priority 1.7 shovel prompt blocks.
- `app/src/main/java/com/example/gl/MeshBuilder.kt`: Cut full crypt interior footprint from flat Level 1 terrain mesh (eliminating landing/walkway Z-fighting); rebuilt `buildCryptGeometry()` with exact 14 physical `0.20m × 0.25m` steps (1:1 aligned with `StairSurface.heightAt`), dark riser bodies in `pitWalls`, stone tread caps in `steps`, and enclosed subterranean shaft walls/floor down to `-2.80m`.
- `app/src/test/java/com/example/DungeonAndRpgTest.kt`: Expanded Level 1 crypt test to verify physical descending `StairSurface` dimensions (`0.20m` × `0.25m`), grounded descent below `0f`, no early trigger at top/mid steps, and automatic deep fade-to-black trigger.

### Verification
- `compile_applet` & `lint_applet`: Executed after final edits.
- Gradle APK build (`./gradlew :app:assembleDebug`) & Android unit tests (`:app:testDebugUnitTest`): Not run locally (no JDK/Android SDK in container).

## 2026-12-26 — Level 1 Balance, Grave Shovels, Corner Crate Trios & Smooth Wolf AI
### Summary
Implemented gameplay balance and pacing updates: species-specific enemy drops, interactive 5% corner grave shovels yielding level-1 gear, 3-crate clusters placed behind the spawn-nearest corner fence of grave blocks, and smoothed wolf steering/turning with immediate approach-pounce-retreat attacks and strictly 1 pack per tree block.

### Code Changes
- `app/src/main/java/com/example/model/GameModels.kt`:
  - Added `InteractPrompt.DigGrave(shovelId)`.
  - Reduced `EnemyKind.HOUND.windupSec` (`0.40f -> 0.12f`) and `cooldownSec` (`1.05f -> 0.95f`) for responsive leap attacks while keeping `LINE` telegraphing.
- `app/src/main/java/com/example/game/SimEntities.kt`:
  - Added `GraveShovelSim` and `DungeonFloor.graveShovels`.
  - Added `wolfRetreatTimer`, `wolfSteerX`, `wolfSteerZ`, `wolfSteerInit` on `EnemySim`.
- `app/src/main/java/com/example/game/Level1Config.kt` & `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`:
  - Added `graveShovelChance = 0.05f` and `cratesPerGraveBlock = 3`.
  - Updated wolf pack defaults (`packAlertSec = 0.20f`, `packAttackPauseMinSec = 0.00f`, `packAttackPauseMaxSec = 0.18f`, `packDecisionHz = 6.0f`, `packBrakeGain = 4.5f`, `packRingCenterSmoothRate = 7.5f`) and lowered debug slider minimum pause to `0.0f`.
- `app/src/main/java/com/example/game/PackBrain.kt`:
  - Removed the post-`ALERT` hardcoded `0.20f` stall before issuing the first attack token.
- `app/src/main/java/com/example/game/Level1CemeteryGenerator.kt`:
  - Removed random yard-wide crate scattering.
  - Reserved the spawn-nearest corner plot in each grave block to spawn 3 crates cleanly inside the fence, and planted `GraveShovelSim` in grave corners with 5% probability.
  - Preserved max 1 wolf pack per `TreeBlockData` (e.g., 6 tree sectors -> 6 wolf packs).
- `app/src/main/java/com/example/game/DungeonSimulation.kt`:
  - Updated `onEnemyKilled`: `HOUND` drops XP only; `GRAVEDIGGER` drops XP, gold, and bandages; `ARMORED_GUARD` drops XP, gold, bandages, and forged weapon/armor gear (plus crypt key when held).
  - Implemented `InteractPrompt.DigGrave` prompt detection and digging level-1 gear (`itemLevel = 1`).
  - Added `smoothWolfMove()` exponential steering/velocity/yaw smoothing, continuous ring-orbit blending, shorter `0.14s` pounce recovery, and immediate active retreat via `wolfRetreatTimer`.
- `app/src/main/java/com/example/gl/EnvironmentPropRenderer.kt`, `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`, `app/src/main/java/com/example/ui/screens/GameScreen.kt`, `app/src/main/res/values/strings.xml`:
  - Rendered planted grave shovels in Level 1 lit & shadow passes (`drawGraveShovel`), added `"Выкопать"` (`hud_dig_grave_prompt`) HUD button handling.
- `app/src/test/java/com/example/DungeonAndRpgTest.kt`:
  - Updated `level1CemeteryLayoutsAcross500Seeds` prop assertions and added unit tests covering enemy loot balance, grave shovels, corner crate trios / max 1 wolf pack per tree block, and wolf approach-pounce-retreat behavior.

### Verification
- `compile_applet` & `lint_applet`: Run after final edits.
- Gradle APK build (`./gradlew :app:assembleDebug`) & Android unit tests (`:app:testDebugUnitTest`): Not run locally (no JDK/Android SDK in container).

## 2026-12-26 — Fix CI `:app:compileDebugKotlin` REDECLARATION Error
### Summary
Resolved GitHub Actions build failure (Run `#75`, commit `ac92e7effa5a60b9efd62730e5fc64c810e53182`) caused by duplicate `cryptGateObsIdx` and `storeDoorObsIdx` property declarations in `IsometricGLRenderer.kt`, and strengthened the local Kotlin static checker to catch duplicate class-body properties before CI.

### Code Changes
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`:
  - Removed duplicate `cryptGateObsIdx` and `storeDoorObsIdx` declarations (lines 221-222), preserving the cached obstacle gate index optimization.
- `scripts/check-kotlin.mjs`:
  - Added duplicate class-body and primary-constructor `val`/`var` property detection (`REDECLARATION` guard) inside `extractClassInfo()`, properly skipping nested class primary constructors.

### Verification
- `compile_applet`: Pending/run after edits.
- `lint_applet` (`tsc --noEmit && node scripts/check-kotlin.mjs`): Verified 86 Kotlin files, 1 singleton, 237 class/object defs, and 11 XML files.
- Gradle APK build (`./gradlew :app:assembleDebug`): Not run locally (no JDK/Android SDK in container); ready for GitHub Actions CI run.

## 2026-12-26 — Wolf Pack & Mobile Performance Optimization + Technical Memory Setup
### Summary
Diagnosed and resolved the 30-40 FPS drop during wolf pack activation/combat, and initialized `AI_CONTEXT/` technical memory per project engineering rules.

### Code Changes
- `app/src/main/java/com/example/game/SimEntities.kt`:
  - Added zero-allocation `ObstacleSim.fillBoundingHalfExtents(out2: FloatArray)` and delegated `boundingHalfExtents()` to it.
- `app/src/main/java/com/example/game/PackBrain.kt`:
  - Eliminated per-slot `Triple` and `FloatArray` allocations in `resolveSlotPosition()` using primitive scratch fields.
  - Added `lastSlotCenterX/Z` threshold (`< 0.08f` m) in `updateSlotPositions()` to skip redundant obstacle queries.
- `app/src/main/java/com/example/game/DungeonSimulation.kt`:
  - Added 2.0 m spatial collision grid (`ensureCollisionSpatialGrid()`) with cached object base heights for `canStandWithoutProps()` / `canStepTo()`, prewarmed in `startSandbox()` and `loadFloorInternal()`.
  - Prewarmed `ensureLevel1NavGrid(EnemyKind.HOUND.radius)` in `loadFloorInternal()`.
  - Replaced `boundingHalfExtents()` `Pair` allocations in `ensureLevel1NavGrid()` with `fillBoundingHalfExtents()`.
  - Converted `updateGroupActivation()` from O(groups x enemies) to a single O(enemies) pass.
- `app/src/main/java/com/example/gl/EnemyMeshSet.kt`:
  - Merged `houndHead`, `houndSnout`, and L/R `houndEar` into one combined VBO (`buildHoundHeadCombined()` via `appendLoft`); removed `houndSnout` and `houndEar`.
  - Tuned wolf loft segment counts (~45% fewer triangles: ~624 vs 1,136 tris/wolf).
- `app/src/main/java/com/example/gl/EnemyRenderer.kt`:
  - Updated `drawHound()` to draw unified `houndHead`, reuse `textures.houndTex` with dark iron tint on `houndCollar` (eliminating mid-wolf texture switches), and skip `houndCollar` + `houndTail` during shadow passes (draw calls/wolf: 11 -> 8 lit, 11 -> 6 shadow).
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`:
  - Cached `cryptGateObsIdx` and `storeDoorObsIdx` on level generation change to eliminate per-frame full `floor.obstacles` scans.
  - Added bounding-box culling for crypt and storehouse meshes inside `renderShadowPass()`.
  - Added enemy shadow jitter deadzone and 30 Hz throttling for enemy-only shadow map rebuilds when the hero is stationary.
  - Removed duplicate `enemyCullSq` check in the visible enemy draw loop.
- `app/src/main/java/com/example/gl/Shaders.kt`, `app/src/main/java/com/example/gl/MeshBuilder.kt`, `app/src/main/java/com/example/gl/BatchedGlMesh.kt`:
  - Added `LitProgram.aColorConstReady` flag to skip redundant `glDisableVertexAttribArray(aColor)` and `glVertexAttrib3f` calls across `GlMesh.drawLit()`.

### Technical Documentation Added
- Created `AI_CONTEXT/`: `PROJECT_MAP.md`, `CODE_INDEX.md`, `DEPENDENCIES.md`, `BUILD_RULES.md`, `PERFORMANCE_NOTES.md`, `CHANGELOG.md`.

### Verification
- `compile_applet` (Vite/web bundle): Passed.
- `lint_applet` (`tsc --noEmit && node scripts/check-kotlin.mjs`): Passed (86 Kotlin files, 1 singleton, 237 class/object defs, 11 XML files checked).
- Gradle APK build (`./gradlew :app:assembleDebug`) and unit tests (`:app:testDebugUnitTest`): Not run (Android SDK and Gradle unavailable in container).

## 2026-12-28 — Catacombs Exact DC Accounting & Hero GPU Skinning (`app.versionPatch=4`)
### Sub-item 1 — Exact Catacombs Draw-Call Categories
- `app/src/main/java/com/example/gl/PerfProfiler.kt`: Subtracted `STAGE_SHADOW`, `STAGE_TRANSPARENT`, `STAGE_FOG`, and `STAGE_OVERLAYS` draw calls/tris from residual `Other` in both `endFrame()` (`CATA` Logcat line) and `buildSnapshot()` so all named categories sum identically to `totalDrawCalls` / `totalTriangles`.
- `app/src/main/java/com/example/ui/components/Level1DebugPanel.kt`: Added `Shadow`, `Trn`, `Fog`, `Ovl`, residual `Other`, and `Σ` verification sum to `CatacombPerfDiagCard` UI and copied diagnostic string.

### Sub-item 2 — Hero GPU Vertex Skinning (`PERF_HERO_SKINNED`)
- `gradle.properties`: Bumped `app.versionPatch` `3 -> 4`.
- `app/src/main/java/com/example/game/Level1Config.kt`, `CatacombConfig.kt`, `Level1DebugPanel.kt`: Added `perfHeroSkinned: Boolean = true`, debug toggle `"Скиннинг героя (1 DC)"`, diff export, and snippet line.
- `app/src/main/java/com/example/gl/HeroSkinnedBoneMath.kt` *(new)*: Pure-Kotlin 16-bone hero pose evaluator (`HeroSkinnedKey` with 5% quantized wear tiers, `computeHeroBones`, `isBuckler`, `weaponTrailLocalAnchors`).
- `app/src/main/java/com/example/gl/HeroSkinnedCache.kt` *(new)*: Unified `SkinnedGlMesh` + `1024x1024` 4x4 PBR atlas (all 16 `HeroTextures`), reusing `SkinnedLitProgram`, `SkinnedShadowProgram`, `SkinnedGlMesh`, `SkinnedBoneMath`, and `EnemySkinnedCache.SkinnedAcc` (`internal`). Rebuilds VBO only when `HeroSkinnedKey` changes.
- `app/src/main/java/com/example/gl/HeroTextures.kt`, `MeshBuilder.kt`, `HeroMeshSet.kt`, `EnemySkinnedCache.kt`: Shared `*Data()` builders, `HeroAtlasSources`, and `internal class SkinnedAcc`.
- `app/src/main/java/com/example/gl/HeroRenderer.kt`: Added zero-alloc skinned 1-DC branch with bone-transformed weapon trail & torch tip anchors; kept legacy part-by-part path intact. `HeroAnimator.kt` untouched.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Wired `heroSkinnedCache`, `flagsHash` bit `256`, `syncSkinned`, `drawHero`, `renderShadowPass`, `renderHeroPreviewFrame`, and Catacombs `catacombHeroDrawCalls/Tris` (`lit` + `skinnedLit` deltas).
- `app/src/test/java/com/example/gl/HeroSkinningTest.kt` *(new)*: JVM unit tests covering finite bone matrices across 7 poses, pelvis height alignment, trail/torch anchors, wear-tier key quantization, and diff snippet export.

## 2026-12-28 — Torch Wall-Clearance Clamping (`app.versionPatch=5`)
- `gradle.properties`: Bumped `app.versionPatch` `4 -> 5`.
- `app/src/main/java/com/example/game/ArmCollisionSolver.kt`: Added `TORCH_WALL_CLEARANCE_M = 0.30f`, `TORCH_WALL_SMOOTH_TAU_SEC = 0.15f`, smooth torch-only backward pitch tilt (`updateTorchPitchClearance`) after `solveSingleArm()`, and zero-alloc `clampTorchTipToWalls()` reusing `queryNearestCollider()` and the current frame's cached collider arrays (4-sample ray + 5-step bisection, instant pull-in, ~0.15 s recovery smoothing).
- `app/src/main/java/com/example/gl/HeroAnimator.kt`: Added thin `clampTorchTip()` and `resetTorchWallClearance()` delegates to `armSolver`.
- `app/src/main/java/com/example/gl/HeroRenderer.kt`: Added `overrideTorchTip(x, y, z)` so both flame sprites and `uLightPos[0]` share the clamped flame tip coordinates on both skinned and legacy hero paths.
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Clamped `torchTipX/Y/Z` inside `drawHero()` using pre-allocated `torchTipClampOut`.
- `app/src/test/java/com/example/DungeonAndRpgTest.kt`: Added unit test verifying torch tip clamping at walls, no-op far from walls, and smooth recovery over ~0.15 s.

## 2026-12-28 — Fix Invisible Hero & Catacombs Passage-Only Walls (`app.versionPatch=6`)
- `gradle.properties`: Bumped `app.versionPatch` `5 -> 6`.
- `app/src/main/java/com/example/gl/HeroSkinnedBoneMath.kt`: Fixed critical matrix multiply argument order bug (`multiply(modelOut, 0, bonesOut, bWeapon, tmpMat, 0)` overwrote `modelOut` with zeros from uninitialized `tmpMat`, collapsing the hero to `(0,0,0)`); now writes directly into `worldWeaponOut`/`worldOffhandOut` as `modelOut * bonesOut[bone]` and removes unused `tmpMat`.
- `app/src/test/java/com/example/gl/HeroSkinningTest.kt`: Added regression assertions verifying `modelOut` preserves translation, `0.92f` scale, and `w = 1.0f` when `worldWeaponOut`/`worldOffhandOut` are requested.
- `app/src/main/java/com/example/gl/CatacombMeshBuilder.kt`: Removed wall top caps (`caps.quad`), removed `wallLower1m*`/`wallCap*`/cutaway split (`isCutawayWall`, `cutawayBand`, `lowH`), unified all walls into `wallFullMesh` at `cat.wallHeight`, and restricted `needsFace()` strictly to `floor.tileAt(nx, nz) == TILE_FLOOR` (drops outer `TILE_VOID` boundary faces as well).
- `app/src/main/java/com/example/gl/IsometricGLRenderer.kt`: Set `clearR/G/B = 0f` for `isCatacombs` (pure black `glClearColor` and fog color, Level 1 unchanged), kept `setCutMode(0)`, and removed `wallLower1mMesh`/`wallCapMesh` draw calls (opaque & shadow passes).
- `app/src/main/java/com/example/model/GameModels.kt`: Set `Biome.CATACOMBS` `fogR = 0.0f, fogG = 0.0f, fogB = 0.0f`.
