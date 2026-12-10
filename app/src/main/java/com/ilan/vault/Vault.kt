package com.ilan.vault

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypted storage on disk (app-private folder, excluded from Android backups). */
object Vault {
    private lateinit var dir: File
    fun init(ctx: Context) {
        if (!::dir.isInitialized) dir = ctx.applicationContext.filesDir
        Prefs.init(ctx)
    }

    private val metaFile get() = File(dir, "vault_meta.json")
    private val dataFile get() = File(dir, "vault_data.json")
    fun exists() = metaFile.exists()

    private fun readMeta() = JSONObject(metaFile.readText())
    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun create(password: CharArray) {
        val salt = Crypto.random(16)
        val kek = Crypto.deriveKey(password, salt, Crypto.KDF_ITERATIONS)
        val dek = Crypto.random(32)
        val w = Crypto.seal(kek, dek, "dek"); kek.fill(0)
        val meta = JSONObject().put("v", 1).put("kdf", "pbkdf2-sha256").put("iter", Crypto.KDF_ITERATIONS)
            .put("salt", Crypto.b64(salt)).put("wIv", Crypto.b64(w.iv)).put("wCt", Crypto.b64(w.ct))
            .put("kUpdated", System.currentTimeMillis())
        writeAtomic(metaFile, meta.toString())
        Session.open(dek, emptyList())
        save()
    }

    /** Returns the vault key, or null if the password is wrong. Slow (key stretching) – call off the UI thread. */
    fun unwrapWithPassword(password: CharArray): ByteArray? = unwrapPw(readMeta(), password)

    private fun unwrapPw(m: JSONObject, password: CharArray): ByteArray? {
        val kek = Crypto.deriveKey(password, Crypto.unb64(m.getString("salt")), m.getInt("iter"))
        return try {
            Crypto.open(kek, Crypto.unb64(m.getString("wIv")), Crypto.unb64(m.getString("wCt")), "dek")
        } catch (_: Exception) { null } finally { kek.fill(0) }
    }

    // ---- recovery code: a second, independent way to unwrap the vault key ----
    private const val RECOVERY_ITER = 100_000 // the code itself has ~150 bits of randomness
    private const val CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ" // Crockford Base32, no I/L/O/U

    fun newRecoveryCode(): String {
        val b = Crypto.random(30)
        val raw = b.joinToString("") { CODE_ALPHABET[(it.toInt() and 0xff) % 32].toString() }
        return raw.chunked(5).joinToString("-")
    }

    fun normalizeCode(s: String): String = s.uppercase().filter { it.isLetterOrDigit() }
        .replace('O', '0').replace('I', '1').replace('L', '1')

    fun hasRecovery(): Boolean = exists() && readMeta().has("rCt")
    fun recoveryCreated(): Long = if (exists()) readMeta().optLong("rCreated", 0) else 0

    fun setRecovery(code: String) {
        val dek = Session.key ?: return
        val salt = Crypto.random(16)
        val kek = Crypto.deriveKey(normalizeCode(code).toCharArray(), salt, RECOVERY_ITER)
        val w = Crypto.seal(kek, dek, "dek"); kek.fill(0)
        writeAtomic(metaFile, readMeta().put("rSalt", Crypto.b64(salt)).put("rIter", RECOVERY_ITER)
            .put("rIv", Crypto.b64(w.iv)).put("rCt", Crypto.b64(w.ct)).put("rCreated", System.currentTimeMillis()).put("kUpdated", System.currentTimeMillis()).toString())
        Sync.schedule()
    }

    fun unwrapWithRecovery(code: String): ByteArray? = unwrapRec(readMeta(), code)

    private fun unwrapRec(m: JSONObject, code: String): ByteArray? {
        if (!m.has("rCt")) return null
        val kek = Crypto.deriveKey(normalizeCode(code).toCharArray(), Crypto.unb64(m.getString("rSalt")), m.getInt("rIter"))
        return try {
            Crypto.open(kek, Crypto.unb64(m.getString("rIv")), Crypto.unb64(m.getString("rCt")), "dek")
        } catch (_: Exception) { null } finally { kek.fill(0) }
    }

    class Data(val entries: List<Entry>, val tomb: Map<String, Long>)

    fun unlockWithKey(dek: ByteArray) {
        val d = loadData(dek)
        Session.open(dek, d.entries, d.tomb)
        Sync.schedule()
    }

    private fun loadData(dek: ByteArray): Data {
        if (!dataFile.exists()) return Data(emptyList(), emptyMap())
        val o = JSONObject(dataFile.readText())
        val plain = Crypto.open(dek, Crypto.unb64(o.getString("iv")), Crypto.unb64(o.getString("ct")), "data")
        return parseData(String(plain, Charsets.UTF_8))
    }

    fun parseData(json: String): Data {
        val root = JSONObject(json)
        val arr = root.getJSONArray("entries")
        val t = root.optJSONObject("deleted")
        val tomb = HashMap<String, Long>()
        if (t != null) t.keys().forEach { k -> tomb[k] = t.optLong(k) }
        return Data((0 until arr.length()).map { Entry.fromJson(arr.getJSONObject(it)) }, tomb)
    }

    private fun parseEntries(json: String): List<Entry> = parseData(json).entries

    fun dataJson(list: List<Entry>, tomb: Map<String, Long>): ByteArray {
        val t = JSONObject(); tomb.forEach { (k, v) -> t.put(k, v) }
        return JSONObject().put("entries", JSONArray(list.map { it.toJson() })).put("deleted", t)
            .toString().toByteArray(Charsets.UTF_8)
    }

    private fun entriesJson(list: List<Entry>): ByteArray = dataJson(list, Session.tombstones.toMap())

    /** Writes the current session to disk (and to the cloud, if sync is on). */
    fun save() {
        saveLocal()
        Sync.schedule()
    }

    fun saveLocal() {
        val dek = Session.key ?: return
        val s = Crypto.seal(dek, entriesJson(Session.entries.toList()), "data")
        writeAtomic(dataFile, JSONObject().put("v", 1).put("iv", Crypto.b64(s.iv)).put("ct", Crypto.b64(s.ct)).toString())
    }

    // ---- sync helpers (the cloud copy has exactly the backup-file format) ----
    fun localKUpdated(): Long = if (exists()) readMeta().optLong("kUpdated", 0) else 0

    /** Decrypts a cloud/backup blob with a known vault key. Throws if the key doesn't fit. */
    fun openBlob(o: JSONObject, dek: ByteArray): Data {
        val plain = Crypto.open(dek, Crypto.unb64(o.getString("iv")), Crypto.unb64(o.getString("ct")), "backup")
        return parseData(String(plain, Charsets.UTF_8))
    }

    /** Unwraps a cloud/backup blob's vault key with the master password or the recovery code. */
    fun unwrapBlob(o: JSONObject, secret: String): ByteArray? = unwrapPw(o, secret.toCharArray()) ?: unwrapRec(o, secret)

    private val keyFields = listOf("kdf", "iter", "salt", "wIv", "wCt", "rSalt", "rIter", "rIv", "rCt", "rCreated", "kUpdated")

    /** Takes the password / recovery-code wrappers from a newer cloud copy (e.g. password changed elsewhere). */
    fun adoptWrappers(o: JSONObject, dropBio: Boolean = false) {
        val m = if (exists()) readMeta() else JSONObject().put("v", 1)
        listOf("rSalt", "rIter", "rIv", "rCt", "rCreated").forEach { m.remove(it) }
        keyFields.forEach { k -> if (o.has(k)) m.put(k, o.get(k)) }
        if (dropBio) { m.remove("bIv"); m.remove("bCt"); Bio.deleteKey() }
        writeAtomic(metaFile, m.toString())
    }

    /** New phone: build the local vault from the cloud copy. Returns false on a wrong password / code. */
    fun restoreFromBlob(o: JSONObject, secret: String): Boolean {
        val dek = unwrapBlob(o, secret) ?: return false
        val d = openBlob(o, dek)
        adoptWrappers(o, dropBio = true)
        Session.open(dek, d.entries, d.tomb)
        saveLocal()
        return true
    }

    fun changePassword(old: CharArray, new: CharArray): Boolean {
        val dek = unwrapWithPassword(old) ?: return false
        wrapWithPassword(dek, new); dek.fill(0)
        return true
    }

    /** Used after unlocking with the recovery code: sets a new master password without the old one. */
    fun setNewPassword(new: CharArray) {
        val dek = Session.key ?: return
        wrapWithPassword(dek, new)
    }

    private fun wrapWithPassword(dek: ByteArray, new: CharArray) {
        val m = readMeta()
        val salt = Crypto.random(16)
        val kek = Crypto.deriveKey(new, salt, Crypto.KDF_ITERATIONS)
        val w = Crypto.seal(kek, dek, "dek"); kek.fill(0)
        m.put("iter", Crypto.KDF_ITERATIONS).put("salt", Crypto.b64(salt))
            .put("wIv", Crypto.b64(w.iv)).put("wCt", Crypto.b64(w.ct)).put("kUpdated", System.currentTimeMillis())
        writeAtomic(metaFile, m.toString())
        Sync.schedule()
    }

    // ---- biometric wrap of the vault key ----
    fun hasBio(): Boolean = exists() && readMeta().has("bIv")
    fun bioIv(): ByteArray = Crypto.unb64(readMeta().getString("bIv"))
    fun bioCt(): ByteArray = Crypto.unb64(readMeta().getString("bCt"))
    fun setBio(iv: ByteArray, ct: ByteArray) =
        writeAtomic(metaFile, readMeta().put("bIv", Crypto.b64(iv)).put("bCt", Crypto.b64(ct)).toString())
    fun clearBio() {
        if (exists()) { val m = readMeta(); m.remove("bIv"); m.remove("bCt"); writeAtomic(metaFile, m.toString()) }
        Bio.deleteKey()
    }

    fun wipe() {
        Bio.deleteKey()
        metaFile.delete(); dataFile.delete()
        Session.lock()
    }

    // ---- encrypted backup file (portable: opens with the master password OR the recovery code) ----
    fun exportBackup(): ByteArray {
        val dek = Session.key ?: throw IllegalStateException("locked")
        val m = readMeta()
        m.remove("bIv"); m.remove("bCt")
        val s = Crypto.seal(dek, entriesJson(Session.entries.toList()), "backup")
        return m.put("format", "ilan-vault-backup").put("v", 2)
            .put("iv", Crypto.b64(s.iv)).put("ct", Crypto.b64(s.ct)).put("count", Session.entries.size)
            .put("created", System.currentTimeMillis())
            .toString().toByteArray(Charsets.UTF_8)
    }

    /** [secret] = master password at backup time, or the recovery code. Throws with a Hebrew message. */
    fun readBackup(bytes: ByteArray, secret: CharArray): List<Entry> {
        val o = try { JSONObject(String(bytes, Charsets.UTF_8)) } catch (_: Exception) { null }
        if (o == null || o.optString("format") != "ilan-vault-backup") throw IllegalArgumentException("זה לא קובץ גיבוי של הכספת")
        if (o.optInt("v", 1) == 1) {
            val kek = Crypto.deriveKey(secret, Crypto.unb64(o.getString("salt")), o.getInt("iter"))
            val plain = try {
                Crypto.open(kek, Crypto.unb64(o.getString("iv")), Crypto.unb64(o.getString("ct")), "backup")
            } catch (_: Exception) { throw IllegalArgumentException("סיסמה שגויה לקובץ הגיבוי") } finally { kek.fill(0) }
            return parseEntries(String(plain, Charsets.UTF_8))
        }
        val dek = unwrapPw(o, secret) ?: unwrapRec(o, String(secret))
            ?: throw IllegalArgumentException("הסיסמה או קוד השחזור לא מתאימים לקובץ הגיבוי")
        try {
            val plain = Crypto.open(dek, Crypto.unb64(o.getString("iv")), Crypto.unb64(o.getString("ct")), "backup")
            return parseEntries(String(plain, Charsets.UTF_8))
        } finally { dek.fill(0) }
    }
}

/** Android Keystore key that requires a strong biometric for every use. */
object Bio {
    private const val ALIAS = "vault_bio_key"

    fun available(ctx: Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun getOrCreateKey(): SecretKey {
        (keyStore().getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(b.build())
        return g.generateKey()
    }

    fun deleteKey() {
        try { keyStore().deleteEntry(ALIAS) } catch (_: Exception) {}
    }

    fun encryptCipher(): Cipher {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        try {
            c.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        } catch (e: Exception) {
            // key invalidated (new fingerprint enrolled) – make a fresh one
            deleteKey(); c.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        }
        return c
    }

    /** Null if the key was invalidated (a new fingerprint was added) – then the master password is needed. */
    fun decryptCipher(iv: ByteArray): Cipher? = try {
        val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: return null
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
    } catch (_: Exception) { null }

    fun prompt(
        activity: FragmentActivity, cipher: Cipher, title: String,
        onOk: (Cipher) -> Unit, onFail: (String?) -> Unit,
    ) {
        val p = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val c = result.cryptoObject?.cipher
                    if (c != null) onOk(c) else onFail("האימות נכשל")
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    val cancelled = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_CANCELED
                    onFail(if (cancelled) null else errString.toString())
                }
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle("הכספת שלי")
            .setNegativeButtonText("סיסמה ראשית")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        p.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}
