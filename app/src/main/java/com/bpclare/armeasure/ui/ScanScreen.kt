// A SCAN, MEASURED ON (Bryan, Nov 29: "Measure along the surface", "Measure later from the saved scan"; mockups
// approved). The model in color: one finger turns it, two fingers zoom and move it. Tap two points: Along the surface
// follows the seat's shape between them (SurfacePath), Straight is the direct line; both numbers show. Save
// measurement adds it to the item, named from the checklist like AR (Undo right after). The ⋯ menu: Rename, Save 3D
// files (OBJ and GLB to Downloads), Share, Delete scan (restorable from the item).
package com.bpclare.armeasure.ui

import android.opengl.GLSurfaceView
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bpclare.armeasure.Env
import com.bpclare.armeasure.data.Checklists
import com.bpclare.armeasure.data.Kind
import com.bpclare.armeasure.data.Measurement
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.geo.distance
import com.bpclare.armeasure.geo.fmtLength
import com.bpclare.armeasure.geo.project
import com.bpclare.armeasure.scan.Hit
import com.bpclare.armeasure.scan.FileUnits
import com.bpclare.armeasure.scan.Mesh
import com.bpclare.armeasure.scan.ModelStore
import com.bpclare.armeasure.scan.MeshFiles
import com.bpclare.armeasure.scan.MeshIndex
import com.bpclare.armeasure.scan.MeshRenderer
import com.bpclare.armeasure.scan.OrbitCamera
import com.bpclare.armeasure.scan.Picking
import com.bpclare.armeasure.scan.SurfacePath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

@Composable
fun ScanScreen(env: Env, itemId: String, scanId: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val l = looks()
    val item = remember(itemId, env.version) { env.store.get(itemId) }
    val scan = item?.scans?.find { it.id == scanId }
    if (item == null || scan == null || scan.deletedAt != null) {
        LaunchedEffect(Unit) { env.nav.back() }
        return
    }
    val mesh by produceState<Mesh?>(null, scan.file, scan.units) {
        value = withContext(Dispatchers.IO) {
            runCatching { env.store.file(itemId, scan.file).inputStream().buffered().use { MeshFiles.readGlb(it) } }.getOrDefault(Mesh.EMPTY)
        }
    }
    val index by produceState<MeshIndex?>(null, mesh) { value = mesh?.let { m -> withContext(Dispatchers.Default) { MeshIndex(m) } } }
    var camera by remember(mesh) { mutableStateOf(mesh?.let { OrbitCamera.framing(it) }) }
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    var hits by remember { mutableStateOf<List<Hit>>(emptyList()) }
    var path by remember { mutableStateOf<List<V3>?>(null) }
    var along by remember { mutableStateOf(true) }
    var renaming by remember { mutableStateOf(false) }
    // A model from another scanner's file (Bryan, Dec 12: the Pika): its size, to check against a tape, and its units.
    var choosingUnits by remember { mutableStateOf(false) }
    val units = scan.units?.let { runCatching { FileUnits.valueOf(it) }.getOrNull() }
    val modelSize = remember(mesh) { mesh?.let { ModelStore.size(it) } }
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val renderer = remember(dark) { MeshRenderer(if (dark) 0x111416 else 0xF2F4F3) }
    LaunchedEffect(mesh) { renderer.mesh = mesh }
    val cam = camera
    if (cam != null) {
        renderer.view = cam.view()
        renderer.proj = cam.projection(size.width, size.height)
    }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    fun tap(at: Offset) {
        val m = mesh ?: return
        val c = camera ?: return
        val (o, d) = c.ray(at.x, at.y, size.width, size.height)
        scope.launch {
            val hit = withContext(Dispatchers.Default) { Picking.ray(m, o, d) } ?: return@launch
            hits = if (hits.size >= 2) listOf(hit) else hits + hit
            path = null
        }
    }

    // The line along the surface, worked out once both taps are in and the model's surface index is ready, in
    // whichever order they arrive (a big scan's index takes a few seconds; a tap must never wait on it forever).
    LaunchedEffect(hits, index) {
        val idx = index ?: return@LaunchedEffect
        if (hits.size == 2 && path == null) {
            val (a, b) = hits
            val p = withContext(Dispatchers.Default) { SurfacePath.between(idx, a, b) }
            if (hits.size == 2 && hits[0] == a && hits[1] == b) path = p
        }
    }

    val straight = if (hits.size == 2) distance(hits[0].point, hits[1].point) else null
    val surface = path?.let { SurfacePath.length(it) }
    val checklist = env.checklists.get(item.template)
    val nextName = Checklists.nextStep(item, checklist)?.name ?: Checklists.defaultName(item)

    fun save() {
        val a = hits.getOrNull(0) ?: return
        val b = hits.getOrNull(1) ?: return
        val p = path
        val m = if (along && p != null) {
            val step = maxOf(1, p.size / 200)
            Measurement(Store.newId(), nextName, Kind.PATH, SurfacePath.length(p), points = p.filterIndexed { i, _ -> i % step == 0 || i == p.size - 1 }, scanId = scanId, createdAt = System.currentTimeMillis())
        } else {
            Measurement(Store.newId(), nextName, Kind.LINE, distance(a.point, b.point), points = listOf(a.point, b.point), scanId = scanId, createdAt = System.currentTimeMillis())
        }
        env.store.update(itemId) { it.copy(measurements = it.measurements + m) }
        env.changed()
        hits = emptyList()
        path = null
        env.undoable("${m.name} saved: ${fmtLength(m.arMeters!!, env.unit)}") {
            env.store.update(itemId) { it.copy(measurements = it.measurements.map { x -> if (x.id == m.id) x.copy(deletedAt = System.currentTimeMillis()) else x }) }
        }
    }

    fun exportFiles(share: Boolean) {
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { if (share) Exports.shareScanIntent(ctx, env.store, item, scan) else Exports.saveScanFiles(ctx, env.store, item, scan) }
            }
            r.onSuccess { if (it is android.content.Intent) ctx.startActivity(it) else toast("Saved to $it") }
                .onFailure { toast("Couldn't save the 3D files: ${it.message}") }
        }
    }

    Scaffold(
        containerColor = l.paper,
        topBar = {
            TopBar(
                scan.name, onBack = { env.nav.back() },
                menu = listOf(
                    MenuEntry("Rename") { renaming = true },
                    *(if (scan.source != null) arrayOf(MenuEntry("The file's units") { choosingUnits = true }) else emptyArray()),
                    MenuEntry("Save 3D files") { exportFiles(false) },
                    MenuEntry("Share") { exportFiles(true) },
                    MenuEntry("Delete scan", danger = true) {
                        env.store.update(itemId) { it.copy(scans = it.scans.map { s -> if (s.id == scanId) s.copy(deletedAt = System.currentTimeMillis()) else s }) }
                        env.changed()
                        env.nav.back()
                        env.undoable("${scan.name} deleted") {
                            env.store.update(itemId) { it.copy(scans = it.scans.map { s -> if (s.id == scanId) s.copy(deletedAt = null) else s }) }
                        }
                    },
                ),
            )
        },
        bottomBar = {
            BottomBar {
                SecondButton("Undo", Modifier.weight(1f), enabled = hits.isNotEmpty()) {
                    hits = hits.dropLast(1)
                    path = null
                }
                MainButton("Save measurement", Modifier.weight(1.7f), sub = nextName, enabled = hits.size == 2 && (!along || path != null)) { save() }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Box(
                Modifier.weight(1f).fillMaxWidth().onSizeChanged { size = it }
                    .pointerInput(mesh) { detectTapGestures { tap(it) } }
                    .pointerInput(mesh) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var moved = 0f
                            while (true) {
                                val e = awaitPointerEvent()
                                val down = e.changes.filter { it.pressed }
                                if (down.isEmpty()) break
                                val c = camera ?: continue
                                if (down.size == 1) {
                                    val d = down[0].positionChange()
                                    moved += hypot(d.x, d.y)
                                    if (moved > 12f) { camera = c.turned(d.x, d.y); down[0].consume() }
                                } else {
                                    val a = down[0]; val b = down[1]
                                    val before = hypot(a.previousPosition.x - b.previousPosition.x, a.previousPosition.y - b.previousPosition.y)
                                    val now = hypot(a.position.x - b.position.x, a.position.y - b.position.y)
                                    val mid = (a.positionChange() + b.positionChange()) / 2f
                                    var next = c.moved(mid.x, mid.y, size.height)
                                    if (before > 1f) next = next.zoomed(now / before)
                                    camera = next
                                    down.forEach { it.consume() }
                                }
                            }
                        }
                    },
            ) {
                if (Build.FINGERPRINT != "robolectric") {
                    AndroidView(
                        factory = { c ->
                            GLSurfaceView(c).apply {
                                setEGLContextClientVersion(3)
                                setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                                setRenderer(renderer)
                                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (mesh == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                // The taps and the surface line, drawn with the same camera as the model.
                Canvas(Modifier.fillMaxSize()) {
                    val c = camera ?: return@Canvas
                    val v = c.view()
                    val p = c.projection(size.width, size.height)
                    fun at(q: V3) = project(q, v, p, size.width.toFloat(), size.height.toFloat())?.let { Offset(it.x, it.y) }
                    val line = if (along) path else if (hits.size == 2) listOf(hits[0].point, hits[1].point) else null
                    line?.zipWithNext()?.forEach { (a, b) ->
                        val pa = at(a); val pb = at(b)
                        if (pa != null && pb != null) {
                            drawLine(Color(0x99141414), pa, pb, strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round)
                            drawLine(Blade, pa, pb, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                    hits.forEach { h ->
                        at(h.point)?.let {
                            drawCircle(Blade, 9.dp.toPx(), it)
                            drawCircle(BladeInk, 9.dp.toPx(), it, style = Stroke(2.5.dp.toPx()))
                        }
                    }
                }
            }
            // The readout: the chosen number big, the other under it.
            Column(Modifier.padding(horizontal = 14.dp)) {
                if (straight != null && (!along || surface != null)) {
                    val shown = if (along) surface!! else straight
                    val other = if (along) "Along the surface · straight ${fmtLength(straight, env.unit)}" else "Straight · along the surface ${surface?.let { fmtLength(it, env.unit) } ?: "working it out"}"
                    Readout(shown, env.unit, other)
                } else {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(l.surface).padding(16.dp)) {
                        Muted(
                            when {
                                mesh == null -> "Loading the scan…"
                                hits.size == 2 -> "Working out the line along the surface…"
                                hits.size == 1 -> "Tap the second point."
                                else -> "Tap two points on the model. One finger turns it, two fingers zoom and move it." +
                                    (if (units != null && modelSize != null) "\n\n" + fileWords(modelSize, units, scan.detailMeters, env.unit) else "")
                            },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(l.surface)) {
                    listOf(true to "Along the surface", false to "Straight").forEach { (k, label) ->
                        Box(
                            Modifier.weight(1f).heightIn(min = 48.dp).background(if (along == k) l.ink else l.surface).clickable { along = k },
                            contentAlignment = Alignment.Center,
                        ) { Text(label, color = if (along == k) l.paper else l.ink, fontWeight = if (along == k) FontWeight.Bold else FontWeight.Medium, fontSize = 16.sp) }
                    }
                }
            }
        }
    }

    FileUnitsBox(env, itemId, scanId, scan.name, units, choosingUnits, onClose = { choosingUnits = false }) { hits = emptyList(); path = null }

    if (renaming) RenameScanDialog(scan.name, onClose = { renaming = false }) { name ->
        env.store.update(itemId) { it.copy(scans = it.scans.map { s -> if (s.id == scanId) s.copy(name = name) else s }) }
        env.changed()
    }
}
