/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

import app.myspoti.automix.segue.SegueFormat
import app.myspoti.automix.segue.SegueDeck
import app.myspoti.automix.segue.SeguePlan
import app.myspoti.automix.segue.SegueValidator
import kotlin.math.roundToLong

/**
 * The listener's own start and end of each song inside one transition — the two ranges the
 * transition editor draws under the songs.
 *
 * A window is a promise about the player's clock: the outgoing song is over at its end point, and
 * the incoming one is heard from its start point. So a plan written for another place is not just
 * re-timed here: its window, and the data plan's own anchors with it, move to where the listener
 * put theirs. When the engine cannot play there at all, the window still ends the song — as the
 * plainest crossfade the player can do by itself ([fade]) — rather than leaving the song whole.
 *
 * The four points arrive as shares of each song (0 … 1), which is how the editor keeps them: a
 * share means the same thing whatever the song's length, and 0 … 1 is "the whole song", i.e. no
 * choice of the listener's at all.
 */
object MixWindow {

    /** The shortest window a transition can play in, in seconds (the player itself asks for as much). */
    const val MIN_LENGTH = 0.35

    /**
     * The window the page draws over, in seconds: its bars at the outgoing song's tempo (four beats a
     * bar, as the editor counts them). The drawing's shares are read against exactly this.
     */
    fun windowSec(bars: Int, bpm: Double?): Double =
        (bars * (if (bpm != null && bpm in 40.0..220.0) 240.0 / bpm else 2.0)).coerceIn(1.0, 120.0)

    /** Whether any of the four points is a choice of the listener's (the whole song is none). */
    fun custom(aIn: Float, aOut: Float, bIn: Float, bOut: Float): Boolean =
        aIn > 0.002f || aOut < 0.998f || bIn > 0.002f || bOut < 0.998f

    /** The window in seconds of each song: A's part and B's, read against the two lengths. */
    class Span(val startA: Double, val endA: Double, val startB: Double, val endB: Double)

    fun span(
        aIn: Float,
        aOut: Float,
        bIn: Float,
        bOut: Float,
        durationA: Double,
        durationB: Double,
    ): Span? {
        if (!custom(aIn, aOut, bIn, bOut)) return null
        if (durationA <= 0.0 || durationB <= 0.0) return null
        return Span(
            startA = aIn.coerceIn(0f, 1f).toDouble() * durationA,
            endA = aOut.coerceIn(0f, 1f).toDouble() * durationA,
            startB = bIn.coerceIn(0f, 1f).toDouble() * durationB,
            endB = bOut.coerceIn(0f, 1f).toDouble() * durationB,
        )
    }

    /**
     * [plan] with the window applied: it ends at A's end point, B is heard from its start point, and
     * the plan is shortened to what each song's part can hold. A window too short to hold a
     * transition, or one that would start before [minExit] (the player is already past it), keeps
     * the plan's own times: a late window is not played late.
     */
    fun apply(
        plan: MixPlan,
        aIn: Float,
        aOut: Float,
        bIn: Float,
        bOut: Float,
        durationA: Double,
        durationB: Double,
        minExit: Double = 0.0,
        entryFloor: Double = 0.0,
        lines: MixCurve.Lines? = null,
        maxLength: Double = Double.MAX_VALUE,
    ): MixPlan {
        val w = span(aIn, aOut, bIn, bOut, durationA, durationB) ?: return plan
        val end = if (w.endA < durationA - 0.05) w.endA else plan.exitA + plan.length
        val entry = if (w.startB > 0.05) w.startB.coerceAtLeast(entryFloor) else plan.entryB
        val length = minOf(plan.length, maxLength, w.endB - entry, end - w.startA)
        if (length < MIN_LENGTH) return plan
        val exit = (end - length).coerceAtLeast(w.startA).coerceAtLeast(0.0)
        if (exit < minExit) return plan
        val played = end - exit
        if (played < MIN_LENGTH) return plan
        if (exit == plan.exitA && entry == plan.entryB && played == plan.length) return plan
        // The data plan carries its own window (each side's anchor in its song, the span between
        // them): moved to A's end point without it, the deck would play at the old place.
        val moved = plan.segue?.let { retime(it, exit - plan.exitA, entry - plan.entryB, played, durationA, durationB) }
        val kept = moved?.takeIf { SegueDeck.playable(it) }
        return MixPlan(
            style = if (kept == null) MixPlan.Style.FADE else plan.style,
            exitA = exit,
            entryB = entry,
            length = played,
            speedB = if (kept == null) 1.0 else plan.speedB,
            beats = if (kept == null) 0 else plan.beats,
            swapAt = plan.swapAt,
            beatShare = plan.beatShare,
            matchB = plan.matchB,
            restoreSec = plan.restoreSec,
            note = plan.note,
            matchA = plan.matchA,
            filtered = plan.filtered,
            segue = kept,
            // Carried whatever plays: the deck reads its own lanes, and the faders (the fallback, or a
            // dropped deck) read the drawing from here.
            lines = lines,
        )
    }

    /**
     * The plainest transition that ends where the window does: a fade the player plays itself. What
     * runs when the planner has no plan for the pair at all, or one the engine cannot move to the
     * listener's cut — their cut still ends the song instead of being ignored.
     *
     * Null when the window cannot play there either (too short, or already behind [minExit]).
     */
    fun fade(
        aIn: Float,
        aOut: Float,
        bIn: Float,
        bOut: Float,
        durationA: Double,
        durationB: Double,
        entryFloor: Double = 0.0,
        maxLength: Double = 6.0,
        minExit: Double = 0.0,
        lines: MixCurve.Lines? = null,
    ): MixPlan? {
        // A page with lines but no part still has a window: the whole songs.
        val w = span(aIn, aOut, bIn, bOut, durationA, durationB)
            ?: if (lines == null) return null else Span(0.0, durationA, entryFloor, durationB)
        val end = if (w.endA < durationA - 0.05) w.endA else durationA
        val entry = if (w.startB > 0.05) w.startB.coerceAtLeast(entryFloor) else entryFloor.coerceAtLeast(0.0)
        val length = minOf(maxLength, w.endB - entry, end - w.startA)
        if (length < MIN_LENGTH) return null
        val exit = end - length
        if (exit < minExit) return null
        return MixPlan(
            MixPlan.Style.FADE, exit, entry, length, 1.0, 0, 0.5, 0.1, 1.0, 0.0,
            "fade: the listener's window", lines = lines,
        )
    }

    /**
     * [p] with its window moved by [dA] seconds of A and [dB] of B, [played] seconds long. The lanes'
     * knots are positions inside the window and stay; the anchors are where in each song it opens,
     * and the gestures are absolute places in A — those the window no longer holds are dropped.
     */
    private fun retime(
        p: SeguePlan,
        dA: Double,
        dB: Double,
        played: Double,
        durationA: Double,
        durationB: Double,
    ): SeguePlan? {
        val anchorA = (p.outgoing.anchorUs + (dA * 1e6).roundToLong()).coerceAtLeast(0L)
        val anchorB = (p.incoming.anchorUs + (dB * 1e6).roundToLong()).coerceAtLeast(0L)
        val span = p.span.copy(lengthUs = (played * 1e6).roundToLong())
        val endA = anchorA + span.lengthUs * p.outgoing.ratePpm / SegueFormat.RATE_NOMINAL
        val moved = p.copy(
            outgoing = p.outgoing.copy(anchorUs = anchorA),
            incoming = p.incoming.copy(anchorUs = anchorB),
            span = span,
            // A gesture placed in the window (a listener's repeat) moves with it; the planner's are
            // places in A, and those the window no longer holds are dropped.
            gestures = p.gestures.filter { it.share || it.atUs in anchorA..endA },
        )
        if (SegueValidator.structural(moved).isNotEmpty()) return null
        // A window that runs past either song's end would ask the deck for audio that is not there.
        if (SegueValidator.windowEnd(moved, moved.outgoing) > us(durationA)) return null
        if (SegueValidator.windowEnd(moved, moved.incoming) > us(durationB)) return null
        return moved
    }

    private fun us(seconds: Double): Long = (seconds * 1e6).roundToLong()
}
