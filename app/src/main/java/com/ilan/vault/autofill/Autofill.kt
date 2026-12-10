package com.ilan.vault.autofill

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import com.ilan.vault.Domains
import com.ilan.vault.MainActivity
import com.ilan.vault.R

/** Finds username / password fields in another app's screen. */
class ParsedScreen(structure: AssistStructure) {
    val usernameIds = ArrayList<AutofillId>()
    val passwordIds = ArrayList<AutofillId>()
    var webDomain: String? = null
    val packageName: String = structure.activityComponent?.packageName ?: ""
    var usernameValue: String = ""
    var passwordValue: String = ""

    private val textFields = ArrayList<AssistStructure.ViewNode>()

    init {
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode)
        // fallback: the text field right before the first password field is the username
        if (usernameIds.isEmpty() && passwordIds.isNotEmpty()) {
            val firstPw = textFields.indexOfFirst { isPassword(it) }
            if (firstPw > 0) textFields[firstPw - 1].autofillId?.let {
                usernameIds.add(it); usernameValue = textFields[firstPw - 1].autofillValue?.let { v -> if (v.isText) v.textValue.toString() else "" } ?: ""
            }
        }
    }

    private fun walk(n: AssistStructure.ViewNode) {
        n.webDomain?.takeIf { it.isNotBlank() }?.let { if (webDomain == null) webDomain = it }
        val id = n.autofillId
        if (id != null && n.autofillType == View.AUTOFILL_TYPE_TEXT && n.visibility == View.VISIBLE) {
            textFields.add(n)
            val value = n.autofillValue?.let { if (it.isText) it.textValue.toString() else "" } ?: ""
            when {
                isPassword(n) -> { passwordIds.add(id); if (passwordValue.isEmpty()) passwordValue = value }
                isUsername(n) -> { usernameIds.add(id); if (usernameValue.isEmpty()) usernameValue = value }
            }
        }
        for (i in 0 until n.childCount) walk(n.getChildAt(i))
    }

    private fun hints(n: AssistStructure.ViewNode): String {
        val parts = ArrayList<String>()
        n.autofillHints?.let { parts.addAll(it) }
        n.idEntry?.let { parts.add(it) }
        n.hint?.let { parts.add(it.toString()) }
        n.htmlInfo?.attributes?.forEach { a -> if (a.first in setOf("type", "name", "id", "autocomplete")) parts.add(a.second ?: "") }
        return parts.joinToString(" ").lowercase()
    }

    private fun isPassword(n: AssistStructure.ViewNode): Boolean {
        val t = n.inputType
        val cls = t and InputType.TYPE_MASK_CLASS
        val v = t and InputType.TYPE_MASK_VARIATION
        if (cls == InputType.TYPE_CLASS_TEXT && (v == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) return true
        if (cls == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return true
        if (n.htmlInfo?.attributes?.any { it.first == "type" && it.second == "password" } == true) return true
        val h = hints(n)
        return h.contains("password") || h.contains("סיסמ")
    }

    private fun isUsername(n: AssistStructure.ViewNode): Boolean {
        val t = n.inputType
        val v = t and InputType.TYPE_MASK_VARIATION
        if ((t and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            (v == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || v == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)) return true
        val h = hints(n)
        if (h.contains("search")) return false
        return listOf("username", "user", "email", "login", "mail", "account", "phone", "משתמש", "אימייל", "דוא\"ל", "ת.ז", "תעודת זהות")
            .any { h.contains(it) }
    }

    val allIds: List<AutofillId> get() = usernameIds + passwordIds
}

class VaultAutofillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val p = ParsedScreen(structure)
        if (p.packageName == packageName || p.allIds.isEmpty()) return callback.onSuccess(null)

        val label = p.webDomain?.let { Domains.base(it) } ?: ""
        val presentation = RemoteViews(packageName, R.layout.autofill_item).apply {
            setTextViewText(R.id.text, if (label.isNotEmpty()) "הכספת שלי · $label" else "מילוי מהכספת שלי")
        }
        val intent = Intent(this, AutofillAuthActivity::class.java)
        val flags = PendingIntent.FLAG_CANCEL_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val sender = PendingIntent.getActivity(this, 1001, intent, flags).intentSender

        val ds = Dataset.Builder(presentation)
        @Suppress("DEPRECATION")
        p.allIds.forEach { ds.setValue(it, null, presentation) }
        ds.setAuthentication(sender)

        val resp = FillResponse.Builder().addDataset(ds.build())
        if (p.passwordIds.isNotEmpty()) {
            var type = SaveInfo.SAVE_DATA_TYPE_PASSWORD
            if (p.usernameIds.isNotEmpty()) type = type or SaveInfo.SAVE_DATA_TYPE_USERNAME
            val si = SaveInfo.Builder(type, p.passwordIds.toTypedArray())
            if (p.usernameIds.isNotEmpty()) si.setOptionalIds(p.usernameIds.toTypedArray())
            resp.setSaveInfo(si.build())
        }
        callback.onSuccess(resp.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess()
        val p = ParsedScreen(structure)
        if (p.passwordValue.isEmpty()) return callback.onSuccess()
        val url = p.webDomain?.let { "https://$it" } ?: ""
        val pkg = if (p.webDomain == null && p.packageName !in Domains.browsers) p.packageName else ""
        val title = p.webDomain?.let { Domains.base(it) } ?: appLabel(p.packageName)
        if (Build.VERSION.SDK_INT >= 28) {
            val i = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(MainActivity.EXTRA_SAVE, true)
                putExtra(MainActivity.EXTRA_TITLE, title)
                putExtra(MainActivity.EXTRA_USER, p.usernameValue)
                putExtra(MainActivity.EXTRA_PASS, p.passwordValue)
                putExtra(MainActivity.EXTRA_URL, url)
                putExtra(MainActivity.EXTRA_PKG, pkg)
            }
            val pi = PendingIntent.getActivity(this, 1002, i, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            callback.onSuccess(pi.intentSender)
        } else callback.onSuccess()
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }
}
