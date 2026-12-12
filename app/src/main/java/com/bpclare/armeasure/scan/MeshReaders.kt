// READING OTHER SCANNERS' 3D FILES (Bryan, Dec 12: "I bought the creality pika", "Yes, build it now"). The Pika's app
// saves OBJ, STL and PLY; AR Measure's own scans are GLB. Each reader streams the file's triangles to a visitor, one at a
// time, so a model of millions of triangles never has to sit in memory whole: MeshImport reads a file twice (once to
// size it up, once to build the thinned model). Positions stay in the file's own units; colors are 0xRRGGBB or -1.
package com.bpclare.armeasure.scan

import java.io.BufferedReader
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One triangle: p = ax, ay, az, bx, by, bz, cx, cy, cz; c = the three corners' colors (0xRRGGBB, or -1 for none).
 *  The arrays are reused between calls: copy what you keep. */
fun interface TriangleVisitor {
    fun triangle(p: FloatArray, c: IntArray)
}

object MeshReaders {
    /** File types a model can be read from (a ZIP holding one of these also works, see MeshImport). */
    val TYPES = listOf("obj", "stl", "ply", "glb")

    fun read(file: File, type: String, visit: TriangleVisitor) = when (type) {
        "obj" -> file.bufferedReader().use { obj(it, visit) }
        "stl" -> stl(file, visit)
        "ply" -> file.inputStream().buffered(1 shl 16).use { ply(it, visit) }
        "glb" -> file.inputStream().buffered().use { glb(MeshFiles.readGlb(it), visit) }
        else -> throw IOException("AR Measure opens OBJ, STL, PLY and GLB files.")
    }

    private class Corners {
        val p = FloatArray(9)
        val c = IntArray(3)
    }

    // ---- OBJ: "v x y z [r g b]" (colors 0..1), "f a b c ..." with a/b/c, negative indices, polygons as fans.
    fun obj(r: BufferedReader, visit: TriangleVisitor) {
        var pos = FloatArray(3 * 4096)
        var col = IntArray(4096)
        var n = 0
        val t = Corners()
        val face = IntArray(64)
        while (true) {
            val line = r.readLine() ?: break
            if (line.length < 2) continue
            if (line[0] == 'v' && line[1] == ' ') {
                val f = line.substring(2).trim().split(WS)
                if (f.size < 3) continue
                if (n == col.size) { pos = pos.copyOf(pos.size * 2); col = col.copyOf(col.size * 2) }
                pos[3 * n] = f[0].toFloat(); pos[3 * n + 1] = f[1].toFloat(); pos[3 * n + 2] = f[2].toFloat()
                col[n] = if (f.size >= 6) rgb(f[3].toFloat(), f[4].toFloat(), f[5].toFloat()) else -1
                n++
            } else if (line[0] == 'f' && line[1] == ' ') {
                val f = line.substring(2).trim().split(WS)
                var k = 0
                for (s in f) {
                    if (s.isEmpty() || k == face.size) continue
                    val raw = s.substringBefore('/').toInt()
                    val i = if (raw < 0) n + raw else raw - 1
                    if (i !in 0 until n) throw IOException("The OBJ file points at a corner it never listed.")
                    face[k++] = i
                }
                for (j in 1 until k - 1) {
                    corner(t, 0, pos, col, face[0]); corner(t, 1, pos, col, face[j]); corner(t, 2, pos, col, face[j + 1])
                    visit.triangle(t.p, t.c)
                }
            }
        }
    }

    // ---- STL: binary (80-byte header, count, 50 bytes a triangle) or text ("vertex x y z").
    fun stl(file: File, visit: TriangleVisitor) {
        val len = file.length()
        val count = file.inputStream().use { s ->
            val h = ByteArray(84)
            if (s.readNBytesCompat(h) < 84) -1L else ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN).getInt(80).toLong() and 0xFFFFFFFFL
        }
        if (count >= 0 && len == 84 + 50 * count) {
            file.inputStream().buffered(1 shl 16).use { s ->
                s.skipFully(84)
                val rec = ByteArray(50)
                val bb = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
                val t = Corners().apply { c.fill(-1) }
                repeat(count.toInt()) {
                    if (s.readNBytesCompat(rec) < 50) throw IOException("The STL file is cut short.")
                    for (k in 0 until 9) t.p[k] = bb.getFloat(12 + 4 * k)
                    visit.triangle(t.p, t.c)
                }
            }
        } else {
            file.bufferedReader().use { r ->
                val t = Corners().apply { c.fill(-1) }
                var k = 0
                while (true) {
                    val line = r.readLine()?.trim() ?: break
                    if (!line.startsWith("vertex")) continue
                    val f = line.split(WS)
                    if (f.size < 4) continue
                    t.p[3 * k] = f[1].toFloat(); t.p[3 * k + 1] = f[2].toFloat(); t.p[3 * k + 2] = f[3].toFloat()
                    if (++k == 3) { visit.triangle(t.p, t.c); k = 0 }
                }
            }
        }
    }

    // ---- PLY: text or binary (either byte order); vertex x, y, z and red, green, blue; face vertex_indices lists.
    private class Prop(val name: String, val type: String, val listCount: String? = null)
    private class Element(val name: String, val count: Int, val props: MutableList<Prop> = mutableListOf())

    fun ply(input: InputStream, visit: TriangleVisitor) {
        var format = ""
        val elements = mutableListOf<Element>()
        while (true) {
            val line = readAsciiLine(input) ?: throw IOException("The PLY file has no end_header.")
            val f = line.trim().split(WS)
            when (f.firstOrNull()) {
                "format" -> format = f.getOrElse(1) { "" }
                "element" -> elements += Element(f[1], f[2].toInt())
                "property" -> elements.lastOrNull()?.props?.add(
                    if (f[1] == "list") Prop(f[4], f[3], f[2]) else Prop(f[2], f[1]),
                )
                "end_header" -> break
            }
        }
        val src: Source = when (format) {
            "ascii" -> TextSource(input)
            "binary_little_endian" -> BinSource(input, ByteOrder.LITTLE_ENDIAN)
            "binary_big_endian" -> BinSource(input, ByteOrder.BIG_ENDIAN)
            else -> throw IOException("Unknown PLY format \"$format\".")
        }
        var pos = FloatArray(0)
        var col = IntArray(0)
        var n = 0
        var faces = 0
        val t = Corners()
        val face = IntArray(64)
        for (e in elements) {
            if (e.name == "vertex") {
                n = e.count
                pos = FloatArray(3 * n)
                col = IntArray(n) { -1 }
                val ix = e.props.indexOfFirst { it.name == "x" }
                val iy = e.props.indexOfFirst { it.name == "y" }
                val iz = e.props.indexOfFirst { it.name == "z" }
                val ir = e.props.indexOfFirst { it.name == "red" || it.name == "r" }
                val ig = e.props.indexOfFirst { it.name == "green" || it.name == "g" }
                val ib = e.props.indexOfFirst { it.name == "blue" || it.name == "b" }
                if (ix < 0 || iy < 0 || iz < 0) throw IOException("The PLY file's corners have no x, y, z.")
                val v = DoubleArray(e.props.size)
                for (i in 0 until n) {
                    for ((k, p) in e.props.withIndex()) {
                        if (p.listCount != null) { val m = src.num(p.listCount).toInt(); repeat(m) { src.num(p.type) }; v[k] = 0.0 }
                        else v[k] = src.num(p.type)
                    }
                    src.endRow()
                    pos[3 * i] = v[ix].toFloat(); pos[3 * i + 1] = v[iy].toFloat(); pos[3 * i + 2] = v[iz].toFloat()
                    if (ir >= 0 && ig >= 0 && ib >= 0) {
                        val unit = e.props[ir].type.startsWith("float") || e.props[ir].type == "double"
                        col[i] = if (unit) rgb(v[ir].toFloat(), v[ig].toFloat(), v[ib].toFloat())
                        else ((v[ir].toInt() and 0xFF) shl 16) or ((v[ig].toInt() and 0xFF) shl 8) or (v[ib].toInt() and 0xFF)
                    }
                }
            } else if (e.name == "face") {
                val il = e.props.indexOfFirst { it.listCount != null && (it.name == "vertex_indices" || it.name == "vertex_index") }
                if (il < 0) throw IOException("The PLY file's faces have no corner list.")
                for (i in 0 until e.count) {
                    var k = 0
                    for ((j, p) in e.props.withIndex()) {
                        if (p.listCount != null) {
                            val m = src.num(p.listCount).toInt()
                            repeat(m) { val x = src.num(p.type).toInt(); if (j == il && k < face.size) face[k++] = x }
                        } else src.num(p.type)
                    }
                    src.endRow()
                    for (q in 1 until k - 1) {
                        if (face[0] !in 0 until n || face[q] !in 0 until n || face[q + 1] !in 0 until n) {
                            throw IOException("The PLY file points at a corner it never listed.")
                        }
                        corner(t, 0, pos, col, face[0]); corner(t, 1, pos, col, face[q]); corner(t, 2, pos, col, face[q + 1])
                        visit.triangle(t.p, t.c)
                        faces++
                    }
                }
            } else {
                for (i in 0 until e.count) {
                    for (p in e.props) {
                        if (p.listCount != null) { val m = src.num(p.listCount).toInt(); repeat(m) { src.num(p.type) } } else src.num(p.type)
                    }
                    src.endRow()
                }
            }
        }
        if (faces == 0 && n > 0) throw IOException(POINTS_ONLY)
    }

    const val POINTS_ONLY = "This file is only points, with no surface to measure on. Export it from the scanner's app as a mesh (OBJ or STL)."

    // ---- GLB (AR Measure's own, or another app's simple one).
    fun glb(m: Mesh, visit: TriangleVisitor) {
        val t = Corners()
        val tri = m.triangles
        for (k in 0 until m.triangleCount) for (j in 0 until 3) {
            val v = tri[3 * k + j]
            t.p[3 * j] = m.positions[3 * v]; t.p[3 * j + 1] = m.positions[3 * v + 1]; t.p[3 * j + 2] = m.positions[3 * v + 2]
            t.c[j] = m.color(v)
            if (j == 2) visit.triangle(t.p, t.c)
        }
    }

    private fun corner(t: Corners, j: Int, pos: FloatArray, col: IntArray, i: Int) {
        t.p[3 * j] = pos[3 * i]; t.p[3 * j + 1] = pos[3 * i + 1]; t.p[3 * j + 2] = pos[3 * i + 2]
        t.c[j] = col[i]
    }

    private fun rgb(r: Float, g: Float, b: Float): Int {
        fun c(x: Float) = (x * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (c(r) shl 16) or (c(g) shl 8) or c(b)
    }

    private val WS = Regex("\\s+")

    private interface Source {
        fun num(type: String): Double
        fun endRow() {}
    }

    private class TextSource(val input: InputStream) : Source {
        private var row: List<String> = emptyList()
        private var at = 0
        override fun num(type: String): Double {
            while (at >= row.size) {
                row = (readAsciiLine(input) ?: throw IOException("The PLY file is cut short.")).trim().split(WS).filter { it.isNotEmpty() }
                at = 0
            }
            return row[at++].toDouble()
        }
        override fun endRow() { row = emptyList(); at = 0 }
    }

    private class BinSource(input: InputStream, order: ByteOrder) : Source {
        private val s = DataInputStream(input)
        private val buf = ByteArray(8)
        private val bb = ByteBuffer.wrap(buf).order(order)
        private fun fill(k: Int) { try { s.readFully(buf, 0, k) } catch (e: EOFException) { throw IOException("The PLY file is cut short.") } }
        override fun num(type: String): Double = when (type) {
            "char", "int8" -> { fill(1); buf[0].toDouble() }
            "uchar", "uint8" -> { fill(1); (buf[0].toInt() and 0xFF).toDouble() }
            "short", "int16" -> { fill(2); bb.getShort(0).toDouble() }
            "ushort", "uint16" -> { fill(2); (bb.getShort(0).toInt() and 0xFFFF).toDouble() }
            "int", "int32" -> { fill(4); bb.getInt(0).toDouble() }
            "uint", "uint32" -> { fill(4); (bb.getInt(0).toLong() and 0xFFFFFFFFL).toDouble() }
            "float", "float32" -> { fill(4); bb.getFloat(0).toDouble() }
            "double", "float64" -> { fill(8); bb.getDouble(0) }
            else -> throw IOException("Unknown PLY number type \"$type\".")
        }
    }
}

/** One line of a header, read a byte at a time so the binary part after it is left untouched. */
private fun readAsciiLine(input: InputStream): String? {
    val sb = StringBuilder()
    while (true) {
        val b = input.read()
        if (b < 0) return if (sb.isEmpty()) null else sb.toString()
        if (b == '\n'.code) return sb.toString().trimEnd('\r')
        sb.append(b.toChar())
    }
}

private fun InputStream.readNBytesCompat(b: ByteArray): Int {
    var n = 0
    while (n < b.size) {
        val r = read(b, n, b.size - n)
        if (r < 0) break
        n += r
    }
    return n
}

private fun InputStream.skipFully(n: Long) {
    var left = n
    while (left > 0) {
        val s = skip(left)
        if (s <= 0) { if (read() < 0) throw EOFException(); left-- } else left -= s
    }
}
