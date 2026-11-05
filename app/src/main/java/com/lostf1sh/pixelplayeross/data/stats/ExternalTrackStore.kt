package com.lostf1sh.pixelplayeross.data.stats

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.lostf1sh.pixelplayeross.data.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * Metadata of tracks that were listened to elsewhere (imported from ListenBrainz) and are not in
 * the library. Their history events use an [ID_PREFIX] id instead of a library song id, so the
 * stats can still name them.
 */
@Singleton
class ExternalTrackStore @Inject constructor(
    @ApplicationContext context: Context
) {
    data class ExternalTrack(
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long
    )

    private val gson = Gson()
    private val file = AtomicFile(File(context.filesDir, "external_tracks.json"))
    private val listType = object : TypeToken<List<ExternalTrack>>() {}.type
    private val lock = Any()
    private var cache: MutableMap<String, ExternalTrack>? = null

    /** Adds or updates [tracks]; the file is rewritten only when something changed. */
    fun upsertAll(tracks: Collection<ExternalTrack>) {
        if (tracks.isEmpty()) return
        synchronized(lock) {
            val current = loadLocked()
            var changed = false
            tracks.forEach { track ->
                if (current[track.id] != track) {
                    current[track.id] = track
                    changed = true
                }
            }
            if (changed) writeLocked(current)
        }
    }

    fun knownIds(): Set<String> = synchronized(lock) { loadLocked().keys.toSet() }

    /** Stats-ready songs for the external ids among [ids]; other ids are ignored. */
    fun songsFor(ids: Collection<String>): List<Song> = synchronized(lock) {
        val tracks = loadLocked()
        ids.mapNotNull { id -> if (isExternalId(id)) tracks[id]?.toSong() else null }
    }

    fun allSongs(): List<Song> = synchronized(lock) { loadLocked().values.map { it.toSong() } }

    private fun loadLocked(): MutableMap<String, ExternalTrack> {
        cache?.let { return it }
        val parsed = runCatching {
            val raw = file.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
            val list: List<ExternalTrack>? = gson.fromJson(raw, listType)
            list.orEmpty().filter { it.id.isNotBlank() }.associateByTo(HashMap()) { it.id }
        }.getOrElse { throwable ->
            if (throwable !is java.io.FileNotFoundException) {
                Timber.e(throwable, "Failed reading external tracks")
            }
            HashMap()
        }
        cache = parsed
        return parsed
    }

    private fun writeLocked(tracks: Map<String, ExternalTrack>) {
        val stream = file.startWrite()
        try {
            stream.write(gson.toJson(tracks.values.toList()).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (throwable: Exception) {
            file.failWrite(stream)
            // The in-memory copy stays; the next change retries the write.
            Timber.e(throwable, "Failed writing external tracks")
        }
    }

    private fun ExternalTrack.toSong() = Song(
        id = id,
        title = title,
        artist = artist,
        artistId = 0L,
        album = album,
        albumId = 0L,
        path = "",
        contentUriString = "",
        albumArtUriString = null,
        duration = durationMs,
        mimeType = null,
        bitrate = null,
        sampleRate = null
    )

    companion object {
        const val ID_PREFIX = "lb:"

        fun isExternalId(id: String): Boolean = id.startsWith(ID_PREFIX)

        /** Stable id for a track known only by name, so every listen of it lands on one song. */
        fun idFor(artist: String, title: String): String {
            val key = normalize(artist) + '\u0000' + normalize(title)
            val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
            return ID_PREFIX + digest.take(8).joinToString("") { "%02x".format(it) }
        }

        private fun normalize(value: String) = value.trim().lowercase(Locale.ROOT)
    }
}
