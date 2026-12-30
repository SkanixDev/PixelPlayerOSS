package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil.size.Size
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.LibraryTabId
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.presentation.components.PlaylistCover
import com.lostf1sh.pixelplayeross.presentation.components.PlaylistCreationTypeDialog
import com.lostf1sh.pixelplayeross.presentation.components.SmartImage
import com.lostf1sh.pixelplayeross.presentation.components.resolveNavBarOccupiedHeight
import com.lostf1sh.pixelplayeross.presentation.library.LibraryEntry
import com.lostf1sh.pixelplayeross.presentation.library.LibraryFilter
import com.lostf1sh.pixelplayeross.presentation.library.LibraryKeys
import com.lostf1sh.pixelplayeross.presentation.library.LibrarySort
import com.lostf1sh.pixelplayeross.presentation.library.arrangeLibrary
import com.lostf1sh.pixelplayeross.presentation.library.isPinned
import com.lostf1sh.pixelplayeross.presentation.navigation.Screen
import com.lostf1sh.pixelplayeross.presentation.navigation.navigateSafely
import com.lostf1sh.pixelplayeross.presentation.viewmodel.MyLibraryViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlaylistViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.SmartMixTarget
import com.lostf1sh.pixelplayeross.presentation.viewmodel.SmartMixViewModel
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import kotlinx.collections.immutable.toImmutableList

private val CoverSize = 64.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyLibraryScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    libraryViewModel: MyLibraryViewModel = hiltViewModel(),
    smartMixViewModel: SmartMixViewModel = hiltViewModel()
) {
    val haptic = LocalHapticFeedback.current
    val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
    val albums by playerViewModel.albumsFlow.collectAsStateWithLifecycle()
    val artists by playerViewModel.artistsFlow.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val lastPlayed by libraryViewModel.lastPlayed.collectAsStateWithLifecycle()
    val pinned by libraryViewModel.pinned.collectAsStateWithLifecycle()
    val saved by libraryViewModel.saved.collectAsStateWithLifecycle()
    val isRefreshing by playerViewModel.syncManager.isFetchingChanges
        .collectAsStateWithLifecycle(initialValue = false)

    LaunchedEffect(Unit) {
        playerViewModel.loadAlbumsIfNeeded()
        playerViewModel.loadArtistsIfNeeded()
    }

    var filter by rememberSaveable { mutableStateOf<LibraryFilter?>(null) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENTS) }
    var isSearching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showCreationTypeDialog by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val likedName = stringResource(R.string.queue_name_liked_songs)
    val entries = remember(playlistUiState.playlists, albums, artists, saved, favoriteIds.size, likedName) {
        buildList {
            add(LibraryEntry.Liked(likedName, favoriteIds.size))
            playlistUiState.playlists.forEach { add(LibraryEntry.OfPlaylist(it)) }
            albums.filter { LibraryKeys.album(it.id) in saved }
                .forEach { add(LibraryEntry.OfAlbum(it)) }
            artists.filter { LibraryKeys.artist(it.id) in saved }
                .forEach { add(LibraryEntry.OfArtist(it)) }
        }
    }
    val visibleEntries = remember(entries, filter, query, sort, lastPlayed, pinned) {
        arrangeLibrary(entries, filter, query, sort, lastPlayed, pinned)
    }

    val listState = rememberLazyListState()
    // Playing something moves it to the top; follow it unless the user has scrolled away.
    LaunchedEffect(filter, sort, lastPlayed) {
        if (listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
    }

    LaunchedEffect(playlistViewModel) {
        playlistViewModel.playlistCreationEvent.collect { success ->
            if (success) showCreateDialog = false
        }
    }

    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
    val bottomPadding = resolveNavBarOccupiedHeight(systemNavBarInset, navBarCompactMode) + 96.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .background(
                Brush.verticalGradient(
                    0f to MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    0.3f to MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                )
            )
            .statusBarsPadding()
    ) {
        LibraryHeader(
            onSearch = {
                isSearching = !isSearching
                query = ""
            },
            onCreate = { showCreationTypeDialog = true },
            onBrowse = { tab -> navController.navigateSafely(Screen.LibraryBrowse.createRoute(tab.storageKey)) },
            onBookmarks = { navController.navigateSafely(Screen.AudioBookmarks.route) }
        )

        if (isSearching) {
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.my_library_search_hint)) },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .focusRequester(focusRequester)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (filter != null) {
                IconButton(onClick = { filter = null }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.my_library_clear_filter))
                }
            }
            LibraryFilter.entries
                .filter { filter == null || it == filter }
                .forEach { option ->
                    FilterChip(
                        selected = filter == option,
                        onClick = { filter = if (filter == option) null else option },
                        label = { Text(stringResource(option.labelRes())) },
                        shape = CircleShape
                    )
                }
        }

        TextButton(
            onClick = {
                sort = if (sort == LibrarySort.RECENTS) LibrarySort.NAME else LibrarySort.RECENTS
            },
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Icon(Icons.Rounded.SwapVert, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(
                    if (sort == LibrarySort.RECENTS) R.string.my_library_sort_recents
                    else R.string.my_library_sort_name
                )
            )
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { playerViewModel.syncManager.incrementalSync() },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomPadding)
            ) {
                if (visibleEntries.isEmpty() && query.isBlank()) {
                    item(key = "empty") {
                        Text(
                            text = stringResource(
                                if (filter == LibraryFilter.ARTISTS) R.string.my_library_empty_artists
                                else R.string.my_library_empty_albums
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp)
                        )
                    }
                }
                items(visibleEntries, key = { it.key }) { entry ->
                    LibraryRow(
                        entry = entry,
                        pinned = isPinned(entry.key, pinned),
                        playerViewModel = playerViewModel,
                        onClick = {
                            when (entry) {
                                is LibraryEntry.Liked -> navController.navigateSafely(
                                    Screen.LibraryBrowse.createRoute(LibraryTabId.LIKED.storageKey)
                                )
                                is LibraryEntry.OfPlaylist -> navController.navigateSafely(
                                    Screen.PlaylistDetail.createRoute(entry.playlist.id)
                                )
                                is LibraryEntry.OfAlbum -> navController.navigateSafely(
                                    Screen.AlbumDetail.createRoute(entry.album.id)
                                )
                                is LibraryEntry.OfArtist -> navController.navigateSafely(
                                    Screen.ArtistDetail.createRoute(entry.artist.id)
                                )
                            }
                        },
                        onTogglePinned = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            libraryViewModel.togglePinned(entry.key)
                        },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }

    PlaylistCreationTypeDialog(
        visible = showCreationTypeDialog,
        onDismiss = { showCreationTypeDialog = false },
        onManualSelected = {
            showCreationTypeDialog = false
            showCreateDialog = true
        },
        onSmartMixSelected = {
            showCreationTypeDialog = false
            smartMixViewModel.open(SmartMixTarget.Library)
        }
    )

    CreatePlaylistDialog(
        visible = showCreateDialog,
        onDismiss = { showCreateDialog = false },
        onCreate = { name, imageUri, color, icon, songIds, cropScale, cropPanX, cropPanY, shapeType, d1, d2, d3, d4, smartRuleKey ->
            playlistViewModel.createPlaylist(
                name = name,
                coverImageUri = imageUri,
                coverColor = color,
                coverIcon = icon,
                songIds = songIds,
                cropScale = cropScale,
                cropPanX = cropPanX,
                cropPanY = cropPanY,
                isQueueGenerated = false,
                coverShapeType = shapeType,
                coverShapeDetail1 = d1,
                coverShapeDetail2 = d2,
                coverShapeDetail3 = d3,
                coverShapeDetail4 = d4,
                smartRuleKey = smartRuleKey
            )
        }
    )
}

@Composable
private fun LibraryHeader(
    onSearch: () -> Unit,
    onCreate: () -> Unit,
    onBrowse: (LibraryTabId) -> Unit,
    onBookmarks: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.my_library_title),
            fontFamily = RoundedSans,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary,
            fontSize = 28.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onSearch) {
            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.my_library_search_hint))
        }
        IconButton(onClick = onCreate) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.my_library_create_playlist))
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.my_library_more))
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                listOf(
                    LibraryTabId.SONGS to R.string.library_tab_songs,
                    LibraryTabId.GENRES to R.string.library_tab_genres,
                    LibraryTabId.FOLDERS to R.string.library_tab_folders,
                    LibraryTabId.PLAYLISTS to R.string.my_library_manage_playlists
                ).forEach { (tab, labelRes) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(labelRes)) },
                        onClick = {
                            menuExpanded = false
                            onBrowse(tab)
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.my_library_bookmarks)) },
                    onClick = {
                        menuExpanded = false
                        onBookmarks()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryRow(
    entry: LibraryEntry,
    pinned: Boolean,
    playerViewModel: PlayerViewModel,
    onClick: () -> Unit,
    onTogglePinned: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = { menuExpanded = true })
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibraryCover(entry, playerViewModel)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (pinned) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = stringResource(R.string.my_library_pinned),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .size(14.dp)
                        )
                    }
                    Text(
                        text = entry.subtitle(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                text = {
                    Text(stringResource(if (pinned) R.string.my_library_unpin else R.string.my_library_pin))
                },
                leadingIcon = { Icon(Icons.Rounded.PushPin, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onTogglePinned()
                }
            )
        }
    }
}

@Composable
private fun LibraryCover(entry: LibraryEntry, playerViewModel: PlayerViewModel) {
    val shape = RoundedCornerShape(8.dp)
    when (entry) {
        is LibraryEntry.Liked -> Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = shape,
            modifier = Modifier.size(CoverSize)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(30.dp))
            }
        }

        is LibraryEntry.OfPlaylist -> PlaylistEntryCover(entry.playlist, playerViewModel)

        is LibraryEntry.OfAlbum -> SmartImage(
            model = entry.album.albumArtUriString,
            contentDescription = null,
            targetSize = Size(192, 192),
            modifier = Modifier
                .size(CoverSize)
                .clip(shape)
        )

        is LibraryEntry.OfArtist -> SmartImage(
            model = entry.artist.effectiveImageUrl,
            contentDescription = null,
            placeholderResId = R.drawable.rounded_artist_24,
            errorResId = R.drawable.rounded_artist_24,
            targetSize = Size(192, 192),
            modifier = Modifier
                .size(CoverSize)
                .clip(CircleShape)
        )
    }
}

@Composable
private fun PlaylistEntryCover(playlist: Playlist, playerViewModel: PlayerViewModel) {
    val previewIds = remember(playlist.songIds) { playlist.songIds.take(4) }
    val songs by remember(previewIds, playerViewModel) {
        playerViewModel.observeSongs(previewIds)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    PlaylistCover(
        playlist = playlist,
        playlistSongs = remember(songs) { songs.toImmutableList() },
        size = CoverSize
    )
}

@Composable
private fun LibraryEntry.subtitle(): String {
    val context = LocalContext.current
    return when (this) {
        is LibraryEntry.Liked -> context.typed(R.string.my_library_type_playlist, songs(songCount))
        is LibraryEntry.OfPlaylist -> context.typed(R.string.my_library_type_playlist, songs(playlist.songIds.size))
        is LibraryEntry.OfAlbum -> context.typed(R.string.my_library_type_album, album.artist)
        is LibraryEntry.OfArtist -> stringResource(R.string.my_library_type_artist)
    }
}

@Composable
private fun songs(count: Int): String = pluralStringResource(R.plurals.my_library_song_count, count, count)

private fun android.content.Context.typed(typeRes: Int, detail: String): String =
    "${getString(typeRes)} • $detail"

private fun LibraryFilter.labelRes(): Int = when (this) {
    LibraryFilter.PLAYLISTS -> R.string.library_tab_playlists
    LibraryFilter.ALBUMS -> R.string.library_tab_albums
    LibraryFilter.ARTISTS -> R.string.library_tab_artists
}
