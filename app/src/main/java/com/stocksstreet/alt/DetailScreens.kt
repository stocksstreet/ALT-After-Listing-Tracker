package com.stocksstreet.alt

import android.app.DatePickerDialog
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

// ───────────────────────── Detail ─────────────────────────

private fun shareText(i: Ipo): String = buildString {
    append(i.name).append("\n")
    if (i.isListed) {
        append("IPO ${Fmt.price(i.issuePrice)} → listed ${Fmt.price(i.listingPrice)} (${Fmt.pct(i.listingGain)}) on ${Fmt.date(i.listingDate)}\n")
        append("CMP ${Fmt.price(i.cmp)} · ${Fmt.pct(i.cmpGain)} vs IPO price\n")
    } else {
        append("IPO ${Fmt.price(i.issuePrice)} · expected listing ${Fmt.date(i.listingDate)}\n")
    }
    append("— After Listing Tracker [ALT] by stocksstreet")
}

@Composable
fun DetailScreen(vm: IpoViewModel, i: Ipo, snack: SnackbarHostState, requestNotif: () -> Unit) {
    val uri = LocalUriHandler.current
    val ctx = LocalContext.current
    var edit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(i.id) { vm.loadNews(i) }
    LaunchedEffect(i.id, i.symbol, i.isListed) { vm.loadHistory(i) }

    val finUrl = if (i.symbol.isNotBlank())
        "https://www.screener.in/company/${i.symbol.substringBefore(".").uppercase()}/"
    else "https://www.google.com/search?q=" + enc(baseName(i.name) + " screener.in financials")
    val newsUrl = "https://news.google.com/search?q=" + enc(baseName(i.name) + " IPO") + "&hl=en-IN&gl=IN&ceid=IN:en"
    val onSurfaceSoft = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)

    Scaffold(
        topBar = {
            BrandBar {
                IconButton(onClick = { vm.selectedId = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Column(Modifier.weight(1f)) {
                    Text(i.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${i.type} · ALT by stocksstreet", color = Color(0xFFB4BEF0), fontSize = 11.sp)
                }
                IconButton(onClick = { vm.toggleFavorite(i.id) }) {
                    Icon(Icons.Default.Star, contentDescription = "Watchlist", tint = if (i.favorite) Amber else Color.White.copy(alpha = 0.55f))
                }
                IconButton(onClick = {
                    try {
                        if (i.isListed && i.cmp != null) {
                            ShareCard.share(ctx, i)
                        } else {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText(i))
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share"))
                        }
                    } catch (e: Exception) {
                        vm.status = "Couldn't open the share sheet"
                    }
                }) { Icon(Icons.Default.Share, contentDescription = "Share") }
            }
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (i.isListed) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Current market price", fontSize = 12.sp)
                        Text(Fmt.price(i.cmp), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GainPill(i.cmpGain)
                            Text("  vs IPO price", fontSize = 12.sp)
                        }
                        if (i.dayPct != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                (if (i.cmpDate == LocalDate.now(IST).toString()) "Today’s change: " else "Change on ${Fmt.date(i.cmpDate)}: ") +
                                    "${Fmt.signed(i.dayChange)} (${Fmt.pct(i.dayPct)})",
                                fontSize = 13.sp, fontWeight = FontWeight.Medium, color = gainColor(i.dayPct)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (i.cmpDate != null) "Price as of ${Fmt.date(i.cmpDate)} (last trading day)" else "Saved price from the built-in list. Tap Refresh for the latest.",
                            fontSize = 11.sp, color = onSurfaceSoft
                        )
                    }
                }
            } else {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Waiting for listing", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(upcomingHint(i), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "While the app is open, it checks whether this stock has started trading. When it has, the listing date, listing price and CMP are filled in and it moves to the Listed tab. The NSE symbol can differ from the company name: Carlsberg India is CARLINDIA.",
                            fontSize = 12.sp, color = onSurfaceSoft
                        )
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    InfoRow(if (i.isListed) "Listing date" else "Expected listing", Fmt.date(i.listingDate))
                    InfoRow("IPO price", Fmt.price(i.issuePrice))
                    InfoRow("Listing price", Fmt.price(i.listingPrice))
                    if (i.isListed) {
                        InfoRow("Listing gain", Fmt.pct(i.listingGain), gainColor(i.listingGain))
                        InfoRow("Gain at CMP", Fmt.pct(i.cmpGain), gainColor(i.cmpGain))
                    }
                    if (i.shareFactor != 1.0) InfoRow("Split/bonus factor", "×" + Fmt.plain(i.shareFactor))
                    InfoRow("Price symbol", if (i.symbol.isBlank()) "not set" else i.symbol + if (i.autoSymbol) " (auto – verify)" else "")
                }
            }
            if (i.autoListed) {
                Text(
                    "Listing date and price were detected automatically (day-1 open). Please verify against NSE/BSE and use Edit if they differ.",
                    fontSize = 12.sp, color = Amber
                )
            }
            if (i.note.isNotBlank()) {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Text("Note: ${i.note}", modifier = Modifier.padding(14.dp), fontSize = 13.sp)
                }
            }

            if (i.isListed) {
                // My holding
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("My holding", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.height(6.dp))
                        if (i.hasHolding) {
                            InfoRow("Quantity", Fmt.plain(i.qty ?: 0.0))
                            InfoRow("Buy price", Fmt.price(i.buyPrice))
                            InfoRow("Invested", Fmt.price(i.invested))
                            InfoRow("Current value", Fmt.price(i.holdingValue))
                            InfoRow("Profit / loss", Fmt.signed(i.pnl) + "  (" + Fmt.pct(i.pnlPct) + ")", gainColor(i.pnl))
                        } else {
                            Text("Tap Edit and enter your buy price and quantity to see your own profit or loss.", fontSize = 12.sp, color = onSurfaceSoft)
                        }
                    }
                }

                // Alerts
                if (i.alertAbove != null || i.alertBelow != null) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Price alerts", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Spacer(Modifier.height(6.dp))
                            if (i.alertAbove != null) InfoRow("Notify when above", Fmt.price(i.alertAbove))
                            if (i.alertBelow != null) InfoRow("Notify when below", Fmt.price(i.alertBelow))
                            Text("Checked every minute while the app is open, and about every 15 minutes in market hours when it is closed. Short spikes can be missed.", fontSize = 11.sp, color = onSurfaceSoft)
                        }
                    }
                }

                // 52-week high / low (since listing)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("52-week high / low (since listing)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.height(8.dp))
                        when (vm.rangeState) {
                            1 -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            3 -> {
                                InfoRow("High", Fmt.price(vm.rangeHigh))
                                InfoRow("Low", Fmt.price(vm.rangeLow))
                                Text("Updated each time you open this page.", fontSize = 11.sp, color = onSurfaceSoft)
                            }
                            else -> Text("Not available right now. Refresh prices and try again.", fontSize = 12.sp, color = onSurfaceSoft)
                        }
                    }
                }

                // Day-1 and milestones
                if (vm.historyState == 3) {
                    val ld = parseDate(i.listingDate)
                    val day1 = vm.history.firstOrNull { it.date == ld }
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Performance after listing", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Spacer(Modifier.height(6.dp))
                            if (day1 != null) {
                                InfoRow("Day 1 range", "${Fmt.priceShort(day1.low)} – ${Fmt.priceShort(day1.high)}")
                                InfoRow("Day 1 close", Fmt.price(day1.close) + "  (" + Fmt.pct(day1.close * i.shareFactor / i.issuePrice - 1) + ")")
                            }
                            milestoneGains(i, vm.history).forEach { (label, g) ->
                                InfoRow("After $label", Fmt.pct(g), gainColor(g))
                            }
                            Text("Gain vs IPO price. “–” means that date hasn't been reached yet.", fontSize = 11.sp, color = onSurfaceSoft)
                        }
                    }
                }

                // Lock-in (approximate)
                val lock = anchorLockIns(i)
                if (lock != null) {
                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Anchor lock-in (approximate)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Spacer(Modifier.height(6.dp))
                            InfoRow("50% of anchor shares free", "≈ " + Fmt.date(lock.first))
                            InfoRow("Rest of anchor shares free", "≈ " + Fmt.date(lock.second))
                            Text(
                                "Estimated from the listing date (30 and 90 days after allotment). Promoter and pre-IPO lock-ins differ; check the prospectus.",
                                fontSize = 11.sp, color = onSurfaceSoft
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { uri.openUri(finUrl) }, modifier = Modifier.weight(1f)) { Text("Financials") }
                Button(onClick = { uri.openUri(newsUrl) }, modifier = Modifier.weight(1f)) { Text("News") }
            }
            if (i.isListed && i.symbol.isNotBlank()) {
                OutlinedButton(onClick = { uri.openUri("$finUrl#chart") }, modifier = Modifier.fillMaxWidth()) { Text("Delivery % (end of day)") }
                Text("Opens the Screener.in chart. Tap a past day on the chart to see its delivery % (DEL). No DEL shown? The stock may be in the trade-for-trade segment, where all trades are delivery.", fontSize = 11.sp, color = onSurfaceSoft)
            }
            OutlinedButton(onClick = { vm.refreshOne(i.id) }, enabled = !vm.refreshing, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (vm.refreshing) "Updating…" else if (i.isListed) "Refresh CMP" else "Check if listed")
            }

            Text("Latest news", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            when (vm.newsState) {
                1 -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                2 -> Text("Couldn't load headlines. Use the News button.", fontSize = 13.sp)
                3 -> if (vm.news.isEmpty()) Text("No headlines found.", fontSize = 13.sp) else vm.news.forEach { n ->
                    Card(Modifier.fillMaxWidth().clickable { uri.openUri(n.link) }) {
                        Column(Modifier.padding(12.dp)) {
                            Text(n.title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                listOf(n.source, n.date).filter { it.isNotBlank() }.joinToString(" · "),
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { edit = true }, modifier = Modifier.weight(1f)) { Text("Edit") }
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) { Text("Delete", color = LossRed) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (edit) {
        IpoFormDialog(initial = i, defaultUpcoming = false, onDismiss = { edit = false }, onNeedNotif = requestNotif, onSave = { vm.upsert(it); edit = false })
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${i.name}?") },
            text = { Text("This removes it from your list. “Restore sheet data” in the menu brings back the original sheet IPOs.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(i.id) }) { Text("Delete", color = LossRed) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), fontSize = 14.sp)
        Text(value, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = valueColor, textAlign = TextAlign.End, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
fun PriceChart(candles: List<Candle>, issue: Double, factor: Double) {
    val vals = candles.map { it.close * factor }
    val lo = minOf(vals.min(), issue)
    val hi = maxOf(vals.max(), issue)
    val lineColor = if (vals.last() >= issue) GainGreen else LossRed
    val axis = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
    Canvas(Modifier.fillMaxWidth().height(170.dp)) {
        val w = size.width
        val h = size.height
        val span = if (hi - lo <= 0.0) 1.0 else hi - lo
        val usable = (h - 16f).toDouble()
        fun y(v: Double): Float = (h - ((v - lo) / span * usable + 8.0)).toFloat()
        val path = Path()
        vals.forEachIndexed { idx, v ->
            val x = if (vals.size == 1) w / 2f else w * idx / (vals.size - 1).toFloat()
            if (idx == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
        }
        drawPath(path, lineColor, style = Stroke(width = 3f))
        val iy = y(issue)
        drawLine(axis, Offset(0f, iy), Offset(w, iy), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
    }
}

// ───────────────────────── Add / Edit dialog ─────────────────────────

@Composable
fun IpoFormDialog(
    initial: Ipo?,
    defaultUpcoming: Boolean,
    onDismiss: () -> Unit,
    onNeedNotif: () -> Unit,
    onSave: (Ipo) -> Unit
) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var type by remember { mutableStateOf(initial?.type ?: "Equity") }
    var date by remember { mutableStateOf(initial?.listingDate ?: if (defaultUpcoming) LocalDate.now().plusDays(7).toString() else "") }
    var issue by remember { mutableStateOf(initial?.issuePrice?.let { Fmt.plain(it) } ?: "") }
    var listing by remember { mutableStateOf(initial?.listingPrice?.let { Fmt.plain(it) } ?: "") }
    var cmp by remember { mutableStateOf(initial?.cmp?.let { Fmt.plain(it) } ?: "") }
    var symbol by remember { mutableStateOf(initial?.symbol ?: "") }
    var factor by remember { mutableStateOf(initial?.shareFactor?.let { Fmt.plain(it) } ?: "1") }
    var buy by remember { mutableStateOf(initial?.buyPrice?.let { Fmt.plain(it) } ?: "") }
    var qty by remember { mutableStateOf(initial?.qty?.let { Fmt.plain(it) } ?: "") }
    var above by remember { mutableStateOf(initial?.alertAbove?.let { Fmt.plain(it) } ?: "") }
    var below by remember { mutableStateOf(initial?.alertBelow?.let { Fmt.plain(it) } ?: "") }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    fun pickDate() {
        val d = try { LocalDate.parse(date) } catch (e: Exception) { LocalDate.now() }
        DatePickerDialog(ctx, { _, y, m, day -> date = LocalDate.of(y, m + 1, day).toString() }, d.year, d.monthValue - 1, d.dayOfMonth).show()
    }

    fun num(s: String): Double? = s.replace(",", "").trim().toDoubleOrNull()
    val dec = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add IPO" else "Edit IPO") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Company name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Equity", "InvIT", "REIT").forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t) })
                    }
                }
                OutlinedButton(onClick = { pickDate() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (date.isBlank()) "Pick listing / expected date" else "Listing date: " + Fmt.date(date))
                }
                OutlinedTextField(issue, { issue = it }, label = { Text("IPO price (upper band) ₹") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    listing, { listing = it }, label = { Text("Listing price ₹ (leave blank until listed)") }, singleLine = true,
                    supportingText = { Text("Blank = shown under Upcoming and detected automatically after listing.") },
                    keyboardOptions = dec, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(cmp, { cmp = it }, label = { Text("CMP ₹ (optional, manual)") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    symbol, { symbol = it }, label = { Text(if (listing.isBlank()) "NSE symbol (recommended)" else "Price symbol (optional)") },
                    supportingText = { Text("e.g. CARLINDIA.NS, or 543320.BO for BSE. If blank, the app searches by name, which can fail on listing day.") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(factor, { factor = it }, label = { Text("Split/bonus factor (1 = none)") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth())

                Text("My holding (optional)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                OutlinedTextField(buy, { buy = it }, label = { Text("Buy price ₹") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(qty, { qty = it }, label = { Text("Quantity") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth())

                Text("Price alerts (optional)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                OutlinedTextField(above, { above = it }, label = { Text("Notify when price is above ₹") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(below, { below = it }, label = { Text("Notify when price is below ₹") }, singleLine = true, keyboardOptions = dec, modifier = Modifier.fillMaxWidth())

                OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = LossRed, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val iss = num(issue)
                val lp = if (listing.isBlank()) null else num(listing)
                val cm = if (cmp.isBlank()) null else num(cmp)
                val fac = num(factor) ?: 1.0
                val bp = if (buy.isBlank()) null else num(buy)
                val qt = if (qty.isBlank()) null else num(qty)
                val ab = if (above.isBlank()) null else num(above)
                val bl = if (below.isBlank()) null else num(below)
                error = when {
                    name.isBlank() -> "Enter the company name."
                    iss == null || iss <= 0 -> "Enter a valid IPO price."
                    listing.isNotBlank() && lp == null -> "Listing price is not a valid number."
                    cmp.isNotBlank() && cm == null -> "CMP is not a valid number."
                    buy.isNotBlank() && bp == null -> "Buy price is not a valid number."
                    qty.isNotBlank() && qt == null -> "Quantity is not a valid number."
                    above.isNotBlank() && ab == null -> "Alert (above) is not a valid number."
                    below.isNotBlank() && bl == null -> "Alert (below) is not a valid number."
                    date.isBlank() -> "Pick the listing (or expected) date."
                    else -> null
                }
                if (error == null) {
                    val sym = cleanSymbol(symbol)
                    val alertsChanged = ab != initial?.alertAbove || bl != initial?.alertBelow
                    if (ab != null || bl != null) onNeedNotif()
                    onSave(
                        Ipo(
                            id = initial?.id ?: "new",
                            name = name.trim(),
                            type = type,
                            listingDate = date,
                            issuePrice = iss ?: 0.0,
                            listingPrice = lp,
                            cmp = cm,
                            cmpDate = if (cm != null && cm != initial?.cmp) LocalDate.now().toString() else initial?.cmpDate,
                            shareFactor = if (fac > 0) fac else 1.0,
                            note = note.trim(),
                            symbol = sym,
                            autoSymbol = initial != null && sym.isNotBlank() && sym == initial.symbol && initial.autoSymbol,
                            favorite = initial?.favorite ?: false,
                            buyPrice = bp,
                            qty = qt,
                            alertAbove = ab,
                            alertBelow = bl,
                            firedAbove = if (alertsChanged) false else (initial?.firedAbove ?: false),
                            firedBelow = if (alertsChanged) false else (initial?.firedBelow ?: false),
                            autoListed = if (lp != initial?.listingPrice) false else (initial?.autoListed ?: false),
                            dayPct = if (cm == initial?.cmp && sym == initial?.symbol) initial?.dayPct else null
                        )
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ───────────────────────── Settings / About ─────────────────────────

@Composable
fun SettingsDialog(vm: IpoViewModel, requestNotif: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Theme", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("System", "Light", "Dark").forEachIndexed { idx, label ->
                        FilterChip(selected = vm.themeMode == idx, onClick = { vm.setTheme(idx) }, label = { Text(label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Daily closing update", fontWeight = FontWeight.Bold)
                        Text(
                            "Refreshes prices around 4:45 pm IST on trading days, checks your alerts and sends a summary notification.",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                        )
                    }
                    Switch(checked = vm.dailyEnabled, onCheckedChange = { on ->
                        if (on) requestNotif()
                        vm.setDaily(on)
                    })
                }
                Text(
                    "Android may delay background jobs a little, and battery-saver settings on some phones can stop them. Price alerts are checked about every 15 minutes in market hours while the app is closed, and every minute while it is open.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        }
    )
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("About") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painterResource(R.drawable.logo_lockup), contentDescription = "After Listing Tracker [ALT] by stocksstreet", modifier = Modifier.fillMaxWidth())
                Text("Tracks how mainboard IPOs perform after listing: listing price, current price and gain vs IPO price.", fontSize = 13.sp)
                Text(
                    "Prices come from Yahoo Finance's unofficial service and may be delayed or fail. The built-in list covers mainboard IPOs listed from January 2026 onwards. " +
                        "Check the price symbol on each company page. Financials open on screener.in and news comes from Google News. " +
                        "This is not investment advice.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
                Text(androidx.compose.ui.res.stringResource(R.string.app_author), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Contact: " + androidx.compose.ui.res.stringResource(R.string.app_contact), fontSize = 12.sp)
                Text("Version ${BuildConfig.VERSION_NAME}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
        }
    )
}
