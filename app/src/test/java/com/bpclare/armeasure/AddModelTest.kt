// "Add a 3D file" on an item (Bryan, Dec 12: the Creality Pika's files): the menu opens the phone's file picker, a picked
// file becomes a scan that opens with its size, the file's units can be changed (the model and its lengths follow), and
// Back closes the units box before leaving the scan.
package com.bpclare.armeasure

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.scan.MeshFiles
import com.bpclare.armeasure.scan.ModelStore
import com.bpclare.armeasure.ui.addFrom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class AddModelTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var store: Store
    private lateinit var itemId: String
    private lateinit var ctx: Context

    /** A Pika-style export: a 300 x 40 x 25 mm box (a hammer, roughly) as text STL. */
    private fun hammerStl(): File {
        val c = listOf(
            listOf(0, 0, 0), listOf(300, 0, 0), listOf(300, 40, 0), listOf(0, 40, 0),
            listOf(0, 0, 25), listOf(300, 0, 25), listOf(300, 40, 25), listOf(0, 40, 25),
        )
        val quads = listOf(listOf(0, 3, 2, 1), listOf(4, 5, 6, 7), listOf(0, 1, 5, 4), listOf(2, 3, 7, 6), listOf(1, 2, 6, 5), listOf(3, 0, 4, 7))
        val f = File(ctx.cacheDir, "Hammer.stl")
        f.writeText(buildString {
            append("solid hammer\n")
            for (q in quads) for (t in listOf(listOf(q[0], q[1], q[2]), listOf(q[0], q[2], q[3]))) {
                append("facet normal 0 0 0\nouter loop\n"); t.forEach { append("vertex ${c[it].joinToString(" ")}\n") }; append("endloop\nendfacet\n")
            }
            append("endsolid\n")
        })
        return f
    }

    @Before fun seed() {
        ctx = ApplicationProvider.getApplicationContext()
        File(ctx.filesDir, "items").deleteRecursively()
        File(ctx.filesDir, "checklists.json").delete()
        store = Store(File(ctx.filesDir, "items"))
        itemId = store.create("Hammer (demo)", null).id
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
    }

    @After fun close() = scenario.close()

    private fun back() {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theMenuOpensTheFilePicker() {
        compose.onNodeWithText("Hammer (demo)").performClick()
        compose.onNodeWithText("⋯").performClick()
        compose.onNodeWithText("Add a 3D file").performClick()
        compose.waitForIdle()
        var started: Intent? = null
        scenario.onActivity { started = shadowOf(it).nextStartedActivity }
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started?.action)
    }

    @Test fun aPickedFileBecomesAScanWithItsSizeAndUnitsThatCanBeChanged() {
        // What the picker hands back, run as the screen does.
        val scanId = addFrom(ctx, store, itemId, Uri.fromFile(hammerStl()), "Hammer.stl")

        compose.onNodeWithText("Hammer (demo)").performClick()
        compose.onNodeWithText("Hammer").performClick()
        waitFor("Tap two points")
        compose.onNodeWithText("read in millimeters", substring = true).assertExists()
        compose.onNodeWithText("Size 11¾ × 1½ × 1 in", substring = true).assertExists() // 300 x 40 x 25 mm

        // The file turns out to be in centimeters: the box says so, Back closes it first.
        compose.onNodeWithText("⋯").performClick()
        compose.onNodeWithText("The file's units").performClick()
        compose.onNodeWithText("Centimeters").assertExists()
        back()
        compose.onNodeWithText("Centimeters").assertDoesNotExist()
        compose.onNodeWithText("Tap two points", substring = true).assertExists()

        compose.onNodeWithText("⋯").performClick()
        compose.onNodeWithText("The file's units").performClick()
        compose.onNodeWithText("Centimeters").performClick()
        compose.onNodeWithText("Use these").performClick()
        waitFor("read in centimeters")
        val scan = store.get(itemId)!!.scans.single { it.id == scanId }
        assertEquals("CM", scan.units)
        val size = ModelStore.size(store.file(itemId, scan.file).inputStream().use { MeshFiles.readGlb(it) })
        assertEquals(3.0, size[0], 1e-6)

        back()
        compose.onNodeWithText("Scans").assertExists()
        assertTrue(store.file(itemId, scan.source!!).isFile)
    }
}
