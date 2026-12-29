package com.swifttorrent.app.engine

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.io.File

object StorageHelper {

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    /**
     * Uses public /Download/SwiftTorrent when All Files Access is granted (or API <= 29),
     * otherwise safely falls back to app-scoped external Downloads/SwiftTorrent so native
     * libtorrent C++ POSIX I/O never throws EACCES on Android 11-16.
     */
    fun getDownloadDirectory(context: Context): File {
        val dir = if (hasAllFilesAccess()) {
            File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "SwiftTorrent"
            )
        } else {
            val appDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            File(appDownloads, "SwiftTorrent")
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun getMetadataDirectory(context: Context): File {
        val dir = File(context.filesDir, "torrent_state")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getAvailableBytes(dir: File): Long {
        return try {
            val stat = StatFs(dir.absolutePath)
            stat.availableBytes
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
    }
}
