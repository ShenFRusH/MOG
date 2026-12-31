package com.example.game

import com.example.model.Biome
import com.example.model.EnemyKind
import com.example.model.FloatingTextKind
import com.example.model.GearItem
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

const val TILE_VOID: Byte = 0
const val TILE_FLOOR: Byte = 1
const val TILE_WALL: Byte = 2

/**
 * Local oriented rectangle on the ground plane (X/Y in meters, relative to model origin, unrotated).
 * Used for exact multi-box colliders (e.g. grave base + curb/stele, entrance gate pillars + rail).
 */
data class LocalObb(
    val offsetX: Float,
    val offsetY: Float,
    val halfW: Float,
    val halfL: Float
)

/**
 * Real XY footprint of a grave model clipped to height Z in [0.0, 1.0] m (parts above 1m do not block).
 * Derived directly from assets/objects/graves/grave_01..06.obj.
 */
data class GraveColliderSpec(
    val width: Float,
    val length: Float,
    val centerOffsetX: Float,
    val centerOffsetY: Float,
    val boxes: List<LocalObb>
)

/** Exact Z in [0.0, 1.0] m XY collider projections for grave_01.obj .. grave_06.obj (no cell/sector padding). */
val GRAVE_COLLIDER_SPECS: List<GraveColliderSpec> = listOf(
    // grave_01: cross on plinth (Z clipped at 1.0m from 1.08m) + 3-sided curb surround
    GraveColliderSpec(
        width = 0.78f,
        length = 1.64f,
        centerOffsetX = 0.0f,
        centerOffsetY = 0.03f,
        boxes = listOf(
            LocalObb(offsetX = 0.0f, offsetY = -0.58f, halfW = 0.34f, halfL = 0.21f),
            LocalObb(offsetX = 0.0f, offsetY = 0.185f, halfW = 0.39f, halfL = 0.665f)
        )
    ),
    // grave_02: full flat sarcophagus slab (max Z = 0.69m)
    GraveColliderSpec(
        width = 0.96f,
        length = 1.82f,
        centerOffsetX = 0.0f,
        centerOffsetY = 0.0f,
        boxes = listOf(
            LocalObb(offsetX = 0.0f, offsetY = 0.0f, halfW = 0.48f, halfL = 0.91f)
        )
    ),
    // grave_03: obelisk pedestal (Z clipped at 1.0m from 1.16m) + lower ledger slab
    GraveColliderSpec(
        width = 0.68f,
        length = 1.695f,
        centerOffsetX = 0.0f,
        centerOffsetY = 0.0075f,
        boxes = listOf(
            LocalObb(offsetX = 0.0f, offsetY = -0.52f, halfW = 0.32f, halfL = 0.32f),
            LocalObb(offsetX = 0.0f, offsetY = 0.28f, halfW = 0.34f, halfL = 0.575f)
        )
    ),
    // grave_04: tilted slab (clipped to Z >= 0.0m, max Z = 0.587m) + stele inside slab footprint
    GraveColliderSpec(
        width = 0.86f,
        length = 1.7143f,
        centerOffsetX = 0.0f,
        centerOffsetY = 0.0867f,
        boxes = listOf(
            LocalObb(offsetX = 0.0f, offsetY = 0.0867f, halfW = 0.43f, halfL = 0.8572f)
        )
    ),
    // grave_05: narrow headstone plinth (stele clipped at 1.0m from 1.03m) + wider tomb block
    GraveColliderSpec(
        width = 0.82f,
        length = 1.59f,
        centerOffsetX = 0.0f,
        centerOffsetY = 0.075f,
        boxes = listOf(
            LocalObb(offsetX = 0.0f, offsetY = -0.58f, halfW = 0.33f, halfL = 0.14f),
            LocalObb(offsetX = 0.0f, offsetY = 0.18f, halfW = 0.41f, halfL = 0.69f)
        )
    ),
    // grave_06: headstone plinth (stele clipped at 1.0m from 1.02m) + side curbs + narrow footstone
    GraveColliderSpec(
        width = 0.74f,
        length = 1.56f,
        centerOffsetX = 0.0f,
        centerOffsetY = 0.03f,
        boxes = listOf(
            LocalObb(offsetX = 0.0f, offsetY = -0.58f, halfW = 0.37f, halfL = 0.17f),
            LocalObb(offsetX = 0.0f, offsetY = 0.08f, halfW = 0.365f, halfL = 0.62f),
            LocalObb(offsetX = 0.0f, offsetY = 0.74f, halfW = 0.22f, halfL = 0.07f)
        )
    )
)

/** Circle-vs-oriented-box test matching OpenGL Y-rotation (`Matrix.rotateM(..., yawDeg, 0, 1, 0)`). */
fun overlapsRotatedBox(
    px: Float, pz: Float, r: Float,
    bx: Float, bz: Float, yawRad: Float,
    halfW: Float, halfD: Float
): Boolean {
    val dx = px - bx
    val dz = pz - bz
    val lx: Float
    val lz: Float
    if (yawRad != 0f) {
        val c = kotlin.math.cos(-yawRad)
        val s = kotlin.math.sin(-yawRad)
        lx = dx * c + dz * s
        lz = -dx * s + dz * c
    } else {
        lx = dx
        lz = dz
    }
    val cx = lx.coerceIn(-halfW, halfW)
    val cz = lz.coerceIn(-halfD, halfD)
    val ox = lx - cx
    val oz = lz - cz
    return ox * ox + oz * oz < r * r
}

data class BrazierLight(
    val x: Float,
    val z: Float,
    val phase: Float,
    val wallNormalX: Float = 0f,
    val wallNormalZ: Float = 1f,
    val mountY: Float = 1.54f,
    val lit: Boolean = true,
    val isFreeStanding: Boolean = false
)

enum class PropKind {
    BARREL,
    CRATE
}

class PropSim(
    val id: Int,
    val kind: PropKind,
    val x: Float,
    val z: Float,
    var alive: Boolean = true,
    val rotY: Float = 0f,
    var lootKind: LootKind? = null,
    var lootAmount: Int = 0,
    var lootItem: GearItem? = null,
    var hp: Float = LEVEL1_CONFIG.crateHp
)

enum class ObstacleMaterial {
    STONE,
    WOOD,
    METAL
}

enum class ObstacleKind(val material: ObstacleMaterial) {
    RUBBLE(ObstacleMaterial.STONE),
    WOOD_FENCE(ObstacleMaterial.WOOD),
    IRON_FENCE(ObstacleMaterial.METAL),
    BRICK_PILLAR(ObstacleMaterial.STONE),
    WALL_SEGMENT(ObstacleMaterial.STONE),
    STOREHOUSE_DOOR(ObstacleMaterial.WOOD),
    CRYPT_GATE(ObstacleMaterial.WOOD),
    ENTRANCE_IRON_GATE(ObstacleMaterial.METAL),
    TREE_TRUNK(ObstacleMaterial.WOOD),
    GRAVE_STONE(ObstacleMaterial.STONE),
    BOULDER(ObstacleMaterial.STONE),
    STUMP(ObstacleMaterial.WOOD),
    FALLEN_LOG(ObstacleMaterial.WOOD),
    CATACOMB_DOOR(ObstacleMaterial.WOOD),
    CATACOMB_LOCKED_DOOR(ObstacleMaterial.WOOD),
    CATACOMB_PRISON_GATE(ObstacleMaterial.METAL),
    CATACOMB_EXIT_DOOR(ObstacleMaterial.METAL),
    CATACOMB_BARRICADE(ObstacleMaterial.WOOD),
    CATACOMB_DUMMY(ObstacleMaterial.WOOD),
    CATACOMB_SHELF(ObstacleMaterial.WOOD),
    CATACOMB_PILLAR(ObstacleMaterial.STONE),
    CATACOMB_DESK(ObstacleMaterial.WOOD),
    CATACOMB_CHAIR(ObstacleMaterial.WOOD),
    CATACOMB_BUNK(ObstacleMaterial.WOOD),
    CATACOMB_LATRINE(ObstacleMaterial.WOOD),
    CATACOMB_RUBBLE_DEBRIS(ObstacleMaterial.STONE),
    CATACOMB_WARDROBE(ObstacleMaterial.WOOD),
    CATACOMB_WEAPON_RACK(ObstacleMaterial.WOOD),
    CATACOMB_SAFE(ObstacleMaterial.METAL),
    CATACOMB_CELL_BARS(ObstacleMaterial.METAL)
}

class ObstacleSim(
    val id: Int,
    val kind: ObstacleKind,
    val x: Float,
    val z: Float,
    val halfW: Float,
    val halfD: Float,
    val height: Float,
    val rotY: Float = 0f,
    var storedWeapon: GearItem? = null,
    val isDestructible: Boolean = isDestructibleKind(kind),
    var hp: Float = defaultHpForKind(kind),
    var alive: Boolean = true,
    var breakAnim: Float = 0f,
    var hitShake: Float = 0f,
    var storedGear: GearItem? = null,
    var storedGold: Int = 0,
    var storedIron: Int = 0,
    var storedBandages: Int = 0,
    val playerOnlyDamage: Boolean = isPlayerOnlyDamageKind(kind),
    val variant: Int = 0,
    // Auto-tiled block fence metadata (v1.2.1): N=1 (-Y), E=2 (+X), S=4 (+Y), W=8 (-X)
    var fenceMask: Int = 0,
    val gridX: Int = -1,
    val gridY: Int = -1,
    val cellHalfLen: Float = 1.0f,
    val hasCornerTorch: Boolean = false,
    // Exact multi-box colliders relative to (x, z), rotated by rotY (v1.2.2)
    val subBoxes: List<LocalObb> = emptyList(),
    val baseY: Float = 0f
) {
    val hasDebris: Boolean get() = isDestructible && !alive

    val topY: Float get() = baseY + effectiveHeight

    val effectiveHeight: Float
        get() = when {
            alive -> height
            else -> 0f
        }

    fun fencePostHalf(): Float = when {
        hasCornerTorch -> LEVEL1_CONFIG.cornerTorchPostHalf
        kind == ObstacleKind.WOOD_FENCE -> LEVEL1_CONFIG.woodFencePostHalf
        else -> LEVEL1_CONFIG.ironFencePostHalf
    }

    fun fenceRailHalf(): Float =
        if (kind == ObstacleKind.WOOD_FENCE) LEVEL1_CONFIG.woodFenceRailHalfThickness
        else LEVEL1_CONFIG.ironFenceRailHalfThickness

    fun fenceCollisionHalfThickness(): Float =
        max(
            LEVEL1_CONFIG.cornerTorchPostHalf,
            max(LEVEL1_CONFIG.woodFencePostHalf, max(LEVEL1_CONFIG.ironFencePostHalf, fenceRailHalf()))
        )

    /** Zero-allocation AABB half-extents writer: `out2[0] = hx`, `out2[1] = hz`. */
    fun fillBoundingHalfExtents(out2: FloatArray) {
        if ((kind == ObstacleKind.WOOD_FENCE || kind == ObstacleKind.IRON_FENCE) && gridX >= 0) {
            val pr = fencePostHalf()
            val rt = fenceCollisionHalfThickness()
            out2[0] = if ((fenceMask and (FENCE_W or FENCE_E)) != 0) cellHalfLen else max(pr, rt)
            out2[1] = if ((fenceMask and (FENCE_N or FENCE_S)) != 0) cellHalfLen else max(pr, rt)
            return
        }
        if (subBoxes.isNotEmpty()) {
            var maxLocalX = 0f
            var maxLocalZ = 0f
            for (i in subBoxes.indices) {
                val b = subBoxes[i]
                val ax = kotlin.math.abs(b.offsetX) + b.halfW
                val az = kotlin.math.abs(b.offsetY) + b.halfL
                if (ax > maxLocalX) maxLocalX = ax
                if (az > maxLocalZ) maxLocalZ = az
            }
            if (rotY == 0f) {
                out2[0] = maxLocalX
                out2[1] = maxLocalZ
                return
            }
            val c = kotlin.math.abs(kotlin.math.cos(rotY))
            val s = kotlin.math.abs(kotlin.math.sin(rotY))
            out2[0] = maxLocalX * c + maxLocalZ * s
            out2[1] = maxLocalX * s + maxLocalZ * c
            return
        }
        if (rotY == 0f || kind == ObstacleKind.TREE_TRUNK) {
            out2[0] = halfW
            out2[1] = halfD
            return
        }
        val c = kotlin.math.abs(kotlin.math.cos(rotY))
        val s = kotlin.math.abs(kotlin.math.sin(rotY))
        out2[0] = halfW * c + halfD * s
        out2[1] = halfW * s + halfD * c
    }

    /** Conservative world-space AABB half-extents for spatial rasterization into the fine nav grid. */
    fun boundingHalfExtents(): Pair<Float, Float> {
        val tmp = FloatArray(2)
        fillBoundingHalfExtents(tmp)
        return tmp[0] to tmp[1]
    }

    private fun overlapsAabbLocal(lx: Float, lz: Float, x0: Float, x1: Float, z0: Float, z1: Float, r: Float): Boolean {
        val cx = lx.coerceIn(x0, x1)
        val cz = lz.coerceIn(z0, z1)
        val dx = lx - cx
        val dz = lz - cz
        return dx * dx + dz * dz < r * r
    }

    fun overlapsCircle(cx: Float, cz: Float, r: Float): Boolean {
        if (!alive) return false // Broken doors, fences, and crates leave zero collision
        if (kind == ObstacleKind.TREE_TRUNK) {
            val dx = cx - x
            val dz = cz - z
            val rr = halfW + r
            return dx * dx + dz * dz < rr * rr
        }
        if ((kind == ObstacleKind.WOOD_FENCE || kind == ObstacleKind.IRON_FENCE) && gridX >= 0) {
            // Use one rail thickness across all fence segments to avoid collision steps.
            val lx = cx - x
            val lz = cz - z
            val postR = fencePostHalf()
            if (overlapsAabbLocal(lx, lz, -postR, postR, -postR, postR, r)) return true
            val stripT = fenceCollisionHalfThickness()
            val arm = cellHalfLen
            val m = fenceMask
            if ((m and FENCE_N) != 0 && overlapsAabbLocal(lx, lz, -stripT, stripT, -arm, 0f, r)) return true
            if ((m and FENCE_S) != 0 && overlapsAabbLocal(lx, lz, -stripT, stripT, 0f, arm, r)) return true
            if ((m and FENCE_W) != 0 && overlapsAabbLocal(lx, lz, -arm, 0f, -stripT, stripT, r)) return true
            if ((m and FENCE_E) != 0 && overlapsAabbLocal(lx, lz, 0f, arm, -stripT, stripT, r)) return true
            return false
        }
        if (subBoxes.isNotEmpty()) {
            val dx = cx - x
            val dz = cz - z
            val lx: Float
            val lz: Float
            if (rotY != 0f) {
                val c = kotlin.math.cos(-rotY)
                val s = kotlin.math.sin(-rotY)
                lx = dx * c + dz * s
                lz = -dx * s + dz * c
            } else {
                lx = dx
                lz = dz
            }
            for (i in subBoxes.indices) {
                val b = subBoxes[i]
                if (overlapsAabbLocal(lx, lz, b.offsetX - b.halfW, b.offsetX + b.halfW, b.offsetY - b.halfL, b.offsetY + b.halfL, r)) {
                    return true
                }
            }
            return false
        }
        if (rotY != 0f) {
            return overlapsRotatedBox(cx, cz, r, x, z, rotY, halfW, halfD)
        }
        val closestX = cx.coerceIn(x - halfW, x + halfW)
        val closestZ = cz.coerceIn(z - halfD, z + halfD)
        val dx = cx - closestX
        val dz = cz - closestZ
        return dx * dx + dz * dz < r * r
    }

    fun overlapsAabb(cx: Float, cz: Float, r: Float): Boolean {
        if (!alive) return false
        return overlapsCircle(cx, cz, r)
    }

    companion object {
        const val FENCE_N = 1 // -Y / -Z_gl
        const val FENCE_E = 2 // +X
        const val FENCE_S = 4 // +Y / +Z_gl
        const val FENCE_W = 8 // -X

        fun isDestructibleKind(kind: ObstacleKind): Boolean = when (kind) {
            ObstacleKind.WOOD_FENCE,
            ObstacleKind.STOREHOUSE_DOOR,
            ObstacleKind.CRYPT_GATE,
            ObstacleKind.CATACOMB_LOCKED_DOOR,
            ObstacleKind.CATACOMB_BARRICADE,
            ObstacleKind.CATACOMB_DUMMY -> true
            else -> false
        }

        fun isPlayerOnlyDamageKind(kind: ObstacleKind): Boolean = when (kind) {
            ObstacleKind.STOREHOUSE_DOOR,
            ObstacleKind.CRYPT_GATE,
            ObstacleKind.CATACOMB_LOCKED_DOOR -> true
            else -> false
        }

        fun defaultHpForKind(kind: ObstacleKind): Float = when (kind) {
            ObstacleKind.WOOD_FENCE -> LEVEL1_CONFIG.woodFenceHp
            ObstacleKind.STOREHOUSE_DOOR -> LEVEL1_CONFIG.storehouseDoorHp
            ObstacleKind.CRYPT_GATE -> LEVEL1_CONFIG.cryptGateHp
            ObstacleKind.CATACOMB_LOCKED_DOOR -> CATACOMB_DEFAULT_CONFIG.loot.storageDoorHp
            ObstacleKind.CATACOMB_BARRICADE -> CATACOMB_DEFAULT_CONFIG.loot.barricadeHp
            ObstacleKind.CATACOMB_DUMMY -> CATACOMB_DEFAULT_CONFIG.loot.dummyHp
            else -> 20f
        }
    }
}

class ChestSim(
    val id: Int,
    val x: Float,
    val z: Float,
    val yaw: Float = 0f,
    val guaranteedNextLevel: Boolean = false,
    var opened: Boolean = false,
    var openAnim: Float = 0f
)

class TorchPickupSim(
    val x: Float,
    val z: Float,
    var picked: Boolean = false
)

// =========================================================================
// Pure-data Level 1 structures (Ground plane X/Y, vertical +Z up)
// =========================================================================

enum class GraveOrientation { HORIZONTAL, VERTICAL }
enum class FenceMode { WOOD, IRON, NONE }
enum class TreeSpecies { OAK, SPRUCE }
enum class NaturePropKind { BOULDER, STUMP, FALLEN_LOG, DRY_BUSH }
enum class SectorKind { SPAWN, CRYPT, STOREHOUSE, GRAVES, TREES, EMPTY }

data class GraveBlockData(
    val id: Int,
    val cellX: Int,
    val cellY: Int,
    val widthCells: Int,
    val heightCells: Int,
    val orientation: GraveOrientation,
    val fenceMode: FenceMode,
    val litCornerIndex: Int
)

data class GraveData(
    val x: Float,
    val y: Float,
    val z: Float,
    val variant: Int,
    val yawDeg: Float,
    val halfWidth: Float,
    val halfDepth: Float,
    val centerOffsetX: Float = 0f,
    val centerOffsetY: Float = 0f,
    val subBoxes: List<LocalObb> = emptyList()
)

data class TreeBlockData(
    val id: Int,
    val cellX: Int,
    val cellY: Int,
    val widthCells: Int,
    val heightCells: Int,
    val species: TreeSpecies
)

data class TreeData(
    val x: Float,
    val y: Float,
    val z: Float,
    val species: TreeSpecies,
    val scale: Float,
    val yawDeg: Float,
    val trunkRadius: Float,
    val isOuterForest: Boolean = false
)

data class NaturePropData(
    val x: Float,
    val y: Float,
    val z: Float,
    val kind: NaturePropKind,
    val scale: Float,
    val yawDeg: Float,
    val halfW: Float,
    val halfD: Float,
    val variant: Int = 0
)

data class CryptData(
    val cellX: Int,
    val cellY: Int,
    val widthCells: Int,
    val depthCells: Int,
    val floorZ: Float,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val doorX: Float,
    val doorY: Float,
    val doorFacingDirY: Int, // -1 (north/up) or +1 (south/down)
    val stairTopX: Float,
    val stairTopY: Float,
    val stairBottomX: Float,
    val stairBottomY: Float,
    val stairWidth: Float,
    val wallHeight: Float = 3.5f,
    val stairStepCount: Int = 14,
    val stairStepHeight: Float = 0.20f,
    val stairStepLength: Float = 0.25f,
    val stairBottomZ: Float = floorZ - stairStepCount * stairStepHeight,
    val stairTriggerDepthFrac: Float = 0.72f
)

data class StorehouseData(
    val cellX: Int,
    val cellY: Int,
    val widthCells: Int,
    val depthCells: Int,
    val floorZ: Float,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val doorX: Float,
    val doorY: Float,
    val doorFacingDirY: Int,
    val wallHeight: Float = 2.8f
)

data class EntranceGateData(
    val x: Float,
    val y: Float,
    val z: Float,
    val horizontal: Boolean,
    val widthMeters: Float
)

data class Level1Data(
    val seed: Long,
    val gridWidth: Int,
    val gridHeight: Int,
    val cellSize: Float,
    val samplesPerCell: Int,
    val heightSamplesW: Int,
    val heightSamplesH: Int,
    val sampleStepMeters: Float,
    val skirtMeters: Float,
    val heightGrid: FloatArray,   // +Z up in meters
    val splatWeights: FloatArray, // 4 floats/sample: mud01, autumnGrass01, fallenLeaves01, wetMud02
    val walkableMask: BooleanArray,
    val spawnX: Float,
    val spawnY: Float,
    val spawnZ: Float,
    val entranceGate: EntranceGateData,
    val crypt: CryptData,
    val storehouse: StorehouseData,
    val graveBlocks: List<GraveBlockData>,
    val graves: List<GraveData>,
    val treeBlocks: List<TreeBlockData>,
    val trees: List<TreeData>,
    val paths: List<List<Pair<Float, Float>>>,
    val sectorSize: Int = 14,
    val sectorCols: Int = 6,
    val sectorRows: Int = 6,
    val sectorOriginXCells: Int = 2,
    val sectorOriginYCells: Int = 2,
    val sectorGapCells: Int = 2,
    val sectorKinds: List<SectorKind> = emptyList(),
    val mergedGraveSectorIndices: Set<Int> = emptySet(),
    val roadMask: BooleanArray = BooleanArray(gridWidth * gridHeight),
    val natureProps: List<NaturePropData> = emptyList()
) {
    val mapMetersW: Float get() = gridWidth * cellSize
    val mapMetersH: Float get() = gridHeight * cellSize

    /** Flat ground elevation (0 m). */
    fun terrainZ(wx: Float, wy: Float): Float = 0f

    /** Constant upward surface normal in X/Y/+Z coordinates for the flat floor. */
    fun terrainNormalXyz(wx: Float, wy: Float): Triple<Float, Float, Float> = Triple(0f, 0f, 1f)

    /** Maximum slope angle in degrees across the playable grid area. */
    fun maxPlayableSlopeDegrees(): Float {
        var maxGrad = 0f
        val minIdx = (skirtMeters / sampleStepMeters).toInt().coerceAtLeast(1)
        val maxIdxX = (heightSamplesW - 1 - minIdx).coerceAtLeast(minIdx)
        val maxIdxY = (heightSamplesH - 1 - minIdx).coerceAtLeast(minIdx)
        for (sy in minIdx until maxIdxY) {
            for (sx in minIdx until maxIdxX) {
                val idx = sy * heightSamplesW + sx
                val gx = (heightGrid[idx + 1] - heightGrid[idx]) / sampleStepMeters
                val gy = (heightGrid[idx + heightSamplesW] - heightGrid[idx]) / sampleStepMeters
                maxGrad = max(maxGrad, hypot(gx, gy))
            }
        }
        return Math.toDegrees(atan(maxGrad.toDouble())).toFloat()
    }
}

enum class EnemyAiState {
    IDLE,
    CHASE,
    WINDUP,
    RECOVER,
    STUNNED
}

enum class BossAttackPattern {
    SWEEP,
    SLAM,
    LUNGE
}

enum class EnemyAttackShape {
    CIRCLE,
    CONE,
    LINE
}

class EnemySim(
    val id: Int,
    val kind: EnemyKind,
    val displayName: String,
    var x: Float,
    var z: Float,
    var yaw: Float,
    var hp: Float,
    var maxHp: Float,
    val damage: Int,
    val armor: Int,
    var vx: Float = 0f,
    var vz: Float = 0f,
    var state: EnemyAiState = EnemyAiState.IDLE,
    var stateTimer: Float = 0f,
    var attackCooldown: Float = 0.5f,
    var hitFlash: Float = 0f,
    var walkCycle: Float = 0f,
    var swingAnim: Float = 0f,
    var bleedTimer: Float = 0f,
    var bleedTickTimer: Float = 0f,
    var bleedDps: Float = 0f,
    var aggroed: Boolean = false,
    var bossPattern: BossAttackPattern = BossAttackPattern.SWEEP,
    var bossSummoned: Boolean = false,
    var aimDirX: Float = 0f,
    var aimDirZ: Float = 1f,
    var telegraphActive: Boolean = false,
    var telegraphProgress: Float = 0f,
    var telegraphRadius: Float = 1.6f,
    var telegraphLength: Float = 2.0f,
    var telegraphArcDeg: Float = 110f,
    var telegraphIsLine: Boolean = false,
    var telegraphIsCircle: Boolean = false,
    var telegraphIsCone: Boolean = false,
    var telegraphIsOverhead: Boolean = false,
    var attackShape: EnemyAttackShape = EnemyAttackShape.CONE,
    var pathTiles: List<Pair<Int, Int>> = emptyList(),
    var pathStepMeters: Float = 0f,
    var pathIndex: Int = 0,
    var pathTimer: Float = 0f,
    var pathGoalTx: Int = -1,
    var pathGoalTz: Int = -1,
    var pathStartTx: Int = -1,
    var pathStartTz: Int = -1,
    var pathNodes: IntArray = IntArray(0),
    var pathLength: Int = 0,
    var pathGridW: Int = 0,
    var pathNeedsRecompute: Boolean = false,
    var aiSteerX: Float = 0f,
    var aiSteerZ: Float = 1f,
    var aiHasClearLine: Boolean = false,
    var aiHasDecision: Boolean = false,
    val aggroRadius: Float = 22f,
    val packId: Int = -1,
    var y: Float = 0f,
    val isDummy: Boolean = false,
    val stationary: Boolean = false,
    var carriesCryptKey: Boolean = false,
    val groupId: Int = -1,
    val memberSlotIndex: Int = -1,
    val homeX: Float = x,
    val homeZ: Float = z,
    var wolfRole: WolfRole = WolfRole.NONE,
    var wolfSlotX: Float = x,
    var wolfSlotZ: Float = z,
    var wolfSlotAngle: Float = 0f,
    var wolfAtSlot: Boolean = false,
    var wolfPathCooldown: Float = 0f,
    var wolfReturningHome: Boolean = false,
    var aiDecisionTimer: Float = 0f,
    var hasAttackToken: Boolean = false,
    var singleWolfRetreating: Boolean = false,
    var wolfGrowlCooldown: Float = 0f,
    var wolfRetreatTimer: Float = 0f,
    var wolfSteerX: Float = 0f,
    var wolfSteerZ: Float = 1f,
    var wolfSteerInit: Boolean = false,
    var patrolWaypointsX: FloatArray = FloatArray(0),
    var patrolWaypointsZ: FloatArray = FloatArray(0),
    var patrolWaypointIdx: Int = 0
) {
    var prevX: Float = x
    var prevY: Float = y
    var prevZ: Float = z
    var prevYaw: Float = yaw
    var prevWalkCycle: Float = walkCycle

    var patrolMoving: Boolean = false
    var patrolTargetX: Float = x
    var patrolTargetZ: Float = z
    var patrolWaitTimer: Float = 0f
    var patrolMoveTimer: Float = 0f
    var patrolForward: Boolean = true

    var activeWindupSec: Float = kind.windupSec
    var isFeint: Boolean = false
    var feintTriggerFrac: Float = 0.5f
    var feintStepTimer: Float = 0f
    var feintDirX: Float = 0f
    var feintDirZ: Float = 0f
    var chainRemaining: Int = 0
    var lastAttackShape: EnemyAttackShape? = null

    fun snapPrevState() {
        prevX = x
        prevY = y
        prevZ = z
        prevYaw = yaw
        prevWalkCycle = walkCycle
    }
}

enum class LootKind {
    GOLD,
    IRON,
    BANDAGE,
    GEAR,
    CRYPT_KEY
}

class LootDropSim(
    val id: Int,
    val kind: LootKind,
    var x: Float,
    var z: Float,
    var y: Float = 0.3f,
    var vy: Float = 2.6f,
    val amount: Int = 0,
    val item: GearItem? = null,
    var age: Float = 0f
)

/** Interactive shovel planted in a corner of a grave plot (~5% chance), allowing the hero to dig up level-1 gear. */
class GraveShovelSim(
    val id: Int,
    val graveX: Float,
    val graveZ: Float,
    val shovelX: Float,
    val shovelZ: Float,
    val yawDeg: Float,
    var dug: Boolean = false
)

class ProjectileSim(
    val id: Int,
    val fromHero: Boolean,
    var x: Float,
    var z: Float,
    val vx: Float,
    val vz: Float,
    val damage: Int,
    val armorPierce: Float = 0f,
    var pierceLeft: Int = 1,
    val hitIds: MutableSet<Int> = mutableSetOf(),
    var life: Float = 2.0f,
    val bonusCondPct: Float = 0f,
    val cryActive: Boolean = false,
    val isCrit: Boolean = false,
    var y: Float = 0.9f,
    var vy: Float = 0f
)

enum class ParticleKind {
    DUST,
    BLOOD,
    SPARK,
    SPLINTER,
    STONE,
    SMOKE,
    MIST,
    EMBER
}

class ParticleSim(
    var x: Float,
    var y: Float,
    var z: Float,
    var vx: Float,
    var vy: Float,
    var vz: Float,
    var life: Float,
    val maxLife: Float,
    val size: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val gravity: Float = 7.5f,
    val kind: ParticleKind = ParticleKind.DUST,
    val alpha: Float = 0.45f,
    val drag: Float = 1.6f,
    val growRate: Float = 0.9f
)

class GroundDecalSim(
    val x: Float,
    val z: Float,
    val radius: Float,
    val yaw: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val maxAlpha: Float,
    var life: Float,
    val maxLife: Float
)

class SlashEffectSim(
    val x: Float,
    val z: Float,
    val yaw: Float,
    val radius: Float,
    val fullCircle: Boolean,
    val r: Float,
    val g: Float,
    val b: Float,
    var life: Float,
    val maxLife: Float,
    var delay: Float = 0f,
    val height: Float = 0.94f,
    val tiltDeg: Float = 0f,
    val reverse: Boolean = false,
    val alpha: Float = 0.50f,
    val additive: Boolean = false,
    val isThrust: Boolean = false
)

class DelayedVfx(
    var delay: Float,
    val action: () -> Unit
)

class FloatingWorldText(
    val id: Int,
    val text: String,
    val kind: FloatingTextKind,
    var x: Float,
    var y: Float,
    var z: Float,
    var life: Float,
    val maxLife: Float,
    val scale: Float = 1f
)

class HeroSim(
    var x: Float = 0f,
    var z: Float = 0f,
    var yaw: Float = 0f,
    var vx: Float = 0f,
    var vz: Float = 0f,
    var hp: Float = 100f,
    var stamina: Float = 100f,
    var flaskCharges: Int = 3,
    var walkCycle: Float = 0f,
    var attackTimer: Float = 0f,
    var attackDuration: Float = 0.28f,
    var comboStep: Int = 0,
    var comboResetTimer: Float = 0f,
    var dashTimer: Float = 0f,
    var dashCooldown: Float = 0f,
    var dashDirX: Float = 0f,
    var dashDirZ: Float = 1f,
    var invulnTimer: Float = 0f,
    var secondWindTimer: Float = 0f,
    var skillCooldown: Float = 0f,
    var skillAnimTimer: Float = 0f,
    var cryCooldown: Float = 0f,
    var cryActiveTimer: Float = 0f,
    var hitFlash: Float = 0f,
    var currentSpeed: Float = 0f,
    var touchingWall: Boolean = false,
    var lungeTimer: Float = 0f,
    var lungeDirX: Float = 0f,
    var lungeDirZ: Float = 1f,
    var lungeSpeed: Float = 0f,
    var lastStepSin: Float = 0f,
    var lastStepCos: Float = 1f,
    var wasDashing: Boolean = false,
    var dashDustTimer: Float = 0f,
    var flaskAnimTimer: Float = 0f,
    var flaskAnimDuration: Float = 0.75f,
    var flaskHealPending: Boolean = false,
    var flaskGulpStage: Int = 0,
    var staminaEmptySfxCooldown: Float = 0f,
    var dashInvulnTimer: Float = 0f,
    var postDashTimer: Float = 0f,
    var evasiveBuffTimer: Float = 0f,
    var evasiveCooldown: Float = 0f,
    var swordComboVariant: Int = 0,
    var isBlocking: Boolean = false,
    var parryWindowTimer: Float = 0f,
    var parryRefundReady: Boolean = false,
    var parryFlashTimer: Float = 0f,
    // Level 1 offhand Torch & Exit transition state
    var hasTorch: Boolean = false,
    var torchActive: Boolean = false,
    var torchSwapTimer: Float = 0f,
    var level1StairsTriggered: Boolean = false,
    var level1FadeAlpha: Float = 0f,
    var level1PrototypeEnded: Boolean = false,
    var level1ElapsedSec: Float = 0f,
    var level1NoteVisible: Boolean = false,
    var hasCryptKey: Boolean = false,
    // Level 2 Catacombs Officer Key & Exit staircase state
    var hasCatacombKey: Boolean = false,
    var level2StairsTriggered: Boolean = false,
    var level2FadeAlpha: Float = 0f,
    var level2Ended: Boolean = false,
    // Melee auto-aim rapid turn state (v1.2.1)
    var autoAimTargetYaw: Float? = null,
    var autoAimTurnTimer: Float = 0f,
    var autoAimTurnSpeed: Float = 0f,
    // Vertical movement, stairs, slopes, jumping & falling (v1.2.15)
    var y: Float = 0f,
    var vy: Float = 0f,
    var grounded: Boolean = true,
    var onStairs: Boolean = false,
    var stairClimbDir: Float = 0f,
    var groundSlopeDeg: Float = 0f,
    var isFalling: Boolean = false,
    var airTime: Float = 0f,
    var coyoteTimer: Float = 0f,
    var landingTimer: Float = 0f,
    var landingImpact: Float = 0f,
    var stepUpOffset: Float = 0f,
    var supportGroundY: Float = 0f,
    // Phased Dash (prep half-step -> 2-cell burst -> inertia step) with full i-frames
    var dashPhase: DashPhase = DashPhase.NONE,
    var dashPhaseTimer: Float = 0f,
    var dashPhaseDuration: Float = 0f,
    var dashTotalDuration: Float = 0f,
    var dashPhaseCommandedM: Float = 0f,
    // Phased Jump (prep half-step -> locked 2-cell leap -> inertia step)
    var jumpPhase: JumpPhase = JumpPhase.NONE,
    var jumpPhaseTimer: Float = 0f,
    var jumpPhaseDuration: Float = 0f,
    var jumpDirX: Float = 0f,
    var jumpDirZ: Float = 1f,
    var jumpAirSpeed: Float = 0f,
    var jumpPhaseCommandedM: Float = 0f,
    // Step-based floor locomotion & path-driven gait
    var stepMovePhase: StepMovePhase = StepMovePhase.IDLE,
    var stepPhaseTimer: Float = 0f,
    var stepPhaseDuration: Float = 0f,
    var stepRefDurationSec: Float = 0.36f,
    var stepFirstFromIdle: Boolean = true,
    var stepPhaseCommandedM: Float = 0f,
    var stepDirX: Float = 0f,
    var stepDirZ: Float = 1f,
    var stepTravelYaw: Float = 0f,
    var stepTargetYaw: Float = 0f,
    var stepLeadFootRight: Boolean = false,
    var stepCommittedThisStep: Boolean = false,
    var queuedStepValid: Boolean = false,
    var queuedStepDirX: Float = 0f,
    var queuedStepDirZ: Float = 1f,
    var stickEngaged: Boolean = false,
    var gaitPhase: Float = 0f,
    var prevGaitPhase: Float = 0f,
    var prevFootULeft: Float = 0.25f,
    var prevFootURight: Float = 0.75f,
    // Trajectory + Motion Matching locomotion state
    var mmClipKind: MotionClipKind = MotionClipKind.IDLE,
    var mmClipIdx: Int = 0,
    var mmFrameFloat: Float = 0f,
    var mmMatchCost: Float = 0f,
    var mmBankRollDeg: Float = 0f,
    var mmFootPlantL: Float = 1f,
    var mmFootPlantR: Float = 1f,
    var mmPrevFootPlantL: Float = 1f,
    var mmPrevFootPlantR: Float = 1f,
    var mmTrajCurvatureDeg: Float = 0f
) {
    var radius: Float = 0.40f
    var prevX: Float = x
    var prevY: Float = y
    var prevZ: Float = z
    var prevYaw: Float = yaw
    var prevWalkCycle: Float = walkCycle
    var prevCurrentSpeed: Float = currentSpeed
    var prevAttackTimer: Float = attackTimer
    var prevSkillAnimTimer: Float = skillAnimTimer
    var prevFlaskAnimTimer: Float = flaskAnimTimer
    var prevStepUpOffset: Float = stepUpOffset
    var prevMmFrameFloat: Float = mmFrameFloat

    fun snapPrevState() {
        prevX = x
        prevY = y
        prevZ = z
        prevYaw = yaw
        prevWalkCycle = walkCycle
        prevGaitPhase = gaitPhase
        prevCurrentSpeed = currentSpeed
        prevAttackTimer = attackTimer
        prevSkillAnimTimer = skillAnimTimer
        prevFlaskAnimTimer = flaskAnimTimer
        prevStepUpOffset = stepUpOffset
        prevMmFrameFloat = mmFrameFloat
    }
}

enum class DashPhase { NONE, PREP, BURST, RECOVERY }
enum class JumpPhase { NONE, PREP, AIR, RECOVERY }
enum class StepMovePhase { IDLE, STEPPING, SETTLING }

data class PlatformSurface(
    val id: Int,
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val baseY: Float,
    val topY: Float,
    val label: String = ""
) {
    fun containsCircleXZ(x: Float, z: Float, r: Float): Boolean =
        x + r > minX && x - r < maxX && z + r > minZ && z - r < maxZ

    fun containsPointXZ(x: Float, z: Float, margin: Float = 0f): Boolean =
        x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin
}

data class StairSurface(
    val id: Int,
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val startY: Float,
    val endY: Float,
    val alongX: Boolean,
    val dirSign: Int,
    val stepCount: Int
) {
    val isDescending: Boolean get() = endY < startY

    fun containsPointXZ(x: Float, z: Float, margin: Float = 0f): Boolean =
        x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin

    fun containsCircleXZ(x: Float, z: Float, r: Float): Boolean =
        x + r > minX && x - r < maxX && z + r > minZ && z - r < maxZ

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
        // Match rendered step boxes in MeshBuilder: step k in 0 until n spans [k/n, (k+1)/n]
        // with top surface at startY + (endY - startY) * (k + 1) / n.
        val stepIdx = if (t <= 1e-4f) {
            0
        } else {
            kotlin.math.ceil((t * n - 1e-4f).toDouble()).toInt().coerceIn(1, n)
        }
        val stepFrac = stepIdx.toFloat() / n.toFloat()
        return startY + (endY - startY) * stepFrac
    }

    fun smoothHeightAt(wx: Float, wz: Float): Float {
        val t = tAt(wx, wz)
        return startY + (endY - startY) * t
    }

    fun slopeDeg(): Float {
        val span = if (alongX) (maxX - minX) else (maxZ - minZ)
        val rise = kotlin.math.abs(endY - startY)
        return Math.toDegrees(kotlin.math.atan2(rise.toDouble(), span.coerceAtLeast(0.05f).toDouble())).toFloat()
    }
}

data class RampSurface(
    val id: Int,
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val startY: Float,
    val endY: Float,
    val alongX: Boolean,
    val dirSign: Int
) {
    fun containsPointXZ(x: Float, z: Float, margin: Float = 0f): Boolean =
        x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin

    fun containsCircleXZ(x: Float, z: Float, r: Float): Boolean =
        x + r > minX && x - r < maxX && z + r > minZ && z - r < maxZ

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
        return startY + (endY - startY) * t
    }

    fun slopeDeg(): Float {
        val span = if (alongX) (maxX - minX) else (maxZ - minZ)
        val rise = kotlin.math.abs(endY - startY)
        return Math.toDegrees(kotlin.math.atan2(rise.toDouble(), span.coerceAtLeast(0.05f).toDouble())).toFloat()
    }
}

class PolygonHeightField(
    val samplesW: Int,
    val samplesH: Int,
    val stepMeters: Float,
    val heights: FloatArray
) {
    fun sampleAtGrid(sx: Int, sz: Int): Float {
        val cx = sx.coerceIn(0, samplesW - 1)
        val cz = sz.coerceIn(0, samplesH - 1)
        return heights[cz * samplesW + cx]
    }

    fun heightAt(wx: Float, wz: Float): Float {
        val fx = (wx / stepMeters).coerceIn(0f, (samplesW - 1).toFloat())
        val fz = (wz / stepMeters).coerceIn(0f, (samplesH - 1).toFloat())
        val x0 = fx.toInt().coerceIn(0, samplesW - 2)
        val z0 = fz.toInt().coerceIn(0, samplesH - 2)
        val tx = (fx - x0).coerceIn(0f, 1f)
        val tz = (fz - z0).coerceIn(0f, 1f)
        val h00 = sampleAtGrid(x0, z0)
        val h10 = sampleAtGrid(x0 + 1, z0)
        val h01 = sampleAtGrid(x0, z0 + 1)
        val h11 = sampleAtGrid(x0 + 1, z0 + 1)
        val hx0 = h00 + (h10 - h00) * tx
        val hx1 = h01 + (h11 - h01) * tx
        return hx0 + (hx1 - hx0) * tz
    }

    fun slopeDegAt(wx: Float, wz: Float): Float {
        val eps = 0.25f
        val gx = (heightAt(wx + eps, wz) - heightAt(wx - eps, wz)) / (2f * eps)
        val gz = (heightAt(wx, wz + eps) - heightAt(wx, wz - eps)) / (2f * eps)
        return Math.toDegrees(atan(hypot(gx, gz).toDouble())).toFloat()
    }

    fun normalAt(wx: Float, wz: Float): Triple<Float, Float, Float> {
        val eps = 0.25f
        val gx = (heightAt(wx + eps, wz) - heightAt(wx - eps, wz)) / (2f * eps)
        val gz = (heightAt(wx, wz + eps) - heightAt(wx, wz - eps)) / (2f * eps)
        val nx = -gx
        val ny = 1f
        val nz = -gz
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
        return Triple(nx / len, ny / len, nz / len)
    }
}

class DungeonFloor(
    val floorNumber: Int,
    val biome: Biome,
    val width: Int,
    val height: Int,
    val tiles: ByteArray,
    val spawnX: Float,
    val spawnZ: Float,
    val stairsX: Float,
    val stairsZ: Float,
    val isBossFloor: Boolean,
    val braziers: List<BrazierLight>,
    val props: MutableList<PropSim>,
    val enemies: MutableList<EnemySim>,
    val generationId: Long,
    val obstacles: List<ObstacleSim> = emptyList(),
    val level1: Level1Data? = null,
    val chests: MutableList<ChestSim> = mutableListOf(),
    val torchPickup: TorchPickupSim? = null,
    val platforms: List<PlatformSurface> = emptyList(),
    val stairs: List<StairSurface> = emptyList(),
    val ramps: List<RampSurface> = emptyList(),
    val heightField: PolygonHeightField? = null,
    val groupSpawns: MutableList<GroupSpawn> = mutableListOf(),
    val graveShovels: MutableList<GraveShovelSim> = mutableListOf(),
    val catacomb: CatacombData? = null
) {
    val cellSizeMeters: Float get() = level1?.cellSize ?: 1.0f

    fun terrainHeightAtSim(simX: Float, simZ: Float): Float =
        level1?.terrainZ(simX, simZ) ?: heightField?.heightAt(simX, simZ) ?: 0f

    /**
     * Allocation-free vertical surface query across heightfield, platforms, stairs, ramps & obstacles.
     * Writes optional metadata into [outMeta] (length >= 6):
     * `[0]` onStairs (1/0), `[1]` slopeDeg, `[2]` blockedByHighLedge (1/0),
     * `[3]` stairAlongX (1/0), `[4]` stairSign (-1/0/1), `[5]` highestOverY.
     */
    fun sampleVerticalAt(
        wx: Float,
        wz: Float,
        refY: Float,
        radius: Float,
        maxClimb: Float,
        outMeta: FloatArray? = null,
        obsBuckets: Array<IntArray>? = null,
        obsBaseYs: FloatArray? = null,
        colGridW: Int = 0,
        colGridH: Int = 0,
        colInvCell: Float = 0.5f
    ): Float {
        var bestY = terrainHeightAtSim(wx, wz)
        var bestStairs = false
        var bestStairAlongX = false
        var bestStairSign = 0
        var bestSlope = heightField?.slopeDegAt(wx, wz) ?: 0f
        var blockedByHighLedge = false
        var highestOverY = bestY

        val plats = platforms
        for (i in plats.indices) {
            val p = plats[i]
            if (p.containsPointXZ(wx, wz, radius * 0.28f)) {
                if (p.topY > refY + maxClimb) {
                    if (p.containsPointXZ(wx, wz, 0f)) {
                        blockedByHighLedge = true
                        if (p.topY > highestOverY) highestOverY = p.topY
                    }
                } else if (p.topY > bestY) {
                    bestY = p.topY
                    bestStairs = false
                    bestSlope = 0f
                }
            }
        }

        val l1Crypt = level1?.crypt
        if (l1Crypt != null) {
            val halfW = l1Crypt.stairWidth * 0.5f
            if (wx >= l1Crypt.doorX - halfW && wx <= l1Crypt.doorX + halfW) {
                val inLowerShaft = if (l1Crypt.doorFacingDirY >= 0) {
                    wz >= l1Crypt.minY + 0.24f && wz <= l1Crypt.stairBottomY
                } else {
                    wz >= l1Crypt.stairBottomY && wz <= l1Crypt.maxY - 0.24f
                }
                if (inLowerShaft) {
                    bestY = l1Crypt.stairBottomZ
                    bestStairs = false
                    bestSlope = 0f
                }
            }
        }

        val stairList = stairs
        for (i in stairList.indices) {
            val s = stairList[i]
            val insideStrict = s.containsPointXZ(wx, wz, 0f)
            if (s.isDescending) {
                // Descending stairwell cuts down through the ground plane strictly inside its opening.
                if (insideStrict) {
                    val sy = s.heightAt(wx, wz)
                    if (sy > refY + maxClimb) {
                        blockedByHighLedge = true
                        if (sy > highestOverY) highestOverY = sy
                    } else {
                        bestY = sy
                        bestStairs = true
                        bestStairAlongX = s.alongX
                        bestStairSign = s.dirSign
                        bestSlope = s.slopeDeg()
                    }
                }
            } else if (s.containsPointXZ(wx, wz, radius * 0.18f)) {
                val sy = s.heightAt(wx, wz)
                if (sy > refY + maxClimb) {
                    if (insideStrict) {
                        blockedByHighLedge = true
                        if (sy > highestOverY) highestOverY = sy
                    }
                } else {
                    val beatsBest = sy > bestY || (insideStrict && !bestStairs && sy >= bestY - 0.005f)
                    if (beatsBest) {
                        bestY = sy
                        bestStairs = true
                        bestStairAlongX = s.alongX
                        bestStairSign = s.dirSign
                        bestSlope = s.slopeDeg()
                    }
                }
            }
        }

        val rampList = ramps
        for (i in rampList.indices) {
            val rm = rampList[i]
            if (rm.containsPointXZ(wx, wz, radius * 0.22f)) {
                val ry = rm.heightAt(wx, wz)
                if (ry > refY + maxClimb) {
                    if (rm.containsPointXZ(wx, wz, 0f)) {
                        blockedByHighLedge = true
                        if (ry > highestOverY) highestOverY = ry
                    }
                } else if (ry > bestY) {
                    bestY = ry
                    bestStairs = false
                    bestSlope = rm.slopeDeg()
                }
            }
        }

        val isL1 = level1 != null
        val obs = obstacles
        if (obsBuckets != null && colGridW > 0 && colGridH > 0 && obsBuckets.size >= colGridW * colGridH) {
            val qRad = radius * 0.22f + 0.05f
            val qx0 = kotlin.math.floor((wx - qRad) * colInvCell).toInt().coerceIn(0, colGridW - 1)
            val qx1 = kotlin.math.floor((wx + qRad) * colInvCell).toInt().coerceIn(0, colGridW - 1)
            val qz0 = kotlin.math.floor((wz - qRad) * colInvCell).toInt().coerceIn(0, colGridH - 1)
            val qz1 = kotlin.math.floor((wz + qRad) * colInvCell).toInt().coerceIn(0, colGridH - 1)
            val r22 = radius * 0.22f
            for (cz in qz0..qz1) {
                val rowOff = cz * colGridW
                for (cx in qx0..qx1) {
                    val bucket = obsBuckets[rowOff + cx]
                    for (bi in bucket.indices) {
                        val oi = bucket[bi]
                        if (oi < 0 || oi >= obs.size) continue
                        val o = obs[oi]
                        if (!o.alive || o.subBoxes.isNotEmpty()) continue
                        if (o.kind == ObstacleKind.WOOD_FENCE || o.kind == ObstacleKind.IRON_FENCE || o.kind == ObstacleKind.TREE_TRUNK) continue
                        val baseY = if (obsBaseYs != null && oi < obsBaseYs.size) obsBaseYs[oi] else if (isL1) terrainHeightAtSim(o.x, o.z) else o.baseY
                        val obsTopY = baseY + o.effectiveHeight
                        if (o.overlapsCircle(wx, wz, r22)) {
                            if (obsTopY > refY + maxClimb) {
                                if (o.overlapsCircle(wx, wz, 0f)) {
                                    blockedByHighLedge = true
                                    if (obsTopY > highestOverY) highestOverY = obsTopY
                                }
                            } else if (obsTopY > bestY) {
                                bestY = obsTopY
                                bestStairs = false
                                bestSlope = 0f
                            }
                        }
                    }
                }
            }
        } else {
            val r22 = radius * 0.22f
            for (i in obs.indices) {
                val o = obs[i]
                if (!o.alive || o.subBoxes.isNotEmpty()) continue
                if (o.kind == ObstacleKind.WOOD_FENCE || o.kind == ObstacleKind.IRON_FENCE || o.kind == ObstacleKind.TREE_TRUNK) continue
                val obsTopY = (if (isL1) terrainHeightAtSim(o.x, o.z) else o.baseY) + o.effectiveHeight
                if (o.overlapsCircle(wx, wz, r22)) {
                    if (obsTopY > refY + maxClimb) {
                        if (o.overlapsCircle(wx, wz, 0f)) {
                            blockedByHighLedge = true
                            if (obsTopY > highestOverY) highestOverY = obsTopY
                        }
                    } else if (obsTopY > bestY) {
                        bestY = obsTopY
                        bestStairs = false
                        bestSlope = 0f
                    }
                }
            }
        }

        if (outMeta != null && outMeta.size >= 6) {
            outMeta[0] = if (bestStairs) 1f else 0f
            outMeta[1] = bestSlope
            outMeta[2] = if (blockedByHighLedge) 1f else 0f
            outMeta[3] = if (bestStairAlongX) 1f else 0f
            outMeta[4] = bestStairSign.toFloat()
            outMeta[5] = highestOverY
        }
        return bestY
    }

    fun tileAt(tx: Int, tz: Int): Byte {
        if (tx < 0 || tz < 0 || tx >= width || tz >= height) return TILE_VOID
        return tiles[tz * width + tx]
    }

    fun isWalkable(tx: Int, tz: Int): Boolean {
        return tileAt(tx, tz) == TILE_FLOOR
    }

    fun isCutawayWall(tx: Int, tz: Int): Boolean {
        return isWalkable(tx - 1, tz) ||
            isWalkable(tx, tz - 1) ||
            isWalkable(tx - 1, tz - 1)
    }
}
