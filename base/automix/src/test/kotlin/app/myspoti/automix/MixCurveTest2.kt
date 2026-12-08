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
import org.junit.Assert.assertTrue
import org.junit.Test

/** The editor's second hand: the band the voices sit in ([MixCurve.shape]). */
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
        ),
    )

    private fun laneOf(p: SeguePlan, side: LaneSide, t: Target) = p.lanes.first { it.side == side && it.target == t }

    private fun deepest(p: SeguePlan, side: LaneSide): Long? =
        laneOf(p, side, Target.BAND_CORE).knots.let { it[it.size / 2].valueMilli }

    @Test
    fun `no dip leaves the voices alone`() {
        val shaped = MixCurve.shape(plan(), 0.5f, 0f)
        assertTrue(shaped.lanes.none { it.target == Target.BAND_CORE })
    }

    @Test
    fun `a dip takes the voices down at the middle and not at the ends`() {
        val shaped = MixCurve.shape(plan(), 0.5f, 1f)
        val lane = laneOf(shaped, LaneSide.OUTGOING, Target.BAND_CORE)
        assertEquals(0L, lane.knots.first().valueMilli ?: -1L)
        assertEquals(0L, lane.knots.last().valueMilli ?: -1L)
        assertEquals(-MixCurve.VOCAL_DUCK_DB * SegueFormat.VALUE_SCALE, deepest(shaped, LaneSide.OUTGOING)?.toDouble() ?: 0.0, 1.0)
    }

    @Test
    fun `half a dip is half as deep`() {
        val shaped = MixCurve.shape(plan(), 0.5f, 0.5f)
        assertEquals(-MixCurve.VOCAL_DUCK_DB * 0.5 * SegueFormat.VALUE_SCALE, deepest(shaped, LaneSide.INCOMING)?.toDouble() ?: 0.0, 2.0)
    }

    @Test
    fun `the music's line is still written and the plan's other lanes kept`() {
        val shaped = MixCurve.shape(plan(), 0.8f, 0.5f)
        val out = laneOf(shaped, LaneSide.OUTGOING, Target.LEVEL)
        // A bend above the middle holds the outgoing song longer: its gain is high past half way.
        val atHalf = out.knots[out.knots.size / 2].valueMilli ?: -99_000L
        assertTrue(atHalf > -6L * SegueFormat.VALUE_SCALE)
        assertEquals(1, shaped.lanes.count { it.target == Target.SHELF_BOTTOM })
    }
}
