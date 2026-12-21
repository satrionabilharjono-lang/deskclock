package com.example.aideskclock

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.io.File

object AppFolders {
    @Suppress("DEPRECATION")
    fun root(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AIDeskClock"
    )

    fun alarmSounds(): File = File(root(), "AlarmSounds")
    fun liveWallpapers(): File = File(File(root(), "Wallpapers"), "Live")

    /** Mencoba membuat folder. Gagal diam-diam jika tidak ada izin. */
    fun ensureAlarmSounds(): Boolean {
        val d = alarmSounds()
        val ok = d.isDirectory || d.mkdirs()
        if (ok) {
            try {
                val n = File(d, ".nomedia")
                if (!n.exists()) n.createNewFile()
            } catch (e: Exception) {
                // abaikan
            }
        }
        return ok
    }

    fun ensureLiveWallpapers(): Boolean {
        val d = liveWallpapers()
        return d.isDirectory || d.mkdirs()
    }

    fun audioPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasStorage(c: Context): Boolean =
        ContextCompat.checkSelfPermission(c, audioPermission()) == PackageManager.PERMISSION_GRANTED
}

/** Gaya tombol pil: terpilih (ungu penuh) atau tidak (garis tepi). */
fun stylePill(tv: TextView, on: Boolean) {
    val l = tv.paddingLeft
    val t = tv.paddingTop
    val r = tv.paddingRight
    val b = tv.paddingBottom
    tv.setBackgroundResource(if (on) R.drawable.bg_pill_button else R.drawable.bg_pill_outline)
    tv.setPadding(l, t, r, b)
    tv.setTextColor(
        if (on) 0xFFFFFFFF.toInt() else ContextCompat.getColor(tv.context, R.color.purple_accent)
    )
}