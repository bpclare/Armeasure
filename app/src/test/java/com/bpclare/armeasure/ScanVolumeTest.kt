// Shape first, detail up close (Bryan, Nov 29: "Scan and get the shape then zoom in for details?").
package com.bpclare.armeasure

import com.bpclare.armeasure.scan.DepthFrame
import com.bpclare.armeasure.scan.Mesh
import com.bpclare.armeasure.scan.ScanVolume
import com.bpclare.armeasure.scan.projectAll
import com.bpclare.armeasure.scan.wireLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

class ScanVolumeTest {
    private val w = 160; private val h = 120; private val f = 120f

    /** Depth of the wall z = wallZ seen from a camera at (x, 0, camZ) looking down -Z. */
    private fun wall(camZ: Float, wallZ: Float): DepthFrame {
        val d = ((camZ - wallZ) * 1000).toInt().toShort()
        return DepthFrame(w, h, ShortArray(w * h) { d }, null, f, f, w / 2f, h / 2f)
    }

    private fun pose(x: Float, z: Float) = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, x, 0f, z, 1f)

    private fun longestEdge(m: Mesh, k: Int): Double {
        val t = m.triangles
        fun d(a: Int, b: Int) = sqrt((0 until 3).sumOf { j -> (m.positions[3 * a + j] - m.positions[3 * b + j]).toDouble().let { it * it } })
        return maxOf(d(t[3 * k], t[3 * k + 1]), d(t[3 * k + 1], t[3 * k + 2]), d(t[3 * k + 2], t[3 * k]))
    }

    private fun center(m: Mesh, k: Int, j: Int) = (0 until 3).sumOf { e -> m.positions[3 * m.triangles[3 * k + e] + j].toDouble() } / 3

    @Test fun fromFarAwayOnlyTheShape() {
        val v = ScanVolume()
        for (i in 0 until 6) v.integrate(wall(0f, -1.2f), pose(i * 0.02f, 0f))
        val m = v.extract()
        assertTrue(m.triangleCount > 0)
        assertEquals(0, v.fineCoverage().size)
        for (i in 0 until m.vertexCount) assertEquals(-1.2, m.positions[3 * i + 2].toDouble(), 0.016)
        // All coarse: no triangle is fine-sized.
        assertTrue((0 until m.triangleCount).all { longestEdge(m, it) > 0.012 })
    }

    @Test fun comingCloseAddsDetailThereOnly() {
        val v = ScanVolume()
        for (i in 0 until 6) v.integrate(wall(0f, -1.2f), pose(i * 0.02f, 0f))
        // Up close: 0.5 m from the wall, straight ahead.
        for (i in 0 until 8) v.integrate(wall(-0.7f, -1.2f), pose(i * 0.005f, -0.7f))
        val m = v.extract()
        assertTrue(v.fineCoverage().isNotEmpty())
        var fineNear = 0
        for (k in 0 until m.triangleCount) {
            val r = hypot(center(m, k, 0), center(m, k, 1))
            // Near the middle (the close-up's view), only fine triangles; far out, coarse ones.
            if (r < 0.12) { assertTrue("coarse triangle left in the detail at r=$r", longestEdge(m, k) < 0.012); fineNear++ }
        }
        assertTrue(fineNear > 100)
        assertTrue((0 until m.triangleCount).any { hypot(center(m, it, 0), center(m, it, 1)) > 0.5 && longestEdge(m, it) > 0.012 })
        for (i in 0 until m.vertexCount) assertEquals(-1.2, m.positions[3 * i + 2].toDouble(), 0.016)
    }

    @Test fun mergeDropsCoarseUnderFineAndKeepsIndicesValid() {
        // Fine: one small triangle at the origin. Coarse: one triangle there and one 1 m away.
        val fine = Mesh(floatArrayOf(0f, 0f, 0f, 0.005f, 0f, 0f, 0f, 0.005f, 0f), ByteArray(9) { 1 }, intArrayOf(0, 1, 2))
        val coarse = Mesh(
            floatArrayOf(0f, 0f, 0f, 0.015f, 0f, 0f, 0f, 0.015f, 0f, 1f, 0f, 0f, 1.015f, 0f, 0f, 1f, 0.015f, 0f),
            ByteArray(18) { 2 }, intArrayOf(0, 1, 2, 3, 4, 5),
        )
        val m = ScanVolume.merge(coarse, fine, 0.02f)
        assertEquals(2, m.triangleCount)
        assertEquals(6, m.vertexCount)
        assertTrue(m.triangles.all { it in 0 until m.vertexCount })
        assertEquals(1f, m.positions[3 * m.triangles[3]], 1e-6f)
        assertEquals(2.toByte(), m.colors[3 * m.triangles[3]])
    }

    @Test fun theWireframeDrawsEachEdgeOnceAndSkipsWhatIsBehind() {
        // Two triangles sharing an edge: five edges.
        val quad = Mesh(floatArrayOf(0f, 0f, -1f, 1f, 0f, -1f, 1f, 1f, -1f, 0f, 1f, 1f), ByteArray(12), intArrayOf(0, 1, 2, 0, 2, 3))
        val e = ScanVolume.edges(quad)
        assertEquals(10, e.size)
        val view = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        val proj = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, -1f, -1f, 0f, 0f, 0f, 0f)
        val screen = projectAll(quad.positions, view, proj, 100, 100)
        assertTrue(screen[6].isNaN()) // vertex 3 is behind the camera
        val lines = FloatArray(e.size * 2)
        // Edges touching vertex 3 (0-3 and 2-3) are skipped: three remain.
        assertEquals(3, wireLines(screen, e, lines))
        assertTrue(abs(lines[0] - 50f) < 1e-3f)
    }
}
