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

    fun reshape(plan: SeguePlan, shape: Float): SeguePlan = shape(plan, shape, 0f)

    /**
     * Both hands of the editor's window: [music] bends the hand-over of the two songs (their
     * `LEVEL` lanes, as [reshape] does) and [vocalDuck] (0 … 1) dips the band the voices sit in
     * (`BAND_CORE`, a bell at ~670 Hz on the engine's deck) at the middle of the window, leaving it
     * untouched at both ends — the straightest way to keep two lead voices from meeting.
     */
    fun shape(plan: SeguePlan, music: Float, vocalDuck: Float): SeguePlan {
        // 0.25 … 4: the exponent of the position the gains are read at.
        val k = 2.0.pow((music.coerceIn(0f, 1f).toDouble() * 2.0 - 1.0) * 2.0)
        val levels = listOf(
            lane(LaneSide.OUTGOING) { x -> cos(PI / 2 * x.pow(k)) },
            lane(LaneSide.INCOMING) { x -> sin(PI / 2 * x.pow(k)) },
        )
        val voices = vocalDuck.coerceIn(0f, 1f)
        if (voices <= 0.005f) {
            // The rest of the plan's lanes play as planned; only the levels are the listener's.
            return plan.copy(lanes = levels + plan.lanes.filter { it.target != Target.LEVEL })
        }
        val duck = listOf(vocalLane(LaneSide.OUTGOING, voices), vocalLane(LaneSide.INCOMING, voices))
        return plan.copy(lanes = levels + duck +
            plan.lanes.filter { it.target != Target.LEVEL && it.target != Target.BAND_CORE })
    }

    /** The deepest the voices go at the middle of the window, in dB. */
    const val VOCAL_DUCK_DB = 20.0

    /** The voices' lane: flat at both edges, deepest in the middle, as far down as [depth]. */
    private fun vocalLane(side: LaneSide, depth: Float): SeguePlan.Lane {
        val knots = (0..STEPS).map { i ->
            val x = i.toDouble() / STEPS
            val db = -VOCAL_DUCK_DB * depth * sin(PI * x)
            SeguePlan.Knot(
                Math.round(x * SegueFormat.T_MAX).toInt(),
                Math.round(db * SegueFormat.VALUE_SCALE),
                KnotForm.Ramp,
            )
        }.toMutableList()
        knots[0] = knots[0].copy(form = KnotForm.Step)
        return SeguePlan.Lane(side, Target.BAND_CORE, SegueUnit.DB, knots)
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
