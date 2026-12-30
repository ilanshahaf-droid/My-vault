package com.ilan.vault

import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cloud sync through Supabase. Only the already-encrypted vault (same format as the backup file)
 * ever leaves the phone – the server never sees the master password, the vault key or any entry.
 */
object Sync {
    private const val BASE = "https://pznpibrlcbjpcoxagxns.supabase.co"
    private const val KEY = "sb_publishable_PdsDUQ0Sy5if_s3p5EKbJA_E_HDfTwN"
    const val REDIRECT = "myvault://auth"

    /** Bumped when a sign-in link brought us back into the app. */
    var loginTick by mutableStateOf(0)

    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var lastSyncUi by mutableStateOf(0L)

    /** The account already holds a different vault: we need its master password to merge into it. */
    var conflict by mutableStateOf<JSONObject?>(null)

    val enabled: Boolean get() = Prefs.syncRefresh.isNotEmpty()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var pending: Job? = null

    class HttpResult(val code: Int, val body: String)

    private fun http(method: String, path: String, body: String?, token: String?, headers: Map<String, String> = emptyMap()): HttpResult {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("apikey", KEY)
            // The publishable key is not a JWT: it belongs only in the apikey header.
            // Authorization carries the signed-in user's JWT, and is omitted before sign-in.
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            return HttpResult(code, text)
        } finally { c.disconnect() }
    }

    private fun errMsg(r: HttpResult): String {
        val m = try { JSONObject(r.body).let { it.optString("msg").ifBlank { it.optString("message").ifBlank { it.optString("error_description") } } } } catch (_: Exception) { "" }
        return when {
            r.code == 429 || m.contains("rate", true) -> "נשלחו יותר מדי מיילים. נסה שוב בעוד כמה דקות"
            m.contains("expired", true) || m.contains("invalid", true) -> "הקוד שגוי או שפג תוקפו"
            else -> "שגיאה ${r.code}${if (m.isNotBlank()) ": $m" else ""}"
        }
    }

    // ------------------------------------------------------------ login
    /** Emails a sign-in link that opens this app. Returns an error message or null. Network – call off the main thread. */
    fun requestLink(email: String): String? = try {
        val r = http("POST", "/auth/v1/otp?redirect_to=" + java.net.URLEncoder.encode(REDIRECT, "UTF-8"),
            JSONObject().put("email", email.trim()).put("create_user", true).toString(), null)
        if (r.code in 200..299) { Prefs.syncEmail = email.trim(); Prefs.linkRequestedAt = System.currentTimeMillis(); null } else errMsg(r)
    } catch (_: Exception) { "אין חיבור לאינטרנט" }

    /** Handles myvault://auth#access_token=…&refresh_token=… (or an error). Returns an error message or null. */
    fun completeFromRedirect(url: String): String? {
        val part = url.substringAfter('#', "").ifEmpty { url.substringAfter('?', "") }
        val p = part.split('&').mapNotNull { kv -> kv.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to java.net.URLDecoder.decode(it[1], "UTF-8") } }.toMap()
        p["error_description"]?.let { return if (it.contains("expired", true) || it.contains("invalid", true)) "הקישור כבר שומש או שפג תוקפו – שלח קישור חדש" else it }
        val access = p["access_token"] ?: return "הקישור לא תקין"
        val refresh = p["refresh_token"] ?: return "הקישור לא תקין"
        val claims = try {
            JSONObject(String(android.util.Base64.decode(access.split('.')[1], android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)))
        } catch (_: Exception) { return "הקישור לא תקין" }
        val session = JSONObject().put("access_token", access).put("refresh_token", refresh)
            .put("expires_in", p["expires_in"]?.toLongOrNull() ?: 3600).put("user", JSONObject().put("id", claims.optString("sub")))
        val email = claims.optString("email")
        val asked = System.currentTimeMillis() - Prefs.linkRequestedAt < 2 * 3600_000L
        pendingLogin = Pending(session, email, asked, email.equals(Prefs.syncEmail, ignoreCase = true))
        return null
    }

    /** A sign-in link arrived; nothing is stored or uploaded until the user confirms the account. */
    class Pending(val session: JSONObject, val email: String, val askedHere: Boolean, val sameEmail: Boolean)
    var pendingLogin by mutableStateOf<Pending?>(null)

    fun confirmPending() {
        val p = pendingLogin ?: return
        pendingLogin = null
        storeSession(p.session)
        if (p.email.isNotBlank()) Prefs.syncEmail = p.email
        Prefs.linkRequestedAt = 0
        conflict = null; error = null
        loginTick++
        schedule()
    }

    fun rejectPending() { pendingLogin = null }

    /** The link was opened on another device: paste it here and we follow it ourselves. */
    fun loginWithPastedLink(link: String): String? = try {
        val u = link.trim().let { t -> Regex("https://\\S+").find(t)?.value ?: t }
        if (!u.startsWith(BASE)) "זה לא קישור הכניסה מהמייל"
        else {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 15000; c.readTimeout = 20000
            val loc = try { c.responseCode; c.getHeaderField("Location") } finally { c.disconnect() }
            if (loc != null && loc.startsWith(REDIRECT)) completeFromRedirect(loc)
            else "הקישור כבר שומש או שפג תוקפו – שלח קישור חדש"
        }
    } catch (_: Exception) { "אין חיבור לאינטרנט" }

    private fun storeSession(o: JSONObject) {
        Prefs.syncAccess = o.getString("access_token")
        Prefs.syncRefresh = o.getString("refresh_token")
        Prefs.syncExp = System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000 - 60_000
        o.optJSONObject("user")?.optString("id")?.takeIf { it.isNotBlank() }?.let { Prefs.syncUser = it }
    }

    private fun token(): String {
        if (Prefs.syncAccess.isNotEmpty() && System.currentTimeMillis() < Prefs.syncExp) return Prefs.syncAccess
        val r = http("POST", "/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", Prefs.syncRefresh).toString(), null)
        if (r.code !in 200..299) {
            if (r.code in 400..499) { logout(); throw IllegalStateException("החיבור לסנכרון פג – התחבר מחדש בהגדרות") }
            throw IllegalStateException(errMsg(r))
        }
        storeSession(JSONObject(r.body))
        return Prefs.syncAccess
    }

    fun logout() {
        Prefs.syncRefresh = ""; Prefs.syncAccess = ""; Prefs.syncExp = 0; Prefs.syncUser = ""
        conflict = null; error = null
    }

    // ------------------------------------------------------------ data
    class Remote(val blob: JSONObject, val version: Long)

    fun fetch(): Remote? {
        val r = http("GET", "/rest/v1/vault_sync?select=blob,version&user_id=eq.${Prefs.syncUser}", null, token())
        if (r.code !in 200..299) throw IllegalStateException(errMsg(r))
        val arr = JSONArray(r.body)
        if (arr.length() == 0) return null
        val row = arr.getJSONObject(0)
        return Remote(JSONObject(row.getString("blob")), row.getLong("version"))
    }

    /** Uploads; null [expected] = first upload. Returns false when someone else wrote in between. */
    private fun push(blob: String, expected: Long?): Boolean {
        val body = JSONObject().put("p_blob", blob).put("p_expected", expected ?: JSONObject.NULL)
            .put("p_device", Build.MANUFACTURER + " " + Build.MODEL)
        val r = http("POST", "/rest/v1/rpc/vault_push", body.toString(), token())
        if (r.code !in 200..299) throw IllegalStateException(errMsg(r))
        val t = r.body.trim()
        return t.isNotEmpty() && t != "null"
    }

    // ------------------------------------------------------------ merge
    fun merge(a: Vault.Data, b: Vault.Data): Vault.Data {
        val tomb = HashMap<String, Long>(a.tomb)
        b.tomb.forEach { (k, v) -> if (v > (tomb[k] ?: 0)) tomb[k] = v }
        val byId = LinkedHashMap<String, Entry>()
        (a.entries + b.entries).forEach { e -> val cur = byId[e.id]; if (cur == null || e.updated > cur.updated) byId[e.id] = e }
        val keep = byId.values.filter { e -> (tomb[e.id] ?: -1) < e.updated }
        val cutoff = System.currentTimeMillis() - 180L * 86_400_000
        return Vault.Data(keep, tomb.filterValues { it > cutoff })
    }

    private fun sig(d: Vault.Data): String =
        d.entries.sortedBy { it.id }.joinToString("|") { "${it.id}:${it.updated}" } + "#" + d.tomb.keys.sorted().joinToString(",")

    // ------------------------------------------------------------ public actions
    /** Debounced background sync after a change / unlock. */
    fun schedule() {
        if (!enabled || !Session.unlocked) return
        pending?.cancel()
        pending = scope.launch { delay(1500); runSync() }
    }

    suspend fun syncNow(): String? = withContext(Dispatchers.IO) { runSync() }

    private suspend fun runSync(): String? = mutex.withLock {
        if (!enabled) return@withLock null
        val dek = Session.key ?: return@withLock null
        withContext(Dispatchers.Main) { busy = true }
        val result: String? = try { syncOnce(dek) } catch (e: Exception) { e.message ?: "אין חיבור לאינטרנט" }
        if (result == null) Prefs.lastSync = System.currentTimeMillis()
        withContext(Dispatchers.Main) { busy = false; error = result; lastSyncUi = Prefs.lastSync }
        result
    }

    private suspend fun syncOnce(dek: ByteArray): String? {
        repeat(4) {
            val remote = fetch()
            if (remote == null) {
                if (push(String(Vault.exportBackup(), Charsets.UTF_8), null)) return null
                return@repeat
            }
            val rd = try { Vault.openBlob(remote.blob, dek) } catch (_: Exception) {
                withContext(Dispatchers.Main) { conflict = remote.blob }
                return "בחשבון יש כספת אחרת – צריך את הסיסמה הראשית שלה"
            }
            val local = Vault.Data(Session.entries.toList(), Session.tombstones.toMap())
            val merged = merge(local, rd)
            val remoteK = remote.blob.optLong("kUpdated", 0)
            val localK = Vault.localKUpdated()
            if (remoteK > localK) Vault.adoptWrappers(remote.blob)
            if (sig(merged) != sig(local)) withContext(Dispatchers.Main) {
                Session.open(dek, merged.entries, merged.tomb); Vault.saveLocal()
            }
            if (sig(merged) == sig(rd) && localK <= remoteK) return null
            if (push(String(Vault.exportBackup(), Charsets.UTF_8), remote.version)) return null
        }
        return "הסנכרון נכשל – נסה שוב"
    }

    /** The account holds another vault: unlock it with its password / recovery code and merge our entries into it. */
    suspend fun resolveConflict(secret: String): String? = withContext(Dispatchers.IO) {
        val blob = conflict ?: return@withContext null
        val rdek = Vault.unwrapBlob(blob, secret) ?: return@withContext "הסיסמה או קוד השחזור לא נכונים"
        val rd = Vault.openBlob(blob, rdek)
        val merged = merge(Vault.Data(Session.entries.toList(), Session.tombstones.toMap()), rd)
        withContext(Dispatchers.Main) {
            Vault.adoptWrappers(blob, dropBio = true)
            Session.open(rdek, merged.entries, merged.tomb)
            Vault.saveLocal()
            conflict = null
        }
        runSync()
    }

    /** New phone: log in, download, open with the master password (or recovery code). */
    fun fetchForRestore(): Pair<JSONObject?, String?> = try {
        val r = fetch()
        if (r == null) null to "לא נמצאה כספת בחשבון הזה" else r.blob to null
    } catch (e: Exception) { null to (e.message ?: "אין חיבור לאינטרנט") }
}
