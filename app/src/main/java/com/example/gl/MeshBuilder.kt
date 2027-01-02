package com.example.gl

import android.opengl.GLES30
import com.example.game.CryptData
import com.example.game.DungeonFloor
import com.example.game.LEVEL1_CONFIG
import com.example.game.Level1Data
import com.example.game.StorehouseData
import com.example.game.TILE_FLOOR
import com.example.game.TILE_WALL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Interleaved vertex buffer: pos(3), normal(3), uv(2) = 8 floats = 32 bytes.
 * Uses OpenGL ES 3.0 VAOs lazily cached per shader program (GL thread only)
 * with deterministic cleanup in [dispose].
 */
class GlMesh(data: FloatArray) {
    val vertexCount: Int = data.size / 8
    var vboId: Int
        private set
    private var litVaoId: Int = 0
    private var litVaoProgram: Int = 0
    private var unlitVaoId: Int = 0
    private var unlitVaoProgram: Int = 0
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

    fun drawLit(prog: LitProgram) {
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
                GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, 32, 0)
            }
            if (prog.aNormal >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aNormal)
                GLES30.glVertexAttribPointer(prog.aNormal, 3, GLES30.GL_FLOAT, false, 32, 12)
            }
            if (prog.aUv >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aUv)
                GLES30.glVertexAttribPointer(prog.aUv, 2, GLES30.GL_FLOAT, false, 32, 24)
            }
            if (prog.aColor >= 0) {
                GLES30.glDisableVertexAttribArray(prog.aColor)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        } else {
            GLES30.glBindVertexArray(litVaoId)
        }
        if (prog.aColor >= 0 && !prog.aColorConstReady) {
            GLES30.glVertexAttrib3f(prog.aColor, 1f, 1f, 1f)
            prog.aColorConstReady = true
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
    }

    fun drawUnlit(prog: UnlitProgram) {
        if (vertexCount == 0 || vboId == 0) return
        if (unlitVaoId == 0 || unlitVaoProgram != prog.programId) {
            if (unlitVaoId == 0) {
                GLES30.glGenVertexArrays(1, deleteBuf, 0)
                unlitVaoId = deleteBuf[0]
                if (unlitVaoId != 0) GlResourceTracker.onVaoCreated()
            }
            unlitVaoProgram = prog.programId
            GLES30.glBindVertexArray(unlitVaoId)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            if (prog.aPos >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aPos)
                GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, 32, 0)
            }
            if (prog.aUv >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aUv)
                GLES30.glVertexAttribPointer(prog.aUv, 2, GLES30.GL_FLOAT, false, 32, 24)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        } else {
            GLES30.glBindVertexArray(unlitVaoId)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
    }

    fun drawShadow(prog: ShadowProgram) {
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
                GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, 32, 0)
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
        if (unlitVaoId != 0) {
            deleteBuf[0] = unlitVaoId
            GLES30.glDeleteVertexArrays(1, deleteBuf, 0)
            GlResourceTracker.onVaoDisposed()
            unlitVaoId = 0
            unlitVaoProgram = 0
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
}

class GreyboxMeshSet(
    val floorMesh: GlMesh,
    val wallMesh: GlMesh,
    val capMesh: GlMesh,
    var wallLightMaskTexId: Int = 0,
    val wallLightMaskOriginX: Float = 0f,
    val wallLightMaskOriginZ: Float = 0f,
    val wallLightMaskInvSizeX: Float = 1f,
    val wallLightMaskInvSizeZ: Float = 1f,
    val wallLightMaskMaxDist: Float = WallLightMaskBuilder.MAX_DIST_METERS
) {
    fun dispose() {
        floorMesh.dispose()
        wallMesh.dispose()
        capMesh.dispose()
        if (wallLightMaskTexId != 0) {
            GlTextureHelper.deleteTexture(wallLightMaskTexId)
            wallLightMaskTexId = 0
        }
    }
}

/**
 * Interleaved terrain vertex buffer: pos(3), normal(3), uv(2), splatWeights(4) = 12 floats = 48 bytes.
 * Supports smooth 4-texture blending with OpenGL ES 3.0 VAOs and resource tracking.
 */
class TerrainGlMesh(data: FloatArray) {
    val vertexCount: Int = data.size / 12
    var vboId: Int
        private set
    private var terrainVaoId: Int = 0
    private var terrainVaoProgram: Int = 0
    private var shadowVaoId: Int = 0
    private var shadowVaoProgram: Int = 0
    private var posOnlyVaoId: Int = 0
    private var posOnlyAttrib: Int = -1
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

    fun drawTerrain(prog: TerrainProgram) {
        if (vertexCount == 0 || vboId == 0) return
        if (terrainVaoId == 0 || terrainVaoProgram != prog.programId) {
            if (terrainVaoId == 0) {
                GLES30.glGenVertexArrays(1, deleteBuf, 0)
                terrainVaoId = deleteBuf[0]
                if (terrainVaoId != 0) GlResourceTracker.onVaoCreated()
            }
            terrainVaoProgram = prog.programId
            GLES30.glBindVertexArray(terrainVaoId)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            if (prog.aPos >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aPos)
                GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, 48, 0)
            }
            if (prog.aNormal >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aNormal)
                GLES30.glVertexAttribPointer(prog.aNormal, 3, GLES30.GL_FLOAT, false, 48, 12)
            }
            if (prog.aUv >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aUv)
                GLES30.glVertexAttribPointer(prog.aUv, 2, GLES30.GL_FLOAT, false, 48, 24)
            }
            if (prog.aWeights >= 0) {
                GLES30.glEnableVertexAttribArray(prog.aWeights)
                GLES30.glVertexAttribPointer(prog.aWeights, 4, GLES30.GL_FLOAT, false, 48, 32)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        } else {
            GLES30.glBindVertexArray(terrainVaoId)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
    }

    fun drawShadow(prog: ShadowProgram) {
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
                GLES30.glVertexAttribPointer(prog.aPos, 3, GLES30.GL_FLOAT, false, 48, 0)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        } else {
            GLES30.glBindVertexArray(shadowVaoId)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
    }

    fun drawPositionsOnly(aPos: Int) {
        if (vertexCount == 0 || vboId == 0 || aPos < 0) return
        if (posOnlyVaoId == 0 || posOnlyAttrib != aPos) {
            if (posOnlyVaoId == 0) {
                GLES30.glGenVertexArrays(1, deleteBuf, 0)
                posOnlyVaoId = deleteBuf[0]
                if (posOnlyVaoId != 0) GlResourceTracker.onVaoCreated()
            }
            posOnlyAttrib = aPos
            GLES30.glBindVertexArray(posOnlyVaoId)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glEnableVertexAttribArray(aPos)
            GLES30.glVertexAttribPointer(aPos, 3, GLES30.GL_FLOAT, false, 48, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        } else {
            GLES30.glBindVertexArray(posOnlyVaoId)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
    }

    fun dispose() {
        if (terrainVaoId != 0) {
            deleteBuf[0] = terrainVaoId
            GLES30.glDeleteVertexArrays(1, deleteBuf, 0)
            GlResourceTracker.onVaoDisposed()
            terrainVaoId = 0
            terrainVaoProgram = 0
        }
        if (shadowVaoId != 0) {
            deleteBuf[0] = shadowVaoId
            GLES30.glDeleteVertexArrays(1, deleteBuf, 0)
            GlResourceTracker.onVaoDisposed()
            shadowVaoId = 0
            shadowVaoProgram = 0
        }
        if (posOnlyVaoId != 0) {
            deleteBuf[0] = posOnlyVaoId
            GLES30.glDeleteVertexArrays(1, deleteBuf, 0)
            GlResourceTracker.onVaoDisposed()
            posOnlyVaoId = 0
            posOnlyAttrib = -1
        }
        if (vboId != 0) {
            deleteBuf[0] = vboId
            GLES30.glDeleteBuffers(1, deleteBuf, 0)
            GlResourceTracker.onMeshDisposed(vertexCount, hadVao = false)
            vboId = 0
        }
    }
}

class CemeteryMeshSet(
    val terrainMesh: TerrainGlMesh,
    val terrainChunks: List<TerrainChunk>,
    val spatialGrid: Level1SpatialGrid,
    val staticBatches: List<StaticBatchChunk>,
    val fenceCache: FenceMeshCache,
    val treeCache: TreeMeshCache,
    val cryptWallNorth: GlMesh,
    val cryptWallSouth: GlMesh,
    val cryptWallWest: GlMesh,
    val cryptWallEast: GlMesh,
    val cryptLintelMesh: GlMesh,
    val cryptPitWalls: GlMesh,
    val cryptRoofMesh: GlMesh,
    val storeWallNorth: GlMesh,
    val storeWallSouth: GlMesh,
    val storeWallWest: GlMesh,
    val storeWallEast: GlMesh,
    val storeLintelMesh: GlMesh,
    val storeFloorMesh: GlMesh,
    val storeRoofMesh: GlMesh,
    val stepsMesh: GlMesh,
    var fogMaskTexId: Int = 0,
    val fogMaskOriginX: Float = 0f,
    val fogMaskOriginZ: Float = 0f,
    val fogMaskInvSizeX: Float = 1f,
    val fogMaskInvSizeZ: Float = 1f,
    val fogMaskWidth: Int = StaticFogMaskBuilder.DEFAULT_SIZE,
    val fogMaskHeight: Int = StaticFogMaskBuilder.DEFAULT_SIZE,
    var fogMaskSliceLowY: Float = LEVEL1_CONFIG.fogCollisionSliceLowY,
    var fogMaskSliceMidY: Float = LEVEL1_CONFIG.fogCollisionSliceMidY,
    var fogMaskSliceHighY: Float = LEVEL1_CONFIG.fogCollisionSliceHighY,
    var wallLightMaskTexId: Int = 0,
    val wallLightMaskOriginX: Float = 0f,
    val wallLightMaskOriginZ: Float = 0f,
    val wallLightMaskInvSizeX: Float = 1f,
    val wallLightMaskInvSizeZ: Float = 1f,
    val wallLightMaskWidth: Int = WallLightMaskBuilder.LEVEL1_RESOLUTION,
    val wallLightMaskHeight: Int = WallLightMaskBuilder.LEVEL1_RESOLUTION,
    val wallLightMaskMaxDist: Float = WallLightMaskBuilder.MAX_DIST_METERS
) {
    fun dispose() {
        terrainMesh.dispose()
        for (ch in terrainChunks) {
            if (ch.mesh !== terrainMesh) ch.dispose()
        }
        for (sb in staticBatches) sb.dispose()
        fenceCache.dispose()
        treeCache.dispose()
        cryptWallNorth.dispose()
        cryptWallSouth.dispose()
        cryptWallWest.dispose()
        cryptWallEast.dispose()
        cryptLintelMesh.dispose()
        cryptPitWalls.dispose()
        cryptRoofMesh.dispose()
        storeWallNorth.dispose()
        storeWallSouth.dispose()
        storeWallWest.dispose()
        storeWallEast.dispose()
        storeLintelMesh.dispose()
        storeFloorMesh.dispose()
        storeRoofMesh.dispose()
        stepsMesh.dispose()
        if (fogMaskTexId != 0) {
            GlTextureHelper.deleteTexture(fogMaskTexId)
            fogMaskTexId = 0
        }
        if (wallLightMaskTexId != 0) {
            GlTextureHelper.deleteTexture(wallLightMaskTexId)
            wallLightMaskTexId = 0
        }
    }
}

private class TerrainVertexAcc(initialFloats: Int = 8192) {
    private var arr = FloatArray(initialFloats)
    private var size = 0

    private fun ensure(extra: Int) {
        if (size + extra > arr.size) {
            arr = arr.copyOf((arr.size * 2).coerceAtLeast(size + extra))
        }
    }

    fun vert(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        w0: Float, w1: Float, w2: Float, w3: Float
    ) {
        ensure(12)
        arr[size++] = x; arr[size++] = y; arr[size++] = z
        arr[size++] = nx; arr[size++] = ny; arr[size++] = nz
        arr[size++] = u; arr[size++] = v
        arr[size++] = w0; arr[size++] = w1; arr[size++] = w2; arr[size++] = w3
    }

    fun toArray(): FloatArray = arr.copyOf(size)
}

internal class VertexAcc(initialFloats: Int = 2048) {
    private var arr = FloatArray(initialFloats)
    private var size = 0

    private fun ensure(extra: Int) {
        if (size + extra > arr.size) {
            arr = arr.copyOf((arr.size * 2).coerceAtLeast(size + extra))
        }
    }

    fun vert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float) {
        ensure(8)
        arr[size++] = x; arr[size++] = y; arr[size++] = z
        arr[size++] = nx; arr[size++] = ny; arr[size++] = nz
        arr[size++] = u; arr[size++] = v
    }

    fun quad(
        x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
        nx: Float, ny: Float, nz: Float
    ) {
        vert(x0, y0, z0, nx, ny, nz, u0, v0)
        vert(x1, y1, z1, nx, ny, nz, u1, v1)
        vert(x2, y2, z2, nx, ny, nz, u2, v2)
        vert(x0, y0, z0, nx, ny, nz, u0, v0)
        vert(x2, y2, z2, nx, ny, nz, u2, v2)
        vert(x3, y3, z3, nx, ny, nz, u3, v3)
    }

    fun toArray(): FloatArray = arr.copyOf(size)
}

object MeshBuilder {
    fun buildGreyboxArena(floor: DungeonFloor): GreyboxMeshSet {
        val floors = VertexAcc(4096)
        val walls = VertexAcc(4096)
        val caps = VertexAcc(2048)

        val uvScale = 0.5f
        val hf = floor.heightField
        fun emitQuadRaw(
            acc: VertexAcc,
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, n0x: Float, n0y: Float, n0z: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, n1x: Float, n1y: Float, n1z: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, n2x: Float, n2y: Float, n2z: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float, n3x: Float, n3y: Float, n3z: Float
        ) {
            acc.vert(x0, y0, z0, n0x, n0y, n0z, u0, v0)
            acc.vert(x1, y1, z1, n1x, n1y, n1z, u1, v1)
            acc.vert(x2, y2, z2, n2x, n2y, n2z, u2, v2)
            acc.vert(x0, y0, z0, n0x, n0y, n0z, u0, v0)
            acc.vert(x2, y2, z2, n2x, n2y, n2z, u2, v2)
            acc.vert(x3, y3, z3, n3x, n3y, n3z, u3, v3)
        }

        fun addClosedBox(
            sides: VertexAcc,
            topAcc: VertexAcc,
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float
        ) {
            val vBot = (y1 - y0).coerceAtLeast(0.05f) * uvScale
            val uX0 = x0 * uvScale; val uX1 = x1 * uvScale
            val uZ0 = z0 * uvScale; val uZ1 = z1 * uvScale
            topAcc.quad(
                x0, y1, z0, uX0, uZ0,
                x0, y1, z1, uX0, uZ1,
                x1, y1, z1, uX1, uZ1,
                x1, y1, z0, uX1, uZ0,
                0f, 1f, 0f
            )
            // +Z face
            sides.quad(x0, y0, z1, uX0, vBot, x1, y0, z1, uX1, vBot, x1, y1, z1, uX1, 0f, x0, y1, z1, uX0, 0f, 0f, 0f, 1f)
            // -Z face
            sides.quad(x1, y0, z0, uX1, vBot, x0, y0, z0, uX0, vBot, x0, y1, z0, uX0, 0f, x1, y1, z0, uX1, 0f, 0f, 0f, -1f)
            // +X face
            sides.quad(x1, y0, z1, uZ1, vBot, x1, y0, z0, uZ0, vBot, x1, y1, z0, uZ0, 0f, x1, y1, z1, uZ1, 0f, 1f, 0f, 0f)
            // -X face
            sides.quad(x0, y0, z0, uZ0, vBot, x0, y0, z1, uZ1, vBot, x0, y1, z1, uZ1, 0f, x0, y1, z0, uZ0, 0f, -1f, 0f, 0f)
        }

        for (tz in 0 until floor.height) {
            for (tx in 0 until floor.width) {
                val t = floor.tileAt(tx, tz)
                val x0 = tx.toFloat()
                val z0 = tz.toFloat()
                val x1 = x0 + 1f
                val z1 = z0 + 1f

                when (t) {
                    TILE_FLOOR -> {
                        if (hf != null) {
                            val sub = 2
                            val dSub = 1f / sub
                            for (sz in 0 until sub) {
                                val az = z0 + sz * dSub
                                val bz = az + dSub
                                for (sx in 0 until sub) {
                                    val ax = x0 + sx * dSub
                                    val bx = ax + dSub
                                    val h00 = hf.heightAt(ax, az)
                                    val h01 = hf.heightAt(ax, bz)
                                    val h11 = hf.heightAt(bx, bz)
                                    val h10 = hf.heightAt(bx, az)
                                    val (n00x, n00y, n00z) = hf.normalAt(ax, az)
                                    val (n01x, n01y, n01z) = hf.normalAt(ax, bz)
                                    val (n11x, n11y, n11z) = hf.normalAt(bx, bz)
                                    val (n10x, n10y, n10z) = hf.normalAt(bx, az)
                                    emitQuadRaw(
                                        floors,
                                        ax, h00, az, ax * uvScale, az * uvScale, n00x, n00y, n00z,
                                        ax, h01, bz, ax * uvScale, bz * uvScale, n01x, n01y, n01z,
                                        bx, h11, bz, bx * uvScale, bz * uvScale, n11x, n11y, n11z,
                                        bx, h10, az, bx * uvScale, az * uvScale, n10x, n10y, n10z
                                    )
                                }
                            }
                        } else {
                            floors.quad(
                                x0, 0f, z0, x0 * uvScale, z0 * uvScale,
                                x0, 0f, z1, x0 * uvScale, z1 * uvScale,
                                x1, 0f, z1, x1 * uvScale, z1 * uvScale,
                                x1, 0f, z0, x1 * uvScale, z0 * uvScale,
                                0f, 1f, 0f
                            )
                        }
                    }
                    TILE_WALL -> {
                        val cutaway = floor.isCutawayWall(tx, tz)
                        val h = if (cutaway) 0.52f else 2.25f
                        addBoxFaces(walls, caps, x0, 0f, z0, x1, h, z1, floor, tx, tz, cullHidden = true)
                    }
                }
            }
        }

        // Polygon Platforms (walkable elevated tops in floorMesh, vertical side walls in wallMesh)
        for (p in floor.platforms) {
            addClosedBox(walls, floors, p.minX, p.baseY, p.minZ, p.maxX, p.topY, p.maxZ)
        }

        // Polygon Staircases (treads in floorMesh, risers & cheeks in wallMesh)
        for (s in floor.stairs) {
            val n = s.stepCount.coerceAtLeast(1)
            val baseBottom = min(s.startY, s.endY)
            for (k in 0 until n) {
                val t0 = k.toFloat() / n
                val t1 = (k + 1).toFloat() / n
                val stepTopY = s.startY + (s.endY - s.startY) * t1
                if (s.alongX) {
                    val span = s.maxX - s.minX
                    val sx0 = if (s.dirSign >= 0) s.minX + span * t0 else s.maxX - span * t1
                    val sx1 = if (s.dirSign >= 0) s.minX + span * t1 else s.maxX - span * t0
                    addClosedBox(walls, floors, sx0, baseBottom, s.minZ, sx1, stepTopY, s.maxZ)
                } else {
                    val span = s.maxZ - s.minZ
                    val sz0 = if (s.dirSign >= 0) s.minZ + span * t0 else s.maxZ - span * t1
                    val sz1 = if (s.dirSign >= 0) s.minZ + span * t1 else s.maxZ - span * t0
                    addClosedBox(walls, floors, s.minX, baseBottom, sz0, s.maxX, stepTopY, sz1)
                }
            }
        }

        // Polygon Ramps (walkable inclined deck in floorMesh with exact slope normal, side cheeks in wallMesh)
        for (r in floor.ramps) {
            val y00 = r.heightAt(r.minX, r.minZ)
            val y01 = r.heightAt(r.minX, r.maxZ)
            val y11 = r.heightAt(r.maxX, r.maxZ)
            val y10 = r.heightAt(r.maxX, r.minZ)
            // Compute surface normal from edges (00 -> 01) x (00 -> 10)Wait: for +Y up:
            // v1 = (0, y01-y00, dz), v2 = (dx, y10-y00, 0). v1 x v2 = (-dz*(y10-y00), dx*dz, -dx*(y01-y00))
            val dx = r.maxX - r.minX
            val dz = r.maxZ - r.minZ
            val nx = -dz * (y10 - y00)
            val ny = dx * dz
            val nz = -dx * (y01 - y00)
            val nLen = hypot(nx, hypot(ny, nz)).coerceAtLeast(1e-5f)
            val fnx = nx / nLen; val fny = ny / nLen; val fnz = nz / nLen
            floors.quad(
                r.minX, y00, r.minZ, r.minX * uvScale, r.minZ * uvScale,
                r.minX, y01, r.maxZ, r.minX * uvScale, r.maxZ * uvScale,
                r.maxX, y11, r.maxZ, r.maxX * uvScale, r.maxZ * uvScale,
                r.maxX, y10, r.minZ, r.maxX * uvScale, r.minZ * uvScale,
                fnx, fny, fnz
            )
            val baseBottom = min(r.startY, r.endY)
            // +Z side cheek
            walls.vert(r.minX, baseBottom, r.maxZ, 0f, 0f, 1f, r.minX * uvScale, 1f)
            walls.vert(r.maxX, baseBottom, r.maxZ, 0f, 0f, 1f, r.maxX * uvScale, 1f)
            walls.vert(r.maxX, y11, r.maxZ, 0f, 0f, 1f, r.maxX * uvScale, 0f)
            walls.vert(r.minX, baseBottom, r.maxZ, 0f, 0f, 1f, r.minX * uvScale, 1f)
            walls.vert(r.maxX, y11, r.maxZ, 0f, 0f, 1f, r.maxX * uvScale, 0f)
            walls.vert(r.minX, y01, r.maxZ, 0f, 0f, 1f, r.minX * uvScale, 0f)
            // -Z side cheek
            walls.vert(r.maxX, baseBottom, r.minZ, 0f, 0f, -1f, r.maxX * uvScale, 1f)
            walls.vert(r.minX, baseBottom, r.minZ, 0f, 0f, -1f, r.minX * uvScale, 1f)
            walls.vert(r.minX, y00, r.minZ, 0f, 0f, -1f, r.minX * uvScale, 0f)
            walls.vert(r.maxX, baseBottom, r.minZ, 0f, 0f, -1f, r.maxX * uvScale, 1f)
            walls.vert(r.minX, y00, r.minZ, 0f, 0f, -1f, r.minX * uvScale, 0f)
            walls.vert(r.maxX, y10, r.minZ, 0f, 0f, -1f, r.maxX * uvScale, 0f)
            // +X vertical end face
            walls.vert(r.maxX, baseBottom, r.maxZ, 1f, 0f, 0f, r.maxZ * uvScale, 1f)
            walls.vert(r.maxX, baseBottom, r.minZ, 1f, 0f, 0f, r.minZ * uvScale, 1f)
            walls.vert(r.maxX, y10, r.minZ, 1f, 0f, 0f, r.minZ * uvScale, 0f)
            walls.vert(r.maxX, baseBottom, r.maxZ, 1f, 0f, 0f, r.maxZ * uvScale, 1f)
            walls.vert(r.maxX, y10, r.minZ, 1f, 0f, 0f, r.minZ * uvScale, 0f)
            walls.vert(r.maxX, y11, r.maxZ, 1f, 0f, 0f, r.maxZ * uvScale, 0f)
            // -X vertical end face
            walls.vert(r.minX, baseBottom, r.minZ, -1f, 0f, 0f, r.minZ * uvScale, 1f)
            walls.vert(r.minX, baseBottom, r.maxZ, -1f, 0f, 0f, r.maxZ * uvScale, 1f)
            walls.vert(r.minX, y01, r.maxZ, -1f, 0f, 0f, r.maxZ * uvScale, 0f)
            walls.vert(r.minX, baseBottom, r.minZ, -1f, 0f, 0f, r.minZ * uvScale, 1f)
            walls.vert(r.minX, y01, r.maxZ, -1f, 0f, 0f, r.maxZ * uvScale, 0f)
            walls.vert(r.minX, y00, r.minZ, -1f, 0f, 0f, r.minZ * uvScale, 0f)
        }

        // Varying-height structural obstacles (including elevated walls on decks)
        for (o in floor.obstacles) {
            if (!o.alive) continue
            addClosedBox(walls, caps, o.x - o.halfW, o.baseY, o.z - o.halfD, o.x + o.halfW, o.topY, o.z + o.halfD)
        }

        val bakedWallMask = WallLightMaskBuilder.bakeDungeon(floor)
        val wallLightTexId = GlTextureHelper.uploadLuminanceMask(
            bakedWallMask.texels,
            bakedWallMask.width,
            bakedWallMask.height
        )

        return GreyboxMeshSet(
            floorMesh = GlMesh(floors.toArray()),
            wallMesh = GlMesh(walls.toArray()),
            capMesh = GlMesh(caps.toArray()),
            wallLightMaskTexId = wallLightTexId,
            wallLightMaskOriginX = bakedWallMask.originX,
            wallLightMaskOriginZ = bakedWallMask.originZ,
            wallLightMaskInvSizeX = 1f / bakedWallMask.spanX,
            wallLightMaskInvSizeZ = 1f / bakedWallMask.spanZ,
            wallLightMaskMaxDist = bakedWallMask.maxDistMeters
        )
    }

    /**
     * Builds the Level 1 cemetery terrain heightmap mesh, 16x16 terrain chunks, 14x14 spatial grid,
     * static chunk batches, merged fence/tree caches, and continuous masonry building shells.
     * Converts pure logic/generator coordinates `(x, y, zUp)` -> OpenGL `(x, yUp=zUp, z=y)`.
     */
    fun buildCemeteryMeshes(
        level1: Level1Data,
        floor: DungeonFloor,
        textures: TextureAtlas,
        sliceLowY: Float = LEVEL1_CONFIG.fogCollisionSliceLowY,
        sliceMidY: Float = LEVEL1_CONFIG.fogCollisionSliceMidY,
        sliceHighY: Float = LEVEL1_CONFIG.fogCollisionSliceHighY
    ): CemeteryMeshSet {
        val wCount = level1.heightSamplesW
        val hCount = level1.heightSamplesH
        val step = level1.sampleStepMeters
        val skirt = level1.skirtMeters
        val uvScale = 0.25f

        val crypt = level1.crypt
        val holeMinX = crypt.minX + 0.24f
        val holeMaxX = crypt.maxX - 0.24f
        val stairMinY = crypt.minY + 0.24f
        val stairMaxY = crypt.maxY - 0.24f

        val minX = -skirt
        val minY = -skirt
        val maxX = level1.mapMetersW + skirt
        val maxY = level1.mapMetersH + skirt
        val hMinX = holeMinX.coerceIn(minX, maxX)
        val hMaxX = holeMaxX.coerceIn(minX, maxX)
        val hMinY = stairMinY.coerceIn(minY, maxY)
        val hMaxY = stairMaxY.coerceIn(minY, maxY)

        fun emitFlatVert(acc: TerrainVertexAcc, wx: Float, wy: Float) {
            // Flat floor at y = 0, upward GL normal (0, 1, 0), UV strictly anchored to origin (0, 0)
            acc.vert(wx, 0f, wy, 0f, 1f, 0f, wx * uvScale, wy * uvScale, 1f, 0f, 0f, 0f)
        }

        fun emitFlatQuad(acc: TerrainVertexAcc, x0: Float, x1: Float, y0: Float, y1: Float): Int {
            if (x1 <= x0 + 0.001f || y1 <= y0 + 0.001f) return 0
            // CCW when viewed from +Y: (x0,0,y0) -> (x0,0,y1) -> (x1,0,y1)
            emitFlatVert(acc, x0, y0)
            emitFlatVert(acc, x0, y1)
            emitFlatVert(acc, x1, y1)
            emitFlatVert(acc, x0, y0)
            emitFlatVert(acc, x1, y1)
            emitFlatVert(acc, x1, y0)
            return 2
        }

        val terrain = TerrainVertexAcc(288)
        var totalFlatTris = 0
        if (hMaxX > hMinX + 0.001f && hMaxY > hMinY + 0.001f) {
            totalFlatTris += emitFlatQuad(terrain, minX, maxX, minY, hMinY)
            totalFlatTris += emitFlatQuad(terrain, minX, maxX, hMaxY, maxY)
            totalFlatTris += emitFlatQuad(terrain, minX, hMinX, hMinY, hMaxY)
            totalFlatTris += emitFlatQuad(terrain, hMaxX, maxX, hMinY, hMaxY)
        } else {
            totalFlatTris += emitFlatQuad(terrain, minX, maxX, minY, maxY)
        }
        val flatArray = terrain.toArray()
        val sharedTerrainMesh = TerrainGlMesh(flatArray)
        val halfW = (maxX - minX) * 0.5f
        val halfH = (maxY - minY) * 0.5f
        val terrainChunks = listOf(
            TerrainChunk(
                mesh = sharedTerrainMesh,
                centerX = (minX + maxX) * 0.5f,
                centerZ = (minY + maxY) * 0.5f,
                boundingRadius = hypot(halfW, halfH),
                triCount = totalFlatTris
            )
        )

        val spatialGrid = Level1SpatialGrid(
            gridWidthCells = level1.gridWidth,
            gridHeightCells = level1.gridHeight,
            cellSizeMeters = level1.cellSize,
            chunkSizeCells = LEVEL1_CONFIG.spatialChunkSizeCells,
            braziers = floor.braziers,
            trees = level1.trees,
            obstacles = floor.obstacles,
            natureProps = level1.natureProps,
            props = floor.props,
            chests = floor.chests
        )
        val rawSliceSources = ArrayList<TriangleMeshSliceSource>(96)
        val staticBatches = buildStaticBatchChunks(level1, floor, textures, spatialGrid, rawSliceSources)
        val fenceCache = FenceMeshCache()
        val treeCache = TreeMeshCache()

        val cN = VertexAcc(1024); val cS = VertexAcc(1024); val cW = VertexAcc(1024); val cE = VertexAcc(1024)
        val cLintel = VertexAcc(128)
        val cPit = VertexAcc(1024)
        val cryptRoof = VertexAcc(1024)
        val steps = VertexAcc(2048)
        buildCryptGeometry(crypt, cN, cS, cW, cE, cLintel, cPit, cryptRoof, steps)

        val sN = VertexAcc(1024); val sS = VertexAcc(1024); val sW = VertexAcc(1024); val sE = VertexAcc(1024)
        val sLintel = VertexAcc(128)
        val sFloor = VertexAcc(256)
        val storeRoof = VertexAcc(1024)
        buildStorehouseGeometry(level1.storehouse, sN, sS, sW, sE, sLintel, sFloor, storeRoof)

        val cNArr = cN.toArray(); val cSArr = cS.toArray(); val cWArr = cW.toArray(); val cEArr = cE.toArray()
        val cLintelArr = cLintel.toArray()
        val cPitArr = cPit.toArray(); val cryptRoofArr = cryptRoof.toArray(); val stepsArr = steps.toArray()
        val sNArr = sN.toArray(); val sSArr = sS.toArray(); val sWArr = sW.toArray(); val sEArr = sE.toArray()
        val sLintelArr = sLintel.toArray()
        val sFloorArr = sFloor.toArray(); val storeRoofArr = storeRoof.toArray()

        rawSliceSources.add(TriangleMeshSliceSource(cNArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(cSArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(cWArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(cEArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(cLintelArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(cPitArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(cryptRoofArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(stepsArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(sNArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(sSArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(sWArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(sEArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(sLintelArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(sFloorArr, stride = 8))
        rawSliceSources.add(TriangleMeshSliceSource(storeRoofArr, stride = 8))

        val bakedFogMask = StaticFogMaskBuilder.bake(
            level1 = level1,
            floor = floor,
            sliceLowY = sliceLowY,
            sliceMidY = sliceMidY,
            sliceHighY = sliceHighY,
            meshSources = rawSliceSources,
            graveRawData = textures.graveRawData
        )
        val fogMaskTexId = GlTextureHelper.uploadRgbaMask(
            bakedFogMask.rgbaTexels,
            bakedFogMask.width,
            bakedFogMask.height
        )

        val bakedWallMask = WallLightMaskBuilder.bakeLevel1(level1, floor)
        val wallLightMaskTexId = GlTextureHelper.uploadLuminanceMask(
            bakedWallMask.texels,
            bakedWallMask.width,
            bakedWallMask.height
        )

        return CemeteryMeshSet(
            terrainMesh = sharedTerrainMesh,
            terrainChunks = terrainChunks,
            spatialGrid = spatialGrid,
            staticBatches = staticBatches,
            fenceCache = fenceCache,
            treeCache = treeCache,
            cryptWallNorth = GlMesh(cNArr),
            cryptWallSouth = GlMesh(cSArr),
            cryptWallWest = GlMesh(cWArr),
            cryptWallEast = GlMesh(cEArr),
            cryptLintelMesh = GlMesh(cLintelArr),
            cryptPitWalls = GlMesh(cPitArr),
            cryptRoofMesh = GlMesh(cryptRoofArr),
            storeWallNorth = GlMesh(sNArr),
            storeWallSouth = GlMesh(sSArr),
            storeWallWest = GlMesh(sWArr),
            storeWallEast = GlMesh(sEArr),
            storeLintelMesh = GlMesh(sLintelArr),
            storeFloorMesh = GlMesh(sFloorArr),
            storeRoofMesh = GlMesh(storeRoofArr),
            stepsMesh = GlMesh(stepsArr),
            fogMaskTexId = fogMaskTexId,
            fogMaskOriginX = bakedFogMask.originX,
            fogMaskOriginZ = bakedFogMask.originZ,
            fogMaskInvSizeX = 1f / bakedFogMask.spanX,
            fogMaskInvSizeZ = 1f / bakedFogMask.spanZ,
            fogMaskWidth = bakedFogMask.width,
            fogMaskHeight = bakedFogMask.height,
            fogMaskSliceLowY = bakedFogMask.sliceLowY,
            fogMaskSliceMidY = bakedFogMask.sliceMidY,
            fogMaskSliceHighY = bakedFogMask.sliceHighY,
            wallLightMaskTexId = wallLightMaskTexId,
            wallLightMaskOriginX = bakedWallMask.originX,
            wallLightMaskOriginZ = bakedWallMask.originZ,
            wallLightMaskInvSizeX = 1f / bakedWallMask.spanX,
            wallLightMaskInvSizeZ = 1f / bakedWallMask.spanZ,
            wallLightMaskWidth = bakedWallMask.width,
            wallLightMaskHeight = bakedWallMask.height,
            wallLightMaskMaxDist = bakedWallMask.maxDistMeters
        )
    }

    private fun addSolidBox(
        acc: VertexAcc,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        uvScale: Float = 0.38f
    ) {
        val uX0 = x0 * uvScale; val uX1 = x1 * uvScale
        val uZ0 = z0 * uvScale; val uZ1 = z1 * uvScale
        val vBot = (y1 - y0) * uvScale
        // Top (+Y)
        acc.quad(x0, y1, z0, uX0, uZ0, x0, y1, z1, uX0, uZ1, x1, y1, z1, uX1, uZ1, x1, y1, z0, uX1, uZ0, 0f, 1f, 0f)
        // Bottom (-Y)
        acc.quad(x0, y0, z1, uX0, uZ1, x0, y0, z0, uX0, uZ0, x1, y0, z0, uX1, uZ0, x1, y0, z1, uX1, uZ1, 0f, -1f, 0f)
        // +Z
        acc.quad(x0, y0, z1, uX0, vBot, x1, y0, z1, uX1, vBot, x1, y1, z1, uX1, 0f, x0, y1, z1, uX0, 0f, 0f, 0f, 1f)
        // -Z
        acc.quad(x1, y0, z0, uX1, vBot, x0, y0, z0, uX0, vBot, x0, y1, z0, uX0, 0f, x1, y1, z0, uX1, 0f, 0f, 0f, -1f)
        // +X
        acc.quad(x1, y0, z1, uZ1, vBot, x1, y0, z0, uZ0, vBot, x1, y1, z0, uZ0, 0f, x1, y1, z1, uZ1, 0f, 1f, 0f, 0f)
        // -X
        acc.quad(x0, y0, z0, uZ0, vBot, x0, y0, z1, uZ1, vBot, x0, y1, z1, uZ1, 0f, x0, y1, z0, uZ0, 0f, -1f, 0f, 0f)
    }

    private fun addPitchedRoof(
        acc: VertexAcc,
        minX: Float, maxX: Float,
        minZ: Float, maxZ: Float,
        eaveY: Float, ridgeY: Float,
        overhang: Float = 0.45f,
        uvScale: Float = 0.30f
    ) {
        val x0 = minX - overhang
        val x1 = maxX + overhang
        val z0 = minZ - overhang
        val z1 = maxZ + overhang
        val midX = (x0 + x1) * 0.5f
        val slopeDx = (x1 - x0) * 0.5f
        val slopeDy = ridgeY - eaveY
        val slopeLen = kotlin.math.sqrt(slopeDx * slopeDx + slopeDy * slopeDy)
        val nUp = slopeDx / slopeLen
        val nSide = slopeDy / slopeLen

        // West slope (-X facing)
        acc.quad(
            x0, eaveY, z0, z0 * uvScale, 0f,
            x0, eaveY, z1, z1 * uvScale, 0f,
            midX, ridgeY, z1, z1 * uvScale, slopeLen * uvScale,
            midX, ridgeY, z0, z0 * uvScale, slopeLen * uvScale,
            -nSide, nUp, 0f
        )
        // East slope (+X facing)
        acc.quad(
            midX, ridgeY, z0, z0 * uvScale, slopeLen * uvScale,
            midX, ridgeY, z1, z1 * uvScale, slopeLen * uvScale,
            x1, eaveY, z1, z1 * uvScale, 0f,
            x1, eaveY, z0, z0 * uvScale, 0f,
            nSide, nUp, 0f
        )
        // North gable (-Z)
        acc.vert(x0, eaveY, z0, 0f, 0f, -1f, 0f, 0f)
        acc.vert(midX, ridgeY, z0, 0f, 0f, -1f, 0.5f, 1f)
        acc.vert(x1, eaveY, z0, 0f, 0f, -1f, 1f, 0f)
        // South gable (+Z)
        acc.vert(x1, eaveY, z1, 0f, 0f, 1f, 0f, 0f)
        acc.vert(midX, ridgeY, z1, 0f, 0f, 1f, 0.5f, 1f)
        acc.vert(x0, eaveY, z1, 0f, 0f, 1f, 1f, 0f)
        // Eave fascia trim
        addSolidBox(acc, x0, eaveY - 0.14f, z0, x1, eaveY + 0.04f, z0 + 0.16f, 0.4f)
        addSolidBox(acc, x0, eaveY - 0.14f, z1 - 0.16f, x1, eaveY + 0.04f, z1, 0.4f)
    }

    private fun buildCryptGeometry(
        c: CryptData,
        wallN: VertexAcc, wallS: VertexAcc, wallW: VertexAcc, wallE: VertexAcc,
        doorLintel: VertexAcc, pitWalls: VertexAcc, roof: VertexAcc, steps: VertexAcc
    ) {
        val minX = c.minX
        val maxX = c.maxX
        val minZ = c.minY
        val maxZ = c.maxY
        val fY = c.floorZ
        val topY = fY + c.wallHeight
        val baseY = fY - 0.85f
        val wt = 0.52f
        val cellSize = (maxX - minX) / c.widthCells
        val doorHalf = cellSize * 1.0f + 0.02f // 2 cells = 2m opening

        val doorOnNorth = c.doorFacingDirY < 0
        val stairHalfW = c.stairWidth * 0.5f
        val holeMinX = c.doorX - stairHalfW
        val holeMaxX = c.doorX + stairHalfW
        val pitMinZ = if (doorOnNorth) c.stairTopY else minZ + 0.24f
        val pitMaxZ = if (doorOnNorth) maxZ - 0.24f else c.stairTopY
        val pitFloorY = c.stairBottomZ

        // West & East continuous stone walls
        addSolidBox(wallW, minX - wt * 0.5f, baseY, minZ - wt * 0.5f, minX + wt * 0.5f, topY, maxZ + wt * 0.5f)
        addSolidBox(wallE, maxX - wt * 0.5f, baseY, minZ - wt * 0.5f, maxX + wt * 0.5f, topY, maxZ + wt * 0.5f)

        // North / South walls with 2m gate opening on doorway side (lintel separated cleanly for open-doorway cutaway)
        if (doorOnNorth) {
            addSolidBox(wallS, minX - wt * 0.5f, baseY, maxZ - wt * 0.5f, maxX + wt * 0.5f, topY, maxZ + wt * 0.5f)
            addSolidBox(wallN, minX - wt * 0.5f, baseY, minZ - wt * 0.5f, c.doorX - doorHalf, topY, minZ + wt * 0.5f)
            addSolidBox(wallN, c.doorX + doorHalf, baseY, minZ - wt * 0.5f, maxX + wt * 0.5f, topY, minZ + wt * 0.5f)
            addSolidBox(doorLintel, c.doorX - doorHalf - 0.15f, fY + 2.55f, minZ - wt * 0.55f, c.doorX + doorHalf + 0.15f, topY, minZ + wt * 0.55f)
            addSolidBox(steps, minX, fY - 0.16f, minZ, maxX, fY, pitMinZ)
        } else {
            addSolidBox(wallN, minX - wt * 0.5f, baseY, minZ - wt * 0.5f, maxX + wt * 0.5f, topY, minZ + wt * 0.5f)
            addSolidBox(wallS, minX - wt * 0.5f, baseY, maxZ - wt * 0.5f, c.doorX - doorHalf, topY, maxZ + wt * 0.5f)
            addSolidBox(wallS, c.doorX + doorHalf, baseY, maxZ - wt * 0.5f, maxX + wt * 0.5f, topY, maxZ + wt * 0.5f)
            addSolidBox(doorLintel, c.doorX - doorHalf - 0.15f, fY + 2.55f, maxZ - wt * 0.55f, c.doorX + doorHalf + 0.15f, topY, maxZ + wt * 0.55f)
            addSolidBox(steps, minX, fY - 0.16f, pitMaxZ, maxX, fY, maxZ)
        }

        // Flanking raised stone walkways flush with entrance landing alongside the stairwell opening
        addSolidBox(steps, minX, fY - 0.16f, pitMinZ, holeMinX, fY, pitMaxZ)
        addSolidBox(steps, holeMaxX, fY - 0.16f, pitMinZ, maxX, fY, pitMaxZ)

        // Deep subterranean stairwell cheek walls, retaining wall beneath entrance lip, back shaft wall & bottom landing slab
        addSolidBox(pitWalls, holeMinX - 0.18f, pitFloorY - 0.16f, pitMinZ, holeMinX, fY, pitMaxZ)
        addSolidBox(pitWalls, holeMaxX, pitFloorY - 0.16f, pitMinZ, holeMaxX + 0.18f, fY, pitMaxZ)
        addSolidBox(pitWalls, holeMinX - 0.18f, pitFloorY - 0.16f, pitMaxZ, holeMaxX + 0.18f, fY, pitMaxZ + 0.22f)
        addSolidBox(pitWalls, holeMinX - 0.18f, pitFloorY - 0.16f, pitMinZ - 0.22f, holeMaxX + 0.18f, fY, pitMinZ)
        addSolidBox(pitWalls, holeMinX - 0.08f, pitFloorY - 0.16f, pitMinZ - 0.08f, holeMaxX + 0.08f, pitFloorY, pitMaxZ + 0.08f)

        // Physical descending stone steps (exact height=0.20m, length=0.25m, 1:1 match with StairSurface.heightAt)
        val stepCount = c.stairStepCount.coerceAtLeast(1)
        val stepDir = if (c.stairBottomY >= c.stairTopY) 1f else -1f
        val stepLen = c.stairStepLength
        val stepH = c.stairStepHeight
        val treadThick = 0.036f
        for (i in 0 until stepCount) {
            val szA = c.stairTopY + i * stepLen * stepDir
            val szB = c.stairTopY + (i + 1) * stepLen * stepDir
            val sz0 = min(szA, szB)
            val sz1 = max(szA, szB)
            val stepTopY = fY - (i + 1) * stepH
            val riserTopY = (stepTopY - treadThick).coerceAtLeast(pitFloorY)
            // Dark subterranean stone riser/support block
            if (riserTopY > pitFloorY + 0.005f) {
                addSolidBox(
                    pitWalls,
                    holeMinX + 0.005f, pitFloorY, sz0,
                    holeMaxX - 0.005f, riserTopY, sz1,
                    uvScale = 0.55f
                )
            }
            // Lighter cut-stone tread slab cap for crisp step readability under low crypt light
            addSolidBox(
                steps,
                holeMinX + 0.005f, riserTopY, sz0,
                holeMaxX - 0.005f, stepTopY, sz1,
                uvScale = 0.55f
            )
        }

        addPitchedRoof(roof, minX, maxX, minZ, maxZ, topY, topY + 1.35f, overhang = 0.50f)
    }

    private fun buildStorehouseGeometry(
        s: StorehouseData,
        wallN: VertexAcc, wallS: VertexAcc, wallW: VertexAcc, wallE: VertexAcc,
        doorLintel: VertexAcc, floor: VertexAcc, roof: VertexAcc
    ) {
        val minX = s.minX
        val maxX = s.maxX
        val minZ = s.minY
        val maxZ = s.maxY
        val fY = s.floorZ
        val topY = fY + s.wallHeight
        val baseY = fY - 0.80f
        val wt = 0.44f
        val cellSize = (maxX - minX) / s.widthCells
        val doorHalf = 0.5f * cellSize + 0.02f // 1m single door opening

        addSolidBox(floor, minX, fY - 0.18f, minZ, maxX, fY + 0.02f, maxZ, uvScale = 0.45f)

        addSolidBox(wallW, minX - wt * 0.5f, baseY, minZ - wt * 0.5f, minX + wt * 0.5f, topY, maxZ + wt * 0.5f)
        addSolidBox(wallE, maxX - wt * 0.5f, baseY, minZ - wt * 0.5f, maxX + wt * 0.5f, topY, maxZ + wt * 0.5f)

        val doorOnNorth = s.doorFacingDirY < 0
        if (doorOnNorth) {
            addSolidBox(wallS, minX - wt * 0.5f, baseY, maxZ - wt * 0.5f, maxX + wt * 0.5f, topY, maxZ + wt * 0.5f)
            if (s.doorX - doorHalf > minX - wt * 0.5f) {
                addSolidBox(wallN, minX - wt * 0.5f, baseY, minZ - wt * 0.5f, s.doorX - doorHalf, topY, minZ + wt * 0.5f)
            }
            if (maxX + wt * 0.5f > s.doorX + doorHalf) {
                addSolidBox(wallN, s.doorX + doorHalf, baseY, minZ - wt * 0.5f, maxX + wt * 0.5f, topY, minZ + wt * 0.5f)
            }
            addSolidBox(doorLintel, s.doorX - doorHalf - 0.12f, fY + 2.15f, minZ - wt * 0.55f, s.doorX + doorHalf + 0.12f, topY, minZ + wt * 0.55f)
        } else {
            addSolidBox(wallN, minX - wt * 0.5f, baseY, minZ - wt * 0.5f, maxX + wt * 0.5f, topY, minZ + wt * 0.5f)
            if (s.doorX - doorHalf > minX - wt * 0.5f) {
                addSolidBox(wallS, minX - wt * 0.5f, baseY, maxZ - wt * 0.5f, s.doorX - doorHalf, topY, maxZ + wt * 0.5f)
            }
            if (maxX + wt * 0.5f > s.doorX + doorHalf) {
                addSolidBox(wallS, s.doorX + doorHalf, baseY, maxZ - wt * 0.5f, maxX + wt * 0.5f, topY, maxZ + wt * 0.5f)
            }
            addSolidBox(doorLintel, s.doorX - doorHalf - 0.12f, fY + 2.15f, maxZ - wt * 0.55f, s.doorX + doorHalf + 0.12f, topY, maxZ + wt * 0.55f)
        }

        addPitchedRoof(roof, minX, maxX, minZ, maxZ, topY, topY + 1.05f, overhang = 0.42f)
    }

    private fun addBoxFaces(
        sides: VertexAcc,
        caps: VertexAcc,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        floor: DungeonFloor,
        tx: Int, tz: Int,
        cullHidden: Boolean
    ) {
        val uvScale = 0.5f
        val vBot = (y1 - y0) * uvScale
        val uX0 = x0 * uvScale
        val uX1 = x1 * uvScale
        val uZ0 = z0 * uvScale
        val uZ1 = z1 * uvScale
        // Top cap (continuous world-space UVs so adjacent wall caps flow seamlessly)
        caps.quad(
            x0, y1, z0, uX0, uZ0,
            x0, y1, z1, uX0, uZ1,
            x1, y1, z1, uX1, uZ1,
            x1, y1, z0, uX1, uZ0,
            0f, 1f, 0f
        )
        // +Z face (facing toward camera)
        if (!cullHidden || floor.tileAt(tx, tz + 1) != TILE_WALL || floor.isCutawayWall(tx, tz + 1) != floor.isCutawayWall(tx, tz)) {
            sides.quad(
                x0, y0, z1, uX0, vBot,
                x1, y0, z1, uX1, vBot,
                x1, y1, z1, uX1, 0f,
                x0, y1, z1, uX0, 0f,
                0f, 0f, 1f
            )
        }
        // -Z face
        if (!cullHidden || floor.tileAt(tx, tz - 1) != TILE_WALL || floor.isCutawayWall(tx, tz - 1) != floor.isCutawayWall(tx, tz)) {
            sides.quad(
                x1, y0, z0, uX1, vBot,
                x0, y0, z0, uX0, vBot,
                x0, y1, z0, uX0, 0f,
                x1, y1, z0, uX1, 0f,
                0f, 0f, -1f
            )
        }
        // +X face (facing toward camera)
        if (!cullHidden || floor.tileAt(tx + 1, tz) != TILE_WALL || floor.isCutawayWall(tx + 1, tz) != floor.isCutawayWall(tx, tz)) {
            sides.quad(
                x1, y0, z1, uZ1, vBot,
                x1, y0, z0, uZ0, vBot,
                x1, y1, z0, uZ0, 0f,
                x1, y1, z1, uZ1, 0f,
                1f, 0f, 0f
            )
        }
        // -X face
        if (!cullHidden || floor.tileAt(tx - 1, tz) != TILE_WALL || floor.isCutawayWall(tx - 1, tz) != floor.isCutawayWall(tx, tz)) {
            sides.quad(
                x0, y0, z0, uZ0, vBot,
                x0, y0, z1, uZ1, vBot,
                x0, y1, z1, uZ1, 0f,
                x0, y1, z0, uZ0, 0f,
                -1f, 0f, 0f
            )
        }
    }

    fun buildUnitCube(): GlMesh = GlMesh(buildUnitCubeData())

    fun buildUnitCubeData(): FloatArray {
        val acc = VertexAcc(36 * 8)
        val h = 0.5f
        // +Z
        acc.quad(-h, -h, h, 0f, 1f, h, -h, h, 1f, 1f, h, h, h, 1f, 0f, -h, h, h, 0f, 0f, 0f, 0f, 1f)
        // -Z
        acc.quad(h, -h, -h, 0f, 1f, -h, -h, -h, 1f, 1f, -h, h, -h, 1f, 0f, h, h, -h, 0f, 0f, 0f, 0f, -1f)
        // +X
        acc.quad(h, -h, h, 0f, 1f, h, -h, -h, 1f, 1f, h, h, -h, 1f, 0f, h, h, h, 0f, 0f, 1f, 0f, 0f)
        // -X
        acc.quad(-h, -h, -h, 0f, 1f, -h, -h, h, 1f, 1f, -h, h, h, 1f, 0f, -h, h, -h, 0f, 0f, -1f, 0f, 0f)
        // +Y
        acc.quad(-h, h, -h, 0f, 0f, -h, h, h, 0f, 1f, h, h, h, 1f, 1f, h, h, -h, 1f, 0f, 0f, 1f, 0f)
        // -Y
        acc.quad(-h, -h, h, 0f, 0f, -h, -h, -h, 0f, 1f, h, -h, -h, 1f, 1f, h, -h, h, 1f, 0f, 0f, -1f, 0f)
        return acc.toArray()
    }

    fun buildCylinder(segments: Int = 16): GlMesh = GlMesh(buildCylinderData(segments))

    internal fun buildCylinderData(segments: Int = 16): FloatArray {
        val acc = VertexAcc(segments * 12 * 8)
        val r = 0.5f
        val hy = 0.5f
        for (i in 0 until segments) {
            val a0 = (i.toFloat() / segments) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / segments) * (2f * PI.toFloat())
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val u0 = i.toFloat() / segments
            val u1 = (i + 1).toFloat() / segments
            // Side
            acc.vert(c0 * r, -hy, s0 * r, c0, 0f, s0, u0, 1f)
            acc.vert(c1 * r, hy, s1 * r, c1, 0f, s1, u1, 0f)
            acc.vert(c1 * r, -hy, s1 * r, c1, 0f, s1, u1, 1f)
            acc.vert(c0 * r, -hy, s0 * r, c0, 0f, s0, u0, 1f)
            acc.vert(c0 * r, hy, s0 * r, c0, 0f, s0, u0, 0f)
            acc.vert(c1 * r, hy, s1 * r, c1, 0f, s1, u1, 0f)
            // Top
            acc.vert(0f, hy, 0f, 0f, 1f, 0f, 0.5f, 0.5f)
            acc.vert(c1 * r, hy, s1 * r, 0f, 1f, 0f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)
            acc.vert(c0 * r, hy, s0 * r, 0f, 1f, 0f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
            // Bottom
            acc.vert(0f, -hy, 0f, 0f, -1f, 0f, 0.5f, 0.5f)
            acc.vert(c0 * r, -hy, s0 * r, 0f, -1f, 0f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
            acc.vert(c1 * r, -hy, s1 * r, 0f, -1f, 0f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)
        }
        return acc.toArray()
    }

    fun buildGroundQuad(): GlMesh {
        val acc = VertexAcc(6 * 8)
        acc.quad(
            -0.5f, 0f, -0.5f, 0f, 0f,
            -0.5f, 0f, 0.5f, 0f, 1f,
            0.5f, 0f, 0.5f, 1f, 1f,
            0.5f, 0f, -0.5f, 1f, 0f,
            0f, 1f, 0f
        )
        return GlMesh(acc.toArray())
    }

    fun buildVerticalQuad(): GlMesh {
        val acc = VertexAcc(6 * 8)
        acc.quad(
            -0.5f, 0f, 0f, 0f, 1f,
            0.5f, 0f, 0f, 1f, 1f,
            0.5f, 1f, 0f, 1f, 0f,
            -0.5f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f
        )
        return GlMesh(acc.toArray())
    }

    fun buildSlashArc(segments: Int = 18, innerR: Float = 0.45f, outerR: Float = 1.0f, spanDeg: Float = 135f): GlMesh {
        val acc = VertexAcc(segments * 6 * 8)
        val span = spanDeg * (PI.toFloat() / 180f)
        val start = -span * 0.5f
        for (i in 0 until segments) {
            val t0 = i.toFloat() / segments
            val t1 = (i + 1).toFloat() / segments
            val a0 = start + span * t0
            val a1 = start + span * t1
            // Facing +Z when angle = 0 (matches sin(yaw), cos(yaw))
            val sx0 = sin(a0); val cz0 = cos(a0)
            val sx1 = sin(a1); val cz1 = cos(a1)
            val taper0 = if (spanDeg >= 359f) 1f else sin(t0 * PI).toFloat().coerceAtLeast(0.15f)
            val taper1 = if (spanDeg >= 359f) 1f else sin(t1 * PI).toFloat().coerceAtLeast(0.15f)
            val in0 = outerR - (outerR - innerR) * taper0
            val in1 = outerR - (outerR - innerR) * taper1
            acc.vert(sx0 * in0, 0f, cz0 * in0, 0f, 1f, 0f, t0, 0f)
            acc.vert(sx0 * outerR, 0f, cz0 * outerR, 0f, 1f, 0f, t0, 1f)
            acc.vert(sx1 * outerR, 0f, cz1 * outerR, 0f, 1f, 0f, t1, 1f)
            acc.vert(sx0 * in0, 0f, cz0 * in0, 0f, 1f, 0f, t0, 0f)
            acc.vert(sx1 * outerR, 0f, cz1 * outerR, 0f, 1f, 0f, t1, 1f)
            acc.vert(sx1 * in1, 0f, cz1 * in1, 0f, 1f, 0f, t1, 0f)
        }
        return GlMesh(acc.toArray())
    }

    /** Filled horizontal ground fan facing +Z, radius 1.0, total angle spanDeg (centered on +Z). */
    fun buildSectorFan(segments: Int = 18, spanDeg: Float = 110f): GlMesh {
        val acc = VertexAcc(segments * 3 * 8)
        val span = spanDeg * (PI.toFloat() / 180f)
        val start = -span * 0.5f
        for (i in 0 until segments) {
            val t0 = i.toFloat() / segments
            val t1 = (i + 1).toFloat() / segments
            val a0 = start + span * t0
            val a1 = start + span * t1
            acc.vert(0f, 0f, 0f, 0f, 1f, 0f, 0.5f, 0f)
            acc.vert(sin(a0), 0f, cos(a0), 0f, 1f, 0f, t0, 1f)
            acc.vert(sin(a1), 0f, cos(a1), 0f, 1f, 0f, t1, 1f)
        }
        return GlMesh(acc.toArray())
    }

    /** Crisp outer arc + side edge outline for a ground attack cone facing +Z. */
    fun buildSectorOutline(segments: Int = 18, spanDeg: Float = 110f, rimWidth: Float = 0.06f): GlMesh {
        val acc = VertexAcc((segments + 2) * 6 * 8)
        val span = spanDeg * (PI.toFloat() / 180f)
        val start = -span * 0.5f
        val innerR = (1f - rimWidth).coerceAtLeast(0.75f)
        for (i in 0 until segments) {
            val a0 = start + span * (i.toFloat() / segments)
            val a1 = start + span * ((i + 1).toFloat() / segments)
            val x0 = sin(a0); val z0 = cos(a0)
            val x1 = sin(a1); val z1 = cos(a1)
            acc.vert(x0 * innerR, 0f, z0 * innerR, 0f, 1f, 0f, 0f, 0f)
            acc.vert(x0, 0f, z0, 0f, 1f, 0f, 0f, 1f)
            acc.vert(x1, 0f, z1, 0f, 1f, 0f, 1f, 1f)
            acc.vert(x0 * innerR, 0f, z0 * innerR, 0f, 1f, 0f, 0f, 0f)
            acc.vert(x1, 0f, z1, 0f, 1f, 0f, 1f, 1f)
            acc.vert(x1 * innerR, 0f, z1 * innerR, 0f, 1f, 0f, 1f, 0f)
        }
        // Left & right radial boundary ribs from origin to rim
        for (sign in listOf(-1f, 1f)) {
            val ang = sign * span * 0.5f
            val dx = sin(ang); val dz = cos(ang)
            val nx = -dz * (rimWidth * 0.45f)
            val nz = dx * (rimWidth * 0.45f)
            acc.vert(-nx, 0f, -nz, 0f, 1f, 0f, 0f, 0f)
            acc.vert(nx, 0f, nz, 0f, 1f, 0f, 1f, 0f)
            acc.vert(dx + nx, 0f, dz + nz, 0f, 1f, 0f, 1f, 1f)
            acc.vert(-nx, 0f, -nz, 0f, 1f, 0f, 0f, 0f)
            acc.vert(dx + nx, 0f, dz + nz, 0f, 1f, 0f, 1f, 1f)
            acc.vert(dx - nx, 0f, dz - nz, 0f, 1f, 0f, 0f, 1f)
        }
        return GlMesh(acc.toArray())
    }
}
