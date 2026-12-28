package com.example.game

import com.example.model.WeaponKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time, allocation-free elbow-bending inverse/procedural solver that prevents both hero arms
 * (and any held weapon, shield, torch, or flask) from clipping through walls, fences, pillars,
 * trees, gravestones, boulders, crates, chests, or dungeon walls.
 *
 * Uses exact hero forward kinematics (1:1 with `HeroRenderer`) and signed-distance collision
 * queries against all nearby physical colliders, smoothly flexing the elbow joint, retracting
 * the shoulder, and tucking the forearm/wrist inward across the torso while keeping held items
 * locked inside the hand.
 */
class ArmCollisionSolver {
    var leftFold: Float = 0f
        private set
    var rightFold: Float = 0f
        private set

    private var leftFront = 0f
    private var leftSide = 0f
    private var leftRear = 0f

    private var rightFront = 0f
    private var rightSide = 0f
    private var rightRear = 0f

    private var lastGenId = Long.MIN_VALUE
    private var lastHeroX = 0f
    private var lastHeroZ = 0f
    private var hasLastPos = false
    private var hasColliderCache = false
    private var smoothTorchPitchBackDeg = 0f
    private var smoothTorchTipScale = 1f

    // Output pose adjustments written by solve()
    var outLeftArmPitch = 0f
    var outLeftArmRoll = 0f
    var outLeftArmYaw = 0f
    var outLeftElbowPitch = 0f
    var outWeaponPitch = 0f

    var outRightArmPitch = 0f
    var outRightArmRoll = 0f
    var outRightArmYaw = 0f
    var outRightElbowPitch = 0f
    var outShieldPushZ = 0f
    var outShieldYaw = 0f
    var outTorchPitchOffset = 0f

    // Nearby collider caches populated once per frame (zero allocations)
    private val nearObstacles = arrayOfNulls<ObstacleSim>(MAX_NEAR_OBSTACLES)
    private var nearObsCount = 0
    private val nearProps = arrayOfNulls<PropSim>(MAX_NEAR_PROPS)
    private var nearPropCount = 0
    private val nearChests = arrayOfNulls<ChestSim>(MAX_NEAR_CHESTS)
    private var nearChestCount = 0
    private val nearBraziers = arrayOfNulls<BrazierLight>(MAX_NEAR_BRAZIERS)
    private var nearBrazierCount = 0

    // Pure Kotlin 4x4 matrix scratch buffers
    private val baseSpineMat = FloatArray(16)
    private val shoulderMat = FloatArray(16)
    private val upperMat = FloatArray(16)
    private val foreMat = FloatArray(16)
    private val wristMat = FloatArray(16)
    private val itemMat = FloatArray(16)
    private val ptScratch = FloatArray(3)
    private val sdfOut = FloatArray(3) // [signedDist, normalX, normalZ]
    private val evalRes = FloatArray(4) // [worstClearance, frontNeed, sideNeed, rearNeed]

    fun reset() {
        leftFold = 0f
        rightFold = 0f
        leftFront = 0f; leftSide = 0f; leftRear = 0f
        rightFront = 0f; rightSide = 0f; rightRear = 0f
        hasLastPos = false
        hasColliderCache = false
        smoothTorchPitchBackDeg = 0f
        smoothTorchTipScale = 1f
    }

    /** Clears temporal smoothing for torch wall-clearance clamping (e.g., when torch is extinguished). */
    fun resetTorchWallClearance() {
        smoothTorchPitchBackDeg = 0f
        smoothTorchTipScale = 1f
    }

    fun solve(
        floor: DungeonFloor,
        heroX: Float,
        heroY: Float,
        heroZ: Float,
        heroYawRad: Float,
        extraSpinYawDeg: Float,
        rootX: Float,
        rootY: Float,
        rootZ: Float,
        pelvisYaw: Float,
        pelvisPitch: Float,
        pelvisRoll: Float,
        spineYaw: Float,
        spinePitch: Float,
        spineRoll: Float,
        baseLeftArmPitch: Float,
        baseLeftArmRoll: Float,
        baseLeftArmYaw: Float,
        baseLeftElbowPitch: Float,
        baseWeaponPitch: Float,
        baseWeaponRoll: Float,
        baseWeaponYaw: Float,
        baseRightArmPitch: Float,
        baseRightArmRoll: Float,
        baseRightArmYaw: Float,
        baseRightElbowPitch: Float,
        baseShieldPushZ: Float,
        baseShieldYaw: Float,
        hasWeapon: Boolean,
        weaponKind: WeaponKind,
        hasShield: Boolean,
        isBuckler: Boolean,
        holdingTorch: Boolean,
        holdingFlask: Boolean,
        swingActive: Boolean,
        enabled: Boolean,
        marginM: Float,
        maxElbowBendDeg: Float,
        dt: Float
    ) {
        outLeftArmPitch = baseLeftArmPitch
        outLeftArmRoll = baseLeftArmRoll
        outLeftArmYaw = baseLeftArmYaw
        outLeftElbowPitch = baseLeftElbowPitch
        outWeaponPitch = baseWeaponPitch

        outRightArmPitch = baseRightArmPitch
        outRightArmRoll = baseRightArmRoll
        outRightArmYaw = baseRightArmYaw
        outRightElbowPitch = baseRightElbowPitch
        outShieldPushZ = baseShieldPushZ
        outShieldYaw = baseShieldYaw
        outTorchPitchOffset = 0f

        if (!enabled) {
            reset()
            return
        }

        if (floor.generationId != lastGenId) {
            reset()
            lastGenId = floor.generationId
        } else if (hasLastPos) {
            val dx = heroX - lastHeroX
            val dz = heroZ - lastHeroZ
            if (dx * dx + dz * dz > 6.25f) {
                reset()
            }
        }
        lastHeroX = heroX
        lastHeroZ = heroZ
        hasLastPos = true

        val safeMargin = marginM.coerceIn(0.05f, 0.50f)
        val safeMaxElbow = maxElbowBendDeg.coerceIn(85f, 142f)
        val stepDt = dt.coerceIn(0f, 0.05f)

        // Collect colliders within ~2.3m once for both arms
        collectNearbyColliders(floor, heroX, heroZ, ignoreDestructibles = swingActive)
        hasColliderCache = !swingActive

        val totalYawDeg = heroYawRad * RAD_TO_DEG + extraSpinYawDeg
        val totalYawRad = totalYawDeg * DEG_TO_RAD

        // Build base transform up to spine center (exact match with HeroRenderer.draw)
        matIdentity(baseSpineMat)
        matTranslate(baseSpineMat, heroX, heroY, heroZ)
        matRotateY(baseSpineMat, totalYawDeg)
        matScale(baseSpineMat, HERO_RENDER_SCALE, HERO_RENDER_SCALE, HERO_RENDER_SCALE)
        matTranslate(baseSpineMat, rootX, 0.94f + rootY, rootZ)
        matRotateY(baseSpineMat, pelvisYaw)
        matRotateX(baseSpineMat, pelvisPitch)
        matRotateZ(baseSpineMat, pelvisRoll)
        matTranslate(baseSpineMat, 0f, 0.105f, 0f)
        matRotateY(baseSpineMat, spineYaw)
        matRotateX(baseSpineMat, spinePitch)
        matRotateZ(baseSpineMat, spineRoll)

        // 1. Solve LEFT arm (-X weapon arm)
        solveSingleArm(
            isLeft = true,
            floor = floor,
            heroY = heroY,
            totalYawRad = totalYawRad,
            baseArmPitch = baseLeftArmPitch,
            baseArmRoll = baseLeftArmRoll,
            baseArmYaw = baseLeftArmYaw,
            baseElbowPitch = baseLeftElbowPitch,
            baseItemPitch = baseWeaponPitch,
            baseItemRoll = baseWeaponRoll,
            baseItemYaw = baseWeaponYaw,
            baseShieldPushZ = 0f,
            hasWeapon = hasWeapon,
            weaponKind = weaponKind,
            hasShield = false,
            isBuckler = false,
            holdingTorch = false,
            holdingFlask = false,
            ignoreDestructibles = swingActive,
            marginM = safeMargin,
            maxElbowBendDeg = safeMaxElbow,
            dt = stepDt
        )

        // 2. Solve RIGHT arm (+X shield / torch / flask / free arm)
        solveSingleArm(
            isLeft = false,
            floor = floor,
            heroY = heroY,
            totalYawRad = totalYawRad,
            baseArmPitch = baseRightArmPitch,
            baseArmRoll = baseRightArmRoll,
            baseArmYaw = baseRightArmYaw,
            baseElbowPitch = baseRightElbowPitch,
            baseItemPitch = 0f,
            baseItemRoll = 0f,
            baseItemYaw = baseShieldYaw,
            baseShieldPushZ = baseShieldPushZ,
            hasWeapon = false,
            weaponKind = weaponKind,
            hasShield = hasShield && !holdingTorch && !holdingFlask,
            isBuckler = isBuckler,
            holdingTorch = holdingTorch,
            holdingFlask = holdingFlask,
            ignoreDestructibles = false,
            marginM = safeMargin,
            maxElbowBendDeg = safeMaxElbow,
            dt = stepDt
        )

        // 3. Torch-only flame-tip wall clearance: tilts torch shaft back slightly toward chest
        //    without altering regular combat stance, shield, attacks, or walk animations.
        if (holdingTorch) {
            updateTorchPitchClearance(floor, heroX, heroY, heroZ, stepDt)
        } else {
            smoothTorchPitchBackDeg = 0f
        }
    }

    private fun updateTorchPitchClearance(
        floor: DungeonFloor,
        heroX: Float,
        heroY: Float,
        heroZ: Float,
        dt: Float
    ) {
        // Reconstruct right-hand wrist + torch matrix from final solved pose
        matCopy(baseSpineMat, shoulderMat)
        matTranslate(shoulderMat, 0.244f, 0.435f, 0f)
        matCopy(shoulderMat, upperMat)
        matRotateX(upperMat, outRightArmPitch)
        matRotateZ(upperMat, outRightArmRoll)
        matRotateY(upperMat, outRightArmYaw)
        matCopy(upperMat, foreMat)
        matTranslate(foreMat, 0f, -0.31f, 0f)
        matRotateX(foreMat, outRightElbowPitch)
        matCopy(foreMat, wristMat)
        matTranslate(wristMat, 0f, -0.29f, 0f)
        matCopy(wristMat, itemMat)
        matTranslate(itemMat, 0.02f, -0.02f, 0.05f)
        matRotateX(itemMat, 108f + outTorchPitchOffset)
        matMulVec3(itemMat, 0f, TORCH_TIP_LOCAL_Y, 0f, ptScratch)

        val tipX = ptScratch[0]
        val tipY = ptScratch[1]
        val tipZ = ptScratch[2]
        queryNearestCollider(floor, tipX, tipY, tipY - heroY, tipZ, downReachM = 0.22f, ignoreDestructibles = false)
        val tipDist = sdfOut[0]

        var targetBackDeg = 0f
        if (tipDist < TORCH_WALL_CLEARANCE_M) {
            // Only tilt torch backward (-Z) when the wall/bar actually faces against the hero->tip vector
            val dx = tipX - heroX
            val dz = tipZ - heroZ
            val dLen = sqrt(dx * dx + dz * dz)
            val facingWall = if (dLen > 1e-4f) {
                (dx / dLen) * sdfOut[1] + (dz / dLen) * sdfOut[2]
            } else {
                -1f
            }
            if (facingWall < -0.15f) {
                val deficit = (TORCH_WALL_CLEARANCE_M - tipDist).coerceIn(0f, TORCH_WALL_CLEARANCE_M)
                val align = ((-facingWall - 0.15f) / 0.85f).coerceIn(0f, 1f)
                targetBackDeg = (deficit / TORCH_WALL_CLEARANCE_M) * align * TORCH_MAX_BACK_TILT_DEG
            }
        }

        if (dt > 0f) {
            val rate = if (targetBackDeg > smoothTorchPitchBackDeg) TORCH_PULL_IN_RATE else 1f / TORCH_WALL_SMOOTH_TAU_SEC
            smoothTorchPitchBackDeg += (targetBackDeg - smoothTorchPitchBackDeg) * dampAlpha(rate, dt)
            if (targetBackDeg == 0f && smoothTorchPitchBackDeg < 0.05f) smoothTorchPitchBackDeg = 0f
        } else {
            smoothTorchPitchBackDeg = targetBackDeg
        }

        if (smoothTorchPitchBackDeg > 0f) {
            outTorchPitchOffset -= smoothTorchPitchBackDeg
        }
    }

    /**
     * Checks the horizontal line from `(heroX, heroZ)` to `(tipX, tipZ)` using the existing
     * SDF collider cache ([queryNearestCollider]) and pulls the torch flame tip back along
     * the same line if it enters or approaches closer than [TORCH_WALL_CLEARANCE_M] to a wall,
     * prison bar, or solid obstacle.
     *
     * Pull-in is immediate so the flame never visibly clips geometry; recovery when stepping
     * away is smoothly damped over ~[TORCH_WALL_SMOOTH_TAU_SEC] s so the flame never snaps back.
     */
    fun clampTorchTipToWalls(
        floor: DungeonFloor,
        heroX: Float,
        heroY: Float,
        heroZ: Float,
        tipX: Float,
        tipY: Float,
        tipZ: Float,
        dt: Float,
        outTip3: FloatArray
    ): Boolean {
        val dx = tipX - heroX
        val dz = tipZ - heroZ
        val spanSq = dx * dx + dz * dz
        if (spanSq < 1e-6f) {
            outTip3[0] = tipX; outTip3[1] = tipY; outTip3[2] = tipZ
            return false
        }

        // Reuse the current frame's collider cache when already populated near the hero
        if (!hasColliderCache || floor.generationId != lastGenId ||
            (heroX - lastHeroX) * (heroX - lastHeroX) + (heroZ - lastHeroZ) * (heroZ - lastHeroZ) > 0.0025f
        ) {
            collectNearbyColliders(floor, heroX, heroZ, ignoreDestructibles = false)
            lastGenId = floor.generationId
            lastHeroX = heroX
            lastHeroZ = heroZ
            hasLastPos = true
            hasColliderCache = true
        }

        val relY = tipY - heroY
        var firstBlockedT = -1f
        for (i in 1..TORCH_RAY_SAMPLES) {
            val s = i.toFloat() / TORCH_RAY_SAMPLES.toFloat()
            val sx = heroX + dx * s
            val sz = heroZ + dz * s
            queryNearestCollider(floor, sx, tipY, relY, sz, downReachM = 0.22f, ignoreDestructibles = false)
            if (sdfOut[0] < TORCH_WALL_CLEARANCE_M) {
                firstBlockedT = s
                break
            }
        }

        val targetScale: Float
        if (firstBlockedT < 0f) {
            targetScale = 1f
        } else {
            var lo = 0f
            var hi = firstBlockedT
            queryNearestCollider(floor, heroX, tipY, relY, heroZ, downReachM = 0.22f, ignoreDestructibles = false)
            if (sdfOut[0] < TORCH_WALL_CLEARANCE_M) {
                targetScale = 0f
            } else {
                for (iter in 0 until 5) {
                    val mid = 0.5f * (lo + hi)
                    queryNearestCollider(floor, heroX + dx * mid, tipY, relY, heroZ + dz * mid, downReachM = 0.22f, ignoreDestructibles = false)
                    if (sdfOut[0] >= TORCH_WALL_CLEARANCE_M) lo = mid else hi = mid
                }
                targetScale = lo
            }
        }

        val stepDt = dt.coerceIn(0f, 0.05f)
        if (targetScale < smoothTorchTipScale || stepDt <= 0f) {
            smoothTorchTipScale = targetScale
        } else {
            smoothTorchTipScale += (targetScale - smoothTorchTipScale) * dampAlpha(1f / TORCH_WALL_SMOOTH_TAU_SEC, stepDt)
            if (targetScale == 1f && smoothTorchTipScale > 0.998f) smoothTorchTipScale = 1f
        }

        if (smoothTorchTipScale >= 1f) {
            outTip3[0] = tipX; outTip3[1] = tipY; outTip3[2] = tipZ
            return false
        }
        outTip3[0] = heroX + dx * smoothTorchTipScale
        outTip3[1] = tipY
        outTip3[2] = heroZ + dz * smoothTorchTipScale
        return true
    }

    private fun collectNearbyColliders(
        floor: DungeonFloor,
        heroX: Float,
        heroZ: Float,
        ignoreDestructibles: Boolean
    ) {
        nearObsCount = 0
        nearPropCount = 0
        nearChestCount = 0
        nearBrazierCount = 0

        val scanPad = 2.15f
        val obstacles = floor.obstacles
        for (i in obstacles.indices) {
            val o = obstacles[i]
            if (!o.alive) continue
            if (ignoreDestructibles && o.isDestructible) continue
            if (o.effectiveHeight < MIN_BLOCKER_HEIGHT_M) continue
            val (hx, hz) = o.boundingHalfExtents()
            if (abs(o.x - heroX) > hx + scanPad || abs(o.z - heroZ) > hz + scanPad) continue
            if (nearObsCount < MAX_NEAR_OBSTACLES) {
                nearObstacles[nearObsCount++] = o
            }
        }

        if (!ignoreDestructibles) {
            val props = floor.props
            for (i in props.indices) {
                val p = props[i]
                if (!p.alive) continue
                if (abs(p.x - heroX) > scanPad || abs(p.z - heroZ) > scanPad) continue
                if (nearPropCount < MAX_NEAR_PROPS) {
                    nearProps[nearPropCount++] = p
                }
            }
        }

        val chests = floor.chests
        for (i in chests.indices) {
            val c = chests[i]
            if (abs(c.x - heroX) > scanPad || abs(c.z - heroZ) > scanPad) continue
            if (nearChestCount < MAX_NEAR_CHESTS) {
                nearChests[nearChestCount++] = c
            }
        }

        val braziers = floor.braziers
        for (i in braziers.indices) {
            val b = braziers[i]
            if (!b.isFreeStanding) continue
            if (abs(b.x - heroX) > scanPad || abs(b.z - heroZ) > scanPad) continue
            if (nearBrazierCount < MAX_NEAR_BRAZIERS) {
                nearBraziers[nearBrazierCount++] = b
            }
        }
    }

    private fun solveSingleArm(
        isLeft: Boolean,
        floor: DungeonFloor,
        heroY: Float,
        totalYawRad: Float,
        baseArmPitch: Float,
        baseArmRoll: Float,
        baseArmYaw: Float,
        baseElbowPitch: Float,
        baseItemPitch: Float,
        baseItemRoll: Float,
        baseItemYaw: Float,
        baseShieldPushZ: Float,
        hasWeapon: Boolean,
        weaponKind: WeaponKind,
        hasShield: Boolean,
        isBuckler: Boolean,
        holdingTorch: Boolean,
        holdingFlask: Boolean,
        ignoreDestructibles: Boolean,
        marginM: Float,
        maxElbowBendDeg: Float,
        dt: Float
    ) {
        // 1. Evaluate un-bent pose (fold = 0)
        evaluateArmConfiguration(
            isLeft = isLeft,
            floor = floor,
            heroY = heroY,
            totalYawRad = totalYawRad,
            armPitch = baseArmPitch,
            armRoll = baseArmRoll,
            armYaw = baseArmYaw,
            elbowPitch = baseElbowPitch,
            weaponPitch = baseItemPitch,
            weaponRoll = baseItemRoll,
            weaponYaw = baseItemYaw,
            shieldPushZ = baseShieldPushZ,
            torchPitchOffset = 0f,
            hasWeapon = hasWeapon,
            weaponKind = weaponKind,
            hasShield = hasShield,
            isBuckler = isBuckler,
            holdingTorch = holdingTorch,
            holdingFlask = holdingFlask,
            ignoreDestructibles = ignoreDestructibles,
            marginM = marginM
        )
        val worstClearance0 = evalRes[0]
        val rawFront = evalRes[1]
        val rawSide = evalRes[2]
        val rawRear = evalRes[3]

        val curFrontPrev = if (isLeft) leftFront else rightFront
        val curSidePrev = if (isLeft) leftSide else rightSide
        val curRearPrev = if (isLeft) leftRear else rightRear
        val curFoldPrev = if (isLeft) leftFold else rightFold

        val dirAlpha = if (dt > 0f) dampAlpha(16f, dt) else 1f
        val targetFront: Float
        val targetSide: Float
        val targetRear: Float
        if (worstClearance0 < marginM) {
            targetFront = curFrontPrev + (rawFront - curFrontPrev) * dirAlpha
            targetSide = curSidePrev + (rawSide - curSidePrev) * dirAlpha
            targetRear = curRearPrev + (rawRear - curRearPrev) * dirAlpha
        } else {
            targetFront = curFrontPrev
            targetSide = curSidePrev
            targetRear = curRearPrev
        }

        val targetFold: Float
        if (worstClearance0 >= marginM) {
            targetFold = 0f
        } else {
            // Predictive anticipation ramp before contact + exact FK bisection to avoid wall/object clipping
            val approachFold = ((marginM - worstClearance0) / marginM).coerceIn(0f, 1f) * 0.44f
            var clearFold = 0f
            if (worstClearance0 < DESIRED_CLEARANCE_M) {
                var lo = 0f
                var hi = 1f
                // Check full bend first to avoid unnecessary bisection if saturated
                applyFoldToScratch(
                    isLeft = isLeft,
                    fold = 1f,
                    frontNeed = targetFront,
                    sideNeed = targetSide,
                    rearNeed = targetRear,
                    baseArmPitch = baseArmPitch,
                    baseArmRoll = baseArmRoll,
                    baseArmYaw = baseArmYaw,
                    baseElbowPitch = baseElbowPitch,
                    baseWeaponPitch = baseItemPitch,
                    baseShieldPushZ = baseShieldPushZ,
                    baseShieldYaw = baseItemYaw,
                    hasWeapon = hasWeapon,
                    hasShield = hasShield,
                    holdingTorch = holdingTorch,
                    maxElbowBendDeg = maxElbowBendDeg
                )
                evaluateArmConfiguration(
                    isLeft = isLeft,
                    floor = floor,
                    heroY = heroY,
                    totalYawRad = totalYawRad,
                    armPitch = evalArmPitch,
                    armRoll = evalArmRoll,
                    armYaw = evalArmYaw,
                    elbowPitch = evalElbowPitch,
                    weaponPitch = evalWeaponPitch,
                    weaponRoll = baseItemRoll,
                    weaponYaw = baseItemYaw,
                    shieldPushZ = evalShieldPushZ,
                    torchPitchOffset = evalTorchOffset,
                    hasWeapon = hasWeapon,
                    weaponKind = weaponKind,
                    hasShield = hasShield,
                    isBuckler = isBuckler,
                    holdingTorch = holdingTorch,
                    holdingFlask = holdingFlask,
                    ignoreDestructibles = ignoreDestructibles,
                    marginM = marginM
                )
                if (evalRes[0] < DESIRED_CLEARANCE_M) {
                    clearFold = 1f
                } else {
                    for (iter in 0 until 5) {
                        val mid = 0.5f * (lo + hi)
                        applyFoldToScratch(
                            isLeft = isLeft,
                            fold = mid,
                            frontNeed = targetFront,
                            sideNeed = targetSide,
                            rearNeed = targetRear,
                            baseArmPitch = baseArmPitch,
                            baseArmRoll = baseArmRoll,
                            baseArmYaw = baseArmYaw,
                            baseElbowPitch = baseElbowPitch,
                            baseWeaponPitch = baseItemPitch,
                            baseShieldPushZ = baseShieldPushZ,
                            baseShieldYaw = baseItemYaw,
                            hasWeapon = hasWeapon,
                            hasShield = hasShield,
                            holdingTorch = holdingTorch,
                            maxElbowBendDeg = maxElbowBendDeg
                        )
                        evaluateArmConfiguration(
                            isLeft = isLeft,
                            floor = floor,
                            heroY = heroY,
                            totalYawRad = totalYawRad,
                            armPitch = evalArmPitch,
                            armRoll = evalArmRoll,
                            armYaw = evalArmYaw,
                            elbowPitch = evalElbowPitch,
                            weaponPitch = evalWeaponPitch,
                            weaponRoll = baseItemRoll,
                            weaponYaw = baseItemYaw,
                            shieldPushZ = evalShieldPushZ,
                            torchPitchOffset = evalTorchOffset,
                            hasWeapon = hasWeapon,
                            weaponKind = weaponKind,
                            hasShield = hasShield,
                            isBuckler = isBuckler,
                            holdingTorch = holdingTorch,
                            holdingFlask = holdingFlask,
                            ignoreDestructibles = ignoreDestructibles,
                            marginM = marginM
                        )
                        if (evalRes[0] >= DESIRED_CLEARANCE_M) {
                            hi = mid
                        } else {
                            lo = mid
                        }
                    }
                    clearFold = hi
                }
            }
            targetFold = max(approachFold, clearFold).coerceIn(0f, 1f)
        }

        val foldRate = if (targetFold > curFoldPrev) FOLD_FLEX_RATE else FOLD_RELAX_RATE
        val newFold = if (dt > 0f) {
            curFoldPrev + (targetFold - curFoldPrev) * dampAlpha(foldRate, dt)
        } else {
            curFoldPrev
        }

        if (isLeft) {
            leftFold = newFold
            leftFront = targetFront
            leftSide = targetSide
            leftRear = targetRear
        } else {
            rightFold = newFold
            rightFront = targetFront
            rightSide = targetSide
            rightRear = targetRear
        }

        if (newFold > 0.001f) {
            applyFoldToScratch(
                isLeft = isLeft,
                fold = newFold,
                frontNeed = targetFront,
                sideNeed = targetSide,
                rearNeed = targetRear,
                baseArmPitch = baseArmPitch,
                baseArmRoll = baseArmRoll,
                baseArmYaw = baseArmYaw,
                baseElbowPitch = baseElbowPitch,
                baseWeaponPitch = baseItemPitch,
                baseShieldPushZ = baseShieldPushZ,
                baseShieldYaw = baseItemYaw,
                hasWeapon = hasWeapon,
                hasShield = hasShield,
                holdingTorch = holdingTorch,
                maxElbowBendDeg = maxElbowBendDeg
            )
            if (isLeft) {
                outLeftArmPitch = evalArmPitch
                outLeftArmRoll = evalArmRoll
                outLeftArmYaw = evalArmYaw
                outLeftElbowPitch = evalElbowPitch
                outWeaponPitch = evalWeaponPitch
            } else {
                outRightArmPitch = evalArmPitch
                outRightArmRoll = evalArmRoll
                outRightArmYaw = evalArmYaw
                outRightElbowPitch = evalElbowPitch
                outShieldPushZ = evalShieldPushZ
                outShieldYaw = evalShieldYaw
                outTorchPitchOffset = evalTorchOffset
            }
        }
    }

    private var evalArmPitch = 0f
    private var evalArmRoll = 0f
    private var evalArmYaw = 0f
    private var evalElbowPitch = 0f
    private var evalWeaponPitch = 0f
    private var evalShieldPushZ = 0f
    private var evalShieldYaw = 0f
    private var evalTorchOffset = 0f

    private fun applyFoldToScratch(
        isLeft: Boolean,
        fold: Float,
        frontNeed: Float,
        sideNeed: Float,
        rearNeed: Float,
        baseArmPitch: Float,
        baseArmRoll: Float,
        baseArmYaw: Float,
        baseElbowPitch: Float,
        baseWeaponPitch: Float,
        baseShieldPushZ: Float,
        baseShieldYaw: Float,
        hasWeapon: Boolean,
        hasShield: Boolean,
        holdingTorch: Boolean,
        maxElbowBendDeg: Float
    ) {
        val sideSign = if (isLeft) -1f else 1f
        val f = fold.coerceIn(0f, 1f)

        if (rearNeed > frontNeed + 0.22f) {
            // Obstacle behind the arm: nudge upper arm forward & bend elbow forward cleanly
            val rearElbow = -min(maxElbowBendDeg, 112f)
            val elbowK = smoothStep(0f, 0.85f, f)
            evalElbowPitch = min(baseElbowPitch, lerp(baseElbowPitch, rearElbow, elbowK))
            evalArmPitch = min(baseArmPitch, lerp(baseArmPitch, -24f, f * rearNeed))
            evalArmRoll = lerp(baseArmRoll, sideSign * 4f, f * sideNeed * 0.8f)
            evalArmYaw = lerp(baseArmYaw, -sideSign * 16f, f * sideNeed * 0.6f)
            evalWeaponPitch = if (hasWeapon) baseWeaponPitch - f * 8f else baseWeaponPitch
            evalShieldPushZ = baseShieldPushZ
            evalShieldYaw = baseShieldYaw
            evalTorchOffset = 0f
            return
        }

        // Obstacle ahead and/or on outer side:
        // 1. Elbow bends deeply first so forearm & hand fold upward clear of wall/object
        val bentElbowTarget = if (hasShield && !holdingTorch) {
            -min(maxElbowBendDeg, 122f)
        } else {
            -maxElbowBendDeg
        }
        val elbowK = smoothStep(0f, 0.82f, f)
        evalElbowPitch = min(baseElbowPitch, lerp(baseElbowPitch, bentElbowTarget, elbowK))

        // 2. Shoulder retracts slightly back when arm was reaching forward (not already raised overhead)
        if (baseArmPitch > -95f) {
            val pullTarget = when {
                holdingTorch -> -6f
                hasShield -> 12f
                else -> 14f
            }
            val shoulderWeight = (0.50f + 0.50f * frontNeed) * smoothStep(0.10f, 1.0f, f)
            evalArmPitch = max(baseArmPitch, lerp(baseArmPitch, pullTarget, shoulderWeight))
        } else {
            evalArmPitch = baseArmPitch
        }

        // 3. Tuck elbow inward toward ribs when brushing alongside an obstacle or pressing close
        val rollTarget = sideSign * 3f
        val rollWeight = (0.35f + 0.65f * sideNeed.coerceAtLeast(frontNeed * 0.55f)) * f
        evalArmRoll = lerp(baseArmRoll, rollTarget, rollWeight.coerceIn(0f, 1f))

        // 4. Turn forearm inward across chest (safe clearance from torso, pulls hand/item off outer/front wall)
        val crossYawMag = when {
            isLeft -> 28f
            holdingTorch -> 26f
            hasShield -> 36f
            else -> 28f
        }
        val crossTarget = -sideSign * crossYawMag
        val crossWeight = (0.45f + 0.55f * max(frontNeed, sideNeed)) * smoothStep(0.05f, 0.92f, f)
        evalArmYaw = lerp(baseArmYaw, crossTarget, crossWeight.coerceIn(0f, 1f))

        // 5. Held items stay gripped in the palm and tilt safely out of the wall
        evalWeaponPitch = if (isLeft && hasWeapon) {
            baseWeaponPitch - f * 15f
        } else {
            baseWeaponPitch
        }

        if (!isLeft && hasShield) {
            evalShieldPushZ = baseShieldPushZ * (1f - f * 0.80f)
            evalShieldYaw = baseShieldYaw - f * 16f
        } else {
            evalShieldPushZ = baseShieldPushZ
            evalShieldYaw = baseShieldYaw
        }

        // Keep held torch roughly upright in hand (relative to vertical) while tucked back
        if (!isLeft && holdingTorch) {
            val rawTorchTilt = evalArmPitch + evalElbowPitch + 108f
            val clampedTilt = rawTorchTilt.coerceIn(-20f, 8f)
            evalTorchOffset = (clampedTilt - rawTorchTilt) * f
        } else {
            evalTorchOffset = 0f
        }
    }

    /**
     * Computes exact FK world positions of elbow, forearm, hand, and held-item anchors,
     * checks signed distance to all nearby colliders, and writes:
     * `evalRes = [worstClearance, frontNeed, sideNeed, rearNeed]`.
     */
    private fun evaluateArmConfiguration(
        isLeft: Boolean,
        floor: DungeonFloor,
        heroY: Float,
        totalYawRad: Float,
        armPitch: Float,
        armRoll: Float,
        armYaw: Float,
        elbowPitch: Float,
        weaponPitch: Float,
        weaponRoll: Float,
        weaponYaw: Float,
        shieldPushZ: Float,
        torchPitchOffset: Float,
        hasWeapon: Boolean,
        weaponKind: WeaponKind,
        hasShield: Boolean,
        isBuckler: Boolean,
        holdingTorch: Boolean,
        holdingFlask: Boolean,
        ignoreDestructibles: Boolean,
        marginM: Float
    ) {
        val shoulderX = if (isLeft) -0.244f else 0.244f
        val sideSign = if (isLeft) -1f else 1f
        val itemDownReach = when {
            hasShield -> 0.40f
            hasWeapon -> 0.36f
            holdingTorch -> 0.22f
            else -> 0.30f
        }

        // Build shoulder -> upper arm -> forearm -> wrist chain matching HeroRenderer.drawArm
        matCopy(baseSpineMat, shoulderMat)
        matTranslate(shoulderMat, shoulderX, 0.435f, 0f)

        matCopy(shoulderMat, upperMat)
        matRotateX(upperMat, armPitch)
        matRotateZ(upperMat, armRoll)
        matRotateY(upperMat, armYaw)

        matCopy(upperMat, foreMat)
        matTranslate(foreMat, 0f, -0.31f, 0f)
        matRotateX(foreMat, elbowPitch)

        matCopy(foreMat, wristMat)
        matTranslate(wristMat, 0f, -0.29f, 0f)

        var worstClearance = Float.POSITIVE_INFINITY
        var sumNx = 0f
        var sumNz = 0f
        var sumW = 0f

        fun accumulateSample(wx: Float, wy: Float, wz: Float, rad: Float, weightScale: Float) {
            val relY = wy - heroY
            queryNearestCollider(floor, wx, wy, relY, wz, itemDownReach, ignoreDestructibles)
            val dist = sdfOut[0]
            val c = dist - rad
            if (c < worstClearance) worstClearance = c
            if (c < marginM) {
                val prox = ((marginM - c) / marginM).coerceIn(0f, 1.8f)
                val w = (prox * prox + (if (c < 0f) (-c) * 4f else 0f)) * weightScale
                sumNx += sdfOut[1] * w
                sumNz += sdfOut[2] * w
                sumW += w
            }
        }

        // 1. Elbow
        matMulVec3(upperMat, 0f, -0.31f, 0f, ptScratch)
        accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.068f, 0.85f)

        // 2. Mid-forearm
        matMulVec3(foreMat, 0f, -0.15f, 0f, ptScratch)
        accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.065f, 1.0f)

        // 3. Hand / Wrist
        matMulVec3(foreMat, 0f, -0.29f, 0f, ptScratch)
        accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.070f, 1.25f)

        // 4. Gauntlet / Fist forward knuckle point
        matMulVec3(foreMat, 0f, -0.35f, 0.02f, ptScratch)
        accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.062f, 1.20f)

        // 5. Held Item samples (staying inside hand/forearm frame)
        if (isLeft && hasWeapon) {
            matCopy(wristMat, itemMat)
            matTranslate(itemMat, -0.01f, -0.04f, 0.03f)
            matRotateX(itemMat, weaponPitch)
            matRotateZ(itemMat, weaponRoll)
            matRotateY(itemMat, weaponYaw)
            matRotateZ(itemMat, -90f)

            val midZ: Float
            val tipZ: Float
            when (weaponKind) {
                WeaponKind.SWORD -> { midZ = 0.36f; tipZ = 0.72f }
                WeaponKind.SABER -> { midZ = 0.34f; tipZ = 0.68f }
                WeaponKind.AXE -> { midZ = 0.42f; tipZ = 0.82f }
                WeaponKind.MACE -> { midZ = 0.34f; tipZ = 0.70f }
                WeaponKind.HALBERD -> { midZ = 0.54f; tipZ = 1.02f }
            }
            matMulVec3(itemMat, 0f, 0f, midZ, ptScratch)
            accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.048f, 0.90f)
            matMulVec3(itemMat, 0f, 0f, tipZ, ptScratch)
            accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.040f, 0.75f)
        } else if (!isLeft) {
            if (holdingTorch) {
                matCopy(wristMat, itemMat)
                matTranslate(itemMat, 0.02f, -0.02f, 0.05f)
                matRotateX(itemMat, 108f + torchPitchOffset)
                matMulVec3(itemMat, 0f, 0.22f, 0f, ptScratch)
                accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.055f, 1.0f)
                matMulVec3(itemMat, 0f, 0.44f, 0f, ptScratch)
                accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.072f, 1.15f)
            } else if (holdingFlask) {
                matMulVec3(wristMat, -0.02f, -0.04f, 0.06f, ptScratch)
                accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.055f, 0.85f)
            } else if (hasShield) {
                if (isBuckler) {
                    matMulVec3(wristMat, 0.075f, -0.02f, 0.06f + shieldPushZ, ptScratch)
                    accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.115f, 1.15f)
                } else {
                    matMulVec3(wristMat, 0.095f, 0.05f, 0.05f + shieldPushZ, ptScratch)
                    accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.110f, 1.10f)
                    matMulVec3(wristMat, 0.095f, -0.04f, 0.14f + shieldPushZ, ptScratch)
                    accumulateSample(ptScratch[0], ptScratch[1], ptScratch[2], 0.100f, 1.15f)
                }
            }
        }

        var frontNeed = 0f
        var sideNeed = 0f
        var rearNeed = 0f
        if (sumW > 1e-5f) {
            val len = sqrt(sumNx * sumNx + sumNz * sumNz)
            if (len > 1e-5f) {
                val wxN = sumNx / len
                val wzN = sumNz / len
                // Convert outward world normal into hero-local coordinates:
                // lx = wx*cos(yaw) - wz*sin(yaw); lz = wx*sin(yaw) + wz*cos(yaw)
                val cy = cos(totalYawRad)
                val sy = sin(totalYawRad)
                val pushLX = wxN * cy - wzN * sy
                val pushLZ = wxN * sy + wzN * cy
                // Wall ahead pushes hand toward -Z (pushLZ < 0)
                frontNeed = (-pushLZ).coerceIn(0f, 1f)
                // Wall behind pushes hand toward +Z (pushLZ > 0)
                rearNeed = pushLZ.coerceIn(0f, 1f)
                // Outer side wall pushes arm inward (-sideSign * pushLX > 0)
                sideNeed = (-sideSign * pushLX).coerceIn(0f, 1f)
            }
        }

        evalRes[0] = worstClearance
        evalRes[1] = frontNeed
        evalRes[2] = sideNeed
        evalRes[3] = rearNeed
    }

    /**
     * Queries minimum signed distance from `(qx, qyWorld, qz)` to all nearby colliders.
     * Writes `[signedDistMeters, outwardNormalX, outwardNormalZ]` into [sdfOut].
     */
    fun queryNearestCollider(
        floor: DungeonFloor,
        qx: Float,
        qyWorld: Float,
        qyRelGround: Float,
        qz: Float,
        downReachM: Float,
        ignoreDestructibles: Boolean = false
    ) {
        var bestDist = 100f
        var bestNx = 0f
        var bestNz = 1f

        // 1. Obstacles (walls, gates, doors, pillars, fences, graves, trees, boulders, elevated obstacles)
        for (i in 0 until nearObsCount) {
            val o = nearObstacles[i] ?: continue
            if (ignoreDestructibles && o.isDestructible) continue
            val effH = o.effectiveHeight
            val topWorld = o.baseY + effH
            if (effH < MIN_BLOCKER_HEIGHT_M || qyWorld > topWorld + downReachM || qyWorld < o.baseY - 0.12f) continue
            computeObstacleSdf(qx, qz, o)
            if (tmpSdfDist < bestDist) {
                bestDist = tmpSdfDist
                bestNx = tmpSdfNx
                bestNz = tmpSdfNz
            }
        }

        // 1b. Elevated Platforms (blocking side walls when platform top rises above sample world height)
        val plats = floor.platforms
        for (i in plats.indices) {
            val p = plats[i]
            if (qyWorld > p.topY + downReachM || qyWorld < p.baseY - 0.12f) continue
            if (p.topY - p.baseY < MIN_BLOCKER_HEIGHT_M) continue
            // Only collide against side wall if arm sample is actually below platform top surface (not standing atop it)
            if (qyWorld >= p.topY - 0.05f && qx >= p.minX && qx <= p.maxX && qz >= p.minZ && qz <= p.maxZ) continue
            computeAabbSdf(qx, qz, p.minX, p.minZ, p.maxX, p.maxZ)
            if (tmpSdfDist < bestDist) {
                bestDist = tmpSdfDist
                bestNx = tmpSdfNx
                bestNz = tmpSdfNz
            }
        }

        // 2. Props (crates / barrels)
        if (!ignoreDestructibles) {
            val isL1 = floor.level1 != null
            val crateHalf = LEVEL1_CONFIG.crateHalfSize
            val degToRad = PI.toFloat() / 180f
            for (i in 0 until nearPropCount) {
                val p = nearProps[i] ?: continue
                if (!p.alive) continue
                val propH = if (isL1 || p.kind == PropKind.CRATE) 0.64f else 0.68f
                if (qyRelGround > propH + downReachM) continue
                if (isL1 || p.kind == PropKind.CRATE) {
                    computeObbSdf(qx, qz, p.x, p.z, p.rotY * degToRad, crateHalf, crateHalf)
                } else {
                    computeCircleSdf(qx, qz, p.x, p.z, 0.27f)
                }
                if (tmpSdfDist < bestDist) {
                    bestDist = tmpSdfDist
                    bestNx = tmpSdfNx
                    bestNz = tmpSdfNz
                }
            }
        }

        // 3. Loot chests
        val chestW = LEVEL1_CONFIG.chestHalfWidth
        val chestD = LEVEL1_CONFIG.chestHalfDepth
        for (i in 0 until nearChestCount) {
            val c = nearChests[i] ?: continue
            if (qyRelGround > 0.65f + downReachM) continue
            computeObbSdf(qx, qz, c.x, c.z, c.yaw, chestW, chestD)
            if (tmpSdfDist < bestDist) {
                bestDist = tmpSdfDist
                bestNx = tmpSdfNx
                bestNz = tmpSdfNz
            }
        }

        // 4. Free-standing braziers / standing torches
        val torchR = LEVEL1_CONFIG.standingTorchRadius
        for (i in 0 until nearBrazierCount) {
            val b = nearBraziers[i] ?: continue
            if (qyRelGround > 1.85f + downReachM) continue
            computeCircleSdf(qx, qz, b.x, b.z, torchR)
            if (tmpSdfDist < bestDist) {
                bestDist = tmpSdfDist
                bestNx = tmpSdfNx
                bestNz = tmpSdfNz
            }
        }

        // 5. Dungeon / Greybox TILE_WALL cells & world bounds
        val cs = floor.cellSizeMeters
        if (floor.level1 != null) {
            val worldW = floor.width * cs
            val worldH = floor.height * cs
            if (qx < bestDist) { bestDist = qx; bestNx = 1f; bestNz = 0f }
            if (worldW - qx < bestDist) { bestDist = worldW - qx; bestNx = -1f; bestNz = 0f }
            if (qz < bestDist) { bestDist = qz; bestNx = 0f; bestNz = 1f }
            if (worldH - qz < bestDist) { bestDist = worldH - qz; bestNx = 0f; bestNz = -1f }
        } else {
            val cx = kotlin.math.floor(qx / cs).toInt()
            val cz = kotlin.math.floor(qz / cs).toInt()
            for (tz in (cz - 1)..(cz + 1)) {
                for (tx in (cx - 1)..(cx + 1)) {
                    if (!floor.isWalkable(tx, tz)) {
                        computeAabbSdf(qx, qz, tx * cs, tz * cs, (tx + 1) * cs, (tz + 1) * cs)
                        if (tmpSdfDist < bestDist) {
                            bestDist = tmpSdfDist
                            bestNx = tmpSdfNx
                            bestNz = tmpSdfNz
                        }
                    }
                }
            }
        }

        sdfOut[0] = bestDist
        sdfOut[1] = bestNx
        sdfOut[2] = bestNz
    }

    private var tmpSdfDist = 100f
    private var tmpSdfNx = 0f
    private var tmpSdfNz = 1f

    private fun computeCircleSdf(qx: Float, qz: Float, cx: Float, cz: Float, r: Float) {
        val dx = qx - cx
        val dz = qz - cz
        val len = sqrt(dx * dx + dz * dz)
        tmpSdfDist = len - r
        if (len > 1e-5f) {
            tmpSdfNx = dx / len
            tmpSdfNz = dz / len
        } else {
            tmpSdfNx = 0f
            tmpSdfNz = 1f
        }
    }

    private fun computeAabbSdf(qx: Float, qz: Float, minX: Float, minZ: Float, maxX: Float, maxZ: Float) {
        val cx = qx.coerceIn(minX, maxX)
        val cz = qz.coerceIn(minZ, maxZ)
        val dx = qx - cx
        val dz = qz - cz
        val outLenSq = dx * dx + dz * dz
        if (outLenSq > 1e-10f) {
            val outLen = sqrt(outLenSq)
            tmpSdfDist = outLen
            tmpSdfNx = dx / outLen
            tmpSdfNz = dz / outLen
            return
        }
        val dL = qx - minX
        val dR = maxX - qx
        val dT = qz - minZ
        val dB = maxZ - qz
        var minFace = dL
        var nx = -1f
        var nz = 0f
        if (dR < minFace) { minFace = dR; nx = 1f; nz = 0f }
        if (dT < minFace) { minFace = dT; nx = 0f; nz = -1f }
        if (dB < minFace) { minFace = dB; nx = 0f; nz = 1f }
        tmpSdfDist = -minFace
        tmpSdfNx = nx
        tmpSdfNz = nz
    }

    private fun computeObbSdf(qx: Float, qz: Float, bx: Float, bz: Float, yawRad: Float, halfW: Float, halfD: Float) {
        if (yawRad == 0f) {
            computeAabbSdf(qx, qz, bx - halfW, bz - halfD, bx + halfW, bz + halfD)
            return
        }
        val dx = qx - bx
        val dz = qz - bz
        val cNeg = cos(-yawRad)
        val sNeg = sin(-yawRad)
        val lx = dx * cNeg + dz * sNeg
        val lz = -dx * sNeg + dz * cNeg
        computeAabbSdf(lx, lz, -halfW, -halfD, halfW, halfD)
        val lnx = tmpSdfNx
        val lnz = tmpSdfNz
        val cw = cos(yawRad)
        val sw = sin(yawRad)
        tmpSdfNx = lnx * cw + lnz * sw
        tmpSdfNz = -lnx * sw + lnz * cw
    }

    private fun computeObstacleSdf(qx: Float, qz: Float, o: ObstacleSim) {
        if (o.kind == ObstacleKind.TREE_TRUNK) {
            computeCircleSdf(qx, qz, o.x, o.z, o.halfW)
            return
        }
        if ((o.kind == ObstacleKind.WOOD_FENCE || o.kind == ObstacleKind.IRON_FENCE) && o.gridX >= 0) {
            val lx = qx - o.x
            val lz = qz - o.z
            val postR = o.fencePostHalf()
            val stripT = o.fenceCollisionHalfThickness()
            val arm = o.cellHalfLen
            val m = o.fenceMask

            computeAabbSdf(lx, lz, -postR, -postR, postR, postR)
            var bestD = tmpSdfDist
            var bestNx = tmpSdfNx
            var bestNz = tmpSdfNz

            if ((m and ObstacleSim.FENCE_N) != 0) {
                computeAabbSdf(lx, lz, -stripT, -arm, stripT, 0f)
                if (tmpSdfDist < bestD) { bestD = tmpSdfDist; bestNx = tmpSdfNx; bestNz = tmpSdfNz }
            }
            if ((m and ObstacleSim.FENCE_S) != 0) {
                computeAabbSdf(lx, lz, -stripT, 0f, stripT, arm)
                if (tmpSdfDist < bestD) { bestD = tmpSdfDist; bestNx = tmpSdfNx; bestNz = tmpSdfNz }
            }
            if ((m and ObstacleSim.FENCE_W) != 0) {
                computeAabbSdf(lx, lz, -arm, -stripT, 0f, stripT)
                if (tmpSdfDist < bestD) { bestD = tmpSdfDist; bestNx = tmpSdfNx; bestNz = tmpSdfNz }
            }
            if ((m and ObstacleSim.FENCE_E) != 0) {
                computeAabbSdf(lx, lz, 0f, -stripT, arm, stripT)
                if (tmpSdfDist < bestD) { bestD = tmpSdfDist; bestNx = tmpSdfNx; bestNz = tmpSdfNz }
            }
            tmpSdfDist = bestD
            tmpSdfNx = bestNx
            tmpSdfNz = bestNz
            return
        }
        if (o.subBoxes.isNotEmpty()) {
            val dx = qx - o.x
            val dz = qz - o.z
            val lx: Float
            val lz: Float
            if (o.rotY != 0f) {
                val c = cos(-o.rotY)
                val s = sin(-o.rotY)
                lx = dx * c + dz * s
                lz = -dx * s + dz * c
            } else {
                lx = dx
                lz = dz
            }
            var bestD = Float.POSITIVE_INFINITY
            var bestNx = 0f
            var bestNz = 1f
            for (i in o.subBoxes.indices) {
                val b = o.subBoxes[i]
                computeAabbSdf(lx, lz, b.offsetX - b.halfW, b.offsetY - b.halfL, b.offsetX + b.halfW, b.offsetY + b.halfL)
                if (tmpSdfDist < bestD) {
                    bestD = tmpSdfDist
                    bestNx = tmpSdfNx
                    bestNz = tmpSdfNz
                }
            }
            tmpSdfDist = bestD
            if (o.rotY != 0f) {
                val cw = cos(o.rotY)
                val sw = sin(o.rotY)
                tmpSdfNx = bestNx * cw + bestNz * sw
                tmpSdfNz = -bestNx * sw + bestNz * cw
            } else {
                tmpSdfNx = bestNx
                tmpSdfNz = bestNz
            }
            return
        }
        computeObbSdf(qx, qz, o.x, o.z, o.rotY, o.halfW, o.halfD)
    }

    // Pure-Kotlin 4x4 column-major matrix operations matching android.opengl.Matrix
    private fun matIdentity(m: FloatArray) {
        for (i in 0 until 16) m[i] = 0f
        m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f
    }

    private fun matCopy(src: FloatArray, dst: FloatArray) {
        System.arraycopy(src, 0, dst, 0, 16)
    }

    private fun matTranslate(m: FloatArray, x: Float, y: Float, z: Float) {
        for (i in 0 until 4) {
            m[12 + i] += m[i] * x + m[4 + i] * y + m[8 + i] * z
        }
    }

    private fun matScale(m: FloatArray, sx: Float, sy: Float, sz: Float) {
        for (i in 0 until 4) {
            m[i] *= sx
            m[4 + i] *= sy
            m[8 + i] *= sz
        }
    }

    private fun matRotateX(m: FloatArray, deg: Float) {
        if (deg == 0f) return
        val rad = deg * DEG_TO_RAD
        val c = cos(rad)
        val s = sin(rad)
        for (i in 0 until 4) {
            val c1 = m[4 + i]
            val c2 = m[8 + i]
            m[4 + i] = c1 * c + c2 * s
            m[8 + i] = c1 * (-s) + c2 * c
        }
    }

    private fun matRotateY(m: FloatArray, deg: Float) {
        if (deg == 0f) return
        val rad = deg * DEG_TO_RAD
        val c = cos(rad)
        val s = sin(rad)
        for (i in 0 until 4) {
            val c0 = m[i]
            val c2 = m[8 + i]
            m[i] = c0 * c + c2 * (-s)
            m[8 + i] = c0 * s + c2 * c
        }
    }

    private fun matRotateZ(m: FloatArray, deg: Float) {
        if (deg == 0f) return
        val rad = deg * DEG_TO_RAD
        val c = cos(rad)
        val s = sin(rad)
        for (i in 0 until 4) {
            val c0 = m[i]
            val c1 = m[4 + i]
            m[i] = c0 * c + c1 * s
            m[4 + i] = c0 * (-s) + c1 * c
        }
    }

    private fun matMulVec3(m: FloatArray, x: Float, y: Float, z: Float, out: FloatArray) {
        out[0] = m[0] * x + m[4] * y + m[8] * z + m[12]
        out[1] = m[1] * x + m[5] * y + m[9] * z + m[13]
        out[2] = m[2] * x + m[6] * y + m[10] * z + m[14]
    }

    private fun dampAlpha(rate: Float, dt: Float): Float =
        (1f - exp(-rate * dt)).coerceIn(0f, 1f)

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    companion object {
        const val TORCH_WALL_CLEARANCE_M = 0.30f
        const val TORCH_WALL_SMOOTH_TAU_SEC = 0.15f

        private const val TORCH_TIP_LOCAL_Y = 0.56f
        private const val TORCH_MAX_BACK_TILT_DEG = 38f
        private const val TORCH_PULL_IN_RATE = 24f
        private const val TORCH_RAY_SAMPLES = 4

        private const val HERO_RENDER_SCALE = 0.92f
        private const val MIN_BLOCKER_HEIGHT_M = 0.45f
        private const val DESIRED_CLEARANCE_M = 0.03f
        private const val FOLD_FLEX_RATE = 22f
        private const val FOLD_RELAX_RATE = 10f

        private const val MAX_NEAR_OBSTACLES = 48
        private const val MAX_NEAR_PROPS = 24
        private const val MAX_NEAR_CHESTS = 16
        private const val MAX_NEAR_BRAZIERS = 16

        private const val DEG_TO_RAD = 0.017453292f
        private const val RAD_TO_DEG = 57.29578f
    }
}
