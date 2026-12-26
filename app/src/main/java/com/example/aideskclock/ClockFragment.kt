package com.example.aideskclock

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.TextureView
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ClockFragment : Fragment(R.layout.fragment_clock) {

    private lateinit var face: ClockFaceView
    private lateinit var weatherBox: View
    private lateinit var tvWeatherIcon: TextView
    private lateinit var tvWeatherText: TextView
    private lateinit var tvWeatherCity: TextView
    private lateinit var liveVideo: TextureView
    private lateinit var liveOverlay: View
    private lateinit var live: LiveBackground
    private lateinit var clockVisualizer: VisualizerView
    private lateinit var tvClockSongInfo: TextView

    private val slotFormat = SimpleDateFormat("HH:mm", Locale("id", "ID"))
    private val handler = Handler(Looper.getMainLooper())

    private var service: MusicService? = null
    private var bound = false
    private var boundContext: Context? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val s = (binder as MusicService.LocalBinder).getService()
            service = s
            s.listener = object : MusicService.Listener {
                override fun onSongChanged(song: Song?, art: Bitmap?) {
                    renderClockVisualizer()
                }
                override fun onPlayStateChanged(isPlaying: Boolean) {
                    renderClockVisualizer()
                }
                override fun onModeChanged() {}
                override fun onError(message: String) {}
            }
            renderClockVisualizer()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            renderClockVisualizer()
        }
    }

    /** Tiap detik jika detik ditampilkan, selain itu hanya tiap menit (hemat baterai). */
    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            face.setTime(now)
            val delay = if (face.options.showSeconds) 1000L - (now % 1000L) else 60_000L - (now % 60_000L)
            handler.postDelayed(this, delay + 5L)
        }
    }

    /** Cek cuaca saat tampil, lalu tiap 6 jam selama Clock terlihat. */
    private val weatherTick = object : Runnable {
        override fun run() {
            val c = context ?: return
            if (WeatherRepository.enabled(c)) {
                WeatherRepository.refresh(c, false) {
                    if (isAdded && view != null) renderWeather()
                }
            }
            handler.postDelayed(this, WeatherRepository.AUTO_INTERVAL_MS)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        face = view.findViewById(R.id.clockFace)
        weatherBox = view.findViewById(R.id.weatherBox)
        tvWeatherIcon = view.findViewById(R.id.tvWeatherIcon)
        tvWeatherText = view.findViewById(R.id.tvWeatherText)
        tvWeatherCity = view.findViewById(R.id.tvWeatherCity)
        liveVideo = view.findViewById(R.id.liveVideo)
        liveOverlay = view.findViewById(R.id.liveOverlay)
        clockVisualizer = view.findViewById(R.id.clockVisualizer)
        tvClockSongInfo = view.findViewById(R.id.tvClockSongInfo)

        live = LiveBackground(
            liveVideo,
            onFail = { msg -> onLiveFailed(msg) },
            onFirstFrame = { liveVideo.animate().alpha(1f).setDuration(400).start() }
        )
    }

    override fun onStart() {
        super.onStart()
        bindMusicService()
    }

    override fun onResume() {
        super.onResume()
        applyLook()
        renderWeather()
        renderClockVisualizer()
        applyLive()
        handler.removeCallbacks(tick)
        handler.post(tick)
        handler.removeCallbacks(weatherTick)
        handler.post(weatherTick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(weatherTick)
        face.pause()
        stopLive()
        super.onPause()
    }

    override fun onStop() {
        unbindMusicService()
        super.onStop()
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        live.stop()
        super.onDestroyView()
    }

    private fun bindMusicService() {
        if (bound) return
        val app = requireContext().applicationContext
        boundContext = app
        val intent = Intent(app, MusicService::class.java)
        bound = app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    private fun unbindMusicService() {
        if (!bound) return
        boundContext?.let {
            service?.listener = null
            it.unbindService(connection)
        }
        bound = false
        boundContext = null
        service = null
    }

    private fun applyLook() {
        val ctx = requireContext()
        val p = ThemeManager.palette(ctx)
        face.options = ClockPrefs.load(ctx)
        face.setColors(p.textPrimary, p.accent, p.textMuted, p.surface, p.bgBottom)
        tvWeatherText.setTextColor(p.textSecondary)
        tvWeatherCity.setTextColor(p.textSecondary)
        tvWeatherText.setShadowLayer(8f, 0f, 0f, 0xAA000000.toInt())
    }

    private fun renderClockVisualizer() {
        val ctx = context ?: return
        val vOpts = VisualizerPrefs.load(ctx)
        val s = service
        val playingNow = s?.isPlaying == true
        val song = s?.currentSong

        if (vOpts.showOnClock && song != null) {
            clockVisualizer.visibility = View.VISIBLE
            clockVisualizer.options = vOpts
            val p = ThemeManager.palette(ctx)
            clockVisualizer.setColors(p.textPrimary, p.accent, p.accentDeep, p.textMuted, p.surface, p.bgBottom)
            clockVisualizer.isPlaying = playingNow

            if (vOpts.showSongInfoOnClock) {
                tvClockSongInfo.text = "🎵 ${song.title} • ${song.artist}"
                tvClockSongInfo.setTextColor(p.textSecondary)
                tvClockSongInfo.visibility = View.VISIBLE
            } else {
                tvClockSongInfo.visibility = View.GONE
            }
        } else {
            clockVisualizer.visibility = View.GONE
            tvClockSongInfo.visibility = View.GONE
        }
    }

    // ------------------------------------------------------------ live wallpaper

    private fun applyLive() {
        val ctx = requireContext()
        val path = LivePrefs.path(ctx)
        if (!LivePrefs.enabled(ctx) || path.isBlank()) { stopLive(); return }
        if (!AppFolders.hasStorage(ctx)) { stopLive(); return }
        if (path == LivePrefs.failedPath) { stopLive(); return }
        if (!File(path).isFile) {
            stopLive()
            LivePrefs.failedPath = path
            Toast.makeText(ctx, R.string.live_missing_toast, Toast.LENGTH_LONG).show()
            return
        }
        liveOverlay.setBackgroundColor(Color.BLACK)
        liveOverlay.alpha = LivePrefs.overlay(ctx).coerceIn(0, 90) / 100f
        liveOverlay.visibility = View.VISIBLE
        liveVideo.alpha = 0f
        liveVideo.visibility = View.VISIBLE
        live.play(path)
    }

    private fun stopLive() {
        if (!::live.isInitialized) return
        live.stop()
        liveVideo.visibility = View.GONE
        liveOverlay.visibility = View.GONE
    }

    private fun onLiveFailed(msg: String) {
        val ctx = context ?: return
        LivePrefs.failedPath = LivePrefs.path(ctx)
        stopLive()
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------ cuaca

    private fun renderWeather() {
        val ctx = context ?: return
        if (!WeatherRepository.enabled(ctx)) {
            weatherBox.visibility = View.GONE
            return
        }
        weatherBox.visibility = View.VISIBLE
        val place = WeatherRepository.place(ctx)
        val cur = WeatherRepository.current(ctx)
        if (cur == null) {
            tvWeatherIcon.text = "☁️"
            tvWeatherText.setText(R.string.weather_unavailable)
            tvWeatherCity.text = place.label
        } else {
            val f = cur.f
            tvWeatherIcon.text = WeatherText.icon(f)
            tvWeatherText.text = WeatherText.temp(ctx, f) + " | " + WeatherText.label(f)
            var line = place.label + " · " + getString(R.string.wx_slot, slotFormat.format(Date(f.atMs)))
            if (cur.outdated || WeatherRepository.lastFailed) {
                line += " · " + getString(R.string.weather_stale_suffix)
            }
            tvWeatherCity.text = line
        }
        tvWeatherCity.visibility = if (tvWeatherCity.text.isEmpty()) View.GONE else View.VISIBLE
    }
}