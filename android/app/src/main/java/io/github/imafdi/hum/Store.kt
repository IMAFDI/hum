package io.github.imafdi.hum

import android.content.SharedPreferences
import java.time.Instant

/** Small settings. A map in tests, preferences in the app. */
interface Store {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
    fun getLong(key: String): Long = getString(key)?.toLongOrNull() ?: 0
    fun putLong(key: String, value: Long) = putString(key, value.toString())
}

class PreferenceStore(private val preferences: SharedPreferences) : Store {
    override fun getString(key: String) = preferences.getString(key, null)
    override fun putString(key: String, value: String?) = preferences.edit().putString(key, value).apply()
}

/** The last problems, kept only on this phone, to find out afterwards what went wrong. */
object Diary {
    var store: Store? = null
    @Synchronized fun note(text: String) {
        val store = store ?: return
        val lines = store.getString("diary")?.lines().orEmpty() + "${Instant.now()} ${text.replace('\n', ' ')}"
        store.putString("diary", lines.takeLast(40).joinToString("\n"))
    }
}
