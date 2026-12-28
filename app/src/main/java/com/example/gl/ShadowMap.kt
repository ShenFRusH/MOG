package com.example.gl

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Lightweight depth-only OpenGL ES 3.0 shader that packs normalized `[0, 1]` clip depth
 * into 24-bit RGB channels inside an `RGBA8` FBO. Preserves exact `packDepth`/`unpackDepth`
 * parity with `LitProgram`, `TerrainProgram`, and pure JVM shadow unit tests.
 */
class ShadowProgram {
    val programId: Int
    val aPos: Int
    val uMvp: Int

    init {
        val vs = compileGlShader(GLES30.GL_VERTEX_SHADER, VERTEX_SRC, "ShadowVS")
        val fs = compileGlShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SRC, "ShadowFS")
        programId = linkGlProgram(vs, fs, "ShadowProgram")
        aPos = GLES30.glGetAttribLocation(programId, "aPos")
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
    }

    fun dispose() {
        if (programId != 0) GLES30.glDeleteProgram(programId)
    }

    companion object {
        internal const val VERTEX_SRC = """#version 300 es
            in vec3 aPos;
            uniform mat4 uMvp;
            out float vDepth;
            void main() {
                vec4 clip = uMvp * vec4(aPos, 1.0);
                vDepth = clip.z / clip.w * 0.5 + 0.5;
                gl_Position = clip;
            }
        """

        internal const val FRAGMENT_SRC = """#version 300 es
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            in float vDepth;
            out vec4 fragColor;
            void main() {
                float d = clamp(vDepth, 0.0, 0.99999);
                vec3 enc = fract(vec3(1.0, 255.0, 65025.0) * d);
                enc.xy -= enc.yz / 255.0;
                fragColor = vec4(enc, 1.0);
            }
        """
    }
}

/**
 * Depth-only OpenGL ES 3.0 shader for vertex-skinned actors (`uBoneMatrices[16]`),
 * sharing `ShadowProgram.FRAGMENT_SRC` for identical 24-bit RGB depth packing.
 */
class SkinnedShadowProgram {
    val programId: Int
    val aPos: Int
    val aBoneIndex: Int
    val aBoneIndex2: Int
    val aBoneWeight: Int
    val uMvp: Int
    val uBoneMatrices: Int

    init {
        val vs = compileGlShader(GLES30.GL_VERTEX_SHADER, VERTEX_SRC, "SkinnedShadowVS")
        val fs = compileGlShader(GLES30.GL_FRAGMENT_SHADER, ShadowProgram.FRAGMENT_SRC, "SkinnedShadowFS")
        programId = linkGlProgram(vs, fs, "SkinnedShadowProgram")
        aPos = GLES30.glGetAttribLocation(programId, "aPos")
        aBoneIndex = GLES30.glGetAttribLocation(programId, "aBoneIndex")
        aBoneIndex2 = GLES30.glGetAttribLocation(programId, "aBoneIndex2")
        aBoneWeight = GLES30.glGetAttribLocation(programId, "aBoneWeight")
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uBoneMatrices = GLES30.glGetUniformLocation(programId, "uBoneMatrices[0]")
    }

    fun dispose() {
        if (programId != 0) GLES30.glDeleteProgram(programId)
    }

    companion object {
        const val MAX_BONES = 16
        internal const val VERTEX_SRC = """#version 300 es
            in vec3 aPos;
            in float aBoneIndex;
            in float aBoneIndex2;
            in float aBoneWeight;
            uniform mat4 uMvp;
            uniform mat4 uBoneMatrices[16];
            out float vDepth;
            void main() {
                int b1 = clamp(int(aBoneIndex + 0.5), 0, 15);
                int b2 = clamp(int(aBoneIndex2 + 0.5), 0, 15);
                float w1 = clamp(aBoneWeight, 0.0, 1.0);
                mat4 skinMat = uBoneMatrices[b1] * w1 + uBoneMatrices[b2] * (1.0 - w1);
                vec4 localPos = skinMat * vec4(aPos, 1.0);
                vec4 clip = uMvp * localPos;
                vDepth = clip.z / clip.w * 0.5 + 0.5;
                gl_Position = clip;
            }
        """
    }
}

/**
 * Real-time texel-snapped orthographic directional shadow map backed by an `RGBA8` FBO
 * and a `DEPTH_COMPONENT24` renderbuffer on OpenGL ES 3.0 (with logged `DEPTH_COMPONENT16`
 * fallback only if a driver reports incomplete FBO).
 */
class ShadowMap(val size: Int = DEFAULT_SIZE) {
    val program = ShadowProgram()
    var fboId: Int
        private set
    var depthTexId: Int
        private set
    var depthRboId: Int
        private set
    val isAvailable: Boolean

    val lightSpaceMatrix = FloatArray(16)
    private val lightView = FloatArray(16)
    private val lightOrtho = FloatArray(16)
    private val originClip = FloatArray(4)

    init {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        val rbos = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        GLES30.glGenRenderbuffers(1, rbos, 0)

        fboId = fbos[0]
        depthTexId = texs[0]
        depthRboId = rbos[0]
        if (depthTexId != 0) GlResourceTracker.onTextureCreated()

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTexId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
            size, size, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depthRboId)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, size, size)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D, depthTexId, 0
        )
        GLES30.glFramebufferRenderbuffer(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_RENDERBUFFER, depthRboId
        )

        var status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.w("IronVowGL3", "Shadow FBO DEPTH_COMPONENT24 incomplete (0x${status.toString(16)}), retrying DEPTH_COMPONENT16")
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT16, size, size)
            status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        }
        GlDiagnostics.recordFboStatus("ShadowMap", status)
        isAvailable = (status == GLES30.GL_FRAMEBUFFER_COMPLETE)

        if (isAvailable) {
            GLES30.glViewport(0, 0, size, size)
            GLES30.glClearColor(1f, 1f, 1f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GlDiagnostics.checkGlError("ShadowMap.init", alwaysCheck = true)
    }

    fun updateLightMatrix(
        centerX: Float,
        centerY: Float,
        centerZ: Float,
        halfExtent: Float = DEFAULT_HALF_EXTENT,
        dirX: Float = KEY_LIGHT_DIR[0],
        dirY: Float = KEY_LIGHT_DIR[1],
        dirZ: Float = KEY_LIGHT_DIR[2]
    ) {
        buildSnappedLightMatrix(
            outMatrix = lightSpaceMatrix,
            lightView = lightView,
            lightOrtho = lightOrtho,
            originClip = originClip,
            centerX = centerX,
            centerY = centerY,
            centerZ = centerZ,
            halfExtent = halfExtent,
            mapSize = size,
            dirX = dirX,
            dirY = dirY,
            dirZ = dirZ
        )
    }

    fun begin() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glViewport(0, 0, size, size)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
        GLES30.glClearColor(1f, 1f, 1f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(program.programId)
    }

    fun end(viewportWidth: Int, viewportHeight: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    fun dispose() {
        program.dispose()
        if (fboId != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
            fboId = 0
        }
        if (depthTexId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(depthTexId), 0)
            GlResourceTracker.onTextureDisposed()
            depthTexId = 0
        }
        if (depthRboId != 0) {
            GLES30.glDeleteRenderbuffers(1, intArrayOf(depthRboId), 0)
            depthRboId = 0
        }
    }

    companion object {
        const val DEFAULT_SIZE = 512
        const val DEFAULT_HALF_EXTENT = 7.2f

        /** Upper-back-left dominant key light direction (sweeps dramatic shadows forward-right across floors). */
        val KEY_LIGHT_DIR: FloatArray = normalize3(-0.46f, 0.78f, -0.44f)

        internal fun normalize3(x: Float, y: Float, z: Float): FloatArray {
            val len = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
            return floatArrayOf(x / len, y / len, z / len)
        }

        internal fun buildSnappedLightMatrix(
            outMatrix: FloatArray,
            lightView: FloatArray,
            lightOrtho: FloatArray,
            originClip: FloatArray,
            centerX: Float,
            centerY: Float,
            centerZ: Float,
            halfExtent: Float,
            mapSize: Int,
            dirX: Float = KEY_LIGHT_DIR[0],
            dirY: Float = KEY_LIGHT_DIR[1],
            dirZ: Float = KEY_LIGHT_DIR[2]
        ) {
            val dLen = sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ).coerceAtLeast(1e-6f)
            val lx = dirX / dLen
            val ly = dirY / dLen
            val lz = dirZ / dLen
            val dist = 14.5f
            Matrix.setLookAtM(
                lightView, 0,
                centerX + lx * dist, centerY + ly * dist, centerZ + lz * dist,
                centerX, centerY, centerZ,
                0f, 1f, 0f
            )
            Matrix.orthoM(lightOrtho, 0, -halfExtent, halfExtent, -halfExtent, halfExtent, 1.5f, 32f)
            Matrix.multiplyMM(outMatrix, 0, lightOrtho, 0, lightView, 0)

            // Snap world origin to exact shadow-map texel grid to eliminate shadow crawling during movement
            val halfTex = mapSize * 0.5f
            originClip[0] = outMatrix[12] * halfTex
            originClip[1] = outMatrix[13] * halfTex
            val snapX = (round(originClip[0]) - originClip[0]) / halfTex
            val snapY = (round(originClip[1]) - originClip[1]) / halfTex
            outMatrix[12] += snapX
            outMatrix[13] += snapY
        }

        /** Pure-Kotlin mirror of GLSL `packDepth` (quantized to 8-bit RGBA8 bytes) for unit testing. */
        internal fun packDepthRgb(depth: Float): IntArray {
            val d = depth.coerceIn(0f, 0.99999f)
            val e0 = d - floor(d)
            val e1 = (d * 255f) - floor(d * 255f)
            val e2 = (d * 65025f) - floor(d * 65025f)
            val r = round((e0 - e1 / 255f).coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
            val g = round((e1 - e2 / 255f).coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
            val b = round(e2.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
            return intArrayOf(r, g, b)
        }

        internal fun unpackDepthRgb(r: Int, g: Int, b: Int): Float =
            (r / 255f) + (g / 255f) / 255f + (b / 255f) / 65025f
    }
}

/**
 * Progressive OpenGL ES 3.0 EGLConfigChooser honoring [preferredSamples] (0 = off, 2 = 2x MSAA, 4 = 4x MSAA).
 * Strictly requires `EGL_OPENGL_ES3_BIT_KHR` (`0x0040`) with no silent fallback to OpenGL ES 2.0.
 */
internal class MsaaEglConfigChooser(
    private val preferredSamples: Int = 4,
    private val onUnsupported: ((String) -> Unit)? = null
) : GLSurfaceView.EGLConfigChooser {

    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val candidates = buildCandidateSpecs(preferredSamples)
        val numConfig = IntArray(1)
        val configs = arrayOfNulls<EGLConfig>(1)
        for (spec in candidates) {
            if (egl.eglChooseConfig(display, spec, configs, 1, numConfig) && numConfig[0] > 0 && configs[0] != null) {
                return configs[0]!!
            }
        }
        val reason = "Устройство не поддерживает конфигурацию EGL для OpenGL ES 3.0"
        onUnsupported?.invoke(reason)
        throw IllegalStateException("No matching OpenGL ES 3.0 EGLConfig found")
    }

    companion object {
        /** Khronos `EGLExt.EGL_OPENGL_ES3_BIT_KHR` constant (safe on API 18+ and pure JVM tests). */
        const val EGL_OPENGL_ES3_BIT_KHR = 0x0040

        internal fun buildCandidateSpecs(preferredSamples: Int): Array<IntArray> {
            val msaa4 = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
                EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 4, EGL10.EGL_NONE
            )
            val msaa2 = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
                EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 2, EGL10.EGL_NONE
            )
            val noMsaa24 = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL10.EGL_NONE
            )
            val noMsaa16 = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL10.EGL_NONE
            )
            val minimal = intArrayOf(
                EGL10.EGL_RED_SIZE, 5, EGL10.EGL_GREEN_SIZE, 6, EGL10.EGL_BLUE_SIZE, 5,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL10.EGL_NONE
            )
            return when {
                preferredSamples >= 4 -> arrayOf(msaa4, msaa2, noMsaa24, noMsaa16, minimal)
                preferredSamples >= 2 -> arrayOf(msaa2, noMsaa24, noMsaa16, minimal)
                else -> arrayOf(noMsaa24, noMsaa16, minimal)
            }
        }
    }
}
