package com.example

import com.example.gl.AssetLoader
import com.example.gl.EnemyMeshSet
import com.example.gl.HeroMeshSet
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetLoaderObjTest {

    @Test
    fun parseValidTriangleProducesThreeVerticesWithEightFloatsEach() {
        val obj = """
            v 0 0 0
            v 1 0 0
            v 0 1 0
            vt 0 0
            vt 1 0
            vt 0 1
            f 1/1 2/2 3/3
        """.trimIndent()

        val data = AssetLoader.parseObjText(obj, convertXyZupToGl = false)
        assertEquals(24, data.size)
        assertTrue(data.all { it.isFinite() })
    }

    @Test
    fun parseMalformedOutOfBoundsFaceIsSkippedSafely() {
        val obj = """
            v 0 0 0
            v 1 0 0
            v 0 1 0
            f 1 2 99
            f 1 2 3
        """.trimIndent()

        val data = AssetLoader.parseObjText(obj, convertXyZupToGl = false)
        // Only the valid face should be emitted (1 triangle * 3 verts * 8 floats)
        assertEquals(24, data.size)
    }

    @Test
    fun gravediggerShovelObjLoadsWithSplitWoodAndIronUvBands() {
        val candidates = listOf(
            File("src/main/assets/objects/enemies/gravedigger_shovel.obj"),
            File("app/src/main/assets/objects/enemies/gravedigger_shovel.obj")
        )
        val objFile = candidates.firstOrNull { it.exists() }
        assertTrue("gravedigger_shovel.obj must exist in assets", objFile != null)

        val data = AssetLoader.parseObjText(objFile!!.readText(), convertXyZupToGl = true, scale = 1f)
        assertTrue("Shovel mesh must be non-empty", data.isNotEmpty())
        assertEquals("Stride must be 8 floats per vertex", 0, data.size % 8)
        assertTrue("All shovel vertex attributes must be finite", data.all { it.isFinite() })

        var hasWoodBand = false
        var hasSteelBand = false
        var i = 7
        while (i < data.size) {
            val v = data[i]
            if (v < 0.5f) hasWoodBand = true
            if (v > 0.5f) hasSteelBand = true
            i += 8
        }
        assertTrue("Shovel UVs must cover wood handle band (v < 0.5)", hasWoodBand)
        assertTrue("Shovel UVs must cover iron spade band (v > 0.5)", hasSteelBand)
    }

    @Test
    fun characterRawMeshPartsAreValidStride8Buffers() {
        val enemyRaw = EnemyMeshSet.buildRawParts()
        val enemyParts = listOf(
            "houndBody" to enemyRaw.houndBody,
            "houndHead" to enemyRaw.houndHead,
            "houndLeg" to enemyRaw.houndLeg,
            "houndTail" to enemyRaw.houndTail,
            "houndCollar" to enemyRaw.houndCollar,
            "hoodPointed" to enemyRaw.hoodPointed,
            "robeSkirt" to enemyRaw.robeSkirt,
            "apron" to enemyRaw.apron,
            "crownGreathelm" to enemyRaw.crownGreathelm,
            "helmCrest" to enemyRaw.helmCrest,
            "clubHead" to enemyRaw.clubHead,
            "morningstar" to enemyRaw.morningstar,
            "spearHead" to enemyRaw.spearHead,
            "executionerAxe" to enemyRaw.executionerAxe,
            "warhammerHead" to enemyRaw.warhammerHead,
            "crossbowProd" to enemyRaw.crossbowProd,
            "gravediggerHat" to enemyRaw.gravediggerHat,
            "tatteredMantle" to enemyRaw.tatteredMantle,
            "looterCap" to enemyRaw.looterCap,
            "helmArmetVisor" to enemyRaw.helmArmetVisor,
            "miterGreathelm" to enemyRaw.miterGreathelm,
            "miterCrest" to enemyRaw.miterCrest,
            "inquisitorStole" to enemyRaw.inquisitorStole
        )
        for ((name, buf) in enemyParts) {
            assertTrue("$name must be non-empty", buf.isNotEmpty())
            assertEquals("$name stride must be 8", 0, buf.size % 8)
            assertTrue("$name must be finite", buf.all { it.isFinite() })
        }

        val heroRaw = HeroMeshSet.buildHeroRawParts()
        val heroParts = listOf(
            "nose" to heroRaw.base.nose,
            "hoodCowl" to heroRaw.base.hoodCowl,
            "helmExecutioner" to heroRaw.helmExecutioner
        )
        for ((name, buf) in heroParts) {
            assertTrue("$name must be non-empty", buf.isNotEmpty())
            assertEquals("$name stride must be 8", 0, buf.size % 8)
            assertTrue("$name must be finite", buf.all { it.isFinite() })
        }
    }
}

