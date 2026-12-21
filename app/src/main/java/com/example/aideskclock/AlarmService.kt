package com.example.aideskclock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.content.ContextCompat

class AlarmService : Service() {

    companion object {
        const val ACTION_RING = "com.example.aideskclock.alarm.RING"
        const val ACTION_STOP = "com.example.aideskclock.alarm.STOP"
        const val ACTION_SNOOZE = "com.example.aideskclock.alarm.SNOOZE"
        const val EXTRA_ID = "alarm_id"
        private const val TAG = "AlarmService"
        private const val CHANNEL = "alarm"
        private const val NOTIF_ID = 77
        private const val MISSED_ID = 78
        private const val TIMEOUT_MS = 5 * 60 * 1000L

        @Volatile var ringing = false
        @Volatile var onEnded: (() -> Unit)? = null
        @Volatile var currentRingId = -1
        val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

        fun notifyState() {
            Handler(Looper.getMainLooper()).post { listeners.forEach { it() } }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var nm: NotificationManager
    private var sound: SoundPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var focusRequest: AudioFocusRequest? = null
    private var currentId = -1
    private val focusListener = AudioManager.OnAudioFocusChangeListener { }
    private val timeout = Runnable { finishAlarm(missed = true) }

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(
                CHANNEL, getString(R.string.alarm_channel), NotificationManager.IMPORTANCE_HIGH
            )
            ch.setSound(null, null) // suara diputar sendiri lewat STREAM_ALARM
            ch.enableVibration(false)
            nm.createNotificationChannel(ch)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getIntExtra(EXTRA_ID, -1) ?: -1
        val alarm = AlarmRepository.get(this, id)
        // Wajib di Android 8+: setiap startForegroundService harus diikuti startForeground.
        promote(buildNotification(alarm, null))

        when (intent?.action) {
            ACTION_RING -> if (alarm != null) startRinging(alarm) else finishAlarm(false)
            ACTION_SNOOZE -> {
                if (ringing && alarm != null) {
                    AlarmScheduler.snooze(this, alarm.id, AlarmPrefs.snooze(this))
                }
                finishAlarm(false)
            }
            else -> finishAlarm(false) // ACTION_STOP atau tidak dikenal
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    // ------------------------------------------------------------ alarm

    private fun startRinging(a: Alarm) {
        cleanup()
        currentId = a.id
        currentRingId = a.id
        ringing = true

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aideskclock:alarm").also {
            it.acquire(TIMEOUT_MS + 15_000L)
        }
        requestFocus()

        val vol = AlarmPrefs.volume(this).coerceIn(10, 100) / 100f
        val sp = SoundPlayer(this)
        sound = sp
        val note = when (sp.play(a.sound, loop = true, volume = vol)) {
            SoundPlayer.Result.FALLBACK -> getString(R.string.alarm_fallback_note)
            SoundPlayer.Result.FAILED -> getString(R.string.alarm_sound_failed)
            else -> null
        }
        nm.notify(NOTIF_ID, buildNotification(a, note))
        vibrate()
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, TIMEOUT_MS)
        notifyState()
        if (!MainActivity.visible) launchAlarmScreen(a.id)
    }

    private fun finishAlarm(missed: Boolean) {
        val id = currentId
        val was = ringing
        main.removeCallbacks(timeout)
        cleanup()
        main.post {
            onEnded?.invoke()
            notifyState()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (missed && was) postMissed(id)
        stopSelf()
    }

    private fun cleanup() {
        ringing = false
        currentId = -1
        currentRingId = -1
        sound?.stop()
        sound = null
        try {
            (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.cancel()
        } catch (e: Exception) {
            Log.w(TAG, "cancel getar gagal", e)
        }
        abandonFocus()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun launchAlarmScreen(id: Int) {
        try {
            startActivity(
                Intent(this, AlarmActivity::class.java)
                    .putExtra(EXTRA_ID, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
        } catch (e: Exception) {
            Log.w(TAG, "tidak bisa membuka layar alarm", e)
        }
    }

    // ------------------------------------------------------------ audio focus & getar

    private fun attrs() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    @Suppress("DEPRECATION")
    private fun requestFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs())
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        } else {
            am.requestAudioFocus(focusListener, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            am.abandonAudioFocus(focusListener)
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (!v.hasVibrator()) return
        val pattern = longArrayOf(0, 700, 700)
        try {
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, 0))
            else v.vibrate(pattern, 0)
        } catch (e: Exception) {
            Log.w(TAG, "getar gagal", e)
        }
    }

    // ------------------------------------------------------------ notifikasi

    private fun promote(n: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            Log.w(TAG, "startForeground gagal", e)
        }
    }

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or
        (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun servicePi(action: String, id: Int, code: Int): PendingIntent {
        val i = Intent(this, AlarmService::class.java).setAction(action).putExtra(EXTRA_ID, id)
        return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, code, i, flags())
        else PendingIntent.getService(this, code, i, flags())
    }

    private fun builder(): Notification.Builder =
        if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
        else @Suppress("DEPRECATION") Notification.Builder(this).setPriority(Notification.PRIORITY_MAX)

    private fun buildNotification(a: Alarm?, note: String?): Notification {
        val title = a?.label?.takeIf { it.isNotBlank() } ?: getString(R.string.alarm_ringing)
        val b = builder()
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(title)
            .setContentText(note ?: a?.timeText() ?: getString(R.string.alarm_ringing))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setColor(ContextCompat.getColor(this, R.color.purple_deep))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (a != null) {
            val open = PendingIntent.getActivity(
                this, 1,
                Intent(this, AlarmActivity::class.java)
                    .putExtra(EXTRA_ID, a.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                flags()
            )
            @Suppress("DEPRECATION")
            b.setContentIntent(open)
                .setFullScreenIntent(open, true)
                .addAction(R.drawable.ic_close, getString(R.string.alarm_stop), servicePi(ACTION_STOP, a.id, 10))
                .addAction(
                    R.drawable.ic_refresh,
                    getString(R.string.alarm_snooze_action, AlarmPrefs.snooze(this)),
                    servicePi(ACTION_SNOOZE, a.id, 11)
                )
        }
        return b.build()
    }

    private fun postMissed(id: Int) {
        val a = AlarmRepository.get(this, id)
        val n = builder()
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(getString(R.string.alarm_missed))
            .setContentText(a?.label?.takeIf { it.isNotBlank() } ?: a?.timeText() ?: "")
            .setAutoCancel(true)
            .build()
        nm.notify(MISSED_ID, n)
    }
}