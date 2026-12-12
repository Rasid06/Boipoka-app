package com.example.data.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class QuoteCardTheme(
    val id: String,
    val labelBangla: String,
    val bgTop: Int,
    val bgBottom: Int,
    val cardFill: Int,
    val borderColor: Int,
    val accentColor: Int,
    val sourceTextColor: Int,
    val banglaTextColor: Int,
    val metaTextColor: Int
) {
    PARCHMENT(
        id = "parchment",
        labelBangla = "পার্চমেন্ট",
        bgTop = Color.parseColor("#FAF4E6"),
        bgBottom = Color.parseColor("#EFE3C8"),
        cardFill = Color.parseColor("#FFFDF7"),
        borderColor = Color.parseColor("#C7A86B"),
        accentColor = Color.parseColor("#8B5E2A"),
        sourceTextColor = Color.parseColor("#3B2F23"),
        banglaTextColor = Color.parseColor("#1D160F"),
        metaTextColor = Color.parseColor("#6E5C49")
    ),
    EMERALD(
        id = "emerald",
        labelBangla = "পান্না সবুজ",
        bgTop = Color.parseColor("#0C2F26"),
        bgBottom = Color.parseColor("#061B16"),
        cardFill = Color.parseColor("#103A30"),
        borderColor = Color.parseColor("#3D8F74"),
        accentColor = Color.parseColor("#6EE7B7"),
        sourceTextColor = Color.parseColor("#D1FAE5"),
        banglaTextColor = Color.parseColor("#FFFFFF"),
        metaTextColor = Color.parseColor("#9CC9BA")
    ),
    MIDNIGHT(
        id = "midnight",
        labelBangla = "রাতের সোনা",
        bgTop = Color.parseColor("#111827"),
        bgBottom = Color.parseColor("#090D16"),
        cardFill = Color.parseColor("#182133"),
        borderColor = Color.parseColor("#D4AF37"),
        accentColor = Color.parseColor("#F5D06F"),
        sourceTextColor = Color.parseColor("#E5E7EB"),
        banglaTextColor = Color.parseColor("#FFFBEB"),
        metaTextColor = Color.parseColor("#9CA3AF")
    )
}

object QuoteCardGenerator {

    private const val CARD_WIDTH = 1080
    private const val CARD_HEIGHT = 1350

    /**
     * Renders a crisp 1080x1350 Bangla + English literary quote card bitmap.
     */
    fun renderQuoteBitmap(
        context: Context,
        sourceQuote: String,
        banglaTranslation: String,
        bookTitle: String,
        pageNumber: Int,
        theme: QuoteCardTheme = QuoteCardTheme.PARCHMENT
    ): Bitmap {
        val bitmap = createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. Rich background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                CARD_WIDTH.toFloat(),
                CARD_HEIGHT.toFloat(),
                theme.bgTop,
                theme.bgBottom,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), bgPaint)

        // 2. Inner literary frame card
        val outerPad = 64f
        val innerRect = RectF(outerPad, outerPad, CARD_WIDTH - outerPad, CARD_HEIGHT - outerPad)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.cardFill
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(innerRect, 40f, 40f, cardPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.borderColor
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(innerRect, 40f, 40f, borderPaint)

        val insetRect = RectF(outerPad + 16f, outerPad + 16f, CARD_WIDTH - outerPad - 16f, CARD_HEIGHT - outerPad - 16f)
        val thinBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.borderColor
            alpha = 110
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(insetRect, 30f, 30f, thinBorderPaint)

        // Load bundled literary fonts safely
        val serifTypeface = try {
            ResourcesCompat.getFont(context, R.font.playfair_display) ?: Typeface.SERIF
        } catch (_: Exception) {
            Typeface.SERIF
        }
        val banglaTypeface = try {
            ResourcesCompat.getFont(context, R.font.noto_serif_bengali) ?: Typeface.DEFAULT
        } catch (_: Exception) {
            Typeface.DEFAULT
        }
        val sansTypeface = try {
            ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.SANS_SERIF
        } catch (_: Exception) {
            Typeface.SANS_SERIF
        }

        // 3. Decorative top quotation mark
        val quoteMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor
            textSize = 132f
            typeface = serifTypeface
            alpha = 210
        }
        canvas.drawText("“", outerPad + 58f, outerPad + 162f, quoteMarkPaint)

        // 4. Clean trimmed quote text + dynamic sizing
        val cleanSource = sourceQuote.replace(Regex("\\s+"), " ").trim().take(340)
        val cleanBangla = banglaTranslation.replace(Regex("\\s+"), " ").trim().take(420)
        val totalChars = cleanSource.length + cleanBangla.length
        val sourceSize = when {
            totalChars > 480 -> 34f
            totalChars > 300 -> 39f
            else -> 44f
        }
        val banglaSize = when {
            totalChars > 480 -> 38f
            totalChars > 300 -> 44f
            else -> 50f
        }

        val textLeft = outerPad + 66f
        val textWidth = (CARD_WIDTH - (textLeft * 2)).toInt()

        val sourcePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.sourceTextColor
            textSize = sourceSize
            typeface = Typeface.create(serifTypeface, Typeface.ITALIC)
        }
        val sourceLayout = StaticLayout.Builder.obtain(
            cleanSource,
            0,
            cleanSource.length,
            sourcePaint,
            textWidth
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(10f, 1.18f)
            .setMaxLines(7)
            .build()

        var cursorY = outerPad + 206f
        canvas.withTranslation(textLeft, cursorY) {
            sourceLayout.draw(this)
        }
        cursorY += sourceLayout.height + 44f

        // 5. Accent divider bar
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(textLeft, cursorY, textLeft + 140f, cursorY, dividerPaint)
        cursorY += 42f

        // 6. Literary Bangla translation
        val banglaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.banglaTextColor
            textSize = banglaSize
            typeface = banglaTypeface
        }
        val banglaLayout = StaticLayout.Builder.obtain(
            cleanBangla,
            0,
            cleanBangla.length,
            banglaPaint,
            textWidth
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(14f, 1.28f)
            .setMaxLines(9)
            .build()

        canvas.withTranslation(textLeft, cursorY) {
            banglaLayout.draw(this)
        }

        // 7. Footer separator + Book metadata + BoiPoka Studio mark
        val footerTop = CARD_HEIGHT - outerPad - 156f
        val footerRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.borderColor
            alpha = 120
            strokeWidth = 2f
        }
        canvas.drawLine(textLeft, footerTop, CARD_WIDTH - textLeft, footerTop, footerRulePaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.sourceTextColor
            textSize = 32f
            typeface = Typeface.create(sansTypeface, Typeface.BOLD)
        }
        val displayTitle = bookTitle.trim().ifBlank { "BoiPoka Literary Note" }.let {
            if (it.length > 42) it.take(41) + "…" else it
        }
        canvas.drawText(displayTitle, textLeft, footerTop + 56f, titlePaint)

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.metaTextColor
            textSize = 26f
            typeface = sansTypeface
        }
        canvas.drawText("Page $pageNumber  •  BoiPoka Studio", textLeft, footerTop + 98f, metaPaint)

        return bitmap
    }

    /**
     * Generates and saves the quote card PNG into app cache (`cacheDir/quote_cards/`).
     */
    suspend fun saveQuoteCardPng(
        context: Context,
        sourceQuote: String,
        banglaTranslation: String,
        bookTitle: String,
        pageNumber: Int,
        theme: QuoteCardTheme
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "quote_cards").apply { mkdirs() }
        // Keep cache tidy by pruning older quote cards
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(5)
            ?.forEach { runCatching { it.delete() } }

        val outFile = File(dir, "boipoka_quote_${System.currentTimeMillis()}.png")
        val bitmap = renderQuoteBitmap(
            context = context,
            sourceQuote = sourceQuote,
            banglaTranslation = banglaTranslation,
            bookTitle = bookTitle,
            pageNumber = pageNumber,
            theme = theme
        )
        try {
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
        } finally {
            bitmap.recycle()
        }
        outFile
    }

    /**
     * Launches Android's zero-permission share sheet for the generated Quote Card PNG.
     */
    fun shareQuoteCardFile(context: Context, file: File, bookTitle: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "“$bookTitle” — BoiPoka Studio")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "কোট কার্ড শেয়ার করুন").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
