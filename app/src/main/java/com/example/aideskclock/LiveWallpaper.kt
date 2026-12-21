package com.example.aideskclock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.util.LruCache
import android.view.Surface
import android.view.TextureView
import java.io.File
import kotlin.math.max

object LivePrefs {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("live_wp", Context.MODE_PRIVATE)
    fun enabled(c: Context) = p(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("enabled", v).apply()
    fun path(c: Context): String = p(c).getString("path", "") ?: ""
    fun setPath(c: Context, v: String) = p(c).edit().putString("path", v).apply()
    /** 0..90 (% hitam). */
    fun overlay(c: Context) = p(c).getInt("overlay", 45)
    fun setOverlay(c: Context, v: Int) = p(c).edit().putInt("overlay", v).apply()

    /** Video yang gagal diputar pada sesi ini; dicoba lagi setelah pengguna memilih ulang. */
    @Volatile var failedPath: String? = null
}

class LiveItem(val file: File, val durationMs: Long, val width: Int, val height: Int)

object LiveLibrary {
    private val EXT = setOf("mp4", "webm")
    private val thumbs = LruCache<String, Bitmap>(24)
    private val probes = HashMap<String, LiveItem>()

    fun list(): List<File> =
        (AppFolders.liveWallpapers().listFiles()?.toList() ?: emptyList())
            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in EXT }
            .sortedBy { it.name.lowercase() }

    /** Thread background. */
    @Synchronized
    fun probe(f: File): LiveItem {
        val key = f.absolutePath + f.lastModified()
        probes[key]?.let { return it }
        var dur = 0L
        var w = 0
        var h = 0
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.absolutePath)
            dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            // file rusak: tetap tampil tanpa info
        } finally {
            try { r.release() } catch (e: Exception) { }
        }
        return LiveItem(f, dur, w, h).also { probes[key] = it }
    }

    /** Thread background. */
    @Synchronized
    fun thumb(f: File): Bitmap? {
        val key = f.absolutePath + f.lastModified()
        thumbs.get(key)?.let { return it }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.absolutePath)
            val frame = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val tw = 192
            val th = (frame.height * tw.toFloat() / frame.width).toInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(frame, tw, th, true)
            if (small !== frame) frame.recycle()
            thumbs.put(key, small)
            return small
        } catch (e: Exception) {
            return null
        } finally {
            try { r.release() } catch (e: Exception) { }
        }
    }
}

/**
 * Memutar video lokal tanpa suara, loop, center-crop, di sebuah TextureView.
 * Satu instance = satu MediaPlayer. stop() melepas semuanya.
 */
class LiveBackground(
    private val tv: TextureView,
    private val onFail: (String) -> Unit,
    private val onFirstFrame: () -> Unit
) : TextureView.SurfaceTextureListener {

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var path: String? = null
    private var want = false
    private var vw = 0
    private var vh = 0

    init {
        tv.surfaceTextureListener = this
    }

    fun play(p: String) {
        path = p
        want = true
        if (tv.isAvailable) begin()
    }

    fun stop() {
        want = false
        release()
    }

    private fun begin() {
        release()
        val p = path ?: return
        val st = tv.surfaceTexture ?: return
        val mp = MediaPlayer()
        try {
            val s = Surface(st)
            surface = s
            mp.setSurface(s)
            mp.setDataSource(p)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { m, w, h ->
                if (m === player) { vw = w; vh = h; crop() }
            }
            mp.setOnPreparedListener { m -> if (m === player && want) m.start() }
            mp.setOnInfoListener { m, what, _ ->
                if (m === player && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onFirstFrame()
                false
            }
            mp.setOnErrorListener { m, what, extra ->
                if (m === player) {
                    release()
                    onFail("Video tidak dapat diputar (kode $what/$extra). Coba MP4 H.264 720p.")
                }
                true
            }
            player = mp
            mp.prepareAsync()
        } catch (e: Exception) {
            try { mp.release() } catch (e2: Exception) { }
            player = null
            surface?.release()
            surface = null
            onFail("Video tidak dapat dibuka: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun release() {
        val mp = player
        player = null
        if (mp != null) {
            try { mp.setOnErrorListener(null); mp.setOnInfoListener(null) } catch (e: Exception) { }
            try { mp.stop() } catch (e: Exception) { }
            try { mp.release() } catch (e: Exception) { }
        }
        surface?.release()
        surface = null
        vw = 0
        vh = 0
    }

    private fun crop() {
        val w = tv.width.toFloat()
        val h = tv.height.toFloat()
        if (w <= 0f || h <= 0f || vw <= 0 || vh <= 0) return
        val scale = max(w / vw, h / vh)
        val m = Matrix()
        m.setScale(vw * scale / w, vh * scale / h, w / 2f, h / 2f)
        tv.setTransform(m)
    }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
        if (want) begin()
    }

    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = crop()

    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
        release()
        return true
    }

    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
}