/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

import app.myspoti.automix.segue.GestureKind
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
    data class Line(
        val from: Float = 0f,
        val to: Float = 1f,
        val shape: Float = 0.5f,
        /**
         * Points the listener put on the line itself: each its own place in the window and its own
         * level there (1 = whole, 0 = silent; for the voices, the depth of the cut). With one of
         * them the line stops being a single bend and becomes whatever was drawn.
         */
        val points: List<Point> = emptyList(),
    ) {
        val start: Float get() = from.coerceIn(0f, 0.98f)
        val end: Float get() = to.coerceIn(start + 0.02f, 1f)
        /** No setting of the listener's: the line runs the whole window, unhurried, uncut. */
        val neutral: Boolean get() = start <= 0.001f && end >= 0.999f && points.isEmpty()

        /** The line's own points, kept inside its span and in order. */
        val inside: List<Point> by lazy {
            points
                .map { Point(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
                .filter { it.x > start + 0.005f && it.x < end - 0.005f }
                .sortedBy { it.x }
        }

        /** The line read as a whole: its two ends and the points between, for the faders and the voices. */
        internal val controlUp: List<Point> by lazy { (listOf(Point(start, 1f)) + inside + Point(end, 0f)).sortedBy { it.x } }
        internal val controlDown: List<Point> by lazy { (listOf(Point(start, 0f)) + inside + Point(end, 1f)).sortedBy { it.x } }
        internal val controlVoices: List<Point> by lazy { (listOf(Point(start, 0f)) + inside + Point(end, 0f)).sortedBy { it.x } }
    }

    /** One point of a line: [x] its share of the window, [y] the level there. */
    data class Point(val x: Float, val y: Float)

    /**
     * A repeat the listener drew: the stretch of the window between [from] and [to], played [count]
     * times, then the songs carry on from where that leaves them. A count of 0 is no repeat at all.
     */
    data class Loop(val from: Float = 0.25f, val to: Float = 0.5f, val count: Int = 2) {
        val start: Float get() = from.coerceIn(0f, 0.94f)
        val end: Float get() = to.coerceIn(start + 0.06f, 1f)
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
        if (t <= from) return if (outgoing) 1.0 else 0.0
        if (t >= to) return if (outgoing) 0.0 else 1.0
        val g = if (line.inside.isEmpty()) {
            val u = ((t - from) / (to - from)).coerceIn(0.0, 1.0)
            if (outgoing) cos(PI / 2 * u.pow(exponent(line.shape))) else sin(PI / 2 * u.pow(exponent(line.shape)))
        } else {
            through(t, if (outgoing) line.controlUp else line.controlDown)
        }
        return g.coerceIn(0.0, 1.0)
    }

    /** The voices' depth at [x]: the arc of the line, or the points it was drawn with. */
    fun voiceDepth(x: Double, line: Line): Double {
        val from = line.start.toDouble()
        val to = line.end.toDouble()
        val t = x.coerceIn(0.0, 1.0)
        if (t <= from || t >= to) return 0.0
        if (line.inside.isEmpty()) return line.shape.coerceIn(0f, 1f).toDouble() * sin(PI * (t - from) / (to - from))
        return through(t, line.controlVoices).coerceIn(0.0, 1.0)
    }

    /** The level at [t] along a control line, a smoothstep between each two points: a curve, not a corner. */
    private fun through(t: Double, pts: List<Point>): Double {
        if (pts.isEmpty()) return 0.0
        if (t <= pts.first().x) return pts.first().y.toDouble()
        if (t >= pts.last().x) return pts.last().y.toDouble()
        var i = 0
        while (i < pts.size - 2 && t > pts[i + 1].x) i++
        val a = pts[i]
        val b = pts[i + 1]
        val span = (b.x - a.x).toDouble()
        if (span <= 1e-6) return b.y.toDouble()
        val u = ((t - a.x) / span).coerceIn(0.0, 1.0)
        return a.y + (b.y - a.y) * (u * u * (3 - 2 * u))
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
        /** The repeat the listener drew on the first song's panel, and on the second's. */
        loopA: Loop? = null,
        loopB: Loop? = null,
    ): SeguePlan {
        val levels = listOf(lane(LaneSide.OUTGOING, musicA), lane(LaneSide.INCOMING, musicB))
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
        // The one gesture Custom may keep: the listener's own repeat. The planner's gestures are its
        // ornaments and go with the rest of its sound; a repeat the listener drew is the drawing.
        //
        // Written as a share of the window, in millionths, not as a time in A: the same two points
        // are then the region they drew in whatever window the deck ends up playing — the editor's
        // cut or a retime do not move it — and each song reads it in its own timeline, so both
        // repeat it and the stretch is heard as it was drawn, not only one deck's half of it.
        fun repeat(l: Loop, on: LaneSide): SeguePlan.Gesture {
            val from = l.start.toDouble()
            val share = (l.end - l.start).coerceAtLeast(0.01f).toDouble()
            return SeguePlan.Gesture(
                GestureKind.LOOP,
                Math.round(from * 1_000_000),
                Math.round(share * 1_000_000).toInt().coerceAtLeast(1),
                l.count,
                share = true,
                side = on,
            )
        }
        val repeat = buildList {
            loopA?.takeIf { it.count > 0 }?.let { add(repeat(it, LaneSide.OUTGOING)) }
            loopB?.takeIf { it.count > 0 }?.let { add(repeat(it, LaneSide.INCOMING)) }
        }
        return plan.copy(lanes = levels + voices, span = window, gestures = repeat)
    }

    /** The exponent of the position a gain is read at: 0.25 … 4, the middle being the equal-power blend. */
    private fun exponent(shape: Float): Double =
        2.0.pow((shape.coerceIn(0f, 1f).toDouble() * 2.0 - 1.0) * 2.0)

    /** The deepest the voices' cut goes at the middle of its line. */
    const val VOCAL_DUCK_DB = 20.0

    /** The voices' line: flat outside its span, deepest at its middle. */
    private fun vocalLane(side: LaneSide, line: Line): SeguePlan.Lane {
        val knots = (0..STEPS).map { i ->
            val x = i.toDouble() / STEPS
            val v = voiceDepth(x, line)
            SeguePlan.Knot(
                Math.round(x * SegueFormat.T_MAX).toInt(),
                Math.round(v * SegueFormat.VALUE_SCALE),
                KnotForm.Ramp,
            )
        }.toMutableList()
        knots[0] = knots[0].copy(form = KnotForm.Step)
        return SeguePlan.Lane(side, Target.VOCAL_SPLIT, SegueUnit.RATIO, knots)
    }

    /** A song's fader: full until its line starts, its own bend (and points) along it, silent after it. */
    private fun lane(side: LaneSide, line: Line): SeguePlan.Lane {
        val outgoing = side == LaneSide.OUTGOING
        val knots = (0..STEPS).map { i ->
            val x = i.toDouble() / STEPS
            val g = level(x, line, outgoing)
            val milli = if (g <= 0.0005) null else Math.round(20.0 * log10(g) * SegueFormat.VALUE_SCALE)
            SeguePlan.Knot(Math.round(x * SegueFormat.T_MAX).toInt(), milli, KnotForm.Ramp)
        }.toMutableList()
        // The window starts at its first knot's value instead of ramping in from nowhere.
        knots[0] = knots[0].copy(form = KnotForm.Step)
        return SeguePlan.Lane(side, Target.LEVEL, SegueUnit.DB, knots)
    }
}
