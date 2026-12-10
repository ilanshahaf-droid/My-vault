package com.ilan.vault

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Is this entry's password worth replacing (weak, or used elsewhere too)? */
fun needsReplace(e: Entry): Boolean =
    e.password.isNotEmpty() && (PwTools.score(e.password) <= 1 || Session.entries.count { it.password == e.password } > 1)

/**
 * One tap: makes a strong password, saves it (old one kept in history), copies it, and walks the user
 * through changing it on the site – with an undo in case the site change doesn't go through.
 */
@Composable
fun ReplacePasswordButton(e: Entry, big: Boolean = false) {
    val ctx = LocalContext.current
    var ask by remember { mutableStateOf(false) }

    if (big) Button(onClick = { ask = true }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Icon(Icons.Default.AutoFixHigh, null); HSpace(8); Text("החלף לסיסמה חזקה")
    } else TextButton(onClick = { ask = true }) { Text("החלף", color = C.accent, fontWeight = FontWeight.SemiBold) }

    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        icon = { Icon(Icons.Default.AutoFixHigh, null, tint = C.accent) },
        title = { Text("סיסמה חזקה ל-${e.displayTitle}") },
        text = {
            Text("ניצור סיסמה חזקה חדשה, נשמור אותה ונעתיק אותה. הסיסמה הישנה נשמרת ב\"סיסמאות קודמות\", ואפשר לבטל.",
                color = C.muted, fontSize = 14.sp)
        },
        confirmButton = {
            TextButton(onClick = {
                val cur = Session.get(e.id) ?: e
                val old = cur.password
                val pw = PwTools.generate(20, true, true, true, true, true)
                val now = System.currentTimeMillis()
                Session.upsert(cur.copy(password = pw, updated = now, history = (listOf(PwHistory(old, now)) + cur.history).take(10)))
                Clip.copy(ctx, "הסיסמה החדשה", pw, seconds = 120)
                ask = false; ReplaceFlow.done = ReplaceFlow.Done(e.id, old, pw)
            }) { Text("צור והעתק") }
        },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("ביטול") } },
    )

}

/** Shown at the main-screen level, so it stays open even when the entry leaves the "weak" list. */
object ReplaceFlow {
    class Done(val id: String, val old: String, val pw: String)
    var done by mutableStateOf<Done?>(null)
}

@Composable
fun ReplaceDoneHost() {
    val ctx = LocalContext.current
    val d = ReplaceFlow.done ?: return
    val old = d.old; val pw = d.pw
    val entry = Session.get(d.id)
    // where to go to change it: the site, else the app, else a Google search for the change-password page
    val target: Pair<String, Intent> = remember(d.id) {
        val site = entry?.url ?: ""
        val pkg = entry?.packageName ?: ""
        val launch = if (pkg.isNotBlank()) ctx.packageManager.getLaunchIntentForPackage(pkg) else null
        when {
            site.isNotBlank() -> "פתח את האתר" to Intent(Intent.ACTION_VIEW, Uri.parse(if (site.contains("://")) site else "https://$site"))
            launch != null -> "פתח את האפליקציה" to launch
            else -> "חפש בגוגל" to Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" +
                Uri.encode("${entry?.displayTitle ?: ""} שינוי סיסמה")))
        }
    }
    AlertDialog(
        onDismissRequest = { ReplaceFlow.done = null },
        icon = { Icon(Icons.Default.CheckCircle, null, tint = C.good) },
        title = { Text("נשמר. עכשיו באתר:") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Step(1, if (target.first == "פתח את האפליקציה") "באפליקציה: הגדרות / פרופיל ← \"שינוי סיסמה\"" else "נכנסים לחשבון ← \"שינוי סיסמה\"")
                Step(2, "סיסמה נוכחית: \"העתק ישנה\" כאן למטה")
                Step(3, "סיסמה חדשה: הדבק – היא כבר מועתקת")
                Text(coloredPassword(pw), style = MonoStyle, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(onClick = { Clip.copy(ctx, "הסיסמה הישנה", old, seconds = 120) }, shape = RoundedCornerShape(10.dp)) { Text("העתק ישנה", fontSize = 13.sp) }
                    OutlinedButton(onClick = { Clip.copy(ctx, "הסיסמה החדשה", pw, seconds = 120) }, shape = RoundedCornerShape(10.dp)) { Text("העתק חדשה", fontSize = 13.sp) }
                }
                TextButton(onClick = {
                    Session.get(d.id)?.let { cur ->
                        Session.upsert(cur.copy(password = old, updated = System.currentTimeMillis(), history = cur.history.drop(1)))
                    }
                    ReplaceFlow.done = null
                }) { Text("השינוי באתר לא הצליח? החזר את הישנה", color = C.muted, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                Session.keepAlive = true
                try { ctx.startActivity(target.second) } catch (_: Exception) { Session.keepAlive = false }
            }) { Text(target.first) }
        },
        dismissButton = { TextButton(onClick = { ReplaceFlow.done = null }) { Text("סיימתי") } },
    )
}


@Composable
private fun Step(n: Int, t: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text("$n.", color = C.accent, fontWeight = FontWeight.Bold); HSpace(8)
        Text(t, color = C.text, fontSize = 14.sp)
    }
}
