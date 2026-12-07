package com.netrovert.pocket

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.isSystemInDarkTheme

enum class ThemeChoice(val id: String, val label: String) {
    System("system", "System"), Light("light", "Light"), Dark("dark", "Dark");
    companion object {
        fun from(s: String?) = entries.find { it.id == s } ?: System
    }
    fun isDark(systemDark: Boolean) = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }
}

fun applySavedTheme(ctx: android.content.Context) {
    val id = ctx.getSharedPreferences("pocket", android.content.Context.MODE_PRIVATE).getString("theme", "system")
    AppCompatDelegate.setDefaultNightMode(
        when (ThemeChoice.from(id)) {
            ThemeChoice.System -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            ThemeChoice.Light -> AppCompatDelegate.MODE_NIGHT_NO
            ThemeChoice.Dark -> AppCompatDelegate.MODE_NIGHT_YES
        }
    )
}

data class Palette(
    val isDark: Boolean,
    val bg: Color, val card: Color, val card2: Color, val line: Color,
    val text: Color, val muted: Color, val orange: Color, val green: Color, val red: Color,
) {
    fun pnl(x: Double?) = when { x == null -> muted; x > 0.0001 -> green; x < -0.0001 -> red; else -> muted }
}

val DarkPalette = Palette(
    isDark = true,
    bg = Color(0xFF0D0E11), card = Color(0xFF16181D), card2 = Color(0xFF1E2128), line = Color(0xFF262A32),
    text = Color(0xFFF2F2F3), muted = Color(0xFF8B8F98), orange = Color(0xFFE47223),
    green = Color(0xFF3DDC97), red = Color(0xFFFF6B6B),
)

/** Darker orange, green and red than the dark theme, so small text keeps a 4.5:1 contrast on white cards. */
val LightPalette = Palette(
    isDark = false,
    bg = Color(0xFFF3F4F6), card = Color(0xFFFFFFFF), card2 = Color(0xFFE6E8ED), line = Color(0xFFD5D8DE),
    text = Color(0xFF14161A), muted = Color(0xFF5A5F69), orange = Color(0xFFB84F0C),
    green = Color(0xFF0A7A52), red = Color(0xFFC43333),
)

val LocalC = staticCompositionLocalOf { DarkPalette }

class ThemeCtrl(val choice: ThemeChoice, val isDark: Boolean, val setChoice: (ThemeChoice) -> Unit) {
    fun toggle() = setChoice(if (isDark) ThemeChoice.Light else ThemeChoice.Dark)
}
val LocalTheme = staticCompositionLocalOf { ThemeCtrl(ThemeChoice.System, true) {} }

/** Theme-aware colors. Every read must happen from a composable (or a default is supplied). */
object C {
    val bg: Color @Composable get() = LocalC.current.bg
    val card: Color @Composable get() = LocalC.current.card
    val card2: Color @Composable get() = LocalC.current.card2
    val line: Color @Composable get() = LocalC.current.line
    val text: Color @Composable get() = LocalC.current.text
    val muted: Color @Composable get() = LocalC.current.muted
    val orange: Color @Composable get() = LocalC.current.orange
    val green: Color @Composable get() = LocalC.current.green
    val red: Color @Composable get() = LocalC.current.red
    val isDark: Boolean @Composable get() = LocalC.current.isDark
    @Composable fun pnl(x: Double?) = LocalC.current.pnl(x)
}

fun barStyle(dark: Boolean) = if (dark) {
    SystemBarStyle.dark(0xFF0D0E11.toInt())
} else {
    SystemBarStyle.light(0xFFF3F4F6.toInt(), 0xFF0D0E11.toInt())
}

@Composable
fun PocketTheme(choice: ThemeChoice, onChoice: (ThemeChoice) -> Unit, content: @Composable () -> Unit) {
    val dark = choice.isDark(isSystemInDarkTheme())
    val pal = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) darkColorScheme(
        primary = pal.orange, onPrimary = Color.White, background = pal.bg, surface = pal.card,
        onBackground = pal.text, onSurface = pal.text, surfaceVariant = pal.card2, onSurfaceVariant = pal.muted,
        outline = pal.line, secondaryContainer = pal.card2, onSecondaryContainer = pal.text,
        surfaceContainer = pal.card, surfaceContainerHigh = pal.card, surfaceContainerLow = pal.card,
        surfaceContainerLowest = pal.bg, surfaceContainerHighest = pal.card2,
        inverseSurface = Color(0xFFF3F4F6), inverseOnSurface = Color(0xFF14161A),
    ) else lightColorScheme(
        primary = pal.orange, onPrimary = Color.White, background = pal.bg, surface = pal.card,
        onBackground = pal.text, onSurface = pal.text, surfaceVariant = pal.card2, onSurfaceVariant = pal.muted,
        outline = pal.line, secondaryContainer = pal.card2, onSecondaryContainer = pal.text,
        surfaceContainer = pal.card, surfaceContainerHigh = pal.card, surfaceContainerLow = pal.card,
        surfaceContainerLowest = pal.bg, surfaceContainerHighest = pal.card2,
        inverseSurface = Color(0xFF16181D), inverseOnSurface = Color(0xFFF2F2F3),
    )
    CompositionLocalProvider(LocalC provides pal, LocalTheme provides ThemeCtrl(choice, dark, onChoice)) {
        MaterialTheme(colorScheme = scheme) {
            val view = LocalView.current
            SideEffect {
                val act = view.context as? ComponentActivity ?: return@SideEffect
                val style = barStyle(dark)
                act.enableEdgeToEdge(style, style)
            }
            content()
        }
    }
}

@Composable
fun TopBar(right: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo_mark), contentDescription = "Netro Signal", modifier = Modifier.size(width = 30.dp, height = 22.dp))
        Spacer(Modifier.width(10.dp))
        Text("Netro Pocket", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Spacer(Modifier.weight(1f))
        ThemeToggle()
        Spacer(Modifier.width(8.dp))
        right()
    }
}

/**
 * Labeled theme control. Never a bare icon: shows "☀️ Light" in dark mode (tap to switch)
 * or "🌙 Dark" in light mode. Same control is used on every main screen's top bar.
 */
@Composable
fun ThemeToggle() {
    val t = LocalTheme.current
    val label = if (t.isDark) "☀️  Light" else "🌙  Dark"
    val desc = if (t.isDark) "Switch to light mode" else "Switch to dark mode"
    Row(
        Modifier
            .semantics { contentDescription = desc; role = Role.Button }
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(50))
            .background(C.card)
            .border(1.dp, C.line, RoundedCornerShape(50))
            .clickable { t.toggle() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = C.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Pill(text: String, color: Color? = null) {
    val c = color ?: C.muted
    Text(text, color = c, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.12f)).padding(horizontal = 9.dp, vertical = 3.dp))
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.card).padding(16.dp), content = content)
}

@Composable
fun SectionTitle(t: String) = Text(t, color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 8.dp))

/** Soft pulsing placeholder. Same size as the real thing so nothing jumps when data lands. */
@Composable
fun Skel(w: Dp? = null, h: Dp, modifier: Modifier = Modifier, radius: Dp = 10.dp) {
    val t = rememberInfiniteTransition(label = "sk")
    val a by t.animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a")
    Box((if (w != null) modifier.width(w) else modifier.fillMaxWidth()).height(h).graphicsLayer { alpha = a }.clip(RoundedCornerShape(radius)).background(C.card2))
}

@Composable
fun Notice(title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    Card {
        Text(title, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        Text(body, color = C.muted, fontSize = 14.sp, lineHeight = 20.sp)
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            FilledTonalButton(onClick = onAction, shape = RoundedCornerShape(12.dp)) { Text(action) }
        }
    }
}

fun shortAddr(a: String?) = if (a == null || a.length < 10) a ?: "" else a.take(4) + "…" + a.takeLast(4)

fun ago(ts: Long): String {
    if (ts <= 0) return ""
    val s = (System.currentTimeMillis() / 1000 - ts).coerceAtLeast(0)
    return when { s < 60 -> "just now"; s < 3600 -> "${s / 60} min ago"; s < 86400 -> "${s / 3600} h ago"; else -> "${s / 86400} d ago" }
}
