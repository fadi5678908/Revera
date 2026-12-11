/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

import app.myspoti.automix.segue.Clock
import app.myspoti.automix.segue.KnotForm
import app.myspoti.automix.segue.LaneSide
import app.myspoti.automix.segue.PulseState
import app.myspoti.automix.segue.SegueFormat
import app.myspoti.automix.segue.SeguePlan
import app.myspoti.automix.segue.SegueUnit
import app.myspoti.automix.segue.Target
import app.myspoti.automix.segue.UnitKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page's four lines, one pair per song ([MixCurve.shape]). */
class VocalLineTest {
    private fun plan() = SeguePlan(
        SeguePlan.Origin("test", "unit"),
        SeguePlan.Side("a", null, 0, SegueFormat.RATE_NOMINAL),
        SeguePlan.Side("b", null, 0, SegueFormat.RATE_NOMINAL),
        SeguePlan.Span(8_000_000, 8, UnitKind.BAR, Clock.ELAPSED),
        SeguePlan.Pulse(PulseState.LOCKED, null, null),
        lanes = listOf(
            SeguePlan.Lane(LaneSide.OUTGOING, Target.LEVEL, SegueUnit.DB, listOf(SeguePlan.Knot(0, 0L, KnotForm.Step))),
            SeguePlan.Lane(LaneSide.OUTGOING, Target.SHELF_BOTTOM, SegueUnit.DB, listOf(SeguePlan.Knot(0, 0L, KnotForm.Step))),
            // A voices' lane of the planner's own on the incoming song, which the listener has not touched.
            SeguePlan.Lane(LaneSide.INCOMING, Target.BAND_CORE, SegueUnit.DB, listOf(SeguePlan.Knot(0, -3_000L, KnotForm.Step))),
        ),
    )

    private fun lane(p: SeguePlan, side: LaneSide, t: Target) = p.lanes.first { it.side == side && it.target == t }

    private fun shaped(
        musicA: MixCurve.Line = MixCurve.Line(),
        musicB: MixCurve.Line = MixCurve.Line(),
        vocalA: MixCurve.Line = MixCurve.Line(shape = 0f),
        vocalB: MixCurve.Line = MixCurve.Line(shape = 0f),
    ) = MixCurve.shape(plan(), musicA, musicB, vocalA, vocalB)

    /** A lane's value at [x] of the window (the knot nearest it). */
    private fun at(p: SeguePlan, side: LaneSide, t: Target, x: Float): Long? {
        val knots = lane(p, side, t).knots
        return knots[(x.coerceIn(0f, 1f) * (knots.size - 1)).toInt()].valueMilli
    }

    @Test
    fun `no line of the voices leaves the voices untouched`() {
        // The planner's own voice lane goes with the rest of its lanes: nothing moves the voices.
        val out = shaped()
        assertTrue(out.lanes.none { it.target == Target.VOCAL_SPLIT })
        assertTrue(out.lanes.none { it.target == Target.BAND_CORE })
    }

    @Test
    fun `a voices line cuts its own song's voices, and only its own`() {
        val out = shaped(vocalA = MixCurve.Line(shape = 1f))
        assertEquals(0L, at(out, LaneSide.OUTGOING, Target.VOCAL_SPLIT, 0f) ?: -1L)
        assertEquals(0L, at(out, LaneSide.OUTGOING, Target.VOCAL_SPLIT, 1f) ?: -1L)
        assertEquals(
            SegueFormat.VALUE_SCALE.toDouble(),
            (at(out, LaneSide.OUTGOING, Target.VOCAL_SPLIT, 0.5f) ?: 0L).toDouble(),
            1.0,
        )
        // The other song's voices are not cut: only the line that was drawn acts.
        assertTrue(out.lanes.none { it.side == LaneSide.INCOMING && it.target == Target.VOCAL_SPLIT })
    }

    @Test
    fun `each song's voices line has its own depth`() {
        val out = shaped(vocalA = MixCurve.Line(shape = 0.25f), vocalB = MixCurve.Line(shape = 1f))
        assertEquals(0.25 * SegueFormat.VALUE_SCALE, (at(out, LaneSide.OUTGOING, Target.VOCAL_SPLIT, 0.5f) ?: 0L).toDouble(), 2.0)
        assertEquals(SegueFormat.VALUE_SCALE.toDouble(), (at(out, LaneSide.INCOMING, Target.VOCAL_SPLIT, 0.5f) ?: 0L).toDouble(), 2.0)
    }

    @Test
    fun `a line runs only where it was placed`() {
        // The voices of the second song come in the last third of the window.
        val out = shaped(vocalB = MixCurve.Line(from = 0.6f, to = 0.9f, shape = 1f))
        assertEquals(0L, at(out, LaneSide.INCOMING, Target.VOCAL_SPLIT, 0.3f) ?: -1L)
        assertEquals(0L, at(out, LaneSide.INCOMING, Target.VOCAL_SPLIT, 0.95f) ?: -1L)
        assertTrue((at(out, LaneSide.INCOMING, Target.VOCAL_SPLIT, 0.75f) ?: 0L) > 500L)
    }

    @Test
    fun `the music's line starts where it was placed`() {
        // The first song holds its level until the middle, then lets go by the end.
        val out = shaped(musicA = MixCurve.Line(from = 0.5f, to = 1f))
        assertEquals(0L, at(out, LaneSide.OUTGOING, Target.LEVEL, 0.2f) ?: -1L)
        assertEquals(0L, at(out, LaneSide.OUTGOING, Target.LEVEL, 0.5f) ?: -1L)
        assertTrue((at(out, LaneSide.OUTGOING, Target.LEVEL, 0.75f) ?: 0L) < -2_000L)
        assertEquals(null, at(out, LaneSide.OUTGOING, Target.LEVEL, 1f))
    }

    @Test
    fun `the words can come in before the music`() {
        // The second song's voices start at the first third; its music only at the middle.
        val out = shaped(musicB = MixCurve.Line(from = 0.5f, to = 1f), vocalB = MixCurve.Line(from = 0f, to = 0.45f, shape = 1f))
        assertTrue((at(out, LaneSide.INCOMING, Target.VOCAL_SPLIT, 0.2f) ?: 0L) > 500L)
        assertEquals(null, at(out, LaneSide.INCOMING, Target.LEVEL, 0.3f))
        assertEquals(null, at(out, LaneSide.INCOMING, Target.LEVEL, 0.5f))
        // …and by 0.8 it is in.
        assertTrue((at(out, LaneSide.INCOMING, Target.LEVEL, 0.8f) ?: -99_000L) > -6_000L)
    }

    @Test
    fun `one song's bend leaves the other song's hand-over where it was`() {
        val base = lane(shaped(), LaneSide.INCOMING, Target.LEVEL)
        val bent = lane(shaped(musicA = MixCurve.Line(shape = 0.9f)), LaneSide.INCOMING, Target.LEVEL)
        assertEquals(base.knots.map { it.valueMilli }, bent.knots.map { it.valueMilli })
        val outBase = lane(shaped(), LaneSide.OUTGOING, Target.LEVEL)
        val outBent = lane(shaped(musicA = MixCurve.Line(shape = 0.9f)), LaneSide.OUTGOING, Target.LEVEL)
        assertNotEquals(outBase.knots.map { it.valueMilli }, outBent.knots.map { it.valueMilli })
        // Earlier in the window the first song is louder than it was: it holds on longer.
        assertTrue((outBent.knots[12].valueMilli ?: 0L) > (outBase.knots[12].valueMilli ?: 0L))
    }

    @Test
    fun `the second song's bend is its own too`() {
        val late = lane(shaped(musicB = MixCurve.Line(shape = 0.9f)), LaneSide.INCOMING, Target.LEVEL)
        val early = lane(shaped(musicB = MixCurve.Line(shape = 0.1f)), LaneSide.INCOMING, Target.LEVEL)
        assertTrue((late.knots[12].valueMilli ?: 0L) < (early.knots[12].valueMilli ?: 0L))
    }

    @Test
    fun `the plan's own lanes give way to the drawing`() {
        // Custom is exactly what was drawn: the planner's shelves and filters would be a second hand
        // on the same fader, and the point of the page is that nothing else moves the sound.
        val out = shaped(vocalA = MixCurve.Line(shape = 1f), vocalB = MixCurve.Line(shape = 1f))
        assertEquals(0, out.lanes.count { it.target == Target.SHELF_BOTTOM })
        assertTrue(out.lanes.all { it.target == Target.LEVEL || it.target == Target.VOCAL_SPLIT })
    }
}
