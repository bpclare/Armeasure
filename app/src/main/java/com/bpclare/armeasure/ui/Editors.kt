// FULL-SCREEN EDITORS (Bryan's rules: forms full screen with Save; "Back never drops unsaved input"), in the Nov 29
// look: the top bar, the fields, Save (or Create) in the bottom bar. Back keeps what was typed: a new item's name stays
// as a draft for next time; a rename or a measurement's name and tape reading are saved, as Save would.
package com.bpclare.armeasure.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.Env
import com.bpclare.armeasure.ar.MeasureActivity
import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.geo.LengthUnit
import com.bpclare.armeasure.geo.M_TO_IN
import com.bpclare.armeasure.geo.fmtCm
import com.bpclare.armeasure.geo.fmtDiff
import com.bpclare.armeasure.geo.fmtIn
import com.bpclare.armeasure.geo.fmtLength
import com.bpclare.armeasure.geo.parseLength

/** A full-screen editor: the top bar, the fields scrolling, the main action at the bottom (above the keyboard). */
@Composable
fun EditorScaffold(
    title: String,
    onBack: () -> Unit,
    action: String,
    onAction: () -> Unit,
    menu: List<MenuEntry> = emptyList(),
    content: @Composable () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l = looks()
    Scaffold(
        containerColor = l.paper,
        topBar = { TopBar(title, onBack = onBack, menu = menu) },
        bottomBar = { Box(Modifier.imePadding()) { BottomBar { MainButton(action, Modifier.weight(1f), onClick = onAction) } } },
    ) { pad ->
        Centered {
            Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
            }
        }
    }
}

private val FieldShape = RoundedCornerShape(12.dp)

@Composable
fun NewItemScreen(env: Env, draftName: String, draftChecklist: String?, onDraft: (String, String?) -> Unit, onCreate: (String, String?) -> Unit) {
    val checklists = remember(env.version) { env.checklists.list() }
    var name by rememberSaveable { mutableStateOf(draftName) }
    var checklist by rememberSaveable { mutableStateOf(draftChecklist ?: checklists.firstOrNull()?.id) }
    val create = { onCreate(name.trim().ifEmpty { "Item" }, checklist) }
    EditorScaffold("New item", onBack = { onDraft(name, checklist); env.nav.back() }, action = "Create", onAction = create) {
        OutlinedTextField(
            name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = FieldShape,
            label = { Text("Name") }, placeholder = { Text("2019 F-150, driver seat") },
        )
        SectionLabel("Checklist")
        val choices = listOf<Pair<String?, String>>(null to "Free measuring (name each one)") + checklists.map { it.id to it.name }
        ListCard(rows = choices.map { (id, label) ->
            {
                Row(
                    Modifier.fillMaxWidth().selectable(selected = checklist == id, onClick = { checklist = id }).padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = checklist == id, onClick = { checklist = id })
                    Text(label, fontSize = 16.sp)
                }
            }
        })
        Muted("Checklists are changed in Settings.")
    }
}

@Composable
fun RenameScreen(env: Env, id: String) {
    val item = remember(id) { env.store.get(id) }
    var name by rememberSaveable { mutableStateOf(item?.name ?: "") }
    val save = {
        if (name.isNotBlank() && name.trim() != item?.name) {
            env.store.update(id) { it.copy(name = name.trim()) }
            env.changed()
        }
        env.nav.back()
    }
    EditorScaffold("Rename", onBack = save, action = "Save", onAction = save) {
        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), shape = FieldShape)
    }
}

/** A tape figure as typed back into its field: 22 1/4, or 56.5 in centimeters. */
private fun tapeText(m: Double?, unit: LengthUnit) = m?.let {
    if (unit == LengthUnit.IN) fmtIn(it * M_TO_IN).replace("¼", " 1/4").replace("½", " 1/2").replace("¾", " 3/4").trim() else fmtCm(it)
} ?: ""

@Composable
fun MeasurementScreen(env: Env, itemId: String, mid: String) {
    val ctx = LocalContext.current
    val item = remember(itemId, env.version) { env.store.get(itemId) }
    val m = item?.measurements?.find { it.id == mid }
    if (m == null || m.deletedAt != null) {
        LaunchedEffect(Unit) { env.nav.back() }
        return
    }
    val unit = env.unit
    var name by rememberSaveable(mid) { mutableStateOf(m.name) }
    var tape by rememberSaveable(mid) { mutableStateOf(tapeText(m.tapeMeters, unit)) }
    val tapeM = parseLength(tape, unit)

    fun save() {
        val newTape = if (tape.isBlank()) null else tapeM ?: m.tapeMeters
        val newName = name.trim().ifEmpty { m.name }
        if (newName != m.name || newTape != m.tapeMeters) {
            env.store.update(itemId) { it.copy(measurements = it.measurements.map { x -> if (x.id == mid) x.copy(name = newName, tapeMeters = newTape) else x }) }
            env.changed()
        }
    }
    val done = { save(); env.nav.back() }
    val other = if (unit == LengthUnit.IN) LengthUnit.CM else LengthUnit.IN
    val fromTape = tape.isNotBlank() && tapeM != null
    // Smoothing (Bryan, Nov 29): a switch on a trace, both numbers shown; it saves as it is switched.
    var smooth by remember(mid, env.version) { mutableStateOf(m.smooth) }
    val ar = if (smooth && m.smoothable) m.smoothMeters else m.straightMeters
    val shown = (if (fromTape) tapeM else null) ?: ar

    EditorScaffold(
        m.name, onBack = done, action = "Save", onAction = done,
        menu = listOf(
            if (m.scanId != null) MenuEntry("Open the scan") {
                save()
                env.nav.push("scan:$itemId:${m.scanId}")
            } else MenuEntry("Retake in AR") {
                save()
                env.nav.back()
                ctx.startActivity(MeasureActivity.intent(ctx, itemId, m.name, m.kind, replaceId = mid))
            },
            MenuEntry("Delete", danger = true) {
                env.store.update(itemId) { it.copy(measurements = it.measurements.map { x -> if (x.id == mid) x.copy(deletedAt = System.currentTimeMillis()) else x }) }
                env.changed()
                env.nav.back()
                env.undoable("${m.name} deleted") {
                    env.store.update(itemId) { it.copy(measurements = it.measurements.map { x -> if (x.id == mid) x.copy(deletedAt = null) else x }) }
                }
            },
        ),
    ) {
        if (shown != null) {
            val how = listOf(
                fmtLength(shown, other),
                if (m.scanId != null) (if (m.kind == Kind.PATH) "along the surface of the scan" else "straight, on the scan")
                else if (m.kind == Kind.PATH) (if (m.closed) "closed loop, ${m.points.size} points" else "traced, ${m.points.size} points") else "straight line",
                if (fromTape) "from the tape" else if (smooth && m.smoothable) "smoothed, read in AR" else "read in AR",
            ).joinToString(" · ")
            Readout(shown, unit, how)
        }
        if (m.smoothable) {
            val l = looks()
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(l.surface)
                    .toggleable(value = smooth, role = Role.Switch) { on ->
                        smooth = on
                        env.store.update(itemId) { it.copy(measurements = it.measurements.map { x -> if (x.id == mid) x.copy(smooth = on) else x }) }
                        env.changed()
                    }
                    .heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Smooth the curve", fontWeight = FontWeight.Medium, fontSize = 16.sp)
                    Text(
                        "Smoothed ${fmtLength(m.smoothMeters!!, unit)} · straight pieces ${fmtLength(m.straightMeters!!, unit)}",
                        color = l.muted, fontSize = 14.sp,
                    )
                }
                Switch(checked = smooth, onCheckedChange = null)
            }
        }
        if (m.photo != null) {
            Thumb(env.store.file(itemId, m.photo), Modifier.fillMaxWidth().aspectRatio(4f / 3f), maxPx = 1200, description = "Photo of ${m.name}, tap to see it full size") {
                save()
                env.nav.push("photo:$itemId:${m.photo}")
            }
        }
        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), shape = FieldShape)
        OutlinedTextField(
            tape, { tape = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = FieldShape,
            label = { Text("Tape reading, ${if (unit == LengthUnit.IN) "inches" else "centimeters"} (optional)") },
            placeholder = { Text(if (unit == LengthUnit.IN) "24 1/4" else "61.5") },
            isError = tape.isNotBlank() && tapeM == null,
            supportingText = {
                Text(
                    when {
                        tape.isNotBlank() && tapeM == null -> if (unit == LengthUnit.IN) "Type it like 24, 24.25 or 24 1/4." else "Type it like 61 or 61.5."
                        tapeM != null && ar != null -> "AR read ${fmtLength(ar, unit)}, ${fmtDiff(ar - tapeM, unit)} from the tape. The tape's number is used."
                        else -> "Type a tape reading and it replaces the AR number."
                    },
                    fontSize = 14.sp,
                )
            },
        )
    }
}

/** A photo full screen, always dark like the phone's own viewer. Back (or Close) closes only the photo. A plain photo
 *  can be deleted (restorable). */
@Composable
fun PhotoScreen(env: Env, itemId: String, file: String) {
    val item = remember(itemId, env.version) { env.store.get(itemId) }
    val plain = item?.photos?.contains(file) == true
    Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Thumb(env.store.file(itemId, file), Modifier.fillMaxSize(), maxPx = 2400, crop = false, description = "Photo")
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (plain) SecondButton("Delete", Modifier.weight(1f), color = Color(0xFFB3261E)) {
                env.store.update(itemId) { it.copy(photos = it.photos - file, deletedPhotos = it.deletedPhotos + file) }
                env.changed()
                env.nav.back()
                env.undoable("Photo deleted") { env.store.update(itemId) { it.copy(photos = it.photos + file, deletedPhotos = it.deletedPhotos - file) } }
            }
            MainButton("Close", Modifier.weight(1f)) { env.nav.back() }
        }
    }
}
