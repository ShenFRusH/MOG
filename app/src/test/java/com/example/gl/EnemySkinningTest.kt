package com.example.gl

import com.example.game.CATACOMB_DEFAULT_CONFIG
import com.example.game.EnemyAiState
import com.example.game.EnemySim
import com.example.game.Level1RuntimeDebugState
import com.example.model.EnemyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class EnemySkinningTest {

    private fun makeEnemy(kind: EnemyKind, isDummy: Boolean = false): EnemySim =
        EnemySim(
            id = 7,
            kind = kind,
            displayName = kind.titleRu,
            x = 4f,
            z = 6f,
            yaw = 0.5f,
            hp = 100f,
            maxHp = 100f,
            damage = 12,
            armor = 4,
            isDummy = isDummy
        )

    private fun assertAllFinite(arr: FloatArray) {
        for (i in arr.indices) {
            assertTrue("Non-finite matrix entry at index $i: ${arr[i]}", arr[i].isFinite())
        }
    }

    @Test
    fun bipedBoneMatricesAreFiniteAcrossAllPoses() {
        val bones = FloatArray(SkinnedBoneMath.TOTAL_BONE_FLOATS)
        val e = makeEnemy(EnemyKind.GUARD)

        // Idle pose
        SkinnedBoneMath.computeBoneMatrices(bones, e, time = 0.4f, renderWalkCycle = 0f)
        assertAllFinite(bones)

        // Pelvis Y rests near 0.90f when stationary
        val pelvis = FloatArray(3)
        SkinnedBoneMath.applyDualBoneSkinningCpu(bones, 0, 0, 1f, 0f, 0f, 0f, pelvis)
        assertTrue("Expected pelvis Y near 0.90f, got ${pelvis[1]}", abs(pelvis[1] - 0.90f) < 0.05f)

        // Walk cycle
        e.state = EnemyAiState.CHASE
        e.vx = 1.2f
        e.vz = 0.8f
        SkinnedBoneMath.computeBoneMatrices(bones, e, time = 1.1f, renderWalkCycle = 1.57f)
        assertAllFinite(bones)

        // Overhead telegraph windup -> swing
        e.telegraphActive = true
        e.telegraphIsOverhead = true
        e.telegraphProgress = 0.85f
        SkinnedBoneMath.computeBoneMatrices(bones, e, time = 1.3f, renderWalkCycle = 1.57f)
        assertAllFinite(bones)

        e.telegraphActive = false
        e.swingAnim = 0.65f
        e.hitFlash = 0.4f
        SkinnedBoneMath.computeBoneMatrices(bones, e, time = 1.5f, renderWalkCycle = 2.0f)
        assertAllFinite(bones)

        // Training dummy
        val dummy = makeEnemy(EnemyKind.TRAINING_DUMMY, isDummy = true)
        dummy.hitFlash = 0.8f
        SkinnedBoneMath.computeBoneMatrices(bones, dummy, time = 0.2f, renderWalkCycle = 0f)
        assertAllFinite(bones)
    }

    @Test
    fun houndBoneMatricesAreFiniteAcrossAllPoses() {
        val bones = FloatArray(SkinnedBoneMath.TOTAL_BONE_FLOATS)
        val hound = makeEnemy(EnemyKind.HOUND)

        SkinnedBoneMath.computeBoneMatrices(bones, hound, time = 0.5f, renderWalkCycle = 0f)
        assertAllFinite(bones)

        hound.state = EnemyAiState.CHASE
        hound.vx = 2.4f
        hound.vz = 0.6f
        SkinnedBoneMath.computeBoneMatrices(bones, hound, time = 1.2f, renderWalkCycle = 2.1f)
        assertAllFinite(bones)

        hound.telegraphProgress = 0.7f
        hound.swingAnim = 0.5f
        SkinnedBoneMath.computeBoneMatrices(bones, hound, time = 1.4f, renderWalkCycle = 2.5f)
        assertAllFinite(bones)
    }

    @Test
    fun dualBoneLinearBlendMatchesWeights() {
        val bones = FloatArray(SkinnedBoneMath.TOTAL_BONE_FLOATS)
        SkinnedBoneMath.setIdentity(bones, 0)
        SkinnedBoneMath.setIdentity(bones, 16)
        SkinnedBoneMath.translate(bones, 0, 0f, 1f, 0f)
        SkinnedBoneMath.translate(bones, 16, 2f, 3f, 4f)

        val out = FloatArray(3)
        SkinnedBoneMath.applyDualBoneSkinningCpu(bones, 0, 1, 1.0f, 0f, 0f, 0f, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(1f, out[1], 1e-4f)
        assertEquals(0f, out[2], 1e-4f)

        SkinnedBoneMath.applyDualBoneSkinningCpu(bones, 0, 1, 0.0f, 0f, 0f, 0f, out)
        assertEquals(2f, out[0], 1e-4f)
        assertEquals(3f, out[1], 1e-4f)
        assertEquals(4f, out[2], 1e-4f)

        SkinnedBoneMath.applyDualBoneSkinningCpu(bones, 0, 1, 0.60f, 0f, 0f, 0f, out)
        assertEquals(0.8f, out[0], 1e-4f)
        assertEquals(1.8f, out[1], 1e-4f)
        assertEquals(1.6f, out[2], 1e-4f)
    }

    @Test
    fun modelMatrixCoversAllEnemyKindsAndMatchesScales() {
        assertEquals(11, EnemyKind.entries.size)
        val model = FloatArray(16)
        for (kind in EnemyKind.entries) {
            SkinnedBoneMath.computeEnemyModelMatrix(
                outModel = model,
                renderX = 3.5f,
                groundY = 0.25f,
                renderZ = -2.0f,
                renderYaw = (PI * 0.5).toFloat(),
                kind = kind
            )
            assertAllFinite(model)
            assertEquals(3.5f, model[12], 1e-4f)
            assertEquals(0.25f, model[13], 1e-4f)
            assertEquals(-2.0f, model[14], 1e-4f)
            val expectedScale = if (kind == EnemyKind.HOUND) 0.98f else kind.scale * 0.90f
            assertEquals(expectedScale, model[5], 1e-4f)
        }
    }

    @Test
    fun shaderUniformBudgetWithinGles3Minimum() {
        assertEquals(16, SkinnedLitProgram.MAX_BONES)
        assertTrue(SkinnedLitProgram.VERTEX_UNIFORM_VEC4_COUNT <= 128)
        assertEquals(84, SkinnedLitProgram.VERTEX_UNIFORM_VEC4_COUNT)
    }

    @Test
    fun debugFlagDefaultsOnAndReportsDiffWhenDisabled() {
        val defaultState = Level1RuntimeDebugState()
        assertTrue(defaultState.perfEnemySkinned)

        val (_, cleanSnippet) = CATACOMB_DEFAULT_CONFIG.buildChangesSnippet(
            seed = 1L,
            level1State = defaultState,
            godMode = true
        )
        assertFalse(cleanSnippet.contains("perfEnemySkinned"))

        val offState = defaultState.copy(perfEnemySkinned = false)
        val (count, diffSnippet) = CATACOMB_DEFAULT_CONFIG.buildChangesSnippet(
            seed = 1L,
            level1State = offState,
            godMode = true
        )
        assertEquals(1, count)
        assertTrue(diffSnippet.contains("perfEnemySkinned = false"))
    }
}
