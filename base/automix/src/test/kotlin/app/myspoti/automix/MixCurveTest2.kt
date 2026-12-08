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

/** The editor's lines, one pair per song ([MixCurve.shape]). */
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

    private fun shaped(musicA: Float = 0.5f, musicB: Float = 0.5f, vocalA: Float = 0f, vocalB: Float = 0f) =
        MixCurve.shape(plan(), musicA, musicB, vocalA, vocalB)

    @Test
    fun `no dip leaves the planner's voices alone`() {
        val out = shaped(vocalA = 0f, vocalB = 0f)
        assertEquals(-3_000L, lane(out, LaneSide.INCOMING, Target.BAND_CORE).knots.first().valueMilli)
        assertTrue(out.lanes.none { it.side == LaneSide.OUTGOING && it.target == Target.BAND_CORE })
    }

    @Test
    fun `the first song's dip is the first song's alone`() {
        val out = shaped(vocalA = 1f, vocalB = 0f)
        val mine = lane(out, LaneSide.OUTGOING, Target.BAND_CORE)
        assertEquals(0L, mine.knots.first().valueMilli ?: -1L)
        assertEquals(0L, mine.knots.last().valueMilli ?: -1L)
        assertEquals(
            -MixCurve.VOCAL_DUCK_DB * SegueFormat.VALUE_SCALE,
            (mine.knots[mine.knots.size / 2].valueMilli ?: 0L).toDouble(),
            1.0,
        )
        // The other song's voices still wear the planner's own lane, untouched.
        assertEquals(-3_000L, lane(out, LaneSide.INCOMING, Target.BAND_CORE).knots.first().valueMilli)
    }

    @Test
    fun `each song's dip has its own depth`() {
        val out = shaped(vocalA = 0.25f, vocalB = 1f)
        val a = lane(out, LaneSide.OUTGOING, Target.BAND_CORE).knots.let { it[it.size / 2].valueMilli ?: 0L }
        val b = lane(out, LaneSide.INCOMING, Target.BAND_CORE).knots.let { it[it.size / 2].valueMilli ?: 0L }
        assertEquals(-MixCurve.VOCAL_DUCK_DB * 0.25 * SegueFormat.VALUE_SCALE, a.toDouble(), 2.0)
        assertEquals(-MixCurve.VOCAL_DUCK_DB * SegueFormat.VALUE_SCALE, b.toDouble(), 1.0)
    }

    @Test
    fun `one song's bend leaves the other song's hand-over where it was`() {
        val base = lane(shaped(musicA = 0.5f, musicB = 0.5f), LaneSide.INCOMING, Target.LEVEL)
        val bent = lane(shaped(musicA = 0.9f, musicB = 0.5f), LaneSide.INCOMING, Target.LEVEL)
        assertEquals(base.knots.map { it.valueMilli }, bent.knots.map { it.valueMilli })
        val outBase = lane(shaped(musicA = 0.5f, musicB = 0.5f), LaneSide.OUTGOING, Target.LEVEL)
        val outBent = lane(shaped(musicA = 0.9f, musicB = 0.5f), LaneSide.OUTGOING, Target.LEVEL)
        assertNotEquals(outBase.knots.map { it.valueMilli }, outBent.knots.map { it.valueMilli })
        // Earlier in the window the first song is louder than it was: it holds on longer.
        assertTrue((outBent.knots[8].valueMilli ?: 0L) > (outBase.knots[8].valueMilli ?: 0L))
    }

    @Test
    fun `the second song's bend is its own too`() {
        val late = lane(shaped(musicB = 0.9f), LaneSide.INCOMING, Target.LEVEL)
        val early = lane(shaped(musicB = 0.1f), LaneSide.INCOMING, Target.LEVEL)
        assertTrue((late.knots[8].valueMilli ?: 0L) < (early.knots[8].valueMilli ?: 0L))
    }

    @Test
    fun `the plan's other lanes are kept`() {
        assertEquals(1, shaped(vocalA = 1f, vocalB = 1f).lanes.count { it.target == Target.SHELF_BOTTOM })
    }
}
