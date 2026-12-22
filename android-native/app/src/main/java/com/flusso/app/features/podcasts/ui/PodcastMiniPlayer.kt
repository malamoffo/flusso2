package com.flusso.app.features.podcasts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.flusso.app.features.podcasts.data.PodcastChaptersService
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import kotlinx.coroutines.flow.StateFlow

@Composable
fun PodcastMiniPlayer(
    episode: PodcastEpisodeEntity,
    playback: PodcastPlaybackState,
    onOpenEpisode: (PodcastEpisodeEntity) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipForward15: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    playbackFlow: StateFlow<PodcastPlaybackState>? = null,
    podcastArtworkUrl: String? = null
) {
    val livePlayback by if (playbackFlow != null) {
        playbackFlow.collectAsState()
    } else {
        rememberUpdatedState(playback)
    }
    val effectiveDuration = (if (livePlayback.durationSec > 0) livePlayback.durationSec else episode.durationSec ?: 0).coerceAtLeast(0)
    val pos = livePlayback.currentPositionSec.coerceAtLeast(0)
    val remaining = if (effectiveDuration > 0) (effectiveDuration - pos).coerceAtLeast(0) else 0
    val progressFraction = if (effectiveDuration > 0) (pos.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f) else 0f

    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF072116).copy(alpha = 0.94f))
            .border(1.dp, PodcastColors.Light.copy(alpha = 0.45f), shape)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(Color.White.copy(alpha = 0.10f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progressFraction)
                    .height(2.5.dp)
                    .background(Brush.horizontalGradient(listOf(PodcastColors.Primary, PodcastColors.Teal)))
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onOpenEpisode(episode) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val platformContext = LocalPlatformContext.current
                var epImgFailed by remember(episode.artworkUrl) { mutableStateOf(false) }
                var podImgFailed by remember(podcastArtworkUrl) { mutableStateOf(false) }
                val epArt = episode.artworkUrl?.takeIf { !epImgFailed && it.startsWith("http", true) }
                val showArt = podcastArtworkUrl?.takeIf { !podImgFailed && it.startsWith("http", true) }
                val safeArt = epArt ?: showArt
                val isUsingFallback = epArt == null && showArt != null
                val artRequest = remember(safeArt, isUsingFallback, platformContext) {
                    safeArt?.let { url ->
                        ImageRequest.Builder(platformContext)
                            .data(url)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(if (isUsingFallback) CachePolicy.ENABLED else CachePolicy.DISABLED)
                            .build()
                    }
                }
                if (artRequest != null) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, PodcastColors.Light.copy(alpha = 0.30f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = artRequest,
                            contentDescription = episode.title,
                            contentScale = ContentScale.Fit,
                            onError = {
                                if (isUsingFallback) podImgFailed = true else epImgFailed = true
                            },
                            modifier = Modifier.matchParentSize()
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(PodcastColors.Primary.copy(alpha = 0.20f))
                            .border(1.dp, PodcastColors.Light.copy(alpha = 0.30f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = PodcastColors.Soft,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = episode.title,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(
                            iterations = Int.MAX_VALUE,
                            initialDelayMillis = 1200,
                            repeatDelayMillis = 1200
                        )
                    )
                    Text(
                        text = buildString {
                            append(episode.podcastTitle)
                            append(" · ")
                            append(PodcastChaptersService.formatTimecode(pos))
                            if (effectiveDuration > 0) {
                                append(" / -")
                                append(PodcastChaptersService.formatTimecode(remaining))
                            }
                        },
                        color = PodcastColors.Soft.copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(PodcastColors.Primary.copy(alpha = 0.14f))
                    .border(1.dp, PodcastColors.Light.copy(alpha = 0.30f), CircleShape)
                    .clickable(onClick = onSkipForward15),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Avanti 15 secondi",
                    tint = PodcastColors.Soft,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "15",
                    color = PodcastColors.Soft,
                    fontSize = 6.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(top = 1.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(PodcastColors.Light)
                    .clickable(onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center
            ) {
                when {
                    livePlayback.isBuffering -> {
                        CircularProgressIndicator(
                            color = Color(0xFF051A11),
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    livePlayback.isPlaying -> {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = "Pausa",
                            tint = Color(0xFF051A11),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Riproduci",
                            tint = Color(0xFF051A11),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Chiudi player",
                    tint = PodcastColors.Soft.copy(alpha = 0.75f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
