package com.example.aideskclock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.random.Random

class MusicService : Service(),
    MediaPlayer.OnPreparedListener,
    MediaPlayer.OnCompletionListener,
    MediaPlayer.OnErrorListener,
    AudioManager.OnAudioFocusChangeListener {

    interface Listener {
        fun onSongChanged(song: Song?, art: Bitmap?)
        fun onPlayStateChanged(isPlaying: Boolean)
        fun onMessage(text: String)
        fun onModeChanged() {}
    }

    inner class LocalBinder : Binder() {
        fun getService(): MusicService = this@MusicService
    }

    companion object {
        private const val TAG = "MusicService"
        const val ACTION_PLAY_INDEX = "com.example.aideskclock.action.PLAY_INDEX"
        const val ACTION_TOGGLE = "com.example.aideskclock.action.TOGGLE"
        const val ACTION_NEXT = "com.example.aideskclock.action.NEXT"
        const val ACTION_PREV = "com.example.aideskclock.action.PREV"
        const val ACTION_STOP = "com.example.aideskclock.action.STOP"
        const val EXTRA_INDEX = "index"

        private const val CHANNEL_ID = "music_playback"
        private const val NOTIFICATION_ID = 42
        private const val ART_SIZE = 320
        private const val NOTIFICATION_ART_SIZE = 256
    }

    var listener: Listener? = null

    var shuffle = false
        private set

    /** 0 = off, 1 = repeat all, 2 = repeat one */
    var repeatMode = 0
        private set

    private val history = ArrayList<Int>()

    fun toggleShuffle() {
        shuffle = !shuffle
        history.clear()
        savePlayerPrefs()
        listener?.onModeChanged()
    }

    fun cycleRepeat() {
        repeatMode = (repeatMode + 1) % 3
        savePlayerPrefs()
        listener?.onModeChanged()
    }

    private fun savePlayerPrefs() {
        getSharedPreferences("player", Context.MODE_PRIVATE).edit()
            .putBoolean("shuffle", shuffle).putInt("repeat", repeatMode).apply()
    }

    private fun pushHistory() {
        if (shuffle && currentIndex >= 0) {
            history.add(currentIndex)
            if (history.size > 50) history.removeAt(0)
        }
    }

    /** Mengembalikan indeks berikutnya, atau -1 jika harus berhenti. */
    private fun pickNext(auto: Boolean): Int {
        val n = queue.size
        if (n == 0) return -1
        if (shuffle) {
            if (n == 1) return if (auto && repeatMode == 0) -1 else 0
            var r: Int
            do {
                r = Random.nextInt(n)
            } while (r == currentIndex)
            return r
        }
        if (currentIndex < n - 1) return currentIndex + 1
        return if (repeatMode == 1 || !auto) 0 else -1
    }

    private val binder = LocalBinder()
    private val main = Handler(Looper.getMainLooper())
    private val artExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager
    private var focusRequest: AudioFocusRequest? = null

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private var player: MediaPlayer? = null
    private var prepared = false
    private var playWhenReady = false
    private var resumeOnFocusGain = false
    private var asyncFailures = 0

    private var queue: List<Song> = emptyList()
    private var currentIndex = -1
    private var notificationArt: Bitmap? = null

    var currentArt: Bitmap? = null
        private set

    val currentSong: Song? get() = queue.getOrNull(currentIndex)
    val isPlaying: Boolean get() = playWhenReady && player != null

    val duration: Int
        get() {
            if (prepared) {
                try {
                    val d = player?.duration ?: 0
                    if (d > 0) return d
                } catch (e: IllegalStateException) {
                    // abaikan
                }
            }
            return (currentSong?.durationMs ?: 0L).toInt()
        }

    val position: Int
        get() {
            if (!prepared) return 0
            return try {
                player?.currentPosition ?: 0
            } catch (e: IllegalStateException) {
                0
            }
        }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPlaying) {
                pause(demote = true)
            }
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate() {
        super.onCreate()
        val pp = getSharedPreferences("player", Context.MODE_PRIVATE)
        shuffle = pp.getBoolean("shuffle", false)
        repeatMode = pp.getInt("repeat", 0)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW
            )
            channel.setShowBadge(false)
            notificationManager.createNotificationChannel(channel)
        }
        registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Wajib di Android 8+: setiap startForegroundService harus diikuti startForeground.
        promoteForeground()

        when (intent?.action) {
            ACTION_PLAY_INDEX -> {
                queue = PlaybackQueue.songs
                history.clear()
                playIndex(intent.getIntExtra(EXTRA_INDEX, 0))
            }
            ACTION_TOGGLE -> togglePlayPause()
            ACTION_NEXT -> next()
            ACTION_PREV -> previous()
            ACTION_STOP -> stopPlayback()
        }

        if (player == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releasePlayer()
        abandonFocus()
        try {
            unregisterReceiver(noisyReceiver)
        } catch (e: IllegalArgumentException) {
            // sudah tidak terdaftar
        }
        artExecutor.shutdownNow()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- API untuk UI (binder)

    fun seekTo(ms: Int) {
        if (!prepared) return
        try {
            player?.seekTo(ms)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "seekTo gagal", e)
        }
    }

    /** Dipanggil setelah library di-refresh. Hentikan playback jika lagu aktif sudah hilang. */
    fun reloadQueue() {
        val uri = currentSong?.uri ?: return
        val library = LibraryRepository.songs
        if (library.isNotEmpty() && library.none { it.uri == uri }) stopPlayback()
    }

    // ---------------------------------------------------------------- kontrol playback

    private fun playIndex(startIndex: Int) {
        if (queue.isEmpty()) {
            stopPlayback()
            return
        }
        var index = startIndex.coerceIn(0, queue.size - 1)
        for (attempt in queue.indices) {
            val song = queue[index]
            if (startPlayer(song, index)) return
            listener?.onMessage(getString(R.string.error_cannot_play, song.title))
            index = (index + 1) % queue.size
        }
        stopPlayback()
    }

    private fun startPlayer(song: Song, index: Int): Boolean {
        releasePlayer()
        currentIndex = index
        currentArt = null
        notificationArt = null
        playWhenReady = true
        resumeOnFocusGain = false
        requestFocus()
        return try {
            val mp = MediaPlayer()
            player = mp
            prepared = false
            mp.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setAudioAttributes(audioAttributes)
            mp.setDataSource(applicationContext, Uri.parse(song.uri))
            mp.setOnPreparedListener(this)
            mp.setOnCompletionListener(this)
            mp.setOnErrorListener(this)
            mp.prepareAsync()
            listener?.onSongChanged(song, null)
            listener?.onPlayStateChanged(true)
            loadArt(song)
            promoteForeground()
            true
        } catch (e: Exception) {
            // File dipindah/dihapus, izin hilang, atau format tidak didukung
            Log.w(TAG, "Gagal membuka ${song.uri}", e)
            releasePlayer()
            false
        }
    }

    private fun togglePlayPause() {
        when {
            player == null -> if (currentSong != null) playIndex(currentIndex)
            playWhenReady -> pause(demote = true)
            else -> resume()
        }
    }

    private fun pause(demote: Boolean) {
        if (!playWhenReady) return
        playWhenReady = false
        if (prepared) {
            try {
                player?.pause()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "pause gagal", e)
            }
        }
        listener?.onPlayStateChanged(false)
        if (demote) demoteForeground() else updateNotification()
    }

    private fun resume() {
        val mp = player ?: return
        requestFocus()
        playWhenReady = true
        if (prepared) {
            try {
                mp.start()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "start gagal", e)
            }
        }
        listener?.onPlayStateChanged(true)
        promoteForeground()
    }

    private fun next() {
        val i = pickNext(auto = false)
        if (i >= 0) {
            pushHistory()
            playIndex(i)
        }
    }

    private fun previous() {
        if (queue.isEmpty()) return
        if (position > 3000) {
            seekTo(0)
            return
        }
        if (shuffle && history.isNotEmpty()) {
            playIndex(history.removeAt(history.size - 1))
        } else {
            playIndex((currentIndex - 1 + queue.size) % queue.size)
        }
    }

    private fun stopPlayback() {
        playWhenReady = false
        resumeOnFocusGain = false
        releasePlayer()
        abandonFocus()
        currentIndex = -1
        currentArt = null
        notificationArt = null
        listener?.onSongChanged(null, null)
        listener?.onPlayStateChanged(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releasePlayer() {
        try {
            player?.release()
        } catch (e: Exception) {
            Log.w(TAG, "release gagal", e)
        }
        player = null
        prepared = false
    }

    // ---------------------------------------------------------------- MediaPlayer callbacks

    override fun onPrepared(mp: MediaPlayer) {
        if (mp !== player) return
        prepared = true
        asyncFailures = 0
        if (playWhenReady) mp.start()
        listener?.onPlayStateChanged(playWhenReady)
        updateNotification()
    }

    override fun onCompletion(mp: MediaPlayer) {
        if (mp !== player) return
        if (repeatMode == 2) {
            playIndex(currentIndex)
            return
        }
        val i = pickNext(auto = true)
        if (i >= 0) {
            pushHistory()
            playIndex(i)
        } else {
            stopPlayback()
        }
    }

    override fun onError(mp: MediaPlayer, what: Int, extra: Int): Boolean {
        if (mp !== player) return true
        main.post { handleAsyncError() }
        return true
    }

    private fun handleAsyncError() {
        val song = currentSong ?: return
        listener?.onMessage(getString(R.string.error_cannot_play, song.title))
        asyncFailures++
        if (asyncFailures >= queue.size) {
            asyncFailures = 0
            stopPlayback()
        } else {
            playIndex((currentIndex + 1) % queue.size)
        }
    }

    // ---------------------------------------------------------------- audio focus

    private fun requestFocus(): Boolean {
        val result = if (Build.VERSION.SDK_INT >= 26) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(audioAttributes)
                .setOnAudioFocusChangeListener(this)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN
            )
        }
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(this)
        }
    }

    override fun onAudioFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                try {
                    player?.setVolume(1f, 1f)
                } catch (e: IllegalStateException) {
                    // abaikan
                }
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resume()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pause(demote = true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (isPlaying) {
                    resumeOnFocusGain = true
                    pause(demote = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try {
                    player?.setVolume(0.2f, 0.2f)
                } catch (e: IllegalStateException) {
                    // abaikan
                }
            }
        }
    }

    // ---------------------------------------------------------------- album art

    private fun loadArt(song: Song) {
        artExecutor.execute {
            var bmp: Bitmap? = null
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(applicationContext, Uri.parse(song.uri))
                retriever.embeddedPicture?.let { bmp = decodeArt(it) }
            } catch (e: Exception) {
                // tidak ada art / file tidak terbaca
            } finally {
                try {
                    retriever.release()
                } catch (e: Exception) {
                    // abaikan
                }
            }
            val small = bmp?.let { scaleDown(it, NOTIFICATION_ART_SIZE) }
            main.post {
                if (currentSong?.uri == song.uri && player != null) {
                    currentArt = bmp
                    notificationArt = small
                    listener?.onSongChanged(song, bmp)
                    updateNotification()
                }
            }
        }
    }

    private fun decodeArt(data: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= ART_SIZE &&
            bounds.outHeight / (sample * 2) >= ART_SIZE
        ) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(data, 0, data.size, opts)
    }

    private fun scaleDown(src: Bitmap, max: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= max) return src
        val ratio = max.toFloat() / longest
        return Bitmap.createScaledBitmap(
            src, (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1), true
        )
    }

    // ---------------------------------------------------------------- notifikasi & foreground

    private fun promoteForeground() {
        try {
            val n = buildNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, n)
            }
        } catch (e: Exception) {
            Log.w(TAG, "startForeground gagal", e)
        }
    }

    private fun demoteForeground() {
        stopForeground(STOP_FOREGROUND_DETACH)
        updateNotification()
    }

    private fun updateNotification() {
        if (player == null) return
        try {
            notificationManager.notify(NOTIFICATION_ID, buildNotification())
        } catch (e: Exception) {
            Log.w(TAG, "notify gagal", e)
        }
    }

    private fun immutableFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MusicService::class.java).setAction(action)
        return if (Build.VERSION.SDK_INT >= 26) {
            PendingIntent.getForegroundService(this, requestCode, intent, immutableFlags())
        } else {
            PendingIntent.getService(this, requestCode, intent, immutableFlags())
        }
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_PAGE, 1)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, 0, intent, immutableFlags())
    }

    @Suppress("DEPRECATION")
    private fun buildNotification(): Notification {
        val song = currentSong
        val playing = playWhenReady
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this).setPriority(Notification.PRIORITY_LOW)
        }
        builder
            .setSmallIcon(R.drawable.ic_music)
            .setContentTitle(song?.title ?: getString(R.string.app_name))
            .setContentText(song?.artist ?: "")
            .setLargeIcon(notificationArt)
            .setContentIntent(openAppPendingIntent())
            .setDeleteIntent(servicePendingIntent(ACTION_STOP, 4))
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setColor(ContextCompat.getColor(this, R.color.purple_deep))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                R.drawable.ic_prev, getString(R.string.action_prev),
                servicePendingIntent(ACTION_PREV, 1)
            )
            .addAction(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                getString(if (playing) R.string.action_pause else R.string.action_play),
                servicePendingIntent(ACTION_TOGGLE, 2)
            )
            .addAction(
                R.drawable.ic_next, getString(R.string.action_next),
                servicePendingIntent(ACTION_NEXT, 3)
            )
            .setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2))
        return builder.build()
    }
}