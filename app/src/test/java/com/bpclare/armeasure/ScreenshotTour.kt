// PICTURES OF EVERY SCREEN, from the real app (Bryan's rule, Nov 24: every mockup sits beside a real screenshot of the
// screen as it is today). Runs only with -Pscreenshots; drives MainActivity on demo data and saves a PNG of each screen
// in light and dark on a phone, and light on the Fold opened up. The AR screen's controls are drawn over a still photo
// (the camera can't run here).
package com.bpclare.armeasure

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bpclare.armeasure.ar.ArControls
import com.bpclare.armeasure.ar.MeasureUi
import com.bpclare.armeasure.ar.Snap
import com.bpclare.armeasure.ar.sayFor
import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.data.Measurement
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.geo.LengthUnit
import com.bpclare.armeasure.geo.M_TO_IN
import com.bpclare.armeasure.geo.Pt
import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.ui.AppTheme
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private val OUT: String? = System.getProperty("screenshots")

private fun save(bmp: Bitmap, name: String) {
    val dir = File(OUT!!).apply { mkdirs() }
    File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

/** The activity's whole window drawn into a picture (software drawing; the screen's own capture hangs here). */
private fun windowShot(activity: android.app.Activity): Bitmap {
    val v = activity.window.decorView
    val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
    v.draw(android.graphics.Canvas(bmp))
    return bmp
}

/** Every window on screen (the activity, plus a menu or a dialog over it), drawn where it sits, dimmed behind a dialog. */
private fun allWindowsShot(activity: android.app.Activity): Bitmap {
    val base = windowShot(activity)
    val c = android.graphics.Canvas(base)
    val wmg = Class.forName("android.view.WindowManagerGlobal")
    val global = wmg.getMethod("getInstance").invoke(null)
    @Suppress("UNCHECKED_CAST")
    val views = wmg.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<android.view.View>
    for (v in views) {
        if (v === activity.window.decorView || v.width == 0) continue
        val lp = v.layoutParams as? android.view.WindowManager.LayoutParams
        if (lp != null && (lp.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) c.drawColor(android.graphics.Color.argb((lp.dimAmount * 255).toInt(), 0, 0, 0))
        val at = IntArray(2).also { v.getLocationOnScreen(it) }
        c.save(); c.translate(at[0].toFloat(), at[1].toFloat()); v.draw(c); c.restore()
    }
    return base
}

private fun resource(name: String): ByteArray = ScreenshotTour::class.java.getResourceAsStream("/demo/$name")!!.readBytes()

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class ScreenshotTour {
    @get:Rule val compose = createEmptyComposeRule()

    @Before fun seed() {
        assumeTrue("screenshots only with -Pscreenshots", OUT != null)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        File(ctx.filesDir, "items").deleteRecursively()
        File(ctx.filesDir, "checklists.json").delete()
        val store = Store(File(ctx.filesDir, "items"))
        fun inches(v: Double) = v / M_TO_IN
        val seat = store.create("2019 F-150 driver seat (demo)", "car_seat", now = 1_764_000_000_000)
        File(store.dir(seat.id), "m-demo.jpg").writeBytes(resource("measured.jpg"))
        File(store.dir(seat.id), "p-demo.jpg").writeBytes(resource("plain.jpg"))
        store.update(seat.id, now = 1_764_400_000_000) {
            it.copy(
                notes = "Gray cloth, double stitch on the bolsters.",
                photos = listOf("p-demo.jpg"),
                measurements = listOf(
                    Measurement("a", "Back height", Kind.LINE, inches(24.25), createdAt = 1, photo = "m-demo.jpg"),
                    Measurement("b", "Back width, top", Kind.LINE, inches(19.5), inches(19.75), createdAt = 2),
                    Measurement("c", "Back width, bottom", Kind.LINE, inches(21.0), createdAt = 3),
                    Measurement("d", "Door outline", Kind.PATH, 0.0, points = List(10) { k -> val t = 2 * Math.PI * k / 10; V3(inches(9.0) * Math.cos(t), inches(20.0) * Math.sin(t), -1.0) }, closed = true, smooth = true, photo = "m-demo.jpg", createdAt = 4).let { it.copy(arMeters = it.straightMeters) },
                ),
            )
        }
        val panel = com.bpclare.armeasure.scan.Mesh(floatArrayOf(0f, 0f, 0f, 0.5f, 0f, 0f, 0f, 0.5f, 0f), ByteArray(9) { 0x60 }, intArrayOf(0, 1, 2))
        store.file(seat.id, "s-demo.glb").outputStream().use { com.bpclare.armeasure.scan.MeshFiles.writeGlb(panel, it) }
        store.update(seat.id, now = 1_764_400_000_000) {
            it.copy(scans = listOf(com.bpclare.armeasure.data.Scan("sd", "Seat back", "s-demo.glb", 3, 1, 1_764_400_000_000), com.bpclare.armeasure.data.Scan("sc", "Cushion", "s-demo.glb", 3, 1, 1_764_400_000_000)))
        }
        store.create("Shop stool cushion (demo)", null, now = 1_764_100_000_000)
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    private fun shot(name: String) {
        compose.waitForIdle()
        scenario.onActivity { save(windowShot(it), name) }
    }

    private fun back() {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** "Add a 3D file" (Bryan, Dec 12: the Pika): the item menu, the opened file with its size, the units box. */
    @Test fun pikaFile() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = Store(File(ctx.filesDir, "items"))
        val item = store.create("Framing hammer (demo)", null, now = 1_765_500_000_000)
        val stl = File(ctx.cacheDir, "Hammer.stl")
        val c = listOf(listOf(0, 0, 0), listOf(330, 0, 0), listOf(330, 32, 0), listOf(0, 32, 0), listOf(0, 0, 28), listOf(330, 0, 28), listOf(330, 32, 28), listOf(0, 32, 28))
        val quads = listOf(listOf(0, 3, 2, 1), listOf(4, 5, 6, 7), listOf(0, 1, 5, 4), listOf(2, 3, 7, 6), listOf(1, 2, 6, 5), listOf(3, 0, 4, 7))
        stl.writeText(buildString {
            append("solid h\n")
            for (q in quads) for (t in listOf(listOf(q[0], q[1], q[2]), listOf(q[0], q[2], q[3]))) { append("facet normal 0 0 0\nouter loop\n"); t.forEach { append("vertex ${c[it].joinToString(" ")}\n") }; append("endloop\nendfacet\n") }
        })
        com.bpclare.armeasure.scan.ModelStore.add(store, item.id, stl, "Framing hammer.stl", File(ctx.cacheDir, "w"), now = 1_765_500_000_000)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        compose.onNodeWithText("Framing hammer (demo)").performClick()
        compose.onNodeWithText("⋯").performClick()
        compose.waitForIdle()
        scenario.onActivity { save(allWindowsShot(it), "pika-01-item-menu") }
        back()
        if (compose.onAllNodesWithText("Framing hammer (demo)").fetchSemanticsNodes().isNotEmpty() && compose.onAllNodesWithText("Scans").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithText("Framing hammer (demo)").performClick()
        }
        compose.onNodeWithText("Framing hammer").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Tap two points", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("pika-02-scan")
        compose.onNodeWithText("⋯").performClick()
        compose.waitForIdle()
        scenario.onActivity { save(allWindowsShot(it), "pika-03-scan-menu") }
        compose.onNodeWithText("The file's units").performClick()
        compose.waitForIdle()
        scenario.onActivity { save(allWindowsShot(it), "pika-04-units") }
    }

    private fun tour(tag: String, full: Boolean = true) {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        shot("$tag-01-home")
        compose.onNodeWithText("2019 F-150 driver seat (demo)").performClick()
        shot("$tag-02-item")
        if (full) {
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Notes"))
            shot("$tag-03-item-lower")
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Back height"))
        }
        compose.onAllNodesWithText("Back height").onFirst().performClick()
        shot("$tag-04-measurement")
        back()
        if (full) {
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Door outline"))
            compose.onNodeWithText("Door outline").performClick()
            shot("$tag-10-trace-smoothed")
            back()
        }
        back()
        compose.onNodeWithText("New item").performClick()
        shot("$tag-05-new-item")
        back()
        compose.onNodeWithText("⋯").performClick()
        compose.onNodeWithText("Settings").performClick()
        shot("$tag-07-settings")
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToNode(androidx.compose.ui.test.hasText("Loose"))
        shot("$tag-07b-settings-scanning")
        if (full) {
            compose.onNodeWithText("Car seat").performClick()
            shot("$tag-08-checklist")
            back()
            back()
            compose.onNodeWithText("⋯").performClick()
            compose.onNodeWithText("Help").performClick()
            shot("$tag-09-help")
        }
        scenario.close()
    }

    @Test fun phoneLight() = tour("phone-light")

    @Test @Config(qualifiers = "w393dp-h852dp-night-xxhdpi")
    fun phoneDark() = tour("phone-dark")

    @Test @Config(qualifiers = "w673dp-h841dp-xhdpi")
    fun foldOpen() = tour("fold-light", full = false)
}

/** The AR screen's controls over a still photo, mid-trace and back at the start, and a finished line. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class ArScreenshotTour {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun ar(name: String, snap: Snap, ui: MeasureUi) {
        assumeTrue("screenshots only with -Pscreenshots", OUT != null)
        val bytes = resource("plain.jpg")
        val photo = BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
        compose.setContent {
            AppTheme(dark = true) {
                Box(Modifier.fillMaxSize()) {
                    Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    ArControls(snap, ui, LengthUnit.IN, 2.75f, sayFor(snap, ui), false, {}, {}, {}, {}, {}, {}, {}, {})
                }
            }
        }
        compose.waitForIdle()
        save(windowShot(compose.activity), name)
    }

    private val w = 1081
    private val h = 2343
    private fun pts(n: Int) = List(n) { V3(it * 0.05, 0.0, -1.0) }
    private fun screen(vararg p: Pair<Float, Float>) = p.map { Pt(it.first, it.second) }

    @Test fun tracing() = ar(
        "ar-01-trace",
        Snap(true, null, true, true, 0.8, Kind.PATH, false, true, pts(6), screen(540f to 900f, 760f to 880f, 860f to 1100f, 820f to 1400f, 560f to 1480f, 420f to 1200f), 1.2, 0.05, w, h),
        MeasureUi("Door outline", Kind.PATH, hint = "Trace all the way round"),
    )

    @Test fun scanning() = scanShot("ar-03-scanning", usable = 1f)

    /** The live warning when little depth comes through (Bryan, Nov 29, after the hammer scan). */
    @Test fun scanningNoDepth() = scanShot("ar-03b-scanning-no-depth", usable = 0.02f)

    private fun scanShot(name: String, usable: Float) {
        assumeTrue("screenshots only with -Pscreenshots", OUT != null)
        val bytes = resource("plain.jpg")
        val photo = BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
        // A patch of "already scanned" points straight ahead of a camera at the origin looking down -Z.
        val pts = ArrayList<Float>()
        for (i in -6..6) for (j in -4..6) { pts += i * 0.01f; pts += j * 0.01f; pts += -0.6f + 0.12f * (i * 0.01f / 0.42f) * (i * 0.01f / 0.42f) * 4 }
        val view = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }
        val proj = FloatArray(16).also { android.opengl.Matrix.perspectiveM(it, 0, 60f, 1081f / 2343f, 0.05f, 20f) }
        // The shape forming: a curved seat-back-like surface, 1.5 cm squares, as the live wireframe.
        val n = 26
        val pos = FloatArray((n + 1) * (n + 1) * 3)
        for (j in 0..n) for (i in 0..n) {
            val u = i.toFloat() / n - 0.5f; val v = j.toFloat() / n - 0.5f
            val k = 3 * (j * (n + 1) + i)
            pos[k] = u * 0.42f; pos[k + 1] = v * 0.6f - 0.05f; pos[k + 2] = -0.62f + 0.12f * u * u * 4 + 0.04f * v
        }
        val tri = ArrayList<Int>()
        for (j in 0 until n) for (i in 0 until n) { val a = j * (n + 1) + i; val b = a + 1; val c = a + n + 1; val d = c + 1; tri += listOf(a, b, d, a, d, c) }
        val live = com.bpclare.armeasure.scan.Mesh(pos, ByteArray(pos.size), tri.toIntArray())
        val snap = com.bpclare.armeasure.scan.ScanSnap(true, null, view, proj, 1081, 2343, pts.toFloatArray(), 4200, 0.55, false,
            livePos = live.positions, liveEdges = com.bpclare.armeasure.scan.ScanVolume.edges(live), usable = usable, usableFrames = 40)
        compose.setContent {
            AppTheme(dark = true) {
                Box(Modifier.fillMaxSize()) {
                    Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    com.bpclare.armeasure.scan.ScanControls(snap, com.bpclare.armeasure.scan.ScanUi("Seat back", 1), 2.75f, {}, {}, {}, {}, {})
                }
            }
        }
        compose.waitForIdle()
        save(windowShot(compose.activity), name)
    }

    @Test fun line() = ar(
        "ar-02-line",
        Snap(true, null, true, true, 0.8, Kind.LINE, false, false, pts(2), screen(300f to 800f, 780f to 1500f), 0.616, null, w, h),
        MeasureUi("Back height", Kind.LINE, hint = "From the seam where the back meets the cushion, straight up to the top of the back"),
    )
}
