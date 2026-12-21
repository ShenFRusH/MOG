package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface GameDao {
    @Query("SELECT * FROM player_profile WHERE id = 1")
    fun observeProfile(): Flow<PlayerProfileEntity?>

    @Query("SELECT * FROM player_profile WHERE id = 1")
    suspend fun getProfileOnce(): PlayerProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: PlayerProfileEntity)

    @Query("SELECT * FROM forge_upgrades")
    fun observeUpgrades(): Flow<List<ForgeUpgradeEntity>>

    @Query("SELECT * FROM forge_upgrades")
    suspend fun getUpgradesOnce(): List<ForgeUpgradeEntity>

    @Query("SELECT * FROM forge_upgrades WHERE upgradeKey = :key")
    suspend fun getUpgradeOnce(key: String): ForgeUpgradeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUpgrade(upgrade: ForgeUpgradeEntity)

    @Query("SELECT * FROM run_records ORDER BY timestampMs DESC LIMIT 50")
    fun observeRunRecords(): Flow<List<RunRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRunRecord(record: RunRecordEntity)

    @Query("SELECT * FROM active_run WHERE id = 1")
    fun observeActiveRun(): Flow<ActiveRunEntity?>

    @Query("SELECT * FROM active_run WHERE id = 1")
    suspend fun getActiveRunOnce(): ActiveRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActiveRun(run: ActiveRunEntity)

    @Query("DELETE FROM active_run WHERE id = 1")
    suspend fun clearActiveRun()

    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)

    @Query("DELETE FROM forge_upgrades")
    suspend fun deleteAllUpgrades()

    @Query("DELETE FROM run_records")
    suspend fun deleteAllRecords()

    @Transaction
    suspend fun purchaseUpgrade(key: String, maxLevel: Int, goldCost: Int, ironCost: Int): Boolean {
        val profile = getProfileOnce() ?: PlayerProfileEntity()
        val current = getUpgradeOnce(key)?.level ?: 0
        if (current >= maxLevel || profile.gold < goldCost || profile.iron < ironCost) {
            return false
        }
        upsertProfile(profile.copy(gold = profile.gold - goldCost, iron = profile.iron - ironCost))
        upsertUpgrade(ForgeUpgradeEntity(key, current + 1))
        return true
    }

    @Transaction
    suspend fun recordCompletedRun(record: RunRecordEntity) {
        val profile = getProfileOnce() ?: PlayerProfileEntity()
        upsertProfile(
            profile.copy(
                gold = profile.gold + record.goldEarned,
                iron = profile.iron + record.ironEarned,
                bestFloor = maxOf(profile.bestFloor, record.floorReached),
                totalRuns = profile.totalRuns + 1,
                totalKills = profile.totalKills + record.kills
            )
        )
        insertRunRecord(record)
        pruneRunRecords(keepCount = 200)
        clearActiveRun()
    }

    @Query("UPDATE player_profile SET selectedOrigin = :origin WHERE id = 1")
    suspend fun updateSelectedOriginRow(origin: String): Int

    @Transaction
    suspend fun setSelectedOriginAtomic(origin: String) {
        val updated = updateSelectedOriginRow(origin)
        if (updated == 0) {
            upsertProfile(PlayerProfileEntity(selectedOrigin = origin))
        }
    }

    @Query("DELETE FROM run_records WHERE id NOT IN (SELECT id FROM run_records ORDER BY timestampMs DESC LIMIT :keepCount)")
    suspend fun pruneRunRecords(keepCount: Int = 200)

    @Transaction
    suspend fun purchaseUpgradeForLevels(
        key: String,
        maxLevel: Int,
        goldCostForNextLevel: IntArray,
        ironCostForNextLevel: IntArray
    ): Boolean {
        val profile = getProfileOnce() ?: PlayerProfileEntity()
        val current = getUpgradeOnce(key)?.level ?: 0
        if (current >= maxLevel || current >= goldCostForNextLevel.size || current >= ironCostForNextLevel.size) {
            return false
        }
        val goldCost = goldCostForNextLevel[current]
        val ironCost = ironCostForNextLevel[current]
        if (profile.gold < goldCost || profile.iron < ironCost) {
            return false
        }
        upsertProfile(profile.copy(gold = profile.gold - goldCost, iron = profile.iron - ironCost))
        upsertUpgrade(ForgeUpgradeEntity(key, current + 1))
        return true
    }

    @Transaction
    suspend fun resetAllProgress() {
        upsertProfile(PlayerProfileEntity())
        deleteAllUpgrades()
        deleteAllRecords()
        clearActiveRun()
    }
}
