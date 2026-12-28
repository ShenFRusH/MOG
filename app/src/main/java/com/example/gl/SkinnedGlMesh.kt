package com.example.gl

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Interleaved vertex buffer for GPU vertex skinning:
 * pos(3), normal(3), uv(2), color(3), boneIndex(1), boneIndex2(1), boneWeight(1) = 14 floats = 56 bytes.
 * Caches OpenGL ES 3.0 VAOs lazily for [SkinnedLitProgram] and [SkinnedShadowProgram].
 */
class SkinnedGlMesh(data: FloatArray) {
    val vertexCount: Int = data.size / FLOATS_PER_VERTEX
    var vboId: Int
        private set
    private var litVaoId: Int = 0
    private var litVaoProgram: Int = 0
    private var shadowVaoId: Int = 0
    private var shadowVaoProgram: Int = 0
    private val deleteBuf = IntArray(1)

    init {
        if (vertexCount > 0) {
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            vboId = ids[0]
            val buf = ByteBuffer.allocateDirect(data.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(data)
            buf.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GlResourceTracker.onMeshCreated(vertexCount, hasVao = false)
        } else {
            vboId = 0
        }
    }

    fun drawSkinnedLit(prog: SkinnedLitProgram) {
        if (vertexCount == 0 || vboId == 0) return
        if (litVaoId == 0 || litVaoProgram != prog.programId) {
            if (litVaoId == 0) {
                GLES30.glGenVertexArrays(1, deleteBuf, 0)
                litVaoId = deleteBuf[0]
                if (litVaoId != 0) GlResourceTracker.onVaoCreated()
            }
            litVaoProgram = prog.programId
            GLES30.glBindVertexArray(litVaoId)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            if (prog.aPos >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aPos)
                GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 0)
            }
            if (prog.aNormal >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aNormal)
                GLES30.glVertexAttribPointer(prog.aNormal, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 12)
            }
            if (prog.aUv >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aUv)
                GLES30.glVertexAttribPointer(prog.aUv, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, 24)
            }
            if (prog.aColor >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aColor)
                GLES30.glVertexAttribPointer(prog.aColor, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 32)
            }
            if (prog.aBoneIndex >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aBoneIndex)
                GLES30.glVertexAttribPointer(prog.aBoneIndex, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, 44)
            }
            if (prog.aBoneIndex2 >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aBoneIndex2)
                GLES30.glVertexAttribPointer(prog.aBoneIndex2, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, 48)
            }
            if (prog.aBoneWeight >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aBoneWeight)
                GLES30.glVertexAttribPointer(prog.aBoneWeight, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, 52)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        } else {
            GLES30.glBindVertexArray(litVaoId)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
    }

    fun drawSkinnedShadow(prog: SkinnedShadowProgram) {
        if (vertexCount == 0 || vboId == 0) return
        if (shadowVaoId == 0 || shadowVaoProgram != prog.programId) {
            if (shadowVaoId == 0) {
                GLES30.glGenVertexArrays(1, deleteBuf, 0)
                shadowVaoId = deleteBuf[0]
                if (shadowVaoId != 0) GlResourceTracker.onVaoCreated()
            }
            shadowVaoProgram = prog.programId
            GLES30.glBindVertexArray(shadowVaoId)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            if (prog.aPos >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aPos)
                GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 0)
            }
            if (prog.aBoneIndex >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aBoneIndex)
                GLES30.glVertexAttribPointer(prog.aBoneIndex, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, 44)
            }
            if (prog.aBoneIndex2 >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aBoneIndex2)
                GLES30.glVertexAttribPointer(prog.aBoneIndex2, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, 48)
            }
            if (prog.aBoneWeight >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aBoneWeight)
                GLES30.glVertexAttribPointer(prog.aBoneWeight, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, 52)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        } else {
            GLES30.glBindVertexArray(shadowVaoId)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
    }

    fun dispose() {
        if (litVaoId != 0) {
            deleteBuf[0] = litVaoId
            GLES30.glDeleteVertexArrays(1, deleteBuf, 0)
            GlResourceTracker.onVaoDisposed()
            litVaoId = 0
            litVaoProgram = 0
        }
        if (shadowVaoId != 0) {
            deleteBuf[0] = shadowVaoId
            GLES30.glDeleteVertexArrays(1, deleteBuf, 0)
            GlResourceTracker.onVaoDisposed()
            shadowVaoId = 0
            shadowVaoProgram = 0
        }
        if (vboId != 0) {
            deleteBuf[0] = vboId
            GLES30.glDeleteBuffers(1, deleteBuf, 0)
            GlResourceTracker.onMeshDisposed(vertexCount, hadVao = false)
            vboId = 0
        }
    }

    companion object {
        const val FLOATS_PER_VERTEX = 14
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
    }
}
