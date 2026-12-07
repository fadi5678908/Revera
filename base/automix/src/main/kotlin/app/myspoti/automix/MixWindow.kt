/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

/**
 * The listener's own start and end of each song inside one transition — the two ranges the
 * transition editor draws under the songs. Only the plan's times move: where the outgoing song
 * hands over (its end point) and where the incoming one comes in (its start point). The sound,
 * its shape and its lanes stay the planner's.
 *
 * The four points arrive as shares of each song (0 … 1), which is how the editor keeps them: a
 * share means the same thing whatever the song's length, and 0 … 1 is "the whole song", i.e. no
 * choice of the listener's at all.
 */
object MixWindow {

    /** The shortest window a transition can play in, in seconds (the player itself asks for as much). */
    const val MIN_LENGTH = 0.35

    /** Whether any of the four points is a choice of the listener's (the whole song is none). */
    fun custom(aIn: Float, aOut: Float, bIn: Float, bOut: Float): Boolean =
        aIn > 0.002f || aOut < 0.998f || bIn > 0.002f || bOut < 0.998f

    /**
     * [plan] with those points applied. The mix ends at A's end point (its length shortened so it
     * does, and so B's part can hold all of it) and B starts at B's start point, never before the
     * plan's own entry (`bEntry`, the first playable moment of B). A window too short to hold a
     * transition, or one that would start before [minExit] (the player is already past it), keeps
     * the planner's times: a late window is not played late.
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
    ): MixPlan {
        if (!custom(aIn, aOut, bIn, bOut)) return plan
        if (durationA <= 0.0 || durationB <= 0.0) return plan
        val startA = aIn.coerceIn(0f, 1f).toDouble() * durationA
        val stopA = aOut.coerceIn(0f, 1f).toDouble() * durationA
        val startB = bIn.coerceIn(0f, 1f).toDouble() * durationB
        val stopB = bOut.coerceIn(0f, 1f).toDouble() * durationB
        if (stopA - startA < MIN_LENGTH || stopB - startB < MIN_LENGTH) return plan
        // A's part: the plan's own end unless the listener moved it, cut down to what B can take.
        val planEnd = plan.exitA + plan.length
        val end = if (stopA < durationA - 0.05) stopA else planEnd
        val length = plan.length.coerceAtMost(stopB - startB).coerceAtMost(end - startA)
        if (length < MIN_LENGTH) return plan
        val exit = (end - length).coerceAtLeast(startA).coerceAtLeast(0.0)
        val played = (end - exit).coerceAtLeast(0.0)
        if (played < MIN_LENGTH || exit < minExit) return plan
        // B never starts before its first playable moment ([entryFloor]: its content start, else 0).
        val entry = if (startB > 0.05) startB.coerceAtLeast(entryFloor) else plan.entryB
        if (exit == plan.exitA && entry == plan.entryB && played == plan.length) return plan
        return MixPlan(
            plan.style, exit, entry, played, plan.speedB, plan.beats, plan.swapAt, plan.beatShare,
            plan.matchB, plan.restoreSec, plan.note, plan.matchA, plan.filtered, plan.segue,
        )
    }
}
