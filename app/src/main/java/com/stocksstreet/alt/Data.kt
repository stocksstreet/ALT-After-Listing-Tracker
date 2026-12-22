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
        if (file.exists()) parse(file.readText()) else seed()
    } catch (e: Exception) {
        seed()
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
        autoListed = o.b("autoListed")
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
    }
}
