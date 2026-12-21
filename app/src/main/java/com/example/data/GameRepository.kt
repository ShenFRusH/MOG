package com.example.data

import com.example.model.ActiveRunData
import com.example.model.ForgeUpgradeType
import com.example.model.HeroOrigin
import com.example.model.RunSummaryData
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GameRepository(private val dao: GameDao) {
    private val runAdapter = AppJson.moshi.adapter(ActiveRunData::class.java)

    val profile: Flow<PlayerProfileEntity> = dao.observeProfile().map { it ?: PlayerProfileEntity() }

    val upgradeLevels: Flow<Map<ForgeUpgradeType, Int>> = dao.observeUpgrades().map { rows ->
        val map = rows.associate { it.upgradeKey to it.level }
        ForgeUpgradeType.entries.associateWith { map[it.name] ?: 0 }
    }

    val runRecords: Flow<List<RunRecordEntity>> = dao.observeRunRecords()

    val activeRunMeta: Flow<ActiveRunEntity?> = dao.observeActiveRun()

    val settings: Flow<AppSettingsEntity> = dao.observeSettings().map { it ?: AppSettingsEntity() }

    suspend fun getUpgradeLevelsOnce(): Map<ForgeUpgradeType, Int> {
        val map = dao.getUpgradesOnce().associate { it.upgradeKey to it.level }
        return ForgeUpgradeType.entries.associateWith { map[it.name] ?: 0 }
    }

    suspend fun setSelectedOrigin(origin: HeroOrigin) {
        dao.setSelectedOriginAtomic(origin.name)
    }

    suspend fun purchaseUpgrade(type: ForgeUpgradeType): Boolean {
        val goldCosts = IntArray(type.maxLevel) { lvl -> type.goldCostFor(lvl + 1) }
        val ironCosts = IntArray(type.maxLevel) { lvl -> type.ironCostFor(lvl + 1) }
        return dao.purchaseUpgradeForLevels(
            key = type.name,
            maxLevel = type.maxLevel,
            goldCostForNextLevel = goldCosts,
            ironCostForNextLevel = ironCosts
        )
    }

    suspend fun saveActiveRun(data: ActiveRunData) {
        val json = runAdapter.toJson(data)
        dao.upsertActiveRun(
            ActiveRunEntity(
                floor = data.floor,
                origin = data.origin.name,
                payloadJson = json,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun loadActiveRun(): ActiveRunData? {
        val entity = dao.getActiveRunOnce() ?: return null
        return try {
            runAdapter.fromJson(entity.payloadJson)
        } catch (e: Exception) {
            Log.e("IronVowRepo", "Failed to deserialize active run JSON (len=${entity.payloadJson.length}); keeping record intact for recovery.", e)
            null
        }
    }

    suspend fun clearActiveRun() = dao.clearActiveRun()

    suspend fun recordRunFinished(summary: RunSummaryData) {
        dao.recordCompletedRun(
            RunRecordEntity(
                origin = summary.origin.name,
                floorReached = summary.floorReached,
                kills = summary.kills,
                totalDamage = summary.totalDamageDealt,
                goldEarned = summary.goldEarned,
                ironEarned = summary.ironEarned,
                causeOfEnd = summary.causeOfEnd,
                weaponName = summary.bestWeaponName
            )
        )
    }

    suspend fun updateSettings(settings: AppSettingsEntity) {
        dao.upsertSettings(settings)
    }

    suspend fun resetAllProgress() = dao.resetAllProgress()
}
