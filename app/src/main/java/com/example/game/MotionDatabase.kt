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
                rootX = sway * 0.008f, rootY = -0.020f + breath * 0.008f, rootZ = 0f,
                pelvisYaw = 7f + sway * 1.5f, pelvisPitch = 0f, pelvisRoll = sway * 0.8f,
                spineYaw = -6f - sway * 1.2f, spinePitch = 4f - breath * 1.3f, spineRoll = 0f,
                headYaw = -2f, headPitch = -2f + breath * 0.9f,
                leftThighPitch = 4f, leftThighRoll = -1.5f, leftKneePitch = 10f, leftAnklePitch = -14f,
                rightThighPitch = -4f, rightThighRoll = 1.5f, rightKneePitch = 10f, rightAnklePitch = -6f,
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
        // 0.467s launch from rest: leans in, drives left leg forward into run velocity
        val len = 14
        val piF = PI.toFloat()
        registerAndAppend(list, MotionClipKind.START, len, isCyclic = false) { i, gIdx ->
            val p = i.toFloat() / (len - 1)
            val s = smoothstep01(p)
            val speedNow = 2.95f * s
            val speed20 = 2.95f * ((p + 0.43f).coerceAtMost(1f))
            val speed40 = 3.05f
            val speed60 = 3.10f
            val d20 = (speedNow + speed20) * 0.5f * 0.20f
            val d40 = d20 + (speed20 + speed40) * 0.5f * 0.20f
            val d60 = d40 + (speed40 + speed60) * 0.5f * 0.20f

            val swingL = sin(piF * p)
            val lThigh = lerp(4f, -34f, s) - swingL * 10f
            val lKnee = lerp(10f, 52f, sin(piF * p * 0.85f))
            val lAnkle = -lThigh * 0.55f - 8f * swingL
            val rThigh = lerp(-4f, 22f, s)
            val rKnee = lerp(10f, 18f, s)
            val rAnkle = lerp(-6f, 12f, s)

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.START, frameInClip = i, clipLength = len, isCyclic = false,
                rootX = -0.014f * s, rootY = -0.045f - 0.03f * sin(piF * p), rootZ = 0f,
                pelvisYaw = lerp(7f, -12f, s), pelvisPitch = 4f * s, pelvisRoll = -2.5f * s,
                spineYaw = lerp(-6f, 12f, s), spinePitch = lerp(4f, 15f, s), spineRoll = 2f * s,
                headYaw = lerp(-2f, 0f, s), headPitch = lerp(-2f, -10f, s),
                leftThighPitch = lThigh, leftThighRoll = -1f, leftKneePitch = lKnee, leftAnklePitch = lAnkle,
                rightThighPitch = rThigh, rightThighRoll = 1f, rightKneePitch = rKnee, rightAnklePitch = rAnkle,
                leftArmPitch = -18f + 24f * s, leftArmYaw = 6f, leftElbowPitch = -48f - 10f * s,
                rightArmPitch = -28f - 18f * s, rightArmYaw = -16f, rightElbowPitch = -64f - 8f * s,
                footContactL = if (p > 0.78f) 1f else 0.1f,
                footContactR = if (p < 0.65f) 1f else 0.2f,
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
        // 0.80s cyclic combat patrol walk at ~1.55 m/s
        val len = 24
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
            val pelvisYaw = c * 9.5f
            val spineYaw = -c * 10.5f

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.WALK, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = s * 0.016f, rootY = -0.032f - 0.022f * abs(s), rootZ = 0f,
                pelvisYaw = pelvisYaw, pelvisPitch = 2f, pelvisRoll = s * 2.8f,
                spineYaw = spineYaw, spinePitch = 7.5f + abs(c) * 1.6f, spineRoll = -s * 2.2f,
                headYaw = -(pelvisYaw + spineYaw) * 0.65f, headPitch = -5.5f,
                leftThighPitch = lAngle[0], leftThighRoll = 0f, leftKneePitch = lAngle[1], leftAnklePitch = lAngle[2],
                rightThighPitch = rAngle[0], rightThighRoll = 0f, rightKneePitch = rAngle[1], rightAnklePitch = rAngle[2],
                leftArmPitch = -18f + c * 17f, leftArmYaw = 6f, leftElbowPitch = -48f - (-c).coerceAtLeast(0f) * 10f,
                rightArmPitch = -26f - c * 13f, rightArmYaw = -16f - c * 4f, rightElbowPitch = -60f - c.coerceAtLeast(0f) * 8f,
                footContactL = if (uL < 0.54f) 1f else 0f,
                footContactR = if (uR < 0.54f) 1f else 0f,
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
        // 0.60s athletic combat run at ~3.05 m/s
        val len = 18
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
            val pelvisYaw = c * 14.5f
            val spineYaw = -c * 14.0f

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.RUN, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = s * 0.014f, rootY = -0.056f + 0.038f * (1f - abs(c)), rootZ = 0f,
                pelvisYaw = pelvisYaw, pelvisPitch = 4.5f, pelvisRoll = s * 3.8f,
                spineYaw = spineYaw, spinePitch = 14.5f + abs(c) * 2.5f, spineRoll = -s * 3.0f,
                headYaw = -(pelvisYaw + spineYaw) * 0.72f, headPitch = -11.0f,
                leftThighPitch = lAngle[0], leftThighRoll = 0f, leftKneePitch = lAngle[1], leftAnklePitch = lAngle[2],
                rightThighPitch = rAngle[0], rightThighRoll = 0f, rightKneePitch = rAngle[1], rightAnklePitch = rAngle[2],
                leftArmPitch = -22f + c * 28f, leftArmYaw = 5f, leftElbowPitch = -62f - (-c).coerceAtLeast(0f) * 16f,
                rightArmPitch = -30f - c * 22f, rightArmYaw = -16f - c * 6f, rightElbowPitch = -68f - c.coerceAtLeast(0f) * 12f,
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

    private fun buildPivotClip(list: MutableList<MotionFrame>, kind: MotionClipKind, turnSign: Float) {
        // 0.533s sharp plant-and-whip 180-deg pivot (turnSign: -1 = left, +1 = right)
        val len = 16
        val piF = PI.toFloat()
        registerAndAppend(list, kind, len, isCyclic = false) { i, gIdx ->
            val p = i.toFloat() / (len - 1)
            val plantPeak = sin(piF * p).coerceAtLeast(0f)
            // Forward velocity slows through 0 at p=0.45, then accelerates backward in original frame -> forward after turn
            val velMag = if (p < 0.45f) {
                2.5f * (1f - p / 0.45f)
            } else {
                2.5f * ((p - 0.45f) / 0.55f)
            }
            val forwardSign = if (p < 0.45f) 1f else 0.35f
            val crouch = plantPeak * plantPeak

            // Future trajectory bends strongly toward turnSign side
            val turnRad = turnSign * lerp(2.6f, 0.35f, smoothstep01((p - 0.25f) / 0.65f))
            val d20x = sin(turnRad * 0.45f); val d20z = cos(turnRad * 0.45f)
            val d40x = sin(turnRad * 0.85f); val d40z = cos(turnRad * 0.85f)
            val d60x = sin(turnRad); val d60z = cos(turnRad)

            createFrameWithFk(
                globalIdx = gIdx, kind = kind, frameInClip = i, clipLength = len, isCyclic = false,
                rootX = turnSign * 0.030f * plantPeak, rootY = -0.048f - 0.075f * crouch, rootZ = 0f,
                pelvisYaw = turnSign * (24f * plantPeak - 14f * (1f - p)), pelvisPitch = 4f * crouch, pelvisRoll = -turnSign * 9f * crouch,
                spineYaw = -turnSign * 16f * plantPeak, spinePitch = 14f + 8f * crouch, spineRoll = -turnSign * 7f * crouch,
                headYaw = turnSign * 22f * plantPeak, headPitch = -9f,
                leftThighPitch = -18f - 14f * crouch, leftThighRoll = -5f * crouch, leftKneePitch = 34f + 26f * crouch, leftAnklePitch = -18f,
                rightThighPitch = -12f - 10f * crouch, rightThighRoll = 5f * crouch, rightKneePitch = 30f + 22f * crouch, rightAnklePitch = -16f,
                leftArmPitch = -22f - 14f * plantPeak, leftArmYaw = 10f * turnSign, leftElbowPitch = -58f - 14f * plantPeak,
                rightArmPitch = -32f + 10f * plantPeak, rightArmYaw = -16f, rightElbowPitch = -66f - 10f * plantPeak,
                footContactL = if (turnSign < 0f || p > 0.35f) 1f else 0.3f,
                footContactR = if (turnSign > 0f || p > 0.35f) 1f else 0.3f,
                rootVelX = turnSign * 0.45f * plantPeak, rootVelZ = velMag * forwardSign,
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
        // 0.467s heel-catch deceleration back to stance
        val len = 14
        val piF = PI.toFloat()
        registerAndAppend(list, MotionClipKind.STOP, len, isCyclic = false) { i, gIdx ->
            val p = i.toFloat() / (len - 1)
            val rem = 1f - smoothstep01(p)
            val vel = 2.65f * rem
            val cushion = sin(piF * p).coerceAtLeast(0f)

            val rThigh = lerp(-24f, -4f, smoothstep01(p))
            val rKnee = lerp(28f, 10f, smoothstep01(p)) + 16f * cushion
            val lThigh = lerp(18f, 4f, smoothstep01(p))
            val lKnee = lerp(22f, 10f, smoothstep01(p)) + 12f * cushion

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.STOP, frameInClip = i, clipLength = len, isCyclic = false,
                rootX = 0f, rootY = -0.025f - 0.048f * cushion, rootZ = 0f,
                pelvisYaw = lerp(-6f, 7f, smoothstep01(p)), pelvisPitch = -2f * cushion, pelvisRoll = 0f,
                spineYaw = lerp(5f, -6f, smoothstep01(p)), spinePitch = lerp(12f, 4f, smoothstep01(p)) - 4f * cushion, spineRoll = 0f,
                headYaw = lerp(0f, -2f, smoothstep01(p)), headPitch = lerp(-8f, -2f, smoothstep01(p)),
                leftThighPitch = lThigh, leftThighRoll = -1.2f, leftKneePitch = lKnee, leftAnklePitch = -14f,
                rightThighPitch = rThigh, rightThighRoll = 1.2f, rightKneePitch = rKnee, rightAnklePitch = -6f - 6f * cushion,
                leftArmPitch = -18f + 12f * rem, leftArmYaw = 6f, leftElbowPitch = -48f - 8f * rem,
                rightArmPitch = -28f - 8f * rem, rightArmYaw = -18f, rightElbowPitch = -62f,
                footContactL = if (p > 0.45f) 1f else 0.35f,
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
                footContactL = if (lStance) 1f else 0f,
                footContactR = if (rStance) 1f else 0f,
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

            val lThigh = -16f * sCyc - 16f * lLift - 8f
            val lKnee = 22f + 46f * lLift
            val rThigh = 16f * sCyc - 16f * rLift - 8f
            val rKnee = 22f + 46f * rLift

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.STAIR_UP, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = cos(cyc) * 0.015f, rootY = -0.025f + 0.028f * cCyc, rootZ = 0f,
                pelvisYaw = sCyc * 11f, pelvisPitch = 4f, pelvisRoll = sCyc * 3.5f,
                spineYaw = -sCyc * 10f, spinePitch = 16f, spineRoll = -sCyc * 2.5f,
                headYaw = 0f, headPitch = -10f,
                leftThighPitch = lThigh, leftThighRoll = 0f, leftKneePitch = lKnee, leftAnklePitch = -10f - 10f * lLift,
                rightThighPitch = rThigh, rightThighRoll = 0f, rightKneePitch = rKnee, rightAnklePitch = -10f - 10f * rLift,
                leftArmPitch = -22f - 16f * rLift + 10f * lLift, leftArmYaw = 6f, leftElbowPitch = -58f,
                rightArmPitch = -28f - 14f * lLift + 10f * rLift, rightArmYaw = -16f, rightElbowPitch = -64f,
                footContactL = if (uL < 0.50f) 1f else 0f,
                footContactR = if (uR < 0.50f) 1f else 0f,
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

            val lThigh = 4f - 16f * lLift + 8f * rLift
            val lKnee = 20f + 28f * rLift + 12f * lLift
            val rThigh = 4f - 16f * rLift + 8f * lLift
            val rKnee = 20f + 28f * lLift + 12f * rLift

            createFrameWithFk(
                globalIdx = gIdx, kind = MotionClipKind.STAIR_DOWN, frameInClip = i, clipLength = len, isCyclic = true,
                rootX = cos(cyc) * 0.015f, rootY = -0.052f - 0.022f * abs(sCyc), rootZ = 0f,
                pelvisYaw = sCyc * 9f, pelvisPitch = -4f, pelvisRoll = sCyc * 3.5f,
                spineYaw = -sCyc * 8f, spinePitch = -5.5f, spineRoll = -sCyc * 2.5f,
                headYaw = 0f, headPitch = 11f,
                leftThighPitch = lThigh, leftThighRoll = 0f, leftKneePitch = lKnee, leftAnklePitch = 10f - 16f * rLift,
                rightThighPitch = rThigh, rightThighRoll = 0f, rightKneePitch = rKnee, rightAnklePitch = 10f - 16f * lLift,
                leftArmPitch = -14f + sCyc * 10f, leftArmYaw = 6f, leftElbowPitch = -56f,
                rightArmPitch = -22f - sCyc * 10f, rightArmYaw = -16f, rightElbowPitch = -64f,
                footContactL = if (uL < 0.55f) 1f else 0f,
                footContactR = if (uR < 0.55f) 1f else 0f,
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
        val isStance = u < 0.54f
        val thigh: Float
        val knee: Float
        val ankle: Float
        if (isStance) {
            val k = u / 0.54f
            thigh = lerp(-24f, 22f, k)
            knee = 6f + (if (k < 0.25f) 10f * sin(piF * k / 0.25f) else 0f)
            ankle = -thigh * 0.52f
        } else {
            val sw = (u - 0.54f) / 0.46f
            val lift = sin(piF * sw).coerceAtLeast(0f)
            thigh = lerp(22f, -24f, smoothstep01(sw))
            knee = 6f + 44f * lift.toDouble().pow(1.15).toFloat()
            ankle = -thigh * 0.45f - 14f * lift
        }
        return floatArrayOf(thigh, knee, ankle)
    }

    private fun evalRunLeg(u: Float, piF: Float): FloatArray {
        val isStance = u < 0.44f
        val thigh: Float
        val knee: Float
        val ankle: Float
        if (isStance) {
            val k = u / 0.44f
            thigh = lerp(-34f, 28f, k)
            knee = 8f + (if (k < 0.40f) 14f * sin(piF * k / 0.40f) else 0f)
            ankle = -thigh * 0.50f + (if (k > 0.72f) 16f * ((k - 0.72f) / 0.28f) else 0f)
        } else {
            val sw = (u - 0.44f) / 0.56f
            val lift = sin(piF * sw).coerceAtLeast(0f)
            thigh = lerp(28f, -34f, smoothstep01(sw))
            knee = 8f + 64f * lift.toDouble().pow(1.15).toFloat()
            ankle = -thigh * 0.42f - 18f * lift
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
    private var prevWantsMove: Boolean = false
    private var prevOnStairs: Boolean = false
    private var prevCombatShuffle: Boolean = false
    private var prevSpeedWasHigh: Boolean = false

    val result = MotionMatchResult()

    fun reset() {
        currentFrameIdx = 0
        clipTimeSec = 0f
        searchTimerSec = 0f
        prevWantsMove = false
        prevOnStairs = false
        prevCombatShuffle = false
        prevSpeedWasHigh = false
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
     * expires or an immediate responsiveness event (start, stop, pivot, stair entry, combat shuffle) fires.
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
        dtRaw: Float
    ): MotionMatchResult {
        val dt = dtRaw.coerceIn(0.0005f, 0.05f)
        val db = MotionDatabase.frames
        val curFrame = db[currentFrameIdx.coerceIn(0, db.size - 1)]

        // Advance active clip playback time (slightly scale cyclic walk/run speed with actual ground speed)
        val rateScale = when (curFrame.clipKind) {
            MotionClipKind.WALK -> (query.speedMps / 1.55f).coerceIn(0.65f, 1.35f)
            MotionClipKind.RUN -> (query.speedMps / 3.05f).coerceIn(0.70f, 1.35f)
            MotionClipKind.SHUFFLE -> (query.speedMps / 1.35f).coerceIn(0.65f, 1.35f)
            MotionClipKind.STAIR_UP, MotionClipKind.STAIR_DOWN -> (query.speedMps / 2.05f).coerceIn(0.65f, 1.40f)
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

        val finishedOneShot = !curFrame.isCyclic && naturalFrameInClip >= curClipLen - 1
        val highSpeedNow = query.speedMps > 2.2f
        val immediateEvent = (query.wantsMove != prevWantsMove) ||
            (query.onStairs != prevOnStairs) ||
            (query.isCombatShuffle != prevCombatShuffle) ||
            (query.pivotScore > 0.35f && curFrame.clipKind != MotionClipKind.PIVOT_L && curFrame.clipKind != MotionClipKind.PIVOT_R) ||
            finishedOneShot ||
            (highSpeedNow != prevSpeedWasHigh)

        prevWantsMove = query.wantsMove
        prevOnStairs = query.onStairs
        prevCombatShuffle = query.isCombatShuffle
        prevSpeedWasHigh = highSpeedNow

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
        searchTimerSec = 0.066f // 15 Hz baseline Pose Search cadence

        var bestIdx = expectedNextGlobalIdx
        var bestCost = Float.MAX_VALUE
        val wT = trajWeight.coerceIn(0.1f, 3.0f)
        val wP = poseWeight.coerceIn(0.05f, 3.0f)
        val bias = continuingBias.coerceAtLeast(0f)

        for (i in db.indices) {
            val f = db[i]

            // Fast semantic context penalties
            var contextCost = 0f
            if (query.onStairs && query.wantsMove) {
                if (query.stairClimbDir > 0.1f) {
                    if (f.clipKind != MotionClipKind.STAIR_UP) contextCost += 8.0f
                } else if (query.stairClimbDir < -0.1f) {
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

            if (!query.wantsMove && query.speedMps < 0.18f) {
                if (f.clipKind != MotionClipKind.IDLE) contextCost += 6.0f
            }

            if (query.pivotScore > 0.35f) {
                val wantLeft = query.curvatureDeg < 0f
                if (wantLeft && f.clipKind == MotionClipKind.PIVOT_L) contextCost -= 0.45f
                else if (!wantLeft && f.clipKind == MotionClipKind.PIVOT_R) contextCost -= 0.45f
            } else if (f.clipKind == MotionClipKind.PIVOT_L || f.clipKind == MotionClipKind.PIVOT_R) {
                contextCost += 4.5f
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

            // Continuing pose bias favors smoothly advancing in the active clip unless it finished a one-shot clip
            val contBias = if (!finishedOneShot &&
                (i == expectedNextGlobalIdx || (f.clipIdx == curFrame.clipIdx && abs(f.frameInClip - naturalFrameInClip) <= 1))
            ) {
                -bias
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
        val frameJump = abs(bestIdx - expectedNextGlobalIdx)
        val switched = chosen.clipIdx != curFrame.clipIdx || frameJump > 2
        if (switched) {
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
