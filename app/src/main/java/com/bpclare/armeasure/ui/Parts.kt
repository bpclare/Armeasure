// The pieces every screen is built from (the Nov 29 look): the top bar (Back, title, ⋯ menu), the bottom bar with the
// main action under the thumb, the main and second buttons, the tape readout, status dots, progress, list cards.
package com.bpclare.armeasure.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.geo.LengthUnit
import com.bpclare.armeasure.geo.fmtLength

/** One entry in a ⋯ menu. footer: a quiet line at the bottom (the build), not a button. */
class MenuEntry(val label: String, val danger: Boolean = false, val onClick: () -> Unit)

/** The top bar: Back (48 dp), the title in tape print, and the ⋯ menu or a text action. */
@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    menu: List<MenuEntry> = emptyList(),
    footer: String? = null,
    action: Pair<String, () -> Unit>? = null,
) {
    var open by remember { mutableStateOf(false) }
    val l = looks()
    Row(
        Modifier.fillMaxWidth().background(l.paper).statusBarsPadding().heightIn(min = 56.dp).padding(start = if (onBack != null) 2.dp else 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onBack).semantics { contentDescription = "Back" }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = l.ink)
            }
        }
        Text(
            title, Modifier.weight(1f).padding(vertical = 8.dp), color = l.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontFamily = Tape, fontWeight = FontWeight.Bold, fontSize = if (title.length > 22) 21.sp else 25.sp, lineHeight = if (title.length > 22) 23.sp else 28.sp,
        )
        if (action != null) {
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = action.second).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text(action.first, color = l.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
        if (menu.isNotEmpty()) {
            Box {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable { open = true }.semantics { contentDescription = "More" }, contentAlignment = Alignment.Center) {
                    Text("⋯", color = l.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                DropdownMenu(open, { open = false }, shape = RoundedCornerShape(14.dp), containerColor = l.surface) {
                    menu.forEach { e ->
                        DropdownMenuItem(
                            { Text(e.label, fontSize = 16.sp, color = if (e.danger) l.danger else l.ink) },
                            onClick = { open = false; e.onClick() },
                            modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 200.dp),
                        )
                    }
                    if (footer != null) {
                        HorizontalDivider(color = l.line)
                        Text(footer, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = l.muted, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

/** The bottom bar: the main action under the thumb, above the phone's own buttons. */
@Composable
fun BottomBar(content: @Composable RowScope.() -> Unit) {
    val l = looks()
    Column(Modifier.fillMaxWidth().background(l.surface)) {
        HorizontalDivider(color = l.line)
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** The main action: tape yellow, black ink, 56 dp. sub: a second line (what Measure next will measure). */
@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, sub: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Blade, contentColor = BladeInk, disabledContainerColor = looks().line, disabledContentColor = looks().muted),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    ) {
        if (sub == null) Text(text, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
            Text(sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A second action beside the main one: outlined, 56 dp. */
@Composable
fun SecondButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color? = null, onClick: () -> Unit) {
    val l = looks()
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, l.line), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = l.surface, contentColor = color ?: l.ink),
    ) { Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, softWrap = false) }
}

/** A short label over a group ("Car seat checklist"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = 2.dp, top = 8.dp), color = looks().muted, fontWeight = FontWeight.Bold, fontSize = 14.sp)

/** Quiet explanatory text. */
@Composable
fun Muted(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = looks().muted, fontSize = 15.sp)

/** Rows grouped on one surface with thin lines between them. */
@Composable
fun ListCard(modifier: Modifier = Modifier, rows: List<@Composable ColumnScope.() -> Unit>) {
    val l = looks()
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(l.surface)) {
        rows.forEachIndexed { i, row ->
            if (i > 0) HorizontalDivider(color = l.line)
            row()
        }
    }
}

/** A list row: 64 dp at least, the whole row tappable. */
@Composable
fun ListRow(onClick: (() -> Unit)?, background: Color = Color.Transparent, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(background).let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

enum class Status { DONE, NEXT, TODO }

/** Measured (a green check), next (an ink ring), or still to do (a faint ring). */
@Composable
fun StatusDot(status: Status) {
    val l = looks()
    Canvas(Modifier.size(28.dp).semantics { contentDescription = when (status) { Status.DONE -> "Measured"; Status.NEXT -> "Next"; Status.TODO -> "Not measured" } }) {
        val r = size.minDimension / 2
        when (status) {
            Status.DONE -> {
                drawCircle(l.done, r)
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(size.width * 0.29f, size.height * 0.52f); lineTo(size.width * 0.43f, size.height * 0.66f); lineTo(size.width * 0.72f, size.height * 0.34f)
                }
                drawPath(p, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.6.dp.toPx()))
            }
            Status.NEXT -> drawCircle(l.ink, r - 2.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
            Status.TODO -> drawCircle(l.line, r - 2.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()))
        }
    }
}

/** A progress bar in the measured green. */
@Composable
fun Progress(fraction: Float, height: Dp = 6.dp, modifier: Modifier = Modifier) {
    val l = looks()
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(l.line)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height).background(l.done))
    }
}

/** "24¼ in" as its number and unit, so the number can be big and the unit small. */
fun splitLength(m: Double, unit: LengthUnit): Pair<String, String> {
    val s = fmtLength(m, unit)
    val i = s.lastIndexOf(' ')
    return if (i > 0) s.substring(0, i) to s.substring(i + 1) else s to ""
}

/** A length in tape print: the number big, the unit small and quiet. */
@Composable
fun TapeNumber(m: Double, unit: LengthUnit, size: Int = 24, color: Color? = null) {
    val (n, u) = splitLength(m, unit)
    Row(verticalAlignment = Alignment.Bottom) {
        Text(n, color = color ?: looks().ink, fontFamily = Tape, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = size.sp)
        Spacer(Modifier.width(2.dp))
        Text(u, color = (color ?: looks().muted).copy(alpha = if (color != null) 0.8f else 1f), fontFamily = Tape, fontWeight = FontWeight.SemiBold, fontSize = (size * 0.6).sp, modifier = Modifier.padding(bottom = (size * 0.06).dp))
    }
}

/** A strip of tape blade: yellow with ink ticks every 8 dp, longer every 16 and 64. */
@Composable
fun TapeBlade(modifier: Modifier = Modifier, height: Dp = 26.dp) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        drawRect(Blade)
        val step = 8.dp.toPx()
        var x = 0f
        var k = 0
        while (x <= size.width) {
            val len = when { k % 8 == 0 -> 0.55f; k % 2 == 0 -> 0.36f; else -> 0.2f } * size.height
            val w = if (k % 8 == 0) 2.dp.toPx() else 1.2.dp.toPx()
            drawLine(BladeInk, Offset(x, 0f), Offset(x, len), strokeWidth = w)
            x += step
            k++
        }
    }
}

/** The big readout on a measurement: the number first, a line under it, the tape below. */
@Composable
fun Readout(m: Double, unit: LengthUnit, sub: String) {
    val l = looks()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(l.surface)) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp)) {
            TapeNumber(m, unit, size = 64)
            Text(sub, color = l.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        }
        TapeBlade()
    }
}
