// The scanning screen's controls over the camera (mockups approved Nov 29): Cancel, the scan's name and ? at the top;
// one instruction line; green dots over everything already scanned; the detail and distance chips; Pause and Finish
// scan at the bottom. Stateless, like ArControls.
package com.bpclare.armeasure.scan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.geo.M_TO_IN
import com.bpclare.armeasure.ui.Blade
import com.bpclare.armeasure.ui.BladeInk
import com.bpclare.armeasure.ui.HELP

private val Scrim = Color(0xB8000000)
private val Dark = Color(0xEB1C1F22)
private val CoverGreen = 0x993DDC84.toInt()
private val WireWhite = 0xB3FFFFFF.toInt()

/** The names a scan usually gets (Bryan, Nov 29: "seat back, cushion, headrest each its own"). */
val SCAN_NAMES = listOf("Seat back", "Cushion", "Headrest", "Armrest")

/** The screen's own state. */
data class ScanUi(val name: String, val number: Int, val paused: Boolean = false, val building: Boolean = false, val message: String? = null, val error: String? = null)

/** Projects scanned points onto the screen: x,y pairs into out, returns how many landed in front of the camera. Pure. */
fun projectPoints(xyz: FloatArray, view: FloatArray, proj: FloatArray, w: Int, h: Int, out: FloatArray): Int {
    var n = 0
    var i = 0
    while (i + 2 < xyz.size) {
        val x = xyz[i]; val y = xyz[i + 1]; val z = xyz[i + 2]
        val vx = view[0] * x + view[4] * y + view[8] * z + view[12]
        val vy = view[1] * x + view[5] * y + view[9] * z + view[13]
        val vz = view[2] * x + view[6] * y + view[10] * z + view[14]
        val vw = view[3] * x + view[7] * y + view[11] * z + view[15]
        val cx = proj[0] * vx + proj[4] * vy + proj[8] * vz + proj[12] * vw
        val cy = proj[1] * vx + proj[5] * vy + proj[9] * vz + proj[13] * vw
        val cw = proj[3] * vx + proj[7] * vy + proj[11] * vz + proj[15] * vw
        i += 3
        if (cw <= 1e-6f) continue
        val sx = (cx / cw + 1) / 2 * w
        val sy = (1 - cy / cw) / 2 * h
        if (sx < 0 || sy < 0 || sx > w || sy > h) continue
        out[2 * n] = sx; out[2 * n + 1] = sy
        n++
    }
    return n
}

/** Every vertex onto the screen: x,y per vertex, NaN when behind the camera. Pure. */
fun projectAll(xyz: FloatArray, view: FloatArray, proj: FloatArray, w: Int, h: Int): FloatArray {
    val out = FloatArray(xyz.size / 3 * 2)
    for (i in 0 until xyz.size / 3) {
        val x = xyz[3 * i]; val y = xyz[3 * i + 1]; val z = xyz[3 * i + 2]
        val vx = view[0] * x + view[4] * y + view[8] * z + view[12]
        val vy = view[1] * x + view[5] * y + view[9] * z + view[13]
        val vz = view[2] * x + view[6] * y + view[10] * z + view[14]
        val vw = view[3] * x + view[7] * y + view[11] * z + view[15]
        val cx = proj[0] * vx + proj[4] * vy + proj[8] * vz + proj[12] * vw
        val cy = proj[1] * vx + proj[5] * vy + proj[9] * vz + proj[13] * vw
        val cw = proj[3] * vx + proj[7] * vy + proj[11] * vz + proj[15] * vw
        if (cw <= 1e-6f) { out[2 * i] = Float.NaN; out[2 * i + 1] = Float.NaN; continue }
        out[2 * i] = (cx / cw + 1) / 2 * w
        out[2 * i + 1] = (1 - cy / cw) / 2 * h
    }
    return out
}

/** The wireframe's lines (x1,y1,x2,y2 per edge) for edges with both ends in front of the camera; returns the count. */
fun wireLines(screen: FloatArray, edges: IntArray, out: FloatArray): Int {
    var n = 0
    var i = 0
    while (i + 1 < edges.size) {
        val a = edges[i]; val b = edges[i + 1]
        i += 2
        val ax = screen[2 * a]; val ay = screen[2 * a + 1]; val bx = screen[2 * b]; val by = screen[2 * b + 1]
        if (ax.isNaN() || bx.isNaN()) continue
        out[4 * n] = ax; out[4 * n + 1] = ay; out[4 * n + 2] = bx; out[4 * n + 3] = by
        n++
    }
    return n
}

/** Shown while the phone sends back little usable depth, as on the hammer scan (1 to 4% usable). */
const val LOW_DEPTH = "Not getting depth. Set the item down, keep it still, and walk the phone slowly around it, 1 to 3 feet away."

/** Little usable depth for the last 2 seconds or so (about 20 fused frames), and the scan is not paused. */
fun lowDepth(s: ScanSnap): Boolean = s.usableFrames >= 20 && s.usable < 0.05f

/** What the instruction line says. */
fun scanWords(s: ScanSnap?, u: ScanUi): String = when {
    u.building -> "Building the model…"
    u.paused -> "Paused. Tap Resume to keep scanning."
    s == null -> "Starting the camera…"
    !s.tracking -> s.status ?: "Move the phone slowly side to side to start."
    lowDepth(s) -> LOW_DEPTH
    s.cells == 0 -> "Aim at the seat from 1 to 3 feet away and move slowly."
    else -> "Move slowly around the seat to build the shape. Get within 2 feet of a spot for detail: it turns green."
}

@Composable
private fun Pill(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Scrim)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Chip(text: String) = Text(
    text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Scrim).padding(horizontal = 12.dp, vertical = 4.dp),
)

@Composable
fun ScanControls(
    s: ScanSnap?,
    u: ScanUi,
    density: Float,
    onCancel: () -> Unit,
    onName: () -> Unit,
    onHelp: () -> Unit,
    onPause: () -> Unit,
    onFinish: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val now = s ?: return@Canvas
            drawIntoCanvas { c ->
                // The shape forming: a white wireframe, like the Quest's room scan.
                if (now.liveEdges.isNotEmpty()) {
                    val screen = projectAll(now.livePos, now.view, now.proj, now.w, now.h)
                    val lines = FloatArray(now.liveEdges.size * 2)
                    val n = wireLines(screen, now.liveEdges, lines)
                    val wire = android.graphics.Paint().apply { color = WireWhite; strokeWidth = 1.2f * density; isAntiAlias = true }
                    c.nativeCanvas.drawLines(lines, 0, 4 * n, wire)
                }
                // Where fine detail has been captured: green.
                if (now.coverage.isNotEmpty()) {
                    val out = FloatArray(now.coverage.size / 3 * 2)
                    val n = projectPoints(now.coverage, now.view, now.proj, now.w, now.h, out)
                    val paint = android.graphics.Paint().apply { color = CoverGreen; strokeWidth = 3f * density; strokeCap = android.graphics.Paint.Cap.ROUND }
                    c.nativeCanvas.drawPoints(out, 0, 2 * n, paint)
                }
            }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(onClick = onCancel) { Text("Cancel", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Scrim).clickable(onClick = onName)
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("${u.name}  ▾", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Scan ${u.number} of this item", color = Color(0xFFD3D8DB), fontSize = 13.sp)
                }
                Pill(Modifier.size(48.dp).semantics { contentDescription = "Help" }, onClick = onHelp) { Text("?", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
            }
            Text(
                u.error ?: u.message ?: scanWords(s, u),
                color = if (u.error != null) Color(0xFFFFB4A9) else Color.White, fontSize = 16.sp,
                modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(Scrim).padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Column(Modifier.weight(1f)) {}
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val d = s?.distM
                if (d != null && !u.paused) {
                    Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip(if (d <= 1.0) "Fine detail" else "Move closer for fine detail")
                        Chip(String.format(java.util.Locale.US, "%.1f ft away", d * M_TO_IN / 12))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onPause, enabled = !u.building, modifier = Modifier.weight(1f).heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Dark, contentColor = Color.White),
                    ) { Text(if (u.paused) "Resume" else "Pause", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                    Button(
                        onClick = onFinish, enabled = !u.building && (s?.cells ?: 0) > 0, modifier = Modifier.weight(1.5f).heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Blade, contentColor = BladeInk, disabledContainerColor = Color(0x99F6C324), disabledContentColor = Color(0x99141414)),
                    ) { Text("Finish scan", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                }
            }
        }
        if (u.building) {
            Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(color = Blade)
                    Text("Building the model…", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** The scan's name, full screen over the camera: the usual names, or type one. Back keeps a typed name. */
@Composable
fun ScanNamePanel(start: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    val back = { if (text.isNotBlank() && text.trim() != start) onPick(text.trim()) else onClose() }
    BackHandler(onBack = back)
    Box(Modifier.fillMaxSize().background(Color(0xF2111315)).safeDrawingPadding()) {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = back) { Text("‹ Back", color = Color.White) }
                Text("What are you scanning?", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
            }
            SCAN_NAMES.forEach { n ->
                Text(n, color = Color.White, fontSize = 17.sp, modifier = Modifier.fillMaxWidth().clickable { onPick(n) }.padding(vertical = 14.dp))
            }
            OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Or type a name") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = { if (text.isNotBlank()) onPick(text.trim()) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Use name") }
        }
    }
}

/** Scanning tips over the camera. Back closes it. */
@Composable
fun ScanHelpPanel(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Color(0xF2111315)).safeDrawingPadding()) {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("‹ Back", color = Color.White) }
                Text("Help", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
            }
            HELP.filter { it.first == "Scanning" || it.first == "Getting good numbers" }.forEach { (title, body) ->
                Text(title, fontWeight = FontWeight.Bold, color = Color.White)
                Text(body, color = Color(0xFFE0E0E0), fontSize = 15.sp)
            }
        }
    }
}
