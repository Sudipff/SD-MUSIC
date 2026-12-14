package com.sdmusic.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.SdFuchsia
import com.sdmusic.app.ui.theme.SdIndigo
import com.sdmusic.app.ui.theme.SdViolet

enum class ArtworkShape { ROUNDED, LARGE, CIRCLE }

private val ARTWORK_ROUNDED_SHAPE = RoundedCornerShape(12.dp)
private val ARTWORK_LARGE_SHAPE = RoundedCornerShape(20.dp)
private val ARTWORK_PLACEHOLDER_BRUSH = Brush.linearGradient(
    listOf(
        SdIndigo.copy(alpha = 0.24f),
        SdViolet.copy(alpha = 0.20f),
        SdFuchsia.copy(alpha = 0.22f)
    )
)
private val ARTWORK_CONTAINER_BG = Color(0x1F1E293B)

@Composable
fun ArtworkImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: ArtworkShape = ArtworkShape.ROUNDED,
    fallbackIconSize: Dp = 24.dp,
    decodeSizePx: Int = 256
) {
    val context = LocalContext.current
    val clipShape: Shape = when (shape) {
        ArtworkShape.CIRCLE -> CircleShape
        ArtworkShape.LARGE -> ARTWORK_LARGE_SHAPE
        ArtworkShape.ROUNDED -> ARTWORK_ROUNDED_SHAPE
    }

    var isLoaded by remember(url) { mutableStateOf(false) }
    val imageAlpha by animateFloatAsState(
        targetValue = if (isLoaded) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = SdMotion.EmphasizedDecelerate),
        label = "artwork_alpha"
    )
    val imageScale by animateFloatAsState(
        targetValue = if (isLoaded) 1f else 0.97f,
        animationSpec = SdMotion.gentleSpring(),
        label = "artwork_scale"
    )

    val imageRequest = remember(context, url, decodeSizePx) {
        if (url.isNullOrBlank()) null
        else {
            ImageRequest.Builder(context)
                .data(url)
                .allowRgb565(true)
                .precision(Precision.INEXACT)
                .crossfade(180)
                .apply {
                    if (decodeSizePx > 0) size(decodeSizePx)
                }
                .build()
        }
    }

    Box(
        modifier = modifier
            .clip(clipShape)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), clipShape)
            .background(ARTWORK_CONTAINER_BG),
        contentAlignment = Alignment.Center
    ) {
        if (imageRequest == null || imageAlpha < 0.99f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ARTWORK_PLACEHOLDER_BRUSH),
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

        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onSuccess = { isLoaded = true },
                onError = { isLoaded = false },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = imageAlpha
                        scaleX = imageScale
                        scaleY = imageScale
                    }
            )
        }
    }
}
