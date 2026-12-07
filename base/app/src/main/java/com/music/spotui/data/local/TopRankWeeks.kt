package com.music.spotui.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Each calendar week's top artists and top tracks, as the listening-stats screen showed them,
 * kept for a few weeks: the following week can then say where an artist moved (the ▲/▼ beside
 * its rank) and how many weeks it has been in the top 10. Stays on the phone, like [ListenHistory].
 */
object TopRankWeeks {
    /** What is ranked: artists or tracks (two separate files). */
    enum class Kind(val fileName: String) {
        ARTISTS("top-artists-weeks.json"),
        TRACKS("top-tracks-weeks.json"),
    }

    /** How many weeks back are kept: enough for the stat, small enough to stay a short file. */
    private const val KEEP_WEEKS = 10

    private val lock = Any()
    private val files = HashMap<Kind, File>()
    private val cache = HashMap<Kind, MutableMap<Long, List<String>>>()

    fun init(context: Context) = synchronized(lock) {
        Kind.entries.forEach { files[it] = File(context.filesDir, it.fileName) }
        cache.clear()
    }

    private fun load(kind: Kind): MutableMap<Long, List<String>> = synchronized(lock) {
        cache[kind]?.let { return it }
        val map = LinkedHashMap<Long, List<String>>()
        val f = files[kind]
        if (f != null && f.isFile) runCatching {
            val o = JSONObject(f.readText())
            o.keys().forEach { k ->
                val at = k.toLongOrNull() ?: return@forEach
                val arr = o.optJSONArray(k) ?: return@forEach
                map[at] = List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
            }
        }
        cache[kind] = map
        map
    }

    /**
     * [keys] become this week's list (better first). A week is written again every time the
     * screen opens, so the list follows the account until the week ends; older weeks stay.
     */
    fun record(kind: Kind, weekStartMs: Long, keys: List<String>) = synchronized(lock) {
        val map = load(kind)
        map[weekStartMs] = keys
        while (map.size > KEEP_WEEKS) {
            val oldest = map.keys.minOrNull() ?: break
            map.remove(oldest)
        }
        val f = files[kind] ?: return@synchronized
        runCatching {
            val o = JSONObject()
            map.forEach { (week, list) -> o.put(week.toString(), JSONArray(list)) }
            f.writeText(o.toString())
        }
        Unit
    }

    /** The latest week before [weekStartMs], or null when this is the first week kept. */
    fun previous(kind: Kind, weekStartMs: Long): List<String>? = synchronized(lock) {
        load(kind).entries.filter { it.key < weekStartMs }.maxByOrNull { it.key }?.value
    }

    /** How many kept weeks up to [weekStartMs] have [key] in their top [top]. */
    fun weeksInTop(kind: Kind, key: String, weekStartMs: Long, top: Int = 10): Int = synchronized(lock) {
        load(kind).entries.count { (week, list) -> week <= weekStartMs && list.indexOf(key) in 0 until top }
    }

    /** Forgets everything (sign-out: the lists belong to one account). */
    fun clear() = synchronized(lock) {
        cache.clear()
        files.values.forEach { runCatching { it.delete() } }
    }
}
