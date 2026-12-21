package com.example

import com.example.gl.AssetLoader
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
}
