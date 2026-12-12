/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The drawing shaping a mix the player's own faders play: the editor's four lines read as gains
 * ([MixCurve.level]) and the plan's [MixPlan.levels] following them instead of the preset's blend.
 */
class MixFaderTest {

    private fun line(from: Float, to: Float, shape: Float = 0.5f) = MixCurve.Line(from, to, shape)

    private fun fade(lines: MixCurve.Lines? = null, length: Double = 8.0) =
        MixPlan(MixPlan.Style.FADE, 100.0, 0.0, length, 1.0, 0, 0.5, 0.1, 1.0, 0.0, "test", lines = lines)

    @Test
    fun `a whole line is the equal power blend`() {
        val l = MixCurve.Line()
        assertEquals(1.0, MixCurve.level(0.0, l, outgoing = true), 1e-6)
        assertEquals(0.7071068, MixCurve.level(0.5, l, outgoing = true), 1e-6)
        assertEquals(0.0, MixCurve.level(1.0, l, outgoing = true), 1e-6)
        assertEquals(0.0, MixCurve.level(0.0, l, outgoing = false), 1e-6)
        assertEquals(0.7071068, MixCurve.level(0.5, l, outgoing = false), 1e-6)
        assertEquals(1.0, MixCurve.level(1.0, l, outgoing = false), 1e-6)
    }

    @Test
    fun `a line is flat outside its own span`() {
        // A's line 0 – 40%: it lets go over that fourth, and is silent after it.
        val a = line(0f, 0.4f)
        assertEquals(1.0, MixCurve.level(0.0, a, outgoing = true), 1e-6)
        assertTrue(MixCurve.level(0.1, a, outgoing = true) < 1.0)
        assertEquals(0.0, MixCurve.level(0.5, a, outgoing = true), 1e-6)
        // B's line 70 – 100%: it is silent before its own span and whole after it.
        val b = line(0.7f, 1f)
        assertEquals(0.0, MixCurve.level(0.5, b, outgoing = false), 1e-6)
        assertTrue(MixCurve.level(0.9, b, outgoing = false) > 0.5)
        assertEquals(1.0, MixCurve.level(1.0, b, outgoing = false), 1e-6)
    }

    @Test
    fun `the bend is the exponent of the position`() {
        // 0.5 is the equal-power blend; below lets go early, above holds on longer.
        val even = MixCurve.Line()
        val early = line(0f, 1f, shape = 0f)
        val late = line(0f, 1f, shape = 1f)
        assertTrue(MixCurve.level(0.5, early, outgoing = true) < MixCurve.level(0.5, even, outgoing = true))
        assertTrue(MixCurve.level(0.5, late, outgoing = true) > MixCurve.level(0.5, even, outgoing = true))
    }

    @Test
    fun `the plan's faders follow the drawing`() {
        // The screenshot's window: A's music over 0–86%, B's only from 94%.
        val p = fade(MixCurve.Lines(line(0f, 0.86f), line(0.94f, 1f), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f)))
        assertEquals(1.0, p.levels(0.0).gainA, 1e-6)
        assertTrue(p.levels(0.02).gainA > 0.99)
        assertEquals(0.0, p.levels(0.5).gainB, 1e-6)
        assertEquals(0.0, p.levels(0.9).gainA, 1e-6)
        assertTrue(p.levels(0.97).gainB > 0.1)
        // A is gone before the window's end, as drawn — not held to the last moment.
        assertEquals(0.0, p.levels(0.87).gainA, 1e-6)
    }

    @Test
    fun `a plan without a drawing keeps its own blend`() {
        val plain = fade(null)
        val drawn = fade(MixCurve.Lines(line(0f, 0.86f), line(0.94f, 1f), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f)))
        assertTrue(plain.levels(0.5).gainA > drawn.levels(0.5).gainA)
        assertEquals(plain.levels(0.5).lowA, drawn.levels(0.5).lowA, 1e-9)
    }

    @Test
    fun `a window with nothing drawn is neutral`() {
        assertTrue(MixCurve.Lines.NONE.neutral)
        assertTrue(MixCurve.Lines(MixCurve.Line(), MixCurve.Line(), MixCurve.Line(0f, 1f, 0f), MixCurve.Line(0f, 1f, 0f)).neutral)
    }

    // ── The page's window, read exactly ──

    private fun deck(lanes: List<app.myspoti.automix.segue.SeguePlan.Lane> = emptyList()) = app.myspoti.automix.segue.SeguePlan(
        origin = app.myspoti.automix.segue.SeguePlan.Origin("test", "test"),
        outgoing = app.myspoti.automix.segue.SeguePlan.Side("a", "ga", 100_000_000, app.myspoti.automix.segue.SegueFormat.RATE_NOMINAL),
        incoming = app.myspoti.automix.segue.SeguePlan.Side("b", "gb", 0, app.myspoti.automix.segue.SegueFormat.RATE_NOMINAL),
        span = app.myspoti.automix.segue.SeguePlan.Span(8_000_000, 8, app.myspoti.automix.segue.UnitKind.BAR, app.myspoti.automix.segue.Clock.ELAPSED),
        pulse = app.myspoti.automix.segue.SeguePlan.Pulse(app.myspoti.automix.segue.PulseState.LOCKED, 500_000L, 0L),
        lanes = lanes,
        gestures = listOf(app.myspoti.automix.segue.SeguePlan.Gesture(app.myspoti.automix.segue.GestureKind.LOOP, 101_000_000L, 200_000)),
    )

    @Test
    fun `the drawn window replaces the planner's length`() {
        // The page says 2 bars at 120 BPM: 4 s, whatever the planner asked for.
        val shaped = MixCurve.shape(deck(), MixCurve.Line(), MixCurve.Line(), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f),
            bars = 2, lengthSec = MixWindow.windowSec(2, 120.0))
        assertEquals(4.0, shaped.span.lengthUs / 1e6, 1e-6)
        assertEquals(2, shaped.span.musicalUnits)
        assertEquals(app.myspoti.automix.segue.UnitKind.BAR, shaped.span.unitKind)
    }

    @Test
    fun `nothing of the planner's is left in a drawn window`() {
        // A bass kill and a sweep of the planner's: not part of what the listener drew.
        val lane = app.myspoti.automix.segue.SeguePlan.Lane(
            app.myspoti.automix.segue.LaneSide.OUTGOING,
            app.myspoti.automix.segue.Target.BASS_BAND,
            app.myspoti.automix.segue.SegueUnit.DB,
            listOf(
                app.myspoti.automix.segue.SeguePlan.Knot(0, 0L, app.myspoti.automix.segue.KnotForm.Step),
                app.myspoti.automix.segue.SeguePlan.Knot(app.myspoti.automix.segue.SegueFormat.T_MAX, -60000L, app.myspoti.automix.segue.KnotForm.Ramp),
            ),
        )
        val shaped = MixCurve.shape(deck(listOf(lane)), MixCurve.Line(), MixCurve.Line(), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f))
        assertEquals(2, shaped.lanes.size)
        assertTrue(shaped.lanes.all { it.target == app.myspoti.automix.segue.Target.LEVEL })
        assertTrue(shaped.gestures.isEmpty())
    }

    @Test
    fun `the window's length is the page's, not the plan's`() {
        val p = fade(null, length = 10.0)
        val w = MixWindow.apply(p, 0f, 0.4f, 0f, 1f, durationA = 300.0, durationB = 200.0, maxLength = 4.0)
        assertEquals(4.0, w.length, 1e-6)
        assertEquals(120.0, w.endA, 1e-2)
        assertEquals(116.0, w.exitA, 1e-2)
    }

    @Test
    fun `a page with lines and no cut still shapes its fade`() {
        val lines = MixCurve.Lines(line(0f, 0.5f), line(0.6f, 1f), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f))
        val f = MixWindow.fade(0f, 1f, 0f, 1f, durationA = 300.0, durationB = 200.0, maxLength = 4.0, lines = lines)!!
        assertEquals(4.0, f.length, 1e-6)
        assertEquals(300.0, f.endA, 1e-2)
        assertEquals(0.0, f.levels(0.6).gainA, 1e-6)
        assertTrue(f.levels(0.8).gainB > 0.5)
    }

    // ── Points on the line: the drawing is not one bend any more ──

    @Test
    fun `a point on the line moves the level where it is put`() {
        // A line that is full to 70%, dips to nothing at 80%, and stays silent: a shape one bend cannot draw.
        val l = MixCurve.Line(points = listOf(MixCurve.Point(0.7f, 1f), MixCurve.Point(0.8f, 0f)))
        assertEquals(1.0, MixCurve.level(0.65, l, outgoing = true), 1e-3)
        assertTrue(MixCurve.level(0.75, l, outgoing = true) in 0.05..0.95)
        assertEquals(0.0, MixCurve.level(0.85, l, outgoing = true), 1e-3)
    }

    @Test
    fun `points keep the line flat outside its span`() {
        val l = MixCurve.Line(0.2f, 0.6f, points = listOf(MixCurve.Point(0.4f, 0.25f)))
        assertEquals(1.0, MixCurve.level(0.1, l, outgoing = true), 1e-9)
        assertEquals(0.0, MixCurve.level(0.7, l, outgoing = true), 1e-9)
        assertEquals(0.25, MixCurve.level(0.4, l, outgoing = true), 1e-3)
    }

    @Test
    fun `the voices' line takes the depths of its points`() {
        val l = MixCurve.Line(shape = 0f, points = listOf(MixCurve.Point(0.3f, 1f), MixCurve.Point(0.6f, 0.2f)))
        assertEquals(0.0, MixCurve.voiceDepth(0.0, l), 1e-9)
        assertTrue(MixCurve.voiceDepth(0.05, l) < 0.2)
        assertEquals(1.0, MixCurve.voiceDepth(0.3, l), 1e-3)
        assertEquals(0.2, MixCurve.voiceDepth(0.6, l), 1e-3)
        assertEquals(0.0, MixCurve.voiceDepth(1.0, l), 1e-9)
        assertTrue(MixCurve.voiceDepth(0.95, l) < 0.05)
    }

    @Test
    fun `the deck plays the points, not the single bend`() {
        val simple = MixCurve.Line()
        val drawn = MixCurve.Line(points = listOf(MixCurve.Point(0.5f, 0f)))
        val plan = deck()
        val a = MixCurve.shape(plan, simple, simple, MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f))
        val b = MixCurve.shape(plan, drawn, simple, MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f))
        fun outgoingLevel(p: app.myspoti.automix.segue.SeguePlan, at: Double): Long? {
            val lane = p.lanes.first { it.side == app.myspoti.automix.segue.LaneSide.OUTGOING && it.target == app.myspoti.automix.segue.Target.LEVEL }
            val t = Math.round(at * app.myspoti.automix.segue.SegueFormat.T_MAX).toInt()
            return lane.knots.minByOrNull { Math.abs(it.t - t) }?.valueMilli
        }
        // Halfway: the plain line is still up, the drawn one is already down.
        assertTrue((outgoingLevel(a, 0.5) ?: -1000L) > -6000L)
        assertEquals(null, outgoingLevel(b, 0.5))
    }
}
