package com.example.gl

import android.opengl.GLES30
import com.example.game.CatacombData
import com.example.game.CatacombStairMeta
import com.example.game.DungeonFloor
import com.example.game.ObstacleKind
import com.example.game.TILE_FLOOR
import com.example.game.TILE_WALL
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class CatacombChunkMesh(
    val cx: Int,
    val cz: Int,
    val centerX: Float,
    val centerZ: Float,
    val boundingRadius: Float,
    val floorMesh: GlMesh?,
    val wallFullMesh: GlMesh?,
    val wallLower1mMesh: GlMesh?,
    val wallCapMesh: GlMesh?,
    val staticStoneMesh: GlMesh?,
    val staticWoodMesh: GlMesh?,
    val staticIronMesh: GlMesh?,
    val stairsMesh: GlMesh?
) {
    fun dispose() {
        floorMesh?.dispose()
        wallFullMesh?.dispose()
        wallLower1mMesh?.dispose()
        wallCapMesh?.dispose()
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
    var wallFullData: FloatArray?,
    var wallLower1mData: FloatArray?,
    var wallCapData: FloatArray?,
    var staticStoneData: FloatArray?,
    var staticWoodData: FloatArray?,
    var staticIronData: FloatArray?,
    var stairsData: FloatArray?
) {
    fun releaseCpuArrays() {
        floorData = null
        wallFullData = null
        wallLower1mData = null
        wallCapData = null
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
 * - Separates non-cutaway 2.5m stone walls from camera-side cutaway walls split at `cameraSideWallHeight` (`1.0m` base + `1.0..2.5m` cuttable upper band).
 * - Batches indestructible interior furniture (`CATACOMB_PILLAR`, `CATACOMB_SHELF`, `CATACOMB_DESK`, `CATACOMB_CHAIR`, `CATACOMB_BUNK`, `CATACOMB_LATRINE`, `CATACOMB_RUBBLE_DEBRIS`, `CATACOMB_CELL_BARS`) into per-chunk meshes.
 * - Generates physical `0.20m x 0.25m` staircase meshes for both entrance (sealed upward) and exit (downward shaft).
 * - Supports background CPU preparation ([prepareCpuData]) + time-budgeted GL-thread upload ([uploadPreparedChunk]).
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
        val wallFullAccs = Array(chunkCount) { VertexAcc(1024) }
        val wallLowerAccs = Array(chunkCount) { VertexAcc(512) }
        val wallCapAccs = Array(chunkCount) { VertexAcc(512) }
        val stoneAccs = Array(chunkCount) { VertexAcc(256) }
        val woodAccs = Array(chunkCount) { VertexAcc(256) }
        val ironAccs = Array(chunkCount) { VertexAcc(256) }
        val stairAccs = Array(chunkCount) { VertexAcc(256) }

        val fullH = cat.wallHeight
        val lowH = cat.cameraSideWallHeight.coerceIn(0.6f, fullH - 0.1f)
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
                    val cutaway = floor.isCutawayWall(tx, tz)
                    if (cutaway) {
                        // Screen-facing (closer) walls: single 1.0m solid wall capped cleanly at 1.0m (no upper double wall)
                        addWallColumnFaces(wallLowerAccs[ci], wallLowerAccs[ci], x0, 0f, z0, x1, lowH, z1, floor, tx, tz, uvScale, cutawayBand = true)
                    } else {
                        // Far-from-screen walls: single full 2.5m wall capped at 2.5m
                        addWallColumnFaces(wallFullAccs[ci], wallCapAccs[ci], x0, 0f, z0, x1, fullH, z1, floor, tx, tz, uvScale, cutawayBand = false)
                    }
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
                    val h = o.height
                    addRotatedBox(stoneAccs[ci], o.x, 0f, o.z, o.rotY, w, h, d, 0.45f)
                    addRotatedBox(stoneAccs[ci], o.x, 0f, o.z, o.rotY, w * 1.14f, 0.22f, d * 1.14f, 0.45f)
                    addRotatedBox(stoneAccs[ci], o.x, h - 0.18f, o.z, o.rotY, w * 1.14f, 0.18f, d * 1.14f, 0.45f)
                }
                ObstacleKind.CATACOMB_SHELF -> {
                    val w = o.halfW * 2f
                    val d = o.halfD * 2f
                    val h = o.height.coerceAtLeast(1.4f)
                    // Vertical uprights + 4 wooden shelves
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
                    addRotatedBox(stoneAccs[ci], o.x, 0f, o.z, o.rotY, w * 0.94f, h * 0.55f, d * 0.94f, 0.45f)
                    addPostOffsetBox(stoneAccs[ci], o.x, h * 0.42f, o.z, o.rotY, -w * 0.14f, 0f, d * 0.08f, w * 0.56f, h * 0.52f, d * 0.52f)
                    addPostOffsetBox(stoneAccs[ci], o.x, h * 0.35f, o.z, o.rotY, w * 0.18f, 0f, -d * 0.10f, w * 0.44f, h * 0.44f, d * 0.48f)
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
                        addSolidBox(ironAccs[ci], bx - 0.03f, 0.06f, bz - 0.03f, bx + 0.03f, h, bz + 0.03f, 0.5f)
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
                preparedChunks.add(
                    PreparedCatacombChunkData(
                        cx = cx,
                        cz = cz,
                        centerX = centerX,
                        centerZ = centerZ,
                        boundingRadius = chunkRad,
                        floorData = toArrOrNull(floorAccs[ci]),
                        wallFullData = toArrOrNull(wallFullAccs[ci]),
                        wallLower1mData = toArrOrNull(wallLowerAccs[ci]),
                        wallCapData = toArrOrNull(wallCapAccs[ci]),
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

    /** Uploads one prepared catacomb chunk to GLES 3.0 VBOs and frees its CPU arrays immediately. */
    fun uploadPreparedChunk(chunk: PreparedCatacombChunkData): CatacombChunkMesh {
        fun up(arr: FloatArray?): GlMesh? = if (arr == null || arr.isEmpty()) null else GlMesh(arr)
        val mesh = CatacombChunkMesh(
            cx = chunk.cx,
            cz = chunk.cz,
            centerX = chunk.centerX,
            centerZ = chunk.centerZ,
            boundingRadius = chunk.boundingRadius,
            floorMesh = up(chunk.floorData),
            wallFullMesh = up(chunk.wallFullData),
            wallLower1mMesh = up(chunk.wallLower1mData),
            wallCapMesh = up(chunk.wallCapData),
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

    private fun addWallColumnFaces(
        sides: VertexAcc,
        caps: VertexAcc,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        floor: DungeonFloor,
        tx: Int, tz: Int,
        uvScale: Float,
        cutawayBand: Boolean
    ) {
        val vBot = (y1 - y0) * uvScale
        val uX0 = x0 * uvScale
        val uX1 = x1 * uvScale
        val uZ0 = z0 * uvScale
        val uZ1 = z1 * uvScale
        // Top cap
        caps.quad(
            x0, y1, z0, uX0, uZ0,
            x0, y1, z1, uX0, uZ1,
            x1, y1, z1, uX1, uZ1,
            x1, y1, z0, uX1, uZ0,
            0f, 1f, 0f
        )
        fun needsFace(nx: Int, nz: Int): Boolean {
            if (floor.tileAt(nx, nz) != TILE_WALL) return true
            return floor.isCutawayWall(nx, nz) != cutawayBand
        }
        if (needsFace(tx, tz + 1)) {
            sides.quad(x0, y0, z1, uX0, vBot, x1, y0, z1, uX1, vBot, x1, y1, z1, uX1, 0f, x0, y1, z1, uX0, 0f, 0f, 0f, 1f)
        }
        if (needsFace(tx, tz - 1)) {
            sides.quad(x1, y0, z0, uX1, vBot, x0, y0, z0, uX0, vBot, x0, y1, z0, uX0, 0f, x1, y1, z0, uX1, 0f, 0f, 0f, -1f)
        }
        if (needsFace(tx + 1, tz)) {
            sides.quad(x1, y0, z1, uZ1, vBot, x1, y0, z0, uZ0, vBot, x1, y1, z0, uZ0, 0f, x1, y1, z1, uZ1, 0f, 1f, 0f, 0f)
        }
        if (needsFace(tx - 1, tz)) {
            sides.quad(x0, y0, z0, uZ0, vBot, x0, y0, z1, uZ1, vBot, x0, y1, z1, uZ1, 0f, x0, y1, z0, uZ0, 0f, -1f, 0f, 0f)
        }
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
        // Rising physical steps going UP behind spawn, ending in a sealed collapsed archway
        for (i in 0 until n) {
            val sz0 = meta.minZ + i * stepLen
            val sz1 = sz0 + stepLen
            val topY = (i + 1) * stepH
            addSolidBox(stairAcc, meta.minX, 0f, sz0, meta.maxX, topY, sz1, uvScale)
        }
        // Flanking low stone cheek curbs + sealed dark masonry barrier at top landing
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
        // Shaft side walls + deep pit bottom landing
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
}
