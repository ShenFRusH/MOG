package com.example

import com.example.game.LEVEL1_CONFIG
import com.example.game.Level1CemeteryGenerator
import com.example.game.Level1RuntimeDebugState
import com.example.game.ObstacleKind
import com.example.gl.BatchTransform
import com.example.gl.ColorVertexAcc
import com.example.gl.StaticFogMaskBuilder
import com.example.gl.TriangleMeshSliceSource
import com.example.model.DevTuningConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StaticFogMaskBuilderTest {

    @Test
    fun bakes3Slice3DSignedDistanceAroundBuildingsGravesAndTreesOnce() {
        val floor = Level1CemeteryGenerator.generate(12345L, DevTuningConfig.DEFAULT, LEVEL1_CONFIG)
        val l1 = floor.level1
        assertNotNull(l1)
        l1!!

        val mask = StaticFogMaskBuilder.bake(l1, floor, resolution = 512)
        assertEquals(512, mask.width)
        assertEquals(512, mask.height)
        assertEquals(512 * 512 * 4, mask.rgbaTexels.size)

        val fogY = LEVEL1_CONFIG.fogGroundHeight * LEVEL1_CONFIG.fogLayerHeightFrac

        // Open yard spawn should have full ground fog
        val spawnVis = mask.sampleVisibilityAtHeight(l1.spawnX, l1.spawnY, fogY)
        assertTrue("Expected full fog at spawn, got $spawnVis", spawnVis >= 0.95f)

        // Crypt and storehouse interiors must clear ground fog
        val cryptCenterX = (l1.crypt.minX + l1.crypt.maxX) * 0.5f
        val cryptCenterZ = (l1.crypt.minY + l1.crypt.maxY) * 0.5f
        assertTrue(mask.sampleVisibilityAtHeight(cryptCenterX, cryptCenterZ, fogY) <= 0.02f)

        val storeCenterX = (l1.storehouse.minX + l1.storehouse.maxX) * 0.5f
        val storeCenterZ = (l1.storehouse.minY + l1.storehouse.maxY) * 0.5f
        assertTrue(mask.sampleVisibilityAtHeight(storeCenterX, storeCenterZ, fogY) <= 0.02f)

        // Storehouse outer wall halo must feather smoothly outward (not a hard 0->1 step)
        val storeSideX = l1.storehouse.maxX + 0.22f + 0.40f
        val storeEdgeVis = mask.sampleVisibilityAtHeight(storeSideX, storeCenterZ, fogY)
        assertTrue(
            "Expected soft transition around storehouse wall, got $storeEdgeVis",
            storeEdgeVis in 0.05f..0.92f
        )

        // Indestructible trees carve fog at trunk center
        val sampleTree = l1.trees.firstOrNull { !it.isOuterForest }
        assertNotNull(sampleTree)
        assertTrue(mask.sampleVisibilityAtHeight(sampleTree!!.x, sampleTree.y, fogY) <= 0.05f)

        // Indestructible gravestones carve fog at center
        val grave = floor.obstacles.firstOrNull { it.kind == ObstacleKind.GRAVE_STONE }
        assertNotNull(grave)
        assertTrue(mask.sampleVisibilityAtHeight(grave!!.x, grave.z, fogY) <= 0.05f)
    }

    @Test
    fun slicesTaperedAndStepped3DGeometryAcrossThreeHorizontalPlanes() {
        val floor = Level1CemeteryGenerator.generate(12345L, DevTuningConfig.DEFAULT, LEVEL1_CONFIG)
        val l1 = floor.level1!!

        // Build a synthetic tapered frustum at spawn (wide 2.0m radius at Y=0 -> narrow 0.25m at Y=1.2m)
        val acc = ColorVertexAcc(1024)
        val t = BatchTransform()
        t.identity()
        t.translate(l1.spawnX, 0f, l1.spawnY)
        acc.addTaperedPrism(
            t = t,
            segments = 16,
            rBottom = 2.0f,
            rTop = 0.25f,
            height = 1.20f,
            r0 = 1f, g0 = 1f, b0 = 1f,
            r1 = 1f, g1 = 1f, b1 = 1f
        )

        val mask = StaticFogMaskBuilder.bake(
            level1 = l1,
            floor = floor,
            resolution = 512,
            sliceLowY = 0.12f,
            sliceMidY = 0.42f,
            sliceHighY = 0.85f,
            meshSources = listOf(TriangleMeshSliceSource(acc.toArray(), stride = 11))
        )

        // Sample 1.0m east of center:
        // At Y=0.12m frustum radius ~ 1.82m -> point is deeply inside (signedDist < 0)
        // At Y=0.42m frustum radius ~ 1.39m -> point is still inside (signedDist < 0, closer to edge)
        // At Y=0.85m frustum radius ~ 0.76m -> point is outside (signedDist > 0)
        val px = l1.spawnX + 1.00f
        val pz = l1.spawnY
        val dLow = mask.sampleSliceSignedDistMeters(px, pz, 0)
        val dMid = mask.sampleSliceSignedDistMeters(px, pz, 1)
        val dHigh = mask.sampleSliceSignedDistMeters(px, pz, 2)

        assertTrue("Expected point inside wide base at low slice, got dLow=$dLow", dLow < -0.10f)
        assertTrue("Expected mid slice strictly narrower than low slice ($dLow -> $dMid)", dMid > dLow)
        assertTrue("Expected point outside tapered top at high slice, got dHigh=$dHigh", dHigh > 0.05f)

        // Height interpolation at fogY between Low and Mid lies smoothly between dLow and dMid
        val dInterp = mask.sampleSignedDistAtHeight(px, pz, 0.27f)
        assertTrue(
            "Expected interpolated signed distance between dLow=$dLow and dMid=$dMid, got $dInterp",
            dInterp in (dLow - 0.02f)..(dMid + 0.02f)
        )
    }

    @Test
    fun ignoresDestructibleWoodFencesSoBrokenFencesLeaveNoHoles() {
        val floor = Level1CemeteryGenerator.generate(2026L, DevTuningConfig.DEFAULT, LEVEL1_CONFIG)
        val l1 = floor.level1!!
        val mask = StaticFogMaskBuilder.bake(l1, floor, resolution = 512)
        val fogY = LEVEL1_CONFIG.fogGroundHeight * LEVEL1_CONFIG.fogLayerHeightFrac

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
            val vis = mask.sampleVisibilityAtHeight(woodFence.x, woodFence.z, fogY)
            assertTrue("Expected destructible wood fence not to carve permanent fog hole, got $vis", vis >= 0.90f)
        }
    }

    @Test
    fun debugSnippetExportsAllFogAndSliceCollisionSettings() {
        val snippet = Level1RuntimeDebugState().toConfigKotlinSnippet()
        assertTrue(snippet.contains("fogGroundDensity"))
        assertTrue(snippet.contains("fogLayerHeightFrac"))
        assertTrue(snippet.contains("fogCollisionSliceLowY"))
        assertTrue(snippet.contains("fogCollisionSliceMidY"))
        assertTrue(snippet.contains("fogCollisionSliceHighY"))
        assertTrue(snippet.contains("fogCutFadeWidthM"))
        assertTrue(snippet.contains("fogCutInnerOffsetM"))
        assertTrue(snippet.contains("fogCutNoiseBreakup"))
        assertTrue(snippet.contains("fogCutMinVisibility"))
    }
}
