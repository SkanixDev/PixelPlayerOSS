package com.lostf1sh.pixelplayeross.presentation.viewmodel

import com.lostf1sh.pixelplayeross.data.model.Song
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** The radio being shown. [songs] starts with the seed and stays empty while loading. */
data class RadioPage(
    val seed: Song,
    val songs: ImmutableList<Song> = persistentListOf(),
    val tag: String? = null,
    val isUnavailable: Boolean = false
)
