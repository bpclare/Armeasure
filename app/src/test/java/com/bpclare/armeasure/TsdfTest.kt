package com.bpclare.armeasure

import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.scan.DepthFrame
import com.bpclare.armeasure.scan.Mesh
import com.bpclare.armeasure.scan.Tsdf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class TsdfTest {
    private val w = 160
    private val h = 120
    private val fx = 120f
    private val cx = 80f
    private val cy = 60f

    // A camera pose as ARCore gives it: column-major 4x4 camera-to-world, the camera looking down its -Z.
    private fun lookAt(eye: V3, target: V3, upHint: V3 = V3(0.0, 1.0, 0.0)): FloatArray {
        val f = norm(target - eye)
        val r = norm(cross(f, upHint))
        val u = cross(r, f)
        return floatArrayOf(
            r.x.toFloat(), r.y.toFloat(), r.z.toFloat(), 0f,
            u.x.toFloat(), u.y.toFloat(), u.z.toFloat(), 0f,
            -f.x.toFloat(), -f.y.toFloat(), -f.z.toFloat(), 0f,
            eye.x.toFloat(), eye.y.toFloat(), eye.z.toFloat(), 1f,
        )
    }

    private fun cross(a: V3, b: V3) = V3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
    private fun dot(a: V3, b: V3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun norm(a: V3) = a * (1.0 / a.length())

    /** Renders a depth image: hit(origin, dir) gives the ray parameter where dir has view depth 1 per unit, so the
     *  parameter is the depth along the view axis, or null for no hit. */
    private fun render(pose: FloatArray, confidence: ByteArray? = null, hit: (V3, V3) -> Double?): DepthFrame {
        val depth = ShortArray(w * h)
        val o = V3(pose[12].toDouble(), pose[13].toDouble(), pose[14].toDouble())
        for (v in 0 until h) for (u in 0 until w) {
            val xn = (u + 0.5 - cx) / fx
            val yn = -(v + 0.5 - cy) / fx
            val d = V3(
                pose[0] * xn + pose[4] * yn - pose[8],
                pose[1] * xn + pose[5] * yn - pose[9],
                pose[2] * xn + pose[6] * yn - pose[10],
            )
            val s = hit(o, d) ?: continue
            val mm = (s * 1000).roundToInt()
            if (mm in 1..65535) depth[v * w + u] = mm.toShort()
        }
        return DepthFrame(w, h, depth, confidence, fx, fx, cx, cy)
    }

    /** The plane z = planeZ. */
    private fun plane(planeZ: Double) = { o: V3, d: V3 -> if (abs(d.z) < 1e-9) null else ((planeZ - o.z) / d.z).takeIf { it > 0 } }

    private fun sphere(c: V3, r: Double) = { o: V3, d: V3 ->
        val oc = o - c
        val a = dot(d, d)
        val b = 2 * dot(oc, d)
        val k = dot(oc, oc) - r * r
        val disc = b * b - 4 * a * k
        if (disc < 0) null else ((-b - sqrt(disc)) / (2 * a)).takeIf { it > 0 }
    }

    private fun normal(m: Mesh, t: Int): V3 {
        val a = m.vertex(m.triangles[3 * t]); val b = m.vertex(m.triangles[3 * t + 1]); val c = m.vertex(m.triangles[3 * t + 2])
        return cross(b - a, c - a)
    }

    private fun centroid(m: Mesh, t: Int) =
        (m.vertex(m.triangles[3 * t]) + m.vertex(m.triangles[3 * t + 1]) + m.vertex(m.triangles[3 * t + 2])) * (1.0 / 3)

    private val wallPoses = listOf(
        lookAt(V3(0.0, 0.0, 0.0), V3(0.0, 0.0, -1.0)),
        lookAt(V3(0.04, 0.02, 0.0), V3(0.0, 0.0, -1.0)),
        lookAt(V3(-0.03, -0.03, 0.03), V3(0.02, 0.0, -1.0)),
    )

    @Test fun flatWallComesOutFlatAndFacingTheCamera() {
        val tsdf = Tsdf()
        for (p in wallPoses) tsdf.integrate(render(p, hit = plane(-1.0)), p)
        val mesh = tsdf.extract()
        assertTrue("mesh has triangles", mesh.triangleCount > 1000)
        for (i in 0 until mesh.vertexCount) {
            assertEquals("vertex $i on the wall", -1.0, mesh.vertex(i).z, tsdf.voxel.toDouble())
        }
        var checked = 0
        for (t in 0 until mesh.triangleCount) {
            val n = normal(mesh, t)
            if (n.length() < 1e-12) continue
            // The camera is at z ~ 0, in front of the wall at z = -1: the normal must point toward +z.
            assertTrue("triangle $t faces the camera: $n", n.z > 0)
            checked++
        }
        assertTrue(checked > 1000)
        assertTrue(tsdf.coveredCells > 1000)
        val cov = tsdf.coverage()
        assertEquals(tsdf.coveredCells * 3, cov.size)
        for (i in cov.indices step 3) assertEquals(-1.0, cov[i + 2].toDouble(), 0.011)
        assertTrue(tsdf.coverage(100).size <= 300)
    }

    @Test fun sphereFromAllRoundMatchesItsSurface() {
        val c = V3(0.0, 0.0, -0.8)
        val r = 0.25
        val tsdf = Tsdf()
        for (k in 0 until 8) {
            val yaw = k * Math.PI / 4
            val el = if (k % 2 == 0) 0.45 else -0.45
            val eye = c + V3(sin(yaw) * cos(el), sin(el), cos(yaw) * cos(el)) * 0.8
            val p = lookAt(eye, c)
            tsdf.integrate(render(p, hit = sphere(c, r)), p)
        }
        val mesh = tsdf.extract()
        assertTrue(mesh.triangleCount > 2000)
        var lo = doubleArrayOf(9.0, 9.0, 9.0)
        var hi = doubleArrayOf(-9.0, -9.0, -9.0)
        var worst = 0.0
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.vertex(i)
            worst = maxOf(worst, abs((p - c).length() - r))
            val a = doubleArrayOf(p.x, p.y, p.z)
            for (j in 0..2) { lo[j] = minOf(lo[j], a[j]); hi[j] = maxOf(hi[j], a[j]) }
        }
        println("TsdfTest: sphere ${mesh.vertexCount} vertices, ${mesh.triangleCount} triangles, worst ${worst * 1000} mm off")
        assertTrue("worst vertex off the sphere: $worst m", worst <= 1.5 * tsdf.voxel)
        val center = doubleArrayOf(c.x, c.y, c.z)
        for (j in 0..2) {
            assertTrue("axis $j spans ${lo[j]}..${hi[j]}", lo[j] < center[j] - r + 0.02 && hi[j] > center[j] + r - 0.02)
        }
        for (t in 0 until mesh.triangleCount) {
            val n = normal(mesh, t)
            if (n.length() < 1e-12) continue
            assertTrue("triangle $t faces out", dot(n, centroid(mesh, t) - c) > 0)
        }
    }

    @Test fun colorsComeThroughTheCallback() {
        val tsdf = Tsdf()
        for (p in wallPoses) tsdf.integrate(render(p, hit = plane(-1.0)), p) { _, _ -> 0xC03020 }
        val mesh = tsdf.extract()
        assertTrue(mesh.vertexCount > 0)
        var r = 0.0; var g = 0.0; var b = 0.0
        for (i in 0 until mesh.vertexCount) {
            val c = mesh.color(i)
            r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
        }
        val n = mesh.vertexCount.toDouble()
        assertEquals(0xC0.toDouble(), r / n, 2.0)
        assertEquals(0x30.toDouble(), g / n, 2.0)
        assertEquals(0x20.toDouble(), b / n, 2.0)

        // No callback: gray.
        val gray = Tsdf()
        for (p in wallPoses) gray.integrate(render(p, hit = plane(-1.0)), p)
        val gm = gray.extract()
        for (i in 0 until gm.vertexCount) assertEquals(0x808080, gm.color(i))
    }

    @Test fun lowConfidenceAndOutOfRangePixelsAddNothing() {
        val pose = wallPoses[0]
        // All below the confidence floor.
        val low = Tsdf()
        repeat(3) { low.integrate(render(pose, ByteArray(w * h) { 100 }, plane(-1.0)), pose) }
        assertEquals(0, low.coveredCells)
        assertEquals(0, low.extract().vertexCount)
        // Beyond maxDepth.
        val far = Tsdf()
        repeat(3) { far.integrate(render(pose, hit = plane(-3.0)), pose) }
        assertEquals(0, far.coveredCells)
        assertEquals(0, far.extract().vertexCount)
        // Nearer than minDepth.
        val near = Tsdf()
        repeat(3) { near.integrate(render(pose, hit = plane(-0.1)), pose) }
        assertEquals(0, near.coveredCells)
        // Left half trusted (confidence 255, read unsigned), right half not: only the left half shows up.
        val half = Tsdf()
        val conf = ByteArray(w * h) { i -> if (i % w < w / 2) 255.toByte() else 0 }
        repeat(3) { half.integrate(render(pose, conf, plane(-1.0)), pose) }
        assertTrue(half.coveredCells > 100)
        val cov = half.coverage()
        for (i in cov.indices step 3) assertTrue("coverage x ${cov[i]}", cov[i] < 0.011f)
        val mesh = half.extract()
        assertTrue(mesh.vertexCount > 100)
        for (i in 0 until mesh.vertexCount) assertTrue(mesh.vertex(i).x < 0.01)
    }

    @Test fun aMovedSurfaceIsCarvedAway() {
        val tsdf = Tsdf()
        val pose = wallPoses[0]
        repeat(10) { tsdf.integrate(render(pose, hit = plane(-1.0)), pose) }
        assertTrue(tsdf.extract().vertexCount > 0)
        repeat(25) { tsdf.integrate(render(pose, hit = plane(-1.2)), pose) }
        val mesh = tsdf.extract()
        assertTrue(mesh.vertexCount > 1000)
        for (i in 0 until mesh.vertexCount) assertEquals("vertex $i on the new wall", -1.2, mesh.vertex(i).z, tsdf.voxel.toDouble())
    }

    @Test fun oneFrameIntegratesQuickly() {
        val frames = wallPoses.map { render(it, hit = plane(-1.0)) }
        val warm = Tsdf()
        repeat(5) { for (i in frames.indices) warm.integrate(frames[i], wallPoses[i]) }
        val tsdf = Tsdf()
        var best = Long.MAX_VALUE
        for (i in frames.indices) {
            val t0 = System.nanoTime()
            tsdf.integrate(frames[i], wallPoses[i]) { _, _ -> 0x336699 }
            best = minOf(best, System.nanoTime() - t0)
        }
        println("TsdfTest: 160x120 integrate ${best / 1e6} ms (best of 3), ${tsdf.coveredCells} cells")
        assertTrue("integrate took ${best / 1e6} ms", best < 200_000_000L)
    }
}
