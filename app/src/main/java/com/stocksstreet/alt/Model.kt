package com.stocksstreet.alt

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

val IST: ZoneId = ZoneId.of("Asia/Kolkata")

fun parseDate(s: String?): LocalDate? = try {
    if (s == null) null else LocalDate.parse(s)
} catch (e: Exception) {
    null
}

data class Ipo(
    val id: String,
    val name: String,
    val type: String = "Equity",
    val listingDate: String?,          // yyyy-MM-dd (expected date while upcoming)
    val issuePrice: Double,
    val listingPrice: Double?,         // null = not listed yet (Upcoming)
    val cmp: Double?,
    val cmpDate: String?,              // date of the price; null = sheet snapshot
    val shareFactor: Double = 1.0,     // split/bonus adjustment
    val note: String = "",
    val symbol: String = "",           // Yahoo symbol, e.g. TCS.NS
    val autoSymbol: Boolean = false,
    val favorite: Boolean = false,
    val buyPrice: Double? = null,
    val qty: Double? = null,
    val alertAbove: Double? = null,
    val alertBelow: Double? = null,
    val firedAbove: Boolean = false,
    val firedBelow: Boolean = false,
    val autoListed: Boolean = false,   // listing date/price were detected automatically
    val dayPct: Double? = null         // change vs the previous close on cmpDate (0.05 = +5%)
) {
    val isListed: Boolean get() = listingPrice != null
    val listingGain: Double? get() = listingPrice?.let { if (issuePrice > 0) it / issuePrice - 1 else null }
    val cmpGain: Double? get() = cmp?.let { if (issuePrice > 0) it * shareFactor / issuePrice - 1 else null }

    /** Change in rupees vs the previous close, or null if Yahoo gave no daily change. */
    val dayChange: Double? get() {
        val c = cmp
        val d = dayPct
        return if (c != null && d != null && d > -1) c - c / (1 + d) else null
    }

    val hasAlert: Boolean get() = alertAbove != null || alertBelow != null

    val hasHolding: Boolean get() = (buyPrice ?: 0.0) > 0 && (qty ?: 0.0) > 0
    val invested: Double? get() = if (hasHolding) (buyPrice ?: 0.0) * (qty ?: 0.0) else null
    val holdingValue: Double? get() = if (hasHolding && cmp != null) cmp * (qty ?: 0.0) * shareFactor else null
    val pnl: Double? get() {
        val v = holdingValue
        val inv = invested
        return if (v != null && inv != null) v - inv else null
    }
    val pnlPct: Double? get() {
        val p = pnl
        val inv = invested
        return if (p != null && inv != null && inv > 0) p / inv else null
    }
}

data class NewsItem(val title: String, val link: String, val source: String, val date: String)
data class Quote(val price: Double, val date: LocalDate, val dayPct: Double? = null)
data class Candle(val date: LocalDate, val open: Double, val high: Double, val low: Double, val close: Double, val opened: Boolean = true)
data class Chart(val candles: List<Candle>, val firstTradeDate: LocalDate?, val longName: String = "", val dayPct: Double? = null)

object Fmt {
    private val nf: NumberFormat = NumberFormat.getNumberInstance(Locale("en", "IN")).apply {
        minimumFractionDigits = 2; maximumFractionDigits = 2
    }
    private val nfShort: NumberFormat = NumberFormat.getNumberInstance(Locale("en", "IN")).apply {
        minimumFractionDigits = 0; maximumFractionDigits = 2
    }
    private val dmy = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
    private val dm = DateTimeFormatter.ofPattern("dd MMM yy", Locale.ENGLISH)
    private val stampFmt = DateTimeFormatter.ofPattern("dd MMM, HH:mm", Locale.ENGLISH)

    fun price(v: Double?): String = if (v == null) "–" else "₹" + nf.format(v)
    fun priceShort(v: Double?): String = if (v == null) "–" else "₹" + nfShort.format(v)
    fun signed(v: Double?): String =
        if (v == null) "–" else (if (v >= 0) "+" else "-") + "₹" + nfShort.format(abs(v))
    fun pct(v: Double?): String = if (v == null) "–" else String.format(Locale.US, "%+.1f%%", v * 100)
    fun date(s: String?): String = parseDate(s)?.format(dmy) ?: "–"
    fun date(d: LocalDate?): String = d?.format(dmy) ?: "–"
    fun shortDate(s: String?): String = parseDate(s)?.format(dm) ?: "–"
    fun plain(v: Double): String = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
    fun stamp(ms: Long): String =
        if (ms <= 0) "never" else Instant.ofEpochMilli(ms).atZone(IST).format(stampFmt)
}

/** NSE/BSE cash market hours, Mon–Fri 9:15–15:30 IST. Exchange holidays are not tracked. */
fun marketHoursNow(): Boolean {
    val now = ZonedDateTime.now(IST)
    if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return false
    val t = now.toLocalTime()
    return !t.isBefore(LocalTime.of(9, 15)) && t.isBefore(LocalTime.of(15, 30))
}

/** Tidies a typed symbol: "carlindia" becomes "CARLINDIA.NS" and a BSE number "545077" becomes "545077.BO". */
fun cleanSymbol(typed: String): String {
    val s = typed.trim().uppercase()
    return when {
        s.isEmpty() || s.endsWith(".NS") || s.endsWith(".BO") -> s
        s.all { it.isDigit() } -> "$s.BO"
        else -> "$s.NS"
    }
}

/** What an upcoming IPO needs from the user. Mainboard stocks start trading at 10:00 IST on listing day. */
fun upcomingHint(i: Ipo, now: ZonedDateTime = ZonedDateTime.now(IST)): String {
    val day = parseDate(i.listingDate)
    val due = day != null && !now.isBefore(day.atTime(10, 5).atZone(IST))
    return when {
        due && i.symbol.isBlank() -> "Not detected yet. Tap Edit and add the exact NSE symbol."
        due -> "Not detected yet. Check the symbol ${i.symbol} and the expected date."
        i.symbol.isBlank() -> "Add the NSE symbol so it is detected on listing day."
        else -> "Waiting for listing · ${i.symbol}"
    }
}

/** Market hours plus 20 minutes, so the background alert check also sees the closing price. */
fun alertHoursNow(): Boolean {
    val now = ZonedDateTime.now(IST)
    if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return false
    val t = now.toLocalTime()
    return !t.isBefore(LocalTime.of(9, 15)) && t.isBefore(LocalTime.of(15, 50))
}

/** Gain vs IPO price at fixed intervals after listing; null where that date is not reached yet. */
fun milestoneGains(i: Ipo, candles: List<Candle>): List<Pair<String, Double?>> {
    val ld = parseDate(i.listingDate) ?: return emptyList()
    val lastDate = candles.lastOrNull()?.date
    return listOf("1 week" to 7L, "1 month" to 30L, "3 months" to 91L, "6 months" to 182L).map { (label, days) ->
        val target = ld.plusDays(days)
        val c = if (lastDate == null || target.isAfter(lastDate)) null
        // Yahoo sometimes returns only the latest day. Use a price only if it is within a week of the target.
        else candles.firstOrNull { !it.date.isBefore(target) && !it.date.isAfter(target.plusDays(7)) }
        label to (if (c != null && i.issuePrice > 0) c.close * i.shareFactor / i.issuePrice - 1 else null)
    }
}

/**
 * Approximate anchor lock-in expiry: 50% after 30 days and the rest after 90 days from allotment.
 * Allotment is typically about 3 days before listing, so the estimate is listing date + 27 / + 87 days.
 */
fun anchorLockIns(i: Ipo): Pair<LocalDate, LocalDate>? {
    val d = parseDate(i.listingDate) ?: return null
    return d.plusDays(27) to d.plusDays(87)
}
