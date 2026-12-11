/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix.segue

import app.myspoti.automix.MixCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A repeat the listener counted out: the stretch between the two points played so many times, then
 * the songs carry on — where the planner's own loops run to the end of the window ([SegueDeck]).
 */
class LoopCountTest {

    private fun plan(gesture: SeguePlan.Gesture?): SeguePlan = SeguePlan(
        origin = SeguePlan.Origin("test", "test"),
        outgoing = SeguePlan.Side("a", null, 0L, SegueFormat.RATE_NOMINAL),
        incoming = SeguePlan.Side("b", null, 0L, SegueFormat.RATE_NOMINAL),
        span = SeguePlan.Span(2_000_000L, 4, UnitKind.BAR, Clock.ELAPSED),
        pulse = SeguePlan.Pulse(PulseState.FREE, null, null),
        lanes = emptyList(),
        gestures = listOfNotNull(gesture),
    )

    @Test
    fun `the drawing writes the repeat it was given`() {
        val shaped = MixCurve.shape(
            plan(null),
            MixCurve.Line(), MixCurve.Line(), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f),
            bars = 4,
            lengthSec = 2.0,
            loop = MixCurve.Loop(from = 0.25f, to = 0.5f, count = 3),
        )
        val g = shaped.gestures.single()
        assertEquals(GestureKind.LOOP, g.kind)
        assertEquals(500_000L, g.atUs) // 25% of two seconds, and the song starts at its own zero
        assertEquals(500_000, g.units) // half the window
        assertEquals(3, g.count)
    }

    @Test
    fun `a count of zero writes no repeat`() {
        val shaped = MixCurve.shape(
            plan(SeguePlan.Gesture(GestureKind.LOOP, 0L, 100_000)), // the planner's own, endless
            MixCurve.Line(), MixCurve.Line(), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f),
            loop = MixCurve.Loop(count = 0),
        )
        assertEquals(0, shaped.gestures.size)
    }

    @Test
    fun `a counted repeat survives the plan's own text`() {
        val bounded = plan(SeguePlan.Gesture(GestureKind.LOOP, 250_000L, 500_000, 3))
        assertEquals(bounded, SegueCodec.decode(SegueCodec.encode(bounded)))
        // A planner's loop is endless and writes no count: its plan's bytes, and its fingerprint,
        // are the ones they were before a listener could count one out.
        val endless = plan(SeguePlan.Gesture(GestureKind.LOOP, 250_000L, 500_000))
        assertTrue(!SegueCodec.encode(endless).contains("count"))
        assertEquals(endless, SegueCodec.decode(SegueCodec.encode(endless)))
    }

    private val rate = 48_000

    @Test
    fun `the deck plays the slice its times and then lets the song go`() {
        // 480 frames is 10 ms: a slice long enough to hear, short enough to fit a whole test.
        val length = 480
        val gesture = SeguePlan.Gesture(GestureKind.LOOP, 0L, 10_000, 2)
        val frames = 1_500
        val x = FloatArray(frames * 2)
        for (i in 0 until frames) {
            x[i * 2] = (i % 3_000) * 1e-5f
            x[i * 2 + 1] = (i % 3_000) * 1e-5f
        }
        val original = x.copyOf()
        SegueDeck(plan(gesture), LaneSide.OUTGOING, rate, 2).process(x, frames, 0L)
        // The first pass is the song itself, the second the slice it kept, both away from the seam.
        val middle = length / 2
        assertEquals(original[middle * 2].toDouble(), x[middle * 2].toDouble(), 1e-6)
        assertEquals(original[middle * 2].toDouble(), x[(length + middle) * 2].toDouble(), 1e-6)
        // Two passes, then the song is itself again — not the endless repeat of a planner's loop.
        val after = 1_200
        assertEquals(original[after * 2].toDouble(), x[after * 2].toDouble(), 1e-6)
        assertNotEquals(original[(length + middle) * 2].toDouble(), original[after * 2].toDouble())
    }
}
