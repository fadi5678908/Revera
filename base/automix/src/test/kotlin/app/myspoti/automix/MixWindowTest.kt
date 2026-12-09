/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

import app.myspoti.automix.segue.Clock
import app.myspoti.automix.segue.GestureKind
import app.myspoti.automix.segue.KnotForm
import app.myspoti.automix.segue.LaneSide
import app.myspoti.automix.segue.PulseState
import app.myspoti.automix.segue.SegueFormat
import app.myspoti.automix.segue.SeguePlan
import app.myspoti.automix.segue.SegueUnit
import app.myspoti.automix.segue.Target
import app.myspoti.automix.segue.UnitKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The transition editor's two ranges, written into a plan: [MixWindow]. */
class MixWindowTest {

    private fun plan(exitA: Double = 200.0, entryB: Double = 0.0, length: Double = 8.0) =
        MixPlan(MixPlan.Style.FADE, exitA, entryB, length, 1.0, 0, 0.5, 0.1, 1.0, 0.0, "test")

    @Test
    fun `the whole song is no choice at all`() {
        assertFalse(MixWindow.custom(0f, 1f, 0f, 1f))
        assertTrue(MixWindow.custom(0f, 0.8f, 0f, 1f))
        assertTrue(MixWindow.custom(0.1f, 1f, 0f, 1f))
        assertTrue(MixWindow.custom(0f, 1f, 0.2f, 1f))
        assertTrue(MixWindow.custom(0f, 1f, 0f, 0.7f))
        val p = plan()
        assertSame(p, MixWindow.apply(p, 0f, 1f, 0f, 1f, 200.0, 180.0))
    }

    @Test
    fun `the outgoing song's end point moves the mix`() {
        // A 200 s song, its part ends at 3:00 (0.9), the plan is 8 s long.
        // A's part ends at 3:00: the mix is over by then, so it begins its 8 s 3:00 − 8 s = 2:52.
        val p = MixWindow.apply(plan(), 0f, 0.9f, 0f, 1f, durationA = 200.0, durationB = 180.0)
        assertEquals(172.0, p.exitA, 1e-3)
        assertEquals(8.0, p.length, 1e-3)
        assertEquals(180.0, p.endA, 1e-3)
    }

    @Test
    fun `the incoming song's start point is its entry`() {
        val p = MixWindow.apply(plan(), 0f, 1f, 0.25f, 1f, durationA = 200.0, durationB = 180.0)
        assertEquals(45.0, p.entryB, 1e-3)
        assertEquals(200.0, p.exitA, 1e-3)
        assertEquals(8.0, p.length, 1e-3)
    }

    @Test
    fun `a short part of the incoming song shortens the window`() {
        // B's part is 3 s: the mix cannot be 8 s long over it.
        val p = MixWindow.apply(plan(), 0f, 1f, 0.10f, 0.116f, durationA = 200.0, durationB = 180.0)
        assertTrue(p.length in 0.35..3.0001)
        assertEquals(p.exitA + p.length, 208.0, 1e-3)
    }

    @Test
    fun `a short part of the outgoing song shortens the window too`() {
        // A's part is 2 s: the mix ends where it does, and is only 2 s long.
        val p = MixWindow.apply(plan(), 0.50f, 0.51f, 0f, 1f, durationA = 200.0, durationB = 180.0)
        assertEquals(100.0, p.exitA, 1e-3)
        assertEquals(2.0, p.length, 1e-3)
        assertEquals(102.0, p.endA, 1e-3)
    }

    @Test
    fun `a window the player is already past keeps the plan`() {
        val p = plan()
        // The mix would have to begin at 180 s, but the player is at 190 s already.
        assertSame(p, MixWindow.apply(p, 0f, 0.9f, 0f, 1f, durationA = 200.0, durationB = 180.0, minExit = 190.0))
    }

    @Test
    fun `B never starts before its first playable moment`() {
        val p = MixWindow.apply(plan(entryB = 1.5), 0f, 1f, 0.001f, 1f, durationA = 200.0, durationB = 180.0, entryFloor = 1.5)
        // A start point before the song's content start is held at it.
        assertEquals(1.5, p.entryB, 1e-3)
    }

    @Test
    fun `unknown lengths keep the plan`() {
        val p = plan()
        assertSame(p, MixWindow.apply(p, 0f, 0.5f, 0f, 1f, durationA = 0.0, durationB = 180.0))
    }

    @Test
    fun `the sound and the lanes are left alone`() {
        val p = plan()
        val w = MixWindow.apply(p, 0f, 0.9f, 0.1f, 1f, durationA = 200.0, durationB = 180.0)
        assertEquals(p.style, w.style)
        assertEquals(p.matchB, w.matchB, 1e-9)
        assertEquals(p.note, w.note)
        assertEquals(p.segue, w.segue)
    }

    // ── The listener's cut against a data plan: the deck's own window has to move with it ──

    /** A plan the engine plays itself: two sides anchored in their songs, one lane per side. */
    private fun asked(
        anchorA: Long = 192_000_000,
        anchorB: Long = 0,
        lengthUs: Long = 8_000_000,
        gestures: List<SeguePlan.Gesture> = emptyList(),
        rateB: Long = SegueFormat.RATE_NOMINAL,
    ) = SeguePlan(
        origin = SeguePlan.Origin("test", "test"),
        outgoing = SeguePlan.Side("a", "gridA", anchorA, SegueFormat.RATE_NOMINAL),
        incoming = SeguePlan.Side("b", "gridB", anchorB, rateB),
        span = SeguePlan.Span(lengthUs, 8, UnitKind.BAR, Clock.ELAPSED),
        pulse = SeguePlan.Pulse(PulseState.LOCKED, 500_000L, 0L),
        lanes = listOf(
            SeguePlan.Lane(
                LaneSide.OUTGOING, Target.LEVEL, SegueUnit.DB,
                listOf(
                    SeguePlan.Knot(0, 0L, KnotForm.Step),
                    SeguePlan.Knot(SegueFormat.T_MAX, null, KnotForm.Ramp),
                ),
            ),
            SeguePlan.Lane(
                LaneSide.INCOMING, Target.LEVEL, SegueUnit.DB,
                listOf(
                    SeguePlan.Knot(0, -60_000L, KnotForm.Step),
                    SeguePlan.Knot(SegueFormat.T_MAX, 0L, KnotForm.Ramp),
                ),
            ),
        ),
        gestures = gestures,
    )

    private fun blend(segue: SeguePlan, exitA: Double = 192.0, entryB: Double = 0.0, length: Double = 8.0) =
        MixPlan(MixPlan.Style.BLEND, exitA, entryB, length, 1.0, 8, 0.5, 0.125, 1.0, 0.0, "test", segue = segue)

    @Test
    fun `the deck's window moves to the listener's cut`() {
        // A 300 s song cut to 2:00 (0.4): the 8 s mix must end there, so it opens at 1:52.
        val p = MixWindow.apply(blend(asked()), 0f, 0.4f, 0f, 1f, durationA = 300.0, durationB = 200.0)
        assertEquals(112.0, p.exitA, 1e-3)
        assertEquals(120.0, p.endA, 1e-3)
        val s = p.segue!!
        assertEquals(p.exitA, s.outgoing.anchorUs / 1e6, 1e-6)
        assertEquals(p.entryB, s.incoming.anchorUs / 1e6, 1e-6)
        assertEquals(p.length, s.span.lengthUs / 1e6, 1e-6)
        assertEquals(MixPlan.Style.BLEND, p.style)
    }

    @Test
    fun `the lanes move with the window, not inside it`() {
        val p = MixWindow.apply(blend(asked()), 0f, 0.4f, 0f, 1f, durationA = 300.0, durationB = 200.0)
        val before = asked().lanes
        assertEquals(before, p.segue!!.lanes)
    }

    @Test
    fun `the incoming song's start point moves its anchor too`() {
        val p = MixWindow.apply(blend(asked()), 0f, 0.4f, 0.3f, 1f, durationA = 300.0, durationB = 200.0)
        assertEquals(60.0, p.entryB, 1e-3)
        assertEquals(60.0, p.segue!!.incoming.anchorUs / 1e6, 0.01)
        // The outgoing side keeps its own place in its song.
        assertEquals(112.0, p.segue!!.outgoing.anchorUs / 1e6, 0.01)
    }

    @Test
    fun `a gesture the window no longer holds is dropped`() {
        val ask = asked(gestures = listOf(SeguePlan.Gesture(GestureKind.LOOP, 250_000_000L, 400_000)))
        val p = MixWindow.apply(blend(ask), 0f, 0.4f, 0f, 1f, durationA = 300.0, durationB = 200.0)
        assertTrue(p.segue!!.gestures.isEmpty())
        // A gesture inside the new window stays.
        val inside = asked(gestures = listOf(SeguePlan.Gesture(GestureKind.LOOP, 115_000_000L, 400_000)))
        val q = MixWindow.apply(blend(inside), 0f, 0.4f, 0f, 1f, durationA = 300.0, durationB = 200.0)
        assertEquals(1, q.segue!!.gestures.size)
    }

    @Test
    fun `a part too small for any mix keeps the plan`() {
        // A's part is 0.3 s: shorter than the shortest transition there is.
        val p = blend(asked())
        assertSame(p, MixWindow.apply(p, 0.400f, 0.401f, 0f, 1f, durationA = 300.0, durationB = 200.0))
        assertNull(MixWindow.fade(0.400f, 0.401f, 0f, 1f, durationA = 300.0, durationB = 200.0))
    }

    @Test
    fun `a cut shorter than the mix fades out over what is left`() {
        // A's part is 0.6 s: the fade lasts those 0.6 s and ends where the listener cut.
        val f = MixWindow.fade(0.400f, 0.402f, 0f, 1f, durationA = 300.0, durationB = 200.0)!!
        assertEquals(0.6, f.length, 1e-3)
        assertEquals(120.6, f.endA, 1e-3)
        assertEquals(MixPlan.Style.FADE, f.style)
        assertNull(f.segue)
    }

    @Test
    fun `a pair with no plan still ends at the listener's cut`() {
        val f = MixWindow.fade(0f, 0.4f, 0f, 1f, durationA = 300.0, durationB = 200.0)!!
        assertEquals(114.0, f.exitA, 1e-3)
        assertEquals(6.0, f.length, 1e-3)
        assertEquals(120.0, f.endA, 1e-3)
        // B comes in where its start point says.
        val g = MixWindow.fade(0f, 0.4f, 0.25f, 1f, durationA = 300.0, durationB = 200.0)!!
        assertEquals(50.0, g.entryB, 1e-3)
    }

    @Test
    fun `a window already behind the player makes no fade`() {
        assertNull(MixWindow.fade(0f, 0.4f, 0f, 1f, durationA = 300.0, durationB = 200.0, minExit = 150.0))
    }

    @Test
    fun `a whole song is no window to fade in`() {
        assertNull(MixWindow.fade(0f, 1f, 0f, 1f, durationA = 300.0, durationB = 200.0))
    }

    @Test
    fun `a deck whose window would run past the song is a fade instead`() {
        // B's side runs 10% fast and its part is nearly over: the moved window would ask the deck
        // for audio past B's end. The cut stays, the deck does not.
        val ask = asked(anchorB = 196_000_000, rateB = 1_100_000L)
        val p = MixWindow.apply(
            blend(ask, exitA = 196.0, entryB = 196.0, length = 8.0),
            0f, 1f, 0.98f, 1f,
            durationA = 300.0, durationB = 200.0,
        )
        assertEquals(204.0, p.endA, 1e-3)
        assertNull(p.segue)
        assertEquals(MixPlan.Style.FADE, p.style)
        assertEquals(1.0, p.speedB, 1e-9)
        assertEquals(0, p.beats)
    }
}
