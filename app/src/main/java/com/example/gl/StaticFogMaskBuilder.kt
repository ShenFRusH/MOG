package com.example.gl

import com.example.game.CryptData
import com.example.game.DungeonFloor
import com.example.game.LEVEL1_CONFIG
import com.example.game.Level1Data
import com.example.game.NaturePropKind
import com.example.game.ObstacleKind
import com.example.game.ObstacleSim
import com.example.game.StorehouseData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved triangle-list mesh data (`stride >= 3`, where first 3 floats per vertex are
 * world-space GL coordinates `(x, yUp, z)`).
 */
data class TriangleMeshSliceSource(
    val data: FloatArray,
    val stride: Int
)

/**
 * Result of baking 3-slice 3D static-object cross-sections into a single RGBA distance-field texture
 * once on level load.
 *
 * - Channels `R`, `G`, `B` store signed metric distance in `[-0.50 m .. +2.50 m]` at
 *   `sliceLowY`, `sliceMidY`, and `sliceHighY` respectively (`0` = `-0.50 m` inside solid,
 *   `~43` = `0.00 m` exact 3D mesh contour, `255` = `+2.50 m` in open ground).
 * - Channel `A` is `255`.
 */
data class BakedStaticFogMask(
    val width: Int,
    val height: Int,
    val originX: Float,
    val originZ: Float,
    val spanX: Float,
    val spanZ: Float,
    val sliceLowY: Float,
    val sliceMidY: Float,
    val sliceHighY: Float,
    val rgbaTexels: ByteArray
) {
    fun sampleSliceSignedDistMeters(wx: Float, wz: Float, sliceIndex: Int): Float {
        val ch = sliceIndex.coerceIn(0, 2)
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

        val v00 = (rgbaTexels[(z0 * width + x0) * 4 + ch].toInt() and 0xFF) / 255f
        val v10 = (rgbaTexels[(z0 * width + x1) * 4 + ch].toInt() and 0xFF) / 255f
        val v01 = (rgbaTexels[(z1 * width + x0) * 4 + ch].toInt() and 0xFF) / 255f
        val v11 = (rgbaTexels[(z1 * width + x1) * 4 + ch].toInt() and 0xFF) / 255f
        val top = v00 + (v10 - v00) * tx
        val bot = v01 + (v11 - v01) * tx
        val encoded = top + (bot - top) * tz
        return StaticFogMaskBuilder.decodeSignedDist(encoded)
    }

    fun sampleSignedDistAtHeight(wx: Float, wz: Float, fogY: Float): Float {
        val dLow = sampleSliceSignedDistMeters(wx, wz, 0)
        val dMid = sampleSliceSignedDistMeters(wx, wz, 1)
        val dHigh = sampleSliceSignedDistMeters(wx, wz, 2)
        return if (fogY <= sliceMidY) {
            val t = ((fogY - sliceLowY) / max(sliceMidY - sliceLowY, 0.001f)).coerceIn(0f, 1f)
            dLow + (dMid - dLow) * t
        } else {
            val t = ((fogY - sliceMidY) / max(sliceHighY - sliceMidY, 0.001f)).coerceIn(0f, 1f)
            dMid + (dHigh - dMid) * t
        }
    }

    fun sampleVisibilityAtHeight(
        wx: Float,
        wz: Float,
        fogY: Float,
        fadeWidthM: Float = LEVEL1_CONFIG.fogCutFadeWidthM,
        innerOffsetM: Float = LEVEL1_CONFIG.fogCutInnerOffsetM,
        minVis: Float = LEVEL1_CONFIG.fogCutMinVisibility
    ): Float {
        val signedDist = sampleSignedDistAtHeight(wx, wz, fogY)
        val rawFade = ((signedDist - innerOffsetM) / max(fadeWidthM, 0.02f)).coerceIn(0f, 1f)
        val smooth = rawFade * rawFade * (3f - 2f * rawFade)
        return minVis + (1f - minVis) * smooth
    }

    fun sampleNormalized(wx: Float, wz: Float, fogY: Float = sliceMidY): Float =
        sampleVisibilityAtHeight(wx, wz, fogY)
}

/**
 * Pure-Kotlin one-shot baker that slices real 3D static geometry at 3 horizontal planes
 * (`sliceLowY`, `sliceMidY`, `sliceHighY`) and computes exact signed Euclidean distance fields
 * for each plane into a single `512x512` RGBA mask texture.
 *
 * Strictly excludes destructible obstacles (`WOOD_FENCE`, `CRYPT_GATE`, `STOREHOUSE_DOOR`, crates)
 * and dynamic actors so the baked 3-slice 3D collision mask remains valid all run long.
 */
object StaticFogMaskBuilder {
    const val DEFAULT_SIZE = 512
    const val MIN_SIGNED_DIST_M = -0.50f
    const val MAX_SIGNED_DIST_M = 2.50f
    const val DIST_RANGE_M = MAX_SIGNED_DIST_M - MIN_SIGNED_DIST_M

    fun encodeSignedDist(signedDistM: Float): Byte {
        val norm = ((signedDistM - MIN_SIGNED_DIST_M) / DIST_RANGE_M).coerceIn(0f, 1f)
        return (norm * 255f).roundToInt().coerceIn(0, 255).toByte()
    }

    fun decodeSignedDist(encodedNorm: Float): Float =
        encodedNorm * DIST_RANGE_M + MIN_SIGNED_DIST_M

    fun bake(
        level1: Level1Data,
        floor: DungeonFloor,
        resolution: Int = DEFAULT_SIZE,
        sliceLowY: Float = LEVEL1_CONFIG.fogCollisionSliceLowY,
        sliceMidY: Float = LEVEL1_CONFIG.fogCollisionSliceMidY,
        sliceHighY: Float = LEVEL1_CONFIG.fogCollisionSliceHighY,
        meshSources: List<TriangleMeshSliceSource> = emptyList(),
        graveRawData: List<FloatArray> = emptyList()
    ): BakedStaticFogMask {
        val w = resolution.coerceAtLeast(32)
        val h = resolution.coerceAtLeast(32)
        val skirt = level1.skirtMeters
        val originX = -skirt
        val originZ = -skirt
        val spanX = (level1.mapMetersW + skirt * 2f).coerceAtLeast(1f)
        val spanZ = (level1.mapMetersH + skirt * 2f).coerceAtLeast(1f)

        val lowY = sliceLowY.coerceIn(0.01f, 2.50f)
        val midY = sliceMidY.coerceAtLeast(lowY + 0.02f).coerceAtMost(2.80f)
        val highY = sliceHighY.coerceAtLeast(midY + 0.02f).coerceAtMost(3.20f)

        val sources = if (meshSources.isNotEmpty()) {
            meshSources
        } else {
            buildStandaloneTriangleSources(level1, floor, graveRawData)
        }

        val rgba = ByteArray(w * h * 4)
        for (i in 0 until w * h) {
            rgba[i * 4 + 3] = 255.toByte()
        }

        val solid = BooleanArray(w * h)
        val distSqOut = FloatArray(w * h)
        val distSqIn = FloatArray(w * h)
        val scratchV = IntArray(max(w, h))
        val scratchZ = FloatArray(max(w, h) + 1)
        val scratchCol = FloatArray(max(w, h))
        val scratchRow = FloatArray(max(w, h))

        val slices = floatArrayOf(lowY, midY, highY)
        val stepX = spanX / w
        val stepZ = spanZ / h

        for (sIdx in 0..2) {
            solid.fill(false)
            // Seal interior footprints of Crypt & Storehouse so outdoor fog never leaks through doorways
            stampAxisSolid(
                solid, w, h, originX, originZ, spanX, spanZ,
                level1.crypt.minX, level1.crypt.maxX, level1.crypt.minY, level1.crypt.maxY
            )
            stampAxisSolid(
                solid, w, h, originX, originZ, spanX, spanZ,
                level1.storehouse.minX, level1.storehouse.maxX, level1.storehouse.minY, level1.storehouse.maxY
            )

            sliceSourcesIntoGrid(
                sources = sources,
                sliceY = slices[sIdx],
                solid = solid,
                w = w,
                h = h,
                originX = originX,
                originZ = originZ,
                spanX = spanX,
                spanZ = spanZ
            )

            // Non-batched static RUBBLE obstacles (if any exist on Level 1)
            for (oi in floor.obstacles.indices) {
                val o = floor.obstacles[oi]
                if (!o.alive || o.isDestructible || o.kind != ObstacleKind.RUBBLE) continue
                if (slices[sIdx] <= o.height.coerceAtLeast(0.36f)) {
                    stampOrientedBoxSolid(
                        solid, w, h, originX, originZ, spanX, spanZ,
                        o.x, o.z, o.halfW * 0.9f, o.halfD * 0.9f, o.rotY
                    )
                }
            }

            // Outward squared Euclidean distance from solid pixels
            computeSquaredEdt(
                solid = solid,
                invertSolid = false,
                w = w,
                h = h,
                stepX = stepX,
                stepZ = stepZ,
                outDistSq = distSqOut,
                scratchCol = scratchCol,
                scratchRow = scratchRow,
                scratchV = scratchV,
                scratchZ = scratchZ
            )

            // Inward squared Euclidean distance inside solid pixels
            computeSquaredEdt(
                solid = solid,
                invertSolid = true,
                w = w,
                h = h,
                stepX = stepX,
                stepZ = stepZ,
                outDistSq = distSqIn,
                scratchCol = scratchCol,
                scratchRow = scratchRow,
                scratchV = scratchV,
                scratchZ = scratchZ
            )

            val maxOutSq = MAX_SIGNED_DIST_M * MAX_SIGNED_DIST_M
            val maxInSq = (-MIN_SIGNED_DIST_M) * (-MIN_SIGNED_DIST_M)
            for (i in 0 until w * h) {
                val signedDist = if (solid[i]) {
                    val sq = distSqIn[i]
                    if (sq >= maxInSq) MIN_SIGNED_DIST_M else -sqrt(sq)
                } else {
                    val sq = distSqOut[i]
                    if (sq >= maxOutSq) MAX_SIGNED_DIST_M else sqrt(sq)
                }
                rgba[i * 4 + sIdx] = encodeSignedDist(signedDist)
            }
        }

        return BakedStaticFogMask(
            width = w,
            height = h,
            originX = originX,
            originZ = originZ,
            spanX = spanX,
            spanZ = spanZ,
            sliceLowY = lowY,
            sliceMidY = midY,
            sliceHighY = highY,
            rgbaTexels = rgba
        )
    }

    /**
     * Slices all triangles in [sources] at horizontal height `Y = sliceY`, marks crossed boundary
     * texels (so thin rails/bars never drop out), and fills closed interiors using exact non-zero
     * winding from outward CCW triangle normals.
     */
    internal fun sliceSourcesIntoGrid(
        sources: List<TriangleMeshSliceSource>,
        sliceY: Float,
        solid: BooleanArray,
        w: Int,
        h: Int,
        originX: Float,
        originZ: Float,
        spanX: Float,
        spanZ: Float
    ) {
        val yPlane = sliceY + 0.0017f
        val stepX = spanX / w
        val stepZ = spanZ / h

        // Flat segment buffer: 5 floats per segment -> x0, z0, x1, z1, normalX
        var segBuf = FloatArray(4096 * 5)
        var segCount = 0

        fun addSegment(x0: Float, z0: Float, x1: Float, z1: Float, nx: Float) {
            if (segCount * 5 + 5 > segBuf.size) {
                segBuf = segBuf.copyOf(segBuf.size * 2)
            }
            val off = segCount * 5
            segBuf[off] = x0
            segBuf[off + 1] = z0
            segBuf[off + 2] = x1
            segBuf[off + 3] = z1
            segBuf[off + 4] = nx
            segCount++
        }

        for (si in sources.indices) {
            val src = sources[si]
            val arr = src.data
            val stride = src.stride
            if (stride < 3 || arr.size < stride * 3) continue
            val triStep = stride * 3
            var idx = 0
            while (idx + triStep <= arr.size) {
                val ax = arr[idx]; val ay = arr[idx + 1]; val az = arr[idx + 2]
                val bOff = idx + stride
                val bx = arr[bOff]; val by = arr[bOff + 1]; val bz = arr[bOff + 2]
                val cOff = bOff + stride
                val cx = arr[cOff]; val cy = arr[cOff + 1]; val cz = arr[cOff + 2]
                idx += triStep

                val minY = min(ay, min(by, cy))
                val maxY = max(ay, max(by, cy))
                if (yPlane < minY || yPlane > maxY || (maxY - minY) < 1e-4f) continue

                val aAbove = ay >= yPlane
                val bAbove = by >= yPlane
                val cAbove = cy >= yPlane
                if (aAbove == bAbove && bAbove == cAbove) continue

                // Reorder cyclically so vertex 0 is alone on one side of yPlane
                val p0x: Float; val p0y: Float; val p0z: Float
                val p1x: Float; val p1y: Float; val p1z: Float
                val p2x: Float; val p2y: Float; val p2z: Float
                if (aAbove != bAbove && aAbove != cAbove) {
                    p0x = ax; p0y = ay; p0z = az
                    p1x = bx; p1y = by; p1z = bz
                    p2x = cx; p2y = cy; p2z = cz
                } else if (bAbove != aAbove && bAbove != cAbove) {
                    p0x = bx; p0y = by; p0z = bz
                    p1x = cx; p1y = cy; p1z = cz
                    p2x = ax; p2y = ay; p2z = az
                } else {
                    p0x = cx; p0y = cy; p0z = cz
                    p1x = ax; p1y = ay; p1z = az
                    p2x = bx; p2y = by; p2z = bz
                }

                val t01 = (yPlane - p0y) / (p1y - p0y)
                val t02 = (yPlane - p0y) / (p2y - p0y)
                val xA = p0x + t01 * (p1x - p0x)
                val zA = p0z + t01 * (p1z - p0z)
                val xB = p0x + t02 * (p2x - p0x)
                val zB = p0z + t02 * (p2z - p0z)

                // Outward CCW face normal X component ((p1 - p0) x (p2 - p0)).x
                val e1y = p1y - p0y; val e1z = p1z - p0z
                val e2y = p2y - p0y; val e2z = p2z - p0z
                val nx = e1y * e2z - e1z * e2y

                // Conservatively rasterize slice segment into solid[] so thin bars/rails never disappear
                rasterizeSegmentSolid(
                    xA, zA, xB, zB,
                    solid, w, h, originX, originZ, stepX, stepZ
                )

                if (abs(zB - zA) > 1e-6f && abs(nx) > 1e-7f) {
                    addSegment(xA, zA, xB, zB, nx)
                }
            }
        }

        if (segCount == 0) return

        // Bucket segments into Z scanline rows for O(segments_per_row) fast interior fill
        val rowCounts = IntArray(h)
        for (i in 0 until segCount) {
            val off = i * 5
            val zMin = min(segBuf[off + 1], segBuf[off + 3])
            val zMax = max(segBuf[off + 1], segBuf[off + 3])
            val r0 = floor(((zMin - originZ) / stepZ) - 0.5f).toInt().coerceAtLeast(0)
            val r1 = ceil(((zMax - originZ) / stepZ) - 0.5f).toInt().coerceAtMost(h - 1)
            for (r in r0..r1) rowCounts[r]++
        }

        val rowOffsets = IntArray(h + 1)
        var totalEntries = 0
        for (r in 0 until h) {
            rowOffsets[r] = totalEntries
            totalEntries += rowCounts[r]
        }
        rowOffsets[h] = totalEntries

        val bucketCursor = rowOffsets.copyOf(h)
        val bucketSegs = IntArray(totalEntries)
        for (i in 0 until segCount) {
            val off = i * 5
            val zMin = min(segBuf[off + 1], segBuf[off + 3])
            val zMax = max(segBuf[off + 1], segBuf[off + 3])
            val r0 = floor(((zMin - originZ) / stepZ) - 0.5f).toInt().coerceAtLeast(0)
            val r1 = ceil(((zMax - originZ) / stepZ) - 0.5f).toInt().coerceAtMost(h - 1)
            for (r in r0..r1) {
                bucketSegs[bucketCursor[r]++] = i
            }
        }

        var hitX = FloatArray(128)
        var hitSign = IntArray(128)

        for (iz in 0 until h) {
            val start = rowOffsets[iz]
            val end = rowOffsets[iz + 1]
            if (start == end) continue

            val wz = originZ + (iz + 0.5f) * stepZ
            var hits = 0
            for (bi in start until end) {
                val off = bucketSegs[bi] * 5
                val z0 = segBuf[off + 1]
                val z1 = segBuf[off + 3]
                if (!((z0 <= wz && z1 > wz) || (z1 <= wz && z0 > wz))) continue
                val x0 = segBuf[off]
                val x1 = segBuf[off + 2]
                val nx = segBuf[off + 4]
                val t = (wz - z0) / (z1 - z0)
                val xHit = x0 + t * (x1 - x0)
                if (hits >= hitX.size) {
                    hitX = hitX.copyOf(hitX.size * 2)
                    hitSign = hitSign.copyOf(hitSign.size * 2)
                }
                hitX[hits] = xHit
                hitSign[hits] = if (nx < 0f) 1 else -1
                hits++
            }
            if (hits < 2) continue

            // Insertion sort hits by X (tiny array per row, ~4..40 entries)
            for (i in 1 until hits) {
                val kx = hitX[i]
                val ks = hitSign[i]
                var j = i - 1
                while (j >= 0 && hitX[j] > kx) {
                    hitX[j + 1] = hitX[j]
                    hitSign[j + 1] = hitSign[j]
                    j--
                }
                hitX[j + 1] = kx
                hitSign[j + 1] = ks
            }

            // Fill intervals with non-zero winding (handles overlapping solid sub-parts cleanly)
            var winding = 0
            val rowOff = iz * w
            for (i in 0 until hits - 1) {
                winding += hitSign[i]
                if (winding > 0) {
                    val xStart = hitX[i]
                    val xEnd = hitX[i + 1]
                    if (xEnd > xStart) {
                        val ix0 = ceil(((xStart - originX) / stepX) - 0.5f).toInt().coerceIn(0, w - 1)
                        val ix1 = floor(((xEnd - originX) / stepX) - 0.5f).toInt().coerceIn(0, w - 1)
                        for (ix in ix0..ix1) {
                            solid[rowOff + ix] = true
                        }
                    }
                }
            }
        }
    }

    private fun rasterizeSegmentSolid(
        x0: Float, z0: Float,
        x1: Float, z1: Float,
        solid: BooleanArray,
        w: Int, h: Int,
        originX: Float, originZ: Float,
        stepX: Float, stepZ: Float
    ) {
        val fx0 = (x0 - originX) / stepX
        val fz0 = (z0 - originZ) / stepZ
        val fx1 = (x1 - originX) / stepX
        val fz1 = (z1 - originZ) / stepZ
        val dx = fx1 - fx0
        val dz = fz1 - fz0
        val steps = max(1, ceil(max(abs(dx), abs(dz))).toInt().coerceAtMost(256))
        for (s in 0..steps) {
            val t = s.toFloat() / steps
            val ix = floor(fx0 + dx * t).toInt()
            val iz = floor(fz0 + dz * t).toInt()
            if (ix in 0 until w && iz in 0 until h) {
                solid[iz * w + ix] = true
            }
        }
    }

    /**
     * Exact linear-time 2-pass separable Euclidean Distance Transform (Felzenszwalb & Huttenlocher)
     * in squared metric distance (`m^2`).
     */
    private fun computeSquaredEdt(
        solid: BooleanArray,
        invertSolid: Boolean,
        w: Int,
        h: Int,
        stepX: Float,
        stepZ: Float,
        outDistSq: FloatArray,
        scratchCol: FloatArray,
        scratchRow: FloatArray,
        scratchV: IntArray,
        scratchZ: FloatArray
    ) {
        val inf = 1e12f
        val stepXSq = stepX * stepX
        val invStepXSq = 1f / stepXSq
        val stepZSq = stepZ * stepZ

        // Pass 1: Exact 1D distance along each column (binary seed -> two simple linear scans)
        for (ix in 0 until w) {
            var d = h + w
            for (iz in 0 until h) {
                val isTarget = if (invertSolid) !solid[iz * w + ix] else solid[iz * w + ix]
                d = if (isTarget) 0 else d + 1
                scratchCol[iz] = if (d >= h) inf else (d * d) * stepZSq
            }
            d = h + w
            for (iz in h - 1 downTo 0) {
                val isTarget = if (invertSolid) !solid[iz * w + ix] else solid[iz * w + ix]
                d = if (isTarget) 0 else d + 1
                val upSq = if (d >= h) inf else (d * d) * stepZSq
                val best = min(scratchCol[iz], upSq)
                outDistSq[iz * w + ix] = best
            }
        }

        // Pass 2: Parabola lower envelope along each row
        for (iz in 0 until h) {
            val rowOff = iz * w
            for (ix in 0 until w) {
                scratchRow[ix] = outDistSq[rowOff + ix]
            }
            var k = -1
            for (q in 0 until w) {
                val fq = scratchRow[q]
                if (fq >= inf * 0.5f) continue
                if (k < 0) {
                    k = 0
                    scratchV[0] = q
                    scratchZ[0] = -1e20f
                    scratchZ[1] = 1e20f
                    continue
                }
                var s = 0f
                while (k >= 0) {
                    val vk = scratchV[k]
                    s = (((fq - scratchRow[vk]) * invStepXSq) + (q * q - vk * vk)) / (2f * (q - vk))
                    if (s > scratchZ[k]) break
                    k--
                }
                k++
                scratchV[k] = q
                scratchZ[k] = if (k == 0) -1e20f else s
                scratchZ[k + 1] = 1e20f
            }

            if (k < 0) {
                for (ix in 0 until w) outDistSq[rowOff + ix] = inf
                continue
            }

            var kCur = 0
            for (q in 0 until w) {
                while (scratchZ[kCur + 1] < q) kCur++
                val vk = scratchV[kCur]
                val dx = (q - vk) * stepX
                outDistSq[rowOff + q] = min(inf, scratchRow[vk] + dx * dx)
            }
        }
    }

    /**
     * Standalone pure-Kotlin 3D mesh collector used when rebaking on slice-height slider edits or
     * inside unit tests that run without OpenGL/AssetLoader.
     */
    private fun buildStandaloneTriangleSources(
        level1: Level1Data,
        floor: DungeonFloor,
        graveRawData: List<FloatArray>
    ): List<TriangleMeshSliceSource> {
        val acc = ColorVertexAcc(16384)
        val t = BatchTransform()

        // Crypt walls, pit & steps
        val c = level1.crypt
        val cfY = c.floorZ
        val cTopY = cfY + c.wallHeight
        val cBaseY = cfY - 0.85f
        val cwt = 0.52f
        val cCell = (c.maxX - c.minX) / c.widthCells
        val cDoorHalf = cCell * 1.0f + 0.02f
        addColoredBox(acc, t, c.minX - cwt * 0.5f, cBaseY, c.minY - cwt * 0.5f, c.minX + cwt * 0.5f, cTopY, c.maxY + cwt * 0.5f)
        addColoredBox(acc, t, c.maxX - cwt * 0.5f, cBaseY, c.minY - cwt * 0.5f, c.maxX + cwt * 0.5f, cTopY, c.maxY + cwt * 0.5f)
        if (c.doorFacingDirY < 0) {
            addColoredBox(acc, t, c.minX - cwt * 0.5f, cBaseY, c.maxY - cwt * 0.5f, c.maxX + cwt * 0.5f, cTopY, c.maxY + cwt * 0.5f)
            addColoredBox(acc, t, c.minX - cwt * 0.5f, cBaseY, c.minY - cwt * 0.5f, c.doorX - cDoorHalf, cTopY, c.minY + cwt * 0.5f)
            addColoredBox(acc, t, c.doorX + cDoorHalf, cBaseY, c.minY - cwt * 0.5f, c.maxX + cwt * 0.5f, cTopY, c.minY + cwt * 0.5f)
        } else {
            addColoredBox(acc, t, c.minX - cwt * 0.5f, cBaseY, c.minY - cwt * 0.5f, c.maxX + cwt * 0.5f, cTopY, c.minY + cwt * 0.5f)
            addColoredBox(acc, t, c.minX - cwt * 0.5f, cBaseY, c.maxY - cwt * 0.5f, c.doorX - cDoorHalf, cTopY, c.maxY + cwt * 0.5f)
            addColoredBox(acc, t, c.doorX + cDoorHalf, cBaseY, c.maxY - cwt * 0.5f, c.maxX + cwt * 0.5f, cTopY, c.maxY + cwt * 0.5f)
        }

        // Storehouse walls
        val s = level1.storehouse
        val sfY = s.floorZ
        val sTopY = sfY + s.wallHeight
        val sBaseY = sfY - 0.80f
        val swt = 0.44f
        val sCell = (s.maxX - s.minX) / s.widthCells
        val sDoorHalf = 0.5f * sCell + 0.02f
        addColoredBox(acc, t, s.minX - swt * 0.5f, sBaseY, s.minY - swt * 0.5f, s.minX + swt * 0.5f, sTopY, s.maxY + swt * 0.5f)
        addColoredBox(acc, t, s.maxX - swt * 0.5f, sBaseY, s.minY - swt * 0.5f, s.maxX + swt * 0.5f, sTopY, s.maxY + swt * 0.5f)
        if (s.doorFacingDirY < 0) {
            addColoredBox(acc, t, s.minX - swt * 0.5f, sBaseY, s.maxY - swt * 0.5f, s.maxX + swt * 0.5f, sTopY, s.maxY + swt * 0.5f)
            if (s.doorX - sDoorHalf > s.minX - swt * 0.5f) {
                addColoredBox(acc, t, s.minX - swt * 0.5f, sBaseY, s.minY - swt * 0.5f, s.doorX - sDoorHalf, sTopY, s.minY + swt * 0.5f)
            }
            if (s.maxX + swt * 0.5f > s.doorX + sDoorHalf) {
                addColoredBox(acc, t, s.doorX + sDoorHalf, sBaseY, s.minY - swt * 0.5f, s.maxX + swt * 0.5f, sTopY, s.minY + swt * 0.5f)
            }
        } else {
            addColoredBox(acc, t, s.minX - swt * 0.5f, sBaseY, s.minY - swt * 0.5f, s.maxX + swt * 0.5f, sTopY, s.minY + swt * 0.5f)
            if (s.doorX - sDoorHalf > s.minX - swt * 0.5f) {
                addColoredBox(acc, t, s.minX - swt * 0.5f, sBaseY, s.maxY - swt * 0.5f, s.doorX - sDoorHalf, sTopY, s.maxY + swt * 0.5f)
            }
            if (s.maxX + swt * 0.5f > s.doorX + sDoorHalf) {
                addColoredBox(acc, t, s.doorX + sDoorHalf, sBaseY, s.maxY - swt * 0.5f, s.maxX + swt * 0.5f, sTopY, s.maxY + swt * 0.5f)
            }
        }

        // Static obstacles matching StaticBatchChunk.kt 3D meshes
        for (i in floor.obstacles.indices) {
            val o = floor.obstacles[i]
            if (o.isDestructible || !o.alive) continue
            val groundY = level1.terrainZ(o.x, o.z)
            val yawDeg = o.rotY * (180f / PI.toFloat())
            val w = o.halfW * 2f
            val d = o.halfD * 2f
            val h = o.height
            when (o.kind) {
                ObstacleKind.GRAVE_STONE -> {
                    if (graveRawData.isNotEmpty()) {
                        val idx = o.variant.mod(graveRawData.size)
                        acc.addRawObj(graveRawData[idx], o.x, groundY - 0.03f, o.z, o.rotY, 1f, 1f, 1f)
                    } else {
                        t.identity(); t.translate(o.x, groundY, o.z)
                        if (yawDeg != 0f) t.rotateY(yawDeg)
                        if (o.subBoxes.isNotEmpty()) {
                            for (sb in o.subBoxes) {
                                val sh = if (sb.halfW < 0.2f) h else h * 0.28f
                                t.push(); t.translate(sb.offsetX, sh * 0.5f, sb.offsetY); t.scale(sb.halfW * 2f, sh, sb.halfL * 2f)
                                acc.addBox(t, 1f, 1f, 1f); t.pop()
                            }
                        } else {
                            t.push(); t.translate(0f, h * 0.5f, 0f); t.scale(w, h, d); acc.addBox(t, 1f, 1f, 1f); t.pop()
                        }
                    }
                }
                ObstacleKind.IRON_FENCE -> {
                    t.identity(); t.translate(o.x, groundY, o.z)
                    if (yawDeg != 0f) t.rotateY(yawDeg)
                    appendIronFenceGeometry(acc, t, o, 0f, 1f, 0f, 1f, cylSegments = 10)
                }
                ObstacleKind.BRICK_PILLAR -> {
                    t.identity(); t.translate(o.x, groundY, o.z)
                    if (yawDeg != 0f) t.rotateY(yawDeg)
                    t.push(); t.translate(0f, h * 0.5f - 0.2f, 0f); t.scale(w, h + 0.4f, d); acc.addBox(t, 1f, 1f, 1f); t.pop()
                    t.push(); t.translate(0f, h + 0.06f, 0f); t.scale(w * 1.16f, 0.16f, d * 1.16f); acc.addBox(t, 1f, 1f, 1f); t.pop()
                }
                ObstacleKind.ENTRANCE_IRON_GATE -> {
                    val horiz = w >= d
                    val len = if (horiz) w else d
                    val pH = h + 0.65f
                    t.identity(); t.translate(o.x, groundY, o.z)
                    if (yawDeg != 0f) t.rotateY(yawDeg)
                    if (horiz) {
                        t.push(); t.translate(-len * 0.48f, pH * 0.5f, 0f); t.scale(0.54f, pH, 0.54f); acc.addBox(t, 1f, 1f, 1f); t.pop()
                        t.push(); t.translate(len * 0.48f, pH * 0.5f, 0f); t.scale(0.54f, pH, 0.54f); acc.addBox(t, 1f, 1f, 1f); t.pop()
                    } else {
                        t.push(); t.translate(0f, pH * 0.5f, -len * 0.48f); t.scale(0.54f, pH, 0.54f); acc.addBox(t, 1f, 1f, 1f); t.pop()
                        t.push(); t.translate(0f, pH * 0.5f, len * 0.48f); t.scale(0.54f, pH, 0.54f); acc.addBox(t, 1f, 1f, 1f); t.pop()
                    }
                }
                ObstacleKind.BOULDER -> {
                    t.identity(); t.translate(o.x, groundY, o.z)
                    if (yawDeg != 0f) t.rotateY(yawDeg)
                    t.push(); t.translate(0f, h * 0.38f, 0f); t.rotateY(8f); t.rotateX(6f); t.rotateZ(-5f); t.scale(w * 0.92f, h * 0.85f, d * 0.88f); acc.addBox(t, 1f, 1f, 1f); t.pop()
                    t.push(); t.translate(-w * 0.22f, h * 0.26f, d * 0.18f); t.rotateY(-24f); t.rotateX(-8f); t.rotateZ(11f); t.scale(w * 0.52f, h * 0.58f, d * 0.54f); acc.addBox(t, 1f, 1f, 1f); t.pop()
                    t.push(); t.translate(w * 0.24f, h * 0.22f, -d * 0.16f); t.rotateY(34f); t.rotateX(9f); t.rotateZ(-9f); t.scale(w * 0.48f, h * 0.50f, d * 0.48f); acc.addBox(t, 1f, 1f, 1f); t.pop()
                }
                ObstacleKind.STUMP -> {
                    t.identity(); t.translate(o.x, groundY, o.z)
                    if (yawDeg != 0f) t.rotateY(yawDeg)
                    t.push(); t.translate(0f, h * 0.45f, 0f); t.scale(w * 0.92f, h, d * 0.92f); acc.addCylinder(t, 12, 1f, 1f, 1f); t.pop()
                    for (ri in 0..3) {
                        val ang = ri * 90f + 22f
                        val rad = ang * (PI.toFloat() / 180f)
                        t.push()
                        t.translate(cos(rad) * w * 0.40f, h * 0.14f, sin(rad) * d * 0.40f)
                        t.rotateY(-ang); t.rotateZ(34f)
                        t.scale(w * 0.34f, h * 0.38f, w * 0.24f)
                        acc.addCylinder(t, 8, 1f, 1f, 1f)
                        t.pop()
                    }
                }
                ObstacleKind.FALLEN_LOG -> {
                    t.identity(); t.translate(o.x, groundY, o.z)
                    if (yawDeg != 0f) t.rotateY(yawDeg)
                    t.push(); t.translate(0f, h * 0.44f, 0f); t.rotateZ(90f); t.scale(d * 1.02f, w * 0.96f, d * 1.02f); acc.addCylinder(t, 12, 1f, 1f, 1f); t.pop()
                    t.push(); t.translate(w * 0.14f, h * 0.82f, d * 0.22f); t.rotateX(38f); t.rotateZ(-22f); t.scale(d * 0.42f, d * 1.15f, d * 0.42f); acc.addCylinder(t, 8, 1f, 1f, 1f); t.pop()
                }
                ObstacleKind.WALL_SEGMENT -> {
                    t.identity(); t.translate(o.x, groundY, o.z)
                    if (yawDeg != 0f) t.rotateY(yawDeg)
                    t.push(); t.translate(0f, h * 0.5f, 0f); t.scale(w, h, d); acc.addBox(t, 1f, 1f, 1f); t.pop()
                }
                ObstacleKind.TREE_TRUNK,
                ObstacleKind.RUBBLE,
                ObstacleKind.WOOD_FENCE,
                ObstacleKind.STOREHOUSE_DOOR,
                ObstacleKind.CRYPT_GATE,
                ObstacleKind.CATACOMB_DOOR,
                ObstacleKind.CATACOMB_LOCKED_DOOR,
                ObstacleKind.CATACOMB_PRISON_GATE,
                ObstacleKind.CATACOMB_EXIT_DOOR,
                ObstacleKind.CATACOMB_BARRICADE,
                ObstacleKind.CATACOMB_DUMMY,
                ObstacleKind.CATACOMB_SHELF,
                ObstacleKind.CATACOMB_PILLAR,
                ObstacleKind.CATACOMB_DESK,
                ObstacleKind.CATACOMB_CHAIR,
                ObstacleKind.CATACOMB_BUNK,
                ObstacleKind.CATACOMB_LATRINE,
                ObstacleKind.CATACOMB_RUBBLE_DEBRIS,
                ObstacleKind.CATACOMB_WARDROBE,
                ObstacleKind.CATACOMB_WEAPON_RACK,
                ObstacleKind.CATACOMB_SAFE,
                ObstacleKind.CATACOMB_CELL_BARS -> Unit
            }
        }

        // Trees
        for (tree in level1.trees) {
            val sc = tree.scale.coerceAtLeast(0.1f)
            val baseDLocal = max(tree.trunkRadius * 2.15f, 0.46f) / sc
            t.identity()
            t.translate(tree.x, tree.z, tree.y)
            if (tree.yawDeg != 0f) t.rotateY(tree.yawDeg)
            t.scale(sc, sc, sc)
            appendBareTreeGeometry(acc, t, tree.species, baseDLocal)
        }

        // Bushes
        for (np in level1.natureProps) {
            if (np.kind != NaturePropKind.DRY_BUSH) continue
            t.identity()
            t.translate(np.x, np.z, np.y)
            if (np.yawDeg != 0f) t.rotateY(np.yawDeg)
            appendBareBushGeometry(acc, t, np.scale, np.variant)
        }

        // Free-standing torches
        for (b in floor.braziers) {
            if (!b.isFreeStanding) continue
            val groundY = level1.terrainZ(b.x, b.z)
            val fh = (b.mountY - groundY).coerceIn(1.3f, 2.2f)
            t.identity(); t.translate(b.x, groundY, b.z)
            t.push(); t.translate(0f, fh * 0.5f, 0f); t.scale(0.075f, fh, 0.075f); acc.addCylinder(t, 10, 1f, 1f, 1f); t.pop()
            t.push(); t.translate(0f, 0.14f, 0f); t.scale(0.18f, 0.28f, 0.18f); acc.addCylinder(t, 10, 1f, 1f, 1f); t.pop()
        }

        return listOf(TriangleMeshSliceSource(acc.toArray(), stride = 11))
    }

    private fun addColoredBox(
        acc: ColorVertexAcc,
        t: BatchTransform,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float
    ) {
        t.identity()
        t.translate((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, (z0 + z1) * 0.5f)
        t.scale((x1 - x0).coerceAtLeast(0.01f), (y1 - y0).coerceAtLeast(0.01f), (z1 - z0).coerceAtLeast(0.01f))
        acc.addBox(t, 1f, 1f, 1f)
    }

    private fun stampAxisSolid(
        solid: BooleanArray,
        w: Int, h: Int,
        originX: Float, originZ: Float,
        spanX: Float, spanZ: Float,
        minX: Float, maxX: Float,
        minZ: Float, maxZ: Float
    ) {
        val ix0 = floor(((minX - originX) / spanX) * w).toInt().coerceIn(0, w - 1)
        val ix1 = ceil(((maxX - originX) / spanX) * w).toInt().coerceIn(0, w - 1)
        val iz0 = floor(((minZ - originZ) / spanZ) * h).toInt().coerceIn(0, h - 1)
        val iz1 = ceil(((maxZ - originZ) / spanZ) * h).toInt().coerceIn(0, h - 1)
        for (iz in iz0..iz1) {
            val rowOff = iz * w
            for (ix in ix0..ix1) {
                solid[rowOff + ix] = true
            }
        }
    }

    private fun stampOrientedBoxSolid(
        solid: BooleanArray,
        w: Int, h: Int,
        originX: Float, originZ: Float,
        spanX: Float, spanZ: Float,
        cx: Float, cz: Float,
        halfW: Float, halfD: Float,
        rotY: Float
    ) {
        val hx = halfW.coerceAtLeast(0.01f)
        val hz = halfD.coerceAtLeast(0.01f)
        val c = cos(-rotY)
        val s = sin(-rotY)
        val absCos = abs(cos(rotY))
        val absSin = abs(sin(rotY))
        val bx = hx * absCos + hz * absSin
        val bz = hx * absSin + hz * absCos
        val ix0 = floor(((cx - bx - originX) / spanX) * w).toInt().coerceIn(0, w - 1)
        val ix1 = ceil(((cx + bx - originX) / spanX) * w).toInt().coerceIn(0, w - 1)
        val iz0 = floor(((cz - bz - originZ) / spanZ) * h).toInt().coerceIn(0, h - 1)
        val iz1 = ceil(((cz + bz - originZ) / spanZ) * h).toInt().coerceIn(0, h - 1)
        val stepX = spanX / w
        val stepZ = spanZ / h
        for (iz in iz0..iz1) {
            val dzW = originZ + (iz + 0.5f) * stepZ - cz
            val rowOff = iz * w
            for (ix in ix0..ix1) {
                val dxW = originX + (ix + 0.5f) * stepX - cx
                val lx = dxW * c + dzW * s
                val lz = -dxW * s + dzW * c
                if (abs(lx) <= hx && abs(lz) <= hz) {
                    solid[rowOff + ix] = true
                }
            }
        }
    }
}
