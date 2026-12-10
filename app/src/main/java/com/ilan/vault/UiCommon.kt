@file:OptIn(ExperimentalMaterial3Api::class)

package com.ilan.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val bg = Color(0xFF0E1726)
    val surface = Color(0xFF16233A)
    val card = Color(0xFF1C2C47)
    val line = Color(0xFF2A3C5C)
    val accent = Color(0xFF2BB3A3)
    val text = Color(0xFFE8EEF7)
    val muted = Color(0xFF8FA3BF)
    val danger = Color(0xFFE5484D)
    val warn = Color(0xFFF5A524)
    val good = Color(0xFF30A46C)
    val digit = Color(0xFF6CB6FF)
    val symbol = Color(0xFFF5A524)
    val strength = listOf(danger, Color(0xFFF06A3C), warn, Color(0xFF7CC46A), good)
}

val LtrStyle = TextStyle(textDirection = TextDirection.Ltr)
val MonoStyle = TextStyle(textDirection = TextDirection.Ltr, fontFamily = FontFamily.Monospace)

@Composable
fun VaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent, onPrimary = Color.White, background = C.bg, onBackground = C.text,
            surface = C.surface, onSurface = C.text, surfaceVariant = C.card, onSurfaceVariant = C.muted,
            error = C.danger, outline = C.line, secondaryContainer = Color(0xFF17463F), onSecondaryContainer = C.text,
            surfaceContainer = C.surface, surfaceContainerHigh = C.card, surfaceContainerHighest = C.card,
        ),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(color = C.bg, modifier = Modifier.fillMaxSize()) { content() }
        }
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = C.accent, unfocusedBorderColor = C.line, focusedLabelColor = C.accent,
    unfocusedLabelColor = C.muted, cursorColor = C.accent,
)

@Composable
fun PwField(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null, onDone: (() -> Unit)? = null,
) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        textStyle = MonoStyle.copy(color = C.text, fontSize = 16.sp),
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = {
            Row {
                trailing?.invoke()
                IconButton(onClick = { show = !show }) {
                    Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, "הצג", tint = C.muted)
                }
            }
        },
        colors = fieldColors(), modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun StrengthBar(pw: String, modifier: Modifier = Modifier) {
    if (pw.isEmpty()) return
    val s = PwTools.score(pw)
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            for (i in 0..4) Box(
                Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp))
                    .background(if (i <= s) C.strength[s] else C.line),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text("חוזק: ${PwTools.labels[s]} · ${PwTools.bits(pw).toInt()} ביט", color = C.strength[s], fontSize = 12.sp)
    }
}

fun coloredPassword(pw: String): AnnotatedString = buildAnnotatedString {
    for (c in pw) {
        val col = when {
            c.isDigit() -> C.digit
            !c.isLetterOrDigit() -> C.symbol
            else -> C.text
        }
        withStyle(SpanStyle(color = col)) { append(c) }
    }
}

private val avatarColors = listOf(
    Color(0xFF2BB3A3), Color(0xFF6E8BFF), Color(0xFFE5484D), Color(0xFFF5A524),
    Color(0xFFB06EFF), Color(0xFF30A46C), Color(0xFFFF7AB6), Color(0xFF4CC3FF),
)

@Composable
fun Avatar(name: String, size: Int = 40) {
    val letter = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val col = avatarColors[(name.lowercase().hashCode() and 0x7fffffff) % avatarColors.size]
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size / 3.5).dp)).background(col.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) { Text(letter, color = col, fontWeight = FontWeight.Bold, fontSize = (size / 2.3).sp) }
}

@Composable
fun SectionTitle(t: String) {
    Text(t, color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
fun CardBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(color = C.card, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))

@Composable
fun HSpace(w: Int) = Spacer(Modifier.width(w.dp))

@Composable
fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))

fun daysAgo(t: Long): String {
    if (t <= 0) return "אף פעם"
    val d = ((System.currentTimeMillis() - t) / 86_400_000L).toInt()
    return when (d) { 0 -> "היום"; 1 -> "אתמול"; else -> "לפני $d ימים" }
}

fun fmtDate(t: Long): String =
    java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.getDefault()).format(java.util.Date(t))
