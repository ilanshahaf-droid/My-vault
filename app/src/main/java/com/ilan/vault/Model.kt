package com.ilan.vault

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PwHistory(val password: String, val changed: Long)

data class Entry(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val username: String = "",
    val password: String = "",
    val url: String = "",
    val packageName: String = "",
    val notes: String = "",
    val totp: String = "",
    val favorite: Boolean = false,
    val created: Long = System.currentTimeMillis(),
    val updated: Long = System.currentTimeMillis(),
    val history: List<PwHistory> = emptyList(),
) {
    val displayTitle: String
        get() = title.ifBlank { Domains.hostOf(url).ifBlank { packageName.ifBlank { username.ifBlank { "ללא שם" } } } }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("username", username).put("password", password)
        .put("url", url).put("pkg", packageName).put("notes", notes).put("totp", totp)
        .put("fav", favorite).put("created", created).put("updated", updated)
        .put("history", JSONArray(history.map { JSONObject().put("p", it.password).put("t", it.changed) }))

    companion object {
        fun fromJson(o: JSONObject): Entry {
            val h = o.optJSONArray("history")
            val hist = if (h == null) emptyList() else (0 until h.length()).map {
                val x = h.getJSONObject(it); PwHistory(x.optString("p"), x.optLong("t"))
            }
            return Entry(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                title = o.optString("title"), username = o.optString("username"),
                password = o.optString("password"), url = o.optString("url"),
                packageName = o.optString("pkg"), notes = o.optString("notes"), totp = o.optString("totp"),
                favorite = o.optBoolean("fav"), created = o.optLong("created", System.currentTimeMillis()),
                updated = o.optLong("updated", System.currentTimeMillis()), history = hist,
            )
        }
    }
}

/** In-memory unlocked state. Locking wipes the key and the decrypted entries. */
object Session {
    var key: ByteArray? = null
        private set
    var unlocked by mutableStateOf(false)
        private set
    val entries = mutableStateListOf<Entry>()

    /** True after unlocking with the recovery code – the user must pick a new master password. */
    var mustSetPassword by mutableStateOf(false)

    /** Set while we open a system screen (file picker, camera) so leaving the app doesn't lock it. */
    @Volatile var keepAlive = false

    /** id -> deletion time, so a deletion on one device also reaches the others. */
    val tombstones = HashMap<String, Long>()

    fun open(dek: ByteArray, list: List<Entry>, tomb: Map<String, Long> = emptyMap()) {
        if (key !== dek) key?.fill(0)
        key = dek
        entries.clear(); entries.addAll(list)
        tombstones.clear(); tombstones.putAll(tomb)
        unlocked = true
    }

    fun lock() {
        handler.removeCallbacks(lockRunnable)
        key?.fill(0)
        key = null
        entries.clear()
        tombstones.clear()
        unlocked = false
        mustSetPassword = false
    }

    fun upsert(e: Entry) {
        val i = entries.indexOfFirst { it.id == e.id }
        if (i >= 0) entries[i] = e else entries.add(e)
        Vault.save()
    }

    fun addAll(list: List<Entry>) {
        entries.addAll(list); Vault.save()
    }

    fun delete(id: String) {
        entries.removeAll { it.id == id }
        tombstones[id] = System.currentTimeMillis()
        Vault.save()
    }

    fun get(id: String): Entry? = entries.firstOrNull { it.id == id }

    private val handler = Handler(Looper.getMainLooper())
    private val lockRunnable = Runnable { lock() }

    fun onBackground() {
        if (keepAlive || !unlocked) return
        val t = Prefs.autoLockSec
        if (t <= 0) lock() else handler.postDelayed(lockRunnable, t * 1000L)
    }

    fun onForeground() {
        handler.removeCallbacks(lockRunnable)
        keepAlive = false
    }
}

object Prefs {
    private lateinit var sp: SharedPreferences
    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    var autoLockSec: Int
        get() = sp.getInt("autoLock", 60)
        set(v) = sp.edit().putInt("autoLock", v).apply()
    var clipSec: Int
        get() = sp.getInt("clip", 30)
        set(v) = sp.edit().putInt("clip", v).apply()
    var secureScreen: Boolean
        get() = sp.getBoolean("secure", true)
        set(v) = sp.edit().putBoolean("secure", v).apply()
    var lastBackup: Long
        get() = sp.getLong("lastBackup", 0)
        set(v) = sp.edit().putLong("lastBackup", v).apply()
    var recoveryEmail: String
        get() = sp.getString("recEmail", "") ?: ""
        set(v) = sp.edit().putString("recEmail", v).apply()
    var syncEmail: String
        get() = sp.getString("syncEmail", "") ?: ""
        set(v) = sp.edit().putString("syncEmail", v).apply()
    var syncRefresh: String
        get() = sp.getString("syncRefresh", "") ?: ""
        set(v) = sp.edit().putString("syncRefresh", v).apply()
    var syncAccess: String
        get() = sp.getString("syncAccess", "") ?: ""
        set(v) = sp.edit().putString("syncAccess", v).apply()
    var syncExp: Long
        get() = sp.getLong("syncExp", 0)
        set(v) = sp.edit().putLong("syncExp", v).apply()
    var syncUser: String
        get() = sp.getString("syncUser", "") ?: ""
        set(v) = sp.edit().putString("syncUser", v).apply()
    var lastSync: Long
        get() = sp.getLong("lastSync", 0)
        set(v) = sp.edit().putLong("lastSync", v).apply()
    var failCount: Int
        get() = sp.getInt("fails", 0)
        set(v) = sp.edit().putInt("fails", v).apply()
    var lockoutUntil: Long
        get() = sp.getLong("lockout", 0)
        set(v) = sp.edit().putLong("lockout", v).apply()
}

object Domains {
    val browsers = setOf(
        "com.android.chrome", "com.chrome.beta", "com.sec.android.app.sbrowser", "org.mozilla.firefox",
        "com.microsoft.emmx", "com.brave.browser", "com.opera.browser", "com.duckduckgo.mobile.android",
    )

    fun hostOf(url: String): String {
        if (url.isBlank() || url.startsWith("android://")) return ""
        val u = if (url.contains("://")) url.trim() else "https://" + url.trim()
        return try { (Uri.parse(u).host ?: "").removePrefix("www.").lowercase() } catch (_: Exception) { "" }
    }

    /** "accounts.google.co.il" -> "google.co.il", "m.facebook.com" -> "facebook.com" */
    fun base(host: String): String {
        val p = host.lowercase().removePrefix("www.").split('.').filter { it.isNotEmpty() }
        if (p.size <= 2) return p.joinToString(".")
        val sld = p[p.size - 2]
        val twoLevel = p.last().length == 2 && sld in setOf("co", "org", "ac", "gov", "net", "com", "muni", "k12", "edu", "idf")
        return p.takeLast(if (twoLevel) 3 else 2).joinToString(".")
    }

    /** Package name stored in Google/Samsung exports as android://hash@com.app/ */
    fun packageFromAndroidUrl(url: String): String =
        Regex("^android://[^@]*@([A-Za-z0-9_.]+)").find(url.trim())?.groupValues?.get(1) ?: ""

    fun matches(e: Entry, pkg: String?, webDomain: String?): Boolean {
        if (!webDomain.isNullOrBlank()) {
            val h = hostOf(e.url)
            return h.isNotEmpty() && base(h) == base(webDomain)
        }
        if (!pkg.isNullOrBlank() && pkg !in browsers) {
            if (e.packageName == pkg) return true
            // loose match: "com.facebook.katana" vs entry for facebook.com
            val h = hostOf(e.url)
            if (h.isNotEmpty()) {
                val name = base(h).substringBefore('.')
                if (name.length >= 4 && pkg.split('.').any { it == name }) return true
            }
        }
        return false
    }
}
