// The AR screen's controls, drawn over the camera (the Nov 29 look, approved in the mockups): Done, what is being
// measured and ? at the top; one short instruction line; at the bottom the live length on a strip of tape (black on
// yellow, readable in full sun), the mode (picked before the first tap, then shown as a label), Close loop when a
// trace can close, and Undo / Save / Photo + Save at glove size. Stateless (MeasureActivity passes the frame's Snap
// and the screen's state in), so the screenshot tour can draw it over a still photo.
package com.bpclare.armeasure.ar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.geo.LengthUnit
import com.bpclare.armeasure.ui.Blade
import com.bpclare.armeasure.ui.BladeInk
import com.bpclare.armeasure.ui.TapeBlade
import com.bpclare.armeasure.ui.TapeNumber

private val Scrim = Color(0xB8000000)
private val Dark = Color(0xEB1C1F22)

@Composable
private fun Pill(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Scrim)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** What the mode label says once points are in (the switch would be greyed out and unreadable over the camera). */
internal fun modeWords(s: Snap): String = when {
    s.kind == Kind.LINE -> "Line · ${s.points.size} of 2 points"
    s.closed -> "Loop closed · ${s.points.size} points"
    else -> "Trace · ${s.points.size} points"
}

@Composable
internal fun ArControls(
    s: Snap?,
    u: MeasureUi,
    unit: LengthUnit,
    density: Float,
    words: String,
    replace: Boolean,
    onTap: () -> Unit,
    onDone: () -> Unit,
    onName: () -> Unit,
    onHelp: () -> Unit,
    onMode: (Kind) -> Unit,
    onClose: () -> Unit,
    onUndo: () -> Unit,
    onSave: (photo: Boolean) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onTap() } }) {
            val now = s ?: return@Canvas
            drawIntoCanvas { Overlay.draw(it.nativeCanvas, now, unit, density, live = true) }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(onClick = onDone) { Text(if (replace) "Cancel" else "Done", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Scrim)
                        .clickable(enabled = !replace, onClick = onName).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(u.name + if (!replace) "  ▾" else "", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    u.hint?.let { Text(it, color = Color(0xFFD3D8DB), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                Pill(Modifier.size(48.dp).semantics { contentDescription = "Help" }, onClick = onHelp) {
                    Text("?", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            }
            Text(
                words,
                color = if (u.error != null) Color(0xFFFFB4A9) else Color.White,
                fontSize = 16.sp,
                modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(Scrim).padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Column(Modifier.weight(1f)) {}
            val empty = s?.points.isNullOrEmpty()
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (s != null && !empty) {
                    val v = s.totalM + if (!s.complete || s.kind == Kind.PATH) (s.liveM?.takeIf { s.aim && s.canAdd } ?: 0.0) else 0.0
                    // The live length on a strip of tape.
                    Column(Modifier.align(Alignment.CenterHorizontally).width(IntrinsicSize.Max).widthIn(min = 200.dp).clip(RoundedCornerShape(12.dp)).background(Blade), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp)) { TapeNumber(v, unit, size = 48, color = BladeInk) }
                        TapeBlade(height = 14.dp)
                    }
                    Text(
                        modeWords(s), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(14.dp)).background(Scrim).padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                } else {
                    // Line or Trace, picked before the first tap.
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Scrim).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(Kind.LINE to "Line", Kind.PATH to "Trace a curve").forEach { (k, label) ->
                            val on = u.kind == k
                            Box(
                                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Color.White else Color.Transparent)
                                    .clickable(enabled = !u.saving) { onMode(k) },
                                contentAlignment = Alignment.Center,
                            ) { Text(label, color = if (on) BladeInk else Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                        }
                    }
                }
                // Close loop (Bryan, Nov 29: "Both"): joins the last point to the first, as tapping on the first dot does.
                if (s?.canClose == true && !u.saving) {
                    OutlinedButton(
                        onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(2.dp, Color.White), colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0x73000000), contentColor = Color.White),
                    ) { Text("Close loop", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                }
                val ready = s?.complete == true && !u.saving
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    val dark = ButtonDefaults.buttonColors(containerColor = Dark, contentColor = Color.White, disabledContainerColor = Color(0x991C1F22), disabledContentColor = Color(0x99FFFFFF))
                    Button(onClick = onUndo, enabled = !empty && !u.saving, modifier = Modifier.weight(1f).heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp), colors = dark) {
                        Text(if (s?.closed == true) "Open loop" else "Undo", fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                    }
                    Button(onClick = { onSave(false) }, enabled = ready, modifier = Modifier.weight(1f).heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp), colors = dark) {
                        Text("Save", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Button(
                        onClick = { onSave(true) }, enabled = ready, modifier = Modifier.weight(1.4f).heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Blade, contentColor = BladeInk, disabledContainerColor = Color(0x99F6C324), disabledContentColor = Color(0x99141414)),
                    ) { Text("Photo + Save", fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1) }
                }
            }
        }
    }
}
