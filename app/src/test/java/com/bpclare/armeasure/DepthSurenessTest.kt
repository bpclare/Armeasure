// How sure the depth must be, and the live "not getting depth" warning (Bryan, Nov 29, after the hammer scan:
// "A setting I can change", "Yes, with the likely fix").
package com.bpclare.armeasure

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bpclare.armeasure.scan.DepthFrame
import com.bpclare.armeasure.scan.DepthSureness
import com.bpclare.armeasure.scan.LOW_DEPTH
import com.bpclare.armeasure.scan.ScanSnap
import com.bpclare.armeasure.scan.ScanUi
import com.bpclare.armeasure.scan.ScanVolume
import com.bpclare.armeasure.scan.scanWords
import com.bpclare.armeasure.ui.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DepthSurenessTest {
    @get:Rule val compose = createEmptyComposeRule()

    /** A frame like the hammer scan: 0.6 m away, half the pixels scored 20 of 255, half scored 80. */
    private fun frame(): DepthFrame {
        val n = 100
        return DepthFrame(10, 10, ShortArray(n) { 600 }, ByteArray(n) { i -> (if (i < 50) 20 else 80).toByte() }, 10f, 10f, 5f, 5f)
    }

    @Test fun eachSettingUsesWhatItShould() {
        assertEquals(0.0f, ScanVolume.usableShare(frame(), ScanVolume(DepthSureness.STRICT).coarse), 1e-6f)
        assertEquals(0.5f, ScanVolume.usableShare(frame(), ScanVolume(DepthSureness.NORMAL).coarse), 1e-6f)
        assertEquals(1.0f, ScanVolume.usableShare(frame(), ScanVolume(DepthSureness.LOOSE).coarse), 1e-6f)
        // The detail level is stricter than the shape level at every setting.
        DepthSureness.entries.forEach { assert(it.detail > it.shape) }
        // Out of range or no depth never counts.
        val far = DepthFrame(2, 1, shortArrayOf(0, 3000), null, 1f, 1f, 1f, 0.5f)
        assertEquals(0f, ScanVolume.usableShare(far, ScanVolume().coarse), 1e-6f)
    }

    private fun snap(usable: Float, frames: Int) =
        ScanSnap(true, null, FloatArray(16), FloatArray(16), 100, 100, FloatArray(0), 500, 0.6, false, usable = usable, usableFrames = frames)

    @Test fun theWarningShowsOnlyWhenLittleDepthComesThrough() {
        val u = ScanUi("Cushion", 1)
        assertEquals(LOW_DEPTH, scanWords(snap(0.02f, 40), u))
        assertNotEquals(LOW_DEPTH, scanWords(snap(0.30f, 40), u))
        assertNotEquals(LOW_DEPTH, scanWords(snap(0.02f, 5), u)) // too early to tell
        assertNotEquals(LOW_DEPTH, scanWords(snap(0.02f, 40), u.copy(paused = true)))
    }

    @Test fun theSettingIsInSettingsAndSavesAtOnce() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals(DepthSureness.NORMAL, Prefs.depthSureness(ctx))
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("⋯").performClick()
            compose.onNodeWithText("Settings").performClick()
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Loose"))
            compose.onNodeWithText("How sure the depth must be").assertExists()
            compose.onNodeWithText("Loose").performClick()
            compose.waitForIdle()
            assertEquals(DepthSureness.LOOSE, Prefs.depthSureness(ctx))
            assertEquals(DepthSureness.LOOSE.shape, ScanVolume(Prefs.depthSureness(ctx)).coarse.minConfidence)
        }
    }
}
