package com.example.game

import com.example.model.Biome
import com.example.model.DevTuningConfig
import com.example.model.EnemyKind
import kotlin.math.roundToInt
import kotlin.random.Random

object DungeonGenerator {
    /**
     * 3D Vertical Movement & Combat Testing Polygon («Полигон»):
     * 22x22 walkable interior inside a 24x24 walled arena with:
     * - Uneven terrain heightfield (bumps, ridges, shallow dip)
     * - Stepping curbs, elevated plinths, jump blocks & chest-high/tall obstacles of varying heights
     * - Two-tier staircase leading to elevated decks + upper wall (for 3D arm-elbow collision) + drop-off edge
     * - Walkable gentle ramp (~17.4 deg) and unwalkable steep slope (~44.3 deg)
     * - Stationary infinite-HP Training Dummy («Манекен») that only attacks within melee range
     */
    fun generateSandbox(seed: Long = 1L): DungeonFloor {
        val w = 24
        val h = 24
        val tiles = ByteArray(w * h)
        fun set(tx: Int, tz: Int, value: Byte) {
            if (tx in 0 until w && tz in 0 until h) tiles[tz * w + tx] = value
        }

        for (z in 0 until h) {
            for (x in 0 until w) {
                val border = x == 0 || z == 0 || x == w - 1 || z == h - 1
                set(x, z, if (border) TILE_WALL else TILE_FLOOR)
            }
        }

        // Classic structural wall blocks for sliding / corner dash / cutaway tests
        set(9, 8, TILE_WALL)
        for (x in 3..5) set(x, 6, TILE_WALL)

        // Uneven terrain zone in South-West (x in 1.5..9.5, z in 14.5..22.0)
        val stepM = 0.5f
        val sw = ((w * 1.0f) / stepM).toInt() + 1
        val sh = ((h * 1.0f) / stepM).toInt() + 1
        val heights = FloatArray(sw * sh)
        for (sz in 0 until sh) {
            val wz = sz * stepM
            for (sx in 0 until sw) {
                val wx = sx * stepM
                var y = 0f
                // Smooth mogul 1 at (4.2, 17.5), radius 2.2m, peak +0.36m
                val d1 = kotlin.math.hypot(wx - 4.2f, wz - 17.5f)
                if (d1 < 2.2f) {
                    val c = kotlin.math.cos((d1 / 2.2f) * Math.PI * 0.5).toFloat()
                    y += 0.36f * c * c
                }
                // Smooth ridge 2 at (7.0, 19.8), radius 2.3m, peak +0.54m
                val d2 = kotlin.math.hypot(wx - 7.0f, wz - 19.8f)
                if (d2 < 2.3f) {
                    val c = kotlin.math.cos((d2 / 2.3f) * Math.PI * 0.5).toFloat()
                    y += 0.54f * c * c
                }
                // Shallow dip at (3.6, 20.5), radius 1.7m, depth -0.20m
                val d3 = kotlin.math.hypot(wx - 3.6f, wz - 20.5f)
                if (d3 < 1.7f) {
                    val c = kotlin.math.cos((d3 / 1.7f) * Math.PI * 0.5).toFloat()
                    y -= 0.20f * c * c
                }
                heights[sz * sw + sx] = y
            }
        }
        val heightField = PolygonHeightField(sw, sh, stepM, heights)

        // Elevated platforms & varying-height plinths
        val platforms = listOf(
            // Step-up curbs & jump blocks (West-Center)
            PlatformSurface(1, minX = 2.4f, maxX = 4.4f, minZ = 11.4f, maxZ = 13.0f, baseY = 0f, topY = 0.18f, label = "0.18м"),
            PlatformSurface(2, minX = 5.0f, maxX = 7.0f, minZ = 11.4f, maxZ = 13.0f, baseY = 0f, topY = 0.36f, label = "0.36м"),
            PlatformSurface(3, minX = 2.4f, maxX = 4.4f, minZ = 8.4f, maxZ = 10.4f, baseY = 0f, topY = 0.72f, label = "0.72м"),
            PlatformSurface(4, minX = 5.0f, maxX = 7.0f, minZ = 8.4f, maxZ = 10.4f, baseY = 0f, topY = 1.15f, label = "1.15м"),
            // Mid elevated deck reached by Stair 1 (North-East)
            PlatformSurface(10, minX = 12.0f, maxX = 17.5f, minZ = 4.5f, maxZ = 9.0f, baseY = 0f, topY = 1.20f, label = "1.20м"),
            // High lookout balcony reached by Stair 2, with South drop-off edge back to 0m
            PlatformSurface(11, minX = 20.5f, maxX = 22.4f, minZ = 4.5f, maxZ = 9.0f, baseY = 0f, topY = 2.10f, label = "2.10м"),
            // Ramp landing plateau (East)
            PlatformSurface(12, minX = 20.0f, maxX = 22.2f, minZ = 14.0f, maxZ = 17.0f, baseY = 0f, topY = 1.10f, label = "1.10м")
        )

        // Staircases
        val stairs = listOf(
            // Lower staircase climbing North (-Z) from 0m to 1.20m
            StairSurface(
                id = 1,
                minX = 12.2f, maxX = 14.8f,
                minZ = 9.0f, maxZ = 12.6f,
                startY = 0f, endY = 1.20f,
                alongX = false, dirSign = -1, stepCount = 6
            ),
            // Upper staircase climbing East (+X) from 1.20m deck to 2.10m lookout balcony
            StairSurface(
                id = 2,
                minX = 17.5f, maxX = 20.5f,
                minZ = 4.8f, maxZ = 7.0f,
                startY = 1.20f, endY = 2.10f,
                alongX = true, dirSign = 1, stepCount = 5
            )
        )

        // Walkable gentle ramp (17.4 deg) & steep unwalkable slope (44.3 deg)
        val ramps = listOf(
            RampSurface(
                id = 1,
                minX = 16.5f, maxX = 20.0f,
                minZ = 14.2f, maxZ = 16.4f,
                startY = 0f, endY = 1.10f,
                alongX = true, dirSign = 1
            ),
            RampSurface(
                id = 2,
                minX = 16.5f, maxX = 18.7f,
                minZ = 17.8f, maxZ = 20.2f,
                startY = 0f, endY = 2.15f,
                alongX = true, dirSign = 1
            )
        )

        // Obstacles of varying heights (including an upper wall on the 1.20m elevated deck)
        val obstacles = listOf(
            ObstacleSim(9101, ObstacleKind.RUBBLE, x = 3.5f, z = 4.2f, halfW = 0.55f, halfD = 0.55f, height = 0.28f),
            ObstacleSim(9102, ObstacleKind.RUBBLE, x = 10.2f, z = 10.8f, halfW = 0.50f, halfD = 0.50f, height = 0.65f),
            ObstacleSim(9103, ObstacleKind.WALL_SEGMENT, x = 6.2f, z = 3.6f, halfW = 1.15f, halfD = 0.32f, height = 1.55f),
            ObstacleSim(9104, ObstacleKind.BRICK_PILLAR, x = 8.4f, z = 3.6f, halfW = 0.42f, halfD = 0.42f, height = 2.25f),
            ObstacleSim(9105, ObstacleKind.WALL_SEGMENT, x = 14.6f, z = 5.1f, halfW = 1.40f, halfD = 0.28f, height = 1.75f, baseY = 1.20f)
        )

        // Stationary infinite-HP Training Dummy in South-Center sparring zone
        val dummyX = 12.8f
        val dummyZ = 16.8f
        val spawnX = 10.5f
        val spawnZ = 14.8f
        val dummy = EnemySim(
            id = 9501,
            kind = EnemyKind.TRAINING_DUMMY,
            displayName = EnemyKind.TRAINING_DUMMY.title,
            x = dummyX,
            z = dummyZ,
            yaw = kotlin.math.atan2(spawnX - dummyX, spawnZ - dummyZ),
            hp = EnemyKind.TRAINING_DUMMY.baseHp.toFloat(),
            maxHp = EnemyKind.TRAINING_DUMMY.baseHp.toFloat(),
            damage = EnemyKind.TRAINING_DUMMY.baseDamage,
            armor = EnemyKind.TRAINING_DUMMY.armor,
            attackCooldown = 0.8f,
            aggroRadius = 3.4f,
            y = heightField.heightAt(dummyX, dummyZ),
            isDummy = true,
            stationary = true
        )

        return DungeonFloor(
            floorNumber = 0,
            biome = Biome.CASEMATE,
            width = w,
            height = h,
            tiles = tiles,
            spawnX = spawnX,
            spawnZ = spawnZ,
            stairsX = -10f,
            stairsZ = -10f,
            isBossFloor = false,
            braziers = emptyList(),
            props = mutableListOf(),
            enemies = mutableListOf(dummy),
            generationId = -1000L - seed,
            obstacles = obstacles,
            platforms = platforms,
            stairs = stairs,
            ramps = ramps,
            heightField = heightField
        )
    }

    /**
     * Stage 1 clean minimal placeholder floor until Stage 3 implements Level 1 «Кладбище».
     */
    fun generate(
        floorNumber: Int,
        seed: Long,
        tuning: DevTuningConfig = DevTuningConfig.DEFAULT,
        catacombCfg: CatacombDebugConfig = CATACOMB_DEFAULT_CONFIG
    ): DungeonFloor {
        if (floorNumber == 1) {
            return Level1CemeteryGenerator.generate(seed, tuning, LEVEL1_CONFIG)
        }
        if (floorNumber == 2) {
            return CatacombGenerator.generate(seed, tuning, catacombCfg)
        }
        val w = 24
        val h = 24
        val tiles = ByteArray(w * h)
        for (z in 0 until h) {
            for (x in 0 until w) {
                val border = x == 0 || z == 0 || x == w - 1 || z == h - 1
                tiles[z * w + x] = if (border) TILE_WALL else TILE_FLOOR
            }
        }
        return DungeonFloor(
            floorNumber = floorNumber,
            biome = Biome.forFloor(floorNumber),
            width = w,
            height = h,
            tiles = tiles,
            spawnX = 12f,
            spawnZ = 12f,
            stairsX = 20f,
            stairsZ = 20f,
            isBossFloor = floorNumber % 3 == 0,
            braziers = emptyList(),
            props = mutableListOf(),
            enemies = mutableListOf(),
            generationId = seed xor (floorNumber.toLong() shl 32)
        )
    }

    fun spawnEnemy(
        id: Int,
        kind: EnemyKind,
        x: Float,
        z: Float,
        floor: Int,
        rng: Random,
        tuning: DevTuningConfig = DevTuningConfig.DEFAULT,
        aggroRadius: Float = 22f,
        packId: Int = -1,
        groupId: Int = -1,
        memberSlotIndex: Int = -1,
        homeX: Float = x,
        homeZ: Float = z,
        patrolWaypointsX: FloatArray = FloatArray(0),
        patrolWaypointsZ: FloatArray = FloatArray(0),
        patrolWaypointIdx: Int = 0
    ): EnemySim {
        val floorDelta = (floor - 1).coerceAtLeast(0)
        val hpScale = if (kind.isBoss) 1f + floorDelta * 0.18f else 1f + floorDelta * 0.24f
        val dmgScale = if (kind.isBoss) 1f + floorDelta * 0.14f else 1f + floorDelta * 0.26f
        val hp = (kind.baseHp * hpScale * tuning.enemyHpFactor).roundToInt().coerceAtLeast(1).toFloat()
        val dmg = (kind.baseDamage * dmgScale).roundToInt()
        val armor = kind.armor + (floorDelta * 1.5f).roundToInt()
        val name = if (kind.isBoss && floor >= 9) "${kind.title} (Тиран)" else kind.title
        return EnemySim(
            id = id,
            kind = kind,
            displayName = name,
            x = x,
            z = z,
            yaw = rng.nextFloat() * 6.283f,
            hp = hp,
            maxHp = hp,
            damage = dmg,
            armor = armor,
            attackCooldown = 0.4f + rng.nextFloat() * 0.5f,
            aggroRadius = aggroRadius,
            packId = packId,
            groupId = groupId,
            memberSlotIndex = memberSlotIndex,
            homeX = homeX,
            homeZ = homeZ,
            patrolWaypointsX = patrolWaypointsX,
            patrolWaypointsZ = patrolWaypointsZ,
            patrolWaypointIdx = patrolWaypointIdx
        ).apply {
            patrolWaitTimer = if (kind == EnemyKind.GRAVEDIGGER) 0.5f + rng.nextFloat() * 3.0f else 0.4f + rng.nextFloat() * 1.2f
        }
    }
}
