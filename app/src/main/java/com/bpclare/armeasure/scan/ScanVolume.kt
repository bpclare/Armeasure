// SHAPE FIRST, DETAIL UP CLOSE (Bryan, Nov 29: "Can it be zoomable? Scan and get the shape then zoom in for details?").
// Two volumes fused from the same depth: a coarse one (1.5 cm) for the whole scan, solid like the Quest's room mesh,
// and a fine one (5 mm) only from depth within about 2 feet, where the phone's depth is good enough for detail. The
// finished model is the fine surface wherever it exists plus the coarse surface everywhere else; the live view shows
// the coarse shape as it forms. The first scan (5 mm everywhere) came out full of holes and floating bits on real
// phone depth: the coarse level is what makes the shape solid.
package com.bpclare.armeasure.scan

/** How sure the phone must be of a depth reading before the scan uses it (Bryan, Nov 29: "A setting I can change").
 *  The phone scores each reading 0 to 255. On the hammer scan it scored most readings under 32, so the old bars (shape
 *  96, detail 160) used almost nothing and the detail level nothing at all. Normal is the default. */
enum class DepthSureness(val label: String, val shape: Int, val detail: Int) {
    STRICT("Strict", 96, 160),
    NORMAL("Normal", 32, 64),
    LOOSE("Loose", 12, 32),
}

class ScanVolume(
    val coarse: Tsdf = Tsdf(voxel = 0.015f, truncation = 0.045f, minDepth = 0.15f, maxDepth = 2.0f, minConfidence = DepthSureness.NORMAL.shape),
    val fine: Tsdf = Tsdf(voxel = 0.005f, truncation = 0.02f, minDepth = 0.15f, maxDepth = 0.65f, minConfidence = DepthSureness.NORMAL.detail),
) {
    constructor(sureness: DepthSureness) : this(
        Tsdf(voxel = 0.015f, truncation = 0.045f, minDepth = 0.15f, maxDepth = 2.0f, minConfidence = sureness.shape),
        Tsdf(voxel = 0.005f, truncation = 0.02f, minDepth = 0.15f, maxDepth = 0.65f, minConfidence = sureness.detail),
    )

    fun integrate(frame: DepthFrame, cameraToWorld: FloatArray, color: ((Int, Int) -> Int)? = null) {
        coarse.integrate(frame, cameraToWorld, color)
        fine.integrate(frame, cameraToWorld, color)
    }

    /** Surface seen so far (coarse level), for coverage counts. */
    val coveredCells: Int get() = coarse.coveredCells

    /** Where fine detail has been captured: x,y,z of 1 cm cells seen up close. */
    fun fineCoverage(max: Int = 30_000): FloatArray = fine.coverage(max)

    /** The shape as it forms (the coarse level): cheap enough to refresh every second or two while scanning. */
    fun liveMesh(): Mesh = coarse.extract(minWeight = 2f)

    /** The finished model: the fine surface where it exists, the coarse surface everywhere else. */
    fun extract(): Mesh {
        val fineMesh = fine.extract(minWeight = 3f)
        val coarseMesh = coarse.extract(minWeight = 2f)
        return merge(coarseMesh, fineMesh, cell = 0.02f)
    }

    companion object {
        /** Share of a frame's pixels the shape level can use: depth in its range and sure enough. */
        fun usableShare(frame: DepthFrame, t: Tsdf): Float {
            val n = frame.depthMm.size
            if (n == 0) return 0f
            val lo = (t.minDepth * 1000).toInt()
            val hi = (t.maxDepth * 1000).toInt()
            var ok = 0
            for (i in 0 until n) {
                val mm = frame.depthMm[i].toInt() and 0xFFFF
                if (mm == 0 || mm < lo || mm > hi) continue
                val c = frame.confidence?.let { it[i].toInt() and 0xFF } ?: 255
                if (c >= t.minConfidence) ok++
            }
            return ok.toFloat() / n
        }

        private fun key(x: Float, y: Float, z: Float, cell: Float): Long {
            val ix = Math.floor(x / cell.toDouble()).toLong()
            val iy = Math.floor(y / cell.toDouble()).toLong()
            val iz = Math.floor(z / cell.toDouble()).toLong()
            return ((ix and 0x1FFFFF) shl 42) or ((iy and 0x1FFFFF) shl 21) or (iz and 0x1FFFFF)
        }

        /** Coarse triangles near any fine vertex (within a cell of `cell` meters, 3 x 3 x 3) are dropped; the rest of
         *  both meshes are joined into one. Pure, so it is unit tested. */
        fun merge(coarse: Mesh, fine: Mesh, cell: Float): Mesh {
            if (fine.triangleCount == 0) return coarse
            if (coarse.triangleCount == 0) return fine
            val near = HashSet<Long>(fine.vertexCount * 2)
            val fp = fine.positions
            for (i in 0 until fine.vertexCount) {
                val x = fp[3 * i]; val y = fp[3 * i + 1]; val z = fp[3 * i + 2]
                for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) near += key(x + dx * cell, y + dy * cell, z + dz * cell, cell)
            }
            val cp = coarse.positions
            val ct = coarse.triangles
            val keep = ArrayList<Int>(coarse.triangleCount)
            for (k in 0 until coarse.triangleCount) {
                val a = ct[3 * k]; val b = ct[3 * k + 1]; val c = ct[3 * k + 2]
                val cx = (cp[3 * a] + cp[3 * b] + cp[3 * c]) / 3
                val cy = (cp[3 * a + 1] + cp[3 * b + 1] + cp[3 * c + 1]) / 3
                val cz = (cp[3 * a + 2] + cp[3 * b + 2] + cp[3 * c + 2]) / 3
                if (key(cx, cy, cz, cell) !in near) keep += k
            }
            // Only the coarse vertices the kept triangles use, renumbered after the fine ones.
            val remap = IntArray(coarse.vertexCount) { -1 }
            var next = fine.vertexCount
            for (k in keep) for (e in 0 until 3) { val v = ct[3 * k + e]; if (remap[v] < 0) remap[v] = next++ }
            val pos = FloatArray(next * 3)
            val col = ByteArray(next * 3)
            System.arraycopy(fine.positions, 0, pos, 0, fine.positions.size)
            System.arraycopy(fine.colors, 0, col, 0, fine.colors.size)
            for (v in 0 until coarse.vertexCount) {
                val r = remap[v]
                if (r < 0) continue
                for (j in 0 until 3) { pos[3 * r + j] = cp[3 * v + j]; col[3 * r + j] = coarse.colors[3 * v + j] }
            }
            val tri = IntArray(fine.triangles.size + keep.size * 3)
            System.arraycopy(fine.triangles, 0, tri, 0, fine.triangles.size)
            var o = fine.triangles.size
            for (k in keep) for (e in 0 until 3) tri[o++] = remap[ct[3 * k + e]]
            return Mesh(pos, col, tri)
        }

        /** The mesh's edges, each once, as vertex index pairs: for drawing the live wireframe. */
        fun edges(mesh: Mesh): IntArray {
            val seen = HashSet<Long>(mesh.triangleCount * 2)
            val out = ArrayList<Int>(mesh.triangleCount * 3)
            val t = mesh.triangles
            for (k in 0 until mesh.triangleCount) for (e in 0 until 3) {
                val a = t[3 * k + e]; val b = t[3 * k + (e + 1) % 3]
                val lo = minOf(a, b).toLong(); val hi = maxOf(a, b).toLong()
                if (seen.add((lo shl 32) or hi)) { out += a; out += b }
            }
            return out.toIntArray()
        }
    }
}
