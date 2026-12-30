/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on Nhạc Nhẽo by baotrq (Search top result card, 9f41f91).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.ui.screen.other

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.maxrave.domain.data.model.searchResult.albums.AlbumsResult
import com.maxrave.domain.data.model.searchResult.artists.ArtistsResult
import com.maxrave.domain.data.model.searchResult.playlists.PlaylistsResult
import com.maxrave.domain.data.model.searchResult.songs.SongsResult
import com.maxrave.domain.data.model.searchResult.videos.VideosResult
import com.maxrave.domain.data.type.SearchResultType
import com.maxrave.simpmusic.ui.icon.PlayArrow
import com.maxrave.simpmusic.ui.icon.SimpIcons
import com.maxrave.simpmusic.ui.theme.typo
import org.jetbrains.compose.resources.stringResource
import simpmusic.composeapp.generated.resources.Res
import simpmusic.composeapp.generated.resources.album
import simpmusic.composeapp.generated.resources.artists
import simpmusic.composeapp.generated.resources.playlists
import simpmusic.composeapp.generated.resources.songs
import simpmusic.composeapp.generated.resources.top_result
import simpmusic.composeapp.generated.resources.videos

/** Splits [results] into the first displayable top result and the remaining rows (without duplicating it). */
internal fun splitSearchTopResult(results: List<SearchResultType>): Pair<SearchResultType?, List<SearchResultType>> {
    val top =
        results.firstOrNull {
            it is SongsResult || it is VideosResult || it is ArtistsResult || it is AlbumsResult || it is PlaylistsResult
        } ?: return null to results
    return top to results.filterNot { it === top }
}

@Composable
fun SearchTopResultCard(
    result: SearchResultType,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (title, subtitle, thumbUrl, isCircle) =
        when (result) {
            is SongsResult ->
                Quad(
                    result.title.orEmpty(),
                    listOfNotNull(result.artists?.joinToString(", ") { it.name }.takeUnless { it.isNullOrBlank() }, result.album?.name).joinToString(" • "),
                    result.thumbnails?.lastOrNull()?.url,
                    false,
                )
            is VideosResult ->
                Quad(
                    result.title,
                    listOfNotNull(result.artists?.joinToString(", ") { it.name }.takeUnless { it.isNullOrBlank() }, result.views).joinToString(" • "),
                    result.thumbnails?.lastOrNull()?.url,
                    false,
                )
            is ArtistsResult -> Quad(result.artist, result.category, result.thumbnails.lastOrNull()?.url, true)
            is AlbumsResult -> Quad(result.title, result.artists.joinToString(", ") { it.name }, result.thumbnails.lastOrNull()?.url, false)
            is PlaylistsResult -> Quad(result.title, result.author, result.thumbnails.lastOrNull()?.url, false)
            else -> return
        }
    val kindLabel =
        when (result) {
            is SongsResult -> stringResource(Res.string.songs)
            is VideosResult -> stringResource(Res.string.videos)
            is ArtistsResult -> stringResource(Res.string.artists)
            is AlbumsResult -> stringResource(Res.string.album)
            is PlaylistsResult -> stringResource(Res.string.playlists)
            else -> ""
        }
    val showPlay = result is SongsResult || result is VideosResult

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(
            text = stringResource(Res.string.top_result),
            style = typo().titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(14.dp),
            ) {
                AsyncImage(
                    model =
                        ImageRequest
                            .Builder(LocalPlatformContext.current)
                            .data(thumbUrl)
                            .crossfade(true)
                            .build(),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .size(64.dp)
                            .clip(if (isCircle) CircleShape else RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = typo().titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (subtitle.isNotBlank()) "$kindLabel • $subtitle" else kindLabel,
                        style = typo().bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showPlay) {
                    Spacer(Modifier.width(4.dp))
                    FilledIconButton(
                        onClick = onClick,
                        colors =
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(imageVector = SimpIcons.PlayArrow, contentDescription = title)
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
