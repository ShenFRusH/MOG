package com.example.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** Semantic clip categories in the procedural Motion Matching database. */
enum class MotionClipKind(val label: String) {
    IDLE("IDLE"),
    START("START"),
    WALK("WALK"),
    RUN("RUN"),
    PIVOT_L("PIVOT_L"),
    PIVOT_R("PIVOT_R"),
    STOP("STOP"),
    SHUFFLE("SHUFFLE"),
    STAIR_UP("STAIR_UP"),
    STAIR_DOWN("STAIR_DOWN")
}

/**
 * Single 30 Hz pose frame with precomputed Pose Search features (character-local trajectory +
 * exact Forward-Kinematics ankle positions/velocities matching HeroRenderer).
 */
class MotionFrame(
    val globalIdx: Int,
    val clipIdx: Int,
    val clipKind: MotionClipKind,
    val frameInClip: Int,
    val clipLength: Int,
    val isCyclic: Boolean,
    // Root & upper-body locomotion channels (degrees & unscaled meters for HeroPose)
    val rootX: Float,
    val rootY: Float,
    val rootZ: Float,
    val pelvisYaw: Float,
    val pelvisPitch: Float,
    val pelvisRoll: Float,
    val spineYaw: Float,
    val spinePitch: Float,
    val spineRoll: Float,
    val headYaw: Float,
    val headPitch: Float,
    // Leg angles (degrees)
    val leftThighPitch: Float,
    val leftThighRoll: Float,
    val leftKneePitch: Float,
    val leftAnklePitch: Float,
    val rightThighPitch: Float,
    val rightThighRoll: Float,
    val rightKneePitch: Float,
    val rightAnklePitch: Float,
    // Arm swing channels (degrees, blended/overridden when combat is active)
    val leftArmPitch: Float,
    val leftArmYaw: Float,
    val leftElbowPitch: Float,
    val rightArmPitch: Float,
    val rightArmYaw: Float,
    val rightElbowPitch: Float,
    // Foot contact confidence [0..1] (>= 0.60 locks foot to world terrain)
    val footContactL: Float,
    val footContactR: Float,
    // Pose Search features (character-local meters & m/s)
    val rootVelX: Float,
    val rootVelZ: Float,
    val trajPos20X: Float,
    val trajPos20Z: Float,
    val trajPos40X: Float,
    val trajPos40Z: Float,
    val trajPos60X: Float,
    val trajPos60Z: Float,
    val trajDir20X: Float,
    val trajDir20Z: Float,
    val trajDir40X: Float,
    val trajDir40Z: Float,
    val trajDir60X: Float,
    val trajDir60Z: Float,
    val leftFootX: Float,
    val leftFootY: Float,
    val leftFootZ: Float,
    val rightFootX: Float,
    val rightFootY: Float,
    val rightFootZ: Float
) {
    var leftFootVelX: Float = 0f
    var leftFootVelY: Float = 0f
    var leftFootVelZ: Float = 0f
    var rightFootVelX: Float = 0f
    var rightFootVelY: Float = 0f
    var rightFootVelZ: Float = 0f
}

/** Mutable pose-search result struct (reused without allocation). */
class MotionMatchResult {
    var matchedFrameIdx: Int = 0
    var clipKind: MotionClipKind = MotionClipKind.IDLE
    var clipIdx: Int = 0
    var frameInClip: Int = 0
    var frameFloat: Float = 0f
    var matchCost: Float = 0f
    var switchedPose: Boolean = false
}

/**
 * Built-in 30 Hz locomotion database + analytical Forward Kinematics + allocation-free
 * Motion Matching Pose Search engine.
 */
object MotionDatabase {
    const val SAMPLE_HZ = 30f
    const val FRAME_DT = 1f / SAMPLE_HZ

    // Exact HeroRenderer leg constants (scaled by rig 0.92f into world meters)
    const val RIG_SCALE = 0.92f
    const val PELVIS_BASE_Y = 0.94f
    const val HIP_X = 0.112f
    const val THIGH_LEN = 0.44f
    const val CALF_LEN = 0.425f
    const val SOLE_DROP = 0.075f
    const val THIGH_LEN_M = THIGH_LEN * RIG_SCALE     // 0.4048f m
    const val CALF_LEN_M = CALF_LEN * RIG_SCALE       // 0.3910f m
    const val SOLE_DROP_M = SOLE_DROP * RIG_SCALE     // 0.0690f m
    const val HIP_X_M = HIP_X * RIG_SCALE             // 0.10304f m
    const val PELVIS_BASE_Y_M = PELVIS_BASE_Y * RIG_SCALE // 0.8648f m

    val frames: Array<MotionFrame>
    private val clipStarts = IntArray(MotionClipKind.entries.size)
    private val clipLengths = IntArray(MotionClipKind.entries.size)

    init {
        val list = ArrayList<MotionFrame>(240)
        buildIdleClip(list)
        buildStartClip(list)
        buildWalkClip(list)
        buildRunClip(list)
        buildPivotClip(list, MotionClipKind.PIVOT_L, turnSign = -1f)
        buildPivotClip(list, MotionClipKind.PIVOT_R, turnSign = 1f)
        buildStopClip(list)
        buildShuffleClip(list)
        buildStairUpClip(list)
        buildStairDownClip(list)

        frames = list.toTypedArray()

        // Compute finite-difference character-local foot velocities (m/s) per clip
        for (c in clipStarts.indices) {
            val start = clipStarts[c]
            val len = clipLengths[c]
            for (i in 0 until len) {
                val f = frames[start + i]
                val prevIdx = if (f.isCyclic) start + ((i - 1 + len) % len) else start + (i - 1).coerceAtLeast(0)
                val nextIdx = if (f.isCyclic) start + ((i + 1) % len) else start + (i + 1).coerceAtMost(len - 1)
                val spanDt = ((if (prevIdx != nextIdx && !(i == 0 && !f.isCyclic) && !(i == len - 1 && !f.isCyclic)) 2f else 1f) * FRAME_DT)
                val fp = frames[prevIdx]
                val fn = frames[nextIdx]
                f.leftFootVelX = (fn.leftFootX - fp.leftFootX) / spanDt
                f.leftFootVelY = (fn.leftFootY - fp.leftFootY) / spanDt
                f.leftFootVelZ = (fn.leftFootZ - fp.leftFootZ) / spanDt
                f.rightFootVelX = (fn.rightFootX - fp.rightFootX) / spanDt
                f.rightFootVelY = (fn.rightFootY - fp.rightFootY) / spanDt
                f.rightFootVelZ = (fn.rightFootZ - fp.rightFootZ) / spanDt
            }
        }
    }

    fun clipStartIndex(kind: MotionClipKind): Int = clipStarts[kind.ordinal]
    fun clipLength(kind: MotionClipKind): Int = clipLengths[kind.ordinal]

    fun sampleFrameInterpolated(
        clipIdx: Int,
        frameFloat: Float
    ): Pair<MotionFrame, MotionFrame> {
        val start = clipStarts[clipIdx]
        val len = clipLengths[clipIdx]
        val first = frames[start]
        val i0: Int
        val i1: Int
        if (first.isCyclic) {
            val wrapped = ((frameFloat % len) + len) % len
            i0 = wrapped.toInt().coerceIn(0, len - 1)
            i1 = (i0 + 1) % len
        } else {
            val clamped = frameFloat.coerceIn(0f, (len - 1).toFloat())
            i0 = clamped.toInt().coerceIn(0, len - 1)
            i1 = (i0 + 1).coerceAtMost(len - 1)
        }
        return frames[start + i0] to frames[start + i1]
    }

    fun getFrameIndicesForTime(clipIdx: Int, frameFloat: Float, outIndices: IntArray): Float {
        val start = clipStarts[clipIdx]
        val len = clipLengths[clipIdx]
        val first = frames[start]
        return if (first.isCyclic) {
            val wrapped = ((frameFloat % len) + len) % len
            val i0 = wrapped.toInt().coerceIn(0, len - 1)
            val i1 = (i0 + 1) % len
            outIndices[0] = start + i0
            outIndices[1] = start + i1
            wrapped - i0
        } else {
            val clamped = frameFloat.coerceIn(0f, (len - 1).toFloat())
            val i0 = clamped.toInt().coerceIn(0, len - 1)
            val i1 = (i0 + 1).coerceAtMost(len - 1)
            outIndices[0] = start + i0
            outIndices[1] = start + i1
            clamped - i0
        }
    }

    /**
     * Exact Forward Kinematics for ankle center in character-local meters (+X right, +Y up from sole, +Z forward),
     * matching HeroRenderer `draw` + `drawLeg` transform order.
     */
    fun computeLocalAnklePos(
        isLeft: Boolean,
        rootX: Float,
        rootY: Float,
        rootZ: Float,
        pelvisYawDeg: Float,
        pelvisPitchDeg: Float,
        pelvisRollDeg: Float,
        thighPitchDeg: Float,
        thighRollDeg: Float,
        kneePitchDeg: Float,
        outXYZ: FloatArray
    ) {
        val degToRad = PI.toFloat() / 180f
        val hipXLocal = if (isLeft) -HIP_X else HIP_X

        // Start in leg local space: hip origin (0,0,0) -> thigh end (0, -THIGH_LEN, 0) -> calf end rotated by kneePitch
        val kpRad = kneePitchDeg * degToRad
        // rotX(kp) on (0, -CALF_LEN, 0)
        val calfInThighX = 0f
        val calfInThighY = -THIGH_LEN - CALF_LEN * cos(kpRad)
        val calfInThighZ = -CALF_LEN * sin(kpRad)

        // Apply rotZ(thighRoll) then rotX(thighPitch)
        val trRad = thighRollDeg * degToRad
        val x1 = calfInThighX * cos(trRad) - calfInThighY * sin(trRad)
        val y1 = calfInThighX * sin(trRad) + calfInThighY * cos(trRad)
        val z1 = calfInThighZ

        val tpRad = thighPitchDeg * degToRad
        val x2 = x1
        val y2 = y1 * cos(tpRad) - z1 * sin(tpRad)
        val z2 = y1 * sin(tpRad) + z1 * cos(tpRad)

        // Compensating leg rotations in HeroRenderer: rotY(-pelvisYaw*0.80), rotZ(-pelvisRoll*0.85)
        val compYawRad = (-pelvisYawDeg * 0.80f) * degToRad
        val x3 = x2 * cos(compYawRad) + z2 * sin(compYawRad)
        val y3 = y2
        val z3 = -x2 * sin(compYawRad) + z2 * cos(compYawRad)

        val compRollRad = (-pelvisRollDeg * 0.85f) * degToRad
        val x4 = x3 * cos(compRollRad) - y3 * sin(compRollRad) + hipXLocal
        val y4 = x3 * sin(compRollRad) + y3 * cos(compRollRad)
        val z4 = z3

        // Pelvis hierarchy: rotZ(pelvisRoll) -> rotX(pelvisPitch) -> rotY(pelvisYaw) -> translate(rootX, PELVIS_BASE_Y + rootY, rootZ)
        val prRad = pelvisRollDeg * degToRad
        val px1 = x4 * cos(prRad) - y4 * sin(prRad)
        val py1 = x4 * sin(prRad) + y4 * cos(prRad)
        val pz1 = z4

        val ppRad = pelvisPitchDeg * degToRad
        val px2 = px1
        val py2 = py1 * cos(ppRad) - pz1 * sin(ppRad)
        val pz2 = py1 * sin(ppRad) + pz1 * cos(ppRad)

        val pyRad = pelvisYawDeg * degToRad
        val px3 = px2 * cos(pyRad) + pz2 * sin(pyRad) + rootX
        val py3 = py2 + PELVIS_BASE_Y + rootY
        val pz3 = -px2 * sin(pyRad) + pz2 * cos(pyRad) + rootZ

        outXYZ[0] = px3 * RIG_SCALE
        outXYZ[1] = py3 * RIG_SCALE
        outXYZ[2] = pz3 * RIG_SCALE
    }

    private fun registerAndAppend(
        list: MutableList<MotionFrame>,
        kind: MotionClipKind,
        len: Int,
        isCyclic: Boolean,
        buildFrame: (i: Int, globalIdx: Int) -> MotionFrame
    ) {
        clipStarts[kind.ordinal] = list.size
        clipLengths[kind.ordinal] = len
        for (i in 0 until len) {
            list.add(buildFrame(i, list.size))
        }
    }

    private fun createFrameWithFk(
        globalIdx: Int,
        kind: MotionClipKind,
        frameInClip: Int,
        clipLength: Int,
        isCyclic: Boolean,
        rootX: Float, rootY: Float, rootZ: Float,
        pelvisYaw: Float, pelvisPitch: Float, pelvisRoll: Float,
        spineYaw: Float, spinePitch: Float, spineRoll: Float,
        headYaw: Float, headPitch: Float,
        leftThighPitch: Float, leftThighRoll: Float, leftKneePitch: Float, leftAnklePitch: Float,
        rightThighPitch: Float, rightThighRoll: Float, rightKneePitch: Float, rightAnklePitch: Float,
        leftArmPitch: Float, leftArmYaw: Float, leftElbowPitch: Float,
        rightArmPitch: Float, rightArmYaw: Float, rightElbowPitch: Float,
        footContactL: Float, footContactR: Float,
        rootVelX: Float, rootVelZ: Float,
        trajPos20X: Float, trajPos20Z: Float,
        trajPos40X: Float, trajPos40Z: Float,
        trajPos60X: Float, trajPos60Z: Float,
        trajDir20X: Float, trajDir20Z: Float,
        trajDir40X: Float, trajDir40Z: Float,
        trajDir60X: Float, trajDir60Z: Float
    ): MotionFrame {
        val scratchL = FloatArray(3)
        val scratchR = FloatArray(3)
        computeLocalAnklePos(
            isLeft = true, rootX = rootX, rootY = rootY, rootZ = rootZ,
            pelvisYawDeg = pelvisYaw, pelvisPitchDeg = pelvisPitch, pelvisRollDeg = pelvisRoll,
            thighPitchDeg = leftThighPitch, thighRollDeg = leftThighRoll, kneePitchDeg = leftKneePitch,
            outXYZ = scratchL
        )
        computeLocalAnklePos(
            isLeft = false, rootX = rootX, rootY = rootY, rootZ = rootZ,
            pelvisYawDeg = pelvisYaw, pelvisPitchDeg = pelvisPitch, pelvisRollDeg = pelvisRoll,
            thighPitchDeg = rightThighPitch, thighRollDeg = rightThighRoll, kneePitchDeg = rightKneePitch,
            outXYZ = scratchR
        )
        return MotionFrame(
            globalIdx = globalIdx,
            clipIdx = kind.ordinal,
            clipKind = kind,
            frameInClip = frameInClip,
            clipLength = clipLength,
            isCyclic = isCyclic,
            rootX = rootX, rootY = rootY, rootZ = rootZ,
            pelvisYaw = pelvisYaw, pelvisPitch = pelvisPitch, pelvisRoll = pelvisRoll,
            spineYaw = spineYaw, spinePitch = spinePitch, spineRoll = spineRoll,
            headYaw = headYaw, headPitch = headPitch,
            leftThighPitch = leftThighPitch, leftThighRoll = leftThighRoll,
            leftKneePitch = leftKneePitch, leftAnklePitch = leftAnklePitch,
            rightThighPitch = rightThighPitch, rightThighRoll = rightThighRoll,
            rightKneePitch = rightKneePitch, rightAnklePitch = rightAnklePitch,
            leftArmPitch = leftArmPitch, leftArmYaw = leftArmYaw, leftElbowPitch = leftElbowPitch,
            rightArmPitch = rightArmPitch, rightArmYaw = rightArmYaw, rightElbowPitch = rightElbowPitch,
            footContactL = footContactL, footContactR = footContactR,
            rootVelX = rootVelX, rootVelZ = rootVelZ,
            trajPos20X = trajPos20X, trajPos20Z = trajPos20Z,
            trajPos40X = trajPos40X, trajPos40Z = trajPos40Z,
            trajPos60X = trajPos60X, trajPos60Z = trajPos60Z,
            trajDir20X = trajDir20X, trajDir20Z = trajDir20Z,
            trajDir40X = trajDir40X, trajDir40Z = trajDir40Z,
            trajDir60X = trajDir60X, trajDir60Z = trajDir60Z,
            leftFootX = scratchL[0], leftFootY = scratchL[1], leftFootZ = scratchL[2],
            rightFootX = scratchR[0], rightFootY = scratchR[1], rightFootZ = scratchR[2]
        )
    }

    private fun buildIdleClip(list: MutableList<MotionFrame>) {
        val len = 30
        val twoPi = (2.0 * PI).toFloat()
        registerAndAppend(list, MotionClipKind.IDLE, len, isCyclic = true) { i, gIdx ->
            val p = i.toFloat() / len
            val breath = sin(twoPi * p)
            val sway = sin(twoPi * p * 0.5f)
            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.IDLE, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = sway * 0.008f, rootY = -0.012f + breath * 0.007f, rootZ = 0f,
                pelvisYaw = 5f + sway * 1.5f, pelvisPitch = 0f, pelvisRoll = sway * 0.8f,
                spineYaw = -4f - sway * 1.2f, spinePitch = 3.0f - breath * 1.2f, spineRoll = 0f,
                headYaw = -2f, headPitch = -1.5f + breath * 0.8f,
                // Balanced stance centered right beneath the pelvis (avg foot Z ≈ 0.00 m)
                leftThighPitch = 0.5f, leftThighRoll = -1.5f, leftKneePitch = 6f, leftAnklePitch = -6.5f,
                rightThighPitch = -6.5f, rightThighRoll = 1.5f, rightKneePitch = 6f, rightAnklePitch = 0.5f,
                leftArmPitch = -18f, leftArmYaw = 6f, leftElbowPitch = -46f,
                rightArmPitch = -28f + breath * 1.5f, rightArmYaw = -18f, rightElbowPitch = -62f,
                footContactL = 1f, footContactR = 1f,
                rootVelX = 0f, rootVelZ = 0f,
                trajPos20X = 0f, trajPos20Z = 0f,
                trajPos40X = 0f, trajPos40Z = 0f,
                trajPos60X = 0f, trajPos60Z = 0f,
                trajDir20X = 0f, trajDir20Z = 1f,
                trajDir40X = 0f, trajDir40Z = 1f,
                trajDir60X = 0f, trajDir60Z = 1f
            )
        }
    }

    private fun buildStartClip(list: MutableList<MotionFrame>) {
        // 0.40s natural launch from rest: controlled forward lean, clean left-leg lead into stride
        val len = 12
        val piF = PI.toFloat()
        registerAndAppend(list, MotionClipKind.START, len, isCyclic = false) { i, gIdx ->
            val p = i.toFloat() / (len - 1)
            val s = smoothstep01(p)
            val speedNow = 2.65f * s
            val speed20 = 2.85f * ((p + 0.50f).coerceAtMost(1f))
            val speed40 = 3.00f
            val speed60 = 3.05f
            val d20 = (speedNow + speed20) * 0.5f * 0.20f
            val d40 = d20 + (speed20 + speed40) * 0.5f * 0.20f
            val d60 = d40 + (speed40 + speed60) * 0.5f * 0.20f

            val swingL = sin(piF * p)
            val lThigh = lerp(4f, -28f, s) - swingL * 6f
            val lKnee = lerp(10f, 38f, sin(piF * p * 0.85f))
            val lAnkle = -lThigh * 0.50f - 6f * swingL
            val rThigh = lerp(-4f, 18f, s)
            val rKnee = lerp(10f, 16f, s)
            val rAnkle = lerp(-6f, 10f, s)

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.START, frameInClip = i, clipLength = len, isCyclic = false,
                rootX = -0.010f * s, rootY = -0.032f - 0.018f * sin(piF * p), rootZ = 0f,
                pelvisYaw = lerp(6f, -10f, s), pelvisPitch = 2.0f * s, pelvisRoll = -2.0f * s,
                spineYaw = lerp(-5f, 10f, s), spinePitch = lerp(3.0f, 8.5f, s), spineRoll = 1.5f * s,
                headYaw = lerp(-2f, 0f, s), headPitch = lerp(-2f, -6f, s),
                leftThighPitch = lThigh, leftThighRoll = -0.8f, leftKneePitch = lKnee, leftAnklePitch = lAnkle,
                rightThighPitch = rThigh, rightThighRoll = 0.8f, rightKneePitch = rKnee, rightAnklePitch = rAnkle,
                leftArmPitch = -18f + 18f * s, leftArmYaw = 6f, leftElbowPitch = -48f - 8f * s,
                rightArmPitch = -26f - 14f * s, rightArmYaw = -16f, rightElbowPitch = -62f - 6f * s,
                footContactL = if (p > 0.72f) 1f else 0.0f,
                footContactR = if (p < 0.62f) 1f else 0.0f,
                rootVelX = 0f, rootVelZ = speedNow,
                trajPos20X = 0f, trajPos20Z = d20,
                trajPos40X = 0f, trajPos40Z = d40,
                trajPos60X = 0f, trajPos60Z = d60,
                trajDir20X = 0f, trajDir20Z = 1f,
                trajDir40X = 0f, trajDir40Z = 1f,
                trajDir60X = 0f, trajDir60Z = 1f
            )
        }
    }

    private fun buildWalkClip(list: MutableList<MotionFrame>) {
        // 0.733s upright combat patrol walk at ~1.55 m/s with strict L/R alternating contact
        val len = 22
        val twoPi = (2.0 * PI).toFloat()
        val piF = PI.toFloat()
        val spd = 1.55f
        registerAndAppend(list, MotionClipKind.WALK, len, isCyclic = true) { i, gIdx ->
            val uL = i.toFloat() / len
            val uR = (uL + 0.5f) % 1f
            val cycleAngle = twoPi * uL
            val c = sin(cycleAngle)
            val s = cos(cycleAngle)

            val lAngle = evalWalkLeg(uL, piF)
            val rAngle = evalWalkLeg(uR, piF)
            val pelvisYaw = c * 8.5f
            val spineYaw = -c * 9.5f

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.WALK, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = s * 0.014f, rootY = -0.026f - 0.016f * abs(s), rootZ = 0f,
                pelvisYaw = pelvisYaw, pelvisPitch = 1.0f, pelvisRoll = s * 2.2f,
                spineYaw = spineYaw, spinePitch = 5.0f + abs(c) * 1.0f, spineRoll = -s * 1.8f,
                headYaw = -(pelvisYaw + spineYaw) * 0.65f, headPitch = -3.8f,
                leftThighPitch = lAngle[0], leftThighRoll = 0f, leftKneePitch = lAngle[1], leftAnklePitch = lAngle[2],
                rightThighPitch = rAngle[0], rightThighRoll = 0f, rightKneePitch = rAngle[1], rightAnklePitch = rAngle[2],
                leftArmPitch = -16f + c * 15f, leftArmYaw = 6f, leftElbowPitch = -46f - (-c).coerceAtLeast(0f) * 8f,
                rightArmPitch = -24f - c * 12f, rightArmYaw = -16f - c * 3f, rightElbowPitch = -58f - c.coerceAtLeast(0f) * 7f,
                footContactL = if (uL < 0.48f) 1f else 0f,
                footContactR = if (uR < 0.48f) 1f else 0f,
                rootVelX = 0f, rootVelZ = spd,
                trajPos20X = 0f, trajPos20Z = spd * 0.20f,
                trajPos40X = 0f, trajPos40Z = spd * 0.40f,
                trajPos60X = 0f, trajPos60Z = spd * 0.60f,
                trajDir20X = 0f, trajDir20Z = 1f,
                trajDir40X = 0f, trajDir40Z = 1f,
                trajDir60X = 0f, trajDir60Z = 1f
            )
        }
    }

    private fun buildRunClip(list: MutableList<MotionFrame>) {
        // 0.533s natural athletic jog/run at ~3.05 m/s (cadence ~3.75 steps/s, upright 11 deg torso lean)
        val len = 16
        val twoPi = (2.0 * PI).toFloat()
        val piF = PI.toFloat()
        val spd = 3.05f
        registerAndAppend(list, MotionClipKind.RUN, len, isCyclic = true) { i, gIdx ->
            val uL = i.toFloat() / len
            val uR = (uL + 0.5f) % 1f
            val cycleAngle = twoPi * uL
            val c = sin(cycleAngle)
            val s = cos(cycleAngle)

            val lAngle = evalRunLeg(uL, piF)
            val rAngle = evalRunLeg(uR, piF)
            val pelvisYaw = c * 11.5f
            val spineYaw = -c * 11.5f

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.RUN, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = s * 0.012f, rootY = -0.044f + 0.030f * (1f - abs(c)), rootZ = 0f,
                pelvisYaw = pelvisYaw, pelvisPitch = 2.0f, pelvisRoll = s * 2.8f,
                spineYaw = spineYaw, spinePitch = 8.5f + abs(c) * 1.4f, spineRoll = -s * 2.2f,
                headYaw = -(pelvisYaw + spineYaw) * 0.72f, headPitch = -6.5f,
                leftThighPitch = lAngle[0], leftThighRoll = 0f, leftKneePitch = lAngle[1], leftAnklePitch = lAngle[2],
                rightThighPitch = rAngle[0], rightThighRoll = 0f, rightKneePitch = rAngle[1], rightAnklePitch = rAngle[2],
                leftArmPitch = -20f + c * 24f, leftArmYaw = 5f, leftElbowPitch = -60f - (-c).coerceAtLeast(0f) * 14f,
                rightArmPitch = -28f - c * 18f, rightArmYaw = -16f - c * 5f, rightElbowPitch = -66f - c.coerceAtLeast(0f) * 10f,
                // Disjoint stance phases (0.40 each, 0.10 flight each) eliminate double-lock drag completely
                footContactL = if (uL < 0.40f) 1f else 0f,
                footContactR = if (uR < 0.40f) 1f else 0f,
                rootVelX = 0f, rootVelZ = spd,
                trajPos20X = 0f, trajPos20Z = spd * 0.20f,
                trajPos40X = 0f, trajPos40Z = spd * 0.40f,
                trajPos60X = 0f, trajPos60Z = spd * 0.60f,
                trajDir20X = 0f, trajDir20Z = 1f,
                trajDir40X = 0f, trajDir40Z = 1f,
                trajDir60X = 0f, trajDir60Z = 1f
            )
        }
    }

    private fun buildPivotClip(list: MutableList<MotionFrame>, kind: MotionClipKind, turnSign: Float) {
        // 0.467s crisp planted pivot (outside foot plants while inside foot opens & drives out — no two-foot hop!)
        val len = 14
        val piF = PI.toFloat()
        registerAndAppend(list, kind, len, isCyclic = false) { i, gIdx ->
            val p = i.toFloat() / (len - 1)
            val plantPeak = sin(piF * p).coerceAtLeast(0f)
            val velMag = if (p < 0.45f) {
                2.3f * (1f - p / 0.45f)
            } else {
                2.3f * ((p - 0.45f) / 0.55f)
            }
            val forwardSign = if (p < 0.45f) 1f else 0.45f
            val crouch = plantPeak * plantPeak

            val turnRad = turnSign * lerp(2.5f, 0.35f, smoothstep01((p - 0.25f) / 0.65f))
            val d20x = sin(turnRad * 0.45f); val d20z = cos(turnRad * 0.45f)
            val d40x = sin(turnRad * 0.85f); val d40z = cos(turnRad * 0.85f)
            val d60x = sin(turnRad); val d60z = cos(turnRad)

            val plantLeft = turnSign > 0f
            val lThigh = if (plantLeft) lerp(-20f, 14f, p) else lerp(12f, -24f, p)
            val lKnee = if (plantLeft) 22f + 16f * crouch else 26f + 24f * plantPeak
            val rThigh = if (!plantLeft) lerp(-20f, 14f, p) else lerp(12f, -24f, p)
            val rKnee = if (!plantLeft) 22f + 16f * crouch else 26f + 24f * plantPeak

            createFrameWithFk(
                globalIdx = gIdx, kind = kind, frameInClip = i, clipLength = len, isCyclic = false,
                rootX = turnSign * 0.022f * plantPeak, rootY = -0.040f - 0.040f * crouch, rootZ = 0f,
                pelvisYaw = turnSign * (18f * plantPeak - 10f * (1f - p)), pelvisPitch = 2.0f * crouch, pelvisRoll = -turnSign * 5.0f * crouch,
                spineYaw = -turnSign * 14f * plantPeak, spinePitch = 8.0f + 3.5f * crouch, spineRoll = -turnSign * 4.0f * crouch,
                headYaw = turnSign * 18f * plantPeak, headPitch = -5.5f,
                leftThighPitch = lThigh, leftThighRoll = -2.5f * crouch, leftKneePitch = lKnee, leftAnklePitch = -10f,
                rightThighPitch = rThigh, rightThighRoll = 2.5f * crouch, rightKneePitch = rKnee, rightAnklePitch = -10f,
                leftArmPitch = -20f - 10f * plantPeak, leftArmYaw = 8f * turnSign, leftElbowPitch = -54f - 10f * plantPeak,
                rightArmPitch = -28f + 8f * plantPeak, rightArmYaw = -16f, rightElbowPitch = -64f - 8f * plantPeak,
                // Strict single plant foot switches cleanly at mid-pivot
                footContactL = if (plantLeft == (p < 0.62f)) 1f else 0f,
                footContactR = if (plantLeft != (p < 0.62f)) 1f else 0f,
                rootVelX = turnSign * 0.40f * plantPeak, rootVelZ = velMag * forwardSign,
                trajPos20X = d20x * 0.25f, trajPos20Z = d20z * 0.25f,
                trajPos40X = d40x * 0.60f, trajPos40Z = d40z * 0.60f,
                trajPos60X = d60x * 1.15f, trajPos60Z = d60z * 1.15f,
                trajDir20X = d20x, trajDir20Z = d20z,
                trajDir40X = d40x, trajDir40Z = d40z,
                trajDir60X = d60x, trajDir60Z = d60z
            )
        }
    }

    private fun buildStopClip(list: MutableList<MotionFrame>) {
        // 0.40s upright heel-catch deceleration back to stance
        val len = 12
        val piF = PI.toFloat()
        registerAndAppend(list, MotionClipKind.STOP, len, isCyclic = false) { i, gIdx ->
            val p = i.toFloat() / (len - 1)
            val rem = 1f - smoothstep01(p)
            val vel = 2.40f * rem
            val cushion = sin(piF * p).coerceAtLeast(0f)

            val rThigh = lerp(-18f, -6.5f, smoothstep01(p))
            val rKnee = lerp(20f, 6f, smoothstep01(p)) + 10f * cushion
            val lThigh = lerp(12f, 0.5f, smoothstep01(p))
            val lKnee = lerp(16f, 6f, smoothstep01(p)) + 8f * cushion

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.STOP, frameInClip = i, clipLength = len, isCyclic = false,
                rootX = 0f, rootY = -0.015f - 0.026f * cushion, rootZ = 0f,
                pelvisYaw = lerp(-4f, 5f, smoothstep01(p)), pelvisPitch = -1.2f * cushion, pelvisRoll = 0f,
                spineYaw = lerp(3f, -4f, smoothstep01(p)), spinePitch = lerp(7.0f, 3.0f, smoothstep01(p)) - 2.5f * cushion, spineRoll = 0f,
                headYaw = lerp(0f, -2f, smoothstep01(p)), headPitch = lerp(-4.5f, -1.5f, smoothstep01(p)),
                leftThighPitch = lThigh, leftThighRoll = -1.5f, leftKneePitch = lKnee, leftAnklePitch = lerp(-10f, -6.5f, smoothstep01(p)),
                rightThighPitch = rThigh, rightThighRoll = 1.5f, rightKneePitch = rKnee, rightAnklePitch = lerp(-4f, 0.5f, smoothstep01(p)) - 4f * cushion,
                leftArmPitch = -18f + 10f * rem, leftArmYaw = 6f, leftElbowPitch = -48f - 6f * rem,
                rightArmPitch = -26f - 6f * rem, rightArmYaw = -18f, rightElbowPitch = -62f,
                footContactL = if (p > 0.55f) 1f else 0.0f,
                footContactR = 1f,
                rootVelX = 0f, rootVelZ = vel,
                trajPos20X = 0f, trajPos20Z = vel * 0.14f,
                trajPos40X = 0f, trajPos40Z = vel * 0.22f,
                trajPos60X = 0f, trajPos60Z = vel * 0.25f,
                trajDir20X = 0f, trajDir20Z = 1f,
                trajDir40X = 0f, trajDir40Z = 1f,
                trajDir60X = 0f, trajDir60Z = 1f
            )
        }
    }

    private fun buildShuffleClip(list: MutableList<MotionFrame>) {
        // 0.667s braced combat footwork (~1.35 m/s) while blocking / swinging / drinking
        val len = 20
        val twoPi = (2.0 * PI).toFloat()
        val piF = PI.toFloat()
        val spd = 1.35f
        registerAndAppend(list, MotionClipKind.SHUFFLE, len, isCyclic = true) { i, gIdx ->
            val uL = i.toFloat() / len
            val uR = (uL + 0.5f) % 1f
            val c = sin(twoPi * uL)
            val s = cos(twoPi * uL)

            val lStance = uL < 0.55f
            val lThigh = if (lStance) lerp(-14f, 12f, uL / 0.55f) else lerp(12f, -14f, (uL - 0.55f) / 0.45f)
            val lKnee = 22f + if (!lStance) 24f * sin(piF * (uL - 0.55f) / 0.45f) else 4f
            val rStance = uR < 0.55f
            val rThigh = if (rStance) lerp(-14f, 12f, uR / 0.55f) else lerp(12f, -14f, (uR - 0.55f) / 0.45f)
            val rKnee = 22f + if (!rStance) 24f * sin(piF * (uR - 0.55f) / 0.45f) else 4f

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.SHUFFLE, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = s * 0.012f, rootY = -0.052f - 0.014f * abs(c), rootZ = 0f,
                pelvisYaw = 10f + c * 5f, pelvisPitch = 2f, pelvisRoll = s * 1.8f,
                spineYaw = -8f - c * 4f, spinePitch = 8f, spineRoll = 0f,
                headYaw = -2f, headPitch = -4f,
                leftThighPitch = lThigh, leftThighRoll = -2f, leftKneePitch = lKnee, leftAnklePitch = -lThigh * 0.45f - 8f,
                rightThighPitch = rThigh, rightThighRoll = 2f, rightKneePitch = rKnee, rightAnklePitch = -rThigh * 0.45f - 8f,
                leftArmPitch = -22f + c * 8f, leftArmYaw = 6f, leftElbowPitch = -52f,
                rightArmPitch = -30f - c * 6f, rightArmYaw = -18f, rightElbowPitch = -64f,
                footContactL = if (uL < 0.46f) 1f else 0f,
                footContactR = if (uR < 0.46f) 1f else 0f,
                rootVelX = 0f, rootVelZ = spd,
                trajPos20X = 0f, trajPos20Z = spd * 0.20f,
                trajPos40X = 0f, trajPos40Z = spd * 0.40f,
                trajPos60X = 0f, trajPos60Z = spd * 0.60f,
                trajDir20X = 0f, trajDir20Z = 1f,
                trajDir40X = 0f, trajDir40Z = 1f,
                trajDir60X = 0f, trajDir60Z = 1f
            )
        }
    }

    private fun buildStairUpClip(list: MutableList<MotionFrame>) {
        val len = 20
        val twoPi = (2.0 * PI).toFloat()
        val spd = 2.10f
        registerAndAppend(list, MotionClipKind.STAIR_UP, len, isCyclic = true) { i, gIdx ->
            val uL = i.toFloat() / len
            val uR = (uL + 0.5f) % 1f
            val cyc = twoPi * uL
            val sCyc = sin(cyc)
            val cCyc = abs(cos(cyc))
            val lLift = sCyc.coerceAtLeast(0f)
            val rLift = (-sCyc).coerceAtLeast(0f)

            val lThigh = -14f * sCyc - 14f * lLift - 6f
            val lKnee = 20f + 40f * lLift
            val rThigh = 14f * sCyc - 14f * rLift - 6f
            val rKnee = 20f + 40f * rLift

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.STAIR_UP, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = cos(cyc) * 0.012f, rootY = -0.022f + 0.022f * cCyc, rootZ = 0f,
                pelvisYaw = sCyc * 9f, pelvisPitch = 2.0f, pelvisRoll = sCyc * 2.8f,
                spineYaw = -sCyc * 8f, spinePitch = 9.0f, spineRoll = -sCyc * 2.0f,
                headYaw = 0f, headPitch = -6f,
                leftThighPitch = lThigh, leftThighRoll = 0f, leftKneePitch = lKnee, leftAnklePitch = -10f - 8f * lLift,
                rightThighPitch = rThigh, rightThighRoll = 0f, rightKneePitch = rKnee, rightAnklePitch = -10f - 8f * rLift,
                leftArmPitch = -20f - 14f * rLift + 8f * lLift, leftArmYaw = 6f, leftElbowPitch = -56f,
                rightArmPitch = -26f - 12f * lLift + 8f * rLift, rightArmYaw = -16f, rightElbowPitch = -62f,
                footContactL = if (uL < 0.44f) 1f else 0f,
                footContactR = if (uR < 0.44f) 1f else 0f,
                rootVelX = 0f, rootVelZ = spd,
                trajPos20X = 0f, trajPos20Z = spd * 0.20f,
                trajPos40X = 0f, trajPos40Z = spd * 0.40f,
                trajPos60X = 0f, trajPos60Z = spd * 0.60f,
                trajDir20X = 0f, trajDir20Z = 1f,
                trajDir40X = 0f, trajDir40Z = 1f,
                trajDir60X = 0f, trajDir60Z = 1f
            )
        }
    }

    private fun buildStairDownClip(list: MutableList<MotionFrame>) {
        // Distinct step-down cadence (cautious lean back, looking down, knee cushion + toe reach — NOT falling)
        val len = 20
        val twoPi = (2.0 * PI).toFloat()
        val spd = 2.00f
        registerAndAppend(list, MotionClipKind.STAIR_DOWN, len, isCyclic = true) { i, gIdx ->
            val uL = i.toFloat() / len
            val uR = (uL + 0.5f) % 1f
            val cyc = twoPi * uL
            val sCyc = sin(cyc)
            val lLift = sCyc.coerceAtLeast(0f)
            val rLift = (-sCyc).coerceAtLeast(0f)

            val lThigh = 4f - 14f * lLift + 7f * rLift
            val lKnee = 18f + 24f * rLift + 10f * lLift
            val rThigh = 4f - 14f * rLift + 7f * lLift
            val rKnee = 18f + 24f * lLift + 10f * rLift

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.STAIR_DOWN, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = cos(cyc) * 0.012f, rootY = -0.044f - 0.018f * abs(sCyc), rootZ = 0f,
                pelvisYaw = sCyc * 8f, pelvisPitch = -2.5f, pelvisRoll = sCyc * 2.8f,
                spineYaw = -sCyc * 7f, spinePitch = -3.5f, spineRoll = -sCyc * 2.0f,
                headYaw = 0f, headPitch = 9f,
                leftThighPitch = lThigh, leftThighRoll = 0f, leftKneePitch = lKnee, leftAnklePitch = 8f - 14f * rLift,
                rightThighPitch = rThigh, rightThighRoll = 0f, rightKneePitch = rKnee, rightAnklePitch = 8f - 14f * lLift,
                leftArmPitch = -14f + sCyc * 9f, leftArmYaw = 6f, leftElbowPitch = -54f,
                rightArmPitch = -22f - sCyc * 9f, rightArmYaw = -16f, rightElbowPitch = -62f,
                footContactL = if (uL < 0.44f) 1f else 0f,
                footContactR = if (uR < 0.44f) 1f else 0f,
                rootVelX = 0f, rootVelZ = spd,
                trajPos20X = 0f, trajPos20Z = spd * 0.20f,
                trajPos40X = 0f, trajPos40Z = spd * 0.40f,
                trajPos60X = 0f, trajPos60Z = spd * 0.60f,
                trajDir20X = 0f, trajDir20Z = 1f,
                trajDir40X = 0f, trajDir40Z = 1f,
                trajDir60X = 0f, trajDir60Z = 1f
            )
        }
    }

    private fun evalWalkLeg(u: Float, piF: Float): FloatArray {
        val isStance = u < 0.48f
        val thigh: Float
        val knee: Float
        val ankle: Float
        if (isStance) {
            val k = u / 0.48f
            thigh = lerp(-21f, 19f, k)
            knee = 6f + (if (k < 0.28f) 9f * sin(piF * k / 0.28f) else 0f)
            ankle = -thigh * 0.52f
        } else {
            val sw = (u - 0.48f) / 0.52f
            val lift = sin(piF * sw).coerceAtLeast(0f)
            thigh = lerp(19f, -21f, smoothstep01(sw))
            knee = 6f + 40f * lift.toDouble().pow(1.15).toFloat()
            ankle = -thigh * 0.45f - 12f * lift
        }
        return floatArrayOf(thigh, knee, ankle)
    }

    private fun evalRunLeg(u: Float, piF: Float): FloatArray {
        val isStance = u < 0.40f
        val thigh: Float
        val knee: Float
        val ankle: Float
        if (isStance) {
            val k = u / 0.40f
            thigh = lerp(-27f, 23f, k)
            knee = 8f + (if (k < 0.38f) 12f * sin(piF * k / 0.38f) else 0f)
            ankle = -thigh * 0.52f + (if (k > 0.72f) 12f * ((k - 0.72f) / 0.28f) else 0f)
        } else {
            val sw = (u - 0.40f) / 0.60f
            val lift = sin(piF * sw).coerceAtLeast(0f)
            thigh = lerp(23f, -27f, smoothstep01(sw))
            knee = 8f + 56f * lift.toDouble().pow(1.15).toFloat()
            ankle = -thigh * 0.42f - 15f * lift
        }
        return floatArrayOf(thigh, knee, ankle)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

    private fun smoothstep01(t: Float): Float {
        val u = t.coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }
}

/**
 * Allocation-free Unreal Engine-style Pose Search runtime.
 * Evaluates all MotionDatabase frames against the live TrajectoryQuery and live foot kinematics.
 */
class MotionMatcher {
    private var currentFrameIdx: Int = 0
    private var clipTimeSec: Float = 0f
    private var searchTimerSec: Float = 0f
    private var pivotCooldownTimer: Float = 0f
    private var prevWantsMove: Boolean = false
    private var prevOnStairs: Boolean = false
    private var prevCombatShuffle: Boolean = false
    private var inRunBand: Boolean = false

    val result = MotionMatchResult()

    fun reset() {
        currentFrameIdx = 0
        clipTimeSec = 0f
        searchTimerSec = 0f
        pivotCooldownTimer = 0f
        prevWantsMove = false
        prevOnStairs = false
        prevCombatShuffle = false
        inRunBand = false
        result.matchedFrameIdx = 0
        result.clipKind = MotionClipKind.IDLE
        result.clipIdx = MotionClipKind.IDLE.ordinal
        result.frameInClip = 0
        result.frameFloat = 0f
        result.matchCost = 0f
        result.switchedPose = false
    }

    /**
     * Advances current clip playback time and performs Motion Matching pose search when cadence
     * expires or an immediate responsiveness event fires, while strictly preventing same-leg
     * phase resets, mid-run re-entry into START, and rapid WALK/RUN/PIVOT thrashing.
     */
    fun update(
        query: TrajectoryQuery,
        curLeftFootX: Float,
        curLeftFootY: Float,
        curLeftFootZ: Float,
        curLeftFootVelX: Float,
        curLeftFootVelZ: Float,
        curRightFootX: Float,
        curRightFootY: Float,
        curRightFootZ: Float,
        curRightFootVelX: Float,
        curRightFootVelZ: Float,
        trajWeight: Float,
        poseWeight: Float,
        continuingBias: Float,
        dtRaw: Float,
        sameClipJumpPenalty: Float = 1.25f,
        searchIntervalSec: Float = 0.066f,
        runSpeedThresholdMps: Float = 2.15f,
        runSpeedHystMps: Float = 0.28f,
        pivotCooldownSec: Float = 0.45f
    ): MotionMatchResult {
        val dt = dtRaw.coerceIn(0.0005f, 0.05f)
        val db = MotionDatabase.frames
        val curFrame = db[currentFrameIdx.coerceIn(0, db.size - 1)]
        pivotCooldownTimer = (pivotCooldownTimer - dt).coerceAtLeast(0f)

        // Advance active clip playback time (matched to actual ground speed so soles stay in sync)
        val rateScale = when (curFrame.clipKind) {
            MotionClipKind.WALK -> (query.speedMps / 1.55f).coerceIn(0.65f, 1.35f)
            MotionClipKind.RUN -> (query.speedMps / 3.05f).coerceIn(0.72f, 1.35f)
            MotionClipKind.SHUFFLE -> (query.speedMps / 1.35f).coerceIn(0.65f, 1.35f)
            MotionClipKind.STAIR_UP, MotionClipKind.STAIR_DOWN -> (query.speedMps / 2.05f).coerceIn(0.65f, 1.38f)
            else -> 1.0f
        }
        val curClipStart = MotionDatabase.clipStartIndex(curFrame.clipKind)
        val curClipLen = curFrame.clipLength
        val clipDurSec = curClipLen * MotionDatabase.FRAME_DT
        clipTimeSec += dt * rateScale
        if (curFrame.isCyclic && clipDurSec > 0.01f) {
            clipTimeSec %= clipDurSec
        }
        val rawFrameOffset = (clipTimeSec * MotionDatabase.SAMPLE_HZ).toInt()
        val naturalFrameInClip = if (curFrame.isCyclic) {
            ((rawFrameOffset % curClipLen) + curClipLen) % curClipLen
        } else {
            rawFrameOffset.coerceIn(0, curClipLen - 1)
        }
        val expectedNextGlobalIdx = curClipStart + naturalFrameInClip

        // Speed hysteresis prevents rapid WALK <-> RUN flapping at mid-stick deflection
        val runTh = runSpeedThresholdMps.coerceIn(1.30f, 3.50f)
        val hyst = runSpeedHystMps.coerceIn(0.05f, 0.70f)
        val prevRunBand = inRunBand
        inRunBand = if (inRunBand) query.speedMps > (runTh - hyst) else query.speedMps > (runTh + hyst)

        val finishedOneShot = !curFrame.isCyclic && naturalFrameInClip >= curClipLen - 1
        val isPivotActive = curFrame.clipKind == MotionClipKind.PIVOT_L || curFrame.clipKind == MotionClipKind.PIVOT_R
        val wantStairsContext = (query.onStairs || query.upcomingOnStairs) && query.wantsMove && !query.isVerticallyBlocked
        val activeStairDir = if (query.onStairs) query.stairClimbDir else query.upcomingStairClimbDir
        val wantPivotNow = query.wantsMove && query.pivotScore > 0.45f && pivotCooldownTimer <= 0f && !isPivotActive && !wantStairsContext && !query.isCombatShuffle
        val immediateEvent = (query.wantsMove != prevWantsMove) ||
            (wantStairsContext != prevOnStairs) ||
            (query.isCombatShuffle != prevCombatShuffle) ||
            wantPivotNow ||
            finishedOneShot ||
            (inRunBand != prevRunBand && curFrame.clipKind != MotionClipKind.START && !isPivotActive)

        prevWantsMove = query.wantsMove
        prevOnStairs = wantStairsContext
        prevCombatShuffle = query.isCombatShuffle

        searchTimerSec -= dt
        if (!immediateEvent && searchTimerSec > 0f) {
            currentFrameIdx = expectedNextGlobalIdx
            val active = db[currentFrameIdx]
            result.matchedFrameIdx = currentFrameIdx
            result.clipKind = active.clipKind
            result.clipIdx = active.clipIdx
            result.frameInClip = active.frameInClip
            result.frameFloat = (clipTimeSec * MotionDatabase.SAMPLE_HZ).coerceAtLeast(0f)
            result.switchedPose = false
            return result
        }
        searchTimerSec = searchIntervalSec.coerceIn(0.02f, 0.25f)

        val currentlyMovingCyclic = curFrame.clipKind == MotionClipKind.WALK ||
            curFrame.clipKind == MotionClipKind.RUN ||
            curFrame.clipKind == MotionClipKind.SHUFFLE ||
            curFrame.clipKind == MotionClipKind.STAIR_UP ||
            curFrame.clipKind == MotionClipKind.STAIR_DOWN

        var bestIdx = expectedNextGlobalIdx
        var bestCost = Float.MAX_VALUE
        val wT = trajWeight.coerceIn(0.1f, 3.0f)
        val wP = poseWeight.coerceIn(0.05f, 3.0f)
        val bias = continuingBias.coerceAtLeast(0f)
        val jumpPen = sameClipJumpPenalty.coerceIn(0f, 4.0f)

        val blockedAtLedge = query.isVerticallyBlocked && query.verticalBlockedDistM < 0.35f && query.speedMps < 0.45f

        for (i in db.indices) {
            val f = db[i]

            // Fast semantic context guards preventing unnatural clip jumping & one-leg hopping
            var contextCost = 0f
            if (wantStairsContext) {
                if (activeStairDir > 0.1f) {
                    if (f.clipKind != MotionClipKind.STAIR_UP) contextCost += 8.0f
                } else if (activeStairDir < -0.1f) {
                    if (f.clipKind != MotionClipKind.STAIR_DOWN) contextCost += 8.0f
                }
            } else if (f.clipKind == MotionClipKind.STAIR_UP || f.clipKind == MotionClipKind.STAIR_DOWN) {
                contextCost += 25.0f
            }

            if (query.isCombatShuffle && query.wantsMove) {
                if (f.clipKind != MotionClipKind.SHUFFLE) contextCost += 9.0f
            } else if (f.clipKind == MotionClipKind.SHUFFLE) {
                contextCost += 12.0f
            }

            if ((!query.wantsMove && query.speedMps < 0.20f) || blockedAtLedge) {
                if (f.clipKind != MotionClipKind.IDLE) contextCost += 8.0f
            } else if (!query.wantsMove && query.speedMps >= 0.20f) {
                if (f.clipKind == MotionClipKind.STOP) contextCost -= 0.45f
                if (f.clipKind == MotionClipKind.START || f.clipKind == MotionClipKind.PIVOT_L || f.clipKind == MotionClipKind.PIVOT_R) {
                    contextCost += 10.0f
                }
            }

            // Guard START: only allow launching from rest, NEVER re-enter START mid-run/walk (root cause of one-leg hop!)
            if (f.clipKind == MotionClipKind.START) {
                if (currentlyMovingCyclic || query.speedMps > 1.25f || !query.wantsMove) {
                    contextCost += 12.0f
                } else if (curFrame.clipKind == MotionClipKind.IDLE) {
                    contextCost -= 0.35f
                }
            }

            // Apply WALK <-> RUN hysteresis band strictly so clips never flicker
            if (query.wantsMove && !query.onStairs && !query.isCombatShuffle && !isPivotActive && !wantPivotNow) {
                if (inRunBand && f.clipKind == MotionClipKind.WALK) contextCost += 1.8f
                if (!inRunBand && query.speedMps > 0.6f && f.clipKind == MotionClipKind.RUN) contextCost += 1.8f
            }

            if (wantPivotNow) {
                val wantLeft = query.curvatureDeg < 0f
                if (wantLeft && f.clipKind == MotionClipKind.PIVOT_L) contextCost -= 1.2f
                else if (!wantLeft && f.clipKind == MotionClipKind.PIVOT_R) contextCost -= 1.2f
                else contextCost += 1.0f
            } else if ((f.clipKind == MotionClipKind.PIVOT_L || f.clipKind == MotionClipKind.PIVOT_R) && f.clipIdx != curFrame.clipIdx) {
                contextCost += 8.5f
            }

            // Protect cyclic gait phase continuity: never reset to the same leg mid-stride inside a cyclic clip
            if (f.clipIdx == curFrame.clipIdx && curFrame.isCyclic) {
                val rawDiff = abs(f.frameInClip - naturalFrameInClip)
                val circDiff = minOf(rawDiff, curClipLen - rawDiff)
                if (circDiff > 2) {
                    contextCost += jumpPen
                }
            }

            // Keep ongoing non-cyclic one-shot clips (START / PIVOT / STOP) playing smoothly until finished
            if (!curFrame.isCyclic && !finishedOneShot && f.clipIdx == curFrame.clipIdx) {
                contextCost -= 0.30f
            }

            // Trajectory feature cost (future local offsets + facing directions + local vel)
            val dp20x = f.trajPos20X - query.trajPos20X
            val dp20z = f.trajPos20Z - query.trajPos20Z
            val dp40x = f.trajPos40X - query.trajPos40X
            val dp40z = f.trajPos40Z - query.trajPos40Z
            val dp60x = f.trajPos60X - query.trajPos60X
            val dp60z = f.trajPos60Z - query.trajPos60Z

            val dot20 = (f.trajDir20X * query.trajDir20X + f.trajDir20Z * query.trajDir20Z).coerceIn(-1f, 1f)
            val dot40 = (f.trajDir40X * query.trajDir40X + f.trajDir40Z * query.trajDir40Z).coerceIn(-1f, 1f)
            val dot60 = (f.trajDir60X * query.trajDir60X + f.trajDir60Z * query.trajDir60Z).coerceIn(-1f, 1f)

            val dvx = f.rootVelX - query.localVelX
            val dvz = f.rootVelZ - query.localVelZ

            val trajCost = (
                (dp20x * dp20x + dp20z * dp20z) * 2.2f +
                    (dp40x * dp40x + dp40z * dp40z) * 2.6f +
                    (dp60x * dp60x + dp60z * dp60z) * 1.8f +
                    ((1f - dot20) * 1.4f + (1f - dot40) * 2.0f + (1f - dot60) * 1.4f) +
                    (dvx * dvx + dvz * dvz) * 0.45f
                ) * wT

            // Pose feature cost (local foot positions + local foot velocities)
            val flx = f.leftFootX - curLeftFootX
            val fly = f.leftFootY - curLeftFootY
            val flz = f.leftFootZ - curLeftFootZ
            val frx = f.rightFootX - curRightFootX
            val fry = f.rightFootY - curRightFootY
            val frz = f.rightFootZ - curRightFootZ
            val fvlx = f.leftFootVelX - curLeftFootVelX
            val fvlz = f.leftFootVelZ - curLeftFootVelZ
            val fvrx = f.rightFootVelX - curRightFootVelX
            val fvrz = f.rightFootVelZ - curRightFootVelZ

            val poseCost = (
                (flx * flx + fly * fly + flz * flz) * 3.0f +
                    (frx * frx + fry * fry + frz * frz) * 3.0f +
                    (fvlx * fvlx + fvlz * fvlz) * 0.14f +
                    (fvrx * fvrx + fvrz * fvrz) * 0.14f
                ) * wP

            val contBias = if (!finishedOneShot && f.clipIdx == curFrame.clipIdx) {
                val rawDiff = abs(f.frameInClip - naturalFrameInClip)
                val circDiff = if (curFrame.isCyclic) minOf(rawDiff, curClipLen - rawDiff) else rawDiff
                if (i == expectedNextGlobalIdx || circDiff <= 1) -bias else 0f
            } else {
                0f
            }

            val totalCost = trajCost + poseCost + contextCost + contBias
            if (totalCost < bestCost) {
                bestCost = totalCost
                bestIdx = i
            }
        }

        val chosen = db[bestIdx]
        val rawJump = abs(bestIdx - expectedNextGlobalIdx)
        val circJump = if (chosen.clipIdx == curFrame.clipIdx && curFrame.isCyclic) {
            minOf(rawJump, curClipLen - rawJump)
        } else {
            rawJump
        }
        val switched = chosen.clipIdx != curFrame.clipIdx || circJump > 2
        if (switched) {
            val enteredPivot = (chosen.clipKind == MotionClipKind.PIVOT_L || chosen.clipKind == MotionClipKind.PIVOT_R) &&
                (curFrame.clipKind != MotionClipKind.PIVOT_L && curFrame.clipKind != MotionClipKind.PIVOT_R)
            if (enteredPivot) {
                pivotCooldownTimer = pivotCooldownSec.coerceIn(0.10f, 1.50f)
            }
            currentFrameIdx = bestIdx
            clipTimeSec = chosen.frameInClip * MotionDatabase.FRAME_DT
        } else {
            currentFrameIdx = expectedNextGlobalIdx
        }

        val active = db[currentFrameIdx]
        result.matchedFrameIdx = currentFrameIdx
        result.clipKind = active.clipKind
        result.clipIdx = active.clipIdx
        result.frameInClip = active.frameInClip
        result.frameFloat = (clipTimeSec * MotionDatabase.SAMPLE_HZ).coerceAtLeast(0f)
        result.matchCost = maxOf(0f, bestCost + bias)
        result.switchedPose = switched
        return result
    }
}
