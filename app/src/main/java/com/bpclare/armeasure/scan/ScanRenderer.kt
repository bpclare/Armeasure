// THE SCAN'S FRAME LOOP (the GL thread). Each frame: the camera picture; every other frame, when the fusion worker is
// free, the phone's raw depth (millimeters and confidence) and the camera picture (for color) are copied out and
// handed to the worker, which fuses them into the Tsdf with the camera's pose. A ScanSnap goes to the screen: tracking,
// the matrices to draw the "already scanned" points, how far the surface at the center is.
package com.bpclare.armeasure.scan

import android.media.Image
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import com.bpclare.armeasure.ar.BackgroundRenderer
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import java.nio.ByteOrder
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** One frame's view of the scan for the screen. coverage: x,y,z of 1 cm cells where fine detail was captured.
 *  livePos / liveEdges: the shape as it forms (coarse level), drawn as a wireframe like the Quest's room scan. */
class ScanSnap(
    val tracking: Boolean,
    val status: String?,
    val view: FloatArray,
    val proj: FloatArray,
    val w: Int,
    val h: Int,
    val coverage: FloatArray,
    val cells: Int,
    val distM: Double?,
    val fast: Boolean,
    val livePos: FloatArray = FloatArray(0),
    val liveEdges: IntArray = IntArray(0),
    /** Share of recent depth the scan could use (about the last 2 seconds), and how many frames that covers. */
    val usable: Float = 1f,
    val usableFrames: Int = 0,
)

class ScanRenderer(
    private val volume: ScanVolume,
    private val worker: ExecutorService,
    private val publish: (ScanSnap) -> Unit,
) : GLSurfaceView.Renderer {
    @Volatile var session: Session? = null
    @Volatile var rotation = 0
    @Volatile var scanning = true
    /** The scan's log (Bryan, Nov 29): each fused frame and tracking changes are noted. */
    @Volatile var log: ScanLog? = null
    private var wasTracking: Boolean? = null
    @Volatile private var geometryChanged = false
    @Volatile private var coverage = FloatArray(0)
    @Volatile private var cells = 0
    @Volatile private var livePos = FloatArray(0)
    @Volatile private var liveEdges = IntArray(0)
    @Volatile private var usable = 1f
    @Volatile private var usableFrames = 0
    private var lastLive = 0L
    private val busy = AtomicBoolean(false)
    private val bg = BackgroundRenderer()
    private var w = 0
    private var h = 0
    private var frameNo = 0L
    private var lastCoverage = 0L

    fun displayChanged() { geometryChanged = true }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        bg.create()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        w = width
        h = height
        geometryChanged = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        if (geometryChanged) {
            s.setDisplayGeometry(rotation, w, h)
            geometryChanged = false
        }
        s.setCameraTextureName(bg.textureId)
        val frame = try { s.update() } catch (e: Exception) { return }
        val camera = frame.camera
        bg.draw(frame)
        val tracking = camera.trackingState == TrackingState.TRACKING
        if (wasTracking != tracking) {
            log?.event(if (tracking) "Tracking" else "Tracking lost: ${camera.trackingFailureReason}")
            wasTracking = tracking
        }
        val view = FloatArray(16)
        val proj = FloatArray(16)
        camera.getViewMatrix(view, 0)
        camera.getProjectionMatrix(proj, 0, 0.05f, 20f)
        val dist = if (tracking) frame.hitTest(w / 2f, h / 2f).firstOrNull()?.distance?.toDouble() else null
        if (tracking && scanning && frameNo++ % 2 == 0L && busy.compareAndSet(false, true)) {
            if (!grab(frame)) busy.set(false)
        }
        publish(
            ScanSnap(
                tracking, if (tracking) null else statusOf(camera.trackingFailureReason), view, proj, w, h, coverage, cells, dist,
                fast = !tracking && camera.trackingFailureReason == TrackingFailureReason.EXCESSIVE_MOTION,
                livePos = livePos, liveEdges = liveEdges, usable = usable, usableFrames = usableFrames,
            ),
        )
    }

    /** Copies the raw depth, its confidence and the camera picture, and hands them to the worker. False when not ready. */
    private fun grab(frame: Frame): Boolean {
        val depth: Image
        try { depth = frame.acquireRawDepthImage16Bits() } catch (e: Exception) { return false }
        var conf: Image? = null
        var cam: Image? = null
        try {
            conf = runCatching { frame.acquireRawDepthConfidenceImage() }.getOrNull()
            cam = runCatching { frame.acquireCameraImage() }.getOrNull()
            val dw = depth.width
            val dh = depth.height
            val mm = ShortArray(dw * dh)
            val dp = depth.planes[0]
            val db = dp.buffer.order(ByteOrder.LITTLE_ENDIAN)
            for (v in 0 until dh) for (u in 0 until dw) mm[v * dw + u] = db.getShort(v * dp.rowStride + u * dp.pixelStride)
            val confidence = conf?.let { c ->
                val cp = c.planes[0]
                val cb = cp.buffer
                ByteArray(dw * dh) { i -> cb.get((i / dw) * cp.rowStride + (i % dw) * cp.pixelStride) }
            }
            val rgb = cam?.let { colorAt(it, dw, dh) }
            val intr = frame.camera.imageIntrinsics
            val f = intr.focalLength
            val c = intr.principalPoint
            val dims = intr.imageDimensions
            val sx = dw.toFloat() / dims[0]
            val sy = dh.toFloat() / dims[1]
            val pose = FloatArray(16)
            frame.camera.pose.toMatrix(pose, 0)
            val df = DepthFrame(dw, dh, mm, confidence, f[0] * sx, f[1] * sy, c[0] * sx, c[1] * sy)
            worker.execute {
                try {
                    val t0 = System.currentTimeMillis()
                    volume.integrate(df, pose, rgb?.let { a -> { u: Int, v: Int -> a[v * dw + u] } })
                    cells = volume.coveredCells
                    // Live warning when little depth comes through (Bryan, Nov 29: "Yes, with the likely fix").
                    val share = ScanVolume.usableShare(df, volume.coarse)
                    usable = if (usableFrames == 0) share else usable * 0.9f + share * 0.1f
                    usableFrames++
                    log?.frame(df, pose, rgb, System.currentTimeMillis() - t0, cells)
                    val now = System.currentTimeMillis()
                    if (now - lastCoverage > 400) {
                        coverage = volume.fineCoverage(25_000)
                        lastCoverage = now
                    }
                    // The shape as it forms, every 1.5 s (Bryan, Nov 29: "scan like this to get the shape").
                    if (now - lastLive > 1500) {
                        val m = volume.liveMesh()
                        liveEdges = ScanVolume.edges(m)
                        livePos = m.positions
                        lastLive = now
                    }
                } finally {
                    busy.set(false)
                }
            }
            return true
        } catch (e: Exception) {
            return false
        } finally {
            depth.close()
            conf?.close()
            cam?.close()
        }
    }

    /** The camera picture's color at each depth pixel (YUV to RGB, packed 0xRRGGBB). */
    private fun colorAt(img: Image, dw: Int, dh: Int): IntArray {
        val y = img.planes[0]; val u = img.planes[1]; val v = img.planes[2]
        val yb = y.buffer; val ub = u.buffer; val vb = v.buffer
        val cw = img.width; val ch = img.height
        return IntArray(dw * dh) { i ->
            val px = ((i % dw) * cw / dw).coerceIn(0, cw - 1)
            val py = ((i / dw) * ch / dh).coerceIn(0, ch - 1)
            val yy = (yb.get(py * y.rowStride + px * y.pixelStride).toInt() and 0xFF) - 16
            val cx = px / 2; val cy = py / 2
            val uu = (ub.get(cy * u.rowStride + cx * u.pixelStride).toInt() and 0xFF) - 128
            val vv = (vb.get(cy * v.rowStride + cx * v.pixelStride).toInt() and 0xFF) - 128
            val r = (1.164f * yy + 1.596f * vv).toInt().coerceIn(0, 255)
            val g = (1.164f * yy - 0.392f * uu - 0.813f * vv).toInt().coerceIn(0, 255)
            val b = (1.164f * yy + 2.017f * uu).toInt().coerceIn(0, 255)
            (r shl 16) or (g shl 8) or b
        }
    }

    private fun statusOf(r: TrackingFailureReason) = when (r) {
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark. Turn on more light."
        TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too fast. Slow down."
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "Aim at something with more detail."
        TrackingFailureReason.CAMERA_UNAVAILABLE -> "The camera is busy in another app."
        else -> "Move the phone slowly side to side to start."
    }
}
