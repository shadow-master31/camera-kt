package com.camerakt.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.pow

/**
 * Averages a burst of frames to reduce noise. Each frame is shifted to line up with the
 * first one, which corrects small hand movement (not rotation or moving subjects).
 */
class NightStacker {
    private var width = 0
    private var height = 0
    private var sums = ShortArray(0)
    private var reference = IntArray(0)
    private var smallWidth = 0
    private var smallHeight = 0
    private var count = 0
    private var patch = IntArray(0)
    private var patchSize = 0

    fun add(jpeg: ByteArray) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        // Full resolution up to 12 MP (this phone's cameras give 10 MP at most).
        var sample = 1
        while ((bounds.outWidth / sample) * (bounds.outHeight / sample) > 12_000_000) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return

        if (count == 0) {
            width = bitmap.width
            height = bitmap.height
            sums = ShortArray(width * height * 3)
            smallWidth = width / SCALE
            smallHeight = height / SCALE
            reference = gray(bitmap)
            patchSize = minOf(512, width / 2, height / 2)
            patch = centre(bitmap, 0, 0)
        }
        if (bitmap.width != width || bitmap.height != height) return

        val (dx, dy) = if (count == 0) 0 to 0 else refine(bitmap, offset(gray(bitmap)))
        val row = IntArray(width)
        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, (y + dy).coerceIn(0, height - 1), width, 1)
            var i = y * width * 3
            for (x in 0 until width) {
                var p = row[(x + dx).coerceIn(0, width - 1)]
                // Something moved here, so keep the average so far to avoid ghosting.
                if (count > 0 && abs(Color.green(p) - sums[i + 1] / count) > GHOST_LIMIT) {
                    p = Color.rgb(sums[i] / count, sums[i + 1] / count, sums[i + 2] / count)
                }
                // At most 16 frames of 255 each, which fits in a Short.
                sums[i] = (sums[i] + Color.red(p)).toShort(); i++
                sums[i] = (sums[i] + Color.green(p)).toShort(); i++
                sums[i] = (sums[i] + Color.blue(p)).toShort(); i++
            }
        }
        bitmap.recycle()
        count++
    }

    /** A lower gamma lifts the shadows more. */
    fun result(gamma: Double): Bitmap {
        check(count > 0) { "No frames captured" }
        val curve = IntArray(256) { (255 * (it / 255.0).pow(gamma)).toInt() }
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val row = IntArray(width)
        var i = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                row[x] = Color.rgb(
                    curve[sums[i++] / count], curve[sums[i++] / count], curve[sums[i++] / count]
                )
            }
            out.setPixels(row, 0, width, 0, y, width, 1)
        }
        return out
    }

    /** Green channel of the middle of a frame, shifted by (dx, dy). */
    private fun centre(source: Bitmap, dx: Int, dy: Int): IntArray {
        val left = ((width - patchSize) / 2 + dx).coerceIn(0, width - patchSize)
        val top = ((height - patchSize) / 2 + dy).coerceIn(0, height - patchSize)
        val pixels = IntArray(patchSize * patchSize)
        source.getPixels(pixels, 0, patchSize, left, top, patchSize, patchSize)
        for (i in pixels.indices) pixels[i] = Color.green(pixels[i])
        return pixels
    }

    /** The coarse shift is only good to SCALE pixels, so search around it pixel by pixel. */
    private fun refine(frame: Bitmap, coarse: Pair<Int, Int>): Pair<Int, Int> {
        var best = Long.MAX_VALUE
        var result = coarse
        for (dy in coarse.second - SCALE..coarse.second + SCALE) {
            for (dx in coarse.first - SCALE..coarse.first + SCALE) {
                val other = centre(frame, dx, dy)
                var difference = 0L
                for (i in patch.indices step 7) difference += abs(patch[i] - other[i])
                if (difference < best) { best = difference; result = dx to dy }
            }
        }
        return result
    }

    private fun gray(source: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(source, smallWidth, smallHeight, true)
        val pixels = IntArray(smallWidth * smallHeight)
        small.getPixels(pixels, 0, smallWidth, 0, 0, smallWidth, smallHeight)
        if (small !== source) small.recycle()
        return IntArray(pixels.size) {
            (Color.red(pixels[it]) + 2 * Color.green(pixels[it]) + Color.blue(pixels[it])) / 4
        }
    }

    /** Finds the shift with the smallest difference from the first frame, in full-size pixels. */
    private fun offset(frame: IntArray): Pair<Int, Int> {
        var best = Long.MAX_VALUE
        var bestX = 0
        var bestY = 0
        for (dy in -RANGE..RANGE) for (dx in -RANGE..RANGE) {
            var difference = 0L
            for (y in RANGE until smallHeight - RANGE step 3) {
                for (x in RANGE until smallWidth - RANGE step 3) {
                    difference += abs(reference[y * smallWidth + x] - frame[(y + dy) * smallWidth + x + dx])
                }
            }
            if (difference < best) { best = difference; bestX = dx; bestY = dy }
        }
        return bestX * SCALE to bestY * SCALE
    }

    private companion object {
        const val SCALE = 8
        const val RANGE = 8
        const val GHOST_LIMIT = 45
    }
}
