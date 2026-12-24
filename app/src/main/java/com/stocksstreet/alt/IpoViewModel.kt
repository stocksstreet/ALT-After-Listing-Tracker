package com.stocksstreet.alt

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

class IpoViewModel(app: Application) : AndroidViewModel(app) {
    private val store = IpoStore(app)

    var ipos by mutableStateOf(store.load())
        private set
    var selectedId by mutableStateOf<String?>(null)
    var refreshing by mutableStateOf(false)
        private set
    var progress by mutableStateOf("")
        private set
    var quiet by mutableStateOf(false)      // true for automatic refreshes (no progress bar)
        private set
    var status by mutableStateOf<String?>(null)
    var lastRefresh by mutableStateOf(store.lastRefresh)
        private set

    var themeMode by mutableStateOf(store.themeMode)
        private set
    var dailyEnabled by mutableStateOf(store.dailyEnabled)
        private set

    var news by mutableStateOf<List<NewsItem>>(emptyList())
        private set
    var newsState by mutableStateOf(0)      // 0 idle, 1 loading, 2 error, 3 done
        private set
    private var newsFor: String? = null

    var history by mutableStateOf<List<Candle>>(emptyList())
        private set
    var rangeLow by mutableStateOf<Double?>(null)
    var rangeHigh by mutableStateOf<Double?>(null)
    var rangeState by mutableStateOf(0)   // 0 idle, 1 loading, 2 unavailable, 3 done
    var historyState by mutableStateOf(0)   // 0 idle, 1 loading, 2 no data, 3 done, 4 no symbol
        private set
    private var historyFor: String? = null


    init {
        Notifier.ensureChannel(app)
        if (store.dailyEnabled) Scheduler.apply(app, true, keepExisting = true)
        syncAlerts()
    }

    /** Called when the app returns to the foreground (the background job may have updated the file). */
    fun reload() {
        if (!refreshing) {
            ipos = store.load()
            lastRefresh = store.lastRefresh
        }
    }

    private var alertsOn: Boolean? = null

    /** Starts or stops the 15-minute background alert checks to match the saved alerts. */
    private fun syncAlerts() {
        val needed = ipos.any { it.hasAlert }
        if (needed != alertsOn) {
            alertsOn = needed
            Scheduler.applyAlerts(getApplication<Application>(), needed)
        }
    }

    private var loop: Job? = null
    private var lastAttempt = 0L
    private var failStreak = 0

    /**
     * Keeps prices fresh while the app is on screen: refreshes right away if the data is stale,
     * then a minute after the last refresh ended during market hours (Mon-Fri 9:15-15:30 IST).
     * Stops when the app is hidden.
     */
    fun startAutoRefresh() {
        AppState.visible = true
        reload()   // the background check may have updated the saved prices and alerts
        loop?.cancel()
        loop = viewModelScope.launch {
            val age = System.currentTimeMillis() - lastAttempt
            val staleAfter = if (marketHoursNow()) 60_000L else 30 * 60_000L
            if (age > staleAfter) refreshAll(silent = true)
            while (true) {
                delay(15_000L)
                checkDueListings()
                // 1 minute normally; backs off (2, 3, 4, 5 min) if prices keep failing, e.g. rate limiting.
                val every = 60_000L * (1 + failStreak.coerceAtMost(4))
                if (marketHoursNow() && !refreshing && System.currentTimeMillis() - lastAttempt >= every) {
                    refreshAll(silent = true)
                }
            }
        }
    }

    private var lastListingCheck = 0L
    private var checkingListings = false

    /**
     * Upcoming IPOs whose expected listing date has arrived are checked every 30 seconds in market
     * hours, separately from the full price refresh, so a new listing shows up quickly.
     */
    private fun checkDueListings() {
        if (checkingListings || refreshing || !marketHoursNow()) return
        if (System.currentTimeMillis() - lastListingCheck < 30_000L) return
        val today = LocalDate.now(IST)
        val due = ipos.filter { i ->
            val d = parseDate(i.listingDate)
            !i.isListed && d != null && !d.isAfter(today) && d.isAfter(today.minusDays(7))
        }
        if (due.isEmpty()) return
        lastListingCheck = System.currentTimeMillis()
        checkingListings = true
        viewModelScope.launch {
            try {
                val res = Refresher.run(due)
                if (res.isNotEmpty()) {
                    // Skip anything edited, deleted or already moved while the check was running.
                    val fresh = res.filter { (id, _) -> ipos.any { it.id == id && !it.isListed } }
                    ipos = Refresher.merge(ipos, fresh)
                    store.save(ipos)
                    if (fresh.isNotEmpty()) status = "Now listed: " + fresh.values.joinToString { it.name } + ". Check the details."
                }
            } finally {
                checkingListings = false
            }
        }
    }

    fun stopAutoRefresh() {
        AppState.visible = false
        loop?.cancel()
        loop = null
    }

    fun upsert(i: Ipo) {
        ipos = if (ipos.any { it.id == i.id }) ipos.map { if (it.id == i.id) i else it } else listOf(i) + ipos
        store.save(ipos)
        syncAlerts()
    }

    fun toggleFavorite(id: String) {
        ipos = ipos.map { if (it.id == id) it.copy(favorite = !it.favorite) else it }
        store.save(ipos)
    }

    fun delete(id: String) {
        ipos = ipos.filter { it.id != id }
        store.save(ipos)
        syncAlerts()
        if (selectedId == id) selectedId = null
    }

    fun resetToSheet() {
        store.reset()
        ipos = store.seed()
        syncAlerts()
        lastRefresh = 0L
        selectedId = null
        status = "Restored the original sheet data"
    }

    fun setTheme(mode: Int) {
        themeMode = mode
        store.themeMode = mode
    }

    fun setDaily(enabled: Boolean) {
        dailyEnabled = enabled
        store.dailyEnabled = enabled
        Scheduler.apply(getApplication<Application>(), enabled)
        status = if (enabled) "Daily update on (about 4:45 pm IST on trading days)" else "Daily update off"
    }

    fun refreshAll(silent: Boolean = false) {
        if (refreshing) return
        viewModelScope.launch {
            refreshing = true
            quiet = silent
            lastAttempt = System.currentTimeMillis()
            val base = ipos
            progress = "Updating 0/${base.size}"
            val res = Refresher.run(base) { done, total -> progress = "Updating $done/$total" }
            failStreak = if (res.isEmpty() && base.isNotEmpty()) failStreak + 1 else 0
            val before = ipos.associateBy { it.id }
            var merged = Refresher.merge(ipos, res)
            merged = Alerts.check(getApplication<Application>(), merged)
            ipos = merged
            store.save(ipos)
            if (res.isNotEmpty()) {
                store.lastRefresh = System.currentTimeMillis()
                lastRefresh = store.lastRefresh
            }
            val newlyListed = merged.filter { it.isListed && before[it.id]?.isListed == false }
            val listedTargets = base.count { it.isListed }
            val updated = res.values.count { it.isListed }
            lastAttempt = System.currentTimeMillis()   // the next automatic refresh counts from the end
            refreshing = false
            quiet = false
            progress = ""
            status = when {
                newlyListed.isNotEmpty() ->
                    "Now listed: " + newlyListed.joinToString { it.name } + ". Check the details."
                silent -> null
                res.isEmpty() -> if (silent) null else "Couldn't fetch prices. Check your internet. Showing saved prices."
                updated < listedTargets -> "Updated $updated of $listedTargets prices. Open an IPO and set its symbol where missing."
                else -> "All $listedTargets prices updated"
            }
        }
    }

    fun refreshOne(id: String) {
        val i = ipos.firstOrNull { it.id == id } ?: return
        if (refreshing) return
        viewModelScope.launch {
            refreshing = true
            progress = "Updating…"
            val check = if (i.isListed) null else withContext(Dispatchers.IO) { Quotes.checkListing(i) }
            val r = if (i.isListed) withContext(Dispatchers.IO) { Quotes.refresh(i) } else check?.ipo
            if (r != null) {
                ipos = ipos.map { cur ->
                    if (cur.id == id) cur.copy(
                        cmp = r.cmp, cmpDate = r.cmpDate, symbol = r.symbol, autoSymbol = r.autoSymbol,
                        listingDate = r.listingDate, listingPrice = r.listingPrice, autoListed = r.autoListed,
                        dayPct = r.dayPct
                    ) else cur
                }
            }
            status = when {
                r == null && i.isListed -> "Couldn't get a price. Use Edit to set the symbol (e.g. NAME.NS)."
                check?.result == ListingCheck.NO_SYMBOL ->
                    "Couldn't find this company on Yahoo. Check the spelling, or use Edit to set the NSE symbol (e.g. NAME.NS)."
                check?.result == ListingCheck.NETWORK -> "Couldn't reach Yahoo. Check your internet and try again."
                r == null -> "No trades yet for this stock. If it has listed, check the symbol and expected date in Edit."
                !i.isListed -> "Detected as listed. Moved to the Listed tab."
                else -> "Price updated"
            }
            ipos = Alerts.check(getApplication<Application>(), ipos)
            store.save(ipos)
            refreshing = false
            progress = ""
        }
    }

    fun loadNews(i: Ipo) {
        if (newsFor == i.id && newsState == 3) return
        newsFor = i.id
        newsState = 1
        news = emptyList()
        viewModelScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { NewsFeed.fetch(i.name) }
                if (newsFor == i.id) { news = r; newsState = 3 }
            } catch (e: Exception) {
                if (newsFor == i.id) newsState = 2
            }
        }
    }

    fun loadHistory(i: Ipo) {
        val key = i.id + "|" + i.symbol
        if (i.isListed && i.symbol.isNotBlank()) {
            rangeState = 1
            viewModelScope.launch {
                val rr = try { withContext(Dispatchers.IO) { Yahoo.fetchRange52(i.symbol) } } catch (e: Exception) { null }
                if (i.id + "|" + i.symbol == key) {
                    // Include the saved listing and current prices so the range is never narrower than known data.
                    val known = listOfNotNull(i.listingPrice, i.cmp?.let { it * i.shareFactor })
                    if (rr != null) {
                        rangeLow = (listOf(rr.first * i.shareFactor) + known).min()
                        rangeHigh = (listOf(rr.second * i.shareFactor) + known).max()
                        rangeState = 3
                    } else if (known.isNotEmpty()) {
                        rangeLow = known.min(); rangeHigh = known.max(); rangeState = 3
                    } else rangeState = 2
                }
            }
        }
        if (!i.isListed || i.symbol.isBlank()) {
            historyFor = key
            history = emptyList()
            historyState = if (i.isListed) 4 else 0
            return
        }
        if (historyFor == key && historyState == 3) return
        historyFor = key
        historyState = 1
        history = emptyList()
        viewModelScope.launch {
            try {
                val ld = parseDate(i.listingDate)
                val all = withContext(Dispatchers.IO) {
                    // Try several ways to get daily candles; some tickers answer only one of them.
                    val syms = buildList {
                        add(i.symbol)
                        if (i.symbol.endsWith(".NS")) add(i.symbol.removeSuffix(".NS") + ".BO")
                        else if (i.symbol.endsWith(".BO")) add(i.symbol.removeSuffix(".BO") + ".NS")
                    }
                    var best: List<Candle> = emptyList()
                    loop@ for (sym in syms) {
                        for (attempt in 0..3) {
                            val c = try {
                                when (attempt) {
                                    0 -> Yahoo.fetchChart(sym, "2y", ld)
                                    1 -> Yahoo.fetchChart(sym, "3mo")
                                    2 -> Yahoo.fetchChart(sym, "1mo")
                                    else -> Yahoo.fetchChart(sym, "max")
                                }
                            } catch (e: Exception) { null }
                            var list = c?.candles ?: emptyList()
                            if (ld != null) list = list.filter { !it.date.isBefore(ld) }
                            if (list.size > best.size) best = list
                            if (best.size >= 2) break@loop
                        }
                    }
                    best
                }
                if (historyFor == key) {
                    history = all
                    historyState = if (history.isEmpty()) 2 else 3
                }
            } catch (e: Exception) {
                if (historyFor == key) historyState = 2
            }
        }
    }

    // ── Backup / restore / export ──

    fun backupText(): String = store.toJsonText(ipos)

    fun csvText(): String {
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        fun n(v: Double?) = if (v == null) "" else Fmt.plain(v)
        fun p(v: Double?) = if (v == null) "" else String.format(Locale.US, "%.2f", v * 100)
        val sb = StringBuilder("Company,Type,Listing date,IPO price,Listing price,Listing gain %,CMP,CMP date,Day change %,Gain at CMP %,Symbol,Watchlist,Buy price,Qty,P&L\n")
        ipos.forEach { i ->
            sb.append(
                listOf(
                    q(i.name), i.type, i.listingDate ?: "", n(i.issuePrice), n(i.listingPrice), p(i.listingGain),
                    n(i.cmp), i.cmpDate ?: "", p(i.dayPct), p(i.cmpGain), i.symbol, if (i.favorite) "yes" else "",
                    n(i.buyPrice), n(i.qty), n(i.pnl)
                ).joinToString(",")
            ).append("\n")
        }
        return sb.toString()
    }

    fun writeTo(uri: Uri, content: String, doneMessage: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)!!.use { it.write(content.toByteArray()) }
                }
                status = doneMessage
            } catch (e: Exception) {
                status = "Couldn't save the file"
            }
        }
    }

    fun restore(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                }
                val list = store.fillSymbols(store.parse(text))
                if (list.isEmpty()) throw IllegalArgumentException("empty")
                ipos = list
                store.save(list)
                syncAlerts()
                selectedId = null
                status = "Restored ${list.size} IPOs from the backup"
            } catch (e: Exception) {
                status = "That file isn't a valid ALT backup"
            }
        }
    }

    fun newId(): String = "u" + System.currentTimeMillis()
}
