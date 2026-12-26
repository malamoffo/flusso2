package com.flusso.app.features.podcasts.ui

import android.text.Html
import android.text.style.URLSpan
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.flusso.app.features.podcasts.data.PodcastChaptersService
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.features.podcasts.data.PodcastParser
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.util.BrowserHelper
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val PodcastExpandEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
fun PodcastEpisodeCard(
    episode: PodcastEpisodeEntity,
    isSavedSection: Boolean,
    isExpanded: Boolean,
    instantCollapse: Boolean = false,
    onClick: () -> Unit,
    onCollapse: () -> Unit,
    onToggleFavorite: () -> Unit,
    onImageClick: (String) -> Unit,
    playback: PodcastPlaybackState? = null,
    isLoadingChapters: Boolean = false,
    onEnsureChapters: () -> Unit = {},
    onTogglePlay: () -> Unit = {},
    onSeek: (Int) -> Unit = {},
    onSkip: (Int) -> Unit = {},
    onJumpToChapter: (Int) -> Unit = {},
    onCycleRate: () -> Unit = {},
    onOpenPodcast: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    playbackFlow: StateFlow<PodcastPlaybackState>? = null,
    podcastArtworkUrl: String? = null
) {
    val context = LocalContext.current
    val platformContext = LocalPlatformContext.current
    val haptics = LocalHapticFeedback.current
    val holdProgress = remember(episode.id) { Animatable(0f) }
    var longPressHandled by remember(episode.id) { mutableStateOf(false) }
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnToggleFavorite by rememberUpdatedState(onToggleFavorite)
    val borderPath = remember { Path() }
    val segmentPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }
    var episodeImageFailed by remember(episode.artworkUrl) { mutableStateOf(false) }
    var podcastImageFailed by remember(podcastArtworkUrl) { mutableStateOf(false) }

    val accentColor = if (isSavedSection) FlussoColors.SavedAmberWarm else PodcastColors.Light
    val accentSoft = if (isSavedSection) Color(0xFFFDE68A) else PodcastColors.Soft
    val accentPrimary = if (isSavedSection) FlussoColors.SavedAmber else PodcastColors.Primary
    val accentDeep = if (isSavedSection) FlussoColors.SavedAmberDeep else PodcastColors.Deep
    val accentOnSolid = if (isSavedSection) Color(0xFF1B1204) else Color(0xFF04170F)

    val cardBg by animateColorAsState(
        targetValue = when {
            isExpanded && isSavedSection -> Color(0xF5221809)
            isExpanded -> PodcastColors.CardExpanded
            isSavedSection -> FlussoColors.SavedCardGlass
            else -> PodcastColors.CardGlass
        },
        animationSpec = tween(320),
        label = "podCardBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isExpanded -> accentColor.copy(alpha = 0.65f)
            isSavedSection -> FlussoColors.SavedAmberWarm.copy(alpha = 0.28f)
            !episode.isRead -> PodcastColors.Light.copy(alpha = 0.72f)
            else -> PodcastColors.Light.copy(alpha = 0.22f)
        },
        animationSpec = tween(320),
        label = "podCardBorder"
    )

    val epArt = episode.artworkUrl?.takeIf { !episodeImageFailed && it.startsWith("http", true) }
    val showArt = podcastArtworkUrl?.takeIf { !podcastImageFailed && it.startsWith("http", true) }
    val safeArt = epArt ?: showArt
    val isUsingShowFallback = epArt == null && showArt != null
    val artRequest = remember(safeArt, isUsingShowFallback, platformContext) {
        safeArt?.let { url ->
            ImageRequest.Builder(platformContext)
                .data(url)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(if (isUsingShowFallback) CachePolicy.ENABLED else CachePolicy.DISABLED)
                .build()
        }
    }
    val durationLabel = remember(episode.durationSec) { PodcastParser.formatDuration(episode.durationSec) }
    val dateLabel = remember(episode.pubDate) { formatEpisodeDate(episode.pubDate) }

    val currentPlayback = playbackFlow?.collectAsState()?.value ?: playback
    val isCurrent = currentPlayback?.activeEpisodeId == episode.id
    val livePos = if (isCurrent) currentPlayback.currentPositionSec else episode.playbackPositionSec
    val liveDur = if (isCurrent && currentPlayback.durationSec > 0) currentPlayback.durationSec else (episode.durationSec ?: 0)
    val progressPct = if (liveDur > 0) (livePos.toFloat() / liveDur.toFloat()).coerceIn(0f, 1f) else 0f

    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier.fillMaxWidth()
    ) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .then(if (!isExpanded) Modifier.height(102.dp) else Modifier)
            .clip(shape)
            .background(cardBg)
            .border(1.dp, borderColor, shape)
            .drawWithCache {
                val glow1 = Brush.radialGradient(
                    colors = listOf(
                        (if (isSavedSection) FlussoColors.SavedAmber else PodcastColors.Primary).copy(alpha = 0.30f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.15f, 0f),
                    radius = size.width * 0.85f
                )
                val glow2 = Brush.radialGradient(
                    colors = listOf(
                        (if (isSavedSection) FlussoColors.SavedAmberWarm else PodcastColors.Teal).copy(alpha = 0.20f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.9f, size.height * 0.1f),
                    radius = size.width * 0.65f
                )
                onDrawBehind {
                    if (isExpanded) {
                        drawRect(brush = glow1)
                        drawRect(brush = glow2)
                    }
                }
            }
            .drawWithContent {
                drawContent()

                val progress = if (isExpanded) 0f else holdProgress.value
                if (progress > 0f) {
                    val cornerPx = 24.dp.toPx()
                    val strokePx = 3.5.dp.toPx()
                    val halfStroke = strokePx / 2f
                    val progressCorner = (cornerPx - halfStroke).coerceAtLeast(0f)
                    borderPath.reset()
                    borderPath.addRoundRect(
                        RoundRect(
                            rect = Rect(
                                left = halfStroke,
                                top = halfStroke,
                                right = size.width - halfStroke,
                                bottom = size.height - halfStroke
                            ),
                            cornerRadius = CornerRadius(progressCorner, progressCorner)
                        )
                    )
                    pathMeasure.setPath(borderPath, false)
                    segmentPath.reset()
                    pathMeasure.getSegment(
                        startDistance = 0f,
                        stopDistance = pathMeasure.length * progress.coerceIn(0f, 1f),
                        destination = segmentPath,
                        startWithMoveTo = true
                    )
                    drawPath(
                        path = segmentPath,
                        color = PodcastColors.FavoriteGold.copy(alpha = 0.35f),
                        style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawPath(
                        path = segmentPath,
                        color = PodcastColors.FavoriteGold,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }
            .then(
                if (!isExpanded) {
                    Modifier.pointerInput(episode.id) {
                        coroutineScope {
                            detectTapGestures(
                                onPress = {
                                    longPressHandled = false
                                    val holdJob = launch {
                                        delay(70L)
                                        holdProgress.snapTo(0f)
                                        holdProgress.animateTo(
                                            targetValue = 1f,
                                            animationSpec = tween(durationMillis = 1580, easing = LinearEasing)
                                        )
                                        longPressHandled = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        currentOnToggleFavorite()
                                    }
                                    tryAwaitRelease()
                                    holdJob.cancel()
                                    launch {
                                        holdProgress.animateTo(
                                            targetValue = 0f,
                                            animationSpec = tween(durationMillis = 180)
                                        )
                                    }
                                },
                                onTap = {
                                    if (!longPressHandled) {
                                        currentOnClick()
                                    }
                                }
                            )
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (!isExpanded) Modifier.height(72.dp) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                if (safeArt != null) {
                    Box(
                        modifier = Modifier
                            .size(if (isExpanded) 80.dp else 72.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.5f))
                            .border(1.dp, accentColor.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                            .then(
                                if (isExpanded) {
                                    Modifier.clickable { onImageClick(safeArt) }
                                } else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = artRequest,
                            contentDescription = episode.title,
                            contentScale = ContentScale.Crop,
                            onError = {
                                if (isUsingShowFallback) podcastImageFailed = true
                                else episodeImageFailed = true
                            },
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .then(if (!isExpanded) Modifier.height(72.dp) else Modifier),
                    verticalArrangement = if (!isExpanded) Arrangement.SpaceBetween else Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (isExpanded) {
                                        Modifier
                                            .clip(CircleShape)
                                            .background(accentPrimary.copy(alpha = 0.20f))
                                            .border(1.dp, accentColor.copy(alpha = 0.45f), CircleShape)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    } else Modifier
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = episode.podcastTitle.uppercase(Locale.ROOT),
                                color = accentSoft,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.basicMarquee()
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (episode.isFavorite) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = "Preferito",
                                        tint = PodcastColors.FavoriteGold,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier.widthIn(min = 44.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                if (durationLabel.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(accentPrimary.copy(alpha = 0.16f))
                                            .border(0.5.dp, accentColor.copy(alpha = 0.25f), CircleShape)
                                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Schedule,
                                            contentDescription = null,
                                            tint = accentSoft,
                                            modifier = Modifier.size(9.dp)
                                        )
                                        Text(
                                            text = durationLabel,
                                            color = accentSoft,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier.widthIn(min = 66.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Text(
                                    text = dateLabel,
                                    color = FlussoColors.TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (!isExpanded) Modifier.weight(1f) else Modifier),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = episode.title,
                            color = if (isExpanded) Color.White else FlussoColors.TextPrimary,
                            fontSize = if (isExpanded) 18.sp else 13.5.sp,
                            fontWeight = if (isExpanded) FontWeight.Black else FontWeight.SemiBold,
                            lineHeight = if (isExpanded) 23.sp else 17.5.sp,
                            maxLines = if (isExpanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (isExpanded) {
                                        Modifier.clickable(onClick = onCollapse)
                                    } else Modifier
                                )
                        )

                        if (!episode.audioUrl.isNullOrBlank()) {
                            val isPlayingNow = isCurrent && currentPlayback?.isPlaying == true
                            val isBufferingNow = isCurrent && currentPlayback?.isBuffering == true
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isPlayingNow) accentColor
                                        else accentPrimary.copy(alpha = 0.20f)
                                    )
                                    .border(
                                        1.dp,
                                        if (isPlayingNow) accentSoft else accentColor.copy(alpha = 0.45f),
                                        CircleShape
                                    )
                                    .clickable(onClick = onTogglePlay),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isBufferingNow) {
                                    CircularProgressIndicator(
                                        color = if (isPlayingNow) accentOnSolid else accentSoft,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlayingNow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlayingNow) "Metti in pausa" else "Riproduci episodio",
                                        tint = if (isPlayingNow) accentOnSolid else accentSoft,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.size(32.dp))
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(tween(340, easing = PodcastExpandEasing)) + fadeIn(tween(260)),
                exit = if (instantCollapse) ExitTransition.None else (shrinkVertically(tween(260, easing = PodcastExpandEasing)) + fadeOut(tween(180)))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(accentColor.copy(alpha = 0.20f))
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (episode.isFavorite) PodcastColors.FavoriteGold.copy(alpha = 0.18f)
                                    else Color.White.copy(alpha = 0.06f)
                                )
                                .border(
                                    1.dp,
                                    if (episode.isFavorite) PodcastColors.FavoriteGold.copy(alpha = 0.5f)
                                    else Color.White.copy(alpha = 0.16f),
                                    CircleShape
                                )
                                .clickable(onClick = onToggleFavorite)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (episode.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                contentDescription = null,
                                tint = if (episode.isFavorite) PodcastColors.FavoriteGold else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (episode.isFavorite) "Nei preferiti" else "Salva",
                                color = if (episode.isFavorite) PodcastColors.FavoriteGold else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (onOpenPodcast != null) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(accentPrimary.copy(alpha = 0.16f))
                                    .border(1.dp, accentColor.copy(alpha = 0.35f), CircleShape)
                                    .clickable(onClick = onOpenPodcast)
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Headphones,
                                    contentDescription = null,
                                    tint = accentSoft,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Apri podcast",
                                    color = accentSoft,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (playback != null) {
                        PodcastPlayerPanel(
                            episode = episode,
                            playback = playback,
                            isLoadingChapters = isLoadingChapters,
                            onEnsureChapters = onEnsureChapters,
                            onTogglePlay = onTogglePlay,
                            onSeek = onSeek,
                            onSkip = onSkip,
                            onJumpToChapter = onJumpToChapter,
                            onCycleRate = onCycleRate,
                            playbackFlow = playbackFlow,
                            isSavedSection = isSavedSection
                        )
                    }

                    val resolvedChapters = remember(episode.chaptersJson, episode.showNotesHtml, episode.description, episode.durationSec) {
                        val stored = PodcastChaptersService.deserialize(episode.chaptersJson)
                        if (stored.isNotEmpty()) stored
                        else PodcastChaptersService.parseChaptersFromShowNotes(
                            episode.showNotesHtml ?: episode.description,
                            episode.durationSec
                        )
                    }
                    val cleanedNotesSource = remember(episode.showNotesHtml, episode.description, resolvedChapters) {
                        val raw = episode.showNotesHtml ?: episode.description
                        if (resolvedChapters.isNotEmpty()) {
                            PodcastChaptersService.stripChapterLinesFromShowNotes(raw, resolvedChapters)
                        } else raw
                    }
                    val notesAnnotated = remember(cleanedNotesSource, accentSoft) {
                        buildShowNotesAnnotated(cleanedNotesSource, accentSoft)
                    }
                    if (notesAnnotated.isNotEmpty()) {
                        @Suppress("DEPRECATION")
                        ClickableText(
                            text = notesAnnotated,
                            style = TextStyle(
                                color = Color(0xFFE5E7EB),
                                fontSize = 14.sp,
                                lineHeight = 21.sp
                            ),
                            onClick = { offset ->
                                notesAnnotated.getStringAnnotations("URL", offset, offset)
                                    .firstOrNull()?.let { ann ->
                                        BrowserHelper.openInAppBrowser(context, ann.item)
                                    }
                            }
                        )
                    } else if (resolvedChapters.isEmpty()) {
                        Text(
                            text = "Nessuna nota disponibile per questo episodio.",
                            color = FlussoColors.TextMuted,
                            fontSize = 12.sp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "CHIUDI EPISODIO",
                            color = accentSoft,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(accentPrimary.copy(alpha = 0.16f))
                                .border(1.dp, accentColor.copy(alpha = 0.35f), CircleShape)
                                .clickable(onClick = onCollapse)
                                .padding(horizontal = 16.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        if (progressPct > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.5f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progressPct)
                        .background(accentColor)
                )
            }
        }
    }

        if (!isExpanded && currentPlayback?.activeEpisodeId == episode.id) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.94f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = accentOnSolid,
                    modifier = Modifier.size(10.dp)
                )
                Text(
                    text = if (currentPlayback.isPlaying) "IN PLAY" else "IN PAUSA",
                    color = accentOnSolid,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                )
            }
        }

        if (!isExpanded && !episode.isRead) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp)
                    .clip(CircleShape)
                    .background(accentDeep.copy(alpha = 0.92f))
                    .border(1.dp, accentColor, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accentSoft)
                )
                Text(
                    text = "NEW",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.4.sp
                )
            }
        }
    }
}

private fun formatEpisodeDate(ts: Long): String {
    val cal = Calendar.getInstance()
    val now = Calendar.getInstance()
    cal.timeInMillis = ts
    val sameDay = cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
        cal.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm" else "dd MMM yyyy"
    return SimpleDateFormat(pattern, Locale.ITALIAN).format(Date(ts))
}

private fun buildShowNotesAnnotated(raw: String, linkColor: Color): AnnotatedString {
    if (raw.isBlank()) return AnnotatedString("")
    return runCatching {
        val spanned = Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT)
        val text = spanned.toString().trim()
        val spans = spanned.getSpans(0, spanned.length, URLSpan::class.java)
        buildAnnotatedString {
            append(text)
            for (span in spans) {
                val start = spanned.getSpanStart(span).coerceIn(0, text.length)
                val end = spanned.getSpanEnd(span).coerceIn(start, text.length)
                if (end > start && span.url.startsWith("http", true)) {
                    addStyle(
                        SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                        start,
                        end
                    )
                    addStringAnnotation("URL", span.url, start, end)
                }
            }
        }
    }.getOrElse {
        AnnotatedString(raw.replace(Regex("<[^>]+>"), " ").trim())
    }
}
