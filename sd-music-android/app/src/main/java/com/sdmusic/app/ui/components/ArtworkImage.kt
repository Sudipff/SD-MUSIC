package com.sdmusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.sdmusic.app.ui.theme.SdFuchsia
import com.sdmusic.app.ui.theme.SdIndigo
import com.sdmusic.app.ui.theme.SdViolet

enum class ArtworkShape { ROUNDED, LARGE, CIRCLE }

@Composable
fun ArtworkImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: ArtworkShape = ArtworkShape.ROUNDED,
    fallbackIconSize: Dp = 24.dp
) {
    val clipShape: Shape = when (shape) {
        ArtworkShape.CIRCLE -> CircleShape
        ArtworkShape.LARGE -> RoundedCornerShape(20.dp)
        ArtworkShape.ROUNDED -> RoundedCornerShape(12.dp)
    }

    val placeholder: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            SdIndigo.copy(alpha = 0.24f),
                            SdViolet.copy(alpha = 0.20f),
                            SdFuchsia.copy(alpha = 0.22f)
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (shape == ArtworkShape.CIRCLE) Icons.Rounded.Person else Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(fallbackIconSize)
            )
        }
    }

    Box(
        modifier = modifier
            .clip(clipShape)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), clipShape)
            .background(Color(0xFF1E293B).copy(alpha = 0.12f))
    ) {
        if (url.isNullOrBlank()) {
            placeholder()
        } else {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(url)
                    .crossfade(true)
                    .build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = { placeholder() },
                error = { placeholder() }
            )
        }
    }
}
