package com.example.game

import com.example.model.EnemyKind
import kotlin.math.floor

/**
 * Lightweight persisted record for a single NPC or wolf inside a [GroupSpawn].
 * Lives on the floor even when the group is collapsed outside the activation radius
 * so killed enemies never respawn and HP/special loot (such as the crypt key) survive.
 */
class GroupMemberSpawn(
    val slotIndex: Int,
    val enemyId: Int,
    val homeX: Float,
    val homeZ: Float,
    var x: Float,
    var z: Float,
    var yaw: Float,
    var hp: Float,
    var maxHp: Float,
    var alive: Boolean = true,
    var carriesCryptKey: Boolean = false,
    val aggroRadius: Float = 8.5f,
    val packId: Int = -1,
    val rngSeed: Long = 0L,
    val patrolWaypointsX: FloatArray = FloatArray(0),
    val patrolWaypointsZ: FloatArray = FloatArray(0),
    var patrolWaypointIdx: Int = 0
)

/**
 * Lightweight group descriptor produced by the level generator.
 * Full [EnemySim] objects are materialized only while the hero is within
 * [Level1Config.groupActivateRadiusM] and collapsed back once out of combat and
 * beyond [Level1Config.groupDeactivateRadiusM].
 */
class GroupSpawn(
    val groupId: Int,
    val kind: EnemyKind,
    val homeX: Float,
    val homeZ: Float,
    val packId: Int,
    val members: MutableList<GroupMemberSpawn>,
    var active: Boolean = false,
    var leashOutTimer: Float = 0f,
    var returningHome: Boolean = false
) {
    val totalCount: Int get() = members.size

    fun aliveCount(): Int {
        var c = 0
        for (i in members.indices) {
            if (members[i].alive) c++
        }
        return c
    }

    fun hasCryptKey(): Boolean {
        for (i in members.indices) {
            val m = members[i]
            if (m.alive && m.carriesCryptKey) return true
        }
        return false
    }

    fun findMemberById(enemyId: Int): GroupMemberSpawn? {
        for (i in members.indices) {
            val m = members[i]
            if (m.enemyId == enemyId) return m
        }
        return null
    }
}

/**
 * Reusable spatial hash grid with configurable cell size (default 8 m) for fast
 * O(k) neighbor queries without scanning all of `floor.enemies`.
 */
class EnemySpatialGrid(var cellSizeM: Float = 8.0f) {
    @PublishedApi internal var cols = 1
    @PublishedApi internal var rows = 1
    @PublishedApi internal var invCell = 1f / cellSizeM.coerceAtLeast(1f)
    @PublishedApi internal var buckets: Array<ArrayList<Int>> = Array(1) { ArrayList(4) }

    fun configure(worldWidthM: Float, worldHeightM: Float, cellM: Float) {
        val safeCell = cellM.coerceIn(2.0f, 32.0f)
        val newCols = (worldWidthM / safeCell).toInt().coerceAtLeast(1) + 1
        val newRows = (worldHeightM / safeCell).toInt().coerceAtLeast(1) + 1
        cellSizeM = safeCell
        invCell = 1f / safeCell
        if (newCols != cols || newRows != rows || buckets.size != newCols * newRows) {
            cols = newCols
            rows = newRows
            buckets = Array(cols * rows) { ArrayList(4) }
        }
    }

    fun clear() {
        for (i in buckets.indices) {
            buckets[i].clear()
        }
    }

    fun insert(enemyIndex: Int, x: Float, z: Float) {
        val cx = floor(x * invCell).toInt().coerceIn(0, cols - 1)
        val cz = floor(z * invCell).toInt().coerceIn(0, rows - 1)
        buckets[cz * cols + cx].add(enemyIndex)
    }

    inline fun forEachNearby(x: Float, z: Float, radius: Float, action: (Int) -> Unit) {
        val minCx = floor((x - radius) * invCell).toInt().coerceIn(0, cols - 1)
        val maxCx = floor((x + radius) * invCell).toInt().coerceIn(0, cols - 1)
        val minCz = floor((z - radius) * invCell).toInt().coerceIn(0, rows - 1)
        val maxCz = floor((z + radius) * invCell).toInt().coerceIn(0, rows - 1)
        for (cz in minCz..maxCz) {
            val rowOff = cz * cols
            for (cx in minCx..maxCx) {
                val list = buckets[rowOff + cx]
                for (i in list.indices) {
                    action(list[i])
                }
            }
        }
    }

    /** Public helper for non-inline access (keeps bucket fields encapsulated). */
    fun bucketIndicesFor(x: Float, z: Float, radius: Float, out: MutableList<Int>) {
        out.clear()
        val minCx = floor((x - radius) * invCell).toInt().coerceIn(0, cols - 1)
        val maxCx = floor((x + radius) * invCell).toInt().coerceIn(0, cols - 1)
        val minCz = floor((z - radius) * invCell).toInt().coerceIn(0, rows - 1)
        val maxCz = floor((z + radius) * invCell).toInt().coerceIn(0, rows - 1)
        for (cz in minCz..maxCz) {
            val rowOff = cz * cols
            for (cx in minCx..maxCx) {
                val list = buckets[rowOff + cx]
                for (i in list.indices) {
                    out.add(list[i])
                }
            }
        }
    }
}
