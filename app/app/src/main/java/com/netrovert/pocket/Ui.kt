package com.netrovert.pocket

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val bg = Color(0xFF0D0E11); val card = Color(0xFF16181D); val card2 = Color(0xFF1E2128); val line = Color(0xFF262A32)
    val text = Color(0xFFF2F2F3); val muted = Color(0xFF8B8F98); val orange = Color(0xFFE47223)
    val green = Color(0xFF3DDC97); val red = Color(0xFFFF6B6B)
    fun pnl(x: Double?) = when { x == null -> muted; x > 0.0001 -> green; x < -0.0001 -> red; else -> muted }
}

@Composable
fun PocketTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = C.orange, onPrimary = Color.White, background = C.bg, surface = C.card,
        onBackground = C.text, onSurface = C.text, surfaceVariant = C.card2, onSurfaceVariant = C.muted, outline = C.line,
        secondaryContainer = C.card2, onSecondaryContainer = C.text, surfaceContainer = C.card), content = content)
}

@Composable
fun TopBar(right: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo_mark), contentDescription = "Netro Signal", modifier = Modifier.size(width = 30.dp, height = 22.dp))
        Spacer(Modifier.width(10.dp))
        Text("Netro Pocket", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Spacer(Modifier.weight(1f))
        right()
    }
}

@Composable
fun Pill(text: String, color: Color = C.muted) {
    Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).padding(horizontal = 9.dp, vertical = 3.dp))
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
