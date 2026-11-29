// The scan log (Bryan, Nov 29: "Let's log what's going on so you can read it"): the numbers it reports are right, and
// the recording reads back exactly, so a scan can be replayed off the phone.
package com.bpclare.armeasure

import com.bpclare.armeasure.scan.DepthFrame
import com.bpclare.armeasure.scan.ScanLog
import com.bpclare.armeasure.scan.ScanRecording
import com.bpclare.armeasure.scan.Tsdf
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ScanLogTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A 16 x 12 frame: a wall at 0.8 m, a quarter of it low confidence, one row out of range, one row with no depth. */
    private fun frame(): DepthFrame {
        val w = 16; val h = 12
        val d = ShortArray(w * h) { 800 }
        val c = ByteArray(w * h) { 255.toByte() }
        for (i in 0 until w * h / 4) c[i] = 10
        for (u in 0 until w) { d[(h - 1) * w + u] = 4000; d[(h - 2) * w + u] = 0 }
        return DepthFrame(w, h, d, c, 12f, 12f, 8f, 6f)
    }

    private fun pose(x: Float) = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, x, 0f, 0f, 1f)

    @Test fun theLogReportsAndTheRecordingReadsBack() {
        var now = 1_000L
        val tsdf = Tsdf()
        val log = ScanLog(tmp.newFolder("log"), mapOf("Phone" to "Test phone"), tsdf, recordEvery = 3, clock = { now })
        val f = frame()
        val rgb = IntArray(f.width * f.height) { 0x204060 + it }
        log.event("Tracking")
        for (k in 0 until 7) {
            now += 100
            log.frame(f, pose(k * 0.01f), rgb, 20, 100 + k)
        }
        log.event("Paused")
        val out = ByteArrayOutputStream()
        log.finish("Finished", mapOf("points" to "1234"), out)

        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z -> while (true) { val e = z.nextEntry ?: break; files[e.name] = z.readBytes() } }
        assertEquals(setOf("log.txt", "log.json", "recording.bin"), files.keys)

        val text = String(files["log.txt"]!!)
        assertTrue(text, text.contains("Frames fused: 7"))
        assertTrue(text, text.contains("recorded: 3"))
        assertTrue(text, text.contains("Depth image: 16 x 12"))
        // 192 pixels: 48 low confidence, 16 out of range, 16 no depth, 112 used (minus overlaps: the low-confidence
        // rows are the top ones, so none overlap).
        assertTrue(text, text.contains("Pixels used: 58.3%"))
        assertTrue(text, text.contains("low confidence 25.0%"))
        assertTrue(text, text.contains("Phone speed: median 0.10 m/s"))
        assertTrue(text, text.contains("Model points: 1234"))
        assertTrue(text, text.contains("Paused"))
        assertTrue(text, text.contains("Test phone"))

        val json = JSONObject(String(files["log.json"]!!))
        assertEquals(7, json.getJSONArray("frames").length())
        assertEquals(0.8, json.getJSONArray("frames").getJSONObject(0).getDouble("medianDepth"), 1e-6)

        val rec = ScanRecording.read(ByteArrayInputStream(files["recording.bin"]!!))
        assertEquals(3, rec.size)
        assertArrayEquals(f.depthMm, rec[0].frame.depthMm)
        assertArrayEquals(f.confidence, rec[0].frame.confidence)
        assertArrayEquals(rgb, rec[1].rgb)
        assertArrayEquals(pose(0.03f), rec[1].pose, 0f)
        assertEquals(12f, rec[2].frame.fx)
    }
}
