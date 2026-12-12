// AN ITEM (the Nov 29 look): progress at the top, the checklist as compact rows with the number big on the right and
// a green check on each one measured, the next one highlighted. The bottom bar: Photo, and Measure next (straight to
// the next step in AR). Rename, Save to phone, Share and Move to Trash are in the ⋯ menu. Deleted measurements and
// photos wait at the bottom with Restore.
package com.bpclare.armeasure.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.bpclare.armeasure.Env
import com.bpclare.armeasure.ar.MeasureActivity
import com.bpclare.armeasure.data.Checklists
import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.data.Measurement
import com.bpclare.armeasure.data.Step
import com.bpclare.armeasure.geo.fmtLength
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ItemScreen(env: Env, id: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = env.store
    val l = looks()
    val item = remember(id, env.version) { store.get(id) }
    if (item == null || item.deletedAt != null) {
        LaunchedEffect(Unit) { env.nav.back() }
        return
    }
    val checklist = env.checklists.get(item.template)
    var notes by remember(id) { mutableStateOf(item.notes) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }

    fun measure(name: String?, kind: Kind?) = ctx.startActivity(MeasureActivity.intent(ctx, id, name, kind))

    // A finished scan opens straight away (Bryan, Nov 29 mockups: Finish scan builds the model).
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val scanId = r.data?.getStringExtra(com.bpclare.armeasure.scan.ScanActivity.RESULT_SCAN)
        env.changed()
        if (r.resultCode == android.app.Activity.RESULT_OK && scanId != null) env.nav.push("scan:$id:$scanId")
    }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending?.let { store.file(id, it) }
        pending = null
        if (ok && f != null && f.length() > 0) {
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { normalizePhoto(f) } }
                store.update(id) { it.copy(photos = it.photos + f.name) }
                env.changed()
            }
        } else {
            f?.delete()
        }
    }

    fun takePhoto() {
        val f = store.newPhotoFile(id, "p")
        pending = f.name
        takePicture.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f))
    }

    fun export(share: Boolean) {
        scope.launch {
            val fresh = store.get(id) ?: return@launch
            val r = withContext(Dispatchers.IO) {
                runCatching { if (share) Exports.shareIntent(ctx, store, fresh) else Exports.saveToDownloads(ctx, store, fresh) }
            }
            r.onSuccess { if (it is android.content.Intent) ctx.startActivity(it) else toast("Saved to $it") }
                .onFailure { toast("Couldn't export: ${it.message}") }
        }
    }

    fun trashItem() {
        store.trash(id)
        env.changed()
        env.nav.back()
        env.undoable("${item.name} moved to Trash") { store.restore(id) }
    }

    val addModel = rememberAddModel(env, id)
    val next = Checklists.nextStep(item, checklist)
    Scaffold(
        containerColor = l.paper,
        topBar = {
            TopBar(
                item.name, onBack = { env.nav.back() },
                menu = listOf(
                    MenuEntry("Rename") { env.nav.push("rename:$id") },
                    MenuEntry("Add a 3D file") { addModel() },
                    MenuEntry("Save to phone") { export(false) },
                    MenuEntry("Share") { export(true) },
                    MenuEntry("Move to Trash", danger = true) { trashItem() },
                ),
            )
        },
        bottomBar = {
            BottomBar {
                SecondButton("Photo", Modifier.weight(0.8f)) { takePhoto() }
                SecondButton("Scan", Modifier.weight(0.8f)) { scanLauncher.launch(com.bpclare.armeasure.scan.ScanActivity.intent(ctx, id)) }
                if (next != null) MainButton("Measure next", Modifier.weight(1.6f), sub = next.name) { measure(next.name, next.kind) }
                else MainButton("Measure", Modifier.weight(1.6f)) { measure(null, null) }
            }
        },
    ) { pad ->
        Centered {
            LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (checklist != null && checklist.steps.isNotEmpty()) {
                    val done = checklist.steps.count { Checklists.measured(item, it) != null }
                    item {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(l.surface).padding(14.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text("$done", fontFamily = Tape, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 32.sp)
                                Text(" of ${checklist.steps.size} measured", fontFamily = Tape, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, color = l.muted, modifier = Modifier.padding(bottom = 2.dp))
                            }
                            Progress(done.toFloat() / checklist.steps.size, height = 10.dp, modifier = Modifier.padding(top = 10.dp))
                        }
                    }
                    scansSection(env, item) { env.nav.push("scan:$id:$it") }
                    item { SectionLabel("${checklist.name} checklist") }
                    item {
                        ListCard(rows = checklist.steps.map { step ->
                            {
                                val m = Checklists.measured(item, step)
                                StepRow(step, m, isNext = step == next, env = env) {
                                    if (m != null) env.nav.push("m:$id:${m.id}") else measure(step.name, step.kind)
                                }
                            }
                        })
                    }
                }
                if (checklist == null || checklist.steps.isEmpty()) scansSection(env, item) { env.nav.push("scan:$id:$it") }
                val others = item.live.filter { !Checklists.isStep(checklist, it.name) }
                if (others.isNotEmpty()) {
                    item { SectionLabel(if (checklist != null) "Other measurements" else "Measurements") }
                    item { ListCard(rows = others.map { m -> { MeasurementRow(m, env) { env.nav.push("m:$id:${m.id}") } } }) }
                } else if (checklist == null) {
                    item { Muted("Nothing measured yet. Tap Measure to start.", Modifier.padding(4.dp)) }
                }
                item { SectionLabel("Photos") }
                item {
                    if (item.photos.isEmpty()) Muted("No photos yet. Tap Photo to add one.", Modifier.padding(start = 4.dp))
                    else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(item.photos) { p ->
                            Thumb(store.file(id, p), Modifier.size(96.dp).testTag("photo:$p"), description = "Photo of ${item.name}") { env.nav.push("photo:$id:$p") }
                        }
                    }
                }
                item { SectionLabel("Notes") }
                item {
                    OutlinedTextField(
                        notes,
                        { v ->
                            notes = v
                            store.update(id) { it.copy(notes = v) }
                        },
                        modifier = Modifier.fillMaxWidth(), minLines = 3, shape = RoundedCornerShape(12.dp),
                        placeholder = { Text("Material, color, stitching, anything for the maker") },
                    )
                }
                if (item.deletedMeasurements.isNotEmpty() || item.deletedPhotos.isNotEmpty() || item.deletedScans.isNotEmpty()) {
                    item { SectionLabel("Deleted (can be restored)") }
                    items(item.deletedMeasurements, key = { "del:" + it.id }) { m ->
                        DeletedRow("${m.name}: ${m.meters?.let { fmtLength(it, env.unit) } ?: "not measured"}") {
                            store.update(id) { it.copy(measurements = it.measurements.map { x -> if (x.id == m.id) x.copy(deletedAt = null) else x }) }
                            env.changed()
                        }
                    }
                    items(item.deletedScans, key = { "dels:" + it.id }) { sc ->
                        DeletedRow("Scan: ${sc.name}") {
                            store.update(id) { it.copy(scans = it.scans.map { x -> if (x.id == sc.id) x.copy(deletedAt = null) else x }) }
                            env.changed()
                        }
                    }
                    items(item.deletedPhotos, key = { "delp:$it" }) { p ->
                        DeletedRow("A photo", store.file(id, p)) {
                            store.update(id) { it.copy(photos = it.photos + p, deletedPhotos = it.deletedPhotos - p) }
                            env.changed()
                        }
                    }
                }
            }
        }
    }
}

/** The item's scans (Bryan, Nov 29: several per item): one row each, tap to open it. */
private fun androidx.compose.foundation.lazy.LazyListScope.scansSection(env: Env, item: com.bpclare.armeasure.data.Item, open: (String) -> Unit) {
    if (item.liveScans.isEmpty()) return
    item { SectionLabel("Scans") }
    item {
        val l = looks()
        val fmt = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
        ListCard(rows = item.liveScans.map<com.bpclare.armeasure.data.Scan, @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit> { sc ->
            {
                ListRow({ open(sc.id) }) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(l.muted),
                        contentAlignment = Alignment.Center,
                    ) { Text("3D", color = l.paper, fontWeight = FontWeight.Bold) }
                    Column(Modifier.weight(1f)) {
                        Text(sc.name, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                        val n = item.live.count { it.scanId == sc.id }
                        Text("${fmt.format(java.util.Date(sc.createdAt))} · " + if (n == 0) "none measured yet" else "$n measured on it", color = l.muted, fontSize = 14.sp)
                    }
                    Text("›", color = l.muted, fontSize = 26.sp)
                }
            }
        })
    }
}

@Composable
private fun DeletedRow(label: String, photo: File? = null, onRestore: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (photo != null) {
            Thumb(photo, Modifier.size(40.dp))
            Spacer(Modifier.size(10.dp))
        }
        Text(label, Modifier.weight(1f), color = looks().muted)
        TextButton(onClick = onRestore, modifier = Modifier.padding(start = 4.dp)) { Text("Restore", fontWeight = FontWeight.Bold) }
    }
}

/** What a measurement is, in a few words: "Line · photo", "Trace · closed loop". */
private fun kindWords(kind: Kind, m: Measurement?) = if (m?.scanId != null) {
    "On the scan · " + if (m.kind == Kind.PATH) "along the surface" else "straight"
} else buildList {
    add(if (kind == Kind.PATH) "Trace" else "Line")
    if (m?.closed == true) add("closed loop")
    if (m?.photo != null) add("photo")
}.joinToString(" · ")

@Composable
private fun StepRow(step: Step, m: Measurement?, isNext: Boolean, env: Env, onClick: () -> Unit) {
    val l = looks()
    ListRow(onClick, background = if (isNext) l.nextTint else androidx.compose.ui.graphics.Color.Transparent) {
        StatusDot(if (m != null) Status.DONE else if (isNext) Status.NEXT else Status.TODO)
        Column(Modifier.weight(1f)) {
            Text(step.name, fontWeight = FontWeight.Medium, fontSize = 16.sp)
            val sub = if (m != null || step.hint.isBlank()) kindWords(step.kind, m) else "${kindWords(step.kind, null)} · ${step.hint}"
            Text(sub, color = l.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val v = m?.meters
        if (v != null) Column(horizontalAlignment = Alignment.End) {
            TapeNumber(v, env.unit)
            if (m.tapeMeters != null) Text("tape", color = l.muted, fontSize = 12.sp)
        } else if (isNext) {
            Text("Next", Modifier.clip(RoundedCornerShape(8.dp)).background(Blade).padding(horizontal = 8.dp, vertical = 2.dp), color = BladeInk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun MeasurementRow(m: Measurement, env: Env, onClick: () -> Unit) {
    ListRow(onClick) {
        StatusDot(Status.DONE)
        Column(Modifier.weight(1f)) {
            Text(m.name, fontWeight = FontWeight.Medium, fontSize = 16.sp)
            Text(kindWords(m.kind, m), color = looks().muted, fontSize = 14.sp, maxLines = 1)
        }
        m.meters?.let { TapeNumber(it, env.unit) }
    }
}
