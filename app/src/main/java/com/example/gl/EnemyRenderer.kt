package com.example.gl

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.game.EnemyAiState
import com.example.game.EnemySim
import com.example.model.EnemyKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Articulated dark-medieval NPC & boss skeletal renderer reusing `HeroMeshSet` anatomical limbs
 * plus dedicated `EnemyMeshSet` silhouettes, hoods, robes, armor, hounds, and weapons.
 * All melee weapons align their sharp/striking face forward along the attack path.
 */
class EnemyRenderer(
    private val heroMeshes: HeroMeshSet,
    private val enemyMeshes: EnemyMeshSet,
    private val heroTex: HeroTextures
) {
    private val stack = Array(14) { FloatArray(16) }
    private var top = 0
    private val mvp = FloatArray(16)
    private val boneMatrices = FloatArray(SkinnedBoneMath.TOTAL_BONE_FLOATS)
    private val skinnedModel = FloatArray(16)

    private fun push() {
        val next = top + 1
        System.arraycopy(stack[top], 0, stack[next], 0, 16)
        top = next
    }

    private fun pop() {
        if (top > 0) top--
    }

    private fun translate(x: Float, y: Float, z: Float) = Matrix.translateM(stack[top], 0, x, y, z)
    private fun rotX(deg: Float) { if (deg != 0f) Matrix.rotateM(stack[top], 0, deg, 1f, 0f, 0f) }
    private fun rotY(deg: Float) { if (deg != 0f) Matrix.rotateM(stack[top], 0, deg, 0f, 1f, 0f) }
    private fun rotZ(deg: Float) { if (deg != 0f) Matrix.rotateM(stack[top], 0, deg, 0f, 0f, 1f) }
    private fun scale(sx: Float, sy: Float, sz: Float) = Matrix.scaleM(stack[top], 0, sx, sy, sz)

    private fun emit(
        lit: LitProgram, vpMatrix: FloatArray, mesh: GlMesh, texId: Int,
        r: Float, g: Float, b: Float, spec: Float, flash: Float
    ) {
        lit.draw(mesh, stack[top], vpMatrix, texId, r, g, b, spec, flash)
    }

    private fun emitScaled(
        lit: LitProgram, vpMatrix: FloatArray, mesh: GlMesh, texId: Int,
        tx: Float, ty: Float, tz: Float, sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, spec: Float, flash: Float
    ) {
        push(); translate(tx, ty, tz); scale(sx, sy, sz)
        emit(lit, vpMatrix, mesh, texId, r, g, b, spec, flash)
        pop()
    }

    fun draw(
        lit: LitProgram,
        vpMatrix: FloatArray,
        textures: TextureAtlas,
        e: EnemySim,
        time: Float,
        groundY: Float = 0f,
        renderX: Float = e.x,
        renderZ: Float = e.z,
        renderYaw: Float = e.yaw,
        renderWalkCycle: Float = e.walkCycle,
        skinnedLit: SkinnedLitProgram? = null,
        skinnedCache: EnemySkinnedCache? = null,
        useSkinned: Boolean = false
    ) {
        if (useSkinned && skinnedLit != null && skinnedCache != null) {
            SkinnedBoneMath.computeEnemyModelMatrix(
                outModel = skinnedModel,
                renderX = renderX,
                groundY = groundY,
                renderZ = renderZ,
                renderYaw = renderYaw,
                kind = e.kind
            )
            SkinnedBoneMath.computeBoneMatrices(
                outBones = boneMatrices,
                e = e,
                time = time,
                renderWalkCycle = renderWalkCycle
            )
            val isHoundEye = e.kind == EnemyKind.HOUND && skinnedLit.activeShadowProgram == null
            if (isHoundEye) skinnedLit.setHoundEyeMode(2f)
            skinnedLit.draw(
                mesh = skinnedCache.meshFor(e.kind),
                modelMatrix = skinnedModel,
                vpMatrix = vpMatrix,
                boneMatrices = boneMatrices,
                texId = skinnedCache.atlasAlbedoTex,
                flash = e.hitFlash
            )
            if (isHoundEye) skinnedLit.setHoundEyeMode(0f)
            return
        }

        top = 0
        Matrix.setIdentityM(stack[0], 0)
        translate(renderX, groundY, renderZ)
        rotY(renderYaw * (180f / PI.toFloat()))

        if (e.kind == EnemyKind.HOUND) {
            drawHound(lit, vpMatrix, textures, e, time, renderWalkCycle)
            return
        }

        val sc = e.kind.scale * 0.90f
        scale(sc, sc, sc)

        val flash = e.hitFlash
        val speedSq = e.vx * e.vx + e.vz * e.vz
        val moveAmp = if (!e.isDummy && !e.stationary && (e.state == EnemyAiState.CHASE || e.state == EnemyAiState.IDLE)) ((speedSq - 0.02f) / 0.16f).coerceIn(0f, 1f) else 0f
        val isMoving = moveAmp > 0.01f
        val walkS = if (isMoving) sin(renderWalkCycle) * moveAmp else 0f
        val walkC = if (isMoving) cos(renderWalkCycle) * moveAmp else 0f
        val breath = if (e.isDummy) 0f else sin(time * 2.4f + e.id * 1.7f) * 0.022f

        val wp = if (e.state == EnemyAiState.WINDUP) e.telegraphProgress.coerceIn(0f, 1f) else 0f
        val sw = e.swingAnim.coerceIn(0f, 1f)
        val isOverhead = e.telegraphActive && e.telegraphIsOverhead
        val isCircle = e.telegraphActive && e.telegraphIsCircle
        val isCone = e.telegraphActive && e.telegraphIsCone
        val isRanged = e.kind.isRanged

        val staggerYaw = if (e.state == EnemyAiState.STUNNED) sin(time * 14f + e.id) * 14f else 0f
        val staggerPitch = if (e.state == EnemyAiState.STUNNED) -14f else 0f
        val dummyWobblePitch = if (e.isDummy && flash > 0.02f) sin(time * 42f) * flash * 12f else 0f
        val dummyWobbleRoll = if (e.isDummy && flash > 0.02f) cos(time * 36f) * flash * 10f else 0f

        var rootY = breath * 0.25f * (1f - moveAmp) + kotlin.math.abs(walkC) * 0.032f
        var spinePitch = (if (e.isDummy) 0f else 3f + 6f * moveAmp) + dummyWobblePitch
        var spineYaw = walkS * 8f

        // Right weapon arm (+X)
        var rArmPitch = (-28f + breath * 18f) * (1f - moveAmp) + (-22f + walkS * 16f) * moveAmp
        var rArmRoll = 12f
        var rArmYaw = 0f
        var rElbow = -42f
        var wpnPitch = 52f
        var wpnRoll = 0f

        // Left offhand arm (-X)
        var lArmPitch = (-24f - breath * 14f) * (1f - moveAmp) + (-22f - walkS * 16f) * moveAmp
        var lArmRoll = -10f
        var lElbow = -38f

        when {
            e.state == EnemyAiState.STUNNED -> {
                rootY -= 0.05f
                spinePitch = -16f
                spineYaw = staggerYaw
                rArmPitch = 14f; rElbow = -22f; rArmRoll = 26f
                lArmPitch = 18f; lElbow = -24f; lArmRoll = -26f
            }
            isRanged && e.state == EnemyAiState.WINDUP -> {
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
            e.state == EnemyAiState.WINDUP -> {
                // Forward spear thrust coil
                spineYaw = -28f * wp
                rArmPitch = -68f; rArmYaw = -22f * wp; rElbow = -22f
                lArmPitch = -56f; lElbow = -52f
                wpnPitch = 8f
            }
            sw > 0.02f -> {
                val follow = 1f - sw
                if (e.kind == EnemyKind.SPEARMAN) {
                    spinePitch = 14f * sw
                    rArmPitch = -86f; rElbow = -12f + 10f * follow
                    wpnPitch = 4f
                } else {
                    spinePitch = 18f * sw
                    spineYaw = 38f * follow - 26f * sw
                    rArmPitch = -48f + 68f * follow; rArmYaw = 34f * follow; rElbow = -18f
                    wpnPitch = 42f - 28f * follow
                    wpnRoll = if (e.telegraphIsCone) 82f * sw else 0f
                }
            }
        }

        val skinR = 0.72f; val skinG = 0.56f; val skinB = 0.46f
        val (torsoTex, tr, tg, tb, tSpec) = when (e.kind) {
            EnemyKind.LOOTER -> Quint(textures.looterGambesonTex, 0.92f, 0.88f, 0.84f, 0.14f)
            EnemyKind.CROSSBOWMAN -> Quint(textures.crossbowmanLeatherTex, 0.94f, 0.96f, 0.92f, 0.22f)
            EnemyKind.ZEALOT -> Quint(textures.zealotRobeTex, 0.92f, 0.88f, 0.88f, 0.08f)
            EnemyKind.SPEARMAN -> Quint(heroTex.chainmail, 0.62f, 0.64f, 0.68f, 0.48f)
            EnemyKind.EXECUTIONER -> Quint(heroTex.plateSteel, 0.30f, 0.26f, 0.28f, 0.56f)
            EnemyKind.BOSS_WARDEN -> Quint(textures.wardenPlateTex, 0.96f, 0.94f, 0.90f, 0.74f)
            EnemyKind.BOSS_INQUISITOR -> Quint(textures.inquisitorPlateTex, 0.96f, 0.92f, 0.92f, 0.78f)
            EnemyKind.HOUND -> Quint(heroTex.leather, 0.30f, 0.22f, 0.18f, 0.10f)
            EnemyKind.GRAVEDIGGER -> Quint(textures.gravediggerTex, 0.92f, 0.88f, 0.84f, 0.12f)
            EnemyKind.ARMORED_GUARD -> Quint(textures.armoredGuardTex, 0.90f, 0.92f, 0.95f, 0.72f)
            EnemyKind.TRAINING_DUMMY -> Quint(heroTex.leather, 0.62f, 0.46f, 0.26f, 0.12f)
        }
        val armored = e.kind.isBoss || e.kind.isElite
        val legTex = when (e.kind) {
            EnemyKind.BOSS_WARDEN -> textures.wardenPlateTex
            EnemyKind.BOSS_INQUISITOR -> textures.inquisitorPlateTex
            EnemyKind.ARMORED_GUARD -> textures.armoredGuardTex
            else -> if (armored) heroTex.plateSteel else heroTex.trousers
        }
        val lr = if (e.kind == EnemyKind.BOSS_WARDEN || e.kind == EnemyKind.BOSS_INQUISITOR) 0.90f else if (e.kind == EnemyKind.ARMORED_GUARD) 0.86f else if (e.kind.isBoss) 0.48f else 0.26f
        val lg = if (e.kind == EnemyKind.BOSS_WARDEN || e.kind == EnemyKind.BOSS_INQUISITOR) 0.88f else if (e.kind == EnemyKind.ARMORED_GUARD) 0.88f else if (e.kind.isBoss) 0.50f else 0.22f
        val lb = if (e.kind == EnemyKind.BOSS_WARDEN || e.kind == EnemyKind.BOSS_INQUISITOR) 0.86f else if (e.kind == EnemyKind.ARMORED_GUARD) 0.92f else if (e.kind.isBoss) 0.52f else 0.20f

        // Root / Pelvis
        push()
        translate(0f, 0.94f + rootY, 0f)
        rotY(spineYaw * 0.3f)
        rotX(staggerPitch * 0.3f)

        emit(lit, vpMatrix, heroMeshes.pelvis, heroTex.trousers, 0.24f, 0.21f, 0.19f, 0.08f, flash)
        if (e.kind == EnemyKind.ZEALOT || e.kind == EnemyKind.BOSS_INQUISITOR) {
            emit(lit, vpMatrix, enemyMeshes.robeSkirt, textures.zealotRobeTex, 0.90f, 0.85f, 0.85f, 0.06f, flash)
        } else if (e.kind == EnemyKind.EXECUTIONER) {
            emit(lit, vpMatrix, enemyMeshes.apron, textures.executionerApronTex, 0.92f, 0.88f, 0.86f, 0.18f, flash)
        } else if (e.kind == EnemyKind.SPEARMAN || e.kind == EnemyKind.BOSS_WARDEN || e.kind == EnemyKind.ARMORED_GUARD) {
            emit(lit, vpMatrix, heroMeshes.skirt, heroTex.chainmail, 0.56f, 0.58f, 0.62f, 0.44f, flash)
        } else if (e.kind == EnemyKind.GRAVEDIGGER) {
            emit(lit, vpMatrix, enemyMeshes.robeSkirt, textures.gravediggerTex, 0.86f, 0.82f, 0.78f, 0.08f, flash)
        }
        emitScaled(lit, vpMatrix, heroMeshes.belt, heroTex.leather, 0f, 0.10f, 0f, 1.0f, 1.0f, 1.0f, 0.28f, 0.19f, 0.13f, 0.20f, flash)

        // Legs or wooden sparring stand for Training Dummy
        if (e.kind == EnemyKind.TRAINING_DUMMY) {
            emitScaled(lit, vpMatrix, heroMeshes.cylinder, textures.oakBark, 0f, -0.45f, 0f, 0.17f, 0.90f, 0.17f, 0.62f, 0.48f, 0.34f, 0.06f, flash)
            emitScaled(lit, vpMatrix, heroMeshes.cube, textures.wood, 0f, -0.89f, 0f, 0.64f, 0.08f, 0.16f, 0.40f, 0.27f, 0.16f, 0.06f, flash)
            emitScaled(lit, vpMatrix, heroMeshes.cube, textures.wood, 0f, -0.89f, 0f, 0.16f, 0.08f, 0.64f, 0.40f, 0.27f, 0.16f, 0.06f, flash)
        } else {
            val lThigh = 6f * (1f - moveAmp) - walkS * 28f
            val rThigh = -6f * (1f - moveAmp) + walkS * 28f
            val lKnee = 6f * (1f - moveAmp) + (-walkC).coerceAtLeast(0f) * 32f
            val rKnee = 6f * (1f - moveAmp) + walkC.coerceAtLeast(0f) * 32f
            drawLeg(lit, vpMatrix, -0.112f, lThigh, lKnee, legTex, lr, lg, lb, e.kind.isBoss || e.kind.isElite, flash)
            drawLeg(lit, vpMatrix, 0.112f, rThigh, rKnee, legTex, lr, lg, lb, e.kind.isBoss || e.kind.isElite, flash)
        }

        // Torso
        push()
        translate(0f, 0.105f, 0f)
        rotY(spineYaw)
        rotX(spinePitch)
        if (dummyWobbleRoll != 0f) rotZ(dummyWobbleRoll)
        emit(lit, vpMatrix, heroMeshes.torso, torsoTex, tr, tg, tb, tSpec, flash)
        if (e.kind == EnemyKind.GRAVEDIGGER) {
            emit(lit, vpMatrix, enemyMeshes.tatteredMantle, textures.gravediggerTex, 0.88f, 0.84f, 0.80f, 0.10f, flash)
        } else if (e.kind == EnemyKind.ZEALOT) {
            emit(lit, vpMatrix, enemyMeshes.tatteredMantle, textures.zealotRobeTex, 0.94f, 0.90f, 0.90f, 0.08f, flash)
        } else if (e.kind == EnemyKind.BOSS_INQUISITOR) {
            emit(lit, vpMatrix, enemyMeshes.inquisitorStole, textures.zealotRobeTex, 0.96f, 0.90f, 0.86f, 0.10f, flash)
        }
        if (armored) {
            val cuirassTex = when (e.kind) {
                EnemyKind.BOSS_WARDEN -> textures.wardenPlateTex
                EnemyKind.BOSS_INQUISITOR -> textures.inquisitorPlateTex
                EnemyKind.ARMORED_GUARD -> textures.armoredGuardTex
                else -> heroTex.plateSteel
            }
            val crBoost = if (cuirassTex == heroTex.plateSteel) tr * 1.05f else 0.96f
            val cgBoost = if (cuirassTex == heroTex.plateSteel) tg * 1.02f else 0.94f
            val cbBoost = if (cuirassTex == heroTex.plateSteel) tb * 1.02f else 0.94f
            emit(lit, vpMatrix, heroMeshes.cuirassPlate, cuirassTex, crBoost, cgBoost, cbBoost, tSpec, flash)
            // Flowing tattered cape on elites & bosses
            push()
            translate(0f, 0.485f, -0.165f)
            rotX(10f + (if (isMoving) 16f else 0f) + kotlin.math.abs(walkS) * 6f)
            val cr = if (e.kind == EnemyKind.BOSS_WARDEN) 0.26f else 0.46f
            val cg = if (e.kind == EnemyKind.BOSS_WARDEN) 0.24f else 0.09f
            val cb = if (e.kind == EnemyKind.BOSS_WARDEN) 0.28f else 0.09f
            emit(lit, vpMatrix, heroMeshes.capeTop, heroTex.woolCloak, cr, cg, cb, 0.05f, flash)
            translate(0f, -0.42f, -0.05f)
            rotX(8f + walkC * 6f)
            emit(lit, vpMatrix, heroMeshes.capeLower, heroTex.woolCloak, cr * 0.88f, cg * 0.88f, cb * 0.88f, 0.05f, flash)
            pop()
        }

        // Neck & Headgear
        push()
        translate(0f, 0.520f, 0.008f)
        rotY(-spineYaw * 0.35f)
        emit(lit, vpMatrix, heroMeshes.neck, heroTex.skin, skinR, skinG, skinB, 0.08f, flash)
        translate(0f, 0.070f, 0.006f)
        drawEnemyHead(lit, vpMatrix, textures, e.kind, skinR, skinG, skinB, flash)
        pop()

        // Right arm (+X, weapon hand for NPCs)
        push()
        translate(0.244f, 0.435f, 0f)
        drawArmCap(lit, vpMatrix, e.kind, torsoTex, tr, tg, tb, tSpec, 1f, flash)
        rotX(rArmPitch); rotZ(rArmRoll); rotY(rArmYaw)
        emit(lit, vpMatrix, heroMeshes.upperArm, torsoTex, tr, tg, tb, tSpec * 0.8f, flash)
        translate(0f, -0.31f, 0f); rotX(rElbow)
        val bracerTex = if (armored) torsoTex else heroTex.leather
        emit(lit, vpMatrix, heroMeshes.forearm, bracerTex, if (armored) tr else 0.32f, if (armored) tg else 0.22f, if (armored) tb else 0.16f, if (armored) tSpec else 0.22f, flash)
        translate(0f, -0.29f, 0f)
        emit(lit, vpMatrix, heroMeshes.gauntlet, bracerTex, 0.28f, 0.24f, 0.22f, 0.32f, flash)
        drawEnemyWeapon(lit, vpMatrix, textures, e.kind, wpnPitch, wpnRoll, flash)
        pop()

        // Left arm (-X, offhand / buckler / bracing)
        push()
        translate(-0.244f, 0.435f, 0f)
        drawArmCap(lit, vpMatrix, e.kind, torsoTex, tr, tg, tb, tSpec, -1f, flash)
        rotX(lArmPitch); rotZ(lArmRoll)
        emit(lit, vpMatrix, heroMeshes.upperArm, torsoTex, tr, tg, tb, tSpec * 0.8f, flash)
        translate(0f, -0.31f, 0f); rotX(lElbow)
        emit(lit, vpMatrix, heroMeshes.forearm, bracerTex, if (armored) tr else 0.32f, if (armored) tg else 0.22f, if (armored) tb else 0.16f, if (armored) tSpec else 0.22f, flash)
        translate(0f, -0.29f, 0f)
        emit(lit, vpMatrix, heroMeshes.gauntlet, bracerTex, 0.28f, 0.24f, 0.22f, 0.32f, flash)
        if (e.kind == EnemyKind.SPEARMAN) {
            push()
            translate(-0.07f, 0.08f, 0.04f)
            rotX(90f)
            emit(lit, vpMatrix, heroMeshes.shieldBuckler.body, heroTex.shieldWood, 0.42f, 0.42f * 0.8f, 0.42f * 0.6f, 0.16f, flash)
            emit(lit, vpMatrix, heroMeshes.shieldBuckler.trim, heroTex.plateSteel, 0.70f, 0.72f, 0.76f, 0.75f, flash)
            pop()
        }
        pop()

        pop() // spine
        pop() // pelvis
    }

    private fun drawArmCap(
        lit: LitProgram, vpMatrix: FloatArray, kind: EnemyKind,
        torsoTex: Int, tr: Float, tg: Float, tb: Float, tSpec: Float, sign: Float, flash: Float
    ) {
        emitScaled(lit, vpMatrix, heroMeshes.deltoidCap, torsoTex, -sign * 0.01f, 0f, 0f, 1.0f, 1.0f, 1.0f, tr, tg, tb, tSpec * 0.7f, flash)
        if (kind.isBoss || kind.isElite) {
            val pr = if (torsoTex == heroTex.plateSteel) 0.54f else 0.96f
            val pg = if (torsoTex == heroTex.plateSteel) 0.46f else 0.94f
            val pb = if (torsoTex == heroTex.plateSteel) 0.42f else 0.92f
            emitScaled(lit, vpMatrix, heroMeshes.pauldron, torsoTex, sign * 0.02f, 0.028f, 0f, 1.18f, 1.16f, 1.18f, pr, pg, pb, 0.76f, flash)
        } else if (kind == EnemyKind.SPEARMAN) {
            emitScaled(lit, vpMatrix, heroMeshes.pauldron, heroTex.plateSteel, sign * 0.015f, 0.020f, 0f, 0.85f, 0.84f, 0.85f, 0.58f, 0.60f, 0.64f, 0.62f, flash)
        }
    }

    private fun drawLeg(
        lit: LitProgram, vpMatrix: FloatArray, hipX: Float, thighPitch: Float, kneePitch: Float,
        legTex: Int, lr: Float, lg: Float, lb: Float, armored: Boolean, flash: Float
    ) {
        push()
        translate(hipX, 0f, 0f)
        rotX(thighPitch)
        emit(lit, vpMatrix, heroMeshes.thigh, legTex, lr, lg, lb, if (armored) 0.56f else 0.08f, flash)
        translate(0f, -0.44f, 0f)
        rotX(kneePitch)
        emit(lit, vpMatrix, heroMeshes.calf, if (armored) legTex else heroTex.leather, if (armored) lr else 0.28f, if (armored) lg else 0.20f, if (armored) lb else 0.14f, if (armored) 0.60f else 0.22f, flash)
        translate(0f, -0.425f, 0f)
        emit(lit, vpMatrix, heroMeshes.boot, heroTex.leather, 0.24f, 0.18f, 0.14f, 0.22f, flash)
        pop()
    }

    private fun drawEnemyHead(
        lit: LitProgram, vpMatrix: FloatArray, textures: TextureAtlas, kind: EnemyKind,
        skinR: Float, skinG: Float, skinB: Float, flash: Float
    ) {
        emit(lit, vpMatrix, heroMeshes.head, heroTex.skin, skinR, skinG, skinB, 0.08f, flash)
        when (kind) {
            EnemyKind.LOOTER -> {
                emit(lit, vpMatrix, enemyMeshes.looterCap, textures.looterGambesonTex, 0.92f, 0.88f, 0.84f, 0.10f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.browRidge, heroTex.skin, 0f, 0.160f, 0.092f, 0.90f, 0.88f, 0.88f, skinR * 0.86f, skinG * 0.82f, skinB * 0.78f, 0.08f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.nose, heroTex.skin, 0f, 0.114f, 0.100f, 0.95f, 1.0f, 1.0f, skinR * 0.95f, skinG * 0.90f, skinB * 0.86f, 0.08f, flash)
            }
            EnemyKind.CROSSBOWMAN -> {
                emit(lit, vpMatrix, heroMeshes.hoodCowl, textures.crossbowmanLeatherTex, 0.94f, 0.96f, 0.92f, 0.18f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.browRidge, heroTex.skin, 0f, 0.158f, 0.092f, 0.90f, 0.86f, 0.88f, skinR * 0.86f, skinG * 0.82f, skinB * 0.78f, 0.08f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.nose, heroTex.skin, 0f, 0.114f, 0.100f, 0.95f, 1.0f, 1.0f, skinR * 0.95f, skinG * 0.90f, skinB * 0.86f, 0.08f, flash)
            }
            EnemyKind.ZEALOT -> {
                emit(lit, vpMatrix, enemyMeshes.hoodPointed, textures.zealotRobeTex, 0.94f, 0.90f, 0.90f, 0.06f, flash)
            }
            EnemyKind.SPEARMAN -> {
                emit(lit, vpMatrix, heroMeshes.helmKettle, heroTex.plateSteel, 0.62f, 0.64f, 0.68f, 0.68f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.browRidge, heroTex.skin, 0f, 0.136f, 0.094f, 0.85f, 0.75f, 0.85f, skinR * 0.85f, skinG * 0.80f, skinB * 0.75f, 0.08f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.nose, heroTex.skin, 0f, 0.108f, 0.100f, 0.95f, 0.95f, 0.95f, skinR * 0.92f, skinG * 0.88f, skinB * 0.84f, 0.08f, flash)
            }
            EnemyKind.EXECUTIONER -> {
                emit(lit, vpMatrix, enemyMeshes.hoodPointed, textures.executionerApronTex, 0.84f, 0.80f, 0.78f, 0.16f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.cube, heroTex.plateSteel, 0f, 0.132f, 0.116f, 0.14f, 0.025f, 0.018f, 0.06f, 0.05f, 0.05f, 0.04f, flash)
            }
            EnemyKind.BOSS_WARDEN -> {
                emit(lit, vpMatrix, enemyMeshes.crownGreathelm, textures.wardenPlateTex, 0.96f, 0.94f, 0.90f, 0.84f, flash)
                emit(lit, vpMatrix, enemyMeshes.helmCrest, heroTex.woolCloak, 0.62f, 0.14f, 0.14f, 0.08f, flash)
            }
            EnemyKind.BOSS_INQUISITOR -> {
                emit(lit, vpMatrix, enemyMeshes.miterGreathelm, textures.inquisitorPlateTex, 0.96f, 0.92f, 0.92f, 0.84f, flash)
                emit(lit, vpMatrix, enemyMeshes.miterCrest, heroTex.plateSteel, 0.88f, 0.72f, 0.34f, 0.86f, flash)
            }
            EnemyKind.HOUND -> Unit
            EnemyKind.GRAVEDIGGER -> {
                emit(lit, vpMatrix, enemyMeshes.gravediggerHat, textures.gravediggerTex, 0.90f, 0.86f, 0.82f, 0.12f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.browRidge, heroTex.skin, 0f, 0.156f, 0.092f, 0.88f, 0.82f, 0.86f, skinR * 0.85f, skinG * 0.80f, skinB * 0.75f, 0.08f, flash)
                emitScaled(lit, vpMatrix, heroMeshes.nose, heroTex.skin, 0f, 0.112f, 0.100f, 0.95f, 0.95f, 0.95f, skinR * 0.92f, skinG * 0.88f, skinB * 0.84f, 0.08f, flash)
            }
            EnemyKind.ARMORED_GUARD -> {
                emit(lit, vpMatrix, enemyMeshes.helmArmetVisor, textures.armoredGuardTex, 0.90f, 0.92f, 0.95f, 0.78f, flash)
                emit(lit, vpMatrix, enemyMeshes.helmCrest, heroTex.woolCloak, 0.50f, 0.14f, 0.14f, 0.08f, flash)
            }
            EnemyKind.TRAINING_DUMMY -> {
                emitScaled(lit, vpMatrix, heroMeshes.hairCap, heroTex.leather, 0f, -0.01f, 0f, 1.12f, 1.14f, 1.12f, 0.62f, 0.48f, 0.28f, 0.08f, flash)
                emit(lit, vpMatrix, heroMeshes.helmKettle, heroTex.plateSteel, 0.46f, 0.48f, 0.52f, 0.55f, flash)
            }
        }
    }

    private fun drawEnemyWeapon(
        lit: LitProgram, vpMatrix: FloatArray, textures: TextureAtlas,
        kind: EnemyKind, pitch: Float, roll: Float, flash: Float
    ) {
        push()
        translate(0f, -0.04f, 0.03f)
        rotX(pitch)
        rotZ(roll)
        rotZ(-90f) // Edge-forward alignment matching hero weapons
        fun emitCylZ(
            lx: Float, ly: Float, lz: Float,
            diamX: Float, diamY: Float, lenZ: Float,
            texId: Int, r: Float, g: Float, b: Float, spec: Float
        ) {
            push()
            translate(lx, ly, lz)
            rotX(90f)
            scale(diamX, lenZ, diamY)
            emit(lit, vpMatrix, heroMeshes.cylinder, texId, r, g, b, spec, flash)
            pop()
        }
        when (kind) {
            EnemyKind.LOOTER -> {
                emitCylZ(0f, 0f, 0.24f, 0.048f, 0.048f, 0.64f, textures.wood, 0.44f, 0.30f, 0.18f, 0.10f)
                push(); translate(0f, 0f, 0.42f); rotX(90f)
                emit(lit, vpMatrix, enemyMeshes.clubHead, textures.wood, 0.40f, 0.27f, 0.16f, 0.12f, flash)
                pop()
            }
            EnemyKind.CROSSBOWMAN -> {
                rotZ(90f)
                emitCylZ(0f, 0f, 0.14f, 0.055f, 0.055f, 0.62f, textures.wood, 0.40f, 0.26f, 0.16f, 0.14f)
                push(); translate(0f, 0.02f, 0.38f)
                emit(lit, vpMatrix, enemyMeshes.crossbowProd, heroTex.plateSteel, 0.56f, 0.58f, 0.62f, 0.68f, flash)
                pop()
            }
            EnemyKind.ZEALOT -> {
                emitCylZ(0f, 0f, 0.30f, 0.048f, 0.048f, 0.88f, textures.wood, 0.36f, 0.22f, 0.14f, 0.14f)
                push(); translate(0f, 0f, 0.78f)
                emit(lit, vpMatrix, enemyMeshes.morningstar, heroTex.plateSteel, 0.52f, 0.48f, 0.46f, 0.74f, flash)
                pop()
            }
            EnemyKind.SPEARMAN -> {
                emitCylZ(0f, 0f, 0.46f, 0.048f, 0.048f, 1.56f, textures.wood, 0.44f, 0.30f, 0.18f, 0.14f)
                push(); translate(0f, 0f, 1.24f)
                emit(lit, vpMatrix, enemyMeshes.spearHead, heroTex.bladeSteel, 0.86f, 0.88f, 0.92f, 0.86f, flash)
                pop()
            }
            EnemyKind.EXECUTIONER -> {
                emitCylZ(0f, 0f, 0.42f, 0.060f, 0.060f, 1.44f, textures.wood, 0.32f, 0.21f, 0.14f, 0.12f)
                push(); translate(0f, 0f, 0.96f)
                emit(lit, vpMatrix, enemyMeshes.executionerAxe, heroTex.bladeSteel, 0.76f, 0.74f, 0.74f, 0.84f, flash)
                pop()
            }
            EnemyKind.BOSS_WARDEN -> {
                emitCylZ(0f, 0f, 0.44f, 0.066f, 0.066f, 1.52f, textures.wood, 0.34f, 0.22f, 0.14f, 0.16f)
                push(); translate(0f, 0f, 1.06f)
                emit(lit, vpMatrix, enemyMeshes.warhammerHead, heroTex.plateSteel, 0.78f, 0.74f, 0.66f, 0.88f, flash)
                pop()
            }
            EnemyKind.BOSS_INQUISITOR -> {
                emitCylZ(0f, 0f, 0.56f, 0.058f, 0.058f, 1.88f, textures.wood, 0.28f, 0.16f, 0.14f, 0.18f)
                push(); translate(0f, 0f, 1.38f)
                emit(lit, vpMatrix, heroMeshes.halberdHead, heroTex.bladeSteel, 0.88f, 0.84f, 0.82f, 0.92f, flash)
                pop()
            }
            EnemyKind.HOUND -> Unit
            EnemyKind.GRAVEDIGGER -> {
                // Undo rotZ(-90), orient gravedigger_shovel.obj (+Y=handle, -Y=blade) so spade blade faces forward (+Z)
                rotZ(90f)
                rotX(-90f)
                translate(0f, -0.84f, 0f)
                emit(lit, vpMatrix, textures.shovelMesh, textures.shovelTex, 0.96f, 0.94f, 0.90f, 0.48f, flash)
            }
            EnemyKind.ARMORED_GUARD -> {
                emitCylZ(0f, 0f, 0.52f, 0.058f, 0.058f, 1.76f, textures.wood, 0.34f, 0.22f, 0.14f, 0.16f)
                push(); translate(0f, 0f, 1.32f)
                emit(lit, vpMatrix, heroMeshes.halberdHead, heroTex.bladeSteel, 0.86f, 0.88f, 0.92f, 0.90f, flash)
                pop()
            }
            EnemyKind.TRAINING_DUMMY -> {
                emitCylZ(0f, 0f, 0.38f, 0.080f, 0.080f, 1.02f, textures.wood, 0.54f, 0.38f, 0.20f, 0.12f)
                emitCylZ(0f, 0f, 0.74f, 0.115f, 0.115f, 0.32f, heroTex.leather, 0.58f, 0.40f, 0.22f, 0.10f)
            }
        }
        pop()
    }

    private fun drawHound(
        lit: LitProgram,
        vpMatrix: FloatArray,
        textures: TextureAtlas,
        e: EnemySim,
        time: Float,
        renderWalkCycle: Float = e.walkCycle
    ) {
        val sc = 0.98f
        val flash = e.hitFlash
        val speedSq = e.vx * e.vx + e.vz * e.vz
        val moveAmp = if (e.state == EnemyAiState.CHASE || e.state == EnemyAiState.IDLE) ((speedSq - 0.02f) / 0.16f).coerceIn(0f, 1f) else 0f
        val gallop = if (moveAmp > 0.01f) sin(renderWalkCycle * 1.4f) * moveAmp else 0f
        val wp = if (e.state == EnemyAiState.WINDUP) e.telegraphProgress.coerceIn(0f, 1f) else 0f
        val lunge = e.swingAnim.coerceIn(0f, 1f)
        val bodyY = 0.34f - wp * 0.09f + lunge * 0.10f + kotlin.math.abs(gallop) * 0.03f
        val bodyPitch = wp * 14f - lunge * 16f

        scale(sc, sc, sc)
        push()
        translate(0f, bodyY, 0f)
        rotX(bodyPitch)

        val isShadowPass = lit.activeShadowProgram != null
        // Muscular brindled dark coat + iron studded collar (kept on houndTex to avoid mid-wolf texture churn)
        emit(lit, vpMatrix, enemyMeshes.houndBody, textures.houndTex, 0.88f, 0.84f, 0.80f, 0.10f, flash)
        if (!isShadowPass) {
            push(); translate(0f, 0.04f, 0.32f); rotX(78f)
            emit(lit, vpMatrix, enemyMeshes.houndCollar, textures.houndTex, 0.34f, 0.34f, 0.38f, 0.65f, flash)
            pop()
        }

        // Unified head + snout + pointed ears (shader-emissive red eyes)
        push()
        translate(0f, 0.08f, 0.42f)
        rotX(-bodyPitch * 0.6f + (if (e.state == EnemyAiState.STUNNED) 18f else 0f))
        if (!isShadowPass) lit.setHoundEyeMode(1f)
        emit(lit, vpMatrix, enemyMeshes.houndHead, textures.houndTex, 0.82f, 0.78f, 0.74f, 0.11f, flash)
        if (!isShadowPass) lit.setHoundEyeMode(0f)
        pop()

        // Tail (skipped in shadow pass as sub-texel)
        if (!isShadowPass) {
            push()
            translate(0f, 0.06f, -0.34f)
            rotX(-42f + sin(time * 9f + e.id) * 14f)
            rotZ(sin(time * 12f + e.id) * 12f)
            emit(lit, vpMatrix, enemyMeshes.houndTail, textures.houndTex, 0.78f, 0.74f, 0.70f, 0.08f, flash)
            pop()
        }

        // 4 galloping legs (opposite diagonal gait)
        val fSwing = gallop * 34f
        fun leg(lx: Float, lz: Float, pitch: Float) {
            push(); translate(lx, -0.02f, lz); rotX(pitch)
            emit(lit, vpMatrix, enemyMeshes.houndLeg, textures.houndTex, 0.78f, 0.74f, 0.70f, 0.08f, flash)
            pop()
        }
        leg(-0.11f, 0.25f, fSwing)
        leg(0.11f, 0.25f, -fSwing)
        leg(-0.11f, -0.24f, -fSwing)
        leg(0.11f, -0.24f, fSwing)
        pop()
    }

    private data class Quint(val tex: Int, val r: Float, val g: Float, val b: Float, val spec: Float)
    private fun HeroTextures.ironOrSteel(tex: HeroTextures): Int = tex.plateSteel
}
