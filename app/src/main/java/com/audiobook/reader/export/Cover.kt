package com.audiobook.reader.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/** Cover art for exported audiobooks: the book's own (from the EPUB), or one drawn from the title. */
object Cover {
    private const val MAX_SIDE = 1000

    /** Re-encodes an image as a JPEG no larger than 1000 px; null if it cannot be decoded (e.g. SVG). */
    fun normalize(bytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(bmp.width, bmp.height))
        val sized = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        return jpeg(sized)
    }

    /** A plain square cover with the title and author, coloured by the title. */
    fun generate(title: String, author: String): ByteArray {
        val size = MAX_SIDE
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val hue = (abs(title.hashCode()) % 360).toFloat()
        val top = Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.42f))
        val bottom = Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.65f, 0.16f))
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, size.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        })
        val margin = 90
        val width = size - 2 * margin
        c.drawRect(margin.toFloat(), 250f, (margin + 120).toFloat(), 258f, Paint().apply { color = Color.argb(200, 255, 255, 255) })

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = when {
                title.length < 25 -> 96f
                title.length < 60 -> 76f
                else -> 58f
            }
        }
        val titleLayout = StaticLayout.Builder.obtain(title, 0, title.length, titlePaint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.05f).setMaxLines(6)
            .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        c.save(); c.translate(margin.toFloat(), 300f); titleLayout.draw(c); c.restore()

        if (author.isNotBlank()) {
            val authorPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(220, 255, 255, 255)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textSize = 48f
            }
            val authorLayout = StaticLayout.Builder.obtain(author, 0, author.length, authorPaint, width).setMaxLines(2)
                .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
            c.save(); c.translate(margin.toFloat(), size - 120f - authorLayout.height); authorLayout.draw(c); c.restore()
        }
        return jpeg(bmp)
    }

    private fun jpeg(bmp: Bitmap): ByteArray = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
}
