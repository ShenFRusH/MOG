package com.example.gl

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.game.BrazierLight
import com.example.game.ChestSim
import com.example.game.GraveShovelSim
import com.example.game.LEVEL1_CONFIG
import com.example.game.NaturePropData
import com.example.game.NaturePropKind
import com.example.game.ObstacleKind
import com.example.game.ObstacleSim
import com.example.game.PropKind
import com.example.game.PropSim
import com.example.game.TreeData
import com.example.game.TreeSpecies
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Allocation-free renderer for architectural wall fixtures (wall-mounted iron torch sconces,
 * barred gothic moonlit windows with volumetric shafts and floor light pools) and persistent
 * material-accurate debris piles left behind when furniture or breakable props shatter.
 */
internal class EnvironmentPropRenderer(
    private val cube: GlMesh,
    private val cylinder: GlMesh,
    private val groundQuad: GlMesh,
    private val verticalQuad: GlMesh,
    private val textures: TextureAtlas,
    private val heroTextures: HeroTextures
) {
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private var wallTorchIronMesh: BatchedGlMesh? = null
    private var wallTorchWoodMesh: BatchedGlMesh? = null
    private var wallTorchLinenMesh: BatchedGlMesh? = null
    private var barrelWoodMesh: BatchedGlMesh? = null
    private var barrelIronMesh: BatchedGlMesh? = null
    private var crateWoodMesh: BatchedGlMesh? = null
    private var crateIronMesh: BatchedGlMesh? = null
    private var chestLidWoodMesh: BatchedGlMesh? = null
    private var chestLidIronMesh: BatchedGlMesh? = null
    private var boulderMossMesh: BatchedGlMesh? = null
    private var boulderWallMesh: BatchedGlMesh? = null
    private var rubbleStoneMesh: BatchedGlMesh? = null
    private var rackWeaponsSteelMesh: BatchedGlMesh? = null
    private var rackWeaponsWoodMesh: BatchedGlMesh? = null
    private var boltWoodMesh: BatchedGlMesh? = null
    private var boltSteelMesh: BatchedGlMesh? = null

    fun dispose() {
        wallTorchIronMesh?.dispose(); wallTorchIronMesh = null
        wallTorchWoodMesh?.dispose(); wallTorchWoodMesh = null
        wallTorchLinenMesh?.dispose(); wallTorchLinenMesh = null
        barrelWoodMesh?.dispose(); barrelWoodMesh = null
        barrelIronMesh?.dispose(); barrelIronMesh = null
        crateWoodMesh?.dispose(); crateWoodMesh = null
        crateIronMesh?.dispose(); crateIronMesh = null
        chestLidWoodMesh?.dispose(); chestLidWoodMesh = null
        chestLidIronMesh?.dispose(); chestLidIronMesh = null
        boulderMossMesh?.dispose(); boulderMossMesh = null
        boulderWallMesh?.dispose(); boulderWallMesh = null
        rubbleStoneMesh?.dispose(); rubbleStoneMesh = null
        rackWeaponsSteelMesh?.dispose(); rackWeaponsSteelMesh = null
        rackWeaponsWoodMesh?.dispose(); rackWeaponsWoodMesh = null
        boltWoodMesh?.dispose(); boltWoodMesh = null
        boltSteelMesh?.dispose(); boltSteelMesh = null
    }

    private fun ensureWallTorchMeshes() {
        if (wallTorchIronMesh != null) return
        val t = BatchTransform()
        val iron = ColorVertexAcc(2048)
        val wood = ColorVertexAcc(1024)
        val linen = ColorVertexAcc(1024)
        val cylSegs = 8

        fun addBox(acc: ColorVertexAcc, lx: Float, ly: Float, lz: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float, pitchDeg: Float = 0f) {
            t.identity()
            t.translate(lx, ly, lz)
            if (pitchDeg != 0f) t.rotateX(pitchDeg)
            t.scale(sx, sy, sz)
            acc.addBox(t, r, g, b)
        }
        fun addCyl(acc: ColorVertexAcc, lx: Float, ly: Float, lz: Float, diam: Float, h: Float, r: Float, g: Float, b: Float, pitchDeg: Float = 0f) {
            t.identity()
            t.translate(lx, ly, lz)
            if (pitchDeg != 0f) t.rotateX(pitchDeg)
            t.scale(diam, h, diam)
            acc.addCylinder(t, cylSegs, r, g, b)
        }

        // Backplate + rivets + bracket arm + diagonal strut + iron collars + ember ring
        addBox(iron, 0f, -0.02f, 0.015f, 0.12f, 0.34f, 0.03f, 0.38f, 0.36f, 0.34f)
        addBox(iron, 0f, 0.11f, 0.034f, 0.038f, 0.038f, 0.018f, 0.56f, 0.52f, 0.48f)
        addBox(iron, 0f, -0.14f, 0.034f, 0.038f, 0.038f, 0.018f, 0.56f, 0.52f, 0.48f)
        addBox(iron, 0f, -0.01f, 0.10f, 0.040f, 0.040f, 0.18f, 0.42f, 0.39f, 0.36f)
        addBox(iron, 0f, -0.09f, 0.075f, 0.032f, 0.18f, 0.032f, 0.36f, 0.34f, 0.32f, pitchDeg = -40f)
        addCyl(iron, 0f, 0.00f, 0.19f, 0.11f, 0.062f, 0.44f, 0.40f, 0.38f, pitchDeg = 22f)
        addCyl(iron, 0f, -0.10f, 0.15f, 0.078f, 0.040f, 0.40f, 0.36f, 0.34f, pitchDeg = 22f)
        addCyl(iron, 0f, 0.28f, 0.295f, 0.088f, 0.045f, 0.85f, 0.32f, 0.08f, pitchDeg = 22f)

        // Wooden handle & pitch-soaked linen wrap
        addCyl(wood, 0f, 0.05f, 0.205f, 0.056f, 0.40f, 0.44f, 0.29f, 0.18f, pitchDeg = 22f)
        addCyl(linen, 0f, 0.23f, 0.275f, 0.108f, 0.13f, 0.24f, 0.16f, 0.13f, pitchDeg = 22f)

        wallTorchIronMesh = BatchedGlMesh(iron.toArray())
        wallTorchWoodMesh = BatchedGlMesh(wood.toArray())
        wallTorchLinenMesh = BatchedGlMesh(linen.toArray())
    }

    private fun ensureBarrelMeshes() {
        if (barrelWoodMesh != null) return
        val segs = 16
        val wood = ColorVertexAcc(4096)
        val iron = ColorVertexAcc(2048)
        val ringsY = floatArrayOf(0f, 0.14f, 0.34f, 0.54f, 0.68f)
        val ringsR = floatArrayOf(0.240f, 0.274f, 0.292f, 0.274f, 0.242f)
        val ringsV = floatArrayOf(1f, 0.78f, 0.50f, 0.22f, 0f)
        for (ri in 0 until ringsY.size - 1) {
            val y0 = ringsY[ri]; val y1 = ringsY[ri + 1]
            val r0 = ringsR[ri]; val r1 = ringsR[ri + 1]
            val v0 = ringsV[ri]; val v1 = ringsV[ri + 1]
            for (si in 0 until segs) {
                val a0 = (si.toFloat() / segs) * (2f * PI.toFloat())
                val a1 = ((si + 1).toFloat() / segs) * (2f * PI.toFloat())
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val u0 = si.toFloat() / segs
                val u1 = (si + 1).toFloat() / segs
                // Stave alternating grain shade
                val shade = if (si % 2 == 0) 0.90f else 0.80f
                val cr = 0.96f * shade; val cg = 0.82f * shade; val cb = 0.65f * shade
                wood.vert(c0 * r0, y0, s0 * r0, c0, 0f, s0, u0, v0, cr, cg, cb)
                wood.vert(c1 * r1, y1, s1 * r1, c1, 0f, s1, u1, v1, cr, cg, cb)
                wood.vert(c1 * r0, y0, s1 * r0, c1, 0f, s1, u1, v0, cr, cg, cb)
                wood.vert(c0 * r0, y0, s0 * r0, c0, 0f, s0, u0, v0, cr, cg, cb)
                wood.vert(c0 * r1, y1, s0 * r1, c0, 0f, s0, u0, v1, cr, cg, cb)
                wood.vert(c1 * r1, y1, s1 * r1, c1, 0f, s1, u1, v1, cr, cg, cb)
            }
        }
        // Top rim lip + sunken lid + bottom cap
        val t = BatchTransform()
        t.identity(); t.translate(0f, 0.635f, 0f); t.scale(0.47f, 0.04f, 0.47f)
        wood.addCylinder(t, segs, 0.78f, 0.66f, 0.52f)
        t.identity(); t.translate(0f, 0.02f, 0f); t.scale(0.48f, 0.04f, 0.48f)
        wood.addCylinder(t, segs, 0.66f, 0.54f, 0.42f)

        // Two beveled wrought-iron hoops + rivets
        val hoopY = floatArrayOf(0.16f, 0.52f)
        val hoopD = floatArrayOf(0.562f, 0.562f)
        for (hi in hoopY.indices) {
            t.identity(); t.translate(0f, hoopY[hi], 0f); t.scale(hoopD[hi], 0.056f, hoopD[hi])
            iron.addCylinder(t, segs, 0.48f, 0.46f, 0.44f)
            for (ri in 0 until 6) {
                val ang = ri * 60f
                val rad = ang * (PI.toFloat() / 180f)
                t.identity()
                t.translate(cos(rad) * 0.282f, hoopY[hi], sin(rad) * 0.282f)
                t.rotateY(-ang)
                t.scale(0.022f, 0.024f, 0.024f)
                iron.addBox(t, 0.62f, 0.58f, 0.54f)
            }
        }
        barrelWoodMesh = BatchedGlMesh(wood.toArray())
        barrelIronMesh = BatchedGlMesh(iron.toArray())
    }

    private fun ensureCrateMeshes() {
        if (crateWoodMesh != null) return
        val t = BatchTransform()
        val wood = ColorVertexAcc(4096)
        val iron = ColorVertexAcc(2048)

        fun wbox(lx: Float, ly: Float, lz: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float, rotY: Float = 0f, rotX: Float = 0f, rotZ: Float = 0f) {
            t.identity(); t.translate(lx, ly, lz)
            if (rotY != 0f) t.rotateY(rotY)
            if (rotX != 0f) t.rotateX(rotX)
            if (rotZ != 0f) t.rotateZ(rotZ)
            t.scale(sx, sy, sz)
            wood.addBox(t, r, g, b)
        }
        // Inner plank core
        wbox(0f, 0.32f, 0f, 0.54f, 0.60f, 0.54f, 0.84f, 0.75f, 0.64f)
        // Corner vertical posts
        val corners = floatArrayOf(-0.265f, 0.265f)
        for (cx in corners) for (cz in corners) {
            wbox(cx, 0.32f, cz, 0.075f, 0.64f, 0.075f, 0.74f, 0.64f, 0.52f)
        }
        // Top & bottom perimeter frame rails
        for (ry in floatArrayOf(0.042f, 0.598f)) {
            wbox(0f, ry, -0.268f, 0.60f, 0.084f, 0.068f, 0.88f, 0.78f, 0.66f)
            wbox(0f, ry, 0.268f, 0.60f, 0.084f, 0.068f, 0.88f, 0.78f, 0.66f)
            wbox(-0.268f, ry, 0f, 0.068f, 0.084f, 0.60f, 0.88f, 0.78f, 0.66f)
            wbox(0.268f, ry, 0f, 0.068f, 0.084f, 0.60f, 0.88f, 0.78f, 0.66f)
        }
        // Diagonal side braces + top plank slats
        wbox(0f, 0.32f, 0.276f, 0.62f, 0.068f, 0.036f, 0.80f, 0.70f, 0.58f, rotZ = 42f)
        wbox(0f, 0.32f, -0.276f, 0.62f, 0.068f, 0.036f, 0.80f, 0.70f, 0.58f, rotZ = -42f)
        wbox(0.276f, 0.32f, 0f, 0.036f, 0.068f, 0.62f, 0.80f, 0.70f, 0.58f, rotX = 42f)
        wbox(-0.276f, 0.32f, 0f, 0.036f, 0.068f, 0.62f, 0.80f, 0.70f, 0.58f, rotX = -42f)
        wbox(-0.14f, 0.635f, 0f, 0.24f, 0.03f, 0.58f, 0.90f, 0.82f, 0.70f)
        wbox(0.14f, 0.635f, 0f, 0.24f, 0.03f, 0.58f, 0.86f, 0.78f, 0.66f)

        // Central iron belly strap & corner brackets
        t.identity(); t.translate(0f, 0.32f, 0f); t.scale(0.605f, 0.062f, 0.605f)
        iron.addBox(t, 0.54f, 0.50f, 0.48f)
        for (cx in corners) for (cz in corners) {
            t.identity(); t.translate(cx * 1.03f, 0.60f, cz * 1.03f); t.scale(0.085f, 0.090f, 0.085f)
            iron.addBox(t, 0.50f, 0.47f, 0.45f)
        }
        crateWoodMesh = BatchedGlMesh(wood.toArray())
        crateIronMesh = BatchedGlMesh(iron.toArray())
    }

    private fun ensureChestLidMeshes() {
        if (chestLidWoodMesh != null) return
        val wood = ColorVertexAcc(2048)
        val iron = ColorVertexAcc(1024)
        val hw = 0.475f
        val rz = 0.325f
        val ry = 0.21f
        val segs = 10
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * PI.toFloat()
            val a1 = ((i + 1).toFloat() / segs) * PI.toFloat()
            val z0 = -cos(a0) * rz; val y0 = sin(a0) * ry
            val z1 = -cos(a1) * rz; val y1 = sin(a1) * ry
            val ny0 = sin(a0) * (1f / ry); val nz0 = -cos(a0) * (1f / rz)
            val inv0 = 1f / kotlin.math.sqrt(ny0 * ny0 + nz0 * nz0).coerceAtLeast(1e-5f)
            val ny1 = sin(a1) * (1f / ry); val nz1 = -cos(a1) * (1f / rz)
            val inv1 = 1f / kotlin.math.sqrt(ny1 * ny1 + nz1 * nz1).coerceAtLeast(1e-5f)
            val u0 = i.toFloat() / segs; val u1 = (i + 1).toFloat() / segs
            // Vaulted top plank arch
            wood.vert(-hw, y0, z0, 0f, ny0 * inv0, nz0 * inv0, 0f, u0, 0.94f, 0.92f, 0.90f)
            wood.vert(-hw, y1, z1, 0f, ny1 * inv1, nz1 * inv1, 0f, u1, 0.94f, 0.92f, 0.90f)
            wood.vert(hw, y1, z1, 0f, ny1 * inv1, nz1 * inv1, 1f, u1, 0.94f, 0.92f, 0.90f)
            wood.vert(-hw, y0, z0, 0f, ny0 * inv0, nz0 * inv0, 0f, u0, 0.94f, 0.92f, 0.90f)
            wood.vert(hw, y1, z1, 0f, ny1 * inv1, nz1 * inv1, 1f, u1, 0.94f, 0.92f, 0.90f)
            wood.vert(hw, y0, z0, 0f, ny0 * inv0, nz0 * inv0, 1f, u0, 0.94f, 0.92f, 0.90f)
            // Left end cap (-hw)
            wood.vert(-hw, 0f, 0f, -1f, 0f, 0f, 0.5f, 0.5f, 0.86f, 0.84f, 0.82f)
            wood.vert(-hw, y1, z1, -1f, 0f, 0f, 0.5f + z1, 0.5f - y1, 0.86f, 0.84f, 0.82f)
            wood.vert(-hw, y0, z0, -1f, 0f, 0f, 0.5f + z0, 0.5f - y0, 0.86f, 0.84f, 0.82f)
            // Right end cap (+hw)
            wood.vert(hw, 0f, 0f, 1f, 0f, 0f, 0.5f, 0.5f, 0.86f, 0.84f, 0.82f)
            wood.vert(hw, y0, z0, 1f, 0f, 0f, 0.5f + z0, 0.5f - y0, 0.86f, 0.84f, 0.82f)
            wood.vert(hw, y1, z1, 1f, 0f, 0f, 0.5f + z1, 0.5f - y1, 0.86f, 0.84f, 0.82f)
        }
        // Bottom rim closure
        wood.vert(-hw, 0f, -rz, 0f, -1f, 0f, 0f, 0f, 0.72f, 0.70f, 0.68f)
        wood.vert(hw, 0f, rz, 0f, -1f, 0f, 1f, 1f, 0.72f, 0.70f, 0.68f)
        wood.vert(-hw, 0f, rz, 0f, -1f, 0f, 0f, 1f, 0.72f, 0.70f, 0.68f)
        wood.vert(-hw, 0f, -rz, 0f, -1f, 0f, 0f, 0f, 0.72f, 0.70f, 0.68f)
        wood.vert(hw, 0f, -rz, 0f, -1f, 0f, 1f, 0f, 0.72f, 0.70f, 0.68f)
        wood.vert(hw, 0f, rz, 0f, -1f, 0f, 1f, 1f, 0.72f, 0.70f, 0.68f)

        // Two arched iron lid straps & front hasp
        val strapRz = 0.335f; val strapRy = 0.220f
        for (bx in floatArrayOf(-0.34f, 0.34f)) {
            val x0 = bx - 0.044f; val x1 = bx + 0.044f
            for (i in 0 until segs) {
                val a0 = (i.toFloat() / segs) * PI.toFloat()
                val a1 = ((i + 1).toFloat() / segs) * PI.toFloat()
                val z0 = -cos(a0) * strapRz; val y0 = sin(a0) * strapRy
                val z1 = -cos(a1) * strapRz; val y1 = sin(a1) * strapRy
                val ny0 = sin(a0) * (1f / strapRy); val nz0 = -cos(a0) * (1f / strapRz)
                val inv0 = 1f / kotlin.math.sqrt(ny0 * ny0 + nz0 * nz0).coerceAtLeast(1e-5f)
                val ny1 = sin(a1) * (1f / strapRy); val nz1 = -cos(a1) * (1f / strapRz)
                val inv1 = 1f / kotlin.math.sqrt(ny1 * ny1 + nz1 * nz1).coerceAtLeast(1e-5f)
                val u0 = i.toFloat() / segs; val u1 = (i + 1).toFloat() / segs
                iron.vert(x0, y0, z0, 0f, ny0 * inv0, nz0 * inv0, 0f, u0, 1f, 1f, 1f)
                iron.vert(x0, y1, z1, 0f, ny1 * inv1, nz1 * inv1, 0f, u1, 1f, 1f, 1f)
                iron.vert(x1, y1, z1, 0f, ny1 * inv1, nz1 * inv1, 1f, u1, 1f, 1f, 1f)
                iron.vert(x0, y0, z0, 0f, ny0 * inv0, nz0 * inv0, 0f, u0, 1f, 1f, 1f)
                iron.vert(x1, y1, z1, 0f, ny1 * inv1, nz1 * inv1, 1f, u1, 1f, 1f, 1f)
                iron.vert(x1, y0, z0, 0f, ny0 * inv0, nz0 * inv0, 1f, u0, 1f, 1f, 1f)
            }
        }
        val t = BatchTransform()
        t.identity(); t.translate(0f, 0.02f, 0.335f); t.scale(0.11f, 0.09f, 0.03f)
        iron.addBox(t, 0.96f, 0.80f, 0.42f)

        chestLidWoodMesh = BatchedGlMesh(wood.toArray())
        chestLidIronMesh = BatchedGlMesh(iron.toArray())
    }

    private fun ensureBoulderAndRubbleMeshes() {
        if (boulderMossMesh != null) return
        val t = BatchTransform()
        val moss = ColorVertexAcc(4096)
        val wall = ColorVertexAcc(2048)
        t.identity(); t.translate(0f, 0.38f, 0f); t.rotateY(8f); t.rotateX(6f); t.rotateZ(-5f); t.scale(0.96f, 0.90f, 0.92f)
        moss.addRockPolyhedron(t, segs = 10, rings = 5, r = 0.76f, g = 0.75f, b = 0.72f, seed = 101)
        t.identity(); t.translate(-0.22f, 0.26f, 0.18f); t.rotateY(-24f); t.rotateX(-8f); t.rotateZ(11f); t.scale(0.56f, 0.62f, 0.58f)
        moss.addRockPolyhedron(t, segs = 10, rings = 5, r = 0.68f, g = 0.69f, b = 0.65f, seed = 203)
        t.identity(); t.translate(0.24f, 0.22f, -0.16f); t.rotateY(34f); t.rotateX(9f); t.rotateZ(-9f); t.scale(0.52f, 0.54f, 0.52f)
        wall.addRockPolyhedron(t, segs = 10, rings = 5, r = 0.64f, g = 0.63f, b = 0.60f, seed = 307)
        boulderMossMesh = BatchedGlMesh(moss.toArray())
        boulderWallMesh = BatchedGlMesh(wall.toArray())

        val rubble = ColorVertexAcc(4096)
        t.identity(); t.translate(0f, 0.42f, 0f); t.rotateY(14f); t.scale(0.92f, 0.88f, 0.90f)
        rubble.addRockPolyhedron(t, segs = 8, rings = 4, r = 0.72f, g = 0.70f, b = 0.66f, seed = 41)
        t.identity(); t.translate(-0.22f, 0.34f, 0.14f); t.rotateY(-32f); t.scale(0.54f, 0.64f, 0.52f)
        rubble.addRockPolyhedron(t, segs = 8, rings = 4, r = 0.66f, g = 0.65f, b = 0.61f, seed = 67)
        t.identity(); t.translate(0.20f, 0.30f, -0.16f); t.rotateY(28f); t.scale(0.50f, 0.58f, 0.48f)
        rubble.addRockPolyhedron(t, segs = 8, rings = 4, r = 0.62f, g = 0.60f, b = 0.56f, seed = 89)
        rubbleStoneMesh = BatchedGlMesh(rubble.toArray())
    }

    private fun ensureRackWeaponsMeshes() {
        if (rackWeaponsSteelMesh != null) return
        val t = BatchTransform()
        val steel = ColorVertexAcc(2048)
        val wood = ColorVertexAcc(1024)
        fun addSword(lx: Float, ly: Float, rollDeg: Float, lenScale: Float) {
            // Tapered blade + tip + fuller ridge
            t.identity(); t.translate(lx, ly, 0f); t.rotateZ(rollDeg); t.translate(0f, -0.10f * lenScale, 0f); t.scale(0.056f, 0.62f * lenScale, 0.014f)
            steel.addBox(t, 0.84f, 0.86f, 0.90f)
            t.identity(); t.translate(lx, ly, 0f); t.rotateZ(rollDeg); t.translate(0f, -0.44f * lenScale, 0f); t.rotateZ(45f); t.scale(0.038f, 0.038f, 0.012f)
            steel.addBox(t, 0.86f, 0.88f, 0.92f)
            // Crossguard & wheel pommel
            t.identity(); t.translate(lx, ly, 0f); t.rotateZ(rollDeg); t.translate(0f, 0.22f * lenScale, 0f); t.scale(0.22f, 0.032f, 0.036f)
            steel.addBox(t, 0.68f, 0.66f, 0.62f)
            t.identity(); t.translate(lx, ly, 0f); t.rotateZ(rollDeg); t.translate(0f, 0.41f * lenScale, 0f); t.rotateX(90f); t.scale(0.068f, 0.036f, 0.068f)
            steel.addCylinder(t, 10, 0.72f, 0.68f, 0.62f)
            // Cylindrical leather/wood grip
            t.identity(); t.translate(lx, ly, 0f); t.rotateZ(rollDeg); t.translate(0f, 0.315f * lenScale, 0f); t.scale(0.036f, 0.16f * lenScale, 0.036f)
            wood.addCylinder(t, 8, 0.42f, 0.26f, 0.16f)
        }
        addSword(-0.24f, 0f, 10f, 1.0f)
        addSword(0.22f, 0.02f, -8f, 0.95f)
        rackWeaponsSteelMesh = BatchedGlMesh(steel.toArray())
        rackWeaponsWoodMesh = BatchedGlMesh(wood.toArray())
    }

    private fun ensureBoltMeshes() {
        if (boltWoodMesh != null) return
        val t = BatchTransform()
        val wood = ColorVertexAcc(1024)
        val steel = ColorVertexAcc(1024)
        // Cylindrical bolt shaft oriented along +Z
        t.identity(); t.translate(0f, 0f, -0.04f); t.rotateX(90f); t.scale(0.036f, 0.46f, 0.036f)
        wood.addCylinder(t, 8, 0.85f, 0.74f, 0.60f)
        // Crossed fletching vanes at tail (-Z)
        t.identity(); t.translate(0f, 0f, -0.22f); t.rotateZ(45f); t.scale(0.085f, 0.012f, 0.14f)
        wood.addBox(t, 0.92f, 0.90f, 0.88f)
        t.identity(); t.translate(0f, 0f, -0.22f); t.rotateZ(-45f); t.scale(0.085f, 0.012f, 0.14f)
        wood.addBox(t, 0.92f, 0.90f, 0.88f)
        // Iron socket collar & diamond steel broadhead point (+Z)
        t.identity(); t.translate(0f, 0f, 0.20f); t.rotateX(90f); t.scale(0.048f, 0.06f, 0.048f)
        steel.addCylinder(t, 8, 0.72f, 0.74f, 0.78f)
        t.identity(); t.translate(0f, 0f, 0.27f); t.rotateY(45f); t.scale(0.068f, 0.022f, 0.068f)
        steel.addBox(t, 0.94f, 0.95f, 0.98f)
        boltWoodMesh = BatchedGlMesh(wood.toArray())
        boltSteelMesh = BatchedGlMesh(steel.toArray())
    }

    /** Draws a stave-built coopered oak barrel with wrought-iron hoops (2 batched draws). */
    fun drawBarrel(lit: LitProgram, vpMatrix: FloatArray, x: Float, groundY: Float, z: Float, rotYDeg: Float) {
        ensureBarrelMeshes()
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, groundY, z)
        if (rotYDeg != 0f) Matrix.rotateM(model, 0, rotYDeg, 0f, 1f, 0f)
        barrelWoodMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.wood, 0.92f, 0.80f, 0.65f, 0.10f, 0f) }
        barrelIronMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.iron, 1f, 1f, 1f, 0.48f, 0f) }
    }

    /** Draws a plank-framed cargo crate with diagonal braces and corner iron straps (2 batched draws). */
    fun drawCrate(lit: LitProgram, vpMatrix: FloatArray, x: Float, groundY: Float, z: Float, rotYDeg: Float, woodTexId: Int = textures.crate) {
        ensureCrateMeshes()
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, groundY, z)
        if (rotYDeg != 0f) Matrix.rotateM(model, 0, rotYDeg, 0f, 1f, 0f)
        crateWoodMesh?.let { lit.drawBatched(it, model, vpMatrix, woodTexId, 0.94f, 0.86f, 0.76f, 0.08f, 0f) }
        crateIronMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.rustedIron, 1f, 1f, 1f, 0.45f, 0f) }
    }

    /** Draws a steel-headed feathered crossbow bolt oriented along flight direction (2 batched draws). */
    fun drawProjectileBolt(
        lit: LitProgram,
        vpMatrix: FloatArray,
        x: Float, y: Float, z: Float,
        yawDeg: Float,
        r: Float, g: Float, b: Float
    ) {
        ensureBoltMeshes()
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y, z)
        if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
        boltWoodMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.wood, r, g, b, 0.16f, 0f) }
        boltSteelMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.iron, r, g, b, 0.72f, 0f) }
    }

    private fun drawLitBoxLocal(
        lit: LitProgram,
        vpMatrix: FloatArray,
        baseX: Float, baseY: Float, baseZ: Float, baseYawDeg: Float,
        lx: Float, ly: Float, lz: Float,
        sx: Float, sy: Float, sz: Float,
        texId: Int, r: Float, g: Float, b: Float, spec: Float,
        yawDeg: Float = 0f, pitchDeg: Float = 0f, rollDeg: Float = 0f
    ) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, baseX, baseY, baseZ)
        if (baseYawDeg != 0f) Matrix.rotateM(model, 0, baseYawDeg, 0f, 1f, 0f)
        Matrix.translateM(model, 0, lx, ly, lz)
        if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
        if (pitchDeg != 0f) Matrix.rotateM(model, 0, pitchDeg, 1f, 0f, 0f)
        if (rollDeg != 0f) Matrix.rotateM(model, 0, rollDeg, 0f, 0f, 1f)
        Matrix.scaleM(model, 0, sx, sy, sz)
        lit.draw(cube, model, vpMatrix, texId, r, g, b, spec, 0f)
    }

    private fun drawLitCylLocal(
        lit: LitProgram,
        vpMatrix: FloatArray,
        baseX: Float, baseY: Float, baseZ: Float, baseYawDeg: Float,
        lx: Float, ly: Float, lz: Float,
        diam: Float, height: Float,
        texId: Int, r: Float, g: Float, b: Float, spec: Float,
        pitchDeg: Float = 0f, rollDeg: Float = 0f
    ) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, baseX, baseY, baseZ)
        if (baseYawDeg != 0f) Matrix.rotateM(model, 0, baseYawDeg, 0f, 1f, 0f)
        Matrix.translateM(model, 0, lx, ly, lz)
        if (pitchDeg != 0f) Matrix.rotateM(model, 0, pitchDeg, 1f, 0f, 0f)
        if (rollDeg != 0f) Matrix.rotateM(model, 0, rollDeg, 0f, 0f, 1f)
        Matrix.scaleM(model, 0, diam, height, diam)
        lit.draw(cylinder, model, vpMatrix, texId, r, g, b, spec, 0f)
    }

    private fun drawUnlitQuad(
        unlit: UnlitProgram,
        vpMatrix: FloatArray,
        mesh: GlMesh,
        baseX: Float, baseY: Float, baseZ: Float, baseYawDeg: Float,
        lx: Float, ly: Float, lz: Float,
        sx: Float, sy: Float, sz: Float,
        texId: Int, r: Float, g: Float, b: Float, a: Float,
        pitchDeg: Float = 0f, rollDeg: Float = 0f
    ) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, baseX, baseY, baseZ)
        if (baseYawDeg != 0f) Matrix.rotateM(model, 0, baseYawDeg, 0f, 1f, 0f)
        Matrix.translateM(model, 0, lx, ly, lz)
        if (pitchDeg != 0f) Matrix.rotateM(model, 0, pitchDeg, 1f, 0f, 0f)
        if (rollDeg != 0f) Matrix.rotateM(model, 0, rollDeg, 0f, 0f, 1f)
        Matrix.scaleM(model, 0, sx, sy, sz)
        Matrix.multiplyMM(mvp, 0, vpMatrix, 0, model, 0)
        GLES30.glUniformMatrix4fv(unlit.uMvp, 1, false, mvp, 0)
        GLES30.glUniform4f(unlit.uColor, r, g, b, a)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        mesh.drawUnlit(unlit)
    }

    /** Wrought-iron wall sconce, riveted backplate, angled wooden torch shaft & pitch-soaked head (3 batched draws). */
    fun drawWallTorch(lit: LitProgram, vpMatrix: FloatArray, b: BrazierLight) {
        ensureWallTorchMeshes()
        val nx = b.wallNormalX
        val nz = b.wallNormalZ
        val wallX = b.x - nx * 0.135f
        val wallZ = b.z - nz * 0.135f
        val yawDeg = atan2(nx, nz) * (180f / PI.toFloat())
        val my = b.mountY

        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, wallX, my, wallZ)
        if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)

        wallTorchIronMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.iron, 1f, 1f, 1f, 0.48f, 0f) }
        wallTorchWoodMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.wood, 1f, 1f, 1f, 0.10f, 0f) }
        wallTorchLinenMesh?.let { lit.drawBatched(it, model, vpMatrix, heroTextures.linen, 1f, 1f, 1f, 0.06f, 0f) }
    }

    /** Persistent low solid pile of broken materials matching the destroyed obstacle's construction. */
    fun drawObstacleDebris(lit: LitProgram, vpMatrix: FloatArray, o: ObstacleSim) {
        val yawDeg = o.rotY * (180f / PI.toFloat())
        val isRotated = abs(sin(o.rotY)) > 0.5f
        val lw = (if (isRotated) o.halfD else o.halfW) * 1.55f
        val ld = (if (isRotated) o.halfW else o.halfD) * 1.55f
        val j = ((o.id * 37) % 11 - 5) * 2.2f

        fun plank(lx: Float, ly: Float, lz: Float, sx: Float, sy: Float, sz: Float, tex: Int, r: Float, g: Float, b: Float, spec: Float, yD: Float, pD: Float = 0f, rD: Float = 0f) {
            drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, lx, ly, lz, sx, sy, sz, tex, r, g, b, spec, yD + j, pD, rD)
        }

        plank(0f, 0.035f, 0f, lw * 0.92f, 0.065f, ld * 0.88f, textures.wood, 0.36f, 0.25f, 0.17f, 0.03f, 0f)
    }

    /** Flat low pile of broken wood staves/slats and rusted iron bands left by smashed crates/barrels. */
    fun drawBrokenPropDebris(lit: LitProgram, vpMatrix: FloatArray, p: PropSim) {
        val yawDeg = p.rotY
        fun piece(lx: Float, ly: Float, lz: Float, sx: Float, sy: Float, sz: Float, tex: Int, r: Float, g: Float, b: Float, spec: Float, yD: Float, pD: Float = 0f, rD: Float = 0f) {
            drawLitBoxLocal(lit, vpMatrix, p.x, 0f, p.z, yawDeg, lx, ly, lz, sx, sy, sz, tex, r, g, b, spec, yD, pD, rD)
        }
        if (p.kind == PropKind.BARREL) {
            piece(-0.08f, 0.03f, 0.02f, 0.42f, 0.032f, 0.10f, textures.wood, 0.80f, 0.66f, 0.50f, 0.06f, 18f, 4f, -6f)
            piece(0.09f, 0.035f, -0.04f, 0.38f, 0.030f, 0.095f, textures.wood, 0.74f, 0.60f, 0.46f, 0.06f, -32f, -3f, 7f)
            piece(0.01f, 0.048f, 0.08f, 0.34f, 0.028f, 0.09f, textures.wood, 0.68f, 0.55f, 0.42f, 0.05f, 54f, 6f, 4f)
            piece(-0.02f, 0.040f, -0.02f, 0.44f, 0.022f, 0.042f, textures.iron, 0.46f, 0.44f, 0.42f, 0.42f, -14f, 0f, 5f)
            piece(0.06f, 0.032f, 0.06f, 0.36f, 0.020f, 0.038f, textures.iron, 0.44f, 0.42f, 0.40f, 0.40f, 68f, 3f, 0f)
        } else {
            piece(-0.07f, 0.032f, -0.03f, 0.46f, 0.032f, 0.12f, textures.wood, 0.76f, 0.62f, 0.46f, 0.05f, 22f, 4f, -5f)
            piece(0.08f, 0.038f, 0.05f, 0.42f, 0.030f, 0.11f, textures.wood, 0.70f, 0.56f, 0.42f, 0.05f, -28f, -4f, 6f)
            piece(0.0f, 0.052f, -0.01f, 0.36f, 0.026f, 0.10f, textures.wood, 0.64f, 0.52f, 0.38f, 0.04f, 62f, 7f, 3f)
            piece(-0.10f, 0.036f, 0.09f, 0.24f, 0.022f, 0.045f, textures.iron, 0.48f, 0.46f, 0.44f, 0.38f, -48f, 0f, 0f)
        }
    }

    /** Free-standing cemetery iron/wood corner torch (head glows amber only when b.lit == true). */
    fun drawStandingTorch(lit: LitProgram, vpMatrix: FloatArray, b: BrazierLight, groundY: Float) {
        val h = (b.mountY - groundY).coerceIn(1.3f, 2.2f)
        drawLitCylLocal(lit, vpMatrix, b.x, groundY, b.z, 0f, 0f, h * 0.5f, 0f, 0.075f, h, textures.torchTex, 0.72f, 0.58f, 0.46f, 0.14f)
        drawLitCylLocal(lit, vpMatrix, b.x, groundY, b.z, 0f, 0f, 0.14f, 0f, 0.18f, 0.28f, textures.rustedIron, 0.52f, 0.50f, 0.48f, 0.48f)
        drawLitCylLocal(lit, vpMatrix, b.x, groundY, b.z, 0f, 0f, h + 0.02f, 0f, 0.19f, 0.10f, textures.rustedIron, 0.56f, 0.52f, 0.48f, 0.55f)
        if (b.lit) {
            drawLitCylLocal(lit, vpMatrix, b.x, groundY, b.z, 0f, 0f, h + 0.10f, 0f, 0.14f, 0.11f, textures.iron, 0.95f, 0.38f, 0.10f, 0.25f)
        } else {
            drawLitCylLocal(lit, vpMatrix, b.x, groundY, b.z, 0f, 0f, h + 0.09f, 0f, 0.13f, 0.10f, heroTextures.linen, 0.18f, 0.16f, 0.15f, 0.05f)
        }
    }

    /** Draws cemetery obstacles using Stage 2 .obj graves and seamless materials at exact terrain elevation. */
    fun drawLevel1Obstacle(
        lit: LitProgram,
        vpMatrix: FloatArray,
        o: ObstacleSim,
        groundY: Float,
        time: Float
    ) {
        if (o.kind == ObstacleKind.WALL_SEGMENT || o.kind == ObstacleKind.TREE_TRUNK) return
        if (!o.alive && o.breakAnim >= 1f) {
            if (o.isDestructible) drawLevel1ObstacleDebris(lit, vpMatrix, o, groundY)
            return
        }
        val breaking = !o.alive
        val bt = if (breaking) o.breakAnim.coerceIn(0f, 1f) else 0f
        val shakeX = if (o.hitShake > 0f && !breaking) sin(time * 68f + o.id) * 0.04f * (o.hitShake / 0.16f) else 0f
        val shakeZ = if (o.hitShake > 0f && !breaking) cos(time * 54f + o.id) * 0.03f * (o.hitShake / 0.16f) else 0f
        val scaleFade = if (breaking) (1f - bt * 0.65f).coerceAtLeast(0.22f) else 1f
        val dropY = if (breaking) bt * bt * 0.35f else 0f
        val yawDeg = o.rotY * (180f / PI.toFloat())
        val baseX = o.x + shakeX
        val baseY = groundY - dropY
        val baseZ = o.z + shakeZ
        val flash = if (o.hitShake > 0.08f && !breaking) 0.16f else 0f
        val w = o.halfW * 2f
        val d = o.halfD * 2f
        val h = o.height

        fun emitBox(lx: Float, ly: Float, lz: Float, sx: Float, sy: Float, sz: Float, texId: Int, r: Float, g: Float, b: Float, spec: Float) {
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, baseX, baseY, baseZ)
            if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
            Matrix.translateM(model, 0, lx * scaleFade, ly * scaleFade, lz * scaleFade)
            if (breaking) Matrix.rotateM(model, 0, bt * 62f, 1f, 0f, 0f)
            Matrix.scaleM(model, 0, sx * scaleFade, sy * scaleFade, sz * scaleFade)
            lit.draw(cube, model, vpMatrix, texId, r, g, b, spec, flash)
        }

        fun emitBoxRot(
            lx: Float, ly: Float, lz: Float,
            sx: Float, sy: Float, sz: Float,
            texId: Int, r: Float, g: Float, b: Float, spec: Float,
            yawLocal: Float = 0f, pitchLocal: Float = 0f, rollLocal: Float = 0f
        ) {
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, baseX, baseY, baseZ)
            if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
            Matrix.translateM(model, 0, lx * scaleFade, ly * scaleFade, lz * scaleFade)
            if (breaking) Matrix.rotateM(model, 0, bt * 62f, 1f, 0f, 0f)
            if (yawLocal != 0f) Matrix.rotateM(model, 0, yawLocal, 0f, 1f, 0f)
            if (pitchLocal != 0f) Matrix.rotateM(model, 0, pitchLocal, 1f, 0f, 0f)
            if (rollLocal != 0f) Matrix.rotateM(model, 0, rollLocal, 0f, 0f, 1f)
            Matrix.scaleM(model, 0, sx * scaleFade, sy * scaleFade, sz * scaleFade)
            lit.draw(cube, model, vpMatrix, texId, r, g, b, spec, flash)
        }

        fun emitCylRot(
            lx: Float, ly: Float, lz: Float,
            diamX: Float, heightY: Float, diamZ: Float,
            texId: Int, r: Float, g: Float, b: Float, spec: Float,
            yawLocal: Float = 0f, pitchLocal: Float = 0f, rollLocal: Float = 0f
        ) {
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, baseX, baseY, baseZ)
            if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
            Matrix.translateM(model, 0, lx * scaleFade, ly * scaleFade, lz * scaleFade)
            if (breaking) Matrix.rotateM(model, 0, bt * 62f, 1f, 0f, 0f)
            if (yawLocal != 0f) Matrix.rotateM(model, 0, yawLocal, 0f, 1f, 0f)
            if (pitchLocal != 0f) Matrix.rotateM(model, 0, pitchLocal, 1f, 0f, 0f)
            if (rollLocal != 0f) Matrix.rotateM(model, 0, rollLocal, 0f, 0f, 1f)
            Matrix.scaleM(model, 0, diamX * scaleFade, heightY * scaleFade, diamZ * scaleFade)
            lit.draw(cylinder, model, vpMatrix, texId, r, g, b, spec, flash)
        }

        when (o.kind) {
            ObstacleKind.GRAVE_STONE -> {
                val idx = o.variant.mod(textures.graveMeshes.size)
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, baseX, baseY - 0.03f, baseZ)
                if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
                lit.draw(textures.graveMeshes[idx], model, vpMatrix, textures.graveTextures[idx], 0.90f, 0.88f, 0.84f, 0.12f, flash)
            }
            ObstacleKind.BRICK_PILLAR -> {
                emitBox(0f, h * 0.5f - 0.2f, 0f, w, h + 0.4f, d, textures.brickPillar, 0.86f, 0.82f, 0.78f, 0.08f)
                emitBox(0f, h + 0.06f, 0f, w * 1.16f, 0.16f, d * 1.16f, textures.mossyStone, 0.80f, 0.78f, 0.74f, 0.10f)
            }
            ObstacleKind.IRON_FENCE -> {
                if (o.gridX >= 0) {
                    val fh = LEVEL1_CONFIG.fenceHeight
                    val m = o.fenceMask
                    val arm = o.cellHalfLen
                    val postSize = if (o.hasCornerTorch) 0.20f else 0.12f
                    emitBox(0f, fh * 0.5f, 0f, postSize, fh, postSize, textures.rustedIron, 0.72f, 0.70f, 0.68f, 0.58f)
                    if (o.hasCornerTorch) {
                        // Decorative cap at FENCE_HEIGHT + thin 0.06m iron stand up to torch mount (1.58m)
                        emitBox(0f, fh + 0.04f, 0f, 0.24f, 0.08f, 0.24f, textures.rustedIron, 0.64f, 0.58f, 0.54f, 0.62f)
                        val standBottom = fh + 0.04f
                        val standTop = LEVEL1_CONFIG.fenceTorchMountOffset
                        val standH = (standTop - standBottom).coerceAtLeast(0.12f)
                        val standW = LEVEL1_CONFIG.fenceTorchStandSize
                        emitCylRot(0f, standBottom + standH * 0.5f, 0f, standW, standH, standW, textures.rustedIron, 0.60f, 0.56f, 0.54f, 0.60f)
                    }
                    fun drawIronArm(dx: Float, dz: Float) {
                        val cx = dx * arm * 0.5f
                        val cz = dz * arm * 0.5f
                        val sx = if (dx != 0f) arm else 0.07f
                        val sz = if (dz != 0f) arm else 0.07f
                        emitBox(cx, fh * 0.24f, cz, sx, 0.07f, sz, textures.ironFence, 0.74f, 0.72f, 0.70f, 0.55f)
                        emitBox(cx, fh * 0.82f, cz, sx, 0.07f, sz, textures.ironFence, 0.74f, 0.72f, 0.70f, 0.55f)
                        val barCount = 2
                        for (bi in 1..barCount) {
                            val frac = bi.toFloat() / (barCount + 1)
                            emitBox(dx * arm * frac, fh * 0.5f, dz * arm * frac, 0.045f, fh, 0.045f, textures.rustedIron, 0.68f, 0.66f, 0.64f, 0.58f)
                        }
                    }
                    if ((m and ObstacleSim.FENCE_N) != 0) drawIronArm(0f, -1f)
                    if ((m and ObstacleSim.FENCE_S) != 0) drawIronArm(0f, 1f)
                    if ((m and ObstacleSim.FENCE_W) != 0) drawIronArm(-1f, 0f)
                    if ((m and ObstacleSim.FENCE_E) != 0) drawIronArm(1f, 0f)
                } else {
                    val horiz = w >= d
                    val len = if (horiz) w else d
                    val railY1 = h * 0.24f
                    val railY2 = h * 0.82f
                    if (horiz) {
                        emitBox(0f, railY1, 0f, len, 0.07f, 0.07f, textures.ironFence, 0.74f, 0.72f, 0.70f, 0.55f)
                        emitBox(0f, railY2, 0f, len, 0.07f, 0.07f, textures.ironFence, 0.74f, 0.72f, 0.70f, 0.55f)
                        val bars = (len / 0.36f).toInt().coerceIn(3, 9)
                        for (i in 0 until bars) {
                            val t = if (bars == 1) 0f else -len * 0.45f + (len * 0.90f) * i / (bars - 1)
                            emitBox(t, h * 0.5f, 0f, 0.045f, h, 0.045f, textures.rustedIron, 0.68f, 0.66f, 0.64f, 0.58f)
                        }
                    } else {
                        emitBox(0f, railY1, 0f, 0.07f, 0.07f, len, textures.ironFence, 0.74f, 0.72f, 0.70f, 0.55f)
                        emitBox(0f, railY2, 0f, 0.07f, 0.07f, len, textures.ironFence, 0.74f, 0.72f, 0.70f, 0.55f)
                        val bars = (len / 0.36f).toInt().coerceIn(3, 9)
                        for (i in 0 until bars) {
                            val t = if (bars == 1) 0f else -len * 0.45f + (len * 0.90f) * i / (bars - 1)
                            emitBox(0f, h * 0.5f, t, 0.045f, h, 0.045f, textures.rustedIron, 0.68f, 0.66f, 0.64f, 0.58f)
                        }
                    }
                }
            }
            ObstacleKind.ENTRANCE_IRON_GATE -> {
                val horiz = w >= d
                val len = if (horiz) w else d
                val pH = h + 0.65f
                if (horiz) {
                    emitBox(-len * 0.48f, pH * 0.5f, 0f, 0.54f, pH, 0.54f, textures.brickPillar, 0.88f, 0.84f, 0.80f, 0.10f)
                    emitBox(len * 0.48f, pH * 0.5f, 0f, 0.54f, pH, 0.54f, textures.brickPillar, 0.88f, 0.84f, 0.80f, 0.10f)
                    emitBox(0f, h * 0.25f, 0f, len * 0.92f, 0.08f, 0.08f, textures.ironFence, 0.70f, 0.68f, 0.66f, 0.58f)
                    emitBox(0f, h * 0.88f, 0f, len * 0.92f, 0.10f, 0.10f, textures.ironFence, 0.70f, 0.68f, 0.66f, 0.58f)
                    emitBox(0f, h * 1.12f, 0f, len * 0.72f, 0.12f, 0.10f, textures.rustedIron, 0.68f, 0.64f, 0.62f, 0.62f)
                    for (i in 0..8) {
                        val bx = -len * 0.40f + (len * 0.80f) * i / 8f
                        emitCylRot(bx, h * 0.52f, 0f, 0.055f, h * 1.06f, 0.055f, textures.rustedIron, 0.66f, 0.64f, 0.62f, 0.62f)
                    }
                } else {
                    emitBox(0f, pH * 0.5f, -len * 0.48f, 0.54f, pH, 0.54f, textures.brickPillar, 0.88f, 0.84f, 0.80f, 0.10f)
                    emitBox(0f, pH * 0.5f, len * 0.48f, 0.54f, pH, 0.54f, textures.brickPillar, 0.88f, 0.84f, 0.80f, 0.10f)
                    emitBox(0f, h * 0.25f, 0f, 0.08f, 0.08f, len * 0.92f, textures.ironFence, 0.70f, 0.68f, 0.66f, 0.58f)
                    emitBox(0f, h * 0.88f, 0f, 0.10f, 0.10f, len * 0.92f, textures.ironFence, 0.70f, 0.68f, 0.66f, 0.58f)
                    emitBox(0f, h * 1.12f, 0f, 0.10f, 0.12f, len * 0.72f, textures.rustedIron, 0.68f, 0.64f, 0.62f, 0.62f)
                    for (i in 0..8) {
                        val bz = -len * 0.40f + (len * 0.80f) * i / 8f
                        emitCylRot(0f, h * 0.52f, bz, 0.055f, h * 1.06f, 0.055f, textures.rustedIron, 0.66f, 0.64f, 0.62f, 0.62f)
                    }
                }
            }
            ObstacleKind.WOOD_FENCE -> {
                // Rustic palisade of bark-covered sharpened stakes (exact match to photo reference, v1.2.3)
                // Base height strictly locked to FENCE_HEIGHT = 1.15f (no corner step); collision strip unchanged.
                val fh = LEVEL1_CONFIG.fenceHeight
                val m = o.fenceMask
                val arm = o.cellHalfLen
                val postSize = if (o.hasCornerTorch) 0.20f else 0.15f
                val hHash = ((o.id * 73856093) xor (o.gridX * 19349663) xor (o.gridY * 83492791)) and 0x7fffffff
                val postTilt = ((hHash % 5) - 2) * 0.9f
                // Thick corner/main bark post at uniform FENCE_HEIGHT
                emitCylRot(0f, fh * 0.5f, 0f, postSize, fh, postSize, textures.oakBark, 0.78f, 0.69f, 0.58f, 0.05f, rollLocal = postTilt)
                // Sharpened tip cap on non-torch posts
                if (!o.hasCornerTorch) {
                    emitCylRot(0f, fh + 0.05f, 0f, postSize * 0.66f, 0.11f, postSize * 0.66f, textures.weatheredWood, 0.92f, 0.80f, 0.63f, 0.06f, rollLocal = postTilt)
                    emitCylRot(0f, fh + 0.12f, 0f, postSize * 0.30f, 0.09f, postSize * 0.30f, textures.weatheredWood, 0.96f, 0.84f, 0.66f, 0.06f, rollLocal = postTilt)
                } else {
                    // Flat top collar + thin 0.06m timber/bark stand up to torch mount (1.58m)
                    emitBox(0f, fh + 0.04f, 0f, 0.24f, 0.08f, 0.24f, textures.rustedIron, 0.58f, 0.54f, 0.50f, 0.45f)
                    val standBottom = fh + 0.04f
                    val standTop = LEVEL1_CONFIG.fenceTorchMountOffset
                    val standH = (standTop - standBottom).coerceAtLeast(0.12f)
                    val standW = LEVEL1_CONFIG.fenceTorchStandSize
                    emitCylRot(0f, standBottom + standH * 0.5f, 0f, standW, standH, standW, textures.oakBark, 0.68f, 0.58f, 0.48f, 0.06f)
                }

                fun drawPalisadeArm(dx: Float, dz: Float, armSeed: Int) {
                    val cx = dx * arm * 0.5f
                    val cz = dz * arm * 0.5f
                    val isX = dx != 0f
                    val railTilt = (((armSeed * 31) % 7) - 3) * 0.7f
                    // Rough horizontal weathered bark cross-rail spanning behind the stakes (matches photo)
                    val railSx = if (isX) arm * 1.04f else 0.072f
                    val railSz = if (isX) 0.072f else arm * 1.04f
                    emitBoxRot(
                        cx, fh * 0.58f, cz,
                        railSx, 0.095f, railSz,
                        textures.oakBark, 0.72f, 0.62f, 0.50f, 0.04f,
                        pitchLocal = if (isX) 0f else railTilt,
                        rollLocal = if (isX) railTilt else 0f
                    )
                    // Lower tie rail near bottom to anchor leaning stakes
                    emitBoxRot(
                        cx, fh * 0.14f, cz,
                        railSx * 0.98f, 0.068f, railSz * 0.98f,
                        textures.oakBark, 0.64f, 0.55f, 0.45f, 0.04f
                    )

                    // Dense irregular sharpened bark stakes along the arm (4 stakes per 1.0m arm)
                    val stakeCount = 4
                    for (si in 0 until stakeCount) {
                        val sHash = ((armSeed * 131 + si * 977) xor (si * 4099)) and 0x7fffffff
                        val tFrac = (si + 0.5f) / stakeCount
                        val jitter = (((sHash % 11) - 5) * 0.014f)
                        val sx = dx * arm * tFrac + (if (isX) jitter else ((sHash % 5) - 2) * 0.008f)
                        val sz = dz * arm * tFrac + (if (isX) ((sHash % 5) - 2) * 0.008f else jitter)

                        // Occasional broken/shorter leaning stake (~12% chance) like in reference photo
                        val isBroken = (sHash % 17) == 3 || (sHash % 17) == 11
                        val stakeH = if (isBroken) {
                            fh * (0.58f + ((sHash % 15) * 0.012f))
                        } else {
                            fh * (0.88f + ((sHash % 19) * 0.009f))
                        }
                        val diam = if (isBroken) 0.095f else (0.095f + ((sHash % 7) * 0.006f))
                        val leanA = if (isBroken) (((sHash % 9) - 4) * 3.8f + 5.5f) else (((sHash % 9) - 4) * 1.15f)
                        val leanB = (((sHash / 7) % 5) - 2) * 1.0f
                        val shade = 0.72f + ((sHash % 13) * 0.018f)

                        // Bark-covered main stake shaft
                        emitCylRot(
                            sx, stakeH * 0.5f - 0.03f, sz,
                            diam, stakeH + 0.06f, diam,
                            textures.oakBark, shade, shade * 0.89f, shade * 0.76f, 0.04f,
                            pitchLocal = if (isX) leanB else leanA,
                            rollLocal = if (isX) leanA else leanB
                        )
                        // Sharpened pale cut-wood tip (two stacked tapered tiers) on intact stakes
                        if (!isBroken) {
                            val sinL = sin(leanA * (PI.toFloat() / 180f))
                            val tipOffX = if (isX) -sinL * stakeH * 0.5f else 0f
                            val tipOffZ = if (isX) 0f else sinL * stakeH * 0.5f
                            emitCylRot(
                                sx + tipOffX, stakeH + 0.035f, sz + tipOffZ,
                                diam * 0.72f, 0.095f, diam * 0.72f,
                                textures.weatheredWood, 0.90f, 0.78f, 0.60f, 0.05f,
                                pitchLocal = if (isX) leanB else leanA,
                                rollLocal = if (isX) leanA else leanB
                            )
                            emitCylRot(
                                sx + tipOffX * 1.12f, stakeH + 0.105f, sz + tipOffZ * 1.12f,
                                diam * 0.34f, 0.085f, diam * 0.34f,
                                textures.weatheredWood, 0.95f, 0.83f, 0.64f, 0.05f,
                                pitchLocal = if (isX) leanB else leanA,
                                rollLocal = if (isX) leanA else leanB
                            )
                        } else {
                            // Jagged pale splintered top on broken stake
                            val sinL = sin(leanA * (PI.toFloat() / 180f))
                            val tipOffX = if (isX) -sinL * stakeH * 0.48f else 0f
                            val tipOffZ = if (isX) 0f else sinL * stakeH * 0.48f
                            emitCylRot(
                                sx + tipOffX, stakeH + 0.01f, sz + tipOffZ,
                                diam * 0.85f, 0.035f, diam * 0.65f,
                                textures.weatheredWood, 0.88f, 0.74f, 0.54f, 0.04f,
                                pitchLocal = leanB + 12f,
                                rollLocal = leanA
                            )
                        }
                    }
                }
                if ((m and ObstacleSim.FENCE_N) != 0) drawPalisadeArm(0f, -1f, hHash + 11)
                if ((m and ObstacleSim.FENCE_S) != 0) drawPalisadeArm(0f, 1f, hHash + 23)
                if ((m and ObstacleSim.FENCE_W) != 0) drawPalisadeArm(-1f, 0f, hHash + 37)
                if ((m and ObstacleSim.FENCE_E) != 0) drawPalisadeArm(1f, 0f, hHash + 53)
            }
            ObstacleKind.STOREHOUSE_DOOR -> {
                emitBox(0f, h * 0.5f, 0f, w, h, d.coerceAtLeast(0.18f), textures.storehouseDoor, 0.92f, 0.84f, 0.76f, 0.12f)
                emitBox(0f, h * 0.25f, 0f, w * 1.02f, 0.10f, d.coerceAtLeast(0.20f) + 0.04f, textures.rustedIron, 0.62f, 0.58f, 0.56f, 0.52f)
                emitBox(0f, h * 0.74f, 0f, w * 1.02f, 0.10f, d.coerceAtLeast(0.20f) + 0.04f, textures.rustedIron, 0.62f, 0.58f, 0.56f, 0.52f)
            }
            ObstacleKind.CRYPT_GATE -> {
                // Two-leaf heavy timber crypt doors
                val leafW = w * 0.48f
                val t = d.coerceAtLeast(0.22f)
                emitBox(-w * 0.25f, h * 0.5f, 0f, leafW, h, t, textures.cryptGate, 0.88f, 0.78f, 0.68f, 0.14f)
                emitBox(w * 0.25f, h * 0.5f, 0f, leafW, h, t, textures.cryptGate, 0.88f, 0.78f, 0.68f, 0.14f)
                emitBox(0f, h * 0.24f, 0f, w * 1.01f, 0.12f, t + 0.05f, textures.rustedIron, 0.60f, 0.56f, 0.54f, 0.55f)
                emitBox(0f, h * 0.72f, 0f, w * 1.01f, 0.12f, t + 0.05f, textures.rustedIron, 0.60f, 0.56f, 0.54f, 0.55f)
                emitBox(0f, h * 0.5f, 0f, 0.09f, h * 1.01f, t + 0.07f, textures.rustedIron, 0.54f, 0.50f, 0.48f, 0.60f)
            }
            ObstacleKind.RUBBLE -> {
                ensureBoulderAndRubbleMeshes()
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, baseX, baseY, baseZ)
                if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
                if (breaking) Matrix.rotateM(model, 0, bt * 62f, 1f, 0f, 0f)
                Matrix.scaleM(model, 0, w * scaleFade, 0.38f * scaleFade, d * scaleFade)
                rubbleStoneMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.mossyStone, 1f, 1f, 1f, 0.07f, flash) }
            }
            ObstacleKind.BOULDER -> {
                ensureBoulderAndRubbleMeshes()
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, baseX, baseY, baseZ)
                if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
                if (breaking) Matrix.rotateM(model, 0, bt * 62f, 1f, 0f, 0f)
                Matrix.scaleM(model, 0, w * scaleFade, h * scaleFade, d * scaleFade)
                boulderMossMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.mossyStone, 1f, 1f, 1f, 0.08f, flash) }
                boulderWallMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.stoneWall, 1f, 1f, 1f, 0.06f, flash) }
            }
            ObstacleKind.STUMP -> {
                // Weathered cut tree stump with bark ring, flared roots & pale sapwood top
                emitCylRot(0f, h * 0.45f, 0f, w * 0.92f, h, d * 0.92f, textures.oakBark, 0.74f, 0.64f, 0.54f, 0.04f)
                emitCylRot(0f, h * 0.94f, 0f, w * 0.84f, 0.04f, d * 0.84f, textures.weatheredWood, 0.90f, 0.76f, 0.56f, 0.05f)
                for (ri in 0..3) {
                    val ang = ri * 90f + 22f
                    val rad = ang * (PI.toFloat() / 180f)
                    emitCylRot(
                        cos(rad) * w * 0.40f, h * 0.14f, sin(rad) * d * 0.40f,
                        w * 0.34f, h * 0.38f, w * 0.24f,
                        textures.oakBark, 0.68f, 0.59f, 0.49f, 0.04f,
                        yawLocal = -ang, rollLocal = 34f
                    )
                }
            }
            ObstacleKind.FALLEN_LOG -> {
                // Fallen moss-dusted bark trunk resting along local X axis matching collider (halfW x halfD)
                emitCylRot(0f, h * 0.44f, 0f, d * 1.02f, w * 0.96f, d * 1.02f, textures.oakBark, 0.70f, 0.60f, 0.49f, 0.04f, rollLocal = 90f)
                emitCylRot(-w * 0.48f, h * 0.44f, 0f, d * 0.92f, 0.05f, d * 0.92f, textures.weatheredWood, 0.86f, 0.72f, 0.52f, 0.04f, rollLocal = 90f)
                emitCylRot(w * 0.48f, h * 0.44f, 0f, d * 0.82f, 0.05f, d * 0.82f, textures.weatheredWood, 0.82f, 0.68f, 0.49f, 0.04f, rollLocal = 90f)
                // Short broken side branch stub
                emitCylRot(w * 0.14f, h * 0.82f, d * 0.22f, d * 0.42f, d * 1.15f, d * 0.42f, textures.oakBark, 0.68f, 0.58f, 0.47f, 0.04f, pitchLocal = 38f, rollLocal = -22f)
            }
            ObstacleKind.WALL_SEGMENT, ObstacleKind.TREE_TRUNK -> Unit
            else -> Unit
        }
    }

    fun drawLevel1ObstacleDebris(lit: LitProgram, vpMatrix: FloatArray, o: ObstacleSim, groundY: Float) {
        val yawDeg = o.rotY * (180f / PI.toFloat())
        val isRotated = abs(sin(o.rotY)) > 0.5f
        val lw = (if (isRotated) o.halfD else o.halfW) * 1.55f
        val ld = (if (isRotated) o.halfW else o.halfD) * 1.55f
        drawLitBoxLocal(lit, vpMatrix, o.x, groundY, o.z, yawDeg, 0f, 0.025f, 0f, lw * 0.95f, 0.045f, ld * 0.95f, textures.debris, 0.76f, 0.70f, 0.62f, 0.04f)
        drawLitBoxLocal(lit, vpMatrix, o.x, groundY, o.z, yawDeg, -0.20f, 0.05f, 0.10f, 0.52f, 0.035f, 0.14f, textures.weatheredWood, 0.70f, 0.60f, 0.48f, 0.05f, 24f, 4f, -6f)
        drawLitBoxLocal(lit, vpMatrix, o.x, groundY, o.z, yawDeg, 0.22f, 0.055f, -0.08f, 0.48f, 0.035f, 0.12f, textures.weatheredWood, 0.68f, 0.58f, 0.46f, 0.05f, -38f, -3f, 8f)
    }

    fun drawLevel1CrateDebris(lit: LitProgram, vpMatrix: FloatArray, p: PropSim, groundY: Float) {
        val yawDeg = p.rotY
        drawLitBoxLocal(lit, vpMatrix, p.x, groundY, p.z, yawDeg, 0f, 0.022f, 0f, 0.62f, 0.04f, 0.62f, textures.debris, 0.74f, 0.66f, 0.56f, 0.04f)
        drawLitBoxLocal(lit, vpMatrix, p.x, groundY, p.z, yawDeg, -0.08f, 0.045f, -0.02f, 0.44f, 0.030f, 0.11f, textures.crate, 0.80f, 0.70f, 0.58f, 0.05f, 22f, 4f, -5f)
        drawLitBoxLocal(lit, vpMatrix, p.x, groundY, p.z, yawDeg, 0.09f, 0.048f, 0.06f, 0.40f, 0.028f, 0.10f, textures.crate, 0.72f, 0.62f, 0.50f, 0.05f, -30f, -4f, 6f)
    }

    /**
     * Renders richer procedural autumn oaks & dark spruces (v1.2.3):
     * flared root buttresses, tapered branching trunks, and dense multi-tiered foliage crowns.
     */
    fun drawTree(lit: LitProgram, vpMatrix: FloatArray, t: TreeData) {
        val sc = t.scale
        val trunkH = (if (t.species == TreeSpecies.OAK) 3.55f else 4.85f) * sc
        val baseD = (t.trunkRadius * 2.15f).coerceAtLeast(0.42f)
        val gx = t.x
        val gy = t.z // X/Y/+Z -> GL Y = Z
        val gz = t.y
        val yaw = t.yawDeg

        // 3 short flared root buttresses
        for (ri in 0..2) {
            val ang = yaw + ri * 120f + 16f
            drawLitCylLocal(
                lit, vpMatrix, gx, gy, gz, ang,
                lx = baseD * 0.28f, ly = 0.20f * sc, lz = 0f,
                diam = baseD * 0.24f, height = 0.72f * sc,
                texId = textures.oakBark, r = 0.48f, g = 0.41f, b = 0.35f, spec = 0.04f,
                rollDeg = 42f
            )
        }

        if (t.species == TreeSpecies.OAK) {
            drawLitCylLocal(
                lit, vpMatrix, gx, gy, gz, yaw,
                lx = 0f, ly = trunkH * 0.28f - 0.10f, lz = 0f,
                diam = baseD * 0.90f, height = trunkH * 0.60f,
                texId = textures.oakBark, r = 0.54f, g = 0.47f, b = 0.40f, spec = 0.04f,
                rollDeg = 4f
            )
            drawLitCylLocal(
                lit, vpMatrix, gx, gy, gz, yaw,
                lx = -0.08f * sc, ly = trunkH * 0.64f, lz = 0.02f * sc,
                diam = baseD * 0.56f, height = trunkH * 0.46f,
                texId = textures.oakBark, r = 0.60f, g = 0.52f, b = 0.44f, spec = 0.04f,
                rollDeg = -6f
            )
            val boughAngles = floatArrayOf(12f, 106f, 196f, 288f)
            for (bi in boughAngles.indices) {
                val bAng = yaw + boughAngles[bi]
                val bPitch = if (bi % 2 == 0) 40f else 48f
                val bLen = (1.65f + (bi % 2) * 0.25f) * sc
                drawLitCylLocal(
                    lit, vpMatrix, gx, gy, gz, bAng,
                    lx = 0.55f * sc, ly = trunkH * 0.78f + (bi % 2) * 0.18f * sc, lz = 0f,
                    diam = baseD * 0.22f, height = bLen,
                    texId = textures.oakBark, r = 0.66f, g = 0.58f, b = 0.50f, spec = 0.04f,
                    rollDeg = -bPitch
                )
            }
        } else {
            drawLitCylLocal(
                lit, vpMatrix, gx, gy, gz, yaw,
                lx = 0f, ly = trunkH * 0.28f - 0.10f, lz = 0f,
                diam = baseD * 0.80f, height = trunkH * 0.56f,
                texId = textures.oakBark, r = 0.52f, g = 0.45f, b = 0.39f, spec = 0.04f
            )
            drawLitCylLocal(
                lit, vpMatrix, gx, gy, gz, yaw,
                lx = 0f, ly = trunkH * 0.76f, lz = 0f,
                diam = baseD * 0.36f, height = trunkH * 0.52f,
                texId = textures.oakBark, r = 0.62f, g = 0.54f, b = 0.47f, spec = 0.04f
            )
            for (tier in 0..3) {
                val ty = gy + (1.38f + tier * 0.82f) * sc
                val bLen = (1.40f - tier * 0.24f) * sc
                val bDiam = (0.12f - tier * 0.018f) * sc
                val pitch = 74f - tier * 5f
                for (bi in 0..3) {
                    val ang = yaw + tier * 42f + bi * 90f
                    drawLitCylLocal(
                        lit, vpMatrix, gx, ty, gz, ang,
                        lx = bLen * 0.42f, ly = 0f, lz = 0f,
                        diam = bDiam, height = bLen,
                        texId = textures.oakBark, r = 0.60f, g = 0.53f, b = 0.46f, spec = 0.04f,
                        rollDeg = -pitch
                    )
                }
            }
        }
    }

    /** Renders non-blocking passable opaque bare twig bushes (zero alpha discard). */
    fun drawDryBush(lit: LitProgram, vpMatrix: FloatArray, p: NaturePropData) {
        if (p.kind != NaturePropKind.DRY_BUSH) return
        val sc = p.scale
        val gx = p.x
        val gy = p.z
        val gz = p.y
        for (i in 0..4) {
            val ang = p.yawDeg + i * 72f + p.variant * 23f
            val h = (0.72f + (i % 3) * 0.12f) * sc
            val pitch = 30f + (i % 3) * 9f
            drawLitCylLocal(
                lit, vpMatrix, gx, gy, gz, ang,
                lx = 0.16f * sc, ly = h * 0.38f, lz = 0f,
                diam = 0.065f * sc, height = h,
                texId = textures.oakBark, r = 0.54f, g = 0.44f, b = 0.34f, spec = 0.04f,
                rollDeg = -pitch
            )
        }
    }

    /** Weathered wooden loot chest with iron bands and hinged opening lid. */
    fun drawChest(lit: LitProgram, vpMatrix: FloatArray, c: ChestSim, groundY: Float) {
        val yawDeg = c.yaw * (180f / PI.toFloat())
        val baseR = if (c.guaranteedNextLevel) 0.96f else 0.84f
        val baseG = if (c.guaranteedNextLevel) 0.84f else 0.74f
        val baseB = if (c.guaranteedNextLevel) 0.66f else 0.62f
        val ironR = if (c.guaranteedNextLevel) 0.88f else 0.56f
        val ironG = if (c.guaranteedNextLevel) 0.72f else 0.54f
        val ironB = if (c.guaranteedNextLevel) 0.36f else 0.52f

        // Lower body
        drawLitBoxLocal(lit, vpMatrix, c.x, groundY, c.z, yawDeg, 0f, 0.24f, 0f, 0.92f, 0.48f, 0.62f, textures.weatheredWood, baseR, baseG, baseB, 0.14f)
        drawLitBoxLocal(lit, vpMatrix, c.x, groundY, c.z, yawDeg, -0.34f, 0.24f, 0f, 0.08f, 0.50f, 0.65f, textures.rustedIron, ironR, ironG, ironB, 0.58f)
        drawLitBoxLocal(lit, vpMatrix, c.x, groundY, c.z, yawDeg, 0.34f, 0.24f, 0f, 0.08f, 0.50f, 0.65f, textures.rustedIron, ironR, ironG, ironB, 0.58f)
        // Brass/iron lockplate facing +Z
        drawLitBoxLocal(lit, vpMatrix, c.x, groundY, c.z, yawDeg, 0f, 0.36f, 0.32f, 0.14f, 0.18f, 0.05f, textures.rustedIron, 0.92f, 0.76f, 0.36f, 0.78f)

        // Vaulted arched lid rotated around rear (-Z) edge
        ensureChestLidMeshes()
        val openDeg = -c.openAnim.coerceIn(0f, 1f) * 105f
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, c.x, groundY + 0.48f, c.z)
        if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
        Matrix.translateM(model, 0, 0f, 0f, -0.30f)
        if (openDeg != 0f) Matrix.rotateM(model, 0, openDeg, 1f, 0f, 0f)
        Matrix.translateM(model, 0, 0f, 0f, 0.30f)
        chestLidWoodMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.weatheredWood, baseR * 0.94f, baseG * 0.94f, baseB * 0.94f, 0.16f, 0f) }
        chestLidIronMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.rustedIron, ironR, ironG, ironB, 0.60f, 0f) }
    }

    /** Renders a weathered iron spade planted diagonally into soil at a grave corner. */
    fun drawGraveShovel(lit: LitProgram, vpMatrix: FloatArray, s: GraveShovelSim, groundY: Float) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, s.shovelX, groundY + 0.08f, s.shovelZ)
        if (s.yawDeg != 0f) Matrix.rotateM(model, 0, s.yawDeg, 0f, 1f, 0f)
        Matrix.rotateM(model, 0, 14f, 1f, 0f, 0f)
        Matrix.scaleM(model, 0, 0.92f, 0.92f, 0.92f)
        lit.draw(textures.shovelMesh, model, vpMatrix, textures.shovelTex, 0.94f, 0.92f, 0.88f, 0.44f, 0f)
    }

    /**
     * Renders dynamic, breakable, or interactive Level 2 Catacomb obstacles
     * (doors, prison gates, exit lock, barricades, training dummies, wardrobes, weapon racks, safes).
     */
    fun drawCatacombDynamicObstacle(
        lit: LitProgram,
        vpMatrix: FloatArray,
        o: ObstacleSim,
        time: Float,
        isSearched: Boolean
    ) {
        val w = o.halfW * 2f
        val d = o.halfD * 2f
        val h = o.height.coerceAtLeast(1.1f)
        val horiz = w >= d
        val span = if (horiz) w else d
        val thick = (if (horiz) d else w).coerceIn(0.14f, 0.28f)
        val yawDeg = o.rotY * (180f / PI.toFloat())
        val shakeX = if (o.hitShake > 0f && o.alive) sin(time * 66f + o.id) * 0.04f * (o.hitShake / 0.16f) else 0f
        val shakeZ = if (o.hitShake > 0f && o.alive) cos(time * 54f + o.id) * 0.03f * (o.hitShake / 0.16f) else 0f
        val flash = if (o.hitShake > 0.06f && o.alive) 0.18f else 0f

        when (o.kind) {
            ObstacleKind.CATACOMB_DOOR,
            ObstacleKind.CATACOMB_LOCKED_DOOR,
            ObstacleKind.CATACOMB_EXIT_DOOR -> {
                val isLocked = o.kind == ObstacleKind.CATACOMB_LOCKED_DOOR
                val isExit = o.kind == ObstacleKind.CATACOMB_EXIT_DOOR
                if (!o.alive && isLocked) {
                    drawLevel1ObstacleDebris(lit, vpMatrix, o, 0f)
                    return
                }
                val doorYaw = (if (horiz) 0f else 90f) + if (!o.alive) 86f else 0f
                val pivotOffX = if (!o.alive) (if (horiz) -span * 0.45f else 0f) else 0f
                val pivotOffZ = if (!o.alive) (if (horiz) 0f else -span * 0.45f) else 0f
                val bx = o.x + shakeX + pivotOffX
                val bz = o.z + shakeZ + pivotOffZ
                val leafShift = if (!o.alive) span * 0.45f else 0f
                val doorH = h.coerceAtMost(2.35f)
                val tex = when {
                    isExit -> textures.cryptGate
                    isLocked -> textures.storehouseDoor
                    else -> textures.weatheredWood
                }
                val tr = if (isExit) 0.72f else if (isLocked) 0.78f else 0.88f
                val tg = if (isExit) 0.68f else if (isLocked) 0.72f else 0.80f
                val tb = if (isExit) 0.66f else if (isLocked) 0.68f else 0.70f

                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, bx, doorH * 0.5f, bz)
                Matrix.rotateM(model, 0, doorYaw, 0f, 1f, 0f)
                Matrix.translateM(model, 0, leafShift, 0f, 0f)
                Matrix.scaleM(model, 0, span, doorH, thick)
                lit.draw(cube, model, vpMatrix, tex, tr, tg, tb, if (isExit) 0.25f else 0.12f, flash)

                // Iron cross-straps and lock badge
                for (bandY in floatArrayOf(0.28f, 0.72f)) {
                    Matrix.setIdentityM(model, 0)
                    Matrix.translateM(model, 0, bx, doorH * bandY, bz)
                    Matrix.rotateM(model, 0, doorYaw, 0f, 1f, 0f)
                    Matrix.translateM(model, 0, leafShift, 0f, 0f)
                    Matrix.scaleM(model, 0, span * 1.01f, 0.11f, thick + 0.04f)
                    lit.draw(cube, model, vpMatrix, textures.rustedIron, 0.60f, 0.56f, 0.52f, 0.55f, flash)
                }
                if (isExit || isLocked) {
                    val badgeR = if (isExit) 0.96f else 0.68f
                    val badgeG = if (isExit) 0.78f else 0.64f
                    val badgeB = if (isExit) 0.28f else 0.60f
                    Matrix.setIdentityM(model, 0)
                    Matrix.translateM(model, 0, bx, doorH * 0.48f, bz)
                    Matrix.rotateM(model, 0, doorYaw, 0f, 1f, 0f)
                    Matrix.translateM(model, 0, leafShift + span * 0.26f, 0f, 0f)
                    Matrix.scaleM(model, 0, 0.18f, 0.22f, thick + 0.07f)
                    lit.draw(cube, model, vpMatrix, textures.rustedIron, badgeR, badgeG, badgeB, 0.72f, flash)
                }
            }
            ObstacleKind.CATACOMB_PRISON_GATE -> {
                val gateH = h.coerceAtMost(2.35f)
                val gateYaw = (if (horiz) 0f else 90f) + if (!o.alive) 86f else 0f
                val pivotOffX = if (!o.alive) (if (horiz) -span * 0.45f else 0f) else 0f
                val pivotOffZ = if (!o.alive) (if (horiz) 0f else -span * 0.45f) else 0f
                val bx = o.x + pivotOffX
                val bz = o.z + pivotOffZ
                val leafShift = if (!o.alive) span * 0.45f else 0f

                for (railY in floatArrayOf(0.16f, gateH * 0.5f, gateH - 0.16f)) {
                    Matrix.setIdentityM(model, 0)
                    Matrix.translateM(model, 0, bx, railY, bz)
                    Matrix.rotateM(model, 0, gateYaw, 0f, 1f, 0f)
                    Matrix.translateM(model, 0, leafShift, 0f, 0f)
                    Matrix.scaleM(model, 0, span, 0.07f, 0.08f)
                    lit.draw(cube, model, vpMatrix, textures.iron, 0.54f, 0.54f, 0.56f, 0.60f, 0f)
                }
                val bars = 6
                for (bi in 0..bars) {
                    val off = -span * 0.44f + (span * 0.88f) * bi / bars.toFloat()
                    Matrix.setIdentityM(model, 0)
                    Matrix.translateM(model, 0, bx, gateH * 0.5f, bz)
                    Matrix.rotateM(model, 0, gateYaw, 0f, 1f, 0f)
                    Matrix.translateM(model, 0, leafShift + off, 0f, 0f)
                    Matrix.scaleM(model, 0, 0.055f, gateH, 0.055f)
                    lit.draw(cylinder, model, vpMatrix, textures.rustedIron, 0.50f, 0.50f, 0.52f, 0.62f, 0f)
                }
            }
            ObstacleKind.CATACOMB_BARRICADE -> {
                if (!o.alive) {
                    drawLevel1ObstacleDebris(lit, vpMatrix, o, 0f)
                    return
                }
                val bx = o.x + shakeX
                val bz = o.z + shakeZ
                val barLen = maxOf(w, d)
                drawLitBoxLocal(lit, vpMatrix, bx, 0f, bz, yawDeg, 0f, 0.36f, 0f, barLen, 0.16f, 0.16f, textures.weatheredWood, 0.78f, 0.66f, 0.52f, 0.06f)
                drawLitBoxLocal(lit, vpMatrix, bx, 0f, bz, yawDeg, 0f, 0.76f, 0f, barLen * 0.96f, 0.15f, 0.15f, textures.weatheredWood, 0.74f, 0.62f, 0.48f, 0.06f)
                drawLitBoxLocal(lit, vpMatrix, bx, 0f, bz, yawDeg, -barLen * 0.28f, 0.52f, 0f, 0.16f, 1.15f, 0.16f, textures.oakBark, 0.68f, 0.56f, 0.44f, 0.05f, rollDeg = 22f)
                drawLitBoxLocal(lit, vpMatrix, bx, 0f, bz, yawDeg, barLen * 0.28f, 0.52f, 0f, 0.16f, 1.15f, 0.16f, textures.oakBark, 0.68f, 0.56f, 0.44f, 0.05f, rollDeg = -22f)
            }
            ObstacleKind.CATACOMB_DUMMY -> {
                if (!o.alive) {
                    drawLevel1ObstacleDebris(lit, vpMatrix, o, 0f)
                    return
                }
                val bx = o.x + shakeX
                val bz = o.z + shakeZ
                drawLitCylLocal(lit, vpMatrix, bx, 0f, bz, yawDeg, 0f, 0.78f, 0f, 0.16f, 1.56f, textures.oakBark, 0.72f, 0.60f, 0.46f, 0.05f)
                drawLitCylLocal(lit, vpMatrix, bx, 0f, bz, yawDeg, 0f, 0.96f, 0f, 0.44f, 0.62f, heroTextures.linen, 0.86f, 0.78f, 0.62f, 0.04f)
                drawLitBoxLocal(lit, vpMatrix, bx, 0f, bz, yawDeg, 0f, 1.24f, 0f, 0.96f, 0.11f, 0.11f, textures.weatheredWood, 0.80f, 0.68f, 0.52f, 0.05f)
                drawLitCylLocal(lit, vpMatrix, bx, 0f, bz, yawDeg, 0f, 1.54f, 0f, 0.30f, 0.28f, textures.rustedIron, 0.62f, 0.60f, 0.58f, 0.48f)
            }
            ObstacleKind.CATACOMB_WARDROBE -> {
                val wh = h.coerceIn(1.5f, 2.0f)
                val shade = if (isSearched) 0.64f else 0.88f
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, 0f, wh * 0.5f, 0f, w, wh, d, textures.weatheredWood, shade, shade * 0.86f, shade * 0.72f, 0.10f)
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, 0f, wh - 0.06f, 0f, w * 1.06f, 0.10f, d * 1.06f, textures.oakBark, shade * 0.85f, shade * 0.72f, shade * 0.58f, 0.08f)
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, -w * 0.08f, wh * 0.52f, d * 0.52f, 0.05f, 0.14f, 0.04f, textures.rustedIron, 0.82f, 0.74f, 0.48f, 0.60f)
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, w * 0.08f, wh * 0.52f, d * 0.52f, 0.05f, 0.14f, 0.04f, textures.rustedIron, 0.82f, 0.74f, 0.48f, 0.60f)
            }
            ObstacleKind.CATACOMB_WEAPON_RACK -> {
                val rh = h.coerceIn(1.2f, 1.55f)
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, -w * 0.42f, rh * 0.5f, 0f, 0.10f, rh, d * 0.7f, textures.oakBark, 0.74f, 0.62f, 0.50f, 0.06f)
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, w * 0.42f, rh * 0.5f, 0f, 0.10f, rh, d * 0.7f, textures.oakBark, 0.74f, 0.62f, 0.50f, 0.06f)
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, 0f, rh * 0.34f, 0f, w, 0.09f, d * 0.6f, textures.weatheredWood, 0.84f, 0.72f, 0.58f, 0.08f)
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, 0f, rh * 0.78f, 0f, w, 0.09f, d * 0.6f, textures.weatheredWood, 0.84f, 0.72f, 0.58f, 0.08f)
                if (!isSearched) {
                    ensureRackWeaponsMeshes()
                    Matrix.setIdentityM(model, 0)
                    Matrix.translateM(model, 0, o.x, 0f, o.z)
                    if (yawDeg != 0f) Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
                    Matrix.translateM(model, 0, 0f, rh * 0.56f, 0.05f)
                    rackWeaponsSteelMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.iron, 1f, 1f, 1f, 0.74f, 0f) }
                    rackWeaponsWoodMesh?.let { lit.drawBatched(it, model, vpMatrix, textures.wood, 1f, 1f, 1f, 0.14f, 0f) }
                }
            }
            ObstacleKind.CATACOMB_SAFE -> {
                val sh = h.coerceIn(0.85f, 1.25f)
                val isOfficerSafe = o.variant == 1
                val bodyShade = if (isSearched) 0.44f else 0.58f
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, 0f, sh * 0.5f, 0f, w, sh, d, textures.iron, bodyShade, bodyShade, bodyShade + 0.04f, 0.58f)
                val trimR = if (isOfficerSafe && !isSearched) 0.98f else 0.68f
                val trimG = if (isOfficerSafe && !isSearched) 0.80f else 0.64f
                val trimB = if (isOfficerSafe && !isSearched) 0.30f else 0.58f
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, 0f, sh * 0.54f, d * 0.52f, w * 0.24f, sh * 0.24f, 0.06f, textures.rustedIron, trimR, trimG, trimB, 0.78f)
                drawLitBoxLocal(lit, vpMatrix, o.x, 0f, o.z, yawDeg, w * 0.24f, sh * 0.50f, d * 0.52f, 0.07f, 0.18f, 0.06f, textures.rustedIron, trimR, trimG, trimB, 0.74f)
            }
            else -> Unit
        }
    }
}

