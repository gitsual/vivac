package dev.vivac.launcher.pc

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What is kept of a session between connections: who, what it was called, where. Never its screen, its question or its key. */
data class SeenSession(val agent: String, val title: String, val ws: Int, val dir: String)

/** The computer's sessions as they were last seen, at [at] (epoch millis). */
data class LastSeen(val at: Long, val sessions: List<SeenSession>) {
    /** The time of day, `HH:MM`, in [zone]. */
    fun clock(zone: ZoneId = ZoneId.systemDefault()): String = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(at).atZone(zone))
}

/**
 * The last list of sessions, for the page to show while the computer is away. One key (`lastSeen`) in its own preferences
 * file, which is not part of the camp's copy. Written at most every 30 seconds, or at once when [force]d (the link just
 * dropped); an empty list never replaces a good one.
 */
class LastSeenStore(private val prefs: SharedPreferences, private val clock: () -> Long = System::currentTimeMillis) {
    private var wrote = Long.MIN_VALUE

    /** Stores [sessions]; false when it was too soon (and not [force]d) or there was nothing to keep. */
    fun save(sessions: List<PcSession>, force: Boolean = false): Boolean {
        val now = clock()
        if (sessions.isEmpty() || (!force && wrote != Long.MIN_VALUE && now - wrote < EVERY_MS)) return false
        val list = JSONArray()
        sessions.forEach { list.put(JSONObject().put("agent", it.agent).put("title", it.title).put("ws", it.ws).put("dir", it.dir)) }
        prefs.edit().putString(KEY, JSONObject().put("at", now).put("s", list).toString()).apply()
        wrote = now
        return true
    }

    /** What was stored, or null when nothing was or it is not readable. */
    fun read(): LastSeen? = try {
        val o = JSONObject(prefs.getString(KEY, null) ?: return null)
        val list = o.getJSONArray("s")
        LastSeen(o.getLong("at"), (0 until list.length()).mapNotNull { i ->
            list.optJSONObject(i)?.takeIf { it.has("title") }?.let { SeenSession(it.optString("agent", "none"), it.optString("title"), it.optInt("ws", 0), it.optString("dir", "")) }
        })
    } catch (_: JSONException) {
        null
    }

    private companion object {
        const val KEY = "lastSeen"
        const val EVERY_MS = 30_000L
    }
}
