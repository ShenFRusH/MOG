package com.example.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class CatacombWallCategory {
    HIGH,
    LOW,
    OUTER_CORNER,
    INNER_CORNER
}

enum class CatacombWallSide(
    val floorDx: Int,
    val floorDz: Int,
    val inNx: Float,
    val inNz: Float
) {
    /** Floor is at (tx, tz + 1); edge lies on z = (tz + 1) * cs; vertex order (x0 -> x1). */
    FLOOR_SOUTH(0, 1, 0f, 1f),
    /** Floor is at (tx, tz - 1); edge lies on z = tz * cs; vertex order (x1 -> x0). */
    FLOOR_NORTH(0, -1, 0f, -1f),
    /** Floor is at (tx + 1, tz); edge lies on x = (tx + 1) * cs; vertex order (z1 -> z0). */
    FLOOR_EAST(1, 0, 1f, 0f),
    /** Floor is at (tx - 1, tz); edge lies on x = tx * cs; vertex order (z0 -> z1). */
    FLOOR_WEST(-1, 0, -1f, 0f)
}

data class CatacombWallFaceSpec(
    val hStart: Float,
    val hEnd: Float,
    val reverseWinding: Boolean,
    val category: CatacombWallCategory,
    val needsCap: Boolean
)

/**
 * Pure-Kotlin Level 2 ("Катакомбы") static wall height, normal orientation, corner transition,
 * and low-cap layout solver.
 *
 * Replaces dynamic cutaway walls cleanly with spawn-locked directional heights:
 * 1. Fixed axes locked once from hero spawn yaw (`levelX` = forward, `levelY` = right).
 *    - `+levelX` / `-levelY` side of open space -> 2.5 m, inward normal.
 *    - `-levelX` / `+levelY` side of open space -> 1.2 m, outward normal (reversed winding).
 * 2. General corridor turn rules parameterized by `(incomingDir D, turnSign)` for all 4 directions:
 *    - Inner corner (`floorCount == 3`): 2.5 m far from corner, smooth 3 m ramp 2.5 -> 1.2 m before
 *      corner, 1.2 m after turn (blending back to straight height past the turn zone if needed).
 *    - Outer corner (`floorCount == 1` paired with corridor bend): 1.5 m on approach, sharp jump to
 *      2.5 m strictly at corner vertex along new direction (blending back past turn zone if needed).
 *    - T-junctions, 4-way crosses, dead-ends: minimum across all active corner/straight candidates
 *      at shared collinear vertices/edges so seams never form unexpected mid-wall steps.
 * 3. Top caps emitted only on edges `< 2.5 m` (`1.2 m`, `1.5 m`, and sloped segments); no cap at `2.5 m`.
 * 4. Physical tile collision (`floor.tiles` / `floor.isWalkable`) is read-only and completely unchanged.
 */
class CatacombWallLayout private constructor(
    val width: Int,
    val height: Int,
    val cellSize: Float,
    val highWallHeightM: Float,
    val levelXDx: Int,
    val levelXDz: Int,
    val levelYDx: Int,
    val levelYDz: Int,
    private val horizMask: ByteArray,
    private val horizH0: FloatArray,
    private val horizH1: FloatArray,
    private val horizCat: ByteArray,
    private val horizRev: ByteArray,
    private val vertMask: ByteArray,
    private val vertH0: FloatArray,
    private val vertH1: FloatArray,
    private val vertCat: ByteArray,
    private val vertRev: ByteArray
) {
    /**
     * Returns layout parameters for the wall face on [side] of wall cell ([tx], [tz]),
     * or `null` if that face does not separate `TILE_WALL` from `TILE_FLOOR`.
     */
    fun faceSpec(tx: Int, tz: Int, side: CatacombWallSide): CatacombWallFaceSpec? {
        if (tx !in 0 until width || tz !in 0 until height) return null
        return when (side) {
            CatacombWallSide.FLOOR_SOUTH -> {
                val ez = tz + 1
                if (ez > height) return null
                val idx = ez * width + tx
                if (horizMask[idx].toInt() == 0) return null
                val h0 = horizH0[idx]
                val h1 = horizH1[idx]
                val cat = CatacombWallCategory.entries[horizCat[idx].toInt()]
                CatacombWallFaceSpec(
                    hStart = h0,
                    hEnd = h1,
                    reverseWinding = horizRev[idx].toInt() != 0,
                    category = cat,
                    needsCap = h0 < highWallHeightM - CAP_EPS || h1 < highWallHeightM - CAP_EPS
                )
            }
            CatacombWallSide.FLOOR_NORTH -> {
                val idx = tz * width + tx
                if (horizMask[idx].toInt() == 0) return null
                // Vertex order for FLOOR_NORTH edge is (x1 -> x0), so start=h1, end=h0.
                val hStart = horizH1[idx]
                val hEnd = horizH0[idx]
                val cat = CatacombWallCategory.entries[horizCat[idx].toInt()]
                CatacombWallFaceSpec(
                    hStart = hStart,
                    hEnd = hEnd,
                    reverseWinding = horizRev[idx].toInt() != 0,
                    category = cat,
                    needsCap = hStart < highWallHeightM - CAP_EPS || hEnd < highWallHeightM - CAP_EPS
                )
            }
            CatacombWallSide.FLOOR_EAST -> {
                val ex = tx + 1
                if (ex > width) return null
                val idx = tz * (width + 1) + ex
                if (vertMask[idx].toInt() == 0) return null
                // Vertex order for FLOOR_EAST edge is (z1 -> z0), so start=h1, end=h0.
                val hStart = vertH1[idx]
                val hEnd = vertH0[idx]
                val cat = CatacombWallCategory.entries[vertCat[idx].toInt()]
                CatacombWallFaceSpec(
                    hStart = hStart,
                    hEnd = hEnd,
                    reverseWinding = vertRev[idx].toInt() != 0,
                    category = cat,
                    needsCap = hStart < highWallHeightM - CAP_EPS || hEnd < highWallHeightM - CAP_EPS
                )
            }
            CatacombWallSide.FLOOR_WEST -> {
                val idx = tz * (width + 1) + tx
                if (vertMask[idx].toInt() == 0) return null
                val h0 = vertH0[idx]
                val h1 = vertH1[idx]
                val cat = CatacombWallCategory.entries[vertCat[idx].toInt()]
                CatacombWallFaceSpec(
                    hStart = h0,
                    hEnd = h1,
                    reverseWinding = vertRev[idx].toInt() != 0,
                    category = cat,
                    needsCap = h0 < highWallHeightM - CAP_EPS || h1 < highWallHeightM - CAP_EPS
                )
            }
        }
    }

    /** Raw grid heights `(h at smaller coord, h at larger coord)` for a horizontal edge on line `z = ez * cs`. */
    fun horizEdgeHeights(ex: Int, ez: Int): Pair<Float, Float>? {
        if (ex !in 0 until width || ez !in 0..height) return null
        val idx = ez * width + ex
        if (horizMask[idx].toInt() == 0) return null
        return horizH0[idx] to horizH1[idx]
    }

    /** Raw grid heights `(h at smaller coord, h at larger coord)` for a vertical edge on line `x = ex * cs`. */
    fun vertEdgeHeights(ex: Int, ez: Int): Pair<Float, Float>? {
        if (ex !in 0..width || ez !in 0 until height) return null
        val idx = ez * (width + 1) + ex
        if (vertMask[idx].toInt() == 0) return null
        return vertH0[idx] to vertH1[idx]
    }

    companion object {
        const val LOW_WALL_HEIGHT_M = 1.2f
        const val OUTER_CORNER_HEIGHT_M = 1.5f
        const val HIGH_WALL_HEIGHT_M = 2.5f
        const val INNER_RAMP_LEN_M = 3.0f
        const val INNER_POST_FLAT_M = 2.0f
        const val INNER_POST_BLEND_END_M = 5.0f
        const val OUTER_APPROACH_FLAT_M = 3.0f
        const val OUTER_APPROACH_BLEND_END_M = 5.0f
        const val OUTER_POST_FLAT_M = 3.0f
        const val OUTER_POST_BLEND_END_M = 5.0f
        const val LOW_WALL_CAP_DEPTH_M = 0.22f
        private const val CAP_EPS = 0.002f
        private const val INF_H = 1e9f

        private const val FLAG_ACTIVE = 1
        private const val FLAG_INNER = 2
        private const val FLAG_OUTER = 4

        /**
         * Resolves fixed cardinal axes `(levelX, levelY)` from hero spawn yaw without depending on
         * runtime camera/hero rotation.
         * - `levelX`: hero forward vector at spawn (`(sin(yaw), cos(yaw))` snapped to cardinal axis).
         * - `levelY`: direction to the hero's right at spawn (`forward x up = (-fz, fx)`).
         */
        fun computeSpawnAxes(spawnYaw: Float = PI.toFloat()): IntArray {
            val fx = sin(spawnYaw)
            val fz = cos(spawnYaw)
            val lxDx: Int
            val lxDz: Int
            if (abs(fx) >= abs(fz)) {
                lxDx = if (fx >= 0f) 1 else -1
                lxDz = 0
            } else {
                lxDx = 0
                lxDz = if (fz >= 0f) 1 else -1
            }
            val lyDx = -lxDz
            val lyDz = lxDx
            return intArrayOf(lxDx, lxDz, lyDx, lyDz)
        }

        fun build(floor: DungeonFloor, cat: CatacombData): CatacombWallLayout {
            val w = floor.width
            val h = floor.height
            val cs = cat.cellSize.coerceAtLeast(0.25f)
            val highH = cat.wallHeight.coerceAtLeast(LOW_WALL_HEIGHT_M + 0.3f)
            val lowH = LOW_WALL_HEIGHT_M.coerceAtMost(highH - 0.1f)
            val outerH = OUTER_CORNER_HEIGHT_M.coerceIn(lowH + 0.05f, highH - 0.05f)

            val axes = computeSpawnAxes(cat.spawnYaw)
            val lxDx = axes[0]
            val lxDz = axes[1]
            val lyDx = axes[2]
            val lyDz = axes[3]

            // Identify room interiors (plus entrance staircase alcove) and door bulkheads so doorway
            // jambs or room walls are never misclassified as corridor turns.
            val totalCells = w * h
            val inRoom = BooleanArray(totalCells)
            for (i in cat.rooms.indices) {
                val r = cat.rooms[i]
                val x0 = max(0, r.cellX)
                val x1 = min(w, r.cellX + r.widthCells)
                val z0 = max(0, r.cellY)
                val z1 = min(h, r.cellY + r.depthCells)
                for (tz in z0 until z1) {
                    val row = tz * w
                    for (tx in x0 until x1) inRoom[row + tx] = true
                }
            }
            run {
                val est = cat.entranceStairs
                val x0 = max(0, floor(est.minX / cs).toInt() - 1)
                val x1 = min(w, ceil(est.maxX / cs).toInt() + 1)
                val z0 = max(0, floor(est.minZ / cs).toInt() - 1)
                val z1 = min(h, ceil(est.maxZ / cs).toInt() + 1)
                for (tz in z0 until z1) {
                    val row = tz * w
                    for (tx in x0 until x1) {
                        if (floor.tileAt(tx, tz) == TILE_FLOOR) {
                            inRoom[row + tx] = true
                        }
                    }
                }
            }

            val isDoorCell = BooleanArray(totalCells)
            for (i in cat.doors.indices) {
                val d = cat.doors[i]
                val x0 = d.cellX
                val z0 = d.cellY
                if (x0 in 0 until w && z0 in 0 until h) isDoorCell[z0 * w + x0] = true
                val x1 = if (d.horizontal) x0 + 1 else x0
                val z1 = if (d.horizontal) z0 else z0 + 1
                if (x1 in 0 until w && z1 in 0 until h) isDoorCell[z1 * w + x1] = true
            }

            fun isCorridorTile(tx: Int, tz: Int): Boolean {
                if (tx !in 0 until w || tz !in 0 until h) return false
                val idx = tz * w + tx
                return floor.tiles[idx] == TILE_FLOOR && !inRoom[idx] && !isDoorCell[idx]
            }

            // BFS distance along TILE_FLOOR from spawn so incoming corridor direction D is canonical.
            val bfsDist = IntArray(totalCells) { Int.MAX_VALUE }
            val startTx = (cat.startX / cs).toInt().coerceIn(0, w - 1)
            val startTz = (cat.startZ / cs).toInt().coerceIn(0, h - 1)
            if (floor.tileAt(startTx, startTz) == TILE_FLOOR) {
                val q = IntArray(totalCells)
                var head = 0
                var tail = 0
                val sIdx = startTz * w + startTx
                bfsDist[sIdx] = 0
                q[tail++] = sIdx
                val dxs = intArrayOf(1, -1, 0, 0)
                val dzs = intArrayOf(0, 0, 1, -1)
                while (head < tail) {
                    val cur = q[head++]
                    val cx = cur % w
                    val cz = cur / w
                    val nd = bfsDist[cur] + 1
                    for (dir in 0..3) {
                        val nx = cx + dxs[dir]
                        val nz = cz + dzs[dir]
                        if (nx !in 0 until w || nz !in 0 until h) continue
                        val nIdx = nz * w + nx
                        if (bfsDist[nIdx] == Int.MAX_VALUE && floor.tiles[nIdx] == TILE_FLOOR) {
                            bfsDist[nIdx] = nd
                            q[tail++] = nIdx
                        }
                    }
                }
            }

            val horizCount = w * (h + 1)
            val vertCount = (w + 1) * h
            val horizMask = ByteArray(horizCount)
            val horizStraight = FloatArray(horizCount) { highH }
            val horizInner0 = FloatArray(horizCount) { INF_H }
            val horizInner1 = FloatArray(horizCount) { INF_H }
            val horizOuter0 = FloatArray(horizCount) { INF_H }
            val horizOuter1 = FloatArray(horizCount) { INF_H }
            val horizRev = ByteArray(horizCount)

            val vertMask = ByteArray(vertCount)
            val vertStraight = FloatArray(vertCount) { highH }
            val vertInner0 = FloatArray(vertCount) { INF_H }
            val vertInner1 = FloatArray(vertCount) { INF_H }
            val vertOuter0 = FloatArray(vertCount) { INF_H }
            val vertOuter1 = FloatArray(vertCount) { INF_H }
            val vertRev = ByteArray(vertCount)

            fun isHighFromToWall(toWallX: Int, toWallZ: Int): Boolean {
                val dotX = toWallX * lxDx + toWallZ * lxDz
                val dotY = toWallX * lyDx + toWallZ * lyDz
                return dotX > 0 || dotY < 0
            }

            // Step 1: Populate active edges & base straight heights + normal orientations.
            for (ez in 0..h) {
                for (ex in 0 until w) {
                    val topWall = floor.tileAt(ex, ez - 1) == TILE_WALL
                    val botFloor = floor.tileAt(ex, ez) == TILE_FLOOR
                    val botWall = floor.tileAt(ex, ez) == TILE_WALL
                    val topFloor = floor.tileAt(ex, ez - 1) == TILE_FLOOR
                    val idx = ez * widthOrW(w) + ex
                    when {
                        topWall && botFloor -> {
                            // Wall is at -Z relative to floor -> toWall = (0, -1).
                            val isHigh = isHighFromToWall(0, -1)
                            horizMask[idx] = FLAG_ACTIVE.toByte()
                            horizStraight[idx] = if (isHigh) highH else lowH
                            horizRev[idx] = if (isHigh) 0 else 1
                        }
                        botWall && topFloor -> {
                            // Wall is at +Z relative to floor -> toWall = (0, +1).
                            val isHigh = isHighFromToWall(0, 1)
                            horizMask[idx] = FLAG_ACTIVE.toByte()
                            horizStraight[idx] = if (isHigh) highH else lowH
                            horizRev[idx] = if (isHigh) 0 else 1
                        }
                    }
                }
            }
            for (ez in 0 until h) {
                for (ex in 0..w) {
                    val leftWall = floor.tileAt(ex - 1, ez) == TILE_WALL
                    val rightFloor = floor.tileAt(ex, ez) == TILE_FLOOR
                    val rightWall = floor.tileAt(ex, ez) == TILE_WALL
                    val leftFloor = floor.tileAt(ex - 1, ez) == TILE_FLOOR
                    val idx = ez * (w + 1) + ex
                    when {
                        leftWall && rightFloor -> {
                            // Wall is at -X relative to floor -> toWall = (-1, 0).
                            val isHigh = isHighFromToWall(-1, 0)
                            vertMask[idx] = FLAG_ACTIVE.toByte()
                            vertStraight[idx] = if (isHigh) highH else lowH
                            vertRev[idx] = if (isHigh) 0 else 1
                        }
                        rightWall && leftFloor -> {
                            // Wall is at +X relative to floor -> toWall = (+1, 0).
                            val isHigh = isHighFromToWall(1, 0)
                            vertMask[idx] = FLAG_ACTIVE.toByte()
                            vertStraight[idx] = if (isHigh) highH else lowH
                            vertRev[idx] = if (isHigh) 0 else 1
                        }
                    }
                }
            }

            // Walks straight along wall boundary from vertex (vx, vz) in cardinal unit direction
            // (stepX, stepZ) while a continuous floor/wall boundary persists (wall on side wallSide,
            // floor on side -wallSide). Applies candidate height evaluator at each endpoint (s0, s1).
            fun walkCornerRun(
                vx: Int,
                vz: Int,
                stepX: Int,
                stepZ: Int,
                wallOffsetX: Int,
                wallOffsetZ: Int,
                maxDistM: Float,
                flagMask: Int,
                isOuter: Boolean,
                heightAtDist: (distM: Float, straightH: Float) -> Float
            ) {
                val maxSteps = ceil(maxDistM / cs).toInt().coerceAtLeast(1)
                for (k in 0 until maxSteps) {
                    val s0 = k * cs
                    val s1 = (k + 1) * cs
                    if (s0 >= maxDistM - 1e-4f) break

                    val cx0 = vx + k * stepX
                    val cz0 = vz + k * stepZ
                    if (stepX != 0) {
                        // Horizontal edge running along X at z = cz0.
                        val ex = if (stepX > 0) cx0 else cx0 - 1
                        val ez = cz0
                        if (ex !in 0 until w || ez !in 1 until h) break
                        val wallTz = if (wallOffsetZ > 0) ez else ez - 1
                        val floorTz = if (wallOffsetZ > 0) ez - 1 else ez
                        if (floor.tileAt(ex, wallTz) != TILE_WALL || floor.tileAt(ex, floorTz) != TILE_FLOOR) break
                        if (inRoom[floorTz * w + ex] || isDoorCell[floorTz * w + ex]) break
                        val idx = ez * w + ex
                        val curMask = horizMask[idx].toInt()
                        if ((curMask and FLAG_ACTIVE) == 0) break
                        val st = horizStraight[idx]
                        val hNear = heightAtDist(s0, st)
                        val hFar = heightAtDist(s1, st)
                        // p0 = (ex, ez) is smaller X; p1 = (ex + 1, ez) is larger X.
                        val hp0 = if (stepX > 0) hNear else hFar
                        val hp1 = if (stepX > 0) hFar else hNear
                        if (isOuter) {
                            horizOuter0[idx] = min(horizOuter0[idx], hp0)
                            horizOuter1[idx] = min(horizOuter1[idx], hp1)
                        } else {
                            horizInner0[idx] = min(horizInner0[idx], hp0)
                            horizInner1[idx] = min(horizInner1[idx], hp1)
                        }
                        horizMask[idx] = (curMask or flagMask).toByte()
                    } else {
                        // Vertical edge running along Z at x = cx0.
                        val ex = cx0
                        val ez = if (stepZ > 0) cz0 else cz0 - 1
                        if (ex !in 1 until w || ez !in 0 until h) break
                        val wallTx = if (wallOffsetX > 0) ex else ex - 1
                        val floorTx = if (wallOffsetX > 0) ex - 1 else ex
                        if (floor.tileAt(wallTx, ez) != TILE_WALL || floor.tileAt(floorTx, ez) != TILE_FLOOR) break
                        if (inRoom[ez * w + floorTx] || isDoorCell[ez * w + floorTx]) break
                        val idx = ez * (w + 1) + ex
                        val curMask = vertMask[idx].toInt()
                        if ((curMask and FLAG_ACTIVE) == 0) break
                        val st = vertStraight[idx]
                        val hNear = heightAtDist(s0, st)
                        val hFar = heightAtDist(s1, st)
                        // p0 = (ex, ez) is smaller Z; p1 = (ex, ez + 1) is larger Z.
                        val hp0 = if (stepZ > 0) hNear else hFar
                        val hp1 = if (stepZ > 0) hFar else hNear
                        if (isOuter) {
                            vertOuter0[idx] = min(vertOuter0[idx], hp0)
                            vertOuter1[idx] = min(vertOuter1[idx], hp1)
                        } else {
                            vertInner0[idx] = min(vertInner0[idx], hp0)
                            vertInner1[idx] = min(vertInner1[idx], hp1)
                        }
                        vertMask[idx] = (curMask or flagMask).toByte()
                    }
                }
            }

            fun sampleLegBfs(startX: Int, startZ: Int, stepX: Int, stepZ: Int): Int {
                var sum = 0L
                var cnt = 0
                for (step in 1..4) {
                    val tx = startX + stepX * step
                    val tz = startZ + stepZ * step
                    if (tx !in 0 until w || tz !in 0 until h) break
                    if (floor.tiles[tz * w + tx] != TILE_FLOOR) break
                    val d = bfsDist[tz * w + tx]
                    if (d != Int.MAX_VALUE) {
                        sum += d
                        cnt++
                    }
                }
                return if (cnt > 0) (sum / cnt).toInt() else Int.MAX_VALUE
            }

            fun floorCountAtVertex(vx: Int, vz: Int): Int {
                var cnt = 0
                if (floor.tileAt(vx - 1, vz - 1) == TILE_FLOOR) cnt++
                if (floor.tileAt(vx, vz - 1) == TILE_FLOOR) cnt++
                if (floor.tileAt(vx - 1, vz) == TILE_FLOOR) cnt++
                if (floor.tileAt(vx, vz) == TILE_FLOOR) cnt++
                return cnt
            }

            fun touchesDoorOrRoom(vx: Int, vz: Int): Boolean {
                for (dz in -1..0) {
                    for (dx in -1..0) {
                        val tx = vx + dx
                        val tz = vz + dz
                        if (tx !in 0 until w || tz !in 0 until h) return true
                        val idx = tz * w + tx
                        if (isDoorCell[idx] || inRoom[idx]) return true
                    }
                }
                return false
            }

            // Step 2: Detect corridor inner (`floorCount == 3`) and outer (`floorCount == 1` L-turn)
            // corners and apply the single general `(D, turnSign)` turn formulas.
            for (vz in 2 until h - 1) {
                for (vx in 2 until w - 1) {
                    if (touchesDoorOrRoom(vx, vz)) continue

                    val nwFloor = floor.tileAt(vx - 1, vz - 1) == TILE_FLOOR
                    val neFloor = floor.tileAt(vx, vz - 1) == TILE_FLOOR
                    val swFloor = floor.tileAt(vx - 1, vz) == TILE_FLOOR
                    val seFloor = floor.tileAt(vx, vz) == TILE_FLOOR
                    val fCount = (if (nwFloor) 1 else 0) +
                        (if (neFloor) 1 else 0) +
                        (if (swFloor) 1 else 0) +
                        (if (seFloor) 1 else 0)

                    if (fCount == 3) {
                        // Single TILE_WALL cell touches V -> concave inner corner.
                        val wallX = if (!nwFloor || !swFloor) vx - 1 else vx
                        val wallZ = if (!nwFloor || !neFloor) vz - 1 else vz
                        val sx = if (wallX == vx) 1 else -1 // X direction into wall cell from V
                        val sz = if (wallZ == vz) 1 else -1 // Z direction into wall cell from V

                        // Corridor floor cells bordering the two wall edges meeting at V:
                        val edgeXFloorX = wallX
                        val edgeXFloorZ = wallZ - sz
                        val edgeZFloorX = wallX - sx
                        val edgeZFloorZ = wallZ
                        if (!isCorridorTile(edgeXFloorX, edgeXFloorZ) ||
                            !isCorridorTile(edgeZFloorX, edgeZFloorZ)
                        ) {
                            continue
                        }

                        // uX runs along X edge (step=(sx, 0)), uZ runs along Z edge (step=(0, sz)).
                        val bfsAlongX = sampleLegBfs(edgeXFloorX, edgeXFloorZ, sx, 0)
                        val bfsAlongZ = sampleLegBfs(edgeZFloorX, edgeZFloorZ, 0, sz)

                        // Incoming corridor moves toward V (`D = -u_in`), outgoing moves away (`D2 = u_out`).
                        val dDx: Int
                        val dDz: Int
                        val d2Dx: Int
                        val d2Dz: Int
                        if (bfsAlongZ <= bfsAlongX) {
                            dDx = 0
                            dDz = -sz
                            d2Dx = sx
                            d2Dz = 0
                        } else {
                            dDx = -sx
                            dDz = 0
                            d2Dx = 0
                            d2Dz = sz
                        }
                        val cross = dDx * d2Dz - dDz * d2Dx
                        val turnSign = if (cross >= 0) 1 else -1
                        val checkD2x = -dDz * turnSign
                        val checkD2z = dDx * turnSign

                        // Pre-turn inner run: walks along -D from V, wall lies on +D2 side.
                        walkCornerRun(
                            vx = vx,
                            vz = vz,
                            stepX = -dDx,
                            stepZ = -dDz,
                            wallOffsetX = checkD2x,
                            wallOffsetZ = checkD2z,
                            maxDistM = INNER_RAMP_LEN_M,
                            flagMask = FLAG_INNER,
                            isOuter = false
                        ) { distM, _ ->
                            val t = (distM / INNER_RAMP_LEN_M).coerceIn(0f, 1f)
                            lowH + (highH - lowH) * t
                        }

                        // Post-turn inner run: walks along +D2 from V, wall lies on -D side.
                        // Flat 1.2 m over 0..2 m, then smooth blend back toward straight height over 2..5 m.
                        walkCornerRun(
                            vx = vx,
                            vz = vz,
                            stepX = checkD2x,
                            stepZ = checkD2z,
                            wallOffsetX = -dDx,
                            wallOffsetZ = -dDz,
                            maxDistM = INNER_POST_BLEND_END_M,
                            flagMask = FLAG_INNER,
                            isOuter = false
                        ) { distM, straightH ->
                            if (distM <= INNER_POST_FLAT_M) {
                                lowH
                            } else {
                                val t = ((distM - INNER_POST_FLAT_M) /
                                    (INNER_POST_BLEND_END_M - INNER_POST_FLAT_M)).coerceIn(0f, 1f)
                                lowH + (straightH - lowH) * t
                            }
                        }
                    } else if (fCount == 1) {
                        // Single TILE_FLOOR cell touches V. Confirm this is a genuine corridor L-turn
                        // outer corner (not a dead-end tip) by checking for a paired inner corner across
                        // corridor width `cw` in 2..4 cells.
                        val fCellX = if (neFloor || seFloor) vx else vx - 1
                        val fCellZ = if (swFloor || seFloor) vz else vz - 1
                        if (!isCorridorTile(fCellX, fCellZ)) continue

                        val fxDir = if (fCellX == vx) 1 else -1 // direction from V into floor along X
                        val fzDir = if (fCellZ == vz) 1 else -1 // direction from V into floor along Z

                        var pairedInnerFound = false
                        for (cw in 2..4) {
                            val ivx = vx + cw * fxDir
                            val ivz = vz + cw * fzDir
                            if (ivx !in 1 until w || ivz !in 1 until h) continue
                            if (floorCountAtVertex(ivx, ivz) == 3) {
                                // Also ensure floor extends past cw along both corridor legs.
                                val okX = floor.tileAt(fCellX + cw * fxDir, fCellZ) == TILE_FLOOR
                                val okZ = floor.tileAt(fCellX, fCellZ + cw * fzDir) == TILE_FLOOR
                                if (okX && okZ) {
                                    pairedInnerFound = true
                                    break
                                }
                            }
                        }
                        if (!pairedInnerFound) continue

                        val bfsAlongX = sampleLegBfs(fCellX, fCellZ, fxDir, 0)
                        val bfsAlongZ = sampleLegBfs(fCellX, fCellZ, 0, fzDir)

                        val dDx: Int
                        val dDz: Int
                        val d2Dx: Int
                        val d2Dz: Int
                        if (bfsAlongZ <= bfsAlongX) {
                            dDx = 0
                            dDz = -fzDir
                            d2Dx = fxDir
                            d2Dz = 0
                        } else {
                            dDx = -fxDir
                            dDz = 0
                            d2Dx = 0
                            d2Dz = fzDir
                        }
                        val cross = dDx * d2Dz - dDz * d2Dx
                        val turnSign = if (cross >= 0) 1 else -1
                        val checkD2x = -dDz * turnSign
                        val checkD2z = dDx * turnSign

                        // Pre-turn outer approach: walks along -D from V_outer, wall lies on -D2 side.
                        // Strictly 1.5 m on approach (0..3 m), then smoothly blends back to straightH (3..5 m).
                        walkCornerRun(
                            vx = vx,
                            vz = vz,
                            stepX = -dDx,
                            stepZ = -dDz,
                            wallOffsetX = -checkD2x,
                            wallOffsetZ = -checkD2z,
                            maxDistM = OUTER_APPROACH_BLEND_END_M,
                            flagMask = FLAG_OUTER,
                            isOuter = true
                        ) { distM, straightH ->
                            if (distM <= OUTER_APPROACH_FLAT_M) {
                                outerH
                            } else {
                                val t = ((distM - OUTER_APPROACH_FLAT_M) /
                                    (OUTER_APPROACH_BLEND_END_M - OUTER_APPROACH_FLAT_M)).coerceIn(0f, 1f)
                                outerH + (straightH - outerH) * t
                            }
                        }

                        // Post-turn outer run: walks along +D2 from V_outer, wall lies on +D side.
                        // Strictly 2.5 m right from corner vertex (0..3 m, sharp step at V_outer),
                        // blending toward straightH past 3 m if straight rule is lower.
                        walkCornerRun(
                            vx = vx,
                            vz = vz,
                            stepX = checkD2x,
                            stepZ = checkD2z,
                            wallOffsetX = dDx,
                            wallOffsetZ = dDz,
                            maxDistM = OUTER_POST_BLEND_END_M,
                            flagMask = FLAG_OUTER,
                            isOuter = true
                        ) { distM, straightH ->
                            if (distM <= OUTER_POST_FLAT_M || straightH >= highH - CAP_EPS) {
                                highH
                            } else {
                                val t = ((distM - OUTER_POST_FLAT_M) /
                                    (OUTER_POST_BLEND_END_M - OUTER_POST_FLAT_M)).coerceIn(0f, 1f)
                                highH + (straightH - highH) * t
                            }
                        }
                    }
                }
            }

            // Step 3: Resolve final per-edge heights & categories (min-of-candidates rule).
            val horizH0 = FloatArray(horizCount) { highH }
            val horizH1 = FloatArray(horizCount) { highH }
            val horizCat = ByteArray(horizCount)
            for (i in 0 until horizCount) {
                val mask = horizMask[i].toInt()
                if ((mask and FLAG_ACTIVE) == 0) continue
                val st = horizStraight[i]
                val b0 = if (horizOuter0[i] < INF_H * 0.5f) horizOuter0[i] else st
                val b1 = if (horizOuter1[i] < INF_H * 0.5f) horizOuter1[i] else st
                val h0 = min(b0, horizInner0[i]).coerceIn(lowH, highH)
                val h1 = min(b1, horizInner1[i]).coerceIn(lowH, highH)
                horizH0[i] = h0
                horizH1[i] = h1
                horizCat[i] = resolveCategory(mask, h0, h1, st, highH).ordinal.toByte()
            }

            val vertH0 = FloatArray(vertCount) { highH }
            val vertH1 = FloatArray(vertCount) { highH }
            val vertCat = ByteArray(vertCount)
            for (i in 0 until vertCount) {
                val mask = vertMask[i].toInt()
                if ((mask and FLAG_ACTIVE) == 0) continue
                val st = vertStraight[i]
                val b0 = if (vertOuter0[i] < INF_H * 0.5f) vertOuter0[i] else st
                val b1 = if (vertOuter1[i] < INF_H * 0.5f) vertOuter1[i] else st
                val h0 = min(b0, vertInner0[i]).coerceIn(lowH, highH)
                val h1 = min(b1, vertInner1[i]).coerceIn(lowH, highH)
                vertH0[i] = h0
                vertH1[i] = h1
                vertCat[i] = resolveCategory(mask, h0, h1, st, highH).ordinal.toByte()
            }

            return CatacombWallLayout(
                width = w,
                height = h,
                cellSize = cs,
                highWallHeightM = highH,
                levelXDx = lxDx,
                levelXDz = lxDz,
                levelYDx = lyDx,
                levelYDz = lyDz,
                horizMask = horizMask,
                horizH0 = horizH0,
                horizH1 = horizH1,
                horizCat = horizCat,
                horizRev = horizRev,
                vertMask = vertMask,
                vertH0 = vertH0,
                vertH1 = vertH1,
                vertCat = vertCat,
                vertRev = vertRev
            )
        }

        private fun widthOrW(w: Int): Int = w

        private fun resolveCategory(
            mask: Int,
            h0: Float,
            h1: Float,
            straightH: Float,
            highH: Float
        ): CatacombWallCategory {
            val isOuter = (mask and FLAG_OUTER) != 0
            val isInner = (mask and FLAG_INNER) != 0
            val maxH = max(h0, h1)
            val minH = min(h0, h1)
            if (isInner && minH < highH - 0.05f) {
                if (!isOuter || minH < OUTER_CORNER_HEIGHT_M - 0.05f) {
                    return CatacombWallCategory.INNER_CORNER
                }
            }
            if (isOuter) {
                return CatacombWallCategory.OUTER_CORNER
            }
            if (isInner) {
                return CatacombWallCategory.INNER_CORNER
            }
            return if (maxH >= highH - 0.05f && straightH >= highH - 0.05f) {
                CatacombWallCategory.HIGH
            } else {
                CatacombWallCategory.LOW
            }
        }
    }
}
