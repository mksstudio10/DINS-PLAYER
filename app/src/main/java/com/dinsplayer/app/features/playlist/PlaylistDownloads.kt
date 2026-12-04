package com.dinsplayer.app.features.playlist

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/**
 * Saves an M3U file into the public Downloads folder.
 *
 * From Android 10 apps cannot write to `getExternalStoragePublicDirectory` directly, and
 * `WRITE_EXTERNAL_STORAGE` is only declared up to API 28, so the old `File.writeText` call failed
 * with EACCES on every current device. MediaStore needs no storage permission for the app's own
 * downloads.
 */
internal object PlaylistDownloads {
    private const val SUBFOLDER = "dinsplayer"
    private const val MIME_M3U = "audio/x-mpegurl"

    fun safeFileName(name: String): String =
        name.replace("[^a-zA-Z0-9.-]".toRegex(), "_").takeIf { it.isNotBlank() } ?: "playlist"

    /** Blocking; call from a background dispatcher. Returns the path to show the user. */
    fun saveM3u(context: Context, name: String, content: String): String {
        val fileName = "${safeFileName(name)}.m3u"
        val bytes = content.toByteArray(Charsets.UTF_8)
        val displayPath = "Downloads/$SUBFOLDER/$fileName"

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                SUBFOLDER,
            )
            if (!dir.exists() && !dir.mkdirs()) throw IOException("Folder Downloads tidak dapat dibuat")
            File(dir, fileName).writeBytes(bytes)
            return displayPath
        }

        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER"
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

        // Saving the same playlist twice should replace it, not create "name (1).m3u".
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                arrayOf(fileName, "$relativePath/"),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    resolver.delete(android.content.ContentUris.withAppendedId(collection, cursor.getLong(0)), null, null)
                }
            }
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_M3U)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Gagal membuat file di Downloads")
        try {
            resolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
                ?: throw IOException("Gagal membuka file untuk ditulis")
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return displayPath
    }
}
