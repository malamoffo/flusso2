package com.flusso.app.features.podcasts.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.ui.theme.FlussoColors
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastsSection(
    uiState: PodcastsUiState,
    listState: LazyListState,
    topContentPadding: Dp,
    onRefresh: () -> Unit,
    onEpisodeClick: (PodcastEpisodeEntity) -> Unit,
    onCollapseEpisode: () -> Unit,
    onToggleFavorite: (PodcastEpisodeEntity) -> Unit,
    onImageClick: (String) -> Unit,
    onOpenAddDialog: () -> Unit,
    onEnsureChapters: (PodcastEpisodeEntity) -> Unit = {},
    onTogglePlay: (PodcastEpisodeEntity) -> Unit = {},
    onSeek: (PodcastEpisodeEntity, Int) -> Unit = { _, _ -> },
    onSkip: (PodcastEpisodeEntity, Int) -> Unit = { _, _ -> },
    onJumpToChapter: (PodcastEpisodeEntity, Int) -> Unit = { _, _ -> },
    onCycleRate: () -> Unit = {},
    onOpenPodcast: ((String) -> Unit)? = null,
    hasMiniPlayer: Boolean = false,
    autoCollapsedEpisodeId: String? = null,
    itemScrollModifier: (Any) -> Modifier = { Modifier },
    playbackFlow: StateFlow<PodcastPlaybackState>? = null
) {
    val pullState = rememberPullToRefreshState()
    val podcastArtworkMap = remember(uiState.podcasts) {
        uiState.podcasts.associate { it.id to it.artworkUrl }
    }
    PullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = onRefresh,
        state = pullState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = uiState.isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topContentPadding)
            )
        },
        modifier = Modifier.fillMaxSize()
    ) {
        if (uiState.visibleEpisodes.isEmpty()) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item(key = "podcasts_empty_state") {
                    Column(
                        modifier = Modifier
                            .fillParentMaxSize()
                            .padding(horizontal = 28.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = PodcastColors.Primary.copy(alpha = 0.45f),
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = when {
                                uiState.podcasts.isEmpty() -> "Nessun podcast"
                                uiState.unreadOnly -> "Nessun nuovo episodio"
                                else -> "Nessun episodio letto"
                            },
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = when {
                                uiState.podcasts.isEmpty() -> "Cerca su Apple Podcasts o Spreaker per seguire i tuoi podcast preferiti."
                                !uiState.refreshError.isNullOrBlank() -> uiState.refreshError
                                else -> "Tocca Podcast nella barra in basso per passare tra New e Read."
                            },
                            color = FlussoColors.TextMuted,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 20.sp
                        )
                        if (uiState.podcasts.isEmpty()) {
                            Spacer(modifier = Modifier.height(18.dp))
                            Button(
                                onClick = onOpenAddDialog,
                                colors = ButtonDefaults.buttonColors(containerColor = PodcastColors.Deep),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Aggiungi podcast", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = 6.dp,
                    top = topContentPadding,
                    end = 6.dp,
                    bottom = if (hasMiniPlayer) 188.dp else 104.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(uiState.visibleEpisodes, key = { it.id }, contentType = { "podcast_episode" }) { ep ->
                    val isExpanded = uiState.selectedEpisodeId == ep.id
                    Box(modifier = if (isExpanded) Modifier else itemScrollModifier(ep.id)) {
                        PodcastEpisodeCard(
                            episode = ep,
                            isSavedSection = false,
                            isExpanded = isExpanded,
                            instantCollapse = (uiState.selectedEpisodeId != null && uiState.selectedEpisodeId != ep.id) || autoCollapsedEpisodeId == ep.id,
                            onClick = { onEpisodeClick(ep) },
                            onCollapse = onCollapseEpisode,
                            onToggleFavorite = { onToggleFavorite(ep) },
                            onImageClick = onImageClick,
                            playback = uiState.playback,
                            isLoadingChapters = uiState.loadingChaptersId == ep.id,
                            onEnsureChapters = { onEnsureChapters(ep) },
                            onTogglePlay = { onTogglePlay(ep) },
                            onSeek = { sec -> onSeek(ep, sec) },
                            onSkip = { delta -> onSkip(ep, delta) },
                            onJumpToChapter = { sec -> onJumpToChapter(ep, sec) },
                            onCycleRate = onCycleRate,
                            onOpenPodcast = onOpenPodcast?.let { cb -> { cb(ep.podcastId) } },
                            playbackFlow = playbackFlow,
                            podcastArtworkUrl = podcastArtworkMap[ep.podcastId]
                        )
                    }
                }
            }
        }
    }
}
