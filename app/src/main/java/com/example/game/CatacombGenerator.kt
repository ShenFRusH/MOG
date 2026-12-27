package com.example.game

import com.example.model.Biome
import com.example.model.DevTuningConfig
import com.example.model.EnemyKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Deterministic procedural generator for Level 2 "Катакомбы" (96x96 cells, 1 cell = 1m).
 *
 * Strictly independent from Level 1 cemetery generation. Retries up to [maxRetrySeeds]
 * consecutive seeds if layout invariants or reachability validation fail.
 */
object CatacombGenerator {

    private const val TAG_WALL: Byte = 0
    private const val TAG_CORRIDOR: Byte = 1
    private const val TAG_START: Byte = 2
    private const val TAG_GREAT_HALL: Byte = 3
    private const val TAG_ROOM: Byte = 4
    private const val TAG_PRISON: Byte = 5
    private const val TAG_EXIT_ALCOVE: Byte = 6

    private val WEAK_POOL = arrayOf(
        EnemyKind.LOOTER,
        EnemyKind.ZEALOT,
        EnemyKind.HOUND,
        EnemyKind.CROSSBOWMAN
    )

    private val STRONG_POOL = arrayOf(
        EnemyKind.SPEARMAN,
        EnemyKind.EXECUTIONER,
        EnemyKind.ARMORED_GUARD
    )

    fun generate(
        seed: Long,
        tuning: DevTuningConfig = DevTuningConfig.DEFAULT,
        cfg: CatacombDebugConfig = CATACOMB_DEFAULT_CONFIG
    ): DungeonFloor {
        val (floor, _) = generateWithReport(seed, tuning, cfg)
        return floor
    }

    fun generateWithReport(
        seed: Long,
        tuning: DevTuningConfig = DevTuningConfig.DEFAULT,
        cfg: CatacombDebugConfig = CATACOMB_DEFAULT_CONFIG
    ): Pair<DungeonFloor, CatacombValidationReport> {
        val maxRetries = cfg.generation.maxRetrySeeds.coerceIn(1, 40)
        var lastFloor: DungeonFloor? = null
        var lastReport: CatacombValidationReport? = null

        for (attempt in 0 until maxRetries) {
            val attemptSeed = seed + attempt * 7919L
            val t0 = System.nanoTime()
            val candidate = buildSingleAttempt(attemptSeed, attempt, tuning, cfg)
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            if (candidate != null) {
                val report = validateCatacomb(candidate, elapsedMs, cfg)
                lastFloor = candidate
                lastReport = report
                if (report.ok) {
                    return candidate to report
                }
            }
        }

        val fallback = lastFloor ?: buildSingleAttempt(seed, 0, tuning, cfg)!!
        val finalReport = lastReport ?: validateCatacomb(fallback, 0L, cfg)
        return fallback to finalReport
    }

    fun run500SeedStressTest(
        baseSeed: Long = 1000L,
        seedCount: Int = 500,
        tuning: DevTuningConfig = DevTuningConfig.DEFAULT,
        cfg: CatacombDebugConfig = CATACOMB_DEFAULT_CONFIG
    ): CatacombStressReport {
        var passed = 0
        var failed = 0
        var totalMs = 0L
        var maxMs = 0L
        var firstFailSeed: Long? = null
        var firstFailReason: String? = null

        for (i in 0 until seedCount) {
            val s = baseSeed + i * 17L
            val (_, rep) = generateWithReport(s, tuning, cfg)
            totalMs += rep.generationMs
            if (rep.generationMs > maxMs) maxMs = rep.generationMs
            if (rep.ok) {
                passed++
            } else {
                failed++
                if (firstFailSeed == null) {
                    firstFailSeed = s
                    firstFailReason = rep.errors.firstOrNull() ?: "Unknown failure"
                }
            }
        }

        return CatacombStressReport(
            totalSeeds = seedCount,
            passedSeeds = passed,
            failedSeeds = failed,
            avgMs = if (seedCount > 0) totalMs.toFloat() / seedCount else 0f,
            maxMs = maxMs,
            firstFailureSeed = firstFailSeed,
            firstFailureReason = firstFailReason
        )
    }

    private data class DeadEndTip(
        val cx: Int,
        val cy: Int,
        val dirX: Int, // outward direction (+1/-1 on X or Y)
        val dirY: Int
    )

    private fun buildSingleAttempt(
        seed: Long,
        attemptIndex: Int,
        tuning: DevTuningConfig,
        cfg: CatacombDebugConfig
    ): DungeonFloor? {
        val rng = Random(seed)
        val w = cfg.generation.mapWidth.coerceIn(64, 128)
        val h = cfg.generation.mapHeight.coerceIn(64, 128)
        val cs = cfg.generation.cellSizeMeters
        val cw = cfg.generation.corridorWidth.coerceIn(2, 4)

        val tiles = ByteArray(w * h) { TILE_WALL }
        val tags = ByteArray(w * h) { TAG_WALL }

        val rooms = mutableListOf<CatacombRoomData>()
        val doors = mutableListOf<CatacombDoorData>()
        val corridorRects = mutableListOf<CatacombRectCells>()
        val obstacles = mutableListOf<ObstacleSim>()
        val props = mutableListOf<PropSim>()
        val braziers = mutableListOf<BrazierLight>()
        val enemies = mutableListOf<EnemySim>()
        val groupSpawns = mutableListOf<GroupSpawn>()

        var nextRoomId = 1
        var nextDoorId = 1
        var nextObsId = 1
        var nextPropId = 1
        var nextEnemyId = 1
        var nextGroupId = 1

        fun inBounds(tx: Int, ty: Int, margin: Int = 2): Boolean =
            tx in margin until (w - margin) && ty in margin until (h - margin)

        fun carveRect(rx: Int, ry: Int, rw: Int, rh: Int, tag: Byte, recordCorridor: Boolean = false) {
            val x0 = rx.coerceIn(2, w - 3)
            val y0 = ry.coerceIn(2, h - 3)
            val x1 = (rx + rw - 1).coerceIn(x0, w - 3)
            val y1 = (ry + rh - 1).coerceIn(y0, h - 3)
            for (y in y0..y1) {
                for (x in x0..x1) {
                    val idx = y * w + x
                    tiles[idx] = TILE_FLOOR
                    if (tags[idx] == TAG_WALL || tag == TAG_GREAT_HALL || tag == TAG_START) {
                        tags[idx] = tag
                    }
                }
            }
            if (recordCorridor) {
                corridorRects.add(CatacombRectCells(x0, y0, x1 - x0 + 1, y1 - y0 + 1))
            }
        }

        fun rectOverlapsNonWall(rx: Int, ry: Int, rw: Int, rh: Int, pad: Int = 1): Boolean {
            val x0 = rx - pad
            val y0 = ry - pad
            val x1 = rx + rw + pad - 1
            val y1 = ry + rh + pad - 1
            if (x0 < 2 || y0 < 2 || x1 >= w - 2 || y1 >= h - 2) return true
            for (y in y0..y1) {
                for (x in x0..x1) {
                    if (tags[y * w + x] != TAG_WALL) return true
                }
            }
            return false
        }

        fun carveCorridorSegment(ax: Int, ay: Int, bx: Int, by: Int) {
            val half = cw / 2
            val minX = min(ax, bx) - half
            val maxX = max(ax, bx) + half
            val minY = min(ay, by) - half
            val maxY = max(ay, by) + half
            if (ax == bx) {
                carveRect(minX, minY, cw, maxY - minY + 1, TAG_CORRIDOR, recordCorridor = true)
            } else if (ay == by) {
                carveRect(minX, minY, maxX - minX + 1, cw, TAG_CORRIDOR, recordCorridor = true)
            }
        }

        /**
         * Carves an orthogonal polyline with 1..4 90-degree turns between (x0,y0) and (x1,y1).
         */
        fun carveTurningCorridor(x0: Int, y0: Int, x1: Int, y1: Int, turns: Int) {
            val tCount = turns.coerceIn(cfg.generation.minTurns, cfg.generation.maxTurns)
            val pts = ArrayList<Pair<Int, Int>>(tCount + 2)
            pts.add(x0 to y0)
            var cx = x0
            var cy = y0
            var horizFirst = rng.nextBoolean()
            val midSteps = (tCount - 1).coerceIn(0, 3)
            for (s in 0 until midSteps) {
                val frac = (s + 1).toFloat() / (midSteps + 1).toFloat()
                if (horizFirst) {
                    val tx = ((x0 + (x1 - x0) * frac).toInt() + rng.nextInt(-5, 6)).coerceIn(8, w - 9)
                    pts.add(tx to cy)
                    cx = tx
                } else {
                    val ty = ((y0 + (y1 - y0) * frac).toInt() + rng.nextInt(-5, 6)).coerceIn(8, h - 9)
                    pts.add(cx to ty)
                    cy = ty
                }
                horizFirst = !horizFirst
            }
            // Final 1-turn L join into destination
            if (horizFirst) {
                if (cx != x1) pts.add(x1 to cy)
            } else {
                if (cy != y1) pts.add(cx to y1)
            }
            pts.add(x1 to y1)

            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                if (a.first != b.first && a.second != b.second) {
                    carveCorridorSegment(a.first, a.second, b.first, a.second)
                    carveCorridorSegment(b.first, a.second, b.first, b.second)
                } else {
                    carveCorridorSegment(a.first, a.second, b.first, b.second)
                }
            }
        }

        // ---------------------------------------------------------------------
        // STEP 1: Start staircase landing in lower map half (z > height / 2)
        // ---------------------------------------------------------------------
        val startCx = rng.nextInt(40, 57)
        val startCy = rng.nextInt(76, 84) // lower part of 96x96 map
        val startRoomW = 5
        val startRoomH = 5
        val startRx = startCx - 2
        val startRy = startCy - 2
        carveRect(startRx, startRy, startRoomW, startRoomH, TAG_START, recordCorridor = false)
        // Entrance staircase alcove behind player on the south side (+Z)
        carveRect(startCx - 1, startCy + 2, 3, 4, TAG_START, recordCorridor = false)
        val spawnWorldX = (startCx + 0.5f) * cs
        val spawnWorldZ = (startCy + 0.5f) * cs

        val startRoom = CatacombRoomData(
            id = nextRoomId++,
            type = CatacombRoomType.START,
            cellX = startRx, cellY = startRy,
            widthCells = startRoomW, depthCells = startRoomH,
            doorCellX = startCx - 1, doorCellY = startRy - 1, doorHorizontal = true,
            minX = startRx * cs, maxX = (startRx + startRoomW) * cs,
            minY = startRy * cs, maxY = (startRy + startRoomH) * cs,
            variant = 0, revealed = true, fogAlpha = 0f
        )
        rooms.add(startRoom)

        val entranceStairs = CatacombStairMeta(
            minX = (startCx - 0.5f) * cs,
            maxX = (startCx + 1.5f) * cs,
            minZ = (startCy + 2.5f) * cs,
            maxZ = (startCy + 5.0f) * cs,
            startY = 0f,
            endY = 2.0f, // rises up behind spawn into sealed entrance landing
            stepCount = 10,
            stepHeight = 0.20f,
            stepLength = 0.25f,
            alongX = false,
            dirSign = 1
        )
        val entranceStairSurface = StairSurface(
            id = 200,
            minX = entranceStairs.minX,
            maxX = entranceStairs.maxX,
            minZ = entranceStairs.minZ,
            maxZ = entranceStairs.maxZ,
            startY = 0f,
            endY = 2.0f,
            alongX = false,
            dirSign = 1,
            stepCount = 10
        )

        // ---------------------------------------------------------------------
        // STEP 1b: 1-2 Great Halls (14x14 .. 18x16)
        // ---------------------------------------------------------------------
        val greatHallCount = rng.nextInt(cfg.rooms.greatHallMin.coerceAtLeast(1), cfg.rooms.greatHallMax.coerceAtLeast(cfg.rooms.greatHallMin.coerceAtLeast(1)) + 1)
        val greatHalls = mutableListOf<CatacombRoomData>()

        for (gi in 0 until greatHallCount) {
            val hw = rng.nextInt(14, 19) // 14..18
            val hh = rng.nextInt(14, 17) // 14..16
            var placed = false
            for (tries in 0 until 60) {
                val gx = if (greatHallCount == 1) {
                    rng.nextInt(32, 64 - hw)
                } else if (gi == 0) {
                    rng.nextInt(18, 44 - hw / 2)
                } else {
                    rng.nextInt(52 - hw / 2, 78 - hw)
                }
                val gy = if (gi == 0) rng.nextInt(38, 62 - hh) else rng.nextInt(20, 46 - hh)
                if (!rectOverlapsNonWall(gx, gy, hw, hh, pad = 5)) {
                    carveRect(gx, gy, hw, hh, TAG_GREAT_HALL, recordCorridor = false)
                    val gh = CatacombRoomData(
                        id = nextRoomId++,
                        type = CatacombRoomType.GREAT_HALL,
                        cellX = gx, cellY = gy,
                        widthCells = hw, depthCells = hh,
                        doorCellX = gx + hw / 2 - 1, doorCellY = gy + hh,
                        doorHorizontal = true,
                        minX = gx * cs, maxX = (gx + hw) * cs,
                        minY = gy * cs, maxY = (gy + hh) * cs,
                        variant = rng.nextInt(3),
                        revealed = false,
                        fogAlpha = 1.0f
                    )
                    rooms.add(gh)
                    greatHalls.add(gh)
                    placed = true
                    break
                }
            }
            if (!placed) return null
        }

        // ---------------------------------------------------------------------
        // STEP 2: Connect hubs via turning corridors into connected loop + dead-ends
        // ---------------------------------------------------------------------
        val gh0 = greatHalls[0]
        val gh0Cx = gh0.cellX + gh0.widthCells / 2
        val gh0Cy = gh0.cellY + gh0.depthCells / 2
        val loopNodeX = (if (gh0Cx < 48) rng.nextInt(60, 74) else rng.nextInt(22, 36)).coerceIn(18, w - 19)
        val loopNodeY = rng.nextInt(46, 66).coerceIn(18, h - 22)

        // Start -> North into GH0 South entrance
        carveTurningCorridor(startCx, startRy - 1, gh0Cx, gh0.cellY + gh0.depthCells, rng.nextInt(1, 3))
        // Start -> Loop side junction -> GH0 East/West entrance (ensuring >= 1 cycle + 2+ exits on GH0)
        carveTurningCorridor(startCx, startRy - 4, loopNodeX, loopNodeY, rng.nextInt(1, 4))
        val gh0SideX = if (loopNodeX > gh0Cx) gh0.cellX + gh0.widthCells else gh0.cellX - 1
        carveTurningCorridor(loopNodeX, loopNodeY, gh0SideX, gh0Cy, rng.nextInt(1, 3))

        // Give GH0 3rd & 4th corridor exits (North + opposite side)
        val northHubX = gh0Cx
        val northHubY = (gh0.cellY - rng.nextInt(10, 15)).coerceIn(14, gh0.cellY - 6)
        carveTurningCorridor(gh0Cx, gh0.cellY - 1, northHubX, northHubY, 1)

        val oppSideX = if (loopNodeX > gh0Cx) gh0.cellX - 1 else gh0.cellX + gh0.widthCells
        val oppAnchorX = (if (oppSideX < gh0Cx) oppSideX - rng.nextInt(8, 13) else oppSideX + rng.nextInt(8, 13)).coerceIn(12, w - 13)
        carveTurningCorridor(oppSideX, gh0Cy, oppAnchorX, gh0Cy, 1)
        // Close secondary loop to North Hub
        carveTurningCorridor(oppAnchorX, gh0Cy, northHubX, northHubY, rng.nextInt(1, 3))

        val deadEndTips = mutableListOf<DeadEndTip>()

        if (greatHalls.size >= 2) {
            val gh1 = greatHalls[1]
            val gh1Cx = gh1.cellX + gh1.widthCells / 2
            val gh1Cy = gh1.cellY + gh1.depthCells / 2
            carveTurningCorridor(northHubX, northHubY, gh1Cx, gh1.cellY + gh1.depthCells, rng.nextInt(1, 3))
            val gh1EastAnchorX = (gh1.cellX + gh1.widthCells + rng.nextInt(7, 12)).coerceIn(14, w - 14)
            carveTurningCorridor(gh1.cellX + gh1.widthCells, gh1Cy, gh1EastAnchorX, gh1Cy, 1)
            carveTurningCorridor(gh1EastAnchorX, gh1Cy, loopNodeX, loopNodeY, rng.nextInt(2, 4))
            val gh1NorthTipY = (gh1.cellY - rng.nextInt(8, 13)).coerceIn(10, gh1.cellY - 5)
            carveTurningCorridor(gh1Cx, gh1.cellY - 1, gh1Cx, gh1NorthTipY, 1)
            deadEndTips.add(DeadEndTip(gh1Cx, gh1NorthTipY, 0, -1))
            val gh1WestTipX = (gh1.cellX - rng.nextInt(8, 13)).coerceIn(10, gh1.cellX - 5)
            carveTurningCorridor(gh1.cellX - 1, gh1Cy, gh1WestTipX, gh1Cy, 1)
            deadEndTips.add(DeadEndTip(gh1WestTipX, gh1Cy, -1, 0))
        } else {
            // Extra long upper loop + dead-end spurs when there is 1 Great Hall
            val upperTipY = (northHubY - rng.nextInt(12, 18)).coerceIn(10, northHubY - 6)
            val upperTipX = (northHubX + rng.nextInt(-14, 15)).coerceIn(18, w - 19)
            carveTurningCorridor(northHubX, northHubY, upperTipX, upperTipY, rng.nextInt(1, 3))
            deadEndTips.add(DeadEndTip(upperTipX, upperTipY, 0, -1))
        }

        // Carve 2 additional dead-end corridor branches in upper/outer corners so we have 2-3 dead-ends
        val extraDeadTargetCount = rng.nextInt(cfg.generation.deadEndMin, cfg.generation.deadEndMax + 1)
        val anchorCandidates = mutableListOf(
            Pair(loopNodeX, loopNodeY),
            Pair(northHubX, northHubY),
            Pair(oppAnchorX, gh0Cy)
        )
        anchorCandidates.shuffle(rng)
        for ((ax, ay) in anchorCandidates) {
            if (deadEndTips.size >= extraDeadTargetCount) break
            val dirOpts = listOf(Pair(0, -1), Pair(-1, 0), Pair(1, 0))
            for ((dx, dy) in dirOpts.shuffled(rng)) {
                val len = rng.nextInt(11, 17)
                val tx = (ax + dx * len).coerceIn(10, w - 11)
                val ty = (ay + dy * len).coerceIn(10, h - 14)
                if (abs(tx - ax) + abs(ty - ay) < 8) continue
                // Ensure tip doesn't intersect an existing room/great hall
                if (tags[ty * w + tx] == TAG_WALL) {
                    carveTurningCorridor(ax, ay, tx, ty, rng.nextInt(1, 3))
                    deadEndTips.add(DeadEndTip(tx, ty, dx, dy))
                    break
                }
            }
        }
        if (deadEndTips.isEmpty()) return null

        // ---------------------------------------------------------------------
        // STEP 3: Place Exit Door + Exit Stairwell Alcove at dead-end farthest from Start
        // ---------------------------------------------------------------------
        val distFromStart = bfsTileDistances(tiles, w, h, startCx, startCy)
        var bestExitTip = deadEndTips[0]
        var bestExitDist = -1
        for (tip in deadEndTips) {
            val d = distFromStart[tip.cy * w + tip.cx]
            if (d > bestExitDist) {
                bestExitDist = d
                bestExitTip = tip
            }
        }

        // Extend bestExitTip cleanly by 5 cells along a clear direction to build a crisp 2-cell doorway + 4x4 Exit Alcove
        val exitPlacement = placeExitAtDeadEnd(
            tip = bestExitTip,
            w = w, h = h,
            tiles = tiles, tags = tags,
            carveRect = { rx, ry, rw, rh, t, rec -> carveRect(rx, ry, rw, rh, t, rec) }
        ) ?: return null

        val exitDoorId = nextDoorId++
        val exitObsId = nextObsId++
        val exitDoorWorldX = exitPlacement.doorWorldX * cs
        val exitDoorWorldZ = exitPlacement.doorWorldZ * cs
        val exitHalfW = if (exitPlacement.horizontal) 1.02f else 0.18f
        val exitHalfD = if (exitPlacement.horizontal) 0.18f else 1.02f
        doors.add(
            CatacombDoorData(
                id = exitDoorId,
                obstacleId = exitObsId,
                kind = CatacombDoorKind.EXIT_KEY_LOCKED,
                cellX = exitPlacement.doorCellX,
                cellY = exitPlacement.doorCellY,
                widthCells = 2,
                horizontal = exitPlacement.horizontal,
                worldX = exitDoorWorldX,
                worldZ = exitDoorWorldZ,
                halfW = exitHalfW,
                halfD = exitHalfD,
                roomAId = -1,
                roomBId = exitPlacement.alcoveRoomId
            )
        )
        obstacles.add(
            ObstacleSim(
                id = exitObsId,
                kind = ObstacleKind.CATACOMB_EXIT_DOOR,
                x = exitDoorWorldX,
                z = exitDoorWorldZ,
                halfW = exitHalfW,
                halfD = exitHalfD,
                height = cfg.generation.wallHeight,
                rotY = 0f,
                variant = exitDoorId
            )
        )
        val exitAlcoveRoom = CatacombRoomData(
            id = nextRoomId++,
            type = CatacombRoomType.EXIT_ALCOVE,
            cellX = exitPlacement.alcoveX,
            cellY = exitPlacement.alcoveY,
            widthCells = exitPlacement.alcoveW,
            depthCells = exitPlacement.alcoveH,
            doorCellX = exitPlacement.doorCellX,
            doorCellY = exitPlacement.doorCellY,
            doorHorizontal = exitPlacement.horizontal,
            minX = exitPlacement.alcoveX * cs,
            maxX = (exitPlacement.alcoveX + exitPlacement.alcoveW) * cs,
            minY = exitPlacement.alcoveY * cs,
            maxY = (exitPlacement.alcoveY + exitPlacement.alcoveH) * cs,
            variant = 0,
            revealed = false,
            fogAlpha = 1.0f
        )
        exitAlcoveRoom.doorIds.add(exitDoorId)
        // Update door roomBId
        doors[doors.lastIndex] = doors.last().copy(roomBId = exitAlcoveRoom.id)
        rooms.add(exitAlcoveRoom)

        val exitStairMeta = exitPlacement.stairMeta
        val exitStairSurface = StairSurface(
            id = 201,
            minX = exitStairMeta.minX,
            maxX = exitStairMeta.maxX,
            minZ = exitStairMeta.minZ,
            maxZ = exitStairMeta.maxZ,
            startY = exitStairMeta.startY,
            endY = exitStairMeta.endY,
            alongX = exitStairMeta.alongX,
            dirSign = exitStairMeta.dirSign,
            stepCount = exitStairMeta.stepCount
        )

        // ---------------------------------------------------------------------
        // STEP 4: Dedicated Prison Branch (6-10 barred 3x3 cells behind unlocked bar gate)
        // ---------------------------------------------------------------------
        val prisonInfo = placePrisonBranch(
            w = w, h = h, cs = cs,
            tiles = tiles, tags = tags,
            corridorRects = corridorRects,
            rooms = rooms,
            doors = doors,
            obstacles = obstacles,
            props = props,
            braziers = braziers,
            nextRoomId = { nextRoomId++ },
            nextDoorId = { nextDoorId++ },
            nextObsId = { nextObsId++ },
            nextPropId = { nextPropId++ },
            cfg = cfg,
            rng = rng
        ) ?: return null

        // ---------------------------------------------------------------------
        // STEP 5: Attach Officer's Office (1), Storage (2-4), Rubble (3-5), Latrines (1-3)
        // ---------------------------------------------------------------------
        fun tryAttachSingleRoom(
            type: CatacombRoomType,
            rw: Int,
            rh: Int,
            doorKind: CatacombDoorKind,
            hasSafe: Boolean
        ): CatacombRoomData? {
            // Scan candidate corridor wall positions
            val candidates = ArrayList<Triple<Int, Int, Int>>() // (corrCellX, corrCellY, side 0=N,1=S,2=W,3=E)
            for (rect in corridorRects) {
                for (tx in rect.x until rect.x + rect.w - 1) {
                    candidates.add(Triple(tx, rect.y - 1, 0)) // North wall of corridor
                    candidates.add(Triple(tx, rect.y + rect.h, 1)) // South wall of corridor
                }
                for (ty in rect.y until rect.y + rect.h - 1) {
                    candidates.add(Triple(rect.x - 1, ty, 2)) // West wall
                    candidates.add(Triple(rect.x + rect.w, ty, 3)) // East wall
                }
            }
            candidates.shuffle(rng)

            for ((wallX, wallY, side) in candidates) {
                if (wallX !in 4 until w - 4 || wallY !in 4 until h - 4) continue
                // Door needs 2 consecutive wall cells separating corridor (TAG_CORRIDOR) from solid TAG_WALL
                val doorHoriz = side == 0 || side == 1
                val corrSideOk = when (side) {
                    0 -> tags[(wallY + 1) * w + wallX] == TAG_CORRIDOR && tags[(wallY + 1) * w + wallX + 1] == TAG_CORRIDOR &&
                        tags[wallY * w + wallX] == TAG_WALL && tags[wallY * w + wallX + 1] == TAG_WALL
                    1 -> tags[(wallY - 1) * w + wallX] == TAG_CORRIDOR && tags[(wallY - 1) * w + wallX + 1] == TAG_CORRIDOR &&
                        tags[wallY * w + wallX] == TAG_WALL && tags[wallY * w + wallX + 1] == TAG_WALL
                    2 -> tags[wallY * w + (wallX + 1)] == TAG_CORRIDOR && tags[(wallY + 1) * w + (wallX + 1)] == TAG_CORRIDOR &&
                        tags[wallY * w + wallX] == TAG_WALL && tags[(wallY + 1) * w + wallX] == TAG_WALL
                    else -> tags[wallY * w + (wallX - 1)] == TAG_CORRIDOR && tags[(wallY + 1) * w + (wallX - 1)] == TAG_CORRIDOR &&
                        tags[wallY * w + wallX] == TAG_WALL && tags[(wallY + 1) * w + wallX] == TAG_WALL
                }
                if (!corrSideOk) continue

                val wallSpan = if (doorHoriz) rw else rh
                val off = when {
                    wallSpan <= 2 -> 0
                    wallSpan == 3 -> rng.nextInt(0, 2)
                    else -> rng.nextInt(1, wallSpan - 2)
                }
                val rx = when (side) {
                    0, 1 -> wallX - off
                    2 -> wallX - rw
                    else -> wallX + 1
                }
                val ry = when (side) {
                    0 -> wallY - rh
                    1 -> wallY + 1
                    else -> wallY - off
                }

                // Require >= 1 wall cell buffer around entire room rectangle (no touching other rooms/corridors)
                if (rectOverlapsNonWall(rx, ry, rw, rh, pad = 1)) continue

                // Double check the 1-cell wall strip facing the corridor actually touches our corridor only at doorway
                carveRect(rx, ry, rw, rh, TAG_ROOM, recordCorridor = false)
                // Carve 2-cell doorway through the 1-cell separating wall
                if (doorHoriz) {
                    tiles[wallY * w + wallX] = TILE_FLOOR
                    tiles[wallY * w + wallX + 1] = TILE_FLOOR
                    tags[wallY * w + wallX] = TAG_ROOM
                    tags[wallY * w + wallX + 1] = TAG_ROOM
                } else {
                    tiles[wallY * w + wallX] = TILE_FLOOR
                    tiles[(wallY + 1) * w + wallX] = TILE_FLOOR
                    tags[wallY * w + wallX] = TAG_ROOM
                    tags[(wallY + 1) * w + wallX] = TAG_ROOM
                }

                val roomId = nextRoomId++
                val doorId = nextDoorId++
                val obsId = nextObsId++
                val dWx = if (doorHoriz) (wallX + 1.0f) * cs else (wallX + 0.5f) * cs
                val dWz = if (doorHoriz) (wallY + 0.5f) * cs else (wallY + 1.0f) * cs
                val dHw = if (doorHoriz) 1.0f * cs else 0.16f
                val dHd = if (doorHoriz) 0.16f else 1.0f * cs

                val obsKind = if (doorKind == CatacombDoorKind.STORAGE_LOCKED) {
                    ObstacleKind.CATACOMB_LOCKED_DOOR
                } else {
                    ObstacleKind.CATACOMB_DOOR
                }
                val hp = if (obsKind == ObstacleKind.CATACOMB_LOCKED_DOOR) cfg.loot.storageDoorHp else 100f

                doors.add(
                    CatacombDoorData(
                        id = doorId,
                        obstacleId = obsId,
                        kind = doorKind,
                        cellX = wallX,
                        cellY = wallY,
                        widthCells = 2,
                        horizontal = doorHoriz,
                        worldX = dWx,
                        worldZ = dWz,
                        halfW = dHw,
                        halfD = dHd,
                        roomAId = -1,
                        roomBId = roomId
                    )
                )
                obstacles.add(
                    ObstacleSim(
                        id = obsId,
                        kind = obsKind,
                        x = dWx,
                        z = dWz,
                        halfW = dHw,
                        halfD = dHd,
                        height = cfg.generation.wallHeight,
                        rotY = 0f,
                        hp = hp,
                        variant = doorId
                    )
                )

                val roomData = CatacombRoomData(
                    id = roomId,
                    type = type,
                    cellX = rx,
                    cellY = ry,
                    widthCells = rw,
                    depthCells = rh,
                    doorCellX = wallX,
                    doorCellY = wallY,
                    doorHorizontal = doorHoriz,
                    minX = rx * cs,
                    maxX = (rx + rw) * cs,
                    minY = ry * cs,
                    maxY = (ry + rh) * cs,
                    variant = rng.nextInt(3),
                    hasSafe = hasSafe,
                    revealed = false,
                    fogAlpha = 1.0f
                )
                roomData.doorIds.add(doorId)
                rooms.add(roomData)
                return roomData
            }
            return null
        }

        // 1. Officer's Office (strictly 1, 6x6 or 7x7)
        val officeW = rng.nextInt(6, 8)
        val officeH = rng.nextInt(6, 8)
        val officeRoom = tryAttachSingleRoom(
            CatacombRoomType.OFFICER_OFFICE,
            officeW, officeH,
            CatacombDoorKind.WOOD_UNLOCKED,
            hasSafe = true
        ) ?: return null

        // 2. Storage (2-4, 8x8..10x10, 20% locked HP 200, locked has 50% safe)
        val storageTarget = rng.nextInt(cfg.rooms.storageMin, cfg.rooms.storageMax + 1)
        val storageRooms = mutableListOf<CatacombRoomData>()
        for (i in 0 until storageTarget) {
            val sw = rng.nextInt(8, 11)
            val sh = rng.nextInt(8, 11)
            val locked = rng.nextFloat() < cfg.rooms.storageLockedChance
            val hasSafe = locked && (rng.nextFloat() < cfg.rooms.storageLockedSafeChance)
            val doorKind = if (locked) CatacombDoorKind.STORAGE_LOCKED else CatacombDoorKind.WOOD_UNLOCKED
            val r = tryAttachSingleRoom(CatacombRoomType.STORAGE, sw, sh, doorKind, hasSafe)
            if (r != null) storageRooms.add(r)
        }
        if (storageRooms.size < cfg.rooms.storageMin) return null

        // 3. Rubble (3-5, 6x6..9x9)
        val rubbleTarget = rng.nextInt(cfg.rooms.rubbleMin, cfg.rooms.rubbleMax + 1)
        val rubbleRooms = mutableListOf<CatacombRoomData>()
        for (i in 0 until rubbleTarget) {
            val rw = rng.nextInt(6, 10)
            val rh = rng.nextInt(6, 10)
            val r = tryAttachSingleRoom(CatacombRoomType.RUBBLE, rw, rh, CatacombDoorKind.WOOD_UNLOCKED, false)
            if (r != null) rubbleRooms.add(r)
        }
        if (rubbleRooms.size < cfg.rooms.rubbleMin) return null

        // 4. Latrines (1-3, 3x4..4x5)
        val latrineTarget = rng.nextInt(cfg.rooms.latrineMin, cfg.rooms.latrineMax + 1)
        val latrineRooms = mutableListOf<CatacombRoomData>()
        for (i in 0 until latrineTarget) {
            val lw = rng.nextInt(3, 5)
            val lh = rng.nextInt(4, 6)
            val r = tryAttachSingleRoom(CatacombRoomType.LATRINE, lw, lh, CatacombDoorKind.WOOD_UNLOCKED, false)
            if (r != null) latrineRooms.add(r)
        }
        if (latrineRooms.size < cfg.rooms.latrineMin) return null

        // Populate all room interiors (furniture + interactables + 1.5m path guarantee)
        for (room in rooms) {
            CatacombRooms.populateRoom(
                room = room,
                tiles = tiles,
                gridW = w,
                gridH = h,
                obstacles = obstacles,
                props = props,
                braziers = braziers,
                nextObstacleId = { nextObsId++ },
                nextPropId = { nextPropId++ },
                cfg = cfg,
                rng = rng
            )
        }

        // Locate the Officer Safe world position for map & validation
        val officerSafe = obstacles.firstOrNull {
            it.kind == ObstacleKind.CATACOMB_SAFE && it.variant == 1
        } ?: return null

        // ---------------------------------------------------------------------
        // STEP 6: Corridor & Start Wall Torches (every 8-10 m)
        // ---------------------------------------------------------------------
        placeCorridorWallTorches(
            w = w, h = h, cs = cs,
            tiles = tiles, tags = tags,
            braziers = braziers,
            startCx = startCx, startCy = startCy,
            cfg = cfg, rng = rng
        )

        // ---------------------------------------------------------------------
        // STEP 7: Enemies per Section 6 (safe >=12m from Start, GroupSpawns + PackBrains)
        // ---------------------------------------------------------------------
        val placedCoords = mutableListOf<Triple<Float, Float, Float>>() // x, z, radius
        var nextPackId = 1
        val popMult = cfg.enemies.populationMultiplier.coerceIn(0.25f, 3.0f)
        val strongScale = cfg.enemies.strongShareScale.coerceIn(0f, 3.0f)

        fun scaledCounts(weakBase: Int, strongBase: Int, preserveOffice: Boolean = false): Pair<Int, Int> {
            val rawTotal = ((weakBase + strongBase) * popMult).toInt().coerceAtLeast(
                if (preserveOffice) strongBase.coerceAtLeast(1) else 0
            )
            if (rawTotal <= 0) return 0 to 0
            if (preserveOffice) {
                val s = (strongBase * popMult * strongScale).toInt().coerceAtLeast(strongBase.coerceAtLeast(1))
                return 0 to s
            }
            val s = if (strongBase <= 0) 0 else kotlin.math.round(strongBase * popMult * strongScale).toInt().coerceIn(0, rawTotal)
            val wCount = (rawTotal - s).coerceAtLeast(0)
            return wCount to s
        }

        fun canSpawnAt(kind: EnemyKind, wx: Float, wz: Float): Boolean {
            if (hypot(wx - spawnWorldX, wz - spawnWorldZ) < cfg.generation.safeZoneRadiusFromStartM) return false
            val tx = floor(wx / cs).toInt()
            val ty = floor(wz / cs).toInt()
            if (tx !in 1 until w - 1 || ty !in 1 until h - 1) return false
            if (tiles[ty * w + tx] != TILE_FLOOR) return false
            val rad = kind.radius
            for (oy in -1..1) {
                for (ox in -1..1) {
                    if (tiles[(ty + oy) * w + (tx + ox)] == TILE_WALL) {
                        val cMinX = (tx + ox) * cs
                        val cMaxX = cMinX + cs
                        val cMinZ = (ty + oy) * cs
                        val cMaxZ = cMinZ + cs
                        val cx = wx.coerceIn(cMinX, cMaxX)
                        val cz = wz.coerceIn(cMinZ, cMaxZ)
                        if (hypot(wx - cx, wz - cz) < rad + 0.05f) return false
                    }
                }
            }
            for (o in obstacles) {
                if (o.alive && o.overlapsCircle(wx, wz, rad + 0.12f)) return false
            }
            for (p in props) {
                if (p.alive && hypot(p.x - wx, p.z - wz) < rad + 0.48f) return false
            }
            for (pt in placedCoords) {
                if (hypot(pt.first - wx, pt.second - wz) < rad + pt.third + 0.25f) return false
            }
            return true
        }

        fun spawnGroupInRect(
            minX: Float, maxX: Float, minZ: Float, maxZ: Float,
            weakCount: Int, strongCount: Int,
            forcedKind: EnemyKind? = null
        ): Int {
            if (weakCount + strongCount <= 0) return 0
            val membersByKind = LinkedHashMap<EnemyKind, MutableList<Pair<Float, Float>>>()

            fun tryPlace(kind: EnemyKind): Boolean {
                for (tries in 0 until 24) {
                    val x = minX + rng.nextFloat() * (maxX - minX).coerceAtLeast(0.5f)
                    val z = minZ + rng.nextFloat() * (maxZ - minZ).coerceAtLeast(0.5f)
                    if (canSpawnAt(kind, x, z)) {
                        placedCoords.add(Triple(x, z, kind.radius))
                        membersByKind.getOrPut(kind) { mutableListOf() }.add(x to z)
                        return true
                    }
                }
                return false
            }

            var totalPlaced = 0
            for (i in 0 until strongCount) {
                val k = forcedKind ?: STRONG_POOL[rng.nextInt(STRONG_POOL.size)]
                if (tryPlace(k)) totalPlaced++
            }
            for (i in 0 until weakCount) {
                val k = WEAK_POOL[rng.nextInt(WEAK_POOL.size)]
                if (tryPlace(k)) totalPlaced++
            }

            for ((kind, coords) in membersByKind) {
                if (coords.isEmpty()) continue
                val gId = nextGroupId++
                val pId = if (kind == EnemyKind.HOUND) nextPackId++ else -1
                val baseHp = (kind.baseHp * (1f + 0.22f) * tuning.enemyHpFactor).coerceAtLeast(1f)
                var sumX = 0f
                var sumZ = 0f
                val grpMembers = ArrayList<GroupMemberSpawn>(coords.size)
                for (idx in coords.indices) {
                    val (mx, mz) = coords[idx]
                    sumX += mx
                    sumZ += mz
                    grpMembers.add(
                        GroupMemberSpawn(
                            slotIndex = idx,
                            enemyId = nextEnemyId++,
                            homeX = mx,
                            homeZ = mz,
                            x = mx,
                            z = mz,
                            yaw = rng.nextFloat() * 6.283f,
                            hp = baseHp,
                            maxHp = baseHp,
                            alive = true,
                            carriesCryptKey = false,
                            aggroRadius = 11.5f,
                            packId = pId,
                            rngSeed = rng.nextLong()
                        )
                    )
                }
                groupSpawns.add(
                    GroupSpawn(
                        groupId = gId,
                        kind = kind,
                        homeX = sumX / coords.size,
                        homeZ = sumZ / coords.size,
                        packId = pId,
                        members = grpMembers
                    )
                )
            }
            return totalPlaced
        }

        // 1. Corridor patrols: 3-5 patrols of 1-3 weak enemies
        val patrolTarget = kotlin.math.round(
            rng.nextInt(cfg.enemies.corridorPatrolMin, cfg.enemies.corridorPatrolMax + 1) * popMult
        ).toInt().coerceAtLeast(0)
        val shuffledCorridors = corridorRects.filter { it.w >= 3 && it.h >= 3 }.shuffled(rng)
        var patrolsSpawned = 0
        for (rect in shuffledCorridors) {
            if (patrolsSpawned >= patrolTarget) break
            val cx = (rect.x + rect.w * 0.5f) * cs
            val cz = (rect.y + rect.h * 0.5f) * cs
            if (hypot(cx - spawnWorldX, cz - spawnWorldZ) < cfg.generation.safeZoneRadiusFromStartM + 1.5f) continue
            val baseCount = rng.nextInt(cfg.enemies.corridorPatrolSizeMin, cfg.enemies.corridorPatrolSizeMax + 1)
            val (wc, sc) = scaledCounts(baseCount, 0)
            val placed = spawnGroupInRect(
                (rect.x + 0.6f) * cs, (rect.x + rect.w - 0.6f) * cs,
                (rect.y + 0.6f) * cs, (rect.y + rect.h - 0.6f) * cs,
                weakCount = wc, strongCount = sc
            )
            if (placed > 0) patrolsSpawned++
        }

        // 2. Storage & Rubble: 0-2 weak enemies each
        for (r in storageRooms + rubbleRooms) {
            val baseC = rng.nextInt(cfg.enemies.storageRubbleWeakMin, cfg.enemies.storageRubbleWeakMax + 1)
            val (wc, sc) = scaledCounts(baseC, 0)
            if (wc + sc > 0) {
                spawnGroupInRect(r.minX + 0.8f, r.maxX - 0.8f, r.minY + 0.8f, r.maxY - 0.8f, wc, sc)
            }
        }

        // 3. Latrines: 30% chance of 1 weak enemy
        for (r in latrineRooms) {
            if (rng.nextFloat() < (cfg.enemies.latrineWeakChance * popMult).coerceIn(0f, 1f)) {
                spawnGroupInRect(r.minX + 0.6f, r.maxX - 0.6f, r.minY + 0.6f, r.maxY - 0.6f, 1, 0)
            }
        }

        // 4. Great Halls: 3-5 weak + 1 strong
        for (gh in greatHalls) {
            val weakBase = rng.nextInt(cfg.enemies.greatHallWeakMin, cfg.enemies.greatHallWeakMax + 1)
            val (wc, sc) = scaledCounts(weakBase, cfg.enemies.greatHallStrongCount)
            spawnGroupInRect(
                gh.minX + 1.4f, gh.maxX - 1.4f,
                gh.minY + 1.4f, gh.maxY - 1.4f,
                weakCount = wc,
                strongCount = sc
            )
        }

        // 5. Prison: 10-16 weak + 2-4 strong
        val pWeakBase = rng.nextInt(cfg.enemies.prisonWeakMin, cfg.enemies.prisonWeakMax + 1)
        val pStrongBase = rng.nextInt(cfg.enemies.prisonStrongMin, cfg.enemies.prisonStrongMax + 1)
        val (pWeak, pStrong) = scaledCounts(pWeakBase, pStrongBase)
        val pRoom = prisonInfo.room
        spawnGroupInRect(
            pRoom.minX + 0.8f, pRoom.maxX - 0.8f,
            pRoom.minY + 0.8f, pRoom.maxY - 0.8f,
            weakCount = pWeak,
            strongCount = pStrong
        )

        // 6. Officer's Office: ALWAYS 1 Armored Guard
        val (_, officeStrong) = scaledCounts(0, cfg.enemies.officeGuardCount, preserveOffice = true)
        spawnGroupInRect(
            officeRoom.minX + 0.9f, officeRoom.maxX - 0.9f,
            officeRoom.minY + 0.9f, officeRoom.maxY - 0.9f,
            weakCount = 0,
            strongCount = officeStrong,
            forcedKind = EnemyKind.ARMORED_GUARD
        )

        val catacombData = CatacombData(
            seed = seed,
            attemptIndex = attemptIndex,
            gridWidth = w,
            gridHeight = h,
            cellSize = cs,
            wallHeight = cfg.generation.wallHeight,
            cameraSideWallHeight = cfg.generation.cameraSideWallHeight,
            rooms = rooms,
            doors = doors,
            corridorRects = corridorRects,
            startX = spawnWorldX,
            startZ = spawnWorldZ,
            exitDoorId = exitDoorId,
            exitX = exitDoorWorldX,
            exitZ = exitDoorWorldZ,
            officeRoomId = officeRoom.id,
            officeSafeX = officerSafe.x,
            officeSafeZ = officerSafe.z,
            entranceStairs = entranceStairs,
            exitStairs = exitStairMeta
        )

        return DungeonFloor(
            floorNumber = 2,
            biome = Biome.CATACOMBS,
            width = w,
            height = h,
            tiles = tiles,
            spawnX = spawnWorldX,
            spawnZ = spawnWorldZ,
            stairsX = exitStairMeta.minX + (exitStairMeta.maxX - exitStairMeta.minX) * 0.5f,
            stairsZ = exitStairMeta.minZ + (exitStairMeta.maxZ - exitStairMeta.minZ) * 0.5f,
            isBossFloor = false,
            braziers = braziers,
            props = props,
            enemies = enemies,
            generationId = seed,
            obstacles = obstacles,
            stairs = listOf(entranceStairSurface, exitStairSurface),
            groupSpawns = groupSpawns,
            catacomb = catacombData
        )
    }

    private data class ExitPlacementResult(
        val alcoveRoomId: Int,
        val alcoveX: Int,
        val alcoveY: Int,
        val alcoveW: Int,
        val alcoveH: Int,
        val doorCellX: Int,
        val doorCellY: Int,
        val horizontal: Boolean,
        val doorWorldX: Float,
        val doorWorldZ: Float,
        val stairMeta: CatacombStairMeta
    )

    private fun placeExitAtDeadEnd(
        tip: DeadEndTip,
        w: Int,
        h: Int,
        tiles: ByteArray,
        tags: ByteArray,
        carveRect: (Int, Int, Int, Int, Byte, Boolean) -> Unit
    ): ExitPlacementResult? {
        // Pick a clear outward direction at tip (prefer tip.dir, fallback others)
        val dirs = listOf(
            tip.dirX to tip.dirY,
            0 to -1,
            -1 to 0,
            1 to 0,
            0 to 1
        ).distinct().filter { it.first != 0 || it.second != 0 }

        for ((dx, dy) in dirs) {
            val doorHoriz = dx == 0
            // 2-cell doorway through 1-cell bulkhead, then 4x4 alcove behind it
            val doorX: Int
            val doorY: Int
            val alcX: Int
            val alcY: Int
            val alcW = 4
            val alcH = 4

            when {
                dy < 0 -> { // North (-Z)
                    doorX = (tip.cx - 1).coerceIn(4, w - 7)
                    doorY = (tip.cy - 2).coerceIn(8, h - 10)
                    alcX = doorX - 1
                    alcY = doorY - alcH
                }
                dy > 0 -> { // South (+Z)
                    doorX = (tip.cx - 1).coerceIn(4, w - 7)
                    doorY = (tip.cy + 2).coerceIn(6, h - 10)
                    alcX = doorX - 1
                    alcY = doorY + 1
                }
                dx < 0 -> { // West (-X)
                    doorX = (tip.cx - 2).coerceIn(8, w - 10)
                    doorY = (tip.cy - 1).coerceIn(4, h - 7)
                    alcX = doorX - alcW
                    alcY = doorY - 1
                }
                else -> { // East (+X)
                    doorX = (tip.cx + 2).coerceIn(6, w - 10)
                    doorY = (tip.cy - 1).coerceIn(4, h - 7)
                    alcX = doorX + 1
                    alcY = doorY - 1
                }
            }

            if (alcX < 2 || alcY < 2 || alcX + alcW >= w - 2 || alcY + alcH >= h - 2) continue
            var clear = true
            for (y in (alcY - 1)..(alcY + alcH)) {
                for (x in (alcX - 1)..(alcX + alcW)) {
                    if (tags[y * w + x] != TAG_WALL) {
                        clear = false
                        break
                    }
                }
                if (!clear) break
            }
            if (!clear) continue

            // Carve short 3-cell approach up to the door bulkhead
            if (doorHoriz) {
                val appY0 = min(tip.cy, doorY + if (dy < 0) 1 else -1)
                val appY1 = max(tip.cy, doorY + if (dy < 0) 1 else -1)
                carveRect(doorX, appY0, 3, appY1 - appY0 + 1, TAG_CORRIDOR, true)
                tiles[doorY * w + doorX] = TILE_FLOOR
                tiles[doorY * w + doorX + 1] = TILE_FLOOR
                tags[doorY * w + doorX] = TAG_EXIT_ALCOVE
                tags[doorY * w + doorX + 1] = TAG_EXIT_ALCOVE
            } else {
                val appX0 = min(tip.cx, doorX + if (dx < 0) 1 else -1)
                val appX1 = max(tip.cx, doorX + if (dx < 0) 1 else -1)
                carveRect(appX0, doorY, appX1 - appX0 + 1, 3, TAG_CORRIDOR, true)
                tiles[doorY * w + doorX] = TILE_FLOOR
                tiles[(doorY + 1) * w + doorX] = TILE_FLOOR
                tags[doorY * w + doorX] = TAG_EXIT_ALCOVE
                tags[(doorY + 1) * w + doorX] = TAG_EXIT_ALCOVE
            }

            carveRect(alcX, alcY, alcW, alcH, TAG_EXIT_ALCOVE, false)

            // Physical downward StairSurface (stepHeight=0.20m, stepLength=0.25m, 10 steps = 2.5m run, 2.0m drop)
            val stepCount = 10
            val stepH = 0.20f
            val stepL = 0.25f
            val run = stepCount * stepL
            val drop = stepCount * stepH
            val doorWx = if (doorHoriz) doorX + 1.0f else doorX + 0.5f
            val doorWz = if (doorHoriz) doorY + 0.5f else doorY + 1.0f

            val stairMeta = when {
                dy < 0 -> CatacombStairMeta(
                    minX = doorX.toFloat() + 0.05f,
                    maxX = doorX + 1.95f,
                    minZ = doorY - 0.55f - run,
                    maxZ = doorY - 0.55f,
                    startY = 0f,
                    endY = -drop,
                    stepCount = stepCount,
                    stepHeight = stepH,
                    stepLength = stepL,
                    alongX = false,
                    dirSign = -1
                )
                dy > 0 -> CatacombStairMeta(
                    minX = doorX.toFloat() + 0.05f,
                    maxX = doorX + 1.95f,
                    minZ = doorY + 1.55f,
                    maxZ = doorY + 1.55f + run,
                    startY = 0f,
                    endY = -drop,
                    stepCount = stepCount,
                    stepHeight = stepH,
                    stepLength = stepL,
                    alongX = false,
                    dirSign = 1
                )
                dx < 0 -> CatacombStairMeta(
                    minX = doorX - 0.55f - run,
                    maxX = doorX - 0.55f,
                    minZ = doorY.toFloat() + 0.05f,
                    maxZ = doorY + 1.95f,
                    startY = 0f,
                    endY = -drop,
                    stepCount = stepCount,
                    stepHeight = stepH,
                    stepLength = stepL,
                    alongX = true,
                    dirSign = -1
                )
                else -> CatacombStairMeta(
                    minX = doorX + 1.55f,
                    maxX = doorX + 1.55f + run,
                    minZ = doorY.toFloat() + 0.05f,
                    maxZ = doorY + 1.95f,
                    startY = 0f,
                    endY = -drop,
                    stepCount = stepCount,
                    stepHeight = stepH,
                    stepLength = stepL,
                    alongX = true,
                    dirSign = 1
                )
            }

            return ExitPlacementResult(
                alcoveRoomId = 0,
                alcoveX = alcX,
                alcoveY = alcY,
                alcoveW = alcW,
                alcoveH = alcH,
                doorCellX = doorX,
                doorCellY = doorY,
                horizontal = doorHoriz,
                doorWorldX = doorWx,
                doorWorldZ = doorWz,
                stairMeta = stairMeta
            )
        }
        return null
    }

    private data class PrisonBranchInfo(
        val room: CatacombRoomData,
        val cellsCount: Int
    )

    private fun placePrisonBranch(
        w: Int,
        h: Int,
        cs: Float,
        tiles: ByteArray,
        tags: ByteArray,
        corridorRects: List<CatacombRectCells>,
        rooms: MutableList<CatacombRoomData>,
        doors: MutableList<CatacombDoorData>,
        obstacles: MutableList<ObstacleSim>,
        props: MutableList<PropSim>,
        braziers: MutableList<BrazierLight>,
        nextRoomId: () -> Int,
        nextDoorId: () -> Int,
        nextObsId: () -> Int,
        nextPropId: () -> Int,
        cfg: CatacombDebugConfig,
        rng: Random
    ): PrisonBranchInfo? {
        val pairCount = rng.nextInt(
            (cfg.rooms.prisonCellsMin + 1) / 2,
            cfg.rooms.prisonCellsMax / 2 + 1
        ).coerceIn(3, 5) // 3..5 pairs => 6, 8, or 10 cells
        val totalCells = pairCount * 2
        val branchLen = pairCount * 4 + 1 // each 3x3 cell + 1 wall divider = 4 cells
        val branchCrossW = 11 // 3 (cell) + 1 (bar wall) + 3 (corridor) + 1 (bar wall) + 3 (cell)

        val candidates = ArrayList<Triple<Int, Int, Int>>() // wallX, wallY, side (0=N, 1=S, 2=W, 3=E)
        for (rect in corridorRects) {
            for (tx in rect.x until rect.x + rect.w - 1) {
                candidates.add(Triple(tx, rect.y - 1, 0))
                candidates.add(Triple(tx, rect.y + rect.h, 1))
            }
            for (ty in rect.y until rect.y + rect.h - 1) {
                candidates.add(Triple(rect.x - 1, ty, 2))
                candidates.add(Triple(rect.x + rect.w, ty, 3))
            }
        }
        candidates.shuffle(rng)

        for ((wallX, wallY, side) in candidates) {
            if (wallX !in 6 until w - 6 || wallY !in 6 until h - 6) continue
            val doorHoriz = side == 0 || side == 1
            val corrOk = when (side) {
                0 -> tags[(wallY + 1) * w + wallX] == TAG_CORRIDOR && tags[(wallY + 1) * w + wallX + 1] == TAG_CORRIDOR && tags[wallY * w + wallX] == TAG_WALL && tags[wallY * w + wallX + 1] == TAG_WALL
                1 -> tags[(wallY - 1) * w + wallX] == TAG_CORRIDOR && tags[(wallY - 1) * w + wallX + 1] == TAG_CORRIDOR && tags[wallY * w + wallX] == TAG_WALL && tags[wallY * w + wallX + 1] == TAG_WALL
                2 -> tags[wallY * w + (wallX + 1)] == TAG_CORRIDOR && tags[(wallY + 1) * w + (wallX + 1)] == TAG_CORRIDOR && tags[wallY * w + wallX] == TAG_WALL && tags[(wallY + 1) * w + wallX] == TAG_WALL
                else -> tags[wallY * w + (wallX - 1)] == TAG_CORRIDOR && tags[(wallY + 1) * w + (wallX - 1)] == TAG_CORRIDOR && tags[wallY * w + wallX] == TAG_WALL && tags[(wallY + 1) * w + wallX] == TAG_WALL
            }
            if (!corrOk) continue

            val bw = if (doorHoriz) branchCrossW else branchLen
            val bh = if (doorHoriz) branchLen else branchCrossW
            val rx = when (side) {
                0, 1 -> wallX - 4 // centers 3-cell central corridor at +4..+6
                2 -> wallX - bw
                else -> wallX + 1
            }
            val ry = when (side) {
                0 -> wallY - bh
                1 -> wallY + 1
                else -> wallY - 4
            }

            if (rx < 3 || ry < 3 || rx + bw >= w - 3 || ry + bh >= h - 3) continue
            var clear = true
            for (y in (ry - 1)..(ry + bh)) {
                for (x in (rx - 1)..(rx + bw)) {
                    if (tags[y * w + x] != TAG_WALL) {
                        clear = false
                        break
                    }
                }
                if (!clear) break
            }
            if (!clear) continue

            // Carve doorway & prison central corridor + individual 3x3 cells
            if (doorHoriz) {
                tiles[wallY * w + wallX] = TILE_FLOOR
                tiles[wallY * w + wallX + 1] = TILE_FLOOR
                tags[wallY * w + wallX] = TAG_PRISON
                tags[wallY * w + wallX + 1] = TAG_PRISON

                // Central 3-cell corridor at x = rx+4 .. rx+6
                for (y in ry until ry + bh) {
                    for (x in (rx + 4)..(rx + 6)) {
                        tiles[y * w + x] = TILE_FLOOR
                        tags[y * w + x] = TAG_PRISON
                    }
                }
                // Carve pairCount pairs of 3x3 cells on West (rx..rx+2) and East (rx+8..rx+10)
                for (p in 0 until pairCount) {
                    val cy0 = ry + p * 4 + 1
                    // West cell & open bar front at rx+3
                    for (y in cy0 until cy0 + 3) {
                        for (x in rx..(rx + 3)) {
                            tiles[y * w + x] = TILE_FLOOR
                            tags[y * w + x] = TAG_PRISON
                        }
                        // East cell & open bar front at rx+7
                        for (x in (rx + 7)..(rx + 10)) {
                            tiles[y * w + x] = TILE_FLOOR
                            tags[y * w + x] = TAG_PRISON
                        }
                    }
                    // Iron bar fronts on outer edges leaving middle 1m open cell door
                    obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_CELL_BARS, (rx + 3.5f) * cs, (cy0 + 0.5f) * cs, 0.14f, 0.48f, cfg.generation.wallHeight))
                    obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_CELL_BARS, (rx + 3.5f) * cs, (cy0 + 2.5f) * cs, 0.14f, 0.48f, cfg.generation.wallHeight))
                    obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_CELL_BARS, (rx + 7.5f) * cs, (cy0 + 0.5f) * cs, 0.14f, 0.48f, cfg.generation.wallHeight))
                    obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_CELL_BARS, (rx + 7.5f) * cs, (cy0 + 2.5f) * cs, 0.14f, 0.48f, cfg.generation.wallHeight))

                    // Bunks / crates inside select cells
                    if ((p + rng.nextInt(2)) % 2 == 0) {
                        obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_BUNK, (rx + 0.8f) * cs, (cy0 + 1.5f) * cs, 0.46f, 0.88f, 0.72f))
                    } else {
                        props.add(PropSim(nextPropId(), PropKind.CRATE, (rx + 0.9f) * cs, (cy0 + 1.0f) * cs, lootKind = LootKind.BANDAGE, lootAmount = 1, hp = cfg.loot.crateHp))
                    }
                    if (rng.nextFloat() < 0.6f) {
                        obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_BUNK, (rx + 10.2f) * cs, (cy0 + 1.5f) * cs, 0.46f, 0.88f, 0.72f))
                    }
                }
                // Wall torches only on solid full-height (2.5m) north/west walls adjoining prison corridor
                val pStartY = ry + 1
                val pEndY = ry + bh - 1
                for (tzCell in pStartY..pEndY step 4) {
                    if (tiles[tzCell * w + (rx + 3)] == TILE_WALL && !isCutawayWallTile(tiles, w, h, rx + 3, tzCell)) {
                        braziers.add(BrazierLight((rx + 4.15f) * cs, (tzCell + 0.5f) * cs, rng.nextFloat() * 6.28f, 1f, 0f, 1.68f, true, false))
                    }
                }
            } else {
                tiles[wallY * w + wallX] = TILE_FLOOR
                tiles[(wallY + 1) * w + wallX] = TILE_FLOOR
                tags[wallY * w + wallX] = TAG_PRISON
                tags[(wallY + 1) * w + wallX] = TAG_PRISON

                // Central 3-cell corridor at y = ry+4 .. ry+6
                for (x in rx until rx + bw) {
                    for (y in (ry + 4)..(ry + 6)) {
                        tiles[y * w + x] = TILE_FLOOR
                        tags[y * w + x] = TAG_PRISON
                    }
                }
                for (p in 0 until pairCount) {
                    val cx0 = rx + p * 4 + 1
                    for (x in cx0 until cx0 + 3) {
                        for (y in ry..(ry + 3)) {
                            tiles[y * w + x] = TILE_FLOOR
                            tags[y * w + x] = TAG_PRISON
                        }
                        for (y in (ry + 7)..(ry + 10)) {
                            tiles[y * w + x] = TILE_FLOOR
                            tags[y * w + x] = TAG_PRISON
                        }
                    }
                    obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_CELL_BARS, (cx0 + 0.5f) * cs, (ry + 3.5f) * cs, 0.48f, 0.14f, cfg.generation.wallHeight))
                    obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_CELL_BARS, (cx0 + 2.5f) * cs, (ry + 3.5f) * cs, 0.48f, 0.14f, cfg.generation.wallHeight))
                    obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_CELL_BARS, (cx0 + 0.5f) * cs, (ry + 7.5f) * cs, 0.48f, 0.14f, cfg.generation.wallHeight))
                    obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_CELL_BARS, (cx0 + 2.5f) * cs, (ry + 7.5f) * cs, 0.48f, 0.14f, cfg.generation.wallHeight))

                    if ((p + rng.nextInt(2)) % 2 == 0) {
                        obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_BUNK, (cx0 + 1.5f) * cs, (ry + 0.8f) * cs, 0.88f, 0.46f, 0.72f))
                    } else {
                        props.add(PropSim(nextPropId(), PropKind.CRATE, (cx0 + 1.0f) * cs, (ry + 0.9f) * cs, lootKind = LootKind.GOLD, lootAmount = 6, hp = cfg.loot.crateHp))
                    }
                    if (rng.nextFloat() < 0.6f) {
                        obstacles.add(ObstacleSim(nextObsId(), ObstacleKind.CATACOMB_BUNK, (cx0 + 1.5f) * cs, (ry + 10.2f) * cs, 0.88f, 0.46f, 0.72f))
                    }
                }
                val pStartX = rx + 1
                val pEndX = rx + bw - 1
                for (txCell in pStartX..pEndX step 4) {
                    if (tiles[(ry + 3) * w + txCell] == TILE_WALL && !isCutawayWallTile(tiles, w, h, txCell, ry + 3)) {
                        braziers.add(BrazierLight((txCell + 0.5f) * cs, (ry + 4.15f) * cs, rng.nextFloat() * 6.28f, 0f, 1f, 1.68f, true, false))
                    }
                }
            }

            val roomId = nextRoomId()
            val doorId = nextDoorId()
            val obsId = nextObsId()
            val dWx = if (doorHoriz) (wallX + 1.0f) * cs else (wallX + 0.5f) * cs
            val dWz = if (doorHoriz) (wallY + 0.5f) * cs else (wallY + 1.0f) * cs
            val dHw = if (doorHoriz) 1.0f * cs else 0.16f
            val dHd = if (doorHoriz) 0.16f else 1.0f * cs

            doors.add(
                CatacombDoorData(
                    id = doorId,
                    obstacleId = obsId,
                    kind = CatacombDoorKind.PRISON_BAR_GATE,
                    cellX = wallX,
                    cellY = wallY,
                    widthCells = 2,
                    horizontal = doorHoriz,
                    worldX = dWx,
                    worldZ = dWz,
                    halfW = dHw,
                    halfD = dHd,
                    roomAId = -1,
                    roomBId = roomId
                )
            )
            obstacles.add(
                ObstacleSim(
                    id = obsId,
                    kind = ObstacleKind.CATACOMB_PRISON_GATE,
                    x = dWx,
                    z = dWz,
                    halfW = dHw,
                    halfD = dHd,
                    height = cfg.generation.wallHeight,
                    rotY = 0f,
                    variant = doorId
                )
            )

            val prisonRoom = CatacombRoomData(
                id = roomId,
                type = CatacombRoomType.PRISON,
                cellX = rx,
                cellY = ry,
                widthCells = bw,
                depthCells = bh,
                doorCellX = wallX,
                doorCellY = wallY,
                doorHorizontal = doorHoriz,
                minX = rx * cs,
                maxX = (rx + bw) * cs,
                minY = ry * cs,
                maxY = (ry + bh) * cs,
                variant = pairCount,
                revealed = false,
                fogAlpha = 0.54f,
                partiallyVisibleThroughBars = true
            )
            prisonRoom.doorIds.add(doorId)
            rooms.add(prisonRoom)
            return PrisonBranchInfo(prisonRoom, totalCells)
        }
        return null
    }

    private fun placeCorridorWallTorches(
        w: Int,
        h: Int,
        cs: Float,
        tiles: ByteArray,
        tags: ByteArray,
        braziers: MutableList<BrazierLight>,
        startCx: Int,
        startCy: Int,
        cfg: CatacombDebugConfig,
        rng: Random
    ) {
        val spacing = ((cfg.generation.torchSpacingMinM + cfg.generation.torchSpacingMaxM) * 0.5f).coerceIn(6f, 12f)
        val minSpacingSq = (cfg.generation.torchSpacingMinM - 0.5f).let { it * it }
        // Start room warm torches: mount ONLY on verified full-height (2.5m) north/west walls
        val startCandidates = arrayOf(
            Triple(startCx - 2, startCy - 1, 1f to 0f),
            Triple(startCx - 1, startCy - 2, 0f to 1f),
            Triple(startCx + 1, startCy - 2, 0f to 1f),
            Triple(startCx - 2, startCy + 1, 1f to 0f)
        )
        var startPlaced = 0
        for ((wx, wy, norm) in startCandidates) {
            if (startPlaced >= 2) break
            if (wx !in 0 until w || wy !in 0 until h) continue
            if (tiles[wy * w + wx] != TILE_WALL || isCutawayWallTile(tiles, w, h, wx, wy)) continue
            val fx = wx + norm.first.toInt()
            val fy = wy + norm.second.toInt()
            if (fx !in 0 until w || fy !in 0 until h || tiles[fy * w + fx] != TILE_FLOOR) continue
            val tx = (fx + 0.5f - norm.first * 0.38f) * cs
            val tz = (fy + 0.5f - norm.second * 0.38f) * cs
            braziers.add(BrazierLight(tx, tz, rng.nextFloat() * 6.28f, norm.first, norm.second, 1.66f, true, false))
            startPlaced++
        }

        var stepAccum = 0
        for (y in 3 until h - 3 step 2) {
            for (x in 3 until w - 3 step 2) {
                if (tags[y * w + x] != TAG_CORRIDOR) continue
                stepAccum++
                if (stepAccum % 3 != 0) continue
                // Mount ONLY on full-height (2.5m) north/west walls so torches never float above 1.0m cutaway walls
                val candidates = arrayOf(
                    Triple(x, y - 1, 0f to 1f),
                    Triple(x - 1, y, 1f to 0f)
                )
                for ((wx, wy, norm) in candidates) {
                    if (tiles[wy * w + wx] != TILE_WALL || isCutawayWallTile(tiles, w, h, wx, wy)) continue
                    val tx = (x + 0.5f - norm.first * 0.38f) * cs
                    val tz = (y + 0.5f - norm.second * 0.38f) * cs
                    var tooClose = false
                    for (b in braziers) {
                        val dx = b.x - tx
                        val dz = b.z - tz
                        if (dx * dx + dz * dz < minSpacingSq) {
                            tooClose = true
                            break
                        }
                    }
                    if (!tooClose) {
                        braziers.add(BrazierLight(tx, tz, rng.nextFloat() * 6.28f, norm.first, norm.second, 1.68f, true, false))
                        break
                    }
                }
            }
        }
    }

    /** Matches DungeonFloor.isCutawayWall(): true when a wall is rendered at 1.0m height. */
    private fun isCutawayWallTile(tiles: ByteArray, w: Int, h: Int, tx: Int, tz: Int): Boolean {
        fun walk(x: Int, z: Int): Boolean = x in 0 until w && z in 0 until h && tiles[z * w + x] == TILE_FLOOR
        return walk(tx - 1, tz) || walk(tx, tz - 1) || walk(tx - 1, tz - 1)
    }

    private fun bfsTileDistances(tiles: ByteArray, w: Int, h: Int, sx: Int, sy: Int): IntArray {
        val dist = IntArray(w * h) { -1 }
        if (sx !in 0 until w || sy !in 0 until h || tiles[sy * w + sx] != TILE_FLOOR) return dist
        val q = IntArray(w * h)
        var head = 0
        var tail = 0
        val startIdx = sy * w + sx
        dist[startIdx] = 0
        q[tail++] = startIdx
        val dxs = intArrayOf(1, -1, 0, 0)
        val dys = intArrayOf(0, 0, 1, -1)
        while (head < tail) {
            val cur = q[head++]
            val cx = cur % w
            val cy = cur / w
            val nextD = dist[cur] + 1
            for (d in 0..3) {
                val nx = cx + dxs[d]
                val ny = cy + dys[d]
                if (nx !in 0 until w || ny !in 0 until h) continue
                val nIdx = ny * w + nx
                if (dist[nIdx] < 0 && tiles[nIdx] == TILE_FLOOR) {
                    dist[nIdx] = nextD
                    q[tail++] = nIdx
                }
            }
        }
        return dist
    }

    fun validateCatacomb(
        floor: DungeonFloor,
        generationMs: Long = 0L,
        cfg: CatacombDebugConfig = CATACOMB_DEFAULT_CONFIG
    ): CatacombValidationReport {
        val errors = mutableListOf<String>()
        val cat = floor.catacomb
        if (cat == null) {
            return CatacombValidationReport(false, generationMs, floor.generationId, 0, 0, floor.enemies.size, listOf("Missing CatacombData"))
        }

        val w = cat.gridWidth
        val h = cat.gridHeight
        val startCx = floor(cat.startX / cat.cellSize).toInt().coerceIn(0, w - 1)
        val startCz = floor(cat.startZ / cat.cellSize).toInt().coerceIn(0, h - 1)
        if (startCz <= h / 2) {
            errors.add("Start position z=$startCz is not in lower half of map")
        }

        // Room count & overlap checks
        val offices = cat.rooms.filter { it.type == CatacombRoomType.OFFICER_OFFICE }
        val prisons = cat.rooms.filter { it.type == CatacombRoomType.PRISON }
        val greatHalls = cat.rooms.filter { it.type == CatacombRoomType.GREAT_HALL }
        val storages = cat.rooms.filter { it.type == CatacombRoomType.STORAGE }
        val rubbles = cat.rooms.filter { it.type == CatacombRoomType.RUBBLE }
        val latrines = cat.rooms.filter { it.type == CatacombRoomType.LATRINE }
        val exitDoors = cat.doors.filter { it.kind == CatacombDoorKind.EXIT_KEY_LOCKED }
        val officerSafes = floor.obstacles.filter { it.kind == ObstacleKind.CATACOMB_SAFE && it.variant == 1 }

        if (offices.size != 1) errors.add("Expected 1 Officer Office, found ${offices.size}")
        if (officerSafes.size != 1) errors.add("Expected 1 Officer Safe, found ${officerSafes.size}")
        if (exitDoors.size != 1) errors.add("Expected 1 Exit Door, found ${exitDoors.size}")
        if (prisons.size != 1) errors.add("Expected 1 Prison, found ${prisons.size}")
        if (greatHalls.size !in cfg.rooms.greatHallMin..cfg.rooms.greatHallMax) errors.add("Great Halls out of range: ${greatHalls.size}")
        if (storages.size !in cfg.rooms.storageMin..cfg.rooms.storageMax) errors.add("Storages out of range: ${storages.size}")
        if (rubbles.size !in cfg.rooms.rubbleMin..cfg.rooms.rubbleMax) errors.add("Rubbles out of range: ${rubbles.size}")
        if (latrines.size !in cfg.rooms.latrineMin..cfg.rooms.latrineMax) errors.add("Latrines out of range: ${latrines.size}")

        // Verify non-overlapping rooms (minimum 1 wall cell gap between distinct attached rooms)
        val checkRooms = cat.rooms.filter { it.type != CatacombRoomType.START && it.type != CatacombRoomType.EXIT_ALCOVE }
        for (i in checkRooms.indices) {
            for (j in i + 1 until checkRooms.size) {
                val a = checkRooms[i]
                val b = checkRooms[j]
                val overlapX = a.cellX <= b.cellX + b.widthCells && a.cellX + a.widthCells >= b.cellX
                val overlapY = a.cellY <= b.cellY + b.depthCells && a.cellY + a.depthCells >= b.cellY
                if (overlapX && overlapY) {
                    errors.add("Rooms overlap/lack wall separation: ${a.type} & ${b.type}")
                }
            }
        }

        // Verify doors open between floor cells (not into a solid wall!)
        for (d in cat.doors) {
            val f1x: Int; val f1y: Int; val f2x: Int; val f2y: Int
            if (d.horizontal) {
                f1x = d.cellX; f1y = d.cellY - 1
                f2x = d.cellX; f2y = d.cellY + 1
            } else {
                f1x = d.cellX - 1; f1y = d.cellY
                f2x = d.cellX + 1; f2y = d.cellY
            }
            if (!floor.isWalkable(d.cellX, d.cellY) || !floor.isWalkable(f1x, f1y) || !floor.isWalkable(f2x, f2y)) {
                errors.add("Door ${d.id} (${d.kind}) leads into a wall at (${d.cellX},${d.cellY})")
            }
        }

        // BFS from Start WITHOUT passing through Exit Door (ensures Office & Key and all rooms are reachable before Exit!)
        val exitDoor = exitDoors.firstOrNull()
        val blockedExitCells = HashSet<Int>(4)
        if (exitDoor != null) {
            blockedExitCells.add(exitDoor.cellY * w + exitDoor.cellX)
            if (exitDoor.horizontal) {
                blockedExitCells.add(exitDoor.cellY * w + (exitDoor.cellX + 1))
            } else {
                blockedExitCells.add((exitDoor.cellY + 1) * w + exitDoor.cellX)
            }
        }
        val visited = BooleanArray(w * h)
        val q = IntArray(w * h)
        var head = 0
        var tail = 0
        if (floor.isWalkable(startCx, startCz)) {
            val sIdx = startCz * w + startCx
            visited[sIdx] = true
            q[tail++] = sIdx
        }
        val dxs = intArrayOf(1, -1, 0, 0)
        val dys = intArrayOf(0, 0, 1, -1)
        while (head < tail) {
            val cur = q[head++]
            val cx = cur % w
            val cy = cur / w
            for (dir in 0..3) {
                val nx = cx + dxs[dir]
                val ny = cy + dys[dir]
                if (nx !in 0 until w || ny !in 0 until h) continue
                val nIdx = ny * w + nx
                if (!visited[nIdx] && nIdx !in blockedExitCells && floor.tiles[nIdx] == TILE_FLOOR) {
                    visited[nIdx] = true
                    q[tail++] = nIdx
                }
            }
        }

        for (r in cat.rooms) {
            if (r.type == CatacombRoomType.EXIT_ALCOVE) continue
            val rcx = r.cellX + r.widthCells / 2
            val rcy = r.cellY + r.depthCells / 2
            if (!visited[rcy * w + rcx]) {
                errors.add("Room ${r.type} (${r.id}) unreachable from Start without Exit Door")
            }
            val blocked = CatacombRooms.findUnreachableInteractableOrExit(r, floor.tiles, w, h, floor.obstacles, floor.props)
            if (blocked != null) {
                errors.add("Room ${r.type} (${r.id}) fails >=1.5m access clearance near (${blocked.first},${blocked.second})")
            }
        }

        if (generationMs > 2000L) {
            errors.add("Generation took ${generationMs}ms (> 2000ms limit)")
        }

        val prisonCells = prisons.firstOrNull()?.variant?.times(2) ?: 0
        val totalEnemies = floor.enemies.size + floor.groupSpawns.sumOf { it.aliveCount() }
        return CatacombValidationReport(
            ok = errors.isEmpty(),
            generationMs = generationMs,
            resolvedSeed = cat.seed,
            roomCount = cat.rooms.size,
            prisonCellsCount = prisonCells,
            enemyCount = totalEnemies,
            errors = errors
        )
    }
}
