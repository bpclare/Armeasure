package com.bpclare.armeasure

import com.bpclare.armeasure.geo.LengthUnit
import com.bpclare.armeasure.geo.M_TO_IN
import com.bpclare.armeasure.geo.V3
import com.bpclare.armeasure.geo.distance
import com.bpclare.armeasure.geo.fmtBoth
import com.bpclare.armeasure.geo.fmtDiff
import com.bpclare.armeasure.geo.fmtIn
import com.bpclare.armeasure.geo.fmtLength
import com.bpclare.armeasure.geo.parseCm
import com.bpclare.armeasure.geo.parseInches
import com.bpclare.armeasure.geo.parseLength
import com.bpclare.armeasure.geo.pathLength
import com.bpclare.armeasure.geo.project
import com.bpclare.armeasure.geo.Pt
import com.bpclare.armeasure.geo.nearStart
import com.bpclare.armeasure.geo.traceLength
import com.bpclare.armeasure.geo.smoothLength
import com.bpclare.armeasure.geo.evenOut
import com.bpclare.armeasure.geo.smoothCurve
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GeometryTest {
    private fun inch(v: Double) = v / M_TO_IN

    @Test fun distanceIsStraightInAnyDirection() {
        // A seat back 22 in tall, leaning: the distance is the straight line, whichever way the item faces.
        assertEquals(5.0, distance(V3(0.0, 0.0, 0.0), V3(3.0, 4.0, 0.0)), 1e-9)
        assertEquals(Math.sqrt(3.0), distance(V3(1.0, 1.0, 1.0), V3(0.0, 0.0, 0.0)), 1e-9)
    }

    @Test fun pathAddsUpItsPieces() {
        // Round a cushion's front: 3 in along the top, 4 in down the front, 3 in under.
        val pts = listOf(V3(0.0, 0.0, 0.0), V3(inch(3.0), 0.0, 0.0), V3(inch(3.0), -inch(4.0), 0.0), V3(0.0, -inch(4.0), 0.0))
        assertEquals(10.0, pathLength(pts) * M_TO_IN, 1e-9)
        assertEquals(0.0, pathLength(pts.take(1)), 0.0)
        assertEquals(0.0, pathLength(emptyList()), 0.0)
    }

    @Test fun inchesReadLikeATape() {
        assertEquals("36", fmtIn(36.0))
        assertEquals("36¼", fmtIn(36.2))
        assertEquals("48¾", fmtIn(48.76))
        assertEquals("¾", fmtIn(0.75))
        assertEquals("0", fmtIn(0.1))
        assertEquals("-1½", fmtIn(-1.5))
        assertEquals("22¼ in", fmtLength(inch(22.25), LengthUnit.IN))
        assertEquals("56.5 cm", fmtLength(0.565, LengthUnit.CM))
        assertEquals("22¼ in (56.5 cm)", fmtBoth(inch(22.25), LengthUnit.IN))
        assertEquals("56.5 cm (22¼ in)", fmtBoth(inch(22.25), LengthUnit.CM))
    }

    @Test fun differences() {
        assertEquals("+¼ in", fmtDiff(inch(0.25), LengthUnit.IN))
        assertEquals("-1 in", fmtDiff(inch(-1.0), LengthUnit.IN))
        assertEquals("0", fmtDiff(inch(0.1), LengthUnit.IN))
        assertEquals("+1.0 cm", fmtDiff(0.01, LengthUnit.CM))
    }

    @Test fun tapeReadingsAsTyped() {
        assertEquals(36.0, parseInches("36")!!, 0.0)
        assertEquals(36.25, parseInches("36.25")!!, 0.0)
        assertEquals(36.25, parseInches("36 1/4")!!, 0.0)
        assertEquals(36.25, parseInches("36-1/4")!!, 0.0)
        assertEquals(0.75, parseInches("3/4")!!, 0.0)
        assertEquals(22.0, parseInches("22\"")!!, 0.0)
        assertEquals(22.5, parseInches(" 22.5 in ")!!, 0.0)
        assertNull(parseInches(""))
        assertNull(parseInches("abc"))
        assertNull(parseInches("0"))
        assertNull(parseInches("1/0"))
        assertEquals(56.5, parseCm("56,5")!!, 0.0)
        assertEquals(56.0, parseCm("56 cm")!!, 0.0)
        assertNull(parseCm("x"))
        assertEquals(0.565, parseLength("56.5", LengthUnit.CM)!!, 1e-12)
        assertEquals(1.0, parseLength("1", LengthUnit.IN)!! * M_TO_IN, 1e-9)
    }

    @Test fun projectsOntoTheScreen() {
        val identity = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        // A simple perspective: w = -z (the camera looks down -Z, as ARCore's does).
        val persp = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, -1f, -1f, 0f, 0f, 0f, 0f)
        val center = project(V3(0.0, 0.0, -2.0), identity, persp, 1000f, 2000f)!!
        assertEquals(500f, center.x, 1e-3f)
        assertEquals(1000f, center.y, 1e-3f)
        // Up and right of center at 1 m: half way to the top right corner.
        val ur = project(V3(0.5, 0.5, -1.0), identity, persp, 1000f, 2000f)!!
        assertEquals(750f, ur.x, 1e-3f)
        assertEquals(500f, ur.y, 1e-3f)
        assertNull(project(V3(0.0, 0.0, 1.0), identity, persp, 1000f, 2000f)) // behind the camera
        // A view matrix moving the world 1 m forward (the camera stepped back).
        val back = identity.copyOf().also { it[14] = -1f }
        assertNotNull(project(V3(0.0, 0.0, 0.5), back, persp, 1000f, 2000f))
    }

    // Bryan, Nov 29: tracing round a shape and coming back to the first dot closes the loop.
    @Test fun aClosedLoopAddsThePieceBackToTheStart() {
        // A 10 × 20 in rectangle traced by its four corners.
        val sq = listOf(V3(0.0, 0.0, 0.0), V3(inch(10.0), 0.0, 0.0), V3(inch(10.0), inch(20.0), 0.0), V3(0.0, inch(20.0), 0.0))
        assertEquals(40.0, traceLength(sq, closed = false) * M_TO_IN, 1e-9)
        assertEquals(60.0, traceLength(sq, closed = true) * M_TO_IN, 1e-9)
        // Two points can't make a loop.
        assertEquals(10.0, traceLength(sq.take(2), closed = true) * M_TO_IN, 1e-9)
    }

    @Test fun theRingOverTheFirstDotClosesTheLoop() {
        val pts = listOf(V3(0.0, 0.0, -1.0), V3(0.5, 0.0, -1.0), V3(0.5, 0.5, -1.0))
        val center = Pt(500f, 1000f)
        // Within about an inch of the first point in space.
        assertTrue(nearStart(pts, V3(0.02, 0.0, -1.0), null, center, 56f))
        // Farther in space, but the first dot is under the ring on the screen.
        assertTrue(nearStart(pts, V3(0.2, 0.0, -1.0), Pt(520f, 1030f), center, 56f))
        // Neither.
        assertFalse(nearStart(pts, V3(0.2, 0.0, -1.0), Pt(700f, 1000f), center, 56f))
        // Fewer than 3 points never closes, even on top of the first.
        assertFalse(nearStart(pts.take(2), pts[0], center, center, 56f))
        // No aim and no dot on screen.
        assertFalse(nearStart(pts, null, null, center, 56f))
    }

    // Bryan, Nov 29: "Can we offer to smooth a curve also?" Smoothing rounds the corners and evens out shaky points.
    private fun circle(n: Int, r: Double) = List(n) { k -> val a = 2 * Math.PI * k / n; V3(r * Math.cos(a), r * Math.sin(a), -1.0) }

    @Test fun aSmoothLoopFollowsTheCurveBetterThanStraightPieces() {
        val r = inch(10.0)
        val pts = circle(8, r)
        val truth = 2 * Math.PI * r
        val straight = traceLength(pts, closed = true)
        val smooth = smoothLength(pts, closed = true)
        // Eight straight pieces read 2.5% short of the real circle; the smooth curve lands within 1%.
        assertTrue("straight ${straight / truth}", straight / truth < 0.98)
        assertEquals(1.0, smooth / truth, 0.01)
    }

    @Test fun aSmoothOpenCurveKeepsItsEndsAndRoundsTheMiddle() {
        val r = inch(10.0)
        val half = List(7) { k -> val a = Math.PI * k / 6; V3(r * Math.cos(a), r * Math.sin(a), -1.0) }
        val curve = smoothCurve(half, closed = false)
        assertEquals(0.0, distance(curve.first(), half.first()), 1e-9)
        assertEquals(0.0, distance(curve.last(), half.last()), 1e-9)
        assertEquals(1.0, smoothLength(half, closed = false) / (Math.PI * r), 0.01)
        assertTrue(traceLength(half, closed = false) < smoothLength(half, closed = false))
    }

    @Test fun shakyPointsAreEvenedOut() {
        // A straight 20 in run tapped every 2 in, each tap a quarter inch off the line, alternating sides.
        val shaky = List(11) { k -> V3(inch(2.0 * k), if (k == 0 || k == 10) 0.0 else inch(if (k % 2 == 0) 0.25 else -0.25), 0.0) }
        val raw = traceLength(shaky, closed = false) * M_TO_IN
        val smooth = smoothLength(shaky, closed = false) * M_TO_IN
        assertTrue("raw $raw", raw > 20.2)
        assertEquals(20.0, smooth, 0.1)
        // A straight line stays straight, and fewer than 3 points are left alone.
        val line = List(5) { k -> V3(inch(5.0 * k), 0.0, 0.0) }
        assertEquals(20.0, smoothLength(line, closed = false) * M_TO_IN, 1e-6)
        assertEquals(line.take(2), evenOut(line.take(2), closed = false))
    }
}
