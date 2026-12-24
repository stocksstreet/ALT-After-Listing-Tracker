package com.stocksstreet.alt

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ───────────────────────── Splash ─────────────────────────

@Composable
fun SplashScreen() {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Navy, Color(0xFF16206B)))),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.ic_logo_mark), contentDescription = "After Listing Tracker [ALT] by stocksstreet", modifier = Modifier.size(230.dp))
            Spacer(Modifier.height(28.dp))
            Text("Track every IPO from its listing day", color = Color(0xFFB4BEF0), fontSize = 15.sp)
        }
    }
}

// ───────────────────────── Shared bits ─────────────────────────

@Composable
fun BrandBar(content: @Composable RowScope.() -> Unit) {
    Surface(color = Navy, contentColor = Color.White, shadowElevation = 4.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
fun gainColor(v: Double?): Color = when {
    v == null -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    v >= 0 -> GainGreen
    else -> LossRed
}

@Composable
fun GainPill(v: Double?) {
    val c = gainColor(v)
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.copy(alpha = 0.13f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(Fmt.pct(v), color = c, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
    }
}

// ───────────────────────── Home ─────────────────────────

private val filterLabels = listOf("All", "★ Watchlist", "In profit", "Below IPO price", "Equity", "InvIT", "REIT")

private fun passes(i: Ipo, f: Int): Boolean = when (f) {
    1 -> i.favorite
    2 -> (i.cmpGain ?: -1.0) > 0
    3 -> i.cmp != null && i.cmp * i.shareFactor < i.issuePrice   // below the IPO price
    4 -> i.type == "Equity"
    5 -> i.type == "InvIT"
    6 -> i.type == "REIT"
    else -> true
}

private fun sortIpos(list: List<Ipo>, key: Int, asc: Boolean): List<Ipo> = when (key) {
    1 -> if (asc) list.sortedBy { it.name.lowercase() } else list.sortedByDescending { it.name.lowercase() }
    2 -> {
        val withGain = list.filter { it.cmpGain != null }
        val without = list.filter { it.cmpGain == null }
        (if (asc) withGain.sortedBy { it.cmpGain } else withGain.sortedByDescending { it.cmpGain }) + without
    }
    3 -> {
        val withDay = list.filter { it.dayPct != null }
        val without = list.filter { it.dayPct == null }
        (if (asc) withDay.sortedBy { it.dayPct } else withDay.sortedByDescending { it.dayPct }) + without
    }
    else -> if (asc) list.sortedBy { it.listingDate ?: "" } else list.sortedByDescending { it.listingDate ?: "" }
}

@Composable
fun HomeScreen(vm: IpoViewModel, snack: SnackbarHostState, requestNotif: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortKey by rememberSaveable { mutableIntStateOf(0) }      // 0 date, 1 name, 2 gain vs IPO, 3 day change
    var asc by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    // Back button: first clear the search text (or a filter), so the list returns to normal;
    // only then does Back leave the app.
    val focus = LocalFocusManager.current
    BackHandler(enabled = query.isNotEmpty() || filter != 0) {
        if (query.isNotEmpty()) query = "" else filter = 0
        focus.clearFocus()
    }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) vm.writeTo(uri, vm.backupText(), "Backup saved")
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) vm.writeTo(uri, vm.csvText(), "Spreadsheet (CSV) saved")
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.restore(uri)
    }

    val listed = vm.ipos.filter { it.isListed }
    val upcoming = vm.ipos.filter { !it.isListed }
    val holdings = listed.filter { it.hasHolding }
    val search = { i: Ipo -> query.isBlank() || i.name.contains(query.trim(), ignoreCase = true) }
    val listedRows = sortIpos(listed.filter(search).filter { passes(it, filter) }, sortKey, asc)
    val upcomingRows = upcoming.filter(search).sortedBy { it.listingDate ?: "9999" }
    val holdingRows = holdings.filter(search).sortedByDescending { it.pnlPct ?: -9.0 }

    Scaffold(
        topBar = {
            BrandBar {
                Image(painterResource(R.drawable.ic_logo_mark), contentDescription = null, modifier = Modifier.size(40.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("After Listing Tracker", fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("[ALT]", color = Amber, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("  by stocksstreet", color = Color(0xFFB4BEF0), fontSize = 12.sp)
                    }
                }
                if (vm.refreshing) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                } else {
                    IconButton(onClick = { vm.refreshAll() }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh prices") }
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Menu") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Refresh all prices") }, onClick = { menu = false; vm.refreshAll() })
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; showSettings = true })
                        DropdownMenuItem(text = { Text("Back up data") }, onClick = { menu = false; backupLauncher.launch("ALT_backup.json") })
                        DropdownMenuItem(text = { Text("Restore from backup") }, onClick = { menu = false; restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) })
                        DropdownMenuItem(text = { Text("Export to spreadsheet (CSV)") }, onClick = { menu = false; csvLauncher.launch("ALT_ipos.csv") })
                        DropdownMenuItem(text = { Text("Restore sheet data") }, onClick = { menu = false; confirmReset = true })
                        DropdownMenuItem(text = { Text("About") }, onClick = { menu = false; showAbout = true })
                    }
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add IPO") },
                containerColor = Amber,
                contentColor = Navy
            )
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (vm.refreshing && !vm.quiet) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(vm.progress, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val open = marketHoursNow()
                Text(
                    if (open) "● Market open" else "○ Market closed · last close",
                    fontSize = 11.sp, color = if (open) GainGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text("Updated ${Fmt.stamp(vm.lastRefresh)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Listed (${listed.size})", fontSize = 13.sp) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Upcoming (${upcoming.size})", fontSize = 13.sp) })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Portfolio (${holdings.size})", fontSize = 13.sp) })
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                placeholder = { Text("Search company") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true
            )

            if (tab == 0) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filterLabels.forEachIndexed { idx, label ->
                        FilterChip(selected = filter == idx, onClick = { filter = idx }, label = { Text(label, fontSize = 12.sp) })
                    }
                }
                Spacer(Modifier.height(6.dp))
                TableHeader(
                    sortKey = sortKey,
                    asc = asc,
                    onCompany = {
                        if (sortKey == 0) { sortKey = 1; asc = true }
                        else if (sortKey == 1 && asc) { asc = false }
                        else { sortKey = 0; asc = false }
                    },
                    onDay = {
                        if (sortKey == 3) asc = !asc else { sortKey = 3; asc = false }
                    },
                    onGain = {
                        if (sortKey == 2) asc = !asc else { sortKey = 2; asc = false }
                    }
                )
            }

            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                when (tab) {
                    0 -> {
                        if (query.isBlank() && filter == 0) item { SummaryCard(listed) }
                        if (listedRows.isEmpty()) item { EmptyNote(if (filter == 1) "Your watchlist is empty.\nTap the ★ next to a company to add it." else "No matches.") }
                        items(listedRows, key = { it.id }) { i ->
                            IpoRow(i, onFav = { vm.toggleFavorite(i.id) }) { vm.selectedId = i.id }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        }
                    }
                    1 -> {
                        item {
                            Text(
                                "Add an IPO before it lists (name, IPO price, expected date). On every refresh the app checks whether it has started trading and, if so, moves it to Listed with its listing date and price.",
                                fontSize = 12.sp, modifier = Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                            )
                        }
                        if (upcomingRows.isEmpty()) item { EmptyNote("No upcoming IPOs yet.\nTap “Add IPO” to track one.") }
                        items(upcomingRows, key = { it.id }) { i ->
                            UpcomingRow(i) { vm.selectedId = i.id }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        }
                    }
                    else -> {
                        if (holdings.isNotEmpty()) item { PortfolioSummary(holdings) }
                        if (holdingRows.isEmpty()) item { EmptyNote("No holdings yet.\nOpen a listed IPO, tap Edit and enter your buy price and quantity.") }
                        items(holdingRows, key = { it.id }) { i ->
                            HoldingRow(i) { vm.selectedId = i.id }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        IpoFormDialog(
            initial = null,
            defaultUpcoming = tab == 1,
            onDismiss = { showAdd = false },
            onNeedNotif = requestNotif,
            onSave = { vm.upsert(it.copy(id = vm.newId())); showAdd = false; tab = if (it.isListed) 0 else 1 }
        )
    }
    if (showAbout) AboutDialog { showAbout = false }
    if (showSettings) SettingsDialog(vm, requestNotif) { showSettings = false }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Restore sheet data?") },
            text = { Text("This removes the IPOs you added and any edits (watchlist, holdings, alerts) and brings back the original list from the sheet.") },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetToSheet() }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    )
}

@Composable
private fun TableHeader(sortKey: Int, asc: Boolean, onCompany: () -> Unit, onDay: () -> Unit, onGain: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val plain = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    val companyLabel = when {
        sortKey == 1 && asc -> "Company · A–Z"
        sortKey == 1 -> "Company · Z–A"
        else -> "Company · Latest"
    }
    val gainLabel = when {
        sortKey == 2 && asc -> "Gain\nvs IPO ▲"
        sortKey == 2 -> "Gain\nvs IPO ▼"
        else -> "Gain\nvs IPO ↕"
    }
    val dayLabel = when {
        sortKey == 3 && asc -> "CMP\nday ▲"
        sortKey == 3 -> "CMP\nday ▼"
        else -> "CMP\nday ↕"
    }
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                companyLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (sortKey < 2) primary else plain,
                modifier = Modifier.weight(0.40f).clickable(onClick = onCompany)
            )
            Text("Listed", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = plain, textAlign = TextAlign.End, modifier = Modifier.weight(0.19f))
            Text(
                dayLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (sortKey == 3) primary else plain,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.19f).clickable(onClick = onDay).padding(vertical = 2.dp)
            )
            Text(
                gainLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (sortKey == 2) primary else plain,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.22f).clickable(onClick = onGain).padding(vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun SummaryCard(listed: List<Ipo>) {
    val lg = listed.mapNotNull { it.listingGain }
    val cg = listed.mapNotNull { it.cmpGain }
    Card(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("Listed", "${listed.size}")
                Stat("Avg listing gain", Fmt.pct(if (lg.isEmpty()) null else lg.average()))
                Stat("In profit at CMP", "${cg.count { it > 0 }}/${cg.size}")
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Gain vs IPO = CMP vs the IPO price. The small % under CMP is the last trading day’s change. Tap either header to sort.",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun PortfolioSummary(h: List<Ipo>) {
    val invested = h.sumOf { it.invested ?: 0.0 }
    val value = h.sumOf { it.holdingValue ?: 0.0 }
    val pnl = value - invested
    val pct = if (invested > 0) pnl / invested else null
    Card(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Row(Modifier.padding(14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("Invested", Fmt.priceShort(invested))
            Stat("Value", Fmt.priceShort(value))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(Fmt.signed(pnl), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = gainColor(pnl))
                Text("P&L ${Fmt.pct(pct)}", fontSize = 11.sp, color = gainColor(pnl))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
    }
}

@Composable
private fun IpoRow(i: Ipo, onFav: () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(Modifier.weight(0.40f), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onFav, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.Star, contentDescription = "Watchlist",
                    tint = if (i.favorite) Amber else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(Modifier.padding(start = 2.dp, end = 4.dp)) {
                Text(i.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${Fmt.shortDate(i.listingDate)} · IPO ${Fmt.priceShort(i.issuePrice)}",
                    fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        }
        Column(Modifier.weight(0.19f), horizontalAlignment = Alignment.End) {
            Text(Fmt.priceShort(i.listingPrice), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Fmt.pct(i.listingGain), fontSize = 10.sp, color = gainColor(i.listingGain), maxLines = 1)
        }
        Column(Modifier.weight(0.19f), horizontalAlignment = Alignment.End) {
            Text(Fmt.priceShort(i.cmp), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (i.dayPct != null) Text(Fmt.pct(i.dayPct), fontSize = 10.sp, color = gainColor(i.dayPct), maxLines = 1)
        }
        Box(Modifier.weight(0.22f), contentAlignment = Alignment.CenterEnd) { GainPill(i.cmpGain) }
    }
}

@Composable
private fun UpcomingRow(i: Ipo, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(i.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "${i.type} · Expected listing ${Fmt.date(i.listingDate)}",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Text(upcomingHint(i), fontSize = 11.sp, color = if (i.symbol.isBlank()) Amber else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.priceShort(i.issuePrice), fontWeight = FontWeight.Bold)
            Text("IPO price", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun HoldingRow(i: Ipo, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(i.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "${Fmt.plain(i.qty ?: 0.0)} × ${Fmt.priceShort(i.buyPrice)}  →  value ${Fmt.priceShort(i.holdingValue)}",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.signed(i.pnl), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = gainColor(i.pnl))
            GainPill(i.pnlPct)
        }
    }
}
