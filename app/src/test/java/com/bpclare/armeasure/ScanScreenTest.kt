// A saved scan on an item (Bryan, Nov 29): opening it, tapping two points on the model, saving the measurement,
// Back to the item, and deleting it (restorable). The 3D drawing itself needs a phone; taps, the line and saving run here.
package com.bpclare.armeasure

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bpclare.armeasure.data.Scan
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.scan.Mesh
import com.bpclare.armeasure.scan.MeshFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class ScanScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var store: Store
    private lateinit var itemId: String

    /** A 60 x 60 cm panel facing +Z (toward the viewer), n x n squares. */
    private fun panel(n: Int = 20): Mesh {
        val pos = FloatArray((n + 1) * (n + 1) * 3)
        val col = ByteArray(pos.size) { 0x60 }
        for (j in 0..n) for (i in 0..n) {
            val k = 3 * (j * (n + 1) + i)
            pos[k] = -0.3f + 0.6f * i / n; pos[k + 1] = -0.3f + 0.6f * j / n; pos[k + 2] = 0f
        }
        val tri = ArrayList<Int>()
        for (j in 0 until n) for (i in 0 until n) {
            val a = j * (n + 1) + i; val b = a + 1; val c = a + n + 1; val d = c + 1
            tri += listOf(a, b, d, a, d, c)
        }
        return Mesh(pos, col, tri.toIntArray())
    }

    @Before fun seed() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        File(ctx.filesDir, "items").deleteRecursively()
        File(ctx.filesDir, "checklists.json").delete()
        store = Store(File(ctx.filesDir, "items"))
        itemId = store.create("Bench seat (demo)", null).id
        val mesh = panel()
        store.file(itemId, "s-x.glb").outputStream().use { MeshFiles.writeGlb(mesh, it, "Seat back") }
        store.update(itemId) { it.copy(scans = listOf(Scan("x", "Seat back", "s-x.glb", mesh.vertexCount, mesh.triangleCount, 1))) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
    }

    @After fun close() = scenario.close()

    private fun back() {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun openScan() {
        compose.onNodeWithText("Bench seat (demo)").performClick()
        compose.onNodeWithText("Seat back").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Tap two points", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun twoTapsOnTheModelSaveAMeasurementOnTheScan() {
        openScan()
        // Two taps a little either side of the middle of the model area (the panel fills the middle of the view).
        compose.onRoot().performTouchInput { click(Offset(width * 0.35f, height * 0.33f)) }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { click(Offset(width * 0.65f, height * 0.33f)) }
        // Taps can land before the model's surface index is ready (a big scan takes seconds): the line must still come.
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Along the surface · straight", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Save measurement").performClick()
        compose.waitForIdle()
        val m = store.get(itemId)!!.live.single()
        assertEquals("x", m.scanId)
        assertTrue(m.meters!! > 0.05)
        // On a flat panel, along the surface equals straight.
        assertEquals(com.bpclare.armeasure.geo.distance(m.points.first(), m.points.last()), m.meters!!, 0.002)
    }

    // A real scan is large: its surface index takes a while, and taps made before it is ready must still get the line.
    @Test fun tapsBeforeABigScanIsReadyStillGetTheLine() {
        val big = panel(260) // about 135,000 triangles
        store.file(itemId, "s-x.glb").outputStream().use { MeshFiles.writeGlb(big, it, "Seat back") }
        openScan()
        compose.onRoot().performTouchInput { click(Offset(width * 0.35f, height * 0.33f)) }
        compose.onRoot().performTouchInput { click(Offset(width * 0.65f, height * 0.33f)) }
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Along the surface · straight", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun backFromAScanGoesToTheItem() {
        openScan()
        back()
        compose.onNodeWithText("Scans").assertExists()
        compose.onNodeWithText("Tap two points", substring = true).assertDoesNotExist()
    }

    @Test fun aDeletedScanCanBeRestored() {
        openScan()
        compose.onNodeWithText("⋯").performClick()
        compose.onNodeWithText("Delete scan").performClick()
        compose.waitForIdle()
        assertTrue(store.get(itemId)!!.liveScans.isEmpty())
        compose.onAllNodesWithText("Restore").onFirst().performClick()
        compose.waitForIdle()
        assertEquals(1, store.get(itemId)!!.liveScans.size)
    }
}
