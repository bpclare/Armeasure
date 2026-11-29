// The AR screen's controls, drawn over the camera: the name and help at the top, the instruction line, the live
// length, the mode switch and the Undo / Save / Photo + Save row at the bottom. Stateless (MeasureActivity passes the
// frame's Snap and the screen's state in), so the screenshot tour can draw it over a still photo.
package com.bpclare.armeasure.ar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.geo.LengthUnit
import com.bpclare.armeasure.geo.fmtLength
import com.bpclare.armeasure.ui.Green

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
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onDone) { Text(if (replace) "Cancel" else "Done") }
                Spacer(Modifier.padding(4.dp))
                Box(
                    Modifier.weight(1f).background(Color(0xCC000000), RoundedCornerShape(10.dp))
                        .clickable(enabled = !replace, onClick = onName).padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column {
                        Text(u.name + if (!replace) "  ✎" else "", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Color.White)
                        u.hint?.let { Text(it, fontSize = 12.sp, color = Color(0xFFCCCCCC)) }
                    }
                }
                Spacer(Modifier.padding(4.dp))
                FilledTonalButton(onClick = onHelp) { Text("?", fontWeight = FontWeight.Bold) }
            }
            Spacer(Modifier.padding(4.dp))
            Text(
                words,
                color = if (u.error != null) Color(0xFFFFB4A9) else Color.White,
                fontSize = 15.sp,
                modifier = Modifier.background(Color(0xB3000000), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            if (s != null && s.points.isNotEmpty()) {
                val v = s.totalM + if (!s.complete || s.kind == Kind.PATH) (s.liveM?.takeIf { s.aim && s.canAdd } ?: 0.0) else 0.0
                Text(
                    fmtLength(v, unit),
                    color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).background(Color(0xB3000000), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 4.dp),
                )
                Spacer(Modifier.padding(6.dp))
            }
            val empty = s?.points.isNullOrEmpty()
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(Kind.LINE to "Line (2 points)", Kind.PATH to "Trace (a curve)").forEachIndexed { i, (k, label) ->
                        SegmentedButton(
                            selected = u.kind == k,
                            onClick = { onMode(k) },
                            enabled = empty && !u.saving,
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(label) }
                    }
                }
                Spacer(Modifier.padding(4.dp))
                // Close loop (Bryan, Nov 29: "Both"): joins the last point to the first, as tapping on the first dot does.
                if (s?.canClose == true && !u.saving) {
                    FilledTonalButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Close loop") }
                    Spacer(Modifier.padding(2.dp))
                }
                val ready = s?.complete == true && !u.saving
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(onClick = onUndo, enabled = !empty && !u.saving, modifier = Modifier.weight(1f)) { Text(if (s?.closed == true) "Open loop" else "Undo") }
                    FilledTonalButton(onClick = { onSave(false) }, enabled = ready, modifier = Modifier.weight(1f)) { Text("Save") }
                    Button(
                        onClick = { onSave(true) }, enabled = ready, modifier = Modifier.weight(1.4f),
                        colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.Black),
                    ) { Text("Photo + Save", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
