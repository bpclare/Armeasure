// Along the surface on a scan (Bryan, Nov 29): tested on shapes whose true surface distances are known.
package com.bpclare.armeasure

import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.geo.distance
import com.bpclare.armeasure.scan.Hit
import com.bpclare.armeasure.scan.Mesh
import com.bpclare.armeasure.scan.MeshIndex
import com.bpclare.armeasure.scan.Picking
import com.bpclare.armeasure.scan.SurfacePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class SurfacePathTest {
    /** A grid mesh from a function (u, v) -> point, nu x nv quads, two triangles each. */
    private fun grid(nu: Int, nv: Int, f: (Double, Double) -> V3): Mesh {
        val pos = FloatArray((nu + 1) * (nv + 1) * 3)
        for (j in 0..nv) for (i in 0..nu) {
            val p = f(i.toDouble() / nu, j.toDouble() / nv)
            val k = 3 * (j * (nu + 1) + i)
            pos[k] = p.x.toFloat(); pos[k + 1] = p.y.toFloat(); pos[k + 2] = p.z.toFloat()
        }
        val tri = ArrayList<Int>()
        for (j in 0 until nv) for (i in 0 until nu) {
            val a = j * (nu + 1) + i; val b = a + 1; val c = a + nu + 1; val d = c + 1
            tri += listOf(a, b, d, a, d, c)
        }
        return Mesh(pos, ByteArray(pos.size), tri.toIntArray())
    }

    private fun hitAt(mesh: Mesh, from: V3, toward: V3): Hit {
        val d = toward - from
        val l = d.length()
        return Picking.ray(mesh, from, d * (1 / l))!!
    }

    @Test fun overHalfACylinderIsHalfItsCircumference() {
        // A seat back's rounded top: half a cylinder, radius 10 cm, 40 cm wide, 64 x 40 quads.
        val r = 0.10
        val mesh = grid(64, 40) { u, v -> val a = PI * u; V3(r * cos(a), r * sin(a), -0.2 + 0.4 * v) }
        val index = MeshIndex(mesh)
        val a = hitAt(mesh, V3(r, -0.5, 0.0), V3(r, 0.0, 0.0))
        val b = hitAt(mesh, V3(-r, -0.5, 0.0), V3(-r, 0.0, 0.0))
        val along = SurfacePath.length(SurfacePath.between(index, a, b))
        assertEquals(PI * r, along, PI * r * 0.015)
        assertEquals(2 * r, distance(a.point, b.point), 1e-3)
    }

    @Test fun aSlantedLineOverTheCurveMatchesTheUnrolledLength() {
        val r = 0.10
        val mesh = grid(64, 40) { u, v -> val a = PI * u; V3(r * cos(a), r * sin(a), -0.2 + 0.4 * v) }
        val index = MeshIndex(mesh)
        val a = hitAt(mesh, V3(r, -0.5, -0.1), V3(r, 0.0, -0.1))
        val b = hitAt(mesh, V3(-r, -0.5, 0.1), V3(-r, 0.0, 0.1))
        val truth = sqrt((PI * r) * (PI * r) + 0.2 * 0.2)
        assertEquals(truth, SurfacePath.length(SurfacePath.between(index, a, b)), truth * 0.015)
    }

    @Test fun onAFlatPanelAlongTheSurfaceIsStraight() {
        val mesh = grid(30, 30) { u, v -> V3(0.6 * u, 0.0, 0.6 * v) }
        val index = MeshIndex(mesh)
        val a = hitAt(mesh, V3(0.05, 1.0, 0.07), V3(0.05, 0.0, 0.07))
        val b = hitAt(mesh, V3(0.52, 1.0, 0.49), V3(0.52, 0.0, 0.49))
        val straight = distance(a.point, b.point)
        assertEquals(straight, SurfacePath.length(SurfacePath.between(index, a, b)), straight * 0.01)
    }

    @Test fun tapsFindTheNearestSurface() {
        val mesh = grid(4, 4) { u, v -> V3(u, 0.0, v) }
        val hit = Picking.ray(mesh, V3(0.5, 2.0, 0.5), V3(0.0, -1.0, 0.0))
        assertNotNull(hit)
        assertEquals(0.0, hit!!.point.y, 1e-9)
        assertNull(Picking.ray(mesh, V3(0.5, 2.0, 0.5), V3(0.0, 1.0, 0.0)))
        assertNull(Picking.ray(mesh, V3(3.0, 2.0, 3.0), V3(0.0, -1.0, 0.0)))
    }

    @Test fun twoTapsOnOneTriangleAreAStraightLine() {
        val mesh = grid(1, 1) { u, v -> V3(u, 0.0, v) }
        val index = MeshIndex(mesh)
        val a = Picking.ray(mesh, V3(0.6, 1.0, 0.1), V3(0.0, -1.0, 0.0))!!
        val b = Picking.ray(mesh, V3(0.9, 1.0, 0.2), V3(0.0, -1.0, 0.0))!!
        assertTrue(a.triangle == b.triangle)
        assertEquals(distance(a.point, b.point), SurfacePath.length(SurfacePath.between(index, a, b)), 1e-12)
    }
}
