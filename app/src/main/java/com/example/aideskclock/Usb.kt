package com.example.aideskclock

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class ScanResult(val folderExists: Boolean, val filesOnDisk: Int)

/** Membaca folder Music/AIDeskClock/ dan meminta Android mengindeksnya. Tanpa jaringan. */
object UsbImport {
    private val EXTENSIONS = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac")

    @Suppress("DEPRECATION")
    fun folder(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "AIDeskClock"
    )

    private fun walk(dir: File, depth: Int, out: MutableList<File>) {
        if (depth > 3) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) walk(f, depth + 1, out)
            else if (f.extension.lowercase() in EXTENSIONS) out.add(f)
        }
    }

    /** Panggil dari thread background. [done] dipanggil tepat sekali, dari thread apa pun. */
    fun scan(context: Context, done: (ScanResult) -> Unit) {
        val app = context.applicationContext
        val dir = folder()
        if (!dir.exists()) dir.mkdirs()
        val exists = dir.isDirectory
        val files = ArrayList<File>()
        if (exists) walk(dir, 0, files)
        if (files.isEmpty()) {
            done(ScanResult(exists, 0))
            return
        }
        val remaining = AtomicInteger(files.size)
        MediaScannerConnection.scanFile(
            app, files.map { it.absolutePath }.toTypedArray(), null
        ) { _, _ ->
            if (remaining.decrementAndGet() == 0) done(ScanResult(true, files.size))
        }
    }
}