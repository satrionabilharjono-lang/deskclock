package com.example.aideskclock

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.io.File
import java.util.concurrent.Executors

class LiveWallpaperSettings(
    private val fragment: Fragment,
    root: View,
    private val requestStorage: () -> Unit
) {
    private val act: Activity get() = fragment.requireActivity()
    private val sw: SwitchCompat = root.findViewById(R.id.swLive)
    private val seek: SeekBar = root.findViewById(R.id.seekLiveOverlay)
    private val btnRefresh: TextView = root.findViewById(R.id.btnLiveRefresh)
    private val tvStatus: TextView = root.findViewById(R.id.tvLiveStatus)
    private val list: LinearLayout = root.findViewById(R.id.liveList)
    private val io = Executors.newSingleThreadExecutor()
    private var gen = 0

    fun bind() {
        sw.isChecked = LivePrefs.enabled(act)
        sw.setOnCheckedChangeListener { _, on -> LivePrefs.setEnabled(act, on) }
        seek.max = 90
        seek.progress = LivePrefs.overlay(act).coerceIn(0, 90)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) LivePrefs.setOverlay(act, p)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        btnRefresh.setOnClickListener {
            if (!AppFolders.hasStorage(act)) requestStorage() else refresh()
        }
        refresh()
    }

    fun refresh() {
        list.removeAllViews()
        if (!AppFolders.hasStorage(act)) {
            tvStatus.setText(R.string.live_need_perm)
            return
        }
        AppFolders.ensureLiveWallpapers()
        val myGen = ++gen
        io.execute {
            val files = try { LiveLibrary.list() } catch (e: Exception) { emptyList() }
            val items = files.map { LiveLibrary.probe(it) }
            act.runOnUiThread {
                if (!fragment.isAdded || fragment.view == null || myGen != gen) return@runOnUiThread
                render(items)
            }
        }
    }

    private fun render(items: List<LiveItem>) {
        list.removeAllViews()
        val sel = LivePrefs.path(act)
        val selMissing = sel.isNotBlank() && !File(sel).isFile
        tvStatus.text = when {
            items.isEmpty() -> act.getString(R.string.live_empty)
            selMissing -> act.getString(R.string.live_selected_missing, File(sel).name)
            sel.isBlank() -> act.getString(R.string.live_none_selected, items.size)
            else -> act.getString(R.string.live_found, items.size)
        }
        for (it in items) list.addView(row(it, it.file.absolutePath == sel))
    }

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun pill(text: String, on: Boolean): TextView {
        val t = TextView(act)
        t.text = text
        t.textSize = 12f
        t.gravity = Gravity.CENTER
        t.isClickable = true
        t.isFocusable = true
        t.setPadding(dp(12), dp(7), dp(12), dp(7))
        stylePill(t, on)
        return t
    }

    private fun row(item: LiveItem, selected: Boolean): View {
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(8), dp(8), dp(8), dp(8))
        row.setBackgroundResource(if (selected) R.drawable.bg_song_current else R.drawable.bg_song_item)
        val rlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        rlp.bottomMargin = dp(6)
        row.layoutParams = rlp

        val iv = ImageView(act)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setBackgroundResource(R.drawable.bg_art)
        iv.tag = item.file.absolutePath
        row.addView(iv, LinearLayout.LayoutParams(dp(96), dp(54)))
        io.execute {
            val bmp = LiveLibrary.thumb(item.file)
            act.runOnUiThread {
                if (bmp != null && iv.tag == item.file.absolutePath) iv.setImageBitmap(bmp)
            }
        }

        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        val name = TextView(act)
        name.text = item.file.name
        name.setTextColor(ContextCompat.getColor(act, R.color.text_primary))
        name.textSize = 14f
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        val info = TextView(act)
        val parts = ArrayList<String>()
        if (item.durationMs > 0) parts.add(formatTime(item.durationMs))
        if (item.width > 0) parts.add("${item.width}×${item.height}")
        parts.add(String.format(java.util.Locale.US, "%.1f MB", item.file.length() / 1048576.0))
        if (item.durationMs == 0L && item.width == 0) parts.add(act.getString(R.string.live_unreadable))
        info.text = parts.joinToString(" · ")
        info.setTextColor(ContextCompat.getColor(act, R.color.text_muted))
        info.textSize = 12f
        col.addView(name)
        col.addView(info)
        val clp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        clp.marginStart = dp(10)
        clp.marginEnd = dp(8)
        row.addView(col, clp)

        val bPrev = pill(act.getString(R.string.live_preview), false)
        bPrev.setOnClickListener { preview(item.file) }
        val bSel = pill(act.getString(if (selected) R.string.live_selected else R.string.live_select), selected)
        bSel.setOnClickListener {
            LivePrefs.setPath(act, item.file.absolutePath)
            LivePrefs.failedPath = null
            LivePrefs.setEnabled(act, true)
            sw.isChecked = true
            Toast.makeText(act, R.string.live_selected_toast, Toast.LENGTH_SHORT).show()
            refresh()
        }
        row.addView(bPrev)
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        slp.marginStart = dp(6)
        row.addView(bSel, slp)
        return row
    }

    private fun preview(f: File) {
        val tv = TextureView(act)
        val box = FrameLayout(act)
        box.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240)))
        var dialog: AlertDialog? = null
        val lb = LiveBackground(
            tv,
            onFail = { msg ->
                Toast.makeText(act, msg, Toast.LENGTH_LONG).show()
                dialog?.dismiss()
            },
            onFirstFrame = {}
        )
        dialog = AlertDialog.Builder(act, R.style.MusicDialog)
            .setTitle(f.name)
            .setView(box)
            .setPositiveButton(R.string.live_close, null)
            .setOnDismissListener { lb.stop() }
            .create()
        dialog.show()
        lb.play(f.absolutePath)
    }
}