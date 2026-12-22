package com.stocksstreet.alt

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/** Draws a branded performance card and opens the Android share sheet. */
object ShareCard {
    private const val W = 1080
    private const val H = 1350

    fun share(ctx: Context, i: Ipo) {
        val bmp = render(ctx, i)
        val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
        val f = File(dir, "alt_card.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        val text = "${i.name}: ${Fmt.pct(i.cmpGain)} vs IPO price (IPO ${Fmt.price(i.issuePrice)}, now ${Fmt.price(i.cmp)}). " +
            "Tracked with After Listing Tracker [ALT] by stocksstreet."
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share performance"))
    }

    private fun render(ctx: Context, i: Ipo): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), Color.parseColor("#071232"), Color.parseColor("#2C3896"), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)

        fun tp(size: Float, color: Int, bold: Boolean = false): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

        // brand header
        val logo = BitmapFactory.decodeResource(ctx.resources, R.drawable.ic_logo_mark)
        if (logo != null) c.drawBitmap(Bitmap.createScaledBitmap(logo, 190, 190, true), 60f, 60f, null)
        c.drawText("After Listing Tracker", 280f, 130f, tp(50f, Color.WHITE, true))
        c.drawText("[ALT]", 280f, 195f, tp(40f, Color.parseColor("#FFB020"), true))
        c.drawText("by stocksstreet", 400f, 195f, tp(36f, Color.parseColor("#B4BEF0")))

        // company
        val namePaint = tp(70f, Color.WHITE, true)
        val layout = StaticLayout.Builder.obtain(i.name, 0, i.name.length, namePaint, W - 120)
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        c.save(); c.translate(60f, 320f); layout.draw(c); c.restore()
        val sub = "${i.type} · Listed ${Fmt.date(i.listingDate)}"
        c.drawText(sub, 60f, 320f + layout.height + 56f, tp(40f, Color.parseColor("#B4BEF0")))

        // big gain
        val g = i.cmpGain
        val gainColor = if ((g ?: 0.0) >= 0) Color.parseColor("#4ADE80") else Color.parseColor("#F87171")
        c.drawText(Fmt.pct(g), 60f, 760f, tp(210f, gainColor, true))
        c.drawText("since IPO price", 66f, 830f, tp(42f, Color.parseColor("#B4BEF0")))

        // details panel
        val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(36, 255, 255, 255) }
        c.drawRoundRect(RectF(60f, 900f, W - 60f, 1210f), 36f, 36f, panel)
        val lab = tp(40f, Color.parseColor("#B4BEF0"))
        val value = tp(44f, Color.WHITE, true)
        fun row(y: Float, label: String, v: String) {
            c.drawText(label, 100f, y, lab)
            val w = value.measureText(v)
            c.drawText(v, W - 100f - w, y, value)
        }
        row(970f, "IPO price", Fmt.price(i.issuePrice))
        row(1045f, "Listing price (${Fmt.pct(i.listingGain)})", Fmt.price(i.listingPrice))
        val asOf = if (i.cmpDate != null) "CMP · ${Fmt.shortDate(i.cmpDate)}" else "CMP"
        row(1120f, asOf, Fmt.price(i.cmp))
        row(1190f, "Gain at CMP", Fmt.pct(g))

        val small = tp(30f, Color.parseColor("#8FA0D6"))
        c.drawText("Prices may be delayed. Not investment advice.", 60f, 1275f, small)
        return bmp
    }
}
