package com.example.aideskclock

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class SongAdapter(
    private val onClick: (Int) -> Unit,
    private val onLongClick: ((Int) -> Unit)? = null
) : RecyclerView.Adapter<SongAdapter.VH>() {

    private var items: List<Song> = emptyList()
    private var currentUri: String? = null

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val tvIndex: TextView = view.findViewById(R.id.tvIndex)
        val ivNow: ImageView = view.findViewById(R.id.ivNow)
        val tvTitle: TextView = view.findViewById(R.id.tvTitle)
        val tvArtist: TextView = view.findViewById(R.id.tvArtist)
        val tvDuration: TextView = view.findViewById(R.id.tvDuration)
    }

    fun submit(list: List<Song>) {
        items = list
        notifyDataSetChanged()
    }

    fun setCurrent(uri: String?) {
        if (uri == currentUri) return
        val old = items.indexOfFirst { it.uri == currentUri }
        currentUri = uri
        val new = items.indexOfFirst { it.uri == uri }
        if (old >= 0) notifyItemChanged(old)
        if (new >= 0) notifyItemChanged(new)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_song, parent, false)
        return VH(v)
    }

    override fun getItemCount() = items.size

    @Suppress("DEPRECATION")
    override fun onBindViewHolder(holder: VH, position: Int) {
        val song = items[position]
        val isCurrent = song.uri == currentUri
        holder.tvTitle.text = song.title
        holder.tvArtist.text = song.artist + " • " + song.album
        holder.tvDuration.text = if (song.durationMs > 0) formatTime(song.durationMs) else "--:--"
        holder.tvIndex.text = (position + 1).toString()
        holder.tvIndex.visibility = if (isCurrent) View.GONE else View.VISIBLE
        holder.ivNow.visibility = if (isCurrent) View.VISIBLE else View.GONE
        holder.itemView.setBackgroundResource(
            if (isCurrent) R.drawable.bg_song_current else R.drawable.bg_song_item
        )
        holder.itemView.setOnClickListener {
            val pos = holder.adapterPosition
            if (pos != RecyclerView.NO_POSITION) onClick(pos)
        }
        holder.itemView.setOnLongClickListener {
            val pos = holder.adapterPosition
            if (pos != RecyclerView.NO_POSITION && onLongClick != null) {
                onLongClick.invoke(pos)
                true
            } else false
        }
    }
}