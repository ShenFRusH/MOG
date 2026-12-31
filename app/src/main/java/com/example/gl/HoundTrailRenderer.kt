package com.example.gl

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Allocation-free additive long-exposure motion ribbon for moving [com.example.model.EnemyKind.HOUND]s.
 * Stationary hounds neither allocate nor update slots; all active ribbons render in a single
 * batched `GL_TRIANGLES` draw call using [BatchedFlameProgram] inside the additive transparent pass.
 */
class HoundTrailRenderer {

    private class TrailSlot {
        var enemyId: Int = -1
        var count: Int = 0
        var lastMoveTime: Float = 0f
        val x = FloatArray(MAX_POINTS)
        val y = FloatArray(MAX_POINTS)
        val z = FloatArray(MAX_POINTS)
        val rx = FloatArray(MAX_POINTS)
        val rz = FloatArray(MAX_POINTS)
        val age = FloatArray(MAX_POINTS)

        fun clear() {
            enemyId = -1
            count = 0
            lastMoveTime = 0f
        }

        fun advanceAndDrop(dt: Float, maxAgeSec: Float, maxPoints: Int) {
            if (count == 0) return
            var drop = 0
            for (i in 0 until count) {
                age[i] += dt
                if (i == drop && age[i] >= maxAgeSec) {
                    drop++
                }
            }
            val limitDrop = (count - maxPoints).coerceAtLeast(0)
            if (limitDrop > drop) drop = limitDrop
            if (drop > 0) {
                val rem = count - drop
                if (rem <= 0) {
                    clear()
                } else {
                    System.arraycopy(x, drop, x, 0, rem)
                    System.arraycopy(y, drop, y, 0, rem)
                    System.arraycopy(z, drop, z, 0, rem)
                    System.arraycopy(rx, drop, rx, 0, rem)
                    System.arraycopy(rz, drop, rz, 0, rem)
                    System.arraycopy(age, drop, age, 0, rem)
                    count = rem
                }
            }
        }

        fun pushPoint(px: Float, py: Float, pz: Float, dirX: Float, dirZ: Float, maxPoints: Int, sampleMinIntervalSec: Float) {
            // Sideways normal perpendicular to motion direction
            val sideX = -dirZ
            val sideZ = dirX
            if (count > 0) {
                val last = count - 1
                val dx = px - x[last]
                val dz = pz - z[last]
                val distSq = dx * dx + dz * dz
                if (distSq < MIN_STEP_SQ && age[last] < sampleMinIntervalSec) {
                    // Refresh tip position smoothly without consuming ring capacity
                    x[last] = px
                    y[last] = py
                    z[last] = pz
                    rx[last] = sideX
                    rz[last] = sideZ
                    age[last] = 0f
                    return
                }
            }
            if (count >= maxPoints) {
                val drop = count - maxPoints + 1
                val rem = count - drop
                if (rem > 0) {
                    System.arraycopy(x, drop, x, 0, rem)
                    System.arraycopy(y, drop, y, 0, rem)
                    System.arraycopy(z, drop, z, 0, rem)
                    System.arraycopy(rx, drop, rx, 0, rem)
                    System.arraycopy(rz, drop, rz, 0, rem)
                    System.arraycopy(age, drop, age, 0, rem)
                    count = rem
                } else {
                    count = 0
                }
            }
            val i = count++
            x[i] = px
            y[i] = py
            z[i] = pz
            rx[i] = sideX
            rz[i] = sideZ
            age[i] = 0f
        }
    }

    private val slots = Array(MAX_SLOTS) { TrailSlot() }
    private val slotSeenThisFrame = BooleanArray(MAX_SLOTS)
    private var lastGenId = -1L

    private val scratch = FloatArray(MAX_VERTS * FLOATS_PER_VERT)
    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(MAX_VERTS * FLOATS_PER_VERT * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private var vboId: Int = 0
    private var vaoId: Int = 0
    private var vaoProgId: Int = 0
    private val deleteBuf = IntArray(1)

    private var activeVertCount: Int = 0
    var lastDrawCalls: Int = 0
        private set
    var lastTriangles: Int = 0
        private set

    init {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        vboId = ids[0]
        if (vboId != 0) GlResourceTracker.onBufferCreated()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            MAX_VERTS * FLOATS_PER_VERT * 4,
            null,
            GLES30.GL_DYNAMIC_DRAW
        )
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        val vaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        vaoId = vaoIds[0]
        if (vaoId != 0) GlResourceTracker.onVaoCreated()
    }

    fun dispose() {
        if (vaoId != 0) {
            deleteBuf[0] = vaoId
            GLES30.glDeleteVertexArrays(1, deleteBuf, 0)
            GlResourceTracker.onVaoDisposed()
            vaoId = 0
            vaoProgId = 0
        }
        if (vboId != 0) {
            deleteBuf[0] = vboId
            GLES30.glDeleteBuffers(1, deleteBuf, 0)
            GlResourceTracker.onBufferDisposed()
            vboId = 0
        }
        clear()
    }

    fun clear() {
        for (i in slots.indices) slots[i].clear()
        activeVertCount = 0
    }

    fun beginFrame(dtRaw: Float, generationId: Long, enabled: Boolean, maxPointsCfg: Int, durationCfg: Float) {
        if (generationId != lastGenId) {
            clear()
            lastGenId = generationId
        }
        if (!enabled) {
            if (activeVertCount > 0) clear()
            return
        }
        val dt = dtRaw.coerceIn(0f, 0.05f)
        val maxPts = maxPointsCfg.coerceIn(6, MAX_POINTS)
        val maxAge = durationCfg.coerceIn(0.20f, 0.55f)
        for (i in slots.indices) {
            slotSeenThisFrame[i] = false
            if (slots[i].count > 0) {
                slots[i].advanceAndDrop(dt, maxAge, maxPts)
            }
        }
    }

    /**
     * Records a sample ONLY if the hound's velocity exceeds [SPEED_THRESH_SQ].
     * Stationary hounds never allocate a slot or write to trail buffers.
     */
    fun recordMovingHound(
        enemyId: Int,
        wx: Float,
        wy: Float,
        wz: Float,
        vx: Float,
        vz: Float,
        maxPointsCfg: Int,
        durationCfg: Float
    ) {
        val speedSq = vx * vx + vz * vz
        if (speedSq <= SPEED_THRESH_SQ) return

        val maxPts = maxPointsCfg.coerceIn(6, MAX_POINTS)
        val maxAge = durationCfg.coerceIn(0.20f, 0.55f)
        val sampleInterval = (maxAge / (maxPts - 1).coerceAtLeast(1)).coerceIn(0.025f, 0.08f)

        var slotIdx = -1
        var freeIdx = -1
        for (i in slots.indices) {
            val s = slots[i]
            if (s.enemyId == enemyId) {
                slotIdx = i
                break
            }
            if (freeIdx < 0 && s.count == 0) {
                freeIdx = i
            }
        }
        if (slotIdx < 0) slotIdx = freeIdx
        if (slotIdx < 0) return

        val spd = kotlin.math.sqrt(speedSq).coerceAtLeast(0.001f)
        val slot = slots[slotIdx]
        slot.enemyId = enemyId
        slotSeenThisFrame[slotIdx] = true
        slot.pushPoint(wx, wy, wz, vx / spd, vz / spd, maxPts, sampleInterval)
    }

    fun endFrame(enabled: Boolean, maxPointsCfg: Int, durationCfg: Float, alphaCfg: Float) {
        activeVertCount = 0
        if (!enabled) return
        val maxPts = maxPointsCfg.coerceIn(6, MAX_POINTS)
        val maxAge = durationCfg.coerceIn(0.20f, 0.55f)
        val baseAlpha = alphaCfg.coerceIn(0f, 1f)
        if (baseAlpha <= 0.01f) return

        var floatCursor = 0
        for (si in slots.indices) {
            val s = slots[si]
            val cnt = s.count
            if (cnt < 2) continue
            val usable = minOf(cnt, maxPts)
            for (pi in 0 until usable - 1) {
                val t0 = pi.toFloat() / (usable - 1).coerceAtLeast(1)
                val t1 = (pi + 1).toFloat() / (usable - 1).coerceAtLeast(1)

                val ageFade0 = (1f - s.age[pi] / maxAge).coerceIn(0f, 1f).pow(1.25f)
                val ageFade1 = (1f - s.age[pi + 1] / maxAge).coerceIn(0f, 1f).pow(1.25f)
                val tailFade0 = t0.pow(1.45f)
                val tailFade1 = t1.pow(1.45f)

                val a0 = baseAlpha * ageFade0 * tailFade0
                val a1 = baseAlpha * ageFade1 * tailFade1
                if (a0 <= 0.004f && a1 <= 0.004f) continue

                val w0 = 0.03f + 0.14f * t0
                val w1 = 0.03f + 0.14f * t1

                val x0L = s.x[pi] - s.rx[pi] * w0
                val z0L = s.z[pi] - s.rz[pi] * w0
                val x0R = s.x[pi] + s.rx[pi] * w0
                val z0R = s.z[pi] + s.rz[pi] * w0
                val y0 = s.y[pi]

                val x1L = s.x[pi + 1] - s.rx[pi + 1] * w1
                val z1L = s.z[pi + 1] - s.rz[pi + 1] * w1
                val x1R = s.x[pi + 1] + s.rx[pi + 1] * w1
                val z1R = s.z[pi + 1] + s.rz[pi + 1] * w1
                val y1 = s.y[pi + 1]

                // Emit 2 triangles using vertical slice u=0.5, v=0.14..0.86 on radialGlow for soft feathered ribbon edges
                val r0 = 1.0f; val g0 = 0.12f + 0.08f * t0; val b0 = 0.04f
                val r1 = 1.0f; val g1 = 0.12f + 0.08f * t1; val b1 = 0.04f

                if (activeVertCount + 6 > MAX_VERTS) break

                floatCursor = emitVert(floatCursor, x0L, y0, z0L, 0.50f, 0.14f, r0, g0, b0, a0)
                floatCursor = emitVert(floatCursor, x0R, y0, z0R, 0.50f, 0.86f, r0, g0, b0, a0)
                floatCursor = emitVert(floatCursor, x1L, y1, z1L, 0.50f, 0.14f, r1, g1, b1, a1)

                floatCursor = emitVert(floatCursor, x0R, y0, z0R, 0.50f, 0.86f, r0, g0, b0, a0)
                floatCursor = emitVert(floatCursor, x1R, y1, z1R, 0.50f, 0.86f, r1, g1, b1, a1)
                floatCursor = emitVert(floatCursor, x1L, y1, z1L, 0.50f, 0.14f, r1, g1, b1, a1)

                activeVertCount += 6
            }
        }
        if (activeVertCount > 0) {
            vertexBuffer.clear()
            vertexBuffer.put(scratch, 0, activeVertCount * FLOATS_PER_VERT)
            vertexBuffer.flip()
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, activeVertCount * FLOATS_PER_VERT * 4, vertexBuffer)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        }
    }

    private fun emitVert(
        idx: Int,
        px: Float, py: Float, pz: Float,
        u: Float, v: Float,
        r: Float, g: Float, b: Float, a: Float
    ): Int {
        var c = idx
        scratch[c++] = px
        scratch[c++] = py
        scratch[c++] = pz
        scratch[c++] = u
        scratch[c++] = v
        scratch[c++] = r
        scratch[c++] = g
        scratch[c++] = b
        scratch[c++] = a
        return c
    }

    fun draw(flameProgram: BatchedFlameProgram, vpMatrix: FloatArray, texId: Int) {
        lastDrawCalls = 0
        lastTriangles = 0
        if (activeVertCount <= 0 || vboId == 0) return

        GLES30.glUseProgram(flameProgram.programId)
        GLES30.glUniformMatrix4fv(flameProgram.uMvp, 1, false, vpMatrix, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glUniform1i(flameProgram.uTex, 0)

        if (vaoId != 0) {
            GLES30.glBindVertexArray(vaoId)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            if (vaoProgId != flameProgram.programId) {
                GLES30.glEnableVertexAttribArray(flameProgram.aPos)
                GLES30.glVertexAttribPointer(flameProgram.aPos, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 0)
                GLES30.glEnableVertexAttribArray(flameProgram.aUv)
                GLES30.glVertexAttribPointer(flameProgram.aUv, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, 12)
                GLES30.glEnableVertexAttribArray(flameProgram.aColor)
                GLES30.glVertexAttribPointer(flameProgram.aColor, 4, GLES30.GL_FLOAT, false, STRIDE_BYTES, 20)
                vaoProgId = flameProgram.programId
            }
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, activeVertCount)
            GLES30.glBindVertexArray(0)
        } else {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glEnableVertexAttribArray(flameProgram.aPos)
            GLES30.glVertexAttribPointer(flameProgram.aPos, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 0)
            GLES30.glEnableVertexAttribArray(flameProgram.aUv)
            GLES30.glVertexAttribPointer(flameProgram.aUv, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, 12)
            GLES30.glEnableVertexAttribArray(flameProgram.aColor)
            GLES30.glVertexAttribPointer(flameProgram.aColor, 4, GLES30.GL_FLOAT, false, STRIDE_BYTES, 20)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, activeVertCount)
            GLES30.glDisableVertexAttribArray(flameProgram.aColor)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        lastDrawCalls = 1
        lastTriangles = activeVertCount / 3
    }

    companion object {
        const val MAX_SLOTS = 28
        const val MAX_POINTS = 8
        private const val MIN_STEP_SQ = 0.08f * 0.08f
        private const val SPEED_THRESH_SQ = 0.55f * 0.55f
        private const val FLOATS_PER_VERT = 9
        private const val STRIDE_BYTES = FLOATS_PER_VERT * 4
        private const val MAX_VERTS = MAX_SLOTS * (MAX_POINTS - 1) * 6
    }
}
