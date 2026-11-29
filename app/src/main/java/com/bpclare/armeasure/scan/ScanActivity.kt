// SCANNING (Bryan, Nov 29: "Live depth scan in AR Measure"; mockups approved, "Good, ship"). Opened from an item's
// Scan button. Sweep the phone round the seat: the phone's depth is fused into a 3D volume (Tsdf) and green dots show
// what is covered. Pause to step round something; Finish scan builds the model (SurfaceNets), saves it as a GLB in the
// item's folder and adds it to the item's scans, then the item opens it. Cancel or Back asks before throwing a scan
// away. The phone has no depth sensor (Fold 8 Ultra), so depth comes from motion: best 1 to 3 feet away, in good light.
package com.bpclare.armeasure.scan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import com.bpclare.armeasure.data.Scan
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.ui.AppTheme
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.Executors

class ScanActivity : ComponentActivity() {
    companion object {
        private const val ITEM = "item"
        const val RESULT_SCAN = "scan"

        fun intent(ctx: Context, itemId: String) = Intent(ctx, ScanActivity::class.java).putExtra(ITEM, itemId)
    }

    private val store by lazy { Store(File(filesDir, "items")) }
    private val worker = Executors.newSingleThreadExecutor()
    private val sureness by lazy { com.bpclare.armeasure.ui.Prefs.depthSureness(this) }
    private val volume by lazy { ScanVolume(sureness) }
    private lateinit var itemId: String
    private var session: Session? = null
    private var installRequested = false
    private var permissionAsked = false
    private lateinit var surface: GLSurfaceView
    private lateinit var renderer: ScanRenderer
    private val snap = MutableStateFlow<ScanSnap?>(null)
    private var log: ScanLog? = null
    private var logged = false
    private val ui = MutableStateFlow(ScanUi("Scan", 1))

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) ui.update { it.copy(error = "The camera permission is needed to scan. Allow it in Settings, Apps, AR Measure.") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        itemId = intent.getStringExtra(ITEM) ?: run { finish(); return }
        val item = store.get(itemId) ?: run { finish(); return }
        val used = item.liveScans.map { it.name }
        val number = item.liveScans.size + 1
        ui.value = ScanUi(SCAN_NAMES.firstOrNull { it !in used } ?: "Scan $number", number)

        renderer = ScanRenderer(volume, worker) { snap.value = it }
        if (com.bpclare.armeasure.ui.Prefs.scanLogs(this)) {
            log = runCatching {
                ScanLog(
                    File(cacheDir, "scanlogs/${System.currentTimeMillis()}"),
                    linkedMapOf(
                        "App" to "Build ${com.bpclare.armeasure.BuildConfig.VERSION_CODE} · ${com.bpclare.armeasure.BuildConfig.COMMIT}",
                        "Phone" to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}",
                        "Item" to item.name,
                        "Started" to java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()),
                        "Levels" to "shape ${(volume.coarse.voxel * 1000).toInt()} mm to ${volume.coarse.maxDepth} m; detail ${(volume.fine.voxel * 1000).toInt()} mm within ${volume.fine.maxDepth} m (confidence ${volume.fine.minConfidence}+)",
                        "How sure" to "${sureness.label}: shape ${sureness.shape}+, detail ${sureness.detail}+ of 255",
                    ),
                    volume.coarse,
                )
            }.getOrNull()
            renderer.log = log
        }
        renderer.rotation = rotationNow()
        (getSystemService(DISPLAY_SERVICE) as DisplayManager).registerDisplayListener(displays, null)
        surface = GLSurfaceView(this).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        val controls = ComposeView(this).apply { setContent { AppTheme(dark = true) { Screen() } } }
        setContentView(FrameLayout(this).apply {
            addView(surface)
            addView(controls)
        })
    }

    @Suppress("DEPRECATION")
    private fun rotationNow() = windowManager.defaultDisplay.rotation

    private val displays = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            renderer.rotation = rotationNow()
            renderer.displayChanged()
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        renderer.rotation = rotationNow()
        renderer.displayChanged()
    }

    override fun onResume() {
        super.onResume()
        if (session == null) {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                if (!permissionAsked) {
                    permissionAsked = true
                    permission.launch(Manifest.permission.CAMERA)
                }
                return
            }
            try {
                if (ArCoreApk.getInstance().requestInstall(this, !installRequested) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    installRequested = true
                    return
                }
                val s = Session(this)
                if (!s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                    s.close()
                    log?.event("Depth: not supported on this phone")
                    ui.update { it.copy(error = "This phone can't sense depth, so it can't scan. Measuring in AR still works.") }
                    return
                }
                log?.event("Depth: supported; raw depth used")
                s.configure(Config(s).apply {
                    focusMode = Config.FocusMode.AUTO
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                    depthMode = Config.DepthMode.AUTOMATIC
                })
                session = s
            } catch (e: UnavailableException) {
                ui.update { it.copy(error = "AR couldn't start: ${e.message ?: e.javaClass.simpleName}") }
                return
            }
        }
        try {
            session!!.resume()
        } catch (e: CameraNotAvailableException) {
            ui.update { it.copy(error = "The camera isn't available. Close other camera apps and try again.") }
            session = null
            return
        }
        renderer.session = session
        surface.onResume()
    }

    override fun onPause() {
        super.onPause()
        if (session != null) {
            surface.onPause()
            session?.pause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!logged) saveLog("Closed without finishing", emptyMap())
        runCatching { (getSystemService(DISPLAY_SERVICE) as DisplayManager).unregisterDisplayListener(displays) }
        renderer.session = null
        session?.close()
        session = null
        worker.shutdown()
    }

    /** Writes the scan's log to Downloads (once); runs on the fusion worker so it follows the last fused frame. */
    private fun saveLog(outcome: String, mesh: Map<String, String>) {
        val l = log ?: return
        if (logged) return
        logged = true
        val name = "scan-log-${com.bpclare.armeasure.export.ZipExport.safe(ui.value.name)}-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())}.zip"
        val ctx = applicationContext
        val job = Runnable {
            runCatching { com.bpclare.armeasure.ui.Exports.saveScanLog(ctx, name) { out -> l.finish(outcome, mesh, out) } }
            l.discard()
        }
        if (worker.isShutdown) Thread(job).start() else worker.execute(job)
    }

    private fun togglePause() {
        val paused = !ui.value.paused
        renderer.scanning = !paused
        log?.event(if (paused) "Paused" else "Resumed")
        ui.update { it.copy(paused = paused) }
    }

    /** Builds the model on the fusion worker (after any frame still being fused), saves it, and returns to the item. */
    private fun finishScan() {
        renderer.scanning = false
        ui.update { it.copy(building = true, error = null) }
        val name = ui.value.name
        worker.execute {
            val t0 = System.currentTimeMillis()
            val mesh = runCatching { volume.extract() }.getOrNull()
            val buildMs = System.currentTimeMillis() - t0
            log?.event("Finish scan: model built in $buildMs ms, ${mesh?.vertexCount ?: 0} points, ${mesh?.triangleCount ?: 0} triangles")
            if (mesh == null || mesh.triangleCount == 0) {
                runOnUiThread {
                    renderer.scanning = !ui.value.paused
                    ui.update { it.copy(building = false, message = "Nothing solid scanned yet. Keep scanning slowly, 1 to 3 feet away.") }
                }
                return@execute
            }
            val id = Store.newId()
            val file = "s-$id.glb"
            val saved = runCatching {
                store.file(itemId, file).outputStream().buffered().use { MeshFiles.writeGlb(mesh, it, name) }
                store.update(itemId) {
                    it.copy(scans = it.scans + Scan(id, name, file, mesh.vertexCount, mesh.triangleCount, System.currentTimeMillis()))
                }
            }.isSuccess
            runOnUiThread {
                if (!saved) {
                    ui.update { it.copy(building = false, error = "The scan couldn't be saved. Check the phone has free space and try Finish scan again.") }
                    return@runOnUiThread
                }
                saveLog("Finished", meshStats(mesh, buildMs))
                setResult(RESULT_OK, Intent().putExtra(RESULT_SCAN, id))
                finish()
            }
        }
    }

    private fun meshStats(m: Mesh, buildMs: Long): Map<String, String> {
        val p = m.positions
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until m.vertexCount) {
            minX = minOf(minX, p[3 * i]); maxX = maxOf(maxX, p[3 * i]); minY = minOf(minY, p[3 * i + 1]); maxY = maxOf(maxY, p[3 * i + 1])
            minZ = minOf(minZ, p[3 * i + 2]); maxZ = maxOf(maxZ, p[3 * i + 2])
        }
        return linkedMapOf(
            "points" to "${m.vertexCount}", "triangles" to "${m.triangleCount}", "built in" to "$buildMs ms",
            "size (m)" to String.format(java.util.Locale.US, "%.2f x %.2f x %.2f", maxX - minX, maxY - minY, maxZ - minZ),
        )
    }

    @Composable
    private fun Screen() {
        val s by snap.collectAsState()
        val u by ui.collectAsState()
        var naming by remember { mutableStateOf(false) }
        var helping by remember { mutableStateOf(false) }
        var asking by remember { mutableStateOf(false) }
        val cancel = { if ((s?.cells ?: 0) > 0 && !u.building) asking = true else { saveLog("Cancelled", emptyMap()); finish() } }
        BackHandler(enabled = !naming && !helping && !asking, onBack = cancel)

        ScanControls(
            s, u, resources.displayMetrics.density,
            onCancel = cancel,
            onName = { naming = true },
            onHelp = { helping = true },
            onPause = { togglePause() },
            onFinish = { finishScan() },
        )
        if (naming) ScanNamePanel(u.name, onClose = { naming = false }) { n ->
            naming = false
            ui.update { it.copy(name = n) }
        }
        if (helping) ScanHelpPanel(onClose = { helping = false })
        if (asking) AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Throw away this scan?") },
            text = { Text("What has been scanned so far is not kept.") },
            confirmButton = { TextButton(onClick = { asking = false; saveLog("Cancelled (thrown away)", emptyMap()); finish() }) { Text("Throw away") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep scanning") } },
        )
    }
}
