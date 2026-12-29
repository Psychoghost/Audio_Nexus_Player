package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.AudioTrackItem
import com.example.util.AlbumArtHelper

/**
 * High-performance, jank-free artwork thumbnail for LazyColumn lists and player cards.
 * Never performs synchronous disk, ContentResolver, or MediaMetadataRetriever I/O on the main thread.
 */
@Composable
fun TrackArtworkThumbnail(
    track: AudioTrackItem?,
    borderColor: Color,
    contentDescription: String,
    modifier: Modifier = Modifier,
    targetSizePx: Int = 96,
    cornerRadius: Dp = 2.dp,
    borderWidth: Dp = 0.5.dp,
    allowCrossfade: Boolean = false
) {
    val context = LocalContext.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    val initialBitmap = remember(track?.id, track?.uri, track?.artworkUri, track?.format, track?.isStream, targetSizePx) {
        AlbumArtHelper.getCachedAlbumArtBitmap(track, targetSizePx)
            ?: AlbumArtHelper.getInstantPlaceholderBitmap(context, track, targetSizePx)
    }

    var artBitmap by remember(track?.id, track?.uri, track?.artworkUri, targetSizePx) {
        mutableStateOf(initialBitmap)
    }

    LaunchedEffect(track?.id, track?.uri, track?.artworkUri, targetSizePx) {
        if (!AlbumArtHelper.isArtworkResolved(track, targetSizePx)) {
            val loaded = AlbumArtHelper.loadAlbumArtBitmapAsync(context, track, targetSizePx)
            if (loaded !== artBitmap) {
                artBitmap = loaded
            }
        }
    }

    val imageBitmap = remember(artBitmap) { artBitmap.asImageBitmap() }
    val isNewCity = remember(track?.id, track?.uri, track?.title, track?.artworkUri) {
        AlbumArtHelper.isNewCityTrack(track)
    }
    val externalArtworkUri = track?.artworkUri?.takeIf { !isNewCity && it.isNotBlank() }

    Box(
        modifier = modifier
            .clip(shape)
            .border(borderWidth, borderColor, shape),
        contentAlignment = Alignment.Center
    ) {
        if (isNewCity) {
            AsyncImage(
                model = R.drawable.ic_newcity_radio,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else if (externalArtworkUri != null) {
            val fallbackPainter = remember(imageBitmap) { BitmapPainter(imageBitmap) }
            val request = remember(context, externalArtworkUri, allowCrossfade) {
                ImageRequest.Builder(context)
                    .data(externalArtworkUri)
                    .crossfade(allowCrossfade)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                placeholder = fallbackPainter,
                error = fallbackPainter
            )
        } else {
            Image(
                bitmap = imageBitmap,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}
