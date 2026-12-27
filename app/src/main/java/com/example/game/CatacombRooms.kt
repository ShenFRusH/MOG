package com.example.game

import com.example.model.EnemyKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Room layout templates (3+ variants per room type) and 1.5m walkable-clearance
 * verification for Level 2 "Катакомбы".
 *
 * All coordinates are pure-simulation X/Z meters (Y-up = 0).
 */
object CatacombRooms {

    private const val ACCESS_CLEARANCE_RADIUS = 0.72f // ~1.44-1.50m unobstructed corridor width
    private const val STAND_CLEAR_RADIUS = 0.44f

    fun populateRoom(
        room: CatacombRoomData,
        tiles: ByteArray,
        gridW: Int,
        gridH: Int,
        obstacles: MutableList<ObstacleSim>,
        props: MutableList<PropSim>,
        braziers: MutableList<BrazierLight>,
        nextObstacleId: () -> Int,
        nextPropId: () -> Int,
        cfg: CatacombDebugConfig,
        rng: Random
    ) {
        val roomObsStart = obstacles.size
        val roomPropStart = props.size

        when (room.type) {
            CatacombRoomType.STORAGE -> populateStorage(
                room, tiles, gridW, gridH, obstacles, props, braziers, nextObstacleId, nextPropId, cfg, rng
            )
            CatacombRoomType.RUBBLE -> populateRubble(
                room, tiles, gridW, gridH, obstacles, props, braziers, nextObstacleId, nextPropId, cfg, rng
            )
            CatacombRoomType.LATRINE -> populateLatrine(
                room, obstacles, nextObstacleId, rng
            )
            CatacombRoomType.GREAT_HALL -> populateGreatHall(
                room, tiles, gridW, gridH, obstacles, props, braziers, nextObstacleId, nextPropId, cfg, rng
            )
            CatacombRoomType.OFFICER_OFFICE -> populateOfficerOffice(
                room, tiles, gridW, gridH, obstacles, braziers, nextObstacleId, rng
            )
            CatacombRoomType.PRISON,
            CatacombRoomType.START,
            CatacombRoomType.EXIT_ALCOVE -> Unit
        }

        // Enforce 1.5m walkable clearance from room doorway to every interactable & internal exit
        pruneBlockingOptionalDecor(
            room = room,
            tiles = tiles,
            gridW = gridW,
            gridH = gridH,
            obstacles = obstacles,
            props = props,
            roomObsStart = roomObsStart,
            roomPropStart = roomPropStart
        )
    }

    private fun roomDoorWorldCenter(room: CatacombRoomData): Pair<Float, Float> {
        return if (room.doorHorizontal) {
            (room.doorCellX + 1.0f) to (room.doorCellY + 0.5f)
        } else {
            (room.doorCellX + 0.5f) to (room.doorCellY + 1.0f)
        }
    }

    private fun isNearAnyDoor(room: CatacombRoomData, wx: Float, wz: Float, keepClearM: Float = 2.1f): Boolean {
        val (dx, dz) = roomDoorWorldCenter(room)
        if (hypot(wx - dx, wz - dz) < keepClearM) return true
        // For Great Halls, also keep all perimeter corridor mouths clear
        if (room.type == CatacombRoomType.GREAT_HALL) {
            val edgeDist = minOf(
                abs(wx - room.minX),
                abs(room.maxX - wx),
                abs(wz - room.minY),
                abs(room.maxY - wz)
            )
            if (edgeDist < 1.85f) return true
        }
        return false
    }

    private fun tryAddObstacle(
        room: CatacombRoomData,
        obstacles: MutableList<ObstacleSim>,
        props: MutableList<PropSim>,
        id: Int,
        kind: ObstacleKind,
        x: Float,
        z: Float,
        halfW: Float,
        halfD: Float,
        height: Float,
        rotY: Float = 0f,
        hp: Float = ObstacleSim.defaultHpForKind(kind),
        variant: Int = 0,
        marginFromWall: Float = 0.08f
    ): ObstacleSim? {
        val c = abs(cos(rotY))
        val s = abs(sin(rotY))
        val extX = halfW * c + halfD * s
        val extZ = halfW * s + halfD * c
        if (x - extX < room.minX + marginFromWall || x + extX > room.maxX - marginFromWall) return null
        if (z - extZ < room.minY + marginFromWall || z + extZ > room.maxY - marginFromWall) return null
        if (isNearAnyDoor(room, x, z, 2.0f)) return null

        for (i in obstacles.indices) {
            val o = obstacles[i]
            if (o.overlapsCircle(x, z, maxOf(extX, extZ) * 0.65f + 0.12f)) {
                val oExt = o.boundingHalfExtents()
                if (abs(o.x - x) < oExt.first + extX + 0.18f &&
                    abs(o.z - z) < oExt.second + extZ + 0.18f
                ) {
                    return null
                }
            }
        }
        for (i in props.indices) {
            val p = props[i]
            if (abs(p.x - x) < extX + 0.55f && abs(p.z - z) < extZ + 0.55f) return null
        }

        val obs = ObstacleSim(
            id = id,
            kind = kind,
            x = x,
            z = z,
            halfW = halfW,
            halfD = halfD,
            height = height,
            rotY = rotY,
            hp = hp,
            variant = variant
        )
        obstacles.add(obs)
        return obs
    }

    private fun tryAddCrate(
        room: CatacombRoomData,
        obstacles: MutableList<ObstacleSim>,
        props: MutableList<PropSim>,
        id: Int,
        x: Float,
        z: Float,
        cfg: CatacombDebugConfig,
        rng: Random
    ): PropSim? {
        val r = 0.45f
        if (x - r < room.minX + 0.12f || x + r > room.maxX - 0.12f) return null
        if (z - r < room.minY + 0.12f || z + r > room.maxY - 0.12f) return null
        if (isNearAnyDoor(room, x, z, 2.1f)) return null

        for (i in obstacles.indices) {
            if (obstacles[i].overlapsCircle(x, z, r + 0.25f)) return null
        }
        for (i in props.indices) {
            val p = props[i]
            if (hypot(p.x - x, p.z - z) < 1.05f) return null
        }

        val roll = rng.nextFloat()
        val lKind: LootKind? = when {
            roll < 0.20f -> LootKind.GOLD
            roll < 0.34f -> LootKind.BANDAGE
            roll < 0.44f -> LootKind.IRON
            else -> null
        }
        val p = PropSim(
            id = id,
            kind = PropKind.CRATE,
            x = x,
            z = z,
            rotY = rng.nextInt(4) * 90f + rng.nextFloat() * 14f - 7f,
            lootKind = lKind,
            lootAmount = if (lKind == LootKind.GOLD) rng.nextInt(4, 11) else 1,
            hp = cfg.loot.crateHp
        )
        props.add(p)
        return p
    }

    // =========================================================================
    // 1. STORAGE (8x8 .. 10x10) - 3 distinct variants
    // =========================================================================
    private fun isFullHeightWall(tiles: ByteArray, w: Int, h: Int, tx: Int, tz: Int): Boolean {
        if (tx !in 0 until w || tz !in 0 until h) return false
        if (tiles[tz * w + tx] != TILE_WALL) return false
        fun walk(x: Int, z: Int): Boolean = x in 0 until w && z in 0 until h && tiles[z * w + x] != TILE_WALL
        // Matches DungeonFloor.isCutawayWall(): exclude walls lowered to 1.0m
        return !(walk(tx - 1, tz) || walk(tx, tz - 1) || walk(tx - 1, tz - 1))
    }

    /** Places a wall torch on the first verified full-height (2.5m) west/north wall segment in [room]. */
    private fun tryAddRoomWallTorch(
        room: CatacombRoomData,
        tiles: ByteArray,
        gridW: Int,
        gridH: Int,
        braziers: MutableList<BrazierLight>,
        mountY: Float,
        rng: Random,
        preferNorth: Boolean = false
    ) {
        val westX = room.cellX - 1
        val northY = room.cellY - 1
        val midY = room.cellY + room.depthCells / 2
        val midX = room.cellX + room.widthCells / 2
        val westOrder = intArrayOf(midY, room.cellY + 1, room.cellY + room.depthCells - 2)
        val northOrder = intArrayOf(midX, room.cellX + 1, room.cellX + room.widthCells - 2)
        fun tryNorth(): Boolean {
            if (northY !in 0 until gridH) return false
            for (tx in northOrder) {
                if (tx in room.cellX until (room.cellX + room.widthCells) &&
                    isFullHeightWall(tiles, gridW, gridH, tx, northY)
                ) {
                    braziers.add(BrazierLight(tx + 0.5f, room.minY + 0.22f, rng.nextFloat() * 6.28f, 0f, 1f, mountY, true, false))
                    return true
                }
            }
            return false
        }
        fun tryWest(): Boolean {
            if (westX !in 0 until gridW) return false
            for (ty in westOrder) {
                if (ty in room.cellY until (room.cellY + room.depthCells) &&
                    isFullHeightWall(tiles, gridW, gridH, westX, ty)
                ) {
                    braziers.add(BrazierLight(room.minX + 0.22f, ty + 0.5f, rng.nextFloat() * 6.28f, 1f, 0f, mountY, true, false))
                    return true
                }
            }
            return false
        }
        if (preferNorth) {
            if (!tryNorth()) tryWest()
        } else {
            if (!tryWest()) tryNorth()
        }
    }

    private fun populateStorage(
        room: CatacombRoomData,
        tiles: ByteArray,
        gridW: Int,
        gridH: Int,
        obstacles: MutableList<ObstacleSim>,
        props: MutableList<PropSim>,
        braziers: MutableList<BrazierLight>,
        nextObstacleId: () -> Int,
        nextPropId: () -> Int,
        cfg: CatacombDebugConfig,
        rng: Random
    ) {
        val cx = (room.minX + room.maxX) * 0.5f
        val cz = (room.minY + room.maxY) * 0.5f
        val doorNorth = room.doorCellY < room.cellY
        val doorSouth = room.doorCellY >= room.cellY + room.depthCells
        val doorWest = room.doorCellX < room.cellX

        // Determine far wall opposite door for Safe + Wardrobe
        val farX = when {
            doorWest -> room.maxX - 0.55f
            !doorNorth && !doorSouth -> room.minX + 0.55f
            else -> cx
        }
        val farZ = when {
            doorNorth -> room.maxY - 0.55f
            doorSouth -> room.minY + 0.55f
            else -> cz
        }

        if (room.hasSafe) {
            val sx = if (doorNorth || doorSouth) cx else farX
            val sz = if (doorNorth || doorSouth) farZ else cz
            val rot = when {
                doorNorth -> PI.toFloat()
                doorSouth -> 0f
                doorWest -> -PI.toFloat() * 0.5f
                else -> PI.toFloat() * 0.5f
            }
            tryAddObstacle(
                room, obstacles, props, nextObstacleId(),
                ObstacleKind.CATACOMB_SAFE, sx, sz, 0.44f, 0.40f, 1.05f, rotY = rot, variant = 0
            )
        }

        // Wardrobe along an accessible side wall
        val wardX = if (doorNorth || doorSouth) room.minX + 0.44f else cx
        val wardZ = if (doorNorth || doorSouth) cz else room.minY + 0.44f
        val wardRot = if (doorNorth || doorSouth) PI.toFloat() * 0.5f else 0f
        tryAddObstacle(
            room, obstacles, props, nextObstacleId(),
            ObstacleKind.CATACOMB_WARDROBE, wardX, wardZ, 0.62f, 0.34f, 2.05f, rotY = wardRot
        )

        when (room.variant % 3) {
            0 -> {
                // Parallel shelf rows with wide 2.4m central aisle
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, cx - 2.15f, cz - 1.0f, 0.34f, 0.95f, 2.15f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, cx + 2.15f, cz - 1.0f, 0.34f, 0.95f, 2.15f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, cx + 2.15f, cz + 1.5f, 0.34f, 0.95f, 2.15f)
                tryAddCrate(room, obstacles, props, nextPropId(), cx - 1.4f, cz + 1.6f, cfg, rng)
                tryAddCrate(room, obstacles, props, nextPropId(), cx + 0.8f, cz + 1.8f, cfg, rng)
                tryAddCrate(room, obstacles, props, nextPropId(), room.maxX - 1.2f, room.minY + 1.2f, cfg, rng)
            }
            1 -> {
                // Perimeter shelves + central crate cluster
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, room.maxX - 0.52f, cz - 1.4f, 0.34f, 0.95f, 2.15f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, room.maxX - 0.52f, cz + 1.4f, 0.34f, 0.95f, 2.15f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, cx, room.minY + 0.52f, 0.95f, 0.34f, 2.15f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, cx, room.maxY - 0.52f, 0.95f, 0.34f, 2.15f)
                tryAddCrate(room, obstacles, props, nextPropId(), cx - 0.55f, cz - 0.45f, cfg, rng)
                tryAddCrate(room, obstacles, props, nextPropId(), cx + 0.65f, cz + 0.45f, cfg, rng)
                tryAddCrate(room, obstacles, props, nextPropId(), cx - 0.55f, cz + 0.65f, cfg, rng)
            }
            else -> {
                // L-shaped warehouse aisle with second wardrobe
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, cx - 1.6f, cz, 0.34f, 1.05f, 2.15f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_SHELF, cx + 1.6f, cz, 0.34f, 1.05f, 2.15f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WARDROBE, room.maxX - 0.46f, cz, 0.62f, 0.34f, 2.05f, rotY = -PI.toFloat() * 0.5f)
                tryAddCrate(room, obstacles, props, nextPropId(), room.minX + 1.2f, room.maxY - 1.2f, cfg, rng)
                tryAddCrate(room, obstacles, props, nextPropId(), room.maxX - 1.3f, room.maxY - 1.2f, cfg, rng)
            }
        }

        // Single warm torch mounted only on a full-height (2.5m) solid room wall
        tryAddRoomWallTorch(room, tiles, gridW, gridH, braziers, 1.66f, rng, preferNorth = false)
    }

    // =========================================================================
    // 2. RUBBLE (6x6 .. 9x9) - 3 variants
    // =========================================================================
    private fun populateRubble(
        room: CatacombRoomData,
        tiles: ByteArray,
        gridW: Int,
        gridH: Int,
        obstacles: MutableList<ObstacleSim>,
        props: MutableList<PropSim>,
        braziers: MutableList<BrazierLight>,
        nextObstacleId: () -> Int,
        nextPropId: () -> Int,
        cfg: CatacombDebugConfig,
        rng: Random
    ) {
        val cx = (room.minX + room.maxX) * 0.5f
        val cz = (room.minY + room.maxY) * 0.5f
        when (room.variant % 3) {
            0 -> {
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_RUBBLE_DEBRIS, cx - 1.6f, cz - 1.3f, 0.68f, 0.62f, 0.68f, rotY = 0.3f, variant = 0)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_RUBBLE_DEBRIS, cx + 1.7f, cz + 1.2f, 0.72f, 0.58f, 0.72f, rotY = -0.4f, variant = 1)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_RUBBLE_DEBRIS, room.maxX - 1.1f, room.minY + 1.1f, 0.60f, 0.56f, 0.55f, rotY = 0.7f, variant = 2)
            }
            1 -> {
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_RUBBLE_DEBRIS, cx, cz + 0.4f, 0.78f, 0.65f, 0.76f, rotY = 0.15f, variant = 1)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_RUBBLE_DEBRIS, room.minX + 1.1f, room.minY + 1.1f, 0.58f, 0.58f, 0.54f, rotY = -0.5f, variant = 0)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_RUBBLE_DEBRIS, room.maxX - 1.1f, room.maxY - 1.1f, 0.56f, 0.62f, 0.60f, rotY = 0.9f, variant = 2)
                tryAddCrate(room, obstacles, props, nextPropId(), cx - 1.5f, cz + 1.5f, cfg, rng)
            }
            else -> {
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_RUBBLE_DEBRIS, cx - 1.2f, cz, 0.64f, 0.64f, 0.66f, rotY = 0.5f, variant = 2)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_RUBBLE_DEBRIS, cx + 1.3f, cz - 1.2f, 0.60f, 0.56f, 0.58f, rotY = -0.3f, variant = 0)
                tryAddCrate(room, obstacles, props, nextPropId(), cx + 1.3f, cz + 1.4f, cfg, rng)
            }
        }
        if (rng.nextFloat() < 0.45f) {
            tryAddRoomWallTorch(room, tiles, gridW, gridH, braziers, 1.62f, rng, preferNorth = true)
        }
    }

    // =========================================================================
    // 3. LATRINE (3x4 .. 4x5) - 3 variants with guaranteed >=1.5m entrance clearance
    // =========================================================================
    private fun populateLatrine(
        room: CatacombRoomData,
        obstacles: MutableList<ObstacleSim>,
        nextObstacleId: () -> Int,
        rng: Random
    ) {
        val dummyProps = mutableListOf<PropSim>()
        val doorNorth = room.doorCellY < room.cellY
        val doorSouth = room.doorCellY >= room.cellY + room.depthCells
        val doorWest = room.doorCellX < room.cellX

        // Place latrine stalls neatly against the far wall opposite the doorway
        when (room.variant % 3) {
            0 -> {
                if (doorNorth) {
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, room.minX + 0.65f, room.maxY - 0.55f, 0.42f, 0.40f, 1.22f, rotY = PI.toFloat())
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, room.maxX - 0.65f, room.maxY - 0.55f, 0.42f, 0.40f, 1.22f, rotY = PI.toFloat())
                } else if (doorSouth) {
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, room.minX + 0.65f, room.minY + 0.55f, 0.42f, 0.40f, 1.22f)
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, room.maxX - 0.65f, room.minY + 0.55f, 0.42f, 0.40f, 1.22f)
                } else if (doorWest) {
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, room.maxX - 0.55f, room.minY + 0.65f, 0.42f, 0.40f, 1.22f, rotY = -PI.toFloat() * 0.5f)
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, room.maxX - 0.55f, room.maxY - 0.65f, 0.42f, 0.40f, 1.22f, rotY = -PI.toFloat() * 0.5f)
                } else {
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, room.minX + 0.55f, room.minY + 0.65f, 0.42f, 0.40f, 1.22f, rotY = PI.toFloat() * 0.5f)
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, room.minX + 0.55f, room.maxY - 0.65f, 0.42f, 0.40f, 1.22f, rotY = PI.toFloat() * 0.5f)
                }
            }
            1 -> {
                val tx = (room.minX + room.maxX) * 0.5f
                val tz = when {
                    doorNorth -> room.maxY - 0.58f
                    doorSouth -> room.minY + 0.58f
                    else -> (room.minY + room.maxY) * 0.5f
                }
                val bx = when {
                    doorWest -> room.maxX - 0.58f
                    !doorNorth && !doorSouth -> room.minX + 0.58f
                    else -> tx
                }
                tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, bx, tz, 0.48f, 0.42f, 1.26f)
            }
            else -> {
                val cX = (room.minX + room.maxX) * 0.5f
                val cZ = (room.minY + room.maxY) * 0.5f
                val px = if (doorWest) room.maxX - 0.55f else if (!doorNorth && !doorSouth) room.minX + 0.55f else cX - 0.55f
                val pz = if (doorNorth) room.maxY - 0.55f else if (doorSouth) room.minY + 0.55f else cZ - 0.55f
                tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, px, pz, 0.42f, 0.40f, 1.22f, variant = 1)
                if (room.widthCells >= 4 || room.depthCells >= 4) {
                    val px2 = if (doorNorth || doorSouth) cX + 0.55f else px
                    val pz2 = if (doorNorth || doorSouth) pz else cZ + 0.55f
                    tryAddObstacle(room, obstacles, dummyProps, nextObstacleId(), ObstacleKind.CATACOMB_LATRINE, px2, pz2, 0.42f, 0.40f, 1.22f, variant = 2)
                }
            }
        }
    }

    // =========================================================================
    // 4. GREAT HALL (14x14 .. 18x16) - 3 variants
    // =========================================================================
    private fun populateGreatHall(
        room: CatacombRoomData,
        tiles: ByteArray,
        gridW: Int,
        gridH: Int,
        obstacles: MutableList<ObstacleSim>,
        props: MutableList<PropSim>,
        braziers: MutableList<BrazierLight>,
        nextObstacleId: () -> Int,
        nextPropId: () -> Int,
        cfg: CatacombDebugConfig,
        rng: Random
    ) {
        val cx = (room.minX + room.maxX) * 0.5f
        val cz = (room.minY + room.maxY) * 0.5f
        val pxOff = (room.widthCells * 0.27f).coerceIn(3.4f, 4.6f)
        val pzOff = (room.depthCells * 0.27f).coerceIn(3.2f, 4.4f)

        // 4 monumental stone pillars around center nave (always leave wide >=3m center & side aisles)
        val pillarCoords = arrayOf(
            (cx - pxOff) to (cz - pzOff),
            (cx + pxOff) to (cz - pzOff),
            (cx - pxOff) to (cz + pzOff),
            (cx + pxOff) to (cz + pzOff)
        )
        for ((px, pz) in pillarCoords) {
            tryAddObstacle(
                room, obstacles, props, nextObstacleId(),
                ObstacleKind.CATACOMB_PILLAR, px, pz, 0.48f, 0.48f, cfg.generation.wallHeight
            )
            // Wall-mounted sconce torch on full-height pillar face (offset slightly past SDF core)
            val nx = if (px < cx) 1f else -1f
            val pillarTorchOffset = cfg.lighting.pillarTorchOffsetM.coerceIn(0.46f, 0.72f)
            braziers.add(
                BrazierLight(
                    x = px + nx * pillarTorchOffset,
                    z = pz,
                    phase = rng.nextFloat() * 6.28f,
                    wallNormalX = nx,
                    wallNormalZ = 0f,
                    mountY = 1.72f,
                    lit = true,
                    isFreeStanding = false
                )
            )
        }

        // Corner/side bunks (indestructible), wardrobes, weapon racks, breakable barricades & training dummies
        when (room.variant % 3) {
            0 -> {
                // Garrison barracks layout: bunks on west corners, weapon racks + dummies on east, central barricades
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BUNK, room.minX + 1.3f, room.minY + 1.1f, 0.92f, 0.48f, 0.72f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BUNK, room.minX + 1.3f, room.maxY - 1.1f, 0.92f, 0.48f, 0.72f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WARDROBE, room.minX + 0.52f, cz, 0.34f, 0.62f, 2.05f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WEAPON_RACK, room.maxX - 0.52f, cz - 1.8f, 0.28f, 0.72f, 1.75f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WEAPON_RACK, room.maxX - 0.52f, cz + 1.8f, 0.28f, 0.72f, 1.75f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_DUMMY, cx + 2.1f, cz - 1.4f, 0.36f, 0.36f, 1.65f, hp = cfg.loot.dummyHp)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_DUMMY, cx + 2.1f, cz + 1.4f, 0.36f, 0.36f, 1.65f, hp = cfg.loot.dummyHp)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BARRICADE, cx - 1.2f, cz - 0.5f, 0.92f, 0.26f, 1.15f, hp = cfg.loot.barricadeHp)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BARRICADE, cx - 1.2f, cz + 1.6f, 0.92f, 0.26f, 1.15f, hp = cfg.loot.barricadeHp)
            }
            1 -> {
                // Fortified watch-hall: crossed defensive barricades + sparring dummies + racks
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BARRICADE, cx, cz - 2.0f, 0.92f, 0.26f, 1.15f, hp = cfg.loot.barricadeHp)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BARRICADE, cx, cz + 2.0f, 0.92f, 0.26f, 1.15f, hp = cfg.loot.barricadeHp)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WEAPON_RACK, cx - 2.2f, room.minY + 0.52f, 0.72f, 0.28f, 1.75f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WARDROBE, cx + 2.2f, room.minY + 0.52f, 0.62f, 0.34f, 2.05f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BUNK, room.maxX - 1.3f, room.minY + 1.2f, 0.92f, 0.48f, 0.72f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BUNK, room.maxX - 1.3f, room.maxY - 1.2f, 0.92f, 0.48f, 0.72f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_DUMMY, cx - 1.8f, cz, 0.36f, 0.36f, 1.65f, hp = cfg.loot.dummyHp)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_DUMMY, cx + 1.8f, cz, 0.36f, 0.36f, 1.65f, hp = cfg.loot.dummyHp)
            }
            else -> {
                // Dormitory & Armory hall
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BUNK, room.minX + 1.4f, cz - 1.8f, 0.92f, 0.48f, 0.72f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BUNK, room.minX + 1.4f, cz + 1.8f, 0.92f, 0.48f, 0.72f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WARDROBE, room.maxX - 0.52f, room.maxY - 1.8f, 0.34f, 0.62f, 2.05f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WEAPON_RACK, cx - 1.8f, room.maxY - 0.52f, 0.72f, 0.28f, 1.75f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_WEAPON_RACK, cx + 1.8f, room.maxY - 0.52f, 0.72f, 0.28f, 1.75f)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_BARRICADE, cx + 1.6f, cz - 1.5f, 0.26f, 0.92f, 1.15f, hp = cfg.loot.barricadeHp)
                tryAddObstacle(room, obstacles, props, nextObstacleId(), ObstacleKind.CATACOMB_DUMMY, cx, cz + 0.5f, 0.36f, 0.36f, 1.65f, hp = cfg.loot.dummyHp)
            }
        }

        // Crates scattered around pillars / side nooks
        tryAddCrate(room, obstacles, props, nextPropId(), cx - pxOff - 1.2f, cz, cfg, rng)
        tryAddCrate(room, obstacles, props, nextPropId(), cx + pxOff + 1.2f, cz, cfg, rng)
        tryAddCrate(room, obstacles, props, nextPropId(), cx, cz - pzOff - 1.1f, cfg, rng)
        tryAddCrate(room, obstacles, props, nextPropId(), cx, cz + pzOff + 1.1f, cfg, rng)

        // Ensure extra Great Hall wall torch only on a verified full-height (2.5m) wall
        tryAddRoomWallTorch(room, tiles, gridW, gridH, braziers, 1.72f, rng, preferNorth = true)
    }

    // =========================================================================
    // 5. OFFICER'S OFFICE (6x6 .. 7x7) - 3 variants, ALWAYS Safe + Wardrobe + Desk + Chair
    // =========================================================================
    private fun populateOfficerOffice(
        room: CatacombRoomData,
        tiles: ByteArray,
        gridW: Int,
        gridH: Int,
        obstacles: MutableList<ObstacleSim>,
        braziers: MutableList<BrazierLight>,
        nextObstacleId: () -> Int,
        rng: Random
    ) {
        val dummyProps = mutableListOf<PropSim>()
        val cx = (room.minX + room.maxX) * 0.5f
        val cz = (room.minY + room.maxY) * 0.5f
        val doorNorth = room.doorCellY < room.cellY
        val doorSouth = room.doorCellY >= room.cellY + room.depthCells
        val doorWest = room.doorCellX < room.cellX

        // Determine far corner / back side away from doorway
        val backX = when {
            doorWest -> room.maxX - 1.55f
            !doorNorth && !doorSouth -> room.minX + 1.55f
            else -> cx
        }
        val backZ = when {
            doorNorth -> room.maxY - 1.55f
            doorSouth -> room.minY + 1.55f
            else -> cz
        }

        // 1. Desk & Chair (indestructible)
        val deskRot = if (doorNorth || doorSouth) 0f else PI.toFloat() * 0.5f
        val deskHw = if (deskRot == 0f) 0.85f else 0.44f
        val deskHd = if (deskRot == 0f) 0.44f else 0.85f
        tryAddObstacle(
            room, obstacles, dummyProps, nextObstacleId(),
            ObstacleKind.CATACOMB_DESK, backX, backZ, deskHw, deskHd, 0.82f
        )

        val chairX = when {
            doorWest -> backX + 0.72f
            !doorNorth && !doorSouth -> backX - 0.72f
            else -> backX
        }
        val chairZ = when {
            doorNorth -> backZ + 0.72f
            doorSouth -> backZ - 0.72f
            else -> backZ
        }
        tryAddObstacle(
            room, obstacles, dummyProps, nextObstacleId(),
            ObstacleKind.CATACOMB_CHAIR, chairX, chairZ, 0.28f, 0.28f, 0.92f
        )

        // 2. Officer Safe (variant = 1 -> ALWAYS drops Officer Key + next-tier gear!)
        val safeX: Float
        val safeZ: Float
        val safeRot: Float
        when (room.variant % 3) {
            0 -> {
                safeX = if (doorWest) room.maxX - 0.52f else room.minX + 0.52f
                safeZ = if (doorNorth) room.maxY - 0.52f else room.minY + 0.52f
                safeRot = if (doorNorth) PI.toFloat() else 0f
            }
            1 -> {
                safeX = room.maxX - 0.52f
                safeZ = if (doorSouth) room.minY + 0.52f else room.maxY - 0.52f
                safeRot = -PI.toFloat() * 0.5f
            }
            else -> {
                safeX = if (doorWest) room.maxX - 0.52f else room.minX + 0.52f
                safeZ = if (doorNorth || doorSouth) (if (doorNorth) room.maxY - 0.52f else room.minY + 0.52f) else room.maxY - 0.52f
                safeRot = 0f
            }
        }
        val addedSafe = tryAddObstacle(
            room, obstacles, dummyProps, nextObstacleId(),
            ObstacleKind.CATACOMB_SAFE, safeX, safeZ, 0.44f, 0.40f, 1.05f, rotY = safeRot, variant = 1
        )
        if (addedSafe == null) {
            // Fallback safe spot guaranteed clear along corner
            obstacles.add(
                ObstacleSim(
                    id = nextObstacleId(),
                    kind = ObstacleKind.CATACOMB_SAFE,
                    x = if (doorWest) room.maxX - 0.50f else room.minX + 0.50f,
                    z = if (doorNorth) room.maxY - 0.50f else room.minY + 0.50f,
                    halfW = 0.44f,
                    halfD = 0.40f,
                    height = 1.05f,
                    rotY = 0f,
                    variant = 1
                )
            )
        }

        // 3. Wardrobe on opposite side
        val wX = if (safeX < cx) room.maxX - 0.45f else room.minX + 0.45f
        val wZ = if (doorNorth || doorSouth) cz else if (safeZ < cz) room.maxY - 0.45f else room.minY + 0.45f
        tryAddObstacle(
            room, obstacles, dummyProps, nextObstacleId(),
            ObstacleKind.CATACOMB_WARDROBE, wX, wZ, 0.34f, 0.62f, 2.05f
        )

        tryAddRoomWallTorch(room, tiles, gridW, gridH, braziers, 1.66f, rng, preferNorth = true)
    }

    // =========================================================================
    // 1.5m PATH CLEARANCE ENFORCEMENT
    // =========================================================================
    private fun pruneBlockingOptionalDecor(
        room: CatacombRoomData,
        tiles: ByteArray,
        gridW: Int,
        gridH: Int,
        obstacles: MutableList<ObstacleSim>,
        props: MutableList<PropSim>,
        roomObsStart: Int,
        roomPropStart: Int
    ) {
        if (room.type == CatacombRoomType.START || room.type == CatacombRoomType.EXIT_ALCOVE || room.type == CatacombRoomType.PRISON) return

        // Iteratively remove optional crates/rubble/barricades/dummies/shelves if any interactable fails >=1.5m reach
        for (pass in 0 until 8) {
            val missingInteractable = findUnreachableInteractableOrExit(room, tiles, gridW, gridH, obstacles, props)
                ?: return
            // Find closest removable obstacle/prop in this room to missingInteractable
            var removed = false
            var bestPropIdx = -1
            var bestPropDist = Float.MAX_VALUE
            for (pi in roomPropStart until props.size) {
                val p = props[pi]
                val d = hypot(p.x - missingInteractable.first, p.z - missingInteractable.second)
                if (d < bestPropDist) {
                    bestPropDist = d
                    bestPropIdx = pi
                }
            }
            if (bestPropIdx >= 0) {
                props.removeAt(bestPropIdx)
                removed = true
            } else {
                var bestObsIdx = -1
                var bestObsDist = Float.MAX_VALUE
                for (oi in roomObsStart until obstacles.size) {
                    val o = obstacles[oi]
                    val optional = o.kind == ObstacleKind.CATACOMB_RUBBLE_DEBRIS ||
                        o.kind == ObstacleKind.CATACOMB_BARRICADE ||
                        o.kind == ObstacleKind.CATACOMB_DUMMY ||
                        o.kind == ObstacleKind.CATACOMB_SHELF ||
                        o.kind == ObstacleKind.CATACOMB_CHAIR ||
                        o.kind == ObstacleKind.CATACOMB_BUNK
                    if (!optional) continue
                    val d = hypot(o.x - missingInteractable.first, o.z - missingInteractable.second)
                    if (d < bestObsDist) {
                        bestObsDist = d
                        bestObsIdx = oi
                    }
                }
                if (bestObsIdx >= 0) {
                    obstacles.removeAt(bestObsIdx)
                    removed = true
                }
            }
            if (!removed) return
        }
    }

    /**
     * Checks a 0.5m resolution subgrid inside [room] using clearance radius 0.72m (~1.44-1.5m width)
     * from the doorway entry point to every interactable's stand position.
     * Returns the world (x, z) of the first unreachable target, or null if all are cleanly reachable.
     */
    fun findUnreachableInteractableOrExit(
        room: CatacombRoomData,
        tiles: ByteArray,
        gridW: Int,
        gridH: Int,
        obstacles: List<ObstacleSim>,
        props: List<PropSim>
    ): Pair<Float, Float>? {
        val step = 0.5f
        val minX = room.minX - 0.5f
        val minZ = room.minY - 0.5f
        val subW = ((room.widthCells + 1) * 2).coerceAtLeast(4)
        val subH = ((room.depthCells + 1) * 2).coerceAtLeast(4)

        fun worldX(sx: Int) = minX + (sx + 0.5f) * step
        fun worldZ(sz: Int) = minZ + (sz + 0.5f) * step

        fun isStandable(wx: Float, wz: Float, r: Float): Boolean {
            val gx = floor(wx).toInt()
            val gz = floor(wz).toInt()
            if (gx !in 0 until gridW || gz !in 0 until gridH) return false
            if (tiles[gz * gridW + gx] != TILE_FLOOR) return false
            // Check 4 offsets of radius r against walls
            val offs = floatArrayOf(-r, 0f, r)
            for (ox in offs) {
                for (oz in offs) {
                    val cgx = floor(wx + ox).toInt()
                    val cgz = floor(wz + oz).toInt()
                    if (cgx !in 0 until gridW || cgz !in 0 until gridH) return false
                    if (tiles[cgz * gridW + cgx] != TILE_FLOOR) return false
                }
            }
            for (i in obstacles.indices) {
                val o = obstacles[i]
                if (!o.alive) continue
                if (o.kind == ObstacleKind.CATACOMB_DOOR ||
                    o.kind == ObstacleKind.CATACOMB_LOCKED_DOOR ||
                    o.kind == ObstacleKind.CATACOMB_PRISON_GATE ||
                    o.kind == ObstacleKind.CATACOMB_EXIT_DOOR
                ) continue
                if (o.overlapsCircle(wx, wz, r)) return false
            }
            for (i in props.indices) {
                val p = props[i]
                if (!p.alive) continue
                if (hypot(p.x - wx, p.z - wz) < 0.40f + r) return false
            }
            return true
        }

        val passable = BooleanArray(subW * subH)
        for (sz in 0 until subH) {
            val wz = worldZ(sz)
            for (sx in 0 until subW) {
                passable[sz * subW + sx] = isStandable(worldX(sx), wz, ACCESS_CLEARANCE_RADIUS)
            }
        }

        // Seed BFS inside the doorway / room entry
        val (doorX, doorZ) = roomDoorWorldCenter(room)
        var startSx = ((doorX - minX) / step).toInt().coerceIn(0, subW - 1)
        var startSz = ((doorZ - minZ) / step).toInt().coerceIn(0, subH - 1)
        if (!passable[startSz * subW + startSx]) {
            var bestD = Float.MAX_VALUE
            for (sz in 0 until subH) {
                for (sx in 0 until subW) {
                    if (!passable[sz * subW + sx]) continue
                    val d = hypot(worldX(sx) - doorX, worldZ(sz) - doorZ)
                    if (d < bestD) {
                        bestD = d
                        startSx = sx
                        startSz = sz
                    }
                }
            }
        }
        if (!passable[startSz * subW + startSx]) return doorX to doorZ

        val visited = BooleanArray(subW * subH)
        val q = IntArray(subW * subH)
        var head = 0
        var tail = 0
        val startIdx = startSz * subW + startSx
        visited[startIdx] = true
        q[tail++] = startIdx

        val dxs = intArrayOf(1, -1, 0, 0)
        val dzs = intArrayOf(0, 0, 1, -1)
        while (head < tail) {
            val cur = q[head++]
            val cx = cur % subW
            val cz = cur / subW
            for (dir in 0..3) {
                val nx = cx + dxs[dir]
                val nz = cz + dzs[dir]
                if (nx !in 0 until subW || nz !in 0 until subH) continue
                val nIdx = nz * subW + nx
                if (!visited[nIdx] && passable[nIdx]) {
                    visited[nIdx] = true
                    q[tail++] = nIdx
                }
            }
        }

        // Check every interactable obstacle in this room has an adjacent visited node within reach distance
        for (i in obstacles.indices) {
            val o = obstacles[i]
            if (o.x !in room.minX..room.maxX || o.z !in room.minY..room.maxY) continue
            val isInteractable = o.kind == ObstacleKind.CATACOMB_WARDROBE ||
                o.kind == ObstacleKind.CATACOMB_WEAPON_RACK ||
                o.kind == ObstacleKind.CATACOMB_SAFE
            if (!isInteractable) continue
            var reached = false
            for (sz in 0 until subH) {
                val wz = worldZ(sz)
                for (sx in 0 until subW) {
                    if (!visited[sz * subW + sx]) continue
                    val wx = worldX(sx)
                    val maxReach = maxOf(o.halfW, o.halfD) + 1.35f
                    if (hypot(wx - o.x, wz - o.z) <= maxReach) {
                        reached = true
                        break
                    }
                }
                if (reached) break
            }
            if (!reached) return o.x to o.z
        }

        return null
    }
}
