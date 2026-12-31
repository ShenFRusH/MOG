package com.example.gl

import android.graphics.Color
import android.opengl.GLES30
import android.opengl.Matrix

/**
 * OpenGL ES 3.0 Cook-Torrance GGX PBR shader (GLSL ES 300 es) with:
 * - Screen-space cotangent-frame tangent-space normal mapping (core `dFdx`/`dFdy`)
 * - Packed ORM maps (R = AO, G = Roughness, B = Metallic) with rust/brass/gap profiles
 * - Procedural dark-medieval dungeon IBL reflections
 * - World-space macro noise & dampness breakup on stone surfaces
 * - 3x3 PCF soft real-time directional shadow mapping (24-bit RGB packed depth)
 * - Linear-space lighting with ACES filmic tone mapping and radial fog-of-war
 *
 * Also manages an indexed material registry keyed by albedo texture ID and transparently
 * redirects `draw(...)` calls to `activeShadowProgram` during the shadow-map depth pass.
 */
class LitProgram {
    val programId: Int
    val aPos: Int
    val aNormal: Int
    val aUv: Int
    val aColor: Int

    val uMvp: Int
    val uModel: Int
    val uLightSpace: Int
    val uTex: Int
    val uNormalMap: Int
    val uOrmMap: Int
    val uShadowMap: Int
    val uTint: Int
    val uAmbient: Int
    val uFogColor: Int
    val uCameraPos: Int
    val uHeroPos: Int
    val uKeyLightDir: Int
    val uShadowDir: Int
    val uShadowCasterSlot: Int
    val uShadowCasterWeight: Int
    val uLightPos: Int
    val uLightColor: Int
    val uLightRadius: Int
    val uLightCount: Int
    val uLightShaderOpt: Int
    val uNormalMapsEnabled: Int
    val uSpecStrength: Int
    val uHitFlash: Int
    val uFogStart: Int
    val uFogEnd: Int
    val uNormalScale: Int
    val uUseOrmMap: Int
    val uMacroNoise: Int
    val uShadowStrength: Int
    val uShadowTexelSize: Int
    val uAlphaCutoff: Int
    val uMoonIntensity: Int
    val uExposure: Int
    val uMinBrightness: Int
    val uOpacity: Int
    val uCutMode: Int
    val uCutBlend: Int
    val uCutTargetPos: Int
    val uCutParams: Int
    val uCutDebugZone: Int
    val uCutBoxCount: Int
    val uCutBoxRect0: Int
    val uCutBoxRect1: Int
    val uCutBoxRect2: Int
    val uCutBoxRect3: Int
    val uCutBoxBlend: Int
    val uWallMaskTex: Int
    val uWallMaskBounds: Int
    val uWallMaskMaxDist: Int
    val uWallMaskEnabled: Int
    val uOccParams: Int
    val uFillScale: Int
    val uHoundEyeMode: Int

    private var lastCutMode = -1
    private var lastCutBlend = Float.NaN
    private var lastCutBoxCount = -1

    private val defaultFlatNormalId: Int
    private val defaultOrmId: Int

    private var normalMapIds = IntArray(64)
    private var ormMapIds = IntArray(64)
    private var normalScales = FloatArray(64)
    private var useOrm = BooleanArray(64)
    private var useMacro = BooleanArray(64)
    private var lastBoundAlbedo = -1
    var aColorConstReady: Boolean = false

    private val scratchMvp = FloatArray(16)

    /** When non-null, `draw(...)` writes clip-space depth into the active shadow pass instead of lit shading. */
    var activeShadowProgram: ShadowProgram? = null
    var drawCalls: Int = 0
        private set
    var triangleCount: Int = 0
        private set
    var shadowDrawCalls: Int = 0
        private set
    var shadowTriangleCount: Int = 0
        private set

    fun resetDrawCalls() {
        drawCalls = 0
        triangleCount = 0
        shadowDrawCalls = 0
        shadowTriangleCount = 0
    }

    init {
        val vs = compileGlShader(GLES30.GL_VERTEX_SHADER, VERTEX_SRC, "LitVS")
        val fs = compileGlShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SRC, "LitFS")
        programId = linkGlProgram(vs, fs, "LitProgram")

        aPos = GLES30.glGetAttribLocation(programId, "aPos")
        aNormal = GLES30.glGetAttribLocation(programId, "aNormal")
        aUv = GLES30.glGetAttribLocation(programId, "aUv")
        aColor = GLES30.glGetAttribLocation(programId, "aColor")

        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uModel = GLES30.glGetUniformLocation(programId, "uModel")
        uLightSpace = GLES30.glGetUniformLocation(programId, "uLightSpace")
        uTex = GLES30.glGetUniformLocation(programId, "uTex")
        uNormalMap = GLES30.glGetUniformLocation(programId, "uNormalMap")
        uOrmMap = GLES30.glGetUniformLocation(programId, "uOrmMap")
        uShadowMap = GLES30.glGetUniformLocation(programId, "uShadowMap")
        uTint = GLES30.glGetUniformLocation(programId, "uTint")
        uAmbient = GLES30.glGetUniformLocation(programId, "uAmbient")
        uFogColor = GLES30.glGetUniformLocation(programId, "uFogColor")
        uCameraPos = GLES30.glGetUniformLocation(programId, "uCameraPos")
        uHeroPos = GLES30.glGetUniformLocation(programId, "uHeroPos")
        uKeyLightDir = GLES30.glGetUniformLocation(programId, "uKeyLightDir")
        uShadowDir = GLES30.glGetUniformLocation(programId, "uShadowDir")
        uShadowCasterSlot = GLES30.glGetUniformLocation(programId, "uShadowCasterSlot")
        uShadowCasterWeight = GLES30.glGetUniformLocation(programId, "uShadowCasterWeight")
        uLightPos = GLES30.glGetUniformLocation(programId, "uLightPos")
        uLightColor = GLES30.glGetUniformLocation(programId, "uLightColor")
        uLightRadius = GLES30.glGetUniformLocation(programId, "uLightRadius")
        uLightCount = GLES30.glGetUniformLocation(programId, "uLightCount")
        uLightShaderOpt = GLES30.glGetUniformLocation(programId, "uLightShaderOpt")
        uNormalMapsEnabled = GLES30.glGetUniformLocation(programId, "uNormalMapsEnabled")
        uSpecStrength = GLES30.glGetUniformLocation(programId, "uSpecStrength")
        uHitFlash = GLES30.glGetUniformLocation(programId, "uHitFlash")
        uFogStart = GLES30.glGetUniformLocation(programId, "uFogStart")
        uFogEnd = GLES30.glGetUniformLocation(programId, "uFogEnd")
        uNormalScale = GLES30.glGetUniformLocation(programId, "uNormalScale")
        uUseOrmMap = GLES30.glGetUniformLocation(programId, "uUseOrmMap")
        uMacroNoise = GLES30.glGetUniformLocation(programId, "uMacroNoise")
        uShadowStrength = GLES30.glGetUniformLocation(programId, "uShadowStrength")
        uShadowTexelSize = GLES30.glGetUniformLocation(programId, "uShadowTexelSize")
        uAlphaCutoff = GLES30.glGetUniformLocation(programId, "uAlphaCutoff")
        uMoonIntensity = GLES30.glGetUniformLocation(programId, "uMoonIntensity")
        uExposure = GLES30.glGetUniformLocation(programId, "uExposure")
        uMinBrightness = GLES30.glGetUniformLocation(programId, "uMinBrightness")
        uOpacity = GLES30.glGetUniformLocation(programId, "uOpacity")
        uCutMode = GLES30.glGetUniformLocation(programId, "uCutMode")
        uCutBlend = GLES30.glGetUniformLocation(programId, "uCutBlend")
        uCutTargetPos = GLES30.glGetUniformLocation(programId, "uCutTargetPos")
        uCutParams = GLES30.glGetUniformLocation(programId, "uCutParams")
        uCutDebugZone = GLES30.glGetUniformLocation(programId, "uCutDebugZone")
        uCutBoxCount = GLES30.glGetUniformLocation(programId, "uCutBoxCount")
        uCutBoxRect0 = GLES30.glGetUniformLocation(programId, "uCutBoxRect0")
        uCutBoxRect1 = GLES30.glGetUniformLocation(programId, "uCutBoxRect1")
        uCutBoxRect2 = GLES30.glGetUniformLocation(programId, "uCutBoxRect2")
        uCutBoxRect3 = GLES30.glGetUniformLocation(programId, "uCutBoxRect3")
        uCutBoxBlend = GLES30.glGetUniformLocation(programId, "uCutBoxBlend")
        uWallMaskTex = GLES30.glGetUniformLocation(programId, "uWallMaskTex")
        uWallMaskBounds = GLES30.glGetUniformLocation(programId, "uWallMaskBounds")
        uWallMaskMaxDist = GLES30.glGetUniformLocation(programId, "uWallMaskMaxDist")
        uWallMaskEnabled = GLES30.glGetUniformLocation(programId, "uWallMaskEnabled")
        uOccParams = GLES30.glGetUniformLocation(programId, "uOccParams")
        uFillScale = GLES30.glGetUniformLocation(programId, "uFillScale")
        uHoundEyeMode = GLES30.glGetUniformLocation(programId, "uHoundEyeMode")

        defaultFlatNormalId = GlTextureHelper.upload2D(
            GlTextureHelper.createSolidBitmap(1, Color.rgb(128, 128, 255)),
            repeat = true,
            mipmap = false
        )
        defaultOrmId = GlTextureHelper.upload2D(
            GlTextureHelper.createSolidBitmap(1, Color.rgb(255, 200, 0)),
            repeat = true,
            mipmap = false
        )
    }

    /**
     * Associates a paired tangent-space normal map and packed ORM map with `albedoId`.
     * Note that `PbrMapGenerator` already bakes `PbrSurfaceProfile.normalScale` into the normal
     * map, so `normalScale` should normally be `1.0f` (a multiplier on top of the baked map).
     */
    fun registerMaterial(
        albedoId: Int,
        normalId: Int,
        ormId: Int,
        normalScale: Float = 1.0f,
        macroNoise: Boolean = false
    ) {
        if (albedoId <= 0) return
        if (albedoId >= normalMapIds.size) {
            var next = normalMapIds.size
            while (next <= albedoId) next *= 2
            normalMapIds = normalMapIds.copyOf(next)
            ormMapIds = ormMapIds.copyOf(next)
            normalScales = normalScales.copyOf(next)
            useOrm = useOrm.copyOf(next)
            useMacro = useMacro.copyOf(next)
        }
        normalMapIds[albedoId] = normalId
        ormMapIds[albedoId] = ormId
        normalScales[albedoId] = normalScale
        useOrm[albedoId] = ormId != 0
        useMacro[albedoId] = macroNoise
    }

    fun resetFrameState() {
        lastBoundAlbedo = -1
        aColorConstReady = false
        lastCutMode = 0
        lastCutBlend = 0f
        lastCutBoxCount = 0
        GLES30.glUniform1f(uCutMode, 0f)
        GLES30.glUniform1f(uCutBlend, 0f)
        GLES30.glUniform1i(uCutBoxCount, 0)
        GLES30.glUniform4f(uCutParams, 0f, 0f, 0.12f, 0.18f)
        GLES30.glUniform1f(uCutDebugZone, 0f)
        GLES30.glUniform1f(uWallMaskEnabled, 0f)
        GLES30.glUniform4f(uOccParams, 0.025f, 0.02f, 0.12f, 10f)
        GLES30.glUniform1f(uFillScale, -1f)
        GLES30.glUniform1f(uHoundEyeMode, 0f)
    }

    fun setHoundEyeMode(mode: Float) {
        GLES30.glUniform1f(uHoundEyeMode, mode)
    }

    fun invalidateMaterialCache() {
        lastBoundAlbedo = -1
        aColorConstReady = false
    }

    fun setCutCone(
        heroRadiusM: Float,
        screenRadiusM: Float,
        rimM: Float,
        behindGuardM: Float,
        targetX: Float,
        targetY: Float,
        targetZ: Float,
        debugZone: Boolean
    ) {
        GLES30.glUniform3f(uCutTargetPos, targetX, targetY, targetZ)
        GLES30.glUniform4f(
            uCutParams,
            heroRadiusM.coerceAtLeast(0f),
            screenRadiusM.coerceAtLeast(0f),
            rimM.coerceAtLeast(0f),
            behindGuardM.coerceAtLeast(0f)
        )
        GLES30.glUniform1f(uCutDebugZone, if (debugZone) 1f else 0f)
    }

    /** mode: 0 = off, 1 = solid cone cutaway (with back-face void seal), 2 = clip-only cone (thin iron fences). */
    fun setCutMode(mode: Int, blend: Float = 1f) {
        if (lastCutMode != mode) {
            GLES30.glUniform1f(uCutMode, mode.toFloat())
            lastCutMode = mode
        }
        if (mode > 0 && blend != lastCutBlend) {
            GLES30.glUniform1f(uCutBlend, blend.coerceIn(0f, 1f))
            lastCutBlend = blend
        }
    }

    fun setCutBoxes(count: Int, rects: FloatArray? = null, blends: FloatArray? = null) {
        val safeCount = count.coerceIn(0, 4)
        if (safeCount == 0 && lastCutBoxCount == 0) return
        GLES30.glUniform1i(uCutBoxCount, safeCount)
        lastCutBoxCount = safeCount
        if (safeCount > 0 && rects != null && blends != null) {
            GLES30.glUniform4f(uCutBoxRect0, rects[0], rects[1], rects[2], rects[3])
            if (safeCount > 1) GLES30.glUniform4f(uCutBoxRect1, rects[4], rects[5], rects[6], rects[7])
            if (safeCount > 2) GLES30.glUniform4f(uCutBoxRect2, rects[8], rects[9], rects[10], rects[11])
            if (safeCount > 3) GLES30.glUniform4f(uCutBoxRect3, rects[12], rects[13], rects[14], rects[15])
            GLES30.glUniform4f(
                uCutBoxBlend,
                blends[0],
                if (safeCount > 1) blends[1] else 0f,
                if (safeCount > 2) blends[2] else 0f,
                if (safeCount > 3) blends[3] else 0f
            )
        }
    }

    fun setWallLightMask(
        texId: Int,
        originX: Float,
        originZ: Float,
        invSpanX: Float,
        invSpanZ: Float,
        maxDistMeters: Float,
        enabled: Boolean
    ) {
        if (!enabled || texId <= 0) {
            GLES30.glUniform1f(uWallMaskEnabled, 0f)
            return
        }
        GLES30.glUniform1i(uWallMaskTex, 4)
        GLES30.glUniform4f(uWallMaskBounds, originX, originZ, invSpanX, invSpanZ)
        GLES30.glUniform1f(uWallMaskMaxDist, maxDistMeters)
        GLES30.glUniform1f(uWallMaskEnabled, 1f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    fun draw(
        mesh: GlMesh,
        modelMatrix: FloatArray,
        vpMatrix: FloatArray,
        texId: Int,
        r: Float,
        g: Float,
        b: Float,
        spec: Float,
        flash: Float,
        alphaCutoff: Float = 0f,
        opacity: Float = 1f
    ) {
        val sp = activeShadowProgram
        if (sp != null) {
            Matrix.multiplyMM(scratchMvp, 0, vpMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(sp.uMvp, 1, false, scratchMvp, 0)
            mesh.drawShadow(sp)
            shadowDrawCalls++
            shadowTriangleCount += mesh.vertexCount / 3
            return
        }

        bindMaterial(texId)

        Matrix.multiplyMM(scratchMvp, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, scratchMvp, 0)
        GLES30.glUniform3f(uTint, r, g, b)
        GLES30.glUniform1f(uSpecStrength, spec)
        GLES30.glUniform1f(uHitFlash, flash)
        GLES30.glUniform1f(uAlphaCutoff, alphaCutoff)
        GLES30.glUniform1f(uOpacity, opacity)
        mesh.drawLit(this)
        drawCalls++
        triangleCount += mesh.vertexCount / 3
    }

    fun drawBatched(
        mesh: BatchedGlMesh,
        modelMatrix: FloatArray,
        vpMatrix: FloatArray,
        texId: Int,
        r: Float = 1f,
        g: Float = 1f,
        b: Float = 1f,
        spec: Float = 0.08f,
        flash: Float = 0f,
        alphaCutoff: Float = 0f,
        opacity: Float = 1f
    ) {
        if (mesh.vertexCount == 0) return
        val sp = activeShadowProgram
        if (sp != null) {
            Matrix.multiplyMM(scratchMvp, 0, vpMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(sp.uMvp, 1, false, scratchMvp, 0)
            mesh.drawShadow(sp)
            shadowDrawCalls++
            shadowTriangleCount += mesh.vertexCount / 3
            return
        }

        bindMaterial(texId)

        Matrix.multiplyMM(scratchMvp, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, scratchMvp, 0)
        GLES30.glUniform3f(uTint, r, g, b)
        GLES30.glUniform1f(uSpecStrength, spec)
        GLES30.glUniform1f(uHitFlash, flash)
        GLES30.glUniform1f(uAlphaCutoff, alphaCutoff)
        GLES30.glUniform1f(uOpacity, opacity)
        mesh.drawLit(this)
        drawCalls++
        triangleCount += mesh.vertexCount / 3
    }

    private fun bindMaterial(texId: Int) {
        if (texId != lastBoundAlbedo) {
            val hasEntry = texId > 0 && texId < normalMapIds.size
            val nId = if (hasEntry && normalMapIds[texId] != 0) normalMapIds[texId] else defaultFlatNormalId
            val oId = if (hasEntry && ormMapIds[texId] != 0) ormMapIds[texId] else defaultOrmId
            val nScale = if (hasEntry) normalScales[texId] else 0f
            val hasOrm = hasEntry && useOrm[texId]
            val macro = hasEntry && useMacro[texId]

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, nId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, oId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

            GLES30.glUniform1f(uNormalScale, nScale)
            GLES30.glUniform1f(uUseOrmMap, if (hasOrm) 1f else 0f)
            GLES30.glUniform1f(uMacroNoise, if (macro) 1f else 0f)
            lastBoundAlbedo = texId
        }
    }

    fun dispose() {
        val ids = intArrayOf(defaultFlatNormalId, defaultOrmId)
        GlTextureHelper.deleteTextures(ids)
        if (programId != 0) GLES30.glDeleteProgram(programId)
    }

    companion object {
        const val MAX_LIGHTS = 8
        internal const val VERTEX_SRC = """#version 300 es
            in vec3 aPos;
            in vec3 aNormal;
            in vec2 aUv;
            in vec3 aColor;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform mat4 uLightSpace;
            uniform float uCutMode;
            uniform float uCutBlend;
            uniform int uCutBoxCount;
            uniform vec4 uCutBoxRect0;
            uniform vec4 uCutBoxRect1;
            uniform vec4 uCutBoxRect2;
            uniform vec4 uCutBoxRect3;
            uniform vec4 uCutBoxBlend;
            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec2 vUv;
            out vec3 vColor;
            out vec4 vLightSpacePos;
            out float vCutBlend;
            out vec3 vLocalPos;
            out float vHoundHeadBone;
            void main() {
                vec4 wp = uModel * vec4(aPos, 1.0);
                vec3 wn = (uModel * vec4(aNormal, 0.0)).xyz;
                float wnLen = max(length(wn), 0.0001);
                vec3 unitN = wn / wnLen;
                float cutB = 0.0;

                if (uCutMode > 0.5) {
                    if (uCutBoxCount <= 0) {
                        cutB = uCutBlend;
                    } else {
                        if (wp.x >= uCutBoxRect0.x && wp.x <= uCutBoxRect0.z && wp.z >= uCutBoxRect0.y && wp.z <= uCutBoxRect0.w) cutB = max(cutB, uCutBoxBlend.x);
                        if (uCutBoxCount > 1 && wp.x >= uCutBoxRect1.x && wp.x <= uCutBoxRect1.z && wp.z >= uCutBoxRect1.y && wp.z <= uCutBoxRect1.w) cutB = max(cutB, uCutBoxBlend.y);
                        if (uCutBoxCount > 2 && wp.x >= uCutBoxRect2.x && wp.x <= uCutBoxRect2.z && wp.z >= uCutBoxRect2.y && wp.z <= uCutBoxRect2.w) cutB = max(cutB, uCutBoxBlend.z);
                        if (uCutBoxCount > 3 && wp.x >= uCutBoxRect3.x && wp.x <= uCutBoxRect3.z && wp.z >= uCutBoxRect3.y && wp.z <= uCutBoxRect3.w) cutB = max(cutB, uCutBoxBlend.w);
                    }
                }

                vWorldPos = wp.xyz;
                vNormal = unitN;
                vUv = aUv;
                vColor = aColor;
                vLightSpacePos = uLightSpace * wp;
                vCutBlend = cutB;
                vLocalPos = aPos;
                vHoundHeadBone = 0.0;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        internal const val FRAGMENT_SRC = """#version 300 es
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

const float PI = 3.14159265;

uniform sampler2D uTex;
uniform sampler2D uNormalMap;
uniform sampler2D uOrmMap;
uniform sampler2D uShadowMap;

uniform vec3 uTint;
uniform vec3 uAmbient;
uniform vec3 uFogColor;
uniform vec3 uCameraPos;
uniform vec3 uHeroPos;
uniform vec3 uKeyLightDir;
uniform vec3 uShadowDir;
uniform float uShadowCasterSlot;
uniform float uShadowCasterWeight;
uniform vec3 uLightPos[8];
uniform vec3 uLightColor[8];
uniform float uLightRadius[8];
uniform int uLightCount;
uniform float uLightShaderOpt;
uniform float uNormalMapsEnabled;
uniform float uSpecStrength;
uniform float uHitFlash;
uniform float uFogStart;
uniform float uFogEnd;
uniform float uNormalScale;
uniform float uUseOrmMap;
uniform float uMacroNoise;
uniform float uShadowStrength;
uniform float uShadowTexelSize;
uniform float uAlphaCutoff;
uniform float uMoonIntensity;
uniform float uExposure;
uniform float uMinBrightness;
uniform float uOpacity;
uniform float uCutMode;
uniform vec3 uCutTargetPos;
uniform vec4 uCutParams;
uniform float uCutDebugZone;
uniform sampler2D uWallMaskTex;
uniform vec4 uWallMaskBounds;
uniform float uWallMaskMaxDist;
uniform float uWallMaskEnabled;
uniform vec4 uOccParams; // x=minAtt, y=smoothLo, z=smoothHi, w=maxSteps
uniform float uFillScale; // <0 means auto from uMoonIntensity
uniform float uHoundEyeMode; // 0 = off, 1 = hound head (static), 2 = skinned hound (head bone=1)

in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in vec3 vColor;
in vec4 vLightSpacePos;
in float vCutBlend;
in vec3 vLocalPos;
in float vHoundHeadBone;
out vec4 fragColor;

float sampleLightWallOcclusion(vec2 fragXZ, vec2 normalXZ, vec2 lightXZ) {
    if (uWallMaskEnabled < 0.5) return 1.0;
    vec2 toL = lightXZ - fragXZ;
    float distXZ = length(toL);
    if (distXZ < 0.25) return 1.0;
    vec2 dir = toL / distXZ;
    vec2 startXZ = fragXZ + dir * 0.16 + normalXZ * 0.14;
    float travel = max(distXZ - 0.16, 0.0);
    float t = 0.08;
    float minVis = 1.0;
    float sLo = max(uOccParams.y, 0.0);
    float sHi = max(uOccParams.z, sLo + 0.005);
    int maxSteps = int(clamp(uOccParams.w + 0.5, 4.0, 16.0));
    for (int s = 0; s < 16; s++) {
        if (s >= maxSteps || t >= travel) return minVis;
        vec2 p = startXZ + dir * t;
        vec2 uv = (p - uWallMaskBounds.xy) * uWallMaskBounds.zw;
        if (uv.x >= 0.0 && uv.x <= 1.0 && uv.y >= 0.0 && uv.y <= 1.0) {
            float dWall = texture(uWallMaskTex, uv).r * uWallMaskMaxDist;
            minVis = min(minVis, smoothstep(sLo, sHi, dWall));
            if (minVis <= 0.005) return 0.0;
            t += max(dWall * 0.90, 0.20);
        } else {
            t += 0.65;
        }
    }
    return minVis;
}

float hash21(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

vec3 perturbNormal(vec3 N, vec3 p, vec2 uv, vec3 mapN) {
    vec3 dp1 = dFdx(p);
    vec3 dp2 = dFdy(p);
    vec2 duv1 = dFdx(uv);
    vec2 duv2 = dFdy(uv);
    vec3 dp2perp = cross(dp2, N);
    vec3 dp1perp = cross(N, dp1);
    vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
    vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
    float invmax = inversesqrt(max(max(dot(T, T), dot(B, B)), 0.0000001));
    mat3 TBN = mat3(T * invmax, B * invmax, N);
    vec3 pn = TBN * mapN;
    return pn / max(length(pn), 0.0001);
}

float distributionGGX(float ndh, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float denom = ndh * ndh * (a2 - 1.0) + 1.0;
    return a2 / max(PI * denom * denom, 0.00001);
}

float geometrySchlickGGX(float ndv, float k) {
    return ndv / max(ndv * (1.0 - k) + k, 0.00001);
}

float geometrySmith(float ndv, float ndl, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) / 8.0;
    return geometrySchlickGGX(ndv, k) * geometrySchlickGGX(ndl, k);
}

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    float u = clamp(1.0 - cosTheta, 0.0, 1.0);
    float u2 = u * u;
    return F0 + (1.0 - F0) * (u2 * u2 * u);
}

vec3 fresnelSchlickRoughness(float cosTheta, vec3 F0, float roughness) {
    float u = clamp(1.0 - cosTheta, 0.0, 1.0);
    float u2 = u * u;
    return F0 + (max(vec3(1.0 - roughness), F0) - F0) * (u2 * u2 * u);
}

float unpackDepth(vec3 rgb) {
    return dot(rgb, vec3(1.0, 1.0 / 255.0, 1.0 / 65025.0));
}

float sampleShadow(float ndlShadow) {
    if (uShadowStrength <= 0.001) return 1.0;
    vec3 proj = vLightSpacePos.xyz / max(vLightSpacePos.w, 0.0001) * 0.5 + 0.5;
    if (proj.z >= 0.998 || proj.z <= 0.001) return 1.0;
    vec2 edgeD = abs(proj.xy - vec2(0.5)) * 2.0;
    float edge = max(edgeD.x, edgeD.y);
    if (edge >= 1.0) return 1.0;

    float bias = max(0.0068 * (1.0 - ndlShadow), 0.0024);
    float current = proj.z - bias;
    float o = uShadowTexelSize * 0.85;
    float litSum = 0.0;
    litSum += (current <= unpackDepth(texture(uShadowMap, proj.xy + vec2(-o, -o)).rgb)) ? 1.0 : 0.0;
    litSum += (current <= unpackDepth(texture(uShadowMap, proj.xy + vec2( o, -o)).rgb)) ? 1.0 : 0.0;
    litSum += (current <= unpackDepth(texture(uShadowMap, proj.xy + vec2(-o,  o)).rgb)) ? 1.0 : 0.0;
    litSum += (current <= unpackDepth(texture(uShadowMap, proj.xy + vec2( o,  o)).rgb)) ? 1.0 : 0.0;
    float pcf = litSum * 0.25;
    float fade = 1.0 - smoothstep(0.76, 0.98, edge);
    float shadow = mix(1.0 - uShadowStrength, 1.0, pcf);
    return mix(1.0, shadow, fade);
}

vec3 sampleDungeonEnv(vec3 R, float roughness, vec3 ambLin) {
    float up = clamp(R.y * 0.5 + 0.5, 0.0, 1.0);
    vec3 floorCol = ambLin * vec3(0.70, 0.52, 0.38) + vec3(0.025, 0.015, 0.009);
    vec3 horizCol = ambLin * vec3(1.18, 0.94, 0.72) + vec3(0.055, 0.036, 0.022);
    vec3 vaultCol = ambLin * vec3(0.92, 1.06, 1.32) + vec3(0.032, 0.044, 0.068);
    vec3 env = mix(floorCol, horizCol, smoothstep(0.0, 0.52, up));
    env = mix(env, vaultCol, smoothstep(0.48, 1.0, up));
    // Soft broad warm glaze on grazing reflections so forged steel & brass read cleanly
    float band = pow(max(1.0 - abs(R.y), 0.0001), mix(6.0, 1.6, roughness));
    env += vec3(0.11, 0.072, 0.040) * band * (1.0 - roughness * 0.65);
    return env;
}

vec3 acesFilm(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

void main() {
    float cutRimFactor = 0.0;
    bool cutBackCore = false;
    if (uCutMode > 0.5 && vCutBlend > 0.002 && (uCutParams.x > 0.01 || uCutParams.y > 0.01)) {
        vec3 ray = uCutTargetPos - uCameraPos;
        float segLen = max(length(ray), 0.001);
        vec3 rayDir = ray / segLen;
        vec3 rel = vWorldPos - uCameraPos;
        float proj = dot(rel, rayDir);
        float maxProj = segLen - uCutParams.w;
        if (proj >= 0.25 && proj <= maxProj) {
            vec3 perp = rel - rayDir * proj;
            float dCone = length(perp);
            float tAlong = clamp(proj / segLen, 0.0, 1.0);
            float sBlend = vCutBlend * vCutBlend * (3.0 - 2.0 * vCutBlend);
            float coneRadius = mix(uCutParams.y, uCutParams.x, tAlong);
            float activeR = coneRadius * sBlend;
            if (dCone < activeR) {
                discard;
            }
            if (uCutMode < 1.5 && !gl_FrontFacing) {
                if (dCone < activeR + 1.10) {
                    cutBackCore = true;
                } else {
                    discard;
                }
            } else if (uCutMode < 1.5 && uCutParams.z > 0.002 && dCone < activeR + uCutParams.z) {
                cutRimFactor = 1.0 - smoothstep(activeR, activeR + uCutParams.z, dCone);
            }
        } else if (uCutMode < 1.5 && !gl_FrontFacing) {
            discard;
        }
    } else if (uCutMode > 0.5 && uCutMode < 1.5 && !gl_FrontFacing) {
        discard;
    }
    vec4 texel = texture(uTex, vUv);
    if (uAlphaCutoff > 0.001 && texel.a < uAlphaCutoff) discard;
    if (cutBackCore) {
        vec3 coreCol = vec3(0.068, 0.072, 0.084) * (0.65 + 0.35 * texel.rgb) * (vec3(0.75) + uAmbient * 2.0) * uExposure;
        coreCol = sqrt(max(acesFilm(coreCol), vec3(0.0)));
        float coreDist = length(vWorldPos.xz - uHeroPos.xz);
        float coreFog = clamp((coreDist - uFogStart) / max(uFogEnd - uFogStart, 0.1), 0.0, 1.0);
        coreFog = coreFog * coreFog * (3.0 - 2.0 * coreFog);
        coreCol = mix(coreCol, uFogColor, coreFog);
        if (uCutDebugZone > 0.5) {
            coreCol = mix(coreCol, vec3(0.98, 0.24, 0.14), 0.65);
        }
        fragColor = vec4(coreCol, uOpacity);
        return;
    }
    vec3 albedoSrgb = clamp(texel.rgb * uTint * vColor, 0.0, 1.0);
    vec3 albedo = albedoSrgb * albedoSrgb;

    vec3 geomN = normalize(vNormal);
    vec3 toCam = uCameraPos - vWorldPos;
    float camDistSq = dot(toCam, toCam);
    vec3 N = geomN;
    if (uNormalMapsEnabled > 0.5 && uNormalScale > 0.001 && camDistSq < 400.0) {
        vec3 mapN = texture(uNormalMap, vUv).xyz * 2.0 - 1.0;
        mapN.xy *= uNormalScale;
        N = perturbNormal(geomN, vWorldPos, vUv, normalize(mapN));
    }

    float texAo = 1.0;
    float roughness = 0.78;
    float metallic = 0.0;
    if (uUseOrmMap > 0.5) {
        vec3 orm = texture(uOrmMap, vUv).rgb;
        texAo = orm.r;
        roughness = clamp(orm.g, 0.08, 0.98);
        metallic = clamp(orm.b, 0.0, 1.0);
    } else {
        float sp = clamp(uSpecStrength, 0.0, 1.0);
        roughness = clamp(mix(0.86, 0.24, sp), 0.12, 0.95);
        metallic = smoothstep(0.32, 0.72, sp) * 0.85;
    }

    // World-space macro variation & dampness patches to break up stone tile repetition
    if (uMacroNoise > 0.5) {
        vec2 nCoord = vWorldPos.xz * 0.34 + vec2(vWorldPos.y * 0.27);
        float n1 = valueNoise(nCoord);
        float n2 = valueNoise(nCoord * 2.3 + vec2(17.1, 31.7));
        float macro = n1 * 0.65 + n2 * 0.35;
        albedo *= mix(0.76, 1.18, macro);
        float damp = smoothstep(0.56, 0.84, n1) * clamp(1.25 - vWorldPos.y * 0.55, 0.0, 1.0);
        roughness = clamp(roughness - damp * 0.26, 0.18, 0.96);
        albedo *= (1.0 - damp * 0.16);
    }

    vec3 V = toCam * inversesqrt(max(camDistSq, 0.00001));
    float ndv = max(dot(N, V), 0.001);

    // Lift metallic F0 floor slightly so dark forged steel keeps authentic metallic glint
    vec3 metalF0 = max(albedo, vec3(0.18));
    vec3 F0 = mix(vec3(0.04), metalF0, metallic);

    vec3 ambLin = uAmbient;

    // 1. Directional moonlight/vault key light modulated by shadow only when moon owns the shadow map
    vec3 keyL = normalize(uKeyLightDir);
    vec3 shadowL = normalize(uShadowDir);
    float ndlKey = max(dot(N, keyL), 0.0);
    float shadow = sampleShadow(max(dot(geomN, shadowL), 0.0));
    float moonShadow = mix(1.0, shadow, clamp(1.0 - uShadowCasterWeight, 0.0, 1.0));

    vec3 keyRadiance = vec3(0.62, 0.72, 0.94) * uMoonIntensity * moonShadow;
    vec3 Lo = vec3(0.0);
    if (ndlKey > 0.001) {
        vec3 H = normalize(V + keyL);
        float ndh = max(dot(N, H), 0.0);
        float hdv = max(dot(H, V), 0.0);
        float NDF = distributionGGX(ndh, roughness);
        float G = geometrySmith(ndv, ndlKey, roughness);
        vec3 F = fresnelSchlick(hdv, F0);
        vec3 spec = (NDF * G * F) / max(4.0 * ndv * ndlKey, 0.0001);
        vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
        Lo += (kD * albedo / PI + spec) * keyRadiance * ndlKey;
    }

    // 2. Eight dynamic point lights: hero torch + nearest lit environment torches
    vec3 warmBounce = vec3(0.0);
    float lightScale = 4.4;
    for (int i = 0; i < 8; i++) {
        if (uLightShaderOpt > 0.5 && i >= uLightCount) break;
        float rad = uLightRadius[i];
        if (rad > 0.01) {
            vec3 toL = uLightPos[i] - vWorldPos;
            float distSq = dot(toL, toL);
            if (distSq < rad * rad) {
                float dist = sqrt(distSq);
                vec3 L = toL / max(dist, 0.001);
                float normD = dist / rad;
                float s = clamp(1.0 - normD, 0.0, 1.0);
                float att = (s * s * (3.0 - 2.0 * s)) / (1.0 + normD * normD * 1.45);

                // Apply directional shadow only to the actual shadow-casting brazier slot (never to held torch)
                float casterAmt = (uShadowCasterWeight > 0.001 && abs(float(i) - uShadowCasterSlot) < 0.5) ? uShadowCasterWeight : 0.0;
                float ptShadow = mix(1.0, shadow, casterAmt);
                float wallOcc = (att > uOccParams.x) ? sampleLightWallOcclusion(vWorldPos.xz, geomN.xz, uLightPos[i].xz) : 0.0;

                vec3 lColLin = uLightColor[i];
                vec3 radiance = lColLin * lightScale * att * ptShadow * wallOcc;

                float ndl = max(dot(N, L), 0.0);
                // Mild wrap diffuse prevents dead-black vertical faces right beside a flickering torch
                float wrap = (dot(N, L) + 0.16) / 1.16;
                float diffFactor = max(ndl, max(wrap, 0.0) * 0.45);

                vec3 H = normalize(V + L);
                float ndh = max(dot(N, H), 0.0);
                float hdv = max(dot(H, V), 0.0);
                float NDF = distributionGGX(ndh, roughness);
                float G = geometrySmith(ndv, max(ndl, 0.001), roughness);
                vec3 F = fresnelSchlick(hdv, F0);
                vec3 spec = (NDF * G * F) / max(4.0 * ndv * max(ndl, 0.05), 0.0001);
                vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);

                Lo += (kD * albedo / PI) * radiance * diffFactor + spec * radiance * ndl;

                float bounceMask = clamp(1.0 - N.y * 0.65, 0.20, 1.0) * clamp(1.25 - vWorldPos.y * 0.45, 0.10, 1.0);
                warmBounce += lColLin * att * wallOcc * bounceMask * 0.055;
            }
        }
    }

    // 3. Hemisphere ambient diffuse + procedural dungeon IBL specular reflection
    float hemi = clamp(N.y * 0.5 + 0.5, 0.0, 1.0);
    vec3 hemiTint = mix(vec3(0.76, 0.64, 0.56), vec3(0.88, 0.96, 1.12), hemi);
    vec3 fillL = normalize(vec3(0.55, 0.42, 0.72));
    float fillDiff = max(dot(N, fillL), 0.0);
    vec3 F_ibl = fresnelSchlickRoughness(ndv, F0, roughness);
    vec3 kD_ibl = (vec3(1.0) - F_ibl) * (1.0 - metallic);

    float fillScale = (uFillScale >= 0.0) ? uFillScale : clamp(uMoonIntensity * 3.0, 0.18, 1.0);
    vec3 irradiance = ambLin * hemiTint * (0.90 + 0.10 * shadow) + vec3(0.022, 0.030, 0.048) * fillDiff * fillScale + warmBounce;
    vec3 R = reflect(-V, N);
    vec3 prefiltered = sampleDungeonEnv(R, roughness, ambLin);
    float specAtten = mix(1.0, 0.30, roughness * roughness);
    float heightAo = clamp(0.78 + vWorldPos.y * 0.16, 0.78, 1.04);
    float ao = clamp(texAo * heightAo, 0.12, 1.04);

    vec3 ambient = (kD_ibl * albedo * irradiance + F_ibl * prefiltered * specAtten * (0.76 + 0.24 * shadow)) * ao;
    vec3 color = ambient + Lo * (0.55 + 0.45 * texAo);
    // Minimum brightness floor (prevents dead-black patches under moonlight)
    color = max(color, albedo * uMinBrightness);
    color *= uExposure;

    // ACES filmic tone mapping & linear -> sRGB
    color = acesFilm(color);
    color = sqrt(max(color, vec3(0.0)));

    // Restrained warm impact flash
    color = mix(color, vec3(0.86, 0.78, 0.70), clamp(uHitFlash * 0.50, 0.0, 0.50));

    // Emissive glowing red hound eyes (pure shader mask, zero extra geometry)
    if (uHoundEyeMode > 0.5) {
        float activeHead = (uHoundEyeMode < 1.5) ? 1.0 : vHoundHeadBone;
        if (activeHead > 0.5 && vLocalPos.z > 0.056 && vLocalPos.z < 0.125) {
            vec2 eyeDelta = vec2(abs(vLocalPos.x) - 0.050, vLocalPos.y - 0.036);
            float eyeDist = length(eyeDelta * vec2(1.0, 1.35));
            float eyeCore = 1.0 - smoothstep(0.011, 0.022, eyeDist);
            float eyeHalo = (1.0 - smoothstep(0.015, 0.032, eyeDist)) * 0.35;
            color = mix(color, vec3(0.98, 0.09, 0.04), clamp(eyeCore * 0.96, 0.0, 0.96));
            color += vec3(0.62, 0.03, 0.01) * eyeHalo;
        }
    }

    // Radial fog-of-war centered around hero (blended in sRGB to match glClearColor)
    float heroDist = length(vWorldPos.xz - uHeroPos.xz);
    float fogFactor = clamp((heroDist - uFogStart) / max(uFogEnd - uFogStart, 0.1), 0.0, 1.0);
    fogFactor = fogFactor * fogFactor * (3.0 - 2.0 * fogFactor);
    if (cutRimFactor > 0.002) {
        vec3 rimCol = mix(vec3(0.055, 0.060, 0.072), vec3(0.98, 0.24, 0.14), step(0.5, uCutDebugZone));
        color = mix(color, rimCol, cutRimFactor * 0.85);
    }
    color = mix(color, uFogColor, fogFactor);

    fragColor = vec4(color, uOpacity);
}
"""
    }
}

/**
 * OpenGL ES 3.0 vertex-skinned PBR shader (GLSL ES 300 es) with 16 bone matrices
 * (`uBoneMatrices[16]`, 84 vertex uniform vec4s total <= 128 GLES minimum) and dual-bone
 * linear blend skinning (`aBoneIndex`, `aBoneIndex2`, `aBoneWeight`). Reuses
 * [LitProgram.FRAGMENT_SRC] verbatim for identical lighting, normal/ORM, fog, and shadow look.
 */
class SkinnedLitProgram {
    val programId: Int
    val aPos: Int
    val aNormal: Int
    val aUv: Int
    val aColor: Int
    val aBoneIndex: Int
    val aBoneIndex2: Int
    val aBoneWeight: Int

    val uMvp: Int
    val uModel: Int
    val uLightSpace: Int
    val uBoneMatrices: Int
    val uTex: Int
    val uNormalMap: Int
    val uOrmMap: Int
    val uShadowMap: Int
    val uTint: Int
    val uAmbient: Int
    val uFogColor: Int
    val uCameraPos: Int
    val uHeroPos: Int
    val uKeyLightDir: Int
    val uShadowDir: Int
    val uShadowCasterSlot: Int
    val uShadowCasterWeight: Int
    val uLightPos: Int
    val uLightColor: Int
    val uLightRadius: Int
    val uLightCount: Int
    val uLightShaderOpt: Int
    val uNormalMapsEnabled: Int
    val uSpecStrength: Int
    val uHitFlash: Int
    val uFogStart: Int
    val uFogEnd: Int
    val uNormalScale: Int
    val uUseOrmMap: Int
    val uMacroNoise: Int
    val uShadowStrength: Int
    val uShadowTexelSize: Int
    val uAlphaCutoff: Int
    val uMoonIntensity: Int
    val uExposure: Int
    val uMinBrightness: Int
    val uOpacity: Int
    val uCutMode: Int
    val uCutBlend: Int
    val uCutTargetPos: Int
    val uCutParams: Int
    val uCutDebugZone: Int
    val uCutBoxCount: Int
    val uCutBoxRect0: Int
    val uCutBoxRect1: Int
    val uCutBoxRect2: Int
    val uCutBoxRect3: Int
    val uCutBoxBlend: Int
    val uWallMaskTex: Int
    val uWallMaskBounds: Int
    val uWallMaskMaxDist: Int
    val uWallMaskEnabled: Int
    val uOccParams: Int
    val uFillScale: Int
    val uHoundEyeMode: Int

    private var lastCutMode = -1
    private var lastCutBlend = Float.NaN
    private var lastCutBoxCount = -1

    private val defaultFlatNormalId: Int
    private val defaultOrmId: Int

    private var normalMapIds = IntArray(64)
    private var ormMapIds = IntArray(64)
    private var normalScales = FloatArray(64)
    private var useOrm = BooleanArray(64)
    private var useMacro = BooleanArray(64)
    private var lastBoundAlbedo = -1

    private val scratchMvp = FloatArray(16)

    /** When non-null, `draw(...)` renders into the skinned shadow pass instead of lit shading. */
    var activeShadowProgram: SkinnedShadowProgram? = null
    var drawCalls: Int = 0
        private set
    var triangleCount: Int = 0
        private set
    var shadowDrawCalls: Int = 0
        private set
    var shadowTriangleCount: Int = 0
        private set

    fun resetDrawCalls() {
        drawCalls = 0
        triangleCount = 0
        shadowDrawCalls = 0
        shadowTriangleCount = 0
    }

    init {
        val vs = compileGlShader(GLES30.GL_VERTEX_SHADER, VERTEX_SRC, "SkinnedLitVS")
        val fs = compileGlShader(GLES30.GL_FRAGMENT_SHADER, LitProgram.FRAGMENT_SRC, "SkinnedLitFS")
        programId = linkGlProgram(vs, fs, "SkinnedLitProgram")

        aPos = GLES30.glGetAttribLocation(programId, "aPos")
        aNormal = GLES30.glGetAttribLocation(programId, "aNormal")
        aUv = GLES30.glGetAttribLocation(programId, "aUv")
        aColor = GLES30.glGetAttribLocation(programId, "aColor")
        aBoneIndex = GLES30.glGetAttribLocation(programId, "aBoneIndex")
        aBoneIndex2 = GLES30.glGetAttribLocation(programId, "aBoneIndex2")
        aBoneWeight = GLES30.glGetAttribLocation(programId, "aBoneWeight")

        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uModel = GLES30.glGetUniformLocation(programId, "uModel")
        uLightSpace = GLES30.glGetUniformLocation(programId, "uLightSpace")
        uBoneMatrices = GLES30.glGetUniformLocation(programId, "uBoneMatrices[0]")
        uTex = GLES30.glGetUniformLocation(programId, "uTex")
        uNormalMap = GLES30.glGetUniformLocation(programId, "uNormalMap")
        uOrmMap = GLES30.glGetUniformLocation(programId, "uOrmMap")
        uShadowMap = GLES30.glGetUniformLocation(programId, "uShadowMap")
        uTint = GLES30.glGetUniformLocation(programId, "uTint")
        uAmbient = GLES30.glGetUniformLocation(programId, "uAmbient")
        uFogColor = GLES30.glGetUniformLocation(programId, "uFogColor")
        uCameraPos = GLES30.glGetUniformLocation(programId, "uCameraPos")
        uHeroPos = GLES30.glGetUniformLocation(programId, "uHeroPos")
        uKeyLightDir = GLES30.glGetUniformLocation(programId, "uKeyLightDir")
        uShadowDir = GLES30.glGetUniformLocation(programId, "uShadowDir")
        uShadowCasterSlot = GLES30.glGetUniformLocation(programId, "uShadowCasterSlot")
        uShadowCasterWeight = GLES30.glGetUniformLocation(programId, "uShadowCasterWeight")
        uLightPos = GLES30.glGetUniformLocation(programId, "uLightPos")
        uLightColor = GLES30.glGetUniformLocation(programId, "uLightColor")
        uLightRadius = GLES30.glGetUniformLocation(programId, "uLightRadius")
        uLightCount = GLES30.glGetUniformLocation(programId, "uLightCount")
        uLightShaderOpt = GLES30.glGetUniformLocation(programId, "uLightShaderOpt")
        uNormalMapsEnabled = GLES30.glGetUniformLocation(programId, "uNormalMapsEnabled")
        uSpecStrength = GLES30.glGetUniformLocation(programId, "uSpecStrength")
        uHitFlash = GLES30.glGetUniformLocation(programId, "uHitFlash")
        uFogStart = GLES30.glGetUniformLocation(programId, "uFogStart")
        uFogEnd = GLES30.glGetUniformLocation(programId, "uFogEnd")
        uNormalScale = GLES30.glGetUniformLocation(programId, "uNormalScale")
        uUseOrmMap = GLES30.glGetUniformLocation(programId, "uUseOrmMap")
        uMacroNoise = GLES30.glGetUniformLocation(programId, "uMacroNoise")
        uShadowStrength = GLES30.glGetUniformLocation(programId, "uShadowStrength")
        uShadowTexelSize = GLES30.glGetUniformLocation(programId, "uShadowTexelSize")
        uAlphaCutoff = GLES30.glGetUniformLocation(programId, "uAlphaCutoff")
        uMoonIntensity = GLES30.glGetUniformLocation(programId, "uMoonIntensity")
        uExposure = GLES30.glGetUniformLocation(programId, "uExposure")
        uMinBrightness = GLES30.glGetUniformLocation(programId, "uMinBrightness")
        uOpacity = GLES30.glGetUniformLocation(programId, "uOpacity")
        uCutMode = GLES30.glGetUniformLocation(programId, "uCutMode")
        uCutBlend = GLES30.glGetUniformLocation(programId, "uCutBlend")
        uCutTargetPos = GLES30.glGetUniformLocation(programId, "uCutTargetPos")
        uCutParams = GLES30.glGetUniformLocation(programId, "uCutParams")
        uCutDebugZone = GLES30.glGetUniformLocation(programId, "uCutDebugZone")
        uCutBoxCount = GLES30.glGetUniformLocation(programId, "uCutBoxCount")
        uCutBoxRect0 = GLES30.glGetUniformLocation(programId, "uCutBoxRect0")
        uCutBoxRect1 = GLES30.glGetUniformLocation(programId, "uCutBoxRect1")
        uCutBoxRect2 = GLES30.glGetUniformLocation(programId, "uCutBoxRect2")
        uCutBoxRect3 = GLES30.glGetUniformLocation(programId, "uCutBoxRect3")
        uCutBoxBlend = GLES30.glGetUniformLocation(programId, "uCutBoxBlend")
        uWallMaskTex = GLES30.glGetUniformLocation(programId, "uWallMaskTex")
        uWallMaskBounds = GLES30.glGetUniformLocation(programId, "uWallMaskBounds")
        uWallMaskMaxDist = GLES30.glGetUniformLocation(programId, "uWallMaskMaxDist")
        uWallMaskEnabled = GLES30.glGetUniformLocation(programId, "uWallMaskEnabled")
        uOccParams = GLES30.glGetUniformLocation(programId, "uOccParams")
        uFillScale = GLES30.glGetUniformLocation(programId, "uFillScale")
        uHoundEyeMode = GLES30.glGetUniformLocation(programId, "uHoundEyeMode")

        defaultFlatNormalId = GlTextureHelper.upload2D(
            GlTextureHelper.createSolidBitmap(1, Color.rgb(128, 128, 255)),
            repeat = true,
            mipmap = false
        )
        defaultOrmId = GlTextureHelper.upload2D(
            GlTextureHelper.createSolidBitmap(1, Color.rgb(255, 200, 0)),
            repeat = true,
            mipmap = false
        )
    }

    fun registerMaterial(
        albedoId: Int,
        normalId: Int,
        ormId: Int,
        normalScale: Float = 1.0f,
        macroNoise: Boolean = false
    ) {
        if (albedoId <= 0) return
        if (albedoId >= normalMapIds.size) {
            var next = normalMapIds.size
            while (next <= albedoId) next *= 2
            normalMapIds = normalMapIds.copyOf(next)
            ormMapIds = ormMapIds.copyOf(next)
            normalScales = normalScales.copyOf(next)
            useOrm = useOrm.copyOf(next)
            useMacro = useMacro.copyOf(next)
        }
        normalMapIds[albedoId] = normalId
        ormMapIds[albedoId] = ormId
        normalScales[albedoId] = normalScale
        useOrm[albedoId] = ormId != 0
        useMacro[albedoId] = macroNoise
    }

    fun resetFrameState() {
        lastBoundAlbedo = -1
        lastCutMode = 0
        lastCutBlend = 0f
        lastCutBoxCount = 0
        GLES30.glUniform1f(uCutMode, 0f)
        GLES30.glUniform1f(uCutBlend, 0f)
        GLES30.glUniform1i(uCutBoxCount, 0)
        GLES30.glUniform4f(uCutParams, 0f, 0f, 0.12f, 0.18f)
        GLES30.glUniform1f(uCutDebugZone, 0f)
        GLES30.glUniform1f(uWallMaskEnabled, 0f)
        GLES30.glUniform4f(uOccParams, 0.025f, 0.02f, 0.12f, 10f)
        GLES30.glUniform1f(uFillScale, -1f)
        GLES30.glUniform1f(uHoundEyeMode, 0f)
    }

    fun setHoundEyeMode(mode: Float) {
        GLES30.glUniform1f(uHoundEyeMode, mode)
    }

    fun invalidateMaterialCache() {
        lastBoundAlbedo = -1
    }

    fun setCutCone(
        heroRadiusM: Float,
        screenRadiusM: Float,
        rimM: Float,
        behindGuardM: Float,
        targetX: Float,
        targetY: Float,
        targetZ: Float,
        debugZone: Boolean
    ) {
        GLES30.glUniform3f(uCutTargetPos, targetX, targetY, targetZ)
        GLES30.glUniform4f(
            uCutParams,
            heroRadiusM.coerceAtLeast(0f),
            screenRadiusM.coerceAtLeast(0f),
            rimM.coerceAtLeast(0f),
            behindGuardM.coerceAtLeast(0f)
        )
        GLES30.glUniform1f(uCutDebugZone, if (debugZone) 1f else 0f)
    }

    fun setCutMode(mode: Int, blend: Float = 1f) {
        if (lastCutMode != mode) {
            GLES30.glUniform1f(uCutMode, mode.toFloat())
            lastCutMode = mode
        }
        if (mode > 0 && blend != lastCutBlend) {
            GLES30.glUniform1f(uCutBlend, blend.coerceIn(0f, 1f))
            lastCutBlend = blend
        }
    }

    fun setCutBoxes(count: Int, rects: FloatArray? = null, blends: FloatArray? = null) {
        val safeCount = count.coerceIn(0, 4)
        if (safeCount == 0 && lastCutBoxCount == 0) return
        GLES30.glUniform1i(uCutBoxCount, safeCount)
        lastCutBoxCount = safeCount
        if (safeCount > 0 && rects != null && blends != null) {
            GLES30.glUniform4f(uCutBoxRect0, rects[0], rects[1], rects[2], rects[3])
            if (safeCount > 1) GLES30.glUniform4f(uCutBoxRect1, rects[4], rects[5], rects[6], rects[7])
            if (safeCount > 2) GLES30.glUniform4f(uCutBoxRect2, rects[8], rects[9], rects[10], rects[11])
            if (safeCount > 3) GLES30.glUniform4f(uCutBoxRect3, rects[12], rects[13], rects[14], rects[15])
            GLES30.glUniform4f(
                uCutBoxBlend,
                blends[0],
                if (safeCount > 1) blends[1] else 0f,
                if (safeCount > 2) blends[2] else 0f,
                if (safeCount > 3) blends[3] else 0f
            )
        }
    }

    fun setWallLightMask(
        texId: Int,
        originX: Float,
        originZ: Float,
        invSpanX: Float,
        invSpanZ: Float,
        maxDistMeters: Float,
        enabled: Boolean
    ) {
        if (!enabled || texId <= 0) {
            GLES30.glUniform1f(uWallMaskEnabled, 0f)
            return
        }
        GLES30.glUniform1i(uWallMaskTex, 4)
        GLES30.glUniform4f(uWallMaskBounds, originX, originZ, invSpanX, invSpanZ)
        GLES30.glUniform1f(uWallMaskMaxDist, maxDistMeters)
        GLES30.glUniform1f(uWallMaskEnabled, 1f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    fun draw(
        mesh: SkinnedGlMesh,
        modelMatrix: FloatArray,
        vpMatrix: FloatArray,
        boneMatrices: FloatArray,
        texId: Int,
        flash: Float,
        spec: Float = 0.35f,
        r: Float = 1f,
        g: Float = 1f,
        b: Float = 1f,
        alphaCutoff: Float = 0f,
        opacity: Float = 1f
    ) {
        if (mesh.vertexCount == 0) return
        val sp = activeShadowProgram
        if (sp != null) {
            Matrix.multiplyMM(scratchMvp, 0, vpMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(sp.uMvp, 1, false, scratchMvp, 0)
            GLES30.glUniformMatrix4fv(sp.uBoneMatrices, MAX_BONES, false, boneMatrices, 0)
            mesh.drawSkinnedShadow(sp)
            shadowDrawCalls++
            shadowTriangleCount += mesh.vertexCount / 3
            return
        }

        bindMaterial(texId)

        Matrix.multiplyMM(scratchMvp, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, scratchMvp, 0)
        GLES30.glUniformMatrix4fv(uBoneMatrices, MAX_BONES, false, boneMatrices, 0)
        GLES30.glUniform3f(uTint, r, g, b)
        GLES30.glUniform1f(uSpecStrength, spec)
        GLES30.glUniform1f(uHitFlash, flash)
        GLES30.glUniform1f(uAlphaCutoff, alphaCutoff)
        GLES30.glUniform1f(uOpacity, opacity)
        mesh.drawSkinnedLit(this)
        drawCalls++
        triangleCount += mesh.vertexCount / 3
    }

    private fun bindMaterial(texId: Int) {
        if (texId != lastBoundAlbedo) {
            val hasEntry = texId > 0 && texId < normalMapIds.size
            val nId = if (hasEntry && normalMapIds[texId] != 0) normalMapIds[texId] else defaultFlatNormalId
            val oId = if (hasEntry && ormMapIds[texId] != 0) ormMapIds[texId] else defaultOrmId
            val nScale = if (hasEntry) normalScales[texId] else 0f
            val hasOrm = hasEntry && useOrm[texId]
            val macro = hasEntry && useMacro[texId]

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, nId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, oId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

            GLES30.glUniform1f(uNormalScale, nScale)
            GLES30.glUniform1f(uUseOrmMap, if (hasOrm) 1f else 0f)
            GLES30.glUniform1f(uMacroNoise, if (macro) 1f else 0f)
            lastBoundAlbedo = texId
        }
    }

    fun dispose() {
        val ids = intArrayOf(defaultFlatNormalId, defaultOrmId)
        GlTextureHelper.deleteTextures(ids)
        if (programId != 0) GLES30.glDeleteProgram(programId)
    }

    companion object {
        const val MAX_BONES = 16
        const val VERTEX_UNIFORM_VEC4_COUNT = 84

        internal const val VERTEX_SRC = """#version 300 es
            in vec3 aPos;
            in vec3 aNormal;
            in vec2 aUv;
            in vec3 aColor;
            in float aBoneIndex;
            in float aBoneIndex2;
            in float aBoneWeight;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform mat4 uLightSpace;
            uniform mat4 uBoneMatrices[16];
            uniform float uCutMode;
            uniform float uCutBlend;
            uniform int uCutBoxCount;
            uniform vec4 uCutBoxRect0;
            uniform vec4 uCutBoxRect1;
            uniform vec4 uCutBoxRect2;
            uniform vec4 uCutBoxRect3;
            uniform vec4 uCutBoxBlend;
            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec2 vUv;
            out vec3 vColor;
            out vec4 vLightSpacePos;
            out float vCutBlend;
            out vec3 vLocalPos;
            out float vHoundHeadBone;
            void main() {
                int b1 = clamp(int(aBoneIndex + 0.5), 0, 15);
                int b2 = clamp(int(aBoneIndex2 + 0.5), 0, 15);
                float w1 = clamp(aBoneWeight, 0.0, 1.0);
                mat4 skinMat = uBoneMatrices[b1] * w1 + uBoneMatrices[b2] * (1.0 - w1);
                vec4 localPos = skinMat * vec4(aPos, 1.0);
                vec3 localNorm = mat3(skinMat) * aNormal;

                vec4 wp = uModel * localPos;
                vec3 wn = (uModel * vec4(localNorm, 0.0)).xyz;
                float wnLen = max(length(wn), 0.0001);
                vec3 unitN = wn / wnLen;
                float cutB = 0.0;

                if (uCutMode > 0.5) {
                    if (uCutBoxCount <= 0) {
                        cutB = uCutBlend;
                    } else {
                        if (wp.x >= uCutBoxRect0.x && wp.x <= uCutBoxRect0.z && wp.z >= uCutBoxRect0.y && wp.z <= uCutBoxRect0.w) cutB = max(cutB, uCutBoxBlend.x);
                        if (uCutBoxCount > 1 && wp.x >= uCutBoxRect1.x && wp.x <= uCutBoxRect1.z && wp.z >= uCutBoxRect1.y && wp.z <= uCutBoxRect1.w) cutB = max(cutB, uCutBoxBlend.y);
                        if (uCutBoxCount > 2 && wp.x >= uCutBoxRect2.x && wp.x <= uCutBoxRect2.z && wp.z >= uCutBoxRect2.y && wp.z <= uCutBoxRect2.w) cutB = max(cutB, uCutBoxBlend.z);
                        if (uCutBoxCount > 3 && wp.x >= uCutBoxRect3.x && wp.x <= uCutBoxRect3.z && wp.z >= uCutBoxRect3.y && wp.z <= uCutBoxRect3.w) cutB = max(cutB, uCutBoxBlend.w);
                    }
                }

                vWorldPos = wp.xyz;
                vNormal = unitN;
                vUv = aUv;
                vColor = aColor;
                vLightSpacePos = uLightSpace * wp;
                vCutBlend = cutB;
                vLocalPos = aPos;
                vHoundHeadBone = step(0.5, aBoneIndex) * step(aBoneIndex, 1.5);
                gl_Position = uMvp * localPos;
            }
        """
    }
}

class UnlitProgram {
    val programId: Int
    val aPos: Int
    val aUv: Int
    val uMvp: Int
    val uModel: Int
    val uTex: Int
    val uColor: Int
    val uCameraPos: Int
    val uCutMode: Int
    val uCutBlend: Int
    val uCutTargetPos: Int
    val uCutParams: Int
    val uCutDebugZone: Int

    var lastCutMode: Int = 0
        private set
    private var lastCutBlend: Float = 0f

    init {
        val vs = compileGlShader(GLES30.GL_VERTEX_SHADER, VERTEX_SRC, "UnlitVS")
        val fs = compileGlShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SRC, "UnlitFS")
        programId = linkGlProgram(vs, fs, "UnlitProgram")
        aPos = GLES30.glGetAttribLocation(programId, "aPos")
        aUv = GLES30.glGetAttribLocation(programId, "aUv")
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uModel = GLES30.glGetUniformLocation(programId, "uModel")
        uTex = GLES30.glGetUniformLocation(programId, "uTex")
        uColor = GLES30.glGetUniformLocation(programId, "uColor")
        uCameraPos = GLES30.glGetUniformLocation(programId, "uCameraPos")
        uCutMode = GLES30.glGetUniformLocation(programId, "uCutMode")
        uCutBlend = GLES30.glGetUniformLocation(programId, "uCutBlend")
        uCutTargetPos = GLES30.glGetUniformLocation(programId, "uCutTargetPos")
        uCutParams = GLES30.glGetUniformLocation(programId, "uCutParams")
        uCutDebugZone = GLES30.glGetUniformLocation(programId, "uCutDebugZone")
    }

    fun resetFrameState() {
        lastCutMode = 0
        lastCutBlend = 0f
        GLES30.glUniform1f(uCutMode, 0f)
        GLES30.glUniform1f(uCutBlend, 0f)
        GLES30.glUniform4f(uCutParams, 0f, 0f, 0.12f, 0.18f)
        GLES30.glUniform1f(uCutDebugZone, 0f)
    }

    fun setCutCone(
        camX: Float,
        camY: Float,
        camZ: Float,
        heroRadiusM: Float,
        screenRadiusM: Float,
        rimM: Float,
        behindGuardM: Float,
        targetX: Float,
        targetY: Float,
        targetZ: Float,
        debugZone: Boolean
    ) {
        GLES30.glUniform3f(uCameraPos, camX, camY, camZ)
        GLES30.glUniform3f(uCutTargetPos, targetX, targetY, targetZ)
        GLES30.glUniform4f(
            uCutParams,
            heroRadiusM.coerceAtLeast(0f),
            screenRadiusM.coerceAtLeast(0f),
            rimM.coerceAtLeast(0f),
            behindGuardM.coerceAtLeast(0f)
        )
        GLES30.glUniform1f(uCutDebugZone, if (debugZone) 1f else 0f)
    }

    /** mode: 0 = off, 1 = solid cone cutaway (with back-face seal), 2 = clip-only cone. */
    fun setCutMode(mode: Int, blend: Float = 1f) {
        if (lastCutMode != mode) {
            GLES30.glUniform1f(uCutMode, mode.toFloat())
            lastCutMode = mode
        }
        val clamped = blend.coerceIn(0f, 1f)
        if (mode > 0 && clamped != lastCutBlend) {
            GLES30.glUniform1f(uCutBlend, clamped)
            lastCutBlend = clamped
        }
    }

    fun dispose() {
        if (programId != 0) GLES30.glDeleteProgram(programId)
    }

    companion object {
        internal const val VERTEX_SRC = """#version 300 es
            in vec3 aPos;
            in vec2 aUv;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform float uCutMode;
            out vec2 vUv;
            out vec3 vWorldPos;
            void main() {
                vUv = aUv;
                if (uCutMode > 0.5) {
                    vWorldPos = (uModel * vec4(aPos, 1.0)).xyz;
                } else {
                    vWorldPos = vec3(0.0);
                }
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        internal const val FRAGMENT_SRC = """#version 300 es
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D uTex;
            uniform vec4 uColor;
            uniform vec3 uCameraPos;
            uniform float uCutMode;
            uniform float uCutBlend;
            uniform vec3 uCutTargetPos;
            uniform vec4 uCutParams;
            uniform float uCutDebugZone;
            in vec2 vUv;
            in vec3 vWorldPos;
            out vec4 fragColor;
            void main() {
                vec4 t = texture(uTex, vUv);
                vec3 col = t.rgb * uColor.rgb;
                float outAlpha = t.a * uColor.a;
                if (uCutMode > 0.5 && uCutBlend > 0.002 && (uCutParams.x > 0.01 || uCutParams.y > 0.01)) {
                    vec3 ray = uCutTargetPos - uCameraPos;
                    float segLen = max(length(ray), 0.001);
                    vec3 rayDir = ray / segLen;
                    vec3 rel = vWorldPos - uCameraPos;
                    float proj = dot(rel, rayDir);
                    float maxProj = segLen - uCutParams.w;
                    if (proj >= 0.25 && proj <= maxProj) {
                        vec3 perp = rel - rayDir * proj;
                        float dCone = length(perp);
                        float tAlong = clamp(proj / segLen, 0.0, 1.0);
                        float sBlend = uCutBlend * uCutBlend * (3.0 - 2.0 * uCutBlend);
                        float coneRadius = mix(uCutParams.y, uCutParams.x, tAlong);
                        float activeR = coneRadius * sBlend;
                        if (dCone < activeR) {
                            discard;
                        }
                        if (uCutMode < 1.5) {
                            if (!gl_FrontFacing) {
                                if (dCone >= activeR + 1.10) {
                                    discard;
                                }
                                if (uCutDebugZone > 0.5) {
                                    col = mix(col, vec3(0.98, 0.24, 0.14), 0.65);
                                }
                            } else if (uCutParams.z > 0.002 && dCone < activeR + uCutParams.z) {
                                float rimF = 1.0 - smoothstep(activeR, activeR + uCutParams.z, dCone);
                                vec3 rimCol = mix(vec3(0.055, 0.060, 0.072), vec3(0.98, 0.24, 0.14), step(0.5, uCutDebugZone));
                                col = mix(col, rimCol, rimF * 0.85);
                            }
                        }
                    } else if (uCutMode < 1.5 && !gl_FrontFacing) {
                        discard;
                    }
                } else if (uCutMode > 0.5 && uCutMode < 1.5 && !gl_FrontFacing) {
                    discard;
                }
                fragColor = vec4(col, outAlpha);
            }
        """
    }
}

class BatchedFlameProgram {
    val programId: Int
    val aPos: Int
    val aUv: Int
    val aColor: Int
    val uMvp: Int
    val uTex: Int

    init {
        val vs = compileGlShader(GLES30.GL_VERTEX_SHADER, VERTEX_SRC, "FlameVS")
        val fs = compileGlShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SRC, "FlameFS")
        programId = linkGlProgram(vs, fs, "BatchedFlameProgram")
        aPos = GLES30.glGetAttribLocation(programId, "aPos")
        aUv = GLES30.glGetAttribLocation(programId, "aUv")
        aColor = GLES30.glGetAttribLocation(programId, "aColor")
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uTex = GLES30.glGetUniformLocation(programId, "uTex")
    }

    fun dispose() {
        if (programId != 0) GLES30.glDeleteProgram(programId)
    }

    companion object {
        internal const val VERTEX_SRC = """#version 300 es
            in vec3 aPos;
            in vec2 aUv;
            in vec4 aColor;
            uniform mat4 uMvp;
            out vec2 vUv;
            out vec4 vColor;
            void main() {
                vUv = aUv;
                vColor = aColor;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        internal const val FRAGMENT_SRC = """#version 300 es
            precision mediump float;
            uniform sampler2D uTex;
            in vec2 vUv;
            in vec4 vColor;
            out vec4 fragColor;
            void main() {
                vec4 t = texture(uTex, vUv);
                fragColor = vec4(t.rgb * vColor.rgb, t.a * vColor.a);
            }
        """
    }
}

class TerrainProgram {
    val programId: Int
    val aPos: Int
    val aNormal: Int
    val aUv: Int
    val aWeights: Int

    val uMvp: Int
    val uModel: Int
    val uLightSpace: Int
    val uMudTex: Int
    val uGrassTex: Int
    val uLeavesTex: Int
    val uMud2Tex: Int
    val uMudNorm: Int
    val uGrassNorm: Int
    val uLeavesNorm: Int
    val uShadowMap: Int
    val uAmbient: Int
    val uFogColor: Int
    val uCameraPos: Int
    val uHeroPos: Int
    val uKeyLightDir: Int
    val uShadowDir: Int
    val uShadowCasterSlot: Int
    val uShadowCasterWeight: Int
    val uLightPos: Int
    val uLightColor: Int
    val uLightRadius: Int
    val uLightCount: Int
    val uLightShaderOpt: Int
    val uNormalMapsEnabled: Int
    val uFogStart: Int
    val uFogEnd: Int
    val uShadowStrength: Int
    val uShadowTexelSize: Int
    val uMoonIntensity: Int
    val uExposure: Int
    val uMinBrightness: Int
    val uGroundDetail: Int
    val uFogGroundDensity: Int
    val uGroundMistStrength: Int
    val uHeroClearRadius: Int
    val uFogDriftSpeed: Int
    val uTime: Int
    val uWallMaskTex: Int
    val uWallMaskBounds: Int
    val uWallMaskMaxDist: Int
    val uWallMaskEnabled: Int

    init {
        val vs = compileGlShader(GLES30.GL_VERTEX_SHADER, VERTEX_SRC, "TerrainVS")
        val fs = compileGlShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SRC, "TerrainFS")
        programId = linkGlProgram(vs, fs, "TerrainProgram")

        aPos = GLES30.glGetAttribLocation(programId, "aPos")
        aNormal = GLES30.glGetAttribLocation(programId, "aNormal")
        aUv = GLES30.glGetAttribLocation(programId, "aUv")
        aWeights = GLES30.glGetAttribLocation(programId, "aWeights")

        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uModel = GLES30.glGetUniformLocation(programId, "uModel")
        uLightSpace = GLES30.glGetUniformLocation(programId, "uLightSpace")
        uMudTex = GLES30.glGetUniformLocation(programId, "uMudTex")
        uGrassTex = GLES30.glGetUniformLocation(programId, "uGrassTex")
        uLeavesTex = GLES30.glGetUniformLocation(programId, "uLeavesTex")
        uMud2Tex = GLES30.glGetUniformLocation(programId, "uMud2Tex")
        uMudNorm = GLES30.glGetUniformLocation(programId, "uMudNorm")
        uGrassNorm = GLES30.glGetUniformLocation(programId, "uGrassNorm")
        uLeavesNorm = GLES30.glGetUniformLocation(programId, "uLeavesNorm")
        uShadowMap = GLES30.glGetUniformLocation(programId, "uShadowMap")
        uAmbient = GLES30.glGetUniformLocation(programId, "uAmbient")
        uFogColor = GLES30.glGetUniformLocation(programId, "uFogColor")
        uCameraPos = GLES30.glGetUniformLocation(programId, "uCameraPos")
        uHeroPos = GLES30.glGetUniformLocation(programId, "uHeroPos")
        uKeyLightDir = GLES30.glGetUniformLocation(programId, "uKeyLightDir")
        uShadowDir = GLES30.glGetUniformLocation(programId, "uShadowDir")
        uShadowCasterSlot = GLES30.glGetUniformLocation(programId, "uShadowCasterSlot")
        uShadowCasterWeight = GLES30.glGetUniformLocation(programId, "uShadowCasterWeight")
        uLightPos = GLES30.glGetUniformLocation(programId, "uLightPos")
        uLightColor = GLES30.glGetUniformLocation(programId, "uLightColor")
        uLightRadius = GLES30.glGetUniformLocation(programId, "uLightRadius")
        uLightCount = GLES30.glGetUniformLocation(programId, "uLightCount")
        uLightShaderOpt = GLES30.glGetUniformLocation(programId, "uLightShaderOpt")
        uNormalMapsEnabled = GLES30.glGetUniformLocation(programId, "uNormalMapsEnabled")
        uFogStart = GLES30.glGetUniformLocation(programId, "uFogStart")
        uFogEnd = GLES30.glGetUniformLocation(programId, "uFogEnd")
        uShadowStrength = GLES30.glGetUniformLocation(programId, "uShadowStrength")
        uShadowTexelSize = GLES30.glGetUniformLocation(programId, "uShadowTexelSize")
        uMoonIntensity = GLES30.glGetUniformLocation(programId, "uMoonIntensity")
        uExposure = GLES30.glGetUniformLocation(programId, "uExposure")
        uMinBrightness = GLES30.glGetUniformLocation(programId, "uMinBrightness")
        uGroundDetail = GLES30.glGetUniformLocation(programId, "uGroundDetail")
        uFogGroundDensity = GLES30.glGetUniformLocation(programId, "uFogGroundDensity")
        uGroundMistStrength = GLES30.glGetUniformLocation(programId, "uGroundMistStrength")
        uHeroClearRadius = GLES30.glGetUniformLocation(programId, "uHeroClearRadius")
        uFogDriftSpeed = GLES30.glGetUniformLocation(programId, "uFogDriftSpeed")
        uTime = GLES30.glGetUniformLocation(programId, "uTime")
        uWallMaskTex = GLES30.glGetUniformLocation(programId, "uWallMaskTex")
        uWallMaskBounds = GLES30.glGetUniformLocation(programId, "uWallMaskBounds")
        uWallMaskMaxDist = GLES30.glGetUniformLocation(programId, "uWallMaskMaxDist")
        uWallMaskEnabled = GLES30.glGetUniformLocation(programId, "uWallMaskEnabled")
    }

    fun dispose() {
        if (programId != 0) GLES30.glDeleteProgram(programId)
    }

    companion object {
        internal const val VERTEX_SRC = """#version 300 es
            in vec3 aPos;
            in vec3 aNormal;
            in vec2 aUv;
            in vec4 aWeights;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform mat4 uLightSpace;
            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec2 vUv;
            out vec4 vWeights;
            out vec4 vLightSpacePos;
            void main() {
                vec4 wp = uModel * vec4(aPos, 1.0);
                vWorldPos = wp.xyz;
                vec3 wn = (uModel * vec4(aNormal, 0.0)).xyz;
                vNormal = wn / max(length(wn), 0.0001);
                vUv = aUv;
                vWeights = aWeights;
                vLightSpacePos = uLightSpace * wp;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        internal const val FRAGMENT_SRC = """#version 300 es
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

const float PI = 3.14159265;

uniform sampler2D uMudTex;
uniform sampler2D uShadowMap;

uniform vec3 uAmbient;
uniform vec3 uFogColor;
uniform vec3 uHeroPos;
uniform vec3 uKeyLightDir;
uniform vec3 uShadowDir;
uniform float uShadowCasterSlot;
uniform float uShadowCasterWeight;
uniform vec3 uLightPos[8];
uniform vec3 uLightColor[8];
uniform float uLightRadius[8];
uniform int uLightCount;
uniform float uLightShaderOpt;
uniform float uFogStart;
uniform float uFogEnd;
uniform float uShadowStrength;
uniform float uShadowTexelSize;
uniform float uMoonIntensity;
uniform float uExposure;
uniform float uMinBrightness;
uniform sampler2D uWallMaskTex;
uniform vec4 uWallMaskBounds;
uniform float uWallMaskMaxDist;
uniform float uWallMaskEnabled;

in vec3 vWorldPos;
in vec2 vUv;
in vec4 vLightSpacePos;
out vec4 fragColor;

float sampleTerrainWallOcclusion(vec2 fragXZ, vec2 lightXZ) {
    if (uWallMaskEnabled < 0.5) return 1.0;
    vec2 toL = lightXZ - fragXZ;
    float distXZ = length(toL);
    if (distXZ < 0.25) return 1.0;
    vec2 dir = toL / distXZ;
    vec2 startXZ = fragXZ + dir * 0.14;
    float travel = max(distXZ - 0.14, 0.0);
    float t = 0.08;
    float minVis = 1.0;
    for (int s = 0; s < 14; s++) {
        if (t >= travel) return minVis;
        vec2 p = startXZ + dir * t;
        vec2 uv = (p - uWallMaskBounds.xy) * uWallMaskBounds.zw;
        if (uv.x >= 0.0 && uv.x <= 1.0 && uv.y >= 0.0 && uv.y <= 1.0) {
            float dWall = texture(uWallMaskTex, uv).r * uWallMaskMaxDist;
            minVis = min(minVis, smoothstep(0.015, 0.065, dWall));
            if (minVis <= 0.005) return 0.0;
            t += max(dWall * 0.85, 0.16);
        } else {
            t += 0.60;
        }
    }
    return minVis;
}

float unpackDepth(vec3 rgb) {
    return dot(rgb, vec3(1.0, 1.0 / 255.0, 1.0 / 65025.0));
}

float sampleShadow(float ndlShadow) {
    if (uShadowStrength <= 0.001) return 1.0;
    vec3 proj = vLightSpacePos.xyz / max(vLightSpacePos.w, 0.0001) * 0.5 + 0.5;
    if (proj.z >= 0.998 || proj.z <= 0.001) return 1.0;
    vec2 edgeD = abs(proj.xy - vec2(0.5)) * 2.0;
    float edge = max(edgeD.x, edgeD.y);
    if (edge >= 1.0) return 1.0;
    float bias = max(0.0068 * (1.0 - ndlShadow), 0.0024);
    float current = proj.z - bias;
    float o = uShadowTexelSize * 0.85;
    float litSum = 0.0;
    litSum += (current <= unpackDepth(texture(uShadowMap, proj.xy + vec2(-o, -o)).rgb)) ? 1.0 : 0.0;
    litSum += (current <= unpackDepth(texture(uShadowMap, proj.xy + vec2( o, -o)).rgb)) ? 1.0 : 0.0;
    litSum += (current <= unpackDepth(texture(uShadowMap, proj.xy + vec2(-o,  o)).rgb)) ? 1.0 : 0.0;
    litSum += (current <= unpackDepth(texture(uShadowMap, proj.xy + vec2( o,  o)).rgb)) ? 1.0 : 0.0;
    float pcf = litSum * 0.25;
    float fade = 1.0 - smoothstep(0.76, 0.98, edge);
    float shadow = mix(1.0 - uShadowStrength, 1.0, pcf);
    return mix(1.0, shadow, fade);
}

vec3 acesFilm(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

void main() {
    // Ultra-cheap flat static floor: single repeating texture anchored to origin (0, 0)
    vec3 albedoSrgb = texture(uMudTex, vUv).rgb;
    vec3 albedo = albedoSrgb * albedoSrgb;

    vec3 keyL = normalize(uKeyLightDir);
    vec3 shadowL = normalize(uShadowDir);
    float ndlKey = max(keyL.y, 0.0);
    float shadow = sampleShadow(max(shadowL.y, 0.0));
    float moonShadow = mix(1.0, shadow, clamp(1.0 - uShadowCasterWeight, 0.0, 1.0));
    vec3 Lo = (albedo / PI) * (vec3(0.60, 0.70, 0.92) * uMoonIntensity * moonShadow * ndlKey);

    for (int i = 0; i < 8; i++) {
        if (uLightShaderOpt > 0.5 && i >= uLightCount) break;
        float rad = uLightRadius[i];
        if (rad > 0.01) {
            vec3 toL = uLightPos[i] - vWorldPos;
            float distSq = dot(toL, toL);
            if (distSq < rad * rad) {
                float dist = sqrt(distSq);
                float invDist = 1.0 / max(dist, 0.001);
                float ndl = max(toL.y * invDist, 0.0);
                float normD = dist / rad;
                float s = clamp(1.0 - normD, 0.0, 1.0);
                float att = (s * s * (3.0 - 2.0 * s)) / (1.0 + normD * normD * 1.45);
                float casterAmt = (uShadowCasterWeight > 0.001 && abs(float(i) - uShadowCasterSlot) < 0.5) ? uShadowCasterWeight : 0.0;
                float ptShadow = mix(1.0, shadow, casterAmt);
                float wallOcc = sampleTerrainWallOcclusion(vWorldPos.xz, uLightPos[i].xz);
                Lo += (albedo / PI) * (uLightColor[i] * 4.2 * att * ptShadow * ndl * wallOcc);
            }
        }
    }

    vec3 color = albedo * uAmbient * vec3(0.86, 0.94, 1.12) * (0.90 + 0.10 * shadow) + Lo;
    color = max(color, albedo * uMinBrightness);
    color *= uExposure;
    color = acesFilm(color);
    color = sqrt(max(color, vec3(0.0)));

    float heroDist = length(vWorldPos.xz - uHeroPos.xz);
    float fogFactor = clamp((heroDist - uFogStart) / max(uFogEnd - uFogStart, 0.1), 0.0, 1.0);
    fogFactor = fogFactor * fogFactor * (3.0 - 2.0 * fogFactor);
    color = mix(color, uFogColor, fogFactor);
    fragColor = vec4(color, 1.0);
}
"""
    }
}

/**
 * Lightweight mobile-friendly shader rendering drifting cold blue-grey ground fog sheets
 * hugging the terrain heightmap up to FOG_GROUND_HEIGHT = 0.4m (zero raymarching).
 */
class GroundFogProgram {
    val programId: Int
    val aPos: Int
    val uMvp: Int
    val uLayerOffsetY: Int
    val uFogBasic: Int       // (density, maxAlpha, fogStart, fogEnd)
    val uFogTintY: Int       // (tintR, tintG, tintB, fogY)
    val uHeroPos: Int        // (heroX, heroY, heroZ, cutDebugVis)
    val uHeroCutParams: Int  // (clearRadiusM, innerFrac, minVis, useStaticMask)
    val uMaskBounds: Int     // (originX, originZ, invSizeX, invSizeZ)
    val uSliceHeights: Int   // (lowY, midY, highY, trailNodeCount)
    val uCutParams: Int      // (fadeWidthM, innerOffsetM, noiseBreakup, cutMinVis)
    val uTrailParams: Int    // (trailRadiusM, trailEnabled, edgeSoftnessM, trailMinVis)
    val uHeroTrail: Int      // vec4[7]: (x, z, life, 0.0)
    val uNoiseTex: Int
    val uStaticMaskTex: Int

    init {
        val vs = compileGlShader(GLES30.GL_VERTEX_SHADER, VERTEX_SRC, "GroundFogVS")
        val fs = compileGlShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SRC, "GroundFogFS")
        programId = linkGlProgram(vs, fs, "GroundFogProgram")
        aPos = GLES30.glGetAttribLocation(programId, "aPos")
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uLayerOffsetY = GLES30.glGetUniformLocation(programId, "uLayerOffsetY")
        uFogBasic = GLES30.glGetUniformLocation(programId, "uFogBasic")
        uFogTintY = GLES30.glGetUniformLocation(programId, "uFogTintY")
        uHeroPos = GLES30.glGetUniformLocation(programId, "uHeroPos")
        uHeroCutParams = GLES30.glGetUniformLocation(programId, "uHeroCutParams")
        uMaskBounds = GLES30.glGetUniformLocation(programId, "uMaskBounds")
        uSliceHeights = GLES30.glGetUniformLocation(programId, "uSliceHeights")
        uCutParams = GLES30.glGetUniformLocation(programId, "uCutParams")
        uTrailParams = GLES30.glGetUniformLocation(programId, "uTrailParams")
        uHeroTrail = GLES30.glGetUniformLocation(programId, "uHeroTrail")
        uNoiseTex = GLES30.glGetUniformLocation(programId, "uNoiseTex")
        uStaticMaskTex = GLES30.glGetUniformLocation(programId, "uStaticMaskTex")
    }

    fun dispose() {
        if (programId != 0) GLES30.glDeleteProgram(programId)
    }

    companion object {
        internal const val VERTEX_SRC = """#version 300 es
            in vec3 aPos;
            uniform mat4 uMvp;
            uniform float uLayerOffsetY;
            out vec3 vWorldPos;
            void main() {
                vec3 wp = vec3(aPos.x, aPos.y + uLayerOffsetY, aPos.z);
                vWorldPos = wp;
                gl_Position = uMvp * vec4(wp, 1.0);
            }
        """

        internal const val FRAGMENT_SRC = """#version 300 es
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform vec4 uFogBasic;
            uniform vec4 uFogTintY;
            uniform vec4 uHeroPos;
            uniform vec4 uHeroCutParams;
            uniform vec4 uMaskBounds;
            uniform vec4 uSliceHeights;
            uniform vec4 uCutParams;
            uniform vec4 uTrailParams;
            uniform vec4 uHeroTrail[7];
            uniform sampler2D uNoiseTex;
            uniform sampler2D uStaticMaskTex;
            in vec3 vWorldPos;
            out vec4 fragColor;

            float capsuleCutFactor(vec2 p, vec3 segA, vec3 segB, float radiusM, float softM, float minVis, float noiseTerm) {
                vec2 ab = segB.xy - segA.xy;
                float abLenSq = dot(ab, ab);
                float h = (abLenSq > 0.0001) ? clamp(dot(p - segA.xy, ab) / abLenSq, 0.0, 1.0) : 0.0;
                vec2 closest = segA.xy + ab * h;
                float dSeg = length(p - closest);
                float life = clamp(mix(segA.z, segB.z, h), 0.0, 1.0);
                if (life <= 0.001) return 1.0;
                float activeRad = radiusM * (0.35 + 0.65 * life);
                float halfSoft = max(softM * 0.5, 0.015);
                float edge = smoothstep(max(activeRad - halfSoft, 0.0), activeRad + halfSoft, dSeg + noiseTerm);
                float lifeSmooth = life * life * (3.0 - 2.0 * life);
                float centerVis = mix(1.0, minVis, lifeSmooth);
                return mix(centerVis, 1.0, edge);
            }

            void main() {
                vec2 p1 = vWorldPos.xz * 0.0264;
                vec2 p2 = vWorldPos.xz * 0.0594 + vec2(0.0814, -0.1166);
                float n = texture(uNoiseTex, p1).r * 0.62 + texture(uNoiseTex, p2).r * 0.38;
                float wispy = smoothstep(0.12, 0.70, n);
                float dist = length(vWorldPos.xz - uHeroPos.xz);

                // Player circular cutout with tunable radius, core sharpness, and min visibility
                float heroClear = 1.0;
                if (uHeroCutParams.x > 0.01) {
                    float rOuter = uHeroCutParams.x;
                    float rInner = rOuter * clamp(uHeroCutParams.y, 0.0, 0.96);
                    float edge = smoothstep(rInner, rOuter, dist);
                    heroClear = mix(uHeroCutParams.z, 1.0, edge);
                }

                // Optional continuous hero wake trail carved during movement, filling back in smoothly
                float trailCut = 1.0;
                if (uTrailParams.y > 0.5 && uSliceHeights.w > 0.5 && uTrailParams.x > 0.01) {
                    float trailNoise = (n - 0.5) * uCutParams.z * 0.35;
                    vec3 prevNode = uHeroTrail[0].xyz;
                    for (int i = 0; i < 7; i++) {
                        if (float(i) < uSliceHeights.w) {
                            vec3 curNode = uHeroTrail[i].xyz;
                            float c = capsuleCutFactor(
                                vWorldPos.xz, prevNode, curNode,
                                uTrailParams.x, uTrailParams.z, uTrailParams.w, trailNoise
                            );
                            trailCut = min(trailCut, c);
                            prevNode = curNode;
                        }
                    }
                    float lastC = capsuleCutFactor(
                        vWorldPos.xz, prevNode, vec3(uHeroPos.x, uHeroPos.z, 1.0),
                        uTrailParams.x, uTrailParams.z, uTrailParams.w, trailNoise
                    );
                    trailCut = min(trailCut, lastC);
                }

                float playerCut = min(heroClear, trailCut);
                float farFade = 1.0 - smoothstep(uFogBasic.z * 0.85, uFogBasic.w * 0.95, dist);

                float staticCut = 1.0;
                float signedDistM = 2.5;
                if (uHeroCutParams.w > 0.5) {
                    vec2 maskUv = clamp((vWorldPos.xz - uMaskBounds.xy) * uMaskBounds.zw, vec2(0.0), vec2(1.0));
                    vec3 slices = texture(uStaticMaskTex, maskUv).rgb;
                    float fogY = uFogTintY.w;
                    float tLowMid = clamp((fogY - uSliceHeights.x) / max(uSliceHeights.y - uSliceHeights.x, 0.001), 0.0, 1.0);
                    float tMidHigh = clamp((fogY - uSliceHeights.y) / max(uSliceHeights.z - uSliceHeights.y, 0.001), 0.0, 1.0);
                    float encDist = (fogY <= uSliceHeights.y)
                        ? mix(slices.r, slices.g, tLowMid)
                        : mix(slices.g, slices.b, tMidHigh);
                    signedDistM = encDist * 3.0 - 0.5;
                    float distShifted = signedDistM - uCutParams.y + (n - 0.5) * uCutParams.z;
                    float rawFade = clamp(distShifted / max(uCutParams.x, 0.02), 0.0, 1.0);
                    float smoothEdge = rawFade * rawFade * (3.0 - 2.0 * rawFade);
                    staticCut = mix(uCutParams.w, 1.0, smoothEdge);
                }

                if (uHeroPos.w > 0.5 && uHeroCutParams.w > 0.5) {
                    float edgeDist = signedDistM - uCutParams.y;
                    vec3 dbgCol = uFogTintY.rgb;
                    float dbgAlpha = clamp(wispy * uFogBasic.x * farFade * playerCut * staticCut, 0.0, uFogBasic.y);
                    if (edgeDist <= 0.0) {
                        dbgCol = vec3(0.95, 0.24, 0.16);
                        dbgAlpha = max(dbgAlpha, 0.55);
                    } else if (edgeDist < uCutParams.x) {
                        float band = edgeDist / max(uCutParams.x, 0.02);
                        dbgCol = mix(vec3(0.95, 0.72, 0.18), vec3(0.18, 0.88, 0.76), band);
                        dbgAlpha = max(dbgAlpha, 0.42);
                    }
                    fragColor = vec4(dbgCol, dbgAlpha);
                    return;
                }

                float alpha = clamp(wispy * uFogBasic.x * farFade * playerCut * staticCut, 0.0, uFogBasic.y);
                fragColor = vec4(uFogTintY.rgb, alpha);
            }
        """
    }
}

internal fun compileGlShader(type: Int, src: String, label: String = "shader"): Int {
    val shader = GLES30.glCreateShader(type)
    GLES30.glShaderSource(shader, src)
    GLES30.glCompileShader(shader)
    val status = IntArray(1)
    GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
    val log = GLES30.glGetShaderInfoLog(shader)
    if (status[0] == 0) {
        GlDiagnostics.recordShaderLog(label, log, isError = true)
        GLES30.glDeleteShader(shader)
        throw RuntimeException("Shader compile error [$label]: $log")
    }
    if (log.isNotBlank()) {
        GlDiagnostics.recordShaderLog(label, log, isError = false)
    }
    return shader
}

internal fun linkGlProgram(vs: Int, fs: Int, label: String = "program"): Int {
    val program = GLES30.glCreateProgram()
    GLES30.glAttachShader(program, vs)
    GLES30.glAttachShader(program, fs)
    GLES30.glLinkProgram(program)
    val status = IntArray(1)
    GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
    val log = GLES30.glGetProgramInfoLog(program)
    if (status[0] == 0) {
        GlDiagnostics.recordShaderLog(label, log, isError = true)
        GLES30.glDeleteProgram(program)
        throw RuntimeException("Program link error [$label]: $log")
    }
    if (log.isNotBlank()) {
        GlDiagnostics.recordShaderLog(label, log, isError = false)
    }
    GLES30.glDeleteShader(vs)
    GLES30.glDeleteShader(fs)
    return program
}
