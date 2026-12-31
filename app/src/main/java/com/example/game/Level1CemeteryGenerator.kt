package com.example.game

import com.example.model.Biome
import com.example.model.DevTuningConfig
import com.example.model.EnemyKind
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Deterministic procedural generator for Location 1 «Кладбище» (Release 1.2.5).
 *
 * Fixed layout:
 * - Map: 98 width x 104 height (1 cell = 1 m), 6x6 grid of 14x14 sectors.
 * - 2-cell inter-sector gaps (wet mud roads), 2-cell L/R/T outer margins (normal ground),
 *   8-cell bottom damper zone at spawn (normal ground).
 * - Far row (r = 5, sy = 0): Crypt and Secret Storehouse in two distinct random sectors,
 *   facing South toward spawn with >= 3 free cells in front inside their sector.
 * - Remaining 34 sectors rolled in order r = 0..5, c = 0..5: Graves 60%, Trees 30%, Empty 10%.
 * - Rules 3a (max 2 grave sectors per group, no adjacent pairs), 3b (<= 3 grave blocks in any 2x2),
 *   3c (>= 1 grave block in r = 0 near spawn).
 * - Shared level-wide grave orientation, 2x3 centered plots, 70% fill; single wood fence (0 exits),
 *   merged 30x14 / 14x30 iron fence (4 random 2-cell exits >= 2 cells from corners), 4 lit corner torches.
 * - Tree blocks: full 14x14 (7x7 2x2 plots), centered trees, 60% fill, 1 species, 1 non-edge empty corridor.
 * - BFS reachability from spawn with hero radius & real colliders (up to 50 seed retries).
 */
object Level1CemeteryGenerator {

    private const val CELL_EMPTY: Byte = 0
    private const val CELL_PATH: Byte = 1
    private const val CELL_CRYPT_WALL: Byte = 3
    private const val CELL_CRYPT_FLOOR: Byte = 4
    private const val CELL_CRYPT_GATE: Byte = 5
    private const val CELL_STOREHOUSE_WALL: Byte = 6
    private const val CELL_STOREHOUSE_FLOOR: Byte = 7
    private const val CELL_STOREHOUSE_DOOR: Byte = 8
    private const val CELL_GRAVE_PLOT: Byte = 9
    private const val CELL_TREE_TRUNK: Byte = 10
    private const val CELL_WOOD_FENCE: Byte = 11
    private const val CELL_IRON_FENCE: Byte = 12

    private const val MAX_REACHABILITY_RETRIES = 50
    private const val HERO_REACH_RADIUS = 0.25f

    private data class FlatPad(
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float,
        val collar: Float = 1.6f,
        var targetZ: Float = 0f
    )

    private data class FenceCellKey(val gx: Int, val gy: Int)

    private data class MergedPair(val s1: Pair<Int, Int>, val s2: Pair<Int, Int>)

    fun generate(
        seed: Long,
        tuning: DevTuningConfig = DevTuningConfig.DEFAULT,
        cfg: Level1Config = LEVEL1_CONFIG
    ): DungeonFloor {
        var lastFloor: DungeonFloor? = null
        for (attempt in 0 until MAX_REACHABILITY_RETRIES) {
            val attemptSeed = if (attempt == 0) {
                seed
            } else {
                seed xor (attempt.toLong() * 0x517cc1b727220a95L)
            }
            val (floor, ok) = generateAttempt(attemptSeed, seed, tuning, cfg)
            lastFloor = floor
            if (ok) return floor
        }
        return lastFloor!!
    }

    private fun generateAttempt(
        rngSeed: Long,
        logicalSeed: Long,
        tuning: DevTuningConfig,
        cfg: Level1Config
    ): Pair<DungeonFloor, Boolean> {
        val rng = Random(rngSeed)
        val cellSize = cfg.cellSizeMeters
        val sectorCols = Level1Config.SECTOR_COLS // 6
        val sectorRows = Level1Config.SECTOR_ROWS // 6
        val secSize = Level1Config.SECTOR_SIZE_CELLS // 14
        val gapCells = Level1Config.SECTOR_GAP_CELLS // 2
        val marginCells = Level1Config.PERIMETER_MARGIN_CELLS // 2
        val damperZoneCells = cfg.spawnDamperZoneCells // 8
        val sectorStride = secSize + gapCells // 16

        val gridW = Level1Config.MAP_WIDTH_CELLS // 98 = 2 + 6*14 + 5*2 + 2
        val damperStartY = marginCells + sectorRows * secSize + (sectorRows - 1) * gapCells // 96
        val damperEndY = damperStartY + damperZoneCells // 104
        val gridH = Level1Config.MAP_HEIGHT_CELLS // 104
        val mapW = gridW * cellSize
        val mapH = gridH * cellSize

        fun sectorStartX(sx: Int): Int = marginCells + sx * sectorStride
        fun sectorStartY(sy: Int): Int = marginCells + sy * sectorStride

        val cellKinds = ByteArray(gridW * gridH)
        val roadMask = BooleanArray(gridW * gridH)
        val sectorKinds = Array(sectorCols * sectorRows) { SectorKind.EMPTY }
        val assignedSectors = BooleanArray(sectorCols * sectorRows)

        fun inBounds(gx: Int, gy: Int): Boolean = gx in 0 until gridW && gy in 0 until gridH
        fun cellAt(gx: Int, gy: Int): Byte = if (inBounds(gx, gy)) cellKinds[gy * gridW + gx] else CELL_CRYPT_WALL
        fun setCell(gx: Int, gy: Int, kind: Byte) {
            if (inBounds(gx, gy)) cellKinds[gy * gridW + gx] = kind
        }
        fun isRoad(gx: Int, gy: Int): Boolean = inBounds(gx, gy) && roadMask[gy * gridW + gx]
        fun cellCenterX(gx: Int): Float = (gx + 0.5f) * cellSize
        fun cellCenterY(gy: Int): Float = (gy + 0.5f) * cellSize
        fun sectorIndex(sx: Int, sy: Int): Int = sy * sectorCols + sx

        // 1. Mark ONLY 2-cell inter-sector gaps as wet mud roads; margins & damper stay normal ground
        val sectorsMaxCoord = gridW - marginCells // 96 (also == damperStartY)
        for (y in marginCells until sectorsMaxCoord) {
            val relY = y - marginCells
            val inYGap = (relY % sectorStride) >= secSize
            for (x in marginCells until sectorsMaxCoord) {
                val relX = x - marginCells
                val inXGap = (relX % sectorStride) >= secSize
                if (inXGap || inYGap) {
                    val idx = y * gridW + x
                    roadMask[idx] = true
                    cellKinds[idx] = CELL_PATH
                }
            }
        }

        // 2. Spawn at bottom center inside 8-cell damper zone, facing North
        val spawnX = mapW * 0.5f // 49.0m
        val spawnCellX = (spawnX / cellSize).toInt().coerceIn(1, gridW - 2)
        val spawnCellY = damperEndY - 3 // cell 101 -> y = 101.5m
        val spawnY = cellCenterY(spawnCellY)

        val entranceGate = EntranceGateData(
            x = spawnX,
            y = mapH - 0.25f,
            z = 0f,
            horizontal = true,
            widthMeters = cellSize * 4f
        )

        // 3. Far rows (r = 4..5 -> sy in 0..1): Crypt row & column vary by seed; Secret Storehouse in row 0 distinct from Crypt.
        //    Both stay far from spawn (>= 44m) with South-facing open approach and >= 3 free cells inside sector.
        val cryptW = cfg.cryptWidthCells // 4
        val cryptD = cfg.cryptDepthCells // 6
        val storeW = cfg.storehouseWidthCells // 4
        val storeD = cfg.storehouseDepthCells // 4

        val cryptSy = if (sectorRows >= 2) rng.nextInt(0, 2) else 0
        val cryptSx = rng.nextInt(0, sectorCols)
        val storeSy = 0
        val storeCandidates = (0 until sectorCols).filter { it != cryptSx || storeSy != cryptSy }
        val storeSx = storeCandidates[rng.nextInt(storeCandidates.size)]

        sectorKinds[sectorIndex(cryptSx, cryptSy)] = SectorKind.CRYPT
        assignedSectors[sectorIndex(cryptSx, cryptSy)] = true
        sectorKinds[sectorIndex(storeSx, storeSy)] = SectorKind.STOREHOUSE
        assignedSectors[sectorIndex(storeSx, storeSy)] = true

        // South-facing buildings with >= 3 free cells in front inside their 14x14 sector
        val cryptCellX = sectorStartX(cryptSx) + (secSize - cryptW) / 2
        val cryptMaxStartY = sectorStartY(cryptSy) + secSize - cryptD - 3
        val cryptCellY = rng.nextInt(sectorStartY(cryptSy) + 1, cryptMaxStartY + 1)

        for (y in cryptCellY until cryptCellY + cryptD) {
            for (x in cryptCellX until cryptCellX + cryptW) {
                val isBorder = x == cryptCellX || x == cryptCellX + cryptW - 1 ||
                    y == cryptCellY || y == cryptCellY + cryptD - 1
                val isGateCell = y == cryptCellY + cryptD - 1 && (x == cryptCellX + 1 || x == cryptCellX + 2)
                when {
                    isGateCell -> setCell(x, y, CELL_CRYPT_GATE)
                    isBorder -> setCell(x, y, CELL_CRYPT_WALL)
                    else -> setCell(x, y, CELL_CRYPT_FLOOR)
                }
            }
        }
        val cryptApproachX = cryptCellX + 1
        val cryptApproachY = cryptCellY + cryptD

        val storeCellX = sectorStartX(storeSx) + (secSize - storeW) / 2
        val storeMaxStartY = sectorStartY(storeSy) + secSize - storeD - 3
        val storeCellY = rng.nextInt(sectorStartY(storeSy) + 1, storeMaxStartY + 1)
        val storeDoorCellX = storeCellX + 1 + rng.nextInt(0, 2)
        val storeDoorCellY = storeCellY + storeD - 1
        for (y in storeCellY until storeCellY + storeD) {
            for (x in storeCellX until storeCellX + storeW) {
                val isBorder = x == storeCellX || x == storeCellX + storeW - 1 ||
                    y == storeCellY || y == storeCellY + storeD - 1
                val isDoorCell = x == storeDoorCellX && y == storeDoorCellY
                when {
                    isDoorCell -> setCell(x, y, CELL_STOREHOUSE_DOOR)
                    isBorder -> setCell(x, y, CELL_STOREHOUSE_WALL)
                    else -> setCell(x, y, CELL_STOREHOUSE_FLOOR)
                }
            }
        }
        val storeApproachX = storeDoorCellX
        val storeApproachY = storeDoorCellY + 1

        // 4. Assign remaining 34 sectors in order: r = 0 -> 5 (sy = 5 downTo 0), c = 0 -> 5
        fun orthogonalGraveNeighbors(sx: Int, sy: Int): List<Pair<Int, Int>> {
            val out = ArrayList<Pair<Int, Int>>(4)
            for ((dx, dy) in arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
                val nx = sx + dx
                val ny = sy + dy
                if (nx in 0 until sectorCols && ny in 0 until sectorRows &&
                    sectorKinds[sectorIndex(nx, ny)] == SectorKind.GRAVES
                ) {
                    out.add(nx to ny)
                }
            }
            return out
        }

        fun canPlaceGravesAt(sx: Int, sy: Int): Boolean {
            // Condition 3a: orthogonal component size <= 2 (so no 3+ chains/L-shapes, no adjacent pairs)
            val neigh = orthogonalGraveNeighbors(sx, sy)
            if (neigh.size >= 2) return false
            if (neigh.size == 1) {
                val (nx, ny) = neigh[0]
                val neighborHasOtherGrave = orthogonalGraveNeighbors(nx, ny).any { it.first != sx || it.second != sy }
                if (neighborHasOtherGrave) return false
            }
            // Condition 3b: every 2x2 window containing (sx, sy) has max 3 grave blocks
            for (wy in (sy - 1)..sy) {
                for (wx in (sx - 1)..sx) {
                    if (wx !in 0 until sectorCols - 1 || wy !in 0 until sectorRows - 1) continue
                    var count = 1 // counting candidate (sx, sy)
                    for (dy in 0..1) {
                        for (dx in 0..1) {
                            val cx = wx + dx
                            val cy = wy + dy
                            if ((cx != sx || cy != sy) && sectorKinds[sectorIndex(cx, cy)] == SectorKind.GRAVES) {
                                count++
                            }
                        }
                    }
                    if (count > 3) return false
                }
            }
            return true
        }

        val pGraves = cfg.sectorPGraves // 0.60
        val pTreesEnd = pGraves + cfg.sectorPTrees // 0.90
        val treeFallbackProb = cfg.sectorPTrees / (cfg.sectorPTrees + cfg.sectorPEmpty) // 0.75

        for (r in 0 until sectorRows) {
            val sy = sectorRows - 1 - r // r = 0 -> sy = 5 (near spawn), r = 5 -> sy = 0 (far row)
            for (c in 0 until sectorCols) {
                val sIdx = sectorIndex(c, sy)
                if (assignedSectors[sIdx]) continue
                val roll = rng.nextFloat()
                val desired = when {
                    roll < pGraves -> SectorKind.GRAVES
                    roll < pTreesEnd -> SectorKind.TREES
                    else -> SectorKind.EMPTY
                }
                sectorKinds[sIdx] = if (desired == SectorKind.GRAVES && !canPlaceGravesAt(c, sy)) {
                    if (rng.nextFloat() < treeFallbackProb) SectorKind.TREES else SectorKind.EMPTY
                } else {
                    desired
                }
                assignedSectors[sIdx] = true
            }
            // Condition 3c: row r = 0 (sy = 5) must have at least 1 grave block
            if (r == 0) {
                val hasGraveInRow0 = (0 until sectorCols).any { sectorKinds[sectorIndex(it, sy)] == SectorKind.GRAVES }
                if (!hasGraveInRow0) {
                    val validCols = (0 until sectorCols).filter { canPlaceGravesAt(it, sy) }
                    val pickC = if (validCols.isNotEmpty()) validCols[rng.nextInt(validCols.size)] else rng.nextInt(0, sectorCols)
                    sectorKinds[sectorIndex(pickC, sy)] = SectorKind.GRAVES
                }
            }
        }

        // 5. Partition GRAVES sectors into orthogonal MergedPairs (30x14 / 14x30) and Singles (14x14)
        val mergedSectors = mutableSetOf<Pair<Int, Int>>()
        val mergedPairs = mutableListOf<MergedPair>()
        val singleGraveSectors = mutableListOf<Pair<Int, Int>>()

        for (sy in 0 until sectorRows) {
            for (sx in 0 until sectorCols) {
                if (sectorKinds[sectorIndex(sx, sy)] != SectorKind.GRAVES) continue
                val sec = sx to sy
                if (sec in mergedSectors) continue
                val right = (sx + 1) to sy
                val down = sx to (sy + 1)
                when {
                    sx + 1 < sectorCols && sectorKinds[sectorIndex(sx + 1, sy)] == SectorKind.GRAVES -> {
                        mergedSectors.add(sec)
                        mergedSectors.add(right)
                        mergedPairs.add(MergedPair(sec, right))
                    }
                    sy + 1 < sectorRows && sectorKinds[sectorIndex(sx, sy + 1)] == SectorKind.GRAVES -> {
                        mergedSectors.add(sec)
                        mergedSectors.add(down)
                        mergedPairs.add(MergedPair(sec, down))
                    }
                    else -> singleGraveSectors.add(sec)
                }
            }
        }
        val mergedGraveSectorIndices = mergedSectors.map { sectorIndex(it.first, it.second) }.toSet()

        // 6. Heightmap generation (sampleStep = 0.5 m, 2 samples per cell)
        val samplesPerCell = 2
        val sampleStep = cellSize / samplesPerCell
        val skirt = cfg.outerSkirtCells * cellSize
        val samplesW = ((mapW + skirt * 2f) / sampleStep).toInt() + 1
        val samplesH = ((mapH + skirt * 2f) / sampleStep).toInt() + 1
        val heightGrid = FloatArray(samplesW * samplesH)
        val splatWeights = FloatArray(samplesW * samplesH * 4)

        val p1 = rng.nextFloat() * 100f
        val p2 = rng.nextFloat() * 100f
        val p3 = rng.nextFloat() * 100f

        fun rawNoiseZ(wx: Float, wy: Float): Float {
            val v = sin(wx * 0.085f + p1) * cos(wy * 0.075f + p2) * 0.55f +
                sin((wx + wy) * 0.14f + p3) * 0.30f +
                cos((wx - wy * 0.8f) * 0.21f + p1 * 0.7f) * 0.15f
            return v * cfg.heightAmplitudeMeters
        }

        val cryptPad = FlatPad(
            cryptCellX * cellSize, cryptCellY * cellSize,
            (cryptCellX + cryptW) * cellSize, (cryptCellY + cryptD) * cellSize,
            collar = 1.6f
        )
        val storePad = FlatPad(
            storeCellX * cellSize, storeCellY * cellSize,
            (storeCellX + storeW) * cellSize, (storeCellY + storeD) * cellSize,
            collar = 1.6f
        )
        cryptPad.targetZ = rawNoiseZ((cryptPad.minX + cryptPad.maxX) * 0.5f, (cryptPad.minY + cryptPad.maxY) * 0.5f) * 0.4f
        storePad.targetZ = rawNoiseZ((storePad.minX + storePad.maxX) * 0.5f, (storePad.minY + storePad.maxY) * 0.5f) * 0.4f

        fun padBlendWeight(wx: Float, wy: Float, pad: FlatPad): Float {
            val dx = max(max(pad.minX - wx, 0f), wx - pad.maxX)
            val dy = max(max(pad.minY - wy, 0f), wy - pad.maxY)
            val d = hypot(dx, dy)
            if (d <= 0f) return 1f
            if (d >= pad.collar) return 0f
            val t = d / pad.collar
            return 1f - t * t * (3f - 2f * t)
        }

        fun valueNoise2(x: Float, y: Float): Float {
            val ix = floor(x).toInt()
            val iy = floor(y).toInt()
            val fx = x - ix
            val fy = y - iy
            val ux = fx * fx * (3f - 2f * fx)
            val uy = fy * fy * (3f - 2f * fy)
            fun h(ax: Int, ay: Int): Float {
                val n = sin(ax * 127.1f + ay * 311.7f + p1) * 43758.5453f
                return n - floor(n)
            }
            val a = h(ix, iy)
            val b = h(ix + 1, iy)
            val c = h(ix, iy + 1)
            val d = h(ix + 1, iy + 1)
            return (a * (1f - ux) + b * ux) * (1f - uy) + (c * (1f - ux) + d * ux) * uy
        }

        // Build grave blocks, tree blocks, perimeter, landmarks before finalizing terrain splat weights
        // so that merged block interiors have roadMask = false before splatting!
        val graveBlocks = mutableListOf<GraveBlockData>()
        val placedGraves = mutableListOf<GraveData>()
        val treeBlocks = mutableListOf<TreeBlockData>()
        val placedTrees = mutableListOf<TreeData>()
        val obstacles = mutableListOf<ObstacleSim>()
        val fenceGrid = mutableMapOf<FenceCellKey, ObstacleSim>()
        val torches = mutableListOf<BrazierLight>()
        val props = mutableListOf<PropSim>()
        val graveShovels = mutableListOf<GraveShovelSim>()
        val chests = mutableListOf<ChestSim>()
        val enemies = mutableListOf<EnemySim>()
        val mergedExitCenters = mutableListOf<Pair<Float, Float>>()

        var nextBlockId = 1
        var nextObjId = 1

        // Precompute terrain height sampler (independent of splat weights)
        for (sy in 0 until samplesH) {
            val wy = sy * sampleStep - skirt
            for (sx in 0 until samplesW) {
                val wx = sx * sampleStep - skirt
                var z = rawNoiseZ(wx, wy)
                val wC = padBlendWeight(wx, wy, cryptPad)
                if (wC > 0f) z = z * (1f - wC) + cryptPad.targetZ * wC
                val wS = padBlendWeight(wx, wy, storePad)
                if (wS > 0f) z = z * (1f - wS) + storePad.targetZ * wS
                heightGrid[sy * samplesW + sx] = z
            }
        }

        fun sampleHeight(wx: Float, wy: Float): Float {
            val fx = ((wx + skirt) / sampleStep).coerceIn(0f, (samplesW - 1.001f))
            val fy = ((wy + skirt) / sampleStep).coerceIn(0f, (samplesH - 1.001f))
            val ix = fx.toInt()
            val iy = fy.toInt()
            val tx = fx - ix
            val ty = fy - iy
            val i00 = iy * samplesW + ix
            val h0 = heightGrid[i00] * (1f - tx) + heightGrid[i00 + 1] * tx
            val h1 = heightGrid[i00 + samplesW] * (1f - tx) + heightGrid[i00 + samplesW + 1] * tx
            return h0 * (1f - ty) + h1 * ty
        }

        // 7. Build Grave Blocks (shared orientation rolled once for the entire level)
        val levelGraveOrientation = if (rng.nextBoolean()) GraveOrientation.HORIZONTAL else GraveOrientation.VERTICAL

        fun buildGraveBlock(
            bx: Int,
            by: Int,
            bw: Int,
            bh: Int,
            fenceMode: FenceMode,
            orientation: GraveOrientation
        ) {
            val gb = GraveBlockData(
                id = nextBlockId++,
                cellX = bx,
                cellY = by,
                widthCells = bw,
                heightCells = bh,
                orientation = orientation,
                fenceMode = fenceMode,
                litCornerIndex = -1
            )
            graveBlocks.add(gb)

            // Clear any absorbed 2-cell gap inside merged blocks back to normal ground
            for (yy in by until by + bh) {
                for (xx in bx until bx + bw) {
                    setCell(xx, yy, CELL_EMPTY)
                    roadMask[yy * gridW + xx] = false
                }
            }

            val fKind = if (fenceMode == FenceMode.WOOD) ObstacleKind.WOOD_FENCE else ObstacleKind.IRON_FENCE
            val cellType = if (fenceMode == FenceMode.WOOD) CELL_WOOD_FENCE else CELL_IRON_FENCE
            val hasExits = fenceMode == FenceMode.IRON

            // Merged blocks have 4 exits (1 per side, width 2 cells, >= 2 fence cells from corners).
            // Single wood blocks have 0 exits.
            val gateTopX = if (hasExits) rng.nextInt(bx + 3, bx + bw - 4) else -100
            val gateBottomX = if (hasExits) rng.nextInt(bx + 3, bx + bw - 4) else -100
            val gateLeftY = if (hasExits) rng.nextInt(by + 3, by + bh - 4) else -100
            val gateRightY = if (hasExits) rng.nextInt(by + 3, by + bh - 4) else -100

            if (hasExits) {
                mergedExitCenters.add(((gateTopX + 1f) * cellSize) to ((by + 0.5f) * cellSize))
                mergedExitCenters.add(((gateBottomX + 1f) * cellSize) to ((by + bh - 0.5f) * cellSize))
                mergedExitCenters.add(((bx + 0.5f) * cellSize) to ((gateLeftY + 1f) * cellSize))
                mergedExitCenters.add(((bx + bw - 0.5f) * cellSize) to ((gateRightY + 1f) * cellSize))
            }

            val blockFenceKeys = mutableListOf<FenceCellKey>()
            val c00 = FenceCellKey(bx, by)
            val c10 = FenceCellKey(bx + bw - 1, by)
            val c01 = FenceCellKey(bx, by + bh - 1)
            val c11 = FenceCellKey(bx + bw - 1, by + bh - 1)

            // North and South sides
            for (x in bx until bx + bw) {
                val isCorner = x == bx || x == bx + bw - 1
                if (isCorner || !hasExits || (x != gateTopX && x != gateTopX + 1)) {
                    blockFenceKeys.add(FenceCellKey(x, by))
                }
                if (isCorner || !hasExits || (x != gateBottomX && x != gateBottomX + 1)) {
                    blockFenceKeys.add(FenceCellKey(x, by + bh - 1))
                }
            }
            // West and East sides
            for (y in by + 1 until by + bh - 1) {
                if (!hasExits || (y != gateLeftY && y != gateLeftY + 1)) {
                    blockFenceKeys.add(FenceCellKey(bx, y))
                }
                if (!hasExits || (y != gateRightY && y != gateRightY + 1)) {
                    blockFenceKeys.add(FenceCellKey(bx + bw - 1, y))
                }
            }

            val blockSet = blockFenceKeys.toSet()

            for (fk in blockSet) {
                setCell(fk.gx, fk.gy, cellType)
                var mask = 0
                if (FenceCellKey(fk.gx, fk.gy - 1) in blockSet) mask = mask or ObstacleSim.FENCE_N
                if (FenceCellKey(fk.gx + 1, fk.gy) in blockSet) mask = mask or ObstacleSim.FENCE_E
                if (FenceCellKey(fk.gx, fk.gy + 1) in blockSet) mask = mask or ObstacleSim.FENCE_S
                if (FenceCellKey(fk.gx - 1, fk.gy) in blockSet) mask = mask or ObstacleSim.FENCE_W
                val isCornerTorch = fk == c00 || fk == c10 || fk == c01 || fk == c11
                val wx = cellCenterX(fk.gx)
                val wy = cellCenterY(fk.gy)
                val railHalf = if (fKind == ObstacleKind.WOOD_FENCE) cfg.woodFenceRailHalfThickness else cfg.ironFenceRailHalfThickness
                val obs = ObstacleSim(
                    id = nextObjId++,
                    kind = fKind,
                    x = wx,
                    z = wy,
                    halfW = railHalf,
                    halfD = railHalf,
                    height = cfg.fenceHeight,
                    fenceMask = mask,
                    gridX = fk.gx,
                    gridY = fk.gy,
                    cellHalfLen = cellSize * 0.5f,
                    hasCornerTorch = isCornerTorch
                )
                fenceGrid[fk] = obs
                obstacles.add(obs)
            }

            // 4 lit torches at fence corners
            for (ck in arrayOf(c00, c10, c01, c11)) {
                val tx = cellCenterX(ck.gx)
                val ty = cellCenterY(ck.gy)
                torches.add(
                    BrazierLight(
                        x = tx,
                        z = ty,
                        phase = rng.nextFloat() * 6.28f,
                        wallNormalX = 0f,
                        wallNormalZ = 0f,
                        mountY = sampleHeight(tx, ty) + cfg.fenceTorchMountOffset,
                        lit = true,
                        isFreeStanding = true
                    )
                )
            }

            // Fill inner area (12x12, 28x12, or 12x28) with center-aligned 2x3 / 3x2 grave plots (70% fill)
            val gx0 = bx + 1
            val gy0 = by + 1
            val innerW = bw - 2
            val innerH = bh - 2
            val plotW = if (orientation == GraveOrientation.HORIZONTAL) 3 else 2
            val plotH = if (orientation == GraveOrientation.VERTICAL) 3 else 2
            val yawDeg = if (orientation == GraveOrientation.HORIZONTAL) 90f else 0f

            val plotCols = innerW / plotW
            val plotRows = innerH / plotH
            val startPlotX = gx0 + (innerW - plotCols * plotW) * 0.5f
            val startPlotY = gy0 + (innerH - plotRows * plotH) * 0.5f

            // Pick the inner block corner closest to hero spawn and reserve its corner plot for a 3-crate cluster behind the fence
            val cornerGxs = intArrayOf(gx0, gx0 + innerW - 1, gx0, gx0 + innerW - 1)
            val cornerGys = intArrayOf(gy0, gy0, gy0 + innerH - 1, gy0 + innerH - 1)
            var bestCornerIdx = 0
            var bestCornerDistSq = Float.POSITIVE_INFINITY
            for (ci in 0 until 4) {
                val dx = cellCenterX(cornerGxs[ci]) - spawnX
                val dy = cellCenterY(cornerGys[ci]) - spawnY
                val dSq = dx * dx + dy * dy
                if (dSq < bestCornerDistSq) {
                    bestCornerDistSq = dSq
                    bestCornerIdx = ci
                }
            }
            val crateCornerGx = cornerGxs[bestCornerIdx]
            val crateCornerGy = cornerGys[bestCornerIdx]
            val crateCornerIsWest = (bestCornerIdx == 0 || bestCornerIdx == 2)
            val crateCornerIsNorth = (bestCornerIdx == 0 || bestCornerIdx == 1)
            val reservedCratePlotCx = if (crateCornerIsWest) 0 else (plotCols - 1)
            val reservedCratePlotCy = if (crateCornerIsNorth) 0 else (plotRows - 1)

            val crateTarget = cfg.cratesPerGraveBlock.coerceAtLeast(1)
            val crateInX = if (crateCornerIsWest) 1f else -1f
            val crateInY = if (crateCornerIsNorth) 1f else -1f
            val crateOffsetsX = floatArrayOf(0.08f, 0.92f, 0.08f)
            val crateOffsetsY = floatArrayOf(0.08f, 0.08f, 0.92f)
            val cornerBaseX = cellCenterX(crateCornerGx)
            val cornerBaseY = cellCenterY(crateCornerGy)
            for (ci in 0 until crateTarget) {
                val ox = crateOffsetsX[ci % crateOffsetsX.size] * crateInX
                val oy = crateOffsetsY[ci % crateOffsetsY.size] * crateInY
                val hasBandage = rng.nextFloat() < cfg.crateBandageChance
                props.add(
                    PropSim(
                        id = nextObjId++,
                        kind = PropKind.CRATE,
                        x = cornerBaseX + ox,
                        z = cornerBaseY + oy,
                        rotY = (rng.nextInt(0, 4) * 90f) + (rng.nextFloat() - 0.5f) * 14f,
                        lootKind = if (hasBandage) LootKind.BANDAGE else null,
                        lootAmount = if (hasBandage) 1 else 0
                    )
                )
            }

            val shovelSigns = arrayOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)
            val blockInnerMinX = (gx0 + 0.35f) * cellSize
            val blockInnerMaxX = (gx0 + innerW - 0.35f) * cellSize
            val blockInnerMinY = (gy0 + 0.35f) * cellSize
            val blockInnerMaxY = (gy0 + innerH - 0.35f) * cellSize

            for (cy in 0 until plotRows) {
                val pyF = startPlotY + cy * plotH
                for (cx in 0 until plotCols) {
                    if (cx == reservedCratePlotCx && cy == reservedCratePlotCy) continue
                    val pxF = startPlotX + cx * plotW
                    if (rng.nextFloat() < cfg.graveFillProb) {
                        val variant = rng.nextInt(0, cfg.graveVariantCount)
                        val spec = GRAVE_COLLIDER_SPECS[variant.mod(GRAVE_COLLIDER_SPECS.size)]
                        val hw = spec.width * 0.5f
                        val hd = spec.length * 0.5f
                        val wx = (pxF + plotW * 0.5f) * cellSize
                        val wy = (pyF + plotH * 0.5f) * cellSize
                        val wz = sampleHeight(wx, wy)
                        placedGraves.add(
                            GraveData(
                                x = wx,
                                y = wy,
                                z = wz,
                                variant = variant,
                                yawDeg = yawDeg,
                                halfWidth = hw,
                                halfDepth = hd,
                                centerOffsetX = spec.centerOffsetX,
                                centerOffsetY = spec.centerOffsetY,
                                subBoxes = spec.boxes
                            )
                        )
                        val minCellX = floor(pxF + 0.01f).toInt().coerceIn(gx0, gx0 + innerW - 1)
                        val maxCellX = (ceil(pxF + plotW - 0.01f).toInt() - 1).coerceIn(minCellX, gx0 + innerW - 1)
                        val minCellY = floor(pyF + 0.01f).toInt().coerceIn(gy0, gy0 + innerH - 1)
                        val maxCellY = (ceil(pyF + plotH - 0.01f).toInt() - 1).coerceIn(minCellY, gy0 + innerH - 1)
                        for (yy in minCellY..maxCellY) {
                            for (xx in minCellX..maxCellX) {
                                setCell(xx, yy, CELL_GRAVE_PLOT)
                            }
                        }
                        obstacles.add(
                            ObstacleSim(
                                id = nextObjId++,
                                kind = ObstacleKind.GRAVE_STONE,
                                x = wx,
                                z = wy,
                                halfW = hw,
                                halfD = hd,
                                height = 1.0f,
                                rotY = yawDeg * (PI.toFloat() / 180f),
                                variant = variant,
                                subBoxes = spec.boxes
                            )
                        )

                        // 5% chance to plant a shovel in one corner of this grave plot
                        if (rng.nextFloat() < cfg.graveShovelChance) {
                            val pick = rng.nextInt(4)
                            for (k in 0 until 4) {
                                val (sxSign, sySign) = shovelSigns[(pick + k) % 4]
                                val offX = if (orientation == GraveOrientation.HORIZONTAL) sySign * 1.12f else sxSign * 0.72f
                                val offY = if (orientation == GraveOrientation.HORIZONTAL) sxSign * 0.72f else sySign * 1.12f
                                val shX = wx + offX
                                val shY = wy + offY
                                if (shX in blockInnerMinX..blockInnerMaxX && shY in blockInnerMinY..blockInnerMaxY) {
                                    graveShovels.add(
                                        GraveShovelSim(
                                            id = nextObjId++,
                                            graveX = wx,
                                            graveZ = wy,
                                            shovelX = shX,
                                            shovelZ = shY,
                                            yawDeg = rng.nextFloat() * 360f
                                        )
                                    )
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }

        for (pair in mergedPairs) {
            val (s1, s2) = pair
            val isHoriz = s1.second == s2.second
            val minSx = minOf(s1.first, s2.first)
            val minSy = minOf(s1.second, s2.second)
            val bx = sectorStartX(minSx)
            val by = sectorStartY(minSy)
            val bw = if (isHoriz) secSize * 2 + gapCells else secSize
            val bh = if (isHoriz) secSize else secSize * 2 + gapCells
            buildGraveBlock(bx, by, bw, bh, FenceMode.IRON, levelGraveOrientation)
        }

        for (sec in singleGraveSectors) {
            val bx = sectorStartX(sec.first)
            val by = sectorStartY(sec.second)
            buildGraveBlock(bx, by, secSize, secSize, FenceMode.WOOD, levelGraveOrientation)
        }

        // Compute terrain splat weights after merged grave blocks clear absorbed road gaps
        for (sy in 0 until samplesH) {
            val wy = sy * sampleStep - skirt
            val gy = floor(wy / cellSize).toInt().coerceIn(0, gridH - 1)
            for (sx in 0 until samplesW) {
                val wx = sx * sampleStep - skirt
                val nA = valueNoise2(wx * 0.24f, wy * 0.24f)
                val nB = valueNoise2(wx * 0.52f + 13.7f, wy * 0.52f + 4.3f)
                val gx = floor(wx / cellSize).toInt().coerceIn(0, gridW - 1)

                var wMud = 0.26f + nA * 0.24f
                var wGrass = (0.58f - nA * 0.30f).coerceAtLeast(0.10f)
                var wLeaves = (0.28f + (nB - 0.45f) * 0.46f).coerceAtLeast(0.06f)
                var wWet = if (nA > 0.68f && nB > 0.54f) (nA - 0.68f) * 1.4f else 0f

                if (isRoad(gx, gy)) {
                    val puddle = if (nB > 0.52f) 0.42f + (nB - 0.52f) * 0.70f else 0.18f
                    wMud += 0.35f
                    wWet = max(wWet, puddle)
                    wGrass *= 0.45f
                    wLeaves *= 0.60f
                }

                val sum = (wMud + wGrass + wLeaves + wWet).coerceAtLeast(0.001f)
                val wi = (sy * samplesW + sx) * 4
                splatWeights[wi] = wMud / sum
                splatWeights[wi + 1] = wGrass / sum
                splatWeights[wi + 2] = wLeaves / sum
                splatWeights[wi + 3] = wWet / sum
            }
        }

        // 8. Build Tree blocks: full 14x14 sector = 7x7 plots of 2x2, thinned bare trees (28% fill),
        // passable bare bushes in empty non-corridor plots, 1 species per block, 1 non-edge corridor always empty.
        val natureProps = mutableListOf<NaturePropData>()
        for (sy in 0 until sectorRows) {
            for (sx in 0 until sectorCols) {
                if (sectorKinds[sectorIndex(sx, sy)] != SectorKind.TREES) continue
                val bx = sectorStartX(sx)
                val by = sectorStartY(sy)
                val bw = secSize
                val bh = secSize
                val species = if (rng.nextBoolean()) TreeSpecies.OAK else TreeSpecies.SPRUCE
                treeBlocks.add(TreeBlockData(nextBlockId++, bx, by, bw, bh, species))

                val plotsW = secSize / 2 // 7
                val plotsH = secSize / 2 // 7
                val corridorIsRow = rng.nextBoolean()
                val corridorIdx = rng.nextInt(1, plotsW - 1) // 1..5 (strictly non-edge)

                for (py in 0 until plotsH) {
                    for (px in 0 until plotsW) {
                        if (corridorIsRow && py == corridorIdx) continue
                        if (!corridorIsRow && px == corridorIdx) continue
                        val gx = bx + px * 2
                        val gy = by + py * 2
                        if (rng.nextFloat() < cfg.treeFillProb) {
                            val wx = (gx + 1.0f) * cellSize
                            val wy = (gy + 1.0f) * cellSize
                            val sc = 0.88f + rng.nextFloat() * 0.34f
                            val trunkR = max(cfg.treeTrunkRadiusMeters * sc.coerceIn(0.85f, 1.18f), 0.21f)
                            placedTrees.add(
                                TreeData(
                                    x = wx,
                                    y = wy,
                                    z = sampleHeight(wx, wy),
                                    species = species,
                                    scale = sc,
                                    yawDeg = rng.nextFloat() * 360f,
                                    trunkRadius = trunkR,
                                    isOuterForest = false
                                )
                            )
                            setCell(gx, gy, CELL_TREE_TRUNK)
                            setCell(gx + 1, gy, CELL_TREE_TRUNK)
                            setCell(gx, gy + 1, CELL_TREE_TRUNK)
                            setCell(gx + 1, gy + 1, CELL_TREE_TRUNK)
                            obstacles.add(
                                ObstacleSim(
                                    id = nextObjId++,
                                    kind = ObstacleKind.TREE_TRUNK,
                                    x = wx,
                                    z = wy,
                                    halfW = trunkR,
                                    halfD = trunkR,
                                    height = 3.6f,
                                    rotY = 0f
                                )
                            )
                        } else if (rng.nextFloat() < cfg.treeSectorBushProb) {
                            val jx = (rng.nextFloat() - 0.5f) * 0.70f * cellSize
                            val jy = (rng.nextFloat() - 0.5f) * 0.70f * cellSize
                            val wx = (gx + 1.0f) * cellSize + jx
                            val wy = (gy + 1.0f) * cellSize + jy
                            val sc = 0.82f + rng.nextFloat() * 0.48f
                            val yawDeg = rng.nextFloat() * 360f
                            natureProps.add(
                                NaturePropData(
                                    x = wx,
                                    y = wy,
                                    z = sampleHeight(wx, wy),
                                    kind = NaturePropKind.DRY_BUSH,
                                    scale = sc,
                                    yawDeg = yawDeg,
                                    halfW = 0.45f * sc,
                                    halfD = 0.45f * sc,
                                    variant = rng.nextInt(0, 3)
                                )
                            )
                        }
                    }
                }
            }
        }

        // 9. Outer perimeter iron fence & brick pillars along 98x104 boundary
        val pillarStep = 4 * cellSize
        val perimeterInset = 0.22f
        val xSteps = ceil(mapW / pillarStep).toInt().coerceAtLeast(1)
        val ySteps = ceil(mapH / pillarStep).toInt().coerceAtLeast(1)
        val gateMinX = entranceGate.x - entranceGate.widthMeters * 0.5f // 47.0
        val gateMaxX = entranceGate.x + entranceGate.widthMeters * 0.5f // 51.0

        for (i in 0..xSteps) {
            val px = (i * pillarStep).coerceAtMost(mapW)
            val nx = ((i + 1) * pillarStep).coerceAtMost(mapW)
            // North pillar always; South pillar omitted inside entrance gate opening
            obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.BRICK_PILLAR, px, perimeterInset, 0.36f, 0.36f, 2.5f))
            if (px < gateMinX - 0.35f || px > gateMaxX + 0.35f) {
                obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.BRICK_PILLAR, px, mapH - perimeterInset, 0.36f, 0.36f, 2.5f))
            }
            if (i < xSteps) {
                val midX = (px + nx) * 0.5f
                val spanHalf = (nx - px) * 0.5f
                val railHalf = cfg.ironFenceRailHalfThickness
                obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.IRON_FENCE, midX, perimeterInset, spanHalf, railHalf, 2.1f))
                // South boundary clipped cleanly around entrance gate [gateMinX, gateMaxX]
                if (nx <= gateMinX || px >= gateMaxX) {
                    obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.IRON_FENCE, midX, mapH - perimeterInset, spanHalf, railHalf, 2.1f))
                } else {
                    if (gateMinX - px > 0.1f) {
                        val lMid = (px + gateMinX) * 0.5f
                        val lHalf = (gateMinX - px) * 0.5f
                        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.IRON_FENCE, lMid, mapH - perimeterInset, lHalf, railHalf, 2.1f))
                    }
                    if (nx - gateMaxX > 0.1f) {
                        val rMid = (gateMaxX + nx) * 0.5f
                        val rHalf = (nx - gateMaxX) * 0.5f
                        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.IRON_FENCE, rMid, mapH - perimeterInset, rHalf, railHalf, 2.1f))
                    }
                }
            }
        }

        // Entrance gate centered in South boundary
        val gateHalfW = entranceGate.widthMeters * 0.5f
        val gateLen = entranceGate.widthMeters
        val gateSubBoxes = listOf(
            LocalObb(-gateLen * 0.48f, 0f, 0.27f, 0.27f),
            LocalObb(gateLen * 0.48f, 0f, 0.27f, 0.27f),
            LocalObb(0f, 0f, gateLen * 0.46f, 0.05f)
        )
        obstacles.add(
            ObstacleSim(
                id = nextObjId++,
                kind = ObstacleKind.ENTRANCE_IRON_GATE,
                x = entranceGate.x,
                z = mapH - perimeterInset,
                halfW = gateHalfW,
                halfD = 0.05f,
                height = 2.3f,
                subBoxes = gateSubBoxes
            )
        )

        for (i in 1 until ySteps) {
            val py = i * pillarStep
            obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.BRICK_PILLAR, perimeterInset, py, 0.36f, 0.36f, 2.5f))
            obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.BRICK_PILLAR, mapW - perimeterInset, py, 0.36f, 0.36f, 2.5f))
        }
        for (i in 0 until ySteps) {
            val py = i * pillarStep
            val ny = ((i + 1) * pillarStep).coerceAtMost(mapH)
            val midY = (py + ny) * 0.5f
            val spanHalf = (ny - py) * 0.5f
            val railHalf = cfg.ironFenceRailHalfThickness
            obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.IRON_FENCE, perimeterInset, midY, railHalf, spanHalf, 2.1f))
            obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.IRON_FENCE, mapW - perimeterInset, midY, railHalf, spanHalf, 2.1f))
        }

        // Outer-perimeter decorative forest intentionally removed (hidden in dense distance fog).

        // 10. Crypt & Storehouse physical wall colliders, doors, and guaranteed 2 storehouse chests
        val wt = 0.26f
        val cryptMinX = cryptCellX * cellSize
        val cryptMaxX = (cryptCellX + cryptW) * cellSize
        val cryptMinY = cryptCellY * cellSize
        val cryptMaxY = (cryptCellY + cryptD) * cellSize
        val cryptGateHalf = cellSize * 1.0f
        val stairCenterX = (cellCenterX(cryptCellX + 1) + cellCenterX(cryptCellX + 2)) * 0.5f

        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, cryptMinX, (cryptMinY + cryptMaxY) * 0.5f, wt, cryptD * cellSize * 0.5f, 3.5f))
        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, cryptMaxX, (cryptMinY + cryptMaxY) * 0.5f, wt, cryptD * cellSize * 0.5f, 3.5f))
        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, (cryptMinX + cryptMaxX) * 0.5f, cryptMinY, cryptW * cellSize * 0.5f, wt, 3.5f))
        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, (cryptMinX + (stairCenterX - cryptGateHalf)) * 0.5f, cryptMaxY, ((stairCenterX - cryptGateHalf) - cryptMinX) * 0.5f, wt, 3.5f))
        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, ((stairCenterX + cryptGateHalf) + cryptMaxX) * 0.5f, cryptMaxY, (cryptMaxX - (stairCenterX + cryptGateHalf)) * 0.5f, wt, 3.5f))
        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.CRYPT_GATE, stairCenterX, cryptMaxY, cryptGateHalf, 0.11f, 2.75f))

        val stWt = 0.22f
        val stMinX = storeCellX * cellSize
        val stMaxX = (storeCellX + storeW) * cellSize
        val stMinY = storeCellY * cellSize
        val stMaxY = (storeCellY + storeD) * cellSize
        val stDoorX = cellCenterX(storeDoorCellX)
        val stDoorY = stMaxY
        val stDoorHalf = cellSize * 0.5f

        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, stMinX, (stMinY + stMaxY) * 0.5f, stWt, storeD * cellSize * 0.5f, 2.8f))
        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, stMaxX, (stMinY + stMaxY) * 0.5f, stWt, storeD * cellSize * 0.5f, 2.8f))
        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, (stMinX + stMaxX) * 0.5f, stMinY, storeW * cellSize * 0.5f, stWt, 2.8f))
        if (stDoorX - stDoorHalf > stMinX + 0.05f) {
            obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, (stMinX + (stDoorX - stDoorHalf)) * 0.5f, stDoorY, ((stDoorX - stDoorHalf) - stMinX) * 0.5f, stWt, 2.8f))
        }
        if (stMaxX > stDoorX + stDoorHalf + 0.05f) {
            obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.WALL_SEGMENT, ((stDoorX + stDoorHalf) + stMaxX) * 0.5f, stDoorY, (stMaxX - (stDoorX + stDoorHalf)) * 0.5f, stWt, 2.8f))
        }
        obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.STOREHOUSE_DOOR, stDoorX, stDoorY, stDoorHalf, 0.09f, 2.25f))

        val storeChestY = cellCenterY(storeCellY + 1)
        chests.add(ChestSim(nextObjId++, cellCenterX(storeCellX + 1), storeChestY, yaw = 0f, guaranteedNextLevel = true))
        chests.add(ChestSim(nextObjId++, cellCenterX(storeCellX + 2), storeChestY, yaw = 0f, guaranteedNextLevel = true))

        // Helper: check if cell is inside any closed wooden fence grave block
        fun isInsideClosedWoodBlock(gx: Int, gy: Int): Boolean {
            for (gb in graveBlocks) {
                if (gb.fenceMode == FenceMode.WOOD &&
                    gx in gb.cellX until (gb.cellX + gb.widthCells) &&
                    gy in gb.cellY until (gb.cellY + gb.heightCells)
                ) {
                    return true
                }
            }
            return false
        }

        fun isInsideAnyGraveBlock(gx: Int, gy: Int): Boolean {
            for (gb in graveBlocks) {
                if (gx in gb.cellX until (gb.cellX + gb.widthCells) &&
                    gy in gb.cellY until (gb.cellY + gb.heightCells)
                ) {
                    return true
                }
            }
            return false
        }

        fun isNearEntranceOrExit(wx: Float, wy: Float): Boolean {
            if (wx in (cryptMinX - 0.5f)..(cryptMaxX + 0.5f) && wy in cryptMaxY..(cryptMaxY + 3.2f)) return true
            if (wx in (stMinX - 0.5f)..(stMaxX + 0.5f) && wy in stMaxY..(stMaxY + 3.2f)) return true
            for ((ex, ey) in mergedExitCenters) {
                if (hypot(wx - ex, wy - ey) < 2.2f) return true
            }
            return false
        }

        // 10b. 1-2 false/decoy dead-end alcoves inside EMPTY sectors (open 2-cell road entrance, lit fence spur, decorative rubble/bush)
        //      Built BEFORE staticBuckets & staticVisited BFS so full map reachability always holds cleanly.
        val decoyTargets = mutableListOf<Pair<Float, Float>>()
        val emptySectorsList = mutableListOf<Pair<Int, Int>>()
        for (sy in 0 until sectorRows - 1) {
            for (sx in 0 until sectorCols) {
                if (sectorKinds[sectorIndex(sx, sy)] == SectorKind.EMPTY) {
                    emptySectorsList.add(sx to sy)
                }
            }
        }
        // Fallback if RNG rolled 0 empty sectors in rows 0..4: check row 5 EMPTY sectors too
        if (emptySectorsList.isEmpty()) {
            for (sx in 0 until sectorCols) {
                if (sectorKinds[sectorIndex(sx, sectorRows - 1)] == SectorKind.EMPTY) {
                    emptySectorsList.add(sx to (sectorRows - 1))
                }
            }
        }
        emptySectorsList.shuffle(rng)
        val decoyCount = minOf(emptySectorsList.size, rng.nextInt(1, 3))
        for (di in 0 until decoyCount) {
            val (dsx, dsy) = emptySectorsList[di]
            val bx = sectorStartX(dsx) + 4
            val by = sectorStartY(dsy) + 4
            val bw = 6
            val bh = 6
            val openSouth = rng.nextBoolean()
            val decoyKeys = mutableListOf<FenceCellKey>()
            for (x in bx until bx + bw) {
                if (openSouth || (x != bx + 2 && x != bx + 3)) {
                    decoyKeys.add(FenceCellKey(x, by))
                }
                if (!openSouth || (x != bx + 2 && x != bx + 3)) {
                    decoyKeys.add(FenceCellKey(x, by + bh - 1))
                }
            }
            for (y in (by + 1) until (by + bh - 1)) {
                decoyKeys.add(FenceCellKey(bx, y))
                decoyKeys.add(FenceCellKey(bx + bw - 1, y))
            }
            val decoySet = decoyKeys.toSet()
            val railHalf = cfg.woodFenceRailHalfThickness
            for (fk in decoySet) {
                setCell(fk.gx, fk.gy, CELL_WOOD_FENCE)
                var mask = 0
                if (FenceCellKey(fk.gx, fk.gy - 1) in decoySet) mask = mask or ObstacleSim.FENCE_N
                if (FenceCellKey(fk.gx + 1, fk.gy) in decoySet) mask = mask or ObstacleSim.FENCE_E
                if (FenceCellKey(fk.gx, fk.gy + 1) in decoySet) mask = mask or ObstacleSim.FENCE_S
                if (FenceCellKey(fk.gx - 1, fk.gy) in decoySet) mask = mask or ObstacleSim.FENCE_W
                val wx = cellCenterX(fk.gx)
                val wy = cellCenterY(fk.gy)
                val isTorchCorner = (fk.gx == bx || fk.gx == bx + bw - 1) && (fk.gy == by || fk.gy == by + bh - 1)
                val obs = ObstacleSim(
                    id = nextObjId++,
                    kind = ObstacleKind.WOOD_FENCE,
                    x = wx,
                    z = wy,
                    halfW = railHalf,
                    halfD = railHalf,
                    height = cfg.fenceHeight,
                    fenceMask = mask,
                    gridX = fk.gx,
                    gridY = fk.gy,
                    cellHalfLen = cellSize * 0.5f,
                    hasCornerTorch = isTorchCorner
                )
                fenceGrid[fk] = obs
                obstacles.add(obs)
                if (isTorchCorner && ((fk.gy == by + bh - 1) == openSouth)) {
                    torches.add(
                        BrazierLight(
                            x = wx,
                            z = wy,
                            phase = rng.nextFloat() * 6.28f,
                            wallNormalX = 0f,
                            wallNormalZ = 0f,
                            mountY = sampleHeight(wx, wy) + cfg.fenceTorchMountOffset,
                            lit = true,
                            isFreeStanding = true
                        )
                    )
                }
            }
            // Decorative boulder & bush inside the decoy pocket + record center for optional non-critical yard chest
            val dCenterX = (bx + bw * 0.5f) * cellSize
            val dCenterY = (by + bh * 0.5f) * cellSize
            decoyTargets.add(dCenterX to dCenterY)
            val bOffX = if (rng.nextBoolean()) -0.9f else 0.9f
            val bOffY = if (openSouth) -0.9f else 0.9f
            val bxW = dCenterX + bOffX
            val byW = dCenterY + bOffY
            natureProps.add(
                NaturePropData(
                    x = bxW, y = byW, z = sampleHeight(bxW, byW),
                    kind = NaturePropKind.BOULDER, scale = 0.85f, yawDeg = rng.nextFloat() * 360f,
                    halfW = 0.36f, halfD = 0.31f, variant = rng.nextInt(0, 3)
                )
            )
            obstacles.add(ObstacleSim(nextObjId++, ObstacleKind.BOULDER, bxW, byW, 0.36f, 0.31f, 0.55f, rotY = rng.nextFloat() * 6.28f, variant = rng.nextInt(0, 3)))
        }

        // Spatial buckets for fast hero-radius collision queries
        val staticBuckets = Array(gridW * gridH) { ArrayList<ObstacleSim>(2) }
        fun addObstacleToBuckets(obs: ObstacleSim) {
            val (hx, hz) = obs.boundingHalfExtents()
            val pad = hx.coerceAtLeast(hz) + 1.0f
            val x0 = floor((obs.x - pad) / cellSize).toInt().coerceIn(0, gridW - 1)
            val x1 = floor((obs.x + pad) / cellSize).toInt().coerceIn(0, gridW - 1)
            val y0 = floor((obs.z - pad) / cellSize).toInt().coerceIn(0, gridH - 1)
            val y1 = floor((obs.z + pad) / cellSize).toInt().coerceIn(0, gridH - 1)
            for (by in y0..y1) {
                val rowOff = by * gridW
                for (bx in x0..x1) {
                    staticBuckets[rowOff + bx].add(obs)
                }
            }
        }
        for (obs in obstacles) addObstacleToBuckets(obs)

        fun overlapsStaticObstacles(wx: Float, wy: Float, r: Float): Boolean {
            val gx = floor(wx / cellSize).toInt().coerceIn(0, gridW - 1)
            val gy = floor(wy / cellSize).toInt().coerceIn(0, gridH - 1)
            val list = staticBuckets[gy * gridW + gx]
            for (i in list.indices) {
                if (list[i].overlapsCircle(wx, wy, r)) return true
            }
            return false
        }

        fun isCellStructurallyBlocked(gx: Int, gy: Int): Boolean {
            val k = cellAt(gx, gy)
            val isOuter = gx < 1 || gx >= gridW - 1 || gy < 1 || gy >= gridH - 1
            val isGate = (gx in (spawnCellX - 2)..(spawnCellX + 1)) && (gy >= gridH - 2)
            val isOuterFenceObstacle = isOuter && !isGate
            if (isOuterFenceObstacle) return true
            return k == CELL_CRYPT_WALL || k == CELL_STOREHOUSE_WALL ||
                k == CELL_CRYPT_GATE || k == CELL_STOREHOUSE_DOOR ||
                k == CELL_WOOD_FENCE || k == CELL_IRON_FENCE
        }

        // Initial static BFS from spawn to determine closed enclosures (e.g. wood fences) BEFORE placing crates/chests
        fun runReachabilityBfs(includePropsAndChests: Boolean): BooleanArray {
            val degToRad = PI.toFloat() / 180f
            fun pointClear(wx: Float, wy: Float): Boolean {
                if (wx < HERO_REACH_RADIUS || wx > mapW - HERO_REACH_RADIUS ||
                    wy < HERO_REACH_RADIUS || wy > mapH - HERO_REACH_RADIUS
                ) {
                    return false
                }
                if (overlapsStaticObstacles(wx, wy, HERO_REACH_RADIUS)) return false
                if (includePropsAndChests) {
                    for (i in props.indices) {
                        val p = props[i]
                        if (overlapsRotatedBox(wx, wy, HERO_REACH_RADIUS, p.x, p.z, p.rotY * degToRad, cfg.crateHalfSize, cfg.crateHalfSize)) {
                            return false
                        }
                    }
                    for (i in chests.indices) {
                        val c = chests[i]
                        if (overlapsRotatedBox(wx, wy, HERO_REACH_RADIUS, c.x, c.z, c.yaw, cfg.chestHalfWidth, cfg.chestHalfDepth)) {
                            return false
                        }
                    }
                }
                return true
            }

            val visited = BooleanArray(gridW * gridH)
            val q = ArrayDeque<Int>()
            val startX = spawnCellX
            val startY = spawnCellY
            val startIdx = startY * gridW + startX
            if (!isCellStructurallyBlocked(startX, startY) && pointClear(cellCenterX(startX), cellCenterY(startY))) {
                visited[startIdx] = true
                q.add(startIdx)
            }
            while (q.isNotEmpty()) {
                val idx = q.removeFirst()
                val cx = idx % gridW
                val cy = idx / gridW
                val cwx = cellCenterX(cx)
                val cwy = cellCenterY(cy)
                for ((dx, dy) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    val nx = cx + dx
                    val ny = cy + dy
                    if (nx !in 0 until gridW || ny !in 0 until gridH) continue
                    val nIdx = ny * gridW + nx
                    if (visited[nIdx]) continue
                    if (isCellStructurallyBlocked(nx, ny)) continue
                    val nwx = cellCenterX(nx)
                    val nwy = cellCenterY(ny)
                    val mwx = (cwx + nwx) * 0.5f
                    val mwy = (cwy + nwy) * 0.5f
                    if (pointClear(nwx, nwy) && pointClear(mwx, mwy)) {
                        visited[nIdx] = true
                        q.add(nIdx)
                    }
                }
            }
            return visited
        }

        val staticVisited = runReachabilityBfs(includePropsAndChests = false)

        // 11. Yard Chests: reachable cells outside damper zone, not on collisions or roads or closed fences
        // (Crates are placed exclusively in groups of 3 inside the spawn-nearest corner of each grave block.)

        val yardChestCount = rng.nextInt(cfg.yardChestMin, cfg.yardChestMax + 1)
        var placedYardChests = 0
        // First place 1 non-critical optional yard chest inside one of the decoy dead-end spurs (never breaking yardChestMin..yardChestMax)
        for ((dcx, dcy) in decoyTargets) {
            if (placedYardChests >= yardChestCount) break
            val dgx = floor(dcx / cellSize).toInt().coerceIn(marginCells, gridW - marginCells - 1)
            val dgy = floor(dcy / cellSize).toInt().coerceIn(marginCells, damperStartY - 1)
            if (staticVisited[dgy * gridW + dgx] && !overlapsStaticObstacles(dcx, dcy, 0.85f)) {
                chests.add(ChestSim(nextObjId++, cellCenterX(dgx), cellCenterY(dgy), yaw = rng.nextInt(0, 4) * (PI.toFloat() * 0.5f), guaranteedNextLevel = false))
                placedYardChests++
                break
            }
        }
        for (attempt in 0 until yardChestCount * 20) {
            if (placedYardChests >= yardChestCount) break
            val gx = rng.nextInt(marginCells, gridW - marginCells)
            val gy = rng.nextInt(marginCells, damperStartY)
            if (!staticVisited[gy * gridW + gx]) continue
            if (cellAt(gx, gy) != CELL_EMPTY || roadMask[gy * gridW + gx] || isInsideClosedWoodBlock(gx, gy)) continue
            val cx = cellCenterX(gx)
            val cy = cellCenterY(gy)
            if (isNearEntranceOrExit(cx, cy)) continue
            if (overlapsStaticObstacles(cx, cy, 0.90f)) continue
            if (props.any { hypot(it.x - cx, it.z - cy) < 1.3f }) continue
            if (chests.any { hypot(it.x - cx, it.z - cy) < 2.0f }) continue
            if (torches.any { hypot(it.x - cx, it.z - cy) < 2.5f }) continue
            chests.add(ChestSim(nextObjId++, cx, cy, yaw = rng.nextInt(0, 4) * (PI.toFloat() * 0.5f), guaranteedNextLevel = false))
            placedYardChests++
        }

        // 12. Nature props:
        // a) Damper zone (gy in 96..103): strictly decorative elements, zero enemies/chests/crates/blocks/torches
        // Additional yard & damper nature props append to natureProps declared in section 8.
        val damperPropTarget = rng.nextInt(20, 32)
        var placedDamper = 0
        for (attempt in 0 until damperPropTarget * 12) {
            if (placedDamper >= damperPropTarget) break
            val gx = rng.nextInt(2, gridW - 2)
            val gy = rng.nextInt(damperStartY, damperEndY)
            val wx = cellCenterX(gx) + (rng.nextFloat() - 0.5f) * 0.6f
            val wy = cellCenterY(gy) + (rng.nextFloat() - 0.5f) * 0.6f
            if (hypot(wx - spawnX, wy - spawnY) < 3.2f) continue
            if (hypot(wx - entranceGate.x, wy - (mapH - perimeterInset)) < 3.5f) continue
            if (natureProps.any { hypot(it.x - wx, it.y - wy) < 1.4f }) continue

            val roll = rng.nextFloat()
            val kind = when {
                roll < 0.35f -> NaturePropKind.DRY_BUSH
                roll < 0.60f -> NaturePropKind.BOULDER
                roll < 0.82f -> NaturePropKind.STUMP
                else -> NaturePropKind.FALLEN_LOG
            }
            val sc = 0.80f + rng.nextFloat() * 0.40f
            val yawDeg = rng.nextFloat() * 360f
            val yawRad = yawDeg * (PI.toFloat() / 180f)
            val (hw, hd, obsH) = when (kind) {
                NaturePropKind.BOULDER -> Triple(0.42f * sc, 0.36f * sc, 0.62f * sc)
                NaturePropKind.STUMP -> Triple(0.32f * sc, 0.32f * sc, 0.52f * sc)
                NaturePropKind.FALLEN_LOG -> Triple(0.92f * sc, 0.22f * sc, 0.38f * sc)
                NaturePropKind.DRY_BUSH -> Triple(0.45f * sc, 0.45f * sc, 0.72f * sc)
            }
            val probeR = max(hw, hd) + 0.70f
            if (overlapsStaticObstacles(wx, wy, probeR)) continue

            val wz = sampleHeight(wx, wy)
            natureProps.add(
                NaturePropData(
                    x = wx, y = wy, z = wz,
                    kind = kind, scale = sc, yawDeg = yawDeg,
                    halfW = hw, halfD = hd, variant = rng.nextInt(0, 3)
                )
            )
            val obs = when (kind) {
                NaturePropKind.BOULDER -> ObstacleSim(nextObjId++, ObstacleKind.BOULDER, wx, wy, hw, hd, obsH, rotY = yawRad, variant = rng.nextInt(0, 3))
                NaturePropKind.STUMP -> ObstacleSim(nextObjId++, ObstacleKind.STUMP, wx, wy, hw, hd, obsH, rotY = yawRad, variant = rng.nextInt(0, 3))
                NaturePropKind.FALLEN_LOG -> ObstacleSim(nextObjId++, ObstacleKind.FALLEN_LOG, wx, wy, hw, hd, obsH, rotY = yawRad, variant = rng.nextInt(0, 3))
                NaturePropKind.DRY_BUSH -> null
            }
            if (obs != null) {
                obstacles.add(obs)
                addObstacleToBuckets(obs)
            }
            placedDamper++
        }

        // b) Decorative nature props across the yard outside damper
        val mainPropTarget = rng.nextInt(32, 54)
        var placedMain = 0
        for (attempt in 0 until mainPropTarget * 12) {
            if (placedMain >= mainPropTarget) break
            val gx = rng.nextInt(marginCells, gridW - marginCells)
            val gy = rng.nextInt(marginCells, damperStartY)
            if (!staticVisited[gy * gridW + gx]) continue
            if (cellAt(gx, gy) != CELL_EMPTY || roadMask[gy * gridW + gx] || isInsideClosedWoodBlock(gx, gy)) continue
            val wx = cellCenterX(gx) + (rng.nextFloat() - 0.5f) * 0.6f
            val wy = cellCenterY(gy) + (rng.nextFloat() - 0.5f) * 0.6f
            if (isNearEntranceOrExit(wx, wy)) continue
            if (hypot(wx - cryptApproachX.toFloat(), wy - cryptApproachY.toFloat()) < 3.4f) continue
            if (hypot(wx - storeApproachX.toFloat(), wy - storeApproachY.toFloat()) < 3.0f) continue
            if (natureProps.any { hypot(it.x - wx, it.y - wy) < 1.6f }) continue

            val roll = rng.nextFloat()
            val kind = when {
                roll < 0.30f -> NaturePropKind.DRY_BUSH
                roll < 0.56f -> NaturePropKind.BOULDER
                roll < 0.80f -> NaturePropKind.STUMP
                else -> NaturePropKind.FALLEN_LOG
            }
            val sc = 0.80f + rng.nextFloat() * 0.45f
            val yawDeg = rng.nextFloat() * 360f
            val yawRad = yawDeg * (PI.toFloat() / 180f)
            val (hw, hd, obsH) = when (kind) {
                NaturePropKind.BOULDER -> Triple(0.42f * sc, 0.36f * sc, 0.62f * sc)
                NaturePropKind.STUMP -> Triple(0.32f * sc, 0.32f * sc, 0.52f * sc)
                NaturePropKind.FALLEN_LOG -> Triple(0.92f * sc, 0.22f * sc, 0.38f * sc)
                NaturePropKind.DRY_BUSH -> Triple(0.45f * sc, 0.45f * sc, 0.72f * sc)
            }
            val maxHalf = max(hw, hd)
            if (props.any { hypot(it.x - wx, it.z - wy) < maxHalf + 1.05f }) continue
            if (chests.any { hypot(it.x - wx, it.z - wy) < maxHalf + 1.25f }) continue
            val probeR = maxHalf + 0.75f
            if (overlapsStaticObstacles(wx, wy, probeR)) continue

            val wz = sampleHeight(wx, wy)
            natureProps.add(
                NaturePropData(
                    x = wx, y = wy, z = wz,
                    kind = kind, scale = sc, yawDeg = yawDeg,
                    halfW = hw, halfD = hd, variant = rng.nextInt(0, 3)
                )
            )
            val obs = when (kind) {
                NaturePropKind.BOULDER -> ObstacleSim(nextObjId++, ObstacleKind.BOULDER, wx, wy, hw, hd, obsH, rotY = yawRad, variant = rng.nextInt(0, 3))
                NaturePropKind.STUMP -> ObstacleSim(nextObjId++, ObstacleKind.STUMP, wx, wy, hw, hd, obsH, rotY = yawRad, variant = rng.nextInt(0, 3))
                NaturePropKind.FALLEN_LOG -> ObstacleSim(nextObjId++, ObstacleKind.FALLEN_LOG, wx, wy, hw, hd, obsH, rotY = yawRad, variant = rng.nextInt(0, 3))
                NaturePropKind.DRY_BUSH -> null
            }
            if (obs != null) {
                obstacles.add(obs)
                addObstacleToBuckets(obs)
            }
            placedMain++
        }

        // 13. Final hero-radius BFS reachability check across ALL obstacles, props, chests
        val finalVisited = runReachabilityBfs(includePropsAndChests = true)
        val finalStaticVisited = runReachabilityBfs(includePropsAndChests = false)

        fun isCellVisited(gx: Int, gy: Int): Boolean =
            gx in 0 until gridW && gy in 0 until gridH && finalVisited[gy * gridW + gx]

        val cryptReachable = isCellVisited(cryptCellX + 1, cryptCellY + cryptD) ||
            isCellVisited(cryptCellX + 2, cryptCellY + cryptD)
        val storeReachable = isCellVisited(storeDoorCellX, storeDoorCellY + 1)

        val torchPickupRad = cfg.torchPickupRadiusMeters
        var torchReachable = false
        for (b in torches) {
            if (!b.lit) continue
            val tx = floor(b.x / cellSize).toInt()
            val ty = floor(b.z / cellSize).toInt()
            outerTorch@ for (dy in -2..2) {
                for (dx in -2..2) {
                    val cx = tx + dx
                    val cy = ty + dy
                    if (isCellVisited(cx, cy) && hypot(cellCenterX(cx) - b.x, cellCenterY(cy) - b.z) <= torchPickupRad) {
                        torchReachable = true
                        break@outerTorch
                    }
                }
            }
            if (torchReachable) break
        }

        // 14. Lightweight GroupSpawn records (EnemySim objects are materialized lazily near the hero):
        val groupSpawns = mutableListOf<GroupSpawn>()
        var nextGroupId = 1
        val aggroRadiusM = cfg.enemyDefaultAggroRadiusCells * cellSize

        // Spatial lookup buckets (1 cell = 1m) so placement checks never scan all props/chests/members
        val placedPropBuckets = Array(gridW * gridH) { ArrayList<PropSim>(1) }
        for (i in props.indices) {
            val pr = props[i]
            val bx = floor(pr.x / cellSize).toInt().coerceIn(0, gridW - 1)
            val by = floor(pr.z / cellSize).toInt().coerceIn(0, gridH - 1)
            placedPropBuckets[by * gridW + bx].add(pr)
        }
        val placedChestBuckets = Array(gridW * gridH) { ArrayList<ChestSim>(1) }
        for (i in chests.indices) {
            val ch = chests[i]
            val bx = floor(ch.x / cellSize).toInt().coerceIn(0, gridW - 1)
            val by = floor(ch.z / cellSize).toInt().coerceIn(0, gridH - 1)
            placedChestBuckets[by * gridW + bx].add(ch)
        }
        val placedSpawnBuckets = Array(gridW * gridH) { ArrayList<GroupMemberSpawn>(1) }

        fun nearProp(wx: Float, wy: Float, pad: Float): Boolean {
            val x0 = floor((wx - pad) / cellSize).toInt().coerceIn(0, gridW - 1)
            val x1 = floor((wx + pad) / cellSize).toInt().coerceIn(0, gridW - 1)
            val y0 = floor((wy - pad) / cellSize).toInt().coerceIn(0, gridH - 1)
            val y1 = floor((wy + pad) / cellSize).toInt().coerceIn(0, gridH - 1)
            val padSq = pad * pad
            for (by in y0..y1) {
                val off = by * gridW
                for (bx in x0..x1) {
                    val b = placedPropBuckets[off + bx]
                    for (i in b.indices) {
                        val dx = b[i].x - wx
                        val dy = b[i].z - wy
                        if (dx * dx + dy * dy < padSq) return true
                    }
                }
            }
            return false
        }

        fun nearChest(wx: Float, wy: Float, pad: Float): Boolean {
            val x0 = floor((wx - pad) / cellSize).toInt().coerceIn(0, gridW - 1)
            val x1 = floor((wx + pad) / cellSize).toInt().coerceIn(0, gridW - 1)
            val y0 = floor((wy - pad) / cellSize).toInt().coerceIn(0, gridH - 1)
            val y1 = floor((wy + pad) / cellSize).toInt().coerceIn(0, gridH - 1)
            val padSq = pad * pad
            for (by in y0..y1) {
                val off = by * gridW
                for (bx in x0..x1) {
                    val b = placedChestBuckets[off + bx]
                    for (i in b.indices) {
                        val dx = b[i].x - wx
                        val dy = b[i].z - wy
                        if (dx * dx + dy * dy < padSq) return true
                    }
                }
            }
            return false
        }

        fun nearMember(wx: Float, wy: Float, pad: Float): Boolean {
            val x0 = floor((wx - pad) / cellSize).toInt().coerceIn(0, gridW - 1)
            val x1 = floor((wx + pad) / cellSize).toInt().coerceIn(0, gridW - 1)
            val y0 = floor((wy - pad) / cellSize).toInt().coerceIn(0, gridH - 1)
            val y1 = floor((wy + pad) / cellSize).toInt().coerceIn(0, gridH - 1)
            val padSq = pad * pad
            for (by in y0..y1) {
                val off = by * gridW
                for (bx in x0..x1) {
                    val b = placedSpawnBuckets[off + bx]
                    for (i in b.indices) {
                        val dx = b[i].x - wx
                        val dy = b[i].z - wy
                        if (dx * dx + dy * dy < padSq) return true
                    }
                }
            }
            return false
        }

        fun recordSpawn(m: GroupMemberSpawn) {
            val bx = floor(m.x / cellSize).toInt().coerceIn(0, gridW - 1)
            val by = floor(m.z / cellSize).toInt().coerceIn(0, gridH - 1)
            placedSpawnBuckets[by * gridW + bx].add(m)
        }

        fun baseHpFor(kind: EnemyKind): Float =
            (kind.baseHp * tuning.enemyHpFactor).toInt().coerceAtLeast(1).toFloat()

        // Build walkable patrol route between Secret Storehouse approach (storeApproachX/Y) and Crypt approach (cryptApproachX/Y)
        val patrolRoutePts = mutableListOf<Pair<Float, Float>>()
        run {
            val total = gridW * gridH
            val parent = IntArray(total) { -1 }
            val seen = BooleanArray(total)
            val startNode = storeApproachY.coerceIn(1, gridH - 2) * gridW + storeApproachX.coerceIn(1, gridW - 2)
            val goalNode = cryptApproachY.coerceIn(1, gridH - 2) * gridW + cryptApproachX.coerceIn(1, gridW - 2)
            val q = ArrayDeque<Int>()
            if (isCellVisited(storeApproachX, storeApproachY)) {
                seen[startNode] = true
                q.add(startNode)
            }
            var foundGoal = false
            while (q.isNotEmpty()) {
                val cur = q.removeFirst()
                if (cur == goalNode) {
                    foundGoal = true
                    break
                }
                val cx = cur % gridW
                val cy = cur / gridW
                for ((dx, dy) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    val nx = cx + dx
                    val ny = cy + dy
                    if (nx !in 1 until gridW - 1 || ny !in 1 until damperStartY) continue
                    val nIdx = ny * gridW + nx
                    if (seen[nIdx] || !isCellVisited(nx, ny)) continue
                    seen[nIdx] = true
                    parent[nIdx] = cur
                    q.add(nIdx)
                }
            }
            if (foundGoal) {
                val revCells = ArrayList<Int>(128)
                var cur = goalNode
                while (cur != -1) {
                    revCells.add(cur)
                    cur = parent[cur]
                }
                revCells.reverse()
                // Simplify collinear cells into crisp waypoints (plus endpoints)
                var prevDx = 0
                var prevDy = 0
                for (ri in revCells.indices) {
                    val idx = revCells[ri]
                    val rx = idx % gridW
                    val ry = idx / gridW
                    if (ri == 0 || ri == revCells.size - 1) {
                        patrolRoutePts.add(cellCenterX(rx) to cellCenterY(ry))
                    } else {
                        val nx = revCells[ri + 1] % gridW
                        val ny = revCells[ri + 1] / gridW
                        val dx = nx - rx
                        val dy = ny - ry
                        if (dx != prevDx || dy != prevDy) {
                            patrolRoutePts.add(cellCenterX(rx) to cellCenterY(ry))
                            prevDx = dx
                            prevDy = dy
                        }
                    }
                }
            }
            if (patrolRoutePts.size < 2) {
                patrolRoutePts.clear()
                patrolRoutePts.add(cellCenterX(storeApproachX) to cellCenterY(storeApproachY))
                patrolRoutePts.add(cellCenterX(cryptApproachX) to cellCenterY(cryptApproachY))
            }
        }
        val guardWaypointsX = FloatArray(patrolRoutePts.size) { patrolRoutePts[it].first }
        val guardWaypointsZ = FloatArray(patrolRoutePts.size) { patrolRoutePts[it].second }

        // a) 2 Armored Guards patrolling between Storehouse approach and Crypt approach (row gaps/walkable route);
        //    random offset along route >= 4 cells from outer fence; exactly ONE carries the crypt key.
        val guardMinX = 4.5f * cellSize
        val guardMaxX = mapW - 4.5f * cellSize
        val guardGapMinY = sectorStartY(0) + secSize // 16
        val guardGapMaxY = sectorStartY(1) - 1 // 17
        val guardTargetCount = cfg.armoredGuardCount.coerceAtLeast(1)
        val guardMembers = mutableListOf<GroupMemberSpawn>()
        val guardGroupId = nextGroupId++
        val guardHp = baseHpFor(EnemyKind.ARMORED_GUARD)

        fun isGuardSpotValid(wx: Float, wy: Float, minPairDist: Float): Boolean {
            val gx = floor(wx / cellSize).toInt()
            val gy = floor(wy / cellSize).toInt()
            if (!isCellVisited(gx, gy)) return false
            if (isInsideAnyGraveBlock(gx, gy)) return false
            if (overlapsStaticObstacles(wx, wy, 0.70f)) return false
            if (nearProp(wx, wy, 1.0f)) return false
            if (nearChest(wx, wy, 1.0f)) return false
            if (guardMembers.any { hypot(it.x - wx, it.z - wy) < minPairDist }) return false
            return true
        }

        val keyGuardIdx = rng.nextInt(guardTargetCount)
        var guardSumX = 0f
        var guardSumY = 0f
        for (gi in 0 until guardTargetCount) {
            var guardX = -1f
            var guardY = -1f
            var startWpIdx = if (gi == 0) 0 else (guardWaypointsX.size - 1).coerceAtLeast(0)
            // First try placing along the landmark patrol route (20% and 80% / near road gaps)
            val targetFrac = if (gi % 2 == 0) 0.20f else 0.80f
            val baseWp = ((guardWaypointsX.size - 1) * targetFrac).roundToInt().coerceIn(0, guardWaypointsX.size - 1)
            for (delta in 0 until guardWaypointsX.size) {
                val candIdx = if (gi % 2 == 0) (baseWp + delta) % guardWaypointsX.size else (baseWp - delta + guardWaypointsX.size) % guardWaypointsX.size
                val cx = guardWaypointsX[candIdx]
                val cy = guardWaypointsZ[candIdx]
                if (cx in guardMinX..guardMaxX && isGuardSpotValid(cx, cy, 4.0f * cellSize)) {
                    guardX = cx
                    guardY = cy
                    startWpIdx = if (gi % 2 == 0) minOf(candIdx + 1, guardWaypointsX.size - 1) else maxOf(candIdx - 1, 0)
                    break
                }
            }
            if (guardX < 0f) {
                val pairDists = floatArrayOf(4.0f * cellSize, 1.5f * cellSize, 0.8f * cellSize)
                for (minPair in pairDists) {
                    for (att in 0 until 200) {
                        val cx = guardMinX + rng.nextFloat() * (guardMaxX - guardMinX)
                        val cy = (guardGapMinY + 0.35f + rng.nextFloat() * 1.30f) * cellSize
                        if (roadMask[floor(cy / cellSize).toInt() * gridW + floor(cx / cellSize).toInt()] && isGuardSpotValid(cx, cy, minPair)) {
                            guardX = cx
                            guardY = cy
                            break
                        }
                    }
                    if (guardX >= 0f) break
                }
            }
            if (guardX < 0f) {
                val wpPick = if (gi % 2 == 0) 0 else guardWaypointsX.size - 1
                guardX = guardWaypointsX[wpPick]
                guardY = guardWaypointsZ[wpPick]
            }
            val member = GroupMemberSpawn(
                slotIndex = gi,
                enemyId = nextObjId++,
                homeX = guardX,
                homeZ = guardY,
                x = guardX,
                z = guardY,
                yaw = rng.nextFloat() * 6.283f,
                hp = guardHp,
                maxHp = guardHp,
                alive = true,
                carriesCryptKey = (gi == keyGuardIdx),
                aggroRadius = aggroRadiusM,
                packId = -1,
                rngSeed = rng.nextLong(),
                patrolWaypointsX = guardWaypointsX,
                patrolWaypointsZ = guardWaypointsZ,
                patrolWaypointIdx = startWpIdx
            )
            guardMembers.add(member)
            recordSpawn(member)
            guardSumX += guardX
            guardSumY += guardY
        }
        groupSpawns.add(
            GroupSpawn(
                groupId = guardGroupId,
                kind = EnemyKind.ARMORED_GUARD,
                homeX = guardSumX / guardMembers.size.coerceAtLeast(1),
                homeZ = guardSumY / guardMembers.size.coerceAtLeast(1),
                packId = -1,
                members = guardMembers
            )
        )

        // b) Wolves: random pack size in [packSizeMin..packSizeMax] independently per tree block (sharing packId = tbIdx + 1)
        val minEnemyDistM = cfg.enemyMinDistFromSpawnCells * cellSize
        val minPackWolves = cfg.packSizeMin.coerceAtLeast(1)
        val maxPackWolves = cfg.packSizeMax.coerceAtLeast(minPackWolves)
        val wolfHp = baseHpFor(EnemyKind.HOUND)
        for (tbIdx in treeBlocks.indices) {
            val tb = treeBlocks[tbIdx]
            val wolvesPerBlock = rng.nextInt(minPackWolves, maxPackWolves + 1)
            val packId = tbIdx + 1
            val wolfGroupId = nextGroupId++
            val wolfMembers = mutableListOf<GroupMemberSpawn>()
            var placedWolves = 0
            var sumX = 0f
            var sumY = 0f
            val blockMinX = tb.cellX.coerceIn(marginCells, gridW - marginCells - 1)
            val blockMaxX = (tb.cellX + tb.widthCells - 1).coerceIn(blockMinX, gridW - marginCells - 1)
            val blockMinY = tb.cellY.coerceIn(marginCells, damperStartY - 1)
            val blockMaxY = (tb.cellY + tb.heightCells - 1).coerceIn(blockMinY, damperStartY - 1)

            fun canPlaceWolf(ex: Int, ey: Int, wx: Float, wy: Float, requireVisited: Boolean, minDist: Float, obsPad: Float, propPad: Float, chestPad: Float, enemyPad: Float): Boolean {
                if (requireVisited && !isCellVisited(ex, ey)) return false
                if (obsPad > 0.05f && isInsideClosedWoodBlock(ex, ey)) return false
                val ek = cellAt(ex, ey)
                if (ek != CELL_EMPTY && ek != CELL_PATH) return false
                if (minDist > 0f && hypot(wx - spawnX, wy - spawnY) < minDist) return false
                if (overlapsStaticObstacles(wx, wy, EnemyKind.HOUND.radius + obsPad)) return false
                if (nearProp(wx, wy, propPad)) return false
                if (nearChest(wx, wy, chestPad)) return false
                if (nearMember(wx, wy, enemyPad)) return false
                return true
            }

            fun addWolfMember(wx: Float, wy: Float) {
                val member = GroupMemberSpawn(
                    slotIndex = placedWolves,
                    enemyId = nextObjId++,
                    homeX = wx,
                    homeZ = wy,
                    x = wx,
                    z = wy,
                    yaw = rng.nextFloat() * 6.283f,
                    hp = wolfHp,
                    maxHp = wolfHp,
                    alive = true,
                    carriesCryptKey = false,
                    aggroRadius = aggroRadiusM,
                    packId = packId,
                    rngSeed = rng.nextLong()
                )
                wolfMembers.add(member)
                recordSpawn(member)
                sumX += wx
                sumY += wy
                placedWolves++
            }

            for (pass in 0..2) {
                if (placedWolves >= wolvesPerBlock) break
                val reqVisited = pass < 2
                val minDist = if (pass == 0) minEnemyDistM else 0f
                val obsPad = when (pass) { 0 -> 0.15f; 1 -> 0.08f; else -> 0.02f }
                val propPad = when (pass) { 0 -> 0.72f; 1 -> 0.55f; else -> 0.40f }
                val chestPad = when (pass) { 0 -> 0.85f; 1 -> 0.65f; else -> 0.45f }
                val enemyPad = when (pass) { 0 -> 0.65f; 1 -> 0.45f; else -> 0.25f }

                for (att in 0 until 120) {
                    if (placedWolves >= wolvesPerBlock) break
                    val ex = rng.nextInt(blockMinX, blockMaxX + 1)
                    val ey = rng.nextInt(blockMinY, blockMaxY + 1)
                    val wx = cellCenterX(ex) + (rng.nextFloat() - 0.5f) * 0.28f
                    val wy = cellCenterY(ey) + (rng.nextFloat() - 0.5f) * 0.28f
                    if (!canPlaceWolf(ex, ey, wx, wy, reqVisited, minDist, obsPad, propPad, chestPad, enemyPad)) continue
                    addWolfMember(wx, wy)
                }
                if (placedWolves < wolvesPerBlock) {
                    for (ey in blockMinY..blockMaxY) {
                        for (ex in blockMinX..blockMaxX) {
                            if (placedWolves >= wolvesPerBlock) break
                            val wx = cellCenterX(ex)
                            val wy = cellCenterY(ey)
                            if (!canPlaceWolf(ex, ey, wx, wy, reqVisited, minDist, obsPad, propPad, chestPad, enemyPad)) continue
                            addWolfMember(wx, wy)
                        }
                        if (placedWolves >= wolvesPerBlock) break
                    }
                }
            }
            if (wolfMembers.isNotEmpty()) {
                groupSpawns.add(
                    GroupSpawn(
                        groupId = wolfGroupId,
                        kind = EnemyKind.HOUND,
                        homeX = sumX / wolfMembers.size,
                        homeZ = sumY / wolfMembers.size,
                        packId = packId,
                        members = wolfMembers
                    )
                )
            }
        }

        // c) Gravediggers: 2 on EVERY cemetery block (including closed WOOD grave blocks)
        val diggersPerGrave = cfg.gravediggersPerGraveBlock.coerceAtLeast(1)
        val diggerHp = baseHpFor(EnemyKind.GRAVEDIGGER)
        for (gb in graveBlocks) {
            val diggerGroupId = nextGroupId++
            val diggerMembers = mutableListOf<GroupMemberSpawn>()
            var placedInBlock = 0
            var sumX = 0f
            var sumY = 0f
            val minGx = (gb.cellX + 1).coerceIn(marginCells, gridW - marginCells - 1)
            val maxGx = (gb.cellX + gb.widthCells - 2).coerceIn(minGx, gridW - marginCells - 1)
            val minGy = (gb.cellY + 1).coerceIn(marginCells, damperStartY - 1)
            val maxGy = (gb.cellY + gb.heightCells - 2).coerceIn(minGy, damperStartY - 1)

            fun canPlaceDigger(gx: Int, gy: Int, wx: Float, wy: Float, requireVisited: Boolean, obsPad: Float, propPad: Float, chestPad: Float, enemyPad: Float): Boolean {
                if (requireVisited && !isCellVisited(gx, gy)) return false
                val k = cellAt(gx, gy)
                if (k != CELL_EMPTY && k != CELL_PATH) return false
                if (overlapsStaticObstacles(wx, wy, EnemyKind.GRAVEDIGGER.radius + obsPad)) return false
                if (nearProp(wx, wy, propPad)) return false
                if (nearChest(wx, wy, chestPad)) return false
                if (nearMember(wx, wy, enemyPad)) return false
                return true
            }

            fun addDiggerMember(wx: Float, wy: Float) {
                val member = GroupMemberSpawn(
                    slotIndex = placedInBlock,
                    enemyId = nextObjId++,
                    homeX = wx,
                    homeZ = wy,
                    x = wx,
                    z = wy,
                    yaw = rng.nextFloat() * 6.283f,
                    hp = diggerHp,
                    maxHp = diggerHp,
                    alive = true,
                    carriesCryptKey = false,
                    aggroRadius = aggroRadiusM,
                    packId = -1,
                    rngSeed = rng.nextLong()
                )
                diggerMembers.add(member)
                recordSpawn(member)
                sumX += wx
                sumY += wy
                placedInBlock++
            }

            for (pass in 0..2) {
                if (placedInBlock >= diggersPerGrave) break
                val reqVisited = pass == 0 && gb.fenceMode == FenceMode.IRON
                val obsPad = when (pass) { 0 -> 0.20f; 1 -> 0.08f; else -> 0.0f }
                val propPad = when (pass) { 0 -> 0.75f; 1 -> 0.55f; else -> 0.35f }
                val chestPad = when (pass) { 0 -> 0.85f; 1 -> 0.65f; else -> 0.40f }
                val enemyPad = when (pass) { 0 -> 0.90f; 1 -> 0.55f; else -> 0.30f }

                for (att in 0 until 80) {
                    if (placedInBlock >= diggersPerGrave) break
                    val gx = rng.nextInt(minGx, maxGx + 1)
                    val gy = rng.nextInt(minGy, maxGy + 1)
                    val wx = cellCenterX(gx)
                    val wy = cellCenterY(gy)
                    if (!canPlaceDigger(gx, gy, wx, wy, reqVisited, obsPad, propPad, chestPad, enemyPad)) continue
                    addDiggerMember(wx, wy)
                }
                if (placedInBlock < diggersPerGrave) {
                    for (gy in minGy..maxGy) {
                        for (gx in minGx..maxGx) {
                            if (placedInBlock >= diggersPerGrave) break
                            val wx = cellCenterX(gx)
                            val wy = cellCenterY(gy)
                            if (!canPlaceDigger(gx, gy, wx, wy, reqVisited, obsPad, propPad, chestPad, enemyPad)) continue
                            addDiggerMember(wx, wy)
                        }
                        if (placedInBlock >= diggersPerGrave) break
                    }
                }
            }
            if (diggerMembers.isNotEmpty()) {
                groupSpawns.add(
                    GroupSpawn(
                        groupId = diggerGroupId,
                        kind = EnemyKind.GRAVEDIGGER,
                        homeX = sumX / diggerMembers.size,
                        homeZ = sumY / diggerMembers.size,
                        packId = -1,
                        members = diggerMembers
                    )
                )
            }
        }

        // 15. Build final walkableMask (aligned with hero-radius BFS & real obstacles) and DungeonFloor
        val walkableMask = BooleanArray(gridW * gridH)
        val tiles = ByteArray(gridW * gridH) { TILE_FLOOR }
        for (y in 0 until gridH) {
            for (x in 0 until gridW) {
                val idx = y * gridW + x
                val wx = cellCenterX(x)
                val wy = cellCenterY(y)
                walkableMask[idx] = !isCellStructurallyBlocked(x, y) &&
                    !overlapsStaticObstacles(wx, wy, HERO_REACH_RADIUS)
            }
        }
        walkableMask[spawnCellY * gridW + spawnCellX] = true

        val stairStepCount = cfg.cryptStairStepCount
        val stairStepHeight = cfg.cryptStairStepHeight
        val stairStepLength = cfg.cryptStairStepLength
        val stairRun = stairStepCount * stairStepLength
        val stairDrop = stairStepCount * stairStepHeight
        val stairWidth = cellSize * 1.9f
        val stairTopY = cryptMaxY - 1.25f
        val stairBottomY = stairTopY - stairRun
        val stairBottomZ = cryptPad.targetZ - stairDrop

        val cryptStairSurface = StairSurface(
            id = 100,
            minX = stairCenterX - stairWidth * 0.5f,
            maxX = stairCenterX + stairWidth * 0.5f,
            minZ = stairBottomY,
            maxZ = stairTopY,
            startY = cryptPad.targetZ,
            endY = stairBottomZ,
            alongX = false,
            dirSign = -1,
            stepCount = stairStepCount
        )

        val cryptData = CryptData(
            cellX = cryptCellX, cellY = cryptCellY, widthCells = cryptW, depthCells = cryptD,
            floorZ = cryptPad.targetZ,
            minX = cryptCellX * cellSize, minY = cryptCellY * cellSize,
            maxX = (cryptCellX + cryptW) * cellSize, maxY = (cryptCellY + cryptD) * cellSize,
            doorX = stairCenterX, doorY = cellCenterY(cryptCellY + cryptD - 1),
            doorFacingDirY = 1,
            stairTopX = stairCenterX, stairTopY = stairTopY,
            stairBottomX = stairCenterX, stairBottomY = stairBottomY,
            stairWidth = stairWidth,
            stairStepCount = stairStepCount,
            stairStepHeight = stairStepHeight,
            stairStepLength = stairStepLength,
            stairBottomZ = stairBottomZ
        )
        val storehouseData = StorehouseData(
            cellX = storeCellX, cellY = storeCellY, widthCells = storeW, depthCells = storeD,
            floorZ = storePad.targetZ,
            minX = storeCellX * cellSize, minY = storeCellY * cellSize,
            maxX = (storeCellX + storeW) * cellSize, maxY = (storeCellY + storeD) * cellSize,
            doorX = cellCenterX(storeDoorCellX), doorY = cellCenterY(storeDoorCellY),
            doorFacingDirY = 1
        )

        val propsReachable = props.all { p ->
            val gx = floor(p.x / cellSize).toInt().coerceIn(0, gridW - 1)
            val gy = floor(p.z / cellSize).toInt().coerceIn(0, gridH - 1)
            finalStaticVisited[gy * gridW + gx] || isInsideClosedWoodBlock(gx, gy)
        }
        val yardChestsReachable = chests.filter { !it.guaranteedNextLevel }.all { c ->
            val gx = floor(c.x / cellSize).toInt().coerceIn(0, gridW - 1)
            val gy = floor(c.z / cellSize).toInt().coerceIn(0, gridH - 1)
            finalStaticVisited[gy * gridW + gx]
        }
        val cryptDot = cryptData.doorFacingDirY * (spawnY - cryptData.doorY)
        val storeDot = storehouseData.doorFacingDirY * (spawnY - storehouseData.doorY)
        val allReachable = cryptReachable && storeReachable && torchReachable &&
            propsReachable && yardChestsReachable && cryptDot > 0f && storeDot > 0f

        val level1Data = Level1Data(
            seed = logicalSeed,
            gridWidth = gridW,
            gridHeight = gridH,
            cellSize = cellSize,
            samplesPerCell = samplesPerCell,
            heightSamplesW = samplesW,
            heightSamplesH = samplesH,
            sampleStepMeters = sampleStep,
            skirtMeters = skirt,
            heightGrid = heightGrid,
            splatWeights = splatWeights,
            walkableMask = walkableMask,
            spawnX = spawnX,
            spawnY = spawnY,
            spawnZ = sampleHeight(spawnX, spawnY),
            entranceGate = entranceGate,
            crypt = cryptData,
            storehouse = storehouseData,
            graveBlocks = graveBlocks,
            graves = placedGraves,
            treeBlocks = treeBlocks,
            trees = placedTrees,
            paths = emptyList(),
            sectorSize = secSize,
            sectorCols = sectorCols,
            sectorRows = sectorRows,
            sectorOriginXCells = marginCells,
            sectorOriginYCells = marginCells,
            sectorGapCells = gapCells,
            sectorKinds = sectorKinds.toList(),
            mergedGraveSectorIndices = mergedGraveSectorIndices,
            roadMask = roadMask,
            natureProps = natureProps
        )

        val floor = DungeonFloor(
            floorNumber = 1,
            biome = Biome.CEMETERY,
            width = gridW,
            height = gridH,
            tiles = tiles,
            spawnX = spawnX,
            spawnZ = spawnY,
            stairsX = stairCenterX,
            stairsZ = stairBottomY,
            isBossFloor = false,
            braziers = torches,
            props = props,
            enemies = enemies,
            generationId = logicalSeed xor (1L shl 32),
            obstacles = obstacles,
            level1 = level1Data,
            chests = chests,
            torchPickup = null,
            stairs = listOf(cryptStairSurface),
            groupSpawns = groupSpawns,
            graveShovels = graveShovels
        )
        return floor to allReachable
    }
}
