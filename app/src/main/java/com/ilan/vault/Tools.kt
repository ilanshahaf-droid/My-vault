package com.ilan.vault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.util.Base64
import android.widget.Toast
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.ln
import kotlin.math.pow

// ---------------------------------------------------------------- password generator + strength
object PwTools {
    private val rnd = SecureRandom()
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = "!@#$%^&*()-_=+[]{};:,.?/"
    private const val AMBIGUOUS = "Il1O0o|`'\""

    fun generate(length: Int, upper: Boolean, lower: Boolean, digits: Boolean, symbols: Boolean, avoidAmbiguous: Boolean): String {
        var sets = listOfNotNull(
            UPPER.takeIf { upper }, LOWER.takeIf { lower }, DIGITS.takeIf { digits }, SYMBOLS.takeIf { symbols },
        ).ifEmpty { listOf(LOWER) }
        if (avoidAmbiguous) sets = sets.map { s -> s.filter { it !in AMBIGUOUS } }
        val all = sets.joinToString("")
        val chars = ArrayList<Char>()
        sets.forEach { chars.add(it[rnd.nextInt(it.length)]) } // at least one of each kind
        while (chars.size < length) chars.add(all[rnd.nextInt(all.length)])
        for (i in chars.indices.reversed()) { val j = rnd.nextInt(i + 1); val t = chars[i]; chars[i] = chars[j]; chars[j] = t }
        return chars.take(length).joinToString("")
    }

    private val common = listOf(
        "password", "passw0rd", "qwerty", "123456", "111111", "abc123", "admin", "welcome", "letmein",
        "iloveyou", "monkey", "dragon", "sunshine", "princess", "football", "shalom", "israel", "1q2w3e", "asdf", "zxcv",
    )

    /** Rough entropy estimate in bits, with penalties for common words, repeats and sequences. */
    fun bits(pw: String): Double {
        if (pw.isEmpty()) return 0.0
        var pool = 0
        if (pw.any { it.isLowerCase() }) pool += 26
        if (pw.any { it.isUpperCase() }) pool += 26
        if (pw.any { it.isDigit() }) pool += 10
        if (pw.any { !it.isLetterOrDigit() && it.code < 128 }) pool += 33
        if (pw.any { it.code >= 128 }) pool += 40
        val unique = pw.toSet().size
        var b = pw.length * (ln(pool.toDouble().coerceAtLeast(2.0)) / ln(2.0))
        if (unique <= 2) b = minOf(b, 8.0)
        else if (unique < pw.length / 2) b *= 0.6
        val low = pw.lowercase()
        if (common.any { low.contains(it) }) b = minOf(b, 24.0)
        var seq = 0
        for (i in 1 until pw.length) if (pw[i].code - pw[i - 1].code in -1..1) seq++
        if (seq >= pw.length - 2) b = minOf(b, 16.0)
        if (pw.all { it.isDigit() }) b = minOf(b, pw.length * 3.32)
        return b
    }

    /** 0..4 */
    fun score(pw: String): Int {
        val b = bits(pw)
        return when {
            b < 28 -> 0
            b < 40 -> 1
            b < 60 -> 2
            b < 80 -> 3
            else -> 4
        }
    }

    val labels = listOf("חלשה מאוד", "חלשה", "בינונית", "חזקה", "חזקה מאוד")
}

// ---------------------------------------------------------------- password health
object Health {
    class Report(val weak: List<Entry>, val reused: List<List<Entry>>, val old: List<Entry>, val total: Int) {
        val score: Int
            get() {
                val bad = (weak.map { it.id } + reused.flatten().map { it.id } + old.map { it.id }).toSet().size
                return (100 - bad * 100 / total.coerceAtLeast(1)).coerceIn(0, 100)
            }
    }

    fun analyze(list: List<Entry>): Report {
        val withPw = list.filter { it.password.isNotEmpty() }
        val weak = withPw.filter { PwTools.score(it.password) <= 1 }
        val reused = withPw.groupBy { it.password }.values.filter { it.size > 1 }
        val yearAgo = System.currentTimeMillis() - 365L * 24 * 3600 * 1000
        val old = withPw.filter { it.updated < yearAgo }
        return Report(weak, reused, old, withPw.size)
    }
}

// ---------------------------------------------------------------- TOTP (RFC 6238)
object Totp {
    class Params(val secret: ByteArray, val digits: Int, val period: Int, val algo: String, val issuer: String, val account: String)

    fun parse(input: String): Params? {
        val s = input.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("otpauth://", ignoreCase = true)) {
            return try {
                val u = Uri.parse(s)
                if (u.host?.lowercase() != "totp") return null
                val secret = base32(u.getQueryParameter("secret") ?: return null) ?: return null
                val label = Uri.decode(u.path?.removePrefix("/") ?: "")
                val issuer = u.getQueryParameter("issuer") ?: label.substringBefore(':', "")
                val account = if (label.contains(':')) label.substringAfter(':').trim() else label
                val algo = when ((u.getQueryParameter("algorithm") ?: "SHA1").uppercase()) {
                    "SHA256" -> "HmacSHA256"; "SHA512" -> "HmacSHA512"; else -> "HmacSHA1"
                }
                Params(secret, u.getQueryParameter("digits")?.toIntOrNull() ?: 6,
                    u.getQueryParameter("period")?.toIntOrNull()?.takeIf { it > 0 } ?: 30, algo, issuer, account)
            } catch (_: Exception) { null }
        }
        val secret = base32(s) ?: return null
        return Params(secret, 6, 30, "HmacSHA1", "", "")
    }

    fun base32(input: String): ByteArray? {
        val clean = input.uppercase().replace(" ", "").replace("-", "").trimEnd('=')
        if (clean.isEmpty()) return null
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0; var bits = 0
        for (c in clean) {
            val v = alphabet.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 5) or v; bits += 5
            if (bits >= 8) { out.write((buffer shr (bits - 8)) and 0xff); bits -= 8 }
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    fun code(p: Params, now: Long = System.currentTimeMillis()): String {
        var counter = now / 1000 / p.period
        val msg = ByteArray(8)
        for (i in 7 downTo 0) { msg[i] = (counter and 0xff).toByte(); counter = counter shr 8 }
        val mac = Mac.getInstance(p.algo); mac.init(SecretKeySpec(p.secret, p.algo))
        val h = mac.doFinal(msg)
        val o = h.last().toInt() and 0xf
        val bin = ((h[o].toInt() and 0x7f) shl 24) or ((h[o + 1].toInt() and 0xff) shl 16) or
            ((h[o + 2].toInt() and 0xff) shl 8) or (h[o + 3].toInt() and 0xff)
        val v = bin % 10.0.pow(p.digits).toInt()
        return v.toString().padStart(p.digits, '0')
    }

    fun secondsLeft(p: Params, now: Long = System.currentTimeMillis()): Int = p.period - ((now / 1000) % p.period).toInt()
}

// ---------------------------------------------------------------- importers
object Importers {
    fun parseCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val f = StringBuilder()
        var q = false
        var i = 0
        val t = text.removePrefix("﻿")
        while (i < t.length) {
            val c = t[i]
            if (q) {
                if (c == '"') {
                    if (i + 1 < t.length && t[i + 1] == '"') { f.append('"'); i++ } else q = false
                } else f.append(c)
            } else when (c) {
                '"' -> q = true
                ',' -> { row.add(f.toString()); f.clear() }
                '\r' -> {}
                '\n' -> { row.add(f.toString()); f.clear(); rows.add(row); row = ArrayList() }
                else -> f.append(c)
            }
            i++
        }
        if (f.isNotEmpty() || row.isNotEmpty()) { row.add(f.toString()); rows.add(row) }
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }

    private fun make(title: String, url: String, user: String, pass: String, notes: String, totp: String, pkg0: String = ""): Entry? {
        if (pass.isEmpty() && user.isEmpty()) return null
        val pkg = pkg0.ifBlank { Domains.packageFromAndroidUrl(url) }
        val cleanUrl = if (url.startsWith("android://")) "" else url
        val name = title.takeUnless { it.isBlank() || it.startsWith("android://") }
            ?: Domains.hostOf(cleanUrl).ifBlank { pkg }
        return Entry(title = name, url = cleanUrl, username = user, password = pass, notes = notes, totp = totp, packageName = pkg)
    }

    /** Google Password Manager / Chrome / Samsung Internet / Bitwarden / generic CSV. */
    fun fromCsv(text: String): List<Entry> {
        val rows = parseCsv(text)
        if (rows.isEmpty()) return emptyList()
        val h = rows[0].map { it.trim().lowercase() }
        fun col(vararg names: String) = names.map { h.indexOf(it) }.firstOrNull { it >= 0 } ?: -1
        val cTitle = col("name", "title", "account", "site")
        val cUrl = col("url", "login_uri", "website", "origin_url", "uri", "web site")
        val cUser = col("username", "login_username", "user", "email", "login", "username_value", "user name")
        val cPass = col("password", "login_password", "password_value")
        val cNote = col("note", "notes", "comments", "extra", "credential_memo")
        val cTotp = col("totp", "login_totp", "otp", "otpauth")
        if (cPass < 0) throw IllegalArgumentException("לא מצאתי בקובץ עמודה בשם password")
        return rows.drop(1).mapNotNull { r ->
            fun g(i: Int) = if (i >= 0 && i < r.size) r[i].trim() else ""
            make(g(cTitle), g(cUrl), g(cUser), r.getOrElse(cPass) { "" }, g(cNote), g(cTotp))
        }
    }

    /** Samsung Pass export (.spass): Base64( salt[20] | iv[16] | AES-256-CBC ), key = PBKDF2-SHA256 70k. */
    fun fromSpass(fileText: String, password: String): List<Entry> {
        val data = try { Base64.decode(fileText.trim(), Base64.DEFAULT) } catch (_: Exception) { null }
        if (data == null || data.size < 52) throw IllegalArgumentException("זה לא נראה כמו קובץ ייצוא של Samsung Pass")
        val salt = data.copyOfRange(0, 20)
        val iv = data.copyOfRange(20, 36)
        val ct = data.copyOfRange(36, data.size)
        val spec = PBEKeySpec(password.toCharArray(), salt, 70000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        val plain = try {
            Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)); doFinal(ct)
            }
        } catch (_: Exception) { throw IllegalArgumentException("הסיסמה של קובץ Samsung Pass שגויה") } finally { key.fill(0) }

        val text = String(plain, Charsets.UTF_8)
        val sections = text.split("next_table")
        val head = sections[0].lines().map { it.trim() }.filter { it.isNotEmpty() }
        val modules = head.getOrNull(1)?.split(";") ?: emptyList()
        if (modules.isNotEmpty() && modules[0].trim() != "true") return emptyList()
        val lines = sections.getOrNull(1)?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() } ?: return emptyList()
        if (lines.isEmpty()) return emptyList()
        val rawHead = lines[0].split(";").map { it.trim().lowercase() }
        val decHead = lines[0].split(";").map { dec(it).trim().lowercase() }
        fun idx(name: String, fallback: Int): Int {
            val a = rawHead.indexOf(name); if (a >= 0) return a
            val b = decHead.indexOf(name); if (b >= 0) return b
            return fallback
        }
        val iOrigin = idx("origin_url", 1); val iUser = idx("username_value", 4); val iPass = idx("password_value", 7)
        val iTitle = idx("title", 17); val iApp = idx("app_name", 20); val iPkg = idx("package_name", 21)
        val iMemo = idx("credential_memo", 31); val iOtp = idx("otp", 32)
        return lines.drop(1).mapNotNull { line ->
            val f = line.split(";").map { dec(it) }
            fun g(i: Int) = f.getOrElse(i) { "" }.trim()
            val otp = g(iOtp).let { if (it.startsWith("otpauth://") || Totp.base32(it) != null) it else "" }
            make(g(iTitle).ifBlank { g(iApp) }, g(iOrigin), g(iUser), f.getOrElse(iPass) { "" }, g(iMemo), otp, g(iPkg))
        }
    }

    private fun dec(s: String): String = try {
        String(Base64.decode(s.trim(), Base64.DEFAULT), Charsets.UTF_8).let { if (it == "&&&NULL&&&") "" else it }
    } catch (_: Exception) { s }

    private fun dupKey(e: Entry) = listOf(
        Domains.hostOf(e.url).let { if (it.isEmpty()) "" else Domains.base(it) }.ifBlank { e.packageName.ifBlank { e.title.lowercase() } },
        e.username.lowercase(), e.password,
    ).joinToString("\u0001")

    /** Splits incoming entries into (new, duplicates-of-existing). */
    fun dedupe(incoming: List<Entry>, existing: List<Entry>): Pair<List<Entry>, Int> {
        val seen = existing.map { dupKey(it) }.toHashSet()
        val out = ArrayList<Entry>(); var dups = 0
        for (e in incoming) if (seen.add(dupKey(e))) out.add(e) else dups++
        return out to dups
    }
}

// ---------------------------------------------------------------- clipboard
object Clip {
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun copy(ctx: Context, label: String, text: String, sensitive: Boolean = true, seconds: Int? = null) {
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(label, text)
        if (sensitive) clip.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= 33) android.content.ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        cm.setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, "$label הועתק", Toast.LENGTH_SHORT).show()
        if (!sensitive) return
        pending?.let { handler.removeCallbacks(it) }
        val sec = seconds ?: Prefs.clipSec
        if (sec <= 0) return
        val r = Runnable {
            try {
                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            } catch (_: Exception) {}
        }
        pending = r
        handler.postDelayed(r, sec * 1000L)
    }
}
