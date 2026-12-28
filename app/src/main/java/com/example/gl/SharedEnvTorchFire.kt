package com.example.gl

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Pure per-frame fire animation + canonical flame sprite generator shared across all
 * visible environment torches (at most 4 in camera FOV).
 *
 * The player's offhand torch is explicitly excluded and continues to animate & render
 * independently in [IsometricGLRenderer].
 */
object SharedEnvTorchFire {
    const val MAX_ENV_TORCHES_IN_FOV = 4
    const val QUADS_PER_TORCH = 4
    const val VERTS_PER_QUAD = 6
    const val VERTS_PER_TORCH = QUADS_PER_TORCH * VERTS_PER_QUAD // 24
    const val FLOATS_PER_VERT = 9 // x, y, z, u, v, r, g, b, a
    const val STRIDE_BYTES = FLOATS_PER_VERT * 4 // 36
    const val FLOATS_PER_TORCH = VERTS_PER_TORCH * FLOATS_PER_VERT // 216
    const val FLAME_VERTS_COUNT = 18 // 3 vertical billboard quads (outer, core, halo)
    const val GROUND_VERT_START = 18 // 1 ground glow quad (verts 18..23)

    class FrameState {
        var flicker: Float = 1f
        var swayX: Float = 0f
        var swayY: Float = 0f
        var swayZ: Float = 0f
        var warmth: Float = 0.5f
        var lightColR: Float = 1.48f
        var lightColG: Float = 0.67f
        var lightColB: Float = 0.23f
        var flameScale: Float = 0.90f
    }

    /** Computes the shared fire animation state ONCE per frame for a single representative torch. */
    fun computeFrame(time: Float, out: FrameState) {
        val fl = (0.93f + sin(time * 5.7f) * 0.09f + sin(time * 13.3f) * 0.05f + sin(time * 23.1f) * 0.03f)
            .coerceIn(0.74f, 1.18f)
        val warmth = ((fl - 0.74f) / 0.44f).coerceIn(0f, 1f)
        out.flicker = fl
        out.swayX = sin(time * 4.2f) * 0.045f
        out.swayY = sin(time * 6.8f) * 0.03f
        out.swayZ = cos(time * 3.6f) * 0.045f
        out.warmth = warmth
        out.lightColR = 1.48f * fl
        out.lightColG = (0.58f + warmth * 0.18f) * fl
        out.lightColB = (0.16f + warmth * 0.14f) * fl
        out.flameScale = (0.84f + (fl - 0.93f) * 0.90f).coerceIn(0.68f, 1.16f)
    }

    /**
     * Builds the canonical local vertex template (24 verts = 216 floats) for ONE torch flame
     * around origin (0, 0, 0) ONCE per frame, then reused verbatim for all visible env torches.
     */
    fun buildCanonicalQuadVertices(
        frame: FrameState,
        camBillboardYaw: Float,
        outLocalVerts: FloatArray
    ) {
        val fl = frame.flameScale
        val sx = frame.swayX * 0.55f
        val sz = frame.swayZ * 0.55f

        var c = 0
        fun putVert(x: Float, y: Float, z: Float, u: Float, v: Float, r: Float, g: Float, b: Float, a: Float) {
            outLocalVerts[c++] = x
            outLocalVerts[c++] = y
            outLocalVerts[c++] = z
            outLocalVerts[c++] = u
            outLocalVerts[c++] = v
            outLocalVerts[c++] = r
            outLocalVerts[c++] = g
            outLocalVerts[c++] = b
            outLocalVerts[c++] = a
        }

        fun putVerticalQuad(
            ox: Float, oy: Float, oz: Float,
            width: Float, height: Float, yawRad: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            val cosY = cos(yawRad)
            val sinY = sin(yawRad)
            val hx = width * 0.5f
            // Matches GLES Matrix.rotateM(yawDeg, 0, 1, 0): x' = x*cosY, z' = -x*sinY
            val rx = hx * cosY
            val rz = -hx * sinY

            val x0 = ox - rx; val z0 = oz - rz; val y0 = oy
            val x1 = ox + rx; val z1 = oz + rz; val y1 = oy
            val x2 = ox + rx; val z2 = oz + rz; val y2 = oy + height
            val x3 = ox - rx; val z3 = oz - rz; val y3 = oy + height

            putVert(x0, y0, z0, 0f, 1f, r, g, b, a)
            putVert(x1, y1, z1, 1f, 1f, r, g, b, a)
            putVert(x2, y2, z2, 1f, 0f, r, g, b, a)
            putVert(x0, y0, z0, 0f, 1f, r, g, b, a)
            putVert(x2, y2, z2, 1f, 0f, r, g, b, a)
            putVert(x3, y3, z3, 0f, 0f, r, g, b, a)
        }

        // 1. Outer flame tongue
        putVerticalQuad(sx, 0f, sz, 0.48f * fl, 0.68f * fl, camBillboardYaw, 1.0f, 0.44f, 0.10f, 0.90f)
        // 2. Bright inner core
        putVerticalQuad(-sx * 0.5f, 0.04f, -sz * 0.5f, 0.26f * fl, 0.42f * fl, camBillboardYaw + 0.15f, 1.0f, 0.86f, 0.40f, 0.98f)
        // 3. Soft radial flame bloom
        putVerticalQuad(0f, -0.30f, 0f, 1.45f * fl, 1.45f * fl, camBillboardYaw, 1.0f, 0.48f, 0.14f, 0.22f * fl)

        // 4. Ground warm splash quad (verts 18..23)
        val gs = 4.2f * (0.92f + fl * 0.08f) * 0.5f
        val ga = 0.18f * fl
        val gr = 1.0f; val gg = 0.46f; val gb = 0.12f
        putVert(-gs, 0f, -gs, 0f, 0f, gr, gg, gb, ga)
        putVert(-gs, 0f, gs, 0f, 1f, gr, gg, gb, ga)
        putVert(gs, 0f, gs, 1f, 1f, gr, gg, gb, ga)
        putVert(-gs, 0f, -gs, 0f, 0f, gr, gg, gb, ga)
        putVert(gs, 0f, gs, 1f, 1f, gr, gg, gb, ga)
        putVert(gs, 0f, -gs, 1f, 0f, gr, gg, gb, ga)
    }

    /**
     * Stamps the precomputed single-torch flame template at an active visible brazier world location
     * without recomputing any fire math. Returns the next float cursor inside [outBatchVerts].
     */
    fun stampTorchInstance(
        localTemplate: FloatArray,
        flameOriginX: Float,
        flameOriginY: Float,
        flameOriginZ: Float,
        groundOriginX: Float,
        groundOriginY: Float,
        groundOriginZ: Float,
        weight: Float,
        outBatchVerts: FloatArray,
        outFloatOffset: Int
    ): Int {
        val w = weight.coerceIn(0f, 1f)
        var dst = outFloatOffset
        var src = 0
        // Flame billboard quads (0..17)
        for (vi in 0 until FLAME_VERTS_COUNT) {
            outBatchVerts[dst++] = localTemplate[src++] + flameOriginX
            outBatchVerts[dst++] = localTemplate[src++] + flameOriginY
            outBatchVerts[dst++] = localTemplate[src++] + flameOriginZ
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++] * w
        }
        // Ground glow quad (18..23)
        for (vi in GROUND_VERT_START until VERTS_PER_TORCH) {
            outBatchVerts[dst++] = localTemplate[src++] + groundOriginX
            outBatchVerts[dst++] = localTemplate[src++] + groundOriginY
            outBatchVerts[dst++] = localTemplate[src++] + groundOriginZ
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++] * w
        }
        return dst
    }

    /**
     * Stamps only the 3 vertical flame billboard quads (no ground splash) for visible lit torches
     * beyond the dynamic point-light slot budget, reusing the precomputed single-torch template.
     */
    fun stampFlameOnlyInstance(
        localTemplate: FloatArray,
        flameOriginX: Float,
        flameOriginY: Float,
        flameOriginZ: Float,
        weight: Float,
        outBatchVerts: FloatArray,
        outFloatOffset: Int
    ): Int {
        val w = weight.coerceIn(0f, 1f)
        var dst = outFloatOffset
        var src = 0
        for (vi in 0 until FLAME_VERTS_COUNT) {
            outBatchVerts[dst++] = localTemplate[src++] + flameOriginX
            outBatchVerts[dst++] = localTemplate[src++] + flameOriginY
            outBatchVerts[dst++] = localTemplate[src++] + flameOriginZ
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++]
            outBatchVerts[dst++] = localTemplate[src++] * w
        }
        return dst
    }
}

/**
 * Allocation-free ring/queue tracker of recent hero XZ positions for ground-fog
 * wake carving whose length and fade are driven by traveled path distance.
 */
class HeroFogTrailTracker {
    companion object {
        const val MAX_NODES = 7
        const val DEFAULT_PATH_REF_SPEED_MPS = 2.2f
    }

    private val nodeX = FloatArray(MAX_NODES)
    private val nodeZ = FloatArray(MAX_NODES)
    private val nodeSpawnDistM = FloatArray(MAX_NODES)
    var nodeCount: Int = 0
        private set

    private var cumulativeDistM = 0f
    private var prevHeroX = 0f
    private var prevHeroZ = 0f
    private var anchorX = 0f
    private var anchorZ = 0f
    private var anchorInitialized = false

    fun reset() {
        nodeCount = 0
        cumulativeDistM = 0f
        anchorInitialized = false
    }

    fun update(
        heroX: Float,
        heroZ: Float,
        dt: Float,
        enabled: Boolean,
        fadeSec: Float,
        sampleStepM: Float
    ): Int {
        if (!enabled || fadeSec <= 0.05f) {
            reset()
            return 0
        }
        val fadeDistM = (fadeSec * DEFAULT_PATH_REF_SPEED_MPS).coerceAtLeast(0.4f)
        val safeStep = sampleStepM.coerceIn(0.15f, 1.50f)

        if (!anchorInitialized) {
            prevHeroX = heroX
            prevHeroZ = heroZ
            anchorX = heroX
            anchorZ = heroZ
            cumulativeDistM = 0f
            anchorInitialized = true
            nodeCount = 0
            return 0
        }

        // Guard against teleports / level transitions
        val stepMoveDist = hypot(heroX - prevHeroX, heroZ - prevHeroZ)
        if (stepMoveDist > 4.0f) {
            nodeCount = 0
            prevHeroX = heroX
            prevHeroZ = heroZ
            anchorX = heroX
            anchorZ = heroZ
            cumulativeDistM = 0f
            return 0
        }
        cumulativeDistM += stepMoveDist
        prevHeroX = heroX
        prevHeroZ = heroZ

        // Expire oldest head nodes once hero has walked at least fadeDistM past them
        if (nodeCount > 0) {
            var drop = 0
            for (i in 0 until nodeCount) {
                val distSinceSpawn = cumulativeDistM - nodeSpawnDistM[i]
                if (i == drop && distSinceSpawn >= fadeDistM) {
                    drop++
                }
            }
            if (drop > 0) {
                val rem = nodeCount - drop
                if (rem <= 0) {
                    nodeCount = 0
                } else {
                    System.arraycopy(nodeX, drop, nodeX, 0, rem)
                    System.arraycopy(nodeZ, drop, nodeZ, 0, rem)
                    System.arraycopy(nodeSpawnDistM, drop, nodeSpawnDistM, 0, rem)
                    nodeCount = rem
                }
            }
        }

        // Record anchor when hero starts moving from idle, or record a new node every sampleStepM
        val moveDist = hypot(heroX - anchorX, heroZ - anchorZ)
        if (nodeCount == 0 && moveDist >= 0.08f) {
            pushNode(anchorX, anchorZ, cumulativeDistM)
            anchorX = heroX
            anchorZ = heroZ
        } else if (moveDist >= safeStep) {
            pushNode(heroX, heroZ, cumulativeDistM)
            anchorX = heroX
            anchorZ = heroZ
        }

        return nodeCount
    }

    private fun pushNode(x: Float, z: Float, spawnDistM: Float) {
        if (nodeCount >= MAX_NODES) {
            val rem = MAX_NODES - 1
            System.arraycopy(nodeX, 1, nodeX, 0, rem)
            System.arraycopy(nodeZ, 1, nodeZ, 0, rem)
            System.arraycopy(nodeSpawnDistM, 1, nodeSpawnDistM, 0, rem)
            nodeCount = rem
        }
        val idx = nodeCount++
        nodeX[idx] = x
        nodeZ[idx] = z
        nodeSpawnDistM[idx] = spawnDistM
    }

    /** Packs [MAX_NODES] vec4 uniforms `(x, z, life, 0.0)` into [outVec4] (length >= 28). */
    fun packUniforms(fadeSec: Float, outVec4: FloatArray) {
        val fadeDistM = (fadeSec * DEFAULT_PATH_REF_SPEED_MPS).coerceAtLeast(0.4f)
        val invFadeDist = 1f / fadeDistM
        for (i in 0 until MAX_NODES) {
            val base = i * 4
            if (i < nodeCount) {
                val traveled = (cumulativeDistM - nodeSpawnDistM[i]).coerceAtLeast(0f)
                outVec4[base] = nodeX[i]
                outVec4[base + 1] = nodeZ[i]
                outVec4[base + 2] = (1f - traveled * invFadeDist).coerceIn(0f, 1f)
                outVec4[base + 3] = 0f
            } else {
                outVec4[base] = 0f
                outVec4[base + 1] = 0f
                outVec4[base + 2] = 0f
                outVec4[base + 3] = 0f
            }
        }
    }
}

/**
 * Zero-allocation OpenGL ES 3.0 sprite batcher using [BatchedFlameProgram] (9 floats/vert)
 * to collapse dozens of ground shadows, decals, dust/smoke particles, embers, and torch flames
 * into a single draw call per (texture, blendMode).
 */
internal class TransparentSpriteBatcher(private val maxQuads: Int = 1024) {
    private val maxVerts = maxQuads * 6
    private val maxFloats = maxVerts * SharedEnvTorchFire.FLOATS_PER_VERT
    private val cpuVerts = FloatArray(maxFloats)
    private val directBuf: FloatBuffer = ByteBuffer
        .allocateDirect(maxFloats * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private var vboId: Int = 0
    private var vaoId: Int = 0
    private var vaoProgId: Int = 0
    private var vertCount: Int = 0
    private var floatCursor: Int = 0

    fun initGl() {
        dispose()
        val vboIds = IntArray(1)
        GLES30.glGenBuffers(1, vboIds, 0)
        vboId = vboIds[0]
        if (vboId != 0) {
            GlResourceTracker.onBufferCreated()
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, maxFloats * 4, null, GLES30.GL_DYNAMIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        }
        val vaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        vaoId = vaoIds[0]
        if (vaoId != 0) GlResourceTracker.onVaoCreated()
        vaoProgId = 0
        vertCount = 0
        floatCursor = 0
    }

    fun dispose() {
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
            vaoProgId = 0
            GlResourceTracker.onVaoDisposed()
        }
        if (vboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
            GlResourceTracker.onBufferDisposed()
        }
        vertCount = 0
        floatCursor = 0
    }

    fun begin() {
        vertCount = 0
        floatCursor = 0
    }

    private fun putVert(x: Float, y: Float, z: Float, u: Float, v: Float, r: Float, g: Float, b: Float, a: Float) {
        val arr = cpuVerts
        var c = floatCursor
        arr[c++] = x; arr[c++] = y; arr[c++] = z
        arr[c++] = u; arr[c++] = v
        arr[c++] = r; arr[c++] = g; arr[c++] = b; arr[c++] = a
        floatCursor = c
    }

    fun addGroundQuad(
        x: Float, y: Float, z: Float,
        sx: Float, sz: Float, yawRad: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        if (vertCount + 6 > maxVerts) return
        val hx = sx * 0.5f
        val hz = sz * 0.5f
        val x0: Float; val z0: Float
        val x1: Float; val z1: Float
        val x2: Float; val z2: Float
        val x3: Float; val z3: Float
        if (yawRad == 0f) {
            x0 = x - hx; z0 = z - hz
            x1 = x - hx; z1 = z + hz
            x2 = x + hx; z2 = z + hz
            x3 = x + hx; z3 = z - hz
        } else {
            val cosY = cos(yawRad)
            val sinY = sin(yawRad)
            val rxX = hx * cosY; val rxZ = -hx * sinY
            val rzX = hz * sinY; val rzZ = hz * cosY
            x0 = x - rxX - rzX; z0 = z - rxZ - rzZ
            x1 = x - rxX + rzX; z1 = z - rxZ + rzZ
            x2 = x + rxX + rzX; z2 = z + rxZ + rzZ
            x3 = x + rxX - rzX; z3 = z + rxZ - rzZ
        }
        putVert(x0, y, z0, 0f, 0f, r, g, b, a)
        putVert(x1, y, z1, 0f, 1f, r, g, b, a)
        putVert(x2, y, z2, 1f, 1f, r, g, b, a)
        putVert(x0, y, z0, 0f, 0f, r, g, b, a)
        putVert(x2, y, z2, 1f, 1f, r, g, b, a)
        putVert(x3, y, z3, 1f, 0f, r, g, b, a)
        vertCount += 6
    }

    fun addVerticalQuad(
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, yawRad: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        if (vertCount + 6 > maxVerts) return
        val hx = sx * 0.5f
        val cosY = cos(yawRad)
        val sinY = sin(yawRad)
        val rx = hx * cosY
        val rz = -hx * sinY
        val x0 = x - rx; val z0 = z - rz
        val x1 = x + rx; val z1 = z + rz
        val yTop = y + sy
        putVert(x0, y, z0, 0f, 1f, r, g, b, a)
        putVert(x1, y, z1, 1f, 1f, r, g, b, a)
        putVert(x1, yTop, z1, 1f, 0f, r, g, b, a)
        putVert(x0, y, z0, 0f, 1f, r, g, b, a)
        putVert(x1, yTop, z1, 1f, 0f, r, g, b, a)
        putVert(x0, yTop, z0, 0f, 0f, r, g, b, a)
        vertCount += 6
    }

    fun flush(
        prog: BatchedFlameProgram,
        vpMatrix: FloatArray,
        texId: Int,
        perfProfiler: PerfProfiler? = null
    ) {
        val count = vertCount
        val floats = floatCursor
        if (count == 0 || vboId == 0) {
            vertCount = 0
            floatCursor = 0
            return
        }
        directBuf.position(0)
        directBuf.put(cpuVerts, 0, floats)
        directBuf.position(0)

        GLES30.glUseProgram(prog.programId)
        GLES30.glUniformMatrix4fv(prog.uMvp, 1, false, vpMatrix, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glUniform1i(prog.uTex, 0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, floats * 4, directBuf)
        if (vaoId != 0) {
            GLES30.glBindVertexArray(vaoId)
            if (vaoProgId != prog.programId) {
                GLES30.glEnableVertexAttribArray(prog.aPos)
                GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 0)
                GLES30.glEnableVertexAttribArray(prog.aUv)
                GLES30.glVertexAttribPointer(prog.aUv, 2, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 12)
                GLES30.glEnableVertexAttribArray(prog.aColor)
                GLES30.glVertexAttribPointer(prog.aColor, 4, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 20)
                vaoProgId = prog.programId
            }
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count)
            GLES30.glBindVertexArray(0)
        } else {
            GLES30.glEnableVertexAttribArray(prog.aPos)
            GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 0)
            GLES30.glEnableVertexAttribArray(prog.aUv)
            GLES30.glVertexAttribPointer(prog.aUv, 2, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 12)
            GLES30.glEnableVertexAttribArray(prog.aColor)
            GLES30.glVertexAttribPointer(prog.aColor, 4, GLES30.GL_FLOAT, false, SharedEnvTorchFire.STRIDE_BYTES, 20)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count)
            GLES30.glDisableVertexAttribArray(prog.aColor)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        perfProfiler?.recordCurrentStageDraw(1, count / 3)
        vertCount = 0
        floatCursor = 0
    }
}

