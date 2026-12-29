package com.mapcontrol.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import com.mapcontrol.R
import org.json.JSONObject
import kotlin.math.ceil

/** Top-view WebP frames projected from the Omoda model's articulated panels. */
internal class OmodaRasterArt(context: Context, color: String, load: (String) -> Bitmap?) {
    private val layout = layout(context)
    private val columns = layout.getInt("columns")
    private val frames = layout.getInt("frames")
    private val variant = layout.getJSONObject("variants").getJSONObject(color)
    private val parts = CarPart.values().map { part ->
        val bounds = variant.getJSONArray(part.asset)
        val left = bounds.getInt(0)
        val top = bounds.getInt(1)
        val width = bounds.getInt(2)
        val height = bounds.getInt(3)
        MotionPart(Rect(left, top, left + width, top + height), lazy { load("motion_${part.asset}") })
    }
    private val source = Rect()
    private val opaque = Paint(Paint.FILTER_BITMAP_FLAG)
    private val erase = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }

    fun draw(canvas: Canvas, base: Bitmap?, motions: Array<PartMotion>) {
        val hasMotion = motions.any { it.x > 0.001f }
        // The layer is only needed while a local mask replaces the old silhouette.
        val layer = if (hasMotion) canvas.saveLayer(-PAD_X, -PAD_Y,
            CarAnimSpec.BASE_W + PAD_X, CarAnimSpec.BASE_H + PAD_Y, null) else -1
        base?.let { canvas.drawBitmap(it, 0f, 0f, opaque) }
        if (!hasMotion) return
        for (i in motions.indices) {
            val progress = motions[i].x.coerceIn(0f, 1f)
            if (progress <= 0.001f) continue
            val part = parts[i]
            val tiles = part.frames.value ?: continue
            val frame = (ceil(progress * frames).toInt() - 1).coerceIn(0, frames - 1)
            val width = part.bounds.width()
            val height = part.bounds.height()
            val x = frame % columns * width * 2
            val y = frame / columns * height
            source.set(x + width, y, x + width * 2, y + height)
            canvas.drawBitmap(tiles, source, part.bounds, erase)
            source.offset(-width, 0)
            canvas.drawBitmap(tiles, source, part.bounds, opaque)
        }
        canvas.restoreToCount(layer)
    }

    fun drawOpenPart(canvas: Canvas, base: Bitmap?, part: CarPart) {
        val layer = canvas.saveLayer(-PAD_X, -PAD_Y, CarAnimSpec.BASE_W + PAD_X, CarAnimSpec.BASE_H + PAD_Y, null)
        base?.let { canvas.drawBitmap(it, 0f, 0f, opaque) }
        val p = parts[part.ordinal]
        val tiles = p.frames.value
        if (tiles != null) {
            val frame = frames - 1
            val width = p.bounds.width()
            val height = p.bounds.height()
            val x = frame % columns * width * 2
            val y = frame / columns * height
            source.set(x + width, y, x + width * 2, y + height)
            canvas.drawBitmap(tiles, source, p.bounds, erase)
            source.offset(-width, 0)
            canvas.drawBitmap(tiles, source, p.bounds, opaque)
        }
        canvas.restoreToCount(layer)
    }

    private class MotionPart(val bounds: Rect, val frames: Lazy<Bitmap?>)

    companion object {
        const val PAD_X = 68f
        const val PAD_Y = 162f

        @Volatile private var cachedLayout: JSONObject? = null

        private fun layout(context: Context): JSONObject = cachedLayout ?: context.resources
            .openRawResource(R.raw.omoda_2d_frames).bufferedReader().use { JSONObject(it.readText()) }
            .also { cachedLayout = it }
    }
}
