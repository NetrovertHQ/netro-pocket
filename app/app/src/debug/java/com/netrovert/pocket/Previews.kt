package com.netrovert.pocket

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun Wrap(choice: ThemeChoice, content: @Composable () -> Unit) {
    PocketTheme(choice, {}) {
        Box(Modifier.fillMaxSize().background(C.bg), contentAlignment = Alignment.TopCenter) { content() }
    }
}

@Preview(name = "Welcome dark", showBackground = true, widthDp = 360, heightDp = 780, uiMode = 0x21)
@Composable fun PreviewWelcomeDark() = Wrap(ThemeChoice.Dark) { WelcomePreview() }

@Preview(name = "Welcome light", showBackground = true, widthDp = 360, heightDp = 780)
@Composable fun PreviewWelcomeLight() = Wrap(ThemeChoice.Light) { WelcomePreview() }

@Preview(name = "Home chrome dark", showBackground = true, widthDp = 360, heightDp = 780, uiMode = 0x21)
@Composable fun PreviewHomeDark() = Wrap(ThemeChoice.Dark) { HomePreview() }

@Preview(name = "Home chrome light", showBackground = true, widthDp = 360, heightDp = 780)
@Composable fun PreviewHomeLight() = Wrap(ThemeChoice.Light) { HomePreview() }

@Preview(name = "Settings dark", showBackground = true, widthDp = 360, heightDp = 520, uiMode = 0x21)
@Composable fun PreviewSettingsDark() = Wrap(ThemeChoice.Dark) { SettingsPreview() }

@Preview(name = "Settings light", showBackground = true, widthDp = 360, heightDp = 520)
@Composable fun PreviewSettingsLight() = Wrap(ThemeChoice.Light) { SettingsPreview() }

@Composable
private fun WelcomePreview() {
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f)); ThemeToggle()
        }
        Spacer(Modifier.weight(1f))
        Image(painterResource(R.drawable.logo_mark), null, Modifier.size(width = 110.dp, height = 80.dp))
        Spacer(Modifier.height(22.dp))
        Text("Netro Pocket", color = C.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("your wallet's trades, live in your pocket", color = C.text, fontSize = 17.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Text("connect your Solana wallet and see your real PnL, bags and best trades, priced live by CoinGecko.", color = C.muted, fontSize = 15.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
        Spacer(Modifier.height(30.dp))
        Card {
            listOf("real PnL and win rate from your swaps", "open bags priced live by CoinGecko", "a nudge when a bag makes a big move").forEach {
                Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(C.orange)); Spacer(Modifier.width(12.dp))
                    Text(it, color = C.text, fontSize = 15.sp)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(14.dp)).background(C.orange), contentAlignment = Alignment.Center) {
            Text("Connect wallet", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text("read-only. one signature to sign in, free, moves no funds.", color = C.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HomePreview() {
    Column(Modifier.fillMaxSize()) {
        TopBar { Pill("2net…x7Qe") }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Text("Total PnL · last 30 days", color = C.muted, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Text("+$2,760.75", color = C.green, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text("162 swaps · $184.2K volume", color = C.muted, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Row {
                    Column(Modifier.weight(1f)) { Text("Realized", color = C.muted, fontSize = 12.sp); Text("+$2,760.75", color = C.green, fontWeight = FontWeight.SemiBold) }
                    Column(Modifier.weight(1f)) { Text("Unrealized", color = C.muted, fontSize = 12.sp); Text("$0.00", color = C.muted, fontWeight = FontWeight.SemiBold) }
                    Column(Modifier.weight(1f)) { Text("Updated", color = C.muted, fontSize = 12.sp); Text("just now", color = C.text, fontWeight = FontWeight.SemiBold) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("Win rate", "45%", "10 of 22 closed", Modifier.weight(1f))
                Tile("Open bags", "0", "$0.00", Modifier.weight(1f))
            }
            Card {
                Text("Realized PnL", color = C.muted, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Spark(listOf(0.0, 120.0, 80.0, 400.0, 260.0, 900.0, 2760.0), Modifier.fillMaxWidth().height(110.dp))
            }
            Skel(h = 72.dp, radius = 16.dp)
        }
    }
}

@Composable
private fun SettingsPreview() {
    Column(Modifier.fillMaxSize()) {
        TopBar { Pill("2net…x7Qe") }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle("Appearance")
            Card {
                Text("Theme", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(Modifier.height(4.dp))
                Text("Follows your phone, or stays light or dark.", color = C.muted, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                val opts = listOf(ThemeChoice.System, ThemeChoice.Light, ThemeChoice.Dark)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    opts.forEachIndexed { i, c ->
                        SegmentedButton(selected = c == ThemeChoice.System,
                            onClick = {}, shape = SegmentedButtonDefaults.itemShape(i, 3),
                            colors = SegmentedButtonDefaults.colors(activeContainerColor = C.orange.copy(alpha = 0.18f), activeContentColor = C.orange, inactiveContentColor = C.text)
                        ) { Text(c.label) }
                    }
                }
            }
        }
    }
}
