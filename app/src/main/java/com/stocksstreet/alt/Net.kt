package com.stocksstreet.alt

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

/** Company name without the bracketed part, e.g. "Oravel Stays (OYO)" -> "Oravel Stays". */
fun baseName(name: String): String = name.substringBefore("(").trim().ifBlank { name }

object Net {
    fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000
        c.readTimeout = 15000
        c.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
        )
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

/** Yahoo Finance unofficial endpoints. They may be delayed or stop working at any time. */
object Yahoo {
    private fun JSONArray.num(k: Int, fallback: Double): Double =
        if (k < length() && !isNull(k)) getDouble(k) else fallback

    fun fetchChart(symbol: String, range: String, from: LocalDate? = null): Chart? {
        // With a start date we ask for an explicit period: for very recent listings Yahoo
        // otherwise returns coarse (monthly) data, which collapses to a single point.
        val span = if (from != null) {
            val p1 = from.minusDays(4).atStartOfDay(IST).toEpochSecond()
            val p2 = System.currentTimeMillis() / 1000 + 2 * 86400
            "period1=$p1&period2=$p2"
        } else "range=$range"
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/${enc(symbol)}?$span&interval=1d"
        val root = JSONObject(Net.get(url))
        val results = root.getJSONObject("chart").optJSONArray("result") ?: return null
        if (results.length() == 0) return null
        return parseChart(results.getJSONObject(0))
    }

    private fun parseChart(r: JSONObject): Chart? {
        val ts = r.optJSONArray("timestamp") ?: return null
        val q = r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0)
        val closes = q.getJSONArray("close")
        val opens = q.optJSONArray("open")
        val highs = q.optJSONArray("high")
        val lows = q.optJSONArray("low")
        val out = ArrayList<Candle>()
        val n = minOf(ts.length(), closes.length())
        for (k in 0 until n) {
            if (closes.isNull(k)) continue
            val c = closes.getDouble(k)
            val o = opens?.num(k, c) ?: c
            val h = highs?.num(k, c) ?: c
            val l = lows?.num(k, c) ?: c
            val date = Instant.ofEpochSecond(ts.getLong(k)).atZone(IST).toLocalDate()
            out.add(Candle(date, o, h, l, c, opened = opens != null && k < opens.length() && !opens.isNull(k)))
        }
        val meta = r.optJSONObject("meta")
        val ftd = meta?.optLong("firstTradeDate", 0L) ?: 0L
        val first = if (ftd > 0) Instant.ofEpochSecond(ftd).atZone(IST).toLocalDate() else null
        val longName = if (meta == null || meta.isNull("longName")) "" else meta.optString("longName", "")
        // Yahoo's own daily change: right even when the previous day is missing from the candles.
        val dayPct = if (meta == null || meta.isNull("regularMarketChangePercent")) null
            else meta.optDouble("regularMarketChangePercent").takeIf { !it.isNaN() }?.div(100)
        return Chart(out, first, longName, dayPct)
    }

    /** 52-week low/high (for stocks listed under a year ago this equals "since listing"). */
    fun fetchRange52(symbol: String): Pair<Double, Double>? {
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/${enc(symbol)}?range=1y&interval=1d"
        val r = JSONObject(Net.get(url)).getJSONObject("chart").optJSONArray("result")?.optJSONObject(0) ?: return null
        val meta = r.optJSONObject("meta")
        val highs = ArrayList<Double>()
        val lows = ArrayList<Double>()
        if (meta != null) {
            for (key in listOf("fiftyTwoWeekHigh", "regularMarketDayHigh")) {
                if (meta.has(key) && !meta.isNull(key)) highs.add(meta.getDouble(key))
            }
            for (key in listOf("fiftyTwoWeekLow", "regularMarketDayLow")) {
                if (meta.has(key) && !meta.isNull(key)) lows.add(meta.getDouble(key))
            }
            if (meta.has("regularMarketPrice") && !meta.isNull("regularMarketPrice")) {
                highs.add(meta.getDouble("regularMarketPrice")); lows.add(meta.getDouble("regularMarketPrice"))
            }
        }
        val q = r.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)
        val hs = q?.optJSONArray("high")
        val ls = q?.optJSONArray("low")
        if (hs != null) {
            for (n in 0 until hs.length()) {
                if (!hs.isNull(n)) highs.add(hs.getDouble(n))
            }
        }
        if (ls != null) {
            for (n in 0 until ls.length()) {
                if (!ls.isNull(n)) lows.add(ls.getDouble(n))
            }
        }
        if (highs.isEmpty() || lows.isEmpty()) return null
        return Pair(lows.min(), highs.max())
    }

    /** Last available daily price. On weekends/holidays this is the previous trading day's close. */
    fun fetchQuote(symbol: String): Quote? {
        val chart = fetchChart(symbol, "5d") ?: return null
        val last = chart.candles.lastOrNull() ?: return null
        return Quote(last.close, last.date, chart.dayPct)
    }

    /** Most symbols Yahoo accepts in one request. */
    const val BATCH = 20

    /** Latest prices of up to [BATCH] symbols in a single request. Symbols Yahoo doesn't return are left out. */
    fun fetchQuotes(symbols: List<String>): Map<String, Quote> {
        val url = "https://query1.finance.yahoo.com/v7/finance/spark?symbols=${enc(symbols.joinToString(","))}&range=5d&interval=1d"
        val arr = JSONObject(Net.get(url)).getJSONObject("spark").optJSONArray("result") ?: return emptyMap()
        val out = HashMap<String, Quote>()
        for (n in 0 until arr.length()) {
            val item = arr.optJSONObject(n) ?: continue
            val chart = try {
                item.optJSONArray("response")?.optJSONObject(0)?.let { parseChart(it) }
            } catch (e: Exception) {
                null
            } ?: continue
            val last = chart.candles.lastOrNull() ?: continue
            out[item.optString("symbol", "")] = Quote(last.close, last.date, chart.dayPct)
        }
        return out
    }

    /** Indian (.NS/.BO) symbols Yahoo returns for a search text, NSE first. */
    private fun search(q: String): List<String> {
        val url = "https://query2.finance.yahoo.com/v1/finance/search?q=${enc(q)}&quotesCount=8&newsCount=0&lang=en-IN&region=IN"
        val arr = JSONObject(Net.get(url)).optJSONArray("quotes") ?: return emptyList()
        val syms = (0 until arr.length()).map { arr.getJSONObject(it).optString("symbol", "") }
        return syms.filter { it.endsWith(".NS") } + syms.filter { it.endsWith(".BO") }
    }

    private fun queries(name: String): List<String> {
        val inside = name.substringAfter("(", "").substringBefore(")").trim()
        return listOf(baseName(name), inside).filter { it.isNotBlank() }.distinct()
    }

    fun findSymbol(name: String): String? {
        for (q in queries(name)) search(q).firstOrNull()?.let { return it }
        return null
    }

    /**
     * Possible symbols for a stock listing about now. On listing day Yahoo often knows only the
     * ticker and not the company name, so the name without "Limited" and its first word are tried
     * too. These are guesses: the caller must check each one.
     */
    fun findNewListingSymbols(name: String): List<String> {
        val short = baseName(name).replace(Regex("(?i)[\\s,]+(limited|ltd)\\.?$"), "").trim()
        val first = firstWord(name).takeIf { it.length >= 4 } ?: ""
        val out = LinkedHashSet<String>()
        for (q in (queries(name) + short + first).filter { it.isNotBlank() }.distinctBy { it.lowercase() }) {
            out.addAll(search(q))
        }
        return out.toList()
    }
}

/** First word of a company name in lower case, letters and digits only. */
fun firstWord(name: String): String =
    baseName(name).split(' ', '-', '.', ',').map { w -> w.lowercase().filter { it.isLetterOrDigit() } }
        .firstOrNull { it.isNotEmpty() && it != "the" } ?: ""

enum class ListingCheck { LISTED, NO_SYMBOL, NOT_TRADING, NETWORK }
class Detection(val result: ListingCheck, val ipo: Ipo? = null)

object Quotes {
    /** For listed IPOs: returns an updated copy with a fresh CMP, or null if nothing could be fetched. */
    fun refresh(i: Ipo): Ipo? {
        try {
            var sym = i.symbol
            var auto = i.autoSymbol
            if (sym.isBlank()) {
                sym = Yahoo.findSymbol(i.name) ?: return null
                auto = true
            }
            val q = Yahoo.fetchQuote(sym) ?: return null
            return withQuote(i, sym, auto, q)
        } catch (e: Exception) {
            return null
        }
    }

    /** Refreshes up to [Yahoo.BATCH] listed IPOs that have a symbol with one request. Keyed by IPO id; may be incomplete. */
    fun refreshBatch(list: List<Ipo>): Map<String, Ipo> {
        val quotes = try {
            Yahoo.fetchQuotes(list.map { it.symbol }.distinct())
        } catch (e: Exception) {
            return emptyMap()
        }
        val out = HashMap<String, Ipo>()
        for (i in list) {
            val q = quotes[i.symbol] ?: continue
            withQuote(i, i.symbol, i.autoSymbol, q)?.let { out[i.id] = it }
        }
        return out
    }

    private fun withQuote(i: Ipo, sym: String, auto: Boolean, q: Quote): Ipo? {
        if (auto && i.issuePrice > 0) {
            val ratio = q.price * i.shareFactor / i.issuePrice
            if (ratio < 0.05 || ratio > 20) return null   // probably matched the wrong company
        }
        return i.copy(symbol = sym, autoSymbol = auto, cmp = q.price, cmpDate = q.date.toString(), dayPct = q.dayPct)
    }

    /**
     * For IPOs not yet listed: checks whether the stock has started trading. If its first trading
     * day is on/after the expected listing date (minus 3 days) and not in the future, the listing
     * date, listing price (day-1 open) and CMP are filled in and the IPO moves to Listed.
     */
    fun detectListing(i: Ipo): Ipo? = checkListing(i).ipo

    /** Same check, but also says why nothing was found. */
    fun checkListing(i: Ipo): Detection {
        val typed = i.symbol.trim()
        val byUser = typed.isNotBlank() && !i.autoSymbol
        val candidates = try {
            when {
                typed.isBlank() -> Yahoo.findNewListingSymbols(i.name)
                typed.endsWith(".NS") -> listOf(typed, typed.removeSuffix(".NS") + ".BO")
                typed.endsWith(".BO") -> listOf(typed)
                else -> listOf("$typed.NS", "$typed.BO")
            }
        } catch (e: Exception) {
            return Detection(ListingCheck.NETWORK)
        }
        if (candidates.isEmpty()) return Detection(ListingCheck.NO_SYMBOL)
        var networkFailed = false
        for (sym in candidates) {
            val chart = try {
                Yahoo.fetchChart(sym, "6mo")
            } catch (e: Exception) {
                // HTTP 404 just means Yahoo has no such symbol (yet).
                if (e.message != "HTTP 404") networkFailed = true
                null
            } ?: continue
            // A guessed symbol must belong to a company whose name starts with the same word.
            if (!byUser && chart.longName.isNotBlank() && firstWord(chart.longName) != firstWord(i.name)) continue
            val hit = listedCopy(i, sym, !byUser, chart)
            if (hit != null) return Detection(ListingCheck.LISTED, hit)
        }
        return Detection(if (networkFailed) ListingCheck.NETWORK else ListingCheck.NOT_TRADING)
    }

    private fun listedCopy(i: Ipo, sym: String, auto: Boolean, chart: Chart): Ipo? {
        val candles = chart.candles
        if (candles.isEmpty()) return null
        val today = LocalDate.now(IST)
        val firstDay: LocalDate = chart.firstTradeDate
            ?: candles.first().date.takeIf { it.isAfter(today.minusDays(170)) }
            ?: return null
        val expected = parseDate(i.listingDate)
        val earliest = (expected ?: today.minusDays(60)).minusDays(3)
        if (firstDay.isBefore(earliest) || firstDay.isAfter(today)) return null
        // No opening price yet means trading has not started.
        val day1 = candles.firstOrNull { it.date == firstDay && it.opened } ?: return null
        val last = candles.last()
        if (i.issuePrice > 0) {
            val ratio = day1.open * i.shareFactor / i.issuePrice
            if (ratio < 0.2 || ratio > 6) return null
        }
        return i.copy(
            symbol = sym, autoSymbol = auto,
            listingDate = firstDay.toString(), listingPrice = day1.open,
            cmp = last.close, cmpDate = last.date.toString(), autoListed = true, dayPct = chart.dayPct
        )
    }
}

object NewsFeed {
    fun fetch(name: String): List<NewsItem> {
        val url = "https://news.google.com/rss/search?q=${enc(baseName(name) + " IPO")}&hl=en-IN&gl=IN&ceid=IN:en"
        val xml = Net.get(url)
        val p = Xml.newPullParser()
        p.setInput(StringReader(xml))
        val out = ArrayList<NewsItem>()
        var inItem = false
        var tag = ""
        var t = ""; var l = ""; var d = ""; var s = ""
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    tag = p.name
                    if (tag == "item") { inItem = true; t = ""; l = ""; d = ""; s = "" }
                }
                XmlPullParser.TEXT -> if (inItem) {
                    when (tag) {
                        "title" -> t += p.text
                        "link" -> l += p.text
                        "pubDate" -> d += p.text
                        "source" -> s += p.text
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "item") {
                        inItem = false
                        if (t.isNotBlank()) out.add(NewsItem(t.trim(), l.trim(), s.trim(), prettyDate(d.trim())))
                    }
                    tag = ""
                }
            }
            ev = p.next()
        }
        return out.take(10)
    }

    private fun prettyDate(s: String): String = try {
        ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME)
            .format(DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH))
    } catch (e: Exception) { "" }
}
