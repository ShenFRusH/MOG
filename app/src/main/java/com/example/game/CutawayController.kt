package com.example.game

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Allocation-free controller for the single camera-ray truncated cone cutaway
 * (narrowing at the hero's feet and widening toward the screen), smooth building roof fading,
 * per-wall/per-obstacle camera-ray occlusion, and unentered-room Fog of War on Location 1 («Кладбище»).
 *
 * Design guarantees:
 * 1. Single truncated cone cutaway around the camera-to-hero-feet ray (zero overlapping horizontal slice).
 * 2. Strict camera-ray vs AABB occlusion: walls in front of hero (on the far side from camera)
 *    are NEVER cut when approaching them.
 * 3. Rooms not entered by the hero keep opaque interior Fog of War even if roof/front walls open.
 * 4. Trees are excluded (`isCuttableObstacle` returns false for trees).
 */
class CutawayController {
    var heroFloorY: Float = 0f
        private set

    var insideCrypt: Boolean = false
        private set
    var insideStorehouse: Boolean = false
        private set
    val insideBuilding: Boolean
        get() = insideCrypt || insideStorehouse

    var activeConeHeroRadiusM: Float = Level1Config.CUT_CONE_HERO_RADIUS_M
        private set
    var activeConeScreenRadiusM: Float = Level1Config.CUT_CONE_SCREEN_RADIUS_M
        private set

    // Roof fade (0 = opaque roof, 1 = completely hidden)
    var cryptRoofHide: Float = 0f
        private set
    var storeRoofHide: Float = 0f
        private set

    // Unentered room Fog of War opacity (1 = shrouded, 0 = hero inside / revealed)
    var cryptInteriorFogAlpha: Float = 1f
        private set
    var storeInteriorFogAlpha: Float = 1f
        private set

    // Per-wall cylinder cutaway blends [0 = closed wall, 1 = full cylinder radius open]
    var cryptWallNorthCut: Float = 0f
        private set
    var cryptWallSouthCut: Float = 0f
        private set
    var cryptWallWestCut: Float = 0f
        private set
    var cryptWallEastCut: Float = 0f
        private set

    var storeWallNorthCut: Float = 0f
        private set
    var storeWallSouthCut: Float = 0f
        private set
    var storeWallWestCut: Float = 0f
        private set
    var storeWallEastCut: Float = 0f
        private set

    // Active per-obstacle occluder boxes (up to MAX_ACTIVE_OCCLUDERS) for static batch & individual obstacle cuts
    var activeOccluderCount: Int = 0
        private set
    val activeOccluderRects = FloatArray(MAX_ACTIVE_OCCLUDERS * 4) // (minX, minZ, maxX, maxZ)
    val activeOccluderBlends = FloatArray(MAX_ACTIVE_OCCLUDERS)
    val activeOccluderObsIds = IntArray(MAX_ACTIVE_OCCLUDERS) { -1 }

    // Allocation-free fixed tracker for animated non-building cuttable obstacles
    private val trackedObsId = IntArray(MAX_TRACKED_OBSTACLES) { -1 }
    private val trackedObsBlend = FloatArray(MAX_TRACKED_OBSTACLES)
    private val trackedObsMinX = FloatArray(MAX_TRACKED_OBSTACLES)
    private val trackedObsMinZ = FloatArray(MAX_TRACKED_OBSTACLES)
    private val trackedObsMaxX = FloatArray(MAX_TRACKED_OBSTACLES)
    private val trackedObsMaxZ = FloatArray(MAX_TRACKED_OBSTACLES)
    private val trackedObsSeen = BooleanArray(MAX_TRACKED_OBSTACLES)

    // Pre-allocated scratch for 5 hero sample points (x, y, z)
    private val heroPtsX = FloatArray(5)
    private val heroPtsY = FloatArray(5)
    private val heroPtsZ = FloatArray(5)

    fun reset() {
        insideCrypt = false
        insideStorehouse = false
        activeConeHeroRadiusM = Level1Config.CUT_CONE_HERO_RADIUS_M
        activeConeScreenRadiusM = Level1Config.CUT_CONE_SCREEN_RADIUS_M
        cryptRoofHide = 0f
        storeRoofHide = 0f
        cryptInteriorFogAlpha = 1f
        storeInteriorFogAlpha = 1f
        cryptWallNorthCut = 0f
        cryptWallSouthCut = 0f
        cryptWallWestCut = 0f
        cryptWallEastCut = 0f
        storeWallNorthCut = 0f
        storeWallSouthCut = 0f
        storeWallWestCut = 0f
        storeWallEastCut = 0f
        activeOccluderCount = 0
        for (i in 0 until MAX_TRACKED_OBSTACLES) {
            trackedObsId[i] = -1
            trackedObsBlend[i] = 0f
            trackedObsSeen[i] = false
        }
    }

    fun update(
        l1: Level1Data,
        obstacles: List<ObstacleSim>,
        camEyeX: Float,
        camEyeY: Float,
        camEyeZ: Float,
        heroX: Float,
        heroZ: Float,
        dt: Float,
        cutEnabled: Boolean = true,
        cutConeHeroRadiusM: Float = Level1Config.CUT_CONE_HERO_RADIUS_M,
        cutConeScreenRadiusM: Float = Level1Config.CUT_CONE_SCREEN_RADIUS_M,
        cutConeInsideScale: Float = Level1Config.CUT_CONE_INSIDE_SCALE,
        cutFadeSec: Float = Level1Config.CUT_FADE_SEC,
        roofFadeSec: Float = Level1Config.ROOF_FADE_SEC,
        heroMarginM: Float = Level1Config.CUT_HERO_MARGIN_M,
        heroFloorYOverride: Float = Float.NaN
    ) {
        val floorY = if (heroFloorYOverride.isFinite()) heroFloorYOverride else computeHeroFloorY(l1, heroX, heroZ)
        heroFloorY = floorY
        val stepDt = dt.coerceAtLeast(0f)

        var cryptGateAlive = true
        var storeDoorAlive = true
        for (i in obstacles.indices) {
            val o = obstacles[i]
            when (o.kind) {
                ObstacleKind.CRYPT_GATE -> cryptGateAlive = o.alive
                ObstacleKind.STOREHOUSE_DOOR -> storeDoorAlive = o.alive
                else -> Unit
            }
        }

        val c = l1.crypt
        val s = l1.storehouse
        val cDoorHalf = c.stairWidth * 0.5f + 0.1f
        val sDoorHalf = 0.52f
        insideCrypt = isHeroInsideBuilding(
            heroX, heroZ, c.minX, c.minY, c.maxX, c.maxY,
            c.doorX, cDoorHalf, c.doorFacingDirY, doorBroken = !cryptGateAlive
        )
        insideStorehouse = isHeroInsideBuilding(
            heroX, heroZ, s.minX, s.minY, s.maxX, s.maxY,
            s.doorX, sDoorHalf, s.doorFacingDirY, doorBroken = !storeDoorAlive
        )

        val insideMult = if (insideBuilding) cutConeInsideScale.coerceAtLeast(1f) else 1f
        val targetHeroRad = cutConeHeroRadiusM * insideMult
        val targetScreenRad = cutConeScreenRadiusM * insideMult
        activeConeHeroRadiusM = stepValueToward(activeConeHeroRadiusM, targetHeroRad, stepDt, roofFadeSec)
        activeConeScreenRadiusM = stepValueToward(activeConeScreenRadiusM, targetScreenRad, stepDt, roofFadeSec)

        cryptInteriorFogAlpha = stepToward(cryptInteriorFogAlpha, if (insideCrypt) 0f else 1f, stepDt, roofFadeSec)
        storeInteriorFogAlpha = stepToward(storeInteriorFogAlpha, if (insideStorehouse) 0f else 1f, stepDt, roofFadeSec)

        // Prepare hero silhouette sample points safely inside physical hero collision radius
        val safeMargin = heroMarginM.coerceIn(0f, MAX_SAFE_HERO_MARGIN_M)
        buildHeroSamplePoints(camEyeX, camEyeZ, heroX, floorY, heroZ, safeMargin)

        // Crypt wall AABBs matching MeshBuilder.kt (wt = 0.52 -> half = 0.26)
        val cHalf = 0.26f
        val cBaseY = c.floorZ - 0.85f
        val cTopY = c.floorZ + c.wallHeight
        val cRoofOcc = insideCrypt || doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            c.minX - 0.50f, cTopY - 0.05f, c.minY - 0.50f,
            c.maxX + 0.50f, cTopY + 1.35f, c.maxY + 0.50f
        )
        val cNorthOcc = !insideCrypt && doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            c.minX - cHalf, cBaseY, c.minY - cHalf,
            c.maxX + cHalf, cTopY, c.minY + cHalf
        )
        val cSouthOcc = insideCrypt || doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            c.minX - cHalf, cBaseY, c.maxY - cHalf,
            c.maxX + cHalf, cTopY, c.maxY + cHalf
        )
        val cWestOcc = !insideCrypt && doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            c.minX - cHalf, cBaseY, c.minY - cHalf,
            c.minX + cHalf, cTopY, c.maxY + cHalf
        )
        val cEastOcc = insideCrypt || doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            c.maxX - cHalf, cBaseY, c.minY - cHalf,
            c.maxX + cHalf, cTopY, c.maxY + cHalf
        )

        cryptRoofHide = stepToward(cryptRoofHide, if (cutEnabled && cRoofOcc) 1f else 0f, stepDt, roofFadeSec)
        cryptWallNorthCut = stepToward(cryptWallNorthCut, if (cutEnabled && cNorthOcc) 1f else 0f, stepDt, cutFadeSec)
        cryptWallSouthCut = stepToward(cryptWallSouthCut, if (cutEnabled && cSouthOcc) 1f else 0f, stepDt, cutFadeSec)
        cryptWallWestCut = stepToward(cryptWallWestCut, if (cutEnabled && cWestOcc) 1f else 0f, stepDt, cutFadeSec)
        cryptWallEastCut = stepToward(cryptWallEastCut, if (cutEnabled && cEastOcc) 1f else 0f, stepDt, cutFadeSec)

        // Storehouse wall AABBs matching MeshBuilder.kt (wt = 0.44 -> half = 0.22)
        val sHalf = 0.22f
        val sBaseY = s.floorZ - 0.80f
        val sTopY = s.floorZ + s.wallHeight
        val sRoofOcc = insideStorehouse || doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            s.minX - 0.42f, sTopY - 0.05f, s.minY - 0.42f,
            s.maxX + 0.42f, sTopY + 1.05f, s.maxY + 0.42f
        )
        val sNorthOcc = !insideStorehouse && doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            s.minX - sHalf, sBaseY, s.minY - sHalf,
            s.maxX + sHalf, sTopY, s.minY + sHalf
        )
        val sSouthOcc = insideStorehouse || doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            s.minX - sHalf, sBaseY, s.maxY - sHalf,
            s.maxX + sHalf, sTopY, s.maxY + sHalf
        )
        val sWestOcc = !insideStorehouse && doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            s.minX - sHalf, sBaseY, s.minY - sHalf,
            s.minX + sHalf, sTopY, s.maxY + sHalf
        )
        val sEastOcc = insideStorehouse || doesSampleSetOccludeAabb(
            camEyeX, camEyeY, camEyeZ,
            s.maxX - sHalf, sBaseY, s.minY - sHalf,
            s.maxX + sHalf, sTopY, s.maxY + sHalf
        )

        storeRoofHide = stepToward(storeRoofHide, if (cutEnabled && sRoofOcc) 1f else 0f, stepDt, roofFadeSec)
        storeWallNorthCut = stepToward(storeWallNorthCut, if (cutEnabled && sNorthOcc) 1f else 0f, stepDt, cutFadeSec)
        storeWallSouthCut = stepToward(storeWallSouthCut, if (cutEnabled && sSouthOcc) 1f else 0f, stepDt, cutFadeSec)
        storeWallWestCut = stepToward(storeWallWestCut, if (cutEnabled && sWestOcc) 1f else 0f, stepDt, cutFadeSec)
        storeWallEastCut = stepToward(storeWallEastCut, if (cutEnabled && sEastOcc) 1f else 0f, stepDt, cutFadeSec)

        // Update individual cuttable architectural obstacles (pillars, gates, doors, perimeter iron fences)
        for (ti in 0 until MAX_TRACKED_OBSTACLES) {
            trackedObsSeen[ti] = false
        }

        if (cutEnabled) {
            val scanRangeSq = OBSTACLE_OCCLUSION_SCAN_RADIUS_M * OBSTACLE_OCCLUSION_SCAN_RADIUS_M
            for (i in obstacles.indices) {
                val o = obstacles[i]
                if (!isCuttableObstacle(o)) continue
                val dx = o.x - heroX
                val dz = o.z - heroZ
                if (dx * dx + dz * dz > scanRangeSq) continue

                val gY = when {
                    o.kind == ObstacleKind.CRYPT_GATE -> c.floorZ
                    o.kind == ObstacleKind.STOREHOUSE_DOOR -> s.floorZ
                    else -> l1.terrainZ(o.x, o.z)
                }
                val topH = when (o.kind) {
                    ObstacleKind.ENTRANCE_IRON_GATE -> o.height + 0.65f
                    ObstacleKind.BRICK_PILLAR -> o.height + 0.25f
                    else -> o.height
                }
                val padXZ = 0.08f
                val minX = o.x - o.halfW - padXZ
                val maxX = o.x + o.halfW + padXZ
                val minZ = o.z - o.halfD - padXZ
                val maxZ = o.z + o.halfD + padXZ

                val forceDoorCut = (o.kind == ObstacleKind.CRYPT_GATE && insideCrypt) ||
                    (o.kind == ObstacleKind.STOREHOUSE_DOOR && insideStorehouse)
                val occluded = forceDoorCut || doesSampleSetOccludeAabb(
                    camEyeX, camEyeY, camEyeZ,
                    minX, gY - 0.1f, minZ,
                    maxX, gY + topH, maxZ
                )
                if (!occluded) continue

                val slot = findOrAllocTrackedSlot(o.id)
                if (slot >= 0) {
                    trackedObsSeen[slot] = true
                    trackedObsMinX[slot] = minX - 0.12f
                    trackedObsMinZ[slot] = minZ - 0.12f
                    trackedObsMaxX[slot] = maxX + 0.12f
                    trackedObsMaxZ[slot] = maxZ + 0.12f
                    trackedObsBlend[slot] = stepToward(trackedObsBlend[slot], 1f, stepDt, cutFadeSec)
                }
            }
        }

        // Decay & compact tracked obstacles and export up to MAX_ACTIVE_OCCLUDERS
        activeOccluderCount = 0
        for (ti in 0 until MAX_TRACKED_OBSTACLES) {
            if (trackedObsId[ti] < 0) continue
            if (!trackedObsSeen[ti]) {
                val next = stepToward(trackedObsBlend[ti], 0f, stepDt, cutFadeSec)
                trackedObsBlend[ti] = next
                if (next <= 0.001f) {
                    trackedObsId[ti] = -1
                    trackedObsBlend[ti] = 0f
                    continue
                }
            }
            if (trackedObsBlend[ti] > 0.005f && activeOccluderCount < MAX_ACTIVE_OCCLUDERS) {
                val idx = activeOccluderCount++
                val base = idx * 4
                activeOccluderRects[base] = trackedObsMinX[ti]
                activeOccluderRects[base + 1] = trackedObsMinZ[ti]
                activeOccluderRects[base + 2] = trackedObsMaxX[ti]
                activeOccluderRects[base + 3] = trackedObsMaxZ[ti]
                activeOccluderBlends[idx] = trackedObsBlend[ti]
                activeOccluderObsIds[idx] = trackedObsId[ti]
            }
        }
    }

    /** Returns active cylinder cut blend in `[0..1]` for an individual obstacle id, or `0f` if untouched. */
    fun blendForObstacle(obstacleId: Int): Float {
        for (i in 0 until activeOccluderCount) {
            if (activeOccluderObsIds[i] == obstacleId) return activeOccluderBlends[i]
        }
        return 0f
    }

    private fun findOrAllocTrackedSlot(id: Int): Int {
        var free = -1
        for (i in 0 until MAX_TRACKED_OBSTACLES) {
            if (trackedObsId[i] == id) return i
            if (free < 0 && trackedObsId[i] < 0) free = i
        }
        if (free >= 0) {
            trackedObsId[free] = id
            trackedObsBlend[free] = 0f
        }
        return free
    }

    private fun buildHeroSamplePoints(
        camEyeX: Float,
        camEyeZ: Float,
        heroX: Float,
        floorY: Float,
        heroZ: Float,
        marginM: Float
    ) {
        // 0: feet, 1: torso, 2: head
        heroPtsX[0] = heroX; heroPtsY[0] = floorY + 0.14f; heroPtsZ[0] = heroZ
        heroPtsX[1] = heroX; heroPtsY[1] = floorY + 0.92f; heroPtsZ[1] = heroZ
        heroPtsX[2] = heroX; heroPtsY[2] = floorY + 1.66f; heroPtsZ[2] = heroZ

        // 3, 4: left/right shoulder perpendicular to horizontal camera view ray (guaranteed within physical hero radius)
        val vx = heroX - camEyeX
        val vz = heroZ - camEyeZ
        val len = sqrt(vx * vx + vz * vz).coerceAtLeast(0.001f)
        val perpX = (-vz / len) * marginM
        val perpZ = (vx / len) * marginM
        heroPtsX[3] = heroX + perpX; heroPtsY[3] = floorY + 1.05f; heroPtsZ[3] = heroZ + perpZ
        heroPtsX[4] = heroX - perpX; heroPtsY[4] = floorY + 1.05f; heroPtsZ[4] = heroZ - perpZ
    }

    private fun doesSampleSetOccludeAabb(
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float
    ): Boolean {
        for (i in 0 until 5) {
            if (segmentIntersectsAabb(
                    camEyeX, camEyeY, camEyeZ,
                    heroPtsX[i], heroPtsY[i], heroPtsZ[i],
                    minX, minY, minZ, maxX, maxY, maxZ
                )
            ) {
                return true
            }
        }
        return false
    }

    companion object {
        const val HERO_MODEL_HEIGHT = 1.73f
        const val HERO_FEET_OFFSET_Y = 0.14f
        const val MAX_ACTIVE_OCCLUDERS = 4
        const val MAX_TRACKED_OBSTACLES = 16
        const val OBSTACLE_OCCLUSION_SCAN_RADIUS_M = 8.5f
        const val MAX_SAFE_HERO_MARGIN_M = 0.34f
        const val MIN_SPAN_M = 0.001f

        fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val safeEdge1 = if (edge1 <= edge0) edge0 + MIN_SPAN_M else edge1
            val t = ((x - edge0) / (safeEdge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun stepToward(current: Float, target: Float, dt: Float, durationSec: Float): Float {
            if (durationSec <= 0.001f) return target
            val delta = dt / durationSec
            return if (target > current) {
                (current + delta).coerceAtMost(target)
            } else {
                (current - delta).coerceAtLeast(target)
            }
        }

        fun stepValueToward(current: Float, target: Float, dt: Float, durationSec: Float): Float {
            if (durationSec <= 0.001f) return target
            val maxStep = abs(target - current).coerceAtLeast(1.0f) * (dt / durationSec)
            return if (target > current) {
                (current + maxStep).coerceAtMost(target)
            } else {
                (current - maxStep).coerceAtLeast(target)
            }
        }

        /**
         * Pure-Kotlin mirror of fragment truncated cone cut eligibility & distance calculation.
         * The cone has radius [screenRadiusM] near `cam` (`t = 0`) and narrows to [heroRadiusM] at
         * `target` (`t = 1`, hero feet). Returns `true` ONLY when point `(px, py, pz)` lies inside
         * the truncated cone strictly between `cam` and `target - behindGuardM`.
         */
        fun isPointInsideConeCut(
            px: Float, py: Float, pz: Float,
            camX: Float, camY: Float, camZ: Float,
            tgtX: Float, tgtY: Float, tgtZ: Float,
            heroRadiusM: Float,
            screenRadiusM: Float,
            blend: Float,
            behindGuardM: Float
        ): Boolean {
            if (blend <= 0.002f || (heroRadiusM <= 0.01f && screenRadiusM <= 0.01f)) return false
            val rx = tgtX - camX
            val ry = tgtY - camY
            val rz = tgtZ - camZ
            val segLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(0.001f)
            val dx = rx / segLen; val dy = ry / segLen; val dz = rz / segLen
            val vx = px - camX; val vy = py - camY; val vz = pz - camZ
            val proj = vx * dx + vy * dy + vz * dz
            val maxProj = segLen - behindGuardM
            if (proj < 0.25f || proj > maxProj) return false
            val perpX = vx - dx * proj
            val perpY = vy - dy * proj
            val perpZ = vz - dz * proj
            val dist = sqrt(perpX * perpX + perpY * perpY + perpZ * perpZ)
            val tAlong = (proj / segLen).coerceIn(0f, 1f)
            val coneR = screenRadiusM + (heroRadiusM - screenRadiusM) * tAlong
            val activeR = coneR * smoothstep(0f, 1f, blend.coerceIn(0f, 1f))
            return dist < activeR
        }

        /**
         * Exact 3D slab test checking if the line segment `[camEye -> target]` enters the AABB
         * strictly before reaching `target` (`tEnter in [0.005, 0.985]`).
         * Guarantees objects *beyond* the target (e.g. non-occluding wall in front of hero) never trigger!
         */
        fun segmentIntersectsAabb(
            sx: Float, sy: Float, sz: Float,
            ex: Float, ey: Float, ez: Float,
            minX: Float, minY: Float, minZ: Float,
            maxX: Float, maxY: Float, maxZ: Float
        ): Boolean {
            var tMin = 0.0f
            var tMax = 0.985f

            val dx = ex - sx
            if (abs(dx) < 1e-6f) {
                if (sx < minX || sx > maxX) return false
            } else {
                val inv = 1f / dx
                var t1 = (minX - sx) * inv
                var t2 = (maxX - sx) * inv
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) return false
            }

            val dy = ey - sy
            if (abs(dy) < 1e-6f) {
                if (sy < minY || sy > maxY) return false
            } else {
                val inv = 1f / dy
                var t1 = (minY - sy) * inv
                var t2 = (maxY - sy) * inv
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) return false
            }

            val dz = ez - sz
            if (abs(dz) < 1e-6f) {
                if (sz < minZ || sz > maxZ) return false
            } else {
                val inv = 1f / dz
                var t1 = (minZ - sz) * inv
                var t2 = (maxZ - sz) * inv
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) return false
            }

            return tMax >= max(tMin, 0.005f) && tMin < 0.985f
        }

        /**
         * Strict interior check: true ONLY when the hero is physically inside the walls
         * OR stepping right across the open doorway threshold (when [doorBroken] is true).
         * Pressing against outside exterior walls NEVER marks the hero inside.
         */
        fun isHeroInsideBuilding(
            heroX: Float,
            heroZ: Float,
            minX: Float,
            minZ: Float,
            maxX: Float,
            maxZ: Float,
            doorX: Float,
            doorHalf: Float,
            doorFacingDirY: Int,
            doorBroken: Boolean
        ): Boolean {
            if (heroX in (minX + 0.05f)..(maxX - 0.05f) &&
                heroZ in (minZ + 0.05f)..(maxZ - 0.05f)
            ) {
                return true
            }
            if (!doorBroken) return false
            if (abs(heroX - doorX) > doorHalf) return false
            return if (doorFacingDirY > 0) {
                heroZ in (maxZ - 0.15f)..(maxZ + 0.42f)
            } else {
                heroZ in (minZ - 0.42f)..(minZ + 0.15f)
            }
        }

        fun computeHeroFloorY(l1: Level1Data, heroX: Float, heroZ: Float): Float {
            val c = l1.crypt
            if (heroX in c.minX..c.maxX && heroZ in c.minY..c.maxY) {
                return c.floorZ
            }
            val s = l1.storehouse
            if (heroX in s.minX..s.maxX && heroZ in s.minY..s.maxY) {
                return s.floorZ
            }
            return l1.terrainZ(heroX, heroZ)
        }

        /** Architectural obstacles taller than the hero model that participate in cylinder cutaway (NEVER trees). */
        fun isCuttableObstacle(o: ObstacleSim): Boolean = when (o.kind) {
            ObstacleKind.CRYPT_GATE,
            ObstacleKind.STOREHOUSE_DOOR -> o.alive
            ObstacleKind.BRICK_PILLAR,
            ObstacleKind.ENTRANCE_IRON_GATE -> true
            ObstacleKind.IRON_FENCE -> o.gridX < 0
            else -> false
        }
    }
}
