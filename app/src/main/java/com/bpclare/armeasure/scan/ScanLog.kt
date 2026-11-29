// A SCAN'S LOG (Bryan, Nov 29: "Let's log what's going on so you can read it and we can make judgements"; answered
// "Stats plus a depth recording", "Save to Downloads only"). While scanning, every fused frame adds a line of numbers
// (how much depth came through, how sure the phone was, distances, how fast the phone moved, timing), events (pause,
// tracking lost, finish) are noted, and every few frames the raw depth, confidence, color and pose are recorded so the
// scan can be replayed off the phone (ScanRecording.read) to tune the fusion. At the end it becomes a ZIP: log.txt to
// read, log.json, recording.bin. Pure Java IO: no Android, so it is unit tested.
package com.bpclare.armeasure.scan

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.acos
import kotlin.math.sqrt

/** Stats for one fused frame. */
class FrameStats(
    val t: Long, val w: Int, val h: Int, val valid: Int, val lowConfidence: Int, val outOfRange: Int, val noDepth: Int,
    val medianDepth: Double, val nearDepth: Double, val farDepth: Double, val speed: Double, val turn: Double,
    val integrateMs: Long, val cells: Int, val recorded: Boolean,
)

class ScanLog(
    private val dir: File,
    private val info: Map<String, String>,
    private val tsdf: Tsdf,
    /** Record every n-th fused frame, at most maxRecorded of them. */
    private val recordEvery: Int = 3,
    private val maxRecorded: Int = 200,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val start = clock()
    private val frames = ArrayList<FrameStats>()
    private val events = ArrayList<Pair<Long, String>>()
    private var recorder: DataOutputStream? = null
    private var recorded = 0
    private var fused = 0
    private var lastPose: FloatArray? = null
    private var lastT = 0L

    init {
        dir.mkdirs()
        recorder = DataOutputStream(File(dir, ScanRecording.FILE).outputStream().buffered(1 shl 16)).also { ScanRecording.writeHeader(it) }
    }

    @Synchronized fun event(text: String) { events += (clock() - start) to text }

    /** One fused frame: its numbers, and (every few frames) the frame itself. rgb: packed 0xRRGGBB per depth pixel, or null. */
    @Synchronized fun frame(frame: DepthFrame, pose: FloatArray, rgb: IntArray?, integrateMs: Long, cells: Int) {
        val t = clock() - start
        var valid = 0; var low = 0; var range = 0; var none = 0
        val depths = FloatArray(frame.depthMm.size)
        var n = 0
        for (i in frame.depthMm.indices) {
            val mm = frame.depthMm[i].toInt() and 0xFFFF
            if (mm == 0) { none++; continue }
            val d = mm / 1000f
            if (d < tsdf.minDepth || d > tsdf.maxDepth) { range++; continue }
            val c = frame.confidence?.let { it[i].toInt() and 0xFF } ?: 255
            if (c < tsdf.minConfidence) { low++; continue }
            valid++
            depths[n++] = d
        }
        val sorted = depths.copyOf(n).also { it.sort() }
        fun pct(p: Double) = if (n == 0) 0.0 else sorted[((n - 1) * p).toInt()].toDouble()
        val prev = lastPose
        val dt = (t - lastT).coerceAtLeast(1) / 1000.0
        val speed = if (prev == null) 0.0 else sqrt(sq(pose[12] - prev[12]) + sq(pose[13] - prev[13]) + sq(pose[14] - prev[14])) / dt
        val turn = if (prev == null) 0.0 else Math.toDegrees(angleBetween(prev, pose)) / dt
        lastPose = pose.copyOf()
        lastT = t
        val record = fused % recordEvery == 0 && recorded < maxRecorded
        fused++
        if (record) {
            recorder?.let { ScanRecording.writeFrame(it, t, frame, pose, rgb) }
            recorded++
        }
        frames += FrameStats(t, frame.width, frame.height, valid, low, range, none, pct(0.5), pct(0.05), pct(0.95), speed, turn, integrateMs, cells, record)
    }

    private fun sq(v: Float) = (v * v).toDouble()

    /** The angle between two poses' orientations (radians), from their rotation parts. */
    private fun angleBetween(a: FloatArray, b: FloatArray): Double {
        // trace(Ra^T Rb) = 1 + 2 cos(theta); column-major 3x3 in [0..2],[4..6],[8..10].
        var tr = 0.0
        for (c in 0 until 3) for (r in 0 until 3) tr += a[c * 4 + r] * b[c * 4 + r]
        return acos(((tr - 1) / 2).coerceIn(-1.0, 1.0))
    }

    private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun f2(v: Double) = String.format(Locale.US, "%.2f", v)

    /** The readable summary. */
    @Synchronized fun summary(outcome: String, mesh: Map<String, String>): String = buildString {
        val secs = (clock() - start) / 1000.0
        appendLine("AR Measure scan log")
        info.forEach { (k, v) -> appendLine("$k: $v") }
        appendLine("Outcome: $outcome after ${f1(secs)} s")
        appendLine("Settings: voxel ${f1(tsdf.voxel * 1000.0)} mm, truncation ${f1(tsdf.truncation * 1000.0)} mm, depth ${f2(tsdf.minDepth.toDouble())} to ${f2(tsdf.maxDepth.toDouble())} m, confidence at least ${tsdf.minConfidence}")
        mesh.forEach { (k, v) -> appendLine("Model $k: $v") }
        appendLine()
        if (frames.isEmpty()) { appendLine("No frames were fused."); return@buildString }
        val pixels = frames.sumOf { it.w * it.h }.toDouble()
        fun share(f: (FrameStats) -> Int) = f1(100.0 * frames.sumOf(f) / pixels) + "%"
        appendLine("Frames fused: ${frames.size} (${f1(frames.size / secs.coerceAtLeast(0.1))} a second), recorded: $recorded")
        appendLine("Depth image: ${frames[0].w} x ${frames[0].h}")
        appendLine("Pixels used: ${share { it.valid }} · low confidence ${share { it.lowConfidence }} · outside range ${share { it.outOfRange }} · no depth ${share { it.noDepth }}")
        val med = frames.map { it.medianDepth }.filter { it > 0 }.sorted()
        if (med.isNotEmpty()) appendLine("Distance to what was seen (median of frames): ${f2(med[med.size / 2])} m (nearest frame ${f2(med.first())}, farthest ${f2(med.last())})")
        val sp = frames.drop(1).map { it.speed }.sorted()
        val tn = frames.drop(1).map { it.turn }.sorted()
        if (sp.isNotEmpty()) appendLine("Phone speed: median ${f2(sp[sp.size / 2])} m/s, fastest ${f2(sp.last())} m/s · turning: median ${f1(tn[tn.size / 2])} deg/s, fastest ${f1(tn.last())} deg/s")
        val ms = frames.map { it.integrateMs }.sorted()
        appendLine("Fusing a frame: median ${ms[ms.size / 2]} ms, slowest ${ms.last()} ms")
        appendLine("Surface covered: ${frames.last().cells} cells of 1 cm")
        appendLine()
        appendLine("Events:")
        events.forEach { (t, e) -> appendLine("  ${f1(t / 1000.0)} s  $e") }
    }

    @Synchronized fun json(outcome: String, mesh: Map<String, String>): JSONObject = JSONObject().apply {
        put("outcome", outcome)
        put("info", JSONObject(info))
        put("mesh", JSONObject(mesh))
        put("settings", JSONObject().put("voxel", tsdf.voxel.toDouble()).put("truncation", tsdf.truncation.toDouble()).put("minDepth", tsdf.minDepth.toDouble()).put("maxDepth", tsdf.maxDepth.toDouble()).put("minConfidence", tsdf.minConfidence))
        put("events", JSONArray().apply { events.forEach { (t, e) -> put(JSONObject().put("t", t).put("event", e)) } })
        put("frames", JSONArray().apply {
            frames.forEach { f ->
                put(JSONObject().put("t", f.t).put("w", f.w).put("h", f.h).put("valid", f.valid).put("lowConfidence", f.lowConfidence)
                    .put("outOfRange", f.outOfRange).put("noDepth", f.noDepth).put("medianDepth", f.medianDepth).put("nearDepth", f.nearDepth)
                    .put("farDepth", f.farDepth).put("speed", f.speed).put("turn", f.turn).put("integrateMs", f.integrateMs).put("cells", f.cells).put("recorded", f.recorded))
            }
        })
    }

    /** Closes the recording and writes the whole log as a ZIP: log.txt, log.json, recording.bin. */
    @Synchronized fun finish(outcome: String, mesh: Map<String, String>, out: OutputStream) {
        event(outcome)
        recorder?.close()
        recorder = null
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("log.txt")); z.write(summary(outcome, mesh).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("log.json")); z.write(json(outcome, mesh).toString(1).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry(ScanRecording.FILE)); File(dir, ScanRecording.FILE).inputStream().use { it.copyTo(z) }; z.closeEntry()
        }
    }

    /** Removes the working files. */
    fun discard() {
        runCatching { recorder?.close() }
        dir.deleteRecursively()
    }
}

/** A recorded frame, read back for replay. */
class RecordedFrame(val t: Long, val frame: DepthFrame, val pose: FloatArray, val rgb: IntArray?)

/** The recording's format: "ARMREC1", then per frame: t, w, h, fx, fy, cx, cy, pose[16], depth (w*h shorts),
 *  a confidence flag and bytes, a color flag and r,g,b bytes. Big-endian (DataOutputStream). */
object ScanRecording {
    const val FILE = "recording.bin"
    private const val MAGIC = "ARMREC1"

    fun writeHeader(out: DataOutputStream) = out.writeBytes(MAGIC)

    fun writeFrame(out: DataOutputStream, t: Long, f: DepthFrame, pose: FloatArray, rgb: IntArray?) {
        out.writeLong(t); out.writeInt(f.width); out.writeInt(f.height)
        out.writeFloat(f.fx); out.writeFloat(f.fy); out.writeFloat(f.cx); out.writeFloat(f.cy)
        pose.forEach { out.writeFloat(it) }
        val buf = java.nio.ByteBuffer.allocate(f.depthMm.size * 2)
        buf.asShortBuffer().put(f.depthMm)
        out.write(buf.array())
        val c = f.confidence
        out.writeBoolean(c != null)
        if (c != null) out.write(c)
        out.writeBoolean(rgb != null)
        if (rgb != null) {
            val b = ByteArray(rgb.size * 3)
            for (i in rgb.indices) { b[3 * i] = (rgb[i] shr 16).toByte(); b[3 * i + 1] = (rgb[i] shr 8).toByte(); b[3 * i + 2] = rgb[i].toByte() }
            out.write(b)
        }
    }

    fun read(input: InputStream): List<RecordedFrame> {
        val d = DataInputStream(input.buffered(1 shl 16))
        val magic = ByteArray(MAGIC.length)
        d.readFully(magic)
        require(String(magic) == MAGIC) { "Not a scan recording" }
        val out = ArrayList<RecordedFrame>()
        while (true) {
            val t = try { d.readLong() } catch (e: java.io.EOFException) { break }
            val w = d.readInt(); val h = d.readInt()
            val fx = d.readFloat(); val fy = d.readFloat(); val cx = d.readFloat(); val cy = d.readFloat()
            val pose = FloatArray(16) { d.readFloat() }
            val raw = ByteArray(w * h * 2).also { d.readFully(it) }
            val depth = ShortArray(w * h).also { java.nio.ByteBuffer.wrap(raw).asShortBuffer().get(it) }
            val conf = if (d.readBoolean()) ByteArray(w * h).also { d.readFully(it) } else null
            val rgb = if (d.readBoolean()) {
                val b = ByteArray(w * h * 3).also { d.readFully(it) }
                IntArray(w * h) { i -> ((b[3 * i].toInt() and 0xFF) shl 16) or ((b[3 * i + 1].toInt() and 0xFF) shl 8) or (b[3 * i + 2].toInt() and 0xFF) }
            } else null
            out += RecordedFrame(t, DepthFrame(w, h, depth, conf, fx, fy, cx, cy), pose, rgb)
        }
        return out
    }
}
