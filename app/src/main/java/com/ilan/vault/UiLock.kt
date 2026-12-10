package com.ilan.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Logo() {
    Box(
        Modifier.size(84.dp).padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Surface(color = C.accent.copy(alpha = 0.15f), shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxSize()) {}
        Icon(Icons.Default.Shield, null, tint = C.accent, modifier = Modifier.size(44.dp))
    }
}

@Composable
fun SetupScreen(act: FragmentActivity, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var understood by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var askBio by remember { mutableStateOf(false) }
    var askRecovery by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    fun afterRecovery() { if (Bio.available(act)) askBio = true else onDone() }
    val score = PwTools.score(pw)
    val ok = pw.length >= 10 && score >= 2 && pw == pw2 && understood

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        VSpace(30); Logo(); VSpace(16)
        Text("ברוך הבא לכספת שלך", color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        VSpace(6)
        Text("בחר סיסמה ראשית אחת. זו הסיסמה היחידה שתצטרך לזכור.",
            color = C.muted, textAlign = TextAlign.Center)
        VSpace(24)
        PwField(pw, { pw = it }, "סיסמה ראשית")
        VSpace(8); StrengthBar(pw, Modifier.fillMaxWidth())
        VSpace(12)
        PwField(pw2, { pw2 = it }, "הקלד שוב")
        if (pw2.isNotEmpty() && pw != pw2) Text("הסיסמאות לא זהות", color = C.danger, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        VSpace(16)
        CardBox {
            Text("💡 טיפ: משפט קצר שקל לך לזכור, למשל:", color = C.text, fontSize = 14.sp)
            Text("Kafe-Shahor-Ba-Boker-2026!", style = MonoStyle, color = C.accent, fontSize = 14.sp)
            VSpace(10)
            Text("🔑 הסיסמה לא נשמרת בשום מקום. בשלב הבא תקבל קוד שחזור לרשום על נייר – הוא הדרך היחידה להיכנס אם תשכח אותה.",
                color = C.warn, fontSize = 13.sp)
        }
        VSpace(8)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(understood, { understood = it })
            Text("הבנתי, ורשמתי את הסיסמה במקום בטוח", color = C.text, fontSize = 14.sp)
        }
        if (pw.isNotEmpty() && (pw.length < 10 || score < 2))
            Text("לפחות 10 תווים וחוזק בינוני ומעלה", color = C.muted, fontSize = 12.sp)
        VSpace(16)
        Button(
            onClick = {
                busy = true
                scope.launch {
                    withContext(Dispatchers.Default) { Vault.create(pw.toCharArray()) }
                    busy = false; pw = ""; pw2 = ""
                    askRecovery = true
                }
            },
            enabled = ok && !busy, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = C.text, strokeWidth = 2.dp)
            else Text("יצירת הכספת", fontSize = 16.sp)
        }
        VSpace(12)
        OutlinedButton(
            onClick = { restore = true }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = C.accent),
        ) { Text("יש לי כבר כספת מסונכרנת (טלפון חדש)", fontSize = 15.sp) }
    }

    if (restore) RestoreFromCloud(onDismiss = { restore = false }) {
        restore = false
        if (Bio.available(act)) askBio = true else onDone()
    }

    if (askRecovery) RecoveryDialog(
        replacing = false, dismissLabel = "דלג (לא מומלץ)",
        onDismiss = { askRecovery = false; afterRecovery() },
    ) { askRecovery = false; afterRecovery() }

    if (askBio) AlertDialog(
        onDismissRequest = { askBio = false; onDone() },
        icon = { Icon(Icons.Default.Fingerprint, null, tint = C.accent) },
        title = { Text("לפתוח בטביעת אצבע?") },
        text = { Text("הסיסמה הראשית תמיד תעבוד. טביעת האצבע רק חוסכת הקלדה, והמפתח נשמר בשבב המאובטח של הטלפון.") },
        confirmButton = {
            TextButton(onClick = { enableBio(act) { _ -> askBio = false; onDone() } }) { Text("כן, הפעל") }
        },
        dismissButton = { TextButton(onClick = { askBio = false; onDone() }) { Text("לא עכשיו") } },
    )
}

fun enableBio(act: FragmentActivity, onResult: (String) -> Unit) {
    val dek = Session.key ?: return onResult("הכספת נעולה")
    val c = try { Bio.encryptCipher() } catch (e: Exception) { return onResult("לא ניתן להפעיל טביעת אצבע במכשיר הזה") }
    Bio.prompt(act, c, "הפעלת כניסה בטביעת אצבע", onOk = { ci ->
        try {
            val ct = ci.doFinal(dek)
            Vault.setBio(ci.iv, ct)
            onResult("טביעת אצבע הופעלה")
        } catch (_: Exception) { onResult("ההפעלה נכשלה") }
    }, onFail = { m -> onResult(m ?: "בוטל") })
}

@Composable
fun UnlockScreen(act: FragmentActivity, onUnlocked: () -> Unit = {}, subtitle: String? = null) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val hasBio = remember { Vault.hasBio() && Bio.available(act) }

    fun bio() {
        val c = Bio.decryptCipher(Vault.bioIv())
        if (c == null) {
            Vault.clearBio()
            err = "נוספה טביעת אצבע חדשה לטלפון, ולכן מטעמי אבטחה צריך להיכנס עם הסיסמה הראשית ולהפעיל שוב בהגדרות"
            return
        }
        Bio.prompt(act, c, "פתיחת הכספת", onOk = { ci ->
            try {
                Vault.unlockWithKey(ci.doFinal(Vault.bioCt()))
                Prefs.failCount = 0
                onUnlocked()
            } catch (_: Exception) { err = "הפתיחה בטביעת אצבע נכשלה – היכנס עם הסיסמה" }
        }, onFail = { m -> if (m != null) err = m })
    }

    fun submit() {
        val wait = Prefs.lockoutUntil - System.currentTimeMillis()
        if (wait > 0) { err = "יותר מדי ניסיונות שגויים. נסה שוב בעוד ${wait / 1000 + 1} שניות"; return }
        if (pw.isEmpty()) return
        busy = true; err = null
        scope.launch {
            val dek = withContext(Dispatchers.Default) { Vault.unwrapWithPassword(pw.toCharArray()) }
            busy = false
            if (dek == null) {
                val f = Prefs.failCount + 1
                Prefs.failCount = f
                if (f >= 5) {
                    val sec = (30L shl (f - 5).coerceAtMost(5)).coerceAtMost(900)
                    Prefs.lockoutUntil = System.currentTimeMillis() + sec * 1000
                    err = "סיסמה שגויה ($f ניסיונות). הכספת חסומה ל-$sec שניות"
                } else err = "סיסמה שגויה"
            } else {
                Vault.unlockWithKey(dek)
                pw = ""; Prefs.failCount = 0
                onUnlocked()
            }
        }
    }

    LaunchedEffect(Unit) { if (hasBio) bio() }
    var forgot by remember { mutableStateOf(false) }
    val recDek = remember { arrayOfNulls<ByteArray>(1) }

    Column(
        Modifier.fillMaxSize().imePadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Logo(); VSpace(14)
        Text("הכספת נעולה", color = C.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) { VSpace(4); Text(subtitle, color = C.muted, textAlign = TextAlign.Center) }
        VSpace(24)
        PwField(pw, { pw = it; err = null }, "סיסמה ראשית", onDone = { submit() })
        if (err != null) Text(err!!, color = C.danger, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        VSpace(16)
        Button(
            onClick = { submit() }, enabled = !busy && pw.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = C.text, strokeWidth = 2.dp)
            else { Icon(Icons.Default.Lock, null); HSpace(8); Text("פתיחה", fontSize = 16.sp) }
        }
        if (hasBio) {
            VSpace(12)
            OutlinedButton(
                onClick = { bio() }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = C.accent),
            ) { Icon(Icons.Default.Fingerprint, null); HSpace(8); Text("טביעת אצבע", fontSize = 16.sp) }
        }
        VSpace(8)
        TextButton(onClick = { forgot = true }) { Text("שכחתי את הסיסמה הראשית", color = C.muted) }
    }

    if (forgot) {
        if (!Vault.hasRecovery()) AlertDialog(
            onDismissRequest = { forgot = false },
            title = { Text("אין קוד שחזור") },
            text = { Text("לא הוגדר קוד שחזור לכספת, ולכן אין דרך לפתוח אותה בלי הסיסמה הראשית. נסה לחשוב על וריאציות של הסיסמה, או שחזר מקובץ גיבוי אם יש לך את הסיסמה שלו.") },
            confirmButton = { TextButton(onClick = { forgot = false }) { Text("הבנתי") } },
        ) else PasswordPrompt(
            title = "פתיחה עם קוד שחזור",
            text = "הקלד את קוד השחזור שרשמת. אם שלחת אותו לעצמך – חפש במייל \"קוד שחזור לכספת\". אפשר בלי מקפים, ואותיות קטנות זה בסדר.",
            confirmLabel = "פתח",
            onDismiss = { forgot = false },
            check = { code ->
                val wait = Prefs.lockoutUntil - System.currentTimeMillis()
                if (wait > 0) return@PasswordPrompt "יותר מדי ניסיונות. נסה שוב בעוד ${wait / 1000 + 1} שניות"
                val dek = Vault.unwrapWithRecovery(code)
                if (dek == null) {
                    val f = Prefs.failCount + 1; Prefs.failCount = f
                    if (f >= 5) Prefs.lockoutUntil = System.currentTimeMillis() + (30L shl (f - 5).coerceAtMost(5)).coerceAtMost(900) * 1000
                    "קוד השחזור לא נכון"
                } else { recDek[0] = dek; null }
            },
        ) {
            val dek = recDek[0]; recDek[0] = null
            forgot = false
            if (dek != null) {
                Vault.unlockWithKey(dek)
                Prefs.failCount = 0
                Session.mustSetPassword = true
                onUnlocked()
            }
        }
    }
}

/** Shows a fresh recovery code once, makes the user confirm they wrote it down, then stores it. */
@Composable
fun RecoveryDialog(replacing: Boolean, onDismiss: () -> Unit, dismissLabel: String = "ביטול", onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val code = remember { Vault.newRecoveryCode() }
    val groups = code.split("-")
    val ctx = LocalContext.current
    var wrote by remember { mutableStateOf(false) }
    var check by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(Prefs.recoveryEmail) }
    var mailErr by remember { mutableStateOf<String?>(null) }
    fun sendMail() {
        Prefs.recoveryEmail = email.trim()
        // store the code right away, so the one in the mail always works even if this window is closed
        Vault.setRecovery(code)
        val date = fmtDate(System.currentTimeMillis())
        val body = "קוד השחזור של \"הכספת שלי\" (נוצר ב-$date):\n\n$code\n\n" +
            "אם שכחת את הסיסמה הראשית: במסך הנעילה לוחצים \"שכחתי את הסיסמה הראשית\" ומקלידים את הקוד. " +
            "הקוד פותח גם קבצי גיבוי של הכספת.\n\n" +
            "⚠️ מי שמחזיק בקוד הזה יכול לפתוח את הכספת. אל תעביר את המייל הזה לאף אחד."
        val i = android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:")).apply {
            if (email.isNotBlank()) putExtra(android.content.Intent.EXTRA_EMAIL, arrayOf(email.trim()))
            putExtra(android.content.Intent.EXTRA_SUBJECT, "קוד שחזור לכספת – הכספת שלי ($date)")
            putExtra(android.content.Intent.EXTRA_TEXT, body)
        }
        try { Session.keepAlive = true; ctx.startActivity(i); mailErr = null }
        catch (_: Exception) { Session.keepAlive = false; mailErr = "לא נמצאה אפליקציית מייל בטלפון" }
    }
    var busy by remember { mutableStateOf(false) }
    val ok = wrote && Vault.normalizeCode(check) == Vault.normalizeCode(groups.last())
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnClickOutside = false, dismissOnBackPress = false),
        title = { Text(if (replacing) "קוד שחזור חדש" else "קוד השחזור שלך") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("רשום אותו על נייר ושמור במקום בטוח בבית. הוא פותח את הכספת אם תשכח את הסיסמה הראשית, וגם פותח קבצי גיבוי.",
                    color = C.muted, fontSize = 14.sp)
                VSpace(12)
                androidx.compose.material3.Surface(color = C.bg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(groups.take(3).joinToString("-"), style = MonoStyle, color = C.accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(groups.drop(3).joinToString("-"), style = MonoStyle, color = C.accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                }
                VSpace(10)
                Text("• מי שמחזיק בקוד יכול לפתוח את הכספת – אל תצלם ואל תשמור אותו בטלפון.\n• הקוד מוצג רק עכשיו.",
                    color = C.warn, fontSize = 13.sp)
                if (replacing) Text("• הקוד הקודם יפסיק לפתוח את הכספת (גיבויים ישנים עדיין ייפתחו איתו).", color = C.warn, fontSize = 13.sp)
                VSpace(12)
                Text("שמירה נוספת במייל (מומלץ בנוסף לנייר)", color = C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                androidx.compose.material3.OutlinedTextField(
                    email, { email = it }, singleLine = true, label = { Text("המייל שלך") },
                    textStyle = LtrStyle.copy(color = C.text),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email),
                    colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                )
                VSpace(6)
                OutlinedButton(onClick = { sendMail() }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = C.accent)) { Text("✉️ שלח לעצמי במייל") }
                Text("ייפתח Gmail עם הודעה מוכנה – רק ללחוץ שליחה. ודא שלחשבון המייל יש אימות דו-שלבי.", color = C.muted, fontSize = 12.sp)
                if (mailErr != null) Text(mailErr!!, color = C.danger, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(wrote, { wrote = it })
                    Text("שמרתי את הקוד (על נייר או במייל)", color = C.text, fontSize = 14.sp)
                }
                if (wrote) {
                    androidx.compose.material3.OutlinedTextField(
                        check, { check = it.take(6) }, singleLine = true,
                        label = { Text("להמחשה: הקלד את 5 התווים האחרונים") },
                        textStyle = MonoStyle.copy(color = C.text), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (busy) { VSpace(8); CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
            }
        },
        confirmButton = {
            TextButton(enabled = ok && !busy, onClick = {
                busy = true
                scope.launch {
                    withContext(Dispatchers.Default) { Vault.setRecovery(code) }
                    busy = false; onDone()
                }
            }) { Text("שמור") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

/** After a recovery-code unlock: choose a new master password (cannot be skipped). */
@Composable
fun NewPasswordDialog() {
    val scope = rememberCoroutineScope()
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val ok = p1.length >= 10 && PwTools.score(p1) >= 2 && p1 == p2
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnClickOutside = false, dismissOnBackPress = false),
        title = { Text("בחר סיסמה ראשית חדשה") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("נכנסת עם קוד השחזור. קוד השחזור ממשיך לעבוד גם אחרי ההחלפה.", color = C.muted, fontSize = 14.sp)
                VSpace(10)
                PwField(p1, { p1 = it }, "סיסמה ראשית חדשה")
                VSpace(6); StrengthBar(p1); VSpace(6)
                PwField(p2, { p2 = it }, "שוב")
                if (p2.isNotEmpty() && p1 != p2) Text("הסיסמאות לא זהות", color = C.danger, fontSize = 12.sp)
                if (busy) { VSpace(8); CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
            }
        },
        confirmButton = {
            TextButton(enabled = ok && !busy, onClick = {
                busy = true
                scope.launch {
                    withContext(Dispatchers.Default) { Vault.setNewPassword(p1.toCharArray()) }
                    busy = false
                    Session.mustSetPassword = false
                }
            }) { Text("שמור") }
        },
    )
}
