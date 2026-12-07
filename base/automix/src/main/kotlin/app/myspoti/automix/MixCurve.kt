/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

import app.myspoti.automix.segue.KnotForm
import app.myspoti.automix.segue.LaneSide
import app.myspoti.automix.segue.SegueFormat
import app.myspoti.automix.segue.SeguePlan
import app.myspoti.automix.segue.SegueUnit
import app.myspoti.automix.segue.Target
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * The transition editor's crossfader written into a plan.
 *
 * The editor shows one line between the two songs; [shape] is where its crossing point sits:
 * 0.5 is the equal-power blend the planner itself uses, below that the hand-over comes early,
 * above it the outgoing song holds on longer before it lets go. The two `LEVEL` lanes of
 * the plan are redrawn from that curve, every other lane of the planner's plan (the shelves, the
 * bass swap, the filters) is kept as it was: the listener shapes the fade, the engine keeps the
 * transition musical.
 *
 * Positions are the plan's thousandths of the window; levels are dB in [SegueFormat.VALUE_SCALE]
 * thousandths, and the floor is written as null (silence), as the format reads it.
 */
object MixCurve {
    /** Knots per lane: fine enough for the curve to read as a curve, few enough to stay a plan. */
    private const val STEPS = 24

    fun reshape(plan: SeguePlan, shape: Float): SeguePlan {
        // 0.25 … 4: the exponent of the position the gains are read at.
        val k = 2.0.pow((shape.coerceIn(0f, 1f).toDouble() * 2.0 - 1.0) * 2.0)
        val levels = listOf(
            lane(LaneSide.OUTGOING) { x -> cos(PI / 2 * x.pow(k)) },
            lane(LaneSide.INCOMING) { x -> sin(PI / 2 * x.pow(k)) },
        )
        // The rest of the plan's lanes play as planned; only the levels are the listener's.
        return plan.copy(lanes = levels + plan.lanes.filter { it.target != Target.LEVEL })
    }

    private fun lane(side: LaneSide, gain: (Double) -> Double): SeguePlan.Lane {
        val knots = (0..STEPS).map { i ->
            val x = i.toDouble() / STEPS
            val g = gain(x).coerceIn(0.0, 1.0)
            val milli = if (g <= 0.0005) null else Math.round(20.0 * log10(g) * SegueFormat.VALUE_SCALE)
            SeguePlan.Knot(Math.round(x * SegueFormat.T_MAX).toInt(), milli, KnotForm.Ramp)
        }.toMutableList()
        // The window starts at its first knot's value instead of ramping in from nowhere.
        knots[0] = knots[0].copy(form = KnotForm.Step)
        return SeguePlan.Lane(side, Target.LEVEL, SegueUnit.DB, knots)
    }
}
