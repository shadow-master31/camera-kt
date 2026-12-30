package com.camerakt.app

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

class Capture(val uri: Uri, val isVideo: Boolean, val takenSeconds: Long)

/** Photos and videos this app saved in DCIM/Camera, newest first. Needs no storage permission. */
fun loadCaptures(context: Context): List<Capture> {
    val columns = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.MEDIA_TYPE,
        MediaStore.Files.FileColumns.DATE_ADDED
    )
    val where = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND " +
        "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)"
    val image = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
    val video = MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
    val result = mutableListOf<Capture>()
    context.contentResolver.query(
        MediaStore.Files.getContentUri("external"), columns, where,
        arrayOf("DCIM/Camera/", image.toString(), video.toString()),
        "${MediaStore.Files.FileColumns.DATE_ADDED} DESC, ${MediaStore.Files.FileColumns._ID} DESC"
    )?.use { row ->
        while (row.moveToNext()) {
            val isVideo = row.getInt(1) == video
            val collection =
                if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            result += Capture(ContentUris.withAppendedId(collection, row.getLong(0)), isVideo, row.getLong(2))
        }
    }
    return result
}
