package com.camerakt.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** MediaStore entry for a new capture in DCIM/Camera. */
fun captureValues(mime: String) = ContentValues().apply {
    put(MediaStore.MediaColumns.DISPLAY_NAME,
        "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()))
    put(MediaStore.MediaColumns.MIME_TYPE, mime)
    put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
}

/** Crops, rotates, mirrors and filters a picture held in memory, then writes it as a JPEG. */
fun savePhoto(
    context: Context, source: Bitmap, crop: Rect?, rotation: Int, mirror: Boolean, colours: ColorMatrix?
): Uri {
    // The crop only applies if the picture has not been cropped to it already.
    val area = if (crop != null && Rect(0, 0, source.width, source.height).contains(crop)) crop
    else Rect(0, 0, source.width, source.height)
    val matrix = Matrix().apply {
        postRotate(rotation.toFloat())
        if (mirror) postScale(-1f, 1f)
    }
    var bitmap = Bitmap.createBitmap(source, area.left, area.top, area.width(), area.height(), matrix, true)
    if (colours != null) {
        val filtered = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(colours) }
        Canvas(filtered).drawBitmap(bitmap, 0f, 0f, paint)
        bitmap = filtered
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        captureValues("image/jpeg").apply { put(MediaStore.MediaColumns.IS_PENDING, 1) }
    ) ?: error("Could not create the file")
    // Hidden from the gallery until complete, and removed if writing fails.
    try {
        val written = resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        check(written == true) { "Could not write the file" }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    return uri
}
