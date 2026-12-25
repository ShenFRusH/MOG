package com.example.gl

import com.example.game.DungeonFloor
import com.example.game.DungeonSimulation
import com.example.game.MotionClipKind
import com.example.game.MotionDatabase
import com.example.game.MotionFrame
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Exact closed-form 2-bone analytical Leg IK matching `HeroRenderer.drawLeg` hierarchy:
 * `translate(hipX) -> rotZ(-pelvisRoll*0.85) -> rotY(-pelvisYaw*0.80) -> rotX(thighPitch) -> rotZ(thighRoll) -> translate(0,-L1,0) -> rotX(kneePitch) -> translate(0,-L2,0)`.
 */
object TwoBoneLegIkSolver {
    private const val MIN_REACH_M = 0.22f
    private const val MAX_REACH_FRAC = 0.985f

    /**
     * Solves `(thighPitchDeg, thighRollDeg, kneePitchDeg)` so the ankle reaches `(targetX, targetY, targetZ)`
     * expressed in character-local meters relative to the pelvis root `(0, PELVIS_BASE_Y_M + rootY*0.92, 0)`.
     */
    fun solve(
        isLeft: Boolean,
        rootX: Float,
        rootY: Float,
        rootZ: Float,
        pelvisYawDeg: Float,
        pelvisPitchDeg: Float,
        pelvisRollDeg: Float,
        targetLocalX: Float,
        targetLocalY: Float,
        targetLocalZ: Float,
        outAnglesDeg: FloatArray
    ) {
        val degToRad = PI.toFloat() / 180f
        val radToDeg = 180f / PI.toFloat()
        val l1 = MotionDatabase.THIGH_LEN_M
        val l2 = MotionDatabase.CALF_LEN_M
        val hipX = (if (isLeft) -MotionDatabase.HIP_X else MotionDatabase.HIP_X) * MotionDatabase.RIG_SCALE

        // Transform target from character-local meters into unscaled/scaled hip-local space by inverting pelvis & leg compensation
        var vx = targetLocalX - rootX * MotionDatabase.RIG_SCALE
        var vy = targetLocalY - (MotionDatabase.PELVIS_BASE_Y + rootY) * MotionDatabase.RIG_SCALE
        var vz = targetLocalZ - rootZ * MotionDatabase.RIG_SCALE

        // Invert pelvisYaw -> pelvisPitch -> pelvisRoll
        val pyRad = -pelvisYawDeg * degToRad
        val x1 = vx * cos(pyRad) + vz * sin(pyRad)
        val y1 = vy
        val z1 = -vx * sin(pyRad) + vz * cos(pyRad)

        val ppRad = -pelvisPitchDeg * degToRad
        val x2 = x1
        val y2 = y1 * cos(ppRad) - z1 * sin(ppRad)
        val z2 = y1 * sin(ppRad) + z1 * cos(ppRad)

        val prRad = -pelvisRollDeg * degToRad
        val x3 = x2 * cos(prRad) - y2 * sin(prRad) - hipX
        val y3 = x2 * sin(prRad) + y2 * cos(prRad)
        val z3 = z2

        // Invert drawLeg's pelvis compensation: rotZ(-pelvisRoll*0.85) -> rotY(-pelvisYaw*0.80)
        val compRollInv = (pelvisRollDeg * 0.85f) * degToRad
        val x4 = x3 * cos(compRollInv) - y3 * sin(compRollInv)
        val y4 = x3 * sin(compRollInv) + y3 * cos(compRollInv)
        val z4 = z3

        val compYawInv = (pelvisYawDeg * 0.80f) * degToRad
        val tx = x4 * cos(compYawInv) + z4 * sin(compYawInv)
        val ty = y4
        val tz = -x4 * sin(compYawInv) + z4 * cos(compYawInv)

        val maxD = (l1 + l2) * MAX_REACH_FRAC
        val rawD = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-4f)
        val d = rawD.coerceIn(MIN_REACH_M, maxD)
        val scale = d / rawD
        val stx = tx * scale
        val sty = ty * scale
        val stz = tz * scale

        // Cosine law for knee flexion (positive kneePitch bends calf backward -Z)
        val cosKnee = ((d * d - l1 * l1 - l2 * l2) / (2f * l1 * l2)).coerceIn(-0.98f, 0.998f)
        val kneeRad = acos(cosKnee)

        // Effective sagittal downward projection length after knee bend
        val sLen = (l1 + l2 * cos(kneeRad)).coerceAtLeast(0.05f)
        val sinRoll = (stx / sLen).coerceIn(-0.42f, 0.42f)
        val thighRollRad = kotlin.math.asin(sinRoll)
        val yTr = -sLen * cos(thighRollRad)
        val zTr = -l2 * sin(kneeRad)

        val beta = atan2(zTr, -yTr)
        val targetAngle = atan2(stz, (-sty).coerceAtLeast(0.02f))
        val thighPitchRad = (beta - targetAngle).coerceIn(-1.45f, 1.35f)

        outAnglesDeg[0] = thighPitchRad * radToDeg
        outAnglesDeg[1] = thighRollRad * radToDeg
        outAnglesDeg[2] = kneeRad * radToDeg
    }
}

/**
 * Critically-damped half-life inertialization filter across locomotion pose channels.
 * Decays discontinuities smoothly whenever Motion Matching jumps between clips or frames.
 */
class PoseInertializer {
    private var offRootX = 0f; private var offRootY = 0f; private var offRootZ = 0f
    private var offPelvisYaw = 0f; private var offPelvisPitch = 0f; private var offPelvisRoll = 0f
    private var offSpineYaw = 0f; private var offSpinePitch = 0f; private var offSpineRoll = 0f
    private var offHeadYaw = 0f; private var offHeadPitch = 0f
    private var offLThighPitch = 0f; private var offLThighRoll = 0f; private var offLKneePitch = 0f; private var offLAnklePitch = 0f
    private var offRThighPitch = 0f; private var offRThighRoll = 0f; private var offRKneePitch = 0f; private var offRAnklePitch = 0f
    private var offLArmPitch = 0f; private var offLArmYaw = 0f; private var offLElbowPitch = 0f
    private var offRArmPitch = 0f; private var offRArmYaw = 0f; private var offRElbowPitch = 0f

    fun reset() {
        offRootX = 0f; offRootY = 0f; offRootZ = 0f
        offPelvisYaw = 0f; offPelvisPitch = 0f; offPelvisRoll = 0f
        offSpineYaw = 0f; offSpinePitch = 0f; offSpineRoll = 0f
        offHeadYaw = 0f; offHeadPitch = 0f
        offLThighPitch = 0f; offLThighRoll = 0f; offLKneePitch = 0f; offLAnklePitch = 0f
        offRThighPitch = 0f; offRThighRoll = 0f; offRKneePitch = 0f; offRAnklePitch = 0f
        offLArmPitch = 0f; offLArmYaw = 0f; offLElbowPitch = 0f
        offRArmPitch = 0f; offRArmYaw = 0f; offRElbowPitch = 0f
    }

    /** Captures `(prevPose - newTargetPose)` into the inertial offset state on cut/switch. */
    fun triggerTransition(prevOutPose: HeroPose, newTargetPose: HeroPose) {
        offRootX = (offRootX + (prevOutPose.rootX - newTargetPose.rootX)).coerceIn(-0.18f, 0.18f)
        offRootY = (offRootY + (prevOutPose.rootY - newTargetPose.rootY)).coerceIn(-0.22f, 0.22f)
        offRootZ = (offRootZ + (prevOutPose.rootZ - newTargetPose.rootZ)).coerceIn(-0.18f, 0.18f)
        offPelvisYaw = (prevOutPose.pelvisYaw - newTargetPose.pelvisYaw).coerceIn(-45f, 45f)
        offPelvisPitch = (prevOutPose.pelvisPitch - newTargetPose.pelvisPitch).coerceIn(-30f, 30f)
        offPelvisRoll = (prevOutPose.pelvisRoll - newTargetPose.pelvisRoll).coerceIn(-30f, 30f)
        offSpineYaw = (prevOutPose.spineYaw - newTargetPose.spineYaw).coerceIn(-45f, 45f)
        offSpinePitch = (prevOutPose.spinePitch - newTargetPose.spinePitch).coerceIn(-35f, 35f)
        offSpineRoll = (prevOutPose.spineRoll - newTargetPose.spineRoll).coerceIn(-30f, 30f)
        offHeadYaw = (prevOutPose.headYaw - newTargetPose.headYaw).coerceIn(-40f, 40f)
        offHeadPitch = (prevOutPose.headPitch - newTargetPose.headPitch).coerceIn(-35f, 35f)

        offLThighPitch = (prevOutPose.leftThighPitch - newTargetPose.leftThighPitch).coerceIn(-65f, 65f)
        offLThighRoll = (prevOutPose.leftThighRoll - newTargetPose.leftThighRoll).coerceIn(-30f, 30f)
        offLKneePitch = (prevOutPose.leftKneePitch - newTargetPose.leftKneePitch).coerceIn(-70f, 70f)
        offLAnklePitch = (prevOutPose.leftAnklePitch - newTargetPose.leftAnklePitch).coerceIn(-45f, 45f)

        offRThighPitch = (prevOutPose.rightThighPitch - newTargetPose.rightThighPitch).coerceIn(-65f, 65f)
        offRThighRoll = (prevOutPose.rightThighRoll - newTargetPose.rightThighRoll).coerceIn(-30f, 30f)
        offRKneePitch = (prevOutPose.rightKneePitch - newTargetPose.rightKneePitch).coerceIn(-70f, 70f)
        offRAnklePitch = (prevOutPose.rightAnklePitch - newTargetPose.rightAnklePitch).coerceIn(-45f, 45f)

        offLArmPitch = (prevOutPose.leftArmPitch - newTargetPose.leftArmPitch).coerceIn(-50f, 50f)
        offLArmYaw = (prevOutPose.leftArmYaw - newTargetPose.leftArmYaw).coerceIn(-35f, 35f)
        offLElbowPitch = (prevOutPose.leftElbowPitch - newTargetPose.leftElbowPitch).coerceIn(-45f, 45f)

        offRArmPitch = (prevOutPose.rightArmPitch - newTargetPose.rightArmPitch).coerceIn(-50f, 50f)
        offRArmYaw = (prevOutPose.rightArmYaw - newTargetPose.rightArmYaw).coerceIn(-35f, 35f)
        offRElbowPitch = (prevOutPose.rightElbowPitch - newTargetPose.rightElbowPitch).coerceIn(-45f, 45f)
    }

    /** Decays stored offsets with half-life `halfLifeSec` and adds them onto `pose`. */
    fun applyAndDecay(pose: HeroPose, halfLifeSec: Float, dt: Float) {
        val hl = halfLifeSec.coerceIn(0.02f, 0.35f)
        val decay = exp(-0.6931472f * dt / hl).coerceIn(0f, 1f)
        offRootX *= decay; offRootY *= decay; offRootZ *= decay
        offPelvisYaw *= decay; offPelvisPitch *= decay; offPelvisRoll *= decay
        offSpineYaw *= decay; offSpinePitch *= decay; offSpineRoll *= decay
        offHeadYaw *= decay; offHeadPitch *= decay
        offLThighPitch *= decay; offLThighRoll *= decay; offLKneePitch *= decay; offLAnklePitch *= decay
        offRThighPitch *= decay; offRThighRoll *= decay; offRKneePitch *= decay; offRAnklePitch *= decay
        offLArmPitch *= decay; offLArmYaw *= decay; offLElbowPitch *= decay
        offRArmPitch *= decay; offRArmYaw *= decay; offRElbowPitch *= decay

        pose.rootX += offRootX
        pose.rootY += offRootY
        pose.rootZ += offRootZ
        pose.pelvisYaw += offPelvisYaw
        pose.pelvisPitch += offPelvisPitch
        pose.pelvisRoll += offPelvisRoll
        pose.spineYaw += offSpineYaw
        pose.spinePitch += offSpinePitch
        pose.spineRoll += offSpineRoll
        pose.headYaw += offHeadYaw
        pose.headPitch += offHeadPitch

        pose.leftThighPitch += offLThighPitch
        pose.leftThighRoll += offLThighRoll
        pose.leftKneePitch += offLKneePitch
        pose.leftAnklePitch += offLAnklePitch

        pose.rightThighPitch += offRThighPitch
        pose.rightThighRoll += offRThighRoll
        pose.rightKneePitch += offRKneePitch
        pose.rightAnklePitch += offRAnklePitch

        pose.leftArmPitch += offLArmPitch
        pose.leftArmYaw += offLArmYaw
        pose.leftElbowPitch += offLElbowPitch

        pose.rightArmPitch += offRArmPitch
        pose.rightArmYaw += offRArmYaw
        pose.rightElbowPitch += offRElbowPitch
    }
}

/**
 * World-space Foot-Lock + Uneven Terrain/Stair Adaptation runtime.
 * Eliminates foot skate during stance phases and places soles cleanly on stairs/ramps/slopes.
 */
class FootLockController {
    var leftLocked: Boolean = false
        private set
    var rightLocked: Boolean = false
        private set
    var leftWorldX: Float = 0f
        private set
    var leftWorldY: Float = 0f
    var leftWorldZ: Float = 0f
        private set
    var rightWorldX: Float = 0f
        private set
    var rightWorldY: Float = 0f
    var rightWorldZ: Float = 0f
        private set

    private var lockAlphaL: Float = 0f
    private var lockAlphaR: Float = 0f
    private var leftBlockedUntilSwing: Boolean = false
    private var rightBlockedUntilSwing: Boolean = false
    private val fkScratch = FloatArray(3)
    private val ikOut = FloatArray(3)
    private val footMeta = FloatArray(6)

    fun reset() {
        leftLocked = false
        rightLocked = false
        lockAlphaL = 0f
        lockAlphaR = 0f
        leftBlockedUntilSwing = false
        rightBlockedUntilSwing = false
    }

    fun applyFootLockAndTerrainIk(
        pose: HeroPose,
        floor: DungeonFloor,
        heroX: Float,
        heroY: Float,
        heroZ: Float,
        heroYawRad: Float,
        footContactL: Float,
        footContactR: Float,
        enabled: Boolean,
        dt: Float,
        maxStretchM: Float = 0.26f,
        contactThreshold: Float = 0.62f,
        allowDoubleLock: Boolean = false,
        maxPelvisFootDistM: Float = 0.22f,
        autoStepDistM: Float = 0.24f,
        maxStepUpHeightM: Float = 0.25f,
        isStationaryStance: Boolean = false
    ) {
        if (!enabled) {
            leftLocked = false
            rightLocked = false
            lockAlphaL = 0f
            lockAlphaR = 0f
            leftBlockedUntilSwing = false
            rightBlockedUntilSwing = false
            return
        }

        val stretchLimit = maxStretchM.coerceIn(0.08f, 0.55f)
        val cThresh = contactThreshold.coerceIn(0.35f, 0.90f)
        val pelvisLeash = maxPelvisFootDistM.coerceIn(0.10f, 0.48f)
        val autoStepLimit = autoStepDistM.coerceIn(0.10f, 0.48f)
        val stepClimb = maxStepUpHeightM.coerceIn(0.08f, 0.60f)

        // Release swing-blocked latch when foot completes swing OR when standing idle near pelvis
        if (footContactL < 0.45f || (isStationaryStance && !leftLocked)) leftBlockedUntilSwing = false
        if (footContactR < 0.45f || (isStationaryStance && !rightLocked)) rightBlockedUntilSwing = false

        // If pelvis drifted too far from the planted feet without taking a step (e.g., end of STOP / turn in place),
        // release locked feet so the soles step cleanly back under the center of mass instead of trailing behind!
        val pelvisCenterX = heroX
        val pelvisCenterZ = heroZ
        if (isStationaryStance) {
            val lDistFromPelvis = if (leftLocked) hypot(leftWorldX - pelvisCenterX, leftWorldZ - pelvisCenterZ) else 0f
            val rDistFromPelvis = if (rightLocked) hypot(rightWorldX - pelvisCenterX, rightWorldZ - pelvisCenterZ) else 0f
            val midDrift = when {
                leftLocked && rightLocked -> hypot(
                    (leftWorldX + rightWorldX) * 0.5f - pelvisCenterX,
                    (leftWorldZ + rightWorldZ) * 0.5f - pelvisCenterZ
                )
                leftLocked -> lDistFromPelvis
                rightLocked -> rDistFromPelvis
                else -> 0f
            }
            if (midDrift > autoStepLimit * 0.72f || lDistFromPelvis > pelvisLeash || rDistFromPelvis > pelvisLeash) {
                if (leftLocked && (lDistFromPelvis > pelvisLeash * 0.85f || midDrift > autoStepLimit * 0.72f)) {
                    leftLocked = false
                    lockAlphaL *= 0.35f
                    leftBlockedUntilSwing = false
                }
                if (rightLocked && (rDistFromPelvis > pelvisLeash * 0.85f || midDrift > autoStepLimit * 0.72f)) {
                    rightLocked = false
                    lockAlphaR *= 0.35f
                    rightBlockedUntilSwing = false
                }
            }
        }

        val leftEligible = footContactL >= cThresh && !leftBlockedUntilSwing
        val rightEligible = footContactR >= cThresh && !rightBlockedUntilSwing
        var forceUnlockL = false
        var forceUnlockR = false
        if (!allowDoubleLock && leftEligible && rightEligible) {
            // Single-stance locomotion: keep already-locked foot, otherwise lock the stronger contact foot
            if (leftLocked && !rightLocked) {
                forceUnlockR = true
            } else if (rightLocked && !leftLocked) {
                forceUnlockL = true
            } else if (footContactL >= footContactR) {
                forceUnlockR = true
            } else {
                forceUnlockL = true
            }
        }

        val fwdX = sin(heroYawRad)
        val fwdZ = cos(heroYawRad)
        val rightX = cos(heroYawRad)
        val rightZ = -sin(heroYawRad)

        // Left leg (-X)
        processLeg(
            isLeft = true,
            pose = pose,
            floor = floor,
            heroX = heroX, heroY = heroY, heroZ = heroZ,
            fwdX = fwdX, fwdZ = fwdZ, rightX = rightX, rightZ = rightZ,
            contact = footContactL,
            maxStretchM = stretchLimit,
            contactThreshold = cThresh,
            forceUnlock = forceUnlockL,
            pelvisLeashM = pelvisLeash,
            maxStepUpHeightM = stepClimb,
            isStationaryStance = isStationaryStance,
            dt = dt
        )
        // Right leg (+X)
        processLeg(
            isLeft = false,
            pose = pose,
            floor = floor,
            heroX = heroX, heroY = heroY, heroZ = heroZ,
            fwdX = fwdX, fwdZ = fwdZ, rightX = rightX, rightZ = rightZ,
            contact = footContactR,
            maxStretchM = stretchLimit,
            contactThreshold = cThresh,
            forceUnlock = forceUnlockR,
            pelvisLeashM = pelvisLeash,
            maxStepUpHeightM = stepClimb,
            isStationaryStance = isStationaryStance,
            dt = dt
        )
    }

    private fun processLeg(
        isLeft: Boolean,
        pose: HeroPose,
        floor: DungeonFloor,
        heroX: Float,
        heroY: Float,
        heroZ: Float,
        fwdX: Float,
        fwdZ: Float,
        rightX: Float,
        rightZ: Float,
        contact: Float,
        maxStretchM: Float,
        contactThreshold: Float,
        forceUnlock: Boolean,
        pelvisLeashM: Float,
        maxStepUpHeightM: Float,
        isStationaryStance: Boolean,
        dt: Float
    ) {
        val tPitch = if (isLeft) pose.leftThighPitch else pose.rightThighPitch
        val tRoll = if (isLeft) pose.leftThighRoll else pose.rightThighRoll
        val kPitch = if (isLeft) pose.leftKneePitch else pose.rightKneePitch

        MotionDatabase.computeLocalAnklePos(
            isLeft = isLeft,
            rootX = pose.rootX, rootY = pose.rootY, rootZ = pose.rootZ,
            pelvisYawDeg = pose.pelvisYaw, pelvisPitchDeg = pose.pelvisPitch, pelvisRollDeg = pose.pelvisRoll,
            thighPitchDeg = tPitch, thighRollDeg = tRoll, kneePitchDeg = kPitch,
            outXYZ = fkScratch
        )
        val fkLocX = fkScratch[0]
        val fkLocY = fkScratch[1]
        val fkLocZ = fkScratch[2]

        val fkWorldX = heroX + fkLocX * rightX + fkLocZ * fwdX
        val fkWorldZ = heroZ + fkLocX * rightZ + fkLocZ * fwdZ

        val wasLocked = if (isLeft) leftLocked else rightLocked
        var lockX = if (isLeft) leftWorldX else rightWorldX
        var lockZ = if (isLeft) leftWorldZ else rightWorldZ
        var lockAlpha = if (isLeft) lockAlphaL else lockAlphaR
        var blocked = if (isLeft) leftBlockedUntilSwing else rightBlockedUntilSwing

        val wantsLock = contact >= contactThreshold && !blocked && !forceUnlock
        if (wantsLock && !wasLocked) {
            lockX = fkWorldX
            lockZ = fkWorldZ
        }
        val distDrift = hypot(fkWorldX - lockX, fkWorldZ - lockZ)
        val lockDistFromPelvis = hypot(lockX - heroX, lockZ - heroZ)
        // Strict horizontal leash from pelvis center prevents soles from being left far behind during stop/pivot/stairs
        val activeLeash = if (isStationaryStance) pelvisLeashM else (pelvisLeashM + 0.14f)
        val overStretched = distDrift > maxStretchM || lockDistFromPelvis > activeLeash
        if (wasLocked && overStretched) {
            blocked = !isStationaryStance
        }
        val nowLocked = wantsLock && !overStretched

        val alphaRate = if (nowLocked) 22f else 18f
        val blendTarget = if (nowLocked) 1f else 0f
        val damp = (1f - exp(-alphaRate * dt)).coerceIn(0f, 1f)
        lockAlpha += (blendTarget - lockAlpha) * damp

        if (isLeft) {
            leftLocked = nowLocked
            leftWorldX = lockX
            leftWorldZ = lockZ
            lockAlphaL = lockAlpha
            leftBlockedUntilSwing = blocked
        } else {
            rightLocked = nowLocked
            rightWorldX = lockX
            rightWorldZ = lockZ
            lockAlphaR = lockAlpha
            rightBlockedUntilSwing = blocked
        }

        // Convert world lock back to hero-local target (clamped relative to FK ankle AND pelvis center)
        val rawDriftX = (lockX - fkWorldX) * lockAlpha
        val rawDriftZ = (lockZ - fkWorldZ) * lockAlpha
        val rawDriftLen = hypot(rawDriftX, rawDriftZ)
        val driftScale = if (rawDriftLen > maxStretchM && rawDriftLen > 1e-4f) maxStretchM / rawDriftLen else 1f
        var effWorldX = fkWorldX + rawDriftX * driftScale
        var effWorldZ = fkWorldZ + rawDriftZ * driftScale

        // Hard pelvis-to-foot horizontal leash on the final IK target
        val effPelvisDx = effWorldX - heroX
        val effPelvisDz = effWorldZ - heroZ
        val effPelvisDist = hypot(effPelvisDx, effPelvisDz)
        if (isStationaryStance && effPelvisDist > pelvisLeashM && effPelvisDist > 1e-4f) {
            val lScale = pelvisLeashM / effPelvisDist
            effWorldX = heroX + effPelvisDx * lScale
            effWorldZ = heroZ + effPelvisDz * lScale
        }

        // True vertical surface height under the foot across stairs, ramps, platforms & terrain
        val footTerrainY = floor.sampleVerticalAt(effWorldX, effWorldZ, heroY, 0.14f, maxStepUpHeightM, footMeta)
        if (isLeft) leftWorldY = footTerrainY else rightWorldY = footTerrainY

        val relX = effWorldX - heroX
        val relZ = effWorldZ - heroZ
        val targetLocX = relX * rightX + relZ * rightZ
        val targetLocZ = relX * fwdX + relZ * fwdZ

        // Adjust target ankle Y onto actual ground under the foot (clamped for natural stride on stairs/curbs)
        val terrainDeltaY = (footTerrainY - heroY).coerceIn(-0.22f, 0.24f)
        val groundScale = (lockAlpha.coerceAtLeast(contact * 0.6f)).coerceIn(0f, 1f)
        val targetLocY = fkLocY + terrainDeltaY * groundScale

        // Only engage IK override when locking or terrain under foot differs noticeably from hero groundY
        val needIk = lockAlpha > 0.04f || kotlin.math.abs(terrainDeltaY) > 0.025f
        if (!needIk) return

        TwoBoneLegIkSolver.solve(
            isLeft = isLeft,
            rootX = pose.rootX, rootY = pose.rootY, rootZ = pose.rootZ,
            pelvisYawDeg = pose.pelvisYaw, pelvisPitchDeg = pose.pelvisPitch, pelvisRollDeg = pose.pelvisRoll,
            targetLocalX = targetLocX,
            targetLocalY = targetLocY,
            targetLocalZ = targetLocZ,
            outAnglesDeg = ikOut
        )

        val ikWeight = maxOf(lockAlpha, if (kotlin.math.abs(terrainDeltaY) > 0.025f) 0.72f else 0f).coerceIn(0f, 1f)
        val hFwd = floor.sampleVerticalAt(effWorldX + fwdX * 0.14f, effWorldZ + fwdZ * 0.14f, heroY, 0.08f, maxStepUpHeightM)
        val hBack = floor.sampleVerticalAt(effWorldX - fwdX * 0.14f, effWorldZ - fwdZ * 0.14f, heroY, 0.08f, maxStepUpHeightM)
        val slopeDeg = atan2(hFwd - hBack, 0.28f) * (180f / PI.toFloat())
        if (isLeft) {
            pose.leftThighPitch += (ikOut[0] - pose.leftThighPitch) * ikWeight
            pose.leftThighRoll += (ikOut[1] - pose.leftThighRoll) * ikWeight
            pose.leftKneePitch += (ikOut[2] - pose.leftKneePitch) * ikWeight
            val flatAnkle = -(pose.leftThighPitch + pose.leftKneePitch + pose.pelvisPitch) - slopeDeg * 0.75f
            pose.leftAnklePitch += (flatAnkle.coerceIn(-45f, 45f) - pose.leftAnklePitch) * lockAlpha
        } else {
            pose.rightThighPitch += (ikOut[0] - pose.rightThighPitch) * ikWeight
            pose.rightThighRoll += (ikOut[1] - pose.rightThighRoll) * ikWeight
            pose.rightKneePitch += (ikOut[2] - pose.rightKneePitch) * ikWeight
            val flatAnkle = -(pose.rightThighPitch + pose.rightKneePitch + pose.pelvisPitch) - slopeDeg * 0.75f
            pose.rightAnklePitch += (flatAnkle.coerceIn(-45f, 45f) - pose.rightAnklePitch) * lockAlpha
        }
    }
}

/**
 * Full Motion Matching Animation Controller:
 * - Reads matched clip & sub-frame index from `DungeonSimulation`'s `MotionMatcher`
 * - Smoothly samples & interpolates the 30 Hz clip bank
 * - Decays clip/pose switches through `PoseInertializer`
 * - Applies physical trajectory banking roll and strict torso-to-sole limits
 * - Applies `FootLockController` + `TwoBoneLegIkSolver` for zero foot-skate on flat & sloped terrain
 */
class MotionMatchingAnimator {
    private val inertializer = PoseInertializer()
    val footLock = FootLockController()

    private val prevResolvedPose = HeroPose()
    private val targetSamplePose = HeroPose()
    private var prevMatchIdx = -1
    private var prevClipIdx = -1
    private var initialized = false
    private val frameIdxPair = IntArray(2)

    fun reset() {
        inertializer.reset()
        footLock.reset()
        prevMatchIdx = -1
        prevClipIdx = -1
        initialized = false
    }

    fun update(
        pose: HeroPose,
        sim: DungeonSimulation,
        renderX: Float,
        renderY: Float,
        renderZ: Float,
        renderYaw: Float,
        inertialHalfLifeSec: Float,
        footLockEnabled: Boolean,
        bankLeanScale: Float,
        dtRaw: Float,
        maxTorsoPitchDeg: Float = 12.5f,
        maxTorsoRollDeg: Float = 8.0f,
        maxTorsoOffsetM: Float = 0.09f,
        forwardLeanDeg: Float = 0.0f,
        footLockMaxStretchM: Float = 0.26f,
        footLockContactThreshold: Float = 0.62f,
        strideScale: Float = 1.00f,
        kneeLiftScale: Float = 1.00f,
        armSwingScale: Float = 1.00f,
        pelvisYawScale: Float = 1.00f,
        rootBobScale: Float = 0.85f,
        maxPelvisFootDistM: Float = 0.22f,
        autoStepDistM: Float = 0.24f,
        maxStepUpHeightM: Float = 0.25f
    ) {
        val dt = dtRaw.coerceIn(0.0005f, 0.05f)
        val h = sim.hero
        val clipIdx = h.mmClipIdx.coerceIn(0, MotionClipKind.entries.size - 1)
        val frac = MotionDatabase.getFrameIndicesForTime(clipIdx, h.mmFrameFloat, frameIdxPair)
        val db = MotionDatabase.frames
        val f0 = db[frameIdxPair[0]]
        val f1 = db[frameIdxPair[1]]

        val baseLArm = pose.leftArmPitch
        val baseRArm = pose.rightArmPitch

        targetSamplePose.copyFrom(pose)
        sampleInterpolatedToPose(f0, f1, frac, targetSamplePose)

        // Apply live gait shaping multipliers
        val sScale = strideScale.coerceIn(0.50f, 1.50f)
        val kScale = kneeLiftScale.coerceIn(0.50f, 1.50f)
        val aScale = armSwingScale.coerceIn(0.00f, 1.80f)
        val pyScale = pelvisYawScale.coerceIn(0.00f, 1.80f)
        val bScale = rootBobScale.coerceIn(0.00f, 1.80f)

        targetSamplePose.leftThighPitch *= sScale
        targetSamplePose.rightThighPitch *= sScale
        targetSamplePose.leftKneePitch *= kScale
        targetSamplePose.rightKneePitch *= kScale
        targetSamplePose.leftArmPitch = baseLArm + (targetSamplePose.leftArmPitch - baseLArm) * aScale
        targetSamplePose.rightArmPitch = baseRArm + (targetSamplePose.rightArmPitch - baseRArm) * aScale
        targetSamplePose.pelvisYaw *= pyScale
        targetSamplePose.spineYaw *= pyScale
        targetSamplePose.rootY = -0.015f + (targetSamplePose.rootY + 0.015f) * bScale

        // User-tunable posture lean bias + physical trajectory banking roll
        targetSamplePose.spinePitch += forwardLeanDeg.coerceIn(-10f, 15f)
        val bank = h.mmBankRollDeg * bankLeanScale.coerceIn(0f, 2f)
        targetSamplePose.pelvisRoll += bank * 0.45f
        targetSamplePose.spineRoll += bank * 0.55f

        val switched = !initialized || h.mmClipIdx != prevClipIdx || (kotlin.math.abs(frameIdxPair[0] - prevMatchIdx) > 2 && h.mmClipIdx == prevClipIdx)
        if (!initialized) {
            prevResolvedPose.copyFrom(targetSamplePose)
            initialized = true
        } else if (switched) {
            inertializer.triggerTransition(prevResolvedPose, targetSamplePose)
        }
        prevClipIdx = h.mmClipIdx
        prevMatchIdx = frameIdxPair[0]

        pose.copyFrom(targetSamplePose)
        inertializer.applyAndDecay(pose, inertialHalfLifeSec, dt)

        // Enforce strict torso-to-sole limits after banking & inertialization
        val maxOff = maxTorsoOffsetM.coerceIn(0f, 0.25f)
        pose.rootX = pose.rootX.coerceIn(-maxOff, maxOff)
        pose.rootZ = pose.rootZ.coerceIn(-maxOff, maxOff)

        val maxPitch = maxTorsoPitchDeg.coerceIn(0f, 35f)
        val minPitch = -maxPitch * 0.65f
        val totalPitch = pose.pelvisPitch + pose.spinePitch
        if (totalPitch > maxPitch) {
            val scale = if (totalPitch > 1e-4f) maxPitch / totalPitch else 0f
            pose.pelvisPitch *= scale
            pose.spinePitch *= scale
        } else if (totalPitch < minPitch) {
            val scale = if (totalPitch < -1e-4f) minPitch / totalPitch else 0f
            pose.pelvisPitch *= scale
            pose.spinePitch *= scale
        }

        val maxRoll = maxTorsoRollDeg.coerceIn(0f, 30f)
        val totalRoll = pose.pelvisRoll + pose.spineRoll
        if (kotlin.math.abs(totalRoll) > maxRoll) {
            val scale = maxRoll / kotlin.math.abs(totalRoll)
            pose.pelvisRoll *= scale
            pose.spineRoll *= scale
        }

        // Two-bone foot-lock IK & stair/slope adaptation (disabled automatically when airborne)
        val footContactL = f0.footContactL + (f1.footContactL - f0.footContactL) * frac
        val footContactR = f0.footContactR + (f1.footContactR - f0.footContactR) * frac
        val isStationary = h.mmClipKind == MotionClipKind.IDLE || (h.mmClipKind == MotionClipKind.STOP && h.mmFrameFloat > 6f)
        footLock.applyFootLockAndTerrainIk(
            pose = pose,
            floor = sim.floor,
            heroX = renderX,
            heroY = renderY,
            heroZ = renderZ,
            heroYawRad = renderYaw,
            footContactL = footContactL,
            footContactR = footContactR,
            enabled = footLockEnabled && h.grounded,
            dt = dt,
            maxStretchM = footLockMaxStretchM,
            contactThreshold = footLockContactThreshold,
            allowDoubleLock = isStationary,
            maxPelvisFootDistM = maxPelvisFootDistM,
            autoStepDistM = autoStepDistM,
            maxStepUpHeightM = maxStepUpHeightM,
            isStationaryStance = isStationary
        )

        prevResolvedPose.copyFrom(pose)
    }

    private fun sampleInterpolatedToPose(f0: MotionFrame, f1: MotionFrame, t: Float, out: HeroPose) {
        val k = t.coerceIn(0f, 1f)
        out.rootX = f0.rootX + (f1.rootX - f0.rootX) * k
        out.rootY = f0.rootY + (f1.rootY - f0.rootY) * k
        out.rootZ = f0.rootZ + (f1.rootZ - f0.rootZ) * k
        out.pelvisYaw = f0.pelvisYaw + (f1.pelvisYaw - f0.pelvisYaw) * k
        out.pelvisPitch = f0.pelvisPitch + (f1.pelvisPitch - f0.pelvisPitch) * k
        out.pelvisRoll = f0.pelvisRoll + (f1.pelvisRoll - f0.pelvisRoll) * k
        out.spineYaw = f0.spineYaw + (f1.spineYaw - f0.spineYaw) * k
        out.spinePitch = f0.spinePitch + (f1.spinePitch - f0.spinePitch) * k
        out.spineRoll = f0.spineRoll + (f1.spineRoll - f0.spineRoll) * k
        out.headYaw = f0.headYaw + (f1.headYaw - f0.headYaw) * k
        out.headPitch = f0.headPitch + (f1.headPitch - f0.headPitch) * k

        out.leftThighPitch = f0.leftThighPitch + (f1.leftThighPitch - f0.leftThighPitch) * k
        out.leftThighRoll = f0.leftThighRoll + (f1.leftThighRoll - f0.leftThighRoll) * k
        out.leftKneePitch = f0.leftKneePitch + (f1.leftKneePitch - f0.leftKneePitch) * k
        out.leftAnklePitch = f0.leftAnklePitch + (f1.leftAnklePitch - f0.leftAnklePitch) * k

        out.rightThighPitch = f0.rightThighPitch + (f1.rightThighPitch - f0.rightThighPitch) * k
        out.rightThighRoll = f0.rightThighRoll + (f1.rightThighRoll - f0.rightThighRoll) * k
        out.rightKneePitch = f0.rightKneePitch + (f1.rightKneePitch - f0.rightKneePitch) * k
        out.rightAnklePitch = f0.rightAnklePitch + (f1.rightAnklePitch - f0.rightAnklePitch) * k

        out.leftArmPitch = f0.leftArmPitch + (f1.leftArmPitch - f0.leftArmPitch) * k
        out.leftArmYaw = f0.leftArmYaw + (f1.leftArmYaw - f0.leftArmYaw) * k
        out.leftElbowPitch = f0.leftElbowPitch + (f1.leftElbowPitch - f0.leftElbowPitch) * k

        out.rightArmPitch = f0.rightArmPitch + (f1.rightArmPitch - f0.rightArmPitch) * k
        out.rightArmYaw = f0.rightArmYaw + (f1.rightArmYaw - f0.rightArmYaw) * k
        out.rightElbowPitch = f0.rightElbowPitch + (f1.rightElbowPitch - f0.rightElbowPitch) * k
    }
}
