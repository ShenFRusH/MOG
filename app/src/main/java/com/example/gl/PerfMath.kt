package com.example.gl

/** Pure-Kotlin performance math helpers (testable on JVM without GL/Android). */
object PerfMath {
    fun computeP95FromSorted(sorted: FloatArray, count: Int): Float {
        if (count <= 0) return 0f
        val idx = ((count - 1) * 95 / 100).coerceIn(0, count - 1)
        return sorted[idx]
    }

    fun shouldRebuildShadowMap(
        dirty: Boolean,
        heroX: Float,
        heroZ: Float,
        lastShadowX: Float,
        lastShadowZ: Float,
        thresholdMeters: Float
    ): Boolean {
        if (dirty) return true
        val dx = heroX - lastShadowX
        val dz = heroZ - lastShadowZ
        return dx * dx + dz * dz > thresholdMeters * thresholdMeters
    }

    /**
     * Extracts 6 normalized clip-space frustum planes (L, R, B, T, N, F) from a column-major
     * 4x4 view-projection matrix into [outPlanes24] (`a, b, c, d` per plane).
     * Zero allocations.
     */
    fun extractFrustumPlanes(vp: FloatArray, outPlanes24: FloatArray) {
        // Left: row3 + row0
        setPlane(outPlanes24, 0, vp[3] + vp[0], vp[7] + vp[4], vp[11] + vp[8], vp[15] + vp[12])
        // Right: row3 - row0
        setPlane(outPlanes24, 4, vp[3] - vp[0], vp[7] - vp[4], vp[11] - vp[8], vp[15] - vp[12])
        // Bottom: row3 + row1
        setPlane(outPlanes24, 8, vp[3] + vp[1], vp[7] + vp[5], vp[11] + vp[9], vp[15] + vp[13])
        // Top: row3 - row1
        setPlane(outPlanes24, 12, vp[3] - vp[1], vp[7] - vp[5], vp[11] - vp[9], vp[15] - vp[13])
        // Near: row3 + row2
        setPlane(outPlanes24, 16, vp[3] + vp[2], vp[7] + vp[6], vp[11] + vp[10], vp[15] + vp[14])
        // Far: row3 - row2
        setPlane(outPlanes24, 20, vp[3] - vp[2], vp[7] - vp[6], vp[11] - vp[10], vp[15] - vp[14])
    }

    private fun setPlane(out: FloatArray, off: Int, a: Float, b: Float, c: Float, d: Float) {
        val len = kotlin.math.sqrt(a * a + b * b + c * c)
        if (len > 1e-6f) {
            val inv = 1f / len
            out[off] = a * inv
            out[off + 1] = b * inv
            out[off + 2] = c * inv
            out[off + 3] = d * inv
        } else {
            out[off] = 0f; out[off + 1] = 0f; out[off + 2] = 0f; out[off + 3] = 1f
        }
    }

    /** Returns true if a bounding sphere `(x, y, z, radius)` intersects or lies inside [planes24]. */
    fun isSphereInFrustum(planes24: FloatArray, x: Float, y: Float, z: Float, radius: Float): Boolean {
        val negR = -radius
        var off = 0
        while (off < 24) {
            val dist = planes24[off] * x + planes24[off + 1] * y + planes24[off + 2] * z + planes24[off + 3]
            if (dist < negR) return false
            off += 4
        }
        return true
    }
}
