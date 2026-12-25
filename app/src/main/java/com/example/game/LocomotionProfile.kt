package com.example.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

/** Locomotion phase identifiers for root speed graph telemetry and diagnostics. */
enum class MovePhaseKind(val code: Int, val label: String) {
    IDLE(0, "IDLE"),
    FIRST_STEP(1, "STEP1"),
    STEPPING(2, "STEP"),
    SETTLING(3, "SETTLE"),
    DASH(4, "DASH"),
    JUMP(5, "JUMP");

    companion object {
        fun fromCode(code: Int): MovePhaseKind = when (code) {
            1 -> FIRST_STEP
            2 -> STEPPING
            3 -> SETTLING
            4 -> DASH
            5 -> JUMP
            else -> IDLE
        }
    }
}

/**
 * Pure continuous root velocity/displacement profiles and derived phase timings
 * for step-based walking, 3-phase dash, 3-phase jump, and critically damped smoothing.
 */
object LocomotionProfile {
    const val DEFAULT_STEP_RIPPLE = 0.00f
    const val DEFAULT_STEP_COMMIT_PHASE = 0.50f
    const val DEFAULT_SETTLE_INTERRUPT_PHASE = 0.35f
    const val DEFAULT_STICK_START_THRESHOLD = 0.34f
    const val DEFAULT_STICK_HOLD_THRESHOLD = 0.24f
    const val DEFAULT_STEP_TURN_RATE_DEG = 737f
    const val DEFAULT_MAX_TRAVEL_YAW_DIFF_DEG = 25f
    const val DEFAULT_GAIT_K0_DEG = 3f
    const val DEFAULT_GAIT_K1_DEG = 74f
    const val DEFAULT_GAIT_TOE_LIFT_DEG = 8f
    const val DEFAULT_GAIT_ROOT_BOUNCE_M = 0.046f
    const val DEFAULT_GAIT_ROOT_SWAY_M = 0.010f
    const val DEFAULT_GAIT_PELVIS_YAW_DEG = 16.0f
    const val DEFAULT_GAIT_ARM_SWING_DEG = 19.1f
    const val DEFAULT_POSE_BLEND_SEC = 0.07f
    const val DEFAULT_CAMERA_FOLLOW_TAU_SEC = 0.15f
    const val SPEED_JUMP_LOG_THRESHOLD_MPS = 3.0f
    const val SPEED_LOG_TAG = "GameMove"

    fun computeStepDurationSec(
        baseStepDurationSec: Float,
        baseMoveSpeed: Float,
        effectiveMoveSpeed: Float
    ): Float {
        val denom = effectiveMoveSpeed.coerceAtLeast(0.40f)
        return (baseStepDurationSec * (baseMoveSpeed / denom)).coerceAtLeast(0.06f)
    }

    fun stepVMin(stepLengthM: Float, stepDurationSec: Float, ripple: Float): Float {
        val a = ripple.coerceIn(0f, 0.45f)
        val t = stepDurationSec.coerceAtLeast(0.04f)
        return (1f - a) * stepLengthM / t
    }

    /** First step from rest: travels S/2 over T (for a = 0.25). v(p) = vMin * (2p - p^2). */
    fun firstStepDist(p: Float, stepLengthM: Float, stepDurationSec: Float, ripple: Float): Float {
        val u = p.coerceIn(0f, 1f)
        val vMin = stepVMin(stepLengthM, stepDurationSec, ripple)
        val t = stepDurationSec.coerceAtLeast(0.04f)
        return vMin * t * (u * u - (u * u * u) / 3f)
    }

    fun firstStepVel(p: Float, stepLengthM: Float, stepDurationSec: Float, ripple: Float): Float {
        val u = p.coerceIn(0f, 1f)
        val vMin = stepVMin(stepLengthM, stepDurationSec, ripple)
        return vMin * (2f * u - u * u)
    }

    /** Continuation step (step -> step): travels S over T. v(p) = (S/T) * (1 - a * cos(2*pi*p)). */
    fun contStepDist(p: Float, stepLengthM: Float, ripple: Float): Float {
        val u = p.coerceIn(0f, 1f)
        val a = ripple.coerceIn(0f, 0.45f)
        val twoPi = (2.0 * PI).toFloat()
        return stepLengthM * (u - a * sin(twoPi * u) / twoPi)
    }

    fun contStepVel(p: Float, stepLengthM: Float, stepDurationSec: Float, ripple: Float): Float {
        val u = p.coerceIn(0f, 1f)
        val a = ripple.coerceIn(0f, 0.45f)
        val t = stepDurationSec.coerceAtLeast(0.04f)
        val twoPi = (2.0 * PI).toFloat()
        return (stepLengthM / t) * (1f - a * cos(twoPi * u))
    }

    /** Stopping (SETTLING): travels S/2 (for a = 0.25). s(q) = vMin * T * (q - q^3/3). */
    fun settleDist(q: Float, stepLengthM: Float, refStepDurationSec: Float, ripple: Float): Float {
        val u = q.coerceIn(0f, 1f)
        val vMin = stepVMin(stepLengthM, refStepDurationSec, ripple)
        val t = refStepDurationSec.coerceAtLeast(0.04f)
        return vMin * t * (u - (u * u * u) / 3f)
    }

    fun settleVel(
        q: Float,
        stepLengthM: Float,
        refStepDurationSec: Float,
        settleDurationSec: Float,
        ripple: Float
    ): Float {
        val u = q.coerceIn(0f, 1f)
        val vMin = stepVMin(stepLengthM, refStepDurationSec, ripple)
        val tRef = refStepDurationSec.coerceAtLeast(0.04f)
        val tSettle = settleDurationSec.coerceAtLeast(0.04f)
        return (vMin * (tRef / tSettle)) * (1f - u * u)
    }

    // --- Dash continuous velocity profile: 0 -> vEdge -> vPeak -> vEdge -> 0 ---

    fun dashAvgSpeed(burstDistM: Float, burstSec: Float): Float =
        burstDistM.coerceAtLeast(0.1f) / burstSec.coerceAtLeast(0.04f)

    fun dashEdgeSpeed(burstDistM: Float, burstSec: Float): Float =
        0.8f * dashAvgSpeed(burstDistM, burstSec)

    fun dashPeakSpeed(burstDistM: Float, burstSec: Float): Float {
        val avg = dashAvgSpeed(burstDistM, burstSec)
        val vEdge = 0.8f * avg
        return vEdge + (PI.toFloat() * 0.5f) * (avg - vEdge)
    }

    fun dashPrepDistM(stepLengthM: Float): Float = stepLengthM * 0.5f

    fun dashPrepSec(stepLengthM: Float, burstDistM: Float, burstSec: Float): Float {
        val vEdge = dashEdgeSpeed(burstDistM, burstSec).coerceAtLeast(0.2f)
        return (2f * dashPrepDistM(stepLengthM) / vEdge).coerceAtLeast(0.02f)
    }

    fun dashRecoveryDistM(stepLengthM: Float): Float = stepLengthM

    fun dashRecoverySec(stepLengthM: Float, burstDistM: Float, burstSec: Float): Float {
        val vEdge = dashEdgeSpeed(burstDistM, burstSec).coerceAtLeast(0.2f)
        return (2f * dashRecoveryDistM(stepLengthM) / vEdge).coerceAtLeast(0.02f)
    }

    fun dashPrepDistAt(p: Float, stepLengthM: Float): Float {
        val u = p.coerceIn(0f, 1f)
        return dashPrepDistM(stepLengthM) * u * u
    }

    fun dashBurstDistAt(p: Float, burstDistM: Float, burstSec: Float): Float {
        val u = p.coerceIn(0f, 1f)
        val vEdge = dashEdgeSpeed(burstDistM, burstSec)
        val vPeak = dashPeakSpeed(burstDistM, burstSec)
        val piF = PI.toFloat()
        return burstSec.coerceAtLeast(0.04f) * (vEdge * u + ((vPeak - vEdge) / piF) * (1f - cos(piF * u)))
    }

    fun dashRecoveryDistAt(p: Float, stepLengthM: Float): Float {
        val u = p.coerceIn(0f, 1f)
        return dashRecoveryDistM(stepLengthM) * (2f * u - u * u)
    }

    // --- Jump continuous horizontal profile: 0 -> vAir -> vAir -> 0 ---

    fun jumpFlightSec(jumpVelocity: Float, verticalGravity: Float): Float =
        (2f * jumpVelocity / verticalGravity.coerceAtLeast(1f)).coerceAtLeast(0.12f)

    fun jumpAirSpeed(jumpAirDistM: Float, jumpVelocity: Float, verticalGravity: Float): Float =
        jumpAirDistM.coerceAtLeast(0.1f) / jumpFlightSec(jumpVelocity, verticalGravity)

    fun jumpPrepDistM(stepLengthM: Float): Float = stepLengthM * 0.5f

    fun jumpPrepSec(
        stepLengthM: Float,
        jumpAirDistM: Float,
        jumpVelocity: Float,
        verticalGravity: Float
    ): Float {
        val vAir = jumpAirSpeed(jumpAirDistM, jumpVelocity, verticalGravity).coerceAtLeast(0.2f)
        return (2f * jumpPrepDistM(stepLengthM) / vAir).coerceAtLeast(0.02f)
    }

    fun jumpRecoveryDistM(stepLengthM: Float): Float = stepLengthM

    fun jumpRecoverySec(
        stepLengthM: Float,
        jumpAirDistM: Float,
        jumpVelocity: Float,
        verticalGravity: Float
    ): Float {
        val vAir = jumpAirSpeed(jumpAirDistM, jumpVelocity, verticalGravity).coerceAtLeast(0.2f)
        return (2f * jumpRecoveryDistM(stepLengthM) / vAir).coerceAtLeast(0.02f)
    }

    fun jumpPrepDistAt(p: Float, stepLengthM: Float): Float {
        val u = p.coerceIn(0f, 1f)
        return jumpPrepDistM(stepLengthM) * u * u
    }

    fun jumpRecoveryDistAt(p: Float, stepLengthM: Float): Float {
        val u = p.coerceIn(0f, 1f)
        return jumpRecoveryDistM(stepLengthM) * (2f * u - u * u)
    }

    fun fract(x: Float): Float = x - floor(x)

    fun smoothstep01(t: Float): Float {
        val u = t.coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    /** Speed attenuation while turning: lerp(1.0, 0.6, |deltaAngle| / 180 deg). */
    fun turnSpeedScale(angleDiffRad: Float): Float {
        val frac = (abs(angleDiffRad) / PI.toFloat()).coerceIn(0f, 1f)
        return 1f - 0.4f * frac
    }

    /** Critically damped spring step (smoothTime tau in seconds). Returns updated (pos, vel). */
    fun criticallyDampedStep(
        current: Float,
        target: Float,
        velocity: Float,
        tauSec: Float,
        dt: Float
    ): Pair<Float, Float> {
        val safeTau = tauSec.coerceAtLeast(0.005f)
        val safeDt = dt.coerceIn(0f, 0.1f)
        if (safeDt <= 0f) return current to velocity
        val omega = 2f / safeTau
        val x = omega * safeDt
        val e = exp(-x)
        val diff = current - target
        val temp = (velocity + omega * diff) * safeDt
        val newVel = (velocity - omega * temp) * e
        val newPos = target + (diff + temp) * e
        return newPos to newVel
    }
}

/** Allocation-free circular buffer keeping the last ~2 seconds of root speed and movement phase samples. */
class SpeedHistoryBuffer(val capacity: Int = 120) {
    private val speeds = FloatArray(capacity)
    private val phases = IntArray(capacity)
    private var head = 0
    var count = 0
        private set

    fun clear() {
        head = 0
        count = 0
    }

    fun push(speedMps: Float, phase: MovePhaseKind) {
        speeds[head] = speedMps
        phases[head] = phase.code
        head = (head + 1) % capacity
        if (count < capacity) count++
    }

    fun exportDownsampled(outSpeeds: MutableList<Float>, outPhases: MutableList<Int>, stride: Int = 2) {
        outSpeeds.clear()
        outPhases.clear()
        if (count == 0) return
        val start = if (count < capacity) 0 else head
        val step = stride.coerceAtLeast(1)
        var i = 0
        while (i < count) {
            val idx = (start + i) % capacity
            outSpeeds.add(speeds[idx])
            outPhases.add(phases[idx])
            i += step
        }
        // Always include the newest sample if stride skipped it
        if ((count - 1) % step != 0) {
            val lastIdx = (start + count - 1) % capacity
            outSpeeds.add(speeds[lastIdx])
            outPhases.add(phases[lastIdx])
        }
    }
}
