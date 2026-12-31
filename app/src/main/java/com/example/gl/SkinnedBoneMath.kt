package com.example.gl

import com.example.game.EnemyAiState
import com.example.game.EnemySim
import com.example.model.EnemyKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin column-major 4x4 matrix math and articulated enemy skeletal pose evaluator
 * producing 16 bone matrices (`FloatArray(256)`) matching [EnemyRenderer] joint formulas 1:1.
 * Kept free of `android.opengl.*` calls so it runs directly in JVM unit tests.
 */
object SkinnedBoneMath {
    const val BONE_COUNT = 16
    const val BONE_MATRIX_FLOATS = 16
    const val TOTAL_BONE_FLOATS = BONE_COUNT * BONE_MATRIX_FLOATS

    private const val DEG_TO_RAD = (PI / 180.0).toFloat()

    fun setIdentity(m: FloatArray, offset: Int = 0) {
        for (i in 0 until 16) m[offset + i] = 0f
        m[offset + 0] = 1f
        m[offset + 5] = 1f
        m[offset + 10] = 1f
        m[offset + 15] = 1f
    }

    fun copyMatrix(src: FloatArray, srcOffset: Int, dst: FloatArray, dstOffset: Int) {
        System.arraycopy(src, srcOffset, dst, dstOffset, 16)
    }

    fun multiply(out: FloatArray, outOffset: Int, a: FloatArray, aOffset: Int, b: FloatArray, bOffset: Int) {
        for (col in 0 until 4) {
            val c4 = col * 4
            val b0 = b[bOffset + c4]
            val b1 = b[bOffset + c4 + 1]
            val b2 = b[bOffset + c4 + 2]
            val b3 = b[bOffset + c4 + 3]
            out[outOffset + c4] = a[aOffset + 0] * b0 + a[aOffset + 4] * b1 + a[aOffset + 8] * b2 + a[aOffset + 12] * b3
            out[outOffset + c4 + 1] = a[aOffset + 1] * b0 + a[aOffset + 5] * b1 + a[aOffset + 9] * b2 + a[aOffset + 13] * b3
            out[outOffset + c4 + 2] = a[aOffset + 2] * b0 + a[aOffset + 6] * b1 + a[aOffset + 10] * b2 + a[aOffset + 14] * b3
            out[outOffset + c4 + 3] = a[aOffset + 3] * b0 + a[aOffset + 7] * b1 + a[aOffset + 11] * b2 + a[aOffset + 15] * b3
        }
    }

    fun translate(m: FloatArray, offset: Int, x: Float, y: Float, z: Float) {
        for (i in 0 until 4) {
            m[offset + 12 + i] += m[offset + i] * x + m[offset + 4 + i] * y + m[offset + 8 + i] * z
        }
    }

    fun scale(m: FloatArray, offset: Int, sx: Float, sy: Float, sz: Float) {
        for (i in 0 until 4) {
            m[offset + i] *= sx
            m[offset + 4 + i] *= sy
            m[offset + 8 + i] *= sz
        }
    }

    fun rotateX(m: FloatArray, offset: Int, deg: Float) {
        if (deg == 0f) return
        val r = deg * DEG_TO_RAD
        val c = cos(r)
        val s = sin(r)
        for (i in 0 until 4) {
            val m1 = m[offset + 4 + i]
            val m2 = m[offset + 8 + i]
            m[offset + 4 + i] = m1 * c + m2 * s
            m[offset + 8 + i] = -m1 * s + m2 * c
        }
    }

    fun rotateY(m: FloatArray, offset: Int, deg: Float) {
        if (deg == 0f) return
        val r = deg * DEG_TO_RAD
        val c = cos(r)
        val s = sin(r)
        for (i in 0 until 4) {
            val m0 = m[offset + i]
            val m2 = m[offset + 8 + i]
            m[offset + i] = m0 * c - m2 * s
            m[offset + 8 + i] = m0 * s + m2 * c
        }
    }

    fun rotateZ(m: FloatArray, offset: Int, deg: Float) {
        if (deg == 0f) return
        val r = deg * DEG_TO_RAD
        val c = cos(r)
        val s = sin(r)
        for (i in 0 until 4) {
            val m0 = m[offset + i]
            val m1 = m[offset + 4 + i]
            m[offset + i] = m0 * c + m1 * s
            m[offset + 4 + i] = -m0 * s + m1 * c
        }
    }

    fun transformPoint(
        m: FloatArray,
        x: Float,
        y: Float,
        z: Float,
        out: FloatArray,
        outOffset: Int = 0
    ) {
        out[outOffset] = m[0] * x + m[4] * y + m[8] * z + m[12]
        out[outOffset + 1] = m[1] * x + m[5] * y + m[9] * z + m[13]
        out[outOffset + 2] = m[2] * x + m[6] * y + m[10] * z + m[14]
    }

    fun transformNormal(
        m: FloatArray,
        nx: Float,
        ny: Float,
        nz: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        out: FloatArray,
        outOffset: Int = 0
    ) {
        val invX = if (abs(sx) > 1e-6f) nx / sx else nx
        val invY = if (abs(sy) > 1e-6f) ny / sy else ny
        val invZ = if (abs(sz) > 1e-6f) nz / sz else nz
        val tx = m[0] * invX + m[4] * invY + m[8] * invZ
        val ty = m[1] * invX + m[5] * invY + m[9] * invZ
        val tz = m[2] * invX + m[6] * invY + m[10] * invZ
        val len = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-6f)
        out[outOffset] = tx / len
        out[outOffset + 1] = ty / len
        out[outOffset + 2] = tz / len
    }

    /**
     * CPU reference implementation of GLSL dual-bone linear-blend skinning
     * (`uBoneMatrices[b1] * w1 + uBoneMatrices[b2] * (1 - w1)`) for unit testing.
     */
    fun applyDualBoneSkinningCpu(
        bones: FloatArray,
        bone1: Int,
        bone2: Int,
        weight: Float,
        x: Float,
        y: Float,
        z: Float,
        out: FloatArray,
        outOffset: Int = 0
    ) {
        val b1 = bone1.coerceIn(0, BONE_COUNT - 1) * BONE_MATRIX_FLOATS
        val b2 = bone2.coerceIn(0, BONE_COUNT - 1) * BONE_MATRIX_FLOATS
        val w1 = weight.coerceIn(0f, 1f)
        val w2 = 1f - w1
        val x1 = bones[b1 + 0] * x + bones[b1 + 4] * y + bones[b1 + 8] * z + bones[b1 + 12]
        val y1 = bones[b1 + 1] * x + bones[b1 + 5] * y + bones[b1 + 9] * z + bones[b1 + 13]
        val z1 = bones[b1 + 2] * x + bones[b1 + 6] * y + bones[b1 + 10] * z + bones[b1 + 14]
        val x2 = bones[b2 + 0] * x + bones[b2 + 4] * y + bones[b2 + 8] * z + bones[b2 + 12]
        val y2 = bones[b2 + 1] * x + bones[b2 + 5] * y + bones[b2 + 9] * z + bones[b2 + 13]
        val z2 = bones[b2 + 2] * x + bones[b2 + 6] * y + bones[b2 + 10] * z + bones[b2 + 14]
        out[outOffset] = x1 * w1 + x2 * w2
        out[outOffset + 1] = y1 * w1 + y2 * w2
        out[outOffset + 2] = z1 * w1 + z2 * w2
    }

    fun computeEnemyModelMatrix(
        outModel: FloatArray,
        renderX: Float,
        groundY: Float,
        renderZ: Float,
        renderYaw: Float,
        kind: EnemyKind
    ) {
        setIdentity(outModel, 0)
        translate(outModel, 0, renderX, groundY, renderZ)
        rotateY(outModel, 0, renderYaw * (180f / PI.toFloat()))
        val sc = if (kind == EnemyKind.HOUND) 0.98f else kind.scale * 0.90f
        scale(outModel, 0, sc, sc, sc)
    }

    fun computeBoneMatrices(
        outBones: FloatArray,
        e: EnemySim,
        time: Float,
        renderWalkCycle: Float = e.walkCycle
    ) {
        if (e.kind == EnemyKind.HOUND) {
            computeHoundBoneMatrices(
                outBones = outBones,
                state = e.state,
                vx = e.vx,
                vz = e.vz,
                telegraphProgress = e.telegraphProgress,
                swingAnim = e.swingAnim,
                walkCycle = renderWalkCycle,
                time = time,
                id = e.id
            )
        } else {
            computeBipedBoneMatrices(
                outBones = outBones,
                kind = e.kind,
                state = e.state,
                isDummy = e.isDummy,
                stationary = e.stationary,
                vx = e.vx,
                vz = e.vz,
                hitFlash = e.hitFlash,
                telegraphActive = e.telegraphActive,
                telegraphProgress = e.telegraphProgress,
                telegraphIsOverhead = e.telegraphIsOverhead,
                telegraphIsCircle = e.telegraphIsCircle,
                telegraphIsCone = e.telegraphIsCone,
                swingAnim = e.swingAnim,
                walkCycle = renderWalkCycle,
                time = time,
                id = e.id
            )
        }
    }

    fun computeBipedBoneMatrices(
        outBones: FloatArray,
        kind: EnemyKind,
        state: EnemyAiState,
        isDummy: Boolean,
        stationary: Boolean,
        vx: Float,
        vz: Float,
        hitFlash: Float,
        telegraphActive: Boolean,
        telegraphProgress: Float,
        telegraphIsOverhead: Boolean,
        telegraphIsCircle: Boolean,
        telegraphIsCone: Boolean,
        swingAnim: Float,
        walkCycle: Float,
        time: Float,
        id: Int
    ) {
        val speedSq = vx * vx + vz * vz
        val moveAmp = if (!isDummy && !stationary && (state == EnemyAiState.CHASE || state == EnemyAiState.IDLE)) {
            ((speedSq - 0.02f) / 0.16f).coerceIn(0f, 1f)
        } else {
            0f
        }
        val isMoving = moveAmp > 0.01f
        val walkS = if (isMoving) sin(walkCycle) * moveAmp else 0f
        val walkC = if (isMoving) cos(walkCycle) * moveAmp else 0f
        val breath = if (isDummy) 0f else sin(time * 2.4f + id * 1.7f) * 0.022f

        val wp = if (state == EnemyAiState.WINDUP) telegraphProgress.coerceIn(0f, 1f) else 0f
        val sw = swingAnim.coerceIn(0f, 1f)
        val isOverhead = telegraphActive && telegraphIsOverhead
        val isCircle = telegraphActive && telegraphIsCircle
        val isCone = telegraphActive && telegraphIsCone
        val isRanged = kind.isRanged

        val staggerYaw = if (state == EnemyAiState.STUNNED) sin(time * 14f + id) * 14f else 0f
        val staggerPitch = if (state == EnemyAiState.STUNNED) -14f else 0f
        val dummyWobblePitch = if (isDummy && hitFlash > 0.02f) sin(time * 42f) * hitFlash * 12f else 0f
        val dummyWobbleRoll = if (isDummy && hitFlash > 0.02f) cos(time * 36f) * hitFlash * 10f else 0f

        var rootY = breath * 0.25f * (1f - moveAmp) + abs(walkC) * 0.032f
        var spinePitch = (if (isDummy) 0f else 3f + 6f * moveAmp) + dummyWobblePitch
        var spineYaw = walkS * 8f

        var rArmPitch = (-28f + breath * 18f) * (1f - moveAmp) + (-22f + walkS * 16f) * moveAmp
        var rArmRoll = 12f
        var rArmYaw = 0f
        var rElbow = -42f
        var wpnPitch = 52f
        var wpnRoll = 0f

        var lArmPitch = (-24f - breath * 14f) * (1f - moveAmp) + (-22f - walkS * 16f) * moveAmp
        var lArmRoll = -10f
        var lElbow = -38f

        when {
            state == EnemyAiState.STUNNED -> {
                rootY -= 0.05f
                spinePitch = -16f
                spineYaw = staggerYaw
                rArmPitch = 14f; rElbow = -22f; rArmRoll = 26f
                lArmPitch = 18f; lElbow = -24f; lArmRoll = -26f
            }
            isRanged && state == EnemyAiState.WINDUP -> {
                spinePitch = 4f
                spineYaw = -8f
                rArmPitch = -84f + wp * 4f; rElbow = -16f; rArmYaw = 10f
                lArmPitch = -78f; lElbow = -24f; lArmRoll = -24f
                wpnPitch = 0f
            }
            isCircle -> {
                rootY -= wp * 0.08f
                spinePitch = -12f * wp
                spineYaw = -26f * wp
                rArmPitch = -132f * wp; rElbow = -18f; rArmRoll = 38f * wp
                lArmPitch = -118f * wp; lElbow = -22f; lArmRoll = -34f * wp
                wpnPitch = 18f
            }
            isOverhead -> {
                rootY += wp * 0.03f
                spinePitch = -18f * wp
                rArmPitch = -148f * wp; rElbow = -24f; rArmRoll = 14f
                lArmPitch = -105f * wp; lElbow = -38f
                wpnPitch = 14f
            }
            isCone -> {
                rootY -= wp * 0.05f
                spinePitch = 8f * wp
                spineYaw = -44f * wp
                rArmPitch = -64f; rArmYaw = -48f * wp; rArmRoll = 36f; rElbow = -26f
                lArmPitch = -48f; lArmRoll = -28f; lElbow = -44f
                wpnPitch = 28f; wpnRoll = 76f * wp
            }
            state == EnemyAiState.WINDUP -> {
                spineYaw = -28f * wp
                rArmPitch = -68f; rArmYaw = -22f * wp; rElbow = -22f
                lArmPitch = -56f; lElbow = -52f
                wpnPitch = 8f
            }
            sw > 0.02f -> {
                val follow = 1f - sw
                if (kind == EnemyKind.SPEARMAN) {
                    spinePitch = 14f * sw
                    rArmPitch = -86f; rElbow = -12f + 10f * follow
                    wpnPitch = 4f
                } else {
                    spinePitch = 18f * sw
                    spineYaw = 38f * follow - 26f * sw
                    rArmPitch = -48f + 68f * follow; rArmYaw = 34f * follow; rElbow = -18f
                    wpnPitch = 42f - 28f * follow
                    wpnRoll = if (telegraphIsCone) 82f * sw else 0f
                }
            }
        }

        // Bone 0: Pelvis
        val b0 = 0
        setIdentity(outBones, b0)
        translate(outBones, b0, 0f, 0.94f + rootY, 0f)
        rotateY(outBones, b0, spineYaw * 0.3f)
        rotateX(outBones, b0, staggerPitch * 0.3f)

        // Bone 1: Torso
        val b1 = 1 * 16
        copyMatrix(outBones, b0, outBones, b1)
        translate(outBones, b1, 0f, 0.105f, 0f)
        rotateY(outBones, b1, spineYaw)
        rotateX(outBones, b1, spinePitch)
        rotateZ(outBones, b1, dummyWobbleRoll)

        // Bone 2: Neck + Head (+ headgear baked at offset (0, 0.070, 0.006))
        val b2 = 2 * 16
        copyMatrix(outBones, b1, outBones, b2)
        translate(outBones, b2, 0f, 0.520f, 0.008f)
        rotateY(outBones, b2, -spineYaw * 0.35f)

        // Bone 15: Cape Top, Bone 3: Cape Lower
        val b15 = 15 * 16
        val b3 = 3 * 16
        if (kind.isBoss || kind.isElite) {
            copyMatrix(outBones, b1, outBones, b15)
            translate(outBones, b15, 0f, 0.485f, -0.165f)
            rotateX(outBones, b15, 10f + (if (isMoving) 16f else 0f) + abs(walkS) * 6f)

            copyMatrix(outBones, b15, outBones, b3)
            translate(outBones, b3, 0f, -0.42f, -0.05f)
            rotateX(outBones, b3, 8f + walkC * 6f)
        } else {
            setIdentity(outBones, b15)
            setIdentity(outBones, b3)
        }

        // Bones 4..7: Legs
        val lThigh = 6f * (1f - moveAmp) - walkS * 28f
        val rThigh = -6f * (1f - moveAmp) + walkS * 28f
        val lKnee = 6f * (1f - moveAmp) + (-walkC).coerceAtLeast(0f) * 32f
        val rKnee = 6f * (1f - moveAmp) + walkC.coerceAtLeast(0f) * 32f

        val b4 = 4 * 16
        copyMatrix(outBones, b0, outBones, b4)
        translate(outBones, b4, -0.112f, 0f, 0f)
        rotateX(outBones, b4, lThigh)

        val b5 = 5 * 16
        copyMatrix(outBones, b4, outBones, b5)
        translate(outBones, b5, 0f, -0.44f, 0f)
        rotateX(outBones, b5, lKnee)

        val b6 = 6 * 16
        copyMatrix(outBones, b0, outBones, b6)
        translate(outBones, b6, 0.112f, 0f, 0f)
        rotateX(outBones, b6, rThigh)

        val b7 = 7 * 16
        copyMatrix(outBones, b6, outBones, b7)
        translate(outBones, b7, 0f, -0.44f, 0f)
        rotateX(outBones, b7, rKnee)

        // Bones 8..11: Right shoulder, upper arm, forearm+gauntlet, weapon
        val b8 = 8 * 16
        copyMatrix(outBones, b1, outBones, b8)
        translate(outBones, b8, 0.244f, 0.435f, 0f)

        val b9 = 9 * 16
        copyMatrix(outBones, b8, outBones, b9)
        rotateX(outBones, b9, rArmPitch)
        rotateZ(outBones, b9, rArmRoll)
        rotateY(outBones, b9, rArmYaw)

        val b10 = 10 * 16
        copyMatrix(outBones, b9, outBones, b10)
        translate(outBones, b10, 0f, -0.31f, 0f)
        rotateX(outBones, b10, rElbow)

        val b11 = 11 * 16
        copyMatrix(outBones, b10, outBones, b11)
        translate(outBones, b11, 0f, -0.33f, 0.03f)
        rotateX(outBones, b11, wpnPitch)
        rotateZ(outBones, b11, wpnRoll)
        rotateZ(outBones, b11, -90f)

        // Bones 12..14: Left shoulder, upper arm, forearm+gauntlet+buckler
        val b12 = 12 * 16
        copyMatrix(outBones, b1, outBones, b12)
        translate(outBones, b12, -0.244f, 0.435f, 0f)

        val b13 = 13 * 16
        copyMatrix(outBones, b12, outBones, b13)
        rotateX(outBones, b13, lArmPitch)
        rotateZ(outBones, b13, lArmRoll)

        val b14 = 14 * 16
        copyMatrix(outBones, b13, outBones, b14)
        translate(outBones, b14, 0f, -0.31f, 0f)
        rotateX(outBones, b14, lElbow)
    }

    fun computeHoundBoneMatrices(
        outBones: FloatArray,
        state: EnemyAiState,
        vx: Float,
        vz: Float,
        telegraphProgress: Float,
        swingAnim: Float,
        walkCycle: Float,
        time: Float,
        id: Int
    ) {
        val speedSq = vx * vx + vz * vz
        val moveAmp = if (state == EnemyAiState.CHASE || state == EnemyAiState.IDLE) ((speedSq - 0.02f) / 0.16f).coerceIn(0f, 1f) else 0f
        val gallop = if (moveAmp > 0.01f) sin(walkCycle * 1.4f) * moveAmp else 0f
        val wp = if (state == EnemyAiState.WINDUP) telegraphProgress.coerceIn(0f, 1f) else 0f
        val lunge = swingAnim.coerceIn(0f, 1f)
        val bodyY = 0.34f - wp * 0.09f + lunge * 0.10f + abs(gallop) * 0.03f
        val bodyPitch = wp * 14f - lunge * 16f

        // Bone 0: Hound body (+ collar baked)
        val b0 = 0
        setIdentity(outBones, b0)
        translate(outBones, b0, 0f, bodyY, 0f)
        rotateX(outBones, b0, bodyPitch)

        // Bone 1: Head
        val b1 = 1 * 16
        copyMatrix(outBones, b0, outBones, b1)
        translate(outBones, b1, 0f, 0.08f, 0.42f)
        rotateX(outBones, b1, -bodyPitch * 0.6f + (if (state == EnemyAiState.STUNNED) 18f else 0f))

        // Bone 2: Tail
        val b2 = 2 * 16
        copyMatrix(outBones, b0, outBones, b2)
        translate(outBones, b2, 0f, 0.06f, -0.34f)
        rotateX(outBones, b2, -42f + sin(time * 9f + id) * 14f)
        rotateZ(outBones, b2, sin(time * 12f + id) * 12f)

        // Bones 3..6: 4 galloping legs
        val fSwing = gallop * 34f
        val b3 = 3 * 16
        copyMatrix(outBones, b0, outBones, b3)
        translate(outBones, b3, -0.11f, -0.02f, 0.25f)
        rotateX(outBones, b3, fSwing)

        val b4 = 4 * 16
        copyMatrix(outBones, b0, outBones, b4)
        translate(outBones, b4, 0.11f, -0.02f, 0.25f)
        rotateX(outBones, b4, -fSwing)

        val b5 = 5 * 16
        copyMatrix(outBones, b0, outBones, b5)
        translate(outBones, b5, -0.11f, -0.02f, -0.24f)
        rotateX(outBones, b5, -fSwing)

        val b6 = 6 * 16
        copyMatrix(outBones, b0, outBones, b6)
        translate(outBones, b6, 0.11f, -0.02f, -0.24f)
        rotateX(outBones, b6, fSwing)

        for (i in 7 until BONE_COUNT) {
            setIdentity(outBones, i * 16)
        }
    }
}
