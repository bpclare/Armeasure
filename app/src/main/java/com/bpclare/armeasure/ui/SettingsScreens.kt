// SETTINGS (the Nov 29 look): only what is set here, units and checklists. Trash, Help, updates and the build number
// are in Home's ⋯ menu. A checklist opens as a plain list of its measurements; each one opens full screen to change
// (StepScreen). Everything saves as it is changed, so Back never loses anything; a removed measurement stays under
// "Removed" with Restore, and a checklist moved to Trash comes back from Trash.
package com.bpclare.armeasure.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bpclare.armeasure.Env
import com.bpclare.armeasure.data.Checklist
import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.data.Step
import com.bpclare.armeasure.geo.LengthUnit
import java.text.DateFormat
import java.util.Date

/** A list screen: the top bar and a scrolling column, with an optional bottom bar. */
@Composable
fun ListScaffold(
    title: String,
    onBack: () -> Unit,
    menu: List<MenuEntry> = emptyList(),
    bottom: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val l = looks()
    Scaffold(
        containerColor = l.paper,
        topBar = { TopBar(title, onBack = onBack, menu = menu) },
        bottomBar = { bottom?.invoke() },
    ) { pad ->
        Centered {
            LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

/** A row's chevron: it opens something. */
@Composable
private fun Chevron() = Text("›", color = looks().muted, fontSize = 26.sp)

@Composable
fun SettingsScreen(env: Env) {
    val checklists = remember(env.version) { env.checklists.list() }
    ListScaffold("Settings", onBack = { env.nav.back() }) {
        item { SectionLabel("Units") }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                LengthUnit.entries.forEachIndexed { i, u ->
                    SegmentedButton(
                        selected = env.unit == u, onClick = { env.setUnit(u) }, shape = SegmentedButtonDefaults.itemShape(i, 2),
                        modifier = Modifier.heightIn(min = 52.dp),
                    ) { Text(if (u == LengthUnit.IN) "Inches, to the ¼" else "Centimeters", fontSize = 16.sp) }
                }
            }
        }
        item { SectionLabel("Checklists") }
        item {
            ListCard(rows = checklists.map<Checklist, @Composable ColumnScope.() -> Unit> { c ->
                {
                    ListRow({ env.nav.push("checklist:${c.id}") }) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                            Text(measurementsWord(c.steps.size), color = looks().muted, fontSize = 14.sp)
                        }
                        Chevron()
                    }
                }
            } + listOf<@Composable ColumnScope.() -> Unit>({
                ListRow({
                    val c = env.checklists.create("New checklist")
                    env.changed()
                    env.nav.push("checklist:${c.id}")
                }) { Text("+ New checklist", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            }))
        }
        item { Muted("The measurements an item needs, in order. Measuring in AR walks the list.", Modifier.padding(horizontal = 4.dp)) }
        item { SectionLabel("Scanning") }
        item { ScanLogSwitch() }
        item { SurenessChoice() }
    }
}

/** How sure the depth must be (Bryan, Nov 29: "A setting I can change"). Applies to the next scan. */
@Composable
private fun SurenessChoice() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var pick by remember { mutableStateOf(Prefs.depthSureness(ctx)) }
    val all = com.bpclare.armeasure.scan.DepthSureness.entries
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("How sure the depth must be", fontWeight = FontWeight.Medium, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 4.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            all.forEachIndexed { i, s ->
                SegmentedButton(
                    selected = pick == s, onClick = { pick = s; Prefs.setDepthSureness(ctx, s) },
                    shape = SegmentedButtonDefaults.itemShape(i, all.size), modifier = Modifier.heightIn(min = 52.dp),
                ) { Text(s.label, fontSize = 16.sp) }
            }
        }
        Muted(
            "Normal suits this phone. Strict keeps only depth the phone is very sure of: cleaner, but it may build little. " +
                "Loose keeps more: fills more, with more stray bits. Applies to the next scan.",
            Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** Save a log of each scan (Bryan, Nov 29): on to start, while scanning is tuned. */
@Composable
private fun ScanLogSwitch() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var on by remember { mutableStateOf(Prefs.scanLogs(ctx)) }
    ListCard(rows = listOf<@Composable ColumnScope.() -> Unit>({
        ListRow({ on = !on; Prefs.setScanLogs(ctx, on) }) {
            Column(Modifier.weight(1f)) {
                Text("Save a log of each scan", fontWeight = FontWeight.Medium, fontSize = 16.sp)
                Text("To Downloads, AR Measure, Scan logs: what the phone saw, for tuning the scan. About 10 to 20 MB each.", color = looks().muted, fontSize = 14.sp)
            }
            androidx.compose.material3.Switch(checked = on, onCheckedChange = null)
        }
    }))
}

private fun measurementsWord(n: Int) = if (n == 1) "1 measurement" else "$n measurements"

@Composable
fun ChecklistScreen(env: Env, id: String) {
    var c by remember(id, env.version) { mutableStateOf(env.checklists.get(id)) }
    val cur = c
    if (cur == null || cur.deletedAt != null) {
        LaunchedEffect(Unit) { env.nav.back() }
        return
    }
    fun update(f: (Checklist) -> Checklist) {
        val next = f(c ?: return)
        c = next
        env.checklists.save(next)
        env.changed()
    }
    ListScaffold(
        cur.name, onBack = { env.nav.back() },
        menu = listOf(
            MenuEntry("Move checklist to Trash", danger = true) {
                env.checklists.trash(id)
                env.changed()
                env.nav.back()
                env.undoable("${cur.name} moved to Trash") { env.checklists.restore(id) }
            },
        ),
    ) {
        item {
            OutlinedTextField(
                cur.name, { v -> update { it.copy(name = v) } }, singleLine = true, label = { Text("Checklist name") },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
            )
        }
        item { SectionLabel("Measurements, in order") }
        item {
            ListCard(rows = cur.steps.mapIndexed<Step, @Composable ColumnScope.() -> Unit> { i, s ->
                {
                    ListRow({ env.nav.push("step:$id:$i") }) {
                        Text("${i + 1}", Modifier.width(28.dp), fontFamily = Tape, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = looks().muted, textAlign = TextAlign.Center)
                        Column(Modifier.weight(1f)) {
                            Text(s.name, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                            Text(
                                (if (s.kind == Kind.PATH) "Trace" else "Line") + if (s.hint.isNotBlank()) " · ${s.hint}" else "",
                                color = looks().muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Chevron()
                    }
                }
            } + listOf<@Composable ColumnScope.() -> Unit>({
                ListRow({
                    update { it.copy(steps = it.steps + Step("Measurement ${it.steps.size + 1}")) }
                    env.nav.push("step:$id:${cur.steps.size}")
                }) { Text("+ Add measurement", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            }))
        }
        item { Muted("Changes save as you make them. Items already measured keep their numbers.", Modifier.padding(horizontal = 4.dp)) }
        if (cur.removed.isNotEmpty()) {
            item { SectionLabel("Removed (can be restored)") }
            cur.removed.forEachIndexed { i, s ->
                item(key = "r$i") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.name, Modifier.weight(1f), color = looks().muted)
                        TextButton(onClick = { update { x -> x.copy(steps = x.steps + s, removed = x.removed.filterIndexed { k, _ -> k != i }) } }) {
                            Text("Restore", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

/** One measurement on a checklist, full screen: its name, where to measure, line or trace, its place in the list. */
@Composable
fun StepScreen(env: Env, id: String, index: Int) {
    var c by remember(id) { mutableStateOf(env.checklists.get(id)) }
    val cur = c
    val s = cur?.steps?.getOrNull(index)
    if (cur == null || s == null) {
        LaunchedEffect(Unit) { env.nav.back() }
        return
    }
    fun update(f: (Checklist) -> Checklist) {
        val next = f(c ?: return)
        c = next
        env.checklists.save(next)
        env.changed()
    }
    fun set(step: Step) = update { x -> x.copy(steps = x.steps.toMutableList().also { it[index] = step }) }
    fun move(d: Int) {
        val j = index + d
        if (j !in cur.steps.indices) return
        update { x -> x.copy(steps = x.steps.toMutableList().also { val t = it[index]; it[index] = it[j]; it[j] = t }) }
        env.nav.replace("step:$id:$j")
    }
    EditorScaffold("Measurement ${index + 1} of ${cur.steps.size}", onBack = { env.nav.back() }, action = "Done", onAction = { env.nav.back() }) {
        OutlinedTextField(s.name, { set(s.copy(name = it)) }, singleLine = true, label = { Text("Measurement") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
        OutlinedTextField(s.hint, { set(s.copy(hint = it)) }, label = { Text("Where to measure (optional)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
        SectionLabel("How it's measured")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(Kind.LINE to "Straight line", Kind.PATH to "Trace a curve").forEachIndexed { k, (kind, label) ->
                SegmentedButton(selected = s.kind == kind, onClick = { set(s.copy(kind = kind)) }, shape = SegmentedButtonDefaults.itemShape(k, 2), modifier = Modifier.heightIn(min = 52.dp)) {
                    Text(label, fontSize = 16.sp)
                }
            }
        }
        SectionLabel("Place in the list")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondButton("Move up", Modifier.weight(1f), enabled = index > 0) { move(-1) }
            SecondButton("Move down", Modifier.weight(1f), enabled = index < cur.steps.size - 1) { move(1) }
        }
        SecondButton("Remove from the checklist", Modifier.fillMaxWidth(), color = looks().danger) {
            update { x -> x.copy(steps = x.steps.filterIndexed { k, _ -> k != index }, removed = x.removed + s) }
            env.nav.back()
            env.undoable("${s.name} removed") {
                env.checklists.get(id)?.let { x -> env.checklists.save(x.copy(steps = x.steps.toMutableList().also { it.add(index.coerceAtMost(it.size), s) }, removed = x.removed - s)) }
            }
        }
    }
}

@Composable
fun TrashScreen(env: Env) {
    val items = remember(env.version) { env.store.trash() }
    val lists = remember(env.version) { env.checklists.trash() }
    var forever by remember { mutableStateOf<String?>(null) }
    val fmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
    ListScaffold("Trash", onBack = { env.nav.back() }) {
        item { Muted("Deleted items and checklists wait here. Deleted measurements and photos are restored from the bottom of their item.", Modifier.padding(horizontal = 4.dp)) }
        if (items.isEmpty() && lists.isEmpty()) item { Muted("Trash is empty.", Modifier.padding(4.dp)) }
        if (items.isNotEmpty()) {
            item { SectionLabel("Items") }
            item {
                ListCard(rows = items.map { item ->
                    {
                        ListRow(null) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                                Text("Deleted ${fmt.format(Date(item.deletedAt ?: 0))} · ${item.live.size} measured", color = looks().muted, fontSize = 14.sp)
                            }
                            TextButton(onClick = { env.store.restore(item.id); env.changed() }) { Text("Restore", fontWeight = FontWeight.Bold) }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 6.dp)) {
                            TextButton(onClick = { forever = item.id }) { Text("Delete for good", color = looks().danger) }
                        }
                    }
                })
            }
        }
        if (lists.isNotEmpty()) {
            item { SectionLabel("Checklists") }
            item {
                ListCard(rows = lists.map { c ->
                    {
                        ListRow(null) {
                            Text(c.name, Modifier.weight(1f), fontWeight = FontWeight.Medium, fontSize = 16.sp)
                            TextButton(onClick = { env.checklists.restore(c.id); env.changed() }) { Text("Restore", fontWeight = FontWeight.Bold) }
                        }
                    }
                })
            }
        }
    }
    forever?.let { id ->
        val name = items.find { it.id == id }?.name ?: "this item"
        AlertDialog(
            onDismissRequest = { forever = null },
            title = { Text("Delete $name for good?") },
            text = { Text("Its measurements and photos are removed from the phone and can't be restored. Export it first to keep a copy.") },
            confirmButton = { TextButton(onClick = { env.store.deleteForever(id); forever = null; env.changed() }) { Text("Delete for good", color = looks().danger) } },
            dismissButton = { TextButton(onClick = { forever = null }) { Text("Keep it") } },
        )
    }
}

/** The help, in sections (the AR screen's ? shows the first three). */
val HELP: List<Pair<String, String>> = listOf(
    "Measuring" to "Aim the ring in the middle of the screen at where the measurement starts. When it turns green the phone has found the surface: tap anywhere. Aim at the end and tap again.\n\nPick Line or Trace before the first tap. Line is the straight distance between two points, in any direction. Trace adds up the pieces between taps along a curve (over a bolster, round a cushion's front edge): tap every few inches. To go all the way round a shape, come back to the first dot: it lights up and says Tap to close. Close loop does the same; Open loop takes it back.\n\nTraces are smoothed: shaky points are evened out and the corners between taps rounded, so the length follows the curve. On the measurement, Smooth the curve shows both numbers; switch it off to use the straight pieces between your taps.",
    "Scanning" to "On an item, tap Scan and sweep the phone slowly round the seat, 1 to 3 feet away: white triangles show the shape as it forms. For detail (a seam, a bolster edge), bring the phone within about 2 feet of it and hold it there a moment: it turns green, and the model keeps that detail. Fill the gaps, top and sides too. Pause to step round something; Finish scan builds the 3D model. Tap the name at the top to call it Seat back, Cushion, Headrest or anything. An item can hold several scans.\n\nOn a scan, one finger turns the model and two fingers zoom and move it. Tap two points: Along the surface follows the seat's shape between them, like a tape laid over it; Straight is the direct line. Save measurement adds it to the item. The ⋯ menu saves the 3D files (OBJ and GLB) or shares them.\n\nWhile scanning is being tuned, each scan saves a log to Downloads, AR Measure, Scan logs (switch it off in Settings). Attach it in the chat with Claude to have the scan looked at.\n\nKeep the item still: set it down and move the phone around it, not the item. If the line at the top says it is not getting depth, do that and move a little slower. Settings, How sure the depth must be, trades a cleaner model (Strict) for a fuller one (Loose).\n\nA scan from another scanner (the Creality Pika, or any OBJ, STL, PLY or GLB file, or a ZIP holding one): export it from the scanner's app, then on the item tap ⋯, Add a 3D file, and pick it. It joins the item's scans and is measured the same way; the original file is kept and sent with it. Its size shows on the scan: check one length against a tape. If it is off by 10 or 1000 times, ⋯, The file's units. A very big model is thinned to fit the phone, and the scan says how fine the detail kept is.",
    "Getting good numbers" to "Stand 1 to 3 feet away, in good light. When AR starts, move the phone slowly side to side for a few seconds. Hold steady when you tap. Dark, shiny or plain surfaces are harder: aim at a seam or an edge.",
    "Saving" to "Save keeps the number. Photo + Save also keeps the camera picture with the line and the length drawn on. Undo takes the last point back. On a checklist the next measurement comes up on its own; Done goes back to the item. Tap the name at the top to measure something else.",
    "Checklists" to "A checklist is the list of measurements a kind of item needs, in order. On an item, Measure next goes straight to the next one. Change checklists in Settings: tap one, then a measurement to rename it, say where to measure, pick line or trace, move it, or remove it (it can be restored). + New checklist makes your own.",
    "Checking against a tape" to "Open a measurement and type the tape's reading (24, 24.25 or 24 1/4). The app shows how far AR was off and uses the tape's number from then on.",
    "Saving to the phone and sharing" to "On an item, the ⋯ menu has Save to phone (a ZIP in Downloads, AR Measure: a summary, a spreadsheet file and the photos) and Share (the same, by email, Drive or text). Everything else stays only on this phone: uninstalling the app removes it, so save what you want to keep.",
    "Deleting and restoring" to "Nothing is deleted for good by accident. Undo shows right after a delete. A deleted measurement or photo is listed at the bottom of its item with Restore. A deleted item or checklist goes to Trash (Home, ⋯ menu).",
    "The Fold" to "Measuring works with the phone closed or open, upright or sideways.",
    "Updates" to "When a new build is out, Home shows Update ready with Install. The build you have is at the bottom of Home's ⋯ menu.",
)

@Composable
fun HelpScreen(env: Env) {
    ListScaffold("Help", onBack = { env.nav.back() }) {
        HELP.forEach { (title, body) ->
            item { Text(title, fontFamily = Tape, fontWeight = FontWeight.Bold, fontSize = 21.sp, modifier = Modifier.padding(top = 8.dp)) }
            item { Text(body, fontSize = 16.sp, lineHeight = 23.sp) }
        }
    }
}
