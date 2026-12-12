// TURNING ANOTHER SCANNER'S FILE INTO A SCAN (Bryan, Dec 12: open the Pika's 3D files on an item, "Yes, build it now").
// A 3D file carries no units; millimeters is the usual (Creality and STL), so that is the default, and the scan can be
// told otherwise. The Pika can save millions of triangles, more than the phone can turn, tap and trace along smoothly,
// so a big model is thinned: corners closer than a small grid step merge into one ("vertex clustering"). The step is
// chosen so the model lands under MAX_TRIANGLES; the original file is kept untouched with the item and sent with it.
package com.bpclare.armeasure.scan

import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/** The units a 3D file was saved in (Bryan, Dec 12). */
enum class FileUnits(val label: String, val short: String, val meters: Double) {
    MM("Millimeters", "mm", 0.001),
    CM("Centimeters", "cm", 0.01),
    IN("Inches", "in", 0.0254),
    M("Meters", "m", 1.0),
}

/** A file made ready to import: the model inside it and its type ("obj", "stl", "ply", "glb"). */
class ModelFile(val file: File, val type: String)

object MeshImport {
    /** About what the viewer and the surface path handle smoothly on the phone (a 135,000-triangle scan is tested). */
    const val MAX_TRIANGLES = 250_000

    const val UNSUPPORTED = "AR Measure opens OBJ, STL, PLY and GLB files (or a ZIP holding one)."

    fun typeOf(name: String): String? = name.substringAfterLast('.', "").lowercase().takeIf { it in MeshReaders.TYPES || it == "zip" }

    /** The model in [file] (named [name] where it came from). A ZIP is opened and its first model taken out into [work]. */
    fun modelIn(file: File, name: String, work: File): ModelFile {
        val type = typeOf(name) ?: throw IOException(UNSUPPORTED)
        if (type != "zip") return ModelFile(file, type)
        ZipInputStream(file.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val inner = if (e.isDirectory) null else typeOf(e.name)?.takeIf { it != "zip" }
                if (inner != null) {
                    work.mkdirs()
                    val out = File(work, "unzipped.$inner")
                    out.outputStream().use { z.copyTo(it) }
                    return ModelFile(out, inner)
                }
            }
        }
        throw IOException("The ZIP holds no OBJ, STL, PLY or GLB file.")
    }

    /** What a first read finds: the size of the box around it (file units), its surface area, its triangle count. */
    class Survey(val min: DoubleArray, val max: DoubleArray, val area: Double, val triangles: Long) {
        val largest: Double get() = (0 until 3).maxOf { max[it] - min[it] }
    }

    fun survey(m: ModelFile): Survey {
        val lo = DoubleArray(3) { Double.MAX_VALUE }
        val hi = DoubleArray(3) { -Double.MAX_VALUE }
        var area = 0.0
        var n = 0L
        MeshReaders.read(m.file, m.type) { p, _ ->
            for (k in 0 until 9) { val a = k % 3; if (p[k] < lo[a]) lo[a] = p[k].toDouble(); if (p[k] > hi[a]) hi[a] = p[k].toDouble() }
            area += triangleArea(p)
            n++
        }
        if (n == 0L) throw IOException("The file has no triangles in it.")
        return Survey(lo, hi, area, n)
    }

    /** Units to start with: millimeters, unless the model would then be under 5 mm, when it was surely saved in meters. */
    fun guessUnits(s: Survey): FileUnits = if (s.largest < 5.0) FileUnits.M else FileUnits.MM

    /** The result: the model in meters, and how fine its detail is (the grid step in meters; null when nothing merged). */
    class Imported(val mesh: Mesh, val detailMeters: Double?)

    fun load(m: ModelFile, units: FileUnits, s: Survey = survey(m), maxTriangles: Int = MAX_TRIANGLES): Imported {
        val diag = sqrt((0 until 3).sumOf { (s.max[it] - s.min[it]).let { d -> d * d } }).coerceAtLeast(1e-9)
        val weld = diag * 2e-6
        // A thinned surface has about two triangles per grid square: area / step^2 * 2.
        var step = if (s.triangles <= maxTriangles) weld else max(weld, sqrt(2 * s.area / maxTriangles) * 1.1)
        repeat(8) {
            val mesh = cluster(m, s, step, units.meters)
            if (mesh.triangleCount <= maxTriangles) return Imported(mesh, if (step > weld) step * units.meters else null)
            step *= 1.35
        }
        throw IOException("The model is too detailed to thin down.")
    }

    private fun cluster(m: ModelFile, s: Survey, step: Double, scale: Double): Mesh {
        val cells = LongIntMap(1 shl 16)
        var sum = DoubleArray(3 * 4096)
        var csum = LongArray(3 * 4096)
        var cn = IntArray(4096)
        var count = IntArray(4096)
        var nv = 0
        var tris = IntArray(3 * 4096)
        var nt = 0
        val seen = LongIntMap(1 shl 16)
        val idx = IntArray(3)
        MeshReaders.read(m.file, m.type) { p, c ->
            for (j in 0 until 3) {
                val ix = floor((p[3 * j] - s.min[0]) / step).toLong().coerceAtLeast(0)
                val iy = floor((p[3 * j + 1] - s.min[1]) / step).toLong().coerceAtLeast(0)
                val iz = floor((p[3 * j + 2] - s.min[2]) / step).toLong().coerceAtLeast(0)
                val key = (ix shl 42) or (iy shl 21) or iz
                var v = cells.get(key)
                if (v < 0) {
                    v = nv++
                    cells.put(key, v)
                    if (nv > count.size) {
                        sum = sum.copyOf(sum.size * 2); csum = csum.copyOf(csum.size * 2)
                        cn = cn.copyOf(cn.size * 2); count = count.copyOf(count.size * 2)
                    }
                }
                sum[3 * v] += p[3 * j].toDouble(); sum[3 * v + 1] += p[3 * j + 1].toDouble(); sum[3 * v + 2] += p[3 * j + 2].toDouble()
                count[v]++
                if (c[j] >= 0) {
                    csum[3 * v] += (c[j] shr 16 and 0xFF).toLong(); csum[3 * v + 1] += (c[j] shr 8 and 0xFF).toLong(); csum[3 * v + 2] += (c[j] and 0xFF).toLong()
                    cn[v]++
                }
                idx[j] = v
            }
            val a = idx[0]; val b = idx[1]; val cc = idx[2]
            if (a == b || b == cc || a == cc) return@read
            // The same three corners twice (merging makes copies): keep one, whichever way round.
            val lo = minOf(a, b, cc).toLong(); val hi = maxOf(a, b, cc).toLong(); val mid = a.toLong() + b + cc - lo - hi
            val tk = (lo * 0x9E3779B97F4A7C15uL.toLong()) xor (mid * 0xC2B2AE3D27D4EB4FuL.toLong()) xor (hi * 0x165667B19E3779F9L)
            if (seen.get(tk) >= 0) return@read
            seen.put(tk, 0)
            if (3 * nt + 3 > tris.size) tris = tris.copyOf(tris.size * 2)
            tris[3 * nt] = a; tris[3 * nt + 1] = b; tris[3 * nt + 2] = cc
            nt++
        }
        val anyColor = (0 until nv).any { cn[it] > 0 }
        val pos = FloatArray(3 * nv)
        val col = ByteArray(3 * nv)
        for (v in 0 until nv) {
            for (k in 0 until 3) pos[3 * v + k] = (sum[3 * v + k] / count[v] * scale).toFloat()
            for (k in 0 until 3) col[3 * v + k] = (if (anyColor && cn[v] > 0) (csum[3 * v + k] / cn[v]).toInt() else GRAY).toByte()
        }
        return Mesh(pos, col, tris.copyOf(3 * nt))
    }

    /** The shade of a model with no colors of its own. */
    private const val GRAY = 0xB4

    private fun triangleArea(p: FloatArray): Double {
        val ux = (p[3] - p[0]).toDouble(); val uy = (p[4] - p[1]).toDouble(); val uz = (p[5] - p[2]).toDouble()
        val vx = (p[6] - p[0]).toDouble(); val vy = (p[7] - p[1]).toDouble(); val vz = (p[8] - p[2]).toDouble()
        val x = uy * vz - uz * vy; val y = uz * vx - ux * vz; val z = ux * vy - uy * vx
        return 0.5 * sqrt(x * x + y * y + z * z)
    }
}
