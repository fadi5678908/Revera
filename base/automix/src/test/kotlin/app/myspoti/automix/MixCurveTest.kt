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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The transition editor's crossfader, written into a plan: [MixCurve]. */
class MixCurveTest {
    private fun plan() = SeguePlan(
        SeguePlan.Origin("test", "unit"),
        SeguePlan.Side("a", null, 0, SegueFormat.RATE_NOMINAL),
        SeguePlan.Side("b", null, 0, SegueFormat.RATE_NOMINAL),
        SeguePlan.Span(8_000_000, 8, UnitKind.BAR, Clock.ELAPSED),
        SeguePlan.Pulse(PulseState.LOCKED, null, null),
        lanes = listOf(
            // A gain of the planner's own, which the listener's curve replaces.
            SeguePlan.Lane(LaneSide.OUTGOING, Target.LEVEL, SegueUnit.DB, listOf(SeguePlan.Knot(0, 0, KnotForm.Step))),
            // A lane of another target, which the curve keeps.
            SeguePlan.Lane(LaneSide.OUTGOING, Target.SHELF_BOTTOM, SegueUnit.DB, listOf(SeguePlan.Knot(0, 0, KnotForm.Step))),
        ),
    )

    private fun lane(shape: Float, side: LaneSide) =
        MixCurve.reshape(plan(), shape).lanes.first { it.side == side && it.target == Target.LEVEL }

    @Test
    fun `the crossfader replaces the levels, and the plan's own lanes with them`() {
        // Custom is the drawing and nothing else: a shelf of the planner's would move the sound the
        // listener did not draw (see MixCurve.shape).
        val shaped = MixCurve.reshape(plan(), 0.5f)
        assertEquals(2, shaped.lanes.count { it.target == Target.LEVEL })
        assertEquals(0, shaped.lanes.count { it.target == Target.SHELF_BOTTOM })
        val out = lane(0.5f, LaneSide.OUTGOING)
        val inn = lane(0.5f, LaneSide.INCOMING)
        // Full on one end of the window, silent at the other.
        assertEquals(0L, out.knots.first().valueMilli ?: -1L)
        assertNull(out.knots.last().valueMilli)
        assertNull(inn.knots.first().valueMilli)
        assertEquals(0L, inn.knots.last().valueMilli ?: -1L)
        assertEquals(SegueFormat.T_MAX, out.knots.last().t)
        assertEquals(0, out.knots.first().t)
    }

    @Test
    fun `the crossing point moves the hand-over`() {
        // The middle of the window: a later crossing point leaves the outgoing song louder there.
        fun middle(shape: Float) = lane(shape, LaneSide.OUTGOING).knots[12].valueMilli
        assertTrue((middle(0.8f) ?: 0L) > (middle(0.2f) ?: 0L))
    }
}
