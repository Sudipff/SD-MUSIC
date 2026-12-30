package com.sdmusic.app.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.sdmusic.app.R
import com.sdmusic.app.data.model.ListeningAnalyticsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Renders the crumpled-paper thermal Listening Receipt into a high-resolution PNG Bitmap
 * for saving to the device Gallery (MediaStore) or sharing via Android FileProvider.
 */
object ReceiptImageExporter {

    private val FULL_DATE_FMT = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH)

    fun formatFullDateUpper(nowMs: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).format(FULL_DATE_FMT).uppercase(Locale.ENGLISH)

    fun formatOrderNumber(totalPlays: Int): String =
        "#%04d".format(totalPlays.coerceAtLeast(1).coerceAtMost(9999))

    fun formatTrackAmt(ms: Long, fallbackSeconds: Int?): String {
        val totalSecs = when {
            fallbackSeconds != null && fallbackSeconds > 0 -> fallbackSeconds.toLong()
            ms > 0L -> (ms / 1000L).coerceAtLeast(1L)
            else -> 0L
        }
        val m = totalSecs / 60L
        val s = totalSecs % 60L
        return "%d:%02d".format(m, s)
    }

    fun formatTotalHMS(ms: Long): String {
        val totalSecs = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSecs / 3600L
        val m = (totalSecs % 3600L) / 60L
        val s = totalSecs % 60L
        return "%d:%02d:%02d".format(h, m, s)
    }

    fun computeAuthCode(snapshot: ListeningAnalyticsSnapshot): String {
        val seed = abs(
            snapshot.totalPlays * 7919L +
                snapshot.yearLabel * 31L +
                snapshot.quickFacts.uniqueArtists * 97L +
                (snapshot.topTrack?.track?.title?.hashCode() ?: 13)
        )
        return "%06d".format(seed % 1_000_000L)
    }

    fun buildBarcodeWeights(seedText: String): List<Float> {
        val seed = abs(seedText.hashCode().toLong()) + 1234567L
        val weights = ArrayList<Float>(58)
        var s = seed
        for (i in 0 until 58) {
            s = (s * 6364136223846793005L + 1442695040888963407L)
            val v = ((s ushr 33) and 0xFFL).toInt()
            weights.add(
                when {
                    i % 7 == 0 -> 2.8f
                    v % 4 == 0 -> 2.4f
                    v % 3 == 0 -> 1.8f
                    else -> 1.1f
                }
            )
        }
        return weights
    }

    fun renderReceiptBitmap(
        context: Context,
        snapshot: ListeningAnalyticsSnapshot,
        userName: String
    ): Bitmap {
        val displayName = userName.trim().ifBlank { "LISTENER" }.uppercase(Locale.ENGLISH)
        val tracks = snapshot.topTracks.take(10)
        val itemCount = tracks.sumOf { it.plays }.takeIf { it > 0 } ?: snapshot.totalPlays
        val totalMs = tracks.sumOf { it.listenedMs }.takeIf { it > 0L } ?: snapshot.quickFacts.totalListenedMs

        val width = 1080
        val rowHeight = 96
        val height = 1200 + (tracks.size.coerceAtLeast(1) * rowHeight)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // Draw realistic crumpled white paper background using RGB_565 to cut peak decode RAM in half
        val paper = runCatching {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                inScaled = false
            }
            BitmapFactory.decodeResource(context.resources, R.drawable.img_receipt_paper, opts)
        }.getOrNull()
        if (paper != null) {
            try {
                val dst = Rect(0, 0, width, height)
                canvas.drawBitmap(paper, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            } finally {
                paper.recycle()
            }
        } else {
            canvas.drawColor(Color.parseColor("#F1F2F4"))
        }

        val ink = Color.parseColor("#18181B")
        val inkSoft = Color.parseColor("#2E2E33")
        val padX = 76f
        var y = 135f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 96f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = -0.02f
        }
        canvas.drawText("SD MUSIC", width / 2f, y, titlePaint)
        y += 78f

        val periodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSoft
            textSize = 36f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
        }
        canvas.drawText(snapshot.range.label.uppercase(Locale.ENGLISH), width / 2f, y, periodPaint)
        y += 96f

        val monoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSoft
            textSize = 34f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val monoRight = Paint(monoPaint).apply { textAlign = Paint.Align.RIGHT }
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSoft
            strokeWidth = 3.5f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
        }

        canvas.drawText("ORDER ${formatOrderNumber(snapshot.totalPlays)} FOR ${displayName.take(20)}", padX, y, monoPaint)
        y += 46f
        canvas.drawText(formatFullDateUpper(), padX, y, monoPaint)
        y += 38f
        canvas.drawLine(padX, y, width - padX, y, dashPaint)
        y += 52f

        canvas.drawText("QTY  ITEM", padX, y, monoPaint)
        canvas.drawText("Amt", width - padX, y, monoRight)
        y += 30f
        canvas.drawLine(padX, y, width - padX, y, dashPaint)
        y += 54f

        if (tracks.isEmpty()) {
            canvas.drawText("—    NO PLAYS RECORDED YET", padX, y, monoPaint)
            y += rowHeight
        } else {
            val itemColX = padX + 92f
            val maxItemWidth = width - padX - itemColX - 140f
            for (stat in tracks) {
                canvas.drawText(stat.plays.toString(), padX, y, monoPaint)
                val fullLine = "${stat.track.title} - ${stat.track.artist}".uppercase(Locale.ENGLISH)
                val line1End = monoPaint.breakText(fullLine, true, maxItemWidth, null)
                val line1 = fullLine.substring(0, line1End).trim()
                val remainder = fullLine.substring(line1End).trim()
                canvas.drawText(line1, itemColX, y, monoPaint)
                if (remainder.isNotEmpty()) {
                    val line2End = monoPaint.breakText(remainder, true, maxItemWidth, null)
                    val line2 = if (line2End < remainder.length) {
                        remainder.substring(0, (line2End - 3).coerceAtLeast(1)).trim() + "..."
                    } else remainder
                    canvas.drawText(line2, itemColX, y + 40f, monoPaint)
                }
                canvas.drawText(
                    formatTrackAmt(stat.listenedMs / stat.plays.coerceAtLeast(1), stat.track.durationSeconds),
                    width - padX,
                    y,
                    monoRight
                )
                y += rowHeight
            }
        }

        y -= 10f
        canvas.drawLine(padX, y, width - padX, y, dashPaint)
        y += 56f

        canvas.drawText("ITEM COUNT:", padX, y, monoPaint)
        canvas.drawText(itemCount.toString(), width - padX, y, monoRight)
        y += 56f
        canvas.drawText("TOTAL:", padX, y, monoPaint)
        canvas.drawText(formatTotalHMS(totalMs), width - padX, y, monoRight)
        y += 38f
        canvas.drawLine(padX, y, width - padX, y, dashPaint)
        y += 66f

        canvas.drawText("CARD #: **** **** **** ${snapshot.yearLabel}", padX, y, monoPaint)
        y += 48f
        canvas.drawText("AUTH CODE: ${computeAuthCode(snapshot)}", padX, y, monoPaint)
        y += 48f
        canvas.drawText("CARDHOLDER: ${displayName.take(24)}", padX, y, monoPaint)
        y += 96f

        val thanksPaint = Paint(monoPaint).apply {
            textAlign = Paint.Align.CENTER
            textSize = 36f
            letterSpacing = 0.05f
        }
        canvas.drawText("THANK YOU FOR LISTENING!", width / 2f, y, thanksPaint)
        y += 42f

        // Crisp barcode
        val barWeights = buildBarcodeWeights("${snapshot.periodLabel}_${snapshot.totalPlays}")
        val totalUnits = barWeights.sum() + (barWeights.size - 1) * 1.15f
        val barAreaWidth = 680f
        val unitPx = barAreaWidth / totalUnits
        var bx = (width - barAreaWidth) / 2f
        val barPaint = Paint().apply { color = ink }
        val barH = 120f
        for (idx in barWeights.indices) {
            val w = barWeights[idx] * unitPx
            if (idx % 2 == 0) {
                canvas.drawRect(bx, y, bx + w, y + barH, barPaint)
            }
            bx += w + unitPx * 1.15f
        }
        y += barH + 54f

        val footerPaint = Paint(monoPaint).apply {
            textAlign = Paint.Align.CENTER
            textSize = 30f
            color = Color.parseColor("#3F3F46")
        }
        canvas.drawText("sdmusic.app", width / 2f, y, footerPaint)

        return bmp
    }

    suspend fun saveReceiptToGallery(
        context: Context,
        snapshot: ListeningAnalyticsSnapshot,
        userName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bmp = renderReceiptBitmap(context, snapshot, userName)
            try {
                val filename = "sd_music_receipt_${System.currentTimeMillis()}.png"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SD Music")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create gallery entry")
                    resolver.openOutputStream(uri)?.use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
                    } ?: error("Could not write receipt image")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } else {
                    val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "SD Music")
                    dir.mkdirs()
                    val file = File(dir, filename)
                    FileOutputStream(file).use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
                    }
                }
            } finally {
                bmp.recycle()
            }
            "Receipt saved"
        }
    }

    suspend fun shareReceiptImage(
        context: Context,
        snapshot: ListeningAnalyticsSnapshot,
        userName: String,
        fallbackText: String
    ) = withContext(Dispatchers.IO) {
        val shareIntent = runCatching {
            val bmp = renderReceiptBitmap(context, snapshot, userName)
            val cacheDir = File(context.cacheDir, "shared_receipts").apply { mkdirs() }
            val file = File(cacheDir, "sd_music_receipt.png")
            try {
                FileOutputStream(file).use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
                }
            } finally {
                bmp.recycle()
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, fallbackText)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrElse {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "SD Music Listening Receipt")
                putExtra(Intent.EXTRA_TEXT, fallbackText)
            }
        }
        withContext(Dispatchers.Main) {
            runCatching {
                context.startActivity(Intent.createChooser(shareIntent, "Share your receipt"))
            }
        }
    }
}
