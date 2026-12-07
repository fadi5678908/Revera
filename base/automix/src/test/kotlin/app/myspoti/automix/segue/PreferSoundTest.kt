/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix.segue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * The transition editor's preset, as the plan engine reads it: [SegueRequest.preferSound] keeps the
 * styles of that one sound and nothing else. A pair with none of them gets no plan, which is how
 * AutoMix.decide falls back (its window first, then the planner's own choice).
 */
class PreferSoundTest {
    private val t = SegueTuning(planner = SegueTuning.PLANNER_ORPHEON)

    /** A steady song: bars of four beats, a section every [sectionBars] bars, level -10 dB except where told. */
    private fun song(
        key: String,
        duration: Double = 200.0,
        bpm: Double = 120.0,
        genre: GenreFamily = GenreFamily.POP,
        sectionBars: Int = 16,
        grid: Boolean = true,
        fade: SongRange? = null,
        silentEnd: Double = 0.0,
    ): SongMap {
        val beat = 60 / bpm
        val count = ((duration - silentEnd) / beat).toInt()
        val beats = DoubleArray(count) { it * beat }
        val downs = DoubleArray(count / 4) { beats[it * 4] }
        val sections = generateSequence(sectionBars) { it + sectionBars }.takeWhile { it < downs.size }.map { downs[it] }.toList().toDoubleArray()
        val curve = FloatArray((duration / 0.5).toInt()) { i ->
            val at = i * 0.5
            when {
                at >= duration - silentEnd -> SongMap.FLOOR_DB.toFloat()
                fade != null && at >= fade.fromSec -> (-10.0 - 50.0 * ((at - fade.fromSec) / fade.lengthSec).coerceAtMost(1.0)).toFloat()
                else -> -10f
            }
        }
        return SongMap(duration, beats, downs, SongThirds(bpm, bpm, bpm), 4, sections, 0.5, curve, SongThirds(-10.0, -10.0, -10.0), emptyList(),
            fadeOut = fade, genre = genre, confidence = SongConfidence(grid = if (grid) 0.9 else 0.0, sections = 0.8), audioKey = key, gridKey = key)
    }

    private fun plan(a: SongMap, b: SongMap, prefer: StyleSound?) =
        OrpheonPolicy.plan(a, b, OrpheonRequest(tuning = t, preferSound = prefer))

    /** Pairs of every shape the catalogue knows: locked, a fading end, an end without a grid. */
    private fun pairs() = listOf(
        song("a") to song("b", bpm = 123.6),
        song("a-fade", grid = false, fade = SongRange(165.0, 198.0), sectionBars = 8) to song("b-fade"),
        song("a-silence", grid = false, silentEnd = 6.0) to song("b-silence", grid = false),
        song("a-plain", grid = false) to song("b-plain", grid = false),
    )

    @Test fun aPreferredSoundIsTheOnlySoundThePlannerKeeps() {
        for ((a, b) in pairs()) {
            for (sound in StyleSound.values()) {
                val o = plan(a, b, sound)
                // None of that sound on this pair: no plan, and the caller falls back (see AutoMix.decide).
                o.style?.let { assertEquals("${a.audioKey}/${b.audioKey}: asked $sound", sound, it.sound) }
            }
        }
    }

    @Test fun thePlannersOwnChoiceIsUntouchedWithoutAPreference() {
        val a = song("a"); val b = song("b", bpm = 123.6)
        val own = plan(a, b, null)
        assertNotNull(own.style)
        assertEquals(own.style, plan(a, b, null).style)
    }

    @Test fun aFadeIsAlwaysThereWhereTheCatalogueHasOne() {
        // A pair the fallback family plans for: the plain fade must survive the narrowing.
        val a = song("a-plain", grid = false); val b = song("b-plain", grid = false)
        val o = plan(a, b, StyleSound.PLAIN_FADE)
        assertNotNull(o.style)
        assertEquals(StyleSound.PLAIN_FADE, o.style!!.sound)
    }
}
