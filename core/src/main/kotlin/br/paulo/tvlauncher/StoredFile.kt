package br.paulo.tvlauncher

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Guard for data that is read, changed and written back (reminders, favorites, history, alarms...). "The file does not
 * exist" means empty; "could not read it" does not: writing on top of that loses everything. Damaged content is kept
 * aside before the new one replaces it.
 */
object StoredFile {
    /** Files whose last [read] failed: whoever holds what was read has nothing, so it must not be written back. */
    private val unread = ConcurrentHashMap.newKeySet<String>()

    /** The text, or null when the file is missing or could not be read (then [mayReplace] says no). */
    fun read(file: File): String? {
        if (!file.exists()) { unread.remove(file.path); return null }
        return runCatching { file.readText() }
            .onSuccess { unread.remove(file.path) }
            .onFailure { unread.add(file.path) }
            .logFailure(TAG, "read ${file.name}")
            .getOrNull()
    }

    /**
     * Call before overwriting [file]. False = do not write: it exists and cannot be read now, or it is damaged and the
     * copy aside failed. Damaged content ([valid] says no) is copied to "<name>.unreadable" first.
     */
    fun mayReplace(file: File, valid: (String) -> Boolean = ::isJson): Boolean {
        if (file.path in unread) return false
        if (!file.exists()) return true
        return runCatching {
            if (!valid(file.readText())) {
                var aside = File(file.path + ".unreadable")
                if (aside.exists()) aside = File(file.path + ".unreadable-" + System.currentTimeMillis())
                file.copyTo(aside)
            }
            true
        }.logFailure(TAG, "replace ${file.name}").getOrDefault(false)
    }

    /** The same for a list kept as text in preferences: damaged text is kept under "<key>_unreadable". */
    fun keepUnreadable(prefs: SharedPreferences, key: String, valid: (String) -> Boolean = ::isJson) {
        val old = prefs.getString(key, null)
        if (old.isNullOrBlank() || valid(old)) return
        prefs.edit().putString(key + "_unreadable", old).apply()
    }

    fun isJson(text: String): Boolean =
        runCatching { if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text) }.isSuccess

    private const val TAG = "TvLauncher.Stored"
}
