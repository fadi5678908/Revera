/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

import app.myspoti.automix.segue.KnotForm
import app.myspoti.automix.segue.LaneSide
import app.myspoti.automix.segue.SegueFormat
import app.myspoti.automix.segue.SeguePlan
import app.myspoti.automix.segue.SegueUnit
import app.myspoti.automix.segue.Target
import app.myspoti.automix.segue.UnitKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * The transition editor's lines written into a plan.
 *
 * The page draws four lines, one music line and one voices line per song. Each has its own start
 * and end in the window and its own shape between them ([MixCurve.Line]): a song's voices can come
 * in before its music, or go before it, and both can start anywhere in the transition rather than
 * running it end to end. Every other lane of the planner's plan (the shelves, the bass swap, the
 * filters) is kept as it was: the listener shapes the fade and the voices, the engine keeps the
 * transition musical.
 *
 * Positions are the plan's thousandths of the window; levels are dB in [SegueFormat.VALUE_SCALE]
 * thousandths (the floor written as null, silence), the voices' cut a ratio in the same thousandths.
 */
object MixCurve {
    /** Knots per lane: fine enough for a curve to read as a curve, few enough to stay a plan. */
    private const val STEPS = 72

    /**
     * One line of the window: where it starts and where it ends, in shares of the window, and its
     * own shape between them. A line that starts before the other lets its song arrive first —
     * the voices can come in before the music, and the other way round.
     *
     * [shape] is the music's bend (0.5 is the equal-power blend) or, for the voices, the depth
     * (0 … 1) of the cut.
     */
    data class Line(val from: Float = 0f, val to: Float = 1f, val shape: Float = 0.5f) {
        val start: Float get() = from.coerceIn(0f, 0.98f)
        val end: Float get() = to.coerceIn(start + 0.02f, 1f)
        /** No setting of the listener's: the line runs the whole window, unhurried, uncut. */
        val neutral: Boolean get() = start <= 0.001f && end >= 0.999f
    }

    /**
     * The four lines as something the player's own faders can follow — what plays when the deck has
     * no plan for the pair (or the engine refuses there): the music lines then shape the crossfade
     * instead of the equal-power blend of the preset.
     */
    class Lines(val musicA: Line, val musicB: Line, val vocalA: Line, val vocalB: Line) {
        val neutral: Boolean get() = musicA.neutral && musicB.neutral
        companion object {
            val NONE = Lines(Line(), Line(), Line(shape = 0f), Line(shape = 0f))
        }
    }

    /**
     * A song's music at [x] (0 … 1 of the window) along its line: full before the line starts, its
     * own bend along it, silent once it ends. The same numbers [shape] writes into a lane.
     */
    fun level(x: Double, line: Line, outgoing: Boolean): Double {
        val from = line.start.toDouble()
        val to = line.end.toDouble()
        val t = x.coerceIn(0.0, 1.0)
        val g = when {
            t <= from -> if (outgoing) 1.0 else 0.0
            t >= to -> if (outgoing) 0.0 else 1.0
            else -> {
                val u = ((t - from) / (to - from)).coerceIn(0.0, 1.0)
                if (outgoing) cos(PI / 2 * u.pow(exponent(line.shape))) else sin(PI / 2 * u.pow(exponent(line.shape)))
            }
        }
        return g.coerceIn(0.0, 1.0)
    }

    fun reshape(plan: SeguePlan, shape: Float): SeguePlan =
        shape(plan, Line(shape = shape), Line(shape = shape), Line(shape = 0f), Line(shape = 0f))

    /**
     * The editor's four lines, one pair per song. [musicA] and [musicB] place and bend each song's
     * own hand-over (`LEVEL`: the first lets go along a cosine, the second arrives along a sine),
     * and [vocalA] and [vocalB] cut the voices (`VOCAL_SPLIT`: the middle of the stereo image, held
     * down as far as their shape says) over their own span of the window.
     *
     * A song's line touches that song's lanes only, and every lane is flat outside its line.
     *
     * This is the whole of a Custom transition: the planner's own lanes (the shelves, the bass swap,
     * the sweeps), its gestures and its length give way to the drawing. [bars] and [lengthSec] are
     * the page's window — the drawing's shares are read against exactly that window, so 86% of it is
     * 86% of what is heard.
     */
    fun shape(
        plan: SeguePlan,
        musicA: Line,
        musicB: Line,
        vocalA: Line,
        vocalB: Line,
        bars: Int? = null,
        lengthSec: Double? = null,
    ): SeguePlan {
        val levels = listOf(
            lane(LaneSide.OUTGOING, musicA) { u -> cos(PI / 2 * u.pow(exponent(musicA.shape))) },
            lane(LaneSide.INCOMING, musicB) { u -> sin(PI / 2 * u.pow(exponent(musicB.shape))) },
        )
        val voices = buildList {
            if (!vocalA.neutral || vocalA.shape > 0.005f) add(vocalLane(LaneSide.OUTGOING, vocalA))
            if (!vocalB.neutral || vocalB.shape > 0.005f) add(vocalLane(LaneSide.INCOMING, vocalB))
        }.filter { it.knots.any { k -> (k.valueMilli ?: 0L) != 0L } }
        // Nothing of the planner's is left to move the sound they did not draw: its lanes would be a
        // second hand on the same fader (a bass kill, a filter sweep) and its gestures an ornament.
        val window = lengthSec?.takeIf { it > 0.0 }?.let { sec ->
            val units = bars?.takeIf { it > 0 }
            plan.span.copy(
                lengthUs = Math.round(sec * 1e6),
                musicalUnits = units ?: plan.span.musicalUnits,
                unitKind = if (units != null) UnitKind.BAR else plan.span.unitKind,
            )
        } ?: plan.span
        return plan.copy(lanes = levels + voices, span = window, gestures = emptyList())
    }

    /** The exponent of the position a gain is read at: 0.25 … 4, the middle being the equal-power blend. */
    private fun exponent(shape: Float): Double =
        2.0.pow((shape.coerceIn(0f, 1f).toDouble() * 2.0 - 1.0) * 2.0)

    /** The deepest the voices' cut goes at the middle of its line. */
    const val VOCAL_DUCK_DB = 20.0

    /** The voices' line: flat outside its span, deepest at its middle. */
    private fun vocalLane(side: LaneSide, line: Line): SeguePlan.Lane {
        val from = line.start
        val to = line.end
        val depth = line.shape.coerceIn(0f, 1f)
        val knots = (0..STEPS).map { i ->
            val x = i.toDouble() / STEPS
            val v = if (x <= from || x >= to) 0.0 else depth * sin(PI * (x - from) / (to - from))
            SeguePlan.Knot(
                Math.round(x * SegueFormat.T_MAX).toInt(),
                Math.round(v * SegueFormat.VALUE_SCALE),
                KnotForm.Ramp,
            )
        }.toMutableList()
        knots[0] = knots[0].copy(form = KnotForm.Step)
        return SeguePlan.Lane(side, Target.VOCAL_SPLIT, SegueUnit.RATIO, knots)
    }

    /** A song's fader: full until its line starts, its own bend along it, silent once it ends. */
    private fun lane(side: LaneSide, line: Line, gain: (Double) -> Double): SeguePlan.Lane {
        val from = line.start
        val to = line.end
        val outgoing = side == LaneSide.OUTGOING
        val knots = (0..STEPS).map { i ->
            val x = i.toDouble() / STEPS
            val g = when {
                x <= from -> if (outgoing) 1.0 else 0.0
                x >= to -> if (outgoing) 0.0 else 1.0
                else -> gain((x - from) / (to - from))
            }.coerceIn(0.0, 1.0)
            val milli = if (g <= 0.0005) null else Math.round(20.0 * log10(g) * SegueFormat.VALUE_SCALE)
            SeguePlan.Knot(Math.round(x * SegueFormat.T_MAX).toInt(), milli, KnotForm.Ramp)
        }.toMutableList()
        // The window starts at its first knot's value instead of ramping in from nowhere.
        knots[0] = knots[0].copy(form = KnotForm.Step)
        return SeguePlan.Lane(side, Target.LEVEL, SegueUnit.DB, knots)
    }
}
