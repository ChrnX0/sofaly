package br.paulo.tvlauncher

import android.content.SharedPreferences
import android.util.Base64
import org.json.JSONArray
import org.json.JSONException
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

    /**
     * The "dados"/"iv" pair of an encrypted store. Throws JSONException when the envelope itself is damaged (not JSON,
     * a part missing or not base64): no key will ever open that, which is not the same as the key being unavailable now.
     */
    fun sealed(text: String): Pair<String, String> {
        val o = JSONObject(text)
        val pair = o.getString("dados") to o.getString("iv")
        for (part in pair.toList()) {
            if (part.isEmpty() || runCatching { Base64.decode(part, Base64.DEFAULT) }.isFailure) throw JSONException("damaged envelope")
        }
        return pair
    }

    /** True for an encrypted store that will never open here (damaged, or another installation's key). */
    fun neverOpens(e: Throwable): Boolean = e is javax.crypto.AEADBadTagException || e is JSONException

    /** Moves a store that never opens out of the way, as "<name>.ilegivel", without replacing an older one. */
    fun setAside(file: File): Boolean {
        var aside = File(file.path + ".ilegivel")
        if (aside.exists()) aside = File(file.path + ".ilegivel-" + System.currentTimeMillis())
        return file.renameTo(aside)
    }

    fun isJson(text: String): Boolean =
        runCatching { if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text) }.isSuccess

    private const val TAG = "TvLauncher.Stored"
}
