package com.netrovert.pocket

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import com.solanamobile.seekerconnect.compose.SeekerConnectButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val BOT_LINK = "https://t.me/netrosignal_bot?start=pocket"
const val CG_LINK = "https://www.coingecko.com/en/api?utm_source=netropocket&utm_medium=referral"

fun versionName(ctx: android.content.Context): String = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

fun open(ctx: android.content.Context, url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

@Composable
fun PrimaryButton(text: String, busy: Boolean, onClick: () -> Unit) {
    Button(onClick = { if (!busy) onClick() }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = C.orange)) {
        Box(contentAlignment = Alignment.Center) {
            Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = if (busy) C.orange else androidx.compose.ui.graphics.Color.White)
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = androidx.compose.ui.graphics.Color.White, strokeWidth = 2.5.dp)
        }
    }
}

@Composable
fun ErrorLine(e: String?) {
    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
        if (e != null) Text(e, color = C.red, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp)
    }
}

// ---------------- Welcome ----------------
@Composable
fun WelcomeScreen(vm: AppViewModel, onConnect: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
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
        // Seeker Connect's own button from the template: tap, approve in the wallet, then sign once.
        SeekerConnectButton(onClick = onConnect, modifier = Modifier.fillMaxWidth(), enabled = !vm.busy)
        if (vm.busy) { Spacer(Modifier.height(10.dp)); LinearProgressIndicator(Modifier.fillMaxWidth(), color = C.orange) }
        Spacer(Modifier.height(10.dp))
        Text("read-only. connect, then one signature to sign in. free, moves no funds.", color = C.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        ErrorLine(vm.error)
        Spacer(Modifier.height(8.dp))
    }
}

// ---------------- Link ----------------
@Composable
fun LinkScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar { TextButton(onClick = { vm.closeLink() }) { Text("Back") } }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(12.dp))
            Text("Link Netro Signal", color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Optional. Adds your Netro Signal practice trades (fake money) as a second tab. One time only.", color = C.muted, fontSize = 15.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(22.dp))
            Card {
                Step("1", "Get your code", "Opens @netrosignal_bot. Tap Start and it sends you a code.")
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = { open(ctx, BOT_LINK) }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(12.dp)) {
                    Text("Open Telegram", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(18.dp))
                Step("2", "Copy it and come back", "Tap the code in Telegram to copy it. Pocket fills it in by itself.")
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = vm.linkCode, onValueChange = { vm.linkCode = it.trim(); vm.error = null }, singleLine = true,
                    placeholder = { Text("NP-…", color = C.muted) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { vm.link() }))
            }
            Spacer(Modifier.height(18.dp))
            PrimaryButton("Link", vm.busy) { vm.link() }
            ErrorLine(vm.error)
            Spacer(Modifier.height(4.dp))

        }
    }
}

@Composable
private fun Step(n: String, title: String, body: String) {
    Row {
        Box(Modifier.size(26.dp).clip(RoundedCornerShape(50)).background(C.orange.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(n, color = C.orange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(body, color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

// ---------------- Home ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel, askNotify: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val states = List(4) { rememberLazyListState() }
    Scaffold(containerColor = C.bg, topBar = { Box(Modifier.statusBarsPadding()) { TopBar { Pill(if (tab == 1) "PRACTICE" else shortAddr(vm.store.wallet), if (tab == 1) C.orange else C.muted) } } },
        bottomBar = {
            NavigationBar(containerColor = C.card, tonalElevation = 0.dp) {
                listOf("Wallet" to Icons.Filled.Home, "Practice" to Icons.AutoMirrored.Filled.List, "Market" to Icons.Filled.Star, "Settings" to Icons.Filled.Settings)
                    .forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, label) }, label = { Text(label, fontSize = 12.sp) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = C.orange, selectedTextColor = C.orange, indicatorColor = C.orange.copy(alpha = 0.14f),
                                unselectedIconColor = C.muted, unselectedTextColor = C.muted))
                    }
            }
        }) { pad ->
        PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.padding(pad).fillMaxSize()) {
            Crossfade(tab, label = "tab") { t ->
                LazyColumn(state = states[t], modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (t) {
                        0 -> walletTab(vm)
                        1 -> if (vm.linked) { overview(vm); bags(vm) } else linkCard(vm)
                        2 -> market(vm)
                        else -> settings(vm, askNotify)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.loadingOr(vm: AppViewModel, skeleton: LazyListScope.() -> Unit, body: LazyListScope.(Me) -> Unit) {
    val me = vm.me
    when {
        me != null -> body(me)
        vm.meError != null -> item { Notice("Couldn't load your record", vm.meError!!, "Try again") { vm.refresh() } }
        else -> skeleton()
    }
}

private fun LazyListScope.noAccount(me: Me) = item {
    val ctx = LocalContext.current
    Notice("No practice trades yet", me.empty.ifBlank { "Start practice trading in the bot and your record shows up here." }, "Open the bot") { open(ctx, "https://t.me/netrosignal_bot") }
}

fun LazyListScope.overview(vm: AppViewModel) = loadingOr(vm, skeleton = {
    item { Skel(h = 136.dp, radius = 18.dp) }
    item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Skel(h = 84.dp, modifier = Modifier.weight(1f), radius = 18.dp); Skel(h = 84.dp, modifier = Modifier.weight(1f), radius = 18.dp) } }
    item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Skel(h = 84.dp, modifier = Modifier.weight(1f), radius = 18.dp); Skel(h = 84.dp, modifier = Modifier.weight(1f), radius = 18.dp) } }
    item { Skel(h = 180.dp, radius = 18.dp) }
}) { me ->
    if (!me.hasAccount || me.tiles == null) { noAccount(me); return@loadingOr }
    val t = me.tiles
    item(key = "hero") {
        Card {
            Text(if (me.name.isNotBlank()) "Hi ${me.name}" else "Your practice account", color = C.muted, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Text(Fmt.money(t.cash + me.openValue), color = C.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("cash ${Fmt.money(t.cash)} + open bags ${Fmt.money(me.openValue)}", color = C.muted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            Row {
                Column(Modifier.weight(1f)) { Text("Closed PnL", color = C.muted, fontSize = 12.sp); Text(Fmt.money(t.plAll, true), color = C.pnl(t.plAll), fontWeight = FontWeight.SemiBold) }
                Column(Modifier.weight(1f)) { Text("Last 7 days", color = C.muted, fontSize = 12.sp); Text(Fmt.money(t.pl7d, true), color = C.pnl(t.pl7d), fontWeight = FontWeight.SemiBold) }
                Column(Modifier.weight(1f)) { Text("Updated", color = C.muted, fontSize = 12.sp); Text(ago(me.generated), color = C.text, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    item(key = "tiles1") { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile("Win rate", t.winRate?.let { "$it%" } ?: "–", "${t.wins} of ${t.closed} closed", Modifier.weight(1f))
        Tile("Open bags", "${t.openBags}", "PnL ${Fmt.money(me.openPnl, true)}", Modifier.weight(1f), C.pnl(me.openPnl))
    } }
    item(key = "tiles2") { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile("Buys this week", "${t.buys7d}", "practice buys", Modifier.weight(1f))
        Tile("Started with", Fmt.money(t.start), "fake money", Modifier.weight(1f))
    } }
    if (me.series.size >= 2) item(key = "chart") {
        Card {
            Text("Closed PnL, last 7 days", color = C.muted, fontSize = 13.sp); Spacer(Modifier.height(10.dp))
            Spark(me.series.map { it.second }, Modifier.fillMaxWidth().height(110.dp))
            Spacer(Modifier.height(6.dp))
            Row { me.series.forEach { Text(it.first, color = C.muted, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center) } }
        }
    }
    item(key = "alertsT") { SectionTitle("Which alerts work for you") }
    if (me.alerts.isEmpty()) item(key = "alerts0") { Notice("Not enough alert trades yet", "Buy a few tokens from Call Pumps, Launches or Dex Paid alerts and this fills in.") }
    else items(me.alerts, key = { "a" + it.label }) { a -> AlertCard(a) }
    if (me.best != null || me.worst != null) {
        item(key = "bwT") { SectionTitle("Best and worst trade") }
        item(key = "bw") { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            me.best?.let { Tile("Best · ${it.symbol}", Fmt.pct(it.pct, 0), Fmt.money(it.pl, true), Modifier.weight(1f), C.green) } ?: Spacer(Modifier.weight(1f))
            me.worst?.let { Tile("Worst · ${it.symbol}", Fmt.pct(it.pct, 0), Fmt.money(it.pl, true), Modifier.weight(1f), C.red) } ?: Spacer(Modifier.weight(1f))
        } }
    }
    if (me.tips.isNotEmpty()) {
        item(key = "tipsT") { SectionTitle("What to change") }
        items(me.tips, key = { "t" + it.hashCode() }) { Card { Text(it, color = C.text, fontSize = 14.sp, lineHeight = 20.sp) } }
    }
    item(key = "attr") { Attribution("Live prices by CoinGecko") }
}

@Composable
fun Tile(label: String, value: String, sub: String, modifier: Modifier = Modifier, subColor: androidx.compose.ui.graphics.Color? = null) {
    Column(modifier.height(92.dp).clip(RoundedCornerShape(18.dp)).background(C.card).padding(14.dp)) {
        Text(label, color = C.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Text(value, color = C.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(sub, color = subColor ?: C.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AlertCard(a: AlertRow) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.label, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.width(8.dp))
            a.tag?.let { Pill(it, if (it.contains("best", true)) C.green else C.red) }
            Spacer(Modifier.weight(1f))
            Text("${a.n} trades", color = C.muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        val wr = (a.winRate ?: 0) / 100f
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(C.card2)) {
            Box(Modifier.fillMaxWidth(wr.coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(C.orange))
        }
        Spacer(Modifier.height(8.dp))
        Row { Text("Win rate ${a.winRate ?: 0}%", color = C.text, fontSize = 13.sp); Spacer(Modifier.weight(1f)); Text("avg ${Fmt.pct(a.avgPct)}", color = C.pnl(a.avgPct), fontSize = 13.sp) }
    }
}

@Composable
fun Spark(v: List<Double>, modifier: Modifier) {
    val lo = minOf(0.0, v.min()); val hi = maxOf(0.0, v.max()); val span = (hi - lo).takeIf { it > 0 } ?: 1.0
    val col = C.pnl(v.last())
    val axis = C.line
    Canvas(modifier) {
        val y = { x: Double -> (size.height * (1 - (x - lo) / span)).toFloat() }
        drawLine(axis, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 2f)
        val p = Path(); v.forEachIndexed { i, x -> val px = size.width * i / (v.size - 1); if (i == 0) p.moveTo(px, y(x)) else p.lineTo(px, y(x)) }
        drawPath(p, col, style = Stroke(width = 5f, cap = StrokeCap.Round))
    }
}

@Composable
fun Attribution(text: String) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).clickable { open(ctx, CG_LINK) }.padding(8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.cg_mark), null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(text, color = C.muted, fontSize = 12.sp)
    }
}

// ---------------- Bags ----------------
fun LazyListScope.bags(vm: AppViewModel) = loadingOr(vm, skeleton = {}) { me ->
    if (!me.hasAccount) return@loadingOr
    item(key = "bagsT") { SectionTitle("Practice bags") }
    item(key = "sum") {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("${me.positions.size} open bags", color = C.muted, fontSize = 13.sp); Text(Fmt.money(me.openValue), color = C.text, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                Column(horizontalAlignment = Alignment.End) { Text("Live PnL", color = C.muted, fontSize = 13.sp); Text(Fmt.money(me.openPnl, true), color = C.pnl(me.openPnl), fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    if (me.positions.isEmpty()) item(key = "none") { Notice("No open bags", "Your open practice positions show up here, priced live by CoinGecko.") }
    items(me.positions, key = { "p" + it.key }) { p -> PositionRow(p, onClick = { vm.x.openBag(p) }) { vm.startWriteOff(p) } }
    if (me.unpriced > 0) item(key = "unp") { Text("${me.unpriced} bags have no CoinGecko price right now (often dead or very new tokens).", color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp)) }
    item(key = "attr2") { Attribution("Live onchain prices by CoinGecko") }
}

@Composable
fun PositionRow(p: Position, onClick: () -> Unit = {}, onWriteOff: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(16.dp)).background(C.card).clickable(onClick = onClick).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(50)).background(C.card2), contentAlignment = Alignment.Center) {
            Text(p.symbol.take(2).uppercase(), color = C.orange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.symbol, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weightIn(max = 140.dp))
                Spacer(Modifier.width(6.dp)); Pill(p.chain)
            }
            val exits = listOfNotNull(p.tp?.let { "TP +${it.toInt()}%" }, p.sl?.let { "SL −${it.toInt()}%" }).joinToString(" · ")
            Text(if (p.price != null) "${Fmt.price(p.entryPx)} → ${Fmt.price(p.price)}" + (if (exits.isNotEmpty()) " · $exits" else "") else "no CoinGecko price yet",
                color = C.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(if (p.value != null) Fmt.money(p.value) else Fmt.money(p.cost), color = if (p.value != null) C.text else C.muted, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (p.price != null) Text(Fmt.pct(p.pct), color = C.pnl(p.pct), fontSize = 13.sp)
            else Text("Write off", color = C.orange, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 2.dp).clip(RoundedCornerShape(50)).background(C.orange.copy(alpha = 0.12f)).clickable(onClick = onWriteOff).padding(horizontal = 10.dp, vertical = 3.dp))
        }
    }
}

private fun Modifier.weightIn(max: androidx.compose.ui.unit.Dp) = this.widthIn(max = max)

// ---------------- Market ----------------
fun LazyListScope.market(vm: AppViewModel) {
    val m = vm.market
    item(key = "mt") { SectionTitle("Market today") }
    when {
        m != null -> {
            m.mcapChange?.let { ch ->
                item(key = "g") { Card {
                    Text("Total crypto market cap", color = C.muted, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(m.mcap?.let { Fmt.big(it) } ?: "–", color = C.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp)); Text(Fmt.pct(ch) + " 24h", color = C.pnl(ch), fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
                    }
                } }
            }
            items(m.coins, key = { "c" + it.symbol }) { c ->
                Row(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(16.dp)).background(C.card).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(c.symbol, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.price(c.price), color = C.text, fontWeight = FontWeight.SemiBold)
                        Text(Fmt.pct(c.change24, 2), color = C.pnl(c.change24), fontSize = 13.sp)
                    }
                }
            }
            item(key = "mu") { Text("Updated ${ago(m.updated)}", color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp)) }
        }
        vm.marketError != null -> item(key = "me") { Notice("Market data is resting", vm.marketError!!, "Try again") { vm.refresh() } }
        else -> { item { Skel(h = 84.dp, radius = 18.dp) }; items(4) { Skel(h = 64.dp, radius = 16.dp) } }
    }
    yourTokens(vm)
    item(key = "attr") { Attribution("Data by CoinGecko") }
}

private fun LazyListScope.yourTokens(vm: AppViewModel) {
    item(key = "ytT") { SectionTitle("Your tokens") }
    if (vm.watch.isEmpty()) {
        item(key = "yt0") { Card {
            Text("Follow any Solana token", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text("Paste a token address to see its price here and get a phone alert when it moves.", color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
        } }
    } else {
        items(vm.watch, key = { "w" + it.mint }) { t ->
            val q = vm.quotes[t.mint]
            val whyLine = vm.x.whyFor(t.mint, q?.change24)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)
                .clickable { vm.x.openToken(TokenRef(t.mint, t.symbol, q?.price, q?.change24, watched = true)) }) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (t.mint in vm.x.devWatched) { Pill("dev watch", C.orange); Spacer(Modifier.width(8.dp)) }
                Text(t.symbol.trimStart('$'), color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(Fmt.price(q?.price), color = C.text, fontWeight = FontWeight.SemiBold)
                    Text(if (q == null) "no price right now" else Fmt.pct(q.change24, 2), color = if (q == null) C.muted else C.pnl(q.change24), fontSize = 13.sp)
                }
                IconButton(onClick = { vm.removeToken(t.mint) }) { Icon(Icons.Filled.Close, "Remove ${t.symbol}", tint = C.muted) }
            }
            whyLine?.let { WhyLine(it) }
            }
        }
    }
    item(key = "ytA") {
        Column {
            OutlinedButton(onClick = { vm.openAdd() }, enabled = vm.watch.size < Watch.MAX, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text("Add a token (${vm.watch.size}/${Watch.MAX})")
            }
            if (vm.watch.size >= Watch.MAX) Text("You can watch up to ${Watch.MAX} tokens. Remove one to add another.", color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
            if (vm.watch.isNotEmpty() && !vm.notifyOn) Text("Turn on Big move alerts in Settings to get a phone alert when these move.", color = C.muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
        }
    }
}

// ---------------- Add a token ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTokenSheet(vm: AppViewModel) {
    if (!vm.addOpen) return
    val clip = LocalClipboardManager.current
    ModalBottomSheet(onDismissRequest = { vm.closeAdd() }, containerColor = C.card, dragHandle = { BottomSheetDefaults.DragHandle(color = C.line) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 28.dp).animateContentSize()) {
            Text("Add a token", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Paste the token's Solana address (mint). Pocket shows its price first, then you confirm.", color = C.muted, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(14.dp))
            val f = vm.addFound
            if (f == null) {
                OutlinedTextField(value = vm.addInput, onValueChange = { vm.editAdd(it) }, singleLine = true, placeholder = { Text("Token address", color = C.muted) },
                    modifier = Modifier.fillMaxWidth().testTag("mint_input"), shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onDone = { vm.lookUp() }),
                    trailingIcon = { TextButton(onClick = { clip.getText()?.text?.let { vm.editAdd(it) } }) { Text("Paste") } })
                vm.addError?.let { Spacer(Modifier.height(10.dp)); Text(it, color = C.red, fontSize = 14.sp, lineHeight = 20.sp) }
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Look up", vm.addBusy) { vm.lookUp() }
            } else {
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.symbol.trimStart('$'), color = C.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            if (f.name.isNotBlank()) Text(f.name, color = C.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Fmt.price(f.price), color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(Fmt.pct(f.change24, 2) + " 24h", color = C.pnl(f.change24), fontSize = 13.sp)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { vm.closeAdd() }, modifier = Modifier.weight(1f).height(54.dp), shape = RoundedCornerShape(14.dp)) { Text("Cancel") }
                    Box(Modifier.weight(1f)) { PrimaryButton("Add ${f.symbol.trimStart('$')}", false) { vm.confirmAdd() } }
                }
            }
        }
    }
}

// ---------------- Settings ----------------
fun LazyListScope.settings(vm: AppViewModel, askNotify: () -> Unit) {
    item(key = "thT") { SectionTitle("Appearance") }
    item(key = "th") {
        Card {
            Text("Theme", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text("Follows your phone, or stays light or dark.", color = C.muted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            val opts = listOf(ThemeChoice.System, ThemeChoice.Light, ThemeChoice.Dark)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, c ->
                    SegmentedButton(
                        selected = vm.themeChoice == c, onClick = { vm.setTheme(c) },
                        shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = C.orange.copy(alpha = 0.18f), activeContentColor = C.orange,
                            inactiveContentColor = C.text,
                        ),
                    ) { Text(c.label) }
                }
            }
        }
    }
    item(key = "nt") { SectionTitle("Nudges") }
    item(key = "n") {
        Card(Modifier.animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Big move alerts", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Checks your wallet bags and watched tokens about every 15 min.", color = C.muted, fontSize = 13.sp)
                }
                Switch(checked = vm.notifyOn, onCheckedChange = { if (it) askNotify() else vm.setNotify(false) },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.orange))
            }
            if (vm.notifyOn) {
                Spacer(Modifier.height(14.dp))
                Text("Tell me when a bag or watched token moves", color = C.muted, fontSize = 13.sp); Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(15, 25, 50).forEachIndexed { i, v ->
                        SegmentedButton(selected = vm.threshold == v, onClick = { vm.chooseThreshold(v) }, shape = SegmentedButtonDefaults.itemShape(i, 3),
                            colors = SegmentedButtonDefaults.colors(activeContainerColor = C.orange.copy(alpha = 0.18f), activeContentColor = C.orange)) { Text("$v pts") }
                    }
                }
            }
        }
    }
    item(key = "at") { SectionTitle("Account") }
    item(key = "a") {
        Card {
            Row { Text("Wallet", color = C.muted, fontSize = 14.sp, modifier = Modifier.weight(1f)); Text(shortAddr(vm.store.wallet), color = C.text, fontFamily = FontFamily.Monospace, fontSize = 14.sp) }
            Spacer(Modifier.height(10.dp))
            Row { Text("Netro Signal practice", color = C.muted, fontSize = 14.sp, modifier = Modifier.weight(1f)); Text(if (vm.linked) "Linked" else "Not linked", color = C.text, fontSize = 14.sp) }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vm.linked) OutlinedButton(onClick = { vm.unlink() }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("Unlink") }
                else OutlinedButton(onClick = { vm.openLink() }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("Link Telegram") }
                OutlinedButton(onClick = { vm.signOut(clearWatch = true) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("Sign out") }
            }
        }
    }
    item(key = "ab") { SectionTitle("About") }
    item(key = "b") {
        val ctx = LocalContext.current
        Card {
            Text("Netro Pocket ${versionName(ctx)} · by Netrovert", color = C.text, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            Text("your wallet's trades, live in your pocket. Read-only: Pocket reads your public swaps, never holds keys, never signs transactions and never trades.", color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = { open(ctx, "https://t.me/netrosignal_bot") }, contentPadding = PaddingValues(0.dp)) { Text("Open Netro Signal") }
        }
    }
    item(key = "attr") { Attribution("Prices and market data by CoinGecko") }
}


// ---------------- Write-off sheet ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WriteOffSheet(vm: AppViewModel) {
    val w = vm.writeOff ?: return
    val ctx = LocalContext.current
    val sym = w.pos.symbol.trimStart('$')
    ModalBottomSheet(onDismissRequest = { if (w.phase != WPhase.Working) vm.dismissWriteOff() }, containerColor = C.card, dragHandle = { BottomSheetDefaults.DragHandle(color = C.line) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 28.dp).animateContentSize()) {
            Text("Write off \$$sym", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            when (w.phase) {
                WPhase.Checking -> {
                    Text("Checking the bot's live price…", color = C.muted, fontSize = 14.sp); Spacer(Modifier.height(12.dp))
                    Skel(h = 20.dp); Spacer(Modifier.height(10.dp)); Skel(h = 54.dp, radius = 14.dp)
                }
                WPhase.Confirm, WPhase.Working -> {
                    w.livePrice?.let {
                        Text("This token still has a live price of ${Fmt.price(it)}. Write off anyway?", color = C.orange, fontSize = 14.sp, lineHeight = 20.sp,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.orange.copy(alpha = 0.10f)).padding(12.dp))
                        Spacer(Modifier.height(12.dp))
                    }
                    Text("Close \$$sym at \$0? This logs a -100% trade and can't be undone.", color = C.text, fontSize = 15.sp, lineHeight = 21.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { vm.dismissWriteOff() }, enabled = w.phase != WPhase.Working, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("Cancel") }
                        Box(Modifier.weight(1f)) { PrimaryButton("Write off", w.phase == WPhase.Working) { vm.confirmWriteOff() } }
                    }
                }
                WPhase.Blocked -> {
                    Text("This token still has a live price" + (w.livePrice?.let { " of ${Fmt.price(it)}" } ?: "") + " and a working pool, so sell it in the bot instead.",
                        color = C.text, fontSize = 15.sp, lineHeight = 21.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { vm.dismissWriteOff() }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("Close") }
                        Box(Modifier.weight(1f)) { PrimaryButton("Open the bot", false) { open(ctx, "https://t.me/netrosignal_bot"); vm.dismissWriteOff() } }
                    }
                }
                WPhase.Done -> Text(w.message ?: "", color = C.green, fontSize = 15.sp)
                WPhase.Failed -> {
                    Text(w.message ?: "Something went wrong.", color = C.text, fontSize = 15.sp, lineHeight = 21.sp)
                    Spacer(Modifier.height(18.dp))
                    OutlinedButton(onClick = { vm.dismissWriteOff() }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("Close") }
                }
            }
        }
    }
}


// ---------------- Wallet (main tab: real on-chain trading) ----------------
fun LazyListScope.linkCard(vm: AppViewModel) {
    item(key = "lk") { Notice("Practice trades from Netro Signal", "Optional. Link your Telegram to see your Netro Signal practice record here: win rate, best alert types and practice bags.", "Link Telegram") { vm.openLink() } }
}

fun LazyListScope.walletTab(vm: AppViewModel) {
    val w = vm.wallet
    when {
        w == null && vm.walletError != null -> item(key = "we") { Notice("Couldn't read your wallet", vm.walletError!!, "Try again") { vm.loadWallet(true) } }
        w == null || (w.firstSync || (w.syncing && !w.hasActivity && w.scanned == 0)) -> {
            item(key = "sync") { SyncCard(w) }
            item { Skel(h = 136.dp, radius = 18.dp) }
            item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Skel(h = 92.dp, modifier = Modifier.weight(1f), radius = 18.dp); Skel(h = 92.dp, modifier = Modifier.weight(1f), radius = 18.dp) } }
            item { Skel(h = 180.dp, radius = 18.dp) }
        }
        !w.hasActivity || w.tiles == null -> {
            if (w.syncing) item(key = "sync") { SyncCard(w) }
            item(key = "empty") { Notice("No trades yet", "We read your last ${w.windowDays} days and found no token swaps from this wallet. Make a swap with any Solana wallet or DEX and it shows up here.") }
            holdingsItems(vm, emptySet())
        }
        else -> walletData(vm, w)
    }
    item(key = "wattr") { Attribution("Prices by CoinGecko") }
}

@Composable
fun SyncCard(w: WalletData?) {
    Card {
        Text("Reading your recent swaps", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(4.dp))
        val t = w?.syncTotal ?: 0; val d = w?.syncDone ?: 0
        Text(if (t > 0) "$d of $t transactions" else "Looking up your wallet…", color = C.muted, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        if (t > 0) LinearProgressIndicator(progress = { (d.toFloat() / t).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)), color = C.orange, trackColor = C.card2)
        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)), color = C.orange, trackColor = C.card2)
    }
}

private fun LazyListScope.holdingsItems(vm: AppViewModel, skip: Set<String>) {
    val extra = vm.x.holdings.filter { it.tag != null && it.mint !in skip }
    if (extra.isEmpty()) return
    item(key = "hT") { SectionTitle("Stocks and real-world assets") }
    items(extra, key = { "h" + it.mint }) { h -> HoldingRow(h) { vm.x.openToken(TokenRef(h.mint, h.symbol, h.price, h.change24, watched = vm.watch.any { it.mint == h.mint })) } }
}

private fun LazyListScope.walletData(vm: AppViewModel, w: WalletData) {
    val t = w.tiles!!
    if (w.syncing) item(key = "sync") { SyncCard(w) }
    item(key = "whero") {
        Card {
            Text("Total PnL · last ${w.windowDays} days", color = C.muted, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Text(Fmt.money(t.total, true), color = C.pnl(t.total), fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("${t.swaps} swaps · ${Fmt.big(t.volume)} volume", color = C.muted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            Row {
                Column(Modifier.weight(1f)) { Text("Realized", color = C.muted, fontSize = 12.sp); Text(Fmt.money(t.realized, true), color = C.pnl(t.realized), fontWeight = FontWeight.SemiBold) }
                Column(Modifier.weight(1f)) { Text("Unrealized", color = C.muted, fontSize = 12.sp); Text(Fmt.money(t.unrealized, true), color = C.pnl(t.unrealized), fontWeight = FontWeight.SemiBold) }
                Column(Modifier.weight(1f)) { Text("Updated", color = C.muted, fontSize = 12.sp); Text(ago(w.generated), color = C.text, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    if (vm.x.weekVisible(w.week)) item(key = "week") { WeekCard(vm, w.week!!) }
    item(key = "wt1") { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile("Win rate", t.winRate?.let { "$it%" } ?: "–", "${t.wins} of ${t.closed} closed", Modifier.weight(1f))
        Tile("Open bags", "${w.open.size}", Fmt.money(t.openValue), Modifier.weight(1f))
    } }
    item(key = "wchart") { ChartCard(w.series) }
    if (w.best != null || w.worst != null) {
        item(key = "wbwT") { SectionTitle("Best and worst trade") }
        item(key = "wbw") {
            val ctx = LocalContext.current
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    w.best?.let { b -> Tile("Best · ${b.symbol}", Fmt.pct(b.pct, 0), Fmt.money(b.pl, true), Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable { shareTrade(ctx, true, b.symbol, b.pct, b.pl) }, C.green) } ?: Spacer(Modifier.weight(1f))
                    w.worst?.let { b -> Tile("Worst · ${b.symbol}", Fmt.pct(b.pct, 0), Fmt.money(b.pl, true), Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable { shareTrade(ctx, false, b.symbol, b.pct, b.pl) }, C.red) } ?: Spacer(Modifier.weight(1f))
                }
                Text("Tap a trade to share it as a card.", color = C.muted, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
            }
        }
    }
    item(key = "wbagsT") { SectionTitle("Open bags") }
    if (w.open.isEmpty()) item(key = "wnob") { Notice("No open bags", "Tokens you bought in this window and still hold show up here, priced live by CoinGecko.") }
    items(w.open, key = { "w" + it.mint }) { b ->
        WalletBagRow(b, vm.x.tagFor(b.mint), vm.x.whyFor(b.mint, b.change24)) {
            vm.x.openToken(TokenRef(b.mint, b.symbol, b.price, b.change24, watched = vm.watch.any { it.mint == b.mint }))
        }
    }
    holdingsItems(vm, w.open.map { it.mint }.toSet())
    if (w.recent.isNotEmpty()) {
        item(key = "wrT") { SectionTitle("Recent swaps") }
        items(w.recent, key = { "r" + it.ts + it.symbol + it.side + it.usd }) { s ->
            val copyable = s.side == "buy" && s.mint.isNotBlank()
            Row(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).background(C.card)
                .clickable(enabled = copyable) { vm.x.openBuy(s.mint, s.symbol, "solana", s.usd, "Copied from your own buy of ${Fmt.money(s.usd)}.") }
                .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill(s.side.uppercase(), if (s.side == "buy") C.green else C.red); Spacer(Modifier.width(10.dp))
                Text(s.symbol, color = C.text, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Fmt.money(s.usd), color = C.text, fontSize = 14.sp); Spacer(Modifier.width(10.dp))
                Text(ago(s.ts), color = C.muted, fontSize = 12.sp)
                if (copyable) { Spacer(Modifier.width(8.dp)); Text("Copy", color = C.orange, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
            }
        }
    }
    item(key = "wnote") { Text("Based on your last ${w.maxTxs} transactions or ${w.windowDays} days. Swaps against SOL, USDC or USDT.", color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp)) }
}

@Composable
fun ChartCard(series: List<Pair<String, Double>>) {
    var days by rememberSaveable { mutableIntStateOf(7) }
    val s = series.takeLast(days)
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Realized PnL", color = C.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            SingleChoiceSegmentedButtonRow {
                listOf(7, 30).forEachIndexed { i, d ->
                    SegmentedButton(selected = days == d, onClick = { days = d }, shape = SegmentedButtonDefaults.itemShape(i, 2), modifier = Modifier.height(34.dp),
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = C.orange.copy(alpha = 0.18f), activeContentColor = C.orange), icon = {}) { Text("${d}d", fontSize = 12.sp) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (s.size >= 2) Spark(s.map { it.second }, Modifier.fillMaxWidth().height(110.dp)) else Box(Modifier.fillMaxWidth().height(110.dp))
        Spacer(Modifier.height(6.dp))
        Row { listOf(s.firstOrNull(), s.getOrNull(s.size / 2), s.lastOrNull()).forEachIndexed { i, p ->
            Text(p?.first ?: "", color = C.muted, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = when (i) { 0 -> TextAlign.Start; 1 -> TextAlign.Center; else -> TextAlign.End })
        } }
    }
}

@Composable
fun WalletBagRow(b: WBag, tag: String? = null, why: String? = null, onClick: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).clickable(onClick = onClick)) {
    Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(50)).background(C.card2), contentAlignment = Alignment.Center) {
            Text(b.symbol.take(2).uppercase(), color = C.orange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(b.symbol, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                tag?.let { Spacer(Modifier.width(6.dp)); Pill(it, C.orange) }
            }
            Text(if (b.price != null) "cost ${Fmt.money(b.cost)} · now ${Fmt.price(b.price)}" else "cost ${Fmt.money(b.cost)} · no CoinGecko price yet", color = C.muted, fontSize = 12.sp, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.money(b.value ?: b.cost), color = if (b.value != null) C.text else C.muted, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(if (b.pct != null) Fmt.pct(b.pct) else "–", color = C.pnl(b.pct), fontSize = 13.sp)
        }
    }
    why?.let { WhyLine(it) }
    }
}
