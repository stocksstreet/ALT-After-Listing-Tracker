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
        val r = results.getJSONObject(0)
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
            out.add(Candle(date, o, h, l, c))
        }
        val ftd = r.optJSONObject("meta")?.optLong("firstTradeDate", 0L) ?: 0L
        val first = if (ftd > 0) Instant.ofEpochSecond(ftd).atZone(IST).toLocalDate() else null
        return Chart(out, first)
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
        val last = fetchChart(symbol, "5d")?.candles?.lastOrNull() ?: return null
        return Quote(last.close, last.date)
    }

    fun findSymbol(name: String): String? {
        val inside = name.substringAfter("(", "").substringBefore(")").trim()
        val queries = listOf(baseName(name), inside).filter { it.isNotBlank() }.distinct()
        for (q in queries) {
            val url = "https://query2.finance.yahoo.com/v1/finance/search?q=${enc(q)}&quotesCount=8&newsCount=0&lang=en-IN&region=IN"
            val arr = JSONObject(Net.get(url)).optJSONArray("quotes") ?: continue
            var bse: String? = null
            for (k in 0 until arr.length()) {
                val sym = arr.getJSONObject(k).optString("symbol", "")
                if (sym.endsWith(".NS")) return sym
                if (sym.endsWith(".BO") && bse == null) bse = sym
            }
            if (bse != null) return bse
        }
        return null
    }
}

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
            if (auto && i.issuePrice > 0) {
                val ratio = q.price * i.shareFactor / i.issuePrice
                if (ratio < 0.05 || ratio > 20) return null   // probably matched the wrong company
            }
            return i.copy(symbol = sym, autoSymbol = auto, cmp = q.price, cmpDate = q.date.toString())
        } catch (e: Exception) {
            return null
        }
    }

    /**
     * For IPOs not yet listed: checks whether the stock has started trading. If its first trading
     * day is on/after the expected listing date (minus 3 days) and not in the future, the listing
     * date, listing price (day-1 open) and CMP are filled in and the IPO moves to Listed.
     */
    fun detectListing(i: Ipo): Ipo? {
        try {
            var sym = i.symbol
            var auto = i.autoSymbol
            if (sym.isBlank()) {
                sym = Yahoo.findSymbol(i.name) ?: return null
                auto = true
            }
            val chart = Yahoo.fetchChart(sym, "6mo") ?: return null
            val candles = chart.candles
            if (candles.isEmpty()) return null
            val today = java.time.LocalDate.now(IST)
            val firstDay: LocalDate = chart.firstTradeDate
                ?: candles.first().date.takeIf { it.isAfter(today.minusDays(170)) }
                ?: return null
            val expected = parseDate(i.listingDate)
            val earliest = (expected ?: today.minusDays(60)).minusDays(3)
            if (firstDay.isBefore(earliest) || firstDay.isAfter(today)) return null
            val day1 = candles.firstOrNull { it.date == firstDay } ?: return null
            val last = candles.last()
            if (i.issuePrice > 0) {
                val ratio = day1.open * i.shareFactor / i.issuePrice
                if (ratio < 0.2 || ratio > 6) return null
            }
            return i.copy(
                symbol = sym, autoSymbol = auto,
                listingDate = firstDay.toString(), listingPrice = day1.open,
                cmp = last.close, cmpDate = last.date.toString(), autoListed = true
            )
        } catch (e: Exception) {
            return null
        }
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
