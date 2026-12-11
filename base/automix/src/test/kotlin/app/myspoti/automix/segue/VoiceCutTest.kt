/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix.segue

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The voices' cut in the deck: the middle of the image taken down **in the band a voice occupies**,
 * so a kick, a sub or a cymbal's air are not cut with it ([SegueDeck]).
 */
class VoiceCutTest {

    private fun knots(milli: Long) = listOf(
        SeguePlan.Knot(0, milli, KnotForm.Step),
        SeguePlan.Knot(SegueFormat.T_MAX, milli, KnotForm.Ramp),
    )

    private fun plan(depth: Double?): SeguePlan = SeguePlan(
        origin = SeguePlan.Origin("test", "test"),
        outgoing = SeguePlan.Side("a", null, 0L, SegueFormat.RATE_NOMINAL),
        incoming = SeguePlan.Side("b", null, 0L, SegueFormat.RATE_NOMINAL),
        span = SeguePlan.Span(1_000_000L, 1, UnitKind.BEAT, Clock.ELAPSED),
        pulse = SeguePlan.Pulse(PulseState.FREE, null, null),
        lanes = listOfNotNull(
            SeguePlan.Lane(LaneSide.OUTGOING, Target.LEVEL, SegueUnit.DB, knots(0L)),
            depth?.let {
                SeguePlan.Lane(LaneSide.OUTGOING, Target.VOCAL_SPLIT, SegueUnit.RATIO, knots(Math.round(it * 1_000)))
            },
        ),
    )

    private val rate = 48_000
    private val frames = rate / 2

    /** [left] and [right] tones over half a second, in interleaved stereo. */
    private fun tone(leftHz: Double, leftAmp: Double, rightHz: Double, rightAmp: Double): FloatArray {
        val x = FloatArray(frames * 2)
        for (i in 0 until frames) {
            x[i * 2] = (leftAmp * sin(2 * PI * leftHz * i / rate)).toFloat()
            x[i * 2 + 1] = (rightAmp * sin(2 * PI * rightHz * i / rate)).toFloat()
        }
        return x
    }

    /** Root mean square of one channel, past the filters' settling time. */
    private fun rms(x: FloatArray, channel: Int): Double {
        var sum = 0.0
        var n = 0
        for (i in frames / 5 until frames) {
            val v = x[i * 2 + channel].toDouble()
            sum += v * v
            n++
        }
        return sqrt(sum / n)
    }

    private fun play(depth: Double?, x: FloatArray): FloatArray {
        SegueDeck(plan(depth), LaneSide.OUTGOING, rate, 2).process(x, frames, 0L)
        return x
    }

    @Test
    fun `a voice in the middle of the image is cut, and cut deeply`() {
        val x = tone(1_000.0, 0.25, 1_000.0, 0.25)
        val before = rms(x, 0)
        val after = rms(play(1.0, x), 0)
        assertTrue("1 kHz fell from $before to $after", after < before * 0.2)
    }

    @Test
    fun `a bass panned to one side keeps its level`() {
        // 60 Hz on the left only: it sits in the image's middle too, but below a voice's band.
        val x = tone(60.0, 0.25, 60.0, 0.0)
        val before = rms(x, 0)
        val after = rms(play(1.0, x), 0)
        assertTrue("60 Hz went from $before to $after", after > before * 0.9)
    }

    @Test
    fun `the air above a voice keeps its level`() {
        val x = tone(9_000.0, 0.2, 0.0, 0.0)
        val before = rms(x, 0)
        val after = rms(play(1.0, x), 0)
        assertTrue("9 kHz went from $before to $after", after > before * 0.8)
    }

    @Test
    fun `a line at zero leaves the sample untouched`() {
        val x = tone(1_000.0, 0.25, 700.0, 0.12)
        val original = x.copyOf()
        val out = play(0.0, x)
        for (i in out.indices) assertEquals(original[i].toDouble(), out[i].toDouble(), 0.0)
    }

    @Test
    fun `a sine in the middle is a voice, a sine on the side is not`() {
        // The cut works on the middle of the image: the same tone, panned hard, is left alone.
        val centre = tone(1_000.0, 0.25, 1_000.0, 0.25).let { rms(play(1.0, it), 0) }
        val side = tone(1_000.0, 0.25, 1_000.0, -0.25).let { rms(play(1.0, it), 0) }
        assertTrue("centre $centre vs side $side", centre < side * 0.3)
        assertTrue(abs(side - 0.25 / sqrt(2.0)) < 0.02)
    }
}
