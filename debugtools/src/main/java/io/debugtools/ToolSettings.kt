package io.debugtools

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import io.debugtools.hosts.ApiTarget

/** The hosts a tester used before, newest first, offered again under each field. */
interface UrlHistory {
    fun recent(target: ApiTarget): List<String>
    fun remember(target: ApiTarget, url: String)

    /** Whole server setups saved before (an API's base URL each), newest first. */
    fun recentSetups(): List<Map<ApiTarget, String>> = emptyList()
    fun rememberSetup(urls: Map<ApiTarget, String>) = Unit

    object None : UrlHistory {
        override fun recent(target: ApiTarget): List<String> = emptyList()
        override fun remember(target: ApiTarget, url: String) = Unit
    }
}

/** How the tools themselves show up, apart from what they change in the app. Applies at once. */
class ToolSettings(
    private val prefs: SharedPreferences,
    /** The app's APIs, to read the saved setups back. */
    private val targets: List<ApiTarget> = emptyList(),
) : UrlHistory {

    private val _showStrip = MutableStateFlow(prefs.getBoolean(SHOW_STRIP, true))

    /** The thin strip at the bottom of the app's screens; off, only the settings entry opens the tools. */
    val showStrip: StateFlow<Boolean> = _showStrip.asStateFlow()

    fun setShowStrip(show: Boolean) {
        prefs.edit(commit = true) { putBoolean(SHOW_STRIP, show) }
        _showStrip.value = show
    }

    private val _entryStyle = MutableStateFlow(
        EntryStyle.entries.firstOrNull { it.key == prefs.getString(ENTRY_STYLE, null) } ?: EntryStyle.HANDLE,
    )

    /** How the tools show over the app's screens while [showStrip] is on: the side handle (default) or the strip. */
    val entryStyle: StateFlow<EntryStyle> = _entryStyle.asStateFlow()

    fun setEntryStyle(style: EntryStyle) {
        prefs.edit(commit = true) { putString(ENTRY_STYLE, style.key) }
        _entryStyle.value = style
    }

    private val _handle = MutableStateFlow(
        HandlePosition(onLeft = prefs.getBoolean(HANDLE_LEFT, false), fromTop = prefs.getFloat(HANDLE_Y, HandlePosition.DEFAULT_Y)),
    )

    /** Where the tester last left the side handle. */
    val handle: StateFlow<HandlePosition> = _handle.asStateFlow()

    fun setHandle(position: HandlePosition) {
        val kept = position.copy(fromTop = position.fromTop.coerceIn(0f, 1f))
        prefs.edit(commit = true) {
            putBoolean(HANDLE_LEFT, kept.onLeft)
            putFloat(HANDLE_Y, kept.fromTop)
        }
        _handle.value = kept
    }

    /** The tab the tools were on when the tester closed them, by name; null before the first close. */
    var lastTab: String?
        get() = prefs.getString(LAST_TAB, null)
        set(value) = prefs.edit { putString(LAST_TAB, value) }

    /** The folder the use cases are kept in, as the picker's tree URI; null until the tester picks one. */
    var casesFolder: String?
        get() = prefs.getString(CASES_FOLDER, null)
        set(value) = prefs.edit { putString(CASES_FOLDER, value) }

    override fun recent(target: ApiTarget): List<String> {
        val json = prefs.getString(historyKey(target), null) ?: return emptyList()
        return runCatching { JSONArray(json).let { array -> List(array.length()) { array.getString(it) } } }.getOrDefault(emptyList())
    }

    override fun remember(target: ApiTarget, url: String) {
        val next = (listOf(url) + recent(target).filterNot { it == url }).take(MAX_RECENT)
        prefs.edit(commit = true) { putString(historyKey(target), JSONArray(next).toString()) }
    }

    override fun recentSetups(): List<Map<ApiTarget, String>> {
        val json = prefs.getString(RECENT_SETUPS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            List(array.length()) { index ->
                val setup = array.getJSONObject(index)
                targets.mapNotNull { target -> setup.optString(target.key).takeIf { it.isNotBlank() }?.let { target to it } }.toMap()
            }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
    }

    override fun rememberSetup(urls: Map<ApiTarget, String>) {
        if (urls.isEmpty()) return
        val next = (listOf(urls) + recentSetups().filterNot { it == urls }).take(MAX_SETUPS)
        val array = JSONArray(next.map { setup -> JSONObject(setup.mapKeys { (target, _) -> target.key }) })
        prefs.edit(commit = true) { putString(RECENT_SETUPS, array.toString()) }
    }

    private companion object {
        const val RECENT_SETUPS = "recent_setups"
        const val MAX_SETUPS = 3
        const val SHOW_STRIP = "show_strip"
        const val ENTRY_STYLE = "entry_style"
        const val HANDLE_LEFT = "handle_left"
        const val HANDLE_Y = "handle_y"
        const val LAST_TAB = "last_tab"
        const val CASES_FOLDER = "cases_folder"
        const val MAX_RECENT = 5

        fun historyKey(target: ApiTarget) = "recent_${target.key}"
    }
}

/** How the tools show over the app's screens. */
enum class EntryStyle(val key: String) {
    /** A small glass tab out of the screen's side, dragged anywhere along either side; it covers nothing below it. */
    HANDLE("handle"),

    /** A glass strip along the bottom; the app's content ends above it. */
    STRIP("strip"),
}

/** The side handle's place: which screen edge, and how far down the screen (0 top, 1 bottom). */
data class HandlePosition(val onLeft: Boolean, val fromTop: Float) {
    companion object {
        const val DEFAULT_Y = 0.62f
    }
}
