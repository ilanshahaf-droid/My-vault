@file:OptIn(ExperimentalMaterial3Api::class)

package com.ilan.vault

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------ generator
@Composable
fun GeneratorTab() {
    val ctx = LocalContext.current
    var len by rememberSaveable { mutableFloatStateOf(20f) }
    var upper by rememberSaveable { mutableStateOf(true) }
    var lower by rememberSaveable { mutableStateOf(true) }
    var digits by rememberSaveable { mutableStateOf(true) }
    var symbols by rememberSaveable { mutableStateOf(true) }
    var noAmb by rememberSaveable { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }
    var pw by remember { mutableStateOf("") }
    LaunchedEffect(len.toInt(), upper, lower, digits, symbols, noAmb, tick) {
        pw = PwTools.generate(len.toInt(), upper, lower, digits, symbols, noAmb)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        CardBox {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(coloredPassword(pw), fontSize = 22.sp, style = MonoStyle)
            }
            StrengthBar(pw)
            VSpace(12)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { Clip.copy(ctx, "סיסמה", pw) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.ContentCopy, null); HSpace(6); Text("העתק")
                }
                OutlinedButton(onClick = { tick++ }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.Refresh, null); HSpace(6); Text("חדשה")
                }
            }
        }
        SectionTitle("אורך: ${len.toInt()} תווים")
        Slider(value = len, onValueChange = { len = it }, valueRange = 8f..64f,
            colors = SliderDefaults.colors(thumbColor = C.accent, activeTrackColor = C.accent))
        SectionTitle("מה לכלול")
        CardBox {
            ToggleRow("אותיות גדולות A-Z", upper) { upper = it }
            ToggleRow("אותיות קטנות a-z", lower) { lower = it }
            ToggleRow("ספרות 0-9", digits) { digits = it }
            ToggleRow("סימנים !@#$", symbols) { symbols = it }
            ToggleRow("בלי תווים מבלבלים (l, 1, O, 0)", noAmb) { noAmb = it }
        }
        VSpace(10)
        Text("הסיסמה נוצרת במכשיר בלבד, עם מחולל אקראיות קריפטוגרפי.", color = C.muted, fontSize = 12.sp)
    }
}

@Composable
fun ToggleRow(label: String, value: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = C.text)
            if (sub != null) Text(sub, color = C.muted, fontSize = 12.sp)
        }
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = C.accent))
    }
}

// ------------------------------------------------------------------ health
@Composable
fun HealthTab(onOpen: (String) -> Unit) {
    val r = Health.analyze(Session.entries.toList())
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(contentAlignment = Alignment.Center) {
                    val col = when { r.score >= 80 -> C.good; r.score >= 50 -> C.warn; else -> C.danger }
                    CircularProgressIndicator(progress = { r.score / 100f }, modifier = Modifier.size(84.dp),
                        color = col, trackColor = C.line, strokeWidth = 8.dp)
                    Text("${r.score}", color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                HSpace(16)
                Column {
                    Text("ציון האבטחה שלך", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("${r.total} סיסמאות נבדקו", color = C.muted)
                    if (r.weak.isEmpty() && r.reused.isEmpty() && r.old.isEmpty() && r.total > 0)
                        Text("מצוין! אין בעיות 🎉", color = C.good)
                }
            }
        }
        HealthSection("סיסמאות חלשות", "קלות לניחוש. \"החלף\" יוצר סיסמה חזקה ומעתיק אותה.", C.danger, r.weak, onOpen, replace = true)
        if (r.reused.isNotEmpty()) {
            SectionTitle("סיסמאות שחוזרות על עצמן · ${r.reused.sumOf { it.size }}")
            Text("אם אתר אחד ייפרץ – כל האחרים עם אותה סיסמה בסכנה.", color = C.muted, fontSize = 13.sp)
            VSpace(8)
            r.reused.forEach { group ->
                CardBox(Modifier.padding(bottom = 8.dp)) {
                    Text("${group.size} חשבונות עם אותה סיסמה", color = C.warn, fontSize = 13.sp)
                    group.forEach { e -> EntryLine(e, onOpen, replace = true) }
                }
            }
        }
        HealthSection("לא הוחלפו מעל שנה", "לא חובה, אבל כדאי לרענן בחשבונות חשובים.", C.muted, r.old, onOpen)
        VSpace(20)
    }
}

@Composable
private fun HealthSection(title: String, sub: String, color: androidx.compose.ui.graphics.Color, list: List<Entry>, onOpen: (String) -> Unit, replace: Boolean = false) {
    if (list.isEmpty()) return
    SectionTitle("$title · ${list.size}")
    Text(sub, color = C.muted, fontSize = 13.sp)
    VSpace(8)
    CardBox { list.forEach { e -> EntryLine(e, onOpen, color, replace) } }
}

@Composable
private fun EntryLine(e: Entry, onOpen: (String) -> Unit, dot: androidx.compose.ui.graphics.Color? = null, replace: Boolean = false) {
    Row(Modifier.fillMaxWidth().clickable { onOpen(e.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(e.displayTitle, 32); HSpace(10)
        Column(Modifier.weight(1f)) {
            Text(e.displayTitle, color = C.text)
            if (e.username.isNotEmpty()) Text(e.username, color = C.muted, fontSize = 12.sp, style = LtrStyle)
        }
        if (dot != null) { Dot(dot); HSpace(6) }
        Text(PwTools.labels[PwTools.score(e.password)], color = C.strength[PwTools.score(e.password)], fontSize = 12.sp)
        if (replace) ReplacePasswordButton(e)
        else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = C.muted)
    }
}

// ------------------------------------------------------------------ settings
@Composable
fun SettingsTab(act: MainActivity, onImport: (String) -> Unit, onWiped: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val bioOn = remember(refresh) { Vault.hasBio() }
    val autofillOn = remember(refresh) {
        try { ctx.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true } catch (_: Exception) { false }
    }
    var dialog by remember { mutableStateOf<String?>(null) }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    // backup export
    var backupReady by remember { mutableStateOf(false) }
    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val ready = backupReady; backupReady = false
        if (uri == null || !ready) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.Default) {
                try {
                    val bytes = Vault.exportBackup()
                    ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                    true
                } catch (_: Exception) { false }
            }
            if (ok) { Prefs.lastBackup = System.currentTimeMillis(); refresh++; toast("הגיבוי נשמר ✓") } else toast("שמירת הגיבוי נכשלה")
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionTitle("אבטחה")
        CardBox {
            if (Bio.available(ctx)) ToggleRow("כניסה בטביעת אצבע", bioOn, "המפתח שמור בשבב המאובטח של הטלפון") { on ->
                if (on) enableBio(act) { m -> toast(m); refresh++ } else { Vault.clearBio(); refresh++ }
            } else Text("טביעת אצבע לא זמינה במכשיר", color = C.muted)
            HorizontalDivider(color = C.line)
            ChoiceRow("נעילה אוטומטית", Prefs.autoLockSec, listOf(0 to "מיד ביציאה", 30 to "אחרי 30 שניות", 60 to "אחרי דקה", 300 to "אחרי 5 דקות", 900 to "אחרי 15 דקות")) {
                Prefs.autoLockSec = it; refresh++
            }
            HorizontalDivider(color = C.line)
            ChoiceRow("ניקוי לוח ההעתקה", Prefs.clipSec, listOf(15 to "אחרי 15 שניות", 30 to "אחרי 30 שניות", 60 to "אחרי דקה", 0 to "לא לנקות")) {
                Prefs.clipSec = it; refresh++
            }
            HorizontalDivider(color = C.line)
            ToggleRow("הגנת מסך", Prefs.secureScreen, "חוסם צילומי מסך ומסתיר את התוכן במסך האפליקציות האחרונות") {
                Prefs.secureScreen = it; act.applySecure(); refresh++
            }
            HorizontalDivider(color = C.line)
            SettingLink("שינוי הסיסמה הראשית") { dialog = "changePw" }
            HorizontalDivider(color = C.line)
            Row(Modifier.fillMaxWidth().clickable { dialog = "recovery" }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("קוד שחזור", color = C.text)
                    val rc = remember(refresh) { if (Vault.hasRecovery()) Vault.recoveryCreated() else -1L }
                    Text(if (rc >= 0) "פעיל · נוצר ${if (rc > 0) fmtDate(rc) else ""}" else "לא הוגדר – אם תשכח את הסיסמה הראשית, הכול יאבד",
                        color = if (rc >= 0) C.good else C.warn, fontSize = 12.sp)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = C.muted)
            }
        }

        SectionTitle("סנכרון בין מכשירים")
        SyncSection()

        SectionTitle("מילוי אוטומטי")
        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (autofillOn) C.good else C.warn); HSpace(8)
                Text(if (autofillOn) "הכספת היא שירות המילוי האוטומטי" else "המילוי האוטומטי לא מופעל", color = C.text, modifier = Modifier.weight(1f))
            }
            Text("ממלא שם משתמש וסיסמה באפליקציות ובדפדפן, ומציע לשמור סיסמאות חדשות.", color = C.muted, fontSize = 12.sp)
            VSpace(8)
            OutlinedButton(onClick = {
                try {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${ctx.packageName}")))
                } catch (_: Exception) { toast("לא הצלחתי לפתוח את ההגדרה") }
            }, shape = RoundedCornerShape(12.dp)) { Text(if (autofillOn) "שינוי" else "הפעלה") }
            Text("ב-Chrome: הגדרות ← שירותי מילוי אוטומטי ← \"מילוי אוטומטי באמצעות שירות אחר\".", color = C.muted, fontSize = 12.sp)
        }

        SectionTitle("ייבוא")
        CardBox {
            SettingLink("מגוגל / Chrome (קובץ CSV)") { onImport("google") }
            HorizontalDivider(color = C.line)
            SettingLink("מ-Samsung Pass (קובץ ‎.spass)") { onImport("samsung") }
            HorizontalDivider(color = C.line)
            SettingLink("מ-Bitwarden / מנהל אחר (CSV)") { onImport("csv") }
            HorizontalDivider(color = C.line)
            SettingLink("שחזור מגיבוי של הכספת") { onImport("backup") }
        }

        SectionTitle("גיבוי")
        CardBox {
            Text("קובץ מוצפן עם הסיסמה הראשית. שמור אותו ב-Google Drive או במחשב – בלי הסיסמה אי אפשר לפתוח אותו.", color = C.muted, fontSize = 13.sp)
            VSpace(4)
            Text("גיבוי אחרון: ${daysAgo(Prefs.lastBackup)}", color = C.text)
            VSpace(8)
            Button(onClick = { dialog = "backup" }, shape = RoundedCornerShape(12.dp), enabled = Session.entries.isNotEmpty()) { Text("יצירת גיבוי מוצפן") }
        }

        SectionTitle("אזור מסוכן")
        CardBox {
            SettingLink("מחיקת כל הכספת", C.danger) { dialog = "wipe" }
        }
        VSpace(16)
        Text("הכספת שלי 1.7.1 · הצפנה מקצה לקצה · AES-256-GCM · PBKDF2-SHA256 ‏600,000 סבבים",
            color = C.muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth())
        VSpace(30)
    }

    when (dialog) {
        "changePw" -> ChangePwDialog(onDismiss = { dialog = null }) { toast("הסיסמה הראשית הוחלפה"); dialog = null }
        "backup" -> PasswordPrompt(
            title = "יצירת גיבוי", text = "הקלד את הסיסמה הראשית. הגיבוי ייפתח איתה או עם קוד השחזור.",
            onDismiss = { dialog = null },
            check = { pw -> if (Vault.unwrapWithPassword(pw.toCharArray())?.also { it.fill(0) } != null) null else "סיסמה שגויה" },
        ) { pw ->
            dialog = null
            backupReady = true
            Session.keepAlive = true
            val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            createDoc.launch("my-vault-backup-$d.vault")
        }
        "recovery" -> RecoveryDialog(replacing = Vault.hasRecovery(), onDismiss = { dialog = null }) {
            dialog = null; refresh++; toast("קוד השחזור נשמר")
        }
        "wipe" -> WipeDialog(onDismiss = { dialog = null }) { Vault.wipe(); dialog = null; onWiped() }
    }
}

@Composable
private fun SettingLink(label: String, color: androidx.compose.ui.graphics.Color = C.text, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = color, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = C.muted)
    }
}

@Composable
private fun ChoiceRow(label: String, value: Int, options: List<Pair<Int, String>>, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = C.text, modifier = Modifier.weight(1f))
        Text(options.firstOrNull { it.first == value }?.second ?: "", color = C.accent)
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(label) },
        text = {
            Column {
                options.forEach { (v, t) ->
                    Row(Modifier.fillMaxWidth().clickable { onSelect(v); open = false }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = v == value, onClick = { onSelect(v); open = false }); Text(t)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("סגור") } },
    )
}

/** Asks for a password; [check] runs off the main thread and returns an error message or null. */
@Composable
fun PasswordPrompt(
    title: String, text: String, onDismiss: () -> Unit, confirmLabel: String = "המשך",
    check: (String) -> String?, onOk: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    fun go() {
        if (pw.isEmpty() || busy) return
        busy = true; err = null
        scope.launch {
            val e = withContext(Dispatchers.Default) { check(pw) }
            busy = false
            if (e == null) onOk(pw) else err = e
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(text, color = C.muted, fontSize = 14.sp)
                VSpace(12)
                PwField(pw, { pw = it; err = null }, "סיסמה", onDone = { go() })
                if (err != null) Text(err!!, color = C.danger, fontSize = 13.sp)
                if (busy) { VSpace(8); CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
            }
        },
        confirmButton = { TextButton(onClick = { go() }, enabled = !busy && pw.isNotEmpty()) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ביטול") } },
    )
}

@Composable
private fun ChangePwDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf("") }
    var new1 by remember { mutableStateOf("") }
    var new2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val ok = old.isNotEmpty() && new1.length >= 10 && PwTools.score(new1) >= 2 && new1 == new2
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("שינוי הסיסמה הראשית") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PwField(old, { old = it }, "הסיסמה הנוכחית")
                PwField(new1, { new1 = it }, "סיסמה חדשה")
                StrengthBar(new1)
                PwField(new2, { new2 = it }, "הסיסמה החדשה שוב")
                if (new2.isNotEmpty() && new1 != new2) Text("הסיסמאות לא זהות", color = C.danger, fontSize = 12.sp)
                Text("גיבויים ישנים ייפתחו עם הסיסמה הישנה – כדאי ליצור גיבוי חדש.", color = C.muted, fontSize = 12.sp)
                if (err != null) Text(err!!, color = C.danger)
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        },
        confirmButton = {
            TextButton(enabled = ok && !busy, onClick = {
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.Default) { Vault.changePassword(old.toCharArray(), new1.toCharArray()) }
                    busy = false
                    if (r) onDone() else err = "הסיסמה הנוכחית שגויה"
                }
            }) { Text("החלף") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ביטול") } },
    )
}

@Composable
private fun WipeDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Warning, null, tint = C.danger) },
        title = { Text("מחיקת כל הכספת") },
        text = {
            Column {
                Text("כל הסיסמאות, קודי האימות וההגדרות יימחקו מהטלפון לצמיתות. אי אפשר לבטל את זה.")
                VSpace(10)
                OutlinedTextField(typed, { typed = it }, label = { Text("הקלד: מחק") }, singleLine = true, colors = fieldColors())
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = typed.trim() == "מחק") { Text("מחק הכל", color = C.danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ביטול") } },
    )
}

// ------------------------------------------------------------------ import
@Composable
fun ImportScreen(act: MainActivity, startKind: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var kind by remember { mutableStateOf(startKind) }
    var fileUri by remember { mutableStateOf<Uri?>(null) }
    var fileBytes by remember { mutableStateOf<ByteArray?>(null) }
    var askPw by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<Entry>?>(null) }
    var dups by remember { mutableIntStateOf(0) }
    var done by remember { mutableIntStateOf(-1) }
    var err by remember { mutableStateOf<String?>(null) }
    var deleteFile by remember { mutableStateOf(true) }

    fun handleParsed(list: List<Entry>) {
        val (fresh, d) = Importers.dedupe(list, Session.entries.toList())
        found = fresh; dups = d
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        err = null; found = null; done = -1
        val bytes = try { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null }
        if (bytes == null) { err = "לא הצלחתי לקרוא את הקובץ"; return@rememberLauncherForActivityResult }
        fileUri = uri; fileBytes = bytes
        if (kind == "samsung" || kind == "backup") askPw = true
        else try { handleParsed(Importers.fromCsv(String(bytes, Charsets.UTF_8))) } catch (e: Exception) { err = e.message ?: "הקובץ לא תקין" }
    }

    BackHandler { onBack() }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("ייבוא סיסמאות", fontWeight = FontWeight.Bold) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "חזרה") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = C.bg, titleContentColor = C.text, navigationIconContentColor = C.text),
        )
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("google" to "גוגל", "samsung" to "Samsung", "csv" to "אחר", "backup" to "גיבוי").forEach { (k, t) ->
                    FilterChip(selected = kind == k, onClick = { kind = k; found = null; err = null; done = -1 }, label = { Text(t) })
                }
            }
            VSpace(12)
            CardBox {
                val steps = when (kind) {
                    "google" -> listOf(
                        "בטלפון: הגדרות ← Google ← מילוי אוטומטי ← מנהל הסיסמאות של Google",
                        "לוחצים על גלגל השיניים (הגדרות) ← \"ייצוא סיסמאות\"",
                        "מאשרים, ונשמר קובץ Google Passwords.csv בתיקיית ההורדות",
                        "כאן: \"בחירת קובץ\" ובוחרים אותו",
                    )
                    "samsung" -> listOf(
                        "פותחים את Samsung Pass (או Samsung Wallet ← Samsung Pass)",
                        "תפריט ⋮ ← הגדרות ← \"ייצוא נתונים\" / \"ייצוא סיסמאות\"",
                        "בוחרים סיסמה לקובץ – תצטרך אותה עוד רגע כאן",
                        "נשמר קובץ ‎.spass – בוחרים אותו כאן ומקלידים את הסיסמה שבחרת",
                    )
                    "csv" -> listOf(
                        "מייצאים מהמנהל הקיים (Bitwarden, LastPass, Firefox, Edge…) לקובץ CSV",
                        "הקובץ צריך עמודה בשם password, ורצוי גם url / username / name",
                        "בוחרים אותו כאן",
                    )
                    else -> listOf(
                        "בוחרים קובץ ‎.vault שיצרת בעבר מהכספת",
                        "מקלידים את הסיסמה הראשית שהייתה בזמן הגיבוי – או את קוד השחזור",
                        "רשומות שכבר קיימות לא ייכפלו",
                    )
                }
                steps.forEachIndexed { i, s ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        Text("${i + 1}.", color = C.accent, fontWeight = FontWeight.Bold); HSpace(8)
                        Text(s, color = C.text, fontSize = 14.sp)
                    }
                }
            }
            VSpace(14)
            Button(onClick = {
                Session.keepAlive = true
                pick.launch(arrayOf("*/*"))
            }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Default.FileOpen, null); HSpace(8); Text("בחירת קובץ")
            }
            if (err != null) { VSpace(10); Text(err!!, color = C.danger) }

            val f = found
            if (f != null && done < 0) {
                VSpace(16)
                CardBox {
                    Text("נמצאו ${f.size} רשומות חדשות", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (dups > 0) Text("$dups כבר קיימות בכספת ולא ייובאו שוב", color = C.muted)
                    val withTotp = f.count { it.totp.isNotEmpty() }
                    if (withTotp > 0) Text("כולל $withTotp קודי 2FA", color = C.accent)
                    VSpace(8)
                    f.take(6).forEach { e ->
                        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(e.displayTitle, 28); HSpace(8)
                            Text(e.displayTitle, color = C.text, modifier = Modifier.weight(1f))
                            Text(e.username, color = C.muted, fontSize = 12.sp, style = LtrStyle)
                        }
                    }
                    if (f.size > 6) Text("ועוד ${f.size - 6}…", color = C.muted)
                    if (kind != "backup") Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(deleteFile, { deleteFile = it })
                        Text("למחוק את קובץ הייצוא אחרי הייבוא", color = C.text, fontSize = 14.sp)
                    }
                    VSpace(8)
                    Button(onClick = {
                        Session.addAll(f); done = f.size
                        fileBytes?.fill(0); fileBytes = null
                        if (kind != "backup" && deleteFile) {
                            val ok = try { fileUri?.let { DocumentsContract.deleteDocument(ctx.contentResolver, it) } == true } catch (_: Exception) { false }
                            if (!ok) err = "לא הצלחתי למחוק את הקובץ אוטומטית – מחק אותו ידנית מתיקיית ההורדות, כי הוא לא מוצפן!"
                        }
                    }, enabled = f.isNotEmpty(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Text(if (f.isEmpty()) "אין מה לייבא" else "ייבוא ${f.size} רשומות")
                    }
                }
            }
            if (done >= 0) {
                VSpace(16)
                CardBox {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null, tint = C.good); HSpace(8)
                        Text("יובאו $done רשומות", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    if (kind == "google") Text("אחרי שבדקת שהכל הגיע, אפשר לכבות את שמירת הסיסמאות של גוגל, כדי שלא יהיו שני מקומות.", color = C.muted, fontSize = 13.sp)
                    if (kind == "samsung") Text("אחרי שבדקת שהכל הגיע, אפשר לכבות את Samsung Pass למילוי אוטומטי.", color = C.muted, fontSize = 13.sp)
                    VSpace(8)
                    Button(onClick = onBack, shape = RoundedCornerShape(12.dp)) { Text("לכספת") }
                }
            }
        }
    }

    if (askPw) PasswordPrompt(
        title = if (kind == "samsung") "סיסמת קובץ Samsung Pass" else "פתיחת הגיבוי",
        text = if (kind == "samsung") "הסיסמה שבחרת כשייצאת מ-Samsung Pass" else "הסיסמה הראשית שהייתה בזמן יצירת הגיבוי, או קוד השחזור",
        onDismiss = { askPw = false },
        check = { pw ->
            try {
                val bytes = fileBytes ?: return@PasswordPrompt "הקובץ לא נטען"
                val list = if (kind == "samsung") Importers.fromSpass(String(bytes, Charsets.UTF_8), pw)
                else Vault.readBackup(bytes, pw.toCharArray())
                handleParsed(list)
                null
            } catch (e: Exception) { e.message ?: "הפענוח נכשל" }
        },
    ) { askPw = false }
}
