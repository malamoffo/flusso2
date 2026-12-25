package com.flusso.app.features.podcasts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flusso.app.features.podcasts.data.PodcastChaptersService
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.ui.theme.FlussoColors
import kotlinx.coroutines.flow.StateFlow

@Composable
fun PodcastPlayerPanel(
    episode: PodcastEpisodeEntity,
    playback: PodcastPlaybackState,
    isLoadingChapters: Boolean,
    onEnsureChapters: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Int) -> Unit,
    onSkip: (Int) -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onCycleRate: () -> Unit,
    modifier: Modifier = Modifier,
    playbackFlow: StateFlow<PodcastPlaybackState>? = null,
    isSavedSection: Boolean = false
) {
    val panelBg = if (isSavedSection) Color(0xFF1B1407).copy(alpha = 0.90f) else Color(0xFF061D13).copy(alpha = 0.90f)
    val noAudioBg = if (isSavedSection) Color(0xFF20170A).copy(alpha = 0.65f) else PodcastColors.Bg.copy(alpha = 0.65f)
    val accentPrimary = if (isSavedSection) FlussoColors.SavedAmber else PodcastColors.Primary
    val accentLight = if (isSavedSection) FlussoColors.SavedAmberWarm else PodcastColors.Light
    val accentSoft = if (isSavedSection) Color(0xFFFDE68A) else PodcastColors.Soft
    val accentEnd = if (isSavedSection) Color(0xFFFACC15) else PodcastColors.Teal
    val accentOnSolid = if (isSavedSection) Color(0xFF1B1204) else Color(0xFF051A11)

    LaunchedEffect(episode.id, episode.chaptersUrl) {
        onEnsureChapters()
    }

    val hasAudio = !episode.audioUrl.isNullOrBlank()
    if (!hasAudio) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(noAudioBg)
                .border(1.dp, accentLight.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = null,
                tint = accentLight.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Nessun flusso audio allegato a questo episodio.",
                color = accentSoft.copy(alpha = 0.8f),
                fontSize = 12.sp
            )
        }
        return
    }

    val isCurrentCoarse = playback.activeEpisodeId == episode.id
    val livePlayback by if (playbackFlow != null && isCurrentCoarse) {
        playbackFlow.collectAsState()
    } else {
        rememberUpdatedState(playback)
    }
    val isCurrent = livePlayback.activeEpisodeId == episode.id
    val effectiveDuration = (if (isCurrent && livePlayback.durationSec > 0) livePlayback.durationSec else episode.durationSec ?: 0).coerceAtLeast(0)
    val livePos = (if (isCurrent) livePlayback.currentPositionSec else episode.playbackPositionSec).coerceAtLeast(0)

    var isDragging by remember(episode.id) { mutableStateOf(false) }
    var dragValue by remember(episode.id) { mutableFloatStateOf(livePos.toFloat()) }
    val displayPosSec = (if (isDragging) dragValue.toInt() else livePos)
        .let { if (effectiveDuration > 0) it.coerceIn(0, effectiveDuration) else it }
    val remainingSec = if (effectiveDuration > 0) (effectiveDuration - displayPosSec).coerceAtLeast(0) else 0

    val chapters = remember(episode.chaptersJson, episode.showNotesHtml, episode.description, episode.durationSec) {
        val stored = PodcastChaptersService.deserialize(episode.chaptersJson)
        if (stored.isNotEmpty()) stored
        else PodcastChaptersService.parseChaptersFromShowNotes(
            episode.showNotesHtml ?: episode.description,
            episode.durationSec
        )
    }

    val activeChapterIdx = remember(chapters, displayPosSec) {
        var idx = -1
        for (i in chapters.indices) {
            if (displayPosSec >= chapters[i].startTimeSec) idx = i else break
        }
        idx
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(panelBg)
            .border(1.dp, accentLight.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (activeChapterIdx >= 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    contentDescription = null,
                    tint = accentLight,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = chapters[activeChapterIdx].title,
                    color = accentSoft,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Slider(
                value = if (effectiveDuration > 0) displayPosSec.toFloat() else 0f,
                onValueChange = {
                    isDragging = true
                    dragValue = it
                },
                onValueChangeFinished = {
                    val target = dragValue.toInt()
                    isDragging = false
                    onSeek(target)
                },
                valueRange = 0f..(if (effectiveDuration > 0) effectiveDuration.toFloat() else 1f),
                enabled = effectiveDuration > 0,
                colors = SliderDefaults.colors(
                    thumbColor = accentSoft,
                    activeTrackColor = accentPrimary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = PodcastChaptersService.formatTimecode(displayPosSec),
                    color = accentSoft.copy(alpha = 0.9f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = if (effectiveDuration > 0) {
                        "-${PodcastChaptersService.formatTimecode(remainingSec)}"
                    } else "--:--",
                    color = accentSoft.copy(alpha = 0.9f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(accentPrimary.copy(alpha = 0.14f))
                        .border(1.dp, accentLight.copy(alpha = 0.30f), CircleShape)
                        .clickable { onSkip(-15) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = "Indietro di 15 secondi",
                        tint = accentSoft,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "15",
                        color = accentSoft,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(accentLight, accentEnd)
                            )
                        )
                        .clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isCurrent && livePlayback.isBuffering -> {
                            CircularProgressIndicator(
                                color = accentOnSolid,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        isCurrent && livePlayback.isPlaying -> {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = "Pausa",
                                tint = accentOnSolid,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Riproduci",
                                tint = accentOnSolid,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(accentPrimary.copy(alpha = 0.14f))
                        .border(1.dp, accentLight.copy(alpha = 0.30f), CircleShape)
                        .clickable { onSkip(15) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Avanti di 15 secondi",
                        tint = accentSoft,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "15",
                        color = accentSoft,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            val rateLabel = if (livePlayback.playbackRate % 1f == 0f) {
                "${livePlayback.playbackRate.toInt()}x"
            } else {
                "${livePlayback.playbackRate}x"
            }
            Text(
                text = rateLabel,
                color = accentSoft,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .clip(CircleShape)
                    .background(accentPrimary.copy(alpha = 0.12f))
                    .border(1.dp, accentLight.copy(alpha = 0.30f), CircleShape)
                    .clickable(onClick = onCycleRate)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            )
        }

        if (isCurrent && !livePlayback.error.isNullOrBlank()) {
            Text(
                text = livePlayback.error.orEmpty(),
                color = Color(0xFFFCA5A5),
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF7F1D1D).copy(alpha = 0.35f))
                    .border(1.dp, Color(0xFFF87171).copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        if (isLoadingChapters || chapters.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(accentLight.copy(alpha = 0.2f))
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    contentDescription = null,
                    tint = accentLight,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (chapters.isNotEmpty()) "CAPITOLI (${chapters.size})" else "CAPITOLI",
                    color = accentSoft,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                if (isLoadingChapters) {
                    Spacer(modifier = Modifier.width(4.dp))
                    CircularProgressIndicator(
                        color = accentLight,
                        strokeWidth = 1.5.dp,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            if (chapters.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 210.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    chapters.forEachIndexed { idx, ch ->
                        val isActive = idx == activeChapterIdx
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isActive) accentPrimary.copy(alpha = 0.24f)
                                    else Color.White.copy(alpha = 0.04f)
                                )
                                .border(
                                    1.dp,
                                    if (isActive) accentLight.copy(alpha = 0.55f)
                                    else Color.White.copy(alpha = 0.08f),
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { onJumpToChapter(ch.startTimeSec) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = PodcastChaptersService.formatTimecode(ch.startTimeSec),
                                color = accentSoft,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = ch.title,
                                color = if (isActive) Color.White else FlussoColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}
