// The arithmetic of measuring in AR, pure (no Android, no ARCore) so it runs in unit tests.
//
// ARCore gives every tapped point as a position in meters in its world space. A LINE is the straight distance between
// two taps; a PATH (a trace) is the sum of the straight pieces between its taps, so tapping along a curve (over a seat's
// bolster, round a cushion's front) comes close to what a tape laid along it reads. Ported from Contrain's window tool
// (web/photos/src/measure/measure.js): the inches, the tape's quarter-inch display and parsing, the projection.
package com.bpclare.armeasure.geo

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sqrt

const val M_TO_IN = 39.37007874

data class V3(val x: Double, val y: Double, val z: Double) {
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun times(k: Double) = V3(x * k, y * k, z * k)
    fun length() = sqrt(x * x + y * y + z * z)
}

/** A point on the screen, in pixels. */
data class Pt(val x: Float, val y: Float)

enum class LengthUnit { IN, CM }

fun distance(a: V3, b: V3) = (a - b).length()

/** The length of the pieces joining the points in order (0 for fewer than two). */
fun pathLength(points: List<V3>) = points.zipWithNext { a, b -> distance(a, b) }.sum()

fun midpoint(a: V3, b: V3) = (a + b) * 0.5

/** Meters to inches, to the nearest quarter. */
fun quarterInches(m: Double) = round(m * M_TO_IN * 4) / 4

private val FRACTIONS = mapOf(1 to "¼", 2 to "½", 3 to "¾")

/** Inches as a tape reads them, to the quarter: 36, 36¼, ¾, -1½. */
fun fmtIn(inches: Double): String {
    val q = round(abs(inches) * 4).toLong()
    val whole = q / 4
    val frac = FRACTIONS[(q % 4).toInt()] ?: ""
    val sign = if (inches < 0 && q > 0) "-" else ""
    val w = if (whole > 0 || frac.isEmpty()) whole.toString() else ""
    return "$sign$w$frac"
}

fun fmtCm(m: Double): String = String.format(Locale.US, "%.1f", m * 100)

/** A length in meters as the chosen unit says it: "22¼ in" or "56.5 cm". */
fun fmtLength(m: Double, unit: LengthUnit) = when (unit) {
    LengthUnit.IN -> "${fmtIn(m * M_TO_IN)} in"
    LengthUnit.CM -> "${fmtCm(m)} cm"
}

/** Both units, the chosen one first: "22¼ in (56.5 cm)". */
fun fmtBoth(m: Double, unit: LengthUnit) = when (unit) {
    LengthUnit.IN -> "${fmtLength(m, LengthUnit.IN)} (${fmtLength(m, LengthUnit.CM)})"
    LengthUnit.CM -> "${fmtLength(m, LengthUnit.CM)} (${fmtLength(m, LengthUnit.IN)})"
}

/** A signed difference as the tape says it: +¼ in, -1 in, 0. */
fun fmtDiff(m: Double, unit: LengthUnit): String {
    val zero = if (unit == LengthUnit.IN) round(m * M_TO_IN * 4) == 0.0 else round(m * 1000) == 0.0
    if (zero) return "0"
    return (if (m > 0) "+" else "") + fmtLength(m, unit)
}

/** A tape reading in inches as typed: 36, 36.25, 36 1/4, 36-1/4, 3/4, 36", 36 in. Null when it is not one. */
fun parseInches(s: String): Double? {
    val t = s.trim().removeSuffix("\"").trim().removeSuffix("in").trim()
    Regex("""^(\d+(?:\.\d+)?)$""").matchEntire(t)?.let { m ->
        val v = m.groupValues[1].toDouble()
        return if (v > 0) v else null
    }
    Regex("""^(?:(\d+)[\s-]+)?(\d+)/(\d+)$""").matchEntire(t)?.let { m ->
        val den = m.groupValues[3].toDouble()
        if (den <= 0) return null
        val v = (m.groupValues[1].ifEmpty { "0" }.toDouble()) + m.groupValues[2].toDouble() / den
        return if (v > 0) v else null
    }
    return null
}

/** A reading in centimeters as typed: 56, 56.5, 56,5, 56.5 cm. Null when it is not one. */
fun parseCm(s: String): Double? {
    val t = s.trim().removeSuffix("cm").trim().replace(',', '.')
    val v = Regex("""^\d+(?:\.\d+)?$""").matchEntire(t)?.value?.toDouble() ?: return null
    return if (v > 0) v else null
}

/** A typed reading in the chosen unit, to meters. */
fun parseLength(s: String, unit: LengthUnit): Double? = when (unit) {
    LengthUnit.IN -> parseInches(s)?.let { it / M_TO_IN }
    LengthUnit.CM -> parseCm(s)?.let { it / 100 }
}

/**
 * A world point onto the screen: { x, y } in pixels of a w × h view, or null behind the camera. view and projection are
 * ARCore's (Camera.getViewMatrix, Camera.getProjectionMatrix), column-major 4 × 4.
 */
fun project(p: V3, view: FloatArray, projection: FloatArray, w: Float, h: Float): Pt? {
    val c = mul(projection, mul(view, doubleArrayOf(p.x, p.y, p.z, 1.0)))
    if (c[3] <= 1e-6) return null
    return Pt(((c[0] / c[3] + 1) / 2 * w).toFloat(), ((1 - c[1] / c[3]) / 2 * h).toFloat())
}

private fun mul(m: FloatArray, v: DoubleArray) =
    DoubleArray(4) { r -> m[r] * v[0] + m[4 + r] * v[1] + m[8 + r] * v[2] + m[12 + r] * v[3] }

/** A trace's length: its pieces, plus the piece back to the start when the loop is closed. */
fun traceLength(points: List<V3>, closed: Boolean) =
    pathLength(points) + if (closed && points.size >= 3) distance(points.last(), points.first()) else 0.0

/** How close the aim must come to a trace's first point to close the loop (Bryan, Nov 29): about an inch in space... */
const val CLOSE_REACH_M = 0.0254
/** ...or this many dp from the first dot on the screen, whichever comes first. */
const val CLOSE_REACH_DP = 28f

/**
 * True when the ring is over a trace's first point, so a tap closes the loop instead of adding a point on top of it
 * (Bryan, Nov 29: "When 2 measurement points are on top of each other when measuring a curve that should complete a
 * circle and close the measurement"). Needs at least 3 points. aim: the 3D point under the ring; first: the first dot
 * on the screen; center: the ring's position; reachPx: CLOSE_REACH_DP in pixels.
 */
fun nearStart(points: List<V3>, aim: V3?, first: Pt?, center: Pt, reachPx: Float): Boolean {
    if (points.size < 3) return false
    if (aim != null && distance(aim, points.first()) <= CLOSE_REACH_M) return true
    if (first == null) return false
    val dx = first.x - center.x
    val dy = first.y - center.y
    return dx * dx + dy * dy <= reachPx * reachPx
}

// SMOOTHING A TRACE (Bryan, Nov 29: "Can we offer to smooth a curve also?"; answered "Both", on by default). Two
// steps. 1) Even out shaky points: one Taubin pass (a step toward the neighbors' middle, then a slightly bigger step
// back, sized so a shape's size is kept: 8 taps round a circle read within 1%, where straight pieces read 2.5% short),
// which removes zigzags without shrinking the shape the way plain averaging does. 2) Round off the corners: a
// centripetal Catmull-Rom curve through the evened-out points, measured along many short pieces. An open trace keeps
// its two ends where they were tapped; a closed loop wraps round. Fewer than 3 points: nothing to smooth.

private const val TAUBIN_IN = 0.5
private const val TAUBIN_OUT = -0.6
private const val PIECES = 12

private fun relax(points: List<V3>, closed: Boolean, k: Double): List<V3> {
    val n = points.size
    return List(n) { i ->
        if (!closed && (i == 0 || i == n - 1)) points[i]
        else {
            val a = points[(i - 1 + n) % n]
            val b = points[(i + 1) % n]
            points[i] + (midpoint(a, b) - points[i]) * k
        }
    }
}

/** Shaky points evened out (step 1). */
fun evenOut(points: List<V3>, closed: Boolean): List<V3> =
    if (points.size < 3) points else relax(relax(points, closed, TAUBIN_IN), closed, TAUBIN_OUT)

/** The point at t (0..1) between p1 and p2 on a centripetal Catmull-Rom curve with neighbors p0 and p3. */
private fun catmullRom(p0: V3, p1: V3, p2: V3, p3: V3, t: Double): V3 {
    fun knot(a: V3, b: V3) = sqrt(distance(a, b)).coerceAtLeast(1e-6)
    val t0 = 0.0
    val t1 = t0 + knot(p0, p1)
    val t2 = t1 + knot(p1, p2)
    val t3 = t2 + knot(p2, p3)
    val u = t1 + (t2 - t1) * t
    fun lerp(a: V3, b: V3, ta: Double, tb: Double) = a * ((tb - u) / (tb - ta)) + b * ((u - ta) / (tb - ta))
    val a1 = lerp(p0, p1, t0, t1)
    val a2 = lerp(p1, p2, t1, t2)
    val a3 = lerp(p2, p3, t2, t3)
    val b1 = lerp(a1, a2, t0, t2)
    val b2 = lerp(a2, a3, t1, t3)
    return lerp(b1, b2, t1, t2)
}

/** The smooth curve through the trace, as many short pieces (both steps). Fewer than 3 points come back as they are. */
fun smoothCurve(points: List<V3>, closed: Boolean): List<V3> {
    if (points.size < 3) return points
    val p = evenOut(points, closed)
    val n = p.size
    fun at(i: Int): V3 = when {
        closed -> p[(i + n) % n]
        i < 0 -> p[0] * 2.0 - p[1] // a mirror point before the first, so the curve starts at the first tap
        i >= n -> p[n - 1] * 2.0 - p[n - 2]
        else -> p[i]
    }
    val out = mutableListOf<V3>()
    val spans = if (closed) n else n - 1
    for (i in 0 until spans) {
        for (k in 0 until PIECES) out += catmullRom(at(i - 1), at(i), at(i + 1), at(i + 2), k.toDouble() / PIECES)
    }
    out += if (closed) p[0] else p[n - 1]
    return out
}

/** A trace's length along its smooth curve (a closed loop all the way round). */
fun smoothLength(points: List<V3>, closed: Boolean): Double =
    if (points.size < 3) traceLength(points, closed) else pathLength(smoothCurve(points, closed))

/** The same smoothing for drawing on a screen or a photo: the curve through 2D points. */
fun smoothScreen(points: List<Pt>, closed: Boolean): List<Pt> =
    smoothCurve(points.map { V3(it.x.toDouble(), it.y.toDouble(), 0.0) }, closed).map { Pt(it.x.toFloat(), it.y.toFloat()) }
