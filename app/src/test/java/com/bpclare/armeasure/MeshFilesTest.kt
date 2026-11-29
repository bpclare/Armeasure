package com.bpclare.armeasure

import com.bpclare.armeasure.scan.Mesh
import com.bpclare.armeasure.scan.MeshFiles
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

class MeshFilesTest {

    /** A tetrahedron, triangles counter-clockwise seen from outside, off-grid coordinates, a different color per corner. */
    private val tetra: Mesh = run {
        val corners = listOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f))
        val positions = FloatArray(12)
        corners.forEachIndexed { i, c ->
            positions[3 * i] = 0.1f + 0.25f * c[0]
            positions[3 * i + 1] = -0.2f + 0.3333f * c[1]
            positions[3 * i + 2] = 0.3f + 0.17f * c[2]
        }
        val colors = byteArrayOf(255.toByte(), 0, 0, 0, 255.toByte(), 0, 0, 0, 255.toByte(), 200.toByte(), 128.toByte(), 7)
        val triangles = intArrayOf(0, 2, 1, 0, 1, 3, 0, 3, 2, 1, 2, 3)
        Mesh(positions, colors, triangles)
    }

    private fun glb(mesh: Mesh, name: String = "scan") = ByteArrayOutputStream().also { MeshFiles.writeGlb(mesh, it, name) }.toByteArray()
    private fun obj(mesh: Mesh) = ByteArrayOutputStream().also { MeshFiles.writeObj(mesh, it) }.toString("UTF-8")

    /** The JSON and BIN chunks of a GLB, checking the container on the way. */
    private fun chunks(bytes: ByteArray): Pair<JSONObject, ByteBuffer?> {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("glTF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(2, bb.getInt(4))
        assertEquals(bytes.size, bb.getInt(8))
        val jsonLen = bb.getInt(12)
        assertEquals(0x4E4F534A, bb.getInt(16))
        assertEquals(0, jsonLen % 4)
        val json = JSONObject(String(bytes, 20, jsonLen, Charsets.UTF_8))
        var bin: ByteBuffer? = null
        val binAt = 20 + jsonLen
        if (binAt < bytes.size) {
            val binLen = bb.getInt(binAt)
            assertEquals(0x004E4942, bb.getInt(binAt + 4))
            assertEquals(0, binLen % 4)
            assertEquals(bytes.size, binAt + 8 + binLen)
            bin = ByteBuffer.wrap(bytes, binAt + 8, binLen).slice().order(ByteOrder.LITTLE_ENDIAN)
        }
        return json to bin
    }

    @Test fun glbRoundTripKeepsPositionsColorsAndTriangles() {
        val back = MeshFiles.readGlb(ByteArrayInputStream(glb(tetra)))
        assertArrayEquals(tetra.positions, back.positions, 0f)
        assertArrayEquals(tetra.colors, back.colors)
        assertArrayEquals(tetra.triangles, back.triangles)
        assertEquals(0xC88007, back.color(3))
    }

    @Test fun glbStructureIsValidGltf() {
        val bytes = glb(tetra, name = "Driver seat, scan 1")
        val (json, bin) = chunks(bytes)
        assertEquals("2.0", json.getJSONObject("asset").getString("version"))
        assertEquals("AR Measure", json.getJSONObject("asset").getString("generator"))
        assertEquals("Driver seat, scan 1", json.getJSONArray("nodes").getJSONObject(0).getString("name"))
        assertEquals(1, json.getJSONArray("meshes").length())
        assertEquals(1, json.getJSONArray("buffers").length())
        assertEquals(bin!!.capacity(), json.getJSONArray("buffers").getJSONObject(0).getInt("byteLength"))

        val views = json.getJSONArray("bufferViews")
        for (i in 0 until views.length()) assertEquals(0, views.getJSONObject(i).optInt("byteOffset", 0) % 4)

        val prim = json.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives").getJSONObject(0)
        assertEquals(4, prim.getInt("mode"))
        val attrs = prim.getJSONObject("attributes")
        val accessors = json.getJSONArray("accessors")
        val pos = accessors.getJSONObject(attrs.getInt("POSITION"))
        assertEquals(5126, pos.getInt("componentType")); assertEquals("VEC3", pos.getString("type")); assertEquals(4, pos.getInt("count"))
        val min = pos.getJSONArray("min"); val max = pos.getJSONArray("max")
        assertEquals(0.1f, min.getDouble(0).toFloat(), 0f); assertEquals(0.35f, max.getDouble(0).toFloat(), 0f)
        assertEquals(-0.2f, min.getDouble(1).toFloat(), 0f); assertEquals(-0.2f + 0.3333f, max.getDouble(1).toFloat(), 0f)
        assertEquals(0.3f, min.getDouble(2).toFloat(), 0f); assertEquals(0.3f + 0.17f, max.getDouble(2).toFloat(), 0f)
        val nrm = accessors.getJSONObject(attrs.getInt("NORMAL"))
        assertEquals(5126, nrm.getInt("componentType")); assertEquals("VEC3", nrm.getString("type"))
        val col = accessors.getJSONObject(attrs.getInt("COLOR_0"))
        assertEquals(5121, col.getInt("componentType")); assertEquals("VEC4", col.getString("type")); assertTrue(col.getBoolean("normalized"))
        val idx = accessors.getJSONObject(prim.getInt("indices"))
        assertEquals(5125, idx.getInt("componentType")); assertEquals(12, idx.getInt("count"))

        val pbr = json.getJSONArray("materials").getJSONObject(prim.getInt("material")).getJSONObject("pbrMetallicRoughness")
        assertEquals(0.0, pbr.getDouble("metallicFactor"), 0.0)
        assertEquals(1.0, pbr.getDouble("roughnessFactor"), 0.0)

        // The color bytes in BIN are r, g, b, 255.
        val colStart = views.getJSONObject(col.getInt("bufferView")).optInt("byteOffset", 0)
        for (v in 0 until 4) {
            for (j in 0 until 3) assertEquals(tetra.colors[3 * v + j], bin.get(colStart + 4 * v + j))
            assertEquals(255, bin.get(colStart + 4 * v + 3).toInt() and 0xFF)
        }
        // Normals in BIN are unit length.
        val nStart = views.getJSONObject(nrm.getInt("bufferView")).optInt("byteOffset", 0)
        for (v in 0 until 4) {
            val x = bin.getFloat(nStart + 12 * v); val y = bin.getFloat(nStart + 12 * v + 4); val z = bin.getFloat(nStart + 12 * v + 8)
            assertEquals(1.0, Math.sqrt((x * x + y * y + z * z).toDouble()), 1e-5)
        }
    }

    @Test fun flatSquareFacingUpHasUpNormals() {
        // XZ square, counter-clockwise seen from +Y, plus one vertex no triangle uses.
        val positions = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f, 5f, 5f, 5f)
        val square = Mesh(positions, ByteArray(15), intArrayOf(0, 3, 2, 0, 2, 1))
        val n = MeshFiles.normals(square)
        for (v in 0 until 5) {
            assertEquals(0f, n[3 * v], 1e-6f); assertEquals(1f, n[3 * v + 1], 1e-6f); assertEquals(0f, n[3 * v + 2], 1e-6f)
        }
    }

    @Test fun tetrahedronNormalsPointOutward() {
        val n = MeshFiles.normals(tetra)
        val p = tetra.positions
        val cx = (0 until 4).sumOf { p[3 * it].toDouble() } / 4
        val cy = (0 until 4).sumOf { p[3 * it + 1].toDouble() } / 4
        val cz = (0 until 4).sumOf { p[3 * it + 2].toDouble() } / 4
        for (v in 0 until 4) {
            val dot = n[3 * v] * (p[3 * v] - cx) + n[3 * v + 1] * (p[3 * v + 1] - cy) + n[3 * v + 2] * (p[3 * v + 2] - cz)
            assertTrue("vertex $v normal points inward", dot > 0)
        }
    }

    @Test fun objHasOneLinePerVertexNormalAndFace() {
        val text = obj(tetra)
        val lines = text.lines()
        assertTrue(lines[0], lines[0].startsWith("#") && lines[0].contains("AR Measure") && lines[0].contains("meters"))
        val v = lines.filter { it.startsWith("v ") }
        val vn = lines.filter { it.startsWith("vn ") }
        val f = lines.filter { it.startsWith("f ") }
        assertEquals(4, v.size); assertEquals(4, vn.size); assertEquals(4, f.size)
        assertEquals("f 1//1 3//3 2//2", f[0])
        for ((i, line) in v.withIndex()) {
            val t = line.split(' ')
            assertEquals(7, t.size)
            for (j in 0 until 3) {
                assertEquals(5, t[1 + j].substringAfter('.').length)
                assertEquals(tetra.positions[3 * i + j].toDouble(), t[1 + j].toDouble(), 5.1e-6)
            }
            for (j in 0 until 3) {
                val c = t[4 + j].toDouble()
                assertTrue(line, c in 0.0..1.0)
                assertEquals((tetra.colors[3 * i + j].toInt() and 0xFF) / 255.0, c, 0.00006)
            }
        }
        assertEquals("v 0.10000 -0.20000 0.30000 1.0000 0.0000 0.0000", v[0])
        assertEquals("0.7843 0.5020 0.0275", v[3].split(' ').drop(4).joinToString(" "))
    }

    @Test fun objFormatsNumbersLikePrintf() {
        val values = floatArrayOf(-0.000004f, -0.000006f, 0.000005f, 1.999995f, -12.345678f, 123.456789f, 0f, -0f, 0.5f)
        val pos = FloatArray(3 * values.size) { values[it / 3] }
        val text = obj(Mesh(pos, ByteArray(pos.size), IntArray(0)))
        val v = text.lines().filter { it.startsWith("v ") }
        for ((i, line) in v.withIndex()) {
            val got = line.split(' ')[1]
            val want = String.format(java.util.Locale.US, "%.5f", values[i].toDouble()).let { if (it.toDouble() == 0.0) "0.00000" else it }
            assertEquals("value ${values[i]}", want, got)
        }
    }

    @Test fun emptyMeshWritesValidFiles() {
        val bytes = glb(Mesh.EMPTY)
        val (json, bin) = chunks(bytes)
        assertEquals(null, bin)
        assertEquals("2.0", json.getJSONObject("asset").getString("version"))
        val back = MeshFiles.readGlb(ByteArrayInputStream(bytes))
        assertEquals(0, back.vertexCount); assertEquals(0, back.triangleCount)
        val text = obj(Mesh.EMPTY)
        assertTrue(text.startsWith("# AR Measure"))
        assertEquals(0, text.lines().count { it.startsWith("v ") || it.startsWith("f ") })
    }

    @Test fun pointsWithoutTrianglesRoundTrip() {
        val pts = Mesh(floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f), byteArrayOf(1, 2, 3, 4, 5, 6), IntArray(0))
        val back = MeshFiles.readGlb(ByteArrayInputStream(glb(pts)))
        assertArrayEquals(pts.positions, back.positions, 0f)
        assertArrayEquals(pts.colors, back.colors)
        assertEquals(0, back.triangleCount)
    }

    @Test fun bigMeshWritesQuicklyAndReadsBack() {
        val side = 318 // 317 x 317 squares, 200,978 triangles
        val nv = side * side
        val positions = FloatArray(3 * nv)
        val colors = ByteArray(3 * nv)
        for (r in 0 until side) for (c in 0 until side) {
            val i = r * side + c
            positions[3 * i] = c * 0.002f
            positions[3 * i + 1] = 0.01f * sin(r * 0.1f) * sin(c * 0.13f)
            positions[3 * i + 2] = r * 0.002f
            colors[3 * i] = r.toByte(); colors[3 * i + 1] = c.toByte(); colors[3 * i + 2] = (r + c).toByte()
        }
        val tris = IntArray(6 * (side - 1) * (side - 1))
        var k = 0
        for (r in 0 until side - 1) for (c in 0 until side - 1) {
            val a = r * side + c; val b = a + 1; val d = a + side; val e = d + 1
            tris[k++] = a; tris[k++] = d; tris[k++] = b
            tris[k++] = b; tris[k++] = d; tris[k++] = e
        }
        val mesh = Mesh(positions, colors, tris)
        assertTrue(mesh.triangleCount >= 200_000)

        val t0 = System.nanoTime()
        val glbBytes = glb(mesh)
        val t1 = System.nanoTime()
        val objOut = ByteArrayOutputStream()
        MeshFiles.writeObj(mesh, objOut)
        val t2 = System.nanoTime()
        val back = MeshFiles.readGlb(ByteArrayInputStream(glbBytes))
        val t3 = System.nanoTime()
        println("MeshFiles big mesh: ${mesh.vertexCount} vertices, ${mesh.triangleCount} triangles; " +
            "GLB ${glbBytes.size} bytes in ${(t1 - t0) / 1_000_000} ms, OBJ ${objOut.size()} bytes in ${(t2 - t1) / 1_000_000} ms, " +
            "read GLB in ${(t3 - t2) / 1_000_000} ms")
        assertTrue("writing took ${(t2 - t0) / 1_000_000} ms", t2 - t0 < 3_000_000_000L)

        assertEquals(mesh.vertexCount, back.vertexCount)
        assertEquals(mesh.triangleCount, back.triangleCount)
        assertArrayEquals(mesh.triangles, back.triangles)
        assertArrayEquals(mesh.colors, back.colors)
        val objText = objOut.toString("UTF-8")
        var vCount = 0; var fCount = 0
        for (line in objText.lineSequence()) { if (line.startsWith("v ")) vCount++ else if (line.startsWith("f ")) fCount++ }
        assertEquals(mesh.vertexCount, vCount)
        assertEquals(mesh.triangleCount, fCount)
    }
}
