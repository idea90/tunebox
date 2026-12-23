package io.github.idea90.termuxmanager

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

enum class RunIn(val label: String) { Tab("Tab"), Tmux("tmux"), Background("Quiet") }

data class SavedScript(val id: Long, val name: String, val command: String, val runIn: RunIn)

enum class ThemeChoice(val label: String) {
    Wallpaper("Wallpaper"),
    MetroDark("Metro Dark"),
    NeonPurple("Neon Purple"),
    Emerald("Emerald"),
    Cyberpunk("Cyberpunk"),
}

/** Saved scripts and settings, kept on the phone. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("termux-manager", Context.MODE_PRIVATE)

    var scripts: List<SavedScript>
        get() = decodeScripts(prefs.getString("scripts", null) ?: "[]")
        set(value) = prefs.edit { putString("scripts", encodeScripts(value)) }

    var theme: ThemeChoice
        get() = ThemeChoice.entries.find { it.name == prefs.getString("theme", null) } ?: ThemeChoice.Wallpaper
        set(value) = prefs.edit { putString("theme", value.name) }

    companion object {
        fun encodeScripts(scripts: List<SavedScript>): String = JSONArray().apply {
            scripts.forEach {
                put(
                    JSONObject().put("id", it.id).put("name", it.name).put("command", it.command)
                        .put("runIn", it.runIn.name),
                )
            }
        }.toString()

        fun decodeScripts(json: String): List<SavedScript> {
            val array = JSONArray(json)
            return List(array.length()) { i ->
                val item = array.getJSONObject(i)
                SavedScript(
                    id = item.getLong("id"),
                    name = item.getString("name"),
                    command = item.getString("command"),
                    runIn = RunIn.entries.find { it.name == item.optString("runIn") } ?: RunIn.Tab,
                )
            }
        }
    }
}
