// SCAN FILES (Bryan, Nov 29: "Live depth scan in AR Measure", "Keep colors"): writes a scanned Mesh as OBJ (vertex
// colors on the "v" lines, for MeshLab, Blender and most viewers) and as GLB (glTF 2.0 binary, for phones, browsers and
// 3D apps), and reads our own GLB back, which is also how each scan is stored on the phone.
// Pure Kotlin/JVM so it runs in unit tests. Built for meshes up to about a million triangles: GLB goes through small
// reused little-endian ByteBuffers, OBJ through a BufferedWriter with a hand-rolled fixed-decimal formatter.
// Neither writer closes the stream it is given; the caller does.
package com.bpclare.armeasure.scan

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

object MeshFiles {

    /** Per-vertex normals (area-weighted from the triangles, normalized; a vertex with no triangles gets 0,1,0). */
    fun normals(mesh: Mesh): FloatArray {
        val p = mesh.positions
        val t = mesh.triangles
        val n = FloatArray(p.size)
        var k = 0
        while (k < t.size) {
            val a = 3 * t[k]; val b = 3 * t[k + 1]; val c = 3 * t[k + 2]
            val ux = p[b] - p[a]; val uy = p[b + 1] - p[a + 1]; val uz = p[b + 2] - p[a + 2]
            val vx = p[c] - p[a]; val vy = p[c + 1] - p[a + 1]; val vz = p[c + 2] - p[a + 2]
            // The cross product's length is twice the triangle's area, so summing it weights by area.
            val cx = uy * vz - uz * vy
            val cy = uz * vx - ux * vz
            val cz = ux * vy - uy * vx
            n[a] += cx; n[a + 1] += cy; n[a + 2] += cz
            n[b] += cx; n[b + 1] += cy; n[b + 2] += cz
            n[c] += cx; n[c + 1] += cy; n[c + 2] += cz
            k += 3
        }
        var i = 0
        while (i < n.size) {
            val x = n[i].toDouble(); val y = n[i + 1].toDouble(); val z = n[i + 2].toDouble()
            val len = sqrt(x * x + y * y + z * z)
            if (len > 0.0 && len.isFinite()) {
                n[i] = (x / len).toFloat(); n[i + 1] = (y / len).toFloat(); n[i + 2] = (z / len).toFloat()
            } else {
                n[i] = 0f; n[i + 1] = 1f; n[i + 2] = 0f
            }
            i += 3
        }
        return n
    }

    // ---------------------------------------------------------------- OBJ

    /** Wavefront OBJ with vertex colors: "v x y z r g b" (r,g,b as 0..1 with 4 decimals), "vn" normals, faces "f a//a b//b c//c" (1-based).
     *  A first comment line names the app and the units (meters). */
    fun writeObj(mesh: Mesh, out: OutputStream, name: String = "scan") {
        val w = BufferedWriter(OutputStreamWriter(out, Charsets.UTF_8), 1 shl 16)
        w.write("# AR Measure 3D scan, units: meters (+Y up), ${mesh.vertexCount} vertices, ${mesh.triangleCount} triangles\n")
        w.write("o ${oneLine(name)}\n")
        val p = mesh.positions
        val c = mesh.colors
        val line = Line()
        for (i in 0 until mesh.vertexCount) {
            val o = 3 * i
            line.str("v ")
            line.fixed(p[o], 5); line.ch(' ')
            line.fixed(p[o + 1], 5); line.ch(' ')
            line.fixed(p[o + 2], 5); line.ch(' ')
            line.chars(COLOR_TEXT[c[o].toInt() and 0xFF]); line.ch(' ')
            line.chars(COLOR_TEXT[c[o + 1].toInt() and 0xFF]); line.ch(' ')
            line.chars(COLOR_TEXT[c[o + 2].toInt() and 0xFF]); line.ch('\n')
            line.flushTo(w)
        }
        val n = normals(mesh)
        for (i in 0 until mesh.vertexCount) {
            val o = 3 * i
            line.str("vn ")
            line.fixed(n[o], 4); line.ch(' ')
            line.fixed(n[o + 1], 4); line.ch(' ')
            line.fixed(n[o + 2], 4); line.ch('\n')
            line.flushTo(w)
        }
        val t = mesh.triangles
        var k = 0
        while (k < t.size) {
            line.ch('f')
            for (j in 0 until 3) {
                val v = t[k + j] + 1
                line.ch(' '); line.int(v); line.str("//"); line.int(v)
            }
            line.ch('\n')
            line.flushTo(w)
            k += 3
        }
        w.flush()
    }

    private fun oneLine(s: String) = s.replace('\n', ' ').replace('\r', ' ').ifBlank { "scan" }

    /** "0.0000" .. "1.0000" for each byte value, so the color columns cost no arithmetic. */
    private val COLOR_TEXT: Array<CharArray> = Array(256) { v ->
        val scaled = (v * 10000 + 127) / 255 // round(v / 255, 4 decimals)
        val s = "${scaled / 10000}.${(scaled % 10000).toString().padStart(4, '0')}"
        s.toCharArray()
    }

    private val POW10 = LongArray(10).also { var x = 1L; for (i in it.indices) { it[i] = x; x *= 10 } }

    /** One output line built in a reused char buffer (no Strings per number). */
    private class Line {
        var buf = CharArray(256)
        var len = 0

        fun room(extra: Int) {
            if (len + extra > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + extra))
        }

        fun ch(c: Char) { room(1); buf[len++] = c }
        fun str(s: String) { room(s.length); for (c in s) buf[len++] = c }
        fun chars(a: CharArray) { room(a.size); System.arraycopy(a, 0, buf, len, a.size); len += a.size }
        fun int(v: Int) = long(v.toLong())

        fun long(v: Long) {
            if (v < 0) { ch('-'); long(-v); return }
            var digits = 1
            var x = v
            while (x >= 10) { x /= 10; digits++ }
            room(digits)
            var q = v
            var at = len + digits - 1
            while (at >= len) { buf[at--] = ('0' + (q % 10).toInt()); q /= 10 }
            len += digits
        }

        /** v rounded to exactly [decimals] places, like "%.5f" but without the cost. */
        fun fixed(v: Float, decimals: Int) {
            val x = v.toDouble()
            if (x.isNaN()) { str("0"); return }
            if (abs(x) >= 1e12) { str(v.toString()); return }
            val p = POW10[decimals]
            val scaled = Math.round(abs(x) * p)
            if (scaled != 0L && x < 0) ch('-')
            long(scaled / p)
            ch('.')
            room(decimals)
            var f = scaled % p
            var at = len + decimals - 1
            while (at >= len) { buf[at--] = ('0' + (f % 10).toInt()); f /= 10 }
            len += decimals
        }

        fun flushTo(w: Writer) { w.write(buf, 0, len); len = 0 }
    }

    // ---------------------------------------------------------------- GLB

    private const val GLB_MAGIC = 0x46546C67 // "glTF"
    private const val CHUNK_JSON = 0x4E4F534A
    private const val CHUNK_BIN = 0x004E4942
    private const val FLOAT = 5126
    private const val UNSIGNED_BYTE = 5121
    private const val UNSIGNED_SHORT = 5123
    private const val UNSIGNED_INT = 5125
    private const val ARRAY_BUFFER = 34962
    private const val ELEMENT_ARRAY_BUFFER = 34963
    private const val MODE_POINTS = 0
    private const val MODE_TRIANGLES = 4
    private const val CHUNK = 1 shl 16

    /** glTF 2.0 binary (.glb): one buffer, one mesh, one node, POSITION (FLOAT VEC3 with min/max), NORMAL (FLOAT VEC3),
     *  COLOR_0 (UNSIGNED_BYTE VEC4 normalized, alpha 255), indices UNSIGNED_INT, mode TRIANGLES; one material with
     *  metallicFactor 0, roughnessFactor 1 so vertex colors show; asset { version "2.0", generator "AR Measure" }; node name = name.
     *  Every bufferView 4-byte aligned; JSON chunk padded with spaces, BIN chunk with zeros; header length exact.
     *  An empty mesh is written as a valid file with one empty node and no BIN chunk (glTF forbids zero-count accessors);
     *  vertices without triangles are written as POINTS. */
    fun writeGlb(mesh: Mesh, out: OutputStream, name: String = "scan") {
        val nv = mesh.vertexCount
        val ni = mesh.triangles.size
        val posBytes = 12L * nv
        val nrmBytes = 12L * nv
        val colBytes = 4L * nv
        val idxBytes = 4L * ni
        val binLength = posBytes + nrmBytes + colBytes + idxBytes // each part is a multiple of 4
        require(binLength <= Int.MAX_VALUE) { "Mesh too large for one GLB" }

        val json = glbJson(mesh, name, posBytes, nrmBytes, colBytes, idxBytes)
        val jsonRaw = json.toByteArray(Charsets.UTF_8)
        val jsonLength = pad4(jsonRaw.size)
        val hasBin = nv > 0
        val total = 12L + 8 + jsonLength + (if (hasBin) 8 + binLength else 0)
        require(total <= Int.MAX_VALUE) { "Mesh too large for one GLB" }

        val head = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        head.putInt(GLB_MAGIC).putInt(2).putInt(total.toInt()).putInt(jsonLength).putInt(CHUNK_JSON)
        out.write(head.array())
        out.write(jsonRaw)
        repeat(jsonLength - jsonRaw.size) { out.write(0x20) }
        if (!hasBin) { out.flush(); return }

        val chunkHead = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        chunkHead.putInt(binLength.toInt()).putInt(CHUNK_BIN)
        out.write(chunkHead.array())

        val buf = ByteBuffer.allocate(CHUNK).order(ByteOrder.LITTLE_ENDIAN)
        writeFloats(mesh.positions, buf, out)
        writeFloats(normals(mesh), buf, out)
        // Colors: r, g, b, 255 per vertex.
        val c = mesh.colors
        val bytes = buf.array()
        var v = 0
        while (v < nv) {
            val n = minOf(nv - v, CHUNK / 4)
            var o = 0
            for (i in v until v + n) {
                bytes[o] = c[3 * i]; bytes[o + 1] = c[3 * i + 1]; bytes[o + 2] = c[3 * i + 2]; bytes[o + 3] = -1
                o += 4
            }
            out.write(bytes, 0, o)
            v += n
        }
        writeInts(mesh.triangles, buf, out)
        out.flush()
    }

    private fun pad4(n: Int) = (n + 3) and 3.inv()

    private fun writeFloats(a: FloatArray, buf: ByteBuffer, out: OutputStream) {
        val per = buf.capacity() / 4
        var at = 0
        while (at < a.size) {
            val n = minOf(per, a.size - at)
            buf.clear()
            buf.asFloatBuffer().put(a, at, n)
            out.write(buf.array(), 0, 4 * n)
            at += n
        }
    }

    private fun writeInts(a: IntArray, buf: ByteBuffer, out: OutputStream) {
        val per = buf.capacity() / 4
        var at = 0
        while (at < a.size) {
            val n = minOf(per, a.size - at)
            buf.clear()
            buf.asIntBuffer().put(a, at, n)
            out.write(buf.array(), 0, 4 * n)
            at += n
        }
    }

    private fun glbJson(mesh: Mesh, name: String, posBytes: Long, nrmBytes: Long, colBytes: Long, idxBytes: Long): String {
        val root = JSONObject()
        root.put("asset", JSONObject().put("version", "2.0").put("generator", "AR Measure"))
        root.put("scene", 0)
        root.put("scenes", JSONArray().put(JSONObject().put("nodes", JSONArray().put(0))))
        val node = JSONObject().put("name", name)
        root.put("nodes", JSONArray().put(node))
        val nv = mesh.vertexCount
        if (nv == 0) return root.toString()

        node.put("mesh", 0)
        val p = mesh.positions
        val min = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val max = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (i in p.indices) {
            val a = i % 3
            if (p[i] < min[a]) min[a] = p[i]
            if (p[i] > max[a]) max[a] = p[i]
        }
        val hasTriangles = mesh.triangles.isNotEmpty()
        val views = JSONArray()
        var offset = 0L
        fun view(length: Long, target: Int) {
            views.put(JSONObject().put("buffer", 0).put("byteOffset", offset).put("byteLength", length).put("target", target))
            offset += length
        }
        view(posBytes, ARRAY_BUFFER)
        view(nrmBytes, ARRAY_BUFFER)
        view(colBytes, ARRAY_BUFFER)
        if (hasTriangles) view(idxBytes, ELEMENT_ARRAY_BUFFER)

        val accessors = JSONArray()
        accessors.put(
            JSONObject().put("bufferView", 0).put("componentType", FLOAT).put("count", nv).put("type", "VEC3")
                .put("min", JSONArray().put(min[0].toDouble()).put(min[1].toDouble()).put(min[2].toDouble()))
                .put("max", JSONArray().put(max[0].toDouble()).put(max[1].toDouble()).put(max[2].toDouble())),
        )
        accessors.put(JSONObject().put("bufferView", 1).put("componentType", FLOAT).put("count", nv).put("type", "VEC3"))
        accessors.put(
            JSONObject().put("bufferView", 2).put("componentType", UNSIGNED_BYTE).put("normalized", true)
                .put("count", nv).put("type", "VEC4"),
        )
        if (hasTriangles) {
            accessors.put(
                JSONObject().put("bufferView", 3).put("componentType", UNSIGNED_INT)
                    .put("count", mesh.triangles.size).put("type", "SCALAR"),
            )
        }
        val primitive = JSONObject()
            .put("attributes", JSONObject().put("POSITION", 0).put("NORMAL", 1).put("COLOR_0", 2))
            .put("material", 0)
            .put("mode", if (hasTriangles) MODE_TRIANGLES else MODE_POINTS)
        if (hasTriangles) primitive.put("indices", 3)

        root.put("buffers", JSONArray().put(JSONObject().put("byteLength", offset)))
        root.put("bufferViews", views)
        root.put("accessors", accessors)
        root.put(
            "materials",
            JSONArray().put(
                JSONObject().put("name", "scan colors").put(
                    "pbrMetallicRoughness",
                    JSONObject().put("baseColorFactor", JSONArray().put(1).put(1).put(1).put(1))
                        .put("metallicFactor", 0).put("roughnessFactor", 1),
                ),
            ),
        )
        root.put("meshes", JSONArray().put(JSONObject().put("name", name).put("primitives", JSONArray().put(primitive))))
        return root.toString()
    }

    /** Reads a GLB written by writeGlb (POSITION, COLOR_0 as VEC4 UNSIGNED_BYTE or VEC3 FLOAT, indices UNSIGNED_INT or UNSIGNED_SHORT).
     *  Also takes COLOR_0 as VEC3 bytes, VEC4 floats or normalized shorts, and UNSIGNED_BYTE indices. A missing COLOR_0
     *  reads as white. Only the first primitive of the first mesh is read. Throws IOException on a file it cannot read. */
    fun readGlb(input: InputStream): Mesh {
        val bytes = input.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 20 || bb.getInt(0) != GLB_MAGIC) throw IOException("Not a GLB file")
        if (bb.getInt(4) != 2) throw IOException("Unsupported glTF version ${bb.getInt(4)}")
        val total = bb.getInt(8)
        if (total < 20 || total > bytes.size) throw IOException("GLB is cut short")

        var json: JSONObject? = null
        var binStart = -1
        var binLength = 0
        var at = 12
        while (at + 8 <= total) {
            val len = bb.getInt(at)
            val type = bb.getInt(at + 4)
            val start = at + 8
            if (len < 0 || start.toLong() + len > total) throw IOException("GLB chunk runs past the end")
            when {
                type == CHUNK_JSON && json == null -> json = JSONObject(String(bytes, start, len, Charsets.UTF_8))
                type == CHUNK_BIN && binStart < 0 -> { binStart = start; binLength = len }
            }
            at = start + len
        }
        val root = json ?: throw IOException("GLB has no JSON chunk")
        val meshes = root.optJSONArray("meshes")
        if (meshes == null || meshes.length() == 0) return Mesh.EMPTY
        val prim = meshes.getJSONObject(0).getJSONArray("primitives").getJSONObject(0)
        val attrs = prim.getJSONObject("attributes")
        val reader = Accessors(root, bytes, binStart, binLength)

        val posAcc = reader.accessor(attrs.getInt("POSITION"))
        if (posAcc.componentType != FLOAT || posAcc.type != "VEC3") throw IOException("POSITION must be FLOAT VEC3")
        val nv = posAcc.count
        val positions = FloatArray(3 * nv)
        reader.floats(posAcc, 3, positions)

        val colors = ByteArray(3 * nv)
        if (attrs.has("COLOR_0")) {
            val ca = reader.accessor(attrs.getInt("COLOR_0"))
            if (ca.count != nv) throw IOException("COLOR_0 count differs from POSITION")
            reader.colors(ca, colors)
        } else {
            colors.fill(-1)
        }

        val mode = prim.optInt("mode", MODE_TRIANGLES)
        val triangles: IntArray = when {
            mode == MODE_POINTS -> IntArray(0)
            mode != MODE_TRIANGLES -> throw IOException("Only TRIANGLES meshes are supported (mode $mode)")
            prim.has("indices") -> reader.indices(reader.accessor(prim.getInt("indices")))
            else -> IntArray(nv - nv % 3) { it }
        }
        if (triangles.size % 3 != 0) throw IOException("Index count is not a multiple of 3")
        for (i in triangles) if (i < 0 || i >= nv) throw IOException("Triangle index $i out of range")
        return Mesh(positions, colors, triangles)
    }

    private class Acc(val count: Int, val componentType: Int, val type: String, val normalized: Boolean, val start: Int, val stride: Int)

    private class Accessors(val root: JSONObject, val bytes: ByteArray, val binStart: Int, val binLength: Int) {
        val bb: ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        fun accessor(index: Int): Acc {
            val a = root.getJSONArray("accessors").getJSONObject(index)
            val count = a.getInt("count")
            val ct = a.getInt("componentType")
            val type = a.getString("type")
            val comps = when (type) { "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; else -> throw IOException("Accessor type $type") }
            val size = when (ct) { 5120, UNSIGNED_BYTE -> 1; 5122, UNSIGNED_SHORT -> 2; UNSIGNED_INT, FLOAT -> 4; else -> throw IOException("componentType $ct") }
            if (!a.has("bufferView")) throw IOException("Accessor without bufferView")
            val v = root.getJSONArray("bufferViews").getJSONObject(a.getInt("bufferView"))
            if (v.optInt("buffer", 0) != 0 || binStart < 0) throw IOException("Only the GLB's own buffer is supported")
            val element = comps * size
            val stride = v.optInt("byteStride", 0).let { if (it == 0) element else it }
            val viewOffset = v.optLong("byteOffset", 0)
            val viewLength = v.getLong("byteLength")
            val accOffset = a.optLong("byteOffset", 0)
            if (count < 0 || viewOffset + viewLength > binLength) throw IOException("bufferView runs past the BIN chunk")
            if (count > 0 && accOffset + (count - 1).toLong() * stride + element > viewLength) throw IOException("Accessor runs past its bufferView")
            return Acc(count, ct, type, a.optBoolean("normalized", false), (binStart + viewOffset + accOffset).toInt(), stride)
        }

        fun comps(a: Acc) = when (a.type) { "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; else -> 4 }

        /** FLOAT data with [n] components into dst. */
        fun floats(a: Acc, n: Int, dst: FloatArray) {
            if (a.stride == 4 * n) {
                val view = ByteBuffer.wrap(bytes, a.start, 4 * n * a.count).slice().order(ByteOrder.LITTLE_ENDIAN)
                view.asFloatBuffer().get(dst, 0, n * a.count)
            } else {
                for (i in 0 until a.count) for (j in 0 until n) dst[n * i + j] = bb.getFloat(a.start + i * a.stride + 4 * j)
            }
        }

        fun colors(a: Acc, dst: ByteArray) {
            val n = comps(a)
            if (n != 3 && n != 4) throw IOException("COLOR_0 must be VEC3 or VEC4")
            for (i in 0 until a.count) {
                val base = a.start + i * a.stride
                for (j in 0 until 3) {
                    dst[3 * i + j] = when (a.componentType) {
                        UNSIGNED_BYTE -> bytes[base + j]
                        UNSIGNED_SHORT -> ((bb.getShort(base + 2 * j).toInt() and 0xFFFF) * 255 / 65535).toByte()
                        FLOAT -> (bb.getFloat(base + 4 * j).coerceIn(0f, 1f) * 255f).roundToInt().toByte()
                        else -> throw IOException("COLOR_0 componentType ${a.componentType}")
                    }
                }
            }
        }

        fun indices(a: Acc): IntArray {
            if (a.type != "SCALAR") throw IOException("indices must be SCALAR")
            val out = IntArray(a.count)
            when (a.componentType) {
                UNSIGNED_INT ->
                    if (a.stride == 4) {
                        ByteBuffer.wrap(bytes, a.start, 4 * a.count).slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(out)
                    } else {
                        for (i in 0 until a.count) out[i] = bb.getInt(a.start + i * a.stride)
                    }
                UNSIGNED_SHORT -> for (i in 0 until a.count) out[i] = bb.getShort(a.start + i * a.stride).toInt() and 0xFFFF
                UNSIGNED_BYTE -> for (i in 0 until a.count) out[i] = bytes[a.start + i * a.stride].toInt() and 0xFF
                else -> throw IOException("indices componentType ${a.componentType}")
            }
            return out
        }
    }
}
