package com.example.aideskclock

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Log

/** Antrean yang sedang diputar. Dibaca oleh MusicService (satu proses yang sama). */
object PlaybackQueue {
    @Volatile
    var songs: List<Song> = emptyList()
}

object LibraryRepository {
    private const val TAG = "LibraryRepository"
    private const val UNKNOWN = "<unknown>"

    /** Cache hasil query terakhir. */
    @Volatile
    var songs: List<Song> = emptyList()

    /** Panggil dari thread background. */
    @Suppress("DEPRECATION")
    fun query(context: Context): List<Song> {
        val untitled = context.getString(R.string.untitled_song)
        val unknownArtist = context.getString(R.string.unknown_artist)
        val unknownAlbum = context.getString(R.string.unknown_album)
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA
        )
        val folder = UsbImport.folder().absolutePath
        val result = ArrayList<Song>()
        try {
            context.contentResolver.query(
                base, projection, "${MediaStore.Audio.Media.DATA} LIKE ?", arrayOf("$folder/%"), null
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val fileName = c.getString(iName)?.substringBeforeLast('.')
                    val title = clean(c.getString(iTitle)) ?: clean(fileName) ?: untitled
                    result.add(
                        Song(
                            id = id,
                            uri = ContentUris.withAppendedId(base, id).toString(),
                            title = title,
                            artist = clean(c.getString(iArtist)) ?: unknownArtist,
                            album = clean(c.getString(iAlbum)) ?: unknownAlbum,
                            durationMs = c.getLong(iDur),
                            dateAdded = c.getLong(iAdded)
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Izin akses audio belum diberikan", e)
        } catch (e: Exception) {
            Log.w(TAG, "Query MediaStore gagal", e)
        }
        return result
    }

    @Suppress("DEPRECATION")
    fun countInFolder(context: Context, folderPath: String): Int = try {
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DATA} LIKE ?",
            arrayOf("$folderPath/%"),
            null
        )?.use { it.count } ?: 0
    } catch (e: Exception) {
        0
    }

    private fun clean(v: String?): String? =
        if (v.isNullOrBlank() || v == UNKNOWN) null else v.trim()
}