package com.example.gl

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.example.model.PerfMetricsSnapshot

/**
 * Zero-allocation OpenGL ES 3.0 frame & stage profiler:
 * - Rolling 120-frame window for avg and P95 frame times
 * - Per-stage CPU timing (`System.nanoTime()`)
 * - Per-stage draw calls & triangle counts
 * - Visible objects & active dynamic light counts
 * - ART GC count & allocation rate (KB/s)
 * - Compact Logcat summary every 2000 ms
 */
class PerfProfiler {
    companion object {
        const val STAGE_PREP = 0
        const val STAGE_SHADOW = 1
        const val STAGE_OPAQUE = 2
        const val STAGE_ACTORS = 3
        const val STAGE_TRANSPARENT = 4
        const val STAGE_FOG = 5
        const val STAGE_OVERLAYS = 6
        const val STAGE_COUNT = 7
        private const val WINDOW_FRAMES = 120
        private const val TAG = "GamePerf"
    }

    private val frameTimesMs = FloatArray(WINDOW_FRAMES)
    private val sortedScratch = FloatArray(WINDOW_FRAMES)
    private var frameWriteIdx = 0
    private var frameSampleCount = 0

    private val stageNs = LongArray(STAGE_COUNT)
    private val stageAvgMs = FloatArray(STAGE_COUNT)
    private val stageDrawCalls = IntArray(STAGE_COUNT)
    private val stageTris = IntArray(STAGE_COUNT)

    private var frameStartNs = 0L
    private var activeStage = -1
    private var activeStageStartNs = 0L

    var visibleObjects: Int = 0
    var activeDynamicLights: Int = 0
    var currentFps: Int = 60
        private set
    var avgFrameMs: Float = 16.6f
        private set
    var p95FrameMs: Float = 16.6f
        private set

    // Step A diagnostic breakdown (v1.2.10)
    var simMs: Float = 0f
    var simSteps: Int = 0
    var hudBuildMs: Float = 0f
    var renderCpuMs: Float = 0f
    var waitMs: Float = 0f
    var thermalStatusCode: Int = 0
    var thermalStatusLabel: String = "N/A"
    var usedMemMb: Float = 0f
    var peakMemMb: Float = 0f
    var gcPerMin: Float = 0f
    var targetFps: Int = 60
    var simHz: Int = 60
    var activeQualityMode: String = "max"
    var soakActive: Boolean = false
    var soakElapsedSec: Int = 0
    var lastGenMs: Float = 0f
    var lastBuildMs: Float = 0f
    var lastUploadMs: Float = 0f
    var lastTransitionMs: Float = 0f
    var lastLoadRetries: Int = 0
    var loadPhaseKey: String = "ready"

    // Catacombs (Level 2) Step A draw/triangle breakdown (zero-alloc primitive counters)
    var catacombChunkDrawCalls: Int = 0
    var catacombChunkTris: Int = 0
    var catacombTorchDrawCalls: Int = 0
    var catacombTorchTris: Int = 0
    var catacombDynamicObsDrawCalls: Int = 0
    var catacombDynamicObsTris: Int = 0
    var catacombPropsDrawCalls: Int = 0
    var catacombPropsTris: Int = 0
    var catacombEnemiesDrawCalls: Int = 0
    var catacombEnemiesTris: Int = 0
    var catacombChestsDrawCalls: Int = 0
    var catacombChestsTris: Int = 0
    var catacombShovelsDrawCalls: Int = 0
    var catacombShovelsTris: Int = 0
    var catacombHeroDrawCalls: Int = 0
    var catacombHeroTris: Int = 0
    var catacombProjPartDrawCalls: Int = 0
    var catacombProjPartTris: Int = 0
    var catacombLootDrawCalls: Int = 0
    var catacombLootTris: Int = 0
    var catacombUiDrawCalls: Int = 0
    var catacombUiTris: Int = 0
    var catacombChunksVisible: Int = 0
    var catacombTorchesVisible: Int = 0
    var catacombDynamicObsVisible: Int = 0
    var catacombPropsVisible: Int = 0
    var catacombEnemiesVisible: Int = 0
    var inCatacombsFrame: Boolean = false

    private var lastGcCount: Long = -1L
    private var lastAllocBytes: Long = -1L
    private var lastGcSampleMs: Long = 0L
    private var gcCountDeltaWindow: Int = 0
    private var allocRateKBPerSec: Float = 0f
    private var lastLogMs: Long = 0L

    fun beginFrame(nowMs: Long) {
        frameStartNs = System.nanoTime()
        activeStage = -1
        for (i in 0 until STAGE_COUNT) {
            stageNs[i] = 0L
            stageDrawCalls[i] = 0
            stageTris[i] = 0
        }
        visibleObjects = 0
        activeDynamicLights = 0
        catacombChunkDrawCalls = 0
        catacombChunkTris = 0
        catacombTorchDrawCalls = 0
        catacombTorchTris = 0
        catacombDynamicObsDrawCalls = 0
        catacombDynamicObsTris = 0
        catacombPropsDrawCalls = 0
        catacombPropsTris = 0
        catacombEnemiesDrawCalls = 0
        catacombEnemiesTris = 0
        catacombChestsDrawCalls = 0
        catacombChestsTris = 0
        catacombShovelsDrawCalls = 0
        catacombShovelsTris = 0
        catacombHeroDrawCalls = 0
        catacombHeroTris = 0
        catacombProjPartDrawCalls = 0
        catacombProjPartTris = 0
        catacombLootDrawCalls = 0
        catacombLootTris = 0
        catacombUiDrawCalls = 0
        catacombUiTris = 0
        catacombChunksVisible = 0
        catacombTorchesVisible = 0
        catacombDynamicObsVisible = 0
        catacombPropsVisible = 0
        catacombEnemiesVisible = 0
        inCatacombsFrame = false
        sampleGcStatsIfDue(nowMs)
    }

    fun beginStage(stage: Int) {
        val nowNs = System.nanoTime()
        if (activeStage >= 0) {
            stageNs[activeStage] += (nowNs - activeStageStartNs).coerceAtLeast(0L)
        }
        activeStage = stage
        activeStageStartNs = nowNs
    }

    fun endCurrentStage() {
        if (activeStage >= 0) {
            val nowNs = System.nanoTime()
            stageNs[activeStage] += (nowNs - activeStageStartNs).coerceAtLeast(0L)
            activeStage = -1
        }
    }

    fun recordDraw(stage: Int, drawCalls: Int, triangles: Int) {
        val s = if (stage in 0 until STAGE_COUNT) stage else STAGE_OPAQUE
        stageDrawCalls[s] += drawCalls
        stageTris[s] += triangles
    }

    fun recordCurrentStageDraw(drawCalls: Int, triangles: Int) {
        val s = if (activeStage in 0 until STAGE_COUNT) activeStage else STAGE_OPAQUE
        stageDrawCalls[s] += drawCalls
        stageTris[s] += triangles
    }

    fun endFrame(nowMs: Long, logcatEnabled: Boolean = true, wallFrameMs: Float = -1f, realFps: Int = -1) {
        endCurrentStage()
        val elapsedNs = (System.nanoTime() - frameStartNs).coerceAtLeast(1L)
        val cpuMs = elapsedNs / 1_000_000f
        renderCpuMs = renderCpuMs * 0.86f + cpuMs * 0.14f

        val sampleWallMs = if (wallFrameMs > 0f) wallFrameMs else cpuMs
        frameTimesMs[frameWriteIdx] = sampleWallMs
        frameWriteIdx = (frameWriteIdx + 1) % WINDOW_FRAMES
        if (frameSampleCount < WINDOW_FRAMES) frameSampleCount++

        var sum = 0f
        for (i in 0 until frameSampleCount) {
            val v = frameTimesMs[i]
            sum += v
            sortedScratch[i] = v
        }
        avgFrameMs = if (frameSampleCount > 0) sum / frameSampleCount else sampleWallMs
        // Zero-allocation insertion sort on small 120-float scratch array
        for (i in 1 until frameSampleCount) {
            val key = sortedScratch[i]
            var j = i - 1
            while (j >= 0 && sortedScratch[j] > key) {
                sortedScratch[j + 1] = sortedScratch[j]
                j--
            }
            sortedScratch[j + 1] = key
        }
        val p95Idx = ((frameSampleCount - 1) * 95 / 100).coerceIn(0, (frameSampleCount - 1).coerceAtLeast(0))
        p95FrameMs = if (frameSampleCount > 0) sortedScratch[p95Idx] else sampleWallMs
        currentFps = if (realFps >= 0) {
            realFps.coerceIn(0, 240)
        } else if (avgFrameMs > 0.01f) {
            (1000f / avgFrameMs).toInt().coerceIn(0, 240)
        } else 60

        val alpha = 0.14f
        for (i in 0 until STAGE_COUNT) {
            val sampleMs = stageNs[i] / 1_000_000f
            stageAvgMs[i] = stageAvgMs[i] * (1f - alpha) + sampleMs * alpha
        }

        if (logcatEnabled) {
            if (lastLogMs == 0L) {
                lastLogMs = nowMs
            } else if (nowMs - lastLogMs >= 2000L) {
                lastLogMs = nowMs
                val totalDc = totalDrawCalls()
                val totalTri = totalTriangles()
                Log.i(
                    TAG,
                    "FPS=%d/%d simHz=%d avg=%.2fms p95=%.2fms sim=%.2f(%d) hud=%.2f ren=%.2f wait=%.2f therm=%s mem=%.1f/%.1fMB gc/m=%.1f DC=%d Tri=%d Vis=%d L=%d GPU[m=%d b=%d v=%d t=%d vx=%d] load=%s(gen=%.0f bld=%.0f up=%.0f tot=%.0f r=%d) GL3=%s err=%d GC+%d alloc=%.1fKB/s | prep=%.2f sh=%.2f(%d) opq=%.2f(%d) act=%.2f(%d) trn=%.2f(%d) fog=%.2f(%d) ovl=%.2f(%d)".format(
                        currentFps, targetFps, simHz, avgFrameMs, p95FrameMs, simMs, simSteps, hudBuildMs, renderCpuMs, waitMs,
                        thermalStatusLabel, usedMemMb, peakMemMb, gcPerMin,
                        totalDc, totalTri, visibleObjects, activeDynamicLights,
                        GlResourceTracker.activeMeshes.get(),
                        GlResourceTracker.activeBuffers.get(),
                        GlResourceTracker.activeVaos.get(),
                        GlResourceTracker.activeTextures.get(),
                        GlResourceTracker.activeVertices.get(),
                        loadPhaseKey, lastGenMs, lastBuildMs, lastUploadMs, lastTransitionMs, lastLoadRetries,
                        GlDiagnostics.fboStatusLabel, GlDiagnostics.errorCount,
                        gcCountDeltaWindow, allocRateKBPerSec,
                        stageAvgMs[STAGE_PREP],
                        stageAvgMs[STAGE_SHADOW], stageDrawCalls[STAGE_SHADOW],
                        stageAvgMs[STAGE_OPAQUE], stageDrawCalls[STAGE_OPAQUE],
                        stageAvgMs[STAGE_ACTORS], stageDrawCalls[STAGE_ACTORS],
                        stageAvgMs[STAGE_TRANSPARENT], stageDrawCalls[STAGE_TRANSPARENT],
                        stageAvgMs[STAGE_FOG], stageDrawCalls[STAGE_FOG],
                        stageAvgMs[STAGE_OVERLAYS], stageDrawCalls[STAGE_OVERLAYS]
                    )
                )
                if (inCatacombsFrame) {
                    val shDc = stageDrawCalls[STAGE_SHADOW]
                    val shTri = stageTris[STAGE_SHADOW]
                    val trnDc = stageDrawCalls[STAGE_TRANSPARENT]
                    val trnTri = stageTris[STAGE_TRANSPARENT]
                    val fogDc = stageDrawCalls[STAGE_FOG]
                    val fogTri = stageTris[STAGE_FOG]
                    val ovlDc = stageDrawCalls[STAGE_OVERLAYS]
                    val ovlTri = stageTris[STAGE_OVERLAYS]
                    val othDc = (totalDc - catacombChunkDrawCalls - catacombTorchDrawCalls -
                        catacombDynamicObsDrawCalls - catacombPropsDrawCalls - catacombEnemiesDrawCalls -
                        catacombChestsDrawCalls - catacombShovelsDrawCalls - catacombHeroDrawCalls -
                        catacombProjPartDrawCalls - catacombLootDrawCalls - catacombUiDrawCalls -
                        shDc - trnDc - fogDc - ovlDc).coerceAtLeast(0)
                    val othTri = (totalTri - catacombChunkTris - catacombTorchTris -
                        catacombDynamicObsTris - catacombPropsTris - catacombEnemiesTris -
                        catacombChestsTris - catacombShovelsTris - catacombHeroTris -
                        catacombProjPartTris - catacombLootTris - catacombUiTris -
                        shTri - trnTri - fogTri - ovlTri).coerceAtLeast(0)
                    Log.i(
                        TAG,
                        "CATA chunks=%d/%d(%d) torch=%d/%d(%d) obs=%d/%d(%d) props=%d/%d(%d) en=%d/%d(%d) hero=%d/%d loot=%d/%d pp=%d/%d sh=%d/%d trn=%d/%d fog=%d/%d ovl=%d/%d oth=%d/%d".format(
                            catacombChunkDrawCalls, catacombChunkTris, catacombChunksVisible,
                            catacombTorchDrawCalls, catacombTorchTris, catacombTorchesVisible,
                            catacombDynamicObsDrawCalls, catacombDynamicObsTris, catacombDynamicObsVisible,
                            catacombPropsDrawCalls, catacombPropsTris, catacombPropsVisible,
                            catacombEnemiesDrawCalls, catacombEnemiesTris, catacombEnemiesVisible,
                            catacombHeroDrawCalls, catacombHeroTris,
                            catacombLootDrawCalls, catacombLootTris,
                            catacombProjPartDrawCalls, catacombProjPartTris,
                            shDc, shTri, trnDc, trnTri, fogDc, fogTri, ovlDc, ovlTri,
                            othDc, othTri
                        )
                    )
                }
            }
        }
    }

    fun totalDrawCalls(): Int {
        var s = 0
        for (i in 0 until STAGE_COUNT) s += stageDrawCalls[i]
        return s
    }

    fun totalTriangles(): Int {
        var s = 0
        for (i in 0 until STAGE_COUNT) s += stageTris[i]
        return s
    }

    fun buildSnapshot(): PerfMetricsSnapshot = PerfMetricsSnapshot(
        fps = currentFps,
        frameAvgMs = avgFrameMs,
        frameP95Ms = p95FrameMs,
        prepMs = stageAvgMs[STAGE_PREP],
        shadowMs = stageAvgMs[STAGE_SHADOW],
        opaqueMs = stageAvgMs[STAGE_OPAQUE],
        actorsMs = stageAvgMs[STAGE_ACTORS],
        transparentMs = stageAvgMs[STAGE_TRANSPARENT],
        fogMs = stageAvgMs[STAGE_FOG],
        overlaysMs = stageAvgMs[STAGE_OVERLAYS],
        shadowDrawCalls = stageDrawCalls[STAGE_SHADOW],
        shadowTris = stageTris[STAGE_SHADOW],
        opaqueDrawCalls = stageDrawCalls[STAGE_OPAQUE],
        opaqueTris = stageTris[STAGE_OPAQUE],
        actorsDrawCalls = stageDrawCalls[STAGE_ACTORS],
        actorsTris = stageTris[STAGE_ACTORS],
        transparentDrawCalls = stageDrawCalls[STAGE_TRANSPARENT],
        transparentTris = stageTris[STAGE_TRANSPARENT],
        fogDrawCalls = stageDrawCalls[STAGE_FOG],
        fogTris = stageTris[STAGE_FOG],
        overlaysDrawCalls = stageDrawCalls[STAGE_OVERLAYS],
        overlaysTris = stageTris[STAGE_OVERLAYS],
        totalDrawCalls = totalDrawCalls(),
        totalTriangles = totalTriangles(),
        visibleObjects = visibleObjects,
        activeDynamicLights = activeDynamicLights,
        gcCountDelta = gcCountDeltaWindow,
        allocRateKBPerSec = allocRateKBPerSec,
        simMs = simMs,
        simSteps = simSteps,
        hudBuildMs = hudBuildMs,
        renderCpuMs = renderCpuMs,
        waitMs = waitMs,
        thermalStatusCode = thermalStatusCode,
        thermalStatusLabel = thermalStatusLabel,
        usedMemMb = usedMemMb,
        peakMemMb = peakMemMb,
        gcPerMin = gcPerMin,
        targetFps = targetFps,
        simHz = simHz,
        activeQualityMode = activeQualityMode,
        soakActive = soakActive,
        soakElapsedSec = soakElapsedSec,
        glVersion = GlDiagnostics.glVersion,
        glslVersion = GlDiagnostics.glslVersion,
        glVendor = GlDiagnostics.glVendor,
        glRenderer = GlDiagnostics.glRenderer,
        glExtensionsCount = GlDiagnostics.extensionCount,
        glFboStatus = GlDiagnostics.fboStatusLabel,
        glErrorCount = GlDiagnostics.errorCount,
        activeMeshes = GlResourceTracker.activeMeshes.get(),
        activeBuffers = GlResourceTracker.activeBuffers.get(),
        activeVaos = GlResourceTracker.activeVaos.get(),
        activeTextures = GlResourceTracker.activeTextures.get(),
        activeVertices = GlResourceTracker.activeVertices.get(),
        lastGenMs = lastGenMs,
        lastBuildMs = lastBuildMs,
        lastUploadMs = lastUploadMs,
        lastTransitionMs = lastTransitionMs,
        lastLoadRetries = lastLoadRetries,
        loadPhaseKey = loadPhaseKey,
        catacombChunkDrawCalls = catacombChunkDrawCalls,
        catacombChunkTris = catacombChunkTris,
        catacombTorchDrawCalls = catacombTorchDrawCalls,
        catacombTorchTris = catacombTorchTris,
        catacombDynamicObsDrawCalls = catacombDynamicObsDrawCalls,
        catacombDynamicObsTris = catacombDynamicObsTris,
        catacombPropsDrawCalls = catacombPropsDrawCalls,
        catacombPropsTris = catacombPropsTris,
        catacombEnemiesDrawCalls = catacombEnemiesDrawCalls,
        catacombEnemiesTris = catacombEnemiesTris,
        catacombChestsDrawCalls = catacombChestsDrawCalls,
        catacombChestsTris = catacombChestsTris,
        catacombShovelsDrawCalls = catacombShovelsDrawCalls,
        catacombShovelsTris = catacombShovelsTris,
        catacombHeroDrawCalls = catacombHeroDrawCalls,
        catacombHeroTris = catacombHeroTris,
        catacombProjPartDrawCalls = catacombProjPartDrawCalls,
        catacombProjPartTris = catacombProjPartTris,
        catacombLootDrawCalls = catacombLootDrawCalls,
        catacombLootTris = catacombLootTris,
        catacombUiDrawCalls = catacombUiDrawCalls,
        catacombUiTris = catacombUiTris,
        catacombOtherDrawCalls = (totalDrawCalls() - catacombChunkDrawCalls - catacombTorchDrawCalls -
            catacombDynamicObsDrawCalls - catacombPropsDrawCalls - catacombEnemiesDrawCalls -
            catacombChestsDrawCalls - catacombShovelsDrawCalls - catacombHeroDrawCalls -
            catacombProjPartDrawCalls - catacombLootDrawCalls - catacombUiDrawCalls -
            stageDrawCalls[STAGE_SHADOW] - stageDrawCalls[STAGE_TRANSPARENT] -
            stageDrawCalls[STAGE_FOG] - stageDrawCalls[STAGE_OVERLAYS]).coerceAtLeast(0),
        catacombOtherTris = (totalTriangles() - catacombChunkTris - catacombTorchTris -
            catacombDynamicObsTris - catacombPropsTris - catacombEnemiesTris -
            catacombChestsTris - catacombShovelsTris - catacombHeroTris -
            catacombProjPartTris - catacombLootTris - catacombUiTris -
            stageTris[STAGE_SHADOW] - stageTris[STAGE_TRANSPARENT] -
            stageTris[STAGE_FOG] - stageTris[STAGE_OVERLAYS]).coerceAtLeast(0),
        catacombChunksVisible = catacombChunksVisible,
        catacombTorchesVisible = catacombTorchesVisible,
        catacombDynamicObsVisible = catacombDynamicObsVisible,
        catacombPropsVisible = catacombPropsVisible,
        catacombEnemiesVisible = catacombEnemiesVisible
    )

    private fun sampleGcStatsIfDue(nowMs: Long) {
        if (lastGcSampleMs == 0L) {
            lastGcSampleMs = nowMs
            lastGcCount = readRuntimeStatLong("art.gc.gc-count")
            lastAllocBytes = readRuntimeStatLong("art.gc.bytes-allocated")
            return
        }
        val dtMs = nowMs - lastGcSampleMs
        if (dtMs < 1000L) return
        val curGc = readRuntimeStatLong("art.gc.gc-count")
        val curAlloc = readRuntimeStatLong("art.gc.bytes-allocated")
        if (lastGcCount >= 0L && curGc >= lastGcCount) {
            gcCountDeltaWindow = (curGc - lastGcCount).toInt()
        }
        if (lastAllocBytes >= 0L && curAlloc >= lastAllocBytes && dtMs > 0L) {
            val bytesPerSec = (curAlloc - lastAllocBytes).toFloat() / (dtMs / 1000f)
            allocRateKBPerSec = bytesPerSec / 1024f
        }
        lastGcCount = curGc
        lastAllocBytes = curAlloc
        lastGcSampleMs = nowMs
    }

    private fun readRuntimeStatLong(key: String): Long = try {
        Debug.getRuntimeStat(key)?.toLongOrNull() ?: -1L
    } catch (_: Throwable) {
        -1L
    }
}
