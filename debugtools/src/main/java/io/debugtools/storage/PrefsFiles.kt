package io.debugtools.storage

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/** One key of a preferences file, with its value as the file holds it. */
data class PrefEntry(val key: String, val value: Any?) {
    val type: PrefType get() = PrefType.of(value)

    /** The value as the screen shows and edits it: a string set is one item per line. */
    val text: String
        get() = when (value) {
            is Set<*> -> value.joinToString("\n")
            null -> ""
            else -> value.toString()
        }
}

enum class PrefType(val label: String) {
    STRING("String"),
    BOOLEAN("Boolean"),
    INT("Int"),
    LONG("Long"),
    FLOAT("Float"),
    STRING_SET("Set<String>"),
    ;

    /** [text] as a value of this type, or null when it is not one (a word in an Int key). */
    fun parse(text: String): Any? = when (this) {
        STRING -> text
        BOOLEAN -> text.trim().lowercase().toBooleanStrictOrNull()
        INT -> text.trim().toIntOrNull()
        LONG -> text.trim().toLongOrNull()
        FLOAT -> text.trim().toFloatOrNull()
        STRING_SET -> text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    companion object {
        fun of(value: Any?): PrefType = when (value) {
            is Boolean -> BOOLEAN
            is Int -> INT
            is Long -> LONG
            is Float -> FLOAT
            is Set<*> -> STRING_SET
            else -> STRING
        }
    }
}

/**
 * The app's SharedPreferences files, read and written through the same `SharedPreferences` objects the app
 * holds (one per file and process), so a change is seen by the app at once. Writes use `commit`: a restart
 * may follow right away.
 */
class PrefsFiles(
    private val context: Context,
    private val listNames: () -> List<String> = { namesOnDisk(context) },
) {
    fun names(): List<String> = listNames().sorted()

    fun entries(name: String): List<PrefEntry> =
        prefs(name).all.map { (key, value) -> PrefEntry(key, value) }.sortedBy { it.key }

    fun put(name: String, key: String, value: Any?) {
        prefs(name).edit().apply {
            @Suppress("UNCHECKED_CAST")
            when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is Set<*> -> putStringSet(key, value as Set<String>)
                null -> remove(key)
                else -> putString(key, value.toString())
            }
        }.commit()
    }

    fun remove(name: String, key: String) {
        prefs(name).edit().remove(key).commit()
    }

    fun clear(name: String) {
        prefs(name).edit().clear().commit()
    }

    private fun prefs(name: String): SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    companion object {
        private const val XML = ".xml"

        fun namesOnDisk(context: Context): List<String> =
            File(context.applicationInfo.dataDir, "shared_prefs")
                .listFiles { file -> file.isFile && file.name.endsWith(XML) }
                .orEmpty()
                .map { it.name.removeSuffix(XML) }
    }
}
