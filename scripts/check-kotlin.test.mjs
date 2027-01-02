import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { runKotlinChecks } from './check-kotlin.mjs';

function withTempProject(files, fn) {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'mog-kotlin-check-'));
  try {
    for (const [relPath, content] of Object.entries(files)) {
      const fullPath = path.join(tmpDir, relPath);
      fs.mkdirSync(path.dirname(fullPath), { recursive: true });
      fs.writeFileSync(fullPath, content, 'utf8');
    }
    return fn(tmpDir);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
}

test('passes on a clean, valid minimal Android/Kotlin fixture', () => {
  withTempProject({
    'app/src/main/res/values/strings.xml': '<resources><string name="app_name">Iron Vow</string></resources>\n',
    'app/src/main/java/com/example/game/GameModels.kt': `
      package com.example.game

      enum class LootKind { GOLD, CRYPT_KEY }

      data class PerfMetricsSnapshot(
          val drawCalls: Int = 0,
          val triangles: Int = 0
      )

      class DungeonSimulation {
          val publicSeed: Long = 1L
          var sandboxMode: Boolean = false
              private set
      }
    `,
    'app/src/main/java/com/example/ui/Hud.kt': `
      package com.example.ui

      import kotlin.math.roundToInt
      import com.example.game.DungeonSimulation
      import com.example.game.LootKind
      import com.example.game.PerfMetricsSnapshot

      fun renderHud(sim: DungeonSimulation, perfMetrics: PerfMetricsSnapshot?, loot: LootKind): Int {
          val pm = perfMetrics
          val draws = pm?.drawCalls ?: 0
          val label = when (loot) {
              LootKind.GOLD -> 1
              LootKind.CRYPT_KEY -> 2
          }
          return (draws.toFloat() + sim.publicSeed + label).roundToInt()
      }
    `,
  }, (root) => {
    const res = runKotlinChecks(root);
    assert.deepEqual(res.errors, []);
  });
});

test('Run #97 regression: catches missing kotlin.math.roundToInt import and unresolved test helper calls', () => {
  withTempProject({
    'app/src/main/java/com/example/game/DungeonSimulation.kt': `
      package com.example.game

      class DungeonSimulation {
          fun step(dt: Float) {}
      }
    `,
    'app/src/main/java/com/example/game/Generator.kt': `
      package com.example.game

      fun snapCoord(v: Float): Int = v.roundToInt()
    `,
    'app/src/test/java/com/example/DungeonAndRpgTest.kt': `
      package com.example

      import com.example.game.DungeonSimulation

      class DungeonAndRpgTest {
          fun windupTest() {
              val sim = DungeonSimulation()
              sim.spawnEnemy(1f, 2f)
              sim.forceTriggerWindupForTest(0)
          }
      }
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes("missing 'import kotlin.math.roundToInt'")), `Expected missing roundToInt import, got: ${errors}`);
    assert.ok(errors.some((e) => e.includes("unresolved member 'sim.spawnEnemy'")), `Expected unresolved sim.spawnEnemy, got: ${errors}`);
    assert.ok(errors.some((e) => e.includes("unresolved member 'sim.forceTriggerWindupForTest'")), `Expected unresolved sim.forceTriggerWindupForTest, got: ${errors}`);
  });
});

test('Run #89 & #90 regression: catches unresolved properties on nullable PerfMetricsSnapshot via local alias', () => {
  withTempProject({
    'app/src/main/java/com/example/game/GameModels.kt': `
      package com.example.game

      data class PerfMetricsSnapshot(
          val frameMs: Float = 0f,
          val drawCalls: Int = 0
      )
    `,
    'app/src/main/java/com/example/ui/Level1DebugPanel.kt': `
      package com.example.ui

      import com.example.game.PerfMetricsSnapshot

      fun CatacombPerfSection(perfMetrics: PerfMetricsSnapshot?) {
          val pm = perfMetrics
          if (pm != null) {
              val c = pm.catacombChestsDrawCalls
          }
      }
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes("unresolved member 'pm.catacombChestsDrawCalls'")), `Expected unresolved pm.catacombChestsDrawCalls, got: ${errors}`);
  });
});

test('Run #81 regression: catches labeled return@key inside Compose lambda', () => {
  withTempProject({
    'app/src/main/java/com/example/ui/RendererHost.kt': `
      package com.example.ui

      fun Host(initialMsaa: Int) {
          key(initialMsaa) {
              if (initialMsaa <= 0) return@key
          }
      }
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes("return@key")), `Expected return@key error, got: ${errors}`);
  });
});

test('Run #80 regression: catches cross-file access to private and private-set members', () => {
  withTempProject({
    'app/src/main/java/com/example/game/DungeonSimulation.kt': `
      package com.example.game

      class DungeonSimulation {
          private var runSeed: Long = 42L
          var sandboxMode: Boolean = false
              private set
      }
    `,
    'app/src/main/java/com/example/ui/GameViewModel.kt': `
      package com.example.ui

      import com.example.game.DungeonSimulation

      class GameViewModel {
          private val simulation = DungeonSimulation()

          fun inspect() {
              val s = simulation.runSeed
              simulation.sandboxMode = true
          }
      }
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes('INVISIBLE_REFERENCE') && e.includes('simulation.runSeed')), `Expected INVISIBLE_REFERENCE for runSeed, got: ${errors}`);
    assert.ok(errors.some((e) => e.includes('INVISIBLE_REFERENCE') && e.includes('DungeonSimulation.sandboxMode')), `Expected INVISIBLE_REFERENCE for sandboxMode setter, got: ${errors}`);
  });
});

test('Run #78 regression: catches lambda++, arg-count mismatch, swapped positional args, and non-exhaustive when over ObstacleKind', () => {
  withTempProject({
    'app/src/main/java/com/example/game/GameModels.kt': `
      package com.example.game

      enum class ObstacleKind { WALL, CATACOMB_PILLAR, CATACOMB_ARCH }

      data class CatacombData(val roomCount: Int)
      data class Obstacle(val x: Float, val z: Float, val kind: ObstacleKind)
    `,
    'app/src/main/java/com/example/game/CatacombGenerator.kt': `
      package com.example.game

      fun carveHallway(nextRoomId: () -> Int): Int {
          return nextRoomId++
      }

      fun isHiddenInCatacombRoom(cat: CatacombData, x: Float, z: Float, strict: Boolean = true): Boolean {
          return cat.roomCount > 0 && x != z && strict
      }

      fun caller(cat: CatacombData, o: Obstacle): Boolean {
          val a = isHiddenInCatacombRoom(cat)
          val b = isHiddenInCatacombRoom(o.x, o.z, cat)
          val tag = when (o.kind) {
              ObstacleKind.WALL -> 1
          }
          return a || b || tag > 0
      }
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes("function-typed parameter 'nextRoomId'")), `Expected nextRoomId++ error, got: ${errors}`);
    assert.ok(errors.some((e) => e.includes("wrong argument count in call to 'isHiddenInCatacombRoom'")), `Expected arity error, got: ${errors}`);
    assert.ok(errors.some((e) => e.includes("argument-order/type mismatch") && e.includes('CatacombData')), `Expected swapped arg-order error, got: ${errors}`);
    assert.ok(errors.some((e) => e.includes("non-exhaustive 'when' over ObstacleKind")), `Expected non-exhaustive ObstacleKind error, got: ${errors}`);
  });
});

test('Run #75 regression: catches duplicate property redeclaration in the same class', () => {
  withTempProject({
    'app/src/main/java/com/example/gl/IsometricGLRenderer.kt': `
      package com.example.gl

      class IsometricGLRenderer {
          private var cryptGateObsIdx: Int = -1
          private var storeDoorObsIdx: Int = -1
          private var cryptGateObsIdx: Int = -1
      }
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes("duplicate property declaration 'cryptGateObsIdx'")), `Expected duplicate property error, got: ${errors}`);
  });
});

test('Run #71 regression: catches NON_PUBLIC_CALL_FROM_PUBLIC_INLINE inside public inline function', () => {
  withTempProject({
    'app/src/main/java/com/example/game/EnemySpatialGrid.kt': `
      package com.example.game

      class EnemySpatialGrid {
          private val cols: Int = 16
          @PublishedApi internal val buckets = IntArray(64)

          inline fun forEachNearby(action: (Int) -> Unit) {
              for (i in 0 until cols) {
                  action(buckets[i])
              }
          }
      }
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes('NON_PUBLIC_CALL_FROM_PUBLIC_INLINE') && e.includes("'cols'")), `Expected NON_PUBLIC_CALL_FROM_PUBLIC_INLINE for cols, got: ${errors}`);
    assert.ok(!errors.some((e) => e.includes("'buckets'")), `Did not expect error for @PublishedApi internal buckets, got: ${errors}`);
  });
});

test('Run #69 regression: catches missing LootKind.CRYPT_KEY branch in when and wrong arg count in drawLightningEvent', () => {
  withTempProject({
    'app/src/main/java/com/example/game/GameModels.kt': `
      package com.example.game

      enum class LootKind { GOLD, POTION, CRYPT_KEY }
    `,
    'app/src/main/java/com/example/game/LootLabeler.kt': `
      package com.example.game

      fun lootScore(kind: LootKind): Int = when (kind) {
          LootKind.GOLD -> 1
          LootKind.POTION -> 2
      }
    `,
    'app/src/main/java/com/example/gl/LightningFx.kt': `
      package com.example.gl

      fun drawLightningEvent(yaw: Float, time: Float, intensity: Float = 1f) {}

      fun frame(yaw: Float) {
          drawLightningEvent(yaw)
      }
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes("non-exhaustive 'when' over LootKind") && e.includes('CRYPT_KEY')), `Expected non-exhaustive LootKind error, got: ${errors}`);
    assert.ok(errors.some((e) => e.includes("wrong argument count in call to 'drawLightningEvent'")), `Expected drawLightningEvent arity error, got: ${errors}`);
  });
});

test('Run #58 regression: catches unresolved field on top-level LEVEL1_CONFIG singleton', () => {
  withTempProject({
    'app/src/main/java/com/example/game/Level1Config.kt': `
      package com.example.game

      data class Level1Config(val packSizeMin: Int = 3)
      val LEVEL1_CONFIG = Level1Config()
    `,
    'app/src/main/java/com/example/game/Movement.kt': `
      package com.example.game

      fun isJumpOn(): Boolean = LEVEL1_CONFIG.jumpEnabled
    `,
  }, (root) => {
    const { errors } = runKotlinChecks(root);
    assert.ok(errors.some((e) => e.includes("unresolved member 'LEVEL1_CONFIG.jumpEnabled'")), `Expected unresolved LEVEL1_CONFIG.jumpEnabled, got: ${errors}`);
  });
});

test('real MOG repository passes all Kotlin/Android static preflight checks', () => {
  const { errors, stats } = runKotlinChecks(process.cwd());
  assert.ok(stats.ktFiles >= 100, `Expected >= 100 Kotlin files, got ${stats.ktFiles}`);
  assert.deepEqual(errors, []);
});
