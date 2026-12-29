package com.lostf1sh.pixelplayeross.presentation.navidrome.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeMusicFolder
import com.lostf1sh.pixelplayeross.data.navidrome.selectedNavidromeMusicFolderIds
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.components.NavBarContentHeight
import com.lostf1sh.pixelplayeross.presentation.components.SmartImage
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import com.lostf1sh.pixelplayeross.utils.formatTimeAgo
import kotlinx.collections.immutable.ImmutableList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavidromeDashboardScreen(
    viewModel: NavidromeDashboardViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val syncProgress by viewModel.syncProgress.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()
    val selectedPlaylistSongs by viewModel.selectedPlaylistSongs.collectAsStateWithLifecycle()
    val selectedPlaylistName by viewModel.selectedPlaylistName.collectAsStateWithLifecycle()
    val musicFolders by viewModel.musicFolders.collectAsStateWithLifecycle()
    val musicFoldersLoadFailed by viewModel.musicFoldersLoadFailed.collectAsStateWithLifecycle()
    val selectedMusicFolderIds by viewModel.selectedMusicFolderIds.collectAsStateWithLifecycle()
    val librarySelectionNeedsSync by viewModel.librarySelectionNeedsSync.collectAsStateWithLifecycle()

    var showLibrarySelector by remember { mutableStateOf(false) }
    if (showLibrarySelector) {
        LibrarySelectorSheet(
            musicFolders = musicFolders,
            selectedMusicFolderIds = selectedMusicFolderIds,
            onDismiss = { showLibrarySelector = false },
            onSelectionChange = { viewModel.setSelectedMusicFolderIds(it) }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.screen_subsonic_dashboard_title),
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.auth_cd_back)
                        )
                    }
                },
                actions = {
                    AccountMenu(
                        onLogout = {
                            viewModel.logout()
                            onBack()
                        }
                    )
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding()),
            contentPadding = PaddingValues(
                bottom = paddingValues.calculateBottomPadding() + NavBarContentHeight + MiniPlayerHeight + 16.dp
            )
        ) {
            viewModel.username?.let { name ->
                item(key = "account") {
                    AccountHeader(
                        username = name,
                        playlistCount = playlists.size,
                        lastSyncTime = viewModel.lastSyncTime
                    )
                }
            }

            item(key = "sync") {
                SyncSection(
                    isSyncing = isSyncing,
                    progress = syncProgress,
                    message = syncMessage,
                    onSync = { viewModel.syncAllPlaylistsAndSongs() }
                )
            }

            item(key = "libraries") {
                LibraryRow(
                    musicFolders = musicFolders,
                    selectedMusicFolderIds = selectedMusicFolderIds,
                    loadFailed = musicFoldersLoadFailed,
                    needsSync = librarySelectionNeedsSync,
                    enabled = !isSyncing && musicFolders.size > 1,
                    onClick = { showLibrarySelector = true }
                )
            }

            item(key = "playlists_title") {
                SectionTitle(stringResource(R.string.dash_title_playlists))
            }

            if (playlists.isEmpty() && !isSyncing) {
                item(key = "empty") {
                    EmptyPlaylists()
                }
            }

            items(items = playlists, key = { "playlist_${it.id}" }) { playlist ->
                PlaylistRow(
                    playlist = playlist,
                    isSyncing = isSyncing,
                    canDelete = playlist.id != NavidromeRepository.LIBRARY_PLAYLIST_ID,
                    onClick = { viewModel.loadPlaylistSongs(playlist.id, playlist.name) },
                    onSync = { viewModel.syncPlaylistSongs(playlist.id) },
                    onDelete = { viewModel.deletePlaylist(playlist.id) }
                )
            }

            selectedPlaylistName?.takeIf { selectedPlaylistSongs.isNotEmpty() }?.let { name ->
                item(key = "selected_playlist_header") {
                    SectionTitle(name)
                }
                items(items = selectedPlaylistSongs, key = { "song_${it.id}" }) { song ->
                    MediaRow(
                        coverModel = song.albumArtUriString,
                        title = song.title,
                        subtitle = song.artist
                    )
                }
            }
        }
    }
}

/** Sign out sits behind a menu so it can't be hit by accident. */
@Composable
private fun AccountMenu(onLogout: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_options))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.dash_action_disconnect), fontFamily = RoundedSans) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null) },
                onClick = {
                    expanded = false
                    onLogout()
                }
            )
        }
    }
}

@Composable
private fun AccountHeader(username: String, playlistCount: Int, lastSyncTime: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(id = R.drawable.ic_navidrome),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = Color.Unspecified
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = username,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            SecondaryText(stringResource(R.string.dash_playlists_synced_count, playlistCount))
            SecondaryText(stringResource(R.string.dash_last_synced_format, formatTimeAgo(lastSyncTime)))
        }
    }
}

@Composable
private fun SyncSection(
    isSyncing: Boolean,
    progress: Float?,
    message: String?,
    onSync: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onSync,
            enabled = !isSyncing,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isSyncing) {
                    val percent = progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()
                    stringResource(R.string.dash_status_syncing) + percent
                } else {
                    stringResource(R.string.dash_action_sync_library)
                },
                fontFamily = RoundedSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isSyncing) {
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        message?.let {
            SecondaryText(
                text = it,
                color = if (it.contains("failed")) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun LibraryRow(
    musicFolders: ImmutableList<NavidromeMusicFolder>,
    selectedMusicFolderIds: Set<String>,
    loadFailed: Boolean,
    needsSync: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val selectedIds = selectedNavidromeMusicFolderIds(musicFolders, selectedMusicFolderIds)
    val allSelected = selectedIds.size == musicFolders.size
    val summary = when {
        loadFailed -> stringResource(R.string.dash_libraries_load_failed)
        musicFolders.isEmpty() || allSelected -> stringResource(R.string.dash_libraries_all)
        else -> stringResource(R.string.dash_libraries_selected_count, selectedIds.size, musicFolders.size)
    }
    val names = musicFolders.filter { it.id in selectedIds }.joinToString { it.name }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (loadFailed) Icons.Rounded.Warning else Icons.Rounded.LibraryMusic,
            contentDescription = null,
            tint = if (loadFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.dash_libraries_title),
                style = MaterialTheme.typography.titleSmall,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.SemiBold
            )
            SecondaryText(summary)
            if (names.isNotEmpty()) {
                SecondaryText(names)
            }
            if (needsSync) {
                SecondaryText(
                    text = stringResource(R.string.dash_libraries_sync_needed),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (enabled) {
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = stringResource(R.string.dash_libraries_change),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibrarySelectorSheet(
    musicFolders: ImmutableList<NavidromeMusicFolder>,
    selectedMusicFolderIds: Set<String>,
    onDismiss: () -> Unit,
    onSelectionChange: (Set<String>) -> Unit
) {
    val availableIds = remember(musicFolders) { musicFolders.map { it.id }.toSet() }
    val effectiveSelectedIds = selectedNavidromeMusicFolderIds(musicFolders, selectedMusicFolderIds)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.dash_libraries_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.Bold
                )
                SecondaryText(stringResource(R.string.dash_libraries_sheet_subtitle), maxLines = 3)
            }

            LibraryChoiceRow(
                title = stringResource(R.string.dash_libraries_all),
                subtitle = stringResource(R.string.dash_libraries_all_subtitle),
                checked = effectiveSelectedIds.size == musicFolders.size,
                onClick = { onSelectionChange(availableIds) }
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            musicFolders.forEach { folder ->
                LibraryChoiceRow(
                    title = folder.name,
                    subtitle = stringResource(R.string.dash_libraries_folder_subtitle),
                    checked = folder.id in effectiveSelectedIds,
                    onClick = {
                        onSelectionChange(
                            if (folder.id in effectiveSelectedIds) {
                                effectiveSelectedIds - folder.id
                            } else {
                                effectiveSelectedIds + folder.id
                            }
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun LibraryChoiceRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            SecondaryText(subtitle, maxLines = 2)
        }
        Spacer(Modifier.width(16.dp))
        Checkbox(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontFamily = RoundedSans,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
    )
}

@Composable
private fun SecondaryText(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines: Int = 1
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = RoundedSans,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun EmptyPlaylists() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.dash_playlists_empty_title),
            style = MaterialTheme.typography.bodyLarge,
            fontFamily = RoundedSans,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.dash_playlists_empty_hint_subsonic),
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = RoundedSans,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun PlaylistRow(
    playlist: NavidromePlaylistEntity,
    isSyncing: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onSync: () -> Unit,
    onDelete: () -> Unit
) {
    MediaRow(
        coverModel = playlist.coverArtId?.let { "navidrome_cover://$it" },
        title = playlist.name,
        subtitle = stringResource(R.string.dash_song_count, playlist.songCount),
        onClick = onClick
    ) {
        IconButton(onClick = onSync, enabled = !isSyncing) {
            Icon(
                Icons.Rounded.Sync,
                contentDescription = stringResource(R.string.cd_sync),
                modifier = Modifier.size(20.dp)
            )
        }
        if (canDelete) {
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = stringResource(R.string.cd_remove),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Flat row with a square cover, shared by playlists and their songs. */
@Composable
private fun MediaRow(
    coverModel: String?,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val coverShape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(coverShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            if (coverModel != null) {
                SmartImage(
                    model = coverModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    shape = coverShape,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            SecondaryText(subtitle)
        }
        actions()
    }
}
