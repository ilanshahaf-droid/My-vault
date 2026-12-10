@file:OptIn(ExperimentalMaterial3Api::class)

package com.ilan.vault

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay

sealed class Route {
    data object Tabs : Route()
    data class Detail(val id: String) : Route()
    data class Edit(val id: String?, val prefill: Entry? = null) : Route()
    data class Import(val kind: String) : Route()
}

@Composable
fun MainScreen(act: MainActivity, onWiped: () -> Unit) {
    var route by remember { mutableStateOf<Route>(Route.Tabs) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(act.prefill) {
        act.prefill?.let { route = Route.Edit(null, it); act.prefill = null }
    }
    BackHandler(enabled = route != Route.Tabs) { route = Route.Tabs }
    if (Session.mustSetPassword) NewPasswordDialog()
    ReplaceDoneHost()

    when (val r = route) {
        is Route.Detail -> DetailScreen(r.id, onBack = { route = Route.Tabs }, onEdit = { route = Route.Edit(r.id) })
        is Route.Edit -> EditScreen(act, r.id, r.prefill,
            onDone = { id -> route = if (id != null) Route.Detail(id) else Route.Tabs })
        is Route.Import -> ImportScreen(act, r.kind, onBack = { route = Route.Tabs })
        Route.Tabs -> {
            val tabs = listOf<Pair<String, ImageVector>>(
                "כספת" to Icons.Default.Key, "קודים" to Icons.Default.Timer, "מחולל" to Icons.Default.Casino,
                "בדיקה" to Icons.Default.HealthAndSafety, "הגדרות" to Icons.Default.Settings,
            )
            Scaffold(
                containerColor = C.bg,
                topBar = {
                    TopAppBar(
                        title = { Text(if (tab == 0) "הכספת שלי" else tabs[tab].first, fontWeight = FontWeight.Bold) },
                        actions = {
                            IconButton(onClick = { Session.lock() }) { Icon(Icons.Default.Lock, "נעל", tint = C.muted) }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = C.bg, titleContentColor = C.text),
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = C.surface) {
                        tabs.forEachIndexed { i, (label, icon) ->
                            NavigationBarItem(
                                selected = tab == i, onClick = { tab = i },
                                icon = { Icon(icon, label) }, label = { Text(label, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = C.accent, selectedTextColor = C.accent,
                                    indicatorColor = C.accent.copy(alpha = 0.15f),
                                    unselectedIconColor = C.muted, unselectedTextColor = C.muted,
                                ),
                            )
                        }
                    }
                },
                floatingActionButton = {
                    if (tab == 0) FloatingActionButton(onClick = { route = Route.Edit(null) }, containerColor = C.accent) {
                        Icon(Icons.Default.Add, "הוסף", tint = C.bg)
                    }
                },
            ) { pad ->
                Box(Modifier.padding(pad)) {
                    when (tab) {
                        0 -> VaultList(
                            onOpen = { route = Route.Detail(it) },
                            onImport = { route = Route.Import("google") },
                            onBackup = { tab = 4 },
                        )
                        1 -> CodesTab(act, onOpen = { route = Route.Detail(it) }, onNew = { e -> route = Route.Edit(null, e) })
                        2 -> GeneratorTab()
                        3 -> HealthTab(onOpen = { route = Route.Detail(it) })
                        else -> SettingsTab(act, onImport = { route = Route.Import(it) }, onWiped = onWiped)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ list
@Composable
fun VaultList(onOpen: (String) -> Unit, onImport: () -> Unit, onBackup: () -> Unit) {
    val ctx = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    var favOnly by rememberSaveable { mutableStateOf(false) }
    val all = Session.entries
    val list = all.filter { e ->
        (!favOnly || e.favorite) && (q.isBlank() || listOf(e.title, e.username, e.url, e.packageName, e.notes)
            .any { it.contains(q.trim(), ignoreCase = true) })
    }.sortedWith(compareByDescending<Entry> { it.favorite }.thenBy { it.displayTitle.lowercase() })

    if (all.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Default.Password, null, tint = C.accent, modifier = Modifier.size(64.dp))
            VSpace(12)
            Text("הכספת ריקה", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            VSpace(6)
            Text("אפשר להוסיף סיסמאות אחת-אחת, או לייבא בבת אחת מגוגל או מ-Samsung Pass", color = C.muted)
            VSpace(20)
            Button(onClick = onImport, shape = RoundedCornerShape(12.dp)) { Text("ייבוא סיסמאות") }
        }
        return
    }

    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
        item {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, placeholder = { Text("חיפוש…") }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null, tint = C.muted) },
                trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Default.Close, null) } },
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !favOnly, onClick = { favOnly = false }, label = { Text("הכל · ${all.size}") })
                FilterChip(selected = favOnly, onClick = { favOnly = true }, label = { Text("מועדפים") },
                    leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(16.dp)) })
            }
            val since = System.currentTimeMillis() - Prefs.lastBackup
            val noRecovery = remember { !Vault.hasRecovery() }
            if (noRecovery) {
                Surface(color = C.danger.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable { onBackup() }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, null, tint = C.danger); HSpace(10)
                        Text("אין קוד שחזור. אם תשכח את הסיסמה הראשית – הכול יאבד. לחץ ליצירה בהגדרות.", color = C.text, fontSize = 13.sp)
                    }
                }
            } else if (since > 14L * 86_400_000) {
                Surface(color = C.warn.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable { onBackup() }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, null, tint = C.warn); HSpace(10)
                        Text(if (Prefs.lastBackup == 0L) "עדיין לא עשית גיבוי מוצפן. אם הטלפון יאבד – הסיסמאות יאבדו איתו."
                        else "הגיבוי האחרון היה ${daysAgo(Prefs.lastBackup)}. כדאי לגבות שוב.", color = C.text, fontSize = 13.sp)
                    }
                }
            }
        }
        items(list, key = { it.id }) { e ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(e.id) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(e.displayTitle)
                HSpace(12)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(e.displayTitle, color = C.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (e.favorite) { HSpace(4); Icon(Icons.Default.Star, null, tint = C.warn, modifier = Modifier.size(14.dp)) }
                        if (e.totp.isNotEmpty()) { HSpace(4); Icon(Icons.Default.Timer, null, tint = C.accent, modifier = Modifier.size(14.dp)) }
                    }
                    if (e.username.isNotEmpty())
                        Text(e.username, color = C.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = LtrStyle)
                }
                if (e.password.isNotEmpty()) IconButton(onClick = { Clip.copy(ctx, "סיסמה", e.password) }) {
                    Icon(Icons.Default.ContentCopy, "העתק סיסמה", tint = C.muted)
                }
            }
            HorizontalDivider(color = C.line.copy(alpha = 0.5f))
        }
        if (list.isEmpty()) item { Text("לא נמצאו תוצאות", color = C.muted, modifier = Modifier.padding(24.dp)) }
    }
}

// ------------------------------------------------------------------ detail
@Composable
private fun BackBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "חזרה") } },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = C.bg, titleContentColor = C.text,
            navigationIconContentColor = C.text, actionIconContentColor = C.muted),
    )
}

@Composable
private fun FieldRow(label: String, value: String, secret: Boolean = false, mono: Boolean = false, extra: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    var show by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, color = C.muted, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (secret && !show) Text("••••••••••••", color = C.text, fontSize = 18.sp, style = LtrStyle)
                else if (secret) Text(coloredPassword(value), fontSize = 17.sp, style = MonoStyle)
                else Text(value, color = C.text, fontSize = 16.sp, style = if (mono) MonoStyle else LtrStyle)
            }
            if (secret) IconButton(onClick = { show = !show }) {
                Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, "הצג", tint = C.muted)
            }
            extra()
            IconButton(onClick = { Clip.copy(ctx, label, value, sensitive = secret) }) {
                Icon(Icons.Default.ContentCopy, "העתק", tint = C.accent)
            }
        }
    }
}

@Composable
fun DetailScreen(id: String, onBack: () -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    val e = Session.get(id)
    if (e == null) { LaunchedEffect(Unit) { onBack() }; return }
    var confirmDelete by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        BackBar(e.displayTitle, onBack) {
            IconButton(onClick = { Session.upsert(e.copy(favorite = !e.favorite, updated = System.currentTimeMillis())) }) {
                Icon(if (e.favorite) Icons.Default.Star else Icons.Default.StarBorder, "מועדף", tint = if (e.favorite) C.warn else C.muted)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "עריכה") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "מחיקה") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(e.displayTitle, 56); HSpace(14)
                Column {
                    Text(e.displayTitle, color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    val h = Domains.hostOf(e.url)
                    if (h.isNotEmpty()) Text(h, color = C.muted, style = LtrStyle)
                }
            }
            VSpace(16)
            CardBox {
                if (e.username.isNotEmpty()) FieldRow("שם משתמש", e.username)
                if (e.password.isNotEmpty()) {
                    FieldRow("סיסמה", e.password, secret = true)
                    StrengthBar(e.password)
                    if (needsReplace(e)) ReplacePasswordButton(e, big = true)
                }
                if (e.username.isEmpty() && e.password.isEmpty()) Text("אין שם משתמש או סיסמה", color = C.muted)
            }
            if (e.totp.isNotEmpty()) { VSpace(12); CardBox { TotpRow(e, big = true) } }
            if (e.url.isNotEmpty() || e.packageName.isNotEmpty()) {
                VSpace(12)
                CardBox {
                    if (e.url.isNotEmpty()) FieldRow("אתר", e.url) {
                        IconButton(onClick = {
                            val u = if (e.url.contains("://")) e.url else "https://${e.url}"
                            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) {}
                        }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "פתח", tint = C.muted) }
                    }
                    if (e.packageName.isNotEmpty()) FieldRow("אפליקציה (למילוי אוטומטי)", e.packageName, mono = true)
                }
            }
            if (e.notes.isNotEmpty()) {
                VSpace(12)
                CardBox {
                    Text("הערות", color = C.muted, fontSize = 12.sp)
                    Text(e.notes, color = C.text)
                }
            }
            if (e.history.isNotEmpty()) {
                VSpace(12)
                CardBox {
                    Row(Modifier.fillMaxWidth().clickable { showHistory = !showHistory }) {
                        Text("סיסמאות קודמות (${e.history.size})", color = C.text, modifier = Modifier.weight(1f))
                        Text(if (showHistory) "הסתר" else "הצג", color = C.accent)
                    }
                    if (showHistory) e.history.forEach { h -> FieldRow("עד ${fmtDate(h.changed)}", h.password, secret = true) }
                }
            }
            VSpace(16)
            Text("נוצר ${fmtDate(e.created)} · עודכן ${fmtDate(e.updated)}", color = C.muted, fontSize = 12.sp)
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("למחוק את \"${e.displayTitle}\"?") },
        text = { Text("אי אפשר לבטל את המחיקה.") },
        confirmButton = { TextButton(onClick = { Session.delete(e.id); confirmDelete = false; onBack() }) { Text("מחק", color = C.danger) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("ביטול") } },
    )
}

@Composable
fun TotpRow(e: Entry, big: Boolean = false, onClick: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val p = remember(e.totp) { Totp.parse(e.totp) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    if (p == null) { Text("קוד 2FA לא תקין", color = C.danger); return }
    val code = Totp.code(p, now)
    val left = Totp.secondsLeft(p, now)
    val shown = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code
    Row(
        Modifier.fillMaxWidth().clickable { if (onClick != null) onClick() else Clip.copy(ctx, "קוד", code) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (big) "קוד אימות (2FA)" else e.displayTitle, color = if (big) C.muted else C.text,
                fontSize = if (big) 12.sp else 15.sp, fontWeight = if (big) FontWeight.Normal else FontWeight.SemiBold)
            if (!big && e.username.isNotEmpty()) Text(e.username, color = C.muted, fontSize = 12.sp, style = LtrStyle)
            Text(shown, color = if (left <= 5) C.danger else C.accent, fontSize = if (big) 30.sp else 26.sp,
                fontWeight = FontWeight.Bold, style = MonoStyle, letterSpacing = 2.sp)
        }
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { left / p.period.toFloat() }, modifier = Modifier.size(36.dp),
                color = if (left <= 5) C.danger else C.accent, trackColor = C.line, strokeWidth = 3.dp,
            )
            Text("$left", color = C.text, fontSize = 12.sp)
        }
        IconButton(onClick = { Clip.copy(ctx, "קוד", code) }) { Icon(Icons.Default.ContentCopy, "העתק", tint = C.accent) }
    }
}

// ------------------------------------------------------------------ edit
@Composable
fun EditScreen(act: MainActivity, id: String?, prefill: Entry?, onDone: (String?) -> Unit) {
    val orig = remember { (id?.let { Session.get(it) }) ?: prefill ?: Entry() }
    val isNew = id == null
    var title by remember { mutableStateOf(orig.title) }
    var user by remember { mutableStateOf(orig.username) }
    var pass by remember { mutableStateOf(orig.password) }
    var url by remember { mutableStateOf(orig.url) }
    var pkg by remember { mutableStateOf(orig.packageName) }
    var notes by remember { mutableStateOf(orig.notes) }
    var totp by remember { mutableStateOf(orig.totp) }
    var err by remember { mutableStateOf<String?>(null) }

    val scan = rememberLauncherForActivityResult(ScanContract()) { res ->
        val c = res.contents
        if (c != null) {
            if (Totp.parse(c) != null) {
                totp = c
                Totp.parse(c)?.let { p -> if (title.isBlank()) title = p.issuer; if (user.isBlank()) user = p.account }
            } else err = "הברקוד שנסרק אינו קוד 2FA"
        }
    }

    BackHandler { onDone(if (isNew) null else id) }

    fun save() {
        if (title.isBlank() && url.isBlank() && user.isBlank()) { err = "צריך לפחות שם, אתר או שם משתמש"; return }
        if (totp.isNotBlank() && Totp.parse(totp) == null) { err = "קוד ה-2FA לא תקין (צריך מפתח Base32 או קישור otpauth)"; return }
        val now = System.currentTimeMillis()
        val hist = if (!isNew && orig.password.isNotEmpty() && orig.password != pass)
            (listOf(PwHistory(orig.password, now)) + orig.history).take(10) else orig.history
        val e = orig.copy(
            title = title.trim(), username = user.trim(), password = pass, url = url.trim(), packageName = pkg.trim(),
            notes = notes, totp = totp.trim(), updated = now, history = hist,
            created = if (isNew) now else orig.created,
        )
        Session.upsert(e)
        onDone(e.id)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar(if (isNew) "רשומה חדשה" else "עריכה", onBack = { onDone(if (isNew) null else id) }) {
            TextButton(onClick = { save() }) { Text("שמור", color = C.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (err != null) Text(err!!, color = C.danger)
            OutlinedTextField(title, { title = it }, label = { Text("שם (למשל: בנק הפועלים)") }, singleLine = true,
                colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(user, { user = it }, label = { Text("שם משתמש / אימייל") }, singleLine = true,
                textStyle = LtrStyle.copy(color = C.text), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            PwField(pass, { pass = it }, "סיסמה", trailing = {
                IconButton(onClick = { pass = PwTools.generate(20, true, true, true, true, true) }) {
                    Icon(Icons.Default.Casino, "צור סיסמה", tint = C.accent)
                }
            })
            StrengthBar(pass)
            OutlinedTextField(url, { url = it }, label = { Text("כתובת אתר") }, singleLine = true,
                textStyle = LtrStyle.copy(color = C.text), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(totp, { totp = it }, label = { Text("מפתח 2FA (לא חובה)") }, singleLine = true,
                textStyle = MonoStyle.copy(color = C.text),
                trailingIcon = {
                    IconButton(onClick = {
                        Session.keepAlive = true
                        scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("סרוק את קוד ה-QR של האימות הדו-שלבי").setBeepEnabled(false).setOrientationLocked(false))
                    }) { Icon(Icons.Default.QrCodeScanner, "סרוק", tint = C.accent) }
                },
                colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pkg, { pkg = it }, label = { Text("שם חבילת האפליקציה (למילוי אוטומטי, לא חובה)") }, singleLine = true,
                textStyle = MonoStyle.copy(color = C.text, fontSize = 13.sp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, label = { Text("הערות") }, minLines = 3,
                colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("שמירה", fontSize = 16.sp) }
            if (!isNew) OutlinedButton(onClick = { onDone(id) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("ביטול") }
            VSpace(40)
        }
    }
}

// ------------------------------------------------------------------ 2FA tab
@Composable
fun CodesTab(act: MainActivity, onOpen: (String) -> Unit, onNew: (Entry) -> Unit) {
    val list = Session.entries.filter { it.totp.isNotEmpty() }.sortedBy { it.displayTitle.lowercase() }
    var err by remember { mutableStateOf<String?>(null) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { res ->
        val c = res.contents ?: return@rememberLauncherForActivityResult
        val p = Totp.parse(c)
        if (p == null) err = "הברקוד שנסרק אינו קוד 2FA"
        else onNew(Entry(title = p.issuer, username = p.account, totp = c))
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(
                onClick = {
                    Session.keepAlive = true
                    scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt("סרוק את קוד ה-QR מהאתר").setBeepEnabled(false).setOrientationLocked(false))
                },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            ) { Icon(Icons.Default.QrCodeScanner, null); HSpace(8); Text("סריקת קוד QR חדש") }
            if (err != null) Text(err!!, color = C.danger, modifier = Modifier.padding(top = 6.dp))
            if (list.isEmpty()) Text(
                "אין עדיין קודי אימות. באתר שמפעילים בו אימות דו-שלבי בוחרים \"אפליקציית אימות\", וסורקים כאן את קוד ה-QR. אפשר גם להוסיף מפתח לרשומה קיימת דרך העריכה שלה.",
                color = C.muted, modifier = Modifier.padding(top = 16.dp))
        }
        items(list, key = { it.id }) { e ->
            Surface(color = C.card, shape = RoundedCornerShape(16.dp)) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) { TotpRow(e) }
            }
        }
    }
}
