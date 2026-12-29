package com.lostf1sh.pixelplayeross.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Waits for the server to download and scan an external octo-fiesta track that was just played,
 * then marks it as downloaded in the app.
 */
@HiltWorker
class AdoptDownloadedTrackWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val navidromeRepository: NavidromeRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val songId = inputData.getString(KEY_SONG_ID) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: return Result.failure()
        val adopted = navidromeRepository.adoptDownloadedTrack(
            externalId = songId,
            title = title,
            artist = inputData.getString(KEY_ARTIST).orEmpty(),
            album = inputData.getString(KEY_ALBUM).orEmpty()
        ).getOrDefault(false)

        return when {
            adopted -> Result.success()
            runAttemptCount < MAX_ATTEMPTS - 1 -> Result.retry()
            // The next full sync still picks it up.
            else -> Result.failure()
        }
    }

    companion object {
        private const val KEY_SONG_ID = "song_id"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_ALBUM = "album"
        private const val FIRST_DELAY_SECONDS = 30L
        private const val MAX_ATTEMPTS = 6

        fun enqueue(context: Context, songId: String, title: String, artist: String, album: String) {
            val request = OneTimeWorkRequestBuilder<AdoptDownloadedTrackWorker>()
                .setInputData(
                    workDataOf(
                        KEY_SONG_ID to songId,
                        KEY_TITLE to title,
                        KEY_ARTIST to artist,
                        KEY_ALBUM to album
                    )
                )
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setInitialDelay(FIRST_DELAY_SECONDS, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, FIRST_DELAY_SECONDS, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("adopt_track_$songId", ExistingWorkPolicy.KEEP, request)
        }
    }
}
