package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.data.model.Song
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** Carries "start a radio" from any song menu to the player, which handles each request once. */
@Singleton
class RadioRequests @Inject constructor() {
    private val channel = Channel<Song>(Channel.CONFLATED)

    val requests: Flow<Song> = channel.receiveAsFlow()

    fun start(seed: Song) {
        channel.trySend(seed)
    }
}
