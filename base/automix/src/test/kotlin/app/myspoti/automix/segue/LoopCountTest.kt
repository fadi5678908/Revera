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
    fun `the drawing writes the repeat it was given, as a share of its window`() {
        val shaped = MixCurve.shape(
            plan(null),
            MixCurve.Line(), MixCurve.Line(), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f),
            bars = 4,
            lengthSec = 2.0,
            loopA = MixCurve.Loop(from = 0.25f, to = 0.5f, count = 3),
        )
        val g = shaped.gestures.single()
        assertEquals(GestureKind.LOOP, g.kind)
        assertEquals(LaneSide.OUTGOING, g.side)
        // A quarter into the window, a quarter of it long: millionths of the window, not a time in A,
        // so a window that later moves takes the repeat with it.
        assertEquals(250_000L, g.atUs)
        assertEquals(250_000, g.units)
        assertEquals(3, g.count)
        assertTrue(g.share)
    }

    /** A plan whose window is [spanUs] long and opens at [anchorA] of A and [anchorB] of B. */
    private fun planAt(
        gestures: List<SeguePlan.Gesture>,
        spanUs: Long,
        anchorA: Long,
        anchorB: Long,
    ): SeguePlan = SeguePlan(
        origin = SeguePlan.Origin("test", "test"),
        outgoing = SeguePlan.Side("a", null, anchorA, SegueFormat.RATE_NOMINAL),
        incoming = SeguePlan.Side("b", null, anchorB, SegueFormat.RATE_NOMINAL),
        span = SeguePlan.Span(spanUs, 4, UnitKind.BAR, Clock.ELAPSED),
        pulse = SeguePlan.Pulse(PulseState.FREE, null, null),
        lanes = emptyList(),
        gestures = gestures,
    )

    @Test
    fun `the repeat stays where it was drawn when the editor moves the window`() {
        // A song of 200 s, its window cut to 20%–80%: the mix then starts at 152 s, not at the
        // planner's 100 s. A repeat written as a time in A would be left behind (here: dropped whole,
        // 104 s being outside the new window); a share of the window moves with it.
        val shaped = MixCurve.shape(
            planAt(emptyList(), spanUs = 8_000_000L, anchorA = 100_000_000L, anchorB = 10_000_000L),
            MixCurve.Line(), MixCurve.Line(), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f),
            bars = 4,
            lengthSec = 8.0,
            loopA = MixCurve.Loop(from = 0.25f, to = 0.5f, count = 3),
        )
        val mix = app.myspoti.automix.MixPlan(
            app.myspoti.automix.MixPlan.Style.BLEND, 100.0, 10.0, 8.0, 1.0, 16, 0.5, 0.1, 1.0, 0.0,
            "test", segue = shaped,
        )
        val moved = app.myspoti.automix.MixWindow.apply(
            mix, 0.2f, 0.8f, 0.1f, 0.9f, durationA = 200.0, durationB = 200.0, entryFloor = 0.0,
        )
        assertEquals(152.0, moved.exitA, 1e-2)
        val g = moved.segue!!.gestures.single()
        assertTrue("the repeat survived the move", g.share)
        assertEquals(250_000L, g.atUs)
        // And the deck reads it in the window it actually plays: a quarter of eight seconds in.
        val deck = SegueDeck(moved.segue!!, LaneSide.OUTGOING, 48_000, 2)
        // A quarter of the moved window: its own start, plus a quarter of its eight seconds (the
        // window's end comes from a float share of the song, so a microsecond or two is allowed).
        assertEquals(154_000_000.0, deck.loopStartsUs.single().toDouble(), 4.0)
    }

    @Test
    fun `a count of zero writes no repeat`() {
        val shaped = MixCurve.shape(
            plan(SeguePlan.Gesture(GestureKind.LOOP, 0L, 100_000)), // the planner's own, endless
            MixCurve.Line(), MixCurve.Line(), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f),
            loopA = MixCurve.Loop(count = 0),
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

    @Test
    fun `a repeat drawn in the window is repeated by both songs, each in its own timeline`() {
        // One second of window, the outgoing at 10 s of its song and the incoming at 30 s; the
        // listener's repeat holds the second quarter. Both songs play it, each where it belongs.
        val gesture = SeguePlan.Gesture(GestureKind.LOOP, 250_000L, 250_000, 3, share = true)
        val shared = planAt(listOf(gesture), spanUs = 1_000_000L, anchorA = 10_000_000L, anchorB = 30_000_000L)
        val started = SegueDeck(shared, LaneSide.OUTGOING, rate, 2).loopStartsUs.single()
        val entering = SegueDeck(shared, LaneSide.INCOMING, rate, 2).loopStartsUs.single()
        assertEquals(10_000_000L + 250_000L, started)
        assertEquals(30_000_000L + 250_000L, entering)

        // And heard: a second of the song, of which the quarter from 12 000 frames on is repeated
        // twice — pass 0 is the song itself, pass 1 is that pass again, and then it goes on.
        val frames = 48_000
        val x = FloatArray(frames * 2)
        for (i in 0 until frames) { x[i * 2] = i * 1e-5f; x[i * 2 + 1] = i * 1e-5f }
        val original = x.copyOf()
        val deck = SegueDeck(
            shared.copy(gestures = listOf(SeguePlan.Gesture(GestureKind.LOOP, 250_000L, 250_000, 2, share = true))),
            LaneSide.OUTGOING, rate, 2,
        )
        deck.process(x, frames, 10_000_000L)
        val heard = original[15_000 * 2].toDouble() // the middle of the pass, away from its seams
        assertEquals(heard, x[15_000 * 2].toDouble(), 1e-6) // pass 0: the song, as it is
        assertEquals(heard, x[27_000 * 2].toDouble(), 1e-6) // pass 1: the same twelve thousand frames
        assertEquals(original[40_000 * 2].toDouble(), x[40_000 * 2].toDouble(), 1e-6) // then the song again
    }

    @Test
    fun `each song's repeat is its own, and only that song plays it`() {
        val shaped = MixCurve.shape(
            plan(null),
            MixCurve.Line(), MixCurve.Line(), MixCurve.Line(shape = 0f), MixCurve.Line(shape = 0f),
            bars = 4,
            lengthSec = 2.0,
            loopA = MixCurve.Loop(from = 0.1f, to = 0.2f, count = 2),
            loopB = MixCurve.Loop(from = 0.6f, to = 0.8f, count = 4),
        )
        val first = shaped.gestures[0]
        val second = shaped.gestures[1]
        assertEquals(LaneSide.OUTGOING, first.side)
        assertEquals(LaneSide.INCOMING, second.side)
        assertEquals(100_000L, first.atUs)
        assertEquals(600_000L, second.atUs)
        assertEquals(4, second.count)

        val shared = planAt(shaped.gestures, spanUs = 2_000_000L, anchorA = 0L, anchorB = 0L)
        assertEquals(listOf(200_000L), SegueDeck(shared, LaneSide.OUTGOING, rate, 2).loopStartsUs)
        assertEquals(listOf(1_200_000L), SegueDeck(shared, LaneSide.INCOMING, rate, 2).loopStartsUs)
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
        val counted = SegueDeck(plan(gesture), LaneSide.OUTGOING, rate, 2)
        counted.process(x, frames, 0L)
        // One pass of the slice replayed after the song's own: what the journal reports.
        assertEquals(1, counted.passes)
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
