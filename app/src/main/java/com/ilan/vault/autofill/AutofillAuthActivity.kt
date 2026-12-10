@file:OptIn(ExperimentalMaterial3Api::class)

package com.ilan.vault.autofill

import android.app.Activity
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.ilan.vault.Avatar
import com.ilan.vault.C
import com.ilan.vault.Domains
import com.ilan.vault.Entry
import com.ilan.vault.HSpace
import com.ilan.vault.LtrStyle
import com.ilan.vault.R
import com.ilan.vault.Session
import com.ilan.vault.UnlockScreen
import com.ilan.vault.Vault
import com.ilan.vault.VaultTheme
import com.ilan.vault.fieldColors

/** Opened by Android when the user taps "fill from my vault". Unlocks, lets the user pick, returns a Dataset. */
class AutofillAuthActivity : FragmentActivity() {
    private var parsed: ParsedScreen? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Vault.init(this)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        @Suppress("DEPRECATION")
        val structure = intent.getParcelableExtra<AssistStructure>(AutofillManager.EXTRA_ASSIST_STRUCTURE)
        if (structure == null || !Vault.exists()) { setResult(Activity.RESULT_CANCELED); finish(); return }
        parsed = ParsedScreen(structure)
        setContent {
            VaultTheme {
                if (!Session.unlocked) UnlockScreen(this, subtitle = "מילוי אוטומטי · " + target())
                else Picker(parsed!!, onPick = { fill(it) }, onCancel = { setResult(Activity.RESULT_CANCELED); finish() })
            }
        }
    }

    private fun target(): String = parsed?.webDomain?.let { Domains.base(it) } ?: parsed?.packageName ?: ""

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) Session.onBackground()
    }

    override fun onStart() {
        super.onStart()
        Session.onForeground()
    }

    private fun fill(e: Entry) {
        val p = parsed ?: return
        val pres = RemoteViews(packageName, R.layout.autofill_item).apply { setTextViewText(R.id.text, e.displayTitle) }
        val b = Dataset.Builder(pres)
        @Suppress("DEPRECATION")
        run {
            p.usernameIds.forEach { b.setValue(it, AutofillValue.forText(e.username), pres) }
            p.passwordIds.forEach { b.setValue(it, AutofillValue.forText(e.password), pres) }
        }
        setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, b.build()))
        finish()
    }
}

@Composable
private fun Picker(p: ParsedScreen, onPick: (Entry) -> Unit, onCancel: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Entry?>(null) }
    val all = Session.entries.filter { it.password.isNotEmpty() || it.username.isNotEmpty() }
    val matching = all.filter { Domains.matches(it, p.packageName, p.webDomain) }
    val others = all.filter { it !in matching && (q.isBlank() || it.displayTitle.contains(q, true) || it.username.contains(q, true) || it.url.contains(q, true)) }
        .sortedBy { it.displayTitle.lowercase() }
    val target = p.webDomain?.let { Domains.base(it) } ?: p.packageName

    fun choose(e: Entry) { if (e in matching) onPick(e) else confirm = e }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp)) {
            Text("מילוי עבור", color = C.muted, fontSize = 13.sp)
            Text(target, color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, style = LtrStyle)
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), modifier = Modifier.weight(1f)) {
            if (matching.isNotEmpty()) {
                item { Text("מתאימות", color = C.accent, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp)) }
                items(matching, key = { "m" + it.id }) { e -> PickRow(e) { choose(e) } }
            } else item { Text("אין רשומה ששמורה לאתר/לאפליקציה הזו", color = C.muted, modifier = Modifier.padding(vertical = 8.dp)) }
            item {
                OutlinedTextField(q, { q = it }, placeholder = { Text("חיפוש בכל הכספת…") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(14.dp),
                    colors = fieldColors(), modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
            }
            items(others, key = { "o" + it.id }) { e -> PickRow(e) { choose(e) } }
        }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().padding(8.dp)) { Text("ביטול") }
    }

    confirm?.let { e ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("רגע, לבדוק") },
            text = { Text("הרשומה \"${e.displayTitle}\" לא שמורה עבור $target. אתרי פישינג מתחזים לאתרים אמיתיים – למלא בכל זאת?") },
            confirmButton = { TextButton(onClick = { confirm = null; onPick(e) }) { Text("מלא בכל זאת", color = C.danger) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("ביטול") } },
        )
    }
}

@Composable
private fun PickRow(e: Entry, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(e.displayTitle, 36); HSpace(12)
        Column(Modifier.weight(1f)) {
            Text(e.displayTitle, color = C.text, fontWeight = FontWeight.SemiBold)
            if (e.username.isNotEmpty()) Text(e.username, color = C.muted, fontSize = 13.sp, style = LtrStyle)
        }
    }
    HorizontalDivider(color = C.line)
}
