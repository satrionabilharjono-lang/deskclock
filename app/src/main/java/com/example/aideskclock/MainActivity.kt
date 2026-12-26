package com.example.aideskclock

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PAGE = "page"
        @Volatile var visible = false
    }

    private lateinit var pager: ViewPager2
    private lateinit var alarmOverlay: View
    private lateinit var sleepOverlay: View
    private val alarmListener: () -> Unit = { updateAlarmOverlay() }

    var isSleeping = false
        private set

    private var scrollYAccumulator = 0f

    private val gestureDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                scrollYAccumulator = 0f
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                toggleSleepMode()
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (isSleeping || e1 == null) return false
                // HANYA aktif pada halaman CLOCK (pager.currentItem == 0). Matikan pada halaman Music & Settings!
                if (pager.currentItem != 0) return false
                val width = resources.displayMetrics.widthPixels
                if (e1.x > width / 2f && abs(distanceY) > abs(distanceX)) {
                    scrollYAccumulator += distanceY
                    val threshold = 20f * resources.displayMetrics.density
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    if (scrollYAccumulator >= threshold) {
                        am.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_RAISE,
                            AudioManager.FLAG_SHOW_UI
                        )
                        scrollYAccumulator = 0f
                        return true
                    } else if (scrollYAccumulator <= -threshold) {
                        am.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_LOWER,
                            AudioManager.FLAG_SHOW_UI
                        )
                        scrollYAccumulator = 0f
                        return true
                    }
                }
                return false
            }
        })
    }

    private class Pages(a: FragmentActivity) : FragmentStateAdapter(a) {
        override fun getItemCount() = 3
        override fun createFragment(position: Int): Fragment = when (position) {
            0 -> ClockFragment()
            1 -> MusicFragment()
            else -> SettingsFragment()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeManager.styleRes(this))
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        setContentView(R.layout.activity_main)

        if (savedInstanceState == null) AlarmScheduler.rescheduleAll(applicationContext)

        alarmOverlay = findViewById(R.id.alarmOverlay)
        sleepOverlay = findViewById(R.id.sleepOverlay)

        findViewById<View>(R.id.btnOverlayStop).setOnClickListener { sendAlarm(AlarmService.ACTION_STOP) }
        findViewById<View>(R.id.btnOverlaySnooze).setOnClickListener { sendAlarm(AlarmService.ACTION_SNOOZE) }

        pager = findViewById(R.id.pager)
        pager.adapter = Pages(this)
        pager.getChildAt(0).overScrollMode = View.OVER_SCROLL_NEVER
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                applyScreenFlag()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(pager.windowToken, 0)
            }
        })

        if (savedInstanceState == null) {
            pager.setCurrentItem(intent.getIntExtra(EXTRA_PAGE, 0).coerceIn(0, 2), false)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isSleeping) {
                    toggleSleepMode()
                    return
                }
                if (alarmOverlay.visibility == View.VISIBLE) return // alarm harus di-Stop dulu
                if (pager.currentItem > 0) pager.currentItem = pager.currentItem - 1
                else finish()
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    fun toggleSleepMode() {
        isSleeping = !isSleeping
        val lp = window.attributes
        if (isSleeping) {
            sleepOverlay.visibility = View.VISIBLE
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            lp.screenBrightness = 0.01f
            window.attributes = lp
        } else {
            sleepOverlay.visibility = View.GONE
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
            applyScreenFlag()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val page = intent.getIntExtra(EXTRA_PAGE, -1)
        if (page in 0..2) pager.setCurrentItem(page, false)
    }

    override fun onStart() {
        super.onStart()
        visible = true
        AlarmService.listeners.add(alarmListener)
        updateAlarmOverlay()
    }

    override fun onStop() {
        visible = false
        AlarmService.listeners.remove(alarmListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        applyScreenFlag()
    }

    private fun sendAlarm(action: String) {
        ContextCompat.startForegroundService(
            this,
            Intent(this, AlarmService::class.java).setAction(action)
                .putExtra(AlarmService.EXTRA_ID, AlarmService.currentRingId)
        )
    }

    private fun updateAlarmOverlay() {
        val id = AlarmService.currentRingId
        if (AlarmService.ringing && id >= 0) {
            val a = AlarmRepository.get(this, id)
            findViewById<android.widget.TextView>(R.id.tvOverlayTime).text = a?.timeText() ?: ""
            findViewById<android.widget.TextView>(R.id.tvOverlayLabel).text =
                a?.label?.takeIf { it.isNotBlank() } ?: getString(R.string.alarm_title_default)
            findViewById<android.widget.TextView>(R.id.btnOverlaySnooze).text =
                getString(R.string.alarm_snooze_action, AlarmPrefs.snooze(this))
            alarmOverlay.visibility = View.VISIBLE
        } else {
            alarmOverlay.visibility = View.GONE
        }
    }

    /** Layar dijaga menyala hanya di halaman Clock dan jika diaktifkan di Settings. */
    fun applyScreenFlag() {
        if (!isSleeping && pager.currentItem == 0 && Prefs.keepScreenOn(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    @Suppress("DEPRECATION")
    @SuppressLint("InlinedApi")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }
}