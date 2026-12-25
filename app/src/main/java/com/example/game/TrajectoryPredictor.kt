package com.example.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/** Runtime selectable hero locomotion architecture. */
enum class LocomotionMode(val titleRu: String) {
    STEP_BASED("Пошаговая (старая)"),
    MOTION_MATCHING("Motion Matching (траектория)")
}

/**
 * Character-local & world-space trajectory query passed to MotionMatcher every tick.
 * All coordinates in meters; character-local +Z is hero forward, +X is hero right/shield side.
 */
class TrajectoryQuery {
    // Character-local velocity at t = 0
    var localVelX: Float = 0f
    var localVelZ: Float = 0f
    var speedMps: Float = 0f
    var desiredSpeedMps: Float = 0f

    // Predicted character-local root offsets (meters) at +0.20s, +0.40s, +0.60s
    var trajPos20X: Float = 0f
    var trajPos20Z: Float = 0f
    var trajPos40X: Float = 0f
    var trajPos40Z: Float = 0f
    var trajPos60X: Float = 0f
    var trajPos60Z: Float = 0f

    // Predicted character-local facing unit vectors at +0.20s, +0.40s, +0.60s
    var trajDir20X: Float = 0f
    var trajDir20Z: Float = 1f
    var trajDir40X: Float = 0f
    var trajDir40Z: Float = 1f
    var trajDir60X: Float = 0f
    var trajDir60Z: Float = 1f

    // Curvature, pivot & contextual flags
    var curvatureDeg: Float = 0f
    var pivotScore: Float = 0f
    var yawRateRadSec: Float = 0f
    var wantsMove: Boolean = false
    var isCombatShuffle: Boolean = false
    var onStairs: Boolean = false
    var stairClimbDir: Float = 0f

    // Vertical lookahead (stairs, ramps, platforms, cliffs & blocking ledges along predicted path)
    var currentY: Float = 0f
    var upcomingDeltaY: Float = 0f
    var upcomingSlopeDeg: Float = 0f
    var upcomingOnStairs: Boolean = false
    var upcomingStairClimbDir: Float = 0f
    var verticalBlockedDistM: Float = 0f
    var isVerticallyBlocked: Boolean = false

    // World-space trajectory spline points for GL debug visualization (0 = past, .., hero, .., +0.60s)
    val worldPastX = FloatArray(HISTORY_SAMPLES)
    val worldPastY = FloatArray(HISTORY_SAMPLES)
    val worldPastZ = FloatArray(HISTORY_SAMPLES)
    var pastCount: Int = 0

    // 6 future world-space sample points at +0.10s, +0.20s, +0.30s, +0.40s, +0.50s, +0.60s
    val worldFutureX = FloatArray(FUTURE_SAMPLES)
    val worldFutureY = FloatArray(FUTURE_SAMPLES)
    val worldFutureZ = FloatArray(FUTURE_SAMPLES)
    val worldFutureDirX = FloatArray(FUTURE_SAMPLES)
    val worldFutureDirZ = FloatArray(FUTURE_SAMPLES)
    val worldFutureBlocked = BooleanArray(FUTURE_SAMPLES)

    companion object {
        const val HISTORY_SAMPLES = 6
        const val FUTURE_SAMPLES = 6
    }
}

/**
 * Unreal-inspired spring-damped Trajectory Predictor + Root History buffer.
 * Generates smooth, continuously differentiable root displacement and future trajectory arcs
 * from analog joystick input without resetting state between gait transitions.
 */
class TrajectoryPredictor {
    var velX: Float = 0f
        private set
    var velZ: Float = 0f
        private set
    var yawVelRadSec: Float = 0f
        private set
    var bankingRollDeg: Float = 0f
        private set

    private val histX = FloatArray(TrajectoryQuery.HISTORY_SAMPLES)
    private val histY = FloatArray(TrajectoryQuery.HISTORY_SAMPLES)
    private val histZ = FloatArray(TrajectoryQuery.HISTORY_SAMPLES)
    private val metaScratch = FloatArray(6)
    private var histTimer: Float = 0f
    private var histHead: Int = 0
    private var histCount: Int = 0

    var outDx: Float = 0f
        private set
    var outDz: Float = 0f
        private set
    var outYaw: Float = 0f
        private set
    var outSpeedMps: Float = 0f
        private set

    val query = TrajectoryQuery()

    fun reset(x: Float, z: Float, yaw: Float, y: Float = 0f) {
        velX = 0f
        velZ = 0f
        yawVelRadSec = 0f
        bankingRollDeg = 0f
        outDx = 0f
        outDz = 0f
        outYaw = yaw
        outSpeedMps = 0f
        histTimer = 0f
        histHead = 0
        histCount = 0
        for (i in 0 until TrajectoryQuery.HISTORY_SAMPLES) {
            histX[i] = x
            histY[i] = y
            histZ[i] = z
        }
        fillIdleQuery(x, z, yaw, y)
    }

    private fun fillIdleQuery(x: Float, z: Float, yaw: Float, y: Float = 0f) {
        query.localVelX = 0f
        query.localVelZ = 0f
        query.speedMps = 0f
        query.desiredSpeedMps = 0f
        query.trajPos20X = 0f; query.trajPos20Z = 0f
        query.trajPos40X = 0f; query.trajPos40Z = 0f
        query.trajPos60X = 0f; query.trajPos60Z = 0f
        query.trajDir20X = 0f; query.trajDir20Z = 1f
        query.trajDir40X = 0f; query.trajDir40Z = 1f
        query.trajDir60X = 0f; query.trajDir60Z = 1f
        query.curvatureDeg = 0f
        query.pivotScore = 0f
        query.yawRateRadSec = 0f
        query.wantsMove = false
        query.currentY = y
        query.upcomingDeltaY = 0f
        query.upcomingSlopeDeg = 0f
        query.upcomingOnStairs = false
        query.upcomingStairClimbDir = 0f
        query.verticalBlockedDistM = 0f
        query.isVerticallyBlocked = false
        query.pastCount = 0
        val fx = sin(yaw)
        val fz = cos(yaw)
        for (i in 0 until TrajectoryQuery.FUTURE_SAMPLES) {
            query.worldFutureX[i] = x
            query.worldFutureY[i] = y
            query.worldFutureZ[i] = z
            query.worldFutureDirX[i] = fx
            query.worldFutureDirZ[i] = fz
            query.worldFutureBlocked[i] = false
        }
    }

    /**
     * Advances desired root velocity, facing yaw, and updates the predicted future trajectory spline.
     * Writes world displacement `(outDx, outDz)`, `outYaw`, and `outSpeedMps` with zero heap allocations.
     */
    fun step(
        heroX: Float,
        heroZ: Float,
        heroYaw: Float,
        desiredDirX: Float,
        desiredDirZ: Float,
        hasMoveInput: Boolean,
        targetSpeedMps: Float,
        accelMps2: Float,
        decelMps2: Float,
        turnRateDegSec: Float,
        bankLeanScale: Float,
        isCombatShuffle: Boolean,
        autoAimActive: Boolean,
        onStairs: Boolean,
        stairClimbDir: Float,
        dtRaw: Float,
        horizonSec: Float = 0.60f,
        velDampRate: Float = 2.4f,
        yawSmoothRate: Float = 14.0f,
        pivotDotThreshold: Float = -0.35f,
        pivotTurnBoost: Float = 0.40f,
        bankMaxDeg: Float = 8.5f,
        bankSmoothRate: Float = 10.0f,
        coastYawScale: Float = 0.40f,
        floor: DungeonFloor? = null,
        heroY: Float = 0f,
        heroRadius: Float = 0.34f,
        maxStepUpHeightM: Float = 0.25f,
        maxWalkableSlopeDeg: Float = 24f,
        stairSnapDistM: Float = 0.41f,
        verticalCheckEnabled: Boolean = true
    ) {
        val dt = dtRaw.coerceIn(0.0005f, 0.05f)
        val desiredVx = if (hasMoveInput) desiredDirX * targetSpeedMps else 0f
        val desiredVz = if (hasMoveInput) desiredDirZ * targetSpeedMps else 0f

        val curSpeed = hypot(velX, velZ)
        val dotInput = if (hasMoveInput && curSpeed > 0.25f) {
            (velX * desiredDirX + velZ * desiredDirZ) / curSpeed
        } else {
            1f
        }
        val pivotThresh = pivotDotThreshold.coerceIn(-0.90f, -0.05f)
        val pivotDenom = (1f + pivotThresh).coerceAtLeast(0.10f)
        val pivotFactor = if (hasMoveInput && curSpeed > 0.65f && dotInput < pivotThresh) {
            ((pivotThresh - dotInput) / pivotDenom).coerceIn(0f, 1f)
        } else {
            0f
        }

        // Smooth acceleration, brisk braking on stick release, and snappy pivot reversal
        val rate = when {
            !hasMoveInput -> decelMps2
            pivotFactor > 0.1f -> decelMps2 + (accelMps2 * 0.55f) * pivotFactor
            else -> accelMps2
        }.coerceAtLeast(1.5f)

        // Critically damped exponential blend toward desired velocity for C1 smooth speed curves
        val dampMul = velDampRate.coerceIn(0.8f, 6.0f)
        val alphaVel = (1f - exp(-(rate / maxOf(targetSpeedMps, 1.8f) * dampMul) * dt)).coerceIn(0f, 1f)
        val dvx = desiredVx - velX
        val dvz = desiredVz - velZ
        val dLen = hypot(dvx, dvz)
        val maxLinearStep = rate * dt
        if (dLen <= maxLinearStep) {
            velX += dvx * alphaVel.coerceAtLeast(0.55f)
            velZ += dvz * alphaVel.coerceAtLeast(0.55f)
            if (!hasMoveInput && hypot(velX, velZ) < 0.03f) {
                velX = 0f
                velZ = 0f
            }
        } else {
            velX += (dvx / dLen) * maxLinearStep
            velZ += (dvz / dLen) * maxLinearStep
        }

        val speedAfter = hypot(velX, velZ)
        val dx = velX * dt
        val dz = velZ * dt

        // Turn facing yaw smoothly toward desired input (faster when pivoting, bypassed during auto-aim or locked shuffle)
        var nextYaw = heroYaw
        val turnRateRad = turnRateDegSec.coerceIn(180f, 1440f) * (PI.toFloat() / 180f)
        val yawRateSmooth = yawSmoothRate.coerceIn(4f, 30f)
        if (!autoAimActive && hasMoveInput) {
            val goalYaw = atan2(desiredDirX, desiredDirZ)
            val err = normalizeAngle(goalYaw - heroYaw)
            // Scale yaw speed up gently during sharp 180 pivots
            val pivotBoost = 1f + pivotFactor * pivotTurnBoost.coerceIn(0f, 1.5f)
            val maxYawStep = turnRateRad * pivotBoost * dt
            val stepYaw = if (abs(err) <= maxYawStep) err else (if (err > 0f) maxYawStep else -maxYawStep)
            nextYaw = normalizeAngle(heroYaw + stepYaw)
            val rawYawRate = stepYaw / dt
            val yawAlpha = (1f - exp(-yawRateSmooth * dt)).coerceIn(0f, 1f)
            yawVelRadSec += (rawYawRate - yawVelRadSec) * yawAlpha
        } else {
            val yawAlpha = (1f - exp(-(yawRateSmooth + 2f) * dt)).coerceIn(0f, 1f)
            yawVelRadSec *= (1f - yawAlpha)
        }

        // Physical banking roll: restrained athletic lean into turns proportionally to v * yawRate
        val safeBankMax = bankMaxDeg.coerceIn(0f, 20f)
        val targetBankDeg = if (!isCombatShuffle && speedAfter > 0.4f && safeBankMax > 0.05f) {
            val rawBank = -(speedAfter * yawVelRadSec) * 1.45f * bankLeanScale
            rawBank.coerceIn(-safeBankMax, safeBankMax)
        } else {
            0f
        }
        val bankAlpha = (1f - exp(-bankSmoothRate.coerceIn(2f, 24f) * dt)).coerceIn(0f, 1f)
        bankingRollDeg += (targetBankDeg - bankingRollDeg) * bankAlpha

        // Record past trail at 10 Hz (-0.60s .. 0.00s)
        histTimer += dt
        if (histTimer >= 0.10f) {
            histTimer -= 0.10f
            histX[histHead] = heroX + dx
            histY[histHead] = heroY
            histZ[histHead] = heroZ + dz
            histHead = (histHead + 1) % TrajectoryQuery.HISTORY_SAMPLES
            if (histCount < TrajectoryQuery.HISTORY_SAMPLES) histCount++
        }

        // Build TrajectoryQuery in current hero-local frame (+Z forward, +X right) with vertical terrain perception
        buildTrajectoryQuery(
            originX = heroX + dx,
            originY = heroY,
            originZ = heroZ + dz,
            originYaw = nextYaw,
            desiredVx = desiredVx,
            desiredVz = desiredVz,
            desiredDirX = desiredDirX,
            desiredDirZ = desiredDirZ,
            hasMoveInput = hasMoveInput,
            targetSpeedMps = targetSpeedMps,
            rate = rate,
            turnRateRad = turnRateRad,
            pivotFactor = pivotFactor,
            isCombatShuffle = isCombatShuffle,
            onStairs = onStairs,
            stairClimbDir = stairClimbDir,
            horizonSec = horizonSec.coerceIn(0.30f, 1.00f),
            coastYawScale = coastYawScale.coerceIn(0f, 1.0f),
            floor = if (verticalCheckEnabled) floor else null,
            heroRadius = heroRadius,
            maxStepUpHeightM = maxStepUpHeightM.coerceIn(0.05f, 0.90f),
            maxWalkableSlopeDeg = maxWalkableSlopeDeg.coerceIn(10f, 75f),
            stairSnapDistM = stairSnapDistM.coerceIn(0.05f, 0.90f)
        )

        outDx = dx
        outDz = dz
        outYaw = nextYaw
        outSpeedMps = speedAfter
    }

    /**
     * Reconciles predicted velocity with actual wall-slid displacement after collision resolution
     * so hitting walls does not fight animations or emit false speed-jump warnings.
     */
    fun onPostMoveCollision(
        actualDx: Float,
        actualDz: Float,
        dtRaw: Float,
        touchingWall: Boolean,
        wallVelBlend: Float = 0.65f
    ) {
        val dt = dtRaw.coerceIn(0.0005f, 0.05f)
        if (!touchingWall) return
        val actualVx = actualDx / dt
        val actualVz = actualDz / dt
        val blend = wallVelBlend.coerceIn(0f, 1.0f)
        velX = velX * (1f - blend) + actualVx * blend
        velZ = velZ * (1f - blend) + actualVz * blend
    }

    private fun buildTrajectoryQuery(
        originX: Float,
        originY: Float,
        originZ: Float,
        originYaw: Float,
        desiredVx: Float,
        desiredVz: Float,
        desiredDirX: Float,
        desiredDirZ: Float,
        hasMoveInput: Boolean,
        targetSpeedMps: Float,
        rate: Float,
        turnRateRad: Float,
        pivotFactor: Float,
        isCombatShuffle: Boolean,
        onStairs: Boolean,
        stairClimbDir: Float,
        horizonSec: Float,
        coastYawScale: Float,
        floor: DungeonFloor?,
        heroRadius: Float,
        maxStepUpHeightM: Float,
        maxWalkableSlopeDeg: Float,
        stairSnapDistM: Float
    ) {
        val fwdX = sin(originYaw)
        val fwdZ = cos(originYaw)
        val rightX = cos(originYaw)
        val rightZ = -sin(originYaw)

        query.localVelX = velX * rightX + velZ * rightZ
        query.localVelZ = velX * fwdX + velZ * fwdZ
        query.speedMps = hypot(velX, velZ)
        query.desiredSpeedMps = if (hasMoveInput) targetSpeedMps else 0f
        query.pivotScore = pivotFactor
        query.yawRateRadSec = yawVelRadSec
        query.wantsMove = hasMoveInput
        query.isCombatShuffle = isCombatShuffle
        query.onStairs = onStairs
        query.stairClimbDir = stairClimbDir
        query.currentY = originY
        query.upcomingDeltaY = 0f
        query.upcomingSlopeDeg = 0f
        query.upcomingOnStairs = onStairs
        query.upcomingStairClimbDir = stairClimbDir
        query.verticalBlockedDistM = 0f
        query.isVerticallyBlocked = false

        // Export past samples
        query.pastCount = histCount
        if (histCount > 0) {
            val start = if (histCount < TrajectoryQuery.HISTORY_SAMPLES) 0 else histHead
            for (i in 0 until histCount) {
                val idx = (start + i) % TrajectoryQuery.HISTORY_SAMPLES
                query.worldPastX[i] = histX[idx]
                query.worldPastY[i] = histY[idx]
                query.worldPastZ[i] = histZ[idx]
            }
        }

        // Forward-simulate 12 substeps over horizonSec (default 0.60s => 0.05s/substep) with vertical checks
        var px = originX
        var pz = originZ
        var curY = originY
        var pvx = velX
        var pvz = velZ
        var pYaw = originYaw
        var blocked = false
        var distSoFar = 0f
        var maxSlopeSeen = 0f
        var detectedStairsAhead = onStairs
        var detectedStairDir = stairClimbDir
        val subDt = horizonSec / 12f
        val maxSubStep = rate * subDt
        val maxSubYaw = turnRateRad * subDt
        val goalYaw = if (hasMoveInput) atan2(desiredDirX, desiredDirZ) else originYaw
        val probeRad = heroRadius * 0.50f
        val dropLimit = maxOf(stairSnapDistM, 0.52f)

        for (stepIdx in 1..12) {
            val dvx = desiredVx - pvx
            val dvz = desiredVz - pvz
            val dLen = hypot(dvx, dvz)
            if (dLen <= maxSubStep) {
                pvx = desiredVx
                pvz = desiredVz
            } else {
                pvx += (dvx / dLen) * maxSubStep
                pvz += (dvz / dLen) * maxSubStep
            }

            if (hasMoveInput) {
                val err = normalizeAngle(goalYaw - pYaw)
                pYaw = if (abs(err) <= maxSubYaw) goalYaw else normalizeAngle(pYaw + if (err > 0f) maxSubYaw else -maxSubYaw)
            } else if (hypot(pvx, pvz) > 0.15f && coastYawScale > 0.01f) {
                val coastYaw = atan2(pvx, pvz)
                val err = normalizeAngle(coastYaw - pYaw)
                val cStep = maxSubYaw * coastYawScale
                pYaw = if (abs(err) <= cStep) coastYaw else normalizeAngle(pYaw + if (err > 0f) cStep else -cStep)
            }

            if (!blocked) {
                val candX = px + pvx * subDt
                val candZ = pz + pvz * subDt
                val stepLen = hypot(candX - px, candZ - pz)
                if (floor != null) {
                    val sampleY = floor.sampleVerticalAt(candX, candZ, curY, probeRad, maxStepUpHeightM, metaScratch)
                    val isStairPt = metaScratch[0] > 0.5f
                    val slopeDeg = metaScratch[1]
                    val hitHighLedge = metaScratch[2] > 0.5f
                    val dy = sampleY - curY
                    val steepSlope = !isStairPt && slopeDeg > maxWalkableSlopeDeg + 1f
                    val tooHighStep = dy > maxStepUpHeightM + 0.02f
                    val steepDrop = dy < -dropLimit && !isStairPt

                    if (hitHighLedge || tooHighStep || steepSlope || steepDrop) {
                        blocked = true
                        query.isVerticallyBlocked = true
                        query.verticalBlockedDistM = distSoFar
                        if (hitHighLedge) {
                            query.upcomingDeltaY = metaScratch[5] - originY
                        }
                        pvx = 0f
                        pvz = 0f
                    } else {
                        px = candX
                        pz = candZ
                        curY = sampleY
                        distSoFar += stepLen
                        if (slopeDeg > maxSlopeSeen) maxSlopeSeen = slopeDeg
                        // Detect stairs right ahead (within ~0.65m / ~0.35s) for smooth stair anticipation
                        if (isStairPt && stepIdx <= 8 && abs(dy) > 0.01f) {
                            detectedStairsAhead = true
                            detectedStairDir = if (curY >= originY - 0.01f) 1f else -1f
                        } else if (isStairPt && !detectedStairsAhead && stepIdx <= 6) {
                            val stairAlongX = metaScratch[3] > 0.5f
                            val stairSign = metaScratch[4]
                            val moveAlong = if (stairAlongX) pvx * stairSign else pvz * stairSign
                            if (abs(moveAlong) > 0.08f) {
                                detectedStairsAhead = true
                                detectedStairDir = if (moveAlong > 0f) 1f else -1f
                            }
                        }
                    }
                } else {
                    px = candX
                    pz = candZ
                    distSoFar += stepLen
                }
            }

            if (stepIdx % 2 == 0) {
                val fi = stepIdx / 2 - 1
                query.worldFutureX[fi] = px
                query.worldFutureY[fi] = curY
                query.worldFutureZ[fi] = pz
                query.worldFutureDirX[fi] = sin(pYaw)
                query.worldFutureDirZ[fi] = cos(pYaw)
                query.worldFutureBlocked[fi] = blocked
            }

            if (stepIdx == 4 || stepIdx == 8 || stepIdx == 12) {
                val relX = px - originX
                val relZ = pz - originZ
                val locX = relX * rightX + relZ * rightZ
                val locZ = relX * fwdX + relZ * fwdZ
                val dX = sin(pYaw)
                val dZ = cos(pYaw)
                val locDirX = dX * rightX + dZ * rightZ
                val locDirZ = dX * fwdX + dZ * fwdZ
                when (stepIdx) {
                    4 -> {
                        query.trajPos20X = locX; query.trajPos20Z = locZ
                        query.trajDir20X = locDirX; query.trajDir20Z = locDirZ
                    }
                    8 -> {
                        query.trajPos40X = locX; query.trajPos40Z = locZ
                        query.trajDir40X = locDirX; query.trajDir40Z = locDirZ
                    }
                    12 -> {
                        query.trajPos60X = locX; query.trajPos60Z = locZ
                        query.trajDir60X = locDirX; query.trajDir60Z = locDirZ
                    }
                }
            }
        }

        if (!query.isVerticallyBlocked) {
            query.upcomingDeltaY = curY - originY
        }
        query.upcomingSlopeDeg = maxSlopeSeen
        query.upcomingOnStairs = detectedStairsAhead
        query.upcomingStairClimbDir = detectedStairDir

        val curvRad = atan2(query.trajDir40X, query.trajDir40Z)
        query.curvatureDeg = curvRad * (180f / PI.toFloat())
    }

    private fun normalizeAngle(a: Float): Float {
        var r = a
        val twoPi = (2.0 * PI).toFloat()
        while (r > PI.toFloat()) r -= twoPi
        while (r < -PI.toFloat()) r += twoPi
        return r
    }

}
