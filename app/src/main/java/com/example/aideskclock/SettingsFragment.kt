package com.example.aideskclock

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var swKeep: SwitchCompat
    private lateinit var themeGrid: LinearLayout
    private lateinit var tvUsbStatus: TextView
    private lateinit var tvDevice: TextView
    private lateinit var btnScan: TextView
    private lateinit var weatherSettings: WeatherSettings
    private lateinit var alarmSettings: AlarmSettings
    private lateinit var liveSettings: LiveWallpaperSettings
    private lateinit var clockSettings: ClockSettings
    private lateinit var visualizerSettings: VisualizerSettings

    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private var scanning = false

    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!isAdded) return@registerForActivityResult
            if (granted) {
                scanFolder()
                liveSettings.refresh()
            } else {
                tvUsbStatus.setText(R.string.usb_need_permission)
            }
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        swKeep = view.findViewById(R.id.swKeepScreenOn)
        themeGrid = view.findViewById(R.id.themeGrid)
        tvUsbStatus = view.findViewById(R.id.tvUsbStatus)
        tvDevice = view.findViewById(R.id.tvDevice)
        btnScan = view.findViewById(R.id.btnScanUsb)

        swKeep.isChecked = Prefs.keepScreenOn(requireContext())
        swKeep.setOnCheckedChangeListener { _, checked ->
            Prefs.setKeepScreenOn(requireContext(), checked)
            (activity as? MainActivity)?.applyScreenFlag()
        }

        btnScan.setOnClickListener { scanFolder() }
        view.findViewById<View>(R.id.btnRefreshDevice).setOnClickListener { showDevice() }
        buildThemeCards()

        clockSettings = ClockSettings(this, view.findViewById(R.id.clockBox)).also { it.bind() }
        visualizerSettings = VisualizerSettings(this, view.findViewById(R.id.visualizerBox)).also { it.bind() }
        weatherSettings = WeatherSettings(this, view).also { it.bind() }
        alarmSettings = AlarmSettings(
            this, view,
            requestStorage = { storagePermission.launch(audioPermission()) },
            requestNotifications = {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(
                        requireContext(), Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        ).also { it.bind() }
        liveSettings = LiveWallpaperSettings(this, view) {
            storagePermission.launch(audioPermission())
        }.also { it.bind() }
    }

    override fun onResume() {
        super.onResume()
        showDevice()
        weatherSettings.render()
        alarmSettings.render()
        liveSettings.refresh()
        visualizerSettings.refresh()
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- tema warna (seluruh aplikasi)

    private fun buildThemeCards() {
        val ctx = requireContext()
        val d = resources.displayMetrics.density
        val selected = ThemeManager.palette(ctx).id
        themeGrid.removeAllViews()

        for (rowThemes in ThemeManager.all.chunked(4)) {
            val row = LinearLayout(ctx)
            row.orientation = LinearLayout.HORIZONTAL
            for (t in rowThemes) {
                val isSel = t.id == selected
                val card = FrameLayout(ctx)
                val bg = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(t.bgTop, t.bgBottom)
                )
                bg.cornerRadius = 14 * d
                bg.setStroke(((if (isSel) 3 else 1) * d).toInt(), if (isSel) t.accent else t.stroke)
                card.background = bg
                card.isClickable = true
                card.isFocusable = true

                val time = TextView(ctx)
                time.text = "08:45"
                time.textSize = 26f
                time.setTextColor(t.textPrimary)
                time.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                time.gravity = Gravity.CENTER
                card.addView(
                    time,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                    ).also { it.bottomMargin = (14 * d).toInt() }
                )
                val bar = View(ctx)
                val barBg = GradientDrawable()
                barBg.cornerRadius = 2 * d
                barBg.setColor(t.accent)
                bar.background = barBg
                card.addView(
                    bar,
                    FrameLayout.LayoutParams((36 * d).toInt(), (3 * d).toInt(), Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM)
                        .also { it.bottomMargin = (24 * d).toInt() }
                )
                val name = TextView(ctx)
                name.text = (if (isSel) "\u2713 " else "") + t.name
                name.textSize = 10f
                name.setTextColor(t.textSecondary)
                name.gravity = Gravity.CENTER
                card.addView(
                    name,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
                    ).also { it.bottomMargin = (5 * d).toInt() }
                )

                card.setOnClickListener {
                    if (t.id != ThemeManager.palette(requireContext()).id) {
                        ThemeManager.set(requireContext(), t.id)
                        requireActivity().recreate() // menerapkan tema ke seluruh aplikasi
                    }
                }

                val lp = LinearLayout.LayoutParams(0, (84 * d).toInt(), 1f)
                lp.setMargins((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
                row.addView(card, lp)
            }
            themeGrid.addView(row)
        }
    }

    // ---------------------------------------------------------------- penyimpanan

    private fun audioPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun scanFolder() {
        if (scanning) return
        val app = requireContext().applicationContext
        if (ContextCompat.checkSelfPermission(app, audioPermission())
            != PackageManager.PERMISSION_GRANTED
        ) {
            storagePermission.launch(audioPermission())
            return
        }
        scanning = true
        btnScan.isEnabled = false
        tvUsbStatus.setText(R.string.usb_scanning)

        io.execute {
            UsbImport.scan(app) { result ->
                val library = LibraryRepository.query(app)
                val inFolder = LibraryRepository.countInFolder(app, UsbImport.folder().absolutePath)
                activity?.runOnUiThread {
                    scanning = false
                    if (!isAdded || view == null) return@runOnUiThread
                    btnScan.isEnabled = true
                    LibraryRepository.songs = library
                    tvUsbStatus.text = when {
                        !result.folderExists -> getString(R.string.usb_no_folder)
                        result.filesOnDisk == 0 -> getString(R.string.usb_empty)
                        else -> getString(
                            R.string.usb_found, result.filesOnDisk, inFolder, library.size
                        )
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- perangkat

    private fun showDevice() {
        val sb = StringBuilder()
        sb.append(
            getString(
                R.string.device_info,
                Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT
            )
        )
        val b = requireContext().registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (b != null) {
            val temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
            val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            sb.append('\n')
            if (temp > 0) sb.append(getString(R.string.battery_temp, temp / 10f))
            else sb.append(getString(R.string.battery_temp_unknown))
            if (level >= 0 && scale > 0) {
                sb.append('\n').append(getString(R.string.battery_level, level * 100 / scale))
            }
            sb.append('\n').append(
                getString(if (plugged) R.string.battery_charging else R.string.battery_not_charging)
            )
        }
        tvDevice.text = sb.toString()
    }
}