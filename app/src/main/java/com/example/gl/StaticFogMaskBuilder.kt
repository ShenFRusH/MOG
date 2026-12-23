package com.example.gl

import com.example.game.BrazierLight
import com.example.game.DungeonFloor
import com.example.game.LEVEL1_CONFIG
import com.example.game.Level1Data
import com.example.game.NaturePropKind
import com.example.game.ObstacleKind
import com.example.game.ObstacleSim
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Result of baking static-object collision and soft fog cutout contours once on level load.
 *
 * `texels` is row-major (`iz * width + ix`), values `0..255`, where `0` = fog fully cleared
 * inside/at static obstacles and `255` = full open-ground fog density.
 */
data class BakedStaticFogMask(
    val width: Int,
    val height: Int,
    val originX: Float,
    val originZ: Float,
    val spanX: Float,
    val spanZ: Float,
    val texels: ByteArray
) {
    fun sampleNormalized(wx: Float, wz: Float): Float {
        val u = ((wx - originX) / spanX).coerceIn(0f, 1f)
        val v = ((wz - originZ) / spanZ).coerceIn(0f, 1f)
        val fx = u * width - 0.5f
        val fz = v * height - 0.5f
        val x0 = floor(fx).toInt().coerceIn(0, width - 1)
        val z0 = floor(fz).toInt().coerceIn(0, height - 1)
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val z1 = (z0 + 1).coerceAtMost(height - 1)
        val tx = (fx - x0).coerceIn(0f, 1f)
        val tz = (fz - z0).coerceIn(0f, 1f)

        val v00 = (texels[z0 * width + x0].toInt() and 0xFF) / 255f
        val v10 = (texels[z0 * width + x1].toInt() and 0xFF) / 255f
        val v01 = (texels[z1 * width + x0].toInt() and 0xFF) / 255f
        val v11 = (texels[z1 * width + x1].toInt() and 0xFF) / 255f
        val top = v00 + (v10 - v00) * tx
        val bot = v01 + (v11 - v01) * tx
        return top + (bot - top) * tz
    }
}

/**
 * Pure-Kotlin one-shot baker that checks ground-fog collision against all static Level 1
 * structures and carves softened smoothstep contours around their footprints at load time.
 *
 * Strictly ignores destructible objects (`WOOD_FENCE`, `CRYPT_GATE`, `STOREHOUSE_DOOR`, crates)
 * and dynamic actors so the baked mask remains accurate throughout the entire run.
 */
object StaticFogMaskBuilder {
    const val DEFAULT_SIZE = 512

    fun bake(
        level1: Level1Data,
        floor: DungeonFloor,
        resolution: Int = DEFAULT_SIZE
    ): BakedStaticFogMask {
        val w = resolution.coerceAtLeast(32)
        val h = resolution.coerceAtLeast(32)
        val skirt = level1.skirtMeters
        val originX = -skirt
        val originZ = -skirt
        val spanX = (level1.mapMetersW + skirt * 2f).coerceAtLeast(1f)
        val spanZ = (level1.mapMetersH + skirt * 2f).coerceAtLeast(1f)

        val mask = FloatArray(w * h) { 1f }

        // 1. Crypt building shell + stairwell interior
        val crypt = level1.crypt
        val cryptWallHalf = 0.26f
        stampAxisBox(
            mask, w, h, originX, originZ, spanX, spanZ,
            minX = crypt.minX - cryptWallHalf,
            maxX = crypt.maxX + cryptWallHalf,
            minZ = crypt.minY - cryptWallHalf,
            maxZ = crypt.maxY + cryptWallHalf,
            innerOffset = 0.05f,
            fadeWidth = 1.25f,
            minVis = 0f
        )

        // 2. Storehouse building shell + interior floor
        val store = level1.storehouse
        val storeWallHalf = 0.22f
        stampAxisBox(
            mask, w, h, originX, originZ, spanX, spanZ,
            minX = store.minX - storeWallHalf,
            maxX = store.maxX + storeWallHalf,
            minZ = store.minY - storeWallHalf,
            maxZ = store.maxY + storeWallHalf,
            innerOffset = 0.05f,
            fadeWidth = 1.20f,
            minVis = 0f
        )

        // 3. Indestructible static obstacles (graves, boulders, stumps, logs, pillars, iron fences, gates, walls)
        for (i in floor.obstacles.indices) {
            val o = floor.obstacles[i]
            if (o.isDestructible || !o.alive) continue
            stampStaticObstacle(mask, w, h, originX, originZ, spanX, spanZ, o)
        }

        // 4. All static trees (playable-zone trees + outer perimeter forest)
        for (i in level1.trees.indices) {
            val t = level1.trees[i]
            stampCircle(
                mask, w, h, originX, originZ, spanX, spanZ,
                cx = t.x,
                cz = t.y,
                radius = t.trunkRadius.coerceAtLeast(0.18f),
                innerOffset = 0.03f,
                fadeWidth = 0.85f,
                minVis = 0f
            )
        }

        // 5. Dry bushes (gentle base softening, misty tendrils still allowed through twigs)
        for (i in level1.natureProps.indices) {
            val np = level1.natureProps[i]
            if (np.kind != NaturePropKind.DRY_BUSH) continue
            val rad = max(np.halfW, np.halfD).coerceAtLeast(0.22f) * 0.65f
            stampCircle(
                mask, w, h, originX, originZ, spanX, spanZ,
                cx = np.x,
                cz = np.y,
                radius = rad,
                innerOffset = 0f,
                fadeWidth = 0.55f,
                minVis = 0.28f
            )
        }

        // 6. Free-standing static torch poles
        for (i in floor.braziers.indices) {
            val b: BrazierLight = floor.braziers[i]
            if (!b.isFreeStanding) continue
            stampCircle(
                mask, w, h, originX, originZ, spanX, spanZ,
                cx = b.x,
                cz = b.z,
                radius = LEVEL1_CONFIG.standingTorchRadius,
                innerOffset = 0.02f,
                fadeWidth = 0.45f,
                minVis = 0.10f
            )
        }

        val texels = ByteArray(w * h)
        for (i in mask.indices) {
            texels[i] = (mask[i].coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte()
        }

        return BakedStaticFogMask(
            width = w,
            height = h,
            originX = originX,
            originZ = originZ,
            spanX = spanX,
            spanZ = spanZ,
            texels = texels
        )
    }

    private fun stampStaticObstacle(
        mask: FloatArray,
        w: Int,
        h: Int,
        originX: Float,
        originZ: Float,
        spanX: Float,
        spanZ: Float,
        o: ObstacleSim
    ) {
        when (o.kind) {
            ObstacleKind.TREE_TRUNK -> {
                // Covered comprehensively by level1.trees (which also includes outer forest trees)
                return
            }
            ObstacleKind.GRAVE_STONE -> {
                if (o.subBoxes.isNotEmpty()) {
                    val (bx, bz) = o.boundingHalfExtents()
                    stampSubBoxes(
                        mask, w, h, originX, originZ, spanX, spanZ,
                        o = o, boundHalfW = bx, boundHalfD = bz,
                        innerOffset = 0.02f, fadeWidth = 0.85f, minVis = 0f
                    )
                } else {
                    stampOrientedBox(
                        mask, w, h, originX, originZ, spanX, spanZ,
                        cx = o.x, cz = o.z, halfW = o.halfW, halfD = o.halfD, rotY = o.rotY,
                        innerOffset = 0.02f, fadeWidth = 0.85f, minVis = 0f
                    )
                }
            }
            ObstacleKind.BOULDER -> {
                stampOrientedBox(
                    mask, w, h, originX, originZ, spanX, spanZ,
                    cx = o.x, cz = o.z, halfW = o.halfW, halfD = o.halfD, rotY = o.rotY,
                    innerOffset = 0.03f, fadeWidth = 0.90f, minVis = 0f
                )
            }
            ObstacleKind.STUMP -> {
                val r = max(o.halfW, o.halfD).coerceAtLeast(0.18f) * 0.95f
                stampCircle(
                    mask, w, h, originX, originZ, spanX, spanZ,
                    cx = o.x, cz = o.z, radius = r,
                    innerOffset = 0.02f, fadeWidth = 0.75f, minVis = 0f
                )
            }
            ObstacleKind.FALLEN_LOG -> {
                stampOrientedBox(
                    mask, w, h, originX, originZ, spanX, spanZ,
                    cx = o.x, cz = o.z, halfW = o.halfW, halfD = o.halfD, rotY = o.rotY,
                    innerOffset = 0.02f, fadeWidth = 0.75f, minVis = 0f
                )
            }
            ObstacleKind.BRICK_PILLAR -> {
                stampOrientedBox(
                    mask, w, h, originX, originZ, spanX, spanZ,
                    cx = o.x, cz = o.z, halfW = o.halfW, halfD = o.halfD, rotY = o.rotY,
                    innerOffset = 0.04f, fadeWidth = 0.85f, minVis = 0f
                )
            }
            ObstacleKind.RUBBLE,
            ObstacleKind.WALL_SEGMENT -> {
                stampOrientedBox(
                    mask, w, h, originX, originZ, spanX, spanZ,
                    cx = o.x, cz = o.z, halfW = o.halfW, halfD = o.halfD, rotY = o.rotY,
                    innerOffset = 0.04f, fadeWidth = 1.05f, minVis = 0f
                )
            }
            ObstacleKind.ENTRANCE_IRON_GATE -> {
                val horiz = o.halfW >= o.halfD
                val len = if (horiz) o.halfW * 2f else o.halfD * 2f
                val postOffset = len * 0.48f
                val cosR = cos(o.rotY)
                val sinR = sin(o.rotY)
                val pxOffset = if (horiz) postOffset else 0f
                val pzOffset = if (horiz) 0f else postOffset
                for (sign in intArrayOf(-1, 1)) {
                    val lx = pxOffset * sign
                    val lz = pzOffset * sign
                    val wx = o.x + lx * cosR + lz * sinR
                    val wz = o.z - lx * sinR + lz * cosR
                    stampOrientedBox(
                        mask, w, h, originX, originZ, spanX, spanZ,
                        cx = wx, cz = wz, halfW = 0.27f, halfD = 0.27f, rotY = o.rotY,
                        innerOffset = 0.03f, fadeWidth = 0.80f, minVis = 0f
                    )
                }
                // Iron grille allows soft mist through while smoothing bar contact
                stampOrientedBox(
                    mask, w, h, originX, originZ, spanX, spanZ,
                    cx = o.x, cz = o.z, halfW = o.halfW, halfD = o.halfD, rotY = o.rotY,
                    innerOffset = 0.02f, fadeWidth = 0.45f, minVis = 0.30f
                )
            }
            ObstacleKind.IRON_FENCE -> {
                if (o.gridX >= 0) {
                    val postR = o.fencePostHalf()
                    val postMinVis = if (o.hasCornerTorch) 0.05f else 0.15f
                    stampAxisBox(
                        mask, w, h, originX, originZ, spanX, spanZ,
                        minX = o.x - postR, maxX = o.x + postR,
                        minZ = o.z - postR, maxZ = o.z + postR,
                        innerOffset = 0.02f, fadeWidth = 0.50f, minVis = postMinVis
                    )
                    val stripT = o.fenceRailHalf()
                    val arm = o.cellHalfLen
                    val m = o.fenceMask
                    if ((m and ObstacleSim.FENCE_N) != 0) {
                        stampAxisBox(
                            mask, w, h, originX, originZ, spanX, spanZ,
                            minX = o.x - stripT, maxX = o.x + stripT,
                            minZ = o.z - arm, maxZ = o.z,
                            innerOffset = 0.01f, fadeWidth = 0.38f, minVis = 0.35f
                        )
                    }
                    if ((m and ObstacleSim.FENCE_S) != 0) {
                        stampAxisBox(
                            mask, w, h, originX, originZ, spanX, spanZ,
                            minX = o.x - stripT, maxX = o.x + stripT,
                            minZ = o.z, maxZ = o.z + arm,
                            innerOffset = 0.01f, fadeWidth = 0.38f, minVis = 0.35f
                        )
                    }
                    if ((m and ObstacleSim.FENCE_W) != 0) {
                        stampAxisBox(
                            mask, w, h, originX, originZ, spanX, spanZ,
                            minX = o.x - arm, maxX = o.x,
                            minZ = o.z - stripT, maxZ = o.z + stripT,
                            innerOffset = 0.01f, fadeWidth = 0.38f, minVis = 0.35f
                        )
                    }
                    if ((m and ObstacleSim.FENCE_E) != 0) {
                        stampAxisBox(
                            mask, w, h, originX, originZ, spanX, spanZ,
                            minX = o.x, maxX = o.x + arm,
                            minZ = o.z - stripT, maxZ = o.z + stripT,
                            innerOffset = 0.01f, fadeWidth = 0.38f, minVis = 0.35f
                        )
                    }
                } else {
                    stampOrientedBox(
                        mask, w, h, originX, originZ, spanX, spanZ,
                        cx = o.x, cz = o.z, halfW = o.halfW, halfD = o.halfD, rotY = o.rotY,
                        innerOffset = 0.01f, fadeWidth = 0.40f, minVis = 0.35f
                    )
                }
            }
            ObstacleKind.WOOD_FENCE,
            ObstacleKind.STOREHOUSE_DOOR,
            ObstacleKind.CRYPT_GATE -> Unit
        }
    }

    private fun stampCircle(
        mask: FloatArray,
        w: Int,
        h: Int,
        originX: Float,
        originZ: Float,
        spanX: Float,
        spanZ: Float,
        cx: Float,
        cz: Float,
        radius: Float,
        innerOffset: Float,
        fadeWidth: Float,
        minVis: Float
    ) {
        val pad = radius + innerOffset + fadeWidth
        val ix0 = worldToIdxMin(cx - pad, originX, spanX, w)
        val ix1 = worldToIdxMax(cx + pad, originX, spanX, w)
        val iz0 = worldToIdxMin(cz - pad, originZ, spanZ, h)
        val iz1 = worldToIdxMax(cz + pad, originZ, spanZ, h)
        if (ix0 > ix1 || iz0 > iz1) return

        val stepX = spanX / w
        val stepZ = spanZ / h
        for (iz in iz0..iz1) {
            val wz = originZ + (iz + 0.5f) * stepZ
            val dz = wz - cz
            val rowOffset = iz * w
            for (ix in ix0..ix1) {
                val wx = originX + (ix + 0.5f) * stepX
                val dx = wx - cx
                val signedDist = hypot(dx, dz) - radius
                val vis = visibilityFromSignedDist(signedDist, innerOffset, fadeWidth, minVis)
                val idx = rowOffset + ix
                if (vis < mask[idx]) mask[idx] = vis
            }
        }
    }

    private fun stampAxisBox(
        mask: FloatArray,
        w: Int,
        h: Int,
        originX: Float,
        originZ: Float,
        spanX: Float,
        spanZ: Float,
        minX: Float,
        maxX: Float,
        minZ: Float,
        maxZ: Float,
        innerOffset: Float,
        fadeWidth: Float,
        minVis: Float
    ) {
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val hx = ((maxX - minX) * 0.5f).coerceAtLeast(0.01f)
        val hz = ((maxZ - minZ) * 0.5f).coerceAtLeast(0.01f)
        val pad = innerOffset + fadeWidth
        val ix0 = worldToIdxMin(cx - hx - pad, originX, spanX, w)
        val ix1 = worldToIdxMax(cx + hx + pad, originX, spanX, w)
        val iz0 = worldToIdxMin(cz - hz - pad, originZ, spanZ, h)
        val iz1 = worldToIdxMax(cz + hz + pad, originZ, spanZ, h)
        if (ix0 > ix1 || iz0 > iz1) return

        val stepX = spanX / w
        val stepZ = spanZ / h
        for (iz in iz0..iz1) {
            val wz = originZ + (iz + 0.5f) * stepZ
            val dz = abs(wz - cz) - hz
            val rowOffset = iz * w
            for (ix in ix0..ix1) {
                val wx = originX + (ix + 0.5f) * stepX
                val dx = abs(wx - cx) - hx
                val signedDist = signedDistFromBoxDeltas(dx, dz)
                val vis = visibilityFromSignedDist(signedDist, innerOffset, fadeWidth, minVis)
                val idx = rowOffset + ix
                if (vis < mask[idx]) mask[idx] = vis
            }
        }
    }

    private fun stampOrientedBox(
        mask: FloatArray,
        w: Int,
        h: Int,
        originX: Float,
        originZ: Float,
        spanX: Float,
        spanZ: Float,
        cx: Float,
        cz: Float,
        halfW: Float,
        halfD: Float,
        rotY: Float,
        innerOffset: Float,
        fadeWidth: Float,
        minVis: Float
    ) {
        if (abs(rotY) < 1e-4f) {
            stampAxisBox(
                mask, w, h, originX, originZ, spanX, spanZ,
                minX = cx - halfW, maxX = cx + halfW,
                minZ = cz - halfD, maxZ = cz + halfD,
                innerOffset = innerOffset, fadeWidth = fadeWidth, minVis = minVis
            )
            return
        }
        val hx = halfW.coerceAtLeast(0.01f)
        val hz = halfD.coerceAtLeast(0.01f)
        val absCos = abs(cos(rotY))
        val absSin = abs(sin(rotY))
        val boundX = hx * absCos + hz * absSin + innerOffset + fadeWidth
        val boundZ = hx * absSin + hz * absCos + innerOffset + fadeWidth
        val ix0 = worldToIdxMin(cx - boundX, originX, spanX, w)
        val ix1 = worldToIdxMax(cx + boundX, originX, spanX, w)
        val iz0 = worldToIdxMin(cz - boundZ, originZ, spanZ, h)
        val iz1 = worldToIdxMax(cz + boundZ, originZ, spanZ, h)
        if (ix0 > ix1 || iz0 > iz1) return

        val c = cos(-rotY)
        val s = sin(-rotY)
        val stepX = spanX / w
        val stepZ = spanZ / h
        for (iz in iz0..iz1) {
            val dzW = originZ + (iz + 0.5f) * stepZ - cz
            val rowOffset = iz * w
            for (ix in ix0..ix1) {
                val dxW = originX + (ix + 0.5f) * stepX - cx
                val lx = dxW * c + dzW * s
                val lz = -dxW * s + dzW * c
                val dx = abs(lx) - hx
                val dz = abs(lz) - hz
                val signedDist = signedDistFromBoxDeltas(dx, dz)
                val vis = visibilityFromSignedDist(signedDist, innerOffset, fadeWidth, minVis)
                val idx = rowOffset + ix
                if (vis < mask[idx]) mask[idx] = vis
            }
        }
    }

    private fun stampSubBoxes(
        mask: FloatArray,
        w: Int,
        h: Int,
        originX: Float,
        originZ: Float,
        spanX: Float,
        spanZ: Float,
        o: ObstacleSim,
        boundHalfW: Float,
        boundHalfD: Float,
        innerOffset: Float,
        fadeWidth: Float,
        minVis: Float
    ) {
        val pad = innerOffset + fadeWidth
        val ix0 = worldToIdxMin(o.x - boundHalfW - pad, originX, spanX, w)
        val ix1 = worldToIdxMax(o.x + boundHalfW + pad, originX, spanX, w)
        val iz0 = worldToIdxMin(o.z - boundHalfD - pad, originZ, spanZ, h)
        val iz1 = worldToIdxMax(o.z + boundHalfD + pad, originZ, spanZ, h)
        if (ix0 > ix1 || iz0 > iz1) return

        val hasRot = abs(o.rotY) >= 1e-4f
        val c = if (hasRot) cos(-o.rotY) else 1f
        val s = if (hasRot) sin(-o.rotY) else 0f
        val stepX = spanX / w
        val stepZ = spanZ / h
        val boxes = o.subBoxes

        for (iz in iz0..iz1) {
            val dzW = originZ + (iz + 0.5f) * stepZ - o.z
            val rowOffset = iz * w
            for (ix in ix0..ix1) {
                val dxW = originX + (ix + 0.5f) * stepX - o.x
                val lx = if (hasRot) dxW * c + dzW * s else dxW
                val lz = if (hasRot) -dxW * s + dzW * c else dzW
                var bestDist = Float.MAX_VALUE
                for (bi in boxes.indices) {
                    val b = boxes[bi]
                    val dx = abs(lx - b.offsetX) - b.halfW.coerceAtLeast(0.01f)
                    val dz = abs(lz - b.offsetY) - b.halfL.coerceAtLeast(0.01f)
                    val d = signedDistFromBoxDeltas(dx, dz)
                    if (d < bestDist) bestDist = d
                }
                val vis = visibilityFromSignedDist(bestDist, innerOffset, fadeWidth, minVis)
                val idx = rowOffset + ix
                if (vis < mask[idx]) mask[idx] = vis
            }
        }
    }

    private fun signedDistFromBoxDeltas(dx: Float, dz: Float): Float {
        val outX = max(dx, 0f)
        val outZ = max(dz, 0f)
        val outDist = if (outX > 0f && outZ > 0f) hypot(outX, outZ) else max(outX, outZ)
        val inDist = min(max(dx, dz), 0f)
        return outDist + inDist
    }

    private fun visibilityFromSignedDist(
        signedDist: Float,
        innerOffset: Float,
        fadeWidth: Float,
        minVis: Float
    ): Float {
        if (signedDist <= innerOffset) return minVis
        val t = (signedDist - innerOffset) / fadeWidth
        if (t >= 1f) return 1f
        val smooth = t * t * (3f - 2f * t)
        return minVis + (1f - minVis) * smooth
    }

    private fun worldToIdxMin(worldCoord: Float, origin: Float, span: Float, size: Int): Int {
        val norm = (worldCoord - origin) / span
        return floor(norm * size).toInt().coerceIn(0, size - 1)
    }

    private fun worldToIdxMax(worldCoord: Float, origin: Float, span: Float, size: Int): Int {
        val norm = (worldCoord - origin) / span
        return ceil(norm * size).toInt().coerceIn(0, size - 1)
    }
}
