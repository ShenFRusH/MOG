package com.example

import com.example.game.LEVEL1_CONFIG
import com.example.game.Level1CemeteryGenerator
import com.example.game.ObstacleKind
import com.example.gl.StaticFogMaskBuilder
import com.example.model.DevTuningConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StaticFogMaskBuilderTest {

    @Test
    fun bakesSoftStaticCutoutsAroundBuildingsGravesAndTreesOnce() {
        val floor = Level1CemeteryGenerator.generate(12345L, DevTuningConfig.DEFAULT, LEVEL1_CONFIG)
        val l1 = floor.level1
        assertNotNull(l1)
        l1!!

        val mask = StaticFogMaskBuilder.bake(l1, floor, resolution = 512)
        assertEquals(512, mask.width)
        assertEquals(512, mask.height)
        assertEquals(512 * 512, mask.texels.size)

        // Open yard spawn should have full ground fog
        val spawnVis = mask.sampleNormalized(l1.spawnX, l1.spawnY)
        assertTrue("Expected full fog at spawn, got $spawnVis", spawnVis >= 0.95f)

        // Crypt and storehouse interiors must clear ground fog
        val cryptCenterX = (l1.crypt.minX + l1.crypt.maxX) * 0.5f
        val cryptCenterZ = (l1.crypt.minY + l1.crypt.maxY) * 0.5f
        assertTrue(mask.sampleNormalized(cryptCenterX, cryptCenterZ) <= 0.02f)

        val storeCenterX = (l1.storehouse.minX + l1.storehouse.maxX) * 0.5f
        val storeCenterZ = (l1.storehouse.minY + l1.storehouse.maxY) * 0.5f
        assertTrue(mask.sampleNormalized(storeCenterX, storeCenterZ) <= 0.02f)

        // Storehouse outer wall halo must feather smoothly outward (not a hard 0->1 step)
        val storeSideX = l1.storehouse.maxX + 0.22f + 0.60f
        val storeEdgeVis = mask.sampleNormalized(storeSideX, storeCenterZ)
        assertTrue(
            "Expected soft transition around storehouse wall, got $storeEdgeVis",
            storeEdgeVis in 0.10f..0.90f
        )

        // Indestructible trees carve fog at trunk center
        val sampleTree = l1.trees.firstOrNull { !it.isOuterForest }
        assertNotNull(sampleTree)
        assertTrue(mask.sampleNormalized(sampleTree!!.x, sampleTree.y) <= 0.05f)

        // Indestructible gravestones carve fog at center
        val grave = floor.obstacles.firstOrNull { it.kind == ObstacleKind.GRAVE_STONE }
        assertNotNull(grave)
        assertTrue(mask.sampleNormalized(grave!!.x, grave.z) <= 0.05f)
    }

    @Test
    fun ignoresDestructibleWoodFencesSoBrokenFencesLeaveNoHoles() {
        val floor = Level1CemeteryGenerator.generate(2026L, DevTuningConfig.DEFAULT, LEVEL1_CONFIG)
        val l1 = floor.level1!!
        val mask = StaticFogMaskBuilder.bake(l1, floor, resolution = 512)

        // Pick a destructible wood fence segment away from corners/trees/pillars
        val woodFence = floor.obstacles.firstOrNull { o ->
            o.kind == ObstacleKind.WOOD_FENCE &&
                !o.hasCornerTorch &&
                floor.obstacles.none { other ->
                    other.id != o.id && !other.isDestructible &&
                        kotlin.math.hypot((other.x - o.x).toDouble(), (other.z - o.z).toDouble()) < 2.2
                } &&
                l1.trees.none { t ->
                    kotlin.math.hypot((t.x - o.x).toDouble(), (t.y - o.z).toDouble()) < 2.2
                }
        }
        if (woodFence != null) {
            val vis = mask.sampleNormalized(woodFence.x, woodFence.z)
            assertTrue("Expected destructible wood fence not to carve permanent fog hole, got $vis", vis >= 0.90f)
        }
    }
}
