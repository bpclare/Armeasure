// ALONG THE SURFACE (Bryan, Nov 29: "Measure along the surface", on the 3D model): two taps on a scan and the line
// between them follows the seat's shape, like a tape laid over it. First the shortest route along the mesh's edges
// (Dijkstra), which zigzags and reads a little long; then the route is pulled tight like a string: each point moves
// toward the middle of its neighbors and is put back on the surface, again and again, until the length settles.
package com.bpclare.armeasure.scan

import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.geo.distance
import com.bpclare.armeasure.geo.pathLength
import java.util.PriorityQueue
import kotlin.math.floor
import kotlin.math.max

/** The mesh's edges as a graph, and a grid of its triangles for finding the nearest point on the surface. */
class MeshIndex(val mesh: Mesh) {
    private val start: IntArray
    private val next: IntArray
    val edgeLength: Double
    private val cell: Double
    private val grid = HashMap<Long, IntArray>()

    init {
        val n = mesh.vertexCount
        val deg = IntArray(n + 1)
        val t = mesh.triangles
        for (k in 0 until mesh.triangleCount) for (e in 0 until 3) { deg[t[3 * k + e]] += 2 }
        start = IntArray(n + 1)
        for (i in 0 until n) start[i + 1] = start[i] + deg[i]
        val fill = start.copyOf()
        next = IntArray(start[n])
        var sum = 0.0
        var count = 0
        for (k in 0 until mesh.triangleCount) for (e in 0 until 3) {
            val a = t[3 * k + e]
            val b = t[3 * k + (e + 1) % 3]
            next[fill[a]++] = b
            next[fill[b]++] = a
            sum += distance(mesh.vertex(a), mesh.vertex(b))
            count++
        }
        edgeLength = if (count == 0) 0.01 else sum / count
        cell = max(edgeLength * 3, 1e-4)
        val lists = HashMap<Long, MutableList<Int>>()
        for (k in 0 until mesh.triangleCount) {
            val c = centroid(k)
            lists.getOrPut(key(c)) { mutableListOf() } += k
        }
        lists.forEach { (k, v) -> grid[k] = v.toIntArray() }
    }

    fun neighbors(v: Int, each: (Int) -> Unit) {
        for (i in start[v] until start[v + 1]) each(next[i])
    }

    private fun centroid(k: Int): V3 {
        val t = mesh.triangles
        return (mesh.vertex(t[3 * k]) + mesh.vertex(t[3 * k + 1]) + mesh.vertex(t[3 * k + 2])) * (1.0 / 3)
    }

    private fun cellOf(x: Double) = floor(x / cell).toLong()
    private fun pack(x: Long, y: Long, z: Long) = ((x and 0x1FFFFF) shl 42) or ((y and 0x1FFFFF) shl 21) or (z and 0x1FFFFF)
    private fun key(p: V3) = pack(cellOf(p.x), cellOf(p.y), cellOf(p.z))

    /** The nearest point on the surface to p, looking in the cells around it (null when nothing is near). */
    fun nearest(p: V3): V3? {
        val cx = cellOf(p.x); val cy = cellOf(p.y); val cz = cellOf(p.z)
        var best: V3? = null
        var bestD = Double.MAX_VALUE
        for (dx in -1L..1L) for (dy in -1L..1L) for (dz in -1L..1L) {
            val tris = grid[pack(cx + dx, cy + dy, cz + dz)] ?: continue
            for (k in tris) {
                val q = closestOnTriangle(p, k)
                val d = distance(p, q)
                if (d < bestD) { bestD = d; best = q }
            }
        }
        return best
    }

    private fun closestOnTriangle(p: V3, k: Int): V3 {
        val t = mesh.triangles
        val a = mesh.vertex(t[3 * k]); val b = mesh.vertex(t[3 * k + 1]); val c = mesh.vertex(t[3 * k + 2])
        fun dot(u: V3, v: V3) = u.x * v.x + u.y * v.y + u.z * v.z
        val ab = b - a; val ac = c - a; val ap = p - a
        val d1 = dot(ab, ap); val d2 = dot(ac, ap)
        if (d1 <= 0 && d2 <= 0) return a
        val bp = p - b
        val d3 = dot(ab, bp); val d4 = dot(ac, bp)
        if (d3 >= 0 && d4 <= d3) return b
        val vc = d1 * d4 - d3 * d2
        if (vc <= 0 && d1 >= 0 && d3 <= 0) return a + ab * (d1 / (d1 - d3))
        val cp = p - c
        val d5 = dot(ab, cp); val d6 = dot(ac, cp)
        if (d6 >= 0 && d5 <= d6) return c
        val vb = d5 * d2 - d1 * d6
        if (vb <= 0 && d2 >= 0 && d6 <= 0) return a + ac * (d2 / (d2 - d6))
        val va = d3 * d6 - d5 * d4
        if (va <= 0 && (d4 - d3) >= 0 && (d5 - d6) >= 0) return b + (c - b) * ((d4 - d3) / ((d4 - d3) + (d5 - d6)))
        val den = 1.0 / (va + vb + vc)
        return a + ab * (vb * den) + ac * (vc * den)
    }
}

object SurfacePath {
    /** The line along the surface from a to b, as points (a first, b last). */
    fun between(index: MeshIndex, a: Hit, b: Hit): List<V3> {
        val mesh = index.mesh
        if (a.triangle == b.triangle) return listOf(a.point, b.point)
        val route = dijkstra(index, a, b) ?: return listOf(a.point, b.point)
        return tighten(index, resample(route, index.edgeLength * 1.5))
    }

    fun length(path: List<V3>) = pathLength(path)

    private fun corners(mesh: Mesh, k: Int) = intArrayOf(mesh.triangles[3 * k], mesh.triangles[3 * k + 1], mesh.triangles[3 * k + 2])

    private fun dijkstra(index: MeshIndex, a: Hit, b: Hit): List<V3>? {
        val mesh = index.mesh
        val n = mesh.vertexCount
        val dist = DoubleArray(n) { Double.MAX_VALUE }
        val from = IntArray(n) { -1 }
        val queue = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
        for (v in corners(mesh, a.triangle)) {
            val d = distance(a.point, mesh.vertex(v))
            if (d < dist[v]) { dist[v] = d; queue += d to v }
        }
        val ends = corners(mesh, b.triangle)
        var bestEnd = -1
        var bestTotal = Double.MAX_VALUE
        while (queue.isNotEmpty()) {
            val (d, v) = queue.poll()!!
            if (d > dist[v]) continue
            if (d >= bestTotal) break
            if (v in ends) {
                val total = d + distance(mesh.vertex(v), b.point)
                if (total < bestTotal) { bestTotal = total; bestEnd = v }
            }
            val pv = mesh.vertex(v)
            index.neighbors(v) { w ->
                val nd = d + distance(pv, mesh.vertex(w))
                if (nd < dist[w]) { dist[w] = nd; from[w] = v; queue += nd to w }
            }
        }
        if (bestEnd < 0) return null
        val verts = mutableListOf<Int>()
        var v = bestEnd
        while (v >= 0) { verts += v; v = from[v] }
        return listOf(a.point) + verts.reversed().map { mesh.vertex(it) } + b.point
    }

    /** Points spaced about `step` apart along the route (the ends kept). */
    private fun resample(route: List<V3>, step: Double): List<V3> {
        val total = pathLength(route)
        val n = max(2, (total / step).toInt() + 1)
        val out = ArrayList<V3>(n + 1)
        var seg = 0
        var segStart = 0.0
        for (i in 0..n) {
            val s = total * i / n
            while (seg < route.size - 2 && segStart + distance(route[seg], route[seg + 1]) < s) {
                segStart += distance(route[seg], route[seg + 1]); seg++
            }
            val len = distance(route[seg], route[seg + 1])
            val f = if (len > 0) ((s - segStart) / len).coerceIn(0.0, 1.0) else 0.0
            out += route[seg] + (route[seg + 1] - route[seg]) * f
        }
        out[0] = route.first()
        out[out.size - 1] = route.last()
        return out
    }

    /** Pull the route tight along the surface (a string on the seat): until the length stops shrinking. */
    private fun tighten(index: MeshIndex, route: List<V3>): List<V3> {
        val p = route.toMutableList()
        val maxMove = index.edgeLength
        var last = pathLength(p)
        for (round in 0 until 400) {
            for (i in 1 until p.size - 1) {
                val mid = (p[i - 1] + p[i + 1]) * 0.5
                val want = p[i] + (mid - p[i]) * 0.5
                val q = index.nearest(want) ?: continue
                // A point never jumps across a gap to another part of the scan.
                if (distance(q, p[i]) <= maxMove) p[i] = q
            }
            val now = pathLength(p)
            if (last - now < last * 1e-5) break
            last = now
        }
        return p
    }
}

