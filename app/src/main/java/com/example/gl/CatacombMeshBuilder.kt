package com.example.gl

import com.example.game.CatacombData
import com.example.game.CatacombStairMeta
import com.example.game.CatacombWallCategory
import com.example.game.CatacombWallLayout
import com.example.game.CatacombWallSide
import com.example.game.DungeonFloor
import com.example.game.ObstacleKind
import com.example.game.TILE_FLOOR
import com.example.game.TILE_WALL
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class CatacombChunkMesh(
    val cx: Int,
    val cz: Int,
    val centerX: Float,
    val centerZ: Float,
    val boundingRadius: Float,
    val floorMesh: GlMesh?,
    val wallHighMesh: GlMesh?,
    val wallLowMesh: GlMesh?,
    val wallOuterCornerMesh: GlMesh?,
    val wallInnerCornerMesh: GlMesh?,
    val wallLowCapMesh: GlMesh?,
    val wallMergedMesh: BatchedGlMesh? = null,
    val staticStoneMesh: GlMesh?,
    val staticWoodMesh: GlMesh?,
    val staticIronMesh: GlMesh?,
    val stairsMesh: GlMesh?
) {
    fun dispose() {
        floorMesh?.dispose()
        wallHighMesh?.dispose()
        wallLowMesh?.dispose()
        wallOuterCornerMesh?.dispose()
        wallInnerCornerMesh?.dispose()
        wallLowCapMesh?.dispose()
        wallMergedMesh?.dispose()
        staticStoneMesh?.dispose()
        staticWoodMesh?.dispose()
        staticIronMesh?.dispose()
        stairsMesh?.dispose()
    }
}

class CatacombMeshSet(
    val chunks: List<CatacombChunkMesh>,
    val chunkCols: Int,
    val chunkRows: Int,
    val chunkSizeCells: Int,
    var wallLightMaskTexId: Int = 0,
    val wallLightMaskOriginX: Float = 0f,
    val wallLightMaskOriginZ: Float = 0f,
    val wallLightMaskInvSizeX: Float = 1f,
    val wallLightMaskInvSizeZ: Float = 1f,
    val wallLightMaskWidth: Int = WallLightMaskBuilder.DUNGEON_RESOLUTION,
    val wallLightMaskHeight: Int = WallLightMaskBuilder.DUNGEON_RESOLUTION,
    val wallLightMaskMaxDist: Float = WallLightMaskBuilder.MAX_DIST_METERS,
    val cellSize: Float = 1.0f,
    val brazierBuckets: Array<IntArray> = emptyArray(),
    val dynamicObsBuckets: Array<IntArray> = emptyArray(),
    val propBuckets: Array<IntArray> = emptyArray()
) {
    private val chunkWorldSize: Float = (chunkSizeCells * cellSize).coerceAtLeast(1f)
    private val invChunkWorldSize: Float = 1f / chunkWorldSize

    fun chunkRangeForRadius(wx: Float, wz: Float, radius: Float, out4: IntArray) {
        out4[0] = ((wx - radius) * invChunkWorldSize).toInt().coerceIn(0, chunkCols - 1)
        out4[1] = ((wx + radius) * invChunkWorldSize).toInt().coerceIn(0, chunkCols - 1)
        out4[2] = ((wz - radius) * invChunkWorldSize).toInt().coerceIn(0, chunkRows - 1)
        out4[3] = ((wz + radius) * invChunkWorldSize).toInt().coerceIn(0, chunkRows - 1)
    }

    fun dispose() {
        for (i in chunks.indices) {
            chunks[i].dispose()
        }
        if (wallLightMaskTexId != 0) {
            GlTextureHelper.deleteTexture(wallLightMaskTexId)
            wallLightMaskTexId = 0
        }
    }
}

/**
 * Pure-CPU chunk buffers + baked wall-light SDF produced on a background worker thread.
 * Each chunk's arrays are nulled out as soon as its GPU VBOs are uploaded on the GL thread
 * so peak heap drops promptly during transition.
 */
class PreparedCatacombChunkData(
    val cx: Int,
    val cz: Int,
    val centerX: Float,
    val centerZ: Float,
    val boundingRadius: Float,
    var floorData: FloatArray?,
    var wallHighData: FloatArray?,
    var wallLowData: FloatArray?,
    var wallOuterCornerData: FloatArray?,
    var wallInnerCornerData: FloatArray?,
    var wallLowCapData: FloatArray?,
    var wallMergedData: FloatArray? = null,
    var staticStoneData: FloatArray?,
    var staticWoodData: FloatArray?,
    var staticIronData: FloatArray?,
    var stairsData: FloatArray?
) {
    fun releaseCpuArrays() {
        floorData = null
        wallHighData = null
        wallLowData = null
        wallOuterCornerData = null
        wallInnerCornerData = null
        wallLowCapData = null
        wallMergedData = null
        staticStoneData = null
        staticWoodData = null
        staticIronData = null
        stairsData = null
    }
}

class PreparedCatacombCpuData(
    val generationId: Long,
    val chunks: ArrayList<PreparedCatacombChunkData>,
    val chunkCols: Int,
    val chunkRows: Int,
    val chunkSizeCells: Int,
    var bakedWallMask: BakedWallLightMask?,
    val buildCpuMs: Float
) {
    fun releaseAll() {
        for (i in chunks.indices) chunks[i].releaseCpuArrays()
        chunks.clear()
        bakedWallMask = null
    }
}

/**
 * Builds frustum-cullable 16x16 cell static chunks for Level 2 Catacombs (`96x96` -> `6x6` chunks):
 * - Computes static spawn-locked wall heights, inward/outward normals, corridor turn transitions,
 *   and top caps strictly on walls `< 2.5 m` via [CatacombWallLayout].
 * - Splits walls by [CatacombWallCategory] (`wallHighMesh`, `wallLowMesh`, `wallOuterCornerMesh`,
 *   `wallInnerCornerMesh`, plus `wallLowCapMesh`) so normal rendering and live category debug coloring
 *   switch without rebuilding VBOs.
 * - Batches indestructible interior furniture (`CATACOMB_PILLAR`, `CATACOMB_SHELF`, `CATACOMB_DESK`,
 *   `CATACOMB_CHAIR`, `CATACOMB_BUNK`, `CATACOMB_LATRINE`, `CATACOMB_RUBBLE_DEBRIS`, `CATACOMB_CELL_BARS`).
 * - Generates physical `0.20m x 0.25m` staircase meshes for entrance and exit shafts.
 */
object CatacombMeshBuilder {
    fun prepareCpuData(
        floor: DungeonFloor,
        cat: CatacombData,
        pillarMaskInsetM: Float = 0.10f
    ): PreparedCatacombCpuData {
        val t0 = System.nanoTime()
        val cs = cat.cellSize
        val chunkCells = 16
        val cols = ceil(floor.width.toFloat() / chunkCells).toInt().coerceAtLeast(1)
        val rows = ceil(floor.height.toFloat() / chunkCells).toInt().coerceAtLeast(1)
        val chunkCount = cols * rows

        val floorAccs = Array(chunkCount) { VertexAcc(1024) }
        val wallHighAccs = Array(chunkCount) { VertexAcc(512) }
        val wallLowAccs = Array(chunkCount) { VertexAcc(512) }
        val wallOuterAccs = Array(chunkCount) { VertexAcc(256) }
        val wallInnerAccs = Array(chunkCount) { VertexAcc(256) }
        val wallLowCapAccs = Array(chunkCount) { VertexAcc(512) }
        val stoneAccs = Array(chunkCount) { VertexAcc(256) }
        val woodAccs = Array(chunkCount) { VertexAcc(256) }
        val ironAccs = Array(chunkCount) { VertexAcc(256) }
        val stairAccs = Array(chunkCount) { VertexAcc(256) }

        val wallLayout = CatacombWallLayout.build(floor, cat)
        val highH = wallLayout.highWallHeightM
        val capDepth = CatacombWallLayout.LOW_WALL_CAP_DEPTH_M.coerceAtMost(cs * 0.45f)
        val uvScale = 0.5f

        val exitSt = cat.exitStairs

        fun chunkIndexForWorld(wx: Float, wz: Float): Int {
            val cx = (wx / (chunkCells * cs)).toInt().coerceIn(0, cols - 1)
            val cz = (wz / (chunkCells * cs)).toInt().coerceIn(0, rows - 1)
            return cz * cols + cx
        }

        fun tileOverlapsExitShaft(x0: Float, z0: Float, x1: Float, z1: Float): Boolean {
            return x1 > exitSt.minX + 0.02f &&
                x0 < exitSt.maxX - 0.02f &&
                z1 > exitSt.minZ + 0.02f &&
                z0 < exitSt.maxZ - 0.02f
        }

        for (tz in 0 until floor.height) {
            val cz = (tz / chunkCells).coerceIn(0, rows - 1)
            for (tx in 0 until floor.width) {
                val cx = (tx / chunkCells).coerceIn(0, cols - 1)
                val ci = cz * cols + cx
                val t = floor.tileAt(tx, tz)
                val x0 = tx * cs
                val z0 = tz * cs
                val x1 = x0 + cs
                val z1 = z0 + cs

                if (t == TILE_FLOOR) {
                    if (!tileOverlapsExitShaft(x0, z0, x1, z1)) {
                        floorAccs[ci].quad(
                            x0, 0f, z0, x0 * uvScale, z0 * uvScale,
                            x0, 0f, z1, x0 * uvScale, z1 * uvScale,
                            x1, 0f, z1, x1 * uvScale, z1 * uvScale,
                            x1, 0f, z0, x1 * uvScale, z0 * uvScale,
                            0f, 1f, 0f
                        )
                    } else {
                        emitFloorAroundHole(floorAccs[ci], x0, z0, x1, z1, exitSt.minX, exitSt.minZ, exitSt.maxX, exitSt.maxZ, uvScale)
                    }
                } else if (t == TILE_WALL) {
                    addWallCellGeometry(
                        wallHighAcc = wallHighAccs[ci],
                        wallLowAcc = wallLowAccs[ci],
                        wallOuterAcc = wallOuterAccs[ci],
                        wallInnerAcc = wallInnerAccs[ci],
                        wallLowCapAcc = wallLowCapAccs[ci],
                        layout = wallLayout,
                        floor = floor,
                        tx = tx,
                        tz = tz,
                        x0 = x0,
                        z0 = z0,
                        x1 = x1,
                        z1 = z1,
                        highH = highH,
                        capDepth = capDepth,
                        uvScale = uvScale
                    )
                }
            }
        }

        // Physical staircases (Entrance upward sealed steps + Exit downward open shaft)
        buildEntranceStairsGeometry(
            meta = cat.entranceStairs,
            stairAcc = stairAccs[chunkIndexForWorld(cat.entranceStairs.minX, cat.entranceStairs.minZ)],
            stoneAcc = stoneAccs[chunkIndexForWorld(cat.entranceStairs.minX, cat.entranceStairs.minZ)],
            uvScale = 0.55f
        )
        buildExitStairsGeometry(
            meta = exitSt,
            stairAcc = stairAccs[chunkIndexForWorld(exitSt.minX, exitSt.minZ)],
            stoneAcc = stoneAccs[chunkIndexForWorld(exitSt.minX, exitSt.minZ)],
            uvScale = 0.55f
        )

        // Batch indestructible Catacomb room furniture & cell bars per 16x16 chunk
        val obs = floor.obstacles
        for (i in obs.indices) {
            val o = obs[i]
            val ci = chunkIndexForWorld(o.x, o.z)
            when (o.kind) {
                ObstacleKind.CATACOMB_PILLAR -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    val h = o.height.coerceAtLeast(1.2f)
                    addRotatedBox(stoneAccs[ci], o.x, 0f, o.z, o.rotY, w * 1.16f, 0.16f, d * 1.16f, 0.45f)
                    addCylinder(stoneAccs[ci], o.x, 0.16f, o.z, w * 0.52f, d * 0.52f, 0.12f, 12, 0.5f)
                    addCylinder(stoneAccs[ci], o.x, 0.28f, o.z, w * 0.44f, d * 0.44f, (h - 0.56f).coerceAtLeast(0.4f), 12, 0.5f)
                    addCylinder(stoneAccs[ci], o.x, h - 0.28f, o.z, w * 0.52f, d * 0.52f, 0.10f, 12, 0.5f)
                    addRotatedBox(stoneAccs[ci], o.x, h - 0.18f, o.z, o.rotY, w * 1.16f, 0.18f, d * 1.16f, 0.45f)
                }
                ObstacleKind.CATACOMB_SHELF -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    val h = o.height.coerceAtLeast(1.4f)
                    addRotatedBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, w, 0.08f, d, 0.5f)
                    for (tier in 1..3) {
                        addRotatedBox(woodAccs[ci], o.x, h * (tier * 0.28f), o.z, o.rotY, w, 0.06f, d, 0.5f)
                    }
                    addRotatedBox(woodAccs[ci], o.x, h - 0.06f, o.z, o.rotY, w, 0.06f, d, 0.5f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, -o.halfW + 0.05f, 0f, -o.halfD + 0.05f, 0.09f, h, 0.09f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, o.halfW - 0.05f, 0f, -o.halfD + 0.05f, 0.09f, h, 0.09f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, -o.halfW + 0.05f, 0f, o.halfD - 0.05f, 0.09f, h, 0.09f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, o.halfW - 0.05f, 0f, o.halfD - 0.05f, 0.09f, h, 0.09f)
                }
                ObstacleKind.CATACOMB_DESK -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    val topY = o.height.coerceIn(0.75f, 0.92f)
                    addRotatedBox(woodAccs[ci], o.x, topY - 0.09f, o.z, o.rotY, w, 0.09f, d, 0.5f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, -o.halfW + 0.10f, 0f, 0f, 0.12f, topY - 0.09f, d * 0.86f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, o.halfW - 0.10f, 0f, 0f, 0.12f, topY - 0.09f, d * 0.86f)
                }
                ObstacleKind.CATACOMB_CHAIR -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    addRotatedBox(woodAccs[ci], o.x, 0.42f, o.z, o.rotY, w, 0.06f, d, 0.5f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0.48f, o.z, o.rotY, 0f, 0f, -o.halfD + 0.04f, w, 0.48f, 0.07f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, -o.halfW + 0.05f, 0f, -o.halfD + 0.05f, 0.07f, 0.42f, 0.07f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, o.halfW - 0.05f, 0f, -o.halfD + 0.05f, 0.07f, 0.42f, 0.07f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, -o.halfW + 0.05f, 0f, o.halfD - 0.05f, 0.07f, 0.42f, 0.07f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, o.halfW - 0.05f, 0f, o.halfD - 0.05f, 0.07f, 0.42f, 0.07f)
                }
                ObstacleKind.CATACOMB_BUNK -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    addRotatedBox(woodAccs[ci], o.x, 0.34f, o.z, o.rotY, w, 0.14f, d, 0.5f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, -o.halfW + 0.07f, 0f, -o.halfD + 0.07f, 0.10f, 0.56f, 0.10f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, o.halfW - 0.07f, 0f, -o.halfD + 0.07f, 0.10f, 0.56f, 0.10f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, -o.halfW + 0.07f, 0f, o.halfD - 0.07f, 0.10f, 0.56f, 0.10f)
                    addPostOffsetBox(woodAccs[ci], o.x, 0f, o.z, o.rotY, o.halfW - 0.07f, 0f, o.halfD - 0.07f, 0.10f, 0.56f, 0.10f)
                }
                ObstacleKind.CATACOMB_LATRINE -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    addRotatedBox(stoneAccs[ci], o.x, 0f, o.z, o.rotY, w, 0.46f, d, 0.55f)
                    addRotatedBox(woodAccs[ci], o.x, 0.46f, o.z, o.rotY, w * 0.92f, 0.06f, d * 0.92f, 0.55f)
                }
                ObstacleKind.CATACOMB_RUBBLE_DEBRIS -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    val h = o.height.coerceIn(0.45f, 1.3f)
                    addRockPolyhedron(stoneAccs[ci], o.x, 0f, o.z, o.rotY, 0f, h * 0.34f, 0f, w * 0.92f, h * 0.72f, d * 0.92f, segs = 8, rings = 4, seed = i * 13 + 1)
                    addRockPolyhedron(stoneAccs[ci], o.x, 0f, o.z, o.rotY, -w * 0.20f, h * 0.26f, d * 0.16f, w * 0.56f, h * 0.54f, d * 0.54f, segs = 8, rings = 4, seed = i * 13 + 2)
                    addRockPolyhedron(stoneAccs[ci], o.x, 0f, o.z, o.rotY, w * 0.22f, h * 0.22f, -d * 0.14f, w * 0.48f, h * 0.46f, d * 0.48f, segs = 8, rings = 4, seed = i * 13 + 3)
                    addRockPolyhedron(stoneAccs[ci], o.x, 0f, o.z, o.rotY, 0.05f * w, h * 0.50f, -0.04f * d, w * 0.38f, h * 0.42f, d * 0.38f, segs = 8, rings = 4, seed = i * 13 + 4)
                }
                ObstacleKind.CATACOMB_CELL_BARS -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    val h = o.height.coerceAtLeast(2.2f)
                    val alongX = w >= d
                    val span = if (alongX) w else d
                    addRotatedBox(ironAccs[ci], o.x, 0.06f, o.z, 0f, w, 0.07f, d, 0.5f)
                    addRotatedBox(ironAccs[ci], o.x, h - 0.14f, o.z, 0f, w, 0.08f, d, 0.5f)
                    val barCount = max(2, (span / 0.28f).toInt())
                    for (bi in 0 until barCount) {
                        val frac = if (barCount == 1) 0f else -span * 0.40f + (span * 0.80f) * bi / (barCount - 1)
                        val bx = if (alongX) o.x + frac else o.x
                        val bz = if (alongX) o.z else o.z + frac
                        addCylinder(ironAccs[ci], bx, 0.06f, bz, 0.032f, 0.032f, h - 0.06f, 8, 0.5f)
                    }
                }
                else -> Unit
            }
        }

        val preparedChunks = ArrayList<PreparedCatacombChunkData>(chunkCount)
        val halfSpan = chunkCells * cs * 0.5f
        val chunkRad = hypot(halfSpan, halfSpan)
        for (cz in 0 until rows) {
            for (cx in 0 until cols) {
                val ci = cz * cols + cx
                val centerX = (cx * chunkCells + chunkCells * 0.5f) * cs
                val centerZ = (cz * chunkCells + chunkCells * 0.5f) * cs
                fun toArrOrNull(acc: VertexAcc): FloatArray? {
                    val arr = acc.toArray()
                    return if (arr.isEmpty()) null else arr
                }
                val highArr = toArrOrNull(wallHighAccs[ci])
                val lowArr = toArrOrNull(wallLowAccs[ci])
                val outerArr = toArrOrNull(wallOuterAccs[ci])
                val innerArr = toArrOrNull(wallInnerAccs[ci])
                val capArr = toArrOrNull(wallLowCapAccs[ci])
                val mergedWallArr = mergeWallVertexArrays(highArr, lowArr, outerArr, innerArr, capArr)
                preparedChunks.add(
                    PreparedCatacombChunkData(
                        cx = cx,
                        cz = cz,
                        centerX = centerX,
                        centerZ = centerZ,
                        boundingRadius = chunkRad,
                        floorData = toArrOrNull(floorAccs[ci]),
                        wallHighData = highArr,
                        wallLowData = lowArr,
                        wallOuterCornerData = outerArr,
                        wallInnerCornerData = innerArr,
                        wallLowCapData = capArr,
                        wallMergedData = mergedWallArr,
                        staticStoneData = toArrOrNull(stoneAccs[ci]),
                        staticWoodData = toArrOrNull(woodAccs[ci]),
                        staticIronData = toArrOrNull(ironAccs[ci]),
                        stairsData = toArrOrNull(stairAccs[ci])
                    )
                )
            }
        }

        val bakedMask = WallLightMaskBuilder.bakeCatacomb(
            floor = floor,
            cat = cat,
            resolution = WallLightMaskBuilder.LEVEL1_RESOLUTION,
            pillarInsetM = pillarMaskInsetM
        )
        val cpuMs = (System.nanoTime() - t0) / 1_000_000f
        return PreparedCatacombCpuData(
            generationId = floor.generationId,
            chunks = preparedChunks,
            chunkCols = cols,
            chunkRows = rows,
            chunkSizeCells = chunkCells,
            bakedWallMask = bakedMask,
            buildCpuMs = cpuMs
        )
    }

    private fun mergeWallVertexArrays(
        high: FloatArray?,
        low: FloatArray?,
        outer: FloatArray?,
        inner: FloatArray?,
        lowCap: FloatArray?
    ): FloatArray? {
        val totalSrcVerts =
            ((high?.size ?: 0) + (low?.size ?: 0) + (outer?.size ?: 0) + (inner?.size ?: 0) + (lowCap?.size ?: 0)) / 8
        if (totalSrcVerts <= 0) return null
        val out = FloatArray(totalSrcVerts * 11)
        var dst = 0
        fun copyTint(src: FloatArray?, r: Float, g: Float, b: Float) {
            if (src == null) return
            var i = 0
            while (i + 7 < src.size) {
                out[dst++] = src[i]
                out[dst++] = src[i + 1]
                out[dst++] = src[i + 2]
                out[dst++] = src[i + 3]
                out[dst++] = src[i + 4]
                out[dst++] = src[i + 5]
                out[dst++] = src[i + 6]
                out[dst++] = src[i + 7]
                out[dst++] = r
                out[dst++] = g
                out[dst++] = b
                i += 8
            }
        }
        copyTint(high, 1f, 1f, 1f)
        copyTint(low, 1f, 1f, 1f)
        copyTint(outer, 1f, 1f, 1f)
        copyTint(inner, 1f, 1f, 1f)
        copyTint(lowCap, 0.78f, 0.78f, 0.80f)
        return out
    }

    /** Uploads one prepared catacomb chunk to GLES 3.0 VBOs and frees its CPU arrays immediately. */
    fun uploadPreparedChunk(chunk: PreparedCatacombChunkData): CatacombChunkMesh {
        fun up(arr: FloatArray?): GlMesh? = if (arr == null || arr.isEmpty()) null else GlMesh(arr)
        fun upBatched(arr: FloatArray?): BatchedGlMesh? = if (arr == null || arr.isEmpty()) null else BatchedGlMesh(arr)
        val mesh = CatacombChunkMesh(
            cx = chunk.cx,
            cz = chunk.cz,
            centerX = chunk.centerX,
            centerZ = chunk.centerZ,
            boundingRadius = chunk.boundingRadius,
            floorMesh = up(chunk.floorData),
            wallHighMesh = up(chunk.wallHighData),
            wallLowMesh = up(chunk.wallLowData),
            wallOuterCornerMesh = up(chunk.wallOuterCornerData),
            wallInnerCornerMesh = up(chunk.wallInnerCornerData),
            wallLowCapMesh = up(chunk.wallLowCapData),
            wallMergedMesh = upBatched(chunk.wallMergedData),
            staticStoneMesh = up(chunk.staticStoneData),
            staticWoodMesh = up(chunk.staticWoodData),
            staticIronMesh = up(chunk.staticIronData),
            stairsMesh = up(chunk.stairsData)
        )
        chunk.releaseCpuArrays()
        return mesh
    }

    /** Builds 16x16 cell spatial buckets for Catacomb braziers, dynamic obstacles, and props. */
    fun buildSpatialBuckets(
        floor: DungeonFloor,
        cat: CatacombData,
        chunkCols: Int,
        chunkRows: Int,
        chunkSizeCells: Int
    ): Triple<Array<IntArray>, Array<IntArray>, Array<IntArray>> {
        val count = (chunkCols * chunkRows).coerceAtLeast(1)
        val invWorld = 1f / (chunkSizeCells * cat.cellSize).coerceAtLeast(1f)
        val emptyInts = IntArray(0)
        fun ci(wx: Float, wz: Float): Int {
            val cx = (wx * invWorld).toInt().coerceIn(0, chunkCols - 1)
            val cz = (wz * invWorld).toInt().coerceIn(0, chunkRows - 1)
            return cz * chunkCols + cx
        }

        val brazLists = Array(count) { ArrayList<Int>(4) }
        for (i in floor.braziers.indices) {
            val b = floor.braziers[i]
            brazLists[ci(b.x, b.z)].add(i)
        }

        val obsLists = Array(count) { ArrayList<Int>(4) }
        for (i in floor.obstacles.indices) {
            val o = floor.obstacles[i]
            when (o.kind) {
                ObstacleKind.CATACOMB_DOOR,
                ObstacleKind.CATACOMB_LOCKED_DOOR,
                ObstacleKind.CATACOMB_PRISON_GATE,
                ObstacleKind.CATACOMB_EXIT_DOOR,
                ObstacleKind.CATACOMB_BARRICADE,
                ObstacleKind.CATACOMB_DUMMY,
                ObstacleKind.CATACOMB_WARDROBE,
                ObstacleKind.CATACOMB_WEAPON_RACK,
                ObstacleKind.CATACOMB_SAFE -> obsLists[ci(o.x, o.z)].add(i)
                else -> Unit
            }
        }

        val propLists = Array(count) { ArrayList<Int>(4) }
        for (i in floor.props.indices) {
            val p = floor.props[i]
            propLists[ci(p.x, p.z)].add(i)
        }

        return Triple(
            Array(count) { if (brazLists[it].isEmpty()) emptyInts else brazLists[it].toIntArray() },
            Array(count) { if (obsLists[it].isEmpty()) emptyInts else obsLists[it].toIntArray() },
            Array(count) { if (propLists[it].isEmpty()) emptyInts else propLists[it].toIntArray() }
        )
    }

    /** Synchronous wrapper kept for direct callers/fallback paths. */
    fun build(
        floor: DungeonFloor,
        cat: CatacombData,
        pillarMaskInsetM: Float = 0.10f
    ): CatacombMeshSet {
        val prepared = prepareCpuData(floor, cat, pillarMaskInsetM)
        val uploaded = ArrayList<CatacombChunkMesh>(prepared.chunks.size)
        for (i in prepared.chunks.indices) {
            uploaded.add(uploadPreparedChunk(prepared.chunks[i]))
        }
        val mask = prepared.bakedWallMask!!
        val wallMaskTexId = GlTextureHelper.uploadLuminanceMask(mask.texels, mask.width, mask.height)
        val (bBuckets, oBuckets, pBuckets) = buildSpatialBuckets(
            floor, cat, prepared.chunkCols, prepared.chunkRows, prepared.chunkSizeCells
        )
        prepared.releaseAll()
        return CatacombMeshSet(
            chunks = uploaded,
            chunkCols = prepared.chunkCols,
            chunkRows = prepared.chunkRows,
            chunkSizeCells = prepared.chunkSizeCells,
            wallLightMaskTexId = wallMaskTexId,
            wallLightMaskOriginX = mask.originX,
            wallLightMaskOriginZ = mask.originZ,
            wallLightMaskInvSizeX = 1f / mask.spanX,
            wallLightMaskInvSizeZ = 1f / mask.spanZ,
            wallLightMaskWidth = mask.width,
            wallLightMaskHeight = mask.height,
            wallLightMaskMaxDist = mask.maxDistMeters,
            cellSize = cat.cellSize,
            brazierBuckets = bBuckets,
            dynamicObsBuckets = oBuckets,
            propBuckets = pBuckets
        )
    }

    private fun emitFloorAroundHole(
        acc: VertexAcc,
        x0: Float, z0: Float, x1: Float, z1: Float,
        hx0: Float, hz0: Float, hx1: Float, hz1: Float,
        uvScale: Float
    ) {
        val ix0 = max(x0, hx0); val ix1 = min(x1, hx1)
        val iz0 = max(z0, hz0); val iz1 = min(z1, hz1)
        if (ix1 <= ix0 || iz1 <= iz0) return
        fun emitRect(rx0: Float, rz0: Float, rx1: Float, rz1: Float) {
            if (rx1 - rx0 < 0.004f || rz1 - rz0 < 0.004f) return
            acc.quad(
                rx0, 0f, rz0, rx0 * uvScale, rz0 * uvScale,
                rx0, 0f, rz1, rx0 * uvScale, rz1 * uvScale,
                rx1, 0f, rz1, rx1 * uvScale, rz1 * uvScale,
                rx1, 0f, rz0, rx1 * uvScale, rz0 * uvScale,
                0f, 1f, 0f
            )
        }
        emitRect(x0, z0, x1, iz0)
        emitRect(x0, iz1, x1, z1)
        emitRect(x0, iz0, ix0, iz1)
        emitRect(ix1, iz0, x1, iz1)
    }

    private fun addWallCellGeometry(
        wallHighAcc: VertexAcc,
        wallLowAcc: VertexAcc,
        wallOuterAcc: VertexAcc,
        wallInnerAcc: VertexAcc,
        wallLowCapAcc: VertexAcc,
        layout: CatacombWallLayout,
        floor: DungeonFloor,
        tx: Int,
        tz: Int,
        x0: Float,
        z0: Float,
        x1: Float,
        z1: Float,
        highH: Float,
        capDepth: Float,
        uvScale: Float
    ) {
        val uX0 = x0 * uvScale
        val uX1 = x1 * uvScale
        val uZ0 = z0 * uvScale
        val uZ1 = z1 * uvScale
        val vBot = highH * uvScale

        fun accFor(category: CatacombWallCategory): VertexAcc = when (category) {
            CatacombWallCategory.HIGH -> wallHighAcc
            CatacombWallCategory.LOW -> wallLowAcc
            CatacombWallCategory.OUTER_CORNER -> wallOuterAcc
            CatacombWallCategory.INNER_CORNER -> wallInnerAcc
        }

        fun emitVerticalFace(
            acc: VertexAcc,
            ax: Float, az: Float, uA: Float, hA: Float,
            bx: Float, bz: Float, uB: Float, hB: Float,
            inNx: Float, inNz: Float,
            reverseWinding: Boolean
        ) {
            val vTopA = (highH - hA) * uvScale
            val vTopB = (highH - hB) * uvScale
            if (!reverseWinding) {
                acc.quad(
                    ax, 0f, az, uA, vBot,
                    bx, 0f, bz, uB, vBot,
                    bx, hB, bz, uB, vTopB,
                    ax, hA, az, uA, vTopA,
                    inNx, 0f, inNz
                )
            } else {
                acc.quad(
                    bx, 0f, bz, uB, vBot,
                    ax, 0f, az, uA, vBot,
                    ax, hA, az, uA, vTopA,
                    bx, hB, bz, uB, vTopB,
                    -inNx, 0f, -inNz
                )
            }
        }

        val specS = layout.faceSpec(tx, tz, CatacombWallSide.FLOOR_SOUTH)
        val specN = layout.faceSpec(tx, tz, CatacombWallSide.FLOOR_NORTH)
        val specE = layout.faceSpec(tx, tz, CatacombWallSide.FLOOR_EAST)
        val specW = layout.faceSpec(tx, tz, CatacombWallSide.FLOOR_WEST)

        if (specS != null) {
            emitVerticalFace(
                accFor(specS.category),
                x0, z1, uX0, specS.hStart,
                x1, z1, uX1, specS.hEnd,
                CatacombWallSide.FLOOR_SOUTH.inNx, CatacombWallSide.FLOOR_SOUTH.inNz,
                specS.reverseWinding
            )
        }
        if (specN != null) {
            emitVerticalFace(
                accFor(specN.category),
                x1, z0, uX1, specN.hStart,
                x0, z0, uX0, specN.hEnd,
                CatacombWallSide.FLOOR_NORTH.inNx, CatacombWallSide.FLOOR_NORTH.inNz,
                specN.reverseWinding
            )
        }
        if (specE != null) {
            emitVerticalFace(
                accFor(specE.category),
                x1, z1, uZ1, specE.hStart,
                x1, z0, uZ0, specE.hEnd,
                CatacombWallSide.FLOOR_EAST.inNx, CatacombWallSide.FLOOR_EAST.inNz,
                specE.reverseWinding
            )
        }
        if (specW != null) {
            emitVerticalFace(
                accFor(specW.category),
                x0, z0, uZ0, specW.hStart,
                x0, z1, uZ1, specW.hEnd,
                CatacombWallSide.FLOOR_WEST.inNx, CatacombWallSide.FLOOR_WEST.inNz,
                specW.reverseWinding
            )
        }

        // Low-wall top caps (< 2.5 m only; 2.5 m walls have zero cap per spec).
        val capN = specN != null && specN.needsCap
        val capS = specS != null && specS.needsCap
        val capW = specW != null && specW.needsCap
        val capE = specE != null && specE.needsCap

        if (capN) {
            // FLOOR_NORTH vertex order is (x1 -> x0), so x0 height is hEnd, x1 height is hStart.
            emitZStripCap(wallLowCapAcc, x0, x1, z0, z0 + capDepth, specN!!.hEnd, specN.hStart, uvScale)
        }
        if (capS) {
            emitZStripCap(wallLowCapAcc, x0, x1, z1 - capDepth, z1, specS!!.hStart, specS.hEnd, uvScale)
        }

        val zTrim0 = if (capN) z0 + capDepth else z0
        val zTrim1 = if (capS) z1 - capDepth else z1
        val cellZSpan = (z1 - z0).coerceAtLeast(1e-4f)
        if (zTrim1 > zTrim0 + 1e-4f) {
            val f0 = (zTrim0 - z0) / cellZSpan
            val f1 = (zTrim1 - z0) / cellZSpan
            if (capW) {
                val hz0 = specW!!.hStart
                val hz1 = specW.hEnd
                emitXStripCap(
                    wallLowCapAcc,
                    x0, x0 + capDepth,
                    zTrim0, zTrim1,
                    hz0 + (hz1 - hz0) * f0,
                    hz0 + (hz1 - hz0) * f1,
                    uvScale
                )
            }
            if (capE) {
                // FLOOR_EAST vertex order is (z1 -> z0), so z0 height is hEnd, z1 height is hStart.
                val hz0 = specE!!.hEnd
                val hz1 = specE.hStart
                emitXStripCap(
                    wallLowCapAcc,
                    x1 - capDepth, x1,
                    zTrim0, zTrim1,
                    hz0 + (hz1 - hz0) * f0,
                    hz0 + (hz1 - hz0) * f1,
                    uvScale
                )
            }
        }

        // Fill convex exterior corner squares on low-wall corner tiles (e.g. room SE corners)
        // where both adjacent wall segments are < 2.5 m so no corner notch remains.
        if (!capN && !capW && floor.tileAt(tx - 1, tz - 1) == TILE_FLOOR) {
            val adjN = layout.faceSpec(tx - 1, tz, CatacombWallSide.FLOOR_NORTH)
            val adjW = layout.faceSpec(tx, tz - 1, CatacombWallSide.FLOOR_WEST)
            if (adjN != null && adjN.needsCap && adjW != null && adjW.needsCap) {
                emitFlatCornerCap(
                    wallLowCapAcc,
                    x0, z0, x0 + capDepth, z0 + capDepth,
                    min(adjN.hStart, adjW.hEnd),
                    uvScale
                )
            }
        }
        if (!capN && !capE && floor.tileAt(tx + 1, tz - 1) == TILE_FLOOR) {
            val adjN = layout.faceSpec(tx + 1, tz, CatacombWallSide.FLOOR_NORTH)
            val adjE = layout.faceSpec(tx, tz - 1, CatacombWallSide.FLOOR_EAST)
            if (adjN != null && adjN.needsCap && adjE != null && adjE.needsCap) {
                emitFlatCornerCap(
                    wallLowCapAcc,
                    x1 - capDepth, z0, x1, z0 + capDepth,
                    min(adjN.hEnd, adjE.hStart),
                    uvScale
                )
            }
        }
        if (!capS && !capW && floor.tileAt(tx - 1, tz + 1) == TILE_FLOOR) {
            val adjS = layout.faceSpec(tx - 1, tz, CatacombWallSide.FLOOR_SOUTH)
            val adjW = layout.faceSpec(tx, tz + 1, CatacombWallSide.FLOOR_WEST)
            if (adjS != null && adjS.needsCap && adjW != null && adjW.needsCap) {
                emitFlatCornerCap(
                    wallLowCapAcc,
                    x0, z1 - capDepth, x0 + capDepth, z1,
                    min(adjS.hEnd, adjW.hStart),
                    uvScale
                )
            }
        }
        if (!capS && !capE && floor.tileAt(tx + 1, tz + 1) == TILE_FLOOR) {
            val adjS = layout.faceSpec(tx + 1, tz, CatacombWallSide.FLOOR_SOUTH)
            val adjE = layout.faceSpec(tx, tz + 1, CatacombWallSide.FLOOR_EAST)
            if (adjS != null && adjS.needsCap && adjE != null && adjE.needsCap) {
                emitFlatCornerCap(
                    wallLowCapAcc,
                    x1 - capDepth, z1 - capDepth, x1, z1,
                    min(adjS.hStart, adjE.hEnd),
                    uvScale
                )
            }
        }
    }

    private fun emitZStripCap(
        acc: VertexAcc,
        x0: Float,
        x1: Float,
        z0: Float,
        z1: Float,
        hAtX0: Float,
        hAtX1: Float,
        uvScale: Float
    ) {
        val dx = x1 - x0
        val dh = hAtX1 - hAtX0
        val len = hypot(dx, dh).coerceAtLeast(1e-4f)
        val nx = -dh / len
        val ny = dx / len
        acc.quad(
            x0, hAtX0, z0, x0 * uvScale, z0 * uvScale,
            x0, hAtX0, z1, x0 * uvScale, z1 * uvScale,
            x1, hAtX1, z1, x1 * uvScale, z1 * uvScale,
            x1, hAtX1, z0, x1 * uvScale, z0 * uvScale,
            nx, ny, 0f
        )
    }

    private fun emitXStripCap(
        acc: VertexAcc,
        x0: Float,
        x1: Float,
        z0: Float,
        z1: Float,
        hAtZ0: Float,
        hAtZ1: Float,
        uvScale: Float
    ) {
        val dz = z1 - z0
        val dh = hAtZ1 - hAtZ0
        val len = hypot(dz, dh).coerceAtLeast(1e-4f)
        val ny = dz / len
        val nz = -dh / len
        acc.quad(
            x0, hAtZ0, z0, x0 * uvScale, z0 * uvScale,
            x0, hAtZ1, z1, x0 * uvScale, z1 * uvScale,
            x1, hAtZ1, z1, x1 * uvScale, z1 * uvScale,
            x1, hAtZ0, z0, x1 * uvScale, z0 * uvScale,
            0f, ny, nz
        )
    }

    private fun emitFlatCornerCap(
        acc: VertexAcc,
        x0: Float,
        z0: Float,
        x1: Float,
        z1: Float,
        y: Float,
        uvScale: Float
    ) {
        acc.quad(
            x0, y, z0, x0 * uvScale, z0 * uvScale,
            x0, y, z1, x0 * uvScale, z1 * uvScale,
            x1, y, z1, x1 * uvScale, z1 * uvScale,
            x1, y, z0, x1 * uvScale, z0 * uvScale,
            0f, 1f, 0f
        )
    }

    private fun buildEntranceStairsGeometry(
        meta: CatacombStairMeta,
        stairAcc: VertexAcc,
        stoneAcc: VertexAcc,
        uvScale: Float
    ) {
        val n = meta.stepCount.coerceAtLeast(1)
        val stepLen = meta.stepLength
        val stepH = meta.stepHeight
        for (i in 0 until n) {
            val sz0 = meta.minZ + i * stepLen
            val sz1 = sz0 + stepLen
            val topY = (i + 1) * stepH
            addSolidBox(stairAcc, meta.minX, 0f, sz0, meta.maxX, topY, sz1, uvScale)
        }
        addSolidBox(stoneAcc, meta.minX - 0.22f, 0f, meta.minZ, meta.minX, meta.endY + 0.45f, meta.maxZ + 0.25f, uvScale)
        addSolidBox(stoneAcc, meta.maxX, 0f, meta.minZ, meta.maxX + 0.22f, meta.endY + 0.45f, meta.maxZ + 0.25f, uvScale)
        addSolidBox(stoneAcc, meta.minX - 0.22f, 0f, meta.maxZ - 0.05f, meta.maxX + 0.22f, meta.endY + 1.15f, meta.maxZ + 0.35f, uvScale)
    }

    private fun buildExitStairsGeometry(
        meta: CatacombStairMeta,
        stairAcc: VertexAcc,
        stoneAcc: VertexAcc,
        uvScale: Float
    ) {
        val n = meta.stepCount.coerceAtLeast(1)
        val stepLen = meta.stepLength
        val stepH = meta.stepHeight
        val pitFloorY = meta.endY - 0.25f
        val treadThick = 0.04f

        for (i in 0 until n) {
            val stepTopY = meta.startY - (i + 1) * stepH
            val riserTopY = (stepTopY - treadThick).coerceAtLeast(pitFloorY)
            if (meta.alongX) {
                val sx0 = if (meta.dirSign >= 0) meta.minX + i * stepLen else meta.maxX - (i + 1) * stepLen
                val sx1 = sx0 + stepLen
                addSolidBox(stoneAcc, sx0, pitFloorY, meta.minZ, sx1, riserTopY, meta.maxZ, uvScale)
                addSolidBox(stairAcc, sx0, riserTopY, meta.minZ, sx1, stepTopY, meta.maxZ, uvScale)
            } else {
                val sz0 = if (meta.dirSign >= 0) meta.minZ + i * stepLen else meta.maxZ - (i + 1) * stepLen
                val sz1 = sz0 + stepLen
                addSolidBox(stoneAcc, meta.minX, pitFloorY, sz0, meta.maxX, riserTopY, sz1, uvScale)
                addSolidBox(stairAcc, meta.minX, riserTopY, sz0, meta.maxX, stepTopY, sz1, uvScale)
            }
        }
        addSolidBox(stoneAcc, meta.minX - 0.20f, pitFloorY, meta.minZ - 0.20f, meta.maxX + 0.20f, pitFloorY + 0.20f, meta.maxZ + 0.20f, uvScale)
        if (meta.alongX) {
            addSolidBox(stoneAcc, meta.minX - 0.16f, pitFloorY, meta.minZ - 0.18f, meta.maxX + 0.16f, 0.02f, meta.minZ, uvScale)
            addSolidBox(stoneAcc, meta.minX - 0.16f, pitFloorY, meta.maxZ, meta.maxX + 0.16f, 0.02f, meta.maxZ + 0.18f, uvScale)
            val endX0 = if (meta.dirSign >= 0) meta.maxX else meta.minX - 0.22f
            val endX1 = if (meta.dirSign >= 0) meta.maxX + 0.22f else meta.minX
            addSolidBox(stoneAcc, endX0, pitFloorY, meta.minZ - 0.18f, endX1, 0.02f, meta.maxZ + 0.18f, uvScale)
        } else {
            addSolidBox(stoneAcc, meta.minX - 0.18f, pitFloorY, meta.minZ - 0.16f, meta.minX, 0.02f, meta.maxZ + 0.16f, uvScale)
            addSolidBox(stoneAcc, meta.maxX, pitFloorY, meta.minZ - 0.16f, meta.maxX + 0.18f, 0.02f, meta.maxZ + 0.16f, uvScale)
            val endZ0 = if (meta.dirSign >= 0) meta.maxZ else meta.minZ - 0.22f
            val endZ1 = if (meta.dirSign >= 0) meta.maxZ + 0.22f else meta.minZ
            addSolidBox(stoneAcc, meta.minX - 0.18f, pitFloorY, endZ0, meta.maxX + 0.18f, 0.02f, endZ1, uvScale)
        }
    }

    private fun addSolidBox(
        acc: VertexAcc,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        uvScale: Float = 0.45f
    ) {
        if (x1 <= x0 || y1 <= y0 || z1 <= z0) return
        val uX0 = x0 * uvScale; val uX1 = x1 * uvScale
        val uZ0 = z0 * uvScale; val uZ1 = z1 * uvScale
        val vBot = (y1 - y0) * uvScale
        acc.quad(x0, y1, z0, uX0, uZ0, x0, y1, z1, uX0, uZ1, x1, y1, z1, uX1, uZ1, x1, y1, z0, uX1, uZ0, 0f, 1f, 0f)
        acc.quad(x0, y0, z1, uX0, vBot, x1, y0, z1, uX1, vBot, x1, y1, z1, uX1, 0f, x0, y1, z1, uX0, 0f, 0f, 0f, 1f)
        acc.quad(x1, y0, z0, uX1, vBot, x0, y0, z0, uX0, vBot, x0, y1, z0, uX0, 0f, x1, y1, z0, uX1, 0f, 0f, 0f, -1f)
        acc.quad(x1, y0, z1, uZ1, vBot, x1, y0, z0, uZ0, vBot, x1, y1, z0, uZ0, 0f, x1, y1, z1, uZ1, 0f, 1f, 0f, 0f)
        acc.quad(x0, y0, z0, uZ0, vBot, x0, y0, z1, uZ1, vBot, x0, y1, z1, uZ1, 0f, x0, y1, z0, uZ0, 0f, -1f, 0f, 0f)
    }

    private fun addPostOffsetBox(
        acc: VertexAcc,
        cx: Float, baseY: Float, cz: Float, rotY: Float,
        lx: Float, ly: Float, lz: Float,
        sx: Float, sy: Float, sz: Float
    ) {
        val c = cos(rotY); val s = sin(rotY)
        val wx = cx + lx * c + lz * s
        val wz = cz - lx * s + lz * c
        addRotatedBox(acc, wx, baseY + ly, wz, rotY, sx, sy, sz, 0.5f)
    }

    private fun addRotatedBox(
        acc: VertexAcc,
        cx: Float, baseY: Float, cz: Float,
        rotY: Float,
        sx: Float, sy: Float, sz: Float,
        uvScale: Float = 0.5f
    ) {
        val hx = sx * 0.5f; val hz = sz * 0.5f
        val y0 = baseY; val y1 = baseY + sy
        if (kotlin.math.abs(rotY) < 0.001f) {
            addSolidBox(acc, cx - hx, y0, cz - hz, cx + hx, y1, cz + hz, uvScale)
            return
        }
        val c = cos(rotY); val s = sin(rotY)
        fun rx(lx: Float, lz: Float) = cx + lx * c + lz * s
        fun rz(lx: Float, lz: Float) = cz - lx * s + lz * c

        val x00 = rx(-hx, -hz); val z00 = rz(-hx, -hz)
        val x01 = rx(-hx, hz); val z01 = rz(-hx, hz)
        val x11 = rx(hx, hz); val z11 = rz(hx, hz)
        val x10 = rx(hx, -hz); val z10 = rz(hx, -hz)
        val uW = sx * uvScale; val uD = sz * uvScale; val vH = sy * uvScale

        acc.quad(x00, y1, z00, 0f, 0f, x01, y1, z01, 0f, uD, x11, y1, z11, uW, uD, x10, y1, z10, uW, 0f, 0f, 1f, 0f)
        acc.quad(x01, y0, z01, 0f, vH, x11, y0, z11, uW, vH, x11, y1, z11, uW, 0f, x01, y1, z01, 0f, 0f, s, 0f, c)
        acc.quad(x10, y0, z10, uW, vH, x00, y0, z00, 0f, vH, x00, y1, z00, 0f, 0f, x10, y1, z10, uW, 0f, -s, 0f, -c)
        acc.quad(x11, y0, z11, uD, vH, x10, y0, z10, 0f, vH, x10, y1, z10, 0f, 0f, x11, y1, z11, uD, 0f, c, 0f, -s)
        acc.quad(x00, y0, z00, 0f, vH, x01, y0, z01, uD, vH, x01, y1, z01, uD, 0f, x00, y1, z00, 0f, 0f, -c, 0f, s)
    }

    private fun addCylinder(
        acc: VertexAcc,
        cx: Float, baseY: Float, cz: Float,
        radX: Float, radZ: Float, height: Float,
        segs: Int,
        uvScale: Float = 0.5f
    ) {
        if (height <= 0f || radX <= 0f || radZ <= 0f) return
        val y0 = baseY
        val y1 = baseY + height
        val circ = 2f * PI.toFloat() * ((radX + radZ) * 0.5f)
        val uSpan = (circ * uvScale).coerceAtLeast(1f)
        val vH = height * uvScale
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / segs) * (2f * PI.toFloat())
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val u0 = (i.toFloat() / segs) * uSpan
            val u1 = ((i + 1).toFloat() / segs) * uSpan
            val x0 = cx + c0 * radX; val z0 = cz + s0 * radZ
            val x1 = cx + c1 * radX; val z1 = cz + s1 * radZ
            val nx0 = c0 / radX; val nz0 = s0 / radZ
            val inv0 = 1f / sqrt(nx0 * nx0 + nz0 * nz0).coerceAtLeast(1e-5f)
            val nx1 = c1 / radX; val nz1 = s1 / radZ
            val inv1 = 1f / sqrt(nx1 * nx1 + nz1 * nz1).coerceAtLeast(1e-5f)
            acc.vert(x0, y0, z0, nx0 * inv0, 0f, nz0 * inv0, u0, vH)
            acc.vert(x1, y1, z1, nx1 * inv1, 0f, nz1 * inv1, u1, 0f)
            acc.vert(x1, y0, z1, nx1 * inv1, 0f, nz1 * inv1, u1, vH)
            acc.vert(x0, y0, z0, nx0 * inv0, 0f, nz0 * inv0, u0, vH)
            acc.vert(x0, y1, z0, nx0 * inv0, 0f, nz0 * inv0, u0, 0f)
            acc.vert(x1, y1, z1, nx1 * inv1, 0f, nz1 * inv1, u1, 0f)
            // Top disc
            acc.vert(cx, y1, cz, 0f, 1f, 0f, 0.5f, 0.5f)
            acc.vert(x1, y1, z1, 0f, 1f, 0f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)
            acc.vert(x0, y1, z0, 0f, 1f, 0f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
            // Bottom disc
            acc.vert(cx, y0, cz, 0f, -1f, 0f, 0.5f, 0.5f)
            acc.vert(x0, y0, z0, 0f, -1f, 0f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
            acc.vert(x1, y0, z1, 0f, -1f, 0f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)
        }
    }

    private fun addRockPolyhedron(
        acc: VertexAcc,
        cx: Float, baseY: Float, cz: Float, rotY: Float,
        lx: Float, ly: Float, lz: Float,
        sx: Float, sy: Float, sz: Float,
        segs: Int = 8,
        rings: Int = 4,
        seed: Int = 1,
        uvScale: Float = 0.7f
    ) {
        val c = cos(rotY); val s = sin(rotY)
        val wx0 = cx + lx * c + lz * s
        val wy0 = baseY + ly
        val wz0 = cz - lx * s + lz * c
        val p1 = (seed * 0.73f) % 6.283f
        val p2 = (seed * 1.91f) % 6.283f

        fun rockRadius(theta: Float, phi: Float): Float {
            val n1 = sin(theta * 3f + p1) * cos(phi * 2f + p2) * 0.14f
            val n2 = cos(theta * 5f - p2) * sin(phi * 3f + p1) * 0.08f
            val flatBottom = if (phi < -0.55f) -0.10f * (-phi - 0.55f) else 0f
            return (0.48f + n1 + n2 + flatBottom).coerceIn(0.30f, 0.56f)
        }

        fun worldX(ux: Float, uz: Float) = wx0 + ux * sx * c + uz * sz * s
        fun worldY(uy: Float) = wy0 + uy * sy
        fun worldZ(ux: Float, uz: Float) = wz0 - ux * sx * s + uz * sz * c

        fun emitTri(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float
        ) {
            val ux = x1 - x0; val uy = y1 - y0; val uz = z1 - z0
            val vx = x2 - x0; val vy = y2 - y0; val vz = z2 - z0
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            nx /= len; ny /= len; nz /= len
            acc.vert(x0, y0, z0, nx, ny, nz, u0, v0)
            acc.vert(x1, y1, z1, nx, ny, nz, u1, v1)
            acc.vert(x2, y2, z2, nx, ny, nz, u2, v2)
        }

        val uSpan = ((sx + sz) * 0.8f * uvScale).coerceAtLeast(1f)
        val vSpan = (sy * uvScale).coerceAtLeast(0.8f)
        for (ri in 0 until rings) {
            val f0 = ri.toFloat() / rings
            val f1 = (ri + 1).toFloat() / rings
            val phi0 = -PI.toFloat() * 0.5f + PI.toFloat() * f0
            val phi1 = -PI.toFloat() * 0.5f + PI.toFloat() * f1
            val cp0 = cos(phi0); val sp0 = sin(phi0)
            val cp1 = cos(phi1); val sp1 = sin(phi1)
            for (si in 0 until segs) {
                val t0 = si.toFloat() / segs
                val t1 = ((si + 1) % segs).toFloat() / segs
                val th0 = 2f * PI.toFloat() * t0
                val th1 = 2f * PI.toFloat() * ((si + 1).toFloat() / segs)
                val u0 = t0 * uSpan
                val u1 = ((si + 1).toFloat() / segs) * uSpan
                val v0 = f0 * vSpan
                val v1 = f1 * vSpan

                val r00 = rockRadius(th0, phi0)
                val r01 = rockRadius(th1, phi0)
                val r10 = rockRadius(th0, phi1)
                val r11 = rockRadius(th1, phi1)

                val lx00 = cp0 * cos(th0) * r00; val ly00 = sp0 * r00; val lz00 = cp0 * sin(th0) * r00
                val lx01 = cp0 * cos(th1) * r01; val ly01 = sp0 * r01; val lz01 = cp0 * sin(th1) * r01
                val lx10 = cp1 * cos(th0) * r10; val ly10 = sp1 * r10; val lz10 = cp1 * sin(th0) * r10
                val lx11 = cp1 * cos(th1) * r11; val ly11 = sp1 * r11; val lz11 = cp1 * sin(th1) * r11

                val px00 = worldX(lx00, lz00); val py00 = worldY(ly00); val pz00 = worldZ(lx00, lz00)
                val px01 = worldX(lx01, lz01); val py01 = worldY(ly01); val pz01 = worldZ(lx01, lz01)
                val px10 = worldX(lx10, lz10); val py10 = worldY(ly10); val pz10 = worldZ(lx10, lz10)
                val px11 = worldX(lx11, lz11); val py11 = worldY(ly11); val pz11 = worldZ(lx11, lz11)

                if (ri > 0) emitTri(px00, py00, pz00, u0, v0, px10, py10, pz10, u0, v1, px11, py11, pz11, u1, v1)
                if (ri < rings - 1) emitTri(px00, py00, pz00, u0, v0, px11, py11, pz11, u1, v1, px01, py01, pz01, u1, v0)
            }
        }
    }
}
