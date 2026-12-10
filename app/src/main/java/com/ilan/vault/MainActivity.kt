package com.ilan.vault

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity

class MainActivity : FragmentActivity() {
    /** Filled when Android's autofill asks us to save a new login. */
    var prefill by mutableStateOf<Entry?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Vault.init(this)
        applySecure()
        handleIntent(intent)
        setContent { VaultTheme { VaultApp(this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val data = i?.data
        if (data != null && data.scheme == "myvault") {
            val err = Sync.completeFromRedirect(data.toString())
            android.widget.Toast.makeText(this, err ?: "התחברת לסנכרון ✓", android.widget.Toast.LENGTH_LONG).show()
            i.data = null
            if (err == null) Sync.schedule()
            return
        }
        if (i == null || !i.getBooleanExtra(EXTRA_SAVE, false)) return
        prefill = Entry(
            title = i.getStringExtra(EXTRA_TITLE) ?: "",
            username = i.getStringExtra(EXTRA_USER) ?: "",
            password = i.getStringExtra(EXTRA_PASS) ?: "",
            url = i.getStringExtra(EXTRA_URL) ?: "",
            packageName = i.getStringExtra(EXTRA_PKG) ?: "",
        )
        listOf(EXTRA_SAVE, EXTRA_TITLE, EXTRA_USER, EXTRA_PASS, EXTRA_URL, EXTRA_PKG).forEach { i.removeExtra(it) }
    }

    fun applySecure() {
        if (Prefs.secureScreen) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onStart() {
        super.onStart()
        Session.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) Session.onBackground()
    }

    companion object {
        const val EXTRA_SAVE = "vault_save"
        const val EXTRA_TITLE = "vault_title"
        const val EXTRA_USER = "vault_user"
        const val EXTRA_PASS = "vault_pass"
        const val EXTRA_URL = "vault_url"
        const val EXTRA_PKG = "vault_pkg"
    }
}

@Composable
fun VaultApp(act: MainActivity) {
    var exists by remember { mutableStateOf(Vault.exists()) }
    when {
        !exists -> SetupScreen(act) { exists = true }
        !Session.unlocked -> UnlockScreen(act, subtitle = if (act.prefill != null) "פתח כדי לשמור את הסיסמה החדשה" else null)
        else -> MainScreen(act, onWiped = { exists = false })
    }
}
