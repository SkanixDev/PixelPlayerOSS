package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.model.Song
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow

private val CoverShape = RoundedCornerShape(6.dp)
private val CardWidth = 144.dp

/** Playlists that are generated for the user rather than made by them. */
fun Playlist.isMadeForYou(): Boolean =
    name.startsWith("Weekly ") || name == "Daily Jams" || name.startsWith("✦")

@Composable
fun HomeHeader(
    onMenuClick: () -> Unit,
    onStreamingClick: () -> Unit,
    onChangelogClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> R.string.home_greeting_morning
            in 12..17 -> R.string.home_greeting_afternoon
            else -> R.string.home_greeting_evening
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onMenuClick) {
            Icon(Icons.Rounded.Menu, stringResource(R.string.sidebar_open))
        }
        Text(
            text = stringResource(greeting),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp),
        )
        IconButton(onClick = onStreamingClick) {
            Icon(Icons.Rounded.Cloud, stringResource(R.string.presentation_batch_g_streaming_title))
        }
        IconButton(onClick = onChangelogClick) {
            Icon(
                painterResource(R.drawable.round_newspaper_24),
                stringResource(R.string.presentation_batch_g_topbar_cd_changelog),
            )
        }
        IconButton(onClick = onSettingsClick) {
            Icon(
                painterResource(R.drawable.rounded_settings_24),
                stringResource(R.string.settings_top_bar_title),
            )
        }
    }
}

@Composable
fun HomeSectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(horizontal = 16.dp),
    )
}

/** Square artwork of a playlist: its own image, else a mosaic of its first albums. */
@Composable
private fun HomePlaylistArt(
    playlist: Playlist,
    observeSongs: (List<String>) -> Flow<List<Song>>,
    modifier: Modifier = Modifier,
) {
    val songsFlow = remember(playlist.id, playlist.songIds) { observeSongs(playlist.songIds.take(12)) }
    val songs by songsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val arts = remember(songs) { songs.mapNotNull { it.albumArtUriString }.distinct().take(4) }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(CoverShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        when {
            playlist.coverImageUri != null ->
                SmartImage(playlist.coverImageUri, null, Modifier.fillMaxSize())
            arts.size >= 4 -> Column(Modifier.fillMaxSize()) {
                arts.chunked(2).forEach { pair ->
                    Row(Modifier.weight(1f)) {
                        pair.forEach { art ->
                            SmartImage(art, null, Modifier.weight(1f).fillMaxSize())
                        }
                    }
                }
            }
            arts.isNotEmpty() -> SmartImage(arts.first(), null, Modifier.fillMaxSize())
            else -> Icon(
                Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Two columns of shortcuts to the latest playlists. */
@Composable
fun HomeQuickAccessGrid(
    playlists: List<Playlist>,
    observeSongs: (List<String>) -> Flow<List<Song>>,
    onClick: (Playlist) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        playlists.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { playlist ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(CoverShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { onClick(playlist) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HomePlaylistArt(playlist, observeSongs, Modifier.size(56.dp))
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    width: Dp = CardWidth,
    onLongClick: (() -> Unit)? = null,
    art: @Composable (Modifier) -> Unit,
) {
    Column(
        modifier = Modifier
            .width(width)
            .clip(CoverShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        art(Modifier.size(width))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(top = 12.dp),
        content = content,
    )
}

/** Daily Mix, the shuffled mix and the generated playlists. */
@Composable
fun HomeForYouSection(
    dailyMixSongs: List<Song>,
    playlists: List<Playlist>,
    observeSongs: (List<String>) -> Flow<List<Song>>,
    onOpenDailyMix: () -> Unit,
    onShuffleMix: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
) {
    Column {
        HomeSectionTitle(stringResource(R.string.home_section_for_you))
        HomeRow {
            if (dailyMixSongs.isNotEmpty()) {
                item(key = "daily_mix") {
                    HomeCard(
                        title = stringResource(R.string.presentation_batch_b_daily_mix_title),
                        subtitle = dailyMixSongs.take(3).joinToString { it.displayArtist },
                        onClick = onOpenDailyMix,
                    ) { modifier ->
                        SmartImage(
                            dailyMixSongs.first().albumArtUriString,
                            null,
                            modifier.clip(CoverShape),
                        )
                    }
                }
            }
            items(playlists, key = { it.id }) { playlist ->
                HomeCard(
                    title = playlist.name,
                    subtitle = songCount(playlist.songIds.size),
                    onClick = { onOpenPlaylist(playlist) },
                ) { HomePlaylistArt(playlist, observeSongs, it) }
            }
            item(key = "shuffle_mix") {
                HomeCard(
                    title = stringResource(R.string.home_your_mix_queue_name),
                    subtitle = stringResource(R.string.cd_shuffle_play),
                    onClick = onShuffleMix,
                ) { modifier ->
                    Box(
                        modifier
                            .clip(CoverShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(48.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun songCount(count: Int): String =
    androidx.compose.ui.res.pluralStringResource(R.plurals.home_song_count, count, count)

@Composable
fun HomeRecentSection(
    songs: List<Song>,
    onClick: (Song) -> Unit,
    onLongClick: (Song) -> Unit,
    onOpenAll: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HomeSectionTitle(
                stringResource(R.string.presentation_batch_b_queue_recently_played),
                Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.home_see_all),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(CoverShape)
                    .clickable(onClick = onOpenAll)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        HomeRow {
            items(songs, key = { it.id }) { song ->
                HomeCard(
                    title = song.title,
                    subtitle = song.displayArtist,
                    width = 112.dp,
                    onClick = { onClick(song) },
                    onLongClick = { onLongClick(song) },
                ) { SmartImage(song.albumArtUriString, null, it.clip(CoverShape)) }
            }
        }
    }
}

@Composable
fun HomePlaylistsSection(
    playlists: List<Playlist>,
    observeSongs: (List<String>) -> Flow<List<Song>>,
    onClick: (Playlist) -> Unit,
) {
    Column {
        HomeSectionTitle(stringResource(R.string.home_section_your_playlists))
        HomeRow {
            items(playlists, key = { it.id }) { playlist ->
                HomeCard(
                    title = playlist.name,
                    subtitle = songCount(playlist.songIds.size),
                    onClick = { onClick(playlist) },
                ) { HomePlaylistArt(playlist, observeSongs, it) }
            }
        }
    }
}

/** The seasonal recap as one quiet row. */
@Composable
fun HomeRecapRow(year: Int, onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(CoverShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.recap_home_card_title, year),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, stringResource(R.string.recap_home_card_dismiss))
        }
    }
}
