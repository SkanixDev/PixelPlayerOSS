package com.lostf1sh.pixelplayeross.data.listenbrainz

import android.content.Context
import androidx.core.content.edit
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.SongListenMatchRow
import com.lostf1sh.pixelplayeross.data.stats.ExternalTrackStore
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.PlaybackEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Pulls the account's listens from ListenBrainz into the local playback history, so plays made
 * on other devices show up in the stats.
 *
 * A listen is matched to a library song (recording MBID, else title + artist); one with no match
 * becomes an [ExternalTrackStore] track. Listens that overlap local playback are skipped: those
 * are this device's own plays, which were already recorded (and scrobbled) here.
 */
@Singleton
class ListenBrainzHistorySync @Inject constructor(
    private val repository: ListenBrainzRepository,
    private val musicDao: MusicDao,
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val externalTracks: ExternalTrackStore,
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    /**
     * Imports listens newer than the last sync. Skipped when synced less than [MIN_INTERVAL_MS]
     * ago unless [force]. Returns how many plays were added; throws when ListenBrainz cannot be
     * read, leaving the sync position untouched so the next run retries.
     */
    suspend fun sync(force: Boolean = false, nowMillis: Long = System.currentTimeMillis()): Int =
        mutex.withLock {
            if (!repository.isAuthorized()) return@withLock 0
            val account = repository.accountState.value
            if (account.userName.isNullOrBlank()) return@withLock 0

            if (!force && nowMillis - prefs.getLong(KEY_LAST_RUN_MS, 0L) < MIN_INTERVAL_MS) {
                return@withLock 0
            }

            val accountKey = "${account.serverUrl.orEmpty()}|${account.userName}"
            val watermarkSec = if (prefs.getString(KEY_ACCOUNT, null) == accountKey) {
                prefs.getLong(KEY_WATERMARK_SEC, 0L)
            } else {
                0L
            }
            val floorSec = if (watermarkSec > 0L) {
                watermarkSec - TimeUnit.MILLISECONDS.toSeconds(RESCAN_OVERLAP_MS)
            } else {
                TimeUnit.MILLISECONDS.toSeconds(nowMillis - HISTORY_WINDOW_MS)
            }

            val fetched = fetchListensAfter(floorSec)
            val newestSec = fetched.maxOfOrNull { it.listenedAt ?: 0L } ?: watermarkSec
            val imported = importListens(fetched)

            prefs.edit {
                putString(KEY_ACCOUNT, accountKey)
                putLong(KEY_WATERMARK_SEC, maxOf(newestSec, watermarkSec))
                putLong(KEY_LAST_RUN_MS, nowMillis)
            }
            imported
        }

    /** All listens with a timestamp after [floorSec], paging backwards from the newest. */
    private suspend fun fetchListensAfter(floorSec: Long): List<ListenBrainzListen> {
        val result = mutableListOf<ListenBrainzListen>()
        var maxTs: Long? = null
        repeat(MAX_PAGES) {
            val page = repository.fetchListens(maxTs, PAGE_SIZE)
            val timestamps = page.mapNotNull { it.listenedAt }
            if (timestamps.isEmpty()) return result
            result += page.filter { (it.listenedAt ?: 0L) > floorSec }
            val oldest = timestamps.min()
            if (oldest <= floorSec || oldest == maxTs) return result
            maxTs = oldest
        }
        return result
    }

    private suspend fun importListens(listens: List<ListenBrainzListen>): Int {
        val candidates = listens.mapNotNull { it.toCandidate() }.sortedBy { it.startMs }
        if (candidates.isEmpty()) return 0

        val library = LibraryIndex(musicDao.getListenMatchRows())
        val local = LocalPlayback(playbackStatsRepository.exportEventsForBackup())

        val newExternal = mutableMapOf<String, ExternalTrackStore.ExternalTrack>()
        val knownExternal = externalTracks.knownIds()
        val events = mutableListOf<PlaybackEvent>()

        candidates.forEachIndexed { index, candidate ->
            val match = library.find(candidate)
            val songId: String
            var durationMs = candidate.durationMs
            if (match != null) {
                songId = match.id.toString()
                if (durationMs == null && match.duration > 0L) durationMs = match.duration
            } else {
                songId = ExternalTrackStore.idFor(candidate.artist, candidate.title)
                val assumedMs = durationMs ?: DEFAULT_DURATION_MS
                // Always keep the metadata, even for a skipped listen, so a restored history
                // regains the names of its external tracks.
                if (songId !in knownExternal) {
                    newExternal.putIfAbsent(
                        songId,
                        ExternalTrackStore.ExternalTrack(
                            id = songId,
                            title = candidate.title,
                            artist = candidate.artist,
                            album = candidate.album,
                            durationMs = assumedMs
                        )
                    )
                }
            }

            var length = (durationMs ?: DEFAULT_DURATION_MS).coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
            // Plays on one device do not overlap: a next listen cuts this one short.
            candidates.getOrNull(index + 1)?.let { next ->
                val gap = next.startMs - candidate.startMs
                if (gap > 0L) length = minOf(length, gap).coerceAtLeast(1_000L)
            }
            val endMs = candidate.startMs + length
            if (local.overlaps(candidate.startMs - OVERLAP_MARGIN_MS, endMs)) return@forEachIndexed

            events += PlaybackEvent(
                songId = songId,
                timestamp = endMs,
                durationMs = length,
                startTimestamp = candidate.startMs,
                endTimestamp = endMs
            )
        }

        externalTracks.upsertAll(newExternal.values)
        if (events.isNotEmpty()) {
            playbackStatsRepository.importEventsFromBackup(events, clearExisting = false)
        }
        Timber.d("ListenBrainz history sync: %d listens fetched, %d plays added", candidates.size, events.size)
        return events.size
    }

    private class Candidate(
        val startMs: Long,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long?,
        val recordingMbid: String?
    )

    private fun ListenBrainzListen.toCandidate(): Candidate? = runCatching {
        val startSec = listenedAt ?: return null
        val title = trackMetadata.trackName.trim()
        val artist = trackMetadata.artistName.trim()
        if (title.isEmpty() || artist.isEmpty()) return null
        val info = trackMetadata.additionalInfo
        Candidate(
            startMs = TimeUnit.SECONDS.toMillis(startSec),
            title = title,
            artist = artist,
            album = trackMetadata.releaseName?.trim().orEmpty(),
            durationMs = info?.durationMs?.takeIf { it > 0L }
                ?: info?.durationSeconds?.takeIf { it > 0L }?.let { TimeUnit.SECONDS.toMillis(it) },
            recordingMbid = info?.recordingMbid?.takeIf { it.isNotBlank() }
        )
    }.getOrNull()

    /** The library keyed for listen matching. */
    private class LibraryIndex(rows: List<SongListenMatchRow>) {
        private val byMbid = rows
            .filter { !it.mbRecordingId.isNullOrBlank() }
            .groupBy { it.mbRecordingId!!.lowercase(Locale.ROOT) }
        private val byTitle = rows.groupBy { normalize(it.title) }

        fun find(candidate: Candidate): SongListenMatchRow? {
            candidate.recordingMbid?.let { mbid ->
                byMbid[mbid.lowercase(Locale.ROOT)]?.firstOrNull()?.let { return it }
            }
            val sameTitle = byTitle[normalize(candidate.title)] ?: return null
            return sameTitle.firstOrNull { artistsMatch(it.artistName, candidate.artist) }
        }
    }

    /** Local plays, searchable for any overlap with a time range. */
    private class LocalPlayback(events: List<PlaybackEvent>) {
        private val starts: LongArray
        private val maxEndUpTo: LongArray

        init {
            val sorted = events.sortedBy { it.startTimestamp ?: it.timestamp }
            starts = LongArray(sorted.size) { sorted[it].startTimestamp ?: sorted[it].timestamp }
            maxEndUpTo = LongArray(sorted.size)
            var running = Long.MIN_VALUE
            sorted.forEachIndexed { i, event ->
                running = maxOf(running, event.endTimestamp ?: event.timestamp)
                maxEndUpTo[i] = running
            }
        }

        fun overlaps(fromMs: Long, toMs: Long): Boolean {
            // Last event starting at or before toMs; some event up to there ends after fromMs.
            var low = 0
            var high = starts.size - 1
            var last = -1
            while (low <= high) {
                val mid = (low + high) ushr 1
                if (starts[mid] <= toMs) {
                    last = mid
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            return last >= 0 && maxEndUpTo[last] >= fromMs
        }
    }

    private companion object {
        const val PREFS_NAME = "listenbrainz_history_sync"
        const val KEY_ACCOUNT = "account"
        const val KEY_WATERMARK_SEC = "watermark_sec"
        const val KEY_LAST_RUN_MS = "last_run_ms"

        const val PAGE_SIZE = 1000
        const val MAX_PAGES = 50

        val MIN_INTERVAL_MS = TimeUnit.MINUTES.toMillis(15)
        /** Rescanned on each sync, for listens a device submitted late. */
        val RESCAN_OVERLAP_MS = TimeUnit.DAYS.toMillis(7)
        /** How far back the first sync reaches; the local history keeps two years. */
        val HISTORY_WINDOW_MS = TimeUnit.DAYS.toMillis(730)

        /** ListenBrainz does not record how long a listen lasted; assume a typical song. */
        val DEFAULT_DURATION_MS = TimeUnit.MINUTES.toMillis(3)
        val MIN_DURATION_MS = TimeUnit.SECONDS.toMillis(30)
        val MAX_DURATION_MS = TimeUnit.HOURS.toMillis(2)
        val OVERLAP_MARGIN_MS = TimeUnit.MINUTES.toMillis(2)

        fun normalize(value: String): String =
            value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

        fun artistsMatch(first: String, second: String): Boolean {
            val a = normalize(first)
            val b = normalize(second)
            if (a.isEmpty() || b.isEmpty()) return false
            return a == b || (minOf(a.length, b.length) >= 3 && (a.contains(b) || b.contains(a)))
        }
    }
}
