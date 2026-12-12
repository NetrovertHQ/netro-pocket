package com.netrovert.pocket

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------- small pieces ----------------
@Composable
fun Chip(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(if (selected) C.orange.copy(alpha = 0.18f) else C.card2)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp)) {
        Text(text, color = if (selected) C.orange else C.text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
fun WhyLine(line: String) {
    Text("Why it moved: $line", color = C.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp))
}

/** 1.4.1 candlesticks on one Compose Canvas: green up, red down, thin wicks, flat ticks for filled empty intervals. */
@Composable
fun CandleChart(v: List<Candle>, modifier: Modifier) {
    val up = C.green; val down = C.red; val flatCol = C.muted
    Canvas(modifier) {
        if (v.isEmpty()) return@Canvas
        val lo = v.minOf { it.low }; val hi = v.maxOf { it.high }
        val span = (hi - lo).takeIf { it > 0 } ?: (hi.takeIf { it > 0 }?.times(0.01) ?: 1.0)
        val pad = 6f
        val y = { x: Double -> (pad + (size.height - 2 * pad) * (1 - (x - lo) / span)).toFloat() }
        val slot = size.width / v.size
        val bodyW = (slot * 0.62f).coerceAtLeast(1.5f)
        val wickW = 1.dp.toPx().coerceAtMost(bodyW / 2f)
        val tickW = 1.5.dp.toPx()
        v.forEachIndexed { i, c ->
            val cx = slot * i + slot / 2f
            if (c.flat) {
                val yy = y(c.close)
                drawLine(flatCol, Offset(cx - bodyW / 2f, yy), Offset(cx + bodyW / 2f, yy), strokeWidth = tickW)
            } else {
                val col = if (c.up) up else down
                drawLine(col, Offset(cx, y(c.high)), Offset(cx, y(c.low)), strokeWidth = wickW)
                val top = y(maxOf(c.open, c.close)); val bot = y(minOf(c.open, c.close))
                val h = (bot - top).coerceAtLeast(1.dp.toPx())
                drawRect(col, Offset(cx - bodyW / 2f, top), androidx.compose.ui.geometry.Size(bodyW, h))
            }
        }
    }
}

/** Light chart preview: candlesticks on one Canvas, 30s / 1m / 5m / 15m. No chart library. */
@Composable
fun PriceChart(x: Extras, mint: String) {
    val tf = x.chartTf
    LaunchedEffect(mint, tf) { x.loadChart(mint, tf) }
    val k = "$mint|$tf"; val d = x.charts[k]; val err = x.chartErr[k]
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CHART_TFS.forEach { t -> Chip(t, t == tf) { x.chartTf = t }; Spacer(Modifier.width(6.dp)) }
            Spacer(Modifier.weight(1f))
            d?.changePct?.let { Text(Fmt.pct(it, 2), color = C.pnl(it), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
            when {
                d != null && d.candles.size >= 2 -> CandleChart(d.candles, Modifier.fillMaxSize())
                d != null -> Text("No trades in this window yet.", color = C.muted, fontSize = 13.sp)
                err != null -> Text(err, color = C.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                else -> Skel(h = 120.dp, radius = 12.dp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row { Text(chartWindow(tf), color = C.muted, fontSize = 11.sp); Spacer(Modifier.weight(1f)); Text("Data by CoinGecko", color = C.muted, fontSize = 11.sp) }
    }
}

// ---------------- token sheet: chart, why it moved, dev watch, top traders ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokenSheet(vm: AppViewModel) {
    val x = vm.x
    val t = x.token ?: return
    ModalBottomSheet(onDismissRequest = { x.closeToken() }, containerColor = C.card, dragHandle = { BottomSheetDefaults.DragHandle(color = C.line) }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp).animateContentSize()) {
            val tr = x.trader
            if (tr != null) TraderContent(vm, tr) else TokenContent(vm, t)
        }
    }
}

@Composable
private fun TokenContent(vm: AppViewModel, t: TokenRef) {
    val x = vm.x
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.symbol.trimStart('$'), color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                x.tagFor(t.mint)?.let { Spacer(Modifier.width(8.dp)); Pill(it, C.orange) }
            }
            Text(shortAddr(t.mint), color = C.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.price(t.price), color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(Fmt.pct(t.change24, 2) + " 24h", color = C.pnl(t.change24), fontSize = 13.sp)
        }
    }
    x.whyFor(t.mint, t.change24)?.let {
        Spacer(Modifier.height(10.dp))
        Text("Why it moved: $it", color = C.text, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.card2).padding(12.dp))
    }
    Spacer(Modifier.height(16.dp))
    PriceChart(x, t.mint)
    if (t.watched && vm.linked) {
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Dev watch", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(if (x.devEnabled) "A Telegram alert from Netro Signal if this token's dev sells." else "Dev watch is paused in Netro Signal right now.",
                    color = C.muted, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Switch(checked = t.mint in x.devWatched, enabled = x.devBusy == null && x.devEnabled, onCheckedChange = { x.setDev(t.mint, it) },
                colors = SwitchDefaults.colors(checkedTrackColor = C.orange))
        }
        x.devMsg?.takeIf { it.first == t.mint }?.let { Spacer(Modifier.height(6.dp)); Text(it.second, color = C.muted, fontSize = 12.sp, lineHeight = 16.sp) }
    }
    Spacer(Modifier.height(20.dp))
    Text("Top traders · by realized profit", color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(8.dp))
    val d = x.traders[t.mint]; val err = x.tradersErr[t.mint]
    when {
        d == null && err != null -> Text(err, color = C.muted, fontSize = 13.sp)
        d == null -> { Skel(h = 52.dp, radius = 12.dp); Spacer(Modifier.height(8.dp)); Skel(h = 52.dp, radius = 12.dp) }
        !d.available || d.traders.isEmpty() -> Text("CoinGecko has no top-trader data for this token yet.", color = C.muted, fontSize = 13.sp)
        else -> {
            d.traders.forEach { tt ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(C.card2)
                    .clickable { x.openTrader(TraderRef(tt, t.mint, t.symbol)) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(shortAddr(tt.address), color = C.text, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                    if (tt.likelyBot) { Spacer(Modifier.width(8.dp)); Pill("likely bot") }
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(tt.realized?.let { Fmt.money(it, true) } ?: "–", color = C.pnl(tt.realized), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("${tt.buys} buys · ${tt.sells} sells", color = C.muted, fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Tap a trader to see what they bought. Data by CoinGecko (top traders are in beta).", color = C.muted, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun TraderContent(vm: AppViewModel, ref: TraderRef) {
    val x = vm.x; val tt = ref.t; val sym = ref.symbol.trimStart('$')
    TextButton(onClick = { x.closeTrader() }, contentPadding = PaddingValues(0.dp)) { Text("‹ Back to $sym") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(shortAddr(tt.address), color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        if (tt.likelyBot) { Spacer(Modifier.width(8.dp)); Pill("likely bot") }
    }
    if (tt.likelyBot) Text("Over 10,000 trades on this token, so probably a bot.", color = C.muted, fontSize = 12.sp)
    Spacer(Modifier.height(12.dp))
    Row {
        Column(Modifier.weight(1f)) { Text("Realized on $sym", color = C.muted, fontSize = 12.sp); Text(tt.realized?.let { Fmt.money(it, true) } ?: "–", color = C.pnl(tt.realized), fontWeight = FontWeight.SemiBold) }
        Column(Modifier.weight(1f)) { Text("Buys", color = C.muted, fontSize = 12.sp); Text("${tt.buys}", color = C.text, fontWeight = FontWeight.SemiBold) }
        Column(Modifier.weight(1f)) { Text("Sells", color = C.muted, fontSize = 12.sp); Text("${tt.sells}", color = C.text, fontWeight = FontWeight.SemiBold) }
    }
    Spacer(Modifier.height(16.dp))
    val v = x.traderView
    when {
        v == null && x.traderErr != null -> Text(x.traderErr!!, color = C.muted, fontSize = 13.sp)
        v == null -> { Skel(h = 48.dp, radius = 12.dp); Spacer(Modifier.height(8.dp)); Skel(h = 48.dp, radius = 12.dp) }
        else -> {
            if (v.syncing) { Text("Reading this wallet's swaps…", color = C.muted, fontSize = 13.sp); Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)), color = C.orange, trackColor = C.card2); Spacer(Modifier.height(10.dp)) }
            val focusSigs = v.focus.map { it.ts to it.usd }.toSet()
            val others = v.buys.filter { (it.ts to it.usd) !in focusSigs }
            if (v.focus.isNotEmpty()) {
                Text("Their trades on $sym", color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium); Spacer(Modifier.height(6.dp))
                v.focus.forEach { TradeRow(vm, it, tt.address) }
                Spacer(Modifier.height(12.dp))
            }
            if (others.isNotEmpty()) {
                Text("Their recent buys", color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium); Spacer(Modifier.height(6.dp))
                others.forEach { TradeRow(vm, it, tt.address) }
            }
            if (v.focus.isEmpty() && others.isEmpty()) Text(v.message ?: "No recent trades found for this wallet.", color = C.muted, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Text(if (v.source == "coingecko") "Trades from the last 7 days, by CoinGecko." else "Read from the chain by Netro Pocket.", color = C.muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun TradeRow(vm: AppViewModel, t: TTrade, who: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(C.card2).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Pill(t.side.uppercase(), if (t.side == "buy") C.green else C.red); Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(t.symbol.trimStart('$'), color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Fmt.money(t.usd) + " · " + ago(t.ts), color = C.muted, fontSize = 11.sp)
        }
        if (t.side == "buy" && t.mint.isNotBlank()) Chip("Copy to practice", false) {
            vm.x.openBuy(t.mint, t.symbol, "solana", minOf(t.usd, 100.0), "Copied from ${shortAddr(who)}, who bought ${Fmt.money(t.usd)}. Pick your own size.")
        }
    }
}

// ---------------- practice bag sheet: sell, take-profit, stop-loss, copy ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BagSheet(vm: AppViewModel) {
    val x = vm.x
    if (x.bagKey == null) return
    val live = x.currentBag()
    val p = live ?: x.bagSnap ?: return
    val sym = p.symbol.trimStart('$')
    ModalBottomSheet(onDismissRequest = { x.closeBag() }, containerColor = C.card, dragHandle = { BottomSheetDefaults.DragHandle(color = C.line) }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("\$$sym", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.width(8.dp)); Pill(p.chain) }
                    Text("practice bag · fake money", color = C.muted, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(Fmt.money(p.value ?: p.cost), color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(if (p.pct != null) Fmt.pct(p.pct) else "no live price", color = C.pnl(p.pct), fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            if (live == null) {
                Text(x.bagMsg ?: "This bag is closed.", color = if (x.bagOk) C.green else C.text, fontSize = 14.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { x.closeBag() }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("Close") }
                return@Column
            }
            if (p.price == null) {
                Text("No live price right now, so this bag can't be sold or get a take-profit or stop-loss. If the token is dead, you can write it off.", color = C.text, fontSize = 14.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(14.dp))
                OutlinedButton(onClick = { x.closeBag(); vm.startWriteOff(p) }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("Write off") }
            } else {
                Text("Sell", color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium); Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(25 to "25%", 50 to "50%", 100 to "All").forEach { (v, l) -> Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { x.sellAsk = v }, enabled = !x.bagBusy, modifier = Modifier.fillMaxWidth().height(44.dp), shape = RoundedCornerShape(12.dp)) { Text(l) }
                    } }
                }
                x.sellAsk?.let { pct ->
                    Spacer(Modifier.height(10.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.card2).padding(12.dp)) {
                        Text(if (pct == 100) "Sell all of \$$sym at the live price?" else "Sell $pct% of \$$sym at the live price?", color = C.text, fontSize = 14.sp)
                        Text("Fake money. The bot's fee and price checks apply.", color = C.muted, fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { x.sellAsk = null }, enabled = !x.bagBusy, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(12.dp)) { Text("Cancel") }
                            Box(Modifier.weight(1f)) { PrimaryButton("Sell", x.bagBusy) { x.sell(p, pct) } }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Take profit", color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium); Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(50, 100, 200).forEach { v -> Chip("+$v%", p.tp == v.toDouble(), !x.bagBusy) { x.setTp(p, v) } }
                    Chip("Off", p.tp == null, !x.bagBusy) { if (p.tp != null) x.setTp(p, null) }
                }
                Spacer(Modifier.height(12.dp))
                Text("Stop loss", color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium); Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(20, 30, 50).forEach { v -> Chip("−$v%", p.sl == v.toDouble(), !x.bagBusy) { x.setSl(p, v) } }
                    Chip("Off", p.sl == null, !x.bagBusy) { if (p.sl != null) x.setSl(p, null) }
                }
                Spacer(Modifier.height(6.dp))
                Text("Optional. When the price gets there, the bot sells the whole bag for you.", color = C.muted, fontSize = 12.sp)
            }
            x.bagMsg?.let { Spacer(Modifier.height(12.dp)); Text(it, color = if (x.bagOk) C.green else C.red, fontSize = 13.sp, lineHeight = 18.sp) }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { x.openBuy(p.token, p.symbol, p.chainId, p.cost, "Same size as this bag: ${Fmt.money(p.cost)}.") }, contentPadding = PaddingValues(0.dp)) {
                Text("Copy this trade (buy again)")
            }
        }
    }
}

// ---------------- practice buy sheet (copy this trade): preview, then confirm ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuySheet(vm: AppViewModel) {
    val x = vm.x
    val b = x.buy ?: return
    ModalBottomSheet(onDismissRequest = { x.closeBuy() }, containerColor = C.card, dragHandle = { BottomSheetDefaults.DragHandle(color = C.line) }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp).animateContentSize()) {
            Text("Practice buy \$${b.symbol}", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Fake money in your Netro Signal practice account. Your real wallet is never touched.", color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(14.dp))
            if (!vm.linked) {
                Text("Link your Telegram first to practice trade from Pocket.", color = C.text, fontSize = 14.sp)
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Link Telegram", false) { x.closeBuy(); vm.openLink() }
                return@Column
            }
            if (b.note.isNotBlank()) { Text(b.note, color = C.muted, fontSize = 12.sp, lineHeight = 16.sp); Spacer(Modifier.height(10.dp)) }
            val editable = b.phase == BPhase.Edit || b.phase == BPhase.Failed || b.phase == BPhase.Preview
            OutlinedTextField(value = b.usd, onValueChange = { x.editBuyUsd(it) }, enabled = editable, singleLine = true, prefix = { Text("$") },
                label = { Text("Amount (fake USD)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { x.previewBuy() }))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(10, 25, 50, 100).forEach { v -> Chip("$$v", b.usd == "$v", editable) { x.editBuyUsd("$v") } } }
            vm.me?.tiles?.let { Spacer(Modifier.height(6.dp)); Text("Fake cash: ${Fmt.money(it.cash)}", color = C.muted, fontSize = 12.sp) }
            Spacer(Modifier.height(14.dp))
            when (b.phase) {
                BPhase.Edit, BPhase.Checking -> PrimaryButton("Check token", b.phase == BPhase.Checking) { x.previewBuy() }
                BPhase.Failed -> {
                    Text(b.text ?: "Something went wrong.", color = C.red, fontSize = 13.sp, lineHeight = 18.sp); Spacer(Modifier.height(12.dp))
                    PrimaryButton("Check token", false) { x.previewBuy() }
                }
                BPhase.Preview, BPhase.Buying -> {
                    Text(b.text ?: "", color = C.text, fontSize = 13.sp, lineHeight = 18.sp,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.card2).padding(12.dp))
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { x.closeBuy() }, enabled = b.phase != BPhase.Buying, modifier = Modifier.weight(1f).height(54.dp), shape = RoundedCornerShape(14.dp)) { Text("Cancel") }
                        Box(Modifier.weight(1f)) { PrimaryButton("Confirm fake buy", b.phase == BPhase.Buying) { x.confirmBuy() } }
                    }
                }
                BPhase.Done -> {
                    Text(b.text ?: "Bought.", color = C.green, fontSize = 14.sp, lineHeight = 20.sp); Spacer(Modifier.height(14.dp))
                    OutlinedButton(onClick = { x.closeBuy() }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) { Text("Done") }
                }
            }
        }
    }
}

// ---------------- weekly snapshot (wallet tab) ----------------
@Composable
fun WeekCard(vm: AppViewModel, w: Week) {
    val ctx = LocalContext.current
    val pctText = w.pct?.let { Fmt.pct(it) } ?: Fmt.money(w.realized, true)
    val sub = "${Fmt.money(w.realized, true)} realized on ${w.closes} " + (if (w.closes == 1) "sell" else "sells")
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your week", color = C.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.x.hideWeek(w) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Hide", color = C.muted, fontSize = 13.sp) }
        }
        Text(pctText, color = C.pnl(w.realized), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = C.text, fontSize = 13.sp)
        val me = vm.me?.tiles
        if (vm.linked && me != null) Text("Practice, last 7 days: ${Fmt.money(me.pl7d, true)}", color = C.muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Text(w.definition, color = C.muted, fontSize = 11.sp, lineHeight = 15.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = {
            ShareCard.share(ctx, "My week on Solana", pctText, sub, w.definition, if (w.realized > 0) 1 else if (w.realized < 0) -1 else 0)
        }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(44.dp)) { Text("Share my week") }
    }
}

fun shareTrade(ctx: android.content.Context, best: Boolean, symbol: String, pct: Double, pl: Double) {
    ShareCard.share(ctx, (if (best) "My best trade · " else "My worst trade · ") + symbol.trimStart('$'), Fmt.pct(pct, 0),
        Fmt.money(pl, true) + " realized", "Realized on one token: what I sold it for minus what it cost me (average cost).", if (pl >= 0) 1 else -1)
}

// ---------------- tokenized stock / RWA holdings (same row style) ----------------
@Composable
fun HoldingRow(h: Holding, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(16.dp)).background(C.card).clickable(onClick = onClick).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(50)).background(C.card2), contentAlignment = Alignment.Center) {
            Text(h.symbol.take(2).uppercase(), color = C.orange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(h.symbol, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                h.tag?.let { Spacer(Modifier.width(6.dp)); Pill(it, C.orange) }
            }
            Text(if (h.price != null) "held · now ${Fmt.price(h.price)}" else "held · no CoinGecko price yet", color = C.muted, fontSize = 12.sp, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(h.value?.let { Fmt.money(it) } ?: "–", color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(Fmt.pct(h.change24) + " 24h", color = C.pnl(h.change24), fontSize = 12.sp)
        }
    }
}
