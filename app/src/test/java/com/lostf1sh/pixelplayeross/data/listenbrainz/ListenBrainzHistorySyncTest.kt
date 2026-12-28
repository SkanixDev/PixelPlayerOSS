package com.lostf1sh.pixelplayeross.data.listenbrainz

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.SongListenMatchRow
import com.lostf1sh.pixelplayeross.data.stats.ExternalTrackStore
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.PlaybackEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class ListenBrainzHistorySyncTest {

    private val now = 1_800_000_000_000L
    private val repository = mockk<ListenBrainzRepository>()
    private val musicDao = mockk<MusicDao>()
    private val stats = mockk<PlaybackStatsRepository>()
    private val externalTracks = mockk<ExternalTrackStore>(relaxed = true)
    private val imported = slot<List<PlaybackEvent>>()

    private var libraryRows = emptyList<SongListenMatchRow>()
    private var localEvents = emptyList<PlaybackEvent>()
    private var pages = emptyList<List<ListenBrainzListen>>()

    private fun sync(): ListenBrainzHistorySync {
        every { repository.isAuthorized() } returns true
        every { repository.accountState } returns MutableStateFlow(
            ListenBrainzAccountState(isConnected = true, userName = "me")
        )
        var call = 0
        coEvery { repository.fetchListens(any(), any()) } answers { pages.getOrElse(call++) { emptyList() } }
        coEvery { musicDao.getListenMatchRows() } returns libraryRows
        coEvery { stats.exportEventsForBackup() } returns localEvents
        coEvery { stats.importEventsFromBackup(capture(imported), any()) } returns Unit
        every { externalTracks.knownIds() } returns emptySet()
        val context = mockk<Context>(relaxed = true)
        return ListenBrainzHistorySync(repository, musicDao, stats, externalTracks, context)
    }

    private fun listen(
        atMs: Long,
        title: String,
        artist: String,
        durationMs: Long? = null
    ) = ListenBrainzListen(
        listenedAt = TimeUnit.MILLISECONDS.toSeconds(atMs),
        trackMetadata = ListenBrainzTrackMetadata(
            artistName = artist,
            trackName = title,
            additionalInfo = durationMs?.let { ListenBrainzAdditionalInfo(durationMs = it) }
        )
    )

    @Test
    fun matchesLibrarySongByTitleAndArtist() = runTest {
        libraryRows = listOf(SongListenMatchRow(42, "Song A", "The Artist", 200_000, null))
        pages = listOf(listOf(listen(now - 3_600_000, "song a", "THE ARTIST")))

        val added = sync().sync(force = true, nowMillis = now)

        assertThat(added).isEqualTo(1)
        val event = imported.captured.single()
        assertThat(event.songId).isEqualTo("42")
        assertThat(event.durationMs).isEqualTo(200_000)
        assertThat(event.startTimestamp).isEqualTo(now - 3_600_000)
    }

    @Test
    fun tracksOutsideTheLibraryBecomeExternalTracks() = runTest {
        pages = listOf(listOf(listen(now - 3_600_000, "Unknown Song", "Someone", durationMs = 120_000)))

        sync().sync(force = true, nowMillis = now)

        val event = imported.captured.single()
        assertThat(event.songId).isEqualTo(ExternalTrackStore.idFor("Someone", "Unknown Song"))
        assertThat(event.songId).startsWith(ExternalTrackStore.ID_PREFIX)
        assertThat(event.durationMs).isEqualTo(120_000)
        coVerify { externalTracks.upsertAll(match { it.single().title == "Unknown Song" }) }
    }

    @Test
    fun skipsListensThatOverlapLocalPlayback() = runTest {
        val start = now - 3_600_000
        libraryRows = listOf(SongListenMatchRow(7, "Song A", "Artist", 200_000, null))
        localEvents = listOf(
            PlaybackEvent("7", start + 200_000, 200_000, start + 5_000, start + 200_000)
        )
        pages = listOf(
            listOf(
                listen(start, "Song A", "Artist"),
                listen(start + 7_200_000, "Song A", "Artist")
            )
        )

        val added = sync().sync(force = true, nowMillis = now)

        assertThat(added).isEqualTo(1)
        assertThat(imported.captured.single().startTimestamp).isEqualTo(start + 7_200_000)
    }

    @Test
    fun cutsAListenShortAtTheNextOne() = runTest {
        val start = now - 3_600_000
        pages = listOf(
            listOf(
                listen(start + 60_000, "B", "Artist", durationMs = 200_000),
                listen(start, "A", "Artist", durationMs = 200_000)
            )
        )

        sync().sync(force = true, nowMillis = now)

        val first = imported.captured.minBy { it.startTimestamp ?: 0L }
        assertThat(first.durationMs).isEqualTo(60_000)
    }

    @Test
    fun keepsThePagesReadBeforeALaterOneFails() = runTest {
        val sync = sync()
        var call = 0
        coEvery { repository.fetchListens(any(), any()) } answers {
            if (call++ == 0) listOf(listen(now - 3_600_000, "A", "Artist")) else error("refused")
        }

        assertThat(sync.sync(force = true, nowMillis = now)).isEqualTo(1)
    }

    @Test
    fun doesNothingWhenNotAuthorized() = runTest {
        val sync = sync()
        every { repository.isAuthorized() } returns false

        assertThat(sync.sync(force = true, nowMillis = now)).isEqualTo(0)
        coVerify(exactly = 0) { repository.fetchListens(any(), any()) }
    }
}
