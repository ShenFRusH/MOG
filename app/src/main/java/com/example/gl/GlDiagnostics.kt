package com.example.gl

import android.opengl.GLES30
import android.util.Log
import com.example.BuildConfig
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Runtime OpenGL ES 3.0 capability & diagnostic state captured on the GL thread.
 * Provides lightweight read-only access for telemetry, Logcat reporting, and
 * explicit unsupported-device gating (no silent fallback to OpenGL ES 2.0).
 */
object GlDiagnostics {
    private const val TAG = "IronVowGL3"
    private const val MAX_LOG_ENTRIES = 24

    @Volatile var initialized: Boolean = false
        private set
    @Volatile var isGles3Supported: Boolean = false
        private set
    @Volatile var majorVersion: Int = 0
        private set
    @Volatile var minorVersion: Int = 0
        private set
    @Volatile var glVersion: String = "N/A"
        private set
    @Volatile var glslVersion: String = "N/A"
        private set
    @Volatile var glVendor: String = "N/A"
        private set
    @Volatile var glRenderer: String = "N/A"
        private set
    @Volatile var extensionCount: Int = 0
        private set
    @Volatile var hasAnisotropy: Boolean = false
        private set
    @Volatile var hasDepthTexture: Boolean = true
        private set
    @Volatile var extensionsSummary: String = ""
        private set
    @Volatile var fboStatusLabel: String = "N/A"
        private set
    @Volatile var lastShaderError: String = ""
        private set
    @Volatile var lastGlError: String = ""
        private set
    @Volatile var errorCount: Int = 0
        private set
    @Volatile var unsupportedReason: String = ""
        private set

    private val recentLogs = ArrayDeque<String>(MAX_LOG_ENTRIES)

    @Synchronized
    private fun appendLog(entry: String) {
        if (recentLogs.size >= MAX_LOG_ENTRIES) {
            recentLogs.removeFirst()
        }
        recentLogs.addLast(entry)
    }

    @Synchronized
    fun snapshotRecentLogs(): List<String> = recentLogs.toList()

    /**
     * Queries the active EGL/OpenGL context on the GL thread and verifies GLES 3.0+.
     * Returns true iff `GL_MAJOR_VERSION >= 3`.
     */
    fun inspectContext(): Boolean {
        val verStr = GLES30.glGetString(GLES30.GL_VERSION) ?: ""
        val slStr = GLES30.glGetString(GLES30.GL_SHADING_LANGUAGE_VERSION) ?: ""
        val vendorStr = GLES30.glGetString(GLES30.GL_VENDOR) ?: ""
        val rendererStr = GLES30.glGetString(GLES30.GL_RENDERER) ?: ""

        // Drain any pre-existing error from context creation before querying GLES 3 integer tokens
        while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            // discard
        }

        val majorBuf = IntArray(1)
        val minorBuf = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, majorBuf, 0)
        val majorErr = GLES30.glGetError()
        GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, minorBuf, 0)
        val minorErr = GLES30.glGetError()

        var maj = if (majorErr == GLES30.GL_NO_ERROR) majorBuf[0] else 0
        var min = if (minorErr == GLES30.GL_NO_ERROR) minorBuf[0] else 0

        if (maj == 0 && verStr.isNotEmpty()) {
            val match = Regex("OpenGL ES\\s+(\\d+)\\.(\\d+)").find(verStr)
            if (match != null) {
                maj = match.groupValues[1].toIntOrNull() ?: 0
                min = match.groupValues[2].toIntOrNull() ?: 0
            }
        }

        majorVersion = maj
        minorVersion = min
        glVersion = verStr.ifEmpty { "unknown" }
        glslVersion = slStr.ifEmpty { "unknown" }
        glVendor = vendorStr.ifEmpty { "unknown" }
        glRenderer = rendererStr.ifEmpty { "unknown" }
        isGles3Supported = maj >= 3
        initialized = true
        lastShaderError = ""
        lastGlError = ""
        errorCount = 0

        if (!isGles3Supported) {
            unsupportedReason = "Требуется OpenGL ES 3.0+, обнаружена версия: $glVersion"
            Log.e(TAG, "UNSUPPORTED GLES: $unsupportedReason (vendor=$glVendor renderer=$glRenderer)")
            appendLog("ERR: $unsupportedReason")
            return false
        }

        unsupportedReason = ""
        val numExtBuf = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_NUM_EXTENSIONS, numExtBuf, 0)
        val count = numExtBuf[0].coerceAtLeast(0)
        extensionCount = count
        var aniso = false
        val notable = ArrayList<String>(12)
        for (i in 0 until count) {
            val ext = GLES30.glGetStringi(GLES30.GL_EXTENSIONS, i) ?: continue
            if (ext == "GL_EXT_texture_filter_anisotropic") aniso = true
            if (notable.size < 12 && (
                    ext.contains("anisotropic") ||
                        ext.contains("texture_float") ||
                        ext.contains("color_buffer_float") ||
                        ext.contains("depth") ||
                        ext.contains("ETC2") ||
                        ext.contains("ASTC") ||
                        ext.contains("debug")
                    )
            ) {
                notable.add(ext)
            }
        }
        hasAnisotropy = aniso
        hasDepthTexture = true // Guaranteed core in OpenGL ES 3.0
        extensionsSummary = if (notable.isEmpty()) "$count ext" else "$count ext: ${notable.joinToString(",")}"

        Log.i(
            TAG,
            "GLES ${majorVersion}.${minorVersion} OK | ver=\"$glVersion\" | glsl=\"$glslVersion\" | " +
                "vendor=\"$glVendor\" | renderer=\"$glRenderer\" | aniso=$hasAnisotropy | ext=$count"
        )
        appendLog("OK: GLES ${majorVersion}.${minorVersion} $glRenderer ($count ext)")
        return true
    }

    fun hasExtension(name: String): Boolean {
        if (!isGles3Supported) return false
        val n = extensionCount
        for (i in 0 until n) {
            if (GLES30.glGetStringi(GLES30.GL_EXTENSIONS, i) == name) return true
        }
        return false
    }

    fun recordShaderLog(label: String, log: String, isError: Boolean) {
        val clean = log.trim()
        if (clean.isEmpty()) return
        if (isError) {
            errorCount++
            lastShaderError = "$label: $clean"
            Log.e(TAG, "Shader error [$label]: $clean")
            appendLog("SHADER_ERR [$label]: ${clean.take(160)}")
        } else if (BuildConfig.DEBUG) {
            Log.w(TAG, "Shader info [$label]: $clean")
            appendLog("SHADER_INFO [$label]: ${clean.take(120)}")
        }
    }

    fun recordFboStatus(label: String, status: Int) {
        val name = when (status) {
            GLES30.GL_FRAMEBUFFER_COMPLETE -> "COMPLETE"
            GLES30.GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT -> "INCOMPLETE_ATTACHMENT"
            GLES30.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT -> "MISSING_ATTACHMENT"
            GLES30.GL_FRAMEBUFFER_INCOMPLETE_MULTISAMPLE -> "INCOMPLETE_MULTISAMPLE"
            GLES30.GL_FRAMEBUFFER_UNSUPPORTED -> "UNSUPPORTED"
            else -> "0x${status.toString(16)}"
        }
        fboStatusLabel = "$label=$name"
        if (status == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.i(TAG, "FBO [$label]: COMPLETE")
            appendLog("FBO [$label]: COMPLETE")
        } else {
            errorCount++
            lastGlError = "FBO $label $name"
            Log.e(TAG, "FBO [$label] incomplete: $name")
            appendLog("FBO_ERR [$label]: $name")
        }
    }

    fun checkGlError(tag: String, alwaysCheck: Boolean = false) {
        if (!alwaysCheck && !BuildConfig.DEBUG) return
        var err = GLES30.glGetError()
        while (err != GLES30.GL_NO_ERROR) {
            errorCount++
            val msg = "0x${err.toString(16)} at $tag"
            lastGlError = msg
            Log.e(TAG, "GL error $msg")
            appendLog("GL_ERR: $msg")
            err = GLES30.glGetError()
        }
    }

    fun compactSummaryLine(): String {
        if (!initialized) return "GLES: ожидание"
        return "GLES ${majorVersion}.${minorVersion} | $glRenderer | $glslVersion | FBO:$fboStatusLabel | err:$errorCount"
    }
}

/**
 * Lightweight atomic counters tracking live GPU resources allocated through GLES 3.0 wrappers.
 * Updated strictly on create/dispose (never per-frame inside draw calls).
 */
object GlResourceTracker {
    val activeMeshes = AtomicInteger(0)
    val activeBuffers = AtomicInteger(0)
    val activeVaos = AtomicInteger(0)
    val activeTextures = AtomicInteger(0)
    val activeVertices = AtomicLong(0L)

    fun reset() {
        activeMeshes.set(0)
        activeBuffers.set(0)
        activeVaos.set(0)
        activeTextures.set(0)
        activeVertices.set(0L)
    }

    fun onMeshCreated(vertices: Int, hasVao: Boolean) {
        activeMeshes.incrementAndGet()
        activeBuffers.incrementAndGet()
        if (hasVao) activeVaos.incrementAndGet()
        if (vertices > 0) activeVertices.addAndGet(vertices.toLong())
    }

    fun onMeshDisposed(vertices: Int, hadVao: Boolean) {
        activeMeshes.decrementAndGet()
        activeBuffers.decrementAndGet()
        if (hadVao) activeVaos.decrementAndGet()
        if (vertices > 0) activeVertices.addAndGet(-vertices.toLong())
    }

    fun onBufferCreated() {
        activeBuffers.incrementAndGet()
    }

    fun onBufferDisposed() {
        activeBuffers.decrementAndGet()
    }

    fun onVaoCreated() {
        activeVaos.incrementAndGet()
    }

    fun onVaoDisposed() {
        activeVaos.decrementAndGet()
    }

    fun onTextureCreated() {
        activeTextures.incrementAndGet()
    }

    fun onTextureDisposed() {
        activeTextures.decrementAndGet()
    }
}
