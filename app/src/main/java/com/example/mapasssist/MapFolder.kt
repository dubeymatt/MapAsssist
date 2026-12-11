package com.example.mapasssist

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Ensures the local folder used by the Maps tab is present before it is needed. */
object MapFolder {
    private const val RELATIVE_PATH = "Download/Map Assist/Maps/"
    private const val MARKER_FILE = ".map_assist"

    fun ensureExists(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val exists = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                arrayOf(RELATIVE_PATH, MARKER_FILE),
                null
            )?.use { it.moveToFirst() } == true
            if (!exists) {
                // MediaStore creates the complete directory path. The hidden
                // marker keeps an otherwise-empty folder available in Files.
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, MARKER_FILE)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
                })
            }
        } else {
            @Suppress("DEPRECATION")
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Map Assist/Maps").mkdirs()
        }
    }
}
