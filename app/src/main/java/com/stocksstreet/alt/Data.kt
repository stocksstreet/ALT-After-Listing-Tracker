package com.stocksstreet.alt

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class IpoStore(private val ctx: Context) {
    private val file = File(ctx.filesDir, "ipos.json")
    private val prefs = ctx.getSharedPreferences("alt_prefs", Context.MODE_PRIVATE)

    var lastRefresh: Long
        get() = prefs.getLong("last_refresh", 0L)
        set(v) { prefs.edit().putLong("last_refresh", v).apply() }

    var themeMode: Int                      // 0 system, 1 light, 2 dark
        get() = prefs.getInt("theme_mode", 0)
        set(v) { prefs.edit().putInt("theme_mode", v).apply() }

    var dailyEnabled: Boolean
        get() = prefs.getBoolean("daily_enabled", false)
        set(v) { prefs.edit().putBoolean("daily_enabled", v).apply() }

    fun load(): List<Ipo> = try {
        if (file.exists()) upgrade(parse(file.readText())) else seed().also { listVersion = LIST_VERSION }
    } catch (e: Exception) {
        seed()
    }

    private var listVersion: Int
        get() = prefs.getInt("list_version", 1)
        set(v) { prefs.edit().putInt("list_version", v).apply() }

    /** Adds the built-in price symbol to built-in IPOs that have none. Everything else is left as it is. */
    fun fillSymbols(list: List<Ipo>): List<Ipo> {
        val built = seed().associateBy { it.id }
        return list.map { i ->
            val b = built[i.id]
            if (b != null && b.name == i.name && i.symbol.isBlank()) i.copy(symbol = b.symbol, autoSymbol = true) else i
        }
    }

    /**
     * Runs once after an app update that brings a longer built-in list: fills in missing symbols and
     * adds the new IPOs, unless the user already has them (same symbol or same first word of the name).
     */
    private fun upgrade(list: List<Ipo>): List<Ipo> {
        if (listVersion >= LIST_VERSION) return list
        val filled = fillSymbols(list)
        val added = seed().filter { n ->
            (ADDED_IN[n.id] ?: 0) > listVersion && filled.none { it.id == n.id || it.symbol == n.symbol || firstWord(it.name) == firstWord(n.name) }
        }
        val out = added + filled
        save(out)
        listVersion = LIST_VERSION
        return out
    }

    private companion object {
        const val LIST_VERSION = 3
        // Built-in IPOs added later, with the list version that brought them (2 = app 1.0.1, 3 = app 1.0.2).
        val ADDED_IN = mapOf("w1" to 2, "w2" to 2, "w3" to 3, "w4" to 3, "w5" to 3, "w6" to 3)
    }

    fun seed(): List<Ipo> =
        parse(ctx.assets.open("ipos_seed.json").bufferedReader().use { it.readText() })

    fun save(list: List<Ipo>) {
        file.writeText(toJsonText(list))
    }

    fun reset() { file.delete(); lastRefresh = 0L }

    fun toJsonText(list: List<Ipo>): String {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return arr.toString()
    }

    fun parse(text: String): List<Ipo> {
        val arr = JSONArray(text)
        return (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
    }

    private fun JSONObject.s(k: String): String? = if (isNull(k)) null else getString(k)
    private fun JSONObject.d(k: String): Double? = if (isNull(k)) null else getDouble(k)
    private fun JSONObject.b(k: String): Boolean = if (isNull(k)) false else getBoolean(k)

    private fun fromJson(o: JSONObject) = Ipo(
        id = o.getString("id"),
        name = o.getString("name"),
        type = o.s("type") ?: "Equity",
        listingDate = o.s("listingDate"),
        issuePrice = o.d("issuePrice") ?: 0.0,
        listingPrice = o.d("listingPrice"),
        cmp = o.d("cmp"),
        cmpDate = o.s("cmpDate"),
        shareFactor = o.d("shareFactor") ?: 1.0,
        note = o.s("note") ?: "",
        symbol = o.s("symbol") ?: "",
        autoSymbol = o.b("autoSymbol"),
        favorite = o.b("favorite"),
        buyPrice = o.d("buyPrice"),
        qty = o.d("qty"),
        alertAbove = o.d("alertAbove"),
        alertBelow = o.d("alertBelow"),
        firedAbove = o.b("firedAbove"),
        firedBelow = o.b("firedBelow"),
        autoListed = o.b("autoListed"),
        dayPct = o.d("dayPct")
    )

    private fun toJson(i: Ipo): JSONObject = JSONObject().apply {
        put("id", i.id)
        put("name", i.name)
        put("type", i.type)
        put("listingDate", i.listingDate ?: JSONObject.NULL)
        put("issuePrice", i.issuePrice)
        put("listingPrice", i.listingPrice ?: JSONObject.NULL)
        put("cmp", i.cmp ?: JSONObject.NULL)
        put("cmpDate", i.cmpDate ?: JSONObject.NULL)
        put("shareFactor", i.shareFactor)
        put("note", i.note)
        put("symbol", i.symbol)
        put("autoSymbol", i.autoSymbol)
        put("favorite", i.favorite)
        put("buyPrice", i.buyPrice ?: JSONObject.NULL)
        put("qty", i.qty ?: JSONObject.NULL)
        put("alertAbove", i.alertAbove ?: JSONObject.NULL)
        put("alertBelow", i.alertBelow ?: JSONObject.NULL)
        put("firedAbove", i.firedAbove)
        put("firedBelow", i.firedBelow)
        put("autoListed", i.autoListed)
        put("dayPct", i.dayPct ?: JSONObject.NULL)
    }
}
