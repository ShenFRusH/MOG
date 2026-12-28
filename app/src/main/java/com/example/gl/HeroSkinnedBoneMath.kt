package com.example.gl

import com.example.model.ArmorClass
import com.example.model.ArmorSetId
import com.example.model.GearItem
import com.example.model.HeroOrigin
import com.example.model.ItemRarity
import com.example.model.WeaponKind
import kotlin.math.PI
import kotlin.math.roundToInt

/**
 * Cache key determining when the hero's unified [SkinnedGlMesh] must be rebuilt.
 * Quantizing durability wear into 5% steps avoids per-hit VBO rebuilds while still
 * updating armor/weapon tarnish as durability drops below 45%.
 */
data class HeroSkinnedKey(
    val origin: HeroOrigin,
    val weaponKind: WeaponKind?,
    val weaponRarity: ItemRarity?,
    val weaponWearTier: Int,
    val offhandSet: ArmorSetId?,
    val offhandClass: ArmorClass?,
    val offhandRarity: ItemRarity?,
    val offhandWearTier: Int,
    val armorSet: ArmorSetId?,
    val armorClass: ArmorClass?,
    val armorRarity: ItemRarity?,
    val armorWearTier: Int,
    val helmSet: ArmorSetId?,
    val helmClass: ArmorClass?,
    val helmRarity: ItemRarity?,
    val helmWearTier: Int,
    val holdingTorch: Boolean,
    val holdingFlask: Boolean
) {
    companion object {
        fun wearTierOf(item: GearItem?): Int {
            if (item == null || item.maxDurability <= 0) return 20
            val r = item.durabilityRatio
            val tint = if (r >= 0.45f) 1.0f else 0.70f + (r / 0.45f) * 0.30f
            return (tint * 20f).roundToInt().coerceIn(14, 20)
        }

        fun fromEquipment(
            origin: HeroOrigin,
            weapon: GearItem?,
            offhand: GearItem?,
            armor: GearItem?,
            helm: GearItem?,
            holdingTorch: Boolean,
            holdingFlask: Boolean
        ): HeroSkinnedKey = HeroSkinnedKey(
            origin = origin,
            weaponKind = weapon?.weaponKind,
            weaponRarity = weapon?.rarity,
            weaponWearTier = wearTierOf(weapon),
            offhandSet = offhand?.armorSet,
            offhandClass = offhand?.armorClass,
            offhandRarity = offhand?.rarity,
            offhandWearTier = wearTierOf(offhand),
            armorSet = armor?.armorSet,
            armorClass = armor?.armorClass,
            armorRarity = armor?.rarity,
            armorWearTier = wearTierOf(armor),
            helmSet = helm?.armorSet,
            helmClass = helm?.armorClass,
            helmRarity = helm?.rarity,
            helmWearTier = wearTierOf(helm),
            holdingTorch = holdingTorch,
            holdingFlask = holdingFlask
        )
    }
}

/**
 * Pure-Kotlin 16-bone skeletal hierarchy matching [HeroRenderer] joints identically.
 * Contains zero `android.opengl` imports so JVM unit tests can validate transforms directly.
 *
 * Bone palette (16 = [SkinnedLitProgram.MAX_BONES]):
 * - `0`: Pelvis (root + hip tilt/twist, underwear/skirt/belt/fauld)
 * - `1`: Spine/Torso (breath-scaled torso/cuirass/brigandine/straps)
 * - `2`: Neck & Head / Helmet (child of unscaled spineBase)
 * - `3`: Left Upper Arm (weapon side, -X)
 * - `4`: Left Forearm & Hand
 * - `5`: Weapon (left hand grip + -90° Z edge-forward alignment)
 * - `6`: Right Upper Arm (offhand side, +X)
 * - `7`: Right Forearm & Hand (+ flask when drinking alongside a shield)
 * - `8`: Offhand (equipped shield OR held torch)
 * - `9`: Left Thigh (with pelvis twist/roll counter-compensation)
 * - `10`: Left Calf
 * - `11`: Left Foot / Boot / Sabaton
 * - `12`: Right Thigh
 * - `13`: Right Calf
 * - `14`: Right Foot / Boot / Sabaton
 * - `15`: Cloak / Cape (heavy & non-garrison medium armor)
 */
object HeroSkinnedBoneMath {
    const val BONE_COUNT = 16
    const val BONE_PELVIS = 0
    const val BONE_SPINE = 1
    const val BONE_HEAD = 2
    const val BONE_L_UPPER_ARM = 3
    const val BONE_L_FOREARM = 4
    const val BONE_WEAPON = 5
    const val BONE_R_UPPER_ARM = 6
    const val BONE_R_FOREARM = 7
    const val BONE_OFFHAND = 8
    const val BONE_L_THIGH = 9
    const val BONE_L_CALF = 10
    const val BONE_L_FOOT = 11
    const val BONE_R_THIGH = 12
    const val BONE_R_CALF = 13
    const val BONE_R_FOOT = 14
    const val BONE_CAPE = 15

    private val tmpSpineBase = FloatArray(16)
    private val tmpMat = FloatArray(16)
    private val RAD_TO_DEG = 180f / PI.toFloat()

    /** Resolves whether an offhand shield uses the compact buckler silhouette. */
    fun isBuckler(offhand: GearItem?): Boolean {
        if (offhand == null) return false
        val set = offhand.armorSet ?: when (offhand.armorClass ?: ArmorClass.MEDIUM) {
            ArmorClass.LIGHT -> ArmorSetId.SCOUT_LEATHER
            ArmorClass.MEDIUM -> ArmorSetId.GARRISON_MAIL
            ArmorClass.HEAVY -> ArmorSetId.IRON_VOW_PLATE
        }
        return set == ArmorSetId.SCOUT_LEATHER
    }

    /** Computes hero world model matrix + 16 bone matrices in hero-local space. */
    fun computeHeroBones(
        pose: HeroPose,
        groundY: Float,
        renderX: Float,
        renderZ: Float,
        renderYawRad: Float,
        armorClass: ArmorClass?,
        offhandIsBuckler: Boolean,
        modelOut: FloatArray,
        bonesOut: FloatArray,
        worldWeaponOut: FloatArray? = null,
        worldOffhandOut: FloatArray? = null
    ) {
        // World root matrix (identical to HeroRenderer.draw lines 210-214)
        SkinnedBoneMath.setIdentity(modelOut, 0)
        SkinnedBoneMath.translate(modelOut, 0, renderX, groundY, renderZ)
        SkinnedBoneMath.rotateY(modelOut, 0, renderYawRad * RAD_TO_DEG + pose.extraSpinYaw)
        SkinnedBoneMath.scale(modelOut, 0, 0.92f, 0.92f, 0.92f)

        // Bone 0: Pelvis
        val bPelvis = BONE_PELVIS * 16
        SkinnedBoneMath.setIdentity(bonesOut, bPelvis)
        SkinnedBoneMath.translate(bonesOut, bPelvis, pose.rootX, 0.94f + pose.rootY, pose.rootZ)
        SkinnedBoneMath.rotateY(bonesOut, bPelvis, pose.pelvisYaw)
        SkinnedBoneMath.rotateX(bonesOut, bPelvis, pose.pelvisPitch)
        SkinnedBoneMath.rotateZ(bonesOut, bPelvis, pose.pelvisRoll)

        // Unscaled spine base shared by neck, cape, arms (matches push/pop around breathScale)
        SkinnedBoneMath.copyMatrix(bonesOut, bPelvis, tmpSpineBase, 0)
        SkinnedBoneMath.translate(tmpSpineBase, 0, 0f, 0.105f, 0f)
        SkinnedBoneMath.rotateY(tmpSpineBase, 0, pose.spineYaw)
        SkinnedBoneMath.rotateX(tmpSpineBase, 0, pose.spinePitch)
        SkinnedBoneMath.rotateZ(tmpSpineBase, 0, pose.spineRoll)

        // Bone 1: Spine / Torso (breath-scaled)
        val bSpine = BONE_SPINE * 16
        SkinnedBoneMath.copyMatrix(tmpSpineBase, 0, bonesOut, bSpine)
        SkinnedBoneMath.scale(
            bonesOut,
            bSpine,
            pose.breathScale,
            1f + (pose.breathScale - 1f) * 0.4f,
            pose.breathScale
        )

        // Bone 15: Cape (unscaled spineBase child)
        val bCape = BONE_CAPE * 16
        val capeZ = if (armorClass == ArmorClass.HEAVY) -0.165f else -0.156f
        SkinnedBoneMath.copyMatrix(tmpSpineBase, 0, bonesOut, bCape)
        SkinnedBoneMath.translate(bonesOut, bCape, 0f, 0.485f, capeZ)
        SkinnedBoneMath.rotateX(bonesOut, bCape, pose.cloakUpperPitch)
        SkinnedBoneMath.rotateZ(bonesOut, bCape, pose.cloakRoll)

        // Bone 2: Neck & Head / Helm (head/helm offset +0, +0.070, +0.006 baked into rest space)
        val bHead = BONE_HEAD * 16
        SkinnedBoneMath.copyMatrix(tmpSpineBase, 0, bonesOut, bHead)
        SkinnedBoneMath.translate(bonesOut, bHead, 0f, 0.520f, 0.008f)
        SkinnedBoneMath.rotateY(bonesOut, bHead, pose.headYaw)
        SkinnedBoneMath.rotateX(bonesOut, bHead, pose.headPitch)

        // Bone 3: Left Upper Arm (-X weapon side)
        val bLArm = BONE_L_UPPER_ARM * 16
        SkinnedBoneMath.copyMatrix(tmpSpineBase, 0, bonesOut, bLArm)
        SkinnedBoneMath.translate(bonesOut, bLArm, -0.244f, 0.435f, 0f)
        SkinnedBoneMath.rotateX(bonesOut, bLArm, pose.leftArmPitch)
        SkinnedBoneMath.rotateZ(bonesOut, bLArm, pose.leftArmRoll)
        SkinnedBoneMath.rotateY(bonesOut, bLArm, pose.leftArmYaw)

        // Bone 4: Left Forearm & Hand (hand/gauntlet offset -0.29 baked into rest space)
        val bLFore = BONE_L_FOREARM * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bLArm, bonesOut, bLFore)
        SkinnedBoneMath.translate(bonesOut, bLFore, 0f, -0.31f, 0f)
        SkinnedBoneMath.rotateX(bonesOut, bLFore, pose.leftElbowPitch)

        // Bone 5: Weapon (edge-forward alignment -90° Z)
        val bWeapon = BONE_WEAPON * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bLFore, bonesOut, bWeapon)
        SkinnedBoneMath.translate(bonesOut, bWeapon, -0.01f, -0.33f, 0.03f)
        SkinnedBoneMath.rotateX(bonesOut, bWeapon, pose.weaponPitch)
        SkinnedBoneMath.rotateZ(bonesOut, bWeapon, pose.weaponRoll)
        SkinnedBoneMath.rotateY(bonesOut, bWeapon, pose.weaponYaw)
        SkinnedBoneMath.rotateZ(bonesOut, bWeapon, -90f)

        // Bone 6: Right Upper Arm (+X offhand side)
        val bRArm = BONE_R_UPPER_ARM * 16
        SkinnedBoneMath.copyMatrix(tmpSpineBase, 0, bonesOut, bRArm)
        SkinnedBoneMath.translate(bonesOut, bRArm, 0.244f, 0.435f, 0f)
        SkinnedBoneMath.rotateX(bonesOut, bRArm, pose.rightArmPitch)
        SkinnedBoneMath.rotateZ(bonesOut, bRArm, pose.rightArmRoll)
        SkinnedBoneMath.rotateY(bonesOut, bRArm, pose.rightArmYaw)

        // Bone 7: Right Forearm & Hand
        val bRFore = BONE_R_FOREARM * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bRArm, bonesOut, bRFore)
        SkinnedBoneMath.translate(bonesOut, bRFore, 0f, -0.31f, 0f)
        SkinnedBoneMath.rotateX(bonesOut, bRFore, pose.rightElbowPitch)

        // Bone 8: Offhand (shield OR held torch; flask sits on Bone 7 so both animate simultaneously)
        val bOff = BONE_OFFHAND * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bRFore, bonesOut, bOff)
        SkinnedBoneMath.translate(bonesOut, bOff, 0f, -0.29f, 0f)
        when {
            pose.holdingTorch -> {
                SkinnedBoneMath.translate(bonesOut, bOff, 0.02f, -0.02f, 0.05f)
                SkinnedBoneMath.rotateX(bonesOut, bOff, 108f + pose.torchPitchOffset)
            }
            pose.holdingFlask && !offhandIsBuckler -> {
                SkinnedBoneMath.translate(bonesOut, bOff, 0.085f, 0.21f, -0.01f)
                SkinnedBoneMath.rotateX(bonesOut, bOff, 90f)
                SkinnedBoneMath.rotateY(bonesOut, bOff, 232f)
            }
            offhandIsBuckler -> {
                SkinnedBoneMath.translate(bonesOut, bOff, 0.055f, -0.02f, 0.03f + pose.shieldPushZ)
                SkinnedBoneMath.rotateX(bonesOut, bOff, 90f + pose.shieldPitch)
                SkinnedBoneMath.rotateY(bonesOut, bOff, 162f - pose.shieldYaw)
                SkinnedBoneMath.rotateZ(bonesOut, bOff, 6f - pose.shieldRoll)
            }
            else -> {
                SkinnedBoneMath.translate(bonesOut, bOff, 0.070f, 0.145f, 0.015f + pose.shieldPushZ)
                SkinnedBoneMath.rotateX(bonesOut, bOff, 90f + pose.shieldPitch)
                SkinnedBoneMath.rotateY(bonesOut, bOff, 162f - pose.shieldYaw)
                SkinnedBoneMath.rotateZ(bonesOut, bOff, 6f - pose.shieldRoll)
            }
        }

        // Left Leg (Bones 9, 10, 11)
        val bLThigh = BONE_L_THIGH * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bPelvis, bonesOut, bLThigh)
        SkinnedBoneMath.translate(bonesOut, bLThigh, -0.112f, 0f, 0f)
        SkinnedBoneMath.rotateZ(bonesOut, bLThigh, -pose.pelvisRoll * 0.85f)
        SkinnedBoneMath.rotateY(bonesOut, bLThigh, -pose.pelvisYaw * 0.80f)
        SkinnedBoneMath.rotateX(bonesOut, bLThigh, pose.leftThighPitch)
        SkinnedBoneMath.rotateZ(bonesOut, bLThigh, pose.leftThighRoll)

        val bLCalf = BONE_L_CALF * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bLThigh, bonesOut, bLCalf)
        SkinnedBoneMath.translate(bonesOut, bLCalf, 0f, -0.44f, 0f)
        SkinnedBoneMath.rotateX(bonesOut, bLCalf, pose.leftKneePitch)

        val bLFoot = BONE_L_FOOT * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bLCalf, bonesOut, bLFoot)
        SkinnedBoneMath.translate(bonesOut, bLFoot, 0f, -0.425f, 0f)
        SkinnedBoneMath.rotateX(bonesOut, bLFoot, pose.leftAnklePitch)
        SkinnedBoneMath.rotateY(bonesOut, bLFoot, -2f)

        // Right Leg (Bones 12, 13, 14)
        val bRThigh = BONE_R_THIGH * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bPelvis, bonesOut, bRThigh)
        SkinnedBoneMath.translate(bonesOut, bRThigh, 0.112f, 0f, 0f)
        SkinnedBoneMath.rotateZ(bonesOut, bRThigh, -pose.pelvisRoll * 0.85f)
        SkinnedBoneMath.rotateY(bonesOut, bRThigh, -pose.pelvisYaw * 0.80f)
        SkinnedBoneMath.rotateX(bonesOut, bRThigh, pose.rightThighPitch)
        SkinnedBoneMath.rotateZ(bonesOut, bRThigh, pose.rightThighRoll)

        val bRCalf = BONE_R_CALF * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bRThigh, bonesOut, bRCalf)
        SkinnedBoneMath.translate(bonesOut, bRCalf, 0f, -0.44f, 0f)
        SkinnedBoneMath.rotateX(bonesOut, bRCalf, pose.rightKneePitch)

        val bRFoot = BONE_R_FOOT * 16
        SkinnedBoneMath.copyMatrix(bonesOut, bRCalf, bonesOut, bRFoot)
        SkinnedBoneMath.translate(bonesOut, bRFoot, 0f, -0.425f, 0f)
        SkinnedBoneMath.rotateX(bonesOut, bRFoot, pose.rightAnklePitch)
        SkinnedBoneMath.rotateY(bonesOut, bRFoot, 2f)

        if (worldWeaponOut != null) {
            SkinnedBoneMath.multiply(modelOut, 0, bonesOut, bWeapon, tmpMat, 0)
            SkinnedBoneMath.copyMatrix(tmpMat, 0, worldWeaponOut, 0)
        }
        if (worldOffhandOut != null) {
            SkinnedBoneMath.multiply(modelOut, 0, bonesOut, bOff, tmpMat, 0)
            SkinnedBoneMath.copyMatrix(tmpMat, 0, worldOffhandOut, 0)
        }
    }

    /** Writes local-space weapon trail base & tip coordinates matching [HeroRenderer.sampleWeaponTrailAnchors]. */
    fun weaponTrailLocalAnchors(kind: WeaponKind, isThrust: Boolean, out6: FloatArray) {
        when (kind) {
            WeaponKind.SWORD -> {
                out6[0] = 0f; out6[1] = 0f; out6[2] = 0.14f
                out6[3] = 0f; out6[4] = 0f; out6[5] = 1.08f
            }
            WeaponKind.SABER -> {
                out6[0] = 0.01f; out6[1] = 0f; out6[2] = 0.12f
                out6[3] = 0.16f; out6[4] = 0f; out6[5] = 0.96f
            }
            WeaponKind.AXE -> {
                out6[0] = 0.14f; out6[1] = 0f; out6[2] = 0.66f
                out6[3] = 0.42f; out6[4] = 0f; out6[5] = 1.16f
            }
            WeaponKind.MACE -> {
                out6[0] = 0f; out6[1] = 0f; out6[2] = 0.56f
                out6[3] = 0f; out6[4] = 0f; out6[5] = 1.06f
            }
            WeaponKind.HALBERD -> if (isThrust) {
                out6[0] = 0f; out6[1] = 0f; out6[2] = 1.24f
                out6[3] = 0f; out6[4] = 0f; out6[5] = 2.04f
            } else {
                out6[0] = 0.14f; out6[1] = 0f; out6[2] = 1.10f
                out6[3] = 0.36f; out6[4] = 0f; out6[5] = 1.78f
            }
        }
    }
}
