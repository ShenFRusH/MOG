package com.example.game

/**
 * Modular, strictly size-bounded configuration structs for Level 2 "Катакомбы".
 * Kept cleanly separate from [Level1Config] and split into small sub-configs
 * (each <= 20 fields) to avoid JVM constructor argument limits.
 */
data class CatacombGenParams(
    val mapWidth: Int = 96,
    val mapHeight: Int = 96,
    val cellSizeMeters: Float = 1.0f,
    val wallHeight: Float = 2.5f,
    val cameraSideWallHeight: Float = 1.0f,
    val corridorWidth: Int = 3,
    val minTurns: Int = 1,
    val maxTurns: Int = 4,
    val deadEndMin: Int = 2,
    val deadEndMax: Int = 3,
    val torchSpacingMinM: Float = 8.0f,
    val torchSpacingMaxM: Float = 10.0f,
    val safeZoneRadiusFromStartM: Float = 12.0f,
    val maxRetrySeeds: Int = 20,
    val chunkSizeCells: Int = 16
)

data class CatacombRoomParams(
    val storageMin: Int = 2,
    val storageMax: Int = 4,
    val storageLockedChance: Float = 0.20f,
    val storageLockedSafeChance: Float = 0.50f,
    val rubbleMin: Int = 3,
    val rubbleMax: Int = 5,
    val latrineMin: Int = 1,
    val latrineMax: Int = 3,
    val greatHallMin: Int = 1,
    val greatHallMax: Int = 2,
    val prisonCellsMin: Int = 6,
    val prisonCellsMax: Int = 10,
    val wardrobeLootChance: Float = 0.40f,
    val weaponRackLootChance: Float = 0.25f
)

data class CatacombEnemyParams(
    val corridorPatrolMin: Int = 3,
    val corridorPatrolMax: Int = 5,
    val corridorPatrolSizeMin: Int = 1,
    val corridorPatrolSizeMax: Int = 3,
    val storageRubbleWeakMin: Int = 0,
    val storageRubbleWeakMax: Int = 2,
    val latrineWeakChance: Float = 0.30f,
    val greatHallWeakMin: Int = 3,
    val greatHallWeakMax: Int = 5,
    val greatHallStrongCount: Int = 1,
    val prisonWeakMin: Int = 10,
    val prisonWeakMax: Int = 16,
    val prisonStrongMin: Int = 2,
    val prisonStrongMax: Int = 4,
    val officeGuardCount: Int = 1,
    val strongShareScale: Float = 1.0f,
    val populationMultiplier: Float = 1.0f
)

data class CatacombLootParams(
    val storageDoorHp: Float = 200f,
    val barricadeHp: Float = 120f,
    val dummyHp: Float = 60f,
    val crateHp: Float = 30f,
    val safeMinGold: Int = 18,
    val safeMaxGold: Int = 42,
    val corridorLootMaxRoll: Float = 0.5f
)

data class CatacombDebugConfig(
    val generation: CatacombGenParams = CatacombGenParams(),
    val rooms: CatacombRoomParams = CatacombRoomParams(),
    val enemies: CatacombEnemyParams = CatacombEnemyParams(),
    val loot: CatacombLootParams = CatacombLootParams()
)

val CATACOMB_DEFAULT_CONFIG = CatacombDebugConfig()

enum class CatacombRoomType(val labelRu: String) {
    START("Старт"),
    STORAGE("Склад"),
    RUBBLE("Завалы"),
    PRISON("Тюрьма"),
    LATRINE("Туалет"),
    GREAT_HALL("Большой зал"),
    OFFICER_OFFICE("Кабинет офицера"),
    EXIT_ALCOVE("Выход")
}

enum class CatacombDoorKind {
    WOOD_UNLOCKED,
    STORAGE_LOCKED,
    PRISON_BAR_GATE,
    EXIT_KEY_LOCKED
}

data class CatacombRoomData(
    val id: Int,
    val type: CatacombRoomType,
    val cellX: Int,
    val cellY: Int,
    val widthCells: Int,
    val depthCells: Int,
    val doorCellX: Int,
    val doorCellY: Int,
    val doorHorizontal: Boolean,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val variant: Int,
    val hasSafe: Boolean = false,
    val doorIds: MutableList<Int> = mutableListOf(),
    var revealed: Boolean = false,
    var fogAlpha: Float = 1.0f,
    var partiallyVisibleThroughBars: Boolean = false
)

data class CatacombDoorData(
    val id: Int,
    val obstacleId: Int,
    val kind: CatacombDoorKind,
    val cellX: Int,
    val cellY: Int,
    val widthCells: Int,
    val horizontal: Boolean,
    val worldX: Float,
    val worldZ: Float,
    val halfW: Float,
    val halfD: Float,
    val roomAId: Int,
    val roomBId: Int,
    var opened: Boolean = false,
    var broken: Boolean = false
)

data class CatacombRectCells(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int
)

data class CatacombStairMeta(
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val startY: Float,
    val endY: Float,
    val stepCount: Int,
    val stepHeight: Float,
    val stepLength: Float,
    val alongX: Boolean,
    val dirSign: Int
) {
    fun tAt(wx: Float, wz: Float): Float {
        val raw = if (alongX) {
            val span = (maxX - minX).coerceAtLeast(0.01f)
            ((wx - minX) / span).coerceIn(0f, 1f)
        } else {
            val span = (maxZ - minZ).coerceAtLeast(0.01f)
            ((wz - minZ) / span).coerceIn(0f, 1f)
        }
        return if (dirSign >= 0) raw else 1f - raw
    }

    fun heightAt(wx: Float, wz: Float): Float {
        val t = tAt(wx, wz)
        val n = stepCount.coerceAtLeast(1)
        val stepIdx = if (t <= 1e-4f) {
            0
        } else {
            kotlin.math.ceil((t * n - 1e-4f).toDouble()).toInt().coerceIn(1, n)
        }
        val stepFrac = stepIdx.toFloat() / n.toFloat()
        return startY + (endY - startY) * stepFrac
    }
}

data class CatacombData(
    val seed: Long,
    val attemptIndex: Int,
    val gridWidth: Int,
    val gridHeight: Int,
    val cellSize: Float,
    val wallHeight: Float,
    val cameraSideWallHeight: Float,
    val rooms: List<CatacombRoomData>,
    val doors: List<CatacombDoorData>,
    val corridorRects: List<CatacombRectCells>,
    val startX: Float,
    val startZ: Float,
    val exitDoorId: Int,
    val exitX: Float,
    val exitZ: Float,
    val officeRoomId: Int,
    val officeSafeX: Float,
    val officeSafeZ: Float,
    val entranceStairs: CatacombStairMeta,
    val exitStairs: CatacombStairMeta,
    val searchedInteractiveIds: MutableSet<Int> = mutableSetOf(),
    val openedSafeIds: MutableSet<Int> = mutableSetOf(),
    var stateVersion: Int = 0
)

data class CatacombValidationReport(
    val ok: Boolean,
    val generationMs: Long,
    val resolvedSeed: Long,
    val roomCount: Int,
    val prisonCellsCount: Int,
    val enemyCount: Int,
    val errors: List<String>
)

data class CatacombStressReport(
    val totalSeeds: Int,
    val passedSeeds: Int,
    val failedSeeds: Int,
    val avgMs: Float,
    val maxMs: Long,
    val firstFailureSeed: Long? = null,
    val firstFailureReason: String? = null
)
