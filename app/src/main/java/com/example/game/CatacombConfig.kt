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
    val corridorWidth: Int = 2,
    val minTurns: Int = 1,
    val maxTurns: Int = 3,
    val deadEndMin: Int = 2,
    val deadEndMax: Int = 3,
    val torchSpacingMinM: Float = 6.004f,
    val torchSpacingMaxM: Float = 11.607f,
    val safeZoneRadiusFromStartM: Float = 12.0f,
    val maxRetrySeeds: Int = 20,
    val chunkSizeCells: Int = 16
)

data class CatacombRoomParams(
    val storageMin: Int = 2,
    val storageMax: Int = 3,
    val storageLockedChance: Float = 0.20f,
    val storageLockedSafeChance: Float = 0.50f,
    val rubbleMin: Int = 1,
    val rubbleMax: Int = 3,
    val latrineMin: Int = 1,
    val latrineMax: Int = 2,
    val greatHallMin: Int = 1,
    val greatHallMax: Int = 2,
    val prisonCellsMin: Int = 6,
    val prisonCellsMax: Int = 8,
    val wardrobeLootChance: Float = 0.40f,
    val weaponRackLootChance: Float = 0.25f
)

data class CatacombEnemyParams(
    val corridorPatrolMin: Int = 1,
    val corridorPatrolMax: Int = 2,
    val corridorPatrolSizeMin: Int = 1,
    val corridorPatrolSizeMax: Int = 3,
    val storageRubbleWeakMin: Int = 0,
    val storageRubbleWeakMax: Int = 0,
    val latrineWeakChance: Float = 0.198f,
    val greatHallWeakMin: Int = 3,
    val greatHallWeakMax: Int = 3,
    val greatHallStrongCount: Int = 1,
    val prisonWeakMin: Int = 4,
    val prisonWeakMax: Int = 4,
    val prisonStrongMin: Int = 1,
    val prisonStrongMax: Int = 2,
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

/**
 * Fine-tuning parameters for Level 2 "Катакомбы" lighting, SDF occlusion, shadows,
 * flames, and atmosphere. Kept <= 20 fields to avoid JVM constructor argument limits.
 */
data class CatacombLightingParams(
    val heroTorchIntensity: Float = 0.797f,
    val ambientScale: Float = 1.399f,
    val exposure: Float = 0.803f,
    val minBrightness: Float = 0.0f,
    val fogStartM: Float = 9.978f,
    val fogEndM: Float = 20.016f,
    val shadowStrength: Float = 0.504f,
    val shadowHysteresis: Float = 0.101f,
    val fillLightScale: Float = 1.0f,
    val occMinAtt: Float = 0.03f,
    val occSmoothLo: Float = 0.04f,
    val occSmoothHi: Float = 0.2f,
    val occMaxSteps: Int = 4,
    val losOcclusionPenalty: Boolean = true,
    val extraVisibleFlamesMax: Int = 5,
    val extraFlameWeight: Float = 0.467f,
    val pillarTorchOffsetM: Float = 0.5f,
    val pillarMaskInsetM: Float = 0.033f
)

data class CatacombDebugConfig(
    val generation: CatacombGenParams = CatacombGenParams(),
    val rooms: CatacombRoomParams = CatacombRoomParams(),
    val enemies: CatacombEnemyParams = CatacombEnemyParams(),
    val loot: CatacombLootParams = CatacombLootParams(),
    val lighting: CatacombLightingParams = CatacombLightingParams()
) {
    /**
     * Produces a valid Kotlin snippet (always using Locale.US decimal dots) containing
     * ONLY parameters changed from their defaults, plus the active seed header.
     */
    fun buildChangesSnippet(
        seed: Long,
        level1State: Level1RuntimeDebugState,
        godMode: Boolean
    ): Pair<Int, String> {
        val def = CATACOMB_DEFAULT_CONFIG
        val defL1 = Level1RuntimeDebugState()
        val lines = ArrayList<String>(32)
        var changes = 0

        fun fmtF(v: Float): String {
            val raw = String.format(java.util.Locale.US, "%.3f", v)
            val trimmed = raw.trimEnd('0').trimEnd('.')
            val norm = if (trimmed == "-0" || trimmed.isEmpty()) "0" else trimmed
            return if (norm.contains('.')) "${norm}f" else "${norm}.0f"
        }

        fun diffF(target: MutableList<String>, name: String, cur: Float, base: Float, note: String = "") {
            if (kotlin.math.abs(cur - base) > 0.0005f) {
                val suffix = if (note.isNotEmpty()) " // $note" else ""
                target.add("    $name = ${fmtF(cur)},$suffix")
                changes++
            }
        }

        fun diffI(target: MutableList<String>, name: String, cur: Int, base: Int, note: String = "") {
            if (cur != base) {
                val suffix = if (note.isNotEmpty()) " // $note" else ""
                target.add("    $name = $cur,$suffix")
                changes++
            }
        }

        fun diffB(target: MutableList<String>, name: String, cur: Boolean, base: Boolean, note: String = "") {
            if (cur != base) {
                val suffix = if (note.isNotEmpty()) " // $note" else ""
                target.add("    $name = $cur,$suffix")
                changes++
            }
        }

        fun emitGroup(header: String, body: List<String>) {
            if (body.isEmpty()) return
            lines.add("$header {")
            lines.addAll(body)
            lines.add("}")
        }

        val genBody = ArrayList<String>()
        diffI(genBody, "mapWidth", generation.mapWidth, def.generation.mapWidth, "regen")
        diffI(genBody, "mapHeight", generation.mapHeight, def.generation.mapHeight, "regen")
        diffF(genBody, "cellSizeMeters", generation.cellSizeMeters, def.generation.cellSizeMeters, "regen")
        diffF(genBody, "wallHeight", generation.wallHeight, def.generation.wallHeight, "regen")
        diffF(genBody, "cameraSideWallHeight", generation.cameraSideWallHeight, def.generation.cameraSideWallHeight, "regen")
        diffI(genBody, "corridorWidth", generation.corridorWidth, def.generation.corridorWidth, "regen")
        diffI(genBody, "minTurns", generation.minTurns, def.generation.minTurns, "regen")
        diffI(genBody, "maxTurns", generation.maxTurns, def.generation.maxTurns, "regen")
        diffI(genBody, "deadEndMin", generation.deadEndMin, def.generation.deadEndMin, "regen")
        diffI(genBody, "deadEndMax", generation.deadEndMax, def.generation.deadEndMax, "regen")
        diffF(genBody, "torchSpacingMinM", generation.torchSpacingMinM, def.generation.torchSpacingMinM, "regen")
        diffF(genBody, "torchSpacingMaxM", generation.torchSpacingMaxM, def.generation.torchSpacingMaxM, "regen")
        diffF(genBody, "safeZoneRadiusFromStartM", generation.safeZoneRadiusFromStartM, def.generation.safeZoneRadiusFromStartM, "regen")
        diffI(genBody, "maxRetrySeeds", generation.maxRetrySeeds, def.generation.maxRetrySeeds, "regen")
        diffI(genBody, "chunkSizeCells", generation.chunkSizeCells, def.generation.chunkSizeCells, "regen")

        val roomBody = ArrayList<String>()
        diffI(roomBody, "storageMin", rooms.storageMin, def.rooms.storageMin, "regen")
        diffI(roomBody, "storageMax", rooms.storageMax, def.rooms.storageMax, "regen")
        diffF(roomBody, "storageLockedChance", rooms.storageLockedChance, def.rooms.storageLockedChance, "regen")
        diffF(roomBody, "storageLockedSafeChance", rooms.storageLockedSafeChance, def.rooms.storageLockedSafeChance, "regen")
        diffI(roomBody, "rubbleMin", rooms.rubbleMin, def.rooms.rubbleMin, "regen")
        diffI(roomBody, "rubbleMax", rooms.rubbleMax, def.rooms.rubbleMax, "regen")
        diffI(roomBody, "latrineMin", rooms.latrineMin, def.rooms.latrineMin, "regen")
        diffI(roomBody, "latrineMax", rooms.latrineMax, def.rooms.latrineMax, "regen")
        diffI(roomBody, "greatHallMin", rooms.greatHallMin, def.rooms.greatHallMin, "regen")
        diffI(roomBody, "greatHallMax", rooms.greatHallMax, def.rooms.greatHallMax, "regen")
        diffI(roomBody, "prisonCellsMin", rooms.prisonCellsMin, def.rooms.prisonCellsMin, "regen")
        diffI(roomBody, "prisonCellsMax", rooms.prisonCellsMax, def.rooms.prisonCellsMax, "regen")
        diffF(roomBody, "wardrobeLootChance", rooms.wardrobeLootChance, def.rooms.wardrobeLootChance, "regen")
        diffF(roomBody, "weaponRackLootChance", rooms.weaponRackLootChance, def.rooms.weaponRackLootChance, "regen")

        val enemyBody = ArrayList<String>()
        diffI(enemyBody, "corridorPatrolMin", enemies.corridorPatrolMin, def.enemies.corridorPatrolMin, "regen")
        diffI(enemyBody, "corridorPatrolMax", enemies.corridorPatrolMax, def.enemies.corridorPatrolMax, "regen")
        diffI(enemyBody, "corridorPatrolSizeMin", enemies.corridorPatrolSizeMin, def.enemies.corridorPatrolSizeMin, "regen")
        diffI(enemyBody, "corridorPatrolSizeMax", enemies.corridorPatrolSizeMax, def.enemies.corridorPatrolSizeMax, "regen")
        diffI(enemyBody, "storageRubbleWeakMin", enemies.storageRubbleWeakMin, def.enemies.storageRubbleWeakMin, "regen")
        diffI(enemyBody, "storageRubbleWeakMax", enemies.storageRubbleWeakMax, def.enemies.storageRubbleWeakMax, "regen")
        diffF(enemyBody, "latrineWeakChance", enemies.latrineWeakChance, def.enemies.latrineWeakChance, "regen")
        diffI(enemyBody, "greatHallWeakMin", enemies.greatHallWeakMin, def.enemies.greatHallWeakMin, "regen")
        diffI(enemyBody, "greatHallWeakMax", enemies.greatHallWeakMax, def.enemies.greatHallWeakMax, "regen")
        diffI(enemyBody, "greatHallStrongCount", enemies.greatHallStrongCount, def.enemies.greatHallStrongCount, "regen")
        diffI(enemyBody, "prisonWeakMin", enemies.prisonWeakMin, def.enemies.prisonWeakMin, "regen")
        diffI(enemyBody, "prisonWeakMax", enemies.prisonWeakMax, def.enemies.prisonWeakMax, "regen")
        diffI(enemyBody, "prisonStrongMin", enemies.prisonStrongMin, def.enemies.prisonStrongMin, "regen")
        diffI(enemyBody, "prisonStrongMax", enemies.prisonStrongMax, def.enemies.prisonStrongMax, "regen")
        diffI(enemyBody, "officeGuardCount", enemies.officeGuardCount, def.enemies.officeGuardCount, "regen")
        diffF(enemyBody, "strongShareScale", enemies.strongShareScale, def.enemies.strongShareScale, "regen")
        diffF(enemyBody, "populationMultiplier", enemies.populationMultiplier, def.enemies.populationMultiplier, "regen")

        val lootBody = ArrayList<String>()
        diffF(lootBody, "storageDoorHp", loot.storageDoorHp, def.loot.storageDoorHp, "regen")
        diffF(lootBody, "barricadeHp", loot.barricadeHp, def.loot.barricadeHp, "regen")
        diffF(lootBody, "dummyHp", loot.dummyHp, def.loot.dummyHp, "regen")
        diffF(lootBody, "crateHp", loot.crateHp, def.loot.crateHp, "regen")
        diffI(lootBody, "safeMinGold", loot.safeMinGold, def.loot.safeMinGold, "regen")
        diffI(lootBody, "safeMaxGold", loot.safeMaxGold, def.loot.safeMaxGold, "regen")
        diffF(lootBody, "corridorLootMaxRoll", loot.corridorLootMaxRoll, def.loot.corridorLootMaxRoll, "regen")

        val lightBody = ArrayList<String>()
        diffF(lightBody, "heroTorchIntensity", lighting.heroTorchIntensity, def.lighting.heroTorchIntensity)
        diffF(lightBody, "ambientScale", lighting.ambientScale, def.lighting.ambientScale)
        diffF(lightBody, "exposure", lighting.exposure, def.lighting.exposure)
        diffF(lightBody, "minBrightness", lighting.minBrightness, def.lighting.minBrightness)
        diffF(lightBody, "fogStartM", lighting.fogStartM, def.lighting.fogStartM)
        diffF(lightBody, "fogEndM", lighting.fogEndM, def.lighting.fogEndM)
        diffF(lightBody, "shadowStrength", lighting.shadowStrength, def.lighting.shadowStrength)
        diffF(lightBody, "shadowHysteresis", lighting.shadowHysteresis, def.lighting.shadowHysteresis)
        diffF(lightBody, "fillLightScale", lighting.fillLightScale, def.lighting.fillLightScale)
        diffF(lightBody, "occMinAtt", lighting.occMinAtt, def.lighting.occMinAtt)
        diffF(lightBody, "occSmoothLo", lighting.occSmoothLo, def.lighting.occSmoothLo)
        diffF(lightBody, "occSmoothHi", lighting.occSmoothHi, def.lighting.occSmoothHi)
        diffI(lightBody, "occMaxSteps", lighting.occMaxSteps, def.lighting.occMaxSteps)
        diffB(lightBody, "losOcclusionPenalty", lighting.losOcclusionPenalty, def.lighting.losOcclusionPenalty)
        diffI(lightBody, "extraVisibleFlamesMax", lighting.extraVisibleFlamesMax, def.lighting.extraVisibleFlamesMax)
        diffF(lightBody, "extraFlameWeight", lighting.extraFlameWeight, def.lighting.extraFlameWeight)
        diffF(lightBody, "pillarTorchOffsetM", lighting.pillarTorchOffsetM, def.lighting.pillarTorchOffsetM, "regen")
        diffF(lightBody, "pillarMaskInsetM", lighting.pillarMaskInsetM, def.lighting.pillarMaskInsetM)

        val l1Body = ArrayList<String>()
        diffI(l1Body, "maxDynamicLights", level1State.maxDynamicLights, defL1.maxDynamicLights)
        diffF(l1Body, "playerTorchRadiusCells", level1State.playerTorchRadiusCells, defL1.playerTorchRadiusCells)
        diffF(l1Body, "envTorchRadiusCells", level1State.envTorchRadiusCells, defL1.envTorchRadiusCells)
        diffB(l1Body, "perfLightShaderOpt", level1State.perfLightShaderOpt, defL1.perfLightShaderOpt)
        diffB(l1Body, "torchWallOcclusionEnabled", level1State.torchWallOcclusionEnabled, defL1.torchWallOcclusionEnabled)
        diffB(l1Body, "perfShadowsEnabled", level1State.perfShadowsEnabled, defL1.perfShadowsEnabled)
        diffB(l1Body, "perfShadowOpt", level1State.perfShadowOpt, defL1.perfShadowOpt)
        diffF(l1Body, "npcFullAiHz", level1State.npcFullAiHz, defL1.npcFullAiHz)
        diffF(l1Body, "npcIdleHz", level1State.npcIdleHz, defL1.npcIdleHz)
        diffF(l1Body, "npcFullAiRadiusM", level1State.npcFullAiRadiusM, defL1.npcFullAiRadiusM)
        diffF(l1Body, "groupActivateRadiusM", level1State.groupActivateRadiusM, defL1.groupActivateRadiusM)
        diffF(l1Body, "groupDeactivateRadiusM", level1State.groupDeactivateRadiusM, defL1.groupDeactivateRadiusM)
        diffF(l1Body, "groupLeashRadiusM", level1State.groupLeashRadiusM, defL1.groupLeashRadiusM)
        diffF(l1Body, "groupLeashTimeoutSec", level1State.groupLeashTimeoutSec, defL1.groupLeashTimeoutSec)
        diffF(l1Body, "packDecisionHz", level1State.packDecisionHz, defL1.packDecisionHz)
        diffF(l1Body, "packAttackPauseMinSec", level1State.packAttackPauseMinSec, defL1.packAttackPauseMinSec)
        diffF(l1Body, "packAttackPauseMaxSec", level1State.packAttackPauseMaxSec, defL1.packAttackPauseMaxSec)
        diffF(l1Body, "packRingRadiusM", level1State.packRingRadiusM, defL1.packRingRadiusM)
        diffB(l1Body, "perfStaggeredAi", level1State.perfStaggeredAi, defL1.perfStaggeredAi)
        diffB(l1Body, "perfEnemySkinned", level1State.perfEnemySkinned, defL1.perfEnemySkinned)
        diffB(l1Body, "perfHeroSkinned", level1State.perfHeroSkinned, defL1.perfHeroSkinned)
        diffB(l1Body, "showPackDebug", level1State.showPackDebug, defL1.showPackDebug)
        diffB(l1Body, "houndTrailEnabled", level1State.houndTrailEnabled, defL1.houndTrailEnabled)
        diffI(l1Body, "houndTrailPoints", level1State.houndTrailPoints, defL1.houndTrailPoints)
        diffF(l1Body, "houndTrailDurationSec", level1State.houndTrailDurationSec, defL1.houndTrailDurationSec)
        diffF(l1Body, "houndTrailAlpha", level1State.houndTrailAlpha, defL1.houndTrailAlpha)
        diffB(l1Body, "debugShowWallCategories", level1State.debugShowWallCategories, defL1.debugShowWallCategories)

        lines.add("// MOG Catacombs Debug Diff (seed = ${seed}L)")
        emitGroup("CatacombLightingParams", lightBody)
        emitGroup("CatacombGenParams", genBody)
        emitGroup("CatacombRoomParams", roomBody)
        emitGroup("CatacombEnemyParams", enemyBody)
        emitGroup("CatacombLootParams", lootBody)
        emitGroup("Level1RuntimeDebugState", l1Body)
        if (godMode) {
            lines.add("godMode = true")
            changes++
        }
        if (changes == 0) {
            lines.add("// No changes from defaults")
        }
        return changes to lines.joinToString("\n")
    }
}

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
    var stateVersion: Int = 0,
    val spawnYaw: Float = kotlin.math.PI.toFloat()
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
