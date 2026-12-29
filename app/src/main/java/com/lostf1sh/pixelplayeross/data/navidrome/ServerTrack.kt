package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.data.database.NavidromeSongEntity
import com.lostf1sh.pixelplayeross.data.model.Album
import com.lostf1sh.pixelplayeross.data.model.Artist
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong
import com.lostf1sh.pixelplayeross.data.stream.CloudMusicUtils
import java.text.Normalizer

/**
 * Prefix octo-fiesta gives to tracks that come from a streaming provider and are not in the
 * Navidrome library yet. Such a track is downloaded by the proxy the first time it is streamed,
 * and gets a regular Navidrome id once the library scan picks it up.
 */
private const val EXTERNAL_TRACK_ID_PREFIX = "ext-"

private const val NAVIDROME_PLAYLIST_SOURCE = "NAVIDROME"

fun isExternalServerTrackId(navidromeId: String): Boolean =
    navidromeId.startsWith(EXTERNAL_TRACK_ID_PREFIX)

val Song.isExternalServerTrack: Boolean
    get() = navidromeId?.let(::isExternalServerTrackId) == true

val Playlist.isWritableServerPlaylist: Boolean
    get() = source == NAVIDROME_PLAYLIST_SOURCE && NavidromeRepository.serverPlaylistIdOf(id) != null

/**
 * Puts the server results first, then the local songs the server did not return. A local song
 * is a duplicate when it is the same server track, or has the same title and artist.
 */
fun mergeServerFirst(server: List<Song>, local: List<Song>): List<Song> {
    val serverSongIds = server.mapTo(HashSet()) { it.id }
    val serverNavidromeIds = server.mapNotNullTo(HashSet()) { it.navidromeId }
    val serverTitles = server.mapTo(HashSet()) { it.titleKey() }

    return server + local.filterNot { song ->
        song.id in serverSongIds ||
            song.navidromeId in serverNavidromeIds ||
            song.titleKey() in serverTitles
    }
}

private fun Song.titleKey(): String = "${title.trim().lowercase()}|${artist.trim().lowercase()}"

fun mergeServerFirstAlbums(server: List<Album>, local: List<Album>): List<Album> {
    val serverIds = server.mapTo(HashSet()) { it.id }
    val serverTitles = server.mapTo(HashSet()) { it.titleKey() }
    return server + local.filterNot { it.id in serverIds || it.titleKey() in serverTitles }
}

private fun Album.titleKey(): String = "${title.trim().lowercase()}|${artist.trim().lowercase()}"

fun mergeServerFirstArtists(server: List<Artist>, local: List<Artist>): List<Artist> {
    val serverIds = server.mapTo(HashSet()) { it.id }
    val serverNames = server.mapTo(HashSet()) { it.name.trim().lowercase() }
    return server + local.filterNot { it.id in serverIds || it.name.trim().lowercase() in serverNames }
}

/**
 * The queue to play a search result in. Auto-advancing into an external result would make the
 * proxy download a song nobody picked, so external results only ever play on their own and
 * stay out of the queue of other results.
 */
fun searchPlaybackQueue(song: Song, results: List<Song>): List<Song> {
    if (song.isExternalServerTrack) return listOf(song)
    val playableResults = results.filterNot { it.isExternalServerTrack }
    return if (playableResults.any { it.id == song.id }) playableResults else listOf(song)
}

data class ServerPlaylistAddition(val playlistId: String, val songId: String)

/**
 * The server-side additions needed to add [songs] to [playlists]. Local playlists, local songs
 * and songs the playlist already holds need none.
 */
fun serverPlaylistAdditions(
    songs: List<Song>,
    playlists: List<Playlist>
): List<ServerPlaylistAddition> = playlists
    .filter { it.isWritableServerPlaylist }
    .flatMap { playlist ->
        val serverPlaylistId = NavidromeRepository.serverPlaylistIdOf(playlist.id)
            ?: return@flatMap emptyList()
        songs
            .filter { song -> song.id !in playlist.songIds }
            .mapNotNull { song -> song.navidromeId }
            .map { songId -> ServerPlaylistAddition(serverPlaylistId, songId) }
    }

/**
 * octo-fiesta can list a track both as a library song and as an external one, when a playlist
 * or a cached album still holds the external id of a song the server has since downloaded, or
 * when the two are tagged slightly differently. Songs match on title, main artist and album.
 */
class ServerTrackIndex(songs: List<NavidromeSongEntity>) {
    private val librarySongs = songs.filterNot { isExternalServerTrackId(it.navidromeId) }
    private val librarySongIds = librarySongs.associate { it.trackKey() to it.navidromeId }
    private val libraryAlbumIds = librarySongs
        .filter { !it.albumId.isNullOrBlank() }
        .associate { it.albumKey() to it.albumId }

    /** The id to use for [song]: the library copy of an external track when there is one. */
    fun songId(song: NavidromeSongEntity): String =
        if (isExternalServerTrackId(song.navidromeId)) {
            librarySongIds[song.trackKey()] ?: song.navidromeId
        } else {
            song.navidromeId
        }

    /**
     * The songs to keep in the library: external tracks with a library copy are dropped, and
     * the remaining ones join the library album of the same name instead of forming a twin.
     */
    fun deduplicate(songs: List<NavidromeSongEntity>): List<NavidromeSongEntity> = songs
        .filter { songId(it) == it.navidromeId }
        .map { song ->
            if (!isExternalServerTrackId(song.navidromeId)) return@map song
            libraryAlbumIds[song.albumKey()]?.let { song.copy(albumId = it) } ?: song
        }
}

/** The library track among [candidates] that an external track became once downloaded. */
fun findLibraryCopy(
    title: String,
    artist: String,
    album: String,
    candidates: List<NavidromeSong>
): NavidromeSong? = candidates.firstOrNull {
    !isExternalServerTrackId(it.id) &&
        matchText(it.title) == matchText(title) &&
        mainArtist(it.artist) == mainArtist(artist) &&
        matchText(it.album) == matchText(album)
}

private val FEATURING = Regex("""[(\[]\s*(feat|ft)\b[^)\]]*[)\]]|\s(feat|ft)\..*$""")
private val COMBINING_MARKS = Regex("""\p{Mn}+""")
private val NOT_ALPHANUMERIC = Regex("""[^\p{L}\p{N}]+""")

private fun matchText(value: String): String {
    val lower = value.trim().lowercase()
    return Normalizer.normalize(lower, Normalizer.Form.NFD)
        .replace(FEATURING, "")
        .replace(COMBINING_MARKS, "")
        .replace(NOT_ALPHANUMERIC, "")
        .ifEmpty { lower }
}

private fun mainArtist(value: String): String =
    matchText(CloudMusicUtils.parseArtistNames(value).first())

private fun NavidromeSongEntity.trackKey() =
    Triple(matchText(title), mainArtist(artist), matchText(album))

private fun NavidromeSongEntity.albumKey() =
    matchText(album) to mainArtist(albumArtist?.takeIf { it.isNotBlank() } ?: artist)
