package com.example.gl

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.Surface
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.game.BrazierLight
import com.example.game.CatacombData
import com.example.game.CutawayController
import com.example.game.DungeonFloor
import com.example.game.DungeonSimulation
import com.example.game.EffectiveQualityProfile
import com.example.game.EnemyAiState
import com.example.game.EnemySim
import com.example.game.FenceMode
import com.example.game.FixedTimestepAccumulator
import com.example.game.LEVEL1_CONFIG
import com.example.game.Level1Config
import com.example.game.Level1RuntimeDebugState
import com.example.game.LocomotionProfile
import com.example.game.LootKind
import com.example.game.NaturePropData
import com.example.game.NaturePropKind
import com.example.game.ObstacleKind
import com.example.game.ObstacleSim
import com.example.game.PackState
import com.example.game.ParticleKind
import com.example.game.ParticleSim
import com.example.game.PropKind
import com.example.game.PropSim
import com.example.game.QualityMode
import com.example.game.SectorKind
import com.example.game.ThermalQualityController
import com.example.game.TreeData
import com.example.game.TreeSpecies
import com.example.game.LocationLoadStateMachine
import com.example.game.WolfRole
import com.example.model.DevTuningConfig
import com.example.model.EnemyKind
import com.example.model.HudSnapshot
import com.example.model.ItemRarity
import com.example.model.LocationLoadPhase
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import com.example.model.WeaponKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.tan
import kotlin.random.Random

/** Lock-free bridge passing the inventory showcase stage rectangle & drag yaw into the GL thread. */
class HeroPreviewController {
    @Volatile var active: Boolean = false
    @Volatile var yawDeg: Float = DEFAULT_YAW_DEG
    @Volatile var centerNormX: Float = 0.56f
    @Volatile var centerNormY: Float = 0.34f
    @Volatile var widthNorm: Float = 0.38f
    @Volatile var heightNorm: Float = 0.42f

    fun updateStageRect(left: Float, top: Float, right: Float, bottom: Float) {
        val w = (right - left).coerceIn(0.14f, 1.0f)
        val h = (bottom - top).coerceIn(0.18f, 1.0f)
        centerNormX = ((left + right) * 0.5f).coerceIn(0.10f, 0.90f)
        centerNormY = ((top + bottom) * 0.5f).coerceIn(0.10f, 0.90f)
        widthNorm = w
        heightNorm = h
    }

    fun resetYaw() {
        yawDeg = DEFAULT_YAW_DEG
    }

    companion object {
        const val DEFAULT_YAW_DEG = 16f
    }
}

class IsometricGLRenderer(
    private val context: Context,
    private val simulation: DungeonSimulation,
    private val onHudSnapshot: (HudSnapshot) -> Unit,
    @Volatile var greyboxMode: Boolean = false,
    private val heroPreview: HeroPreviewController = HeroPreviewController(),
    @Volatile var debugLevel1Enabled: Boolean = false,
    @Volatile var level1DebugState: Level1RuntimeDebugState = Level1RuntimeDebugState(),
    @Volatile var qualityMode: QualityMode = QualityMode.MAX,
    private val soakTestLogger: SoakTestLogger = SoakTestLogger(),
    private val loadStateMachine: LocationLoadStateMachine = LocationLoadStateMachine(),
    private val onGles3Unsupported: (String) -> Unit = {}
) : GLSurfaceView.Renderer {

    private lateinit var lit: LitProgram
    private lateinit var skinnedLit: SkinnedLitProgram
    private lateinit var skinnedShadowProgram: SkinnedShadowProgram
    private lateinit var unlit: UnlitProgram
    private lateinit var batchedFlameProgram: BatchedFlameProgram
    private lateinit var terrainProgram: TerrainProgram
    private lateinit var groundFogProgram: GroundFogProgram
    private lateinit var shadowMap: ShadowMap
    private lateinit var textures: TextureAtlas

    private lateinit var cube: GlMesh
    private lateinit var cylinder: GlMesh
    private lateinit var groundQuad: GlMesh
    private lateinit var verticalQuad: GlMesh
    private lateinit var slashArc: GlMesh
    private lateinit var fullRing: GlMesh
    private lateinit var coneFill105: GlMesh
    private lateinit var coneRim105: GlMesh
    private lateinit var coneFill115: GlMesh
    private lateinit var coneRim115: GlMesh
    private lateinit var coneFill138: GlMesh
    private lateinit var coneRim138: GlMesh
    private lateinit var heroMeshes: HeroMeshSet
    private lateinit var heroTextures: HeroTextures
    private lateinit var heroRenderer: HeroRenderer
    private lateinit var enemyMeshes: EnemyMeshSet
    private lateinit var enemyRenderer: EnemyRenderer
    private lateinit var enemySkinnedCache: EnemySkinnedCache
    private lateinit var heroSkinnedCache: HeroSkinnedCache
    private lateinit var envRenderer: EnvironmentPropRenderer
    private lateinit var weaponTrailRenderer: WeaponTrailRenderer
    private val heroAnimator = HeroAnimator()
    private val torchTipClampOut = FloatArray(3)

    private var dungeonMeshes: GreyboxMeshSet? = null
    private var cemeteryMeshes: CemeteryMeshSet? = null
    private var catacombMeshes: CatacombMeshSet? = null
    private var builtGenerationId: Long = -1L
    private var lastCatacombStateVersion: Int = -1
    private var lastCatacombPillarInset: Float = 0.10f
    @Volatile private var gles3Ready: Boolean = false
    @Volatile private var gpuUploadEpoch: Long = -1L
    @Volatile private var gpuUploadGenId: Long = -1L
    @Volatile private var gpuUploadFailedGenId: Long = -1L
    @Volatile private var gpuUploadInFlightGenId: Long = -1L
    private val pendingPreparedCatacomb = AtomicReference<PreparedCatacombCpuData?>(null)
    private class PendingCatacombMask(
        val genId: Long,
        val stateVersion: Int,
        val pillarInsetM: Float,
        val mask: BakedWallLightMask
    )
    private val pendingCatacombMask = AtomicReference<PendingCatacombMask?>(null)
    @Volatile private var catacombMaskBakeInFlight: Boolean = false
    @Volatile private var catacombMaskQueuedVersion: Int = -1
    @Volatile private var catacombMaskQueuedPillarInset: Float = 0.10f
    private var activeUploadCpuData: PreparedCatacombCpuData? = null
    private var activeUploadChunkIdx: Int = 0
    private var activeUploadAccumMs: Float = 0f
    private val stagingCatacombChunks = ArrayList<CatacombChunkMesh>()
    private val meshBuildExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mog-mesh-builder").apply {
            isDaemon = true
            priority = (Thread.NORM_PRIORITY - 1).coerceAtLeast(Thread.MIN_PRIORITY)
        }
    }

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private var activeVp: FloatArray = vpMatrix
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val tmpVecIn = FloatArray(4)
    private val tmpVecOut = FloatArray(4)

    private val lightPos = FloatArray(24)
    private val lightCol = FloatArray(24)
    private val lightColLinear = FloatArray(24)
    private fun linearizeLightColors(count: Int) {
        val n = (count * 3).coerceAtMost(lightCol.size)
        for (i in 0 until n) {
            lightColLinear[i] = lightCol[i].coerceAtLeast(0.0001f).pow(1.32f)
        }
    }
    private val lightRad = FloatArray(8)
    private val envSlotTorchIdx = IntArray(7) { -1 }
    private val envSlotWeight = FloatArray(7)
    private val desiredTorchIdx = IntArray(7)
    private val desiredTorchDist = FloatArray(7)

    private val cutawayController = CutawayController()
    private val perfProfiler = PerfProfiler()
    private val deviceTelemetry = DeviceTelemetry(context)
    private val thermalController = ThermalQualityController()
    private val adpfHelper = AdpfHintHelper(context)
    private val fixedAccumulator = FixedTimestepAccumulator()
    @Volatile var effectiveProfile: EffectiveQualityProfile = EffectiveQualityProfile.MAX
        private set
    @Volatile var currentTargetFps: Int = 60
        private set
    @Volatile var currentRenderScale: Float = 1.0f
        private set
    private var frameCounter: Int = 0
    private var lastChoreoTimestampNs: Long = 0L
    private val projOutXY = FloatArray(2)
    private val chunkBoundsScratch = IntArray(4)
    private val fogOffsetsScratch = FloatArray(3)
    private val fogWeightsScratch = FloatArray(3)
    private val frustumPlanes = FloatArray(24)
    private var visibleEnemyIndices = IntArray(128)
    private var visibleEnemyX = FloatArray(128)
    private var visibleEnemyZ = FloatArray(128)
    private var visibleEnemyYaw = FloatArray(128)
    private var visibleEnemyWalk = FloatArray(128)
    private var visibleEnemyCount = 0
    private var lastTorchScanX = Float.NaN
    private var lastTorchScanZ = Float.NaN
    private var lastTorchScanTime = -1f
    private var lastTorchBudget = -1
    private var lastTorchBrazierCount = -1
    private var torchSlotsFading = false

    private var lastShadowHeroX = Float.NaN
    private var lastShadowHeroZ = Float.NaN
    private var lastShadowHeroYaw = Float.NaN
    private var lastShadowDirX = Float.NaN
    private var lastShadowDirY = Float.NaN
    private var lastShadowDirZ = Float.NaN
    private val activeShadowDir = FloatArray(3).apply {
        this[0] = ShadowMap.KEY_LIGHT_DIR[0]
        this[1] = ShadowMap.KEY_LIGHT_DIR[1]
        this[2] = ShadowMap.KEY_LIGHT_DIR[2]
    }
    private var activeShadowCasterSlot = -1
    private var activeShadowCasterWeight = 0f
    private var lastShadowFlagsHash = 0
    private var shadowDirty = true
    private var lastFogMaskRebakeNs = 0L
    private var lastWallMaskCryptGateAlive = true
    private var lastWallMaskStoreDoorAlive = true
    private var cryptGateObsIdx = -1
    private var storeDoorObsIdx = -1

    // Single shared environment torch fire calculation + dynamic batch VBO (max 7 active slots; default 4 in FOV)
    private val sharedEnvFireState = SharedEnvTorchFire.FrameState()
    private val envFlameTemplateVerts = FloatArray(SharedEnvTorchFire.FLOATS_PER_TORCH)
    private val maxExtraEnvFlames = 24
    private val envFlameBatchFloats =
        7 * SharedEnvTorchFire.FLOATS_PER_TORCH +
            maxExtraEnvFlames * SharedEnvTorchFire.FLAME_VERTS_COUNT * SharedEnvTorchFire.FLOATS_PER_VERT
    private val envFlameBatchVerts = FloatArray(envFlameBatchFloats)
    private val envFlameBatchBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(envFlameBatchFloats * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private var envFlameVboId: Int = 0
    private var envFlameVaoId: Int = 0
    private var envFlameVaoProgId: Int = 0

    // Allocation-free hero movement trail wake for ground fog carving
    private val heroFogTrailTracker = HeroFogTrailTracker()
    private val heroTrailUniformScratch = FloatArray(HeroFogTrailTracker.MAX_NODES * 4)
    private var activeHeroTrailCount = 0

    private var viewWidth = 1
    private var viewHeight = 1
    private var lastAppliedFov = -1f
    private var lastAppliedAspect = -1f
    private var camX = 0f
    private var camY = 0f
    private var camZ = 0f
    private var camVelX = 0f
    private var camVelY = 0f
    private var camVelZ = 0f
    private var camInitialized = false
    private var torchLightBlend = 0f
    private var lastFrameDrawCalls = 0
    private var lastFrameNs = 0L
    private var nextFrameDeadlineNs = 0L
    private var lastHudEmitMs = 0L
    private var fpsFrameCount = 0
    private var fpsWindowStartMs = 0L
    private var currentFps = 60

    private val previewPose = HeroPose()
    private val previewOrtho = FloatArray(16)
    private var previewTime = 0f
    private var wasHeroPreview = false

    fun onHostPaused() {
        adpfHelper.close()
        fixedAccumulator.reset()
        lastChoreoTimestampNs = 0L
        lastFrameNs = 0L
    }

    fun shutdown() {
        onHostPaused()
        releasePendingCatacombUploads()
        meshBuildExecutor.shutdownNow()
    }

    private fun releasePendingCatacombUploads() {
        pendingPreparedCatacomb.getAndSet(null)?.releaseAll()
        pendingCatacombMask.set(null)
        catacombMaskBakeInFlight = false
        catacombMaskQueuedVersion = -1
        activeUploadCpuData?.releaseAll()
        activeUploadCpuData = null
        activeUploadChunkIdx = 0
        activeUploadAccumMs = 0f
        for (i in stagingCatacombChunks.indices) {
            stagingCatacombChunks[i].dispose()
        }
        stagingCatacombChunks.clear()
        gpuUploadInFlightGenId = -1L
        gpuUploadFailedGenId = -1L
        gpuUploadGenId = -1L
    }

    private fun scheduleCatacombBuildAsync(floor: DungeonFloor, cat: CatacombData, requestEpoch: Long) {
        val targetGenId = floor.generationId
        gpuUploadInFlightGenId = targetGenId
        gpuUploadGenId = targetGenId
        gpuUploadEpoch = requestEpoch
        gpuUploadFailedGenId = -1L
        loadStateMachine.enterBuilding(requestEpoch, floor.floorNumber, attempt = 1)
        meshBuildExecutor.execute {
            var attempt = 1
            while (true) {
                if (!loadStateMachine.isCurrent(requestEpoch)) return@execute
                try {
                    loadStateMachine.enterBuilding(requestEpoch, floor.floorNumber, attempt = attempt)
                    val pillarInsetSnap = simulation.catacombConfig.lighting.pillarMaskInsetM
                    val prepared = CatacombMeshBuilder.prepareCpuData(floor, cat, pillarInsetSnap)
                    if (!loadStateMachine.isCurrent(requestEpoch)) {
                        prepared.releaseAll()
                        return@execute
                    }
                    loadStateMachine.recordBuildDone(requestEpoch, prepared.buildCpuMs)
                    val prev = pendingPreparedCatacomb.getAndSet(prepared)
                    prev?.releaseAll()
                    return@execute
                } catch (t: Throwable) {
                    if (!loadStateMachine.isCurrent(requestEpoch)) return@execute
                    if (loadStateMachine.canRetry(attempt)) {
                        attempt++
                    } else {
                        val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                        loadStateMachine.markFailed(
                            requestEpoch,
                            "Ошибка подготовки геометрии катакомб: $msg",
                            attempt = attempt
                        )
                        gpuUploadFailedGenId = targetGenId
                        gpuUploadInFlightGenId = -1L
                        return@execute
                    }
                }
            }
        }
    }

    private fun disposeActiveEnvFlameObjects() {
        if (envFlameVaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(envFlameVaoId), 0)
            envFlameVaoId = 0
            envFlameVaoProgId = 0
            GlResourceTracker.onVaoDisposed()
        }
        if (envFlameVboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(envFlameVboId), 0)
            envFlameVboId = 0
            GlResourceTracker.onBufferDisposed()
        }
    }

    fun recordWaitNs(waitNs: Long) {
        if (waitNs >= 0L) {
            val ms = waitNs / 1_000_000f
            perfProfiler.waitMs = perfProfiler.waitMs * 0.85f + ms * 0.15f
        }
    }

    fun notifyRenderScheduled(nowNs: Long) {
        if (lastChoreoTimestampNs > 0L) {
            recordWaitNs((nowNs - lastChoreoTimestampNs).coerceAtLeast(0L))
        }
        lastChoreoTimestampNs = nowNs
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val es3Ok = GlDiagnostics.inspectContext()
        if (!es3Ok) {
            gles3Ready = false
            onGles3Unsupported(GlDiagnostics.unsupportedReason)
            return
        }
        gles3Ready = true
        GlResourceTracker.reset()

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glClearColor(0.035f, 0.027f, 0.027f, 1f)

        GlTextureHelper.refreshAnisotropy()
        lit = LitProgram()
        unlit = UnlitProgram()
        batchedFlameProgram = BatchedFlameProgram()
        terrainProgram = TerrainProgram()
        groundFogProgram = GroundFogProgram()
        shadowMap = ShadowMap(ShadowMap.DEFAULT_SIZE)
        textures = TextureAtlas(context, lit)

        envFlameVboId = 0
        envFlameVaoId = 0
        envFlameVaoProgId = 0
        val envVboIds = IntArray(1)
        GLES30.glGenBuffers(1, envVboIds, 0)
        envFlameVboId = envVboIds[0]
        if (envFlameVboId != 0) GlResourceTracker.onBufferCreated()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, envFlameVboId)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            envFlameBatchFloats * 4,
            null,
            GLES30.GL_DYNAMIC_DRAW
        )
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        val envVaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, envVaoIds, 0)
        envFlameVaoId = envVaoIds[0]
        if (envFlameVaoId != 0) GlResourceTracker.onVaoCreated()
        GlDiagnostics.checkGlError("onSurfaceCreated_envFlame")

        cube = MeshBuilder.buildUnitCube()
        cylinder = MeshBuilder.buildCylinder(20)
        groundQuad = MeshBuilder.buildGroundQuad()
        verticalQuad = MeshBuilder.buildVerticalQuad()
        slashArc = MeshBuilder.buildSlashArc(16, 0.42f, 1.0f, 130f)
        fullRing = MeshBuilder.buildSlashArc(28, 0.72f, 1.0f, 360f)
        coneFill105 = MeshBuilder.buildSectorFan(16, 105f)
        coneRim105 = MeshBuilder.buildSectorOutline(16, 105f, 0.06f)
        coneFill115 = MeshBuilder.buildSectorFan(16, 115f)
        coneRim115 = MeshBuilder.buildSectorOutline(16, 115f, 0.06f)
        coneFill138 = MeshBuilder.buildSectorFan(20, 138f)
        coneRim138 = MeshBuilder.buildSectorOutline(20, 138f, 0.055f)
        heroMeshes = HeroMeshSet.build()
        heroTextures = HeroTextures(lit)
        heroRenderer = HeroRenderer(heroMeshes, heroTextures)
        envRenderer = EnvironmentPropRenderer(cube, cylinder, groundQuad, verticalQuad, textures, heroTextures)
        enemyMeshes = EnemyMeshSet.build()
        enemyRenderer = EnemyRenderer(heroMeshes, enemyMeshes, heroTextures)
        skinnedLit = SkinnedLitProgram()
        skinnedShadowProgram = SkinnedShadowProgram()
        enemySkinnedCache = EnemySkinnedCache(context, heroTextures, skinnedLit)
        heroSkinnedCache = HeroSkinnedCache(heroTextures, skinnedLit)
        weaponTrailRenderer = WeaponTrailRenderer()

        builtGenerationId = -1L
        lastCatacombStateVersion = -1
        lastCatacombPillarInset = simulation.catacombConfig.lighting.pillarMaskInsetM
        catacombMaskQueuedPillarInset = lastCatacombPillarInset
        dungeonMeshes = null
        cemeteryMeshes = null
        catacombMeshes = null
        camInitialized = false
        camVelX = 0f
        camVelY = 0f
        camVelZ = 0f
        torchLightBlend = 0f
        resetLightAndOcclusionState()
        lastShadowHeroX = Float.NaN
        lastShadowHeroZ = Float.NaN
        lastShadowHeroYaw = Float.NaN
        lastShadowDirX = Float.NaN
        lastShadowDirY = Float.NaN
        lastShadowDirZ = Float.NaN
        shadowDirty = true
        lastFrameNs = 0L
        nextFrameDeadlineNs = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        if (!gles3Ready) return
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        lastAppliedFov = -1f
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!gles3Ready) return
        val frameStartNs = System.nanoTime()
        val now = SystemClock.uptimeMillis()
        val dbgFlags = level1DebugState

        // Sync simulation PERF_* flags each frame (volatile reads)
        simulation.perfStaggeredAi = dbgFlags.perfStaggeredAi
        simulation.perfAllocFreeAstar = dbgFlags.perfAllocFreeAstar
        simulation.perfHudThrottle = dbgFlags.perfHudThrottle

        // Sample thermal / power-save / heap / GC/min telemetry every 1 s
        deviceTelemetry.sampleIfDue(now)
        val effProfile = thermalController.resolve(
            requestedMode = qualityMode,
            thermalStatusCode = deviceTelemetry.thermalStatusCode,
            isPowerSaveMode = deviceTelemetry.isPowerSaveMode,
            nowMs = now
        )
        effectiveProfile = effProfile
        currentTargetFps = effProfile.targetFps
        currentRenderScale = if (dbgFlags.perfEcoRenderScale) effProfile.renderScale else 1.0f
        val targetFrameNs = 1_000_000_000L / effProfile.targetFps.coerceAtLeast(1)

        if (!dbgFlags.perfChoreographerPacing) {
            if (nextFrameDeadlineNs == 0L || frameStartNs > nextFrameDeadlineNs + targetFrameNs) {
                nextFrameDeadlineNs = frameStartNs + targetFrameNs
            } else {
                nextFrameDeadlineNs += targetFrameNs
            }
        }

        val rawFrameSec = if (lastFrameNs == 0L) {
            fixedAccumulator.fixedDt
        } else {
            ((frameStartNs - lastFrameNs).coerceIn(1_000_000L, 120_000_000L)) / 1_000_000_000f
        }
        lastFrameNs = frameStartNs
        val dt = rawFrameSec.coerceIn(0.001f, 0.04f)
        fpsFrameCount++
        if (fpsWindowStartMs == 0L) fpsWindowStartMs = now
        val fpsElapsed = now - fpsWindowStartMs
        if (fpsElapsed >= 400L) {
            currentFps = ((fpsFrameCount * 1000L) / fpsElapsed).toInt().coerceIn(0, 240)
            fpsFrameCount = 0
            fpsWindowStartMs = now
        }

        // Simulation step(s): fixed timestep (60 Hz, max 3/frame, drop excess) or legacy variable dt
        val simStartNs = System.nanoTime()
        val simSteps = if (dbgFlags.perfFixedTimestep) {
            val steps = fixedAccumulator.consumeSteps(rawFrameSec)
            for (si in 0 until steps) {
                simulation.step(fixedAccumulator.fixedDt)
            }
            steps
        } else {
            fixedAccumulator.reset()
            simulation.step(dt)
            1
        }
        val simElapsedMs = (System.nanoTime() - simStartNs) / 1_000_000f
        perfProfiler.simMs = perfProfiler.simMs * 0.85f + simElapsedMs * 0.15f
        perfProfiler.simSteps = simSteps
        perfProfiler.simHz = if (dbgFlags.perfFixedTimestep) Level1Config.SIM_HZ else 0
        perfProfiler.targetFps = effProfile.targetFps
        perfProfiler.activeQualityMode = effProfile.activeMode.storageKey
        perfProfiler.thermalStatusCode = deviceTelemetry.thermalStatusCode
        perfProfiler.thermalStatusLabel = deviceTelemetry.thermalStatusLabel
        perfProfiler.usedMemMb = deviceTelemetry.usedMemMb
        perfProfiler.peakMemMb = deviceTelemetry.peakMemMb
        perfProfiler.gcPerMin = deviceTelemetry.gcPerMin
        perfProfiler.soakActive = soakTestLogger.active
        perfProfiler.soakElapsedSec = soakTestLogger.elapsedSec
        val lsSnapshot = loadStateMachine.currentStatus()
        perfProfiler.lastGenMs = lsSnapshot.genMs
        perfProfiler.lastBuildMs = lsSnapshot.buildMs
        perfProfiler.lastUploadMs = lsSnapshot.uploadMs
        perfProfiler.lastTransitionMs = lsSnapshot.totalMs
        perfProfiler.lastLoadRetries = lsSnapshot.retries
        perfProfiler.loadPhaseKey = lsSnapshot.phase.key

        val hudIntervalMs = if (dbgFlags.perfHudThrottle) Level1Config.HUD_EMIT_INTERVAL_MS else 38L
        var pendingSnapshot: HudSnapshot? = null

        synchronized(simulation.lock) {
            if (heroPreview.active) {
                renderHeroPreviewFrame(dt)
                wasHeroPreview = true
                lastAppliedFov = -1f
                if (now - lastHudEmitMs >= 120L) {
                    lastHudEmitMs = now
                    pendingSnapshot = simulation.buildHudSnapshot(
                        fps = currentFps,
                        includePerfMetrics = false,
                        projectOutXY = projOutXY,
                        projectInto = { _, _, _, _ -> false }
                    )
                }
                return@synchronized
            } else if (wasHeroPreview) {
                wasHeroPreview = false
                lastAppliedFov = -1f
                GLES30.glViewport(0, 0, viewWidth, viewHeight)
            }

            val floor = simulation.floor
            val hero = simulation.hero
            val biome = floor.biome
            val l1 = floor.level1
            val cat = floor.catacomb
            val vramMiB = textures.estimatedVramBytes / (1024f * 1024f)

            val useInterp = dbgFlags.perfFixedTimestep && !simulation.paused && !simulation.runEnded
            val interpAlpha = if (useInterp) {
                (fixedAccumulator.remainderSec() / fixedAccumulator.fixedDt).coerceIn(0f, 1f)
            } else {
                1f
            }
            val time = if (useInterp) {
                (simulation.elapsedTime - fixedAccumulator.fixedDt * (1f - interpAlpha)).coerceAtLeast(0f)
            } else {
                simulation.elapsedTime
            }

            val loadStatusNow = loadStateMachine.currentStatus()
            if (builtGenerationId != floor.generationId) {
                dungeonMeshes?.dispose()
                cemeteryMeshes?.dispose()
                catacombMeshes?.dispose()
                dungeonMeshes = null
                cemeteryMeshes = null
                catacombMeshes = null

                if (cat != null) {
                    if (gpuUploadGenId != floor.generationId) {
                        releasePendingCatacombUploads()
                        val activeEpoch = if (loadStatusNow.isBlocking && loadStatusNow.targetFloor == floor.floorNumber) {
                            loadStateMachine.currentEpoch()
                        } else {
                            loadStateMachine.beginRequest(floor.floorNumber, cat.seed) ?: loadStateMachine.currentEpoch()
                        }
                        scheduleCatacombBuildAsync(floor, cat, activeEpoch)
                    } else if (gpuUploadFailedGenId != floor.generationId) {
                        val readyCpu = pendingPreparedCatacomb.getAndSet(null)
                        if (readyCpu != null) {
                            if (readyCpu.generationId == floor.generationId && loadStateMachine.isCurrent(gpuUploadEpoch)) {
                                activeUploadCpuData?.releaseAll()
                                activeUploadCpuData = readyCpu
                                activeUploadChunkIdx = 0
                                activeUploadAccumMs = 0f
                                for (i in stagingCatacombChunks.indices) stagingCatacombChunks[i].dispose()
                                stagingCatacombChunks.clear()
                                gpuUploadInFlightGenId = -1L
                            } else {
                                readyCpu.releaseAll()
                            }
                        }
                        val uploading = activeUploadCpuData
                        if (uploading != null) {
                            val uploadStartNs = System.nanoTime()
                            val totalChunks = uploading.chunks.size
                            var uploadedThisFrame = 0
                            while (activeUploadChunkIdx < totalChunks) {
                                val elapsedMs = (System.nanoTime() - uploadStartNs) / 1_000_000f
                                if (uploadedThisFrame > 0 && elapsedMs >= MAX_CHUNK_UPLOAD_MS_PER_FRAME) break
                                stagingCatacombChunks.add(
                                    CatacombMeshBuilder.uploadPreparedChunk(uploading.chunks[activeUploadChunkIdx])
                                )
                                activeUploadChunkIdx++
                                uploadedThisFrame++
                            }
                            activeUploadAccumMs += (System.nanoTime() - uploadStartNs) / 1_000_000f
                            val frac = if (totalChunks > 0) activeUploadChunkIdx.toFloat() / totalChunks else 1f
                            loadStateMachine.updateUploadProgress(gpuUploadEpoch, frac)
                            if (activeUploadChunkIdx >= totalChunks) {
                                val mask = uploading.bakedWallMask
                                val wallMaskTexId = if (mask != null) {
                                    GlTextureHelper.uploadLuminanceMask(mask.texels, mask.width, mask.height)
                                } else {
                                    0
                                }
                                val (bBuckets, oBuckets, pBuckets) = CatacombMeshBuilder.buildSpatialBuckets(
                                    floor = floor,
                                    cat = cat,
                                    chunkCols = uploading.chunkCols,
                                    chunkRows = uploading.chunkRows,
                                    chunkSizeCells = uploading.chunkSizeCells
                                )
                                catacombMeshes = CatacombMeshSet(
                                    chunks = stagingCatacombChunks.toList(),
                                    chunkCols = uploading.chunkCols,
                                    chunkRows = uploading.chunkRows,
                                    chunkSizeCells = uploading.chunkSizeCells,
                                    wallLightMaskTexId = wallMaskTexId,
                                    wallLightMaskOriginX = mask?.originX ?: 0f,
                                    wallLightMaskOriginZ = mask?.originZ ?: 0f,
                                    wallLightMaskInvSizeX = if (mask != null) 1f / mask.spanX else 1f,
                                    wallLightMaskInvSizeZ = if (mask != null) 1f / mask.spanZ else 1f,
                                    wallLightMaskWidth = mask?.width ?: WallLightMaskBuilder.DUNGEON_RESOLUTION,
                                    wallLightMaskHeight = mask?.height ?: WallLightMaskBuilder.DUNGEON_RESOLUTION,
                                    wallLightMaskMaxDist = mask?.maxDistMeters ?: WallLightMaskBuilder.MAX_DIST_METERS,
                                    cellSize = cat.cellSize,
                                    brazierBuckets = bBuckets,
                                    dynamicObsBuckets = oBuckets,
                                    propBuckets = pBuckets
                                )
                                stagingCatacombChunks.clear()
                                uploading.releaseAll()
                                activeUploadCpuData = null
                                lastCatacombStateVersion = cat.stateVersion
                                lastCatacombPillarInset = simulation.catacombConfig.lighting.pillarMaskInsetM
                                catacombMaskQueuedVersion = cat.stateVersion
                                catacombMaskQueuedPillarInset = lastCatacombPillarInset
                                builtGenerationId = floor.generationId
                                loadStateMachine.markReady(gpuUploadEpoch, activeUploadAccumMs)
                                activeUploadAccumMs = 0f
                                camX = hero.x
                                camZ = hero.z
                                camY = hero.supportGroundY
                                camVelX = 0f
                                camVelY = 0f
                                camVelZ = 0f
                                camInitialized = true
                                shadowDirty = true
                                lastShadowHeroX = Float.NaN
                                lastShadowHeroZ = Float.NaN
                                lastShadowHeroYaw = Float.NaN
                                resetLightAndOcclusionState()
                                GlDiagnostics.checkGlError("catacomb_upload_complete")
                            }
                        }
                    }
                    if (builtGenerationId != floor.generationId) {
                        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                        if (now - lastHudEmitMs >= 50L) {
                            lastHudEmitMs = now
                            pendingSnapshot = simulation.buildHudSnapshot(
                                fps = currentFps,
                                includePerfMetrics = debugLevel1Enabled || dbgFlags.perfDebugHudEnabled,
                                perfMetrics = if (debugLevel1Enabled || dbgFlags.perfDebugHudEnabled) perfProfiler.buildSnapshot() else null,
                                projectOutXY = projOutXY,
                                projectInto = { _, _, _, _ -> false }
                            ).copy(loadStatus = loadStateMachine.currentStatus())
                        }
                        return@synchronized
                    }
                } else {
                    releasePendingCatacombUploads()
                    val tBuildStartNs = System.nanoTime()
                    val syncEpoch = loadStateMachine.beginRequest(floor.floorNumber, floor.generationId)
                    if (syncEpoch != null) {
                        loadStateMachine.enterBuilding(syncEpoch, floor.floorNumber, attempt = 1)
                    }
                    if (l1 != null) {
                        val dbgInit = level1DebugState
                        cemeteryMeshes = MeshBuilder.buildCemeteryMeshes(
                            level1 = l1,
                            floor = floor,
                            textures = textures,
                            sliceLowY = dbgInit.fogCollisionSliceLowY,
                            sliceMidY = dbgInit.fogCollisionSliceMidY,
                            sliceHighY = dbgInit.fogCollisionSliceHighY
                        )
                    } else {
                        dungeonMeshes = MeshBuilder.buildGreyboxArena(floor)
                    }
                    val syncMs = (System.nanoTime() - tBuildStartNs) / 1_000_000f
                    if (syncEpoch != null) {
                        loadStateMachine.recordBuildDone(syncEpoch, syncMs)
                        loadStateMachine.markReady(syncEpoch, 0f)
                    }
                    builtGenerationId = floor.generationId
                    camX = hero.x
                    camZ = hero.z
                    camY = hero.supportGroundY
                    camVelX = 0f
                    camVelY = 0f
                    camVelZ = 0f
                    camInitialized = true
                    shadowDirty = true
                    lastShadowHeroX = Float.NaN
                    lastShadowHeroZ = Float.NaN
                    lastShadowHeroYaw = Float.NaN
                    resetLightAndOcclusionState()
                    var initCryptGateAlive = true
                    var initStoreDoorAlive = true
                    cryptGateObsIdx = -1
                    storeDoorObsIdx = -1
                    for (oi in floor.obstacles.indices) {
                        val o = floor.obstacles[oi]
                        when (o.kind) {
                            ObstacleKind.CRYPT_GATE -> {
                                cryptGateObsIdx = oi
                                initCryptGateAlive = o.alive
                            }
                            ObstacleKind.STOREHOUSE_DOOR -> {
                                storeDoorObsIdx = oi
                                initStoreDoorAlive = o.alive
                            }
                            else -> Unit
                        }
                    }
                    lastWallMaskCryptGateAlive = initCryptGateAlive
                    lastWallMaskStoreDoorAlive = initStoreDoorAlive
                }
            }

            val hdx = hero.x - hero.prevX
            val hdy = hero.y - hero.prevY
            val hdz = hero.z - hero.prevZ
            val hAlpha = if (useInterp && hdx * hdx + hdz * hdz <= 2.25f) interpAlpha else 1f
            val renderHeroX = hero.prevX + hdx * hAlpha
            val renderHeroY = if (useInterp && abs(hdy) <= 2.5f) hero.prevY + hdy * hAlpha else hero.y
            val renderHeroStepOff = hero.prevStepUpOffset + (hero.stepUpOffset - hero.prevStepUpOffset) * hAlpha
            val visualHeroY = renderHeroY + renderHeroStepOff
            val renderHeroZ = hero.prevZ + hdz * hAlpha
            val renderHeroYaw = lerpAngleRad(hero.prevYaw, hero.yaw, hAlpha)
            val renderHeroWalkCycle = hero.prevWalkCycle + (hero.walkCycle - hero.prevWalkCycle) * hAlpha
            val renderHeroSpeed = hero.prevCurrentSpeed + (hero.currentSpeed - hero.prevCurrentSpeed) * hAlpha
            val renderHeroAttackTimer = interpTimer(hero.prevAttackTimer, hero.attackTimer, hAlpha)
            val renderHeroSkillTimer = interpTimer(hero.prevSkillAnimTimer, hero.skillAnimTimer, hAlpha)
            val renderHeroFlaskTimer = interpTimer(hero.prevFlaskAnimTimer, hero.flaskAnimTimer, hAlpha)

            val dbg = level1DebugState
            simulation.updateVerticalDebugSettings(dbg)
            val isLevel1 = l1 != null
            val isCatacombs = cat != null
            if (!greyboxMode) {
                perfProfiler.beginFrame(now)
                perfProfiler.inCatacombsFrame = isCatacombs
                perfProfiler.beginStage(PerfProfiler.STAGE_PREP)
            }

            val heroGroundY = visualHeroY
            val camTargetY = if (greyboxMode || simulation.sandboxMode) heroGroundY else hero.supportGroundY
            val torchTarget = if (hero.torchActive) 1f else 0f
            val torchFadeSec = if (isLevel1 || isCatacombs) LEVEL1_CONFIG.lightFadeDurationSec else LEVEL1_CONFIG.torchSwapDurationSec
            val torchRate = 1f / torchFadeSec.coerceAtLeast(0.05f)
            if (torchLightBlend < torchTarget) {
                torchLightBlend = (torchLightBlend + dt * torchRate).coerceAtMost(torchTarget)
            } else if (torchLightBlend > torchTarget) {
                torchLightBlend = (torchLightBlend - dt * torchRate).coerceAtLeast(torchTarget)
            }

            val cfg = simulation.tuning
            val aspect = viewWidth.toFloat() / viewHeight.toFloat()
            val fov = if (aspect < 0.9f) cfg.cameraFovPortrait else cfg.cameraFovLandscape
            if (fov != lastAppliedFov || aspect != lastAppliedAspect) {
                Matrix.perspectiveM(projMatrix, 0, fov, aspect, 1.0f, 120f)
                lastAppliedFov = fov
                lastAppliedAspect = aspect
            }

            val camJumpSq = (renderHeroX - camX) * (renderHeroX - camX) + (renderHeroZ - camZ) * (renderHeroZ - camZ)
            val isTeleportSnap = hdx == 0f && hdz == 0f && camJumpSq > 16f
            if (!camInitialized || isTeleportSnap) {
                camX = renderHeroX
                camZ = renderHeroZ
                camY = camTargetY
                camVelX = 0f
                camVelY = 0f
                camVelZ = 0f
                camInitialized = true
            } else {
                val followTau = (dbg.cameraFollowTauSec * (DevTuningConfig.BASE_UNITS.toFloat() / cfg.cameraSmoothUnits.coerceAtLeast(1)))
                    .coerceIn(0.03f, 0.90f)
                val (nx, vx) = LocomotionProfile.criticallyDampedStep(camX, renderHeroX, camVelX, followTau, dt)
                val (nz, vz) = LocomotionProfile.criticallyDampedStep(camZ, renderHeroZ, camVelZ, followTau, dt)
                val (ny, vy) = LocomotionProfile.criticallyDampedStep(camY, camTargetY, camVelY, followTau, dt)
                camX = nx; camVelX = vx
                camZ = nz; camVelZ = vz
                camY = ny; camVelY = vy
            }

            val shake = if (greyboxMode) 0f else simulation.shakeIntensity * cfg.cameraShakeFactor
            val shakeX = if (shake > 0.01f) (Random.nextFloat() * 2f - 1f) * shake * 0.4f else 0f
            val shakeY = if (shake > 0.01f) (Random.nextFloat() * 2f - 1f) * shake * 0.3f else 0f

            val baseZoom = if (aspect < 0.85f) 1.20f else 1.0f
            val zoom = baseZoom * cfg.cameraZoomFactor
            val camEyeX = camX + cfg.cameraDistOffset * zoom + shakeX
            val camEyeY = camY + cfg.cameraHeight * zoom + shakeY
            val camEyeZ = camZ + cfg.cameraDistOffset * zoom

            val lookX = camX + shakeX * 0.5f
            Matrix.setLookAtM(
                viewMatrix, 0,
                camEyeX, camEyeY, camEyeZ,
                lookX, camY + 0.55f, camZ,
                0f, 1f, 0f
            )
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
            activeVp = vpMatrix
            PerfMath.extractFrustumPlanes(vpMatrix, frustumPlanes)

            if (l1 != null && !greyboxMode) {
                cutawayController.update(
                    l1 = l1,
                    obstacles = floor.obstacles,
                    camEyeX = camEyeX,
                    camEyeY = camEyeY,
                    camEyeZ = camEyeZ,
                    heroX = renderHeroX,
                    heroZ = renderHeroZ,
                    dt = dt,
                    cutEnabled = dbg.cutEnabled,
                    cutConeHeroRadiusM = dbg.cutConeHeroRadiusM,
                    cutConeScreenRadiusM = dbg.cutConeScreenRadiusM,
                    cutConeInsideScale = dbg.cutConeInsideScale,
                    cutFadeSec = dbg.cutFadeSec,
                    roofFadeSec = dbg.roofFadeSec,
                    heroMarginM = dbg.cutHeroMarginM,
                    heroFloorYOverride = hero.supportGroundY
                )
                val cmWallCheck = cemeteryMeshes
                if (cmWallCheck != null && cmWallCheck.wallLightMaskTexId != 0) {
                    val cryptGateAlive = if (cryptGateObsIdx in floor.obstacles.indices &&
                        floor.obstacles[cryptGateObsIdx].kind == ObstacleKind.CRYPT_GATE
                    ) {
                        floor.obstacles[cryptGateObsIdx].alive
                    } else true
                    val storeDoorAlive = if (storeDoorObsIdx in floor.obstacles.indices &&
                        floor.obstacles[storeDoorObsIdx].kind == ObstacleKind.STOREHOUSE_DOOR
                    ) {
                        floor.obstacles[storeDoorObsIdx].alive
                    } else true
                    if (cryptGateAlive != lastWallMaskCryptGateAlive || storeDoorAlive != lastWallMaskStoreDoorAlive) {
                        val rebakedWallMask = WallLightMaskBuilder.bakeLevel1(l1, floor, cmWallCheck.wallLightMaskWidth)
                        GlTextureHelper.updateLuminanceMask(
                            cmWallCheck.wallLightMaskTexId,
                            rebakedWallMask.texels,
                            rebakedWallMask.width,
                            rebakedWallMask.height
                        )
                        lastWallMaskCryptGateAlive = cryptGateAlive
                        lastWallMaskStoreDoorAlive = storeDoorAlive
                    }
                }
            } else if (cat != null && !greyboxMode) {
                cutawayController.reset()
                val cmCat = catacombMeshes
                if (cmCat != null && cmCat.wallLightMaskTexId != 0) {
                    val readyMask = pendingCatacombMask.getAndSet(null)
                    if (readyMask != null && readyMask.genId == floor.generationId) {
                        GlTextureHelper.updateLuminanceMask(
                            cmCat.wallLightMaskTexId,
                            readyMask.mask.texels,
                            readyMask.mask.width,
                            readyMask.mask.height
                        )
                        lastCatacombStateVersion = readyMask.stateVersion
                        lastCatacombPillarInset = readyMask.pillarInsetM
                    }
                    val targetVer = cat.stateVersion
                    val targetInset = simulation.catacombConfig.lighting.pillarMaskInsetM
                    val insetChanged = kotlin.math.abs(targetInset - lastCatacombPillarInset) > 0.004f
                    val queuedInsetSame = kotlin.math.abs(targetInset - catacombMaskQueuedPillarInset) <= 0.004f
                    if ((targetVer != lastCatacombStateVersion || insetChanged) &&
                        !catacombMaskBakeInFlight &&
                        (targetVer != catacombMaskQueuedVersion || !queuedInsetSame)
                    ) {
                        catacombMaskBakeInFlight = true
                        catacombMaskQueuedVersion = targetVer
                        catacombMaskQueuedPillarInset = targetInset
                        val genIdSnap = floor.generationId
                        val maskRes = cmCat.wallLightMaskWidth
                        val tilesSnap = floor.tiles
                        val floorW = floor.width
                        val floorH = floor.height
                        val cellSizeSnap = cat.cellSize
                        val blockersSnap = WallLightMaskBuilder.snapshotCatacombBlockers(floor, targetInset)
                        meshBuildExecutor.execute {
                            try {
                                val rebaked = WallLightMaskBuilder.bakeCatacombFromSnapshot(
                                    tiles = tilesSnap,
                                    width = floorW,
                                    height = floorH,
                                    cellSize = cellSizeSnap,
                                    blockers = blockersSnap,
                                    resolution = maskRes
                                )
                                if (gpuUploadGenId == genIdSnap || builtGenerationId == genIdSnap) {
                                    pendingCatacombMask.set(PendingCatacombMask(genIdSnap, targetVer, targetInset, rebaked))
                                } else {
                                    catacombMaskQueuedVersion = -1
                                }
                            } catch (_: Throwable) {
                                // Allow retry on subsequent frame if a transient failure occurs
                                catacombMaskQueuedVersion = -1
                            } finally {
                                catacombMaskBakeInFlight = false
                            }
                        }
                    }
                }
            } else {
                cutawayController.reset()
            }

            val renderGaitPhase = hero.prevGaitPhase + (hero.gaitPhase - hero.prevGaitPhase) * hAlpha
            val heroPose = heroAnimator.update(
                sim = simulation,
                dtRaw = dt,
                renderYaw = renderHeroYaw,
                renderWalkCycle = renderHeroWalkCycle,
                renderSpeed = renderHeroSpeed,
                renderAttackTimer = renderHeroAttackTimer,
                renderSkillAnimTimer = renderHeroSkillTimer,
                renderFlaskAnimTimer = renderHeroFlaskTimer,
                renderTime = time,
                renderX = renderHeroX,
                renderY = heroGroundY,
                renderZ = renderHeroZ,
                armCollisionEnabled = dbg.armCollisionEnabled,
                armCollisionMarginM = dbg.armCollisionMarginM,
                armMaxElbowBendDeg = dbg.armMaxElbowBendDeg,
                renderGaitPhase = renderGaitPhase,
                stepLengthM = dbg.stepLengthM,
                gaitK0Deg = dbg.gaitK0Deg,
                gaitK1Deg = dbg.gaitK1Deg,
                gaitRootBounceM = dbg.gaitRootBounceM,
                gaitRootSwayM = dbg.gaitRootSwayM,
                gaitPelvisYawDeg = dbg.gaitPelvisYawDeg,
                gaitArmSwingDeg = dbg.gaitArmSwingDeg,
                poseBlendSec = dbg.poseBlendSec,
                mmInertialHalfLifeSec = dbg.mmInertialHalfLifeSec,
                mmFootLockEnabled = dbg.mmFootLockEnabled,
                mmBankLeanScale = dbg.mmBankLeanScale,
                mmMaxTorsoPitchDeg = dbg.mmMaxTorsoPitchDeg,
                mmMaxTorsoRollDeg = dbg.mmMaxTorsoRollDeg,
                mmMaxTorsoOffsetM = dbg.mmMaxTorsoOffsetM,
                mmForwardLeanDeg = dbg.mmForwardLeanDeg,
                mmFootLockMaxStretchM = dbg.mmFootLockMaxStretchM,
                mmFootLockContactThreshold = dbg.mmFootLockContactThreshold,
                mmStrideScale = dbg.mmStrideScale,
                mmKneeLiftScale = dbg.mmKneeLiftScale,
                mmArmSwingScale = dbg.mmArmSwingScale,
                mmPelvisYawScale = dbg.mmPelvisYawScale,
                mmRootBobScale = dbg.mmRootBobScale,
                mmMaxPelvisFootDistM = dbg.mmMaxPelvisFootDistM,
                mmAutoStepDistM = dbg.mmAutoStepDistM,
                maxStepUpHeightM = dbg.maxStepUpHeightM
            )
            lit.resetDrawCalls()
            skinnedLit.resetDrawCalls()

            if (greyboxMode) {
                renderGreyboxFrame(
                    camEyeX = camEyeX,
                    camEyeY = camEyeY,
                    camEyeZ = camEyeZ,
                    heroPose = heroPose,
                    dt = dt,
                    heroX = renderHeroX,
                    heroY = heroGroundY,
                    heroZ = renderHeroZ,
                    heroYaw = renderHeroYaw,
                    renderTime = time,
                    interpAlpha = if (useInterp) interpAlpha else 1f
                )
                if (now - lastHudEmitMs >= 38L) {
                    lastHudEmitMs = now
                    pendingSnapshot = simulation.buildHudSnapshot(
                        drawCalls = lit.drawCalls + skinnedLit.drawCalls,
                        vramMiB = vramMiB,
                        includeLevel1Debug = debugLevel1Enabled || simulation.sandboxMode,
                        projectOutXY = projOutXY,
                        projectInto = ::projectWorldToNormScreenInto
                    ).copy(fps = currentFps)
                }
                return@synchronized
            }

            // Setup 8 dynamic point lights before Stage Shadow/Opaque so PREP includes light tracking
            val heroFlicker = 1.0f + sin(time * 5.7f) * 0.045f + sin(time * 13.3f) * 0.025f + sin(time * 23.1f) * 0.015f
            val heroSwayX = sin(time * 3.1f) * 0.05f
            val heroSwayZ = cos(time * 2.7f) * 0.05f
            val catLight = simulation.catacombConfig.lighting
            if (isLevel1 || isCatacombs) {
                val tb = torchLightBlend
                val useTip = hero.torchActive && heroRenderer.hasTorchTip
                lightPos[0] = if (useTip) heroRenderer.torchTipX else renderHeroX + heroSwayX
                lightPos[1] = if (useTip) heroRenderer.torchTipY else heroGroundY + 1.65f + sin(time * 4.3f) * 0.03f
                lightPos[2] = if (useTip) heroRenderer.torchTipZ else renderHeroZ + heroSwayZ
                val baseIntensity = if (isCatacombs) catLight.heroTorchIntensity else 1.52f
                val k = baseIntensity * tb
                lightCol[0] = biome.torchR * k * heroFlicker
                lightCol[1] = biome.torchG * (k * 0.90f) * heroFlicker
                lightCol[2] = biome.torchB * (k * 0.86f) * heroFlicker
                val playerRadM = dbg.playerTorchRadiusCells * LEVEL1_CONFIG.cellSizeMeters
                lightRad[0] = if (dbg.maxDynamicLights > 0 && tb > 0.005f) playerRadM * (0.55f + 0.45f * tb) else 0f
            } else {
                lightPos[0] = renderHeroX + heroSwayX
                lightPos[1] = heroGroundY + 1.88f + sin(time * 4.3f) * 0.04f
                lightPos[2] = renderHeroZ + heroSwayZ
                lightCol[0] = biome.torchR * 1.46f * heroFlicker
                lightCol[1] = biome.torchG * 1.40f * (heroFlicker * 0.98f + 0.02f)
                lightCol[2] = biome.torchB * 1.32f * heroFlicker * heroFlicker
                lightRad[0] = 9.8f
            }

            val envSlotsBudget = if (isLevel1 || isCatacombs) (dbg.maxDynamicLights - 1).coerceIn(0, 7) else 4
            val envRadM = if (isLevel1 || isCatacombs) dbg.envTorchRadiusCells * LEVEL1_CONFIG.cellSizeMeters else 7.8f
            updateEnvTorchLightSlots(
                floor.braziers,
                renderHeroX,
                renderHeroZ,
                time,
                dt,
                envSlotsBudget,
                envRadM,
                cemeteryMeshes?.spatialGrid,
                if (isCatacombs) catacombMeshes else null,
                if (isCatacombs) floor else null,
                losOcclusionPenalty = if (isCatacombs) catLight.losOcclusionPenalty else true
            )
            updateDominantShadowLight(
                floor.braziers,
                renderHeroX,
                heroGroundY,
                renderHeroZ,
                dt,
                envRadM,
                isCatacombs,
                hysteresisBonus = if (isCatacombs) catLight.shadowHysteresis else 0.06f
            )

            // Update continuous hero wake trail in ground fog (allocation-free)
            activeHeroTrailCount = if (isLevel1) {
                heroFogTrailTracker.update(
                    heroX = renderHeroX,
                    heroZ = renderHeroZ,
                    dt = dt,
                    enabled = dbg.heroTrailEnabled,
                    fadeSec = dbg.heroTrailFadeSec,
                    sampleStepM = dbg.heroTrailSampleStepM
                )
            } else {
                0
            }

            var activeLightCount = 0
            var maxActiveLightIdx = -1
            for (li in 0 until LitProgram.MAX_LIGHTS) {
                if (lightRad[li] > 0.01f) {
                    activeLightCount++
                    maxActiveLightIdx = li
                }
            }
            val shaderLightCount = if ((isLevel1 || isCatacombs) && dbg.perfLightShaderOpt) {
                (maxActiveLightIdx + 1).coerceIn(0, dbg.maxDynamicLights.coerceIn(0, LitProgram.MAX_LIGHTS))
            } else {
                LitProgram.MAX_LIGHTS
            }
            linearizeLightColors(shaderLightCount)
            val lightShaderOptFlag = if ((!isLevel1 && !isCatacombs) || dbg.perfLightShaderOpt) 1f else 0f
            val normalMapsFlag = if ((!isLevel1 && !isCatacombs) || dbg.perfNormalMapsEnabled) 1f else 0f
            perfProfiler.activeDynamicLights = activeLightCount

            // Single-pass enemy visibility & animation interpolation cache (frustum + distance + shadow radius)
            visibleEnemyCount = 0
            val enemiesForVis = floor.enemies
            val enemyCap = enemiesForVis.size
            if (enemyCap > visibleEnemyIndices.size) {
                val newCap = enemyCap.coerceAtLeast(visibleEnemyIndices.size * 2)
                visibleEnemyIndices = IntArray(newCap)
                visibleEnemyX = FloatArray(newCap)
                visibleEnemyZ = FloatArray(newCap)
                visibleEnemyYaw = FloatArray(newCap)
                visibleEnemyWalk = FloatArray(newCap)
            }
            if ((!isLevel1 && !isCatacombs) || dbg.perfEnemiesEnabled) {
                val enemyCull = if (isLevel1) LEVEL1_CONFIG.enemyCullRadiusMeters else 16.5f
                val enemyCullSq = enemyCull * enemyCull
                val shadowCheckRad = LEVEL1_CONFIG.shadowRadiusMeters + 1.5f
                val shadowCheckRadSq = shadowCheckRad * shadowCheckRad
                for (ei in enemiesForVis.indices) {
                    val e = enemiesForVis[ei]
                    if (isHiddenInUnenteredRoom(e.x, e.z, l1, cat, dbg)) continue
                    val dxRaw = e.x - renderHeroX
                    val dzRaw = e.z - renderHeroZ
                    val dSqRaw = dxRaw * dxRaw + dzRaw * dzRaw
                    val inShadowRad = dSqRaw <= shadowCheckRadSq
                    if (dSqRaw > enemyCullSq + 4f && !inShadowRad && !e.telegraphActive) continue
                    val edx = e.x - e.prevX
                    val edz = e.z - e.prevZ
                    val eAlpha = if (useInterp && edx * edx + edz * edz <= 2.25f) interpAlpha else 1f
                    val ex = e.prevX + edx * eAlpha
                    val ez = e.prevZ + edz * eAlpha
                    if (isHiddenInUnenteredRoom(ex, ez, l1, cat, dbg)) continue
                    val dx = ex - renderHeroX
                    val dz = ez - renderHeroZ
                    val dSq = dx * dx + dz * dz
                    if (dSq > enemyCullSq && !inShadowRad && !e.telegraphActive) continue
                    val cullR = (if (e.telegraphActive) maxOf(e.kind.scale * 1.6f, e.telegraphRadius + 1.0f) else e.kind.scale * 1.6f)
                    if (!inShadowRad && !PerfMath.isSphereInFrustum(frustumPlanes, ex, 1.0f, ez, cullR)) continue
                    val idx = visibleEnemyCount++
                    visibleEnemyIndices[idx] = ei
                    visibleEnemyX[idx] = ex
                    visibleEnemyZ[idx] = ez
                    visibleEnemyYaw[idx] = lerpAngleRad(e.prevYaw, e.yaw, eAlpha)
                    visibleEnemyWalk[idx] = e.prevWalkCycle + (e.walkCycle - e.prevWalkCycle) * eAlpha
                }
            }

            // Real-time directional shadow pass: follows nearest lit brazier or moonlight at low resolution (512x512)
            perfProfiler.beginStage(PerfProfiler.STAGE_SHADOW)
            val shadowsActive = shadowMap.isAvailable && ((!isLevel1 && !isCatacombs) || dbg.perfShadowsEnabled)
            val shadowDirChanged = lastShadowDirX.isNaN() ||
                abs(activeShadowDir[0] - lastShadowDirX) > 0.005f ||
                abs(activeShadowDir[1] - lastShadowDirY) > 0.005f ||
                abs(activeShadowDir[2] - lastShadowDirZ) > 0.005f
            val heroMoved = lastShadowHeroX.isNaN() || lastShadowHeroZ.isNaN() || lastShadowHeroYaw.isNaN() ||
                abs(renderHeroX - lastShadowHeroX) > 0.0005f ||
                abs(renderHeroZ - lastShadowHeroZ) > 0.0005f ||
                abs(angleDiffRad(renderHeroYaw, lastShadowHeroYaw)) > 0.002f
            val heroMovingOrAnimating = heroMoved ||
                shadowDirChanged ||
                hero.currentSpeed > 0.02f ||
                hero.vx != 0f || hero.vz != 0f ||
                hero.attackTimer > 0f ||
                hero.dashTimer > 0f ||
                hero.skillAnimTimer > 0f ||
                hero.flaskAnimTimer > 0f ||
                hero.torchSwapTimer > 0f ||
                hero.cryActiveTimer > 0f ||
                hero.parryFlashTimer > 0f ||
                hero.hitFlash > 0f ||
                hero.isBlocking
            val ecoShadowSkip = effProfile.shadowEveryOtherFrame &&
                dbg.perfEcoShadowSkip &&
                !shadowDirty &&
                !heroMovingOrAnimating &&
                (frameCounter and 1) == 1
            if (shadowsActive && !ecoShadowSkip) {
                val flagsHash =
                    (if (dbg.perfShadowOpt) 1 else 0) or
                    (if (dbg.perfTreesEnabled) 2 else 0) or
                    (if (dbg.perfFencesEnabled) 4 else 0) or
                    (if (dbg.perfEnemiesEnabled) 8 else 0) or
                    (if (dbg.perfMergedTrees) 16 else 0) or
                    (if (dbg.perfMergedFence) 32 else 0) or
                    (if (dbg.perfStaticBatching) 64 else 0) or
                    (if (dbg.perfEnemySkinned) 128 else 0) or
                    (if (dbg.perfHeroSkinned) 256 else 0)
                if (flagsHash != lastShadowFlagsHash) {
                    shadowDirty = true
                    lastShadowFlagsHash = flagsHash
                }
                var nearbyMovingCaster = false
                if ((!isLevel1 && !isCatacombs) || !dbg.perfShadowOpt) {
                    nearbyMovingCaster = true
                } else if (heroMovingOrAnimating) {
                    nearbyMovingCaster = true
                } else if (dbg.perfEnemiesEnabled) {
                    val sRad = LEVEL1_CONFIG.shadowRadiusMeters + 1.5f
                    val sRadSq = sRad * sRad
                    val enemies = floor.enemies
                    for (vi in 0 until visibleEnemyCount) {
                        val e = enemies[visibleEnemyIndices[vi]]
                        val dx = e.x - renderHeroX
                        val dz = e.z - renderHeroZ
                        if (dx * dx + dz * dz <= sRadSq && (
                                e.vx * e.vx + e.vz * e.vz > 0.0004f ||
                                    e.swingAnim > 0f ||
                                    abs(e.x - e.prevX) > 0.006f ||
                                    abs(e.z - e.prevZ) > 0.006f ||
                                    abs(angleDiffRad(e.yaw, e.prevYaw)) > 0.025f
                                )
                        ) {
                            nearbyMovingCaster = true
                            break
                        }
                    }
                }
                val enemyOnlyShadowTick = !shadowDirty && !heroMovingOrAnimating && nearbyMovingCaster
                val enemyShadowAllowed = !enemyOnlyShadowTick || (frameCounter and 1) == 0
                val rebuildShadow = enemyShadowAllowed && PerfMath.shouldRebuildShadowMap(
                    dirty = shadowDirty || heroMovingOrAnimating || nearbyMovingCaster,
                    heroX = renderHeroX,
                    heroZ = renderHeroZ,
                    lastShadowX = lastShadowHeroX,
                    lastShadowZ = lastShadowHeroZ,
                    thresholdMeters = LEVEL1_CONFIG.shadowRebuildMoveThresholdMeters
                )
                if (rebuildShadow) {
                    renderShadowPass(
                        heroX = renderHeroX,
                        heroY = heroGroundY,
                        heroZ = renderHeroZ,
                        heroYaw = renderHeroYaw,
                        heroPose = heroPose,
                        time = time,
                        interpAlpha = if (useInterp) interpAlpha else 1f,
                        includeWorldProps = true,
                        dbg = dbg,
                        isLevel1 = isLevel1,
                        shadowDirX = activeShadowDir[0],
                        shadowDirY = activeShadowDir[1],
                        shadowDirZ = activeShadowDir[2]
                    )
                    shadowDirty = false
                    lastShadowHeroX = renderHeroX
                    lastShadowHeroZ = renderHeroZ
                    lastShadowHeroYaw = renderHeroYaw
                    lastShadowDirX = activeShadowDir[0]
                    lastShadowDirY = activeShadowDir[1]
                    lastShadowDirZ = activeShadowDir[2]
                    perfProfiler.recordCurrentStageDraw(
                        lit.shadowDrawCalls + skinnedLit.shadowDrawCalls,
                        lit.shadowTriangleCount + skinnedLit.shadowTriangleCount
                    )
                }
            }

            // Stage: Opaque world (Terrain + Buildings + Environment)
            perfProfiler.beginStage(PerfProfiler.STAGE_OPAQUE)
            val clearR = if (isLevel1) 0.09f else biome.fogR
            val clearG = if (isLevel1) 0.11f else biome.fogG
            val clearB = if (isLevel1) 0.15f else biome.fogB
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glCullFace(GLES30.GL_BACK)
            GLES30.glClearColor(clearR, clearG, clearB, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

            val ambScale = if (isCatacombs) catLight.ambientScale else 1f
            val ambR = if (isLevel1) dbg.ambientIntensity * 0.92f else biome.ambientR * ambScale
            val ambG = if (isLevel1) dbg.ambientIntensity * 1.00f else biome.ambientG * ambScale
            val ambB = if (isLevel1) dbg.ambientIntensity * 1.18f else biome.ambientB * ambScale
            val moonIntensity = if (isLevel1) dbg.moonIntensity else if (isCatacombs) 0.0f else 0.16f
            val exposure = if (isLevel1) dbg.exposure else if (isCatacombs) catLight.exposure else 1.02f
            val minBrightness = if (isLevel1) LEVEL1_CONFIG.minBrightnessFloor else if (isCatacombs) catLight.minBrightness else 0.0f
            val fogDistScale = if (isLevel1 && dbg.distFogDensity > 0.01f) (1f / dbg.distFogDensity).coerceIn(0.25f, 8.0f) else 1f
            val torchStartBonus = LEVEL1_CONFIG.fogStartTorch - LEVEL1_CONFIG.fogStartDim
            val torchEndBonus = LEVEL1_CONFIG.fogEndTorch - LEVEL1_CONFIG.fogEndDim
            val fogStart = if (isLevel1) {
                if (dbg.distFogDensity <= 0.01f) 140f
                else (dbg.fogStartDim + torchStartBonus * torchLightBlend) * fogDistScale
            } else if (isCatacombs) catLight.fogStartM else 8.2f
            val fogEnd = if (isLevel1) {
                if (dbg.distFogDensity <= 0.01f) 220f
                else (dbg.fogEndDim + torchEndBonus * torchLightBlend) * fogDistScale
            } else if (isCatacombs) maxOf(catLight.fogEndM, catLight.fogStartM + 0.5f) else 15.8f
            val shadowStrength = if (shadowsActive) (if (isCatacombs) catLight.shadowStrength else 0.72f) else 0f

            // Level 1 multi-texture terrain heightmap pass (16x16 terrain chunks when enabled)
            val cm = cemeteryMeshes
            if (l1 != null && cm != null) {
                drawTerrainPass(
                    cm = cm,
                    useChunks = dbg.perfTerrainChunks,
                    camEyeX = camEyeX, camEyeY = camEyeY, camEyeZ = camEyeZ,
                    heroX = renderHeroX, heroY = heroGroundY, heroZ = renderHeroZ,
                    ambR = ambR, ambG = ambG, ambB = ambB,
                    fogR = clearR, fogG = clearG, fogB = clearB,
                    fogStart = fogStart, fogEnd = fogEnd,
                    shadowStrength = shadowStrength,
                    moonIntensity = moonIntensity,
                    exposure = exposure,
                    minBrightness = minBrightness,
                    groundDetail = dbg.groundDetail,
                    fogGroundDensity = dbg.effectiveGroundFogDensity(),
                    groundMistStrength = dbg.groundMistStrength,
                    heroClearRadiusMeters = dbg.heroClearRadiusCells * LEVEL1_CONFIG.cellSizeMeters,
                    fogDriftSpeed = 0f,
                    time = time,
                    shaderLightCount = shaderLightCount,
                    lightShaderOptFlag = lightShaderOptFlag,
                    normalMapsFlag = normalMapsFlag,
                    shadowDirX = activeShadowDir[0],
                    shadowDirY = activeShadowDir[1],
                    shadowDirZ = activeShadowDir[2],
                    shadowCasterSlot = activeShadowCasterSlot.toFloat(),
                    shadowCasterWeight = activeShadowCasterWeight,
                    wallMaskEnabled = dbg.torchWallOcclusionEnabled
                )
            }

            // Begin lit PBR pass with baked 2D wall light-occlusion mask
            val cmCat = catacombMeshes
            val activeWallMaskTex = when {
                isCatacombs -> cmCat?.wallLightMaskTexId ?: 0
                isLevel1 -> cm?.wallLightMaskTexId ?: 0
                else -> dungeonMeshes?.wallLightMaskTexId ?: 0
            }
            val activeWallMaskOriginX = when {
                isCatacombs -> cmCat?.wallLightMaskOriginX ?: 0f
                isLevel1 -> cm?.wallLightMaskOriginX ?: 0f
                else -> dungeonMeshes?.wallLightMaskOriginX ?: 0f
            }
            val activeWallMaskOriginZ = when {
                isCatacombs -> cmCat?.wallLightMaskOriginZ ?: 0f
                isLevel1 -> cm?.wallLightMaskOriginZ ?: 0f
                else -> dungeonMeshes?.wallLightMaskOriginZ ?: 0f
            }
            val activeWallMaskInvX = when {
                isCatacombs -> cmCat?.wallLightMaskInvSizeX ?: 1f
                isLevel1 -> cm?.wallLightMaskInvSizeX ?: 1f
                else -> dungeonMeshes?.wallLightMaskInvSizeX ?: 1f
            }
            val activeWallMaskInvZ = when {
                isCatacombs -> cmCat?.wallLightMaskInvSizeZ ?: 1f
                isLevel1 -> cm?.wallLightMaskInvSizeZ ?: 1f
                else -> dungeonMeshes?.wallLightMaskInvSizeZ ?: 1f
            }
            val activeWallMaskMaxDist = when {
                isCatacombs -> cmCat?.wallLightMaskMaxDist ?: 1.6f
                isLevel1 -> cm?.wallLightMaskMaxDist ?: 1.6f
                else -> dungeonMeshes?.wallLightMaskMaxDist ?: 1.6f
            }
            beginLitPass(
                camEyeX, camEyeY, camEyeZ,
                renderHeroX, renderHeroZ,
                ambR, ambG, ambB,
                clearR, clearG, clearB,
                fogStart = fogStart, fogEnd = fogEnd,
                shadowStrength = shadowStrength,
                heroY = heroGroundY,
                moonIntensity = moonIntensity,
                exposure = exposure,
                minBrightness = minBrightness,
                shaderLightCount = shaderLightCount,
                lightShaderOptFlag = lightShaderOptFlag,
                normalMapsFlag = normalMapsFlag,
                shadowDirX = activeShadowDir[0],
                shadowDirY = activeShadowDir[1],
                shadowDirZ = activeShadowDir[2],
                shadowCasterSlot = activeShadowCasterSlot.toFloat(),
                shadowCasterWeight = activeShadowCasterWeight,
                lightsAlreadyLinearized = true,
                wallMaskTexId = activeWallMaskTex,
                wallMaskOriginX = activeWallMaskOriginX,
                wallMaskOriginZ = activeWallMaskOriginZ,
                wallMaskInvSizeX = activeWallMaskInvX,
                wallMaskInvSizeZ = activeWallMaskInvZ,
                wallMaskMaxDist = activeWallMaskMaxDist,
                wallMaskEnabled = (!isLevel1 && !isCatacombs) || dbg.torchWallOcclusionEnabled,
                occMinAtt = if (isCatacombs) catLight.occMinAtt else 0.025f,
                occSmoothLo = if (isCatacombs) catLight.occSmoothLo else 0.02f,
                occSmoothHi = if (isCatacombs) catLight.occSmoothHi else 0.12f,
                occMaxSteps = if (isCatacombs) catLight.occMaxSteps else 10,
                fillLightScale = if (isCatacombs) catLight.fillLightScale else -1f,
                syncSkinned = dbg.perfHeroSkinned || (!isLevel1 && dbg.perfEnemySkinned)
            )

            var visibleCount = 0
            val litOpaqueStartDc = lit.drawCalls
            val litOpaqueStartTri = lit.triangleCount

            if (l1 != null && cm != null) {
                lit.setCutCone(
                    heroRadiusM = cutawayController.activeConeHeroRadiusM,
                    screenRadiusM = cutawayController.activeConeScreenRadiusM,
                    rimM = dbg.cutConeRimM,
                    behindGuardM = dbg.cutBehindGuardM,
                    targetX = renderHeroX,
                    targetY = cutawayController.heroFloorY + CutawayController.HERO_FEET_OFFSET_Y,
                    targetZ = renderHeroZ,
                    debugZone = dbg.showCutDebug
                )
                lit.setCutBoxes(0)

                // Floors, stairs and pit walls never cut
                lit.setCutMode(0)
                drawStaticLit(cm.cryptPitWalls, textures.mossyStone, 0.44f, 0.45f, 0.48f, 0.04f)
                drawStaticLit(cm.stepsMesh, textures.cryptSteps, 0.84f, 0.84f, 0.86f, 0.14f)
                drawStaticLit(cm.storeFloorMesh, textures.weatheredWood, 0.70f, 0.64f, 0.56f, 0.05f)

                // Building walls & doorway lintels: single camera-ray cylinder cutaway with back-face void seal
                fun drawCuttableWall(mesh: GlMesh, texId: Int, cr: Float, cg: Float, cb: Float, blend: Float) {
                    if (dbg.cutEnabled && blend > 0.002f) {
                        lit.setCutMode(1, blend)
                        GLES30.glDisable(GLES30.GL_CULL_FACE)
                        try {
                            drawStaticLit(mesh, texId, cr, cg, cb, 0.08f)
                        } finally {
                            GLES30.glEnable(GLES30.GL_CULL_FACE)
                        }
                    } else {
                        lit.setCutMode(0)
                        drawStaticLit(mesh, texId, cr, cg, cb, 0.08f)
                    }
                }

                drawCuttableWall(cm.cryptWallNorth, textures.mossyStone, 0.84f, 0.84f, 0.80f, cutawayController.cryptWallNorthCut)
                drawCuttableWall(cm.cryptWallSouth, textures.mossyStone, 0.84f, 0.84f, 0.80f, cutawayController.cryptWallSouthCut)
                drawCuttableWall(cm.cryptWallWest, textures.mossyStone, 0.84f, 0.84f, 0.80f, cutawayController.cryptWallWestCut)
                drawCuttableWall(cm.cryptWallEast, textures.mossyStone, 0.84f, 0.84f, 0.80f, cutawayController.cryptWallEastCut)

                drawCuttableWall(cm.storeWallNorth, textures.brickPillar, 0.86f, 0.82f, 0.78f, cutawayController.storeWallNorthCut)
                drawCuttableWall(cm.storeWallSouth, textures.brickPillar, 0.86f, 0.82f, 0.78f, cutawayController.storeWallSouthCut)
                drawCuttableWall(cm.storeWallWest, textures.brickPillar, 0.86f, 0.82f, 0.78f, cutawayController.storeWallWestCut)
                drawCuttableWall(cm.storeWallEast, textures.brickPillar, 0.86f, 0.82f, 0.78f, cutawayController.storeWallEastCut)

                // Doorway lintels use the exact same cylinder cutaway as their adjoining doorway wall
                val cryptDoorCut = if (l1.crypt.doorFacingDirY < 0) cutawayController.cryptWallNorthCut else cutawayController.cryptWallSouthCut
                val storeDoorCut = if (l1.storehouse.doorFacingDirY < 0) cutawayController.storeWallNorthCut else cutawayController.storeWallSouthCut
                drawCuttableWall(cm.cryptLintelMesh, textures.mossyStone, 0.84f, 0.84f, 0.80f, cryptDoorCut)
                drawCuttableWall(cm.storeLintelMesh, textures.brickPillar, 0.86f, 0.82f, 0.78f, storeDoorCut)

                // Building roofs fade smoothly so unentered roofs don't float around a cylinder edge
                drawFadingArchMesh(cm.cryptRoofMesh, textures.mossyStone, 0.62f, 0.64f, 0.66f, 0.06f, if (dbg.cutEnabled) cutawayController.cryptRoofHide else 0f)
                drawFadingArchMesh(cm.storeRoofMesh, textures.weatheredWood, 0.62f, 0.56f, 0.50f, 0.05f, if (dbg.cutEnabled) cutawayController.storeRoofHide else 0f)

                // Step C: Static world chunk batches (trees untouched; pillars cylinder-cut solid; iron fences clip-only cylinder)
                val grid = cm.spatialGrid
                if (dbg.perfStaticBatching) {
                    val batchRad = LEVEL1_CONFIG.obstacleCullRadiusMeters
                    val batchRadSq = batchRad * batchRad
                    val batches = cm.staticBatches
                    val occCount = if (dbg.cutEnabled) cutawayController.activeOccluderCount else 0
                    lit.setCutBoxes(occCount, cutawayController.activeOccluderRects, cutawayController.activeOccluderBlends)
                    for (ci in batches.indices) {
                        val ch = batches[ci]
                        val cdx = ch.centerX - renderHeroX
                        val cdz = ch.centerZ - renderHeroZ
                        val maxR = batchRad + ch.boundingRadius
                        val cdSq = cdx * cdx + cdz * cdz
                        if (cdSq > maxR * maxR && cdSq > batchRadSq) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, ch.centerX, 1.5f, ch.centerZ, ch.boundingRadius + 3.5f)) continue
                        val draws = ch.draws
                        for (di in draws.indices) {
                            val dr = draws[di]
                            if (dr.isFence && !dbg.perfFencesEnabled) continue
                            if (dr.isTree && !dbg.perfTreesEnabled) continue
                            if (dr.isTree || !dr.isCuttable || occCount == 0) {
                                lit.setCutMode(0)
                                lit.drawBatched(dr.mesh, identityMatrix, activeVp, dr.texId, 1f, 1f, 1f, dr.spec, 0f, alphaCutoff = dr.alphaCutoff)
                            } else if (dr.isFence || dr.texId == textures.ironFence || dr.texId == textures.rustedIron || dr.texId == textures.ironFenceAtlasTex) {
                                lit.setCutMode(2)
                                lit.drawBatched(dr.mesh, identityMatrix, activeVp, dr.texId, 1f, 1f, 1f, dr.spec, 0f, alphaCutoff = dr.alphaCutoff)
                            } else {
                                lit.setCutMode(1)
                                GLES30.glDisable(GLES30.GL_CULL_FACE)
                                try {
                                    lit.drawBatched(dr.mesh, identityMatrix, activeVp, dr.texId, 1f, 1f, 1f, dr.spec, 0f, alphaCutoff = dr.alphaCutoff)
                                } finally {
                                    GLES30.glEnable(GLES30.GL_CULL_FACE)
                                }
                            }
                            visibleCount++
                        }
                    }
                    lit.setCutBoxes(0)
                    lit.setCutMode(0)
                }

                // Torches (wall sconces always here; free-standing poles here only if static batching is OFF)
                val torchCull = LEVEL1_CONFIG.torchCullRadiusMeters
                val torchCullSq = torchCull * torchCull
                if (dbg.perfChunkCulling) {
                    grid.chunkRangeForRadius(renderHeroX, renderHeroZ, torchCull, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCy = chunkBoundsScratch[2]; val maxCy = chunkBoundsScratch[3]
                    for (cy in minCy..maxCy) {
                        for (cx in minCx..maxCx) {
                            val bucket = grid.brazierChunks[cy * grid.chunkCols + cx]
                            for (bi in bucket.indices) {
                                val b = floor.braziers[bucket[bi]]
                                if (dbg.perfStaticBatching && b.isFreeStanding) continue
                                val dx = b.x - renderHeroX
                                val dz = b.z - renderHeroZ
                                if (dx * dx + dz * dz > torchCullSq) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 1.5f)) continue
                                if (b.isFreeStanding) {
                                    envRenderer.drawStandingTorch(lit, vpMatrix, b, 0f)
                                } else {
                                    envRenderer.drawWallTorch(lit, vpMatrix, b)
                                }
                                visibleCount++
                            }
                        }
                    }
                } else {
                    val braziers = floor.braziers
                    for (bi in braziers.indices) {
                        val b = braziers[bi]
                        if (dbg.perfStaticBatching && b.isFreeStanding) continue
                        val dx = b.x - renderHeroX
                        val dz = b.z - renderHeroZ
                        if (dx * dx + dz * dz > torchCullSq) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 1.5f)) continue
                        if (b.isFreeStanding) {
                            envRenderer.drawStandingTorch(lit, vpMatrix, b, 0f)
                        } else {
                            envRenderer.drawWallTorch(lit, vpMatrix, b)
                        }
                        visibleCount++
                    }
                }

                // Trees (opaque bare autumn oaks & spruces) — excluded from cutaway as requested
                val treeCull = LEVEL1_CONFIG.treeCullRadiusMeters
                val treeCullSq = treeCull * treeCull
                if (dbg.perfTreesEnabled && !dbg.perfStaticBatching) {
                    lit.setCutMode(0)
                    if (dbg.perfChunkCulling) {
                        grid.chunkRangeForRadius(renderHeroX, renderHeroZ, treeCull, chunkBoundsScratch)
                        val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                        val minCy = chunkBoundsScratch[2]; val maxCy = chunkBoundsScratch[3]
                        for (cy in minCy..maxCy) {
                            for (cx in minCx..maxCx) {
                                val bucket = grid.treeChunks[cy * grid.chunkCols + cx]
                                for (ti in bucket.indices) {
                                    val t = l1.trees[bucket[ti]]
                                    val dx = t.x - renderHeroX
                                    val dz = t.y - renderHeroZ
                                    if (dx * dx + dz * dz > treeCullSq) continue
                                    if (!PerfMath.isSphereInFrustum(frustumPlanes, t.x, 3.0f, t.y, 4.5f * t.scale)) continue
                                    drawLevel1Tree(cm, t, dbg.perfMergedTrees)
                                    visibleCount++
                                }
                            }
                        }
                    } else {
                        val trees = l1.trees
                        for (ti in trees.indices) {
                            val t = trees[ti]
                            val dx = t.x - renderHeroX
                            val dz = t.y - renderHeroZ
                            if (dx * dx + dz * dz > treeCullSq) continue
                            if (!PerfMath.isSphereInFrustum(frustumPlanes, t.x, 3.0f, t.y, 4.5f * t.scale)) continue
                            drawLevel1Tree(cm, t, dbg.perfMergedTrees)
                            visibleCount++
                        }
                    }
                }

                // Dry bushes (only when static batching is OFF)
                if (!dbg.perfStaticBatching) {
                    if (dbg.perfChunkCulling) {
                        grid.chunkRangeForRadius(renderHeroX, renderHeroZ, treeCull, chunkBoundsScratch)
                        val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                        val minCy = chunkBoundsScratch[2]; val maxCy = chunkBoundsScratch[3]
                        for (cy in minCy..maxCy) {
                            for (cx in minCx..maxCx) {
                                val bucket = grid.naturePropChunks[cy * grid.chunkCols + cx]
                                for (ni in bucket.indices) {
                                    val np = l1.natureProps[bucket[ni]]
                                    if (np.kind != NaturePropKind.DRY_BUSH) continue
                                    val dx = np.x - renderHeroX
                                    val dz = np.y - renderHeroZ
                                    if (dx * dx + dz * dz > treeCullSq) continue
                                    drawLevel1Bush(cm, np)
                                    visibleCount++
                                }
                            }
                        }
                    } else {
                        val nps = l1.natureProps
                        for (ni in nps.indices) {
                            val np = nps[ni]
                            if (np.kind != NaturePropKind.DRY_BUSH) continue
                            val dx = np.x - renderHeroX
                            val dz = np.y - renderHeroZ
                            if (dx * dx + dz * dz > treeCullSq) continue
                            drawLevel1Bush(cm, np)
                            visibleCount++
                        }
                    }
                }

                // Level 1 Obstacles:
                // When perfStaticBatching is ON, ONLY dynamic/destructible obstacles remain here
                // (WOOD_FENCE with intact merged cache vs per-part break animation, STOREHOUSE_DOOR, CRYPT_GATE).
                val obsCull = LEVEL1_CONFIG.obstacleCullRadiusMeters
                val obsCullSq = obsCull * obsCull
                if (dbg.perfChunkCulling) {
                    grid.chunkRangeForRadius(renderHeroX, renderHeroZ, obsCull, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCy = chunkBoundsScratch[2]; val maxCy = chunkBoundsScratch[3]
                    for (cy in minCy..maxCy) {
                        for (cx in minCx..maxCx) {
                            val bucket = grid.obstacleChunks[cy * grid.chunkCols + cx]
                            for (oi in bucket.indices) {
                                val o = floor.obstacles[bucket[oi]]
                                if (dbg.perfStaticBatching && isStaticBatchableObstacle(o.kind)) continue
                                if (!dbg.perfFencesEnabled && (o.kind == ObstacleKind.WOOD_FENCE || o.kind == ObstacleKind.IRON_FENCE)) continue
                                val dx = o.x - renderHeroX
                                val dz = o.z - renderHeroZ
                                if (dx * dx + dz * dz > obsCullSq) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, o.x, 1.0f, o.z, 2.2f)) continue
                                drawLevel1SingleObstacle(cm, o, 0f, time, dbg.perfMergedFence, dbg.cutEnabled)
                                visibleCount++
                            }
                        }
                    }
                } else {
                    val obs = floor.obstacles
                    for (oi in obs.indices) {
                        val o = obs[oi]
                        if (dbg.perfStaticBatching && isStaticBatchableObstacle(o.kind)) continue
                        if (!dbg.perfFencesEnabled && (o.kind == ObstacleKind.WOOD_FENCE || o.kind == ObstacleKind.IRON_FENCE)) continue
                        val dx = o.x - renderHeroX
                        val dz = o.z - renderHeroZ
                        if (dx * dx + dz * dz > obsCullSq) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, o.x, 1.0f, o.z, 2.2f)) continue
                        drawLevel1SingleObstacle(cm, o, 0f, time, dbg.perfMergedFence, dbg.cutEnabled)
                        visibleCount++
                    }
                }

                // Reset cutaway before props/chests
                lit.setCutMode(0)
                lit.setCutBoxes(0)

                // Breakable props (crates — suppressed inside unentered rooms with Fog of War)
                val propCull = LEVEL1_CONFIG.propCullRadiusMeters
                val propCullSq = propCull * propCull
                if (dbg.perfChunkCulling) {
                    grid.chunkRangeForRadius(renderHeroX, renderHeroZ, propCull, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCy = chunkBoundsScratch[2]; val maxCy = chunkBoundsScratch[3]
                    for (cy in minCy..maxCy) {
                        for (cx in minCx..maxCx) {
                            val bucket = grid.propChunks[cy * grid.chunkCols + cx]
                            for (pi in bucket.indices) {
                                val p = floor.props[bucket[pi]]
                                if (isHiddenInUnenteredRoom(p.x, p.z, l1, cat, dbg)) continue
                                val dx = p.x - renderHeroX
                                val dz = p.z - renderHeroZ
                                if (dx * dx + dz * dz > propCullSq) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, p.x, 0.4f, p.z, 1.2f)) continue
                                drawLevel1CrateOrDebris(p, 0f)
                                visibleCount++
                            }
                        }
                    }
                } else {
                    val props = floor.props
                    for (pi in props.indices) {
                        val p = props[pi]
                        if (isHiddenInUnenteredRoom(p.x, p.z, l1, cat, dbg)) continue
                        val dx = p.x - renderHeroX
                        val dz = p.z - renderHeroZ
                        if (dx * dx + dz * dz > propCullSq) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, p.x, 0.4f, p.z, 1.2f)) continue
                        drawLevel1CrateOrDebris(p, 0f)
                        visibleCount++
                    }
                }

                // Loot chests (suppressed inside unentered rooms with Fog of War)
                val chestCull = LEVEL1_CONFIG.chestCullRadiusMeters
                val chestCullSq = chestCull * chestCull
                if (dbg.perfChunkCulling) {
                    grid.chunkRangeForRadius(renderHeroX, renderHeroZ, chestCull, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCy = chunkBoundsScratch[2]; val maxCy = chunkBoundsScratch[3]
                    for (cy in minCy..maxCy) {
                        for (cx in minCx..maxCx) {
                            val bucket = grid.chestChunks[cy * grid.chunkCols + cx]
                            for (ci in bucket.indices) {
                                val c = floor.chests[bucket[ci]]
                                if (isHiddenInUnenteredRoom(c.x, c.z, l1, cat, dbg)) continue
                                val dx = c.x - renderHeroX
                                val dz = c.z - renderHeroZ
                                if (dx * dx + dz * dz > chestCullSq) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, c.x, 0.5f, c.z, 1.4f)) continue
                                envRenderer.drawChest(lit, vpMatrix, c, 0f)
                                visibleCount++
                            }
                        }
                    }
                } else {
                    val chests = floor.chests
                    for (ci in chests.indices) {
                        val c = chests[ci]
                        if (isHiddenInUnenteredRoom(c.x, c.z, l1, cat, dbg)) continue
                        val dx = c.x - renderHeroX
                        val dz = c.z - renderHeroZ
                        if (dx * dx + dz * dz > chestCullSq) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, c.x, 0.5f, c.z, 1.4f)) continue
                        envRenderer.drawChest(lit, vpMatrix, c, 0f)
                        visibleCount++
                    }
                }

                // Grave corner shovels (5% interactive spawn, undug only)
                val shovels = floor.graveShovels
                for (si in shovels.indices) {
                    val s = shovels[si]
                    if (s.dug) continue
                    val dx = s.shovelX - renderHeroX
                    val dz = s.shovelZ - renderHeroZ
                    if (dx * dx + dz * dz > propCullSq) continue
                    if (!PerfMath.isSphereInFrustum(frustumPlanes, s.shovelX, 0.55f, s.shovelZ, 1.0f)) continue
                    envRenderer.drawGraveShovel(lit, vpMatrix, s, 0f)
                    visibleCount++
                }
            } else if (cat != null && cmCat != null) {
                // Static spawn-locked wall heights & orientations (2.5 m / 1.2 m / 1.5 m / sloped turns) with no cutaway.
                lit.setCutMode(0)
                lit.setCutBoxes(0)

                val chunkStartDc = lit.drawCalls
                val chunkStartTri = lit.triangleCount
                var chunkVis = 0
                val chunkCullDist = 26f
                val chunks = cmCat.chunks
                val showWallCats = dbg.debugShowWallCategories
                for (ci in chunks.indices) {
                    val ch = chunks[ci]
                    val cdx = ch.centerX - renderHeroX
                    val cdz = ch.centerZ - renderHeroZ
                    val maxR = chunkCullDist + ch.boundingRadius
                    if (cdx * cdx + cdz * cdz > maxR * maxR) continue
                    if (!PerfMath.isSphereInFrustum(frustumPlanes, ch.centerX, 1.25f, ch.centerZ, ch.boundingRadius + 2.5f)) continue
                    chunkVis++

                    ch.floorMesh?.let { drawStaticLit(it, textures.stoneFloor, biome.floorTintR, biome.floorTintG, biome.floorTintB, 0.04f); visibleCount++ }
                    ch.stairsMesh?.let { drawStaticLit(it, textures.cryptSteps, 0.78f, 0.78f, 0.80f, 0.10f); visibleCount++ }
                    if (showWallCats) {
                        ch.wallHighMesh?.let { drawStaticLit(it, textures.white, 0.24f, 0.68f, 1.00f, 0.04f); visibleCount++ }
                        ch.wallLowMesh?.let { drawStaticLit(it, textures.white, 0.26f, 0.92f, 0.42f, 0.04f); visibleCount++ }
                        ch.wallOuterCornerMesh?.let { drawStaticLit(it, textures.white, 1.00f, 0.62f, 0.14f, 0.04f); visibleCount++ }
                        ch.wallInnerCornerMesh?.let { drawStaticLit(it, textures.white, 0.94f, 0.30f, 0.96f, 0.04f); visibleCount++ }
                        ch.wallLowCapMesh?.let { drawStaticLit(it, textures.white, 0.96f, 0.92f, 0.56f, 0.04f); visibleCount++ }
                    } else {
                        ch.wallHighMesh?.let { drawStaticLit(it, textures.stoneWall, biome.wallTintR, biome.wallTintG, biome.wallTintB, 0.04f); visibleCount++ }
                        ch.wallLowMesh?.let { drawStaticLit(it, textures.stoneWall, biome.wallTintR, biome.wallTintG, biome.wallTintB, 0.04f); visibleCount++ }
                        ch.wallOuterCornerMesh?.let { drawStaticLit(it, textures.stoneWall, biome.wallTintR, biome.wallTintG, biome.wallTintB, 0.04f); visibleCount++ }
                        ch.wallInnerCornerMesh?.let { drawStaticLit(it, textures.stoneWall, biome.wallTintR, biome.wallTintG, biome.wallTintB, 0.04f); visibleCount++ }
                        ch.wallLowCapMesh?.let { drawStaticLit(it, textures.stoneWall, biome.wallTintR * 0.78f, biome.wallTintG * 0.78f, biome.wallTintB * 0.80f, 0.06f); visibleCount++ }
                    }
                    ch.staticStoneMesh?.let { drawStaticLit(it, textures.mossyStone, 0.76f, 0.76f, 0.74f, 0.06f); visibleCount++ }
                    ch.staticWoodMesh?.let { drawStaticLit(it, textures.weatheredWood, 0.86f, 0.78f, 0.68f, 0.08f); visibleCount++ }
                    ch.staticIronMesh?.let { drawStaticLit(it, textures.rustedIron, 0.62f, 0.60f, 0.60f, 0.56f); visibleCount++ }
                }
                perfProfiler.catacombChunkDrawCalls = lit.drawCalls - chunkStartDc
                perfProfiler.catacombChunkTris = lit.triangleCount - chunkStartTri
                perfProfiler.catacombChunksVisible = chunkVis

                val torchStartDc = lit.drawCalls
                val torchStartTri = lit.triangleCount
                var torchVis = 0
                val hasCatBuckets = cmCat.brazierBuckets.isNotEmpty()
                val torchCullDist = 20f
                val torchCullSq = torchCullDist * torchCullDist
                if (hasCatBuckets) {
                    cmCat.chunkRangeForRadius(renderHeroX, renderHeroZ, torchCullDist, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCz = chunkBoundsScratch[2]; val maxCz = chunkBoundsScratch[3]
                    for (cz in minCz..maxCz) {
                        for (cx in minCx..maxCx) {
                            val bucket = cmCat.brazierBuckets[cz * cmCat.chunkCols + cx]
                            for (i in bucket.indices) {
                                val b = floor.braziers[bucket[i]]
                                val dx = b.x - renderHeroX; val dz = b.z - renderHeroZ
                                if (dx * dx + dz * dz > torchCullSq) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 1.5f)) continue
                                envRenderer.drawWallTorch(lit, vpMatrix, b)
                                visibleCount++
                                torchVis++
                            }
                        }
                    }
                } else {
                    for (bi in floor.braziers.indices) {
                        val b = floor.braziers[bi]
                        val dx = b.x - renderHeroX; val dz = b.z - renderHeroZ
                        if (dx * dx + dz * dz > torchCullSq) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 1.5f)) continue
                        envRenderer.drawWallTorch(lit, vpMatrix, b)
                        visibleCount++
                        torchVis++
                    }
                }
                perfProfiler.catacombTorchDrawCalls = lit.drawCalls - torchStartDc
                perfProfiler.catacombTorchTris = lit.triangleCount - torchStartTri
                perfProfiler.catacombTorchesVisible = torchVis

                val obsStartDc = lit.drawCalls
                val obsStartTri = lit.triangleCount
                var obsVis = 0
                val obsCullDist = 22f
                val obsCullSq = obsCullDist * obsCullDist
                if (cmCat.dynamicObsBuckets.isNotEmpty()) {
                    cmCat.chunkRangeForRadius(renderHeroX, renderHeroZ, obsCullDist, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCz = chunkBoundsScratch[2]; val maxCz = chunkBoundsScratch[3]
                    for (cz in minCz..maxCz) {
                        for (cx in minCx..maxCx) {
                            val bucket = cmCat.dynamicObsBuckets[cz * cmCat.chunkCols + cx]
                            for (i in bucket.indices) {
                                val o = floor.obstacles[bucket[i]]
                                val dx = o.x - renderHeroX; val dz = o.z - renderHeroZ
                                if (dx * dx + dz * dz > obsCullSq) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, o.x, 1.0f, o.z, 2.2f)) continue
                                val searched = (o.id in cat.searchedInteractiveIds) || (o.id in cat.openedSafeIds)
                                envRenderer.drawCatacombDynamicObstacle(lit, vpMatrix, o, time, searched)
                                visibleCount++
                                obsVis++
                            }
                        }
                    }
                } else {
                    for (oi in floor.obstacles.indices) {
                        val o = floor.obstacles[oi]
                        when (o.kind) {
                            ObstacleKind.CATACOMB_DOOR,
                            ObstacleKind.CATACOMB_LOCKED_DOOR,
                            ObstacleKind.CATACOMB_PRISON_GATE,
                            ObstacleKind.CATACOMB_EXIT_DOOR,
                            ObstacleKind.CATACOMB_BARRICADE,
                            ObstacleKind.CATACOMB_DUMMY,
                            ObstacleKind.CATACOMB_WARDROBE,
                            ObstacleKind.CATACOMB_WEAPON_RACK,
                            ObstacleKind.CATACOMB_SAFE -> {
                                val dx = o.x - renderHeroX; val dz = o.z - renderHeroZ
                                if (dx * dx + dz * dz > obsCullSq) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, o.x, 1.0f, o.z, 2.2f)) continue
                                val searched = (o.id in cat.searchedInteractiveIds) || (o.id in cat.openedSafeIds)
                                envRenderer.drawCatacombDynamicObstacle(lit, vpMatrix, o, time, searched)
                                visibleCount++
                                obsVis++
                            }
                            else -> Unit
                        }
                    }
                }
                perfProfiler.catacombDynamicObsDrawCalls = lit.drawCalls - obsStartDc
                perfProfiler.catacombDynamicObsTris = lit.triangleCount - obsStartTri
                perfProfiler.catacombDynamicObsVisible = obsVis

                val propStartDc = lit.drawCalls
                val propStartTri = lit.triangleCount
                var propVis = 0
                val propCullDist = 22f
                val propCullSq = propCullDist * propCullDist
                if (cmCat.propBuckets.isNotEmpty()) {
                    cmCat.chunkRangeForRadius(renderHeroX, renderHeroZ, propCullDist, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCz = chunkBoundsScratch[2]; val maxCz = chunkBoundsScratch[3]
                    for (cz in minCz..maxCz) {
                        for (cx in minCx..maxCx) {
                            val bucket = cmCat.propBuckets[cz * cmCat.chunkCols + cx]
                            for (i in bucket.indices) {
                                val p = floor.props[bucket[i]]
                                val dx = p.x - renderHeroX; val dz = p.z - renderHeroZ
                                if (dx * dx + dz * dz > propCullSq) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, p.x, 0.4f, p.z, 1.2f)) continue
                                drawLevel1CrateOrDebris(p, 0f)
                                visibleCount++
                                propVis++
                            }
                        }
                    }
                } else {
                    for (pi in floor.props.indices) {
                        val p = floor.props[pi]
                        val dx = p.x - renderHeroX; val dz = p.z - renderHeroZ
                        if (dx * dx + dz * dz > propCullSq) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, p.x, 0.4f, p.z, 1.2f)) continue
                        drawLevel1CrateOrDebris(p, 0f)
                        visibleCount++
                        propVis++
                    }
                }
                perfProfiler.catacombPropsDrawCalls = lit.drawCalls - propStartDc
                perfProfiler.catacombPropsTris = lit.triangleCount - propStartTri
                perfProfiler.catacombPropsVisible = propVis
            } else {
                dungeonMeshes?.let { dm ->
                    drawStaticLit(dm.floorMesh, textures.stoneFloor, biome.floorTintR, biome.floorTintG, biome.floorTintB, 0.04f)
                    drawStaticLit(dm.wallMesh, textures.stoneWall, biome.wallTintR, biome.wallTintG, biome.wallTintB, 0.03f)
                    drawStaticLit(dm.capMesh, textures.iron, 0.36f, 0.32f, 0.30f, 0.0f)
                }
                var bossAlive = false
                for (ei in floor.enemies.indices) {
                    if (floor.enemies[ei].kind.isBoss) { bossAlive = true; break }
                }
                if (bossAlive) {
                    for (i in -1..1) {
                        drawBox(floor.stairsX + i * 0.25f, 0.08f, floor.stairsZ, 0f, 0.06f, 0.08f, 0.9f, textures.iron, 0.6f, 0.56f, 0.52f, 0.35f)
                    }
                }
                val torchCullSq = 16.5f * 16.5f
                for (bi in floor.braziers.indices) {
                    val b = floor.braziers[bi]
                    val dx = b.x - hero.x; val dz = b.z - hero.z
                    if (dx * dx + dz * dz > torchCullSq) continue
                    if (b.isFreeStanding) envRenderer.drawStandingTorch(lit, vpMatrix, b, floor.terrainHeightAtSim(b.x, b.z))
                    else envRenderer.drawWallTorch(lit, vpMatrix, b)
                    visibleCount++
                }
                val obsCullSq = 17.5f * 17.5f
                for (oi in floor.obstacles.indices) {
                    val o = floor.obstacles[oi]
                    val dx = o.x - hero.x; val dz = o.z - hero.z
                    if (dx * dx + dz * dz > obsCullSq) continue
                    drawObstacle(o, time)
                    visibleCount++
                }
                val propCullSq = 30f * 30f
                for (pi in floor.props.indices) {
                    val p = floor.props[pi]
                    val dx = p.x - hero.x; val dz = p.z - hero.z
                    if (dx * dx + dz * dz > propCullSq) continue
                    val py = floor.terrainHeightAtSim(p.x, p.z)
                    if (!p.alive) {
                        envRenderer.drawBrokenPropDebris(lit, vpMatrix, p)
                        continue
                    }
                    if (p.kind == PropKind.BARREL) {
                        drawCylinder(p.x, py + 0.34f, p.z, 0.54f, 0.68f, textures.wood, 0.92f, 0.78f, 0.62f, 0.08f)
                        drawCylinder(p.x, py + 0.18f, p.z, 0.56f, 0.06f, textures.iron, 0.48f, 0.46f, 0.44f, 0.42f)
                        drawCylinder(p.x, py + 0.50f, p.z, 0.56f, 0.06f, textures.iron, 0.48f, 0.46f, 0.44f, 0.42f)
                    } else {
                        drawBox(p.x, py + 0.32f, p.z, p.rotY * (PI.toFloat() / 180f), 0.58f, 0.64f, 0.58f, textures.wood, 0.92f, 0.84f, 0.74f, 0.06f)
                        drawBox(p.x, py + 0.32f, p.z, p.rotY * (PI.toFloat() / 180f), 0.61f, 0.08f, 0.61f, textures.rustedIron, 0.56f, 0.52f, 0.50f, 0.42f)
                    }
                    visibleCount++
                }
                for (ci in floor.chests.indices) {
                    val c = floor.chests[ci]
                    val dx = c.x - hero.x; val dz = c.z - hero.z
                    if (dx * dx + dz * dz > propCullSq) continue
                    envRenderer.drawChest(lit, vpMatrix, c, floor.terrainHeightAtSim(c.x, c.z))
                    visibleCount++
                }
            }

            // Explicitly reset cutaway and GL state so nothing leaks onto actors
            lit.setCutMode(0)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDepthMask(true)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glUniform1f(lit.uOpacity, 1.0f)

            perfProfiler.recordCurrentStageDraw(
                lit.drawCalls - litOpaqueStartDc,
                lit.triangleCount - litOpaqueStartTri
            )

            // Stage: Actors (Hero, Enemies, Projectiles, Loot Drops, Solid Debris)
            perfProfiler.beginStage(PerfProfiler.STAGE_ACTORS)
            val litActorsStartDc = lit.drawCalls
            val litActorsStartTri = lit.triangleCount
            val skActorsStartDc = skinnedLit.drawCalls
            val skActorsStartTri = skinnedLit.triangleCount

            // Loot drops (height-matched to ground terrain, suppressed in unentered rooms)
            val lootStartDc = if (isCatacombs) lit.drawCalls else 0
            val lootStartTri = if (isCatacombs) lit.triangleCount else 0
            val lootDrops = simulation.lootDrops
            for (di in lootDrops.indices) {
                val d = lootDrops[di]
                if (isHiddenInUnenteredRoom(d.x, d.z, l1, cat, dbg)) continue
                val dy = floor.terrainHeightAtSim(d.x, d.z)
                val bob = dy + d.y + sin(time * 3.4f + d.id) * 0.045f
                when (d.kind) {
                    LootKind.GOLD -> heroRenderer.drawDroppedGold(lit, vpMatrix, d.x, bob, d.z, time * 32f + d.id * 47f, d.amount)
                    LootKind.IRON -> heroRenderer.drawDroppedIron(lit, vpMatrix, textures, d.x, bob, d.z, time * 26f + d.id * 61f)
                    LootKind.BANDAGE -> heroRenderer.drawDroppedBandage(lit, vpMatrix, d.x, bob, d.z, time * 22f + d.id * 29f)
                    LootKind.CRYPT_KEY -> heroRenderer.drawDroppedCryptKey(lit, vpMatrix, d.x, bob, d.z, time * 72f + d.id * 37f)
                    LootKind.GEAR -> d.item?.let { item ->
                        heroRenderer.drawDroppedGear(lit, vpMatrix, textures, item, d.x, bob, d.z, time * 56f + d.id * 53f)
                    }
                }
                visibleCount++
            }
            if (isCatacombs) {
                perfProfiler.catacombLootDrawCalls = lit.drawCalls - lootStartDc
                perfProfiler.catacombLootTris = lit.triangleCount - lootStartTri
            }

            // Projectiles (steel crossbow bolts)
            val projStartDc = if (isCatacombs) lit.drawCalls else 0
            val projStartTri = if (isCatacombs) lit.triangleCount else 0
            val projectiles = simulation.projectiles
            for (pi in projectiles.indices) {
                val p = projectiles[pi]
                val py = floor.terrainHeightAtSim(p.x, p.z)
                val yaw = atan2(p.vx, p.vz)
                val pr: Float; val pg: Float; val pb: Float
                if (p.fromHero) { pr = 0.96f; pg = 0.84f; pb = 0.45f }
                else { pr = 0.96f; pg = 0.36f; pb = 0.26f }
                drawBox(p.x, py + 0.78f, p.z, yaw, 0.09f, 0.08f, 0.62f, textures.white, pr, pg, pb, 0.6f)
                visibleCount++
            }
            val projDc = if (isCatacombs) lit.drawCalls - projStartDc else 0
            val projTri = if (isCatacombs) lit.triangleCount - projStartTri else 0

            // Articulated Hero (strictly untouched by cutaway and always uOpacity = 1.0)
            val heroStartDc = if (isCatacombs) lit.drawCalls else 0
            val heroStartTri = if (isCatacombs) lit.triangleCount else 0
            val skHeroStartDc = if (isCatacombs) skinnedLit.drawCalls else 0
            val skHeroStartTri = if (isCatacombs) skinnedLit.triangleCount else 0
            drawHero(heroPose, dt, heroGroundY, renderHeroX, renderHeroZ, renderHeroYaw)
            visibleCount++
            if (isCatacombs) {
                perfProfiler.catacombHeroDrawCalls = (lit.drawCalls - heroStartDc) + (skinnedLit.drawCalls - skHeroStartDc)
                perfProfiler.catacombHeroTris = (lit.triangleCount - heroStartTri) + (skinnedLit.triangleCount - skHeroStartTri)
            }

            // Articulated Enemies & Bosses (reuses single-pass frustum + distance visibility cache)
            if (!isLevel1 || dbg.perfEnemiesEnabled) {
                val useSkinnedEnemies = !isLevel1 && dbg.perfEnemySkinned
                val enStartDc = if (isCatacombs) lit.drawCalls else 0
                val enStartTri = if (isCatacombs) lit.triangleCount else 0
                val skStartDc = if (isCatacombs) skinnedLit.drawCalls else 0
                val skStartTri = if (isCatacombs) skinnedLit.triangleCount else 0
                var enVis = 0
                var switchedToSkinned = false
                val enemies = floor.enemies
                try {
                    for (vi in 0 until visibleEnemyCount) {
                        val e = enemies[visibleEnemyIndices[vi]]
                        val ex = visibleEnemyX[vi]
                        val ez = visibleEnemyZ[vi]
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, ex, 1.0f, ez, e.kind.scale * 1.5f)) continue
                        if (useSkinnedEnemies && !switchedToSkinned) {
                            GLES30.glUseProgram(skinnedLit.programId)
                            skinnedLit.invalidateMaterialCache()
                            switchedToSkinned = true
                        }
                        enemyRenderer.draw(
                            lit = lit,
                            vpMatrix = vpMatrix,
                            textures = textures,
                            e = e,
                            time = time,
                            groundY = 0f,
                            renderX = ex,
                            renderZ = ez,
                            renderYaw = visibleEnemyYaw[vi],
                            renderWalkCycle = visibleEnemyWalk[vi],
                            skinnedLit = if (useSkinnedEnemies) skinnedLit else null,
                            skinnedCache = if (useSkinnedEnemies) enemySkinnedCache else null,
                            useSkinned = useSkinnedEnemies
                        )
                        visibleCount++
                        if (isCatacombs) enVis++
                    }
                } finally {
                    if (switchedToSkinned) {
                        GLES30.glUseProgram(lit.programId)
                        lit.invalidateMaterialCache()
                    }
                }
                if (isCatacombs) {
                    perfProfiler.catacombEnemiesDrawCalls = (lit.drawCalls - enStartDc) + (skinnedLit.drawCalls - skStartDc)
                    perfProfiler.catacombEnemiesTris = (lit.triangleCount - enStartTri) + (skinnedLit.triangleCount - skStartTri)
                    perfProfiler.catacombEnemiesVisible = enVis
                }
            }

            // Solid physical debris particles (lit pass, NO glow/hitFlash)
            val partStartDc = if (isCatacombs) lit.drawCalls else 0
            val partStartTri = if (isCatacombs) lit.triangleCount else 0
            val particles = simulation.particles
            for (pti in particles.indices) {
                val pt = particles[pti]
                val pty = pt.y + (if (isLevel1) floor.terrainHeightAtSim(pt.x, pt.z) else 0f)
                when (pt.kind) {
                    ParticleKind.BLOOD -> {
                        val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
                        val s = pt.size * (0.45f + frac * 0.55f)
                        val yaw = atan2(pt.vx, pt.vz)
                        val speed = hypot(pt.vx, pt.vz)
                        val stretch = (1.1f + speed * 0.35f).coerceAtMost(2.8f)
                        drawBox(pt.x, pty, pt.z, yaw, s * 0.72f, s * 0.72f, s * stretch, textures.white, pt.r, pt.g, pt.b, 0.25f)
                    }
                    ParticleKind.SPLINTER -> {
                        val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
                        val s = pt.size * (0.55f + frac * 0.45f)
                        val spin = pt.life * 9f + pt.x * 3f
                        drawBox(pt.x, pty, pt.z, spin, s * 1.9f, s * 0.32f, s * 0.68f, textures.wood, pt.r, pt.g, pt.b, 0.04f)
                    }
                    ParticleKind.STONE -> {
                        val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
                        val s = pt.size * (0.60f + frac * 0.40f)
                        val spin = pt.life * 11f + pt.z * 5f
                        drawBox(pt.x, pty, pt.z, spin, s * 1.15f, s * 0.85f, s * 0.92f, textures.stoneWall, pt.r, pt.g, pt.b, 0.08f)
                    }
                    else -> Unit
                }
            }
            if (isCatacombs) {
                perfProfiler.catacombProjPartDrawCalls = projDc + (lit.drawCalls - partStartDc)
                perfProfiler.catacombProjPartTris = projTri + (lit.triangleCount - partStartTri)
                perfProfiler.catacombChestsDrawCalls = 0
                perfProfiler.catacombChestsTris = 0
                perfProfiler.catacombShovelsDrawCalls = 0
                perfProfiler.catacombShovelsTris = 0
                perfProfiler.catacombUiDrawCalls = 0
                perfProfiler.catacombUiTris = 0
            }
            perfProfiler.recordCurrentStageDraw(
                (lit.drawCalls - litActorsStartDc) + (skinnedLit.drawCalls - skActorsStartDc),
                (lit.triangleCount - litActorsStartTri) + (skinnedLit.triangleCount - skActorsStartTri)
            )

            // Disable color attribute and back-face culling before fog/sprites/billboards
            if (lit.aColor >= 0) GLES30.glDisableVertexAttribArray(lit.aColor)
            GLES30.glDisable(GLES30.GL_CULL_FACE)

            // Stage: Low-lying static ground fog pass (1 single layer over flat floor)
            perfProfiler.beginStage(PerfProfiler.STAGE_FOG)
            val effFogDensity = dbg.effectiveGroundFogDensity()
            if (l1 != null && cm != null && effFogDensity > 0.005f) {
                if (cm.fogMaskTexId != 0 && dbg.fogCollisionEnabled) {
                    val lowDiff = kotlin.math.abs(cm.fogMaskSliceLowY - dbg.fogCollisionSliceLowY)
                    val midDiff = kotlin.math.abs(cm.fogMaskSliceMidY - dbg.fogCollisionSliceMidY)
                    val highDiff = kotlin.math.abs(cm.fogMaskSliceHighY - dbg.fogCollisionSliceHighY)
                    if ((lowDiff > 0.004f || midDiff > 0.004f || highDiff > 0.004f) &&
                        (now - lastFogMaskRebakeNs) > 120_000_000L
                    ) {
                        val rebaked = StaticFogMaskBuilder.bake(
                            level1 = l1,
                            floor = floor,
                            resolution = cm.fogMaskWidth,
                            sliceLowY = dbg.fogCollisionSliceLowY,
                            sliceMidY = dbg.fogCollisionSliceMidY,
                            sliceHighY = dbg.fogCollisionSliceHighY,
                            graveRawData = textures.graveRawData
                        )
                        GlTextureHelper.updateRgbaMask(
                            texId = cm.fogMaskTexId,
                            texels = rebaked.rgbaTexels,
                            width = rebaked.width,
                            height = rebaked.height
                        )
                        cm.fogMaskSliceLowY = rebaked.sliceLowY
                        cm.fogMaskSliceMidY = rebaked.sliceMidY
                        cm.fogMaskSliceHighY = rebaked.sliceHighY
                        lastFogMaskRebakeNs = now
                    }
                }

                GLES30.glUseProgram(groundFogProgram.programId)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glDepthMask(false)
                GLES30.glUniformMatrix4fv(groundFogProgram.uMvp, 1, false, activeVp, 0)

                val fogPlaneY = dbg.effectiveFogPlaneY()
                val useStaticMask = dbg.fogCollisionEnabled && cm.fogMaskTexId != 0
                GLES30.glUniform4f(
                    groundFogProgram.uFogTintY,
                    LEVEL1_CONFIG.fogColorR,
                    LEVEL1_CONFIG.fogColorG,
                    LEVEL1_CONFIG.fogColorB,
                    fogPlaneY
                )
                GLES30.glUniform4f(
                    groundFogProgram.uHeroPos,
                    renderHeroX,
                    heroGroundY,
                    renderHeroZ,
                    if (dbg.fogCollisionVisualize) 1f else 0f
                )
                GLES30.glUniform4f(
                    groundFogProgram.uHeroCutParams,
                    dbg.heroClearRadiusCells * LEVEL1_CONFIG.cellSizeMeters,
                    dbg.heroClearInnerFrac,
                    dbg.heroClearMinVisibility,
                    if (useStaticMask) 1f else 0f
                )
                GLES30.glUniform4f(
                    groundFogProgram.uSliceHeights,
                    cm.fogMaskSliceLowY,
                    cm.fogMaskSliceMidY,
                    cm.fogMaskSliceHighY,
                    activeHeroTrailCount.toFloat()
                )
                GLES30.glUniform4f(
                    groundFogProgram.uCutParams,
                    dbg.fogCutFadeWidthM,
                    dbg.fogCutInnerOffsetM,
                    dbg.fogCutNoiseBreakup,
                    dbg.fogCutMinVisibility
                )
                GLES30.glUniform4f(
                    groundFogProgram.uTrailParams,
                    dbg.heroTrailRadiusM,
                    if (dbg.heroTrailEnabled) 1f else 0f,
                    dbg.heroTrailEdgeSoftnessM,
                    dbg.heroTrailMinVisibility
                )
                if (activeHeroTrailCount > 0 && dbg.heroTrailEnabled) {
                    heroFogTrailTracker.packUniforms(dbg.heroTrailFadeSec, heroTrailUniformScratch)
                    GLES30.glUniform4fv(
                        groundFogProgram.uHeroTrail,
                        HeroFogTrailTracker.MAX_NODES,
                        heroTrailUniformScratch,
                        0
                    )
                }

                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.groundNoiseTex)
                GLES30.glUniform1i(groundFogProgram.uNoiseTex, 0)

                if (useStaticMask) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, cm.fogMaskTexId)
                    GLES30.glUniform1i(groundFogProgram.uStaticMaskTex, 1)
                    GLES30.glUniform4f(
                        groundFogProgram.uMaskBounds,
                        cm.fogMaskOriginX,
                        cm.fogMaskOriginZ,
                        cm.fogMaskInvSizeX,
                        cm.fogMaskInvSizeZ
                    )
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                }

                val layerCount = 1
                fogOffsetsScratch[0] = fogPlaneY; fogWeightsScratch[0] = 1.00f

                if (dbg.perfTerrainChunks) {
                    val chunks = cm.terrainChunks
                    for (li in 0 until layerCount) {
                        GLES30.glUniform1f(groundFogProgram.uLayerOffsetY, fogOffsetsScratch[li])
                        GLES30.glUniform4f(
                            groundFogProgram.uFogBasic,
                            effFogDensity * fogWeightsScratch[li],
                            dbg.fogGroundMaxAlpha,
                            fogStart,
                            fogEnd
                        )
                        for (ci in chunks.indices) {
                            val ch = chunks[ci]
                            val dx = ch.centerX - renderHeroX
                            val dz = ch.centerZ - renderHeroZ
                            val maxR = fogEnd + ch.boundingRadius
                            if (dx * dx + dz * dz > maxR * maxR) continue
                            ch.mesh.drawPositionsOnly(groundFogProgram.aPos)
                            perfProfiler.recordCurrentStageDraw(1, ch.triCount)
                        }
                    }
                } else {
                    val fullTris = cm.terrainMesh.vertexCount / 3
                    for (li in 0 until layerCount) {
                        GLES30.glUniform1f(groundFogProgram.uLayerOffsetY, fogOffsetsScratch[li])
                        GLES30.glUniform4f(
                            groundFogProgram.uFogBasic,
                            effFogDensity * fogWeightsScratch[li],
                            dbg.fogGroundMaxAlpha,
                            fogStart,
                            fogEnd
                        )
                        cm.terrainMesh.drawPositionsOnly(groundFogProgram.aPos)
                        perfProfiler.recordCurrentStageDraw(1, fullTris)
                    }
                }
            }

            // Prepare unlit state for Room Fog of War, Overlays + Transparent passes
            GLES30.glUseProgram(unlit.programId)
            unlit.resetFrameState()
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            GLES30.glUniform1i(unlit.uTex, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

            // Interior Fog of War shroud for unentered Crypt and Storehouse buildings
            if (l1 != null && dbg.roomFogEnabled) {
                val coneHeroR = cutawayController.activeConeHeroRadiusM
                val coneScreenR = cutawayController.activeConeScreenRadiusM
                val coneTargetY = cutawayController.heroFloorY + CutawayController.HERO_FEET_OFFSET_Y
                if (cutawayController.cryptInteriorFogAlpha > 0.01f) {
                    val c = l1.crypt
                    val cryptCutBlend = if (dbg.cutEnabled) {
                        maxOf(
                            cutawayController.cryptRoofHide,
                            cutawayController.cryptWallNorthCut,
                            cutawayController.cryptWallSouthCut,
                            cutawayController.cryptWallWestCut,
                            cutawayController.cryptWallEastCut
                        )
                    } else 0f
                    drawBuildingFogOfWar(
                        minX = c.minX + 0.14f,
                        maxX = c.maxX - 0.14f,
                        minZ = c.minY + 0.14f,
                        maxZ = c.maxY - 0.14f,
                        floorY = c.floorZ,
                        height = (c.wallHeight * 0.72f).coerceAtLeast(1.35f),
                        alpha = cutawayController.cryptInteriorFogAlpha,
                        time = time,
                        cutBlend = cryptCutBlend,
                        camX = camEyeX,
                        camY = camEyeY,
                        camZ = camEyeZ,
                        heroRadiusM = coneHeroR,
                        screenRadiusM = coneScreenR,
                        rimM = dbg.cutConeRimM,
                        behindGuardM = dbg.cutBehindGuardM,
                        targetX = renderHeroX,
                        targetY = coneTargetY,
                        targetZ = renderHeroZ,
                        debugZone = dbg.showCutDebug
                    )
                }
                if (cutawayController.storeInteriorFogAlpha > 0.01f) {
                    val s = l1.storehouse
                    val storeCutBlend = if (dbg.cutEnabled) {
                        maxOf(
                            cutawayController.storeRoofHide,
                            cutawayController.storeWallNorthCut,
                            cutawayController.storeWallSouthCut,
                            cutawayController.storeWallWestCut,
                            cutawayController.storeWallEastCut
                        )
                    } else 0f
                    drawBuildingFogOfWar(
                        minX = s.minX + 0.12f,
                        maxX = s.maxX - 0.12f,
                        minZ = s.minY + 0.12f,
                        maxZ = s.maxY - 0.12f,
                        floorY = s.floorZ,
                        height = (s.wallHeight * 0.72f).coerceAtLeast(1.25f),
                        alpha = cutawayController.storeInteriorFogAlpha,
                        time = time,
                        cutBlend = storeCutBlend,
                        camX = camEyeX,
                        camY = camEyeY,
                        camZ = camEyeZ,
                        heroRadiusM = coneHeroR,
                        screenRadiusM = coneScreenR,
                        rimM = dbg.cutConeRimM,
                        behindGuardM = dbg.cutBehindGuardM,
                        targetX = renderHeroX,
                        targetY = coneTargetY,
                        targetZ = renderHeroZ,
                        debugZone = dbg.showCutDebug
                    )
                }
            }

            // Stage: Debug Visual Overlays
            perfProfiler.beginStage(PerfProfiler.STAGE_OVERLAYS)
            if (debugLevel1Enabled && l1 != null) {
                drawLevel1DebugOverlays(l1, floor, renderHeroX, heroGroundY, renderHeroZ, dbg)
            }

            // Stage: Unlit Transparent Pass (shadows, decals, telegraphs, soft particles, weapon trail, torch flames)
            perfProfiler.beginStage(PerfProfiler.STAGE_TRANSPARENT)

            // Soft boot contact AO projected onto support surface below (stays grounded during jumps)
            val heroShadowY = hero.supportGroundY
            val heroAirH = (heroGroundY - heroShadowY).coerceAtLeast(0f)
            val heroShScale = (0.95f - heroAirH * 0.18f).coerceIn(0.45f, 0.95f)
            val heroShBaseAlpha = if (isLevel1) 0.28f else 0.34f
            val heroShAlpha = (heroShBaseAlpha - heroAirH * 0.08f).coerceIn(0.08f, heroShBaseAlpha)
            drawGroundSprite(renderHeroX, heroShadowY + 0.02f, renderHeroZ, heroShScale, heroShScale, 0f, textures.radialGlow, 0f, 0f, 0f, heroShAlpha)
            if (!isLevel1) {
                val enemyCullSq = 16f * 16f
                val enemies = floor.enemies
                for (vi in 0 until visibleEnemyCount) {
                    val e = enemies[visibleEnemyIndices[vi]]
                    val ex = visibleEnemyX[vi]
                    val ez = visibleEnemyZ[vi]
                    val dx = ex - renderHeroX; val dz = ez - renderHeroZ
                    if (dx * dx + dz * dz > enemyCullSq) continue
                    val s = e.kind.scale * 0.95f
                    drawGroundSprite(ex, 0.02f, ez, s, s, 0f, textures.radialGlow, 0f, 0f, 0f, 0.32f)
                }
            }

            // Ground decals (blood stains, impact dust scuffs, scorch marks)
            val decals = simulation.groundDecals
            for (di in decals.indices) {
                val dec = decals[di]
                if (isHiddenInUnenteredRoom(dec.x, dec.z, l1, cat, dbg)) continue
                val frac = (dec.life / dec.maxLife).coerceIn(0f, 1f)
                val alpha = dec.maxAlpha * (if (frac > 0.85f) 1f else frac / 0.85f)
                val d = dec.radius * 2f
                val dy = floor.terrainHeightAtSim(dec.x, dec.z)
                drawGroundSprite(dec.x, dy + 0.024f, dec.z, d, d, dec.yaw, textures.smokePuff, dec.r, dec.g, dec.b, alpha)
            }

            // Soft contact shadows beneath dropped items (dungeon mode only)
            if (!isLevel1) {
                for (di in lootDrops.indices) {
                    val d = lootDrops[di]
                    if (isHiddenInUnenteredRoom(d.x, d.z, l1, cat, dbg)) continue
                    val s = if (d.kind == LootKind.GEAR) 0.78f else 0.48f
                    drawGroundSprite(d.x, 0.025f, d.z, s, s, 0f, textures.radialGlow, 0f, 0f, 0f, 0.46f)
                }
                if (!isCatacombs) {
                    var bossAlive = false
                    for (ei in floor.enemies.indices) {
                        if (floor.enemies[ei].kind.isBoss) { bossAlive = true; break }
                    }
                    if (!bossAlive) {
                        val pulse = 0.35f + sin(time * 3.2f) * 0.12f
                        drawGroundSprite(floor.stairsX, 0.03f, floor.stairsZ, 1.55f, 1.55f, 0f, textures.radialGlow, 0.92f, 0.66f, 0.28f, pulse)
                    }
                }
            }

            // Enemy ground telegraphs (reuses single-pass visible enemy cache)
            if (!isLevel1 || dbg.perfEnemiesEnabled) {
                val enemies = floor.enemies
                for (vi in 0 until visibleEnemyCount) {
                    val e = enemies[visibleEnemyIndices[vi]]
                    if (!e.telegraphActive) continue
                    drawEnemyTelegraph(e, visibleEnemyX[vi], 0f, visibleEnemyZ[vi])
                }
            }

            // War cry active aura ring
            if (hero.cryActiveTimer > 0f) {
                drawRing(renderHeroX, hero.supportGroundY + 0.045f, renderHeroZ, 0.74f + sin(time * 6f) * 0.03f, 0.80f, 0.66f, 0.42f, 0.30f)
            }
            drawTrajectoryDebug(floor, renderHeroX, heroGroundY, renderHeroZ)
            drawPackAndGroupDebug(floor, renderHeroX, heroGroundY, renderHeroZ)

            // Soft camera-facing billboards for dust, smoke, and bandage mist
            val camBillboardYaw = (PI / 4.0).toFloat()
            drawSoftParticles(camBillboardYaw, isLevel1)

            // Real 3D weapon blade trail ribbon & piercing thrust wake
            weaponTrailRenderer.draw(unlit, vpMatrix, textures)
            perfProfiler.recordCurrentStageDraw(weaponTrailRenderer.lastDrawCalls, weaponTrailRenderer.lastTriangles)

            // Restrained feathered steel/air slash smears
            val slashes = simulation.slashEffects
            for (si in slashes.indices) {
                val s = slashes[si]
                if (s.additive || s.delay > 0f) continue
                drawSlashEffect(s, if (isLevel1) floor.terrainHeightAtSim(s.x, s.z) else 0f)
            }

            // Additive pass for fire flames, loot sheen pillars, metallic sparks
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)

            // Build canonical fire flame geometry ONCE per frame and batch-render up to active FOV budget (default 4 env torches)
            drawBatchedEnvTorchFlames(
                floor = floor,
                camBillboardYaw = camBillboardYaw,
                extraFlamesLimit = if (isCatacombs) catLight.extraVisibleFlamesMax else 0,
                extraFlameWeight = if (isCatacombs) catLight.extraFlameWeight else 0.85f
            )

            // Hero held offhand Torch flame (independent from environment torch calculation/batch)
            if (hero.torchActive && heroRenderer.hasTorchTip && torchLightBlend > 0.15f) {
                val fl = (0.85f + sin(time * 11.3f) * 0.12f + sin(time * 19.7f) * 0.06f) * torchLightBlend
                val tx = heroRenderer.torchTipX
                val ty = heroRenderer.torchTipY
                val tz = heroRenderer.torchTipZ
                drawVerticalSprite(tx, ty - 0.04f, tz, 0.40f * fl, 0.56f * fl, camBillboardYaw, textures.radialGlow, 1.0f, 0.46f, 0.10f, 0.88f)
                drawVerticalSprite(tx, ty + 0.01f, tz, 0.22f * fl, 0.36f * fl, camBillboardYaw + 0.18f, textures.radialGlow, 1.0f, 0.86f, 0.42f, 0.98f)
                drawVerticalSprite(tx, ty - 0.08f, tz, 0.95f * fl, 0.95f * fl, camBillboardYaw, textures.radialGlow, 1.0f, 0.52f, 0.16f, 0.16f * fl)
            }

            // Rising glowing embers from lit torches
            for (pti in particles.indices) {
                val pt = particles[pti]
                if (pt.kind != ParticleKind.EMBER) continue
                val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
                val alpha = (pt.alpha * frac * (if (frac > 0.85f) (1f - frac) / 0.15f else 1f)).coerceIn(0f, 0.95f)
                val s = pt.size * (0.55f + frac * 0.75f) * 2.8f
                val py = pt.y + (if (isLevel1) floor.terrainHeightAtSim(pt.x, pt.z) else 0f)
                drawVerticalSprite(pt.x, py, pt.z, s, s * 1.15f, camBillboardYaw, textures.radialGlow, pt.r, pt.g, pt.b, alpha)
            }

            // Loot sheen rings (dungeon mode for normal drops; CRYPT_KEY always glows on Level 1)
            for (di in lootDrops.indices) {
                val d = lootDrops[di]
                if (isLevel1 && d.kind != LootKind.CRYPT_KEY) continue
                val gy = if (isLevel1) floor.terrainHeightAtSim(d.x, d.z) else 0f
                when (d.kind) {
                    LootKind.CRYPT_KEY -> {
                        val pulse = 0.62f + sin(time * 6.0f + d.id) * 0.24f
                        drawRing(d.x, gy + 0.05f, d.z, 0.56f, 1.0f, 0.84f, 0.28f, pulse)
                        drawGroundSprite(d.x, gy + 0.042f, d.z, 1.22f, 1.22f, 0f, textures.radialGlow, 1.0f, 0.82f, 0.26f, 0.34f * pulse)
                        drawVerticalSprite(d.x, gy + 0.85f, d.z, 0.34f, 1.9f, camBillboardYaw, textures.radialGlow, 1.0f, 0.86f, 0.32f, 0.52f * pulse)
                    }
                    LootKind.GEAR -> {
                        val rar = d.item?.rarity ?: ItemRarity.WORN
                        val r = rarityR(rar); val g = rarityG(rar); val b = rarityB(rar)
                        val pulse = 0.45f + sin(time * 4.5f + d.id) * 0.18f
                        drawRing(d.x, gy + 0.04f, d.z, 0.48f, r, g, b, pulse)
                        drawGroundSprite(d.x, gy + 0.034f, d.z, 0.92f, 0.92f, 0f, textures.radialGlow, r, g, b, 0.16f * pulse)
                        if ((d.item?.rarity?.ordinal ?: 0) >= 2) {
                            drawVerticalSprite(d.x, gy + 0.15f, d.z, 0.22f, 1.35f, camBillboardYaw, textures.radialGlow, r, g, b, 0.38f * pulse)
                        }
                    }
                    LootKind.BANDAGE -> {
                        val pulse = 0.32f + sin(time * 3.6f + d.id) * 0.10f
                        drawGroundSprite(d.x, gy + 0.034f, d.z, 0.68f, 0.68f, 0f, textures.radialGlow, 0.88f, 0.28f, 0.24f, pulse)
                    }
                    LootKind.GOLD -> {
                        val pulse = 0.26f + sin(time * 5.1f + d.id) * 0.10f
                        drawGroundSprite(d.x, gy + 0.034f, d.z, 0.54f, 0.54f, 0f, textures.radialGlow, 0.98f, 0.78f, 0.24f, pulse)
                    }
                    LootKind.IRON -> {
                        val pulse = 0.22f + sin(time * 3.8f + d.id) * 0.08f
                        drawGroundSprite(d.x, gy + 0.034f, d.z, 0.54f, 0.54f, 0f, textures.radialGlow, 0.62f, 0.72f, 0.88f, pulse)
                    }
                }
            }

            // Rare lethal lightning event (4-block warning circle + white-cyan bolt flash)
            if (simulation.lightningActive || simulation.lightningFlashTimer > 0f) {
                drawLightningEvent(floor, camBillboardYaw, time)
            }

            // Crisp velocity-aligned metallic sparks
            for (pti in particles.indices) {
                val pt = particles[pti]
                if (pt.kind != ParticleKind.SPARK) continue
                drawSparkStreak(pt, if (isLevel1) floor.terrainHeightAtSim(pt.x, pt.z) else 0f)
            }

            // Subtle leading-edge glint for bladed hero weapons
            weaponTrailRenderer.drawGlint(unlit, vpMatrix, textures)
            perfProfiler.recordCurrentStageDraw(weaponTrailRenderer.lastDrawCalls, weaponTrailRenderer.lastTriangles)

            // Any additive slash overlays
            for (si in slashes.indices) {
                val s = slashes[si]
                if (!s.additive || s.delay > 0f) continue
                drawSlashEffect(s, if (isLevel1) floor.terrainHeightAtSim(s.x, s.z) else 0f)
            }

            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

            frameCounter++
            perfProfiler.visibleObjects = visibleCount
            val wantPerf = dbg.perfDebugHudEnabled || debugLevel1Enabled || soakTestLogger.active
            perfProfiler.endFrame(now, logcatEnabled = dbg.perfDebugHudEnabled || debugLevel1Enabled)
            lastFrameDrawCalls = perfProfiler.totalDrawCalls()

            // Throttled HUD snapshot (15 Hz & dirty-checked when PERF_HUD_THROTTLE is ON)
            if (now - lastHudEmitMs >= hudIntervalMs) {
                lastHudEmitMs = now
                val hudStartNs = System.nanoTime()
                val perfSnap = if (wantPerf) perfProfiler.buildSnapshot() else null
                val curLoadStatus = loadStateMachine.currentStatus()
                val rawSnap = if (dbg.perfHudThrottle) {
                    simulation.buildHudSnapshotIfChanged(
                        fps = currentFps,
                        drawCalls = lastFrameDrawCalls,
                        vramMiB = vramMiB,
                        includeLevel1Debug = debugLevel1Enabled,
                        includePerfMetrics = wantPerf,
                        insideBuilding = cutawayController.insideBuilding,
                        cryptRoofHide = cutawayController.cryptRoofHide,
                        storeRoofHide = cutawayController.storeRoofHide,
                        activeCutRInner = if (dbg.cutEnabled) cutawayController.activeConeHeroRadiusM else 0f,
                        activeCutROuter = if (dbg.cutEnabled) cutawayController.activeConeScreenRadiusM else 0f,
                        perfMetrics = perfSnap,
                        projectOutXY = projOutXY,
                        projectInto = ::projectWorldToNormScreenInto
                    )
                } else {
                    simulation.buildHudSnapshot(
                        fps = currentFps,
                        drawCalls = lastFrameDrawCalls,
                        vramMiB = vramMiB,
                        includeLevel1Debug = debugLevel1Enabled,
                        includePerfMetrics = wantPerf,
                        insideBuilding = cutawayController.insideBuilding,
                        cryptRoofHide = cutawayController.cryptRoofHide,
                        storeRoofHide = cutawayController.storeRoofHide,
                        activeCutRInner = if (dbg.cutEnabled) cutawayController.activeConeHeroRadiusM else 0f,
                        activeCutROuter = if (dbg.cutEnabled) cutawayController.activeConeScreenRadiusM else 0f,
                        perfMetrics = perfSnap,
                        projectOutXY = projOutXY,
                        projectInto = ::projectWorldToNormScreenInto
                    )
                }
                pendingSnapshot = rawSnap?.copy(loadStatus = curLoadStatus)
                val hudMs = (System.nanoTime() - hudStartNs) / 1_000_000f
                perfProfiler.hudBuildMs = perfProfiler.hudBuildMs * 0.85f + hudMs * 0.15f
            }

            if (soakTestLogger.active) {
                soakTestLogger.tick(now) { perfProfiler.buildSnapshot() }
            }
        }

        val actualWorkNs = (System.nanoTime() - frameStartNs).coerceAtLeast(1L)
        adpfHelper.update(dbgFlags.perfAdpf, targetFrameNs, actualWorkNs)

        pendingSnapshot?.let(onHudSnapshot)
        if (!dbgFlags.perfChoreographerPacing) {
            paceToLegacyTargetFps()
        }
    }

    private fun paceToLegacyTargetFps() {
        val remainNs = nextFrameDeadlineNs - System.nanoTime()
        if (remainNs > 1_000_000L) {
            val sleepMs = remainNs / 1_000_000L
            val sleepNs = (remainNs % 1_000_000L).toInt()
            val sleepStartNs = System.nanoTime()
            try {
                Thread.sleep(sleepMs, sleepNs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            recordWaitNs(System.nanoTime() - sleepStartNs)
        } else {
            recordWaitNs(0L)
        }
    }

    private fun drawLevel1Tree(cm: CemeteryMeshSet, t: TreeData, useMerged: Boolean) {
        if (!useMerged) {
            envRenderer.drawTree(lit, vpMatrix, t)
            return
        }
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, t.x, t.z, t.y)
        if (t.yawDeg != 0f) Matrix.rotateM(modelMatrix, 0, t.yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, t.scale, t.scale, t.scale)
        lit.drawBatched(cm.treeCache.getOrBuild(t), modelMatrix, activeVp, textures.oakBark, 1f, 1f, 1f, 0.04f, 0f, alphaCutoff = 0f)
    }

    private fun drawLevel1Bush(cm: CemeteryMeshSet, np: NaturePropData) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, np.x, np.z, np.y)
        if (np.yawDeg != 0f) Matrix.rotateM(modelMatrix, 0, np.yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, np.scale, np.scale, np.scale)
        lit.drawBatched(cm.treeCache.getOrBuildBush(np.variant), modelMatrix, activeVp, textures.oakBark, 1f, 1f, 1f, 0.04f, 0f, alphaCutoff = 0f)
    }

    private fun isHiddenInCatacombRoom(x: Float, z: Float, cat: CatacombData?): Boolean = false

    private fun isHiddenInUnenteredRoom(
        x: Float,
        z: Float,
        l1: com.example.game.Level1Data?,
        cat: CatacombData?,
        dbg: Level1RuntimeDebugState
    ): Boolean {
        if (cat != null) return isHiddenInCatacombRoom(x, z, cat)
        if (l1 == null || !dbg.roomFogEnabled) return false
        if (cutawayController.cryptInteriorFogAlpha > 0.85f) {
            val c = l1.crypt
            if (x in c.minX..c.maxX && z in c.minY..c.maxY) return true
        }
        if (cutawayController.storeInteriorFogAlpha > 0.85f) {
            val s = l1.storehouse
            if (x in s.minX..s.maxX && z in s.minY..s.maxY) return true
        }
        return false
    }

    private fun drawFadingArchMesh(
        mesh: GlMesh,
        texId: Int,
        r: Float,
        g: Float,
        b: Float,
        spec: Float,
        hideAmount: Float
    ) {
        if (hideAmount >= 0.99f) return
        lit.setCutMode(0)
        if (hideAmount <= 0.01f) {
            lit.draw(mesh, identityMatrix, activeVp, texId, r, g, b, spec, 0f, opacity = 1f)
            return
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        lit.draw(mesh, identityMatrix, activeVp, texId, r, g, b, spec, 0f, opacity = (1f - hideAmount).coerceIn(0f, 1f))
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawBuildingFogOfWar(
        minX: Float,
        maxX: Float,
        minZ: Float,
        maxZ: Float,
        floorY: Float,
        height: Float,
        alpha: Float,
        time: Float,
        cutBlend: Float = 0f,
        camX: Float = 0f,
        camY: Float = 0f,
        camZ: Float = 0f,
        heroRadiusM: Float = 0f,
        screenRadiusM: Float = 0f,
        rimM: Float = 0.12f,
        behindGuardM: Float = 0.18f,
        targetX: Float = 0f,
        targetY: Float = 0f,
        targetZ: Float = 0f,
        debugZone: Boolean = false
    ) {
        val sx = (maxX - minX).coerceAtLeast(0.5f)
        val sz = (maxZ - minZ).coerceAtLeast(0.5f)
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val useConeCut = cutBlend > 0.002f && (heroRadiusM > 0.01f || screenRadiusM > 0.01f)

        try {
            if (useConeCut) {
                unlit.setCutCone(
                    camX = camX,
                    camY = camY,
                    camZ = camZ,
                    heroRadiusM = heroRadiusM,
                    screenRadiusM = screenRadiusM,
                    rimM = rimM,
                    behindGuardM = behindGuardM,
                    targetX = targetX,
                    targetY = targetY,
                    targetZ = targetZ,
                    debugZone = debugZone
                )
            }

            // 1. Opaque midnight-slate shroud hiding room interior until hero steps inside
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, cx, floorY + height * 0.5f + 0.02f, cz)
            Matrix.scaleM(modelMatrix, 0, sx, height, sz)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniform4f(unlit.uColor, 0.048f, 0.060f, 0.088f, (alpha * 0.94f).coerceIn(0f, 0.96f))
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.white)
            if (useConeCut) {
                unlit.setCutMode(1, cutBlend)
                GLES30.glUniformMatrix4fv(unlit.uModel, 1, false, modelMatrix, 0)
                GLES30.glDisable(GLES30.GL_CULL_FACE)
                try {
                    cube.drawUnlit(unlit)
                } finally {
                    GLES30.glEnable(GLES30.GL_CULL_FACE)
                }
            } else {
                unlit.setCutMode(0)
                cube.drawUnlit(unlit)
            }

            // 2. Swirling mist surface sheets across top of unentered interior volume (clip-only cone cut)
            unlit.setCutMode(if (useConeCut) 2 else 0, cutBlend)
            val driftX = sin(time * 0.35f) * 0.12f
            val driftZ = cos(time * 0.28f) * 0.12f
            drawGroundSprite(cx + driftX, floorY + height * 0.72f, cz + driftZ, sx * 0.96f, sz * 0.96f, 0f, textures.groundNoiseTex, 0.12f, 0.15f, 0.21f, (alpha * 0.62f).coerceIn(0f, 0.8f))
            drawGroundSprite(cx - driftX, floorY + height + 0.03f, cz - driftZ, sx * 0.98f, sz * 0.98f, 0f, textures.groundNoiseTex, 0.14f, 0.18f, 0.25f, (alpha * 0.58f).coerceIn(0f, 0.8f))
        } finally {
            unlit.setCutMode(0)
        }
    }

    private fun drawLevel1SingleObstacle(
        cm: CemeteryMeshSet,
        o: ObstacleSim,
        groundY: Float,
        time: Float,
        useMergedFence: Boolean,
        cutEnabled: Boolean
    ) {
        val isFence = o.kind == ObstacleKind.WOOD_FENCE || o.kind == ObstacleKind.IRON_FENCE
        val cutBlend = if (cutEnabled && CutawayController.isCuttableObstacle(o)) {
            cutawayController.blendForObstacle(o.id)
        } else {
            0f
        }
        val useSolidCut = cutBlend > 0.002f && !isFence && o.kind != ObstacleKind.ENTRANCE_IRON_GATE
        if (cutBlend > 0.002f) {
            lit.setCutBoxes(0)
            lit.setCutMode(if (useSolidCut) 1 else 2, cutBlend)
        } else {
            lit.setCutMode(0)
        }
        if (isFence && useMergedFence && o.alive && o.hitShake <= 0f) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, o.x, groundY, o.z)
            if (o.rotY != 0f) Matrix.rotateM(modelMatrix, 0, o.rotY * (180f / PI.toFloat()), 0f, 1f, 0f)
            val texId = if (o.kind == ObstacleKind.WOOD_FENCE) textures.woodFenceAtlasTex else textures.ironFenceAtlasTex
            val spec = if (o.kind == ObstacleKind.WOOD_FENCE) 0.08f else 0.56f
            lit.drawBatched(cm.fenceCache.getOrBuild(o, textures), modelMatrix, activeVp, texId, 1f, 1f, 1f, spec, 0f)
            return
        }
        if (useSolidCut) {
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            try {
                envRenderer.drawLevel1Obstacle(lit, vpMatrix, o, groundY, time)
            } finally {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
            }
        } else {
            envRenderer.drawLevel1Obstacle(lit, vpMatrix, o, groundY, time)
        }
    }

    private fun drawLevel1CrateOrDebris(p: PropSim, py: Float) {
        if (!p.alive) {
            envRenderer.drawLevel1CrateDebris(lit, vpMatrix, p, py)
        } else {
            val yawRad = p.rotY * (PI.toFloat() / 180f)
            drawBox(p.x, py + 0.32f, p.z, yawRad, 0.58f, 0.64f, 0.58f, textures.crate, 0.92f, 0.84f, 0.74f, 0.06f)
            drawBox(p.x, py + 0.32f, p.z, yawRad, 0.61f, 0.08f, 0.61f, textures.rustedIron, 0.56f, 0.52f, 0.50f, 0.42f)
        }
    }

    private fun drawBatchedEnvTorchFlames(
        floor: com.example.game.DungeonFloor,
        camBillboardYaw: Float,
        extraFlamesLimit: Int = maxExtraEnvFlames,
        extraFlameWeight: Float = 0.85f
    ) {
        if (envFlameVboId == 0) return
        val braziers = floor.braziers
        if (braziers.isEmpty()) return

        // Compute canonical local vertices ONCE per frame for 1 torch, then stamp onto active visible slots
        SharedEnvTorchFire.buildCanonicalQuadVertices(sharedEnvFireState, camBillboardYaw, envFlameTemplateVerts)

        var floatCursor = 0
        var vertCount = 0
        val isFlatFloor = floor.level1 != null || floor.catacomb != null
        for (s in 0 until 7) {
            val ti = envSlotTorchIdx[s]
            val w = envSlotWeight[s]
            if (ti < 0 || ti >= braziers.size || w <= 0.005f) continue
            val b = braziers[ti]
            if (!b.lit) continue
            if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 2.5f)) continue

            val fx = b.x + (if (b.isFreeStanding) 0f else b.wallNormalX * 0.145f)
            val fz = b.z + (if (b.isFreeStanding) 0f else b.wallNormalZ * 0.145f)
            val fy = b.mountY + 0.19f
            val gx = b.x + (if (b.isFreeStanding) 0f else b.wallNormalX * 0.55f)
            val gz = b.z + (if (b.isFreeStanding) 0f else b.wallNormalZ * 0.55f)
            val gy = (if (isFlatFloor) 0f else floor.terrainHeightAtSim(b.x, b.z)) + 0.042f

            floatCursor = SharedEnvTorchFire.stampTorchInstance(
                localTemplate = envFlameTemplateVerts,
                flameOriginX = fx,
                flameOriginY = fy,
                flameOriginZ = fz,
                groundOriginX = gx,
                groundOriginY = gy,
                groundOriginZ = gz,
                weight = w,
                outBatchVerts = envFlameBatchVerts,
                outFloatOffset = floatCursor
            )
            vertCount += SharedEnvTorchFire.VERTS_PER_TORCH
        }

        // Stamp lightweight flame-only quads (no ground glow, same single-torch template) for additional
        // visible lit Catacomb torches beyond the dynamic point-light budget so none look extinguished.
        val cmCat = catacombMeshes
        val effectiveExtraCap = extraFlamesLimit.coerceIn(0, maxExtraEnvFlames)
        if (floor.catacomb != null && cmCat != null && cmCat.brazierBuckets.isNotEmpty() && effectiveExtraCap > 0) {
            var extraStamped = 0
            val hx = simulation.hero.x
            val hz = simulation.hero.z
            val extraRad = 20f
            val extraRadSq = extraRad * extraRad
            cmCat.chunkRangeForRadius(hx, hz, extraRad, chunkBoundsScratch)
            val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
            val minCz = chunkBoundsScratch[2]; val maxCz = chunkBoundsScratch[3]
            for (cz in minCz..maxCz) {
                if (extraStamped >= effectiveExtraCap) break
                for (cx in minCx..maxCx) {
                    if (extraStamped >= effectiveExtraCap) break
                    val bucket = cmCat.brazierBuckets[cz * cmCat.chunkCols + cx]
                    for (i in bucket.indices) {
                        if (extraStamped >= effectiveExtraCap) break
                        val bi = bucket[i]
                        val b = braziers[bi]
                        if (!b.lit) continue
                        var alreadyLitSlot = false
                        for (s in 0 until 7) {
                            if (envSlotTorchIdx[s] == bi && envSlotWeight[s] > 0.005f) {
                                alreadyLitSlot = true
                                break
                            }
                        }
                        if (alreadyLitSlot) continue
                        val dx = b.x - hx; val dz = b.z - hz
                        if (dx * dx + dz * dz > extraRadSq) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 1.5f)) continue
                        val fx = b.x + (if (b.isFreeStanding) 0f else b.wallNormalX * 0.145f)
                        val fz = b.z + (if (b.isFreeStanding) 0f else b.wallNormalZ * 0.145f)
                        val fy = b.mountY + 0.19f
                        floatCursor = SharedEnvTorchFire.stampFlameOnlyInstance(
                            localTemplate = envFlameTemplateVerts,
                            flameOriginX = fx,
                            flameOriginY = fy,
                            flameOriginZ = fz,
                            weight = extraFlameWeight.coerceIn(0.1f, 1.5f),
                            outBatchVerts = envFlameBatchVerts,
                            outFloatOffset = floatCursor
                        )
                        vertCount += SharedEnvTorchFire.FLAME_VERTS_COUNT
                        extraStamped++
                    }
                }
            }
        }
        if (vertCount == 0) return

        envFlameBatchBuffer.position(0)
        envFlameBatchBuffer.put(envFlameBatchVerts, 0, floatCursor)
        envFlameBatchBuffer.position(0)

        GLES30.glUseProgram(batchedFlameProgram.programId)
        GLES30.glUniformMatrix4fv(batchedFlameProgram.uMvp, 1, false, vpMatrix, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.radialGlow)
        GLES30.glUniform1i(batchedFlameProgram.uTex, 0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, envFlameVboId)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, floatCursor * 4, envFlameBatchBuffer)
        if (envFlameVaoId != 0) {
            GLES30.glBindVertexArray(envFlameVaoId)
            if (envFlameVaoProgId != batchedFlameProgram.programId) {
                GLES30.glEnableVertexAttribArray(batchedFlameProgram.aPos)
                GLES30.glVertexAttribPointer(batchedFlameProgram.aPos, 3, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 0)
                GLES30.glEnableVertexAttribArray(batchedFlameProgram.aUv)
                GLES30.glVertexAttribPointer(batchedFlameProgram.aUv, 2, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 12)
                GLES30.glEnableVertexAttribArray(batchedFlameProgram.aColor)
                GLES30.glVertexAttribPointer(batchedFlameProgram.aColor, 4, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 20)
                envFlameVaoProgId = batchedFlameProgram.programId
            }
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertCount)
            GLES30.glBindVertexArray(0)
        } else {
            GLES30.glEnableVertexAttribArray(batchedFlameProgram.aPos)
            GLES30.glVertexAttribPointer(batchedFlameProgram.aPos, 3, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 0)
            GLES30.glEnableVertexAttribArray(batchedFlameProgram.aUv)
            GLES30.glVertexAttribPointer(batchedFlameProgram.aUv, 2, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 12)
            GLES30.glEnableVertexAttribArray(batchedFlameProgram.aColor)
            GLES30.glVertexAttribPointer(batchedFlameProgram.aColor, 4, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 20)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertCount)
            GLES30.glDisableVertexAttribArray(batchedFlameProgram.aColor)
        }
        perfProfiler.recordCurrentStageDraw(1, vertCount / 3)

        // Restore unlit program for hero offhand torch and remaining additive particles
        GLES30.glUseProgram(unlit.programId)
        GLES30.glUniform1i(unlit.uTex, 0)
    }

    /**
     * Renders the live articulated hero on a carved stone pedestal over the dimmed fortress backdrop,
     * positioned inside the inventory overlay's transparent center stage using an asymmetric frustum
     * shift (so wide weapons and shields are never clipped at a sub-viewport edge).
     * Must be called while holding [simulation.lock].
     */
    private fun renderHeroPreviewFrame(dt: Float) {
        previewTime += dt.coerceIn(0f, 0.05f)
        val t = previewTime
        val hero = simulation.hero
        val wpn = simulation.equippedWeapon.weaponKind ?: WeaponKind.SWORD
        val hasShield = simulation.equippedOffhand != null

        // Subtle regal idle breathing pose angled slightly so chest armor, weapon, and shield all read clearly
        previewPose.resetToIdle()
        val breath = sin(t * 1.85f)
        val sway = sin(t * 0.72f)
        previewPose.breathScale = 1f + breath * 0.022f
        previewPose.rootY = -0.015f + breath * 0.008f
        previewPose.pelvisYaw = 10f + sway * 1.5f
        previewPose.spineYaw = -8f - sway * 1.3f
        previewPose.spinePitch = 2.0f - breath * 1.1f
        previewPose.headYaw = -2f + sway * 1.4f
        previewPose.headPitch = -1.5f + breath * 0.8f
        previewPose.cloakUpperPitch = 11f + sin(t * 1.4f) * 2.1f
        previewPose.cloakLowerPitch = 8f + sin(t * 1.7f - 0.65f) * 2.3f

        when (wpn) {
            WeaponKind.HALBERD -> {
                previewPose.leftArmPitch = -22f; previewPose.leftArmRoll = -20f; previewPose.leftElbowPitch = -48f
                previewPose.weaponPitch = -18f
            }
            WeaponKind.AXE -> {
                previewPose.leftArmPitch = -12f; previewPose.leftArmRoll = -22f; previewPose.leftElbowPitch = -40f
                previewPose.weaponPitch = -6f
            }
            WeaponKind.MACE -> {
                previewPose.leftArmPitch = -14f; previewPose.leftArmRoll = -20f; previewPose.leftElbowPitch = -42f
            }
            WeaponKind.SABER -> {
                previewPose.leftArmPitch = -10f; previewPose.leftArmRoll = -20f; previewPose.leftElbowPitch = -32f
                previewPose.weaponPitch = 12f
            }
            WeaponKind.SWORD -> {
                previewPose.leftArmPitch = -10f; previewPose.leftArmRoll = -20f; previewPose.leftElbowPitch = -34f
                previewPose.weaponPitch = 8f
            }
        }
        if (hasShield) {
            previewPose.rightArmPitch = -18f + breath * 1.1f
            previewPose.rightArmRoll = 22f
            previewPose.rightArmYaw = -26f
            previewPose.rightElbowPitch = -46f
        } else {
            previewPose.rightArmPitch = -6f + breath * 1.4f
            previewPose.rightArmRoll = 14f
            previewPose.rightArmYaw = -4f
            previewPose.rightElbowPitch = -22f
        }

        val origX = hero.x
        val origZ = hero.z
        val origYaw = hero.yaw
        val origFlash = hero.hitFlash
        val previewSkinned = level1DebugState.perfHeroSkinned
        try {
            hero.x = 0f
            hero.z = 0f
            hero.yaw = heroPreview.yawDeg * (PI.toFloat() / 180f)
            hero.hitFlash = 0f

            // Tight orthographic shadow map centered on the hero for crisp armor/pedestal shadows
            if (shadowMap.isAvailable) {
                shadowMap.updateLightMatrix(0f, 0.72f, 0f, halfExtent = 1.65f)
                shadowMap.begin()
                lit.activeShadowProgram = shadowMap.program
                activeVp = shadowMap.lightSpaceMatrix
                try {
                    drawCylinder(0f, -0.045f, 0f, 0.94f, 0.09f, textures.stoneFloor, 1f, 1f, 1f, 0f)
                    drawCylinder(0f, -0.125f, 0f, 1.14f, 0.07f, textures.stoneWall, 1f, 1f, 1f, 0f)
                    if (previewSkinned) {
                        skinnedLit.activeShadowProgram = skinnedShadowProgram
                        GLES30.glUseProgram(skinnedShadowProgram.programId)
                        try {
                            heroRenderer.draw(
                                lit, activeVp, textures, simulation, previewPose,
                                skinnedLit = skinnedLit, skinnedCache = heroSkinnedCache, useSkinned = true
                            )
                        } finally {
                            skinnedLit.activeShadowProgram = null
                            GLES30.glUseProgram(shadowMap.program.programId)
                        }
                    } else {
                        heroRenderer.draw(lit, activeVp, textures, simulation, previewPose)
                    }
                } finally {
                    lit.activeShadowProgram = null
                    activeVp = vpMatrix
                    shadowMap.end(viewWidth, viewHeight)
                }
            } else {
                GLES30.glViewport(0, 0, viewWidth, viewHeight)
            }

            GLES30.glClearColor(0.055f, 0.048f, 0.044f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

            val screenAspect = viewWidth.toFloat() / viewHeight.toFloat()
            val targetNdcX = heroPreview.centerNormX * 2f - 1f
            val targetNdcY = 1f - heroPreview.centerNormY * 2f

            // 1. Full-screen atmospheric medieval fortress backdrop + warm silhouette halo behind hero
            GLES30.glUseProgram(unlit.programId)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthMask(false)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glUniform1i(unlit.uTex, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

            Matrix.orthoM(previewOrtho, 0, -1f, 1f, -1f, 1f, -1f, 1f)
            val texAspect = textures.campBackdropAspect
            val quadW: Float
            val quadH: Float
            if (screenAspect > texAspect) {
                quadW = 2f
                quadH = 2f * (screenAspect / texAspect)
            } else {
                quadH = 2f
                quadW = 2f * (texAspect / screenAspect)
            }
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, 0f, -quadH * 0.5f, 0f)
            Matrix.scaleM(modelMatrix, 0, quadW, quadH, 1f)
            Matrix.multiplyMM(mvpMatrix, 0, previewOrtho, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniform4f(unlit.uColor, 0.62f, 0.60f, 0.65f, 1.0f)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.campBackdrop)
            verticalQuad.drawUnlit(unlit)

            // Warm subtle torchlight rim behind the hero stage so dark steel pops cleanly
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            val haloH = (heroPreview.heightNorm * 2.15f).coerceIn(0.6f, 1.8f)
            val haloW = (haloH / screenAspect).coerceIn(0.55f, 1.7f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, targetNdcX, targetNdcY - haloH * 0.48f, 0f)
            Matrix.scaleM(modelMatrix, 0, haloW, haloH, 1f)
            Matrix.multiplyMM(mvpMatrix, 0, previewOrtho, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
            val pulse = 0.24f + sin(t * 2.8f) * 0.025f
            GLES30.glUniform4f(unlit.uColor, 0.96f, 0.72f, 0.40f, pulse)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.radialGlow)
            verticalQuad.drawUnlit(unlit)

            // 2. 3D Portrait Camera shifted to center on the transparent stage rect without edge clipping
            val fovy = 30f
            val tanHalfFov = tan(fovy * 0.5 * (PI / 180.0)).toFloat()
            val dHeight = 2.04f / (2f * tanHalfFov * (heroPreview.heightNorm * 0.90f))
            val dWidth = 1.24f / (2f * tanHalfFov * screenAspect * (heroPreview.widthNorm * 1.18f))
            val camDist = maxOf(dHeight, dWidth).coerceIn(2.6f, 16.5f)
            val camEyeY = 1.00f
            val lookY = 0.78f

            Matrix.perspectiveM(projMatrix, 0, fovy, screenAspect, 0.4f, 40f)
            projMatrix[8] = -targetNdcX
            projMatrix[9] = -targetNdcY
            Matrix.setLookAtM(viewMatrix, 0, 0f, camEyeY, camDist, 0f, lookY, 0f, 0f, 1f, 0f)
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
            activeVp = vpMatrix

            // 3. Three-point medieval studio PBR lighting (warm torch key + cool moonlight rim + soft fill)
            val flicker = 0.98f + sin(t * 4.7f) * 0.02f + sin(t * 11.1f) * 0.01f
            lightPos[0] = -2.0f; lightPos[1] = 2.35f; lightPos[2] = 2.6f
            lightCol[0] = 1.88f * flicker; lightCol[1] = 1.40f * flicker; lightCol[2] = 0.94f * flicker
            lightRad[0] = 10.5f

            lightPos[3] = 2.2f; lightPos[4] = 2.25f; lightPos[5] = -2.1f
            lightCol[3] = 0.74f; lightCol[4] = 0.98f; lightCol[5] = 1.52f
            lightRad[1] = 10.5f

            lightPos[6] = 2.1f; lightPos[7] = 1.15f; lightPos[8] = 2.2f
            lightCol[6] = 0.66f; lightCol[7] = 0.56f; lightCol[8] = 0.48f
            lightRad[2] = 9.5f

            lightPos[9] = -0.35f; lightPos[10] = 0.35f; lightPos[11] = 1.85f
            lightCol[9] = 0.52f; lightCol[10] = 0.31f; lightCol[11] = 0.16f
            lightRad[3] = 6.2f

            lightRad[4] = 0f
            lightRad[5] = 0f
            lightRad[6] = 0f
            lightRad[7] = 0f

            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            beginLitPass(
                camEyeX = 0f, camEyeY = camEyeY, camEyeZ = camDist,
                heroX = 0f, heroZ = 0f,
                ambR = 0.46f, ambG = 0.44f, ambB = 0.45f,
                fogR = 0.055f, fogG = 0.048f, fogB = 0.044f,
                fogStart = 45f, fogEnd = 90f,
                shadowStrength = if (shadowMap.isAvailable) 0.58f else 0f,
                syncSkinned = previewSkinned
            )

            // Two-tier carved stone pedestal with tarnished brass rim
            drawCylinder(0f, -0.045f, 0f, 0.94f, 0.09f, textures.stoneFloor, 0.76f, 0.72f, 0.68f, 0.12f)
            drawCylinder(0f, -0.088f, 0f, 0.98f, 0.018f, textures.iron, 0.68f, 0.52f, 0.26f, 0.58f)
            drawCylinder(0f, -0.125f, 0f, 1.16f, 0.07f, textures.stoneWall, 0.50f, 0.47f, 0.44f, 0.06f)

            // Live articulated warrior in currently equipped armor, helm, weapon, and shield
            if (previewSkinned) {
                GLES30.glUseProgram(skinnedLit.programId)
                skinnedLit.invalidateMaterialCache()
                try {
                    heroRenderer.draw(
                        lit, vpMatrix, textures, simulation, previewPose,
                        skinnedLit = skinnedLit, skinnedCache = heroSkinnedCache, useSkinned = true
                    )
                } finally {
                    GLES30.glUseProgram(lit.programId)
                    lit.invalidateMaterialCache()
                }
            } else {
                heroRenderer.draw(lit, vpMatrix, textures, simulation, previewPose)
            }

            // Soft boot contact shadow on the pedestal top
            GLES30.glUseProgram(unlit.programId)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            GLES30.glUniform1i(unlit.uTex, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            drawGroundSprite(0f, 0.008f, 0f, 0.88f, 0.88f, 0f, textures.radialGlow, 0f, 0f, 0f, 0.46f)

            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        } finally {
            hero.x = origX
            hero.z = origZ
            hero.yaw = origYaw
            hero.hitFlash = origFlash
        }
    }

    private fun drawEnemyTelegraph(e: EnemySim, ex: Float, ey: Float, ez: Float) {
        val p = e.telegraphProgress.coerceIn(0f, 1f)
        val yaw = atan2(e.aimDirX, e.aimDirZ)
        when {
            e.telegraphIsCircle -> {
                val outer = e.telegraphRadius * 2f
                drawGroundSprite(ex, ey + 0.035f, ez, outer, outer, 0f, textures.radialGlow, 0.78f, 0.14f, 0.10f, 0.28f + p * 0.22f)
                val inner = outer * (0.25f + p * 0.75f)
                drawGroundSprite(ex, ey + 0.04f, ez, inner, inner, 0f, textures.radialGlow, 0.98f, 0.28f, 0.16f, 0.35f + p * 0.35f)
                drawRing(ex, ey + 0.045f, ez, e.telegraphRadius, 0.96f, 0.22f, 0.14f, 0.72f)
            }
            e.telegraphIsCone -> {
                val r = e.telegraphRadius
                val fillMesh: GlMesh
                val rimMesh: GlMesh
                when {
                    e.telegraphArcDeg >= 126f -> { fillMesh = coneFill138; rimMesh = coneRim138 }
                    e.telegraphArcDeg >= 110f -> { fillMesh = coneFill115; rimMesh = coneRim115 }
                    else -> { fillMesh = coneFill105; rimMesh = coneRim105 }
                }
                drawSector(fillMesh, ex, ey + 0.035f, ez, r, yaw, 0.78f, 0.14f, 0.10f, 0.20f + p * 0.16f)
                val innerR = r * (0.22f + p * 0.78f)
                drawSector(fillMesh, ex, ey + 0.040f, ez, innerR, yaw, 0.98f, 0.28f, 0.16f, 0.24f + p * 0.36f)
                drawSector(rimMesh, ex, ey + 0.045f, ez, r, yaw, 0.98f, 0.24f, 0.14f, 0.74f)
            }
            e.telegraphIsLine -> {
                val len = e.telegraphLength
                val w = (e.telegraphRadius * 2f).coerceAtLeast(0.28f)
                val cx = ex + e.aimDirX * (len * 0.5f)
                val cz = ez + e.aimDirZ * (len * 0.5f)
                drawGroundSprite(cx, ey + 0.035f, cz, w, len, yaw, textures.white, 0.78f, 0.14f, 0.10f, 0.18f + p * 0.14f)
                val fillLen = len * (0.18f + p * 0.82f)
                val fx = ex + e.aimDirX * (fillLen * 0.5f)
                val fz = ez + e.aimDirZ * (fillLen * 0.5f)
                drawGroundSprite(fx, ey + 0.040f, fz, w * 0.94f, fillLen, yaw, textures.white, 0.98f, 0.26f, 0.15f, 0.26f + p * 0.40f)
                val tx = ex + e.aimDirX * (len - 0.05f)
                val tz = ez + e.aimDirZ * (len - 0.05f)
                drawGroundSprite(tx, ey + 0.045f, tz, w, 0.09f, yaw, textures.white, 0.98f, 0.22f, 0.14f, 0.76f)
            }
        }
    }

    private fun renderGreyboxFrame(
        camEyeX: Float,
        camEyeY: Float,
        camEyeZ: Float,
        heroPose: HeroPose,
        dt: Float,
        heroX: Float = simulation.hero.x,
        heroY: Float = 0f,
        heroZ: Float = simulation.hero.z,
        heroYaw: Float = simulation.hero.yaw,
        renderTime: Float = simulation.elapsedTime,
        interpAlpha: Float = 1f
    ) {
        val hero = simulation.hero
        val floor = simulation.floor
        val dbg = level1DebugState
        if (shadowMap.isAvailable) {
            renderShadowPass(
                heroX = heroX,
                heroY = heroY,
                heroZ = heroZ,
                heroPose = heroPose,
                time = renderTime,
                includeWorldProps = true,
                dbg = dbg,
                isLevel1 = false,
                heroYaw = heroYaw,
                interpAlpha = interpAlpha
            )
        }
        val bgR = 0.078f; val bgG = 0.086f; val bgB = 0.098f
        GLES30.glClearColor(bgR, bgG, bgB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // Even neutral technical lighting: zero flicker, zero fog-of-war
        lightPos[0] = heroX + 3.0f; lightPos[1] = 14.0f; lightPos[2] = heroZ - 2.0f
        lightCol[0] = 0.44f; lightCol[1] = 0.45f; lightCol[2] = 0.48f
        lightRad[0] = 42.0f
        for (i in 1..7) lightRad[i] = 0f

        beginLitPass(
            camEyeX, camEyeY, camEyeZ,
            heroX, heroZ,
            0.78f, 0.80f, 0.84f,
            bgR, bgG, bgB,
            fogStart = 60f, fogEnd = 110f,
            shadowStrength = if (shadowMap.isAvailable) 0.48f else 0f,
            heroY = heroY,
            syncSkinned = dbg.perfEnemySkinned || dbg.perfHeroSkinned
        )

        dungeonMeshes?.let { dm ->
            drawStaticLit(dm.floorMesh, textures.checkerGrid, 1.0f, 1.0f, 1.0f, 0.0f)
            drawStaticLit(dm.wallMesh, textures.white, 0.345f, 0.369f, 0.416f, 0.02f)
            drawStaticLit(dm.capMesh, textures.white, 0.141f, 0.153f, 0.176f, 0.0f)
        }

        // Articulated hero model inside greybox polygon
        drawHero(heroPose, dt, heroY, heroX, heroZ, heroYaw)

        // Stationary Training Dummy & any polygon enemies (skip beyond camera cull radius)
        val enemies = floor.enemies
        val greyboxCullRad = LEVEL1_CONFIG.enemyCullRadiusMeters
        val greyboxCullSq = greyboxCullRad * greyboxCullRad
        val useSkinnedGreybox = dbg.perfEnemySkinned
        var switchedGreyboxSkinned = false
        try {
            for (ei in enemies.indices) {
                val e = enemies[ei]
                val edx = e.x - e.prevX
                val edz = e.z - e.prevZ
                val edy = e.y - e.prevY
                val eAlpha = if (interpAlpha < 1f && edx * edx + edz * edz <= 2.25f) interpAlpha else 1f
                val ex = e.prevX + edx * eAlpha
                val ez = e.prevZ + edz * eAlpha
                val dxCam = ex - heroX
                val dzCam = ez - heroZ
                if (dxCam * dxCam + dzCam * dzCam > greyboxCullSq) continue
                val ey = e.prevY + edy * eAlpha
                val eYaw = lerpAngleRad(e.prevYaw, e.yaw, eAlpha)
                val eWalk = e.prevWalkCycle + (e.walkCycle - e.prevWalkCycle) * eAlpha
                if (useSkinnedGreybox && !switchedGreyboxSkinned) {
                    GLES30.glUseProgram(skinnedLit.programId)
                    skinnedLit.invalidateMaterialCache()
                    switchedGreyboxSkinned = true
                }
                enemyRenderer.draw(
                    lit = lit,
                    vpMatrix = vpMatrix,
                    textures = textures,
                    e = e,
                    time = renderTime,
                    groundY = ey,
                    renderX = ex,
                    renderZ = ez,
                    renderYaw = eYaw,
                    renderWalkCycle = eWalk,
                    skinnedLit = if (useSkinnedGreybox) skinnedLit else null,
                    skinnedCache = if (useSkinnedGreybox) enemySkinnedCache else null,
                    useSkinned = useSkinnedGreybox
                )
            }
        } finally {
            if (switchedGreyboxSkinned) {
                GLES30.glUseProgram(lit.programId)
                lit.invalidateMaterialCache()
            }
        }

        // Solid hit debris (wood splinters, stone chips, blood) in lit pass
        val particles = simulation.particles
        for (pti in particles.indices) {
            val pt = particles[pti]
            when (pt.kind) {
                ParticleKind.BLOOD -> {
                    val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
                    val s = pt.size * (0.45f + frac * 0.55f)
                    val yaw = atan2(pt.vx, pt.vz)
                    val speed = hypot(pt.vx, pt.vz)
                    val stretch = (1.1f + speed * 0.35f).coerceAtMost(2.8f)
                    drawBox(pt.x, pt.y, pt.z, yaw, s * 0.72f, s * 0.72f, s * stretch, textures.white, pt.r, pt.g, pt.b, 0.25f)
                }
                ParticleKind.SPLINTER -> {
                    val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
                    val s = pt.size * (0.55f + frac * 0.45f)
                    val spin = pt.life * 9f + pt.x * 3f
                    drawBox(pt.x, pt.y, pt.z, spin, s * 1.9f, s * 0.32f, s * 0.68f, textures.wood, pt.r, pt.g, pt.b, 0.04f)
                }
                ParticleKind.STONE -> {
                    val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
                    val s = pt.size * (0.60f + frac * 0.40f)
                    val spin = pt.life * 11f + pt.z * 5f
                    drawBox(pt.x, pt.y, pt.z, spin, s * 1.15f, s * 0.85f, s * 0.92f, textures.stoneWall, pt.r, pt.g, pt.b, 0.08f)
                }
                else -> Unit
            }
        }

        // Unlit pass: ground-projected shadows, landing marker, enemy telegraphs, radius rings & VFX
        if (lit.aColor >= 0) GLES30.glDisableVertexAttribArray(lit.aColor)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glUseProgram(unlit.programId)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glUniform1i(unlit.uTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        // Hero shadow projected on support surface below (shrinks & fades smoothly with jump height)
        val airHeight = (heroY - hero.supportGroundY).coerceAtLeast(0f)
        val shScale = (0.88f - airHeight * 0.14f).coerceIn(0.42f, 0.88f)
        val shAlpha = (0.30f - airHeight * 0.06f).coerceIn(0.08f, 0.30f)
        drawGroundSprite(heroX, hero.supportGroundY + 0.018f, heroZ, shScale, shScale, 0f, textures.radialGlow, 0f, 0f, 0f, shAlpha)

        // Enemy shadows & attack telegraphs
        for (ei in enemies.indices) {
            val e = enemies[ei]
            val edx = e.x - e.prevX
            val edz = e.z - e.prevZ
            val edy = e.y - e.prevY
            val eAlpha = if (interpAlpha < 1f && edx * edx + edz * edz <= 2.25f) interpAlpha else 1f
            val ex = e.prevX + edx * eAlpha
            val ey = e.prevY + edy * eAlpha
            val ez = e.prevZ + edz * eAlpha
            val s = e.kind.scale * 0.95f
            drawGroundSprite(ex, ey + 0.018f, ez, s, s, 0f, textures.radialGlow, 0f, 0f, 0f, 0.30f)
            if (e.telegraphActive) {
                drawEnemyTelegraph(e, ex, ey, ez)
            }
        }

        if (hero.touchingWall) {
            drawRing(heroX, heroY + 0.03f, heroZ, hero.radius, 0.95f, 0.32f, 0.28f, 0.98f)
        } else {
            drawRing(heroX, heroY + 0.03f, heroZ, hero.radius, 0.88f, 0.62f, 0.24f, 0.85f)
        }
        if (!hero.grounded && dbg.showVerticalDebug) {
            drawRing(heroX, hero.supportGroundY + 0.024f, heroZ, hero.radius * 0.85f, 0.35f, 0.82f, 0.96f, 0.72f)
        }
        drawTrajectoryDebug(floor, heroX, heroY, heroZ)
        drawPackAndGroupDebug(floor, heroX, heroY, heroZ)

        drawSoftParticles((PI / 4.0).toFloat(), isLevel1 = false)
        weaponTrailRenderer.draw(unlit, vpMatrix, textures)
        for (s in simulation.slashEffects) {
            if (s.additive || s.delay > 0f) continue
            val gOff = if (abs(s.x - heroX) + abs(s.z - heroZ) < 2.2f) heroY else floor.terrainHeightAtSim(s.x, s.z)
            drawSlashEffect(s, gOff)
        }
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        for (pti in particles.indices) {
            val pt = particles[pti]
            if (pt.kind == ParticleKind.SPARK) {
                drawSparkStreak(pt, 0f)
            }
        }
        weaponTrailRenderer.drawGlint(unlit, vpMatrix, textures)

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun drawTerrainPass(
        cm: CemeteryMeshSet,
        useChunks: Boolean,
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        heroX: Float, heroY: Float, heroZ: Float,
        ambR: Float, ambG: Float, ambB: Float,
        fogR: Float, fogG: Float, fogB: Float,
        fogStart: Float, fogEnd: Float,
        shadowStrength: Float,
        moonIntensity: Float,
        exposure: Float,
        minBrightness: Float,
        groundDetail: Boolean,
        fogGroundDensity: Float,
        groundMistStrength: Float,
        heroClearRadiusMeters: Float,
        fogDriftSpeed: Float,
        time: Float,
        shaderLightCount: Int,
        lightShaderOptFlag: Float,
        normalMapsFlag: Float,
        shadowDirX: Float = ShadowMap.KEY_LIGHT_DIR[0],
        shadowDirY: Float = ShadowMap.KEY_LIGHT_DIR[1],
        shadowDirZ: Float = ShadowMap.KEY_LIGHT_DIR[2],
        shadowCasterSlot: Float = -1f,
        shadowCasterWeight: Float = 0f,
        wallMaskEnabled: Boolean = true
    ) {
        GLES30.glUseProgram(terrainProgram.programId)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
        GLES30.glUniformMatrix4fv(terrainProgram.uModel, 1, false, identityMatrix, 0)
        GLES30.glUniformMatrix4fv(terrainProgram.uMvp, 1, false, activeVp, 0)
        GLES30.glUniformMatrix4fv(terrainProgram.uLightSpace, 1, false, shadowMap.lightSpaceMatrix, 0)
        GLES30.glUniform3f(terrainProgram.uKeyLightDir, ShadowMap.KEY_LIGHT_DIR[0], ShadowMap.KEY_LIGHT_DIR[1], ShadowMap.KEY_LIGHT_DIR[2])
        GLES30.glUniform3f(terrainProgram.uShadowDir, shadowDirX, shadowDirY, shadowDirZ)
        GLES30.glUniform1f(terrainProgram.uShadowCasterSlot, shadowCasterSlot)
        GLES30.glUniform1f(terrainProgram.uShadowCasterWeight, shadowCasterWeight)
        GLES30.glUniform3f(terrainProgram.uAmbient, ambR.coerceAtLeast(0.0001f).pow(1.5f) * 1.65f, ambG.coerceAtLeast(0.0001f).pow(1.5f) * 1.65f, ambB.coerceAtLeast(0.0001f).pow(1.5f) * 1.65f)
        GLES30.glUniform3f(terrainProgram.uFogColor, fogR, fogG, fogB)
        GLES30.glUniform3f(terrainProgram.uHeroPos, heroX, heroY, heroZ)
        GLES30.glUniform3fv(terrainProgram.uLightPos, LitProgram.MAX_LIGHTS, lightPos, 0)
        GLES30.glUniform3fv(terrainProgram.uLightColor, LitProgram.MAX_LIGHTS, lightColLinear, 0)
        GLES30.glUniform1fv(terrainProgram.uLightRadius, LitProgram.MAX_LIGHTS, lightRad, 0)
        GLES30.glUniform1i(terrainProgram.uLightCount, shaderLightCount)
        GLES30.glUniform1f(terrainProgram.uLightShaderOpt, lightShaderOptFlag)
        GLES30.glUniform1f(terrainProgram.uFogStart, fogStart)
        GLES30.glUniform1f(terrainProgram.uFogEnd, fogEnd)
        GLES30.glUniform1f(terrainProgram.uShadowStrength, shadowStrength)
        GLES30.glUniform1f(terrainProgram.uShadowTexelSize, 1f / shadowMap.size)
        GLES30.glUniform1f(terrainProgram.uMoonIntensity, moonIntensity)
        GLES30.glUniform1f(terrainProgram.uExposure, exposure)
        GLES30.glUniform1f(terrainProgram.uMinBrightness, minBrightness)

        GLES30.glUniform1i(terrainProgram.uMudTex, 0)
        GLES30.glUniform1i(terrainProgram.uShadowMap, 3)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.dirtMud01)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowMap.depthTexId)
        if (wallMaskEnabled && cm.wallLightMaskTexId != 0) {
            GLES30.glUniform1i(terrainProgram.uWallMaskTex, 4)
            GLES30.glUniform4f(
                terrainProgram.uWallMaskBounds,
                cm.wallLightMaskOriginX,
                cm.wallLightMaskOriginZ,
                cm.wallLightMaskInvSizeX,
                cm.wallLightMaskInvSizeZ
            )
            GLES30.glUniform1f(terrainProgram.uWallMaskMaxDist, cm.wallLightMaskMaxDist)
            GLES30.glUniform1f(terrainProgram.uWallMaskEnabled, 1f)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, cm.wallLightMaskTexId)
        } else {
            GLES30.glUniform1f(terrainProgram.uWallMaskEnabled, 0f)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        if (useChunks) {
            val chunks = cm.terrainChunks
            for (ci in chunks.indices) {
                val ch = chunks[ci]
                val dx = ch.centerX - heroX
                val dz = ch.centerZ - heroZ
                val maxR = fogEnd + ch.boundingRadius
                if (dx * dx + dz * dz > maxR * maxR) continue
                ch.mesh.drawTerrain(terrainProgram)
                perfProfiler.recordCurrentStageDraw(1, ch.triCount)
            }
        } else {
            cm.terrainMesh.drawTerrain(terrainProgram)
            perfProfiler.recordCurrentStageDraw(1, cm.terrainMesh.vertexCount / 3)
        }
    }

    private fun renderShadowPass(
        heroX: Float,
        heroY: Float,
        heroZ: Float,
        heroPose: HeroPose,
        time: Float,
        includeWorldProps: Boolean,
        dbg: Level1RuntimeDebugState = level1DebugState,
        isLevel1: Boolean = simulation.floor.level1 != null,
        heroYaw: Float = simulation.hero.yaw,
        interpAlpha: Float = 1f,
        shadowDirX: Float = ShadowMap.KEY_LIGHT_DIR[0],
        shadowDirY: Float = ShadowMap.KEY_LIGHT_DIR[1],
        shadowDirZ: Float = ShadowMap.KEY_LIGHT_DIR[2]
    ) {
        shadowMap.updateLightMatrix(heroX, heroY, heroZ, ShadowMap.DEFAULT_HALF_EXTENT, shadowDirX, shadowDirY, shadowDirZ)
        shadowMap.begin()
        lit.activeShadowProgram = shadowMap.program
        activeVp = shadowMap.lightSpaceMatrix
        try {
            val floor = simulation.floor
            val l1 = floor.level1
            val cat = floor.catacomb
            val cm = cemeteryMeshes
            val cmCat = catacombMeshes
            if (l1 != null && cm != null) {
                val shPad = ShadowMap.DEFAULT_HALF_EXTENT + 2.5f
                val crypt = l1.crypt
                if (heroX >= crypt.minX - shPad && heroX <= crypt.maxX + shPad &&
                    heroZ >= crypt.minY - shPad && heroZ <= crypt.maxY + shPad
                ) {
                    drawStaticLit(cm.cryptWallNorth, textures.mossyStone, 1f, 1f, 1f, 0f)
                    drawStaticLit(cm.cryptWallSouth, textures.mossyStone, 1f, 1f, 1f, 0f)
                    drawStaticLit(cm.cryptWallWest, textures.mossyStone, 1f, 1f, 1f, 0f)
                    drawStaticLit(cm.cryptWallEast, textures.mossyStone, 1f, 1f, 1f, 0f)
                    drawStaticLit(cm.cryptRoofMesh, textures.mossyStone, 1f, 1f, 1f, 0f)
                }
                val store = l1.storehouse
                if (heroX >= store.minX - shPad && heroX <= store.maxX + shPad &&
                    heroZ >= store.minY - shPad && heroZ <= store.maxY + shPad
                ) {
                    drawStaticLit(cm.storeWallNorth, textures.brickPillar, 1f, 1f, 1f, 0f)
                    drawStaticLit(cm.storeWallSouth, textures.brickPillar, 1f, 1f, 1f, 0f)
                    drawStaticLit(cm.storeWallWest, textures.brickPillar, 1f, 1f, 1f, 0f)
                    drawStaticLit(cm.storeWallEast, textures.brickPillar, 1f, 1f, 1f, 0f)
                    drawStaticLit(cm.storeRoofMesh, textures.weatheredWood, 1f, 1f, 1f, 0f)
                }
            } else if (cat != null && cmCat != null) {
                val shRad = ShadowMap.DEFAULT_HALF_EXTENT + 2.5f
                val chunks = cmCat.chunks
                for (ci in chunks.indices) {
                    val ch = chunks[ci]
                    val cdx = ch.centerX - heroX
                    val cdz = ch.centerZ - heroZ
                    val maxR = shRad + ch.boundingRadius
                    if (cdx * cdx + cdz * cdz > maxR * maxR) continue
                    ch.wallHighMesh?.let { drawStaticLit(it, textures.stoneWall, 1f, 1f, 1f, 0f) }
                    ch.wallLowMesh?.let { drawStaticLit(it, textures.stoneWall, 1f, 1f, 1f, 0f) }
                    ch.wallOuterCornerMesh?.let { drawStaticLit(it, textures.stoneWall, 1f, 1f, 1f, 0f) }
                    ch.wallInnerCornerMesh?.let { drawStaticLit(it, textures.stoneWall, 1f, 1f, 1f, 0f) }
                    ch.wallLowCapMesh?.let { drawStaticLit(it, textures.stoneWall, 1f, 1f, 1f, 0f) }
                    ch.staticStoneMesh?.let { drawStaticLit(it, textures.mossyStone, 1f, 1f, 1f, 0f) }
                }
            } else {
                dungeonMeshes?.let { dm ->
                    drawStaticLit(dm.wallMesh, textures.white, 1f, 1f, 1f, 0f)
                    drawStaticLit(dm.capMesh, textures.white, 1f, 1f, 1f, 0f)
                }
            }
            if (includeWorldProps) {
                if (isLevel1 && l1 != null && cm != null && dbg.perfShadowOpt) {
                    // Selective shadow pass (<= 8m): trees + GRAVE_STONE + enemies + hero only (skip fences, props, chests, torches)
                    val sRad = LEVEL1_CONFIG.shadowRadiusMeters
                    val sRadSq = sRad * sRad
                    val grid = cm.spatialGrid
                    grid.chunkRangeForRadius(heroX, heroZ, sRad, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCy = chunkBoundsScratch[2]; val maxCy = chunkBoundsScratch[3]
                    if (dbg.perfTreesEnabled) {
                        for (cy in minCy..maxCy) {
                            for (cx in minCx..maxCx) {
                                val bucket = grid.treeChunks[cy * grid.chunkCols + cx]
                                for (ti in bucket.indices) {
                                    val t = l1.trees[bucket[ti]]
                                    val dx = t.x - heroX; val dz = t.y - heroZ
                                    if (dx * dx + dz * dz > sRadSq) continue
                                    drawLevel1Tree(cm, t, dbg.perfMergedTrees)
                                }
                            }
                        }
                    }
                    for (cy in minCy..maxCy) {
                        for (cx in minCx..maxCx) {
                            val bucket = grid.obstacleChunks[cy * grid.chunkCols + cx]
                            for (oi in bucket.indices) {
                                val o = floor.obstacles[bucket[oi]]
                                if (!o.alive || o.kind != ObstacleKind.GRAVE_STONE) continue
                                val dx = o.x - heroX; val dz = o.z - heroZ
                                if (dx * dx + dz * dz > sRadSq) continue
                                envRenderer.drawLevel1Obstacle(lit, activeVp, o, floor.terrainHeightAtSim(o.x, o.z), time)
                            }
                        }
                    }
                    if (dbg.perfEnemiesEnabled) {
                        val enemies = floor.enemies
                        for (ei in enemies.indices) {
                            val e = enemies[ei]
                            val edx = e.x - e.prevX
                            val edz = e.z - e.prevZ
                            val eAlpha = if (interpAlpha < 1f && edx * edx + edz * edz <= 2.25f) interpAlpha else 1f
                            val ex = e.prevX + edx * eAlpha
                            val ez = e.prevZ + edz * eAlpha
                            val dx = ex - heroX; val dz = ez - heroZ
                            if (dx * dx + dz * dz > sRadSq) continue
                            val eYaw = lerpAngleRad(e.prevYaw, e.yaw, eAlpha)
                            val eWalk = e.prevWalkCycle + (e.walkCycle - e.prevWalkCycle) * eAlpha
                            enemyRenderer.draw(lit, activeVp, textures, e, time, floor.terrainHeightAtSim(ex, ez), ex, ez, eYaw, eWalk)
                        }
                    }
                } else if (cat != null && cmCat != null && dbg.perfShadowOpt) {
                    // Selective Catacomb shadow pass: dynamic doors/barricades + nearby enemies + hero (via spatial buckets)
                    val sRad = LEVEL1_CONFIG.shadowRadiusMeters
                    val sRadSq = sRad * sRad
                    if (cmCat.dynamicObsBuckets.isNotEmpty()) {
                        cmCat.chunkRangeForRadius(heroX, heroZ, sRad, chunkBoundsScratch)
                        val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                        val minCz = chunkBoundsScratch[2]; val maxCz = chunkBoundsScratch[3]
                        for (cz in minCz..maxCz) {
                            for (cx in minCx..maxCx) {
                                val bucket = cmCat.dynamicObsBuckets[cz * cmCat.chunkCols + cx]
                                for (i in bucket.indices) {
                                    val o = floor.obstacles[bucket[i]]
                                    if (!o.alive) continue
                                    val dx = o.x - heroX; val dz = o.z - heroZ
                                    if (dx * dx + dz * dz > sRadSq) continue
                                    envRenderer.drawCatacombDynamicObstacle(lit, activeVp, o, time, false)
                                }
                            }
                        }
                    }
                    if (dbg.perfEnemiesEnabled) {
                        val useSkinnedShadow = !isLevel1 && dbg.perfEnemySkinned
                        var switchedShadowProg = false
                        val enemies = floor.enemies
                        try {
                            for (ei in enemies.indices) {
                                val e = enemies[ei]
                                val edx = e.x - e.prevX
                                val edz = e.z - e.prevZ
                                val eAlpha = if (interpAlpha < 1f && edx * edx + edz * edz <= 2.25f) interpAlpha else 1f
                                val ex = e.prevX + edx * eAlpha
                                val ez = e.prevZ + edz * eAlpha
                                val dx = ex - heroX; val dz = ez - heroZ
                                if (dx * dx + dz * dz > sRadSq) continue
                                val eYaw = lerpAngleRad(e.prevYaw, e.yaw, eAlpha)
                                val eWalk = e.prevWalkCycle + (e.walkCycle - e.prevWalkCycle) * eAlpha
                                if (useSkinnedShadow && !switchedShadowProg) {
                                    skinnedLit.activeShadowProgram = skinnedShadowProgram
                                    GLES30.glUseProgram(skinnedShadowProgram.programId)
                                    switchedShadowProg = true
                                }
                                enemyRenderer.draw(
                                    lit = lit,
                                    vpMatrix = activeVp,
                                    textures = textures,
                                    e = e,
                                    time = time,
                                    groundY = 0f,
                                    renderX = ex,
                                    renderZ = ez,
                                    renderYaw = eYaw,
                                    renderWalkCycle = eWalk,
                                    skinnedLit = if (useSkinnedShadow) skinnedLit else null,
                                    skinnedCache = if (useSkinnedShadow) enemySkinnedCache else null,
                                    useSkinned = useSkinnedShadow
                                )
                            }
                        } finally {
                            if (switchedShadowProg) {
                                skinnedLit.activeShadowProgram = null
                                GLES30.glUseProgram(shadowMap.program.programId)
                            }
                        }
                    }
                } else {
                    val torchSq = 10.5f * 10.5f
                    for (bi in floor.braziers.indices) {
                        val b = floor.braziers[bi]
                        val dx = b.x - heroX; val dz = b.z - heroZ
                        if (dx * dx + dz * dz > torchSq) continue
                        if (b.isFreeStanding) envRenderer.drawStandingTorch(lit, activeVp, b, floor.terrainHeightAtSim(b.x, b.z))
                        else envRenderer.drawWallTorch(lit, activeVp, b)
                    }
                    if (l1 != null && (!isLevel1 || dbg.perfTreesEnabled)) {
                        val treeSq = 12f * 12f
                        for (ti in l1.trees.indices) {
                            val t = l1.trees[ti]
                            val dx = t.x - heroX; val dz = t.y - heroZ
                            if (dx * dx + dz * dz > treeSq) continue
                            if (cm != null && dbg.perfMergedTrees) drawLevel1Tree(cm, t, true)
                            else envRenderer.drawTree(lit, activeVp, t)
                        }
                    }
                    val obsSq = 11.0f * 11.0f
                    for (oi in floor.obstacles.indices) {
                        val o = floor.obstacles[oi]
                        if (!o.alive) continue
                        if (isLevel1 && !dbg.perfFencesEnabled && (o.kind == ObstacleKind.WOOD_FENCE || o.kind == ObstacleKind.IRON_FENCE)) continue
                        val dx = o.x - heroX; val dz = o.z - heroZ
                        if (dx * dx + dz * dz > obsSq) continue
                        if (l1 != null) envRenderer.drawLevel1Obstacle(lit, activeVp, o, floor.terrainHeightAtSim(o.x, o.z), time)
                        else if (cat != null) {
                            if (o.kind == ObstacleKind.CATACOMB_DOOR ||
                                o.kind == ObstacleKind.CATACOMB_LOCKED_DOOR ||
                                o.kind == ObstacleKind.CATACOMB_PRISON_GATE ||
                                o.kind == ObstacleKind.CATACOMB_EXIT_DOOR ||
                                o.kind == ObstacleKind.CATACOMB_BARRICADE ||
                                o.kind == ObstacleKind.CATACOMB_DUMMY ||
                                o.kind == ObstacleKind.CATACOMB_WARDROBE ||
                                o.kind == ObstacleKind.CATACOMB_WEAPON_RACK ||
                                o.kind == ObstacleKind.CATACOMB_SAFE
                            ) {
                                if (!isHiddenInCatacombRoom(o.x, o.z, cat)) {
                                    envRenderer.drawCatacombDynamicObstacle(lit, activeVp, o, time, false)
                                }
                            }
                        } else drawObstacle(o, time)
                    }
                    val propSq = 10.5f * 10.5f
                    for (pi in floor.props.indices) {
                        val p = floor.props[pi]
                        if (!p.alive) continue
                        val dx = p.x - heroX; val dz = p.z - heroZ
                        if (dx * dx + dz * dz > propSq) continue
                        val py = floor.terrainHeightAtSim(p.x, p.z)
                        if (p.kind == PropKind.BARREL && l1 == null) {
                            drawCylinder(p.x, py + 0.34f, p.z, 0.54f, 0.68f, textures.wood, 1f, 1f, 1f, 0f)
                        } else {
                            drawBox(p.x, py + 0.32f, p.z, p.rotY * (PI.toFloat() / 180f), 0.58f, 0.64f, 0.58f, textures.crate, 1f, 1f, 1f, 0f)
                        }
                    }
                    for (ci in floor.chests.indices) {
                        val c = floor.chests[ci]
                        val dx = c.x - heroX; val dz = c.z - heroZ
                        if (dx * dx + dz * dz > propSq) continue
                        envRenderer.drawChest(lit, activeVp, c, floor.terrainHeightAtSim(c.x, c.z))
                    }
                    for (si in floor.graveShovels.indices) {
                        val s = floor.graveShovels[si]
                        if (s.dug) continue
                        val dx = s.shovelX - heroX; val dz = s.shovelZ - heroZ
                        if (dx * dx + dz * dz > propSq) continue
                        envRenderer.drawGraveShovel(lit, activeVp, s, floor.terrainHeightAtSim(s.shovelX, s.shovelZ))
                    }
                    if (!isLevel1 || dbg.perfEnemiesEnabled) {
                        val useSkinnedShadow = !isLevel1 && dbg.perfEnemySkinned
                        var switchedShadowProg = false
                        val enSq = 10.0f * 10.0f
                        try {
                            for (ei in floor.enemies.indices) {
                                val e = floor.enemies[ei]
                                val edx = e.x - e.prevX
                                val edz = e.z - e.prevZ
                                val eAlpha = if (interpAlpha < 1f && edx * edx + edz * edz <= 2.25f) interpAlpha else 1f
                                val ex = e.prevX + edx * eAlpha
                                val ez = e.prevZ + edz * eAlpha
                                val dx = ex - heroX; val dz = ez - heroZ
                                if (dx * dx + dz * dz > enSq) continue
                                val eYaw = lerpAngleRad(e.prevYaw, e.yaw, eAlpha)
                                val eWalk = e.prevWalkCycle + (e.walkCycle - e.prevWalkCycle) * eAlpha
                                val ey = if (simulation.sandboxMode) e.prevY + (e.y - e.prevY) * eAlpha else floor.terrainHeightAtSim(ex, ez)
                                if (useSkinnedShadow && !switchedShadowProg) {
                                    skinnedLit.activeShadowProgram = skinnedShadowProgram
                                    GLES30.glUseProgram(skinnedShadowProgram.programId)
                                    switchedShadowProg = true
                                }
                                enemyRenderer.draw(
                                    lit = lit,
                                    vpMatrix = activeVp,
                                    textures = textures,
                                    e = e,
                                    time = time,
                                    groundY = ey,
                                    renderX = ex,
                                    renderZ = ez,
                                    renderYaw = eYaw,
                                    renderWalkCycle = eWalk,
                                    skinnedLit = if (useSkinnedShadow) skinnedLit else null,
                                    skinnedCache = if (useSkinnedShadow) enemySkinnedCache else null,
                                    useSkinned = useSkinnedShadow
                                )
                            }
                        } finally {
                            if (switchedShadowProg) {
                                skinnedLit.activeShadowProgram = null
                                GLES30.glUseProgram(shadowMap.program.programId)
                            }
                        }
                    }
                }
            }
            if (dbg.perfHeroSkinned) {
                skinnedLit.activeShadowProgram = skinnedShadowProgram
                GLES30.glUseProgram(skinnedShadowProgram.programId)
                try {
                    heroRenderer.draw(
                        lit, activeVp, textures, simulation, heroPose, heroY, heroX, heroZ, heroYaw,
                        skinnedLit = skinnedLit, skinnedCache = heroSkinnedCache, useSkinned = true
                    )
                } finally {
                    skinnedLit.activeShadowProgram = null
                    GLES30.glUseProgram(shadowMap.program.programId)
                }
            } else {
                heroRenderer.draw(lit, activeVp, textures, simulation, heroPose, heroY, heroX, heroZ, heroYaw)
            }
        } finally {
            lit.activeShadowProgram = null
            activeVp = vpMatrix
            shadowMap.end(viewWidth, viewHeight)
        }
    }

    private fun beginLitPass(
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        heroX: Float, heroZ: Float,
        ambR: Float, ambG: Float, ambB: Float,
        fogR: Float, fogG: Float, fogB: Float,
        fogStart: Float, fogEnd: Float,
        shadowStrength: Float,
        heroY: Float = 0f,
        moonIntensity: Float = 0.22f,
        exposure: Float = 1.05f,
        minBrightness: Float = 0.0f,
        shaderLightCount: Int = LitProgram.MAX_LIGHTS,
        lightShaderOptFlag: Float = 1f,
        normalMapsFlag: Float = 1f,
        shadowDirX: Float = ShadowMap.KEY_LIGHT_DIR[0],
        shadowDirY: Float = ShadowMap.KEY_LIGHT_DIR[1],
        shadowDirZ: Float = ShadowMap.KEY_LIGHT_DIR[2],
        shadowCasterSlot: Float = -1f,
        shadowCasterWeight: Float = 0f,
        lightsAlreadyLinearized: Boolean = false,
        wallMaskTexId: Int = 0,
        wallMaskOriginX: Float = 0f,
        wallMaskOriginZ: Float = 0f,
        wallMaskInvSizeX: Float = 1f,
        wallMaskInvSizeZ: Float = 1f,
        wallMaskMaxDist: Float = 1.6f,
        wallMaskEnabled: Boolean = false,
        occMinAtt: Float = 0.025f,
        occSmoothLo: Float = 0.02f,
        occSmoothHi: Float = 0.12f,
        occMaxSteps: Int = 10,
        fillLightScale: Float = -1f,
        syncSkinned: Boolean = false
    ) {
        GLES30.glUseProgram(lit.programId)
        lit.resetFrameState()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
        GLES30.glUniformMatrix4fv(lit.uLightSpace, 1, false, shadowMap.lightSpaceMatrix, 0)
        GLES30.glUniform3f(lit.uKeyLightDir, ShadowMap.KEY_LIGHT_DIR[0], ShadowMap.KEY_LIGHT_DIR[1], ShadowMap.KEY_LIGHT_DIR[2])
        GLES30.glUniform3f(lit.uShadowDir, shadowDirX, shadowDirY, shadowDirZ)
        GLES30.glUniform1f(lit.uShadowCasterSlot, shadowCasterSlot)
        GLES30.glUniform1f(lit.uShadowCasterWeight, shadowCasterWeight)
        val linAmbR = ambR.coerceAtLeast(0.0001f).pow(1.5f) * 1.65f
        val linAmbG = ambG.coerceAtLeast(0.0001f).pow(1.5f) * 1.65f
        val linAmbB = ambB.coerceAtLeast(0.0001f).pow(1.5f) * 1.65f
        GLES30.glUniform3f(lit.uAmbient, linAmbR, linAmbG, linAmbB)
        GLES30.glUniform3f(lit.uFogColor, fogR, fogG, fogB)
        GLES30.glUniform3f(lit.uCameraPos, camEyeX, camEyeY, camEyeZ)
        GLES30.glUniform3f(lit.uHeroPos, heroX, heroY, heroZ)
        GLES30.glUniform3fv(lit.uLightPos, LitProgram.MAX_LIGHTS, lightPos, 0)
        if (!lightsAlreadyLinearized) {
            linearizeLightColors(shaderLightCount)
        }
        GLES30.glUniform3fv(lit.uLightColor, LitProgram.MAX_LIGHTS, lightColLinear, 0)
        GLES30.glUniform1fv(lit.uLightRadius, LitProgram.MAX_LIGHTS, lightRad, 0)
        GLES30.glUniform1i(lit.uLightCount, shaderLightCount)
        GLES30.glUniform1f(lit.uLightShaderOpt, lightShaderOptFlag)
        GLES30.glUniform1f(lit.uNormalMapsEnabled, normalMapsFlag)
        GLES30.glUniform1f(lit.uFogStart, fogStart)
        GLES30.glUniform1f(lit.uFogEnd, fogEnd)
        GLES30.glUniform1f(lit.uShadowStrength, shadowStrength)
        GLES30.glUniform1f(lit.uShadowTexelSize, 1f / shadowMap.size)
        GLES30.glUniform1f(lit.uMoonIntensity, moonIntensity)
        GLES30.glUniform1f(lit.uExposure, exposure)
        GLES30.glUniform1f(lit.uMinBrightness, minBrightness)
        GLES30.glUniform1f(lit.uOpacity, 1.0f)
        GLES30.glUniform1i(lit.uTex, 0)
        GLES30.glUniform1i(lit.uNormalMap, 1)
        GLES30.glUniform1i(lit.uOrmMap, 2)
        GLES30.glUniform1i(lit.uShadowMap, 3)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowMap.depthTexId)
        lit.setWallLightMask(
            texId = wallMaskTexId,
            originX = wallMaskOriginX,
            originZ = wallMaskOriginZ,
            invSpanX = wallMaskInvSizeX,
            invSpanZ = wallMaskInvSizeZ,
            maxDistMeters = wallMaskMaxDist,
            enabled = wallMaskEnabled
        )
        GLES30.glUniform4f(
            lit.uOccParams,
            occMinAtt.coerceIn(0f, 0.25f),
            occSmoothLo.coerceIn(0f, 0.30f),
            occSmoothHi.coerceIn(0.01f, 0.50f),
            occMaxSteps.coerceIn(4, 16).toFloat()
        )
        GLES30.glUniform1f(lit.uFillScale, fillLightScale)
        if (syncSkinned) {
            syncSkinnedLitUniforms(
                camEyeX = camEyeX, camEyeY = camEyeY, camEyeZ = camEyeZ,
                heroX = heroX, heroY = heroY, heroZ = heroZ,
                linAmbR = linAmbR, linAmbG = linAmbG, linAmbB = linAmbB,
                fogR = fogR, fogG = fogG, fogB = fogB,
                fogStart = fogStart, fogEnd = fogEnd,
                shadowStrength = shadowStrength,
                moonIntensity = moonIntensity,
                exposure = exposure,
                minBrightness = minBrightness,
                shaderLightCount = shaderLightCount,
                lightShaderOptFlag = lightShaderOptFlag,
                normalMapsFlag = normalMapsFlag,
                shadowDirX = shadowDirX, shadowDirY = shadowDirY, shadowDirZ = shadowDirZ,
                shadowCasterSlot = shadowCasterSlot,
                shadowCasterWeight = shadowCasterWeight,
                wallMaskTexId = wallMaskTexId,
                wallMaskOriginX = wallMaskOriginX,
                wallMaskOriginZ = wallMaskOriginZ,
                wallMaskInvSizeX = wallMaskInvSizeX,
                wallMaskInvSizeZ = wallMaskInvSizeZ,
                wallMaskMaxDist = wallMaskMaxDist,
                wallMaskEnabled = wallMaskEnabled,
                occMinAtt = occMinAtt,
                occSmoothLo = occSmoothLo,
                occSmoothHi = occSmoothHi,
                occMaxSteps = occMaxSteps,
                fillLightScale = fillLightScale
            )
            GLES30.glUseProgram(lit.programId)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private fun syncSkinnedLitUniforms(
        camEyeX: Float, camEyeY: Float, camEyeZ: Float,
        heroX: Float, heroY: Float, heroZ: Float,
        linAmbR: Float, linAmbG: Float, linAmbB: Float,
        fogR: Float, fogG: Float, fogB: Float,
        fogStart: Float, fogEnd: Float,
        shadowStrength: Float,
        moonIntensity: Float,
        exposure: Float,
        minBrightness: Float,
        shaderLightCount: Int,
        lightShaderOptFlag: Float,
        normalMapsFlag: Float,
        shadowDirX: Float, shadowDirY: Float, shadowDirZ: Float,
        shadowCasterSlot: Float,
        shadowCasterWeight: Float,
        wallMaskTexId: Int,
        wallMaskOriginX: Float,
        wallMaskOriginZ: Float,
        wallMaskInvSizeX: Float,
        wallMaskInvSizeZ: Float,
        wallMaskMaxDist: Float,
        wallMaskEnabled: Boolean,
        occMinAtt: Float,
        occSmoothLo: Float,
        occSmoothHi: Float,
        occMaxSteps: Int,
        fillLightScale: Float
    ) {
        GLES30.glUseProgram(skinnedLit.programId)
        skinnedLit.resetFrameState()
        GLES30.glUniformMatrix4fv(skinnedLit.uLightSpace, 1, false, shadowMap.lightSpaceMatrix, 0)
        GLES30.glUniform3f(skinnedLit.uKeyLightDir, ShadowMap.KEY_LIGHT_DIR[0], ShadowMap.KEY_LIGHT_DIR[1], ShadowMap.KEY_LIGHT_DIR[2])
        GLES30.glUniform3f(skinnedLit.uShadowDir, shadowDirX, shadowDirY, shadowDirZ)
        GLES30.glUniform1f(skinnedLit.uShadowCasterSlot, shadowCasterSlot)
        GLES30.glUniform1f(skinnedLit.uShadowCasterWeight, shadowCasterWeight)
        GLES30.glUniform3f(skinnedLit.uAmbient, linAmbR, linAmbG, linAmbB)
        GLES30.glUniform3f(skinnedLit.uFogColor, fogR, fogG, fogB)
        GLES30.glUniform3f(skinnedLit.uCameraPos, camEyeX, camEyeY, camEyeZ)
        GLES30.glUniform3f(skinnedLit.uHeroPos, heroX, heroY, heroZ)
        GLES30.glUniform3fv(skinnedLit.uLightPos, LitProgram.MAX_LIGHTS, lightPos, 0)
        GLES30.glUniform3fv(skinnedLit.uLightColor, LitProgram.MAX_LIGHTS, lightColLinear, 0)
        GLES30.glUniform1fv(skinnedLit.uLightRadius, LitProgram.MAX_LIGHTS, lightRad, 0)
        GLES30.glUniform1i(skinnedLit.uLightCount, shaderLightCount)
        GLES30.glUniform1f(skinnedLit.uLightShaderOpt, lightShaderOptFlag)
        GLES30.glUniform1f(skinnedLit.uNormalMapsEnabled, normalMapsFlag)
        GLES30.glUniform1f(skinnedLit.uFogStart, fogStart)
        GLES30.glUniform1f(skinnedLit.uFogEnd, fogEnd)
        GLES30.glUniform1f(skinnedLit.uShadowStrength, shadowStrength)
        GLES30.glUniform1f(skinnedLit.uShadowTexelSize, 1f / shadowMap.size)
        GLES30.glUniform1f(skinnedLit.uMoonIntensity, moonIntensity)
        GLES30.glUniform1f(skinnedLit.uExposure, exposure)
        GLES30.glUniform1f(skinnedLit.uMinBrightness, minBrightness)
        GLES30.glUniform1f(skinnedLit.uOpacity, 1.0f)
        GLES30.glUniform1i(skinnedLit.uTex, 0)
        GLES30.glUniform1i(skinnedLit.uNormalMap, 1)
        GLES30.glUniform1i(skinnedLit.uOrmMap, 2)
        GLES30.glUniform1i(skinnedLit.uShadowMap, 3)
        skinnedLit.setWallLightMask(
            texId = wallMaskTexId,
            originX = wallMaskOriginX,
            originZ = wallMaskOriginZ,
            invSpanX = wallMaskInvSizeX,
            invSpanZ = wallMaskInvSizeZ,
            maxDistMeters = wallMaskMaxDist,
            enabled = wallMaskEnabled
        )
        GLES30.glUniform4f(
            skinnedLit.uOccParams,
            occMinAtt.coerceIn(0f, 0.25f),
            occSmoothLo.coerceIn(0f, 0.30f),
            occSmoothHi.coerceIn(0.01f, 0.50f),
            occMaxSteps.coerceIn(4, 16).toFloat()
        )
        GLES30.glUniform1f(skinnedLit.uFillScale, fillLightScale)
    }

    private fun resetLightAndOcclusionState() {
        for (i in 0 until 7) {
            envSlotTorchIdx[i] = -1
            envSlotWeight[i] = 0f
        }
        activeShadowDir[0] = ShadowMap.KEY_LIGHT_DIR[0]
        activeShadowDir[1] = ShadowMap.KEY_LIGHT_DIR[1]
        activeShadowDir[2] = ShadowMap.KEY_LIGHT_DIR[2]
        activeShadowCasterSlot = -1
        activeShadowCasterWeight = 0f
        lastShadowDirX = Float.NaN
        lastShadowDirY = Float.NaN
        lastShadowDirZ = Float.NaN
        lastTorchScanX = Float.NaN
        lastTorchScanZ = Float.NaN
        lastTorchScanTime = -1f
        lastTorchBudget = -1
        lastTorchBrazierCount = -1
        torchSlotsFading = false
        lastWallMaskCryptGateAlive = true
        lastWallMaskStoreDoorAlive = true
        heroFogTrailTracker.reset()
        activeHeroTrailCount = 0
        cutawayController.reset()
    }

    private fun updateDominantShadowLight(
        braziers: List<BrazierLight>,
        heroX: Float,
        heroY: Float,
        heroZ: Float,
        dt: Float,
        envRadM: Float,
        isCatacombs: Boolean = false,
        hysteresisBonus: Float = 0.06f
    ) {
        var bestSlot = -1
        var bestScore = 0f
        var bestRawStrength = 0f
        var bestBrazierIdx = -1
        val maxDist = envRadM.coerceAtLeast(1f)
        for (s in 0 until 7) {
            val ti = envSlotTorchIdx[s]
            val w = envSlotWeight[s]
            if (ti < 0 || ti >= braziers.size || w <= 0.01f) continue
            val b = braziers[ti]
            if (!b.lit) continue
            val dx = b.x - heroX
            val dz = b.z - heroZ
            val dist = hypot(dx, dz)
            if (dist >= maxDist) continue
            val prox = (1f - dist / maxDist).coerceIn(0f, 1f)
            val rawStrength = w * prox * prox
            val score = rawStrength + (if (activeShadowCasterSlot == s + 1) hysteresisBonus else 0f)
            if (score > bestScore) {
                bestScore = score
                bestRawStrength = rawStrength
                bestSlot = s + 1
                bestBrazierIdx = ti
            }
        }

        // Underground Catacombs fallback aims gently downward instead of borrowing moonlight direction
        var targetX = if (isCatacombs) 0.14f else ShadowMap.KEY_LIGHT_DIR[0]
        var targetY = if (isCatacombs) 0.96f else ShadowMap.KEY_LIGHT_DIR[1]
        var targetZ = if (isCatacombs) 0.24f else ShadowMap.KEY_LIGHT_DIR[2]
        var targetWeight = 0f

        if (bestBrazierIdx >= 0 && bestRawStrength > 0.04f) {
            val b = braziers[bestBrazierIdx]
            val rawDx = b.x - heroX
            val rawDz = b.z - heroZ
            val hDist = hypot(rawDx, rawDz)
            val safeH = hDist.coerceAtLeast(1.2f)
            val vx = if (hDist > 0.001f) rawDx * (safeH / hDist) * 0.65f else 0f
            val vz = if (hDist > 0.001f) rawDz * (safeH / hDist) * 0.65f else 0f
            val vy = ((b.mountY + 0.6f) - (heroY + 0.7f)).coerceAtLeast(1.65f)
            val vLen = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(0.001f)
            targetWeight = ((bestRawStrength - 0.04f) / 0.42f).coerceIn(0f, 0.90f)
            targetX = targetX + (vx / vLen - targetX) * targetWeight
            targetY = targetY + (vy / vLen - targetY) * targetWeight
            targetZ = targetZ + (vz / vLen - targetZ) * targetWeight
        }

        val alpha = (1f - exp(-5.0f * dt.coerceIn(0.001f, 0.05f))).coerceIn(0f, 1f)
        activeShadowDir[0] += (targetX - activeShadowDir[0]) * alpha
        activeShadowDir[1] += (targetY - activeShadowDir[1]) * alpha
        activeShadowDir[2] += (targetZ - activeShadowDir[2]) * alpha
        val dLen = sqrt(
            activeShadowDir[0] * activeShadowDir[0] +
                activeShadowDir[1] * activeShadowDir[1] +
                activeShadowDir[2] * activeShadowDir[2]
        ).coerceAtLeast(0.0001f)
        activeShadowDir[0] /= dLen
        activeShadowDir[1] /= dLen
        activeShadowDir[2] /= dLen

        activeShadowCasterWeight += (targetWeight - activeShadowCasterWeight) * alpha
        activeShadowCasterSlot = if (activeShadowCasterWeight > 0.02f && bestSlot >= 1) bestSlot else -1
    }

    private fun hasFastCatacombTileLos(
        floor: com.example.game.DungeonFloor,
        x0: Float,
        z0: Float,
        x1: Float,
        z1: Float
    ): Boolean {
        val dx = x1 - x0
        val dz = z1 - z0
        val dist = hypot(dx, dz)
        if (dist < 0.8f) return true
        val steps = (dist / 0.75f).toInt().coerceIn(2, 24)
        val inv = 1f / steps
        val cs = floor.catacomb?.cellSize ?: 1.0f
        val invCs = 1f / cs.coerceAtLeast(0.01f)
        val tiles = floor.tiles
        val w = floor.width
        val h = floor.height
        val targetTx = (x1 * invCs).toInt()
        val targetTz = (z1 * invCs).toInt()
        for (i in 1 until steps) {
            val t = i * inv
            val tx = ((x0 + dx * t) * invCs).toInt()
            val tz = ((z0 + dz * t) * invCs).toInt()
            if (tx == targetTx && tz == targetTz) return true
            if (tx !in 0 until w || tz !in 0 until h) return false
            if (tiles[tz * w + tx] == com.example.game.TILE_WALL) return false
        }
        return true
    }

    private fun updateEnvTorchLightSlots(
        braziers: List<BrazierLight>,
        heroX: Float,
        heroZ: Float,
        time: Float,
        dt: Float,
        budget: Int,
        envRadM: Float,
        spatialGrid: Level1SpatialGrid? = null,
        catacombMeshSet: CatacombMeshSet? = null,
        catacombFloor: com.example.game.DungeonFloor? = null,
        losOcclusionPenalty: Boolean = true
    ) {
        val fadeRate = dt / LEVEL1_CONFIG.lightFadeDurationSec.coerceAtLeast(0.05f)
        val movedSq = if (lastTorchScanX.isNaN() || lastTorchScanZ.isNaN()) {
            Float.MAX_VALUE
        } else {
            val mdx = heroX - lastTorchScanX
            val mdz = heroZ - lastTorchScanZ
            mdx * mdx + mdz * mdz
        }
        val needRescan = movedSq > 0.0025f ||
            budget != lastTorchBudget ||
            braziers.size != lastTorchBrazierCount ||
            torchSlotsFading ||
            lastTorchScanTime < 0f ||
            (time - lastTorchScanTime) >= 0.15f

        if (needRescan) {
            lastTorchScanX = heroX
            lastTorchScanZ = heroZ
            lastTorchScanTime = time
            lastTorchBudget = budget
            lastTorchBrazierCount = braziers.size
            for (k in 0 until 7) {
                desiredTorchIdx[k] = -1
                desiredTorchDist[k] = Float.MAX_VALUE
            }
            if (budget > 0) {
                val scanRad = maxOf(envRadM + 10f, 24f)
                val scanRadSq = scanRad * scanRad
                if (spatialGrid != null) {
                    spatialGrid.chunkRangeForRadius(heroX, heroZ, scanRad, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCy = chunkBoundsScratch[2]; val maxCy = chunkBoundsScratch[3]
                    for (cy in minCy..maxCy) {
                        for (cx in minCx..maxCx) {
                            val bucket = spatialGrid.brazierChunks[cy * spatialGrid.chunkCols + cx]
                            for (i in bucket.indices) {
                                val bi = bucket[i]
                                val b = braziers[bi]
                                if (!b.lit) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 2.8f)) continue
                                val dx = b.x - heroX
                                val dz = b.z - heroZ
                                val dSq = dx * dx + dz * dz
                                if (dSq > scanRadSq) continue
                                var insertAt = -1
                                for (k in 0 until budget) {
                                    if (dSq < desiredTorchDist[k]) {
                                        insertAt = k
                                        break
                                    }
                                }
                                if (insertAt >= 0) {
                                    for (k in budget - 1 downTo insertAt + 1) {
                                        desiredTorchDist[k] = desiredTorchDist[k - 1]
                                        desiredTorchIdx[k] = desiredTorchIdx[k - 1]
                                    }
                                    desiredTorchDist[insertAt] = dSq
                                    desiredTorchIdx[insertAt] = bi
                                }
                            }
                        }
                    }
                } else if (catacombMeshSet != null && catacombMeshSet.brazierBuckets.isNotEmpty()) {
                    catacombMeshSet.chunkRangeForRadius(heroX, heroZ, scanRad, chunkBoundsScratch)
                    val minCx = chunkBoundsScratch[0]; val maxCx = chunkBoundsScratch[1]
                    val minCz = chunkBoundsScratch[2]; val maxCz = chunkBoundsScratch[3]
                    for (cz in minCz..maxCz) {
                        for (cx in minCx..maxCx) {
                            val bucket = catacombMeshSet.brazierBuckets[cz * catacombMeshSet.chunkCols + cx]
                            for (i in bucket.indices) {
                                val bi = bucket[i]
                                val b = braziers[bi]
                                if (!b.lit) continue
                                if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 2.8f)) continue
                                val dx = b.x - heroX
                                val dz = b.z - heroZ
                                val dSq = dx * dx + dz * dz
                                if (dSq > scanRadSq) continue
                                // Prefer torches with clear wall LOS so hidden neighbors don't steal light slots
                                val scoreDist = if (losOcclusionPenalty && catacombFloor != null && !hasFastCatacombTileLos(
                                        catacombFloor, heroX, heroZ,
                                        b.x + (if (b.isFreeStanding) 0f else b.wallNormalX * 0.36f),
                                        b.z + (if (b.isFreeStanding) 0f else b.wallNormalZ * 0.36f)
                                    )
                                ) {
                                    dSq + 10000f
                                } else {
                                    dSq
                                }
                                var insertAt = -1
                                for (k in 0 until budget) {
                                    if (scoreDist < desiredTorchDist[k]) {
                                        insertAt = k
                                        break
                                    }
                                }
                                if (insertAt >= 0) {
                                    for (k in budget - 1 downTo insertAt + 1) {
                                        desiredTorchDist[k] = desiredTorchDist[k - 1]
                                        desiredTorchIdx[k] = desiredTorchIdx[k - 1]
                                    }
                                    desiredTorchDist[insertAt] = scoreDist
                                    desiredTorchIdx[insertAt] = bi
                                }
                            }
                        }
                    }
                } else {
                    for (bi in braziers.indices) {
                        val b = braziers[bi]
                        if (!b.lit) continue
                        if (!PerfMath.isSphereInFrustum(frustumPlanes, b.x, b.mountY, b.z, 2.8f)) continue
                        val dx = b.x - heroX
                        val dz = b.z - heroZ
                        val dSq = dx * dx + dz * dz
                        var insertAt = -1
                        for (k in 0 until budget) {
                            if (dSq < desiredTorchDist[k]) {
                                insertAt = k
                                break
                            }
                        }
                        if (insertAt >= 0) {
                            for (k in budget - 1 downTo insertAt + 1) {
                                desiredTorchDist[k] = desiredTorchDist[k - 1]
                                desiredTorchIdx[k] = desiredTorchIdx[k - 1]
                            }
                            desiredTorchDist[insertAt] = dSq
                            desiredTorchIdx[insertAt] = bi
                        }
                    }
                }
            }

            // Smoothly ramp existing slots toward 1 if still desired, else down to 0
            var anyFading = false
            for (s in 0 until 7) {
                val idx = envSlotTorchIdx[s]
                if (idx < 0 || idx >= braziers.size || !braziers[idx].lit) {
                    envSlotTorchIdx[s] = -1
                    envSlotWeight[s] = 0f
                    continue
                }
                var stillWanted = false
                for (k in 0 until budget) {
                    if (desiredTorchIdx[k] == idx) {
                        stillWanted = true
                        break
                    }
                }
                if (stillWanted) {
                    val nw = (envSlotWeight[s] + fadeRate).coerceAtMost(1f)
                    envSlotWeight[s] = nw
                    if (nw < 0.999f) anyFading = true
                } else {
                    val nw = (envSlotWeight[s] - fadeRate).coerceAtLeast(0f)
                    envSlotWeight[s] = nw
                    if (nw <= 0.001f) {
                        envSlotTorchIdx[s] = -1
                    } else {
                        anyFading = true
                    }
                }
            }

            // Fill empty slots with newly desired torches
            for (k in 0 until budget) {
                val want = desiredTorchIdx[k]
                if (want < 0) continue
                var alreadyAssigned = false
                for (s in 0 until 7) {
                    if (envSlotTorchIdx[s] == want) {
                        alreadyAssigned = true
                        break
                    }
                }
                if (alreadyAssigned) continue
                var freeSlot = -1
                for (s in 0 until 7) {
                    if (envSlotTorchIdx[s] < 0) {
                        freeSlot = s
                        break
                    }
                }
                if (freeSlot >= 0) {
                    envSlotTorchIdx[freeSlot] = want
                    val nw = fadeRate.coerceAtMost(1f)
                    envSlotWeight[freeSlot] = nw
                    if (nw < 0.999f) anyFading = true
                }
            }
            torchSlotsFading = anyFading
        }

        // Compute fire flicker/sway/color ONCE for a single torch, then share across all active env slots
        SharedEnvTorchFire.computeFrame(time, sharedEnvFireState)
        val swayX = sharedEnvFireState.swayX
        val swayY = sharedEnvFireState.swayY
        val swayZ = sharedEnvFireState.swayZ
        val fireR = sharedEnvFireState.lightColR
        val fireG = sharedEnvFireState.lightColG
        val fireB = sharedEnvFireState.lightColB

        // Upload slots 1..7 into uniform arrays using the shared single-torch fire values
        for (s in 0 until 7) {
            val uIdx = (s + 1) * 3
            val ti = envSlotTorchIdx[s]
            val w = envSlotWeight[s]
            if (ti >= 0 && w > 0.005f) {
                val b = braziers[ti]
                lightPos[uIdx] = b.x + (if (b.isFreeStanding) 0f else b.wallNormalX * 0.36f) + swayX
                lightPos[uIdx + 1] = b.mountY + 0.22f + swayY
                lightPos[uIdx + 2] = b.z + (if (b.isFreeStanding) 0f else b.wallNormalZ * 0.36f) + swayZ
                lightCol[uIdx] = fireR * w
                lightCol[uIdx + 1] = fireG * w
                lightCol[uIdx + 2] = fireB * w
                lightRad[s + 1] = envRadM
            } else {
                lightRad[s + 1] = 0f
            }
        }
    }

    private fun drawLevel1DebugOverlays(
        l1: com.example.game.Level1Data,
        floor: com.example.game.DungeonFloor,
        heroX: Float,
        heroY: Float,
        heroZ: Float,
        dbg: Level1RuntimeDebugState
    ) {
        val cs = LEVEL1_CONFIG.cellSizeMeters
        if (dbg.showSectorGrid) {
            val secSizeM = l1.sectorSize * cs
            val gapM = l1.sectorGapCells * cs
            val stride = secSizeM + gapM
            val sectorOriginX = l1.sectorOriginXCells * cs
            val sectorOriginY = l1.sectorOriginYCells * cs
            val sectorsEndX = sectorOriginX + l1.sectorCols * secSizeM + (l1.sectorCols - 1).coerceAtLeast(0) * gapM
            val sectorsEndZ = sectorOriginY + l1.sectorRows * secSizeM + (l1.sectorRows - 1).coerceAtLeast(0) * gapM
            val worldW = l1.gridWidth * cs
            val worldH = l1.gridHeight * cs
            val baseOverlayY = floor.terrainHeightAtSim(heroX.coerceIn(0f, worldW), heroZ.coerceIn(0f, worldH)) + 0.07f

            // 1. Outer 2-cell margins (Left, Right, Top) in muted violet
            drawDebugRect(0f, 0f, sectorOriginX, sectorsEndZ, baseOverlayY, 0.12f, 0.70f, 0.42f, 0.94f, 0.65f)
            drawDebugRect(sectorsEndX, 0f, worldW, sectorsEndZ, baseOverlayY, 0.12f, 0.70f, 0.42f, 0.94f, 0.65f)
            drawDebugRect(0f, 0f, worldW, sectorOriginY, baseOverlayY, 0.12f, 0.70f, 0.42f, 0.94f, 0.65f)

            // 2. Bottom 8-cell damper zone in emerald/teal
            drawDebugRect(0f, sectorsEndZ, worldW, worldH, baseOverlayY + 0.01f, 0.16f, 0.24f, 0.90f, 0.62f, 0.78f)
            drawDebugLine(0f, baseOverlayY + 0.01f, sectorsEndZ, worldW, baseOverlayY + 0.01f, worldH, 0.09f, 0.24f, 0.90f, 0.62f, 0.45f)

            // 3. Inter-sector 2-cell road gaps in warm amber
            for (sc in 0 until l1.sectorCols - 1) {
                val gx0 = sectorOriginX + sc * stride + secSizeM
                val gx1 = gx0 + gapM
                drawDebugRect(gx0, sectorOriginY, gx1, sectorsEndZ, baseOverlayY + 0.01f, 0.10f, 0.98f, 0.72f, 0.22f, 0.62f)
            }
            for (sr in 0 until l1.sectorRows - 1) {
                val gz0 = sectorOriginY + sr * stride + secSizeM
                val gz1 = gz0 + gapM
                drawDebugRect(sectorOriginX, gz0, sectorsEndX, gz1, baseOverlayY + 0.01f, 0.10f, 0.98f, 0.72f, 0.22f, 0.62f)
            }

            // 4. Individual 14x14 sector bounds (cyan) + type letters (G, T, E, C, H, M)
            for (sr in 0 until l1.sectorRows) {
                val z0 = sectorOriginY + sr * stride
                val z1 = z0 + secSizeM
                for (sc in 0 until l1.sectorCols) {
                    val x0 = sectorOriginX + sc * stride
                    val x1 = x0 + secSizeM
                    val cx = (x0 + x1) * 0.5f
                    val cz = (z0 + z1) * 0.5f
                    val y = floor.terrainHeightAtSim(cx, cz) + 0.09f
                    drawDebugRect(x0, z0, x1, z1, y, 0.11f, 0.24f, 0.88f, 0.96f, 0.68f)

                    val sIdx = sr * l1.sectorCols + sc
                    val isMerged = sIdx in l1.mergedGraveSectorIndices
                    val kind = l1.sectorKinds.getOrNull(sIdx)
                    val letter = when {
                        isMerged -> 'M'
                        kind == SectorKind.GRAVES -> 'G'
                        kind == SectorKind.TREES -> 'T'
                        kind == SectorKind.CRYPT -> 'C'
                        kind == SectorKind.STOREHOUSE -> 'H'
                        else -> 'E'
                    }
                    val lr: Float; val lg: Float; val lb: Float
                    when (letter) {
                        'M' -> { lr = 1.00f; lg = 0.78f; lb = 0.22f }
                        'G' -> { lr = 0.92f; lg = 0.92f; lb = 0.96f }
                        'T' -> { lr = 0.36f; lg = 0.94f; lb = 0.44f }
                        'C' -> { lr = 0.98f; lg = 0.34f; lb = 0.28f }
                        'H' -> { lr = 0.98f; lg = 0.62f; lb = 0.22f }
                        else -> { lr = 0.62f; lg = 0.68f; lb = 0.74f }
                    }
                    drawDebugGlyph(letter, cx, y + 0.02f, cz, size = 2.0f, lineW = 0.24f, lr, lg, lb, 0.90f)
                }
            }

            // Highlight merged grave blocks (30x14 / 14x30) in bright gold
            for (gb in l1.graveBlocks) {
                if (gb.fenceMode == FenceMode.IRON) {
                    val gx0 = gb.cellX * cs
                    val gz0 = gb.cellY * cs
                    val gx1 = (gb.cellX + gb.widthCells) * cs
                    val gz1 = (gb.cellY + gb.heightCells) * cs
                    val gy = floor.terrainHeightAtSim((gx0 + gx1) * 0.5f, (gz0 + gz1) * 0.5f) + 0.11f
                    drawDebugRect(gx0, gz0, gx1, gz1, gy, 0.16f, 1.00f, 0.80f, 0.20f, 0.85f)
                }
            }
        }
        if (dbg.showCollisions) {
            val cull = 28f
            val degToRad = PI.toFloat() / 180f
            for (o in floor.obstacles) {
                if (!o.alive || hypot(o.x - heroX, o.z - heroZ) > cull) continue
                val y = floor.terrainHeightAtSim(o.x, o.z) + 0.09f
                val isFence = (o.kind == ObstacleKind.WOOD_FENCE || o.kind == ObstacleKind.IRON_FENCE) && o.gridX >= 0
                if (isFence) {
                    val postSize = o.fencePostHalf() * 2f
                    val railThick = o.fenceCollisionHalfThickness() * 2f
                    drawDebugBox(o.x, y, o.z, 0f, postSize, postSize, 0.98f, 0.28f, 0.24f, 0.85f)
                    if ((o.fenceMask and ObstacleSim.FENCE_N) != 0) drawDebugLine(o.x, y, o.z, o.x, y, o.z - o.cellHalfLen, railThick, 0.98f, 0.28f, 0.24f, 0.82f)
                    if ((o.fenceMask and ObstacleSim.FENCE_S) != 0) drawDebugLine(o.x, y, o.z, o.x, y, o.z + o.cellHalfLen, railThick, 0.98f, 0.28f, 0.24f, 0.82f)
                    if ((o.fenceMask and ObstacleSim.FENCE_W) != 0) drawDebugLine(o.x, y, o.z, o.x - o.cellHalfLen, y, o.z, railThick, 0.98f, 0.28f, 0.24f, 0.82f)
                    if ((o.fenceMask and ObstacleSim.FENCE_E) != 0) drawDebugLine(o.x, y, o.z, o.x + o.cellHalfLen, y, o.z, railThick, 0.98f, 0.28f, 0.24f, 0.82f)
                } else if (o.kind == ObstacleKind.TREE_TRUNK) {
                    drawRing(o.x, y, o.z, o.halfW, 0.96f, 0.82f, 0.24f, 0.85f)
                } else if (o.subBoxes.isNotEmpty()) {
                    val isGrave = o.kind == ObstacleKind.GRAVE_STONE
                    val r = if (isGrave) 0.30f else 0.96f
                    val g = if (isGrave) 0.96f else 0.42f
                    val b = if (isGrave) 0.44f else 0.28f
                    val cy = cos(o.rotY)
                    val sy = sin(o.rotY)
                    for (sb in o.subBoxes) {
                        val wx = o.x + sb.offsetX * cy + sb.offsetY * sy
                        val wz = o.z - sb.offsetX * sy + sb.offsetY * cy
                        drawDebugBoxOutline(wx, y, wz, o.rotY, sb.halfW, sb.halfL, 0.045f, r, g, b, 0.88f)
                    }
                } else {
                    val isGrave = o.kind == ObstacleKind.GRAVE_STONE
                    val r = if (isGrave) 0.30f else 0.96f
                    val g = if (isGrave) 0.96f else 0.42f
                    val b = if (isGrave) 0.44f else 0.28f
                    drawDebugBoxOutline(o.x, y, o.z, o.rotY, o.halfW, o.halfD, 0.045f, r, g, b, 0.85f)
                }
            }
            for (b in floor.braziers) {
                if (!b.isFreeStanding || hypot(b.x - heroX, b.z - heroZ) > cull) continue
                val y = floor.terrainHeightAtSim(b.x, b.z) + 0.09f
                drawRing(b.x, y, b.z, LEVEL1_CONFIG.standingTorchRadius, 1.0f, 0.68f, 0.18f, 0.88f)
            }
            for (p in floor.props) {
                if (!p.alive || hypot(p.x - heroX, p.z - heroZ) > cull) continue
                val y = floor.terrainHeightAtSim(p.x, p.z) + 0.09f
                drawDebugBoxOutline(
                    p.x, y, p.z, p.rotY * degToRad,
                    LEVEL1_CONFIG.crateHalfSize, LEVEL1_CONFIG.crateHalfSize,
                    0.045f, 0.96f, 0.56f, 0.18f, 0.85f
                )
            }
            for (c in floor.chests) {
                if (hypot(c.x - heroX, c.z - heroZ) > cull) continue
                val y = floor.terrainHeightAtSim(c.x, c.z) + 0.09f
                drawDebugBoxOutline(
                    c.x, y, c.z, c.yaw,
                    LEVEL1_CONFIG.chestHalfWidth, LEVEL1_CONFIG.chestHalfDepth,
                    0.045f, 0.98f, 0.82f, 0.22f, 0.88f
                )
            }
        }
        if (dbg.showAutoAimRadius) {
            val aimR = simulation.currentAutoAimRadiusMeters()
            drawRing(heroX, heroY + 0.08f, heroZ, aimR, 0.34f, 0.96f, 0.58f, 0.78f)
        }
    }

    private fun drawDebugLine(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, width: Float, r: Float, g: Float, b: Float, a: Float) {
        val dx = x1 - x0
        val dz = z1 - z0
        val len = hypot(dx, dz)
        if (len < 0.01f) return
        val yaw = atan2(dx, dz)
        drawGroundSprite((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, (z0 + z1) * 0.5f, width, len, yaw, textures.white, r, g, b, a)
    }

    private fun drawDebugRect(minX: Float, minZ: Float, maxX: Float, maxZ: Float, y: Float, w: Float, r: Float, g: Float, b: Float, a: Float) {
        drawDebugLine(minX, y, minZ, maxX, y, minZ, w, r, g, b, a)
        drawDebugLine(maxX, y, minZ, maxX, y, maxZ, w, r, g, b, a)
        drawDebugLine(maxX, y, maxZ, minX, y, maxZ, w, r, g, b, a)
        drawDebugLine(minX, y, maxZ, minX, y, minZ, w, r, g, b, a)
    }

    private fun drawDebugGlyphSeg(
        cx: Float, y: Float, cz: Float,
        rx: Float, rz: Float, ux: Float, uz: Float,
        size: Float, lineW: Float, r: Float, g: Float, b: Float, a: Float,
        nx0: Float, ny0: Float, nx1: Float, ny1: Float
    ) {
        val wx0 = cx + (nx0 * rx + ny0 * ux) * size
        val wz0 = cz + (nx0 * rz + ny0 * uz) * size
        val wx1 = cx + (nx1 * rx + ny1 * ux) * size
        val wz1 = cz + (nx1 * rz + ny1 * uz) * size
        drawDebugLine(wx0, y, wz0, wx1, y, wz1, lineW, r, g, b, a)
    }

    private fun drawDebugGlyph(ch: Char, cx: Float, y: Float, cz: Float, size: Float, lineW: Float, r: Float, g: Float, b: Float, a: Float) {
        // Screen-aligned basis on ground plane matching isometric camera eye (+1, +1)
        val rx = 0.70710677f
        val rz = -0.70710677f
        val ux = -0.70710677f
        val uz = -0.70710677f
        when (ch) {
            'G' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.65f, 1f, -0.65f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.65f, 1f, -0.65f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.65f, -1f, 0.65f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.65f, -1f, 0.65f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.65f, 0f, 0.05f, 0f)
            }
            'T' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.80f, 1f, 0.80f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0f, 1f, 0f, -1f)
            }
            'E' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.60f, 1f, -0.60f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.60f, 1f, 0.65f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.60f, 0f, 0.45f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.60f, -1f, 0.65f, -1f)
            }
            'C' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.65f, 1f, -0.60f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.60f, 1f, -0.60f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.60f, -1f, 0.65f, -1f)
            }
            'H' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.65f, 1f, -0.65f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.65f, 1f, 0.65f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.65f, 0f, 0.65f, 0f)
            }
            'M' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.80f, -1f, -0.80f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.80f, 1f, 0f, -0.15f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0f, -0.15f, 0.80f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.80f, 1f, 0.80f, -1f)
            }
            '.' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.15f, -0.95f, 0.15f, -0.95f)
            }
            '0' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, 0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, 0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, -1f, -0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, -1f, -0.55f, 1f)
            }
            '1' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0f, 1f, 0f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.30f, 0.55f, 0f, 1f)
            }
            '2' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, 0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, 0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 0f, -0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 0f, -0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, -1f, 0.55f, -1f)
            }
            '3' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, 0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, 0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.35f, 0f, 0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, -1f, 0.55f, -1f)
            }
            '4' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, -0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 0f, 0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, 0.55f, -1f)
            }
            '5' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, -0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, -0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 0f, 0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 0f, 0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, -1f, 0.55f, -1f)
            }
            '6' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, -0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, -0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 0f, 0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 0f, 0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, -1f, 0.55f, -1f)
            }
            '7' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, 0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, 0.55f, -1f)
            }
            '8' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, 0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, 0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, -1f, -0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, -1f, -0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 0f, 0.55f, 0f)
            }
            '9' -> {
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, 0.55f, 1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, 0.55f, 1f, 0.55f, -1f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 1f, -0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, 0f, 0.55f, 0f)
                drawDebugGlyphSeg(cx, y, cz, rx, rz, ux, uz, size, lineW, r, g, b, a, -0.55f, -1f, 0.55f, -1f)
            }
        }
    }

    private fun drawDebugBox(cx: Float, y: Float, cz: Float, yaw: Float, sx: Float, sz: Float, r: Float, g: Float, b: Float, a: Float) {
        drawGroundSprite(cx, y, cz, sx, sz, yaw, textures.white, r, g, b, a)
    }

    private fun drawDebugBoxOutline(cx: Float, y: Float, cz: Float, yaw: Float, halfW: Float, halfD: Float, w: Float, r: Float, g: Float, b: Float, a: Float) {
        val cy = cos(yaw)
        val sy = sin(yaw)
        val p0x = cx + (-halfW) * cy + (-halfD) * sy
        val p0z = cz - (-halfW) * sy + (-halfD) * cy
        val p1x = cx + halfW * cy + (-halfD) * sy
        val p1z = cz - halfW * sy + (-halfD) * cy
        val p2x = cx + halfW * cy + halfD * sy
        val p2z = cz - halfW * sy + halfD * cy
        val p3x = cx + (-halfW) * cy + halfD * sy
        val p3z = cz - (-halfW) * sy + halfD * cy
        drawDebugLine(p0x, y, p0z, p1x, y, p1z, w, r, g, b, a)
        drawDebugLine(p1x, y, p1z, p2x, y, p2z, w, r, g, b, a)
        drawDebugLine(p2x, y, p2z, p3x, y, p3z, w, r, g, b, a)
        drawDebugLine(p3x, y, p3z, p0x, y, p0z, w, r, g, b, a)
    }

    private fun drawHero(
        pose: HeroPose,
        dt: Float,
        groundY: Float = 0f,
        renderX: Float = simulation.hero.x,
        renderZ: Float = simulation.hero.z,
        renderYaw: Float = simulation.hero.yaw
    ) {
        val useSkinned = level1DebugState.perfHeroSkinned
        if (useSkinned) {
            GLES30.glUseProgram(skinnedLit.programId)
            skinnedLit.invalidateMaterialCache()
            try {
                heroRenderer.draw(
                    lit, vpMatrix, textures, simulation, pose, groundY, renderX, renderZ, renderYaw,
                    skinnedLit = skinnedLit, skinnedCache = heroSkinnedCache, useSkinned = true
                )
            } finally {
                GLES30.glUseProgram(lit.programId)
                lit.invalidateMaterialCache()
            }
        } else {
            heroRenderer.draw(lit, vpMatrix, textures, simulation, pose, groundY, renderX, renderZ, renderYaw)
        }
        if (heroRenderer.hasTorchTip) {
            if (heroAnimator.clampTorchTip(
                    floor = simulation.floor,
                    heroX = renderX,
                    heroY = groundY,
                    heroZ = renderZ,
                    tipX = heroRenderer.torchTipX,
                    tipY = heroRenderer.torchTipY,
                    tipZ = heroRenderer.torchTipZ,
                    dt = dt,
                    outTip3 = torchTipClampOut
                )
            ) {
                heroRenderer.overrideTorchTip(torchTipClampOut[0], torchTipClampOut[1], torchTipClampOut[2])
            }
        } else {
            heroAnimator.resetTorchWallClearance()
        }
        weaponTrailRenderer.update(
            pose = pose,
            heroRenderer = heroRenderer,
            heroX = renderX,
            heroZ = renderZ,
            dtRaw = dt,
            generationId = simulation.floor.generationId
        )
    }

    private fun drawObstaclePartBox(
        o: ObstacleSim, cy: Float, sy: Float,
        breaking: Boolean, bt: Float, shakeX: Float, shakeZ: Float,
        scaleFade: Float, dropY: Float, spreadMul: Float,
        ox: Float, oy: Float, oz: Float, sx: Float, syDim: Float, sz: Float,
        texId: Int, r: Float, g: Float, b: Float, spec: Float,
        extraYaw: Float = 0f, pitchDeg: Float = 0f, rollDeg: Float = 0f
    ) {
        val lox = ox * spreadMul
        val loz = oz * spreadMul
        val wx = o.x + shakeX + lox * cy + loz * sy
        val wz = o.z + shakeZ - lox * sy + loz * cy
        val wy = (oy * scaleFade - dropY).coerceAtLeast(0.03f)
        val bPitch = if (breaking) pitchDeg + (if (oz >= 0f) 1f else -1f) * bt * 58f else pitchDeg
        val bRoll = if (breaking) rollDeg + (if (ox >= 0f) -1f else 1f) * bt * 48f else rollDeg
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, wx, wy, wz)
        val yDeg = (o.rotY + extraYaw) * (180f / PI.toFloat())
        if (yDeg != 0f) Matrix.rotateM(modelMatrix, 0, yDeg, 0f, 1f, 0f)
        if (bPitch != 0f) Matrix.rotateM(modelMatrix, 0, bPitch, 1f, 0f, 0f)
        if (bRoll != 0f) Matrix.rotateM(modelMatrix, 0, bRoll, 0f, 0f, 1f)
        Matrix.scaleM(modelMatrix, 0, sx * scaleFade, syDim * scaleFade, sz * scaleFade)
        lit.draw(cube, modelMatrix, activeVp, texId, r, g, b, spec, if (o.hitShake > 0.08f && !breaking) 0.18f else 0f)
    }

    private fun drawObstacle(o: ObstacleSim, time: Float) {
        if (!o.alive && o.breakAnim >= 1f) {
            if (o.isDestructible) envRenderer.drawObstacleDebris(lit, activeVp, o)
            return
        }
        val breaking = !o.alive
        val bt = if (breaking) o.breakAnim.coerceIn(0f, 1f) else 0f
        val shakeX = if (o.hitShake > 0f && !breaking) sin(time * 68f + o.id) * 0.045f * (o.hitShake / 0.16f) else 0f
        val shakeZ = if (o.hitShake > 0f && !breaking) cos(time * 54f + o.id) * 0.032f * (o.hitShake / 0.16f) else 0f
        val scaleFade = if (breaking) (1f - bt * 0.72f).coerceAtLeast(0.18f) else 1f
        val dropY = if (breaking) bt * bt * 0.42f else 0f
        val spreadMul = if (breaking) 1f + bt * 0.95f else 1f
        val cy = cos(o.rotY)
        val sy = sin(o.rotY)

        val w = o.halfW * 2f
        val d = o.halfD * 2f
        when (o.kind) {
            ObstacleKind.RUBBLE -> {
                drawObstaclePartBox(o, cy, sy, breaking, bt, shakeX, shakeZ, scaleFade, dropY, spreadMul, 0f, 0.11f, 0f, w * 0.96f, 0.22f, d * 0.96f, textures.stoneFloor, 0.46f, 0.43f, 0.40f, 0.04f)
                drawObstaclePartBox(o, cy, sy, breaking, bt, shakeX, shakeZ, scaleFade, dropY, spreadMul, -w * 0.22f, 0.24f, -d * 0.10f, w * 0.46f, 0.30f, d * 0.54f, textures.stoneWall, 0.62f, 0.58f, 0.54f, 0.06f, 0.25f, 8f, -11f)
                drawObstaclePartBox(o, cy, sy, breaking, bt, shakeX, shakeZ, scaleFade, dropY, spreadMul, w * 0.20f, 0.22f, d * 0.12f, w * 0.42f, 0.26f, d * 0.48f, textures.stoneWall, 0.54f, 0.50f, 0.46f, 0.05f, -0.35f, -10f, 12f)
                drawObstaclePartBox(o, cy, sy, breaking, bt, shakeX, shakeZ, scaleFade, dropY, spreadMul, 0.02f, 0.38f, -0.02f, w * 0.34f, 0.22f, d * 0.38f, textures.stoneWall, 0.70f, 0.66f, 0.60f, 0.08f, 0.52f, 14f, 9f)
                drawObstaclePartBox(o, cy, sy, breaking, bt, shakeX, shakeZ, scaleFade, dropY, spreadMul, -w * 0.14f, 0.14f, d * 0.30f, w * 0.24f, 0.16f, d * 0.26f, textures.stoneFloor, 0.50f, 0.46f, 0.44f, 0.04f, 0.9f, -6f, 5f)
            }
            else -> envRenderer.drawLevel1Obstacle(lit, activeVp, o, simulation.floor.terrainHeightAtSim(o.x, o.z), time)
        }
    }

    private fun drawStaticLit(mesh: GlMesh, texId: Int, r: Float, g: Float, b: Float, spec: Float) {
        lit.draw(mesh, identityMatrix, activeVp, texId, r, g, b, spec, 0f)
    }

    private fun drawBox(
        x: Float, y: Float, z: Float, yawRad: Float,
        sx: Float, sy: Float, sz: Float,
        texId: Int, r: Float, g: Float, b: Float,
        spec: Float, hitFlash: Float = 0f
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        if (yawRad != 0f) Matrix.rotateM(modelMatrix, 0, yawRad * (180f / PI.toFloat()), 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        lit.draw(cube, modelMatrix, activeVp, texId, r, g, b, spec, hitFlash)
    }

    private fun drawCylinder(
        x: Float, y: Float, z: Float, diam: Float, height: Float,
        texId: Int, r: Float, g: Float, b: Float, spec: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.scaleM(modelMatrix, 0, diam, height, diam)
        lit.draw(cylinder, modelMatrix, activeVp, texId, r, g, b, spec, 0f)
    }

    private fun drawUnlitMesh(mesh: GlMesh) {
        if (mesh.vertexCount == 0) return
        mesh.drawUnlit(unlit)
        perfProfiler.recordCurrentStageDraw(1, mesh.vertexCount / 3)
    }

    private fun drawGroundSprite(
        x: Float, y: Float, z: Float, sx: Float, sz: Float, yawRad: Float,
        texId: Int, r: Float, g: Float, b: Float, a: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        if (yawRad != 0f) Matrix.rotateM(modelMatrix, 0, yawRad * (180f / PI.toFloat()), 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, 1f, sz)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
        if (unlit.lastCutMode > 0) {
            GLES30.glUniformMatrix4fv(unlit.uModel, 1, false, modelMatrix, 0)
        }
        GLES30.glUniform4f(unlit.uColor, r, g, b, a)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        drawUnlitMesh(groundQuad)
    }

    private fun drawVerticalSprite(
        x: Float, y: Float, z: Float, sx: Float, sy: Float, yawRad: Float,
        texId: Int, r: Float, g: Float, b: Float, a: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.rotateM(modelMatrix, 0, yawRad * (180f / PI.toFloat()), 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, 1f)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(unlit.uColor, r, g, b, a)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        drawUnlitMesh(verticalQuad)
    }

    private fun drawRing(x: Float, y: Float, z: Float, radius: Float, r: Float, g: Float, b: Float, a: Float) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.scaleM(modelMatrix, 0, radius, 1f, radius)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(unlit.uColor, r, g, b, a)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.white)
        drawUnlitMesh(fullRing)
    }

    private fun drawLightningEvent(floor: DungeonFloor, camBillboardYaw: Float, time: Float) {
        val rad = simulation.lightningRadiusM
        if (simulation.lightningActive) {
            val lx = simulation.lightningX
            val lz = simulation.lightningZ
            val ly = floor.terrainHeightAtSim(lx, lz)
            val warnTotal = LEVEL1_CONFIG.lightningWarningSec.coerceAtLeast(0.1f)
            val progress = (1f - (simulation.lightningWarningRemaining / warnTotal)).coerceIn(0f, 1f)
            val pulse = 0.62f + sin(time * (14f + progress * 22f)) * 0.28f
            // Outer danger boundary (fixed 4-block radius)
            drawRing(lx, ly + 0.08f, lz, rad, 0.70f, 0.90f, 1.0f, (0.65f + progress * 0.35f) * pulse)
            // Expanding inner charge ring showing imminent strike timing
            drawRing(lx, ly + 0.09f, lz, (rad * progress).coerceAtLeast(0.18f), 1.0f, 0.98f, 0.85f, 0.70f * pulse)
            // Glowing ionized ground field
            drawGroundSprite(lx, ly + 0.055f, lz, rad * 2.0f, rad * 2.0f, 0f, textures.radialGlow, 0.45f, 0.78f, 1.0f, 0.16f + progress * 0.30f)
            drawGroundSprite(lx, ly + 0.065f, lz, rad * (0.4f + progress * 1.4f), rad * (0.4f + progress * 1.4f), 0f, textures.radialGlow, 0.90f, 0.96f, 1.0f, 0.10f + progress * 0.22f)
        }
        val flash = simulation.lightningFlashTimer
        if (flash > 0f) {
            val bx = simulation.lightningBoltX
            val bz = simulation.lightningBoltZ
            val by = floor.terrainHeightAtSim(bx, bz)
            val alpha = (flash / 0.55f).coerceIn(0f, 1f)
            val boltAlpha = (alpha * 1.3f).coerceIn(0f, 1f)
            // Ground blast flash
            drawGroundSprite(bx, by + 0.10f, bz, rad * 2.4f, rad * 2.4f, 0f, textures.radialGlow, 0.78f, 0.94f, 1.0f, alpha * 0.88f)
            drawRing(bx, by + 0.11f, bz, rad * (0.9f + (1f - alpha) * 0.25f), 0.95f, 0.98f, 1.0f, alpha * 0.95f)
            // Jagged multi-segment vertical lightning bolt from sky
            val segs = 7
            val segH = 2.0f
            for (si in 0 until segs) {
                val jitterX = if (si == 0) 0f else sin(si * 3.7f + flash * 41f) * 0.48f
                val jitterZ = if (si == 0) 0f else cos(si * 2.9f + flash * 37f) * 0.32f
                val w = (0.42f + (1f - si / segs.toFloat()) * 0.25f) * (0.7f + alpha * 0.6f)
                drawVerticalSprite(
                    bx + jitterX, by + si * segH + segH * 0.5f, bz + jitterZ,
                    w, segH * 1.18f, camBillboardYaw, textures.radialGlow,
                    0.82f, 0.95f, 1.0f, boltAlpha
                )
                drawVerticalSprite(
                    bx + jitterX, by + si * segH + segH * 0.5f, bz + jitterZ,
                    w * 0.42f, segH * 1.15f, camBillboardYaw, textures.radialGlow,
                    1.0f, 1.0f, 1.0f, boltAlpha
                )
            }
        }
    }

    private fun drawTrajectoryDebug(floor: DungeonFloor, heroX: Float, heroY: Float, heroZ: Float) {
        if (!simulation.motionMatchingEnabled || !level1DebugState.mmShowTrajectoryDebug) return
        val q = simulation.trajectoryPredictor.query
        for (i in 0 until q.pastCount.coerceAtMost(6)) {
            val px = q.worldPastX[i]
            val pz = q.worldPastZ[i]
            val py = q.worldPastY[i] + 0.028f
            drawGroundSprite(px, py, pz, 0.14f, 0.14f, 0f, textures.radialGlow, 0.42f, 0.65f, 0.92f, 0.22f + i * 0.05f)
        }
        val pivot = q.pivotScore > 0.35f
        val stairsAhead = q.upcomingOnStairs
        for (i in 0 until 6) {
            val fx = q.worldFutureX[i]
            val fz = q.worldFutureZ[i]
            val fy = q.worldFutureY[i] + 0.036f
            val blocked = q.worldFutureBlocked[i]
            val r = when {
                blocked -> 0.96f
                pivot -> 0.98f
                stairsAhead -> 0.32f
                else -> 0.34f + i * 0.08f
            }
            val g = when {
                blocked -> 0.25f
                pivot -> 0.52f + i * 0.04f
                stairsAhead -> 0.84f
                else -> 0.90f - i * 0.04f
            }
            val b = when {
                blocked -> 0.22f
                pivot -> 0.22f
                stairsAhead -> 0.98f
                else -> 0.46f + i * 0.05f
            }
            val rad = if (blocked) 0.095f else (0.085f - i * 0.005f)
            drawRing(fx, fy, fz, rad, r, g, b, (0.88f - i * 0.08f).coerceAtLeast(0.35f))
            drawGroundSprite(fx, fy - 0.004f, fz, rad * 2.2f, rad * 2.2f, 0f, textures.radialGlow, r, g, b, if (blocked) 0.52f else 0.38f)
        }
        val fl = heroAnimator.activeFootLock
        if (fl.leftLocked) {
            drawRing(fl.leftWorldX, fl.leftWorldY + 0.032f, fl.leftWorldZ, 0.11f, 0.32f, 0.95f, 0.58f, 0.88f)
        }
        if (fl.rightLocked) {
            drawRing(fl.rightWorldX, fl.rightWorldY + 0.032f, fl.rightWorldZ, 0.11f, 0.95f, 0.82f, 0.30f, 0.88f)
        }
        // Keep compiler happy when floor/hero anchor params remain available for debug overlay
        if (floor.width < 0 && heroY < -999f && heroX < -999f && heroZ < -999f) return
    }

    private fun drawPackAndGroupDebug(floor: DungeonFloor, heroX: Float, heroY: Float, heroZ: Float) {
        if (!level1DebugState.showPackDebug) return
        val actR = simulation.groupActivateRadiusM
        val deactR = simulation.groupDeactivateRadiusM
        val leashR = simulation.groupLeashRadiusM
        val ringR = simulation.packRingRadiusM

        // Hero activation / deactivation radii
        drawRing(heroX, heroY + 0.04f, heroZ, actR, 0.25f, 0.85f, 0.95f, 0.35f)
        drawRing(heroX, heroY + 0.03f, heroZ, deactR, 0.45f, 0.58f, 0.82f, 0.20f)

        // Group home markers & leash radii
        val groups = floor.groupSpawns
        for (gi in groups.indices) {
            val g = groups[gi]
            val dx = g.homeX - heroX
            val dz = g.homeZ - heroZ
            if (dx * dx + dz * dz > 58f * 58f && !g.active) continue
            val gy = floor.terrainHeightAtSim(g.homeX, g.homeZ) + 0.05f
            if (g.active) {
                val lr = if (g.leashOutTimer > 0f) 0.98f else 0.42f
                val lg = if (g.leashOutTimer > 0f) 0.58f else 0.72f
                val lb = if (g.leashOutTimer > 0f) 0.18f else 0.95f
                drawRing(g.homeX, gy, g.homeZ, leashR, lr, lg, lb, 0.28f)
                drawRing(g.homeX, gy + 0.01f, g.homeZ, 0.55f, 0.32f, 0.92f, 0.48f, 0.75f)
            } else if (g.aliveCount() > 0) {
                drawRing(g.homeX, gy, g.homeZ, 0.55f, 0.58f, 0.62f, 0.68f, 0.45f)
            }
        }

        // Wolf packs: ring, slots, role colors & attack tokens
        for (brain in simulation.packBrains.values) {
            val rcx = brain.ringCenterX
            val rcz = brain.ringCenterZ
            val rcy = floor.terrainHeightAtSim(rcx, rcz) + 0.055f
            val (rr, rg, rb) = when (brain.state) {
                PackState.REST -> Triple(0.55f, 0.58f, 0.62f)
                PackState.ALERT -> Triple(0.98f, 0.72f, 0.20f)
                PackState.SURROUND -> Triple(0.30f, 0.85f, 0.90f)
                PackState.ATTACK -> Triple(0.95f, 0.28f, 0.22f)
                PackState.RETURN -> Triple(0.48f, 0.62f, 0.92f)
            }
            if (brain.state != PackState.REST) {
                drawRing(rcx, rcy, rcz, ringR, rr, rg, rb, 0.62f)
            }
            // Assigned slots on the ring
            for (si in 0 until brain.slotCount) {
                val sx = brain.slotXAt(si)
                val sz = brain.slotZAt(si)
                val sy = floor.terrainHeightAtSim(sx, sz) + 0.06f
                drawRing(sx, sy, sz, 0.24f, rr, rg, rb, 0.72f)
                drawGroundSprite(sx, sy - 0.005f, sz, 0.38f, 0.38f, 0f, textures.radialGlow, rr, rg, rb, 0.28f)
            }
            // Individual wolf role rings + double ring for active attack tokens
            for (mi in brain.members.indices) {
                val m = brain.members[mi]
                if (m.hp <= 0f) continue
                val my = floor.terrainHeightAtSim(m.x, m.z) + 0.065f
                val (wr, wg, wb) = when (m.wolfRole) {
                    WolfRole.ATTACKER -> Triple(1.00f, 0.22f, 0.18f)
                    WolfRole.RING -> if (m.wolfAtSlot) Triple(0.28f, 0.95f, 0.45f) else Triple(0.26f, 0.80f, 0.88f)
                    WolfRole.NONE -> when {
                        brain.state == PackState.ALERT -> Triple(0.98f, 0.72f, 0.20f)
                        m.wolfReturningHome -> Triple(0.48f, 0.62f, 0.92f)
                        else -> Triple(0.62f, 0.65f, 0.70f)
                    }
                }
                drawRing(m.x, my, m.z, 0.48f, wr, wg, wb, 0.90f)
                if (m.hasAttackToken) {
                    drawRing(m.x, my + 0.02f, m.z, 0.68f, 1.00f, 0.88f, 0.22f, 0.95f)
                    drawGroundSprite(m.x, my - 0.01f, m.z, 1.05f, 1.05f, 0f, textures.radialGlow, 1.0f, 0.28f, 0.20f, 0.35f)
                }
            }
        }
    }

    private fun drawSector(
        mesh: GlMesh,
        x: Float, y: Float, z: Float,
        radius: Float, yawRad: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.rotateM(modelMatrix, 0, yawRad * (180f / PI.toFloat()), 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, radius, 1f, radius)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(unlit.uColor, r, g, b, a)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.white)
        drawUnlitMesh(mesh)
    }

    private fun drawSoftParticles(camBillboardYaw: Float, isLevel1: Boolean = false) {
        val floor = simulation.floor
        val particles = simulation.particles
        for (pti in particles.indices) {
            val pt = particles[pti]
            if (pt.kind != ParticleKind.DUST && pt.kind != ParticleKind.SMOKE && pt.kind != ParticleKind.MIST) continue
            val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
            val env = if (frac > 0.80f) (1f - frac) / 0.20f else frac / 0.80f
            val alpha = (pt.alpha * env).coerceIn(0f, 0.72f)
            if (alpha <= 0.01f) continue
            val s = pt.size * (1f + (1f - frac) * pt.growRate)
            val groundOffset = if (isLevel1) floor.terrainHeightAtSim(pt.x, pt.z) else 0f
            drawVerticalSprite(pt.x, (pt.y + groundOffset - s * 0.42f).coerceAtLeast(groundOffset + 0.01f), pt.z, s, s * 0.88f, camBillboardYaw, textures.smokePuff, pt.r, pt.g, pt.b, alpha)
        }
    }

    private fun drawSparkStreak(pt: ParticleSim, groundOffset: Float = 0f) {
        val frac = (pt.life / pt.maxLife).coerceIn(0f, 1f)
        val horiz = hypot(pt.vx, pt.vz)
        val speed = hypot(horiz, pt.vy)
        val yawDeg = atan2(pt.vx, pt.vz) * (180f / PI.toFloat())
        val pitchDeg = if (speed > 0.1f) -atan2(pt.vy, horiz) * (180f / PI.toFloat()) else 0f
        val len = pt.size * (2.6f + speed * 0.55f).coerceAtMost(8.5f) * (0.4f + frac * 0.6f)
        val thick = pt.size * (0.55f + frac * 0.45f)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, pt.x, pt.y + groundOffset, pt.z)
        Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, pitchDeg, 1f, 0f, 0f)
        Matrix.scaleM(modelMatrix, 0, thick, thick, len)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(unlit.uColor, pt.r, pt.g, pt.b, (pt.alpha * frac).coerceIn(0f, 1f))
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.white)
        drawUnlitMesh(cube)
    }

    private fun drawSlashEffect(s: com.example.game.SlashEffectSim, groundOffset: Float = 0f) {
        val frac = (s.life / s.maxLife).coerceIn(0f, 1f)
        val env = sin(frac * PI).toFloat().coerceIn(0f, 1f)
        val alpha = (s.alpha * env).coerceIn(0f, 0.85f)
        if (alpha <= 0.01f) return
        if (s.isThrust) {
            val yawDeg = s.yaw * (180f / PI.toFloat())
            val len = s.radius * (0.68f + (1f - frac) * 0.42f)
            val width = 0.28f
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.thrustStreak)
            GLES30.glUniform4f(unlit.uColor, s.r, s.g, s.b, alpha)
            for (pass in 0..1) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, s.x, s.height + groundOffset, s.z)
                Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
                Matrix.translateM(modelMatrix, 0, 0f, 0f, len * 0.50f)
                if (pass == 1) Matrix.rotateM(modelMatrix, 0, 90f, 0f, 0f, 1f)
                Matrix.scaleM(modelMatrix, 0, width, 1f, len)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
                drawUnlitMesh(groundQuad)
            }
            return
        }
        val mesh = if (s.fullCircle) fullRing else slashArc
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, s.x, s.height + groundOffset, s.z)
        Matrix.rotateM(modelMatrix, 0, s.yaw * (180f / PI.toFloat()), 0f, 1f, 0f)
        if (!s.fullCircle && s.tiltDeg != 0f) {
            Matrix.rotateM(modelMatrix, 0, s.tiltDeg, 0f, 0f, 1f)
        }
        val spin = if (s.fullCircle) {
            (if (s.reverse) 1f else -1f) * (1f - frac) * 260f
        } else {
            (1f - frac) * (if (s.reverse) -38f else 38f)
        }
        Matrix.rotateM(modelMatrix, 0, spin, 0f, 1f, 0f)
        val sc = s.radius * (0.90f + (1f - frac) * 0.14f)
        Matrix.scaleM(modelMatrix, 0, if (s.reverse) -sc else sc, 1f, sc)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.slashStreak)
        GLES30.glUniform4f(unlit.uColor, s.r, s.g, s.b, alpha)
        drawUnlitMesh(mesh)
    }

    private fun rarityR(rarity: ItemRarity): Float = when (rarity) {
        ItemRarity.WORN -> 0.68f
        ItemRarity.FORGED -> 0.82f
        ItemRarity.MASTERWORK -> 0.92f
        ItemRarity.RELIC -> 0.92f
    }

    private fun rarityG(rarity: ItemRarity): Float = when (rarity) {
        ItemRarity.WORN -> 0.64f
        ItemRarity.FORGED -> 0.86f
        ItemRarity.MASTERWORK -> 0.70f
        ItemRarity.RELIC -> 0.30f
    }

    private fun rarityB(rarity: ItemRarity): Float = when (rarity) {
        ItemRarity.WORN -> 0.60f
        ItemRarity.FORGED -> 0.92f
        ItemRarity.MASTERWORK -> 0.26f
        ItemRarity.RELIC -> 0.22f
    }

    private fun projectWorldToNormScreenInto(wx: Float, wy: Float, wz: Float, outXY: FloatArray): Boolean {
        tmpVecIn[0] = wx; tmpVecIn[1] = wy; tmpVecIn[2] = wz; tmpVecIn[3] = 1f
        Matrix.multiplyMV(tmpVecOut, 0, vpMatrix, 0, tmpVecIn, 0)
        val w = tmpVecOut[3]
        if (w <= 0.05f) return false
        val nx = (tmpVecOut[0] / w) * 0.5f + 0.5f
        val ny = 0.5f - (tmpVecOut[1] / w) * 0.5f
        if (nx < -0.1f || nx > 1.1f || ny < -0.1f || ny > 1.1f) return false
        outXY[0] = nx
        outXY[1] = ny
        return true
    }

    private fun angleDiffRad(a: Float, b: Float): Float {
        var d = a - b
        val twoPi = (PI * 2.0).toFloat()
        val pi = PI.toFloat()
        while (d > pi) d -= twoPi
        while (d < -pi) d += twoPi
        return d
    }

    private fun lerpAngleRad(a: Float, b: Float, t: Float): Float =
        a + angleDiffRad(b, a) * t

    private fun interpTimer(prev: Float, curr: Float, t: Float): Float =
        if (curr > prev || prev <= 0f) curr else prev + (curr - prev) * t

    private companion object {
        const val TARGET_FRAME_NS = 16_666_667L
        const val MAX_CHUNK_UPLOAD_MS_PER_FRAME = 4.5f
    }
}

@Composable
fun IsometricGameView(
    simulation: DungeonSimulation,
    onHudSnapshot: (HudSnapshot) -> Unit,
    modifier: Modifier = Modifier,
    greyboxMode: Boolean = false,
    heroPreview: HeroPreviewController = remember { HeroPreviewController() },
    debugLevel1Enabled: Boolean = false,
    level1DebugState: Level1RuntimeDebugState = Level1RuntimeDebugState(),
    qualityMode: QualityMode = QualityMode.MAX,
    soakTestLogger: SoakTestLogger = remember { SoakTestLogger() },
    loadStateMachine: LocationLoadStateMachine = remember { LocationLoadStateMachine() },
    onGles3Unsupported: (String) -> Unit = {}
) {
    // Recreate EGL surface only when initial MSAA sample preset changes (MAX/AUTO = 4x, ECO = off)
    val context = LocalContext.current
    val supportsGles3 = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val req = am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        req == 0 || req >= 0x00030000
    }
    if (!supportsGles3) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            onGles3Unsupported("Устройство не поддерживает обязательный OpenGL ES 3.0")
        }
    } else {
        val initialMsaaSamples = if (qualityMode == QualityMode.ECO) 0 else 4
        key(initialMsaaSamples) {
            IsometricGles3SurfaceView(
                context = context,
                initialMsaaSamples = initialMsaaSamples,
                simulation = simulation,
                onHudSnapshot = onHudSnapshot,
                modifier = modifier,
                greyboxMode = greyboxMode,
                heroPreview = heroPreview,
                debugLevel1Enabled = debugLevel1Enabled,
                level1DebugState = level1DebugState,
                qualityMode = qualityMode,
                soakTestLogger = soakTestLogger,
                loadStateMachine = loadStateMachine,
                onGles3Unsupported = onGles3Unsupported
            )
        }
    }
}

@Composable
private fun IsometricGles3SurfaceView(
    context: Context,
    initialMsaaSamples: Int,
    simulation: DungeonSimulation,
    onHudSnapshot: (HudSnapshot) -> Unit,
    modifier: Modifier,
    greyboxMode: Boolean,
    heroPreview: HeroPreviewController,
    debugLevel1Enabled: Boolean,
    level1DebugState: Level1RuntimeDebugState,
    qualityMode: QualityMode,
    soakTestLogger: SoakTestLogger,
    loadStateMachine: LocationLoadStateMachine,
    onGles3Unsupported: (String) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val renderer = remember {
        IsometricGLRenderer(
            context = context.applicationContext,
            simulation = simulation,
            onHudSnapshot = onHudSnapshot,
            greyboxMode = greyboxMode,
            heroPreview = heroPreview,
            debugLevel1Enabled = debugLevel1Enabled,
            level1DebugState = level1DebugState,
            qualityMode = qualityMode,
            soakTestLogger = soakTestLogger,
            loadStateMachine = loadStateMachine,
            onGles3Unsupported = onGles3Unsupported
        )
    }
    val glView = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(
                MsaaEglConfigChooser(
                    preferredSamples = initialMsaaSamples,
                    onUnsupported = onGles3Unsupported
                )
            )
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = if (level1DebugState.perfChoreographerPacing) {
                GLSurfaceView.RENDERMODE_WHEN_DIRTY
            } else {
                GLSurfaceView.RENDERMODE_CONTINUOUSLY
            }
        }
    }

    // Track full layout size so renderScale can switch between 1.0f and 0.75f safely
    DisposableEffect(glView, renderer) {
        var displayW = 0
        var displayH = 0
        var lastAppliedScale = 1.0f
        var lastAppliedRate = -1
        var lastChoreoMode = level1DebugState.perfChoreographerPacing
        var lastRenderNs = 0L
        var active = true

        fun applySurfaceScalingAndRate() {
            val scale = renderer.currentRenderScale
            if (displayW > 0 && displayH > 0 && kotlin.math.abs(scale - lastAppliedScale) > 0.01f) {
                lastAppliedScale = scale
                try {
                    if (scale >= 0.99f) {
                        glView.holder.setSizeFromLayout()
                    } else {
                        val rw = (displayW * scale).toInt().coerceAtLeast(1)
                        val rh = (displayH * scale).toInt().coerceAtLeast(1)
                        glView.holder.setFixedSize(rw, rh)
                    }
                } catch (_: Throwable) {
                    // Ignore surface resize failures during teardown
                }
            }
            val dbg = renderer.level1DebugState
            val desiredRate = renderer.currentTargetFps
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && dbg.perfSurfaceFrameRate) {
                if (desiredRate != lastAppliedRate && glView.holder.surface?.isValid == true) {
                    lastAppliedRate = desiredRate
                    try {
                        glView.holder.surface.setFrameRate(
                            desiredRate.toFloat(),
                            Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                        )
                    } catch (_: Throwable) {
                        // Ignore on emulators/devices lacking frame-rate control
                    }
                }
            } else if (!dbg.perfSurfaceFrameRate && lastAppliedRate != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lastAppliedRate = 0
                try {
                    if (glView.holder.surface?.isValid == true) {
                        glView.holder.surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                    }
                } catch (_: Throwable) {
                    // Ignore
                }
            }
        }

        val layoutListener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (v.width > 0 && v.height > 0) {
                displayW = v.width
                displayH = v.height
                applySurfaceScalingAndRate()
            }
        }
        glView.addOnLayoutChangeListener(layoutListener)

        val choreographer = Choreographer.getInstance()
        val frameCallback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!active) return
                val useChoreo = renderer.level1DebugState.perfChoreographerPacing
                if (useChoreo != lastChoreoMode) {
                    lastChoreoMode = useChoreo
                    lastRenderNs = 0L
                    glView.renderMode = if (useChoreo) {
                        GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    } else {
                        GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    }
                }
                applySurfaceScalingAndRate()
                if (useChoreo) {
                    val targetFps = renderer.currentTargetFps.coerceAtLeast(1)
                    val minIntervalNs = (1_000_000_000L / targetFps) - 2_000_000L
                    if (lastRenderNs == 0L || frameTimeNanos - lastRenderNs >= minIntervalNs) {
                        lastRenderNs = frameTimeNanos
                        renderer.notifyRenderScheduled(frameTimeNanos)
                        glView.requestRender()
                    }
                }
                choreographer.postFrameCallback(this)
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    active = true
                    glView.onResume()
                    lastRenderNs = 0L
                    choreographer.removeFrameCallback(frameCallback)
                    choreographer.postFrameCallback(frameCallback)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    active = false
                    choreographer.removeFrameCallback(frameCallback)
                    renderer.onHostPaused()
                    glView.onPause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            choreographer.postFrameCallback(frameCallback)
        }

        onDispose {
            active = false
            choreographer.removeFrameCallback(frameCallback)
            glView.removeOnLayoutChangeListener(layoutListener)
            lifecycleOwner.lifecycle.removeObserver(observer)
            renderer.shutdown()
            glView.onPause()
        }
    }

    AndroidView(
        factory = { glView },
        update = {
            renderer.greyboxMode = greyboxMode
            renderer.debugLevel1Enabled = debugLevel1Enabled
            renderer.level1DebugState = level1DebugState
            renderer.qualityMode = qualityMode
        },
        modifier = modifier
    )
}
