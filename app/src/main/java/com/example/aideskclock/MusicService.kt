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
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MusicService : Service() {

    interface Listener {
        fun onSongChanged(song: Song?, art: Bitmap?)
        fun onPlayStateChanged(isPlaying: Boolean)
        fun onModeChanged()
        fun onError(message: String)
    }

    inner class LocalBinder : Binder() {
        fun getService(): MusicService = this@MusicService
    }

    companion object {
        const val ACTION_TOGGLE = "com.example.aideskclock.music.TOGGLE"
        const val ACTION_PREV = "com.example.aideskclock.music.PREV"
        const val ACTION_NEXT = "com.example.aideskclock.music.NEXT"
        const val ACTION_PLAY_INDEX = "com.example.aideskclock.music.PLAY_INDEX"
        const val ACTION_TOGGLE_SHUFFLE = "com.example.aideskclock.music.TOGGLE_SHUFFLE"
        const val ACTION_CYCLE_REPEAT = "com.example.aideskclock.music.CYCLE_REPEAT"
        const val ACTION_STOP_SERVICE = "com.example.aideskclock.music.STOP_SERVICE"

        const val EXTRA_INDEX = "index"

        private const val TAG = "MusicService"
        private const val CHANNEL_ID = "music_channel"
        private const val NOTIFICATION_ID = 42
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val artExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager

    private var player: MediaPlayer? = null
    private var isPlayerPrepared = false
    private var focusRequest: AudioFocusRequest? = null

    var listener: Listener? = null

    // State pemutaran
    private var playlist: List<Song> = emptyList()
    private var shuffleList: List<Int> = emptyList()
    private var playIndex = -1 // indeks di playlist murni

    var isPlaying = false
        private set

    var shuffle = false
        private set

    /** 0 = off, 1 = repeat all, 2 = repeat one */
    var repeatMode = 0
        private set

    var currentSong: Song? = null
        private set

    var currentArt: Bitmap? = null
        private set

    val position: Int
        get() = try {
            if (isPlayerPrepared) player?.currentPosition ?: 0 else 0
        } catch (e: Exception) {
            0
        }

    val duration: Int
        get() = try {
            if (isPlayerPrepared) player?.duration ?: 0 else 0
        } catch (e: Exception) {
            0
        }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focus ->
        when (focus) {
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.2f, 0.2f)
            AudioManager.AUDIOFOCUS_GAIN -> {
                player?.setVolume(1.0f, 1.0f)
                // tidak otomatis lanjut jika di-pause pengguna
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pause()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()

        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        registerReceiver(noisyReceiver, filter)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> togglePlayPause()
            ACTION_PREV -> playPrev()
            ACTION_NEXT -> playNext()
            ACTION_PLAY_INDEX -> {
                val idx = intent.getIntExtra(EXTRA_INDEX, -1)
                if (idx >= 0) playIndex(idx)
            }
            ACTION_TOGGLE_SHUFFLE -> toggleShuffle()
            ACTION_CYCLE_REPEAT -> cycleRepeat()
            ACTION_STOP_SERVICE -> stopSelfAndForeground()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        artExecutor.shutdownNow()
        try {
            unregisterReceiver(noisyReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Gagal unregister noisyReceiver", e)
        }
        abandonFocus()
        releasePlayer()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- kontrol utama

    fun playIndex(index: Int) {
        val src = PlaybackQueue.songs.ifEmpty { LibraryRepository.songs }
        playlist = src
        rebuildShuffle()
        if (playlist.isEmpty() || index !in playlist.indices) return
        playIndex = index
        val song = playlist[index]
        currentSong = song
        currentArt = null

        loadArtAsync(song)
        playSongInternal(song)
    }

    fun togglePlayPause() {
        if (currentSong == null) {
            if (playlist.isEmpty()) ensureQueueFromLibrary()
            if (playlist.isNotEmpty()) playIndex(0)
            return
        }
        if (isPlaying) pause() else resume()
    }

    fun resume() {
        if (currentSong == null) return
        if (requestFocus()) {
            try {
                player?.start()
                isPlaying = true
                startForegroundIfNeeded()
                notifyPlayState()
            } catch (e: Exception) {
                Log.e(TAG, "Gagal resume", e)
                notifyError("Gagal melanjutkan pemutaran")
            }
        }
    }

    fun pause() {
        try {
            player?.pause()
        } catch (e: Exception) {
            Log.w(TAG, "Gagal pause", e)
        }
        isPlaying = false
        stopForeground(STOP_FOREGROUND_DETACH)
        updateNotification()
        notifyPlayState()
    }

    fun playNext() {
        if (playlist.isEmpty()) return
        if (repeatMode == 2) {
            // Ulangi 1 lagu
            currentSong?.let { playSongInternal(it) }
            return
        }
        val nextIdx = getNextIndex()
        if (nextIdx >= 0) {
            playIndex(nextIdx)
        } else {
            // Sudah di ujung playlist
            pause()
            seekTo(0)
        }
    }

    fun playPrev() {
        if (playlist.isEmpty()) return
        // Jika sudah diputar > 3 detik, lompat ke awal lagu
        if (position > 3000) {
            seekTo(0)
            return
        }
        val prevIdx = getPrevIndex()
        if (prevIdx >= 0) {
            playIndex(prevIdx)
        } else {
            seekTo(0)
        }
    }

    fun seekTo(msec: Int) {
        try {
            if (isPlayerPrepared) player?.seekTo(msec)
        } catch (e: Exception) {
            Log.w(TAG, "Gagal seekTo", e)
        }
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        rebuildShuffle()
        listener?.onModeChanged()
        updateNotification()
    }

    fun cycleRepeat() {
        repeatMode = (repeatMode + 1) % 3
        listener?.onModeChanged()
        updateNotification()
    }

    fun reloadQueue() {
        val newSongs = PlaybackQueue.songs.ifEmpty { LibraryRepository.songs }
        playlist = newSongs
        rebuildShuffle()
        // Sesuaikan playIndex jika lagu yang sama masih ada
        currentSong?.let { cur ->
            val idx = playlist.indexOfFirst { it.uri == cur.uri }
            if (idx >= 0) playIndex = idx
        }
    }

    // ---------------------------------------------------------------- internal player

    private fun ensureQueueFromLibrary() {
        if (playlist.isEmpty()) {
            val src = PlaybackQueue.songs.ifEmpty { LibraryRepository.songs }
            playlist = src
            rebuildShuffle()
        }
    }

    private fun rebuildShuffle() {
        val size = playlist.size
        if (size == 0) {
            shuffleList = emptyList()
            return
        }
        val list = (0 until size).toMutableList()
        list.shuffle()
        // Pastikan lagu yang sedang diputar ditaruh di depan acakan
        if (playIndex >= 0 && playIndex < playlist.size) {
            list.remove(playIndex)
            list.add(0, playIndex)
        }
        shuffleList = list
    }

    private fun getNextIndex(): Int {
        if (playlist.isEmpty()) return -1
        return if (shuffle) {
            val orderPos = shuffleList.indexOf(playIndex)
            if (orderPos in 0 until shuffleList.size - 1) {
                shuffleList[orderPos + 1]
            } else if (repeatMode == 1) {
                shuffleList.firstOrNull() ?: -1
            } else -1
        } else {
            if (playIndex in 0 until playlist.size - 1) {
                playIndex + 1
            } else if (repeatMode == 1) {
                0
            } else -1
        }
    }

    private fun getPrevIndex(): Int {
        if (playlist.isEmpty()) return -1
        return if (shuffle) {
            val orderPos = shuffleList.indexOf(playIndex)
            if (orderPos > 0) {
                shuffleList[orderPos - 1]
            } else if (repeatMode == 1) {
                shuffleList.lastOrNull() ?: -1
            } else -1
        } else {
            if (playIndex > 0) {
                playIndex - 1
            } else if (repeatMode == 1) {
                playlist.size - 1
            } else -1
        }
    }

    private fun playSongInternal(song: Song) {
        releasePlayer()
        if (!requestFocus()) {
            notifyError("Gagal mendapatkan Audio Focus")
            return
        }

        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(applicationContext, Uri.parse(song.uri))
            mp.setOnPreparedListener {
                isPlayerPrepared = true
                mp.start()
                isPlaying = true
                startForegroundIfNeeded()
                notifySong()
                notifyPlayState()
            }
            mp.setOnCompletionListener {
                playNext()
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaPlayer error: $what / $extra")
                isPlayerPrepared = false
                isPlaying = false
                notifyPlayState()
                notifyError(getString(R.string.error_cannot_play, song.title))
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.e(TAG, "Gagal menyiapkan MediaPlayer untuk ${song.uri}", e)
            releasePlayer()
            isPlaying = false
            notifyPlayState()
            notifyError(getString(R.string.error_cannot_play, song.title))
        }
    }

    private fun releasePlayer() {
        isPlayerPrepared = false
        player?.let {
            try {
                it.stop()
            } catch (e: Exception) {
                // abaikan
            }
            try {
                it.release()
            } catch (e: Exception) {
                // abaikan
            }
        }
        player = null
    }

    // ------------------------------------------------------------ sampul album

    private fun loadArtAsync(song: Song) {
        artExecutor.execute {
            val bmp = extractArt(song)
            mainHandler.post {
                if (currentSong?.id == song.id) {
                    currentArt = bmp
                    notifySong()
                    updateNotification()
                }
            }
        }
    }

    private fun extractArt(song: Song): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            if (song.uri.startsWith("file://") || song.uri.startsWith("/")) {
                val path = Uri.parse(song.uri).path ?: song.uri
                mmr.setDataSource(path)
            } else {
                mmr.setDataSource(applicationContext, Uri.parse(song.uri))
            }
            val raw = mmr.embeddedPicture ?: return null
            val opt = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, opt)
        } catch (e: Exception) {
            null
        } finally {
            try {
                mmr.release()
            } catch (e: Exception) {
                // abaikan
            }
        }
    }

    // ------------------------------------------------------------ Audio Focus

    @Suppress("DEPRECATION")
    private fun requestFocus(): Boolean {
        if (Build.VERSION.SDK_INT >= 26) {
            val attr = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attr)
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
            focusRequest = req
            return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            return audioManager.requestAudioFocus(
                audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            audioManager.abandonAudioFocus(audioFocusListener)
        }
    }

    // ------------------------------------------------------------ notifikasi

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Kontrol pemutar musik"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(ch)
        }
    }

    private fun startForegroundIfNeeded() {
        val n = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, n)
            }
        } catch (e: Exception) {
            Log.w(TAG, "startForeground gagal", e)
        }
    }

    private fun updateNotification() {
        if (currentSong != null) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun stopSelfAndForeground() {
        pause()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(): Notification {
        val song = currentSong
        val title = song?.title ?: getString(R.string.no_song_selected)
        val artist = song?.artist ?: getString(R.string.unknown_artist)

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_PAGE, 1)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            pendingIntentFlags()
        )

        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val style = if (Build.VERSION.SDK_INT >= 21) {
            @Suppress("DEPRECATION")
            android.app.Notification.MediaStyle()
                .setShowActionsInCompactView(0, 1, 2)
        } else null

        if (style != null) {
            @Suppress("DEPRECATION")
            builder.setStyle(style)
        }

        builder.setSmallIcon(R.drawable.ic_music)
            .setContentTitle(title)
            .setContentText(artist)
            .setLargeIcon(currentArt)
            .setContentIntent(openIntent)
            .setOngoing(isPlaying)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(ThemeColors.get(this, R.color.purple_deep))

        // Action Prev
        builder.addAction(
            R.drawable.ic_prev,
            getString(R.string.action_prev),
            servicePendingIntent(ACTION_PREV, 1)
        )

        // Action Play/Pause
        val playIcon = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        val playTitle = if (isPlaying) getString(R.string.action_pause) else getString(R.string.action_play)
        builder.addAction(playIcon, playTitle, servicePendingIntent(ACTION_TOGGLE, 2))

        // Action Next
        builder.addAction(
            R.drawable.ic_next,
            getString(R.string.action_next),
            servicePendingIntent(ACTION_NEXT, 3)
        )

        return builder.build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MusicService::class.java).setAction(action)
        return if (Build.VERSION.SDK_INT >= 26) {
            PendingIntent.getForegroundService(this, requestCode, intent, pendingIntentFlags())
        } else {
            PendingIntent.getService(this, requestCode, intent, pendingIntentFlags())
        }
    }

    private fun pendingIntentFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

    // ------------------------------------------------------------ callback listener

    private fun notifySong() {
        mainHandler.post { listener?.onSongChanged(currentSong, currentArt) }
    }

    private fun notifyPlayState() {
        mainHandler.post { listener?.onPlayStateChanged(isPlaying) }
    }

    private fun notifyError(msg: String) {
        mainHandler.post { listener?.onError(msg) }
    }
}