package com.example.gl

import com.example.game.DungeonFloor
import com.example.game.Level1Data
import com.example.game.ObstacleKind
import com.example.game.TILE_WALL
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Baked 2D signed-distance wall occlusion texture (`GL_R8`/`GL_RED`, 1 byte per texel)
 * preventing torch point lights from bleeding through solid building walls, closed gates/doors,
 * stone pillars, tall boulders, and dungeon walls.
 *
 * Texel value `0` = inside opaque wall blocker core; `1..255` = distance in `(0..maxDistMeters]`
 * outward from nearest blocker core.
 */
data class BakedWallLightMask(
    val texels: ByteArray,
    val width: Int,
    val height: Int,
    val originX: Float,
    val originZ: Float,
    val spanX: Float,
    val spanZ: Float,
    val maxDistMeters: Float = WallLightMaskBuilder.MAX_DIST_METERS
) {
    fun sampleDistanceMeters(worldX: Float, worldZ: Float): Float {
        val u = ((worldX - originX) / spanX).coerceIn(0f, 1f)
        val v = ((worldZ - originZ) / spanZ).coerceIn(0f, 1f)
        val gx = (u * (width - 1)).toInt().coerceIn(0, width - 1)
        val gz = (v * (height - 1)).toInt().coerceIn(0, height - 1)
        val byteVal = texels[gz * width + gx].toInt() and 0xFF
        return (byteVal / 255f) * maxDistMeters
    }

    /** Ray-marches in pure Kotlin (mirroring fragment shader) to test whether a torch reaches [fragX, fragZ]. */
    fun isRayLit(
        fragX: Float,
        fragZ: Float,
        lightX: Float,
        lightZ: Float,
        normalX: Float = 0f,
        normalZ: Float = 0f
    ): Boolean {
        val dx = lightX - fragX
        val dz = lightZ - fragZ
        val distXZ = kotlin.math.sqrt(dx * dx + dz * dz)
        if (distXZ < 0.25f) return true
        val dirX = dx / distXZ
        val dirZ = dz / distXZ
        val startX = fragX + dirX * 0.16f + normalX * 0.14f
        val startZ = fragZ + dirZ * 0.16f + normalZ * 0.14f
        val travelDist = (distXZ - 0.16f).coerceAtLeast(0f)

        var t = 0.08f
        for (s in 0 until 14) {
            if (t >= travelDist) return true
            val px = startX + dirX * t
            val pz = startZ + dirZ * t
            if (px in originX..(originX + spanX) && pz in originZ..(originZ + spanZ)) {
                val dWall = sampleDistanceMeters(px, pz)
                if (dWall <= 0.03f) return false
                t += maxOf(dWall * 0.85f, 0.16f)
            } else {
                t += 0.60f
            }
        }
        return true
    }
}

object WallLightMaskBuilder {
    const val LEVEL1_RESOLUTION = 512
    const val DUNGEON_RESOLUTION = 256
    const val MAX_DIST_METERS = 1.60f

    fun bakeLevel1(
        level1: Level1Data,
        floor: DungeonFloor,
        resolution: Int = LEVEL1_RESOLUTION
    ): BakedWallLightMask {
        val pad = 2.0f
        val originX = -pad
        val originZ = -pad
        val spanX = level1.mapMetersW + pad * 2f
        val spanZ = level1.mapMetersH + pad * 2f
        val res = resolution.coerceIn(64, 1024)
        val blocked = BooleanArray(res * res)

        fun stampBox(minX: Float, minZ: Float, maxX: Float, maxZ: Float) {
            stampAabb(blocked, res, res, originX, originZ, spanX, spanZ, minX, minZ, maxX, maxZ)
        }

        // 1. Crypt walls (inset 0.07m inside visual 0.26m half-thickness so lit exterior faces stay bright)
        val c = level1.crypt
        val cCore = 0.19f
        val cDoorHalf = c.stairWidth * 0.5f + 0.08f
        stampBox(c.minX - cCore, c.minY - cCore, c.minX + cCore, c.maxY + cCore) // West
        stampBox(c.maxX - cCore, c.minY - cCore, c.maxX + cCore, c.maxY + cCore) // East
        if (c.doorFacingDirY < 0) {
            stampBox(c.minX - cCore, c.maxY - cCore, c.maxX + cCore, c.maxY + cCore) // South
            stampBox(c.minX - cCore, c.minY - cCore, c.doorX - cDoorHalf, c.minY + cCore)
            stampBox(c.doorX + cDoorHalf, c.minY - cCore, c.maxX + cCore, c.minY + cCore)
        } else {
            stampBox(c.minX - cCore, c.minY - cCore, c.maxX + cCore, c.minY + cCore) // North
            stampBox(c.minX - cCore, c.maxY - cCore, c.doorX - cDoorHalf, c.maxY + cCore)
            stampBox(c.doorX + cDoorHalf, c.maxY - cCore, c.maxX + cCore, c.maxY + cCore)
        }

        // 2. Storehouse walls (inset 0.07m inside visual 0.22m half-thickness)
        val s = level1.storehouse
        val sCore = 0.15f
        val sDoorHalf = 0.52f
        stampBox(s.minX - sCore, s.minY - sCore, s.minX + sCore, s.maxY + sCore) // West
        stampBox(s.maxX - sCore, s.minY - sCore, s.maxX + sCore, s.maxY + sCore) // East
        if (s.doorFacingDirY < 0) {
            stampBox(s.minX - sCore, s.maxY - sCore, s.maxX + sCore, s.maxY + sCore)
            if (s.doorX - sDoorHalf > s.minX - sCore) {
                stampBox(s.minX - sCore, s.minY - sCore, s.doorX - sDoorHalf, s.minY + sCore)
            }
            if (s.maxX + sCore > s.doorX + sDoorHalf) {
                stampBox(s.doorX + sDoorHalf, s.minY - sCore, s.maxX + sCore, s.minY + sCore)
            }
        } else {
            stampBox(s.minX - sCore, s.minY - sCore, s.maxX + sCore, s.minY + sCore)
            if (s.doorX - sDoorHalf > s.minX - sCore) {
                stampBox(s.minX - sCore, s.maxY - sCore, s.doorX - sDoorHalf, s.maxY + sCore)
            }
            if (s.maxX + sCore > s.doorX + sDoorHalf) {
                stampBox(s.doorX + sDoorHalf, s.maxY - sCore, s.maxX + sCore, s.maxY + sCore)
            }
        }

        // 3. Dynamic intact doors/gates + solid pillars + tall boulders
        for (i in floor.obstacles.indices) {
            val o = floor.obstacles[i]
            when (o.kind) {
                ObstacleKind.CRYPT_GATE -> if (o.alive) {
                    val hw = (o.halfW - 0.04f).coerceAtLeast(0.20f)
                    val hd = 0.09f
                    stampBox(o.x - hw, o.z - hd, o.x + hw, o.z + hd)
                }
                ObstacleKind.STOREHOUSE_DOOR -> if (o.alive) {
                    val hw = (o.halfW - 0.04f).coerceAtLeast(0.20f)
                    val hd = 0.08f
                    stampBox(o.x - hw, o.z - hd, o.x + hw, o.z + hd)
                }
                ObstacleKind.BRICK_PILLAR -> {
                    val hw = (o.halfW - 0.06f).coerceAtLeast(0.14f)
                    val hd = (o.halfD - 0.06f).coerceAtLeast(0.14f)
                    stampBox(o.x - hw, o.z - hd, o.x + hw, o.z + hd)
                }
                ObstacleKind.BOULDER -> if (o.height >= 1.4f) {
                    val hw = o.halfW * 0.68f
                    val hd = o.halfD * 0.68f
                    stampBox(o.x - hw, o.z - hd, o.x + hw, o.z + hd)
                }
                else -> Unit
            }
        }

        val texels = computeChamferDistanceField(blocked, res, res, spanX, spanZ, MAX_DIST_METERS)
        return BakedWallLightMask(texels, res, res, originX, originZ, spanX, spanZ, MAX_DIST_METERS)
    }

    fun bakeDungeon(
        floor: DungeonFloor,
        resolution: Int = DUNGEON_RESOLUTION
    ): BakedWallLightMask {
        val pad = 1.0f
        val originX = -pad
        val originZ = -pad
        val spanX = floor.width.toFloat() + pad * 2f
        val spanZ = floor.height.toFloat() + pad * 2f
        val res = resolution.coerceIn(64, 512)
        val blocked = BooleanArray(res * res)

        for (tz in 0 until floor.height) {
            for (tx in 0 until floor.width) {
                if (floor.tileAt(tx, tz) == TILE_WALL) {
                    stampAabb(
                        blocked, res, res, originX, originZ, spanX, spanZ,
                        tx + 0.08f, tz + 0.08f, tx + 0.92f, tz + 0.92f
                    )
                }
            }
        }

        val texels = computeChamferDistanceField(blocked, res, res, spanX, spanZ, MAX_DIST_METERS)
        return BakedWallLightMask(texels, res, res, originX, originZ, spanX, spanZ, MAX_DIST_METERS)
    }

    /** Immutable blocker rectangle snapshot captured on the GL thread before async mask rebaking. */
    class CatacombBlockerRect(val minX: Float, val minZ: Float, val maxX: Float, val maxZ: Float)

    fun snapshotCatacombBlockers(
        floor: DungeonFloor,
        pillarInsetM: Float = 0.10f
    ): List<CatacombBlockerRect> {
        val out = ArrayList<CatacombBlockerRect>(32)
        val safeInset = pillarInsetM.coerceIn(0f, 0.30f)
        val obs = floor.obstacles
        for (i in obs.indices) {
            val o = obs[i]
            if (!o.alive) continue
            when (o.kind) {
                ObstacleKind.CATACOMB_DOOR,
                ObstacleKind.CATACOMB_LOCKED_DOOR,
                ObstacleKind.CATACOMB_EXIT_DOOR -> {
                    val hw = (o.halfW - 0.03f).coerceAtLeast(0.08f)
                    val hd = (o.halfD - 0.03f).coerceAtLeast(0.08f)
                    out.add(CatacombBlockerRect(o.x - hw, o.z - hd, o.x + hw, o.z + hd))
                }
                ObstacleKind.CATACOMB_PILLAR -> {
                    val hw = (o.halfW - safeInset).coerceAtLeast(0.14f)
                    val hd = (o.halfD - safeInset).coerceAtLeast(0.14f)
                    out.add(CatacombBlockerRect(o.x - hw, o.z - hd, o.x + hw, o.z + hd))
                }
                else -> Unit
            }
        }
        return out
    }

    /**
     * Bakes wall + closed-door light occlusion mask for Level 2 Catacombs (`96x96`).
     * Solid doors (`CATACOMB_DOOR`, `CATACOMB_LOCKED_DOOR`, `CATACOMB_EXIT_DOOR`) block torchlight
     * until opened/broken; `CATACOMB_PRISON_GATE` intentionally stays open to light bleed through bars.
     */
    fun bakeCatacomb(
        floor: DungeonFloor,
        cat: com.example.game.CatacombData,
        resolution: Int = LEVEL1_RESOLUTION,
        pillarInsetM: Float = 0.10f
    ): BakedWallLightMask {
        return bakeCatacombFromSnapshot(
            tiles = floor.tiles,
            width = floor.width,
            height = floor.height,
            cellSize = cat.cellSize,
            blockers = snapshotCatacombBlockers(floor, pillarInsetM),
            resolution = resolution
        )
    }

    fun bakeCatacombFromSnapshot(
        tiles: ByteArray,
        width: Int,
        height: Int,
        cellSize: Float,
        blockers: List<CatacombBlockerRect>,
        resolution: Int = LEVEL1_RESOLUTION
    ): BakedWallLightMask {
        val pad = 1.0f
        val cs = cellSize
        val originX = -pad
        val originZ = -pad
        val spanX = width * cs + pad * 2f
        val spanZ = height * cs + pad * 2f
        val res = resolution.coerceIn(128, 512)
        val blocked = BooleanArray(res * res)

        for (tz in 0 until height) {
            val z0 = tz * cs + 0.06f
            val z1 = (tz + 1) * cs - 0.06f
            val row = tz * width
            for (tx in 0 until width) {
                if (tiles[row + tx] == TILE_WALL) {
                    stampAabb(
                        blocked, res, res, originX, originZ, spanX, spanZ,
                        tx * cs + 0.06f, z0, (tx + 1) * cs - 0.06f, z1
                    )
                }
            }
        }

        for (i in blockers.indices) {
            val b = blockers[i]
            stampAabb(blocked, res, res, originX, originZ, spanX, spanZ, b.minX, b.minZ, b.maxX, b.maxZ)
        }

        val texels = computeChamferDistanceField(blocked, res, res, spanX, spanZ, MAX_DIST_METERS)
        return BakedWallLightMask(texels, res, res, originX, originZ, spanX, spanZ, MAX_DIST_METERS)
    }

    private fun stampAabb(
        blocked: BooleanArray,
        w: Int,
        h: Int,
        originX: Float,
        originZ: Float,
        spanX: Float,
        spanZ: Float,
        minX: Float,
        minZ: Float,
        maxX: Float,
        maxZ: Float
    ) {
        if (maxX <= minX || maxZ <= minZ) return
        val x0 = floor(((minX - originX) / spanX) * (w - 1)).toInt().coerceIn(0, w - 1)
        val x1 = ceil(((maxX - originX) / spanX) * (w - 1)).toInt().coerceIn(0, w - 1)
        val z0 = floor(((minZ - originZ) / spanZ) * (h - 1)).toInt().coerceIn(0, h - 1)
        val z1 = ceil(((maxZ - originZ) / spanZ) * (h - 1)).toInt().coerceIn(0, h - 1)
        for (z in z0..z1) {
            val row = z * w
            for (x in x0..x1) {
                blocked[row + x] = true
            }
        }
    }

    private fun computeChamferDistanceField(
        blocked: BooleanArray,
        w: Int,
        h: Int,
        spanX: Float,
        spanZ: Float,
        maxDistMeters: Float
    ): ByteArray {
        val stepX = spanX / (w - 1).coerceAtLeast(1)
        val stepZ = spanZ / (h - 1).coerceAtLeast(1)
        val stepDiag = kotlin.math.sqrt(stepX * stepX + stepZ * stepZ)
        val dist = FloatArray(w * h) { i -> if (blocked[i]) 0f else maxDistMeters + 1f }

        // Forward pass
        for (z in 0 until h) {
            val row = z * w
            for (x in 0 until w) {
                var d = dist[row + x]
                if (d == 0f) continue
                if (x > 0) d = min(d, dist[row + x - 1] + stepX)
                if (z > 0) {
                    val prev = (z - 1) * w
                    d = min(d, dist[prev + x] + stepZ)
                    if (x > 0) d = min(d, dist[prev + x - 1] + stepDiag)
                    if (x + 1 < w) d = min(d, dist[prev + x + 1] + stepDiag)
                }
                dist[row + x] = d
            }
        }

        // Backward pass
        for (z in h - 1 downTo 0) {
            val row = z * w
            for (x in w - 1 downTo 0) {
                var d = dist[row + x]
                if (d == 0f) continue
                if (x + 1 < w) d = min(d, dist[row + x + 1] + stepX)
                if (z + 1 < h) {
                    val next = (z + 1) * w
                    d = min(d, dist[next + x] + stepZ)
                    if (x + 1 < w) d = min(d, dist[next + x + 1] + stepDiag)
                    if (x > 0) d = min(d, dist[next + x - 1] + stepDiag)
                }
                dist[row + x] = d
            }
        }

        val invMax = 1f / maxDistMeters.coerceAtLeast(0.01f)
        return ByteArray(w * h) { i ->
            ((dist[i] * invMax).coerceIn(0f, 1f) * 255f).roundToInt().toByte()
        }
    }
}
