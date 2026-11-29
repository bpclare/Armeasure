// The Smooth the curve switch on a traced measurement (Bryan, Nov 29): both numbers shown, the switch saves at once,
// and the number that counts follows it.
package com.bpclare.armeasure

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.data.Measurement
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.geo.traceLength
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SmoothSwitchTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var store: Store
    private lateinit var itemId: String

    @Before fun seed() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        File(ctx.filesDir, "items").deleteRecursively()
        File(ctx.filesDir, "checklists.json").delete()
        store = Store(File(ctx.filesDir, "items"))
        itemId = store.create("Round ottoman (demo)", null).id
        val ring = List(8) { k -> val t = 2 * Math.PI * k / 8; V3(0.3 * Math.cos(t), 0.3 * Math.sin(t), -1.0) }
        store.update(itemId) {
            it.copy(measurements = listOf(Measurement("t", "Top edge", Kind.PATH, traceLength(ring, true), points = ring, closed = true, smooth = true, createdAt = 1)))
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
    }

    @After fun close() = scenario.close()

    @Test fun theSwitchShowsBothNumbersAndSavesAtOnce() {
        compose.onNodeWithText("Round ottoman (demo)").performClick()
        compose.onNodeWithText("Top edge").performClick()
        compose.onNodeWithText("Smooth the curve").assertExists()
        compose.onNodeWithText("Smoothed", substring = true).assertExists()
        val smoothed = store.get(itemId)!!.live.single().meters!!
        compose.onNodeWithText("Smooth the curve").performClick()
        compose.waitForIdle()
        val m = store.get(itemId)!!.live.single()
        assertFalse(m.smooth)
        assertEquals(m.straightMeters!!, m.meters!!, 1e-12)
        assertTrue(smoothed > m.meters!!)
    }
}
