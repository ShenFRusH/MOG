package com.example.gl

import com.example.game.CATACOMB_DEFAULT_CONFIG
import com.example.game.Level1RuntimeDebugState
import com.example.model.ArmorClass
import com.example.model.ArmorSetId
import com.example.model.EquipSlot
import com.example.model.GearItem
import com.example.model.HeroOrigin
import com.example.model.ItemRarity
import com.example.model.WeaponKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroSkinningTest {

    private fun garrisonArmor(durability: Int = 100) = GearItem(
        id = "test_armor",
        name = "Garrison Mail",
        slot = EquipSlot.ARMOR,
        rarity = ItemRarity.WORN,
        armorClass = ArmorClass.MEDIUM,
        armorSet = ArmorSetId.GARRISON_MAIL,
        durability = durability,
        maxDurability = 100
    )

    private fun testWeapon(kind: WeaponKind = WeaponKind.SWORD, durability: Int = 100) = GearItem(
        id = "test_wpn",
        name = "Test Weapon",
        slot = EquipSlot.WEAPON,
        rarity = ItemRarity.FORGED,
        weaponKind = kind,
        durability = durability,
        maxDurability = 100
    )

    private fun testShield(set: ArmorSetId = ArmorSetId.GARRISON_MAIL) = GearItem(
        id = "test_shield",
        name = "Test Shield",
        slot = EquipSlot.OFFHAND,
        rarity = ItemRarity.WORN,
        armorClass = if (set == ArmorSetId.SCOUT_LEATHER) ArmorClass.LIGHT else ArmorClass.MEDIUM,
        armorSet = set
    )

    private fun assertAllFinite(arr: FloatArray, label: String) {
        for (i in arr.indices) {
            assertTrue("$label[$i] must be finite, was ${arr[i]}", arr[i].isFinite())
        }
    }

    @Test
    fun computeHeroBones_producesFiniteMatricesAcrossPoses() {
        val model = FloatArray(16)
        val bones = FloatArray(HeroSkinnedBoneMath.BONE_COUNT * 16)
        val worldWeapon = FloatArray(16)
        val worldOffhand = FloatArray(16)

        val poses = listOf(
            HeroPose(), // idle
            HeroPose().apply { // walk
                rootY = 0.03f; pelvisYaw = 8f; spineYaw = -6f
                leftThighPitch = -24f; leftKneePitch = 18f; leftAnklePitch = 6f
                rightThighPitch = 22f; rightKneePitch = 12f; rightAnklePitch = -4f
                leftArmPitch = 18f; rightArmPitch = -24f
            },
            HeroPose().apply { // attack swing
                spineYaw = 35f; spinePitch = 14f
                leftArmPitch = -85f; leftArmRoll = -35f; leftElbowPitch = -18f
                weaponPitch = -22f; swingIsThrust = false
            },
            HeroPose().apply { // dash
                rootY = -0.06f; spinePitch = 28f; cloakUpperPitch = 36f
                leftThighPitch = -40f; rightThighPitch = 32f
            },
            HeroPose().apply { // jump
                rootY = 0.55f; leftKneePitch = 42f; rightKneePitch = 36f
                leftArmPitch = -40f; rightArmPitch = -32f
            },
            HeroPose().apply { // flask drink
                holdingFlask = true; rightArmPitch = -78f; rightElbowPitch = -98f
            },
            HeroPose().apply { // torch carry
                holdingTorch = true; torchPitchOffset = -12f
                rightArmPitch = -56f; rightElbowPitch = -52f
            }
        )

        for ((idx, pose) in poses.withIndex()) {
            HeroSkinnedBoneMath.computeHeroBones(
                pose = pose,
                groundY = 0.0f,
                renderX = 1.5f,
                renderZ = -2.25f,
                renderYawRad = 0.7f,
                armorClass = ArmorClass.HEAVY,
                offhandIsBuckler = false,
                modelOut = model,
                bonesOut = bones,
                worldWeaponOut = worldWeapon,
                worldOffhandOut = worldOffhand
            )
            assertAllFinite(model, "pose#$idx.model")
            assertAllFinite(bones, "pose#$idx.bones")
            assertAllFinite(worldWeapon, "pose#$idx.worldWeapon")
            assertAllFinite(worldOffhand, "pose#$idx.worldOffhand")
            assertEquals("pose#$idx.model.tx", 1.5f, model[12], 1e-4f)
            assertEquals("pose#$idx.model.ty", 0.0f, model[13], 1e-4f)
            assertEquals("pose#$idx.model.tz", -2.25f, model[14], 1e-4f)
            assertEquals("pose#$idx.model.sy", 0.92f, model[5], 1e-4f)
            assertEquals("pose#$idx.model.w", 1.0f, model[15], 1e-4f)
        }
    }

    @Test
    fun computeHeroBones_idlePelvisHeightMatchesLegacyScale() {
        val model = FloatArray(16)
        val bones = FloatArray(HeroSkinnedBoneMath.BONE_COUNT * 16)
        val pelvisWorld = FloatArray(3)
        HeroSkinnedBoneMath.computeHeroBones(
            pose = HeroPose(),
            groundY = 0f,
            renderX = 0f,
            renderZ = 0f,
            renderYawRad = 0f,
            armorClass = ArmorClass.MEDIUM,
            offhandIsBuckler = false,
            modelOut = model,
            bonesOut = bones
        )
        SkinnedBoneMath.transformPoint(
            model,
            bones[12],
            bones[13],
            bones[14],
            pelvisWorld,
            0
        )
        assertEquals(0.94f * 0.92f, pelvisWorld[1], 1e-4f)
    }

    @Test
    fun weaponTrailAnchors_andTorchTipTransformFinite() {
        val model = FloatArray(16)
        val bones = FloatArray(HeroSkinnedBoneMath.BONE_COUNT * 16)
        val worldWeapon = FloatArray(16)
        val worldOffhand = FloatArray(16)
        val anchors = FloatArray(6)
        val base = FloatArray(3)
        val tip = FloatArray(3)

        val pose = HeroPose().apply {
            holdingTorch = true
            rightArmPitch = -64f
            rightElbowPitch = -48f
        }
        HeroSkinnedBoneMath.computeHeroBones(
            pose = pose,
            groundY = 0f,
            renderX = 3f,
            renderZ = 4f,
            renderYawRad = 0.25f,
            armorClass = ArmorClass.MEDIUM,
            offhandIsBuckler = false,
            modelOut = model,
            bonesOut = bones,
            worldWeaponOut = worldWeapon,
            worldOffhandOut = worldOffhand
        )

        for (kind in WeaponKind.values()) {
            HeroSkinnedBoneMath.weaponTrailLocalAnchors(kind, isThrust = (kind == WeaponKind.HALBERD), anchors)
            SkinnedBoneMath.transformPoint(worldWeapon, anchors[0], anchors[1], anchors[2], base, 0)
            SkinnedBoneMath.transformPoint(worldWeapon, anchors[3], anchors[4], anchors[5], tip, 0)
            assertAllFinite(base, "$kind.base")
            assertAllFinite(tip, "$kind.tip")
            val dx = tip[0] - base[0]; val dy = tip[1] - base[1]; val dz = tip[2] - base[2]
            assertTrue("$kind blade span must be positive", dx * dx + dy * dy + dz * dz > 0.05f)
        }

        val torchTip = FloatArray(3)
        SkinnedBoneMath.transformPoint(worldOffhand, 0f, 0.56f, 0f, torchTip, 0)
        assertAllFinite(torchTip, "torchTip")
        assertTrue("torch flame tip should sit above hero pelvis", torchTip[1] > 0.94f * 0.92f)
    }

    @Test
    fun heroSkinnedKey_quantizesWearAndTracksEquipmentAndHeldState() {
        assertEquals(20, HeroSkinnedKey.wearTierOf(garrisonArmor(100)))
        assertEquals(20, HeroSkinnedKey.wearTierOf(garrisonArmor(50)))
        assertEquals(14, HeroSkinnedKey.wearTierOf(garrisonArmor(0)))

        val kBase = HeroSkinnedKey.fromEquipment(
            origin = HeroOrigin.MAN_AT_ARMS,
            weapon = testWeapon(WeaponKind.SWORD, durability = 100),
            offhand = testShield(),
            armor = garrisonArmor(100),
            helm = null,
            holdingTorch = false,
            holdingFlask = false
        )
        val kSameTier = HeroSkinnedKey.fromEquipment(
            origin = HeroOrigin.MAN_AT_ARMS,
            weapon = testWeapon(WeaponKind.SWORD, durability = 60),
            offhand = testShield(),
            armor = garrisonArmor(55),
            helm = null,
            holdingTorch = false,
            holdingFlask = false
        )
        assertEquals(kBase, kSameTier)

        val kTorch = kBase.copy(holdingTorch = true)
        val kFlask = kBase.copy(holdingFlask = true)
        val kAxe = kBase.copy(weaponKind = WeaponKind.AXE)
        val kWornArmor = HeroSkinnedKey.fromEquipment(
            origin = HeroOrigin.MAN_AT_ARMS,
            weapon = testWeapon(WeaponKind.SWORD, durability = 100),
            offhand = testShield(),
            armor = garrisonArmor(5),
            helm = null,
            holdingTorch = false,
            holdingFlask = false
        )
        assertNotEquals(kBase, kTorch)
        assertNotEquals(kBase, kFlask)
        assertNotEquals(kBase, kAxe)
        assertNotEquals(kBase, kWornArmor)

        assertTrue(HeroSkinnedBoneMath.isBuckler(testShield(ArmorSetId.SCOUT_LEATHER)))
        assertFalse(HeroSkinnedBoneMath.isBuckler(testShield(ArmorSetId.GARRISON_MAIL)))
    }

    @Test
    fun debugFlag_defaultsEnabledAndAppearsInDiffSnippetWhenDisabled() {
        val def = Level1RuntimeDebugState()
        assertTrue(def.perfHeroSkinned)

        val disabled = def.copy(perfHeroSkinned = false)
        val (count, snippet) = CATACOMB_DEFAULT_CONFIG.buildChangesSnippet(
            seed = 42L,
            level1State = disabled,
            godMode = false
        )
        assertTrue("Expected at least 1 changed field", count >= 1)
        assertTrue("Expected perfHeroSkinned = false, in snippet:\n$snippet", snippet.contains("perfHeroSkinned = false,"))
    }
}
