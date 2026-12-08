package dev.vivac.launcher.pc

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One window of the computer: Hyprland's address, its class and its title. */
data class NativeWindow(val addr: String, val cls: String, val title: String)

data class NativeWorkspace(val id: Int, val windows: List<NativeWindow>)

/**
 * The computer's ten workspaces as the phone knows them: which set ([set] is 11, or 1 while the sets are swapped),
 * which one is [shown] on the phone's screen and which window has [focus]. Immutable: each message from the computer
 * gives a new one, and a message that makes no sense gives the same one back.
 */
data class Workspaces(
    val set: Int = 11,
    val shown: Int = 0,
    val focus: String = "",
    val ws: List<NativeWorkspace> = emptyList(),
) {
    fun windows(id: Int): List<NativeWindow> = ws.firstOrNull { it.id == id }?.windows.orEmpty()

    /** The workspaces with something in them. */
    fun occupied(): List<Int> = ws.filter { it.windows.isNotEmpty() }.map { it.id }

    /** Applies one `n` message: `snap` (everything), `ws` (one workspace replaced) or `meta` (shown and focus). */
    fun after(kind: String, json: String): Workspaces = try {
        when (kind) {
            "snap" -> snapshot(JSONObject(json)) ?: this
            "ws" -> replaced(JSONObject(json)) ?: this
            "meta" -> JSONObject(json).let { copy(shown = it.getInt("shown"), focus = it.optString("focus", "")) }
            else -> this
        }
    } catch (_: JSONException) {
        this
    }

    private fun snapshot(o: JSONObject): Workspaces? {
        val list = o.optJSONArray("ws") ?: return null
        val spaces = (0 until list.length()).map { workspace(list.optJSONObject(it) ?: return null) ?: return null }
        return Workspaces(o.getInt("set"), o.optInt("shown", 0), o.optString("focus", ""), spaces)
    }

    private fun replaced(o: JSONObject): Workspaces? {
        val next = workspace(o) ?: return null
        if (ws.none { it.id == next.id }) return null
        return copy(ws = ws.map { if (it.id == next.id) next else it })
    }

    private fun workspace(o: JSONObject): NativeWorkspace? {
        val id = o.getInt("id")
        val list = o.optJSONArray("windows") ?: return null
        return NativeWorkspace(id, (0 until list.length()).mapNotNull { window(list, it) })
    }

    private fun window(list: JSONArray, at: Int): NativeWindow? {
        val w = list.optJSONObject(at) ?: return null
        val addr = w.optString("a", "")
        if (!ADDRESS.matches(addr)) return null
        return NativeWindow(addr, w.optString("c", ""), w.optString("t", ""))
    }

    private companion object { val ADDRESS = Regex("0x[0-9a-f]{1,16}") }
}
