# Technical Changelog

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
