package com.example.game

import com.example.model.EnemyKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** High-level FSM states for a wolf pack brain. */
enum class PackState {
    REST,
    ALERT,
    SURROUND,
    ATTACK,
    RETURN
}

/** Per-wolf tactical role assigned by [PackBrain]. */
enum class WolfRole {
    NONE,
    RING,
    ATTACKER
}

/**
 * Runtime tuning bundle passed into [PackBrain.decide] so decisions stay pure and
 * synchronized with `Level1Config` / `Level1RuntimeDebugState`.
 */
data class PackTuning(
    val decisionIntervalSec: Float = 0.20f,
    val alertSec: Float = 0.50f,
    val ringRadiusM: Float = 2.60f,
    val slotMinRadiusM: Float = 1.80f,
    val slotObstacleAngleDeg: Float = 20.0f,
    val slotReassignSec: Float = 1.50f,
    val attackPauseMinSec: Float = 0.80f,
    val attackPauseMaxSec: Float = 1.40f,
    val slotStopDistM: Float = 0.25f,
    val slotResumeDistM: Float = 0.60f,
    val ringCenterSmoothRate: Float = 6.0f
)

/**
 * Centralized AI coordinator for one wolf pack (runs at 5 Hz).
 * Manages:
 * - State machine: REST -> ALERT (bark, 0.5s) -> SURROUND <-> ATTACK -> RETURN.
 * - Smoothed ring center around the hero and evenly spaced angular slots that minimize
 *   total wolf travel distance (no fixed packId offset).
 * - Obstacle adjustment for slots (±20° angle nudge or radius reduced to 1.8 m).
 * - Attack tokens (1 max, or 2 when pack size >= 4 and second attacker is behind hero)
 *   with random pause 0.8..1.4 s between attacks.
 * - Single-wolf cycle: attack -> retreat to RING_RADIUS -> attack again.
 */
class PackBrain(
    val packId: Int,
    val groupId: Int,
    var homeX: Float,
    var homeZ: Float
) {
    var state: PackState = PackState.REST
        private set

    var ringCenterX: Float = homeX
        private set
    var ringCenterZ: Float = homeZ
        private set

    var alertTimer: Float = 0f
        private set
    var slotReassignTimer: Float = 0f
        private set
    var decisionTimer: Float = 0f
        private set
    var attackPauseTimer: Float = 0f
        private set

    var activeTokenCount: Int = 0
        private set

    private var lastAliveCount: Int = -1
    private var ringCenterInitialized: Boolean = false
    private var lastSlotCenterX: Float = Float.NaN
    private var lastSlotCenterZ: Float = Float.NaN

    val members: MutableList<EnemySim> = ArrayList(6)
    val activeTokenIds: MutableList<Int> = ArrayList(2)

    // Reusable buffers to avoid allocations during 5 Hz pack updates
    private val aliveBuf = ArrayList<EnemySim>(6)
    private val angleBuf = FloatArray(16)
    private val assignedSlotX = FloatArray(16)
    private val assignedSlotZ = FloatArray(16)
    private val assignedSlotAng = FloatArray(16)
    private var resolvedSlotX: Float = 0f
    private var resolvedSlotZ: Float = 0f
    private var resolvedSlotAng: Float = 0f

    var slotCount: Int = 0
        private set

    fun slotXAt(i: Int): Float = assignedSlotX[i]
    fun slotZAt(i: Int): Float = assignedSlotZ[i]
    fun slotAngleAt(i: Int): Float = assignedSlotAng[i]

    fun clearMembers() {
        members.clear()
        aliveBuf.clear()
    }

    fun addMember(e: EnemySim) {
        if (!members.contains(e)) {
            members.add(e)
        }
    }

    fun removeMember(e: EnemySim) {
        members.remove(e)
        if (e.hasAttackToken) {
            releaseToken(e)
        }
        lastAliveCount = -1 // force immediate slot reassignment on wolf death
        slotReassignTimer = 0f
    }

    fun triggerAlert(heroX: Float, heroZ: Float, cfg: PackTuning, onBark: () -> Unit) {
        if (state == PackState.ALERT || state == PackState.SURROUND || state == PackState.ATTACK) {
            return
        }
        state = PackState.ALERT
        alertTimer = cfg.alertSec.coerceAtLeast(0.05f)
        ringCenterX = heroX
        ringCenterZ = heroZ
        ringCenterInitialized = true
        lastAliveCount = -1
        slotReassignTimer = 0f
        activeTokenIds.clear()
        activeTokenCount = 0
        for (i in members.indices) {
            val m = members[i]
            m.aggroed = true
            m.wolfReturningHome = false
            m.hasAttackToken = false
            m.singleWolfRetreating = false
            m.wolfRole = WolfRole.RING
            m.wolfAtSlot = false
            if (m.state == EnemyAiState.IDLE) {
                m.state = EnemyAiState.CHASE
            }
        }
        onBark()
    }

    fun beginReturn() {
        state = PackState.RETURN
        alertTimer = 0f
        activeTokenIds.clear()
        activeTokenCount = 0
        for (i in members.indices) {
            val m = members[i]
            m.aggroed = false
            m.hasAttackToken = false
            m.singleWolfRetreating = false
            m.wolfRole = WolfRole.NONE
            m.wolfAtSlot = false
            m.wolfReturningHome = true
            if (m.state != EnemyAiState.STUNNED) {
                m.state = EnemyAiState.CHASE
            }
        }
    }

    fun releaseToken(e: EnemySim, pauseMinSec: Float = 0.8f, pauseMaxSec: Float = 1.4f, rng: Random? = null) {
        val removed = activeTokenIds.remove(e.id)
        e.hasAttackToken = false
        activeTokenCount = activeTokenIds.size
        if (state != PackState.RETURN && state != PackState.REST) {
            e.wolfRole = WolfRole.RING
            e.wolfAtSlot = false
        }
        var aliveNow = 0
        for (i in members.indices) {
            if (members[i].hp > 0f) aliveNow++
        }
        if (aliveNow == 1 && removed) {
            e.singleWolfRetreating = true
        }
        if (removed && rng != null) {
            val span = (pauseMaxSec - pauseMinSec).coerceAtLeast(0f)
            attackPauseTimer = pauseMinSec + rng.nextFloat() * span
        }
        if (activeTokenIds.isEmpty() && state == PackState.ATTACK) {
            state = PackState.SURROUND
        }
    }

    fun reset() {
        state = PackState.REST
        alertTimer = 0f
        slotReassignTimer = 0f
        decisionTimer = 0f
        attackPauseTimer = 0f
        lastAliveCount = -1
        slotCount = 0
        ringCenterInitialized = false
        lastSlotCenterX = Float.NaN
        lastSlotCenterZ = Float.NaN
        activeTokenIds.clear()
        activeTokenCount = 0
        for (i in members.indices) {
            val m = members[i]
            m.hasAttackToken = false
            m.singleWolfRetreating = false
            m.wolfRole = WolfRole.NONE
            m.wolfAtSlot = false
            m.wolfReturningHome = false
        }
    }

    fun isInCombat(): Boolean =
        state == PackState.ALERT || state == PackState.SURROUND || state == PackState.ATTACK

    fun update(
        dt: Float,
        heroX: Float,
        heroZ: Float,
        heroYaw: Float,
        cfg: PackTuning,
        isBlocked: (Float, Float, Float) -> Boolean,
        rng: Random,
        onBark: () -> Unit
    ) {
        // Always smooth ring center lightly and tick pause timer
        if (!ringCenterInitialized) {
            ringCenterX = heroX
            ringCenterZ = heroZ
            ringCenterInitialized = true
        } else if (state == PackState.ALERT || state == PackState.SURROUND || state == PackState.ATTACK) {
            val alpha = 1f - exp(-cfg.ringCenterSmoothRate.coerceAtLeast(0.5f) * dt)
            ringCenterX += (heroX - ringCenterX) * alpha
            ringCenterZ += (heroZ - ringCenterZ) * alpha
        }

        if (attackPauseTimer > 0f) {
            attackPauseTimer = (attackPauseTimer - dt).coerceAtLeast(0f)
        }
        if (slotReassignTimer > 0f) {
            slotReassignTimer = (slotReassignTimer - dt).coerceAtLeast(0f)
        }

        // Fast 5 Hz decision cadence
        decisionTimer -= dt
        if (decisionTimer > 0f) return
        decisionTimer = cfg.decisionIntervalSec.coerceIn(0.05f, 0.5f)

        aliveBuf.clear()
        var anyAggro = false
        for (i in members.indices) {
            val m = members[i]
            if (m.hp > 0f) {
                aliveBuf.add(m)
                if (m.aggroed) anyAggro = true
            } else if (m.hasAttackToken) {
                activeTokenIds.remove(m.id)
                m.hasAttackToken = false
            }
        }
        val aliveCount = aliveBuf.size
        if (aliveCount == 0) {
            reset()
            return
        }

        when (state) {
            PackState.REST -> {
                if (anyAggro) {
                    triggerAlert(heroX, heroZ, cfg, onBark)
                } else {
                    for (i in 0 until aliveCount) {
                        val m = aliveBuf[i]
                        m.wolfRole = WolfRole.NONE
                        m.hasAttackToken = false
                    }
                    slotCount = 0
                }
            }
            PackState.ALERT -> {
                alertTimer -= cfg.decisionIntervalSec.coerceAtLeast(0.05f)
                assignSlots(aliveCount, cfg, isBlocked, force = true)
                for (i in 0 until aliveCount) {
                    val m = aliveBuf[i]
                    m.wolfRole = WolfRole.RING
                    m.hasAttackToken = false
                }
                if (alertTimer <= 0f) {
                    state = PackState.SURROUND
                    attackPauseTimer = 0.20f
                }
            }
            PackState.SURROUND, PackState.ATTACK -> {
                if (aliveCount != lastAliveCount || slotReassignTimer <= 0f) {
                    assignSlots(aliveCount, cfg, isBlocked, force = aliveCount != lastAliveCount)
                } else {
                    // Keep slot coordinates following smoothed hero center, without reshuffling indices
                    updateSlotPositions(aliveCount, cfg, isBlocked)
                }

                // Clear invalid tokens
                for (ti in activeTokenIds.size - 1 downTo 0) {
                    val tid = activeTokenIds[ti]
                    var valid = false
                    for (i in 0 until aliveCount) {
                        val m = aliveBuf[i]
                        if (m.id == tid && m.hp > 0f && m.state != EnemyAiState.STUNNED) {
                            valid = true
                            break
                        }
                    }
                    if (!valid) {
                        activeTokenIds.removeAt(ti)
                    }
                }
                activeTokenCount = activeTokenIds.size

                // Single-wolf retreat check: once back near RING_RADIUS, ready to attack again
                if (aliveCount == 1) {
                    val solo = aliveBuf[0]
                    if (solo.singleWolfRetreating) {
                        val dHero = hypot(solo.x - heroX, solo.z - heroZ)
                        if (dHero >= cfg.ringRadiusM - 0.35f || solo.wolfAtSlot) {
                            solo.singleWolfRetreating = false
                        }
                    }
                } else {
                    for (i in 0 until aliveCount) {
                        aliveBuf[i].singleWolfRetreating = false
                    }
                }

                // Hero forward vector for "behind hero" preference & 2nd token rule
                val fwdX = sin(heroYaw)
                val fwdZ = cos(heroYaw)

                // Check whether we can issue a new attack token
                val maxTokens = if (aliveCount >= 4) 2 else 1
                if (activeTokenIds.size < maxTokens && attackPauseTimer <= 0f) {
                    var bestWolf: EnemySim? = null
                    var bestScore = Float.NEGATIVE_INFINITY
                    val isSecondToken = activeTokenIds.size >= 1

                    for (i in 0 until aliveCount) {
                        val m = aliveBuf[i]
                        if (m.hasAttackToken) continue
                        if (m.attackCooldown > 0f) continue
                        if (m.state != EnemyAiState.CHASE) continue
                        if (aliveCount == 1 && m.singleWolfRetreating) continue

                        val rx = m.x - heroX
                        val rz = m.z - heroZ
                        val rLen = hypot(rx, rz).coerceAtLeast(0.001f)
                        val dotFront = (rx / rLen) * fwdX + (rz / rLen) * fwdZ
                        val behindHero = dotFront < 0f
                        // For packs >= 4, the 2nd concurrent attacker must be behind the hero
                        if (isSecondToken && !behindHero) continue

                        val score = (if (behindHero) 10f else 0f) - rLen * 0.5f + (-dotFront * 3f)
                        if (score > bestScore) {
                            bestScore = score
                            bestWolf = m
                        }
                    }

                    if (bestWolf != null) {
                        bestWolf.hasAttackToken = true
                        bestWolf.wolfRole = WolfRole.ATTACKER
                        bestWolf.wolfAtSlot = false
                        activeTokenIds.add(bestWolf.id)
                        activeTokenCount = activeTokenIds.size
                        val span = (cfg.attackPauseMaxSec - cfg.attackPauseMinSec).coerceAtLeast(0f)
                        attackPauseTimer = cfg.attackPauseMinSec + rng.nextFloat() * span
                    }
                }

                // Sync non-token wolves to RING role
                for (i in 0 until aliveCount) {
                    val m = aliveBuf[i]
                    if (!m.hasAttackToken) {
                        m.wolfRole = WolfRole.RING
                    }
                }

                state = if (activeTokenIds.isNotEmpty()) PackState.ATTACK else PackState.SURROUND
            }
            PackState.RETURN -> {
                activeTokenIds.clear()
                activeTokenCount = 0
                var allNearHome = true
                for (i in 0 until aliveCount) {
                    val m = aliveBuf[i]
                    m.wolfRole = WolfRole.NONE
                    m.hasAttackToken = false
                    m.aggroed = false
                    m.wolfReturningHome = true
                    val dh = hypot(m.x - m.homeX, m.z - m.homeZ)
                    if (dh <= 1.2f) {
                        m.wolfReturningHome = false
                        m.state = EnemyAiState.IDLE
                        m.vx = 0f
                        m.vz = 0f
                    } else {
                        allNearHome = false
                    }
                }
                if (allNearHome) {
                    state = PackState.REST
                    lastAliveCount = -1
                    slotCount = 0
                }
            }
        }
    }

    private fun assignSlots(
        aliveCount: Int,
        cfg: PackTuning,
        isBlocked: (Float, Float, Float) -> Boolean,
        force: Boolean
    ) {
        val n = aliveCount.coerceAtMost(angleBuf.size)
        for (i in 0 until n) {
            val m = aliveBuf[i]
            angleBuf[i] = atan2(m.x - ringCenterX, m.z - ringCenterZ)
        }
        // Insertion sort wolves by current angle around hero
        for (i in 1 until n) {
            val keyWolf = aliveBuf[i]
            val keyAng = angleBuf[i]
            var j = i - 1
            while (j >= 0 && angleBuf[j] > keyAng) {
                aliveBuf[j + 1] = aliveBuf[j]
                angleBuf[j + 1] = angleBuf[j]
                j--
            }
            aliveBuf[j + 1] = keyWolf
            angleBuf[j + 1] = keyAng
        }

        // Choose base angle that minimizes sum of angular travel distances
        val step = (2f * PI.toFloat()) / n
        var sumSin = 0f
        var sumCos = 0f
        for (i in 0 until n) {
            val delta = angleBuf[i] - step * i
            sumSin += sin(delta)
            sumCos += cos(delta)
        }
        val baseAngle = atan2(sumSin, sumCos)

        val wolfRad = EnemyKind.HOUND.radius
        val nudgeRad = cfg.slotObstacleAngleDeg * (PI.toFloat() / 180f)
        slotCount = n
        for (i in 0 until n) {
            val baseSlotAng = normalizeAngleLocal(baseAngle + step * i)
            resolveSlotPosition(baseSlotAng, cfg.ringRadiusM, cfg.slotMinRadiusM, nudgeRad, wolfRad, isBlocked)
            val sx = resolvedSlotX
            val sz = resolvedSlotZ
            val finalAng = resolvedSlotAng
            assignedSlotX[i] = sx
            assignedSlotZ[i] = sz
            assignedSlotAng[i] = finalAng

            val w = aliveBuf[i]
            val shift = hypot(sx - w.wolfSlotX, sz - w.wolfSlotZ)
            w.wolfSlotX = sx
            w.wolfSlotZ = sz
            w.wolfSlotAngle = finalAng
            if (force || shift > cfg.slotResumeDistM) {
                w.wolfAtSlot = false
            }
        }
        lastSlotCenterX = ringCenterX
        lastSlotCenterZ = ringCenterZ
        lastAliveCount = aliveCount
        slotReassignTimer = cfg.slotReassignSec.coerceAtLeast(0.3f)
    }

    private fun updateSlotPositions(
        aliveCount: Int,
        cfg: PackTuning,
        isBlocked: (Float, Float, Float) -> Boolean
    ) {
        val n = aliveCount.coerceAtMost(assignedSlotAng.size)
        if (!lastSlotCenterX.isNaN() && slotCount == n) {
            val dcx = ringCenterX - lastSlotCenterX
            val dcz = ringCenterZ - lastSlotCenterZ
            if (dcx * dcx + dcz * dcz < 0.08f * 0.08f) return
        }
        val wolfRad = EnemyKind.HOUND.radius
        val nudgeRad = cfg.slotObstacleAngleDeg * (PI.toFloat() / 180f)
        slotCount = n
        for (i in 0 until n) {
            val w = aliveBuf[i]
            val baseAng = w.wolfSlotAngle
            resolveSlotPosition(baseAng, cfg.ringRadiusM, cfg.slotMinRadiusM, nudgeRad, wolfRad, isBlocked)
            val sx = resolvedSlotX
            val sz = resolvedSlotZ
            val finalAng = resolvedSlotAng
            assignedSlotX[i] = sx
            assignedSlotZ[i] = sz
            assignedSlotAng[i] = finalAng
            val shift = hypot(sx - w.wolfSlotX, sz - w.wolfSlotZ)
            w.wolfSlotX = sx
            w.wolfSlotZ = sz
            w.wolfSlotAngle = finalAng
            if (w.wolfAtSlot && shift > cfg.slotResumeDistM) {
                w.wolfAtSlot = false
            }
        }
        lastSlotCenterX = ringCenterX
        lastSlotCenterZ = ringCenterZ
    }

    private fun resolveSlotPosition(
        baseAng: Float,
        ringRad: Float,
        minRad: Float,
        nudgeRad: Float,
        wolfRad: Float,
        isBlocked: (Float, Float, Float) -> Boolean
    ) {
        val clampedMinRad = minRad.coerceAtMost(ringRad)
        for (rIdx in 0..1) {
            val rad = if (rIdx == 0) ringRad else clampedMinRad
            for (oIdx in 0..2) {
                val off = when (oIdx) {
                    0 -> 0f
                    1 -> nudgeRad
                    else -> -nudgeRad
                }
                val ang = if (off == 0f) baseAng else normalizeAngleLocal(baseAng + off)
                val px = ringCenterX + sin(ang) * rad
                val pz = ringCenterZ + cos(ang) * rad
                if (!isBlocked(px, pz, wolfRad)) {
                    resolvedSlotX = px
                    resolvedSlotZ = pz
                    resolvedSlotAng = ang
                    return
                }
            }
        }
        resolvedSlotX = ringCenterX + sin(baseAng) * ringRad
        resolvedSlotZ = ringCenterZ + cos(baseAng) * ringRad
        resolvedSlotAng = baseAng
    }

    private fun normalizeAngleLocal(a: Float): Float {
        var x = a
        val twoPi = 2f * PI.toFloat()
        val pi = PI.toFloat()
        while (x > pi) x -= twoPi
        while (x < -pi) x += twoPi
        return x
    }

    /** Utility used by movement to check angle difference safely without allocating. */
    companion object {
        fun angleDiff(target: Float, current: Float): Float {
            var d = target - current
            val twoPi = 2f * PI.toFloat()
            val pi = PI.toFloat()
            while (d > pi) d -= twoPi
            while (d < -pi) d += twoPi
            return d
        }

        fun absAngleDiff(a: Float, b: Float): Float = abs(angleDiff(a, b))
    }
}
