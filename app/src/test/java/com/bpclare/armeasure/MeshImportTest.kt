// Opening other scanners' 3D files (Bryan, Dec 12: the Creality Pika, "Yes, build it now"): every format the Pika saves
// reads to the same model at the right size, big models are thinned to fit the phone, and the units can be corrected.
package com.bpclare.armeasure

import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.data.Measurement
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.scan.FileUnits
import com.bpclare.armeasure.scan.Mesh
import com.bpclare.armeasure.scan.MeshFiles
import com.bpclare.armeasure.scan.MeshImport
import com.bpclare.armeasure.scan.MeshReaders
import com.bpclare.armeasure.scan.ModelStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MeshImportTest {
    @get:Rule val tmp = TemporaryFolder()

    // A box 120 x 40 x 25 (the file's units), like a hammer head: 8 corners, 12 triangles.
    private val corners = listOf(
        floatArrayOf(0f, 0f, 0f), floatArrayOf(120f, 0f, 0f), floatArrayOf(120f, 40f, 0f), floatArrayOf(0f, 40f, 0f),
        floatArrayOf(0f, 0f, 25f), floatArrayOf(120f, 0f, 25f), floatArrayOf(120f, 40f, 25f), floatArrayOf(0f, 40f, 25f),
    )
    private val quads = listOf(intArrayOf(0, 3, 2, 1), intArrayOf(4, 5, 6, 7), intArrayOf(0, 1, 5, 4), intArrayOf(2, 3, 7, 6), intArrayOf(1, 2, 6, 5), intArrayOf(3, 0, 4, 7))
    private val tris = quads.flatMap { q -> listOf(intArrayOf(q[0], q[1], q[2]), intArrayOf(q[0], q[2], q[3])) }

    private fun file(name: String, write: (File) -> Unit) = tmp.newFile(name).also(write)

    private fun obj() = file("box.obj") { f ->
        f.writeText(buildString {
            append("# from a scanner\nmtllib box.mtl\n")
            corners.forEach { append("v ${it[0]} ${it[1]} ${it[2]} 0.8 0.2 0.2\n") }
            append("vt 0 0\nvn 0 0 1\n")
            // Quads, with texture/normal indices, the last one by negative (relative) indices.
            quads.dropLast(1).forEach { q -> append("f " + q.joinToString(" ") { "${it + 1}/1/1" } + "\n") }
            append("f " + quads.last().joinToString(" ") { "${it - 8}" } + "\n")
        })
    }

    private fun stlBinary() = file("box.stl") { f ->
        val bb = ByteBuffer.allocate(84 + 50 * tris.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("solid looks like text but is binary".toByteArray().copyOf(80))
        bb.putInt(tris.size)
        tris.forEach { t -> repeat(3) { bb.putFloat(0f) }; t.forEach { i -> corners[i].forEach { bb.putFloat(it) } }; bb.putShort(0) }
        f.writeBytes(bb.array())
    }

    private fun stlText() = file("box-text.stl") { f ->
        f.writeText(buildString {
            append("solid box\n")
            tris.forEach { t -> append("facet normal 0 0 0\n outer loop\n"); t.forEach { i -> append("  vertex ${corners[i].joinToString(" ")}\n") }; append(" endloop\nendfacet\n") }
            append("endsolid box\n")
        })
    }

    private fun plyText() = file("box.ply") { f ->
        f.writeText(buildString {
            append("ply\nformat ascii 1.0\ncomment Creality\nelement vertex 8\nproperty float x\nproperty float y\nproperty float z\n")
            append("element face 6\nproperty list uchar int vertex_indices\nend_header\n")
            corners.forEach { append("${it[0]} ${it[1]} ${it[2]}\n") }
            quads.forEach { q -> append("4 ${q.joinToString(" ")}\n") }
        })
    }

    private fun plyBinary(order: ByteOrder, name: String) = file(name) { f ->
        val fmt = if (order == ByteOrder.LITTLE_ENDIAN) "binary_little_endian" else "binary_big_endian"
        val head = "ply\nformat $fmt 1.0\nelement vertex 8\nproperty float x\nproperty float y\nproperty float z\nproperty float nx\n" +
            "property uchar red\nproperty uchar green\nproperty uchar blue\nelement face 12\nproperty list uchar int vertex_indices\nend_header\n"
        val bb = ByteBuffer.allocate(8 * 19 + 12 * 13).order(order)
        corners.forEach { c -> c.forEach { bb.putFloat(it) }; bb.putFloat(1f); bb.put(10); bb.put(200.toByte()); bb.put(30) }
        tris.forEach { t -> bb.put(3); t.forEach { bb.putInt(it) } }
        f.writeBytes(head.toByteArray() + bb.array())
    }

    private fun glb() = file("box.glb") { f ->
        val pos = FloatArray(24).also { a -> corners.forEachIndexed { i, c -> c.copyInto(a, 3 * i) } }
        f.outputStream().use { MeshFiles.writeGlb(Mesh(pos, ByteArray(24) { 90 }, tris.flatMap { it.toList() }.toIntArray()), it) }
    }

    private fun sizeOf(m: Mesh) = ModelStore.size(m)

    private fun assertBox(m: Mesh, scale: Double) {
        val s = sizeOf(m)
        assertEquals(0.120 * scale, s[0], 1e-6)
        assertEquals(0.040 * scale, s[1], 1e-6)
        assertEquals(0.025 * scale, s[2], 1e-6)
        assertEquals(8, m.vertexCount)
        assertEquals(12, m.triangleCount)
    }

    @Test fun everyFormatReadsTheSameBoxInMillimeters() {
        for (f in listOf(obj(), stlBinary(), stlText(), plyText(), plyBinary(ByteOrder.LITTLE_ENDIAN, "le.ply"), plyBinary(ByteOrder.BIG_ENDIAN, "be.ply"), glb())) {
            val model = MeshImport.modelIn(f, f.name, tmp.newFolder())
            val survey = MeshImport.survey(model)
            assertEquals(f.name, FileUnits.MM, MeshImport.guessUnits(survey))
            val got = MeshImport.load(model, FileUnits.MM, survey)
            assertBox(got.mesh, 1.0)
            assertNull(f.name, got.detailMeters)
        }
    }

    @Test fun colorsComeThroughAndPlainFilesAreGray() {
        val red = MeshImport.load(MeshImport.modelIn(obj(), "box.obj", tmp.newFolder()), FileUnits.MM).mesh
        assertEquals(0xCC3333, red.color(0))
        val green = MeshImport.load(MeshImport.modelIn(plyBinary(ByteOrder.LITTLE_ENDIAN, "c.ply"), "c.ply", tmp.newFolder()), FileUnits.MM).mesh
        assertEquals(0x0AC81E, green.color(0))
        val plain = MeshImport.load(MeshImport.modelIn(stlBinary(), "box.stl", tmp.newFolder()), FileUnits.MM).mesh
        assertEquals(0xB4B4B4, plain.color(0))
    }

    @Test fun aFileInMetersIsSeenAsMeters() {
        val f = file("small.stl") { out -> out.writeText(stlText().readText().replace(Regex("(\\d+\\.\\d+)")) { (it.value.toDouble() / 1000).toString() }) }
        val model = MeshImport.modelIn(f, f.name, tmp.newFolder())
        assertEquals(FileUnits.M, MeshImport.guessUnits(MeshImport.survey(model)))
    }

    @Test fun aZipIsOpenedAndUnknownFilesAreTurnedAway() {
        val z = tmp.newFile("export.zip")
        ZipOutputStream(z.outputStream()).use { zo ->
            zo.putNextEntry(ZipEntry("readme.txt")); zo.write("hi".toByteArray()); zo.closeEntry()
            zo.putNextEntry(ZipEntry("scan/box.obj")); zo.write(obj().readBytes()); zo.closeEntry()
        }
        assertBox(MeshImport.load(MeshImport.modelIn(z, z.name, tmp.newFolder()), FileUnits.MM).mesh, 1.0)
        try { MeshImport.modelIn(tmp.newFile("a.pdf"), "a.pdf", tmp.newFolder()); fail() } catch (e: IOException) { assertEquals(MeshImport.UNSUPPORTED, e.message) }
        val points = file("points.ply") { it.writeText("ply\nformat ascii 1.0\nelement vertex 2\nproperty float x\nproperty float y\nproperty float z\nend_header\n0 0 0\n1 1 1\n") }
        try { MeshImport.survey(MeshImport.modelIn(points, points.name, tmp.newFolder())); fail() } catch (e: IOException) { assertEquals(MeshReaders.POINTS_ONLY, e.message) }
    }

    /** A wavy sheet 300 x 300 mm of 2 x 400 x 400 = 320,000 triangles, saved as binary STL. */
    private fun bigSheet(): File = file("big.stl") { f ->
        val n = 400
        fun z(i: Int, j: Int) = (8.0 * Math.sin(i / 25.0) * Math.cos(j / 30.0)).toFloat()
        fun p(i: Int, j: Int) = floatArrayOf(i * 300f / n, j * 300f / n, z(i, j))
        val count = 2 * n * n
        f.outputStream().buffered().use { out ->
            val head = ByteBuffer.allocate(84).order(ByteOrder.LITTLE_ENDIAN); head.position(80); head.putInt(count); out.write(head.array())
            val rec = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until n) for (j in 0 until n) {
                for (t in listOf(listOf(p(i, j), p(i + 1, j), p(i + 1, j + 1)), listOf(p(i, j), p(i + 1, j + 1), p(i, j + 1)))) {
                    rec.clear(); repeat(3) { rec.putFloat(0f) }; t.forEach { c -> c.forEach { rec.putFloat(it) } }; rec.putShort(0); out.write(rec.array())
                }
            }
        }
    }

    @Test fun aBigModelIsThinnedToFitAndKeepsItsSize() {
        val model = MeshImport.modelIn(bigSheet(), "big.stl", tmp.newFolder())
        val got = MeshImport.load(model, FileUnits.MM, maxTriangles = 20_000)
        assertTrue("${got.mesh.triangleCount} triangles", got.mesh.triangleCount in 8_000..20_000)
        val d = assertNotNull(got.detailMeters).let { got.detailMeters!! }
        assertTrue("detail $d m", d < 0.01)
        val s = sizeOf(got.mesh)
        assertEquals(0.300, s[0], d)
        assertEquals(0.300, s[1], d)
    }

    @Test fun addingAFileMakesAScanAndTheUnitsCanBeCorrected() {
        val store = Store(tmp.newFolder("items"))
        val item = store.create("Hammer (demo)", null)
        val src = plyText()
        val scan = ModelStore.add(store, item.id, src, "Hammer head.ply", tmp.newFolder("work"), now = 5)
        assertEquals("Hammer head", scan.name)
        assertEquals("MM", scan.units)
        val original = store.file(item.id, scan.source!!)
        assertTrue(original.isFile)
        assertEquals(src.readText(), original.readText())
        assertBox(store.file(item.id, scan.file).inputStream().use { MeshFiles.readGlb(it) }, 1.0)
        assertEquals(listOf(scan), store.get(item.id)!!.liveScans)

        // A length measured on it, then the file turns out to be in centimeters: model and length grow ten times.
        store.update(item.id) {
            it.copy(measurements = listOf(Measurement("m", "Head", Kind.LINE, 0.12, points = listOf(V3(0.0, 0.0, 0.0), V3(0.12, 0.0, 0.0)), createdAt = 6, scanId = scan.id)))
        }
        val cm = ModelStore.setUnits(store, item.id, scan.id, FileUnits.CM, tmp.newFolder("work2"))
        assertEquals("CM", cm.units)
        assertBox(store.file(item.id, scan.file).inputStream().use { MeshFiles.readGlb(it) }, 10.0)
        val m = store.get(item.id)!!.measurements.single()
        assertEquals(1.2, m.arMeters!!, 1e-9)
        assertEquals(1.2, m.points[1].x, 1e-9)
    }

    @Test fun aFileThatCannotBeReadLeavesNothingBehind() {
        val store = Store(tmp.newFolder("items"))
        val item = store.create("Seat (demo)", null)
        val bad = file("broken.obj") { it.writeText("v 0 0 0\nf 1 2 3\n") }
        try { ModelStore.add(store, item.id, bad, "broken.obj", tmp.newFolder("work")); fail() } catch (e: IOException) { }
        assertTrue(store.get(item.id)!!.scans.isEmpty())
        assertEquals(listOf("item.json"), store.dir(item.id).list()!!.filter { !it.startsWith(".") }.sorted())
    }
}
