// Tapping on a scan: the ray from the finger into the model, and the first triangle it hits (Moller-Trumbore).
package com.bpclare.armeasure.scan

import com.bpclare.armeasure.geo.V3

/** A point on a mesh and the triangle it lies on. */
data class Hit(val point: V3, val triangle: Int)

object Picking {
    /** The nearest place the ray from origin along dir meets the mesh, or null. Checks every triangle (fine for a tap). */
    fun ray(mesh: Mesh, origin: V3, dir: V3): Hit? {
        val p = mesh.positions
        val t = mesh.triangles
        var best = Double.MAX_VALUE
        var bestTri = -1
        val ox = origin.x; val oy = origin.y; val oz = origin.z
        val dx = dir.x; val dy = dir.y; val dz = dir.z
        for (k in 0 until mesh.triangleCount) {
            val a = 3 * t[3 * k]; val b = 3 * t[3 * k + 1]; val c = 3 * t[3 * k + 2]
            val e1x = p[b] - p[a].toDouble(); val e1y = p[b + 1] - p[a + 1].toDouble(); val e1z = p[b + 2] - p[a + 2].toDouble()
            val e2x = p[c] - p[a].toDouble(); val e2y = p[c + 1] - p[a + 1].toDouble(); val e2z = p[c + 2] - p[a + 2].toDouble()
            val hx = dy * e2z - dz * e2y; val hy = dz * e2x - dx * e2z; val hz = dx * e2y - dy * e2x
            val det = e1x * hx + e1y * hy + e1z * hz
            if (det > -1e-12 && det < 1e-12) continue
            val inv = 1.0 / det
            val sx = ox - p[a]; val sy = oy - p[a + 1]; val sz = oz - p[a + 2]
            val u = (sx * hx + sy * hy + sz * hz) * inv
            if (u < 0 || u > 1) continue
            val qx = sy * e1z - sz * e1y; val qy = sz * e1x - sx * e1z; val qz = sx * e1y - sy * e1x
            val v = (dx * qx + dy * qy + dz * qz) * inv
            if (v < 0 || u + v > 1) continue
            val dist = (e2x * qx + e2y * qy + e2z * qz) * inv
            if (dist > 1e-9 && dist < best) { best = dist; bestTri = k }
        }
        return if (bestTri < 0) null else Hit(V3(ox + dx * best, oy + dy * best, oz + dz * best), bestTri)
    }
}
