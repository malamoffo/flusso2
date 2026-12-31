package com.flusso.app.ui.screens

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.ui.components.FlussoAmbientBackground
import com.flusso.app.ui.components.FlussoBottomBar
import com.flusso.app.ui.components.FlussoFloatingActions
import com.flusso.app.ui.components.FlussoHeader
import com.flusso.app.ui.components.ImageViewerOverlay
import com.flusso.app.ui.components.MarkAllReadDialog
import com.flusso.app.ui.components.RedditPostCard
import com.flusso.app.ui.components.RssArticleCard
import com.flusso.app.ui.components.SectionGlowOverlay
import com.flusso.app.ui.model.EvidenzaFilter
import com.flusso.app.ui.model.FlussoSection
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.ui.viewmodel.FlussoViewModel
import androidx.compose.ui.unit.IntOffset
import com.flusso.app.data.repository.RedditComment
import com.flusso.app.util.ImagePreloader
// [PODCASTS-MODULE:BEGIN]
import com.flusso.app.features.podcasts.ui.PodcastColors
import com.flusso.app.features.podcasts.ui.PodcastDetailDialogHost
import com.flusso.app.features.podcasts.ui.PodcastEpisodeCard
import com.flusso.app.features.podcasts.ui.PodcastMiniPlayer
import com.flusso.app.features.podcasts.ui.PodcastSearchDialog
import com.flusso.app.features.podcasts.ui.PodcastViewModel
import com.flusso.app.features.podcasts.ui.PodcastsExportOptionTile
import com.flusso.app.features.podcasts.ui.PodcastsImportOptionTile
import com.flusso.app.features.podcasts.ui.PodcastsSection
import com.flusso.app.features.podcasts.ui.PodcastsSettingsAccordion
// [PODCASTS-MODULE:END]
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShellScreen(
    viewModel: FlussoViewModel = viewModel(),
    // [PODCASTS-MODULE:BEGIN]
    podcastViewModel: PodcastViewModel = viewModel(),
    // [PODCASTS-MODULE:END]
    onExitApp: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val liveSearchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    // [PODCASTS-MODULE:BEGIN]
    val podcastUiState by podcastViewModel.uiState.collectAsStateWithLifecycle()
    // [PODCASTS-MODULE:END]
    val pagerState = rememberPagerState(
        initialPage = FlussoSection.INBOX.index,
        pageCount = { FlussoSection.entries.size }
    )
    val scope = rememberCoroutineScope()

    val savedListState = rememberLazyListState()
    val inboxListState = rememberLazyListState()
    // [PODCASTS-MODULE:BEGIN]
    val podcastsListState = rememberLazyListState()
    // [PODCASTS-MODULE:END]
    val redditListState = rememberLazyListState()

    val activeListState = when (uiState.activeSection) {
        FlussoSection.SAVED -> savedListState
        FlussoSection.INBOX -> inboxListState
        // [PODCASTS-MODULE:BEGIN]
        FlussoSection.PODCASTS -> podcastsListState
        // [PODCASTS-MODULE:END]
        FlussoSection.REDDIT -> redditListState
    }

    val headerScrolled by remember(activeListState) {
        derivedStateOf {
            activeListState.firstVisibleItemIndex > 0 || activeListState.firstVisibleItemScrollOffset > 20
        }
    }

    var bottomBarVisible by remember { mutableStateOf(true) }
    var lastFirstVisibleItemIndex by remember { mutableStateOf(0) }
    var lastFirstVisibleItemScrollOffset by remember { mutableStateOf(0) }
    // [PODCASTS-MODULE:BEGIN]
    var skipNextPodcastReset by remember { mutableStateOf(false) }
    var pendingPodcastExpandScrollId by remember { mutableStateOf<String?>(null) }
    // [PODCASTS-MODULE:END]

    LaunchedEffect(activeListState, activeListState.firstVisibleItemIndex, activeListState.firstVisibleItemScrollOffset) {
        val currIdx = activeListState.firstVisibleItemIndex
        val currOffset = activeListState.firstVisibleItemScrollOffset
        val delta = (currIdx - lastFirstVisibleItemIndex) * 1000 + (currOffset - lastFirstVisibleItemScrollOffset)
        if (abs(delta) > 12) {
            if (delta > 0 && (currIdx > 0 || currOffset > 48)) {
                bottomBarVisible = false
            } else if (delta < 0 || (currIdx == 0 && currOffset <= 20)) {
                bottomBarVisible = true
            }
            lastFirstVisibleItemIndex = currIdx
            lastFirstVisibleItemScrollOffset = currOffset
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        viewModel.onSectionSelectedFromPager(FlussoSection.fromIndex(pagerState.currentPage))
    }

    // Always start at the top and restore the floating bottom bar when opening a section or switching Unread/All
    var hasInitializedSection by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.activeSection, uiState.isSettingsOpen, uiState.inboxUnreadOnly) {
        if (!uiState.isSettingsOpen) {
            bottomBarVisible = true
            lastFirstVisibleItemIndex = 0
            lastFirstVisibleItemScrollOffset = 0
            if (!hasInitializedSection) {
                hasInitializedSection = true
                return@LaunchedEffect
            }
            // [PODCASTS-MODULE:BEGIN]
            if (pendingPodcastExpandScrollId != null) {
                return@LaunchedEffect
            }
            if (skipNextPodcastReset && (uiState.activeSection == FlussoSection.PODCASTS || uiState.activeSection == FlussoSection.SAVED)) {
                skipNextPodcastReset = false
                return@LaunchedEffect
            }
            podcastViewModel.closeEpisode()
            // [PODCASTS-MODULE:END]
            when (uiState.activeSection) {
                FlussoSection.SAVED -> savedListState.scrollToItem(0)
                FlussoSection.INBOX -> inboxListState.scrollToItem(0)
                // [PODCASTS-MODULE:BEGIN]
                FlussoSection.PODCASTS -> podcastsListState.scrollToItem(0)
                // [PODCASTS-MODULE:END]
                FlussoSection.REDDIT -> redditListState.scrollToItem(0)
            }
        }
    }

    var lastExpandedArticleId by remember { mutableStateOf<String?>(null) }
    var skipArticleRestoreScroll by remember { mutableStateOf(false) }
    var autoCollapsedArticleId by remember { mutableStateOf<String?>(null) }
    var pendingNextArticleIdAfterClose by remember { mutableStateOf<String?>(null) }
    var articleExpandedAtMs by remember { mutableStateOf(0L) }
    LaunchedEffect(uiState.selectedArticle?.id) {
        val currentId = uiState.selectedArticle?.id
        val state = when (uiState.activeSection) {
            FlussoSection.SAVED -> savedListState
            else -> inboxListState
        }
        val articles = when (uiState.activeSection) {
            FlussoSection.SAVED -> uiState.savedArticles
            FlussoSection.INBOX -> uiState.inboxArticles
            else -> emptyList()
        }

        if (currentId != null) {
            val wasSwitching = lastExpandedArticleId != null && lastExpandedArticleId != currentId
            lastExpandedArticleId = currentId
            articleExpandedAtMs = System.currentTimeMillis()
            bottomBarVisible = true
            val idx = articles.indexOfFirst { it.id == currentId }
            if (idx >= 0) {
                delay(if (wasSwitching) 36L else 60L)
                state.animateScrollToItem(idx, 0)
                if (wasSwitching) {
                    delay(140L)
                    if (state.firstVisibleItemIndex != idx || state.firstVisibleItemScrollOffset != 0) {
                        state.animateScrollToItem(idx, 0)
                    }
                }
            }
        } else if (lastExpandedArticleId != null) {
            val prevId = lastExpandedArticleId
            val nextId = pendingNextArticleIdAfterClose
            lastExpandedArticleId = null
            pendingNextArticleIdAfterClose = null
            if (skipArticleRestoreScroll) {
                skipArticleRestoreScroll = false
            } else {
                bottomBarVisible = true
                autoCollapsedArticleId = prevId
                delay(32L)
                val targetIdx = nextId
                    ?.let { id -> articles.indexOfFirst { it.id == id } }
                    ?.takeIf { it >= 0 }
                    ?: articles.indexOfFirst { it.id == prevId }
                        .takeIf { it >= 0 }
                        ?.let { (it + 1).coerceAtMost(articles.lastIndex) }
                    ?: -1
                if (targetIdx >= 0) {
                    state.animateScrollToItem(targetIdx, 0)
                    delay(160L)
                    if (state.firstVisibleItemIndex != targetIdx || state.firstVisibleItemScrollOffset != 0) {
                        state.scrollToItem(targetIdx, 0)
                    }
                }
                autoCollapsedArticleId = null
            }
        }
    }

    var lastSelectedRedditPostId by remember { mutableStateOf<String?>(null) }
    var skipRedditRestoreScroll by remember { mutableStateOf(false) }
    var autoCollapsedRedditId by remember { mutableStateOf<String?>(null) }
    var redditExpandedAtMs by remember { mutableStateOf(0L) }
    LaunchedEffect(uiState.selectedRedditPost?.id) {
        val currentId = uiState.selectedRedditPost?.id
        if (currentId != null) {
            val wasSwitching = lastSelectedRedditPostId != null && lastSelectedRedditPostId != currentId
            lastSelectedRedditPostId = currentId
            redditExpandedAtMs = System.currentTimeMillis()
            bottomBarVisible = true
            val idx = uiState.redditPosts.indexOfFirst { it.id == currentId }
            if (idx >= 0) {
                delay(if (wasSwitching) 36L else 60L)
                redditListState.animateScrollToItem(idx, 0)
                if (wasSwitching) {
                    delay(140L)
                    if (redditListState.firstVisibleItemIndex != idx || redditListState.firstVisibleItemScrollOffset != 0) {
                        redditListState.animateScrollToItem(idx, 0)
                    }
                }
            }
        } else if (lastSelectedRedditPostId != null) {
            val prevId = lastSelectedRedditPostId
            lastSelectedRedditPostId = null
            if (skipRedditRestoreScroll) {
                skipRedditRestoreScroll = false
            } else {
                bottomBarVisible = true
                val idx = uiState.redditPosts.indexOfFirst { it.id == prevId }
                if (idx >= 0) {
                    redditListState.scrollToItem(idx, 0)
                }
            }
        }
    }

    // [PODCASTS-MODULE:BEGIN]
    LaunchedEffect(liveSearchQuery) {
        podcastViewModel.setSearchQuery(liveSearchQuery)
    }

    var lastExpandedPodcastEpId by remember { mutableStateOf<String?>(null) }
    var skipPodcastRestoreScroll by remember { mutableStateOf(false) }
    var autoCollapsedPodcastEpId by remember { mutableStateOf<String?>(null) }
    var openedPodcastInfoId by remember { mutableStateOf<String?>(null) }
    var podcastExpandedAtMs by remember { mutableStateOf(0L) }
    LaunchedEffect(
        pendingPodcastExpandScrollId,
        podcastUiState.selectedEpisodeId,
        uiState.activeSection,
        podcastUiState.visibleEpisodes.size,
        podcastUiState.savedEpisodes.size
    ) {
        val pendingId = pendingPodcastExpandScrollId
        if (pendingId != null && uiState.activeSection == FlussoSection.PODCASTS) {
            val idx = podcastUiState.visibleEpisodes.indexOfFirst { it.id == pendingId }
            if (idx >= 0) {
                pendingPodcastExpandScrollId = null
                skipNextPodcastReset = false
                lastExpandedPodcastEpId = pendingId
                podcastExpandedAtMs = System.currentTimeMillis()
                bottomBarVisible = true
                delay(80L)
                podcastsListState.animateScrollToItem(idx, 0)
                return@LaunchedEffect
            }
        }
        if (pendingId != null && uiState.activeSection == FlussoSection.SAVED) {
            val savedIdx = podcastUiState.savedEpisodes.indexOfFirst { it.id == pendingId }
            if (savedIdx >= 0) {
                pendingPodcastExpandScrollId = null
                skipNextPodcastReset = false
                lastExpandedPodcastEpId = pendingId
                podcastExpandedAtMs = System.currentTimeMillis()
                bottomBarVisible = true
                delay(80L)
                savedListState.animateScrollToItem(uiState.savedArticles.size + savedIdx, 0)
                return@LaunchedEffect
            }
        }
        val currentId = podcastUiState.selectedEpisodeId
        if (currentId != null) {
            val wasSwitching = lastExpandedPodcastEpId != null && lastExpandedPodcastEpId != currentId
            lastExpandedPodcastEpId = currentId
            podcastExpandedAtMs = System.currentTimeMillis()
            bottomBarVisible = true
            val idx = podcastUiState.visibleEpisodes.indexOfFirst { it.id == currentId }
            if (idx >= 0 && uiState.activeSection == FlussoSection.PODCASTS) {
                delay(if (wasSwitching) 36L else 60L)
                podcastsListState.animateScrollToItem(idx, 0)
            }
        } else if (lastExpandedPodcastEpId != null) {
            val prevId = lastExpandedPodcastEpId
            lastExpandedPodcastEpId = null
            if (skipPodcastRestoreScroll) {
                skipPodcastRestoreScroll = false
            } else {
                bottomBarVisible = true
                val idx = podcastUiState.visibleEpisodes.indexOfFirst { it.id == prevId }
                if (idx >= 0 && uiState.activeSection == FlussoSection.PODCASTS) {
                    podcastsListState.scrollToItem(idx, 0)
                }
            }
        }
    }

    // Transparent scroll-anchored auto-collapse for expanded podcast episode past top edge
    LaunchedEffect(podcastUiState.selectedEpisodeId, uiState.activeSection) {
        val openId = podcastUiState.selectedEpisodeId ?: return@LaunchedEffect
        val listState = when (uiState.activeSection) {
            FlussoSection.SAVED -> savedListState
            FlussoSection.PODCASTS -> podcastsListState
            else -> return@LaunchedEffect
        }
        val openKey: Any = if (uiState.activeSection == FlussoSection.SAVED) "saved_pod_$openId" else openId
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.firstVisibleItemIndex,
                listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == openKey }
            )
        }.collect { (scrolling, firstIdx, itemInfo) ->
            if (!scrolling || System.currentTimeMillis() - podcastExpandedAtMs < 600L) return@collect
            val layout = listState.layoutInfo
            val passedTop = when {
                itemInfo != null -> itemInfo.offset + itemInfo.size <= layout.viewportStartOffset
                else -> {
                    val targetIdx = if (uiState.activeSection == FlussoSection.SAVED) {
                        val podIdx = podcastUiState.savedEpisodes.indexOfFirst { it.id == openId }
                        if (podIdx >= 0) uiState.savedArticles.size + podIdx else -1
                    } else {
                        podcastUiState.visibleEpisodes.indexOfFirst { it.id == openId }
                    }
                    targetIdx >= 0 && targetIdx < firstIdx
                }
            }
            if (passedTop) {
                val anchor = layout.visibleItemsInfo.firstOrNull { it.key != openKey }
                val anchorIdx = anchor?.index
                val anchorOffset = anchor?.let { (layout.viewportStartOffset - it.offset).coerceAtLeast(0) } ?: 0
                autoCollapsedPodcastEpId = openId
                skipPodcastRestoreScroll = true
                podcastViewModel.closeEpisode()
                if (anchorIdx != null && anchorIdx >= 0) {
                    withFrameNanos { }
                    listState.scrollToItem(anchorIdx, anchorOffset)
                }
                withFrameNanos { }
                autoCollapsedPodcastEpId = null
            }
        }
    }
    // [PODCASTS-MODULE:END]

    // Transparent scroll-anchored auto-collapse for expanded article past top edge (Inbox & Saved)
    LaunchedEffect(uiState.selectedArticle?.id, uiState.activeSection) {
        val openId = uiState.selectedArticle?.id ?: return@LaunchedEffect
        val listState = when (uiState.activeSection) {
            FlussoSection.SAVED -> savedListState
            FlussoSection.INBOX -> inboxListState
            else -> return@LaunchedEffect
        }
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.firstVisibleItemIndex,
                listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == openId }
            )
        }.collect { (scrolling, firstIdx, itemInfo) ->
            if (!scrolling || System.currentTimeMillis() - articleExpandedAtMs < 600L) return@collect
            val layout = listState.layoutInfo
            val passedTop = when {
                itemInfo != null -> itemInfo.offset + itemInfo.size <= layout.viewportStartOffset
                else -> {
                    val list = if (uiState.activeSection == FlussoSection.SAVED) uiState.savedArticles else uiState.inboxArticles
                    val targetIdx = list.indexOfFirst { it.id == openId }
                    targetIdx >= 0 && targetIdx < firstIdx
                }
            }
            if (passedTop) {
                val anchor = layout.visibleItemsInfo.firstOrNull { it.key != openId }
                val anchorIdx = anchor?.index
                val anchorOffset = anchor?.let { (layout.viewportStartOffset - it.offset).coerceAtLeast(0) } ?: 0
                autoCollapsedArticleId = openId
                skipArticleRestoreScroll = true
                viewModel.closeArticle()
                if (anchorIdx != null && anchorIdx >= 0) {
                    withFrameNanos { }
                    listState.scrollToItem(anchorIdx, anchorOffset)
                }
                withFrameNanos { }
                autoCollapsedArticleId = null
            }
        }
    }

    // Transparent scroll-anchored auto-collapse for expanded Reddit post past top edge
    LaunchedEffect(uiState.selectedRedditPost?.id, uiState.activeSection) {
        val openId = uiState.selectedRedditPost?.id ?: return@LaunchedEffect
        if (uiState.activeSection != FlussoSection.REDDIT) return@LaunchedEffect
        snapshotFlow {
            Triple(
                redditListState.isScrollInProgress,
                redditListState.firstVisibleItemIndex,
                redditListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == openId }
            )
        }.collect { (scrolling, firstIdx, itemInfo) ->
            if (!scrolling || System.currentTimeMillis() - redditExpandedAtMs < 600L) return@collect
            val layout = redditListState.layoutInfo
            val passedTop = when {
                itemInfo != null -> itemInfo.offset + itemInfo.size <= layout.viewportStartOffset
                else -> {
                    val targetIdx = uiState.redditPosts.indexOfFirst { it.id == openId }
                    targetIdx >= 0 && targetIdx < firstIdx
                }
            }
            if (passedTop) {
                val anchor = layout.visibleItemsInfo.firstOrNull { it.key != openId }
                val anchorIdx = anchor?.index
                val anchorOffset = anchor?.let { (layout.viewportStartOffset - it.offset).coerceAtLeast(0) } ?: 0
                autoCollapsedRedditId = openId
                skipRedditRestoreScroll = true
                viewModel.closeRedditPost()
                if (anchorIdx != null && anchorIdx >= 0) {
                    withFrameNanos { }
                    redditListState.scrollToItem(anchorIdx, anchorOffset)
                }
                withFrameNanos { }
                autoCollapsedRedditId = null
            }
        }
    }

    var wasRefreshing by remember { mutableStateOf(false) }
    var isAutoScrollingToTop by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.isRefreshing) {
        if (wasRefreshing && !uiState.isRefreshing) {
            isAutoScrollingToTop = true
            try {
                inboxListState.scrollToItem(0)
                savedListState.scrollToItem(0)
            } finally {
                isAutoScrollingToTop = false
            }
        }
        wasRefreshing = uiState.isRefreshing
    }

    var wasRedditRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.isRedditRefreshing) {
        if (wasRedditRefreshing && !uiState.isRedditRefreshing) {
            redditListState.scrollToItem(0)
        }
        wasRedditRefreshing = uiState.isRedditRefreshing
    }

    // Mark Inbox articles as read according to all 4 RSS rules:
    // 1) Mark All as Read button marks all RSS articles read (handled in FlussoViewModel.markAllAsRead).
    // 2) Immediately once an article starts exiting the top edge of the screen, even partially
    //    (`itemTop < viewportStart`, guarded by `eligibleForTopPass` so prepended items never false-trigger).
    // 3) Immediately when expanded/opened (handled in FlussoViewModel.openArticle).
    // 4) After 2 continuous seconds (2000ms) while even PARTIALLY visible inside the viewport.
    //
    // Invariants for future maintainers / AI agents:
    // - Do NOT key this LaunchedEffect on `uiState.isRefreshing`; doing so cancels the collector
    //   during startup/manual refresh and wipes `eligibleForTopPass` / dwell timers.
    // - Do NOT gate top-pass marking on `!latestIsRefreshing`; `eligibleForTopPass` already prevents
    //   falsely marking freshly prepended items above the scroll anchor, while letting users mark
    //   articles read by scrolling immediately during startup refresh.
    // - `LazyColumn` uses `contentPadding(top = topHeaderPaddingDp)`, so `info.viewportStartOffset`
    //   is negative (`-beforeContentPadding`) and equals the physical top edge of the viewport.
    //   Trigger top-pass as soon as `itemTop < viewportStart` (partial exit past top edge).
    // - Dwell visibility uses partial intersection (`itemBottom > viewportStart &&
    //   itemTop < viewportEnd`) so tall image cards that exceed viewport height still trigger the 2s rule.
    // - Use `SystemClock.elapsedRealtime()` (monotonic) so wall-clock/NTP adjustments cannot break timers.
    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isAppResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val latestIsDwellPaused by rememberUpdatedState(
        uiState.isSettingsOpen ||
            uiState.isMarkAllDialogOpen ||
            uiState.isAddFeedDialogOpen ||
            uiState.isAddSubredditDialogOpen ||
            // [PODCASTS-MODULE:BEGIN]
            podcastUiState.isSearchDialogOpen ||
            // [PODCASTS-MODULE:END]
            uiState.selectedImageUrl != null ||
            !isAppResumed
    )
    val latestInboxArticles by rememberUpdatedState(uiState.inboxArticles)
    LaunchedEffect(inboxListState, uiState.activeSection, uiState.inboxUnreadOnly) {
        if (uiState.activeSection != FlussoSection.INBOX) return@LaunchedEffect
        val markedInSessionAtMs = HashMap<String, Long>()
        val retryCooldownMs = 1500L
        val eligibleForTopPass = HashSet<String>()
        val visibleSinceMs = HashMap<String, Long>()
        var dwellJob: Job? = null
        val dwellDurationMs = 2000L

        fun canMarkNow(id: String, nowMs: Long): Boolean {
            val prevMs = markedInSessionAtMs[id] ?: return true
            return nowMs - prevMs >= retryCooldownMs
        }

        try {
            snapshotFlow {
                val info = inboxListState.layoutInfo
                val firstIdx = inboxListState.firstVisibleItemIndex
                val firstOffset = inboxListState.firstVisibleItemScrollOffset
                val viewportStart = info.viewportStartOffset
                val viewportEnd = info.viewportEndOffset
                val visibleItems = info.visibleItemsInfo
                val articles = latestInboxArticles
                val unreadById = HashSet<String>(articles.size.coerceAtLeast(8))
                for (art in articles) {
                    if (!art.isRead) unreadById.add(art.id)
                }
                val visibleUnreadIds = ArrayList<String>(visibleItems.size)
                val passedTopVisibleIds = ArrayList<String>()
                val passedTopBelowPaddingIds = ArrayList<String>()
                for (item in visibleItems) {
                    if (item.size <= 0) continue
                    val id = (item.key as? String) ?: articles.getOrNull(item.index)?.id ?: continue
                    if (id !in unreadById) continue
                    val itemTop = item.offset
                    val itemBottom = item.offset + item.size
                    if (itemTop < viewportStart) {
                        passedTopVisibleIds.add(id)
                        if (itemBottom > 0) {
                            passedTopBelowPaddingIds.add(id)
                        }
                    } else if (itemBottom > viewportStart && itemTop < viewportEnd) {
                        visibleUnreadIds.add(id)
                    }
                }
                InboxReadSnapshot(
                    firstIdx = firstIdx,
                    firstOffset = firstOffset,
                    autoScrolling = isAutoScrollingToTop,
                    dwellPaused = latestIsDwellPaused,
                    hasVisibleLayout = visibleItems.isNotEmpty(),
                    articleCount = articles.size,
                    unreadCount = unreadById.size,
                    visibleUnreadIds = visibleUnreadIds,
                    passedTopVisibleIds = passedTopVisibleIds,
                    passedTopBelowPaddingIds = passedTopBelowPaddingIds
                )
            }.collect { snapshot ->
                val articles = latestInboxArticles
                if (articles.isEmpty() || snapshot.autoScrolling) {
                    dwellJob?.cancel()
                    dwellJob = null
                    visibleSinceMs.clear()
                    return@collect
                }

                val nowMs = SystemClock.elapsedRealtime()
                val unreadIdSet = HashSet<String>(articles.size.coerceAtLeast(8))
                for (art in articles) {
                    if (!art.isRead) unreadIdSet.add(art.id)
                }
                // Drop tracking entries for items that are confirmed read (or no longer in list)
                // so only genuinely pending unread writes stay under the short retry cooldown.
                markedInSessionAtMs.keys.retainAll(unreadIdSet)

                // Record every unread item currently at or below the viewport top edge
                // so brand-new articles prepended above the scroll anchor are never treated as "scrolled past".
                val safeFirstIdx = snapshot.firstIdx.coerceIn(0, articles.lastIndex)
                for (i in safeFirstIdx..articles.lastIndex) {
                    val art = articles[i]
                    if (!art.isRead) {
                        eligibleForTopPass.add(art.id)
                    }
                }
                for (id in snapshot.visibleUnreadIds) {
                    eligibleForTopPass.add(id)
                }
                for (id in snapshot.passedTopBelowPaddingIds) {
                    eligibleForTopPass.add(id)
                }

                // Mark unread items immediately once they have scrolled past the top edge
                // (even during background/startup refresh or when dwell timers are paused).
                if (snapshot.hasVisibleLayout) {
                    val passedTop = ArrayList<String>()
                    val topPassedLimit = (snapshot.firstIdx - 1).coerceAtMost(articles.lastIndex)
                    if (topPassedLimit >= 0) {
                        for (i in 0..topPassedLimit) {
                            val art = articles[i]
                            if (!art.isRead && art.id in eligibleForTopPass && canMarkNow(art.id, nowMs)) {
                                markedInSessionAtMs[art.id] = nowMs
                                passedTop.add(art.id)
                                visibleSinceMs.remove(art.id)
                            }
                        }
                    }
                    for (id in snapshot.passedTopVisibleIds) {
                        if (id in eligibleForTopPass && canMarkNow(id, nowMs)) {
                            markedInSessionAtMs[id] = nowMs
                            passedTop.add(id)
                            visibleSinceMs.remove(id)
                        }
                    }
                    if (passedTop.isNotEmpty()) {
                        viewModel.markVisibleArticlesAsRead(passedTop)
                    }
                }

                // Pause only the 2-second dwell timer when settings/image viewer is open or app is not resumed.
                if (snapshot.dwellPaused) {
                    dwellJob?.cancel()
                    dwellJob = null
                    visibleSinceMs.clear()
                    return@collect
                }

                // Per-article 2-second continuous dwell timer for unread cards PARTIALLY or fully on screen
                val currentlyVisibleUnread = HashSet<String>(snapshot.visibleUnreadIds.size)
                var timersChanged = false
                for (id in snapshot.visibleUnreadIds) {
                    if (canMarkNow(id, nowMs)) {
                        currentlyVisibleUnread.add(id)
                        if (visibleSinceMs.putIfAbsent(id, nowMs) == null) {
                            timersChanged = true
                        }
                    }
                }
                val removedAny = visibleSinceMs.keys.retainAll(currentlyVisibleUnread)
                if (removedAny) timersChanged = true

                if (visibleSinceMs.isEmpty()) {
                    dwellJob?.cancel()
                    dwellJob = null
                } else if (timersChanged || dwellJob?.isActive != true) {
                    dwellJob?.cancel()
                    dwellJob = launch {
                        while (visibleSinceMs.isNotEmpty()) {
                            val currentNow = SystemClock.elapsedRealtime()
                            val readyIds = ArrayList<String>()
                            var nextWaitMs = dwellDurationMs
                            val iter = visibleSinceMs.entries.iterator()
                            while (iter.hasNext()) {
                                val (id, sinceMs) = iter.next()
                                val elapsed = currentNow - sinceMs
                                if (elapsed >= dwellDurationMs) {
                                    if (canMarkNow(id, currentNow)) {
                                        markedInSessionAtMs[id] = currentNow
                                        readyIds.add(id)
                                    }
                                    iter.remove()
                                } else {
                                    val remaining = dwellDurationMs - elapsed
                                    if (remaining < nextWaitMs) nextWaitMs = remaining
                                }
                            }
                            if (readyIds.isNotEmpty()) {
                                viewModel.markVisibleArticlesAsRead(readyIds)
                            }
                            if (visibleSinceMs.isNotEmpty()) {
                                delay(nextWaitMs.coerceAtLeast(50L))
                            }
                        }
                    }
                }
            }
        } finally {
            dwellJob?.cancel()
        }
    }

    BackHandler {
        when {
            uiState.selectedImageUrl != null -> viewModel.closeImageViewer()
            // [PODCASTS-MODULE:BEGIN]
            podcastUiState.isSearchDialogOpen -> podcastViewModel.setSearchDialogOpen(false)
            podcastUiState.selectedEpisodeId != null -> podcastViewModel.closeEpisode()
            // [PODCASTS-MODULE:END]
            uiState.selectedRedditPost != null -> viewModel.closeRedditPost()
            uiState.selectedArticle != null -> viewModel.closeArticle()
            uiState.isAddSubredditDialogOpen -> viewModel.setAddSubredditDialogOpen(false)
            uiState.isAddFeedDialogOpen -> viewModel.setAddFeedDialogOpen(false)
            uiState.isMarkAllDialogOpen -> viewModel.setMarkAllDialogOpen(false)
            uiState.isSettingsOpen -> viewModel.toggleSettingsOpen()
            uiState.isSearchOpen -> viewModel.toggleSearch()
            uiState.activeSection != FlussoSection.INBOX -> {
                scope.launch { pagerState.animateScrollToPage(FlussoSection.INBOX.index) }
            }
            else -> onExitApp()
        }
    }

    val context = LocalContext.current
    val density = LocalDensity.current
    val statusBarTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    var baseHeaderHeightPx by remember { mutableIntStateOf(0) }
    var searchDrawerHeightPx by remember { mutableIntStateOf(0) }
    val topHeaderPaddingDp = remember(baseHeaderHeightPx, searchDrawerHeightPx, statusBarTopDp, density) {
        val baseDp = if (baseHeaderHeightPx > 0) {
            with(density) { baseHeaderHeightPx.toDp() } + 4.dp
        } else {
            statusBarTopDp + 62.dp
        }
        baseDp + with(density) { searchDrawerHeightPx.toDp() }
    }

    // Background preload of offscreen article, podcast & Reddit post images via Coil 3
    LaunchedEffect(uiState.activeSection, uiState.inboxArticles, uiState.savedArticles, uiState.redditPosts, /* [PODCASTS-MODULE:BEGIN] */ podcastUiState.visibleEpisodes /* [PODCASTS-MODULE:END] */) {
        val activeUrls = when (uiState.activeSection) {
            FlussoSection.SAVED -> uiState.savedArticles.take(24).map { it.imageUrl }
            // [PODCASTS-MODULE:BEGIN]
            FlussoSection.PODCASTS -> podcastUiState.visibleEpisodes.take(24).map { it.artworkUrl }
            // [PODCASTS-MODULE:END]
            FlussoSection.REDDIT -> uiState.redditPosts.take(24).map { it.imageUrl }
            FlussoSection.INBOX -> uiState.inboxArticles.take(24).map { it.imageUrl }
        }
        ImagePreloader.prefetchUrls(context, activeUrls, limit = 24)
    }

    LaunchedEffect(activeListState, uiState.activeSection, uiState.inboxArticles, uiState.savedArticles, uiState.redditPosts, /* [PODCASTS-MODULE:BEGIN] */ podcastUiState.visibleEpisodes /* [PODCASTS-MODULE:END] */) {
        snapshotFlow { activeListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisible ->
                val urls = when (uiState.activeSection) {
                    FlussoSection.SAVED -> uiState.savedArticles
                        .drop((lastVisible + 1).coerceAtLeast(0))
                        .take(12)
                        .map { it.imageUrl }
                    // [PODCASTS-MODULE:BEGIN]
                    FlussoSection.PODCASTS -> podcastUiState.visibleEpisodes
                        .drop((lastVisible + 1).coerceAtLeast(0))
                        .take(12)
                        .map { it.artworkUrl }
                    // [PODCASTS-MODULE:END]
                    FlussoSection.REDDIT -> uiState.redditPosts
                        .drop((lastVisible + 1).coerceAtLeast(0))
                        .take(12)
                        .map { it.imageUrl }
                    FlussoSection.INBOX -> uiState.inboxArticles
                        .drop((lastVisible + 1).coerceAtLeast(0))
                        .take(12)
                        .map { it.imageUrl }
                }
                if (urls.isNotEmpty()) {
                    ImagePreloader.prefetchUrls(context, urls, limit = 12)
                }
            }
    }

    val baseBg by animateColorAsState(
        targetValue = when (uiState.activeSection) {
            FlussoSection.SAVED -> FlussoColors.SavedBg
            FlussoSection.INBOX -> FlussoColors.InboxBg
            // [PODCASTS-MODULE:BEGIN]
            FlussoSection.PODCASTS -> PodcastColors.Bg
            // [PODCASTS-MODULE:END]
            FlussoSection.REDDIT -> FlussoColors.RedditBg
        },
        animationSpec = tween(durationMillis = 450),
        label = "sectionBaseBg"
    )
    val feedsMap = remember(uiState.feeds) { uiState.feeds.associateBy { it.id } }
    val hasModalOverlay = uiState.isSettingsOpen ||
        uiState.isMarkAllDialogOpen ||
        uiState.isAddFeedDialogOpen ||
        uiState.isAddSubredditDialogOpen ||
        // [PODCASTS-MODULE:BEGIN]
        podcastUiState.isSearchDialogOpen
        // [PODCASTS-MODULE:END]
    val modalBlurModifier = if (hasModalOverlay && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(16.dp)
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(modalBlurModifier)
        ) {
            FlussoAmbientBackground(activeSection = uiState.activeSection)

            Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = uiState.selectedImageUrl == null,
                modifier = Modifier.fillMaxSize()
            ) { pageIndex ->
                val section = FlussoSection.fromIndex(pageIndex)
                val pageOffset = ((pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction)
                    .absoluteValue.coerceIn(0f, 1f)

                val sectionPageBg = when (section) {
                    FlussoSection.SAVED -> FlussoColors.SavedBg.copy(alpha = 0.72f)
                    FlussoSection.INBOX -> FlussoColors.InboxBg.copy(alpha = 0.72f)
                    // [PODCASTS-MODULE:BEGIN]
                    FlussoSection.PODCASTS -> PodcastColors.Bg.copy(alpha = 0.72f)
                    // [PODCASTS-MODULE:END]
                    FlussoSection.REDDIT -> FlussoColors.RedditBg.copy(alpha = 0.72f)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(sectionPageBg)
                        .graphicsLayer {
                            val scale = 1f - (0.015f * pageOffset)
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - (0.65f * pageOffset)
                        }
                ) {
                    SectionGlowOverlay(variant = section)

                    when (section) {
                        FlussoSection.SAVED -> {
                            // [PODCASTS-MODULE:BEGIN]
                            val savedPodEps = podcastUiState.savedEpisodes
                            // [PODCASTS-MODULE:END]
                            if (uiState.savedArticles.isEmpty() && /* [PODCASTS-MODULE:BEGIN] */ savedPodEps.isEmpty() /* [PODCASTS-MODULE:END] */) {
                                EmptySectionPlaceholder(
                                    icon = Icons.Rounded.StarOutline,
                                    iconTint = FlussoColors.SavedAmber.copy(alpha = 0.45f),
                                    title = "No favorites yet",
                                    subtitle = "Tieni premuto su un articolo o episodio per salvarlo nei preferiti."
                                )
                            } else {
                                ArticleSectionList(
                                    listState = savedListState,
                                    articles = uiState.savedArticles,
                                    feedsMap = feedsMap,
                                    isSavedSection = true,
                                    topContentPadding = topHeaderPaddingDp,
                                    bottomContentPadding = /* [PODCASTS-MODULE:BEGIN] */ if (podcastUiState.activeEpisode != null && !uiState.isSettingsOpen && uiState.selectedImageUrl == null) 188.dp else /* [PODCASTS-MODULE:END] */ 104.dp,
                                    selectedArticleId = uiState.selectedArticle?.id,
                                    autoCollapsedArticleId = autoCollapsedArticleId,
                                    readerContent = uiState.readerContent,
                                    isReaderLoading = uiState.isReaderLoading,
                                    onArticleClick = { art ->
                                        if (uiState.selectedArticle?.id == art.id) {
                                            val idx = uiState.savedArticles.indexOfFirst { it.id == art.id }
                                            pendingNextArticleIdAfterClose = if (idx >= 0) uiState.savedArticles.getOrNull(idx + 1)?.id else null
                                            autoCollapsedArticleId = art.id
                                        }
                                        viewModel.toggleArticle(art)
                                    },
                                    onCollapseArticle = {
                                        val openId = uiState.selectedArticle?.id
                                        if (openId != null) {
                                            val idx = uiState.savedArticles.indexOfFirst { it.id == openId }
                                            pendingNextArticleIdAfterClose = if (idx >= 0) uiState.savedArticles.getOrNull(idx + 1)?.id else null
                                            autoCollapsedArticleId = openId
                                        }
                                        viewModel.closeArticle()
                                    },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onImageClick = viewModel::openImageViewer,
                                    // [PODCASTS-MODULE:BEGIN]
                                    trailingItems = {
                                        items(savedPodEps, key = { "saved_pod_${it.id}" }, contentType = { "podcast_episode" }) { ep ->
                                            val isExp = podcastUiState.selectedEpisodeId == ep.id
                                            Box(
                                                modifier = if (isExp) Modifier else Modifier.scrollFadeItem(
                                                    listState = savedListState,
                                                    itemKey = "saved_pod_${ep.id}"
                                                )
                                            ) {
                                                PodcastEpisodeCard(
                                                    episode = ep,
                                                    isSavedSection = true,
                                                    isExpanded = isExp,
                                                    instantCollapse = (podcastUiState.selectedEpisodeId != null && !isExp) || autoCollapsedPodcastEpId == ep.id,
                                                    onClick = { podcastViewModel.toggleEpisode(ep) },
                                                    onCollapse = podcastViewModel::closeEpisode,
                                                    onToggleFavorite = { podcastViewModel.toggleFavorite(ep) },
                                                    onImageClick = viewModel::openImageViewer,
                                                    playback = podcastUiState.playback,
                                                    isLoadingChapters = podcastUiState.loadingChaptersId == ep.id,
                                                    onEnsureChapters = { podcastViewModel.ensureChaptersLoaded(ep) },
                                                    onTogglePlay = { podcastViewModel.togglePlayEpisode(ep) },
                                                    onSeek = { sec -> podcastViewModel.seekTo(sec, ep) },
                                                    onSkip = { delta -> podcastViewModel.skipBy(delta, ep) },
                                                    onJumpToChapter = { sec -> podcastViewModel.jumpToChapter(ep, sec) },
                                                    onCycleRate = podcastViewModel::cyclePlaybackRate,
                                                    onOpenPodcast = { openedPodcastInfoId = ep.podcastId },
                                                    playbackFlow = podcastViewModel.playbackFlow,
                                                    podcastArtworkUrl = podcastUiState.podcasts.firstOrNull { it.id == ep.podcastId }?.artworkUrl
                                                )
                                            }
                                        }
                                    },
                                    // [PODCASTS-MODULE:END]
                                    emptyContent = {}
                                )
                            }
                        }

                        FlussoSection.INBOX -> {
                            val inboxPullState = rememberPullToRefreshState()
                            PullToRefreshBox(
                                isRefreshing = uiState.isRefreshing,
                                onRefresh = viewModel::refreshFeeds,
                                state = inboxPullState,
                                indicator = {
                                    PullToRefreshDefaults.Indicator(
                                        state = inboxPullState,
                                        isRefreshing = uiState.isRefreshing,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = topHeaderPaddingDp)
                                    )
                                },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                ArticleSectionList(
                                    listState = inboxListState,
                                    articles = uiState.inboxArticles,
                                    feedsMap = feedsMap,
                                    isSavedSection = false,
                                    topContentPadding = topHeaderPaddingDp,
                                    bottomContentPadding = /* [PODCASTS-MODULE:BEGIN] */ if (podcastUiState.activeEpisode != null && !uiState.isSettingsOpen && uiState.selectedImageUrl == null) 188.dp else /* [PODCASTS-MODULE:END] */ 104.dp,
                                    selectedArticleId = uiState.selectedArticle?.id,
                                    autoCollapsedArticleId = autoCollapsedArticleId,
                                    readerContent = uiState.readerContent,
                                    isReaderLoading = uiState.isReaderLoading,
                                    onArticleClick = { art ->
                                        if (uiState.selectedArticle?.id == art.id) {
                                            val idx = uiState.inboxArticles.indexOfFirst { it.id == art.id }
                                            pendingNextArticleIdAfterClose = if (idx >= 0) uiState.inboxArticles.getOrNull(idx + 1)?.id else null
                                            autoCollapsedArticleId = art.id
                                        }
                                        viewModel.toggleArticle(art)
                                    },
                                    onCollapseArticle = {
                                        val openId = uiState.selectedArticle?.id
                                        if (openId != null) {
                                            val idx = uiState.inboxArticles.indexOfFirst { it.id == openId }
                                            pendingNextArticleIdAfterClose = if (idx >= 0) uiState.inboxArticles.getOrNull(idx + 1)?.id else null
                                            autoCollapsedArticleId = openId
                                        }
                                        viewModel.closeArticle()
                                    },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onImageClick = viewModel::openImageViewer,
                                    emptyContent = {
                                        EmptySectionPlaceholder(
                                            icon = Icons.Rounded.Inbox,
                                            iconTint = FlussoColors.InboxBlue.copy(alpha = 0.45f),
                                            title = if (uiState.feeds.isEmpty()) "No feeds yet" else "All caught up",
                                            subtitle = if (uiState.feeds.isEmpty()) {
                                                "Aggiungi un feed RSS o Atom per iniziare a leggere."
                                            } else {
                                                "Tocca Inbox nella barra in basso per passare tra Unread e All."
                                            },
                                            actionLabel = if (uiState.feeds.isEmpty()) "Aggiungi feed" else null,
                                            onAction = if (uiState.feeds.isEmpty()) {
                                                { viewModel.setAddFeedDialogOpen(true) }
                                            } else null
                                        )
                                    }
                                )
                            }
                        }

                        // [PODCASTS-MODULE:BEGIN]
                        FlussoSection.PODCASTS -> {
                            PodcastsSection(
                                uiState = podcastUiState,
                                listState = podcastsListState,
                                topContentPadding = topHeaderPaddingDp,
                                onRefresh = podcastViewModel::refreshPodcasts,
                                onEpisodeClick = podcastViewModel::toggleEpisode,
                                onCollapseEpisode = podcastViewModel::closeEpisode,
                                onToggleFavorite = podcastViewModel::toggleFavorite,
                                onImageClick = viewModel::openImageViewer,
                                onOpenAddDialog = { podcastViewModel.setSearchDialogOpen(true) },
                                onEnsureChapters = podcastViewModel::ensureChaptersLoaded,
                                onTogglePlay = podcastViewModel::togglePlayEpisode,
                                onSeek = { ep, sec -> podcastViewModel.seekTo(sec, ep) },
                                onSkip = { ep, delta -> podcastViewModel.skipBy(delta, ep) },
                                onJumpToChapter = podcastViewModel::jumpToChapter,
                                onCycleRate = podcastViewModel::cyclePlaybackRate,
                                onOpenPodcast = { podcastId -> openedPodcastInfoId = podcastId },
                                hasMiniPlayer = podcastUiState.activeEpisode != null &&
                                    !uiState.isSettingsOpen &&
                                    uiState.selectedImageUrl == null,
                                autoCollapsedEpisodeId = autoCollapsedPodcastEpId,
                                itemScrollModifier = { key ->
                                    Modifier.scrollFadeItem(listState = podcastsListState, itemKey = key)
                                },
                                playbackFlow = podcastViewModel.playbackFlow
                            )
                        }
                        // [PODCASTS-MODULE:END]

                        FlussoSection.REDDIT -> {
                            val redditPullState = rememberPullToRefreshState()
                            PullToRefreshBox(
                                isRefreshing = uiState.isRedditRefreshing,
                                onRefresh = { viewModel.refreshReddit(silentIfEmpty = false) },
                                state = redditPullState,
                                indicator = {
                                    PullToRefreshDefaults.Indicator(
                                        state = redditPullState,
                                        isRefreshing = uiState.isRedditRefreshing,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = topHeaderPaddingDp)
                                    )
                                },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                RedditSectionList(
                                    listState = redditListState,
                                    posts = uiState.redditPosts,
                                    subredditsEmpty = uiState.subreddits.isEmpty(),
                                    isLoadingMore = uiState.isLoadingMoreReddit,
                                    topContentPadding = topHeaderPaddingDp,
                                    bottomContentPadding = /* [PODCASTS-MODULE:BEGIN] */ if (podcastUiState.activeEpisode != null && !uiState.isSettingsOpen && uiState.selectedImageUrl == null) 188.dp else /* [PODCASTS-MODULE:END] */ 104.dp,
                                    selectedPostId = uiState.selectedRedditPost?.id,
                                    autoCollapsedPostId = autoCollapsedRedditId,
                                    comments = uiState.redditComments,
                                    isCommentsLoading = uiState.isRedditCommentsLoading,
                                    commentsError = uiState.redditCommentsError,
                                    onPostClick = viewModel::toggleRedditPost,
                                    onCollapsePost = viewModel::closeRedditPost,
                                    onRetryComments = viewModel::retryRedditComments,
                                    onImageClick = viewModel::openImageViewer,
                                    onLoadMore = viewModel::loadMoreReddit,
                                    onAddSubreddit = { viewModel.setAddSubredditDialogOpen(true) }
                                )
                            }
                        }
                    }
                }
            }

            val activeRefreshProgress = /* [PODCASTS-MODULE:BEGIN] */ if (uiState.activeSection == FlussoSection.PODCASTS) podcastUiState.refreshProgress else /* [PODCASTS-MODULE:END] */ uiState.refreshProgress
            val headerVisible = bottomBarVisible || uiState.isSearchOpen || activeRefreshProgress != null
            val headerTranslationYState = animateFloatAsState(
                targetValue = if (headerVisible) 0f else -(headerHeightPx.coerceAtLeast(180)).toFloat(),
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
                label = "headerTranslationY"
            )
            val headerAlphaState = animateFloatAsState(
                targetValue = if (headerVisible) 1f else 0f,
                animationSpec = tween(durationMillis = 220),
                label = "headerAlpha"
            )

            FlussoHeader(
                activeSection = uiState.activeSection,
                headerScrolled = headerScrolled,
                inboxUnreadOnly = uiState.inboxUnreadOnly,
                redditSort = uiState.redditSort,
                isSearchOpen = uiState.isSearchOpen,
                searchQuery = liveSearchQuery,
                evidenzaFilter = uiState.selectedEvidenza,
                feeds = uiState.feeds,
                selectedSourceId = uiState.selectedSourceId,
                subreddits = uiState.subreddits,
                selectedSubreddit = uiState.selectedSubreddit,
                // [PODCASTS-MODULE:BEGIN]
                podcastOptions = podcastUiState.podcasts.map { it.id to it.title },
                selectedPodcastId = podcastUiState.selectedPodcastId,
                onPodcastChange = podcastViewModel::setPodcastFilter,
                // [PODCASTS-MODULE:END]
                progress = activeRefreshProgress,
                onScrollToTop = {
                    scope.launch { activeListState.animateScrollToItem(0) }
                },
                onSearchQueryChange = viewModel::setSearchQuery,
                onCloseSearch = viewModel::toggleSearch,
                onEvidenzaChange = viewModel::setEvidenzaFilter,
                onSourceChange = viewModel::setSourceFilter,
                onSubredditChange = viewModel::setSubredditFilter,
                onSearchDrawerHeightChanged = { searchDrawerHeightPx = it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .onSizeChanged { size ->
                        headerHeightPx = size.height
                        if (!uiState.isSearchOpen && activeRefreshProgress == null && searchDrawerHeightPx == 0 && size.height > 0) {
                            baseHeaderHeightPx = size.height
                        }
                    }
                    .offset {
                        // Move out of touch hit bounds only when fully invisible (no layout churn during animation)
                        IntOffset(0, if (headerAlphaState.value <= 0.01f) -headerHeightPx.coerceAtLeast(180) else 0)
                    }
                    .graphicsLayer {
                        translationY = headerTranslationYState.value
                        alpha = headerAlphaState.value
                    }
            )
        }

        val controlsVisible = bottomBarVisible && !uiState.isSettingsOpen && uiState.selectedImageUrl == null
        val fabOffsetXPx = with(density) { 120.dp.toPx() }
        val bottomBarOffsetYPx = with(density) { 160.dp.toPx() }
        val fabOffsetXState = animateFloatAsState(
            targetValue = if (controlsVisible) 0f else fabOffsetXPx,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
            label = "fabOffsetX"
        )
        val fabAlphaState = animateFloatAsState(
            targetValue = if (controlsVisible) 1f else 0f,
            animationSpec = tween(durationMillis = 250),
            label = "fabAlpha"
        )

        // [PODCASTS-MODULE:BEGIN]
        val activePodcastEpisode = podcastUiState.activeEpisode
        val showPodcastMiniPlayer = activePodcastEpisode != null &&
            !uiState.isSettingsOpen &&
            uiState.selectedImageUrl == null
        val miniPlayerDockedLiftPx = with(density) { 82.dp.toPx() }
        val fabMiniPlayerLiftPx = with(density) { 78.dp.toPx() }
        val miniPlayerTranslationYState = animateFloatAsState(
            targetValue = if (controlsVisible) -miniPlayerDockedLiftPx else 0f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
            label = "podcastMiniPlayerY"
        )
        val fabMiniPlayerLiftState = animateFloatAsState(
            targetValue = if (showPodcastMiniPlayer && controlsVisible) fabMiniPlayerLiftPx else 0f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
            label = "fabPodcastLift"
        )
        AnimatedVisibility(
            visible = showPodcastMiniPlayer,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .graphicsLayer {
                    translationY = miniPlayerTranslationYState.value
                }
        ) {
            activePodcastEpisode?.let { ep ->
                PodcastMiniPlayer(
                    episode = ep,
                    playback = podcastUiState.playback,
                    onOpenEpisode = { target ->
                        val destination = if (target.isRead && target.isFavorite) {
                            FlussoSection.SAVED
                        } else {
                            FlussoSection.PODCASTS
                        }
                        skipNextPodcastReset = uiState.activeSection != destination
                        pendingPodcastExpandScrollId = target.id
                        podcastExpandedAtMs = System.currentTimeMillis()
                        podcastViewModel.openAndExpandEpisode(target)
                        viewModel.onSectionSelectedFromPager(destination)
                        scope.launch {
                            if (pagerState.currentPage != destination.index) {
                                pagerState.scrollToPage(destination.index)
                            }
                        }
                    },
                    onTogglePlayPause = podcastViewModel::togglePlayPause,
                    onSkipForward15 = { podcastViewModel.skipBy(15, ep) },
                    onClose = podcastViewModel::stopAndClosePlayer,
                    playbackFlow = podcastViewModel.playbackFlow,
                    podcastArtworkUrl = podcastUiState.podcasts.firstOrNull { it.id == ep.podcastId }?.artworkUrl
                )
            }
        }
        // [PODCASTS-MODULE:END]

        FlussoFloatingActions(
            activeSection = uiState.activeSection,
            isSearchOpen = uiState.isSearchOpen,
            hasActiveSearch = liveSearchQuery.isNotBlank(),
            isRefreshing = when (uiState.activeSection) {
                FlussoSection.REDDIT -> uiState.isRedditRefreshing
                // [PODCASTS-MODULE:BEGIN]
                FlussoSection.PODCASTS -> podcastUiState.isRefreshing
                // [PODCASTS-MODULE:END]
                else -> uiState.isRefreshing
            },
            showMarkAllRead = when (uiState.activeSection) {
                FlussoSection.INBOX -> true
                // [PODCASTS-MODULE:BEGIN]
                FlussoSection.PODCASTS -> true
                // [PODCASTS-MODULE:END]
                FlussoSection.REDDIT -> true
                FlussoSection.SAVED -> false
            },
            onToggleSearch = viewModel::toggleSearch,
            onRefreshFeeds = {
                // [PODCASTS-MODULE:BEGIN]
                if (uiState.activeSection == FlussoSection.PODCASTS) {
                    podcastViewModel.refreshPodcasts()
                } else /* [PODCASTS-MODULE:END] */ {
                    viewModel.refreshActiveSection()
                }
            },
            onOpenMarkAllDialog = { viewModel.setMarkAllDialogOpen(true) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 24.dp, bottom = 100.dp)
                .offset {
                    IntOffset(if (fabAlphaState.value <= 0.01f) fabOffsetXPx.roundToInt() else 0, 0)
                }
                .graphicsLayer {
                    translationX = fabOffsetXState.value
                    // [PODCASTS-MODULE:BEGIN]
                    translationY = -fabMiniPlayerLiftState.value
                    // [PODCASTS-MODULE:END]
                    alpha = fabAlphaState.value
                }
        )

        val accentColor = FlussoColors.InboxIndigo
        val bottomBarOffsetYState = animateFloatAsState(
            targetValue = if (controlsVisible) 0f else bottomBarOffsetYPx,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
            label = "bottomBarOffset"
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .offset {
                    IntOffset(0, if (fabAlphaState.value <= 0.01f) bottomBarOffsetYPx.roundToInt() else 0)
                }
                .graphicsLayer {
                    translationY = bottomBarOffsetYState.value
                    alpha = fabAlphaState.value
                }
        ) {
            FlussoBottomBar(
                activeSection = uiState.activeSection,
                isSettingsOpen = uiState.isSettingsOpen,
                savedCount = uiState.savedCount + /* [PODCASTS-MODULE:BEGIN] */ podcastUiState.savedCount /* [PODCASTS-MODULE:END] */,
                unreadCount = uiState.unreadCount,
                // [PODCASTS-MODULE:BEGIN]
                podcastsUnreadCount = podcastUiState.unreadCount,
                // [PODCASTS-MODULE:END]
                redditUnreadCount = uiState.redditUnreadCount,
                themeAccentColor = accentColor,
                onSelectSection = { target ->
                    val isSame = !uiState.isSettingsOpen && uiState.activeSection == target
                    viewModel.onBottomBarSectionTap(target)
                    scope.launch {
                        if (isSame) {
                            activeListState.animateScrollToItem(0)
                        } else {
                            pagerState.animateScrollToPage(target.index)
                        }
                    }
                },
                onOpenSettings = viewModel::toggleSettingsOpen,
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(16.dp, RoundedCornerShape(32.dp))
                    .clip(RoundedCornerShape(32.dp))
            )
        }
        }

        if (uiState.isMarkAllDialogOpen) {
            MarkAllReadDialog(
                activeSection = uiState.activeSection,
                onDismiss = { viewModel.setMarkAllDialogOpen(false) },
                onConfirm = {
                    // [PODCASTS-MODULE:BEGIN]
                    if (uiState.activeSection == FlussoSection.PODCASTS) {
                        podcastViewModel.markAllVisible()
                        viewModel.setMarkAllDialogOpen(false)
                    } else /* [PODCASTS-MODULE:END] */ {
                        viewModel.markAllAsRead()
                    }
                }
            )
        }

        if (uiState.isAddFeedDialogOpen) {
            AddFeedDialog(
                isLoading = uiState.isAddingFeed,
                error = uiState.errorMessage,
                onDismiss = { viewModel.setAddFeedDialogOpen(false) },
                onAddFeed = viewModel::addFeed
            )
        }

        if (uiState.isAddSubredditDialogOpen) {
            AddSubredditDialog(
                isLoading = uiState.isAddingSubreddit,
                error = uiState.errorMessage,
                onDismiss = { viewModel.setAddSubredditDialogOpen(false) },
                onAddSubreddit = viewModel::addSubreddit
            )
        }

        // [PODCASTS-MODULE:BEGIN]
        if (podcastUiState.isSearchDialogOpen) {
            PodcastSearchDialog(
                subscribedPodcasts = podcastUiState.podcasts,
                results = podcastUiState.searchResults,
                isSearching = podcastUiState.isSearching,
                searchError = podcastUiState.searchError,
                isAdding = podcastUiState.isAdding,
                addError = podcastUiState.addError,
                activeCategoryId = podcastUiState.activeCategoryId,
                categoryResults = podcastUiState.categoryResults,
                isLoadingCategory = podcastUiState.isLoadingCategory,
                categoryError = podcastUiState.categoryError,
                previewTarget = podcastUiState.previewTarget,
                previewPodcast = podcastUiState.previewPodcast,
                previewEpisodes = podcastUiState.previewEpisodes,
                isLoadingPreview = podcastUiState.isLoadingPreview,
                onQueryChange = podcastViewModel::searchDirectory,
                onToggleCategory = podcastViewModel::toggleCategory,
                onOpenPreview = podcastViewModel::openPreview,
                onDismissPreview = podcastViewModel::dismissPreview,
                onAddResult = { res ->
                    podcastViewModel.addPodcast(
                        feedUrl = res.feedUrl,
                        titleHint = res.title,
                        authorHint = res.author,
                        artworkHint = res.artworkUrl,
                        descriptionHint = res.description,
                        source = res.sources.firstOrNull()?.name?.lowercase() ?: "apple"
                    )
                },
                onAddDirectUrl = { url -> podcastViewModel.addPodcast(feedUrl = url, source = "rss") },
                onDismiss = { podcastViewModel.setSearchDialogOpen(false) }
            )
        }
        PodcastDetailDialogHost(
            podcastId = openedPodcastInfoId,
            podcasts = podcastUiState.podcasts,
            allEpisodes = podcastUiState.allEpisodes,
            isAdding = podcastUiState.isAdding,
            onDismiss = { openedPodcastInfoId = null },
            onRemovePodcast = podcastViewModel::removePodcast,
            onAddPodcast = { res ->
                podcastViewModel.addPodcast(
                    feedUrl = res.feedUrl,
                    titleHint = res.title,
                    authorHint = res.author,
                    artworkHint = res.artworkUrl,
                    descriptionHint = res.description,
                    source = res.sources.firstOrNull()?.name?.lowercase() ?: "apple"
                )
            },
            onSelectEpisode = { ep ->
                skipNextPodcastReset = uiState.activeSection != FlussoSection.PODCASTS
                pendingPodcastExpandScrollId = ep.id
                podcastExpandedAtMs = System.currentTimeMillis()
                podcastViewModel.openAndExpandEpisode(ep)
                viewModel.onSectionSelectedFromPager(FlussoSection.PODCASTS)
                scope.launch {
                    if (pagerState.currentPage != FlussoSection.PODCASTS.index) {
                        pagerState.scrollToPage(FlussoSection.PODCASTS.index)
                    }
                }
            }
        )
        // [PODCASTS-MODULE:END]

        AnimatedVisibility(
            visible = uiState.isSettingsOpen,
            enter = fadeIn() + slideInVertically { it / 8 },
            exit = fadeOut() + slideOutVertically { it / 8 }
        ) {
            SettingsSheet(
                feeds = uiState.feeds,
                subreddits = uiState.subreddits,
                articleCountByFeed = uiState.articleCountByFeed,
                latestPubDateByFeed = uiState.latestPubDateByFeed,
                progress = uiState.refreshProgress,
                errorLogs = uiState.errorLogs,
                updateCheckResult = uiState.updateCheckResult,
                isCheckingUpdates = uiState.isCheckingUpdates,
                xmlViewerContent = uiState.xmlViewerContent,
                isXmlLoading = uiState.isXmlLoading,
                xmlViewerError = uiState.xmlViewerError,
                statusNotice = uiState.statusNotice,
                onDismiss = viewModel::toggleSettingsOpen,
                onOpenAddFeed = { viewModel.setAddFeedDialogOpen(true) },
                onOpenAddSubreddit = { viewModel.setAddSubredditDialogOpen(true) },
                onUpdateFeed = viewModel::updateFeed,
                onRemoveFeed = viewModel::removeFeed,
                onRemoveSubreddit = viewModel::removeSubreddit,
                onLoadFeedXml = viewModel::loadFeedXml,
                onClearFeedXml = viewModel::clearFeedXml,
                onBuildOpmlExport = viewModel::buildOpmlExport,
                onImportOpml = viewModel::importOpml,
                onCheckUpdates = viewModel::checkForUpdates,
                onClearErrorLogs = viewModel::clearRefreshErrorLogs,
                onClearStatusNotice = viewModel::clearStatusNotice,
                // [PODCASTS-MODULE:BEGIN]
                extraAddActionSlot = {
                    Button(
                        onClick = { podcastViewModel.setSearchDialogOpen(true) },
                        colors = ButtonDefaults.buttonColors(containerColor = PodcastColors.Deep),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Text(" Podcast", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                },
                extraImportOptionSlot = {
                    PodcastsImportOptionTile(
                        isImportingOpml = podcastUiState.isImportingOpml,
                        onImportOpmlXml = podcastViewModel::importOpmlXml,
                        modifier = Modifier.weight(1f)
                    )
                },
                extraExportOptionSlot = {
                    PodcastsExportOptionTile(
                        podcasts = podcastUiState.podcasts,
                        modifier = Modifier.weight(1f)
                    )
                },
                extraSubscriptionsSlot = {
                    PodcastsSettingsAccordion(
                        podcasts = podcastUiState.podcasts,
                        allEpisodes = podcastUiState.allEpisodes,
                        isAdding = podcastUiState.isAdding,
                        onRemovePodcast = podcastViewModel::removePodcast,
                        onAddPodcast = { res ->
                            podcastViewModel.addPodcast(
                                feedUrl = res.feedUrl,
                                titleHint = res.title,
                                authorHint = res.author,
                                artworkHint = res.artworkUrl,
                                descriptionHint = res.description,
                                source = res.sources.firstOrNull()?.name?.lowercase() ?: "apple"
                            )
                        },
                        onSelectEpisode = { ep ->
                            skipNextPodcastReset = uiState.activeSection != FlussoSection.PODCASTS
                            pendingPodcastExpandScrollId = ep.id
                            podcastExpandedAtMs = System.currentTimeMillis()
                            podcastViewModel.openAndExpandEpisode(ep)
                            viewModel.onSectionSelectedFromPager(FlussoSection.PODCASTS)
                            viewModel.toggleSettingsOpen()
                            scope.launch {
                                if (pagerState.currentPage != FlussoSection.PODCASTS.index) {
                                    pagerState.scrollToPage(FlussoSection.PODCASTS.index)
                                }
                            }
                        }
                    )
                }
                // [PODCASTS-MODULE:END]
            )
        }

        AnimatedVisibility(
            visible = uiState.selectedImageUrl != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            uiState.selectedImageUrl?.let { imageUrl ->
                ImageViewerOverlay(
                    imageUrl = imageUrl,
                    onDismiss = viewModel::closeImageViewer
                )
            }
        }
    }
}

@Composable
private fun RedditSectionList(
    listState: LazyListState,
    posts: List<RedditPostEntity>,
    subredditsEmpty: Boolean,
    isLoadingMore: Boolean,
    topContentPadding: Dp,
    bottomContentPadding: Dp = 104.dp,
    selectedPostId: String?,
    autoCollapsedPostId: String? = null,
    comments: List<RedditComment>,
    isCommentsLoading: Boolean,
    commentsError: String?,
    onPostClick: (RedditPostEntity) -> Unit,
    onCollapsePost: () -> Unit,
    onRetryComments: () -> Unit,
    onImageClick: (String) -> Unit,
    onLoadMore: () -> Unit,
    onAddSubreddit: () -> Unit
) {
    if (posts.isEmpty()) {
        EmptySectionPlaceholder(
            icon = Icons.Rounded.ChatBubbleOutline,
            iconTint = FlussoColors.RedditPurple.copy(alpha = 0.45f),
            title = if (subredditsEmpty) "No subreddits yet" else "No Reddit posts",
            subtitle = if (subredditsEmpty) {
                "Aggiungi un subreddit per vedere i post qui."
            } else {
                "Trascina verso il basso per aggiornare o tocca Reddit per alternare Trending/New."
            },
            actionLabel = if (subredditsEmpty) "Aggiungi subreddit" else null,
            onAction = if (subredditsEmpty) onAddSubreddit else null
        )
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 6.dp, top = topContentPadding, end = 6.dp, bottom = bottomContentPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(posts, key = { it.id }, contentType = { "reddit_post" }) { post ->
                val isExpanded = selectedPostId == post.id
                Box(
                    modifier = if (isExpanded) {
                        Modifier
                    } else {
                        Modifier.scrollFadeItem(listState = listState, itemKey = post.id)
                    }
                ) {
                    RedditPostCard(
                        post = post,
                        isExpanded = isExpanded,
                        instantCollapse = (selectedPostId != null && selectedPostId != post.id) || autoCollapsedPostId == post.id,
                        comments = if (isExpanded) comments else emptyList(),
                        isCommentsLoading = isExpanded && isCommentsLoading,
                        commentsError = if (isExpanded) commentsError else null,
                        onClick = { onPostClick(post) },
                        onCollapse = onCollapsePost,
                        onRetry = onRetryComments,
                        onImageClick = onImageClick
                    )
                }
            }
            item(key = "reddit_load_more_footer", contentType = "footer") {
                LaunchedEffect(posts.size) {
                    onLoadMore()
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(FlussoColors.RedditPurple.copy(alpha = 0.12f))
                            .border(1.dp, FlussoColors.RedditPurple.copy(alpha = 0.25f), CircleShape)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isLoadingMore) {
                            CircularProgressIndicator(
                                color = FlussoColors.RedditPurple,
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        Text(
                            text = if (isLoadingMore) "LOADING MORE POSTS" else "CARICA ALTRI POST",
                            color = FlussoColors.RedditPurpleLight,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleSectionList(
    listState: LazyListState,
    articles: List<ArticleEntity>,
    feedsMap: Map<String, com.flusso.app.data.model.FeedEntity>,
    isSavedSection: Boolean,
    topContentPadding: Dp,
    bottomContentPadding: Dp = 104.dp,
    selectedArticleId: String?,
    autoCollapsedArticleId: String? = null,
    readerContent: com.flusso.app.data.model.ArticleContentEntity?,
    isReaderLoading: Boolean,
    onArticleClick: (ArticleEntity) -> Unit,
    onCollapseArticle: () -> Unit,
    onToggleFavorite: (ArticleEntity) -> Unit,
    onImageClick: (String) -> Unit,
    // [PODCASTS-MODULE:BEGIN]
    trailingItems: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null,
    // [PODCASTS-MODULE:END]
    emptyContent: @Composable () -> Unit
) {
    if (articles.isEmpty() && /* [PODCASTS-MODULE:BEGIN] */ trailingItems == null /* [PODCASTS-MODULE:END] */) {
        emptyContent()
    } else {
        val pulseAlphaProvider: () -> Float = if (!isSavedSection) {
            val pulseTransition = rememberInfiniteTransition(label = "inboxPulse")
            val pulseAlphaState = pulseTransition.animateFloat(
                initialValue = 0.55f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
                label = "inboxPulseAlpha"
            )
            remember(pulseAlphaState) { { pulseAlphaState.value } }
        } else {
            { 1f }
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 6.dp, top = topContentPadding, end = 6.dp, bottom = bottomContentPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(articles, key = { it.id }, contentType = { "rss_article" }) { article ->
                val feed = feedsMap[article.feedId]
                val isExpanded = selectedArticleId == article.id
                Box(
                    modifier = if (isExpanded) {
                        Modifier
                    } else {
                        Modifier.scrollFadeItem(listState = listState, itemKey = article.id)
                    }
                ) {
                    RssArticleCard(
                        article = article,
                        feedName = feed?.title ?: "Feed",
                        feedImageUrl = feed?.imageUrl,
                        isSavedSection = isSavedSection,
                        isExpanded = isExpanded,
                        instantCollapse = (selectedArticleId != null && selectedArticleId != article.id) || autoCollapsedArticleId == article.id,
                        fullContent = if (isExpanded) readerContent else null,
                        isReaderLoading = isExpanded && isReaderLoading,
                        onClick = { onArticleClick(article) },
                        onCollapse = onCollapseArticle,
                        onToggleFavorite = { onToggleFavorite(article) },
                        onImageClick = onImageClick,
                        pulseAlphaProvider = pulseAlphaProvider
                    )
                }
            }
            // [PODCASTS-MODULE:BEGIN]
            trailingItems?.invoke(this)
            // [PODCASTS-MODULE:END]
        }
    }
}

// Shared cache of immutable GPU RenderEffect blur shaders (API 31+) to eliminate per-frame allocations during 120Hz scroll
private val ScrollBlurEffectCache: Array<androidx.compose.ui.graphics.RenderEffect?> by lazy {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Array(22) { radius ->
            if (radius <= 0) null
            else AndroidRenderEffect.createBlurEffect(
                radius.toFloat(),
                radius.toFloat(),
                Shader.TileMode.CLAMP
            ).asComposeRenderEffect()
        }
    } else {
        emptyArray()
    }
}

private fun Modifier.scrollFadeItem(
    listState: LazyListState,
    itemKey: Any,
    bottomObstruction: Dp = 92.dp
): Modifier = graphicsLayer {
    val layoutInfo = listState.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    var isExitingTop = false
    val rawVisibility = if (visibleItems.isEmpty()) {
        1f
    } else {
        val itemInfo = visibleItems.firstOrNull { it.key == itemKey }
        if (itemInfo == null || itemInfo.size <= 0) {
            0f
        } else {
            val topInsetPx = 10.dp.toPx()
            val bottomObstructionPx = bottomObstruction.toPx()
            val effectiveStart = layoutInfo.viewportStartOffset + topInsetPx
            val effectiveEnd = (layoutInfo.viewportEndOffset - bottomObstructionPx)
                .coerceAtLeast(effectiveStart + 1f)
            val itemTop = itemInfo.offset.toFloat()
            val itemBottom = (itemInfo.offset + itemInfo.size).toFloat()
            val fadeZone = minOf(260.dp.toPx(), itemInfo.size * 0.85f).coerceAtLeast(1f)
            val topVis = ((itemBottom - effectiveStart) / fadeZone).coerceIn(0f, 1f)
            val bottomVis = ((effectiveEnd - itemTop) / fadeZone).coerceIn(0f, 1f)
            isExitingTop = topVis < bottomVis
            minOf(topVis, bottomVis)
        }
    }
    val eased = rawVisibility * rawVisibility * (3f - 2f * rawVisibility)
    alpha = eased
    val scale = 0.84f + (0.16f * eased)
    scaleX = scale
    scaleY = scale
    translationY = if (eased >= 0.999f) {
        0f
    } else {
        (1f - eased) * (if (isExitingTop) -22.dp.toPx() else 22.dp.toPx())
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val blurIdx = ((1f - eased) * 21f).toInt().coerceIn(0, 21)
        renderEffect = ScrollBlurEffectCache[blurIdx]
    }
}

@Composable
private fun AddFeedDialog(
    isLoading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onAddFeed: (String) -> Unit
) {
    var urlInput by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(FlussoColors.DialogGlass)
                .border(1.dp, FlussoColors.CardGlassBorder, RoundedCornerShape(24.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Aggiungi Feed RSS",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = FlussoColors.TextPrimary
            )
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                placeholder = { Text("https://sito.it o URL feed", color = FlussoColors.TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = FlussoColors.InboxBlue,
                    unfocusedBorderColor = FlussoColors.CardGlassBorder
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (!error.isNullOrBlank()) {
                Text(text = error, color = FlussoColors.ErrorRed, fontSize = 12.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.FabDark),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Annulla", color = FlussoColors.TextPrimary)
                }
                Button(
                    onClick = { onAddFeed(urlInput) },
                    enabled = !isLoading && urlInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.InboxBlueDeep),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Aggiungi", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddSubredditDialog(
    isLoading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onAddSubreddit: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(FlussoColors.DialogGlass)
                .border(1.dp, FlussoColors.CardGlassBorder, RoundedCornerShape(24.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Aggiungi Subreddit",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = FlussoColors.TextPrimary
            )
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                placeholder = { Text("r/italy o nome subreddit", color = FlussoColors.TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = FlussoColors.RedditPurple,
                    unfocusedBorderColor = FlussoColors.CardGlassBorder
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (!error.isNullOrBlank()) {
                Text(text = error, color = FlussoColors.ErrorRed, fontSize = 12.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.FabDark),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Annulla", color = FlussoColors.TextPrimary)
                }
                Button(
                    onClick = { onAddSubreddit(input) },
                    enabled = !isLoading && input.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.RedditPurpleDeep),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Aggiungi", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySectionPlaceholder(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "empty_placeholder") {
            Column(
                modifier = Modifier
                    .fillParentMaxSize()
                    .padding(horizontal = 32.dp)
                    .padding(bottom = 96.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    fontSize = 14.sp,
                    color = FlussoColors.TextMuted,
                    textAlign = TextAlign.Center
                )
                if (actionLabel != null && onAction != null) {
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = onAction,
                        colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.InboxBlueDeep),
                        shape = CircleShape
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(" $actionLabel", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private data class InboxReadSnapshot(
    val firstIdx: Int,
    val firstOffset: Int,
    val autoScrolling: Boolean,
    val dwellPaused: Boolean,
    val hasVisibleLayout: Boolean,
    val articleCount: Int,
    val unreadCount: Int,
    val visibleUnreadIds: List<String>,
    val passedTopVisibleIds: List<String>,
    val passedTopBelowPaddingIds: List<String>
)

