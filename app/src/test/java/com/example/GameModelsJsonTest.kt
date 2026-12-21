package com.example

import com.example.data.AppJson
import com.example.model.ActiveRunData
import com.example.model.DevTuningConfig
import com.example.model.EquipSlot
import com.example.model.GearItem
import com.example.model.HeroOrigin
import com.example.model.ItemRarity
import com.example.model.PerkId
import com.example.model.WeaponKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class GameModelsJsonTest {

    @Test
    fun activeRunDataRoundTripsThroughSharedMoshi() {
        val weapon = GearItem(
            id = "w-1",
            name = "Ржавый меч",
            slot = EquipSlot.WEAPON,
            rarity = ItemRarity.WORN,
            weaponKind = WeaponKind.SWORD,
            damage = 14,
            armor = 0,
            bonusHp = 0,
            bonusStamina = 0,
            critBonusPct = 5,
            durability = 100,
            maxDurability = 100,
            itemLevel = 1
        )
        val original = ActiveRunData(
            floor = 1,
            seed = 42L,
            origin = HeroOrigin.MAN_AT_ARMS,
            level = 2,
            xp = 30,
            xpToNext = 100,
            currentHp = 84.5f,
            flaskCharges = 2,
            str = 5,
            agi = 4,
            vit = 5,
            end = 4,
            runGold = 25,
            runIron = 3,
            kills = 7,
            totalDamageDealt = 190,
            perks = listOf(PerkId.entries.first()),
            equippedWeapon = weapon,
            equippedOffhand = null,
            equippedArmor = null,
            equippedHelm = null,
            bag = listOf(weapon.copy(id = "w-2")),
            anvilRestUsed = false
        )

        val adapter = AppJson.moshi.adapter(ActiveRunData::class.java)
        val json = adapter.toJson(original)
        val decoded = adapter.fromJson(json)
        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun devTuningConfigRoundTripsThroughSharedMoshi() {
        val original = DevTuningConfig()
        val adapter = AppJson.moshi.adapter(DevTuningConfig::class.java)
        val decoded = adapter.fromJson(adapter.toJson(original))
        assertEquals(original, decoded)
    }
}
