package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.components.RecentlyPlayedSongOptionsSheet
import com.lostf1sh.pixelplayeross.presentation.components.SmartImage
import com.lostf1sh.pixelplayeross.presentation.components.subcomps.EnhancedSongListItem
import com.lostf1sh.pixelplayeross.presentation.navigation.Screen
import com.lostf1sh.pixelplayeross.presentation.navigation.navigateSafely
import com.lostf1sh.pixelplayeross.presentation.utils.getSegmentedItemShape
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.utils.formatDuration

/** A song's radio, shown as a playlist to look through before playing it. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun RadioScreen(
    playerViewModel: PlayerViewModel,
    navController: NavController
) {
    val page by playerViewModel.radioPage.collectAsStateWithLifecycle()
    val playerState by playerViewModel.stablePlayerState.collectAsStateWithLifecycle()
    var optionsSong by remember { mutableStateOf<Song?>(null) }
    val radio = page
    val name = radio?.let { stringResource(R.string.radio_queue_name, it.seed.title) }.orEmpty()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        IconButton(onClick = { navController.popBackStack() }, modifier = Modifier.padding(start = 8.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.auth_cd_back))
        }
        if (radio == null) return@Column

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = MiniPlayerHeight +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item(key = "header") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SmartImage(
                        model = radio.seed.albumArtUriString ?: R.drawable.rounded_album_24,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(200.dp).clip(RoundedCornerShape(12.dp))
                    )
                    Text(
                        text = name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 16.dp)
                    )
                    Text(
                        text = if (radio.songs.isEmpty()) {
                            radio.seed.displayArtist
                        } else {
                            pluralStringResource(
                                R.plurals.presentation_batch_b_songs_dot_duration,
                                radio.songs.size,
                                radio.songs.size,
                                formatDuration(radio.songs.sumOf { it.duration })
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (radio.songs.isNotEmpty()) {
                        Row(
                            modifier = Modifier.padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    playerViewModel.playSongs(radio.songs, radio.songs.first(), name, radio.tag)
                                }
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text(stringResource(R.string.presentation_batch_b_play_it))
                            }
                            FilledTonalButton(
                                onClick = {
                                    playerViewModel.playSongsShuffled(
                                        songsToPlay = radio.songs,
                                        queueName = name,
                                        playlistId = radio.tag,
                                        startAtZero = true
                                    )
                                }
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text(stringResource(R.string.shortcut_shuffle_short))
                            }
                        }
                    }
                }
            }

            if (radio.songs.isEmpty()) {
                item(key = "status") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        if (radio.isUnavailable) {
                            Text(stringResource(R.string.radio_unavailable), textAlign = TextAlign.Center)
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                }
            }

            itemsIndexed(radio.songs, key = { _, song -> song.id }) { index, song ->
                val isCurrent = playerState.currentSong?.id == song.id
                EnhancedSongListItem(
                    song = song,
                    customShape = getSegmentedItemShape(index, radio.songs.size),
                    isCurrentSong = isCurrent,
                    isPlaying = isCurrent && playerState.isPlaying,
                    onClick = {
                        playerViewModel.showAndPlaySong(song, radio.songs, name, playlistId = radio.tag)
                    },
                    onMoreOptionsClick = { optionsSong = song }
                )
            }
        }
    }

    optionsSong?.let { song ->
        RecentlyPlayedSongOptionsSheet(
            song = song,
            queueSongs = radio?.songs ?: return@let,
            queueName = name,
            playerViewModel = playerViewModel,
            onDismiss = { optionsSong = null },
            onSongDeleted = {},
            onNavigateToAlbum = { navController.navigateSafely(Screen.AlbumDetail.createRoute(it.albumId)) },
            onNavigateToArtist = { navController.navigateSafely(Screen.ArtistDetail.createRoute(it)) },
            onNavigateToGenre = { selected ->
                selected.genre?.let {
                    navController.navigateSafely(
                        Screen.GenreDetail.createRoute(java.net.URLEncoder.encode(it, "UTF-8"))
                    )
                }
            }
        )
    }
}
