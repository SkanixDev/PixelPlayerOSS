package com.lostf1sh.pixelplayeross.presentation.library

import androidx.compose.runtime.Immutable
import com.lostf1sh.pixelplayeross.data.model.Album
import com.lostf1sh.pixelplayeross.data.model.Artist
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.model.Song

object LibraryKeys {
    const val LIKED = "liked"
    fun playlist(id: String) = "playlist:$id"
    fun album(id: Long) = "album:$id"
    fun artist(id: Long) = "artist:$id"
}

/**
 * Which library entry a new queue belongs to, or null when it is none of them. Albums and artists
 * carry no id through playback, so they are recognised by a queue named after them whose songs all
 * belong to them.
 */
fun resolvePlayedLibraryKey(
    queueName: String,
    playlistId: String?,
    songs: List<Song>,
    likedQueueNames: Set<String>
): String? {
    if (playlistId != null) return LibraryKeys.playlist(playlistId)
    if (queueName in likedQueueNames) return LibraryKeys.LIKED
    val first = songs.firstOrNull() ?: return null
    if (first.album == queueName && songs.all { it.albumId == first.albumId }) {
        return LibraryKeys.album(first.albumId)
    }
    val artistId = first.artists.firstOrNull { it.name == queueName }?.id
        ?: first.artistId.takeIf { first.artist == queueName }
        ?: return null
    val allByArtist = songs.all { song ->
        song.artistId == artistId || song.artists.any { it.id == artistId }
    }
    return if (allByArtist) LibraryKeys.artist(artistId) else null
}

enum class LibraryFilter { PLAYLISTS, ALBUMS, ARTISTS }

enum class LibrarySort { RECENTS, NAME }

@Immutable
sealed interface LibraryEntry {
    val key: String
    val name: String

    data class Liked(override val name: String, val songCount: Int) : LibraryEntry {
        override val key = LibraryKeys.LIKED
    }

    data class OfPlaylist(val playlist: Playlist) : LibraryEntry {
        override val key = LibraryKeys.playlist(playlist.id)
        override val name = playlist.name
    }

    data class OfAlbum(val album: Album) : LibraryEntry {
        override val key = LibraryKeys.album(album.id)
        override val name = album.title
    }

    data class OfArtist(val artist: Artist) : LibraryEntry {
        override val key = LibraryKeys.artist(artist.id)
        override val name = artist.name
    }
}

/**
 * Filters and orders the library. Pinned entries always come first; liked songs are pinned by
 * default. With [LibrarySort.RECENTS], entries never played follow the played ones: playlists
 * (most recently edited first), then albums, then artists.
 */
fun arrangeLibrary(
    entries: List<LibraryEntry>,
    filter: LibraryFilter?,
    query: String,
    sort: LibrarySort,
    lastPlayed: Map<String, Long>,
    pinned: Set<String>
): List<LibraryEntry> {
    val needle = query.trim()
    val visible = entries.filter { entry ->
        val matchesFilter = when (filter) {
            null -> true
            LibraryFilter.PLAYLISTS -> entry is LibraryEntry.Liked || entry is LibraryEntry.OfPlaylist
            LibraryFilter.ALBUMS -> entry is LibraryEntry.OfAlbum
            LibraryFilter.ARTISTS -> entry is LibraryEntry.OfArtist
        }
        matchesFilter && entry.name.contains(needle, ignoreCase = true)
    }
    val byName = compareBy<LibraryEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
    val order = when (sort) {
        LibrarySort.NAME -> byName
        LibrarySort.RECENTS -> compareByDescending<LibraryEntry> { lastPlayed[it.key] ?: 0L }
            .thenBy { entry ->
                when (entry) {
                    is LibraryEntry.Liked -> 0
                    is LibraryEntry.OfPlaylist -> 1
                    is LibraryEntry.OfAlbum -> 2
                    is LibraryEntry.OfArtist -> 3
                }
            }
            .thenByDescending { (it as? LibraryEntry.OfPlaylist)?.playlist?.lastModified ?: 0L }
            .then(byName)
    }
    return visible.sortedWith(
        compareByDescending<LibraryEntry> { isPinned(it.key, pinned) }.then(order)
    )
}

/** Liked songs start out pinned, so toggling them stores "unpinned" rather than "pinned". */
fun isPinned(key: String, pinned: Set<String>): Boolean =
    if (key == LibraryKeys.LIKED) key !in pinned else key in pinned
