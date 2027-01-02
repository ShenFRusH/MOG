package com.example.gl

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal class EnemyRawParts(
    val houndBody: FloatArray,
    val houndHead: FloatArray,
    val houndLeg: FloatArray,
    val houndTail: FloatArray,
    val houndCollar: FloatArray,
    val hoodPointed: FloatArray,
    val robeSkirt: FloatArray,
    val apron: FloatArray,
    val crownGreathelm: FloatArray,
    val helmCrest: FloatArray,
    val clubHead: FloatArray,
    val morningstar: FloatArray,
    val spearHead: FloatArray,
    val executionerAxe: FloatArray,
    val warhammerHead: FloatArray,
    val crossbowProd: FloatArray,
    val gravediggerHat: FloatArray,
    val tatteredMantle: FloatArray,
    val looterCap: FloatArray,
    val helmArmetVisor: FloatArray,
    val miterGreathelm: FloatArray,
    val miterCrest: FloatArray,
    val inquisitorStole: FloatArray
)

/**
 * Dedicated smooth-shaded procedural meshes for dungeon NPCs, hounds, weapons, and armor pieces,
 * sculpted to match the IronVow dark-medieval character turnaround sheets.
 * Paired with `HeroMeshSet` anatomical limbs so every mob reads with distinct silhouette and craft.
 */
class EnemyMeshSet(
    val houndBody: GlMesh,
    val houndHead: GlMesh,
    val houndLeg: GlMesh,
    val houndTail: GlMesh,
    val houndCollar: GlMesh,
    val hoodPointed: GlMesh,
    val robeSkirt: GlMesh,
    val apron: GlMesh,
    val crownGreathelm: GlMesh,
    val helmCrest: GlMesh,
    val clubHead: GlMesh,
    val morningstar: GlMesh,
    val spearHead: GlMesh,
    val executionerAxe: GlMesh,
    val warhammerHead: GlMesh,
    val crossbowProd: GlMesh,
    val gravediggerHat: GlMesh,
    val tatteredMantle: GlMesh,
    val looterCap: GlMesh,
    val helmArmetVisor: GlMesh,
    val miterGreathelm: GlMesh,
    val miterCrest: GlMesh,
    val inquisitorStole: GlMesh
) {
    fun dispose() {
        houndBody.dispose(); houndHead.dispose()
        houndLeg.dispose(); houndTail.dispose(); houndCollar.dispose()
        hoodPointed.dispose(); robeSkirt.dispose(); apron.dispose()
        crownGreathelm.dispose(); helmCrest.dispose()
        clubHead.dispose(); morningstar.dispose(); spearHead.dispose()
        executionerAxe.dispose(); warhammerHead.dispose(); crossbowProd.dispose()
        gravediggerHat.dispose(); tatteredMantle.dispose(); looterCap.dispose()
        helmArmetVisor.dispose(); miterGreathelm.dispose(); miterCrest.dispose()
        inquisitorStole.dispose()
    }

    private class Ring(
        val y: Float,
        val rx: Float,
        val rz: Float,
        val ox: Float = 0f,
        val oz: Float = 0f
    )

    companion object {
        fun build(): EnemyMeshSet {
            val raw = buildRawParts()
            return EnemyMeshSet(
                houndBody = GlMesh(raw.houndBody),
                houndHead = GlMesh(raw.houndHead),
                houndLeg = GlMesh(raw.houndLeg),
                houndTail = GlMesh(raw.houndTail),
                houndCollar = GlMesh(raw.houndCollar),
                hoodPointed = GlMesh(raw.hoodPointed),
                robeSkirt = GlMesh(raw.robeSkirt),
                apron = GlMesh(raw.apron),
                crownGreathelm = GlMesh(raw.crownGreathelm),
                helmCrest = GlMesh(raw.helmCrest),
                clubHead = GlMesh(raw.clubHead),
                morningstar = GlMesh(raw.morningstar),
                spearHead = GlMesh(raw.spearHead),
                executionerAxe = GlMesh(raw.executionerAxe),
                warhammerHead = GlMesh(raw.warhammerHead),
                crossbowProd = GlMesh(raw.crossbowProd),
                gravediggerHat = GlMesh(raw.gravediggerHat),
                tatteredMantle = GlMesh(raw.tatteredMantle),
                looterCap = GlMesh(raw.looterCap),
                helmArmetVisor = GlMesh(raw.helmArmetVisor),
                miterGreathelm = GlMesh(raw.miterGreathelm),
                miterCrest = GlMesh(raw.miterCrest),
                inquisitorStole = GlMesh(raw.inquisitorStole)
            )
        }

        internal fun buildRawParts(): EnemyRawParts = EnemyRawParts(
            houndBody = buildHoundBodyData(),
            houndHead = buildHoundHeadCombinedData(),
            houndLeg = buildLoftData(
                listOf(
                    Ring(-0.33f, 0.036f, 0.052f, oz = 0.022f),
                    Ring(-0.27f, 0.028f, 0.030f, oz = 0.002f),
                    Ring(-0.18f, 0.032f, 0.042f, oz = -0.016f),
                    Ring(-0.08f, 0.046f, 0.058f, oz = 0.005f),
                    Ring(0.02f, 0.060f, 0.072f)
                ),
                segs = 14
            ),
            houndTail = buildLoftData(
                listOf(
                    Ring(0.00f, 0.030f, 0.030f),
                    Ring(0.11f, 0.022f, 0.022f, oz = -0.03f),
                    Ring(0.22f, 0.015f, 0.015f, oz = -0.08f),
                    Ring(0.30f, 0.008f, 0.008f, oz = -0.14f)
                ),
                segs = 10
            ),
            houndCollar = buildHoundCollarData(),
            hoodPointed = buildLoftData(
                listOf(
                    Ring(-0.04f, 0.148f, 0.156f, oz = -0.012f),
                    Ring(0.08f, 0.130f, 0.140f, oz = -0.010f),
                    Ring(0.19f, 0.110f, 0.122f, oz = -0.026f),
                    Ring(0.31f, 0.062f, 0.074f, oz = -0.082f),
                    Ring(0.41f, 0.024f, 0.030f, oz = -0.148f),
                    Ring(0.46f, 0.008f, 0.010f, oz = -0.188f)
                ),
                segs = 24
            ),
            robeSkirt = buildTatteredRobeSkirtData(),
            apron = buildApronData(),
            crownGreathelm = buildCrownGreathelmData(),
            helmCrest = buildHelmCrestData(),
            clubHead = buildClubHeadData(),
            morningstar = buildMorningstarData(),
            spearHead = buildSpearHeadData(),
            executionerAxe = buildExecutionerAxeData(),
            warhammerHead = buildWarhammerHeadData(),
            crossbowProd = buildCrossbowProdData(),
            gravediggerHat = buildGravediggerHatData(),
            tatteredMantle = buildTatteredMantleData(),
            looterCap = buildLooterCapData(),
            helmArmetVisor = buildArmetVisorData(),
            miterGreathelm = buildMiterGreathelmData(),
            miterCrest = buildMiterCrestData(),
            inquisitorStole = buildInquisitorStoleData()
        )

        private fun buildHoundCollarData(): FloatArray {
            val acc = VertexAcc(360 * 8)
            // Heavy studded iron-leather neck band
            appendLoft(
                acc,
                listOf(
                    Ring(-0.034f, 0.126f, 0.134f),
                    Ring(0.000f, 0.132f, 0.140f),
                    Ring(0.034f, 0.126f, 0.134f)
                ),
                segs = 18
            )
            // 6 forged collar spikes radiating outward
            val spikeCount = 6
            for (i in 0 until spikeCount) {
                val a = (i.toFloat() / spikeCount) * 2f * PI.toFloat() + 0.35f
                val ca = cos(a); val sa = sin(a)
                val bx = ca * 0.124f; val bz = sa * 0.132f
                val tx = ca * 0.195f; val tz = sa * 0.205f
                val px = -sa * 0.018f; val pz = ca * 0.018f
                val yHalf = 0.018f
                acc.vert(bx + px, 0f, bz + pz, ca, 0.3f, sa, 0f, 0f)
                acc.vert(bx, yHalf, bz, ca, 0.6f, sa, 0.5f, 0f)
                acc.vert(tx, 0f, tz, ca, 0f, sa, 0.5f, 1f)

                acc.vert(bx, yHalf, bz, ca, 0.6f, sa, 0f, 0f)
                acc.vert(bx - px, 0f, bz - pz, ca, 0.3f, sa, 1f, 0f)
                acc.vert(tx, 0f, tz, ca, 0f, sa, 0.5f, 1f)

                acc.vert(bx - px, 0f, bz - pz, ca, -0.3f, sa, 0f, 0f)
                acc.vert(bx, -yHalf, bz, ca, -0.6f, sa, 0.5f, 0f)
                acc.vert(tx, 0f, tz, ca, 0f, sa, 0.5f, 1f)

                acc.vert(bx, -yHalf, bz, ca, -0.6f, sa, 0f, 0f)
                acc.vert(bx + px, 0f, bz + pz, ca, -0.3f, sa, 1f, 0f)
                acc.vert(tx, 0f, tz, ca, 0f, sa, 0.5f, 1f)
            }
            return acc.toArray()
        }

        private fun buildHoundHeadCombinedData(): FloatArray {
            val acc = VertexAcc(1600 * 8)
            // Gaunt ridged cranium (keeps brow slopes aligned with shader crimson-eye sockets at (+-0.050, 0.036, 0.056..0.125))
            appendLoft(
                acc,
                listOf(
                    Ring(-0.088f, 0.086f, 0.100f),
                    Ring(0.00f, 0.108f, 0.120f),
                    Ring(0.082f, 0.092f, 0.098f),
                    Ring(0.118f, 0.048f, 0.056f)
                ),
                segs = 18
            )
            // Upper snarling muzzle & nose bridge
            appendLoft(
                acc,
                listOf(
                    Ring(0.00f, 0.068f, 0.054f),
                    Ring(0.090f, 0.054f, 0.042f),
                    Ring(0.172f, 0.038f, 0.030f),
                    Ring(0.205f, 0.020f, 0.018f)
                ),
                segs = 14,
                offsetX = 0f,
                offsetY = 0.002f,
                offsetZ = 0.062f,
                rotX90 = true
            )
            // Open dropped snarling lower jaw
            appendLoft(
                acc,
                listOf(
                    Ring(0.00f, 0.056f, 0.028f),
                    Ring(0.085f, 0.044f, 0.022f),
                    Ring(0.155f, 0.028f, 0.016f),
                    Ring(0.178f, 0.014f, 0.010f)
                ),
                segs = 12,
                offsetX = 0f,
                offsetY = -0.058f,
                offsetZ = 0.055f,
                rotX90 = true
            )
            // Sharp canine fangs inside open maw (2 upper, 2 lower)
            fun fang(x: Float, y0: Float, y1: Float, z: Float) {
                val r = 0.008f
                acc.vert(x - r, y0, z, -0.5f, 0f, 0.8f, 0f, 0f)
                acc.vert(x + r, y0, z, 0.5f, 0f, 0.8f, 1f, 0f)
                acc.vert(x, y1, z + 0.004f, 0f, 0f, 1f, 0.5f, 1f)
                acc.vert(x + r, y0, z, 0.5f, 0f, -0.8f, 0f, 0f)
                acc.vert(x - r, y0, z, -0.5f, 0f, -0.8f, 1f, 0f)
                acc.vert(x, y1, z + 0.004f, 0f, 0f, -1f, 0.5f, 1f)
            }
            fang(-0.024f, -0.018f, -0.044f, 0.215f)
            fang(0.024f, -0.018f, -0.044f, 0.215f)
            fang(-0.020f, -0.048f, -0.025f, 0.200f)
            fang(0.020f, -0.048f, -0.025f, 0.200f)

            // Tall cropped jagged mastiff ears
            val earRingsL = listOf(
                Ring(0.00f, 0.032f, 0.022f),
                Ring(0.072f, 0.020f, 0.014f, ox = -0.012f),
                Ring(0.145f, 0.005f, 0.005f, ox = -0.022f)
            )
            val earRingsR = listOf(
                Ring(0.00f, 0.032f, 0.022f),
                Ring(0.072f, 0.020f, 0.014f, ox = 0.012f),
                Ring(0.145f, 0.005f, 0.005f, ox = 0.022f)
            )
            appendLoft(acc, earRingsL, segs = 10, offsetX = -0.068f, offsetY = 0.092f, offsetZ = -0.024f)
            appendLoft(acc, earRingsR, segs = 10, offsetX = 0.068f, offsetY = 0.092f, offsetZ = -0.024f)
            return acc.toArray()
        }

        private fun buildHoundBodyData(): FloatArray {
            // Gaunt feral mastiff silhouette: deep barrel chest, pinched starved waist/loin, muscular haunches
            val rings = listOf(
                Ring(-0.36f, 0.092f, 0.112f, oz = -0.025f),
                Ring(-0.23f, 0.136f, 0.156f, oz = 0.005f),
                Ring(-0.04f, 0.098f, 0.106f, oz = 0.015f),
                Ring(0.15f, 0.152f, 0.186f, oz = -0.008f),
                Ring(0.31f, 0.144f, 0.168f, oz = 0.018f),
                Ring(0.41f, 0.092f, 0.102f, oz = 0.046f)
            )
            val cols = 18
            val rows = rings.size
            val acc = VertexAcc(rows * cols * 6 * 8)
            val px = Array(rows) { FloatArray(cols) }
            val py = Array(rows) { FloatArray(cols) }
            val pz = Array(rows) { FloatArray(cols) }
            for (r in 0 until rows) {
                val ring = rings[r]
                for (c in 0 until cols) {
                    val a = (c.toFloat() / cols) * 2f * PI.toFloat()
                    px[r][c] = cos(a) * ring.rx + ring.ox
                    py[r][c] = sin(a) * ring.rz + ring.oz
                    pz[r][c] = ring.y
                }
            }
            for (r in 0 until rows - 1) {
                val v0 = r.toFloat() / (rows - 1); val v1 = (r + 1).toFloat() / (rows - 1)
                for (c in 0 until cols) {
                    val cn = (c + 1) % cols
                    val u0 = c.toFloat() / cols; val u1 = (c + 1).toFloat() / cols
                    val aMid = ((c + 0.5f) / cols) * 2f * PI.toFloat()
                    val nx = cos(aMid); val ny = sin(aMid)
                    acc.quad(
                        px[r][c], py[r][c], pz[r][c], u0, v0,
                        px[r][cn], py[r][cn], pz[r][cn], u1, v0,
                        px[r + 1][cn], py[r + 1][cn], pz[r + 1][cn], u1, v1,
                        px[r + 1][c], py[r + 1][c], pz[r + 1][c], u0, v1,
                        nx, ny, 0f
                    )
                }
            }
            return acc.toArray()
        }

        private fun buildTatteredRobeSkirtData(): FloatArray {
            val rings = listOf(
                Ring(-0.76f, 0.295f, 0.245f),
                Ring(-0.48f, 0.252f, 0.204f),
                Ring(-0.20f, 0.218f, 0.170f),
                Ring(0.06f, 0.198f, 0.150f)
            )
            val segs = 26
            val rows = rings.size
            val acc = VertexAcc(rows * segs * 6 * 8)
            val px = Array(rows) { FloatArray(segs) }
            val py = Array(rows) { FloatArray(segs) }
            val pz = Array(rows) { FloatArray(segs) }
            for (r in 0 until rows) {
                val ring = rings[r]
                val hemFrac = if (r == 0) 1f else if (r == 1) 0.35f else 0f
                for (c in 0 until segs) {
                    val a = (c.toFloat() / segs) * 2f * PI.toFloat()
                    val fold = sin(a * 7f) * 0.016f * (1f - r.toFloat() / rows)
                    val jagY = if (hemFrac > 0f) ((sin(a * 9f) * 0.5f + cos(a * 5f) * 0.5f) * 0.065f) * hemFrac else 0f
                    px[r][c] = cos(a) * (ring.rx + fold)
                    py[r][c] = ring.y + jagY
                    pz[r][c] = sin(a) * (ring.rz + fold)
                }
            }
            for (r in 0 until rows - 1) {
                val v0 = 1f - r.toFloat() / (rows - 1); val v1 = 1f - (r + 1).toFloat() / (rows - 1)
                for (c in 0 until segs) {
                    val cn = (c + 1) % segs
                    val u0 = c.toFloat() / segs; val u1 = (c + 1).toFloat() / segs
                    val aMid = ((c + 0.5f) / segs) * 2f * PI.toFloat()
                    acc.quad(
                        px[r][c], py[r][c], pz[r][c], u0, v0,
                        px[r + 1][c], py[r + 1][c], pz[r + 1][c], u0, v1,
                        px[r + 1][cn], py[r + 1][cn], pz[r + 1][cn], u1, v1,
                        px[r][cn], py[r][cn], pz[r][cn], u1, v0,
                        cos(aMid), -0.15f, sin(aMid)
                    )
                }
            }
            return acc.toArray()
        }

        private fun buildTatteredMantleData(): FloatArray {
            // Jagged shoulder mantle / trench caplet draping around neck & upper chest (+0.32..+0.52 in spine space)
            val rings = listOf(
                Ring(0.30f, 0.275f, 0.215f),
                Ring(0.41f, 0.246f, 0.186f),
                Ring(0.51f, 0.165f, 0.145f)
            )
            val segs = 24
            val rows = rings.size
            val acc = VertexAcc(rows * segs * 6 * 8)
            val px = Array(rows) { FloatArray(segs) }
            val py = Array(rows) { FloatArray(segs) }
            val pz = Array(rows) { FloatArray(segs) }
            for (r in 0 until rows) {
                val ring = rings[r]
                for (c in 0 until segs) {
                    val a = (c.toFloat() / segs) * 2f * PI.toFloat()
                    val jagY = if (r == 0) (sin(a * 8f) * 0.048f + cos(a * 5f) * 0.025f) else 0f
                    val fold = if (r < 2) sin(a * 6f) * 0.012f else 0f
                    px[r][c] = cos(a) * (ring.rx + fold)
                    py[r][c] = ring.y + jagY
                    pz[r][c] = sin(a) * (ring.rz + fold)
                }
            }
            for (r in 0 until rows - 1) {
                val v0 = 1f - r.toFloat() / (rows - 1); val v1 = 1f - (r + 1).toFloat() / (rows - 1)
                for (c in 0 until segs) {
                    val cn = (c + 1) % segs
                    val u0 = c.toFloat() / segs; val u1 = (c + 1).toFloat() / segs
                    val aMid = ((c + 0.5f) / segs) * 2f * PI.toFloat()
                    acc.quad(
                        px[r][c], py[r][c], pz[r][c], u0, v0,
                        px[r + 1][c], py[r + 1][c], pz[r + 1][c], u0, v1,
                        px[r + 1][cn], py[r + 1][cn], pz[r + 1][cn], u1, v1,
                        px[r][cn], py[r][cn], pz[r][cn], u1, v0,
                        cos(aMid), 0.35f, sin(aMid)
                    )
                }
            }
            return acc.toArray()
        }

        private fun buildGravediggerHatData(): FloatArray {
            val acc = VertexAcc(800 * 8)
            // Tall pinched weathered felt crown
            appendLoft(
                acc,
                listOf(
                    Ring(0.162f, 0.118f, 0.128f, oz = -0.005f),
                    Ring(0.228f, 0.106f, 0.116f, oz = -0.008f),
                    Ring(0.300f, 0.082f, 0.092f, oz = -0.012f),
                    Ring(0.342f, 0.056f, 0.072f, oz = -0.012f)
                ),
                segs = 20
            )
            // Wide undulating tattered gravekeeper felt brim
            val segs = 24
            val rInX = 0.116f; val rInZ = 0.126f
            val rOutX = 0.258f; val rOutZ = 0.268f
            for (c in 0 until segs) {
                val a0 = (c.toFloat() / segs) * 2f * PI.toFloat()
                val a1 = ((c + 1).toFloat() / segs) * 2f * PI.toFloat()
                val drop0 = -0.028f + sin(a0 * 3f + 0.4f) * 0.016f - cos(a0 * 2f) * 0.010f
                val drop1 = -0.028f + sin(a1 * 3f + 0.4f) * 0.016f - cos(a1 * 2f) * 0.010f
                val jag0 = 1f + sin(a0 * 7f) * 0.05f
                val jag1 = 1f + sin(a1 * 7f) * 0.05f
                val ix0 = cos(a0) * rInX; val iz0 = sin(a0) * rInZ
                val ix1 = cos(a1) * rInX; val iz1 = sin(a1) * rInZ
                val ox0 = cos(a0) * rOutX * jag0; val oz0 = sin(a0) * rOutZ * jag0
                val ox1 = cos(a1) * rOutX * jag1; val oz1 = sin(a1) * rOutZ * jag1
                val u0 = c.toFloat() / segs; val u1 = (c + 1).toFloat() / segs
                // Upper brim
                acc.quad(ix0, 0.165f, iz0, u0, 0f, ox0, 0.165f + drop0, oz0, u0, 1f, ox1, 0.165f + drop1, oz1, u1, 1f, ix1, 0.165f, iz1, u1, 0f, 0f, 1f, 0f)
                // Underside brim
                acc.quad(ix1, 0.156f, iz1, u1, 0f, ox1, 0.156f + drop1, oz1, u1, 1f, ox0, 0.156f + drop0, oz0, u0, 1f, ix0, 0.156f, iz0, u0, 0f, 0f, -1f, 0f)
            }
            return acc.toArray()
        }

        private fun buildLooterCapData(): FloatArray {
            val acc = VertexAcc(640 * 8)
            // Snug padded ear-flap brigand coif + rolled front brow seam
            appendLoft(
                acc,
                listOf(
                    Ring(0.068f, 0.096f, 0.106f, oz = -0.012f),
                    Ring(0.145f, 0.104f, 0.114f, oz = -0.008f),
                    Ring(0.212f, 0.098f, 0.108f, oz = -0.004f),
                    Ring(0.256f, 0.056f, 0.064f, oz = -0.004f)
                ),
                segs = 20
            )
            // Left & right hanging leather ear flaps
            val flap = listOf(
                Ring(-0.025f, 0.016f, 0.044f),
                Ring(0.030f, 0.022f, 0.054f),
                Ring(0.088f, 0.024f, 0.058f)
            )
            appendLoft(acc, flap, segs = 10, offsetX = -0.092f, offsetY = 0.050f, offsetZ = -0.010f)
            appendLoft(acc, flap, segs = 10, offsetX = 0.092f, offsetY = 0.050f, offsetZ = -0.010f)
            return acc.toArray()
        }

        private fun buildArmetVisorData(): FloatArray {
            val acc = VertexAcc(960 * 8)
            // Gothic closed armet skull + neck gorget
            appendLoft(
                acc,
                listOf(
                    Ring(-0.025f, 0.116f, 0.128f),
                    Ring(0.065f, 0.114f, 0.130f),
                    Ring(0.155f, 0.112f, 0.132f),
                    Ring(0.228f, 0.098f, 0.112f),
                    Ring(0.282f, 0.048f, 0.056f)
                ),
                segs = 22
            )
            // Pointed fluted forward bellows visor wedge (+Z prow)
            val vx = 0.098f
            val vyTop = 0.195f; val vyMid = 0.130f; val vyBot = 0.045f
            val vzBase = 0.095f; val vzProw = 0.172f
            // Upper visor brow plates
            acc.vert(-vx, vyMid, vzBase, -0.7f, 0.4f, 0.6f, 0f, 0f)
            acc.vert(0f, vyMid, vzProw, -0.4f, 0.4f, 0.8f, 0.5f, 0f)
            acc.vert(0f, vyTop, vzBase + 0.015f, -0.3f, 0.7f, 0.6f, 0.5f, 1f)

            acc.vert(0f, vyMid, vzProw, 0.4f, 0.4f, 0.8f, 0.5f, 0f)
            acc.vert(vx, vyMid, vzBase, 0.7f, 0.4f, 0.6f, 1f, 0f)
            acc.vert(0f, vyTop, vzBase + 0.015f, 0.3f, 0.7f, 0.6f, 0.5f, 1f)

            // Lower chin/bevor plates
            acc.vert(-vx * 0.9f, vyBot, vzBase - 0.01f, -0.7f, -0.4f, 0.6f, 0f, 1f)
            acc.vert(0f, vyMid, vzProw, -0.4f, -0.4f, 0.8f, 0.5f, 0f)
            acc.vert(-vx, vyMid, vzBase, -0.7f, -0.2f, 0.6f, 0f, 0f)

            acc.vert(vx * 0.9f, vyBot, vzBase - 0.01f, 0.7f, -0.4f, 0.6f, 1f, 1f)
            acc.vert(vx, vyMid, vzBase, 0.7f, -0.2f, 0.6f, 1f, 0f)
            acc.vert(0f, vyMid, vzProw, 0.4f, -0.4f, 0.8f, 0.5f, 0f)

            acc.vert(-vx * 0.9f, vyBot, vzBase - 0.01f, -0.4f, -0.6f, 0.7f, 0f, 1f)
            acc.vert(vx * 0.9f, vyBot, vzBase - 0.01f, 0.4f, -0.6f, 0.7f, 1f, 1f)
            acc.vert(0f, vyMid, vzProw, 0f, -0.5f, 0.85f, 0.5f, 0f)
            return acc.toArray()
        }

        private fun buildCrownGreathelmData(): FloatArray {
            val acc = VertexAcc(960 * 8)
            // Massive fluted greathelm cylinder with crown collar + gorget
            appendLoft(
                acc,
                listOf(
                    Ring(-0.025f, 0.132f, 0.146f),
                    Ring(0.115f, 0.126f, 0.138f),
                    Ring(0.245f, 0.120f, 0.132f),
                    Ring(0.295f, 0.138f, 0.152f),
                    Ring(0.360f, 0.138f, 0.152f),
                    Ring(0.388f, 0.088f, 0.098f)
                ),
                segs = 24
            )
            // 6 vertical iron crown spikes rising from upper helm rim (Corvus turnaround)
            val spikeCount = 6
            for (i in 0 until spikeCount) {
                val a = (i.toFloat() / spikeCount) * 2f * PI.toFloat()
                val ca = cos(a); val sa = sin(a)
                val rx = ca * 0.132f; val rz = sa * 0.144f
                val px = -sa * 0.022f; val pz = ca * 0.022f
                val yBase = 0.345f
                val yTip = if (abs(sa) > 0.7f && sa > 0f) 0.475f else 0.445f
                acc.vert(rx + px, yBase, rz + pz, ca, 0.2f, sa, 0f, 0f)
                acc.vert(rx - px, yBase, rz - pz, ca, 0.2f, sa, 1f, 0f)
                acc.vert(rx * 1.06f, yTip, rz * 1.06f, ca, 0.4f, sa, 0.5f, 1f)

                acc.vert(rx - px, yBase, rz - pz, -ca, 0.2f, -sa, 0f, 0f)
                acc.vert(rx + px, yBase, rz + pz, -ca, 0.2f, -sa, 1f, 0f)
                acc.vert(rx * 1.06f, yTip, rz * 1.06f, -ca, 0.4f, -sa, 0.5f, 1f)
            }
            return acc.toArray()
        }

        private fun buildMiterGreathelmData(): FloatArray {
            val acc = VertexAcc(800 * 8)
            // Iron face-mask visor base + flaring tall bishop's miter crown
            appendLoft(
                acc,
                listOf(
                    Ring(-0.025f, 0.112f, 0.124f),
                    Ring(0.110f, 0.114f, 0.126f),
                    Ring(0.195f, 0.124f, 0.136f),
                    Ring(0.285f, 0.142f, 0.116f),
                    Ring(0.390f, 0.104f, 0.072f),
                    Ring(0.475f, 0.024f, 0.018f)
                ),
                segs = 22
            )
            return acc.toArray()
        }

        private fun buildMiterCrestData(): FloatArray {
            val acc = VertexAcc(400 * 8)
            // 7 radiating gold halo spikes around upper bishop miter + vertical nasal ridge trim
            val spikes = 7
            for (i in 0 until spikes) {
                val frac = (i.toFloat() / (spikes - 1)) * 2f - 1f // -1..1 across X arch
                val a = frac * 1.12f
                val dx = sin(a); val dy = cos(a)
                val bx = dx * 0.118f
                val by = 0.295f + dy * 0.155f
                val tx = dx * 0.205f
                val ty = 0.295f + dy * 0.265f
                val h = 0.016f
                // Front & back faces of flat halo spire
                acc.vert(bx - dy * h, by + dx * h, 0.018f, 0f, 0f, 1f, 0f, 0f)
                acc.vert(bx + dy * h, by - dx * h, 0.018f, 0f, 0f, 1f, 1f, 0f)
                acc.vert(tx, ty, 0f, 0f, 0f, 1f, 0.5f, 1f)

                acc.vert(bx + dy * h, by - dx * h, -0.018f, 0f, 0f, -1f, 0f, 0f)
                acc.vert(bx - dy * h, by + dx * h, -0.018f, 0f, 0f, -1f, 1f, 0f)
                acc.vert(tx, ty, 0f, 0f, 0f, -1f, 0.5f, 1f)
            }
            return acc.toArray()
        }

        private fun buildInquisitorStoleData(): FloatArray {
            val acc = VertexAcc(96 * 8)
            // Twin liturgical front stoles & back liturgical stole hanging down chest/cuirass
            val w = 0.036f; val yTop = 0.495f; val yBot = -0.340f
            val zF = 0.206f; val zB = -0.195f
            for (sx in floatArrayOf(-0.092f, 0.092f)) {
                acc.quad(sx - w, yBot, zF, 0f, 1f, sx + w, yBot, zF, 1f, 1f, sx + w, yTop, zF - 0.025f, 1f, 0f, sx - w, yTop, zF - 0.025f, 0f, 0f, 0f, 0.1f, 1f)
                acc.quad(sx + w, yBot, zF - 0.012f, 1f, 1f, sx - w, yBot, zF - 0.012f, 0f, 1f, sx - w, yTop, zF - 0.037f, 0f, 0f, sx + w, yTop, zF - 0.037f, 1f, 0f, 0f, 0f, -1f)
            }
            acc.quad(0.05f, yBot - 0.04f, zB, 1f, 1f, -0.05f, yBot - 0.04f, zB, 0f, 1f, -0.04f, yTop, zB + 0.02f, 0f, 0f, 0.04f, yTop, zB + 0.02f, 1f, 0f, 0f, 0f, -1f)
            return acc.toArray()
        }

        private fun buildLoftData(rings: List<Ring>, segs: Int, capBottom: Boolean = true, capTop: Boolean = true): FloatArray {
            val rows = rings.size
            val acc = VertexAcc((rows * segs * 6 + segs * 6) * 8)
            appendLoft(acc, rings, segs, capBottom, capTop)
            return acc.toArray()
        }

        private fun appendLoft(
            acc: VertexAcc,
            rings: List<Ring>,
            segs: Int,
            capBottom: Boolean = true,
            capTop: Boolean = true,
            offsetX: Float = 0f,
            offsetY: Float = 0f,
            offsetZ: Float = 0f,
            rotX90: Boolean = false
        ) {
            val rows = rings.size
            val px = Array(rows) { FloatArray(segs) }
            val py = Array(rows) { FloatArray(segs) }
            val pz = Array(rows) { FloatArray(segs) }
            for (r in 0 until rows) {
                val ring = rings[r]
                for (c in 0 until segs) {
                    val a = (c.toFloat() / segs) * 2f * PI.toFloat()
                    val lx = ring.ox + cos(a) * ring.rx
                    val ly = ring.y
                    val lz = ring.oz + sin(a) * ring.rz
                    if (rotX90) {
                        px[r][c] = lx + offsetX
                        py[r][c] = -lz + offsetY
                        pz[r][c] = ly + offsetZ
                    } else {
                        px[r][c] = lx + offsetX
                        py[r][c] = ly + offsetY
                        pz[r][c] = lz + offsetZ
                    }
                }
            }
            for (r in 0 until rows - 1) {
                val v0 = 1f - r.toFloat() / (rows - 1); val v1 = 1f - (r + 1).toFloat() / (rows - 1)
                for (c in 0 until segs) {
                    val cn = (c + 1) % segs
                    val u0 = c.toFloat() / segs; val u1 = (c + 1).toFloat() / segs
                    val a0 = (c.toFloat() / segs) * 2f * PI.toFloat()
                    val a1 = ((c + 1).toFloat() / segs) * 2f * PI.toFloat()
                    val ring0 = rings[r]
                    val ring1 = rings[r + 1]
                    val dx = (ring0.ox + cos(a1) * ring0.rx) - (ring0.ox + cos(a0) * ring0.rx)
                    val dz = (ring0.oz + sin(a1) * ring0.rz) - (ring0.oz + sin(a0) * ring0.rz)
                    val ux = (ring1.ox + cos(a0) * ring1.rx) - (ring0.ox + cos(a0) * ring0.rx)
                    val uy = ring1.y - ring0.y
                    val uz = (ring1.oz + sin(a0) * ring1.rz) - (ring0.oz + sin(a0) * ring0.rz)
                    var nx = uy * dz
                    var ny = uz * dx - ux * dz
                    var nz = -uy * dx
                    val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                    nx /= len; ny /= len; nz /= len
                    if (rotX90) {
                        val rnx = nx; val rny = -nz; val rnz = ny
                        nx = rnx; ny = rny; nz = rnz
                    }
                    acc.quad(
                        px[r][c], py[r][c], pz[r][c], u0, v0,
                        px[r + 1][c], py[r + 1][c], pz[r + 1][c], u0, v1,
                        px[r + 1][cn], py[r + 1][cn], pz[r + 1][cn], u1, v1,
                        px[r][cn], py[r][cn], pz[r][cn], u1, v0,
                        nx, ny, nz
                    )
                }
            }
            if (capBottom) {
                val r0 = rings.first()
                val cx = r0.ox + offsetX
                val cy = (if (rotX90) -r0.oz else r0.y) + offsetY
                val cz = (if (rotX90) r0.y else r0.oz) + offsetZ
                val cnx = 0f
                val cny = if (rotX90) 0f else -1f
                val cnz = if (rotX90) -1f else 0f
                for (c in 0 until segs) {
                    val cn = (c + 1) % segs
                    acc.vert(cx, cy, cz, cnx, cny, cnz, 0.5f, 0.5f)
                    acc.vert(px[0][c], py[0][c], pz[0][c], cnx, cny, cnz, 0.5f, 0.5f)
                    acc.vert(px[0][cn], py[0][cn], pz[0][cn], cnx, cny, cnz, 0.5f, 0.5f)
                }
            }
            if (capTop) {
                val last = rows - 1; val rt = rings[last]
                val cx = rt.ox + offsetX
                val cy = (if (rotX90) -rt.oz else rt.y) + offsetY
                val cz = (if (rotX90) rt.y else rt.oz) + offsetZ
                val cnx = 0f
                val cny = if (rotX90) 0f else 1f
                val cnz = if (rotX90) 1f else 0f
                for (c in 0 until segs) {
                    val cn = (c + 1) % segs
                    acc.vert(cx, cy, cz, cnx, cny, cnz, 0.5f, 0.5f)
                    acc.vert(px[last][cn], py[last][cn], pz[last][cn], cnx, cny, cnz, 0.5f, 0.5f)
                    acc.vert(px[last][c], py[last][c], pz[last][c], cnx, cny, cnz, 0.5f, 0.5f)
                }
            }
        }

        private fun buildApronData(): FloatArray {
            // Sculpted leather butcher/gravekeeper apron with upper chest bib + ragged lower hem
            val acc = VertexAcc(96 * 8)
            val zF = 0.194f; val th = 0.020f
            // Upper chest bib
            val bibTop = 0.44f; val bibBot = 0.04f; val bibW = 0.145f
            acc.quad(-bibW * 0.85f, bibTop, zF - 0.008f, 0f, 0f, -bibW, bibBot, zF, 0f, 0.4f, bibW, bibBot, zF, 1f, 0.4f, bibW * 0.85f, bibTop, zF - 0.008f, 1f, 0f, 0f, 0.1f, 1f)
            acc.quad(bibW * 0.85f, bibTop, zF - 0.008f - th, 1f, 0f, bibW, bibBot, zF - th, 1f, 0.4f, -bibW, bibBot, zF - th, 0f, 0.4f, -bibW * 0.85f, bibTop, zF - 0.008f - th, 0f, 0f, 0f, 0f, -1f)
            // Segmented jagged lower apron skirt
            val cols = 6
            val hwTop = 0.175f; val hwBot = 0.228f
            val yTop = 0.05f; val yBotBase = -0.58f
            for (c in 0 until cols) {
                val u0 = c.toFloat() / cols; val u1 = (c + 1).toFloat() / cols
                val x0t = (u0 * 2f - 1f) * hwTop; val x1t = (u1 * 2f - 1f) * hwTop
                val x0b = (u0 * 2f - 1f) * hwBot; val x1b = (u1 * 2f - 1f) * hwBot
                val jag0 = if (c % 2 == 1) -0.055f else 0.015f
                val jag1 = if ((c + 1) % 2 == 1) -0.055f else 0.015f
                acc.quad(x0t, yTop, zF, u0, 0.4f, x0b, yBotBase + jag0, zF + 0.032f, u0, 1f, x1b, yBotBase + jag1, zF + 0.032f, u1, 1f, x1t, yTop, zF, u1, 0.4f, 0f, 0f, 1f)
                acc.quad(x1t, yTop, zF - th, u1, 0.4f, x1b, yBotBase + jag1, zF + 0.032f - th, u1, 1f, x0b, yBotBase + jag0, zF + 0.032f - th, u0, 1f, x0t, yTop, zF - th, u0, 0.4f, 0f, 0f, -1f)
            }
            return acc.toArray()
        }

        private fun buildHelmCrestData(): FloatArray {
            // Arching swept horsehair plume crest running front-to-back along +Z / -Z
            val acc = VertexAcc(96 * 8)
            val segs = 14
            val hw = 0.028f
            for (i in 0 until segs) {
                val t0 = i.toFloat() / segs; val t1 = (i + 1).toFloat() / segs
                val z0 = 0.12f - t0 * 0.48f; val z1 = 0.12f - t1 * 0.48f
                val yBase0 = 0.28f - t0 * t0 * 0.12f
                val yBase1 = 0.28f - t1 * t1 * 0.12f
                val h0 = 0.07f + sin(t0 * PI.toFloat()) * 0.19f
                val h1 = 0.07f + sin(t1 * PI.toFloat()) * 0.19f
                acc.quad(-hw, yBase0, z0, t0, 0f, -hw * 0.38f, yBase0 + h0, z0, t0, 1f, -hw * 0.38f, yBase1 + h1, z1, t1, 1f, -hw, yBase1, z1, t1, 0f, -1f, 0.12f, 0f)
                acc.quad(hw, yBase1, z1, t1, 0f, hw * 0.38f, yBase1 + h1, z1, t1, 1f, hw * 0.38f, yBase0 + h0, z0, t0, 1f, hw, yBase0, z0, t0, 0f, 1f, 0.12f, 0f)
                acc.quad(-hw * 0.38f, yBase0 + h0, z0, 0f, t0, hw * 0.38f, yBase0 + h0, z0, 1f, t0, hw * 0.38f, yBase1 + h1, z1, 1f, t1, -hw * 0.38f, yBase1 + h1, z1, 0f, t1, 0f, 1f, 0f)
            }
            return acc.toArray()
        }

        private fun buildClubHeadData(): FloatArray {
            val acc = VertexAcc(640 * 8)
            // Tapered wooden war club with two raised forged iron bands + radial studs
            appendLoft(
                acc,
                listOf(
                    Ring(-0.05f, 0.028f, 0.028f),
                    Ring(0.08f, 0.048f, 0.048f),
                    Ring(0.16f, 0.068f, 0.068f),
                    Ring(0.28f, 0.076f, 0.076f),
                    Ring(0.39f, 0.068f, 0.068f),
                    Ring(0.47f, 0.046f, 0.046f),
                    Ring(0.51f, 0.022f, 0.022f)
                ),
                segs = 18
            )
            // Two iron reinforcement collars
            for (cy in floatArrayOf(0.18f, 0.36f)) {
                appendLoft(acc, listOf(Ring(cy - 0.022f, 0.080f, 0.080f), Ring(cy + 0.022f, 0.080f, 0.080f)), segs = 16)
            }
            // Radial iron studs
            for (ringY in floatArrayOf(0.18f, 0.27f, 0.36f, 0.44f)) {
                for (i in 0 until 6) {
                    val a = (i.toFloat() / 6f) * 2f * PI.toFloat() + ringY * 4f
                    val ca = cos(a); val sa = sin(a)
                    val bx = ca * 0.070f; val bz = sa * 0.070f
                    val tx = ca * 0.118f; val tz = sa * 0.118f
                    val px = -sa * 0.014f; val pz = ca * 0.014f
                    acc.vert(bx + px, ringY, bz + pz, ca, 0.3f, sa, 0f, 0f)
                    acc.vert(bx, ringY + 0.014f, bz, ca, 0.5f, sa, 1f, 0f)
                    acc.vert(tx, ringY, tz, ca, 0f, sa, 0.5f, 1f)
                    acc.vert(bx - px, ringY, bz - pz, ca, -0.3f, sa, 0f, 0f)
                    acc.vert(bx, ringY - 0.014f, bz, ca, -0.5f, sa, 1f, 0f)
                    acc.vert(tx, ringY, tz, ca, 0f, sa, 0.5f, 1f)
                }
            }
            return acc.toArray()
        }

        private fun buildMorningstarData(): FloatArray {
            val acc = VertexAcc(480 * 8)
            val r = 0.112f
            val segs = 16; val rings = 7
            for (ri in 0 until rings) {
                val p0 = -PI.toFloat() * 0.5f + PI.toFloat() * (ri.toFloat() / rings)
                val p1 = -PI.toFloat() * 0.5f + PI.toFloat() * ((ri + 1).toFloat() / rings)
                for (si in 0 until segs) {
                    val a0 = 2f * PI.toFloat() * (si.toFloat() / segs)
                    val a1 = 2f * PI.toFloat() * ((si + 1).toFloat() / segs)
                    val x00 = cos(p0) * cos(a0) * r; val y00 = sin(p0) * r; val z00 = cos(p0) * sin(a0) * r
                    val x01 = cos(p0) * cos(a1) * r; val y01 = sin(p0) * r; val z01 = cos(p0) * sin(a1) * r
                    val x11 = cos(p1) * cos(a1) * r; val y11 = sin(p1) * r; val z11 = cos(p1) * sin(a1) * r
                    val x10 = cos(p1) * cos(a0) * r; val y10 = sin(p1) * r; val z10 = cos(p1) * sin(a0) * r
                    acc.quad(x00, y00, z00, 0f, 0f, x10, y10, z10, 0f, 1f, x11, y11, z11, 1f, 1f, x01, y01, z01, 1f, 0f, x00 / r, y00 / r, z00 / r)
                }
            }
            fun spike(dx: Float, dy: Float, dz: Float) {
                val hasXY = abs(dx) + abs(dy) > 1e-4f
                val bx = if (hasXY) dy else 1f; val by = if (hasXY) -dx else 0f; val bz = 0f
                val bl = sqrt(bx * bx + by * by + bz * bz).coerceAtLeast(0.01f)
                val ux = (bx / bl) * 0.026f; val uy = (by / bl) * 0.026f; val uz = (bz / bl) * 0.026f
                val vx = (dy * uz - dz * uy) * 40f * 0.026f; val vy = (dz * ux - dx * uz) * 40f * 0.026f; val vz = (dx * uy - dy * ux) * 40f * 0.026f
                val tx = dx * 0.235f; val ty = dy * 0.235f; val tz = dz * 0.235f
                val cx = dx * 0.088f; val cy = dy * 0.088f; val cz = dz * 0.088f
                val pts = arrayOf(
                    floatArrayOf(cx + ux, cy + uy, cz + uz),
                    floatArrayOf(cx + vx, cy + vy, cz + vz),
                    floatArrayOf(cx - ux, cy - uy, cz - uz),
                    floatArrayOf(cx - vx, cy - vy, cz - vz)
                )
                for (i in 0..3) {
                    val p = pts[i]; val q = pts[(i + 1) % 4]
                    acc.vert(p[0], p[1], p[2], dx, dy, dz, 0f, 0f)
                    acc.vert(q[0], q[1], q[2], dx, dy, dz, 1f, 0f)
                    acc.vert(tx, ty, tz, dx, dy, dz, 0.5f, 1f)
                }
            }
            spike(1f, 0f, 0f); spike(-1f, 0f, 0f); spike(0f, 1f, 0f); spike(0f, -1f, 0f)
            spike(0f, 0f, 1f); spike(0.7f, 0.7f, 0f); spike(-0.7f, 0.7f, 0f)
            spike(0.7f, -0.7f, 0f); spike(-0.7f, -0.7f, 0f); spike(0.7f, 0f, 0.7f)
            return acc.toArray()
        }

        private fun buildSpearHeadData(): FloatArray {
            val acc = VertexAcc(72 * 8)
            fun tri(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float, nx: Float, ny: Float, nz: Float) {
                acc.vert(ax, ay, az, nx, ny, nz, 0.5f, 0f)
                acc.vert(cx, cy, cz, nx, ny, nz, 0.5f, 1f)
                acc.vert(bx, by, bz, nx, ny, nz, 1f, 0f)
            }
            // Socket ferrule collar at base
            appendLoft(acc, listOf(Ring(-0.06f, 0.030f, 0.030f), Ring(0.02f, 0.026f, 0.026f)), segs = 10, rotX90 = true)
            val hw = 0.062f; val ht = 0.022f; val midZ = 0.14f; val tipZ = 0.48f
            tri(0f, ht, 0f, hw, 0f, midZ, 0f, ht, midZ, 0.35f, 0.9f, -0.2f)
            tri(0f, ht, 0f, 0f, ht, midZ, -hw, 0f, midZ, -0.35f, 0.9f, -0.2f)
            tri(0f, -ht, 0f, 0f, -ht, midZ, hw, 0f, midZ, 0.35f, -0.9f, -0.2f)
            tri(0f, -ht, 0f, -hw, 0f, midZ, 0f, -ht, midZ, -0.35f, -0.9f, -0.2f)
            tri(0f, ht, midZ, hw, 0f, midZ, 0f, 0f, tipZ, 0.5f, 0.8f, 0.35f)
            tri(-hw, 0f, midZ, 0f, ht, midZ, 0f, 0f, tipZ, -0.5f, 0.8f, 0.35f)
            tri(hw, 0f, midZ, 0f, -ht, midZ, 0f, 0f, tipZ, 0.5f, -0.8f, 0.35f)
            tri(0f, -ht, midZ, -hw, 0f, midZ, 0f, 0f, tipZ, -0.5f, -0.8f, 0.35f)
            return acc.toArray()
        }

        private fun buildExecutionerAxeData(): FloatArray {
            // Double-bearded heavy cleaver axe blade with flared top & bottom horns + forged haft socket
            val cols = 16
            val acc = VertexAcc((cols * 28 + 120) * 8)
            appendLoft(
                acc,
                listOf(Ring(-0.07f, 0.044f, 0.046f), Ring(0.11f, 0.044f, 0.046f)),
                segs = 12,
                rotX90 = true
            )
            for (i in 0 until cols) {
                val t0 = i.toFloat() / cols; val t1 = (i + 1).toFloat() / cols
                val z0 = -0.26f + t0 * 0.64f; val z1 = -0.26f + t1 * 0.64f
                val beard0 = abs(t0 - 0.5f) * 2f
                val beard1 = abs(t1 - 0.5f) * 2f
                val r0 = 0.28f + sin(t0 * PI.toFloat()) * 0.24f + beard0 * beard0 * 0.08f
                val r1 = 0.28f + sin(t1 * PI.toFloat()) * 0.24f + beard1 * beard1 * 0.08f
                val inX0 = 0.028f + (1f - beard0) * 0.03f
                val inX1 = 0.028f + (1f - beard1) * 0.03f
                val sp = 0.046f; val ed = 0.008f
                acc.quad(inX0, sp, z0, 0.35f, t0, inX1, sp, z1, 0.35f, t1, r1, ed, z1, 1f, t1, r0, ed, z0, 1f, t0, 0f, 1f, 0f)
                acc.quad(r0, -ed, z0, 1f, t0, r1, -ed, z1, 1f, t1, inX1, -sp, z1, 0.35f, t1, inX0, -sp, z0, 0.35f, t0, 0f, -1f, 0f)
                acc.quad(r0, ed, z0, 0.9f, t0, r1, ed, z1, 0.9f, t1, r1, -ed, z1, 1f, t1, r0, -ed, z0, 1f, t0, 1f, 0f, 0f)
            }
            // Rear counter-hook lug (-X)
            acc.vert(-0.04f, 0.024f, 0.08f, -0.5f, 0.5f, 0.2f, 0f, 0f)
            acc.vert(-0.04f, -0.024f, 0.08f, -0.5f, -0.5f, 0.2f, 1f, 0f)
            acc.vert(-0.14f, 0f, 0.01f, -0.9f, 0f, -0.2f, 0.5f, 1f)
            return acc.toArray()
        }

        private fun buildWarhammerHeadData(): FloatArray {
            val acc = VertexAcc(720 * 8)
            // Forged octagonal socket collar around the +Z haft
            appendLoft(
                acc,
                listOf(
                    Ring(-0.098f, 0.076f, 0.080f),
                    Ring(-0.058f, 0.094f, 0.096f),
                    Ring(0.058f, 0.094f, 0.096f),
                    Ring(0.098f, 0.076f, 0.080f)
                ),
                segs = 12,
                rotX90 = true
            )
            // Colossal beveled octagonal rune-poll along +X
            val pollSegs = 8
            val px = floatArrayOf(0.055f, 0.155f, 0.295f, 0.330f, 0.375f)
            val prY = floatArrayOf(0.072f, 0.084f, 0.098f, 0.122f, 0.104f)
            val prZ = floatArrayOf(0.078f, 0.090f, 0.104f, 0.128f, 0.110f)
            for (r in 0 until px.size - 1) {
                val u0 = r.toFloat() / (px.size - 1)
                val u1 = (r + 1).toFloat() / (px.size - 1)
                for (c in 0 until pollSegs) {
                    val a0 = (c.toFloat() / pollSegs) * 2f * PI.toFloat() + PI.toFloat() / pollSegs
                    val a1 = ((c + 1).toFloat() / pollSegs) * 2f * PI.toFloat() + PI.toFloat() / pollSegs
                    val aMid = (a0 + a1) * 0.5f
                    val c0 = cos(a0); val s0 = sin(a0)
                    val c1 = cos(a1); val s1 = sin(a1)
                    acc.quad(
                        px[r], c0 * prY[r], s0 * prZ[r], u0, c.toFloat() / pollSegs,
                        px[r], c1 * prY[r], s1 * prZ[r], u0, (c + 1).toFloat() / pollSegs,
                        px[r + 1], c1 * prY[r + 1], s1 * prZ[r + 1], u1, (c + 1).toFloat() / pollSegs,
                        px[r + 1], c0 * prY[r + 1], s0 * prZ[r + 1], u1, c.toFloat() / pollSegs,
                        0.12f, cos(aMid), sin(aMid)
                    )
                }
            }
            val faceX = px.last(); val faceRy = prY.last(); val faceRz = prZ.last()
            for (c in 0 until pollSegs) {
                val a0 = (c.toFloat() / pollSegs) * 2f * PI.toFloat() + PI.toFloat() / pollSegs
                val a1 = ((c + 1).toFloat() / pollSegs) * 2f * PI.toFloat() + PI.toFloat() / pollSegs
                acc.vert(faceX, 0f, 0f, 1f, 0f, 0f, 0.5f, 0.5f)
                acc.vert(faceX, cos(a0) * faceRy, sin(a0) * faceRz, 1f, 0f, 0f, 0.5f + cos(a0) * 0.4f, 0.5f + sin(a0) * 0.4f)
                acc.vert(faceX, cos(a1) * faceRy, sin(a1) * faceRz, 1f, 0f, 0f, 0.5f + cos(a1) * 0.4f, 0.5f + sin(a1) * 0.4f)
            }
            // Curved rear armor-piercing crow's-beak (-X curving toward -Z/+X hook)
            acc.vert(-0.08f, 0.068f, 0.058f, -0.4f, 0.8f, 0.3f, 0f, 0f)
            acc.vert(-0.08f, 0.068f, -0.058f, -0.4f, 0.8f, -0.3f, 1f, 0f)
            acc.vert(-0.39f, 0f, -0.06f, -0.8f, 0.5f, 0f, 0.5f, 1f)
            acc.vert(-0.08f, -0.068f, -0.058f, -0.4f, -0.8f, -0.3f, 0f, 0f)
            acc.vert(-0.08f, -0.068f, 0.058f, -0.4f, -0.8f, 0.3f, 1f, 0f)
            acc.vert(-0.39f, 0f, -0.06f, -0.8f, -0.5f, 0f, 0.5f, 1f)
            // Top spear finial (+Z)
            acc.vert(0.055f, 0f, 0.09f, 0.8f, 0f, 0.5f, 0f, 0f)
            acc.vert(0f, 0.055f, 0.09f, 0f, 0.8f, 0.5f, 1f, 0f)
            acc.vert(0f, 0f, 0.42f, 0.4f, 0.4f, 0.8f, 0.5f, 1f)
            acc.vert(-0.055f, 0f, 0.09f, -0.8f, 0f, 0.5f, 0f, 0f)
            acc.vert(0f, -0.055f, 0.09f, 0f, -0.8f, 0.5f, 1f, 0f)
            acc.vert(0f, 0f, 0.42f, -0.4f, -0.4f, 0.8f, 0.5f, 1f)
            return acc.toArray()
        }

        private fun buildCrossbowProdData(): FloatArray {
            // Swept steel bow prod spanning +-X at Z=+0.28 + front iron reloading stirrup + string lines
            val acc = VertexAcc(160 * 8)
            val segs = 10
            val hw = 0.018f
            for (i in 0 until segs) {
                val f0 = (i.toFloat() / segs) * 2f - 1f
                val f1 = ((i + 1).toFloat() / segs) * 2f - 1f
                val x0 = f0 * 0.36f; val x1 = f1 * 0.36f
                val z0 = -f0 * f0 * 0.15f; val z1 = -f1 * f1 * 0.15f
                acc.quad(x0, -hw, z0, 0f, 0f, x1, -hw, z1, 1f, 0f, x1, hw, z1, 1f, 1f, x0, hw, z0, 0f, 1f, 0f, 0f, 1f)
                acc.quad(x0, hw, z0 - 0.02f, 0f, 0f, x1, hw, z1 - 0.02f, 1f, 0f, x1, -hw, z1 - 0.02f, 1f, 1f, x0, -hw, z0 - 0.02f, 0f, 1f, 0f, 0f, -1f)
                acc.quad(x0, hw, z0, 0f, 0f, x1, hw, z1, 1f, 0f, x1, hw, z1 - 0.02f, 1f, 1f, x0, hw, z0 - 0.02f, 0f, 1f, 0f, 1f, 0f)
            }
            // Front oval foot stirrup (+Z)
            val stZ0 = 0.01f; val stZ1 = 0.12f; val stW = 0.065f; val stR = 0.010f
            acc.quad(-stW, -stR, stZ0, 0f, 0f, -stW, stR, stZ0, 1f, 0f, -stW, stR, stZ1, 1f, 1f, -stW, -stR, stZ1, 0f, 1f, -1f, 0f, 0f)
            acc.quad(stW, stR, stZ0, 0f, 0f, stW, -stR, stZ0, 1f, 0f, stW, -stR, stZ1, 1f, 1f, stW, stR, stZ1, 0f, 1f, 1f, 0f, 0f)
            acc.quad(-stW, -stR, stZ1, 0f, 0f, stW, -stR, stZ1, 1f, 0f, stW, stR, stZ1, 1f, 1f, -stW, stR, stZ1, 0f, 1f, 0f, 0f, 1f)
            return acc.toArray()
        }
    }
}
