package com.lostf1sh.pixelplayeross.presentation.library

import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MyLibraryTest {

    private val liked = LibraryEntry.Liked("Liked Songs", 3)
    private val old = LibraryEntry.OfPlaylist(Playlist("old", "Alpha", emptyList(), lastModified = 1))
    private val recent = LibraryEntry.OfPlaylist(Playlist("new", "Zulu", emptyList(), lastModified = 2))
    private val entries = listOf(old, recent, liked)

    private fun arrange(
        sort: LibrarySort = LibrarySort.RECENTS,
        lastPlayed: Map<String, Long> = emptyMap(),
        pinned: Set<String> = emptySet(),
        query: String = ""
    ) = arrangeLibrary(entries, null, query, sort, lastPlayed, pinned)

    @Test
    fun `last played comes right after the pinned entries`() {
        assertEquals(listOf(liked, old, recent), arrange(lastPlayed = mapOf(old.key to 10L)))
    }

    @Test
    fun `never played playlists are ordered by last edit`() {
        assertEquals(listOf(liked, recent, old), arrange())
    }

    @Test
    fun `pinning beats recency, and liked songs can be unpinned`() {
        assertEquals(
            listOf(old, recent, liked),
            arrange(lastPlayed = mapOf(recent.key to 10L), pinned = setOf(old.key, LibraryKeys.LIKED))
        )
    }

    @Test
    fun `search and name order`() {
        assertEquals(listOf(recent), arrange(query = "zu"))
        assertEquals(listOf(liked, old, recent), arrange(sort = LibrarySort.NAME))
    }

    private fun song(id: String, albumId: Long, artistId: Long) = Song(
        id = id, title = id, artist = "Artist $artistId", artistId = artistId, album = "Album $albumId",
        albumId = albumId, path = "", contentUriString = "", albumArtUriString = null, duration = 1,
        mimeType = null, bitrate = null, sampleRate = null
    )

    @Test
    fun `a queue is attributed to the playlist, album or artist it was started from`() {
        val album = listOf(song("1", 7, 3), song("2", 7, 3))
        val artist = listOf(song("1", 7, 3), song("2", 8, 3))
        fun resolve(name: String, songs: List<Song>, playlistId: String? = null) =
            resolvePlayedLibraryKey(name, playlistId, songs, setOf("Liked Songs"))

        assertEquals("playlist:p", resolve("Album 7", album, "p"))
        assertEquals("liked", resolve("Liked Songs", album))
        assertEquals("album:7", resolve("Album 7", album))
        assertEquals("artist:3", resolve("Artist 3", artist))
        assertNull(resolve("All songs", artist))
        assertNull(resolve("Album 7", artist))
    }
}
