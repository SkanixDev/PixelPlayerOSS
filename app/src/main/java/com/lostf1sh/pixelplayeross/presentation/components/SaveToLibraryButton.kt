package com.lostf1sh.pixelplayeross.presentation.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.presentation.viewmodel.MyLibraryViewModel

/** Adds an album or artist to "Your Library", or takes it out. */
@Composable
fun SaveToLibraryButton(
    libraryKey: String,
    @StringRes addLabelRes: Int,
    @StringRes addedLabelRes: Int,
    viewModel: MyLibraryViewModel = hiltViewModel()
) {
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val isSaved = libraryKey in saved
    OutlinedButton(
        onClick = { viewModel.toggleSaved(libraryKey) },
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding
    ) {
        Icon(
            imageVector = if (isSaved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize)
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(if (isSaved) addedLabelRes else addLabelRes))
    }
}
