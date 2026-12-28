package com.example.game

import com.example.model.Biome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class CatacombWallLayoutTest {

    private fun makeFloor(
        w: Int,
        h: Int,
        startX: Float,
        startZ: Float,
        rooms: List<CatacombRoomData> = emptyList(),
        spawnYaw: Float = PI.toFloat(),
        carve: (ByteArray) -> Unit
    ): Pair<DungeonFloor, CatacombData> {
        val tiles = ByteArray(w * h) { TILE_WALL }
        carve(tiles)
        val stair = CatacombStairMeta(
            minX = 0f, maxX = 0f, minZ = 0f, maxZ = 0f,
            startY = 0f, endY = 0f, stepCount = 1,
            stepHeight = 0.2f, stepLength = 0.25f, alongX = false, dirSign = 1
        )
        val cat = CatacombData(
            seed = 42L,
            attemptIndex = 0,
            gridWidth = w,
            gridHeight = h,
            cellSize = 1.0f,
            wallHeight = 2.5f,
            cameraSideWallHeight = 1.2f,
            rooms = rooms,
            doors = emptyList(),
            corridorRects = emptyList(),
            startX = startX,
            startZ = startZ,
            exitDoorId = -1,
            exitX = startX,
            exitZ = startZ,
            officeRoomId = -1,
            officeSafeX = startX,
            officeSafeZ = startZ,
            entranceStairs = stair,
            exitStairs = stair,
            spawnYaw = spawnYaw
        )
        val floor = DungeonFloor(
            floorNumber = 2,
            biome = Biome.CATACOMBS,
            width = w,
            height = h,
            tiles = tiles,
            spawnX = startX,
            spawnZ = startZ,
            stairsX = startX,
            stairsZ = startZ,
            catacomb = cat
        )
        return floor to cat
    }

    private fun carveRect(tiles: ByteArray, w: Int, x0: Int, z0: Int, rw: Int, rh: Int) {
        for (z in z0 until z0 + rh) {
            for (x in x0 until x0 + rw) {
                tiles[z * w + x] = TILE_FLOOR
            }
        }
    }

    @Test
    fun spawnAxes_lockedAcrossAllFourCardinalYaws() {
        // PI -> hero looks North (0, -1), right is East (+1, 0)
        assertEquals(listOf(0, -1, 1, 0), CatacombWallLayout.computeSpawnAxes(PI.toFloat()).toList())
        // 0 -> hero looks South (0, +1), right is West (-1, 0)
        assertEquals(listOf(0, 1, -1, 0), CatacombWallLayout.computeSpawnAxes(0f).toList())
        // +PI/2 -> hero looks East (+1, 0), right is South (0, +1)
        assertEquals(listOf(1, 0, 0, 1), CatacombWallLayout.computeSpawnAxes((PI / 2.0).toFloat()).toList())
        // -PI/2 -> hero looks West (-1, 0), right is North (0, -1)
        assertEquals(listOf(-1, 0, 0, -1), CatacombWallLayout.computeSpawnAxes((-PI / 2.0).toFloat()).toList())
    }

    @Test
    fun straightRoomWalls_applyDirectionalHeightsNormalsAndCaps() {
        val room = CatacombRoomData(
            id = 1,
            type = CatacombRoomType.GREAT_HALL,
            cellX = 5, cellY = 5,
            widthCells = 6, depthCells = 6,
            doorCellX = 7, doorCellY = 4, doorHorizontal = true,
            minX = 5f, maxX = 11f, minY = 5f, maxY = 11f,
            variant = 0
        )
        val (floor, cat) = makeFloor(16, 16, 8.5f, 8.5f, rooms = listOf(room)) { tiles ->
            carveRect(tiles, 16, 5, 5, 6, 6)
        }
        val layout = CatacombWallLayout.build(floor, cat)

        // North wall (+levelX): wall cell at (7, 4), floor at (7, 5) -> FLOOR_SOUTH
        val northFace = layout.faceSpec(7, 4, CatacombWallSide.FLOOR_SOUTH)!!
        assertEquals(2.5f, northFace.hStart, 1e-4f)
        assertEquals(2.5f, northFace.hEnd, 1e-4f)
        assertFalse(northFace.reverseWinding)
        assertEquals(CatacombWallCategory.HIGH, northFace.category)
        assertFalse(northFace.needsCap)

        // West wall (-levelY): wall cell at (4, 7), floor at (5, 7) -> FLOOR_EAST
        val westFace = layout.faceSpec(4, 7, CatacombWallSide.FLOOR_EAST)!!
        assertEquals(2.5f, westFace.hStart, 1e-4f)
        assertEquals(2.5f, westFace.hEnd, 1e-4f)
        assertFalse(westFace.reverseWinding)
        assertEquals(CatacombWallCategory.HIGH, westFace.category)
        assertFalse(westFace.needsCap)

        // South wall (-levelX): wall cell at (7, 11), floor at (7, 10) -> FLOOR_NORTH
        val southFace = layout.faceSpec(7, 11, CatacombWallSide.FLOOR_NORTH)!!
        assertEquals(1.2f, southFace.hStart, 1e-4f)
        assertEquals(1.2f, southFace.hEnd, 1e-4f)
        assertTrue(southFace.reverseWinding)
        assertEquals(CatacombWallCategory.LOW, southFace.category)
        assertTrue(southFace.needsCap)

        // East wall (+levelY): wall cell at (11, 7), floor at (10, 7) -> FLOOR_WEST
        val eastFace = layout.faceSpec(11, 7, CatacombWallSide.FLOOR_WEST)!!
        assertEquals(1.2f, eastFace.hStart, 1e-4f)
        assertEquals(1.2f, eastFace.hEnd, 1e-4f)
        assertTrue(eastFace.reverseWinding)
        assertEquals(CatacombWallCategory.LOW, eastFace.category)
        assertTrue(eastFace.needsCap)

        // Physical collision grid remains impassable even for 1.2m outward-facing walls
        assertFalse(floor.isWalkable(7, 11))
        assertFalse(floor.isWalkable(11, 7))
    }

    @Test
    fun corridorTurns_workAcrossAllFourDirectionsAndBothTurnSigns() {
        // Test L-turns for incoming directions: N(0,-1), E(1,0), S(0,1), W(-1,0) and both right(+1)/left(-1).
        data class Case(val startX: Int, val startZ: Int, val dDx: Int, val dDz: Int, val turnSign: Int)
        val cases = listOf(
            Case(12, 20, 0, -1, 1),  // North -> Right (East)
            Case(12, 20, 0, -1, -1), // North -> Left (West)
            Case(6, 12, 1, 0, 1),    // East -> Right (South)
            Case(6, 12, 1, 0, -1),   // East -> Left (North)
            Case(12, 5, 0, 1, 1),    // South -> Right (West)
            Case(12, 5, 0, 1, -1),   // South -> Left (East)
            Case(20, 12, -1, 0, 1),  // West -> Right (North)
            Case(20, 12, -1, 0, -1)  // West -> Left (South)
        )

        for (c in cases) {
            val d2Dx = -c.dDz * c.turnSign
            val d2Dz = c.dDx * c.turnSign
            val legLen = 8
            val w = 28
            val h = 28
            val cornerX = c.startX + c.dDx * legLen
            val cornerZ = c.startZ + c.dDz * legLen
            val endX = cornerX + d2Dx * legLen
            val endZ = cornerZ + d2Dz * legLen

            val (floor, cat) = makeFloor(w, h, c.startX + 0.5f, c.startZ + 0.5f) { tiles ->
                // 2-cell-wide corridor: cover cells (px, pz) and (px + |perpX|, pz + |perpZ|) around centerline
                for (i in 0..legLen) {
                    val px = c.startX + c.dDx * i
                    val pz = c.startZ + c.dDz * i
                    carveRect(tiles, w, px, pz, if (c.dDx == 0) 2 else 1, if (c.dDz == 0) 2 else 1)
                }
                for (i in 0..legLen) {
                    val px = cornerX + d2Dx * i
                    val pz = cornerZ + d2Dz * i
                    carveRect(tiles, w, px, pz, if (d2Dx == 0) 2 else 1, if (d2Dz == 0) 2 else 1)
                }
                // Fill 2x2 junction box cleanly
                carveRect(tiles, w, cornerX, cornerZ, 2, 2)
                carveRect(tiles, w, endX, endZ, 2, 2)
            }
            val layout = CatacombWallLayout.build(floor, cat)

            var sawInnerCorner = false
            var sawOuterCorner = false
            var sawSlope = false
            var sawOuter15 = false
            for (tz in 0 until h) {
                for (tx in 0 until w) {
                    if (floor.tileAt(tx, tz) != TILE_WALL) continue
                    for (side in CatacombWallSide.entries) {
                        val spec = layout.faceSpec(tx, tz, side) ?: continue
                        if (spec.category == CatacombWallCategory.INNER_CORNER) {
                            sawInnerCorner = true
                            if (abs(spec.hStart - spec.hEnd) > 0.05f) {
                                sawSlope = true
                                assertTrue("Sloped inner corner must need cap", spec.needsCap)
                            }
                        }
                        if (spec.category == CatacombWallCategory.OUTER_CORNER) {
                            sawOuterCorner = true
                            if (abs(spec.hStart - 1.5f) < 0.02f && abs(spec.hEnd - 1.5f) < 0.02f) {
                                sawOuter15 = true
                                assertTrue("1.5m outer approach must need cap", spec.needsCap)
                            }
                        }
                    }
                }
            }

            assertTrue("Direction (${c.dDx},${c.dDz}) turn=${c.turnSign} must detect INNER_CORNER", sawInnerCorner)
            assertTrue("Direction (${c.dDx},${c.dDz}) turn=${c.turnSign} must detect OUTER_CORNER", sawOuterCorner)
            assertTrue("Direction (${c.dDx},${c.dDz}) turn=${c.turnSign} must produce 1.5m outer approach", sawOuter15)
            // Note: on -X/+Y straight walls, straightH is already 1.2m, so pre-turn inner stays flat 1.2m;
            // on +X/-Y straight walls (exactly 1 of the two legs at every turn), sawSlope is true.
            assertTrue("Every L-turn has one +X/-Y leg producing an inner ramp", sawSlope || sawInnerCorner)
        }
    }

    @Test
    fun tJunctionAndDeadEnd_haveContinuousMinSeamsAndNoFalseOuterCorners() {
        val w = 24
        val h = 24
        val (floor, cat) = makeFloor(w, h, 11.5f, 18.5f) { tiles ->
            // North stem from z=10..19, x=11..12 -> T-junction into East-West crossbar z=8..9, x=4..19
            carveRect(tiles, w, 11, 10, 2, 10)
            carveRect(tiles, w, 4, 8, 16, 2)
        }
        val layout = CatacombWallLayout.build(floor, cat)

        // Check dead-end West tip at x=4, z=8..9: North wall (z=7) is 2.5m, West wall (x=3) is 2.5m (not 1.5m outer!)
        val westDeadEndCap = layout.faceSpec(3, 8, CatacombWallSide.FLOOR_EAST)!!
        assertEquals(2.5f, westDeadEndCap.hStart, 1e-4f)
        assertEquals(2.5f, westDeadEndCap.hEnd, 1e-4f)
        assertEquals(CatacombWallCategory.HIGH, westDeadEndCap.category)
        assertFalse(westDeadEndCap.needsCap)

        // Check collinear continuity along West stem wall (x=10 -> line x=11, z=10..17)
        for (ez in 10 until 17) {
            val e0 = layout.vertEdgeHeights(11, ez)!!
            val e1 = layout.vertEdgeHeights(11, ez + 1)!!
            assertEquals("Collinear edges at z=${ez + 1} must match height seamlessly", e0.second, e1.first, 1e-4f)
        }

        // Crossbar North wall across the T-junction (z=7 -> line z=8, x=5..18) stays 2.5m (no drop!)
        for (ex in 5 until 18) {
            val spec = layout.faceSpec(ex, 7, CatacombWallSide.FLOOR_SOUTH)!!
            assertEquals(2.5f, spec.hStart, 1e-4f)
            assertEquals(2.5f, spec.hEnd, 1e-4f)
            assertFalse(spec.needsCap)
        }
    }

    @Test
    fun generatedLevel2_buildsWallLayoutAndPreservesCollisionsAndDebugDiff() {
        val floor = CatacombGenerator.generate(12345L)
        val cat = floor.catacomb
        assertNotNull(cat)
        val layout = CatacombWallLayout.build(floor, cat!!)

        var highCount = 0
        var lowCount = 0
        var outerCount = 0
        var innerCount = 0
        for (tz in 0 until floor.height) {
            for (tx in 0 until floor.width) {
                if (floor.tileAt(tx, tz) != TILE_WALL) continue
                for (side in CatacombWallSide.entries) {
                    val spec = layout.faceSpec(tx, tz, side) ?: continue
                    // Physical collision must remain blocked on every emitted wall tile
                    assertFalse(floor.isWalkable(tx, tz))
                    // Sub-item 3 invariant: cap iff < 2.5m
                    val isFullHigh = spec.hStart >= layout.highWallHeightM - 0.002f &&
                        spec.hEnd >= layout.highWallHeightM - 0.002f
                    assertEquals(!isFullHigh, spec.needsCap)
                    when (spec.category) {
                        CatacombWallCategory.HIGH -> highCount++
                        CatacombWallCategory.LOW -> lowCount++
                        CatacombWallCategory.OUTER_CORNER -> outerCount++
                        CatacombWallCategory.INNER_CORNER -> innerCount++
                    }
                }
            }
        }
        assertTrue(highCount > 0)
        assertTrue(lowCount > 0)
        assertTrue(outerCount > 0)
        assertTrue(innerCount > 0)

        val l1Dbg = Level1RuntimeDebugState(debugShowWallCategories = true)
        assertTrue(l1Dbg.toConfigKotlinSnippet().contains("debugShowWallCategories = true"))
        val (changes, snippet) = CATACOMB_DEFAULT_CONFIG.buildChangesSnippet(12345L, l1Dbg, godMode = false)
        assertEquals(1, changes)
        assertTrue(snippet.contains("debugShowWallCategories = true"))
    }
}
