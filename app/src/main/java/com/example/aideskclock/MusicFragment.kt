package com.example.aideskclock

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MusicFragment : Fragment(R.layout.fragment_music), MusicService.Listener {

    private enum class Sort { DATE, NAME }
    private enum class Empty { NONE, PERMISSION, NO_SONGS, NO_RESULTS }

    private lateinit var ivArt: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvArtist: TextView
    private lateinit var tvPosition: TextView
    private lateinit var tvDuration: TextView
    private lateinit var tvLibraryTitle: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var btnPlay: ImageButton
    private lateinit var btnShuffle: ImageButton
    private lateinit var btnRepeat: ImageButton
    private lateinit var btnSort: TextView
    private lateinit var etSearch: EditText
    private lateinit var rvSongs: RecyclerView
    private lateinit var emptyState: View
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptyDesc: TextView
    private lateinit var btnEmptyAction: TextView
    private lateinit var seekVolume: SeekBar
    private lateinit var tvVolumePercent: TextView
    private lateinit var musicVisualizer: VisualizerView
    private lateinit var adapter: SongAdapter

    private var library: List<Song> = emptyList()
    private var shown: List<Song> = emptyList()
    private var loaded = false
    private var sort = Sort.DATE
    private var query = ""

    private var service: MusicService? = null
    private var bound = false
    private var boundContext: Context? = null
    private var userSeeking = false
    private var askedNotificationPermission = false
    private var autoAskedStorage = false
    private var storageDenied = false

    private val handler = Handler(Looper.getMainLooper())
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!isAdded) return@registerForActivityResult
            if (granted) refreshLibrary(manual = false) else {
                storageDenied = true
                updateEmptyState()
            }
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val progressTick = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val s = (binder as MusicService.LocalBinder).getService()
            service = s
            s.listener = this@MusicFragment
            showSong(s.currentSong, s.currentArt)
            adapter.setCurrent(s.currentSong?.uri)
            setPlayIcon(s.isPlaying)
            updateModeIcons()
            updateVisualizerState()
            if (isResumed) startProgress()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            updateVisualizerState()
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ivArt = view.findViewById(R.id.ivArt)
        tvTitle = view.findViewById(R.id.tvSongTitle)
        tvArtist = view.findViewById(R.id.tvSongArtist)
        tvPosition = view.findViewById(R.id.tvPosition)
        tvDuration = view.findViewById(R.id.tvDuration)
        tvLibraryTitle = view.findViewById(R.id.tvLibraryTitle)
        seekBar = view.findViewById(R.id.seekBar)
        btnPlay = view.findViewById(R.id.btnPlay)
        btnShuffle = view.findViewById(R.id.btnShuffle)
        btnRepeat = view.findViewById(R.id.btnRepeat)
        btnSort = view.findViewById(R.id.btnSort)
        etSearch = view.findViewById(R.id.etSearch)
        rvSongs = view.findViewById(R.id.rvSongs)
        emptyState = view.findViewById(R.id.emptyState)
        tvEmptyTitle = view.findViewById(R.id.tvEmptyTitle)
        tvEmptyDesc = view.findViewById(R.id.tvEmptyDesc)
        btnEmptyAction = view.findViewById(R.id.btnEmptyAction)
        seekVolume = view.findViewById(R.id.seekVolume)
        tvVolumePercent = view.findViewById(R.id.tvVolumePercent)
        musicVisualizer = view.findViewById(R.id.musicVisualizer)

        setupList()
        setupListeners()
        setupVolumeControl()
        updateSortLabel()
        updateEmptyState()
    }

    override fun onStart() {
        super.onStart()
        bindMusicService()
        if (hasStoragePermission()) {
            refreshLibrary(manual = false)
        } else if (!autoAskedStorage) {
            autoAskedStorage = true
            storagePermission.launch(AppFolders.audioPermission())
        }
    }

    override fun onResume() {
        super.onResume()
        if (bound) startProgress()
        service?.let {
            showSong(it.currentSong, it.currentArt)
            adapter.setCurrent(it.currentSong?.uri)
            setPlayIcon(it.isPlaying)
            updateModeIcons()
        }
        updateVisualizerState()
        syncVolumeDisplay()
    }

    override fun onPause() {
        stopProgress()
        super.onPause()
    }

    override fun onStop() {
        unbindMusicService()
        super.onStop()
    }

    override fun onDestroyView() {
        ioExecutor.shutdownNow()
        super.onDestroyView()
    }

    // ---------------------------------------------------------------- listener MusicService

    override fun onSongChanged(song: Song?, art: Bitmap?) {
        showSong(song, art)
        adapter.setCurrent(song?.uri)
        updateVisualizerState()
    }

    override fun onPlayStateChanged(isPlaying: Boolean) {
        setPlayIcon(isPlaying)
        updateVisualizerState()
        if (isPlaying) startProgress() else stopProgress()
    }

    override fun onModeChanged() {
        updateModeIcons()
    }

    override fun onError(message: String) {
        if (isAdded) Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    private fun updateVisualizerState() {
        if (!isAdded) return
        val ctx = requireContext()
        val opts = VisualizerPrefs.load(ctx)
        val p = ThemeManager.palette(ctx)
        musicVisualizer.options = opts
        musicVisualizer.setColors(p.textPrimary, p.accent, p.accentDeep, p.textMuted, p.surface, p.bgBottom)
        musicVisualizer.isPlaying = service?.isPlaying == true
    }

    // ---------------------------------------------------------------- persiapa UI & event

    private fun setupList() {
        adapter = SongAdapter(
            onClick = { pos -> playAt(pos) },
            onLongClick = null
        )
        rvSongs.layoutManager = LinearLayoutManager(requireContext())
        rvSongs.adapter = adapter
    }

    private fun setupListeners() {
        btnPlay.setOnClickListener { onPlayPauseClicked() }
        view?.findViewById<View>(R.id.btnPrev)?.setOnClickListener { onSkipClicked(MusicService.ACTION_PREV) }
        view?.findViewById<View>(R.id.btnNext)?.setOnClickListener { onSkipClicked(MusicService.ACTION_NEXT) }

        btnShuffle.setOnClickListener {
            requestNotificationPermissionOnce()
            sendCommand(MusicService.ACTION_TOGGLE_SHUFFLE)
        }
        btnRepeat.setOnClickListener {
            requestNotificationPermissionOnce()
            sendCommand(MusicService.ACTION_CYCLE_REPEAT)
        }

        btnSort.setOnClickListener {
            sort = if (sort == Sort.DATE) Sort.NAME else Sort.DATE
            updateSortLabel()
            applyFilter()
        }

        view?.findViewById<View>(R.id.btnRefresh)?.setOnClickListener {
            if (hasStoragePermission()) {
                refreshLibrary(manual = true)
            } else {
                storagePermission.launch(AppFolders.audioPermission())
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                query = s?.toString() ?: ""
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else false
        }

        btnEmptyAction.setOnClickListener {
            if (!hasStoragePermission()) {
                if (storageDenied) openAppSettings() else storagePermission.launch(AppFolders.audioPermission())
            } else {
                refreshLibrary(manual = true)
            }
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) tvPosition.text = formatTime(progress.toLong())
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                userSeeking = true
            }

            override fun onStopTrackingTouch(sb: SeekBar) {
                userSeeking = false
                service?.seekTo(sb.progress)
            }
        })
    }

    private fun setupVolumeControl() {
        val am = requireContext().getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)

        seekVolume.max = maxVol
        seekVolume.progress = curVol
        tvVolumePercent.text = "${(curVol * 100 / maxVol)}%"

        seekVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    try {
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                    } catch (e: Exception) {
                        // abaikan jika dibatasi OS
                    }
                    tvVolumePercent.text = "${(progress * 100 / maxVol)}%"
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun syncVolumeDisplay() {
        if (!isAdded) return
        val am = requireContext().getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        seekVolume.progress = curVol
        tvVolumePercent.text = "${(curVol * 100 / maxVol)}%"
    }

    // ---------------------------------------------------------------- service binding

    private fun bindMusicService() {
        if (bound) return
        val app = requireContext().applicationContext
        boundContext = app
        val intent = Intent(app, MusicService::class.java)
        app.startService(intent) // menjaga service tetap hidup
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

    private fun startProgress() {
        stopProgress()
        handler.post(progressTick)
    }

    private fun stopProgress() {
        handler.removeCallbacks(progressTick)
    }

    // ---------------------------------------------------------------- library & filter

    private fun hasStoragePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            requireContext(), AppFolders.audioPermission()
        ) == PackageManager.PERMISSION_GRANTED

    private fun openAppSettings() {
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", requireContext().packageName, null)
        }
        startActivity(i)
    }

    private fun refreshLibrary(manual: Boolean) {
        val app = requireContext().applicationContext
        ioExecutor.execute {
            if (manual) {
                UsbImport.scan(app) { deliverLibrary(app, manual) }
            } else {
                deliverLibrary(app, manual)
            }
        }
    }

    private fun deliverLibrary(app: Context, manual: Boolean) {
        val result = LibraryRepository.query(app)
        activity?.runOnUiThread {
            if (!isAdded || view == null) return@runOnUiThread
            LibraryRepository.songs = result
            library = result
            loaded = true
            applyFilter()
            service?.reloadQueue()
            adapter.setCurrent(service?.currentSong?.uri)
            if (manual) {
                Toast.makeText(
                    requireContext(), getString(R.string.library_refreshed, result.size),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun applyFilter() {
        val q = query.trim()
        val sorted = if (sort == Sort.NAME) {
            library.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        } else {
            library.sortedByDescending { it.dateAdded }
        }
        shown = if (q.isEmpty()) sorted else sorted.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true) ||
                it.album.contains(q, ignoreCase = true)
        }
        adapter.submit(shown)
        PlaybackQueue.songs = shown
        service?.reloadQueue()
        updateEmptyState()
    }

    private fun updateSortLabel() {
        btnSort.setText(if (sort == Sort.NAME) R.string.sort_name else R.string.sort_date)
    }

    private fun updateEmptyState() {
        val state = when {
            !hasStoragePermission() -> Empty.PERMISSION
            library.isEmpty() -> if (loaded) Empty.NO_SONGS else Empty.NONE
            shown.isEmpty() -> Empty.NO_RESULTS
            else -> Empty.NONE
        }
        when (state) {
            Empty.PERMISSION -> {
                tvEmptyTitle.setText(R.string.perm_title)
                tvEmptyDesc.setText(R.string.perm_desc)
                btnEmptyAction.setText(
                    if (storageDenied) R.string.perm_settings_button else R.string.perm_button
                )
                btnEmptyAction.visibility = View.VISIBLE
            }
            Empty.NO_SONGS -> {
                tvEmptyTitle.setText(R.string.nosongs_title)
                tvEmptyDesc.setText(R.string.nosongs_desc)
                btnEmptyAction.setText(R.string.reload_button)
                btnEmptyAction.visibility = View.VISIBLE
            }
            Empty.NO_RESULTS -> {
                tvEmptyTitle.setText(R.string.noresult_title)
                tvEmptyDesc.setText(R.string.noresult_desc)
                btnEmptyAction.visibility = View.GONE
            }
            Empty.NONE -> {}
        }
        val showEmpty = state != Empty.NONE
        emptyState.visibility = if (showEmpty) View.VISIBLE else View.GONE
        rvSongs.visibility = if (showEmpty) View.GONE else View.VISIBLE
        tvLibraryTitle.text =
            if (library.isEmpty()) getString(R.string.library_title)
            else getString(R.string.library_title_count, shown.size)
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etSearch.windowToken, 0)
        etSearch.clearFocus()
    }

    // ---------------------------------------------------------------- kontrol

    private fun sendCommand(action: String, index: Int = -1) {
        val ctx = requireContext()
        val intent = Intent(ctx, MusicService::class.java).setAction(action)
        if (index >= 0) intent.putExtra(MusicService.EXTRA_INDEX, index)
        ContextCompat.startForegroundService(ctx, intent)
    }

    private fun playAt(index: Int) {
        if (index !in shown.indices) return
        hideKeyboard()
        requestNotificationPermissionOnce()
        PlaybackQueue.songs = shown
        sendCommand(MusicService.ACTION_PLAY_INDEX, index)
    }

    private fun onPlayPauseClicked() {
        if (shown.isEmpty() && service?.currentSong == null) {
            Toast.makeText(requireContext(), R.string.no_songs_toast, Toast.LENGTH_SHORT).show()
            return
        }
        if (service?.currentSong == null) playAt(0) else cmdToggle()
    }

    private fun cmdToggle() {
        sendCommand(MusicService.ACTION_TOGGLE)
    }

    private fun onSkipClicked(action: String) {
        if (shown.isEmpty() && service?.currentSong == null) {
            Toast.makeText(requireContext(), R.string.no_songs_toast, Toast.LENGTH_SHORT).show()
            return
        }
        if (service?.currentSong == null) playAt(0) else cmdSend(action)
    }

    private fun cmdSend(action: String) {
        sendCommand(action)
    }

    private fun requestNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT >= 33 && !askedNotificationPermission &&
            ContextCompat.checkSelfPermission(
                requireContext(), Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // ---------------------------------------------------------------- UI helper

    private fun showSong(song: Song?, art: Bitmap?) {
        if (song == null) {
            tvTitle.text = getString(R.string.no_song_selected)
            tvArtist.text = getString(R.string.pick_song_hint)
            tvPosition.text = formatTime(0)
            tvDuration.text = formatTime(0)
            seekBar.max = 1
            seekBar.progress = 0
            setArt(null)
        } else {
            tvTitle.text = song.title
            tvArtist.text = song.artist
            tvDuration.text = formatTime(song.durationMs)
            setArt(art)
        }
    }

    private fun setArt(bitmap: Bitmap?) {
        if (bitmap == null) {
            val pad = dp(30)
            ivArt.setPadding(pad, pad, pad, pad)
            ivArt.scaleType = ImageView.ScaleType.FIT_CENTER
            ivArt.imageTintList =
                ColorStateList.valueOf(ThemeColors.get(requireContext(), R.color.purple_accent))
            ivArt.setImageResource(R.drawable.ic_music)
        } else {
            ivArt.setPadding(0, 0, 0, 0)
            ivArt.scaleType = ImageView.ScaleType.CENTER_CROP
            ivArt.imageTintList = null
            ivArt.setImageBitmap(bitmap)
        }
    }

    private fun setPlayIcon(playing: Boolean) {
        btnPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        btnPlay.contentDescription =
            getString(if (playing) R.string.action_pause else R.string.action_play)
    }

    private fun updateModeIcons() {
        val s = service
        val on = ThemeColors.get(requireContext(), R.color.purple_accent)
        val off = ThemeColors.get(requireContext(), R.color.text_muted)
        btnShuffle.setColorFilter(if (s?.shuffle == true) on else off)
        val mode = s?.repeatMode ?: 0
        btnRepeat.setImageResource(if (mode == 2) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        btnRepeat.setColorFilter(if (mode != 0) on else off)
    }

    private fun updateProgress() {
        val s = service ?: return
        if (s.currentSong == null || userSeeking) return
        val dur = s.duration
        val pos = s.position
        seekBar.max = if (dur > 0) dur else 1
        seekBar.progress = pos.coerceAtMost(seekBar.max)
        tvPosition.text = formatTime(pos.toLong())
        tvDuration.text = formatTime(dur.toLong())
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}