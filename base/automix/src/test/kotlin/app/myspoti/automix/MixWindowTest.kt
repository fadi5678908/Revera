/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The transition editor's two ranges, written into a plan: [MixWindow]. */
class MixWindowTest {

    private fun plan(exitA: Double = 200.0, entryB: Double = 0.0, length: Double = 8.0) =
        MixPlan(MixPlan.Style.FADE, exitA, entryB, length, 1.0, 0, 0.5, 0.1, 1.0, 0.0, "test")

    @Test
    fun `the whole song is no choice at all`() {
        assertFalse(MixWindow.custom(0f, 1f, 0f, 1f))
        assertTrue(MixWindow.custom(0f, 0.8f, 0f, 1f))
        assertTrue(MixWindow.custom(0.1f, 1f, 0f, 1f))
        assertTrue(MixWindow.custom(0f, 1f, 0.2f, 1f))
        assertTrue(MixWindow.custom(0f, 1f, 0f, 0.7f))
        val p = plan()
        assertSame(p, MixWindow.apply(p, 0f, 1f, 0f, 1f, 200.0, 180.0))
    }

    @Test
    fun `the outgoing song's end point moves the mix`() {
        // A 200 s song, its part ends at 3:00 (0.9), the plan is 8 s long.
        // A's part ends at 3:00: the mix is over by then, so it begins its 8 s 3:00 − 8 s = 2:52.
        val p = MixWindow.apply(plan(), 0f, 0.9f, 0f, 1f, durationA = 200.0, durationB = 180.0)
        assertEquals(172.0, p.exitA, 1e-3)
        assertEquals(8.0, p.length, 1e-3)
        assertEquals(180.0, p.endA, 1e-3)
    }

    @Test
    fun `the incoming song's start point is its entry`() {
        val p = MixWindow.apply(plan(), 0f, 1f, 0.25f, 1f, durationA = 200.0, durationB = 180.0)
        assertEquals(45.0, p.entryB, 1e-3)
        assertEquals(200.0, p.exitA, 1e-3)
        assertEquals(8.0, p.length, 1e-3)
    }

    @Test
    fun `a short part of the incoming song shortens the window`() {
        // B's part is 3 s: the mix cannot be 8 s long over it.
        val p = MixWindow.apply(plan(), 0f, 1f, 0.10f, 0.116f, durationA = 200.0, durationB = 180.0)
        assertTrue(p.length in 0.35..3.0001)
        assertEquals(p.exitA + p.length, 208.0, 1e-3)
    }

    @Test
    fun `a short part of the outgoing song shortens the window too`() {
        // A's part is 2 s: the mix ends where it does, and is only 2 s long.
        val p = MixWindow.apply(plan(), 0.50f, 0.51f, 0f, 1f, durationA = 200.0, durationB = 180.0)
        assertEquals(100.0, p.exitA, 1e-3)
        assertEquals(2.0, p.length, 1e-3)
        assertEquals(102.0, p.endA, 1e-3)
    }

    @Test
    fun `a window the player is already past keeps the plan`() {
        val p = plan()
        // The mix would have to begin at 180 s, but the player is at 190 s already.
        assertSame(p, MixWindow.apply(p, 0f, 0.9f, 0f, 1f, durationA = 200.0, durationB = 180.0, minExit = 190.0))
    }

    @Test
    fun `B never starts before its first playable moment`() {
        val p = MixWindow.apply(plan(entryB = 1.5), 0f, 1f, 0.001f, 1f, durationA = 200.0, durationB = 180.0, entryFloor = 1.5)
        // A start point before the song's content start is held at it.
        assertEquals(1.5, p.entryB, 1e-3)
    }

    @Test
    fun `unknown lengths keep the plan`() {
        val p = plan()
        assertSame(p, MixWindow.apply(p, 0f, 0.5f, 0f, 1f, durationA = 0.0, durationB = 180.0))
    }

    @Test
    fun `the sound and the lanes are left alone`() {
        val p = plan()
        val w = MixWindow.apply(p, 0f, 0.9f, 0.1f, 1f, durationA = 200.0, durationB = 180.0)
        assertEquals(p.style, w.style)
        assertEquals(p.matchB, w.matchB, 1e-9)
        assertEquals(p.note, w.note)
        assertEquals(p.segue, w.segue)
    }
}
