// LIVE 3D SCAN, the mesh (Bryan, Nov 29: "Live depth scan in AR Measure", "Keep colors"): turns the fused volume
// (Tsdf) into a colored triangle mesh by naive surface nets.
//
// - A CELL is the cube between 8 neighboring voxel centers, named by its lowest corner voxel (global coordinates, so
//   cells and edges cross block boundaries). It gets one vertex when all 8 corners were seen (weight >= minWeight)
//   and the distance changes sign inside it: the mean of the zero crossings on its sign-changing edges. Its color
//   is the mean of the corner colors, weighted toward the corners nearest the surface.
// - Every voxel edge along x, y or z whose two ends were both seen and change sign gives one quad (two triangles)
//   joining the 4 cells around that edge, skipped when one of them has no vertex.
// - Outside is positive distance (the camera side); quads are wound counter-clockwise seen from there.
package com.bpclare.armeasure.scan

import kotlin.math.abs
import kotlin.math.max

object SurfaceNets {
    private const val B = Tsdf.BLOCK
    private const val G = B + 1
    private const val G3 = G * G * G

    /** The 8 corners of a cell as offsets into the 9x9x9 gather grid; corner c = dx | dy << 1 | dz << 2. */
    private val CORNER = IntArray(8) { c -> (c and 1) + G * (((c shr 1) and 1) + G * ((c shr 2) and 1)) }

    /** The 12 cell edges as corner pairs. */
    private val EDGE_A: IntArray
    private val EDGE_B: IntArray

    init {
        val a = ArrayList<Int>()
        val b = ArrayList<Int>()
        for (c in 0 until 8) for (bit in intArrayOf(1, 2, 4)) if (c and bit == 0) { a.add(c); b.add(c or bit) }
        EDGE_A = a.toIntArray()
        EDGE_B = b.toIntArray()
    }

    fun extract(tsdf: Tsdf, minWeight: Float = 2f): Mesh = synchronized(tsdf) { build(tsdf, minWeight) }

    private fun build(t: Tsdf, minW: Float): Mesh {
        val sd = FloatArray(G3)
        val wt = FloatArray(G3)
        val col = FloatArray(3 * G3)
        val pos = FloatList()
        val rgb = ByteList()
        val tris = IntList()
        val cellVertex = LongIntMap()
        val vox = t.voxel
        val cs = FloatArray(8)

        // Pass 1: one vertex per cell that holds the surface.
        for (b in t.blocks) {
            if (!gather(t, b, sd, wt, col)) continue
            for (z in 0 until B) for (y in 0 until B) for (x in 0 until B) {
                val g0 = x + G * (y + G * z)
                var ok = true
                var neg = 0
                for (c in 0 until 8) {
                    val g = g0 + CORNER[c]
                    if (wt[g] < minW) { ok = false; break }
                    cs[c] = sd[g]
                    if (sd[g] < 0f) neg++
                }
                if (!ok || neg == 0 || neg == 8) continue
                var sx = 0f; var sy = 0f; var sz = 0f
                var crossings = 0
                for (e in 0 until 12) {
                    val ca = EDGE_A[e]
                    val cb = EDGE_B[e]
                    val a = cs[ca]
                    val bb = cs[cb]
                    if ((a < 0f) == (bb < 0f)) continue
                    val f = a / (a - bb)
                    sx += (ca and 1) + f * ((cb and 1) - (ca and 1))
                    sy += ((ca shr 1) and 1) + f * (((cb shr 1) and 1) - ((ca shr 1) and 1))
                    sz += ((ca shr 2) and 1) + f * (((cb shr 2) and 1) - ((ca shr 2) and 1))
                    crossings++
                }
                val gx = b.bx * B + x
                val gy = b.by * B + y
                val gz = b.bz * B + z
                cellVertex.put(packKey(gx, gy, gz), pos.size / 3)
                pos.add((gx + 0.5f + sx / crossings) * vox)
                pos.add((gy + 0.5f + sy / crossings) * vox)
                pos.add((gz + 0.5f + sz / crossings) * vox)
                var r = 0f; var gg = 0f; var bl = 0f; var ws = 0f
                for (c in 0 until 8) {
                    val g = g0 + CORNER[c]
                    val k = max(0.05f, 1f - abs(cs[c]))
                    r += col[3 * g] * k; gg += col[3 * g + 1] * k; bl += col[3 * g + 2] * k
                    ws += k
                }
                rgb.add(toByte(r / ws)); rgb.add(toByte(gg / ws)); rgb.add(toByte(bl / ws))
            }
        }

        // Pass 2: one quad per sign-changing voxel edge, joining the 4 cells around it.
        val step = intArrayOf(1, G, G * G)
        val quad = IntArray(4)
        val g = IntArray(3)
        for (b in t.blocks) {
            if (!gather(t, b, sd, wt, col)) continue
            for (z in 0 until B) for (y in 0 until B) for (x in 0 until B) {
                val ga = x + G * (y + G * z)
                if (wt[ga] < minW) continue
                val aNeg = sd[ga] < 0f
                for (d in 0 until 3) {
                    val gb = ga + step[d]
                    if (wt[gb] < minW || (sd[gb] < 0f) == aNeg) continue
                    val u = (d + 1) % 3
                    val v = (d + 2) % 3
                    // Cells in the (u, v) plane: (-1,-1), (0,-1), (0,0), (-1,0); counter-clockwise seen from +d.
                    var missing = false
                    for (q in 0 until 4) {
                        g[0] = b.bx * B + x; g[1] = b.by * B + y; g[2] = b.bz * B + z
                        if (q == 0 || q == 3) g[u] -= 1
                        if (q == 0 || q == 1) g[v] -= 1
                        val vi = cellVertex.get(packKey(g[0], g[1], g[2]))
                        if (vi < 0) { missing = true; break }
                        quad[q] = vi
                    }
                    if (missing) continue
                    // a inside, b outside: the outside lies toward +d, keep the order; otherwise reverse it.
                    if (aNeg) {
                        tris.add(quad[0]); tris.add(quad[1]); tris.add(quad[2])
                        tris.add(quad[0]); tris.add(quad[2]); tris.add(quad[3])
                    } else {
                        tris.add(quad[0]); tris.add(quad[2]); tris.add(quad[1])
                        tris.add(quad[0]); tris.add(quad[3]); tris.add(quad[2])
                    }
                }
            }
        }
        return Mesh(pos.toArray(), rgb.toArray(), tris.toArray())
    }

    /** Copies block b and the +1 layer from its x, y, z neighbors into 9x9x9 grids. False when b has nothing seen. */
    private fun gather(t: Tsdf, b: VoxelBlock, sd: FloatArray, wt: FloatArray, col: FloatArray): Boolean {
        if (b.weight.all { it <= 0f }) return false
        for (dz in 0..1) for (dy in 0..1) for (dx in 0..1) {
            val nb = if (dx == 0 && dy == 0 && dz == 0) b else t.block(b.bx + dx, b.by + dy, b.bz + dz)
            val x0 = dx * B; val x1 = if (dx == 0) B - 1 else B
            val y0 = dy * B; val y1 = if (dy == 0) B - 1 else B
            val z0 = dz * B; val z1 = if (dz == 0) B - 1 else B
            for (z in z0..z1) for (y in y0..y1) for (x in x0..x1) {
                val gi = x + G * (y + G * z)
                if (nb == null) { wt[gi] = 0f; sd[gi] = 1f; continue }
                val li = (x - dx * B) + B * ((y - dy * B) + B * (z - dz * B))
                sd[gi] = nb.sdf[li]
                wt[gi] = nb.weight[li]
                col[3 * gi] = nb.rgb[3 * li]; col[3 * gi + 1] = nb.rgb[3 * li + 1]; col[3 * gi + 2] = nb.rgb[3 * li + 2]
            }
        }
        return true
    }

    private fun toByte(c: Float): Byte = (c + 0.5f).toInt().coerceIn(0, 255).toByte()

    private class FloatList {
        var a = FloatArray(1024); var size = 0
        fun add(v: Float) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = v }
        fun toArray() = a.copyOf(size)
    }

    private class IntList {
        var a = IntArray(1024); var size = 0
        fun add(v: Int) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = v }
        fun toArray() = a.copyOf(size)
    }

    private class ByteList {
        var a = ByteArray(1024); var size = 0
        fun add(v: Byte) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = v }
        fun toArray() = a.copyOf(size)
    }
}
