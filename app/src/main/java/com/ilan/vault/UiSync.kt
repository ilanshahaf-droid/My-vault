package com.ilan.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Email → sign-in link that reopens the app (the free Supabase mail can't carry a code). */
@Composable
fun SyncLoginDialog(onDismiss: () -> Unit, onLoggedIn: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(Prefs.syncEmail.ifBlank { Prefs.recoveryEmail }) }
    var pasted by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val startTick = remember { Sync.loginTick }

    // the link opened the app and signed us in
    LaunchedEffect(Sync.loginTick) { if (Sync.loginTick != startTick && Sync.enabled) onLoggedIn() }

    fun send() {
        if (!email.contains("@")) { err = "כתובת מייל לא תקינה"; return }
        busy = true; err = null
        scope.launch {
            val e = withContext(Dispatchers.IO) { Sync.requestLink(email) }
            busy = false
            if (e == null) { sent = true; Session.keepAlive = true } else err = e
        }
    }

    fun usePasted() {
        busy = true; err = null
        scope.launch {
            val e = withContext(Dispatchers.IO) { Sync.loginWithPastedLink(pasted) }
            busy = false
            if (e != null) err = e // success → the confirm dialog, then loginTick closes this one
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Sync, null, tint = C.accent) },
        title = { Text("חיבור לסנכרון") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!sent) {
                    Text("נשלח לך במייל קישור כניסה. זו רק הכניסה לחשבון – הכספת עצמה נשארת נעולה בסיסמה הראשית.",
                        color = C.muted, fontSize = 14.sp)
                    OutlinedTextField(email, { email = it; err = null }, singleLine = true, label = { Text("מייל") },
                        textStyle = LtrStyle.copy(color = C.text), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                } else {
                    Text("📧 שלחנו מייל ל-$email (נושא: \"Your sign-in link\").", color = C.text, fontSize = 14.sp)
                    Text("פתח אותו בטלפון הזה ולחץ על Sign in – הכספת תיפתח ותתחבר לבד. אם שואלים באיזו אפליקציה לפתוח, בחר \"הכספת שלי\".",
                        color = C.muted, fontSize = 14.sp)
                    VSpace(4)
                    Text("פתחת את המייל במחשב? לחיצה ארוכה על Sign in ← העתקת הקישור, ושלח אותו לעצמך לטלפון והדבק כאן:", color = C.muted, fontSize = 12.sp)
                    OutlinedTextField(pasted, { pasted = it; err = null }, singleLine = true, label = { Text("קישור מהמייל") },
                        textStyle = LtrStyle.copy(color = C.text, fontSize = 12.sp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { sent = false; pasted = "" }) { Text("שינוי מייל / שליחה מחדש") }
                }
                if (err != null) Text(err!!, color = C.danger, fontSize = 13.sp)
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        },
        confirmButton = {
            if (!sent) TextButton(onClick = { send() }, enabled = !busy && email.isNotBlank()) { Text("שלח קישור") }
            else TextButton(onClick = { usePasted() }, enabled = !busy && pasted.contains("http")) { Text("התחבר עם הקישור") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ביטול") } },
    )
}

/** Settings card: status, sync now, connect / disconnect, and resolving "another vault in the account". */
@Composable
fun SyncSection() {
    val scope = rememberCoroutineScope()
    var login by remember { mutableStateOf(false) }
    var confirmOff by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(Sync.enabled) }
    LaunchedEffect(Sync.loginTick) { on = Sync.enabled }

    CardBox {
        if (!on) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CloudOff, null, tint = C.muted); HSpace(8)
                Text("הסנכרון כבוי", color = C.text, fontWeight = FontWeight.SemiBold)
            }
            Text("מגבה את הכספת המוצפנת לענן, כך שבטלפון חדש או באתר במחשב הכל יחכה לך. השרת רואה רק מידע מוצפן.",
                color = C.muted, fontSize = 13.sp)
            VSpace(8)
            Button(onClick = { login = true }, shape = RoundedCornerShape(12.dp)) { Text("הפעלת סנכרון") }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CloudDone, null, tint = if (Sync.error == null) C.good else C.warn); HSpace(8)
                Column(Modifier.weight(1f)) {
                    Text("מסונכרן עם ${Prefs.syncEmail}", color = C.text, style = LtrStyle)
                    val t = maxOf(Sync.lastSyncUi, Prefs.lastSync)
                    Text(if (Sync.busy) "מסנכרן…" else if (t > 0) "סנכרון אחרון: ${daysAgo(t)} ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))}" else "עוד לא סונכרן",
                        color = C.muted, fontSize = 12.sp)
                }
                if (Sync.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            if (Sync.error != null) Text(Sync.error!!, color = C.warn, fontSize = 13.sp)
            VSpace(8)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch { Sync.syncNow() } }, enabled = !Sync.busy, shape = RoundedCornerShape(12.dp)) { Text("סנכרן עכשיו") }
                OutlinedButton(onClick = { confirmOff = true }, shape = RoundedCornerShape(12.dp)) { Text("ניתוק") }
            }
            Text("באתר במחשב: ilanshahaf-droid.github.io/My-vault", color = C.muted, fontSize = 12.sp, style = LtrStyle)
        }
    }

    if (login) SyncLoginDialog(onDismiss = { login = false }) {
        login = false; on = true
        scope.launch { Sync.syncNow() }
    }

    if (confirmOff) AlertDialog(
        onDismissRequest = { confirmOff = false },
        title = { Text("לנתק את הסנכרון?") },
        text = { Text("הכספת תישאר בטלפון. העותק המוצפן בענן יישאר שם (עם הגרסה האחרונה שסונכרנה), ואפשר להתחבר שוב בכל רגע.") },
        confirmButton = { TextButton(onClick = { Sync.logout(); on = false; confirmOff = false }) { Text("נתק") } },
        dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("ביטול") } },
    )

    if (Sync.conflict != null) PasswordPrompt(
        title = "בחשבון כבר יש כספת",
        text = "בחשבון הסנכרון שמורה כספת שנוצרה במכשיר אחר. הקלד את הסיסמה הראשית שלה (או את קוד השחזור שלה) – הסיסמאות מכאן יתווספו אליה, ומעכשיו זו תהיה הסיסמה הראשית גם בטלפון הזה.",
        confirmLabel = "איחוד",
        onDismiss = { Sync.conflict = null; Sync.logout(); on = false },
        check = { secret ->
            kotlinx.coroutines.runBlocking { Sync.resolveConflict(secret) }
                ?.takeIf { it.contains("לא נכונים") }
        },
    ) { }
}

/** First-run on a new phone: pull the vault from the sync account. */
@Composable
fun RestoreFromCloud(onDismiss: () -> Unit, onDone: () -> Unit) {
    var step by remember { mutableStateOf(0) }
    var blob by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    when (step) {
        0 -> SyncLoginDialog(onDismiss = onDismiss) {
            scope.launch {
                val (b, e) = withContext(Dispatchers.IO) { Sync.fetchForRestore() }
                if (b != null) { blob = b; step = 1 } else { err = e; step = 2 }
            }
        }
        1 -> PasswordPrompt(
            title = "פתיחת הכספת מהענן",
            text = "הקלד את הסיסמה הראשית של הכספת (או את קוד השחזור).",
            confirmLabel = "פתח",
            onDismiss = { Sync.logout(); onDismiss() },
            check = { secret -> if (Vault.restoreFromBlob(blob!!, secret)) null else "הסיסמה או קוד השחזור לא נכונים" },
        ) { onDone() }
        else -> AlertDialog(
            onDismissRequest = { Sync.logout(); onDismiss() },
            title = { Text("לא הצלחתי לשחזר") },
            text = { Text(err ?: "") },
            confirmButton = { TextButton(onClick = { Sync.logout(); onDismiss() }) { Text("סגור") } },
        )
    }
}

/** Asks before a sign-in link may become this vault's sync account (guards against a planted link). */
@Composable
fun SyncConfirmHost() {
    val p = Sync.pendingLogin ?: return
    val warn = !p.askedHere || !p.sameEmail
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Default.Sync, null, tint = if (warn) C.warn else C.accent) },
        title = { Text("לחבר את הכספת לחשבון הזה?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.email.ifBlank { "(מייל לא ידוע)" }, color = C.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, style = LtrStyle)
                Text("הכספת המוצפנת תסונכרן עם החשבון הזה.", color = C.muted, fontSize = 14.sp)
                if (!p.askedHere) Text("⚠️ לא ביקשת קישור כניסה מהטלפון הזה בשעתיים האחרונות.", color = C.warn, fontSize = 14.sp)
                else if (!p.sameEmail) Text("⚠️ זה לא המייל שהקלדת כשביקשת את הקישור.", color = C.warn, fontSize = 14.sp)
                if (warn) Text("אם לא אתה לחצת על הקישור – בחר \"לא לחבר\".", color = C.warn, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = { Sync.confirmPending() }) { Text("כן, זה החשבון שלי", color = if (warn) C.warn else C.accent) } },
        dismissButton = { TextButton(onClick = { Sync.rejectPending() }) { Text("לא לחבר") } },
    )
}
