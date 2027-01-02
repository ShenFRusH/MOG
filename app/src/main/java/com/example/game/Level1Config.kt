package com.example.game

/**
 * Pure data & configuration constants for Location 1 «Кладбище» (Release 1.2.2).
 *
 * Coordinate convention across config, generator, and pure level data:
 * - Ground plane: X (east) / Y (north-south) in meters
 * - Vertical axis: +Z up in meters
 *
 * Note: Any conversion to OpenGL's +Y-up space `(x, y, z) -> (x, z, y)` happens strictly
 * inside the rendering layer (`gl/`).
 */
class Level1Config {
    val cellSizeMeters: Float = 1.0f

    // 14x14 Sector Grid (6x6) on fixed 98x104 Map (2-cell L/R/T margins, 2-cell gaps, 8-cell damper)
    val sectorSizeCells: Int = SECTOR_SIZE_CELLS
    val sectorRoadRingCells: Int = 0
    val sectorPGraves: Float = 0.60f
    val sectorPTrees: Float = 0.30f
    val sectorPEmpty: Float = 0.10f
    val spawnDamperZoneCells: Int = SPAWN_DAMPER_ZONE_CELLS

    val heightAmplitudeMeters: Float = 0.40f
    val maxSlopeDeg: Float = 25.0f
    val outerSkirtCells: Int = 12

    // Landmarks (in grid cells)
    val cryptWidthCells: Int = 4
    val cryptDepthCells: Int = 6
    val cryptGateWidthCells: Int = 2
    val cryptGateHp: Float = 70f
    val cryptStairStepHeight: Float = 0.20f
    val cryptStairStepLength: Float = 0.25f
    val cryptStairStepCount: Int = 14

    val storehouseWidthCells: Int = 4
    val storehouseDepthCells: Int = 4
    val storehouseDoorHp: Float = 50f
    val storehouseChestCount: Int = 2

    // Blocks (14x14 single or 30x14 / 14x30 merged sectors including 2-cell gap)
    val graveBlockShortMinCells: Int = 14
    val graveBlockShortMaxCells: Int = 14
    val graveBlockLongMinCells: Int = 14
    val graveBlockLongMaxCells: Int = 30
    val gravePlotShortCells: Int = 2
    val gravePlotLongCells: Int = 3
    val graveFillProb: Float = 0.70f
    val graveShovelChance: Float = 0.05f
    val graveVariantCount: Int = 6
    val graveMaxColliderWidthCells: Float = 0.6f
    val graveMaxColliderLengthCells: Float = 1.6f
    val woodFenceHp: Float = 15f
    // Uniform fence height for all block fence cells including corners (v1.2.3)
    val fenceHeight: Float = 1.15f
    val fenceTorchMountOffset: Float = 1.58f
    val fenceTorchStandSize: Float = 0.06f
    // Exact rendered fence dimensions (half-thickness/half-size in meters, v1.2.2)
    val ironFenceRailHalfThickness: Float = 0.035f // 0.07m visual rail
    val woodFenceRailHalfThickness: Float = 0.040f // 0.08m visual rail
    val ironFencePostHalf: Float = 0.060f          // 0.12m visual post
    val woodFencePostHalf: Float = 0.075f          // 0.15m visual post
    val cornerTorchPostHalf: Float = 0.100f        // 0.20m visual corner post
    val fenceStripHalfThickness: Float = 0.035f
    val standingTorchRadius: Float = 0.090f        // 0.18m visual base collar

    // Exact rendered crate & chest half-dimensions (meters, v1.2.2)
    val crateHalfSize: Float = 0.290f              // 0.58m x 0.58m visual crate
    val chestHalfWidth: Float = 0.460f             // 0.92m visual chest width
    val chestHalfDepth: Float = 0.310f             // 0.62m visual chest depth

    // Enemy A* navigation grid resolution (4 subdivisions = 0.25 cell = 0.50m)
    val navGridSubdivisions: Int = 4

    val treeBlockPlotsMin: Int = 7 // 7*2 = 14 cells (full 14x14 sector)
    val treeBlockPlotsMax: Int = 7
    val treeFillProb: Float = 0.28f
    val treeSectorBushProb: Float = 0.50f
    val treeTrunkRadiusMeters: Float = 0.30f

    // Crates in groups of 3 at nearest-to-spawn corner of grave blocks & yard chests (no barrels on Level 1)
    val crateHp: Float = 20f
    val crateBandageChance: Float = 0.25f
    val cratesPerGraveBlock: Int = 3
    val yardCrateMin: Int = 16
    val yardCrateMax: Int = 26
    val yardChestMin: Int = 2
    val yardChestMax: Int = 4

    // Enemies (Level 1: 3..5 wolves per tree block, 2 gravediggers per cemetery, 2 knights patrolling landmarks)
    val houndPackMin: Int = 3
    val houndPackMax: Int = 5
    val packSizeMin: Int = 3
    val packSizeMax: Int = 5
    val gravediggersPerGraveBlock: Int = 2
    val gravediggerMin: Int = 2
    val gravediggerMax: Int = 2
    val armoredGuardCount: Int = 2
    val enemyMinDistFromSpawnCells: Int = 15
    // Rare lethal lightning event on Level 1 (5% chance, 1..3 min, 1.5s warning, 4-block radius)
    val lightningEventChance: Float = 0.05f
    val lightningMinDelaySec: Float = 60f
    val lightningMaxDelaySec: Float = 180f
    val lightningWarningSec: Float = 1.5f
    val lightningRadiusM: Float = 4.0f
    val enemyMaxAggroRadiusCells: Float = 12f
    val enemyDefaultAggroRadiusCells: Float = 8.5f

    // Distance-based NPC group activation, leash & spatial grid
    val groupActivateRadiusM: Float = 30.0f
    val groupDeactivateRadiusM: Float = 40.0f
    val npcFullAiRadiusM: Float = 18.0f
    val npcFullAiHz: Float = 10.0f
    val npcIdleHz: Float = 4.0f
    val groupLeashRadiusM: Float = 25.0f
    val groupLeashTimeoutSec: Float = 6.0f
    val spatialGridCellM: Float = 8.0f

    // Wolf PackBrain (ring surround, attack tokens, smooth steering & leap-retreat)
    val packDecisionHz: Float = 6.0f
    val packAlertSec: Float = 0.20f
    val packRingRadiusM: Float = 2.60f
    val packSlotMinRadiusM: Float = 1.80f
    val packSlotObstacleAngleDeg: Float = 20.0f
    val packSlotReassignSec: Float = 1.80f
    val packAttackPauseMinSec: Float = 0.00f
    val packAttackPauseMaxSec: Float = 0.18f
    val packArcThresholdDeg: Float = 45.0f
    val packBrakeGain: Float = 4.5f
    val packSlotStopDistM: Float = 0.25f
    val packSlotResumeDistM: Float = 0.60f
    val packWolfMinSepM: Float = 0.80f
    val packPathCooldownSec: Float = 0.45f
    val packRingCenterSmoothRate: Float = 7.5f
    val showPackDebug: Boolean = false
    val houndTrailEnabled: Boolean = true
    val houndTrailPoints: Int = 7
    val houndTrailDurationSec: Float = 0.32f
    val houndTrailAlpha: Float = 0.72f

    // Offhand Torch mechanic (light from any map torch)
    val torchPickupRadiusCells: Float = 1.5f
    val torchSwapDurationSec: Float = 0.35f
    val torchLitLightRadiusCells: Float = 7.4f
    val torchDimLightRadiusCells: Float = 1.8f
    val envTorchLightRadiusCells: Float = 7.0f
    val maxDynamicLights: Int = 5
    val lightFadeDurationSec: Float = 0.30f

    // Ground fog, terrain micro-detail & 3-slice 3D collision cutout
    val fogGroundEnabled: Boolean = true
    val fogGroundHeight: Float = 1.12f
    val fogLayerHeightFrac: Float = 0.37f
    val fogGroundDensity: Float = 0.70f
    val fogGroundMaxAlpha: Float = 0.80f
    val heroClearRadiusCells: Float = 0.91f
    val heroClearInnerFrac: Float = 0.03f
    val heroClearMinVisibility: Float = 0.45f
    val heroTrailEnabled: Boolean = true
    val heroTrailRadiusM: Float = 0.43f
    val heroTrailFadeSec: Float = 2.47f
    val heroTrailEdgeSoftnessM: Float = 0.83f
    val heroTrailMinVisibility: Float = 0.27f
    val heroTrailSampleStepM: Float = 0.66f
    val groundMistStrength: Float = 0.00f
    val fogDriftSpeed: Float = 0.00f
    val fogColorR: Float = 0.55f
    val fogColorG: Float = 0.62f
    val fogColorB: Float = 0.72f
    val groundDetail: Boolean = true

    // 3D 3-slice static fog collision & soft contour (v1.2.12)
    val fogCollisionEnabled: Boolean = true
    val fogCollisionSliceLowY: Float = 0.18f
    val fogCollisionSliceMidY: Float = 0.50f
    val fogCollisionSliceHighY: Float = 1.16f
    val fogCutFadeWidthM: Float = 0.86f
    val fogCutInnerOffsetM: Float = -0.10f
    val fogCutNoiseBreakup: Float = 0.24f
    val fogCutMinVisibility: Float = 0.20f

    // Moonlight & clear dusk exposure
    val moonIntensity: Float = 0.63f
    val ambientIntensity: Float = 0.18f
    val exposure: Float = 0.88f
    val minBrightnessFloor: Float = 0.045f

    // Distance fog (silhouettes clearly readable at 15 cells = 30 m without torch)
    val distFogDensity: Float = 3.11f
    val fogStartTorch: Float = 26.0f
    val fogEndTorch: Float = 48.0f
    val fogStartDim: Float = 5.0f
    val fogEndDim: Float = 38.9f

    // Line-of-sight truncated cone cutaway (narrows at hero feet), roof fade, Room Fog of War & wall torch occlusion (v1.2.13)
    val cutEnabled: Boolean = true
    val cutConeHeroRadiusM: Float = CUT_CONE_HERO_RADIUS_M
    val cutConeScreenRadiusM: Float = CUT_CONE_SCREEN_RADIUS_M
    val cutConeInsideScale: Float = CUT_CONE_INSIDE_SCALE
    val cutConeRimM: Float = CUT_CONE_RIM_M
    val cutBehindGuardM: Float = CUT_BEHIND_GUARD_M
    val cutFadeSec: Float = CUT_FADE_SEC
    val cutHeroMarginM: Float = CUT_HERO_MARGIN_M
    val roofFadeSec: Float = ROOF_FADE_SEC
    val roomFogEnabled: Boolean = true
    val torchWallOcclusionEnabled: Boolean = true

    // Procedural Arm & Held-Item Wall/Object Collision Bending (v1.2.14)
    val armCollisionEnabled: Boolean = true
    val armCollisionMarginM: Float = ARM_COLLISION_MARGIN_M
    val armMaxElbowBendDeg: Float = ARM_MAX_ELBOW_BEND_DEG

    // Vertical Movement & Polygon Testing Arena (v1.2.15)
    val jumpEnabled: Boolean = true
    val verticalGravity: Float = 17.4f
    val jumpVelocity: Float = 4.6f
    val maxStepUpHeightM: Float = 0.25f
    val maxWalkableSlopeDeg: Float = 24f
    val stairSnapDistM: Float = 0.41f
    val stepSmoothRate: Float = 10.3f
    val dummyAttacksEnabled: Boolean = true
    val showVerticalDebug: Boolean = false

    // Trajectory + Motion Matching locomotion (v1.2.20)
    val motionMatchingEnabled: Boolean = true
    val mmWalkSpeedMps: Float = 1.89f
    val mmMaxRunSpeedMps: Float = 2.46f
    val mmWalkRunStickSplit: Float = 0.48f
    val mmAccelMps2: Float = 8.1f
    val mmDecelMps2: Float = 7.1f
    val mmTurnRateDeg: Float = 559f
    val mmTrajHorizonSec: Float = 1.03f
    val mmVelDampRate: Float = 5.5f
    val mmYawSmoothRate: Float = 18.7f
    val mmPivotDotThreshold: Float = -0.34f
    val mmPivotTurnBoost: Float = 0.12f
    val mmBankMaxDeg: Float = 11.5f
    val mmBankSmoothRate: Float = 16.3f
    val mmCoastYawScale: Float = 0.85f
    val mmWallVelBlend: Float = 0.39f
    val mmTrajWeight: Float = 0.73f
    val mmPoseWeight: Float = 2.03f
    val mmContinuingBias: Float = 0.56f
    val mmSameClipJumpPenalty: Float = 1.25f
    val mmSearchIntervalSec: Float = 0.103f
    val mmRunSpeedThresholdMps: Float = 2.15f
    val mmRunSpeedHystMps: Float = 0.05f
    val mmPivotCooldownSec: Float = 0.97f
    val mmInertialHalfLifeSec: Float = 0.100f
    val mmFootLockEnabled: Boolean = true
    val mmFootLockMaxStretchM: Float = 0.14f
    val mmFootLockContactThreshold: Float = 0.88f
    val mmBankLeanScale: Float = 1.15f
    val mmMaxTorsoPitchDeg: Float = 18.0f
    val mmMaxTorsoRollDeg: Float = 6.2f
    val mmMaxTorsoOffsetM: Float = 0.20f
    val mmMaxPelvisFootDistM: Float = 0.37f
    val mmAutoStepDistM: Float = 0.33f
    val mmForwardLeanDeg: Float = -1.2f
    val mmStrideScale: Float = 1.34f
    val mmKneeLiftScale: Float = 1.21f
    val mmArmSwingScale: Float = 0.40f
    val mmPelvisYawScale: Float = 0.99f
    val mmRootBobScale: Float = 1.03f
    val mmVerticalTrajEnabled: Boolean = true
    val mmShowTrajectoryDebug: Boolean = false

    // Step-based floor locomotion & continuous profiles (v1.2.17)
    val stepMoveEnabled: Boolean = false
    val stepLengthM: Float = 0.46f
    val stepDurationSec: Float = 0.28f
    val stepRipple: Float = 0.04f
    val stepSettleSec: Float = 0.21f
    val stepCommitPhase: Float = 0.58f
    val stickStartThreshold: Float = 0.35f
    val stickHoldThreshold: Float = 0.15f
    val stepTurnRateDeg: Float = 472f
    val stepTurnRateRad: Float = 8.238f

    // Path-driven gait, pose blending & camera follow
    val gaitK0Deg: Float = 16f
    val gaitK1Deg: Float = 73f
    val gaitRootBounceM: Float = 0.023f
    val gaitRootSwayM: Float = 0.040f
    val gaitPelvisYawDeg: Float = 10.2f
    val gaitArmSwingDeg: Float = 7.6f
    val poseBlendSec: Float = 0.07f
    val cameraFollowTauSec: Float = 0.15f

    // 3-phase Dash (prep half-step -> burst -> inertia step) with full i-frames
    val dashPrepDistM: Float = 0.475f
    val dashPrepSec: Float = 0.1593f
    val dashBurstDistM: Float = 0.82f
    val dashBurstSec: Float = 0.11f
    val dashRecoveryDistM: Float = 0.95f
    val dashRecoverySec: Float = 0.3186f

    // 3-phase Jump (prep half-step -> locked leap -> inertia step)
    val jumpPrepDistM: Float = 0.475f
    val jumpPrepSec: Float = 0.3488f
    val jumpAirDistM: Float = 1.44f
    val jumpRecoveryDistM: Float = 0.95f
    val jumpRecoverySec: Float = 0.6976f

    // Melee Auto-Aim (v1.2.1)
    val autoAimExtraRangeCells: Float = 1.0f
    val autoAimConeHalfDeg: Float = 45.0f
    val autoAimTurnSec: Float = 0.10f

    // Culling, Shadow & Chunking Budgets (v1.2.7)
    val torchCullRadiusMeters: Float = 56.0f
    val treeCullRadiusMeters: Float = 34.0f
    val obstacleCullRadiusMeters: Float = 34.0f
    val propCullRadiusMeters: Float = 30.0f
    val chestCullRadiusMeters: Float = 30.0f
    val enemyCullRadiusMeters: Float = 38.0f
    val shadowRadiusMeters: Float = 7.2f
    val shadowRebuildMoveThresholdMeters: Float = 0.25f
    val terrainChunkSizeCells: Int = 16
    val spatialChunkSizeCells: Int = 14

    // Compatibility convenience accessors in meters
    val torchLitLightRadius: Float get() = torchLitLightRadiusCells * cellSizeMeters
    val torchDimLightRadius: Float get() = torchDimLightRadiusCells * cellSizeMeters
    val envTorchLightRadius: Float get() = envTorchLightRadiusCells * cellSizeMeters
    val torchPickupRadiusMeters: Float get() = torchPickupRadiusCells * cellSizeMeters

    companion object {
        const val MAP_WIDTH_CELLS = 98
        const val MAP_HEIGHT_CELLS = 104
        const val SECTOR_COLS = 6
        const val SECTOR_ROWS = 6
        const val SECTOR_SIZE_CELLS = 14
        const val SECTOR_GAP_CELLS = 2
        const val PERIMETER_MARGIN_CELLS = 2
        const val SPAWN_DAMPER_ZONE_CELLS = 8
        const val CUT_CONE_HERO_RADIUS_M = 0.65f
        const val CUT_CONE_SCREEN_RADIUS_M = 5.50f
        const val CUT_CONE_INSIDE_SCALE = 1.35f
        const val CUT_CONE_RIM_M = 0.12f
        const val CUT_BEHIND_GUARD_M = 0.18f
        const val CUT_FADE_SEC = 0.20f
        const val CUT_HERO_MARGIN_M = 0.28f
        const val ROOF_FADE_SEC = 0.25f
        const val ARM_COLLISION_MARGIN_M = 0.28f
        const val ARM_MAX_ELBOW_BEND_DEG = 105f

        // Simulation, AI, A*, and HUD pacing constants (v1.2.10)
        const val SIM_HZ = 60
        const val MAX_SIM_STEPS_PER_FRAME = 3
        const val AI_UPDATE_INTERVAL_STEPS = 4
        const val MAX_PATH_CALCS_PER_STEP = 2
        const val HUD_EMIT_INTERVAL_MS = 67L
    }
}

/** Mutable thread-safe runtime debug sliders & visual/perf toggles for Location 1 (v1.2.7). */
data class Level1RuntimeDebugState(
    val moonIntensity: Float = LEVEL1_CONFIG.moonIntensity,
    val ambientIntensity: Float = LEVEL1_CONFIG.ambientIntensity,
    val exposure: Float = LEVEL1_CONFIG.exposure,
    val fogGroundEnabled: Boolean = LEVEL1_CONFIG.fogGroundEnabled,
    val fogGroundHeight: Float = LEVEL1_CONFIG.fogGroundHeight,
    val fogLayerHeightFrac: Float = LEVEL1_CONFIG.fogLayerHeightFrac,
    val fogGroundDensity: Float = LEVEL1_CONFIG.fogGroundDensity,
    val fogGroundMaxAlpha: Float = LEVEL1_CONFIG.fogGroundMaxAlpha,
    val heroClearRadiusCells: Float = LEVEL1_CONFIG.heroClearRadiusCells,
    val heroClearInnerFrac: Float = LEVEL1_CONFIG.heroClearInnerFrac,
    val heroClearMinVisibility: Float = LEVEL1_CONFIG.heroClearMinVisibility,
    val heroTrailEnabled: Boolean = LEVEL1_CONFIG.heroTrailEnabled,
    val heroTrailRadiusM: Float = LEVEL1_CONFIG.heroTrailRadiusM,
    val heroTrailFadeSec: Float = LEVEL1_CONFIG.heroTrailFadeSec,
    val heroTrailEdgeSoftnessM: Float = LEVEL1_CONFIG.heroTrailEdgeSoftnessM,
    val heroTrailMinVisibility: Float = LEVEL1_CONFIG.heroTrailMinVisibility,
    val heroTrailSampleStepM: Float = LEVEL1_CONFIG.heroTrailSampleStepM,
    val groundMistStrength: Float = LEVEL1_CONFIG.groundMistStrength,
    val fogDriftSpeed: Float = LEVEL1_CONFIG.fogDriftSpeed,
    val distFogDensity: Float = LEVEL1_CONFIG.distFogDensity,
    val fogStartDim: Float = LEVEL1_CONFIG.fogStartDim,
    val fogEndDim: Float = LEVEL1_CONFIG.fogEndDim,
    val fogCollisionEnabled: Boolean = LEVEL1_CONFIG.fogCollisionEnabled,
    val fogCollisionVisualize: Boolean = false,
    val fogCollisionSliceLowY: Float = LEVEL1_CONFIG.fogCollisionSliceLowY,
    val fogCollisionSliceMidY: Float = LEVEL1_CONFIG.fogCollisionSliceMidY,
    val fogCollisionSliceHighY: Float = LEVEL1_CONFIG.fogCollisionSliceHighY,
    val fogCutFadeWidthM: Float = LEVEL1_CONFIG.fogCutFadeWidthM,
    val fogCutInnerOffsetM: Float = LEVEL1_CONFIG.fogCutInnerOffsetM,
    val fogCutNoiseBreakup: Float = LEVEL1_CONFIG.fogCutNoiseBreakup,
    val fogCutMinVisibility: Float = LEVEL1_CONFIG.fogCutMinVisibility,
    val playerTorchRadiusCells: Float = LEVEL1_CONFIG.torchLitLightRadiusCells,
    val envTorchRadiusCells: Float = LEVEL1_CONFIG.envTorchLightRadiusCells,
    val maxDynamicLights: Int = 4,
    val groundDetail: Boolean = LEVEL1_CONFIG.groundDetail,
    val showCollisions: Boolean = false,
    val showSectorGrid: Boolean = false,
    val showAutoAimRadius: Boolean = false,
    val showCutDebug: Boolean = false,

    // Single Camera-Ray Truncated Cone Cutaway, Roof Fade, Interior Fog of War & Wall-Blocked Torch Light (v1.2.13)
    val cutEnabled: Boolean = LEVEL1_CONFIG.cutEnabled,
    val cutConeHeroRadiusM: Float = LEVEL1_CONFIG.cutConeHeroRadiusM,
    val cutConeScreenRadiusM: Float = LEVEL1_CONFIG.cutConeScreenRadiusM,
    val cutConeInsideScale: Float = LEVEL1_CONFIG.cutConeInsideScale,
    val cutConeRimM: Float = LEVEL1_CONFIG.cutConeRimM,
    val cutBehindGuardM: Float = LEVEL1_CONFIG.cutBehindGuardM,
    val cutFadeSec: Float = LEVEL1_CONFIG.cutFadeSec,
    val cutHeroMarginM: Float = LEVEL1_CONFIG.cutHeroMarginM,
    val roofFadeSec: Float = LEVEL1_CONFIG.roofFadeSec,
    val roomFogEnabled: Boolean = LEVEL1_CONFIG.roomFogEnabled,
    val torchWallOcclusionEnabled: Boolean = LEVEL1_CONFIG.torchWallOcclusionEnabled,

    // Procedural Arm & Held-Item Wall/Object Collision Bending (v1.2.14)
    val armCollisionEnabled: Boolean = LEVEL1_CONFIG.armCollisionEnabled,
    val armCollisionMarginM: Float = LEVEL1_CONFIG.armCollisionMarginM,
    val armMaxElbowBendDeg: Float = LEVEL1_CONFIG.armMaxElbowBendDeg,

    // Profiling Debug-HUD (OFF by default) & Scene A/B Toggles
    val perfDebugHudEnabled: Boolean = false,
    val perfShadowsEnabled: Boolean = false,
    val perfNormalMapsEnabled: Boolean = true,
    val perfFencesEnabled: Boolean = true,
    val perfTreesEnabled: Boolean = true,
    val perfEnemiesEnabled: Boolean = true,
    val perfEnemySkinned: Boolean = true,
    val perfHeroSkinned: Boolean = true,
    val debugShowWallCategories: Boolean = false,

    // Optimization Feature Flags (Steps B & C, all ON by default)
    val perfMergedFence: Boolean = true,
    val perfMergedTrees: Boolean = true,
    val perfChunkCulling: Boolean = true,
    val perfTerrainChunks: Boolean = true,
    val perfFogOptimized: Boolean = true,
    val perfShadowOpt: Boolean = true,
    val perfLightShaderOpt: Boolean = true,
    val perfStaticBatching: Boolean = true,

    // Decoupled Sim, AI, A*, HUD, Frame Pacing & Eco Flags (v1.2.10, all ON by default)
    val perfFixedTimestep: Boolean = true,
    val perfStaggeredAi: Boolean = true,
    val perfAllocFreeAstar: Boolean = true,
    val perfHudThrottle: Boolean = true,
    val perfChoreographerPacing: Boolean = true,
    val perfSurfaceFrameRate: Boolean = true,
    val perfEcoRenderScale: Boolean = true,
    val perfEcoShadowSkip: Boolean = true,
    val perfEcoFogSingleLayer: Boolean = true,
    val perfAdpf: Boolean = true,

    // Vertical Movement & Polygon Testing Arena (v1.2.15)
    val jumpEnabled: Boolean = LEVEL1_CONFIG.jumpEnabled,
    val verticalGravity: Float = LEVEL1_CONFIG.verticalGravity,
    val jumpVelocity: Float = LEVEL1_CONFIG.jumpVelocity,
    val maxStepUpHeightM: Float = LEVEL1_CONFIG.maxStepUpHeightM,
    val maxWalkableSlopeDeg: Float = LEVEL1_CONFIG.maxWalkableSlopeDeg,
    val stairSnapDistM: Float = LEVEL1_CONFIG.stairSnapDistM,
    val stepSmoothRate: Float = LEVEL1_CONFIG.stepSmoothRate,
    val dummyAttacksEnabled: Boolean = LEVEL1_CONFIG.dummyAttacksEnabled,
    val showVerticalDebug: Boolean = LEVEL1_CONFIG.showVerticalDebug,

    // Trajectory + Motion Matching locomotion (v1.2.19)
    val motionMatchingEnabled: Boolean = LEVEL1_CONFIG.motionMatchingEnabled,
    val mmWalkSpeedMps: Float = LEVEL1_CONFIG.mmWalkSpeedMps,
    val mmMaxRunSpeedMps: Float = LEVEL1_CONFIG.mmMaxRunSpeedMps,
    val mmWalkRunStickSplit: Float = LEVEL1_CONFIG.mmWalkRunStickSplit,
    val mmAccelMps2: Float = LEVEL1_CONFIG.mmAccelMps2,
    val mmDecelMps2: Float = LEVEL1_CONFIG.mmDecelMps2,
    val mmTurnRateDeg: Float = LEVEL1_CONFIG.mmTurnRateDeg,
    val mmTrajHorizonSec: Float = LEVEL1_CONFIG.mmTrajHorizonSec,
    val mmVelDampRate: Float = LEVEL1_CONFIG.mmVelDampRate,
    val mmYawSmoothRate: Float = LEVEL1_CONFIG.mmYawSmoothRate,
    val mmPivotDotThreshold: Float = LEVEL1_CONFIG.mmPivotDotThreshold,
    val mmPivotTurnBoost: Float = LEVEL1_CONFIG.mmPivotTurnBoost,
    val mmBankMaxDeg: Float = LEVEL1_CONFIG.mmBankMaxDeg,
    val mmBankSmoothRate: Float = LEVEL1_CONFIG.mmBankSmoothRate,
    val mmCoastYawScale: Float = LEVEL1_CONFIG.mmCoastYawScale,
    val mmWallVelBlend: Float = LEVEL1_CONFIG.mmWallVelBlend,
    val mmTrajWeight: Float = LEVEL1_CONFIG.mmTrajWeight,
    val mmPoseWeight: Float = LEVEL1_CONFIG.mmPoseWeight,
    val mmContinuingBias: Float = LEVEL1_CONFIG.mmContinuingBias,
    val mmSameClipJumpPenalty: Float = LEVEL1_CONFIG.mmSameClipJumpPenalty,
    val mmSearchIntervalSec: Float = LEVEL1_CONFIG.mmSearchIntervalSec,
    val mmRunSpeedThresholdMps: Float = LEVEL1_CONFIG.mmRunSpeedThresholdMps,
    val mmRunSpeedHystMps: Float = LEVEL1_CONFIG.mmRunSpeedHystMps,
    val mmPivotCooldownSec: Float = LEVEL1_CONFIG.mmPivotCooldownSec,
    val mmInertialHalfLifeSec: Float = LEVEL1_CONFIG.mmInertialHalfLifeSec,
    val mmFootLockEnabled: Boolean = LEVEL1_CONFIG.mmFootLockEnabled,
    val mmFootLockMaxStretchM: Float = LEVEL1_CONFIG.mmFootLockMaxStretchM,
    val mmFootLockContactThreshold: Float = LEVEL1_CONFIG.mmFootLockContactThreshold,
    val mmBankLeanScale: Float = LEVEL1_CONFIG.mmBankLeanScale,
    val mmMaxTorsoPitchDeg: Float = LEVEL1_CONFIG.mmMaxTorsoPitchDeg,
    val mmMaxTorsoRollDeg: Float = LEVEL1_CONFIG.mmMaxTorsoRollDeg,
    val mmMaxTorsoOffsetM: Float = LEVEL1_CONFIG.mmMaxTorsoOffsetM,
    val mmMaxPelvisFootDistM: Float = LEVEL1_CONFIG.mmMaxPelvisFootDistM,
    val mmAutoStepDistM: Float = LEVEL1_CONFIG.mmAutoStepDistM,
    val mmForwardLeanDeg: Float = LEVEL1_CONFIG.mmForwardLeanDeg,
    val mmStrideScale: Float = LEVEL1_CONFIG.mmStrideScale,
    val mmKneeLiftScale: Float = LEVEL1_CONFIG.mmKneeLiftScale,
    val mmArmSwingScale: Float = LEVEL1_CONFIG.mmArmSwingScale,
    val mmPelvisYawScale: Float = LEVEL1_CONFIG.mmPelvisYawScale,
    val mmRootBobScale: Float = LEVEL1_CONFIG.mmRootBobScale,
    val mmVerticalTrajEnabled: Boolean = LEVEL1_CONFIG.mmVerticalTrajEnabled,
    val mmShowTrajectoryDebug: Boolean = LEVEL1_CONFIG.mmShowTrajectoryDebug,

    // Step-based floor locomotion & continuous profiles (v1.2.17)
    val stepMoveEnabled: Boolean = LEVEL1_CONFIG.stepMoveEnabled,
    val stepLengthM: Float = LEVEL1_CONFIG.stepLengthM,
    val stepDurationSec: Float = LEVEL1_CONFIG.stepDurationSec,
    val stepRipple: Float = LEVEL1_CONFIG.stepRipple,
    val stepSettleSec: Float = LEVEL1_CONFIG.stepSettleSec,
    val stepCommitPhase: Float = LEVEL1_CONFIG.stepCommitPhase,
    val stickStartThreshold: Float = LEVEL1_CONFIG.stickStartThreshold,
    val stickHoldThreshold: Float = LEVEL1_CONFIG.stickHoldThreshold,
    val stepTurnRateDeg: Float = LEVEL1_CONFIG.stepTurnRateDeg,
    val stepTurnRateRad: Float = LEVEL1_CONFIG.stepTurnRateRad,

    // Path-driven gait, pose blend & camera follow
    val gaitK0Deg: Float = LEVEL1_CONFIG.gaitK0Deg,
    val gaitK1Deg: Float = LEVEL1_CONFIG.gaitK1Deg,
    val gaitRootBounceM: Float = LEVEL1_CONFIG.gaitRootBounceM,
    val gaitRootSwayM: Float = LEVEL1_CONFIG.gaitRootSwayM,
    val gaitPelvisYawDeg: Float = LEVEL1_CONFIG.gaitPelvisYawDeg,
    val gaitArmSwingDeg: Float = LEVEL1_CONFIG.gaitArmSwingDeg,
    val poseBlendSec: Float = LEVEL1_CONFIG.poseBlendSec,
    val cameraFollowTauSec: Float = LEVEL1_CONFIG.cameraFollowTauSec,

    // 3-phase Dash
    val dashPrepDistM: Float = LEVEL1_CONFIG.dashPrepDistM,
    val dashPrepSec: Float = LEVEL1_CONFIG.dashPrepSec,
    val dashBurstDistM: Float = LEVEL1_CONFIG.dashBurstDistM,
    val dashBurstSec: Float = LEVEL1_CONFIG.dashBurstSec,
    val dashRecoveryDistM: Float = LEVEL1_CONFIG.dashRecoveryDistM,
    val dashRecoverySec: Float = LEVEL1_CONFIG.dashRecoverySec,

    // 3-phase Jump
    val jumpPrepDistM: Float = LEVEL1_CONFIG.jumpPrepDistM,
    val jumpPrepSec: Float = LEVEL1_CONFIG.jumpPrepSec,
    val jumpAirDistM: Float = LEVEL1_CONFIG.jumpAirDistM,
    val jumpRecoveryDistM: Float = LEVEL1_CONFIG.jumpRecoveryDistM,
    val jumpRecoverySec: Float = LEVEL1_CONFIG.jumpRecoverySec,

    // Distance-based NPC activation, leash & spatial grid
    val groupActivateRadiusM: Float = 15.008f,
    val groupDeactivateRadiusM: Float = 23.984f,
    val npcFullAiRadiusM: Float = 10.005f,
    val npcFullAiHz: Float = 6.003f,
    val npcIdleHz: Float = 1.046f,
    val groupLeashRadiusM: Float = 22.986f,
    val groupLeashTimeoutSec: Float = 6.0f,
    val spatialGridCellM: Float = LEVEL1_CONFIG.spatialGridCellM,

    // Wolf PackBrain
    val packDecisionHz: Float = 1.978f,
    val packAlertSec: Float = LEVEL1_CONFIG.packAlertSec,
    val packRingRadiusM: Float = LEVEL1_CONFIG.packRingRadiusM,
    val packSlotMinRadiusM: Float = LEVEL1_CONFIG.packSlotMinRadiusM,
    val packSlotObstacleAngleDeg: Float = LEVEL1_CONFIG.packSlotObstacleAngleDeg,
    val packSlotReassignSec: Float = LEVEL1_CONFIG.packSlotReassignSec,
    val packAttackPauseMinSec: Float = LEVEL1_CONFIG.packAttackPauseMinSec,
    val packAttackPauseMaxSec: Float = LEVEL1_CONFIG.packAttackPauseMaxSec,
    val packArcThresholdDeg: Float = LEVEL1_CONFIG.packArcThresholdDeg,
    val packBrakeGain: Float = LEVEL1_CONFIG.packBrakeGain,
    val packSlotStopDistM: Float = LEVEL1_CONFIG.packSlotStopDistM,
    val packSlotResumeDistM: Float = LEVEL1_CONFIG.packSlotResumeDistM,
    val packWolfMinSepM: Float = LEVEL1_CONFIG.packWolfMinSepM,
    val packPathCooldownSec: Float = LEVEL1_CONFIG.packPathCooldownSec,
    val packRingCenterSmoothRate: Float = LEVEL1_CONFIG.packRingCenterSmoothRate,
    val showPackDebug: Boolean = LEVEL1_CONFIG.showPackDebug,
    val houndTrailEnabled: Boolean = LEVEL1_CONFIG.houndTrailEnabled,
    val houndTrailPoints: Int = LEVEL1_CONFIG.houndTrailPoints,
    val houndTrailDurationSec: Float = LEVEL1_CONFIG.houndTrailDurationSec,
    val houndTrailAlpha: Float = LEVEL1_CONFIG.houndTrailAlpha
) {
    val computedDashPrepDistM: Float get() = LocomotionProfile.dashPrepDistM(stepLengthM)
    val computedDashPrepSec: Float get() = LocomotionProfile.dashPrepSec(stepLengthM, dashBurstDistM, dashBurstSec)
    val computedDashRecoveryDistM: Float get() = LocomotionProfile.dashRecoveryDistM(stepLengthM)
    val computedDashRecoverySec: Float get() = LocomotionProfile.dashRecoverySec(stepLengthM, dashBurstDistM, dashBurstSec)
    val computedDashEdgeSpeedMps: Float get() = LocomotionProfile.dashEdgeSpeed(dashBurstDistM, dashBurstSec)
    val computedDashPeakSpeedMps: Float get() = LocomotionProfile.dashPeakSpeed(dashBurstDistM, dashBurstSec)

    val computedJumpPrepDistM: Float get() = LocomotionProfile.jumpPrepDistM(stepLengthM)
    val computedJumpPrepSec: Float get() = LocomotionProfile.jumpPrepSec(stepLengthM, jumpAirDistM, jumpVelocity, verticalGravity)
    val computedJumpRecoveryDistM: Float get() = LocomotionProfile.jumpRecoveryDistM(stepLengthM)
    val computedJumpRecoverySec: Float get() = LocomotionProfile.jumpRecoverySec(stepLengthM, jumpAirDistM, jumpVelocity, verticalGravity)
    val computedJumpAirSpeedMps: Float get() = LocomotionProfile.jumpAirSpeed(jumpAirDistM, jumpVelocity, verticalGravity)

    fun effectiveGroundFogDensity(): Float = if (fogGroundEnabled) fogGroundDensity else 0f

    fun effectiveFogPlaneY(): Float = fogGroundHeight * fogLayerHeightFrac

    fun toConfigKotlinSnippet(): String = buildString {
        appendLine("fogGroundEnabled = $fogGroundEnabled,")
        appendLine("fogGroundDensity = ${"%.2f".format(fogGroundDensity)}f,")
        appendLine("fogGroundMaxAlpha = ${"%.2f".format(fogGroundMaxAlpha)}f,")
        appendLine("fogGroundHeight = ${"%.2f".format(fogGroundHeight)}f,")
        appendLine("fogLayerHeightFrac = ${"%.2f".format(fogLayerHeightFrac)}f,")
        appendLine("heroClearRadiusCells = ${"%.2f".format(heroClearRadiusCells)}f,")
        appendLine("heroClearInnerFrac = ${"%.2f".format(heroClearInnerFrac)}f,")
        appendLine("heroClearMinVisibility = ${"%.2f".format(heroClearMinVisibility)}f,")
        appendLine("heroTrailEnabled = $heroTrailEnabled,")
        appendLine("heroTrailRadiusM = ${"%.2f".format(heroTrailRadiusM)}f,")
        appendLine("heroTrailFadeSec = ${"%.2f".format(heroTrailFadeSec)}f,")
        appendLine("heroTrailEdgeSoftnessM = ${"%.2f".format(heroTrailEdgeSoftnessM)}f,")
        appendLine("heroTrailMinVisibility = ${"%.2f".format(heroTrailMinVisibility)}f,")
        appendLine("heroTrailSampleStepM = ${"%.2f".format(heroTrailSampleStepM)}f,")
        appendLine("distFogDensity = ${"%.2f".format(distFogDensity)}f,")
        appendLine("fogStartDim = ${"%.1f".format(fogStartDim)}f,")
        appendLine("fogEndDim = ${"%.1f".format(fogEndDim)}f,")
        appendLine("fogCollisionEnabled = $fogCollisionEnabled,")
        appendLine("fogCollisionSliceLowY = ${"%.2f".format(fogCollisionSliceLowY)}f,")
        appendLine("fogCollisionSliceMidY = ${"%.2f".format(fogCollisionSliceMidY)}f,")
        appendLine("fogCollisionSliceHighY = ${"%.2f".format(fogCollisionSliceHighY)}f,")
        appendLine("fogCutFadeWidthM = ${"%.2f".format(fogCutFadeWidthM)}f,")
        appendLine("fogCutInnerOffsetM = ${"%.2f".format(fogCutInnerOffsetM)}f,")
        appendLine("fogCutNoiseBreakup = ${"%.2f".format(fogCutNoiseBreakup)}f,")
        appendLine("fogCutMinVisibility = ${"%.2f".format(fogCutMinVisibility)}f,")
        appendLine("cutEnabled = $cutEnabled,")
        appendLine("cutConeHeroRadiusM = ${"%.2f".format(cutConeHeroRadiusM)}f,")
        appendLine("cutConeScreenRadiusM = ${"%.2f".format(cutConeScreenRadiusM)}f,")
        appendLine("cutConeInsideScale = ${"%.2f".format(cutConeInsideScale)}f,")
        appendLine("cutConeRimM = ${"%.2f".format(cutConeRimM)}f,")
        appendLine("cutBehindGuardM = ${"%.2f".format(cutBehindGuardM)}f,")
        appendLine("cutFadeSec = ${"%.2f".format(cutFadeSec)}f,")
        appendLine("cutHeroMarginM = ${"%.2f".format(cutHeroMarginM)}f,")
        appendLine("roofFadeSec = ${"%.2f".format(roofFadeSec)}f,")
        appendLine("roomFogEnabled = $roomFogEnabled,")
        appendLine("torchWallOcclusionEnabled = $torchWallOcclusionEnabled,")
        appendLine("armCollisionEnabled = $armCollisionEnabled,")
        appendLine("armCollisionMarginM = ${"%.2f".format(armCollisionMarginM)}f,")
        appendLine("armMaxElbowBendDeg = ${"%.0f".format(armMaxElbowBendDeg)}f,")
        appendLine("groupActivateRadiusM = ${"%.1f".format(groupActivateRadiusM)}f,")
        appendLine("groupDeactivateRadiusM = ${"%.1f".format(groupDeactivateRadiusM)}f,")
        appendLine("npcFullAiRadiusM = ${"%.1f".format(npcFullAiRadiusM)}f,")
        appendLine("npcFullAiHz = ${"%.1f".format(npcFullAiHz)}f,")
        appendLine("npcIdleHz = ${"%.1f".format(npcIdleHz)}f,")
        appendLine("groupLeashRadiusM = ${"%.1f".format(groupLeashRadiusM)}f,")
        appendLine("groupLeashTimeoutSec = ${"%.1f".format(groupLeashTimeoutSec)}f,")
        appendLine("spatialGridCellM = ${"%.1f".format(spatialGridCellM)}f,")
        appendLine("packDecisionHz = ${"%.1f".format(packDecisionHz)}f,")
        appendLine("packAlertSec = ${"%.2f".format(packAlertSec)}f,")
        appendLine("packRingRadiusM = ${"%.2f".format(packRingRadiusM)}f,")
        appendLine("packSlotMinRadiusM = ${"%.2f".format(packSlotMinRadiusM)}f,")
        appendLine("packSlotObstacleAngleDeg = ${"%.0f".format(packSlotObstacleAngleDeg)}f,")
        appendLine("packSlotReassignSec = ${"%.2f".format(packSlotReassignSec)}f,")
        appendLine("packAttackPauseMinSec = ${"%.2f".format(packAttackPauseMinSec)}f,")
        appendLine("packAttackPauseMaxSec = ${"%.2f".format(packAttackPauseMaxSec)}f,")
        appendLine("packArcThresholdDeg = ${"%.0f".format(packArcThresholdDeg)}f,")
        appendLine("packBrakeGain = ${"%.1f".format(packBrakeGain)}f,")
        appendLine("packSlotStopDistM = ${"%.2f".format(packSlotStopDistM)}f,")
        appendLine("packSlotResumeDistM = ${"%.2f".format(packSlotResumeDistM)}f,")
        appendLine("packWolfMinSepM = ${"%.2f".format(packWolfMinSepM)}f,")
        appendLine("packPathCooldownSec = ${"%.2f".format(packPathCooldownSec)}f,")
        appendLine("packRingCenterSmoothRate = ${"%.1f".format(packRingCenterSmoothRate)}f,")
        appendLine("showPackDebug = $showPackDebug,")
        appendLine("houndTrailEnabled = $houndTrailEnabled,")
        appendLine("houndTrailPoints = $houndTrailPoints,")
        appendLine("houndTrailDurationSec = ${"%.2f".format(houndTrailDurationSec)}f,")
        appendLine("houndTrailAlpha = ${"%.2f".format(houndTrailAlpha)}f,")
        appendLine("perfEnemySkinned = $perfEnemySkinned,")
        appendLine("perfHeroSkinned = $perfHeroSkinned,")
        appendLine("debugShowWallCategories = $debugShowWallCategories,")
        append("maxDynamicLights = $maxDynamicLights")
    }
}

val LEVEL1_CONFIG = Level1Config()
