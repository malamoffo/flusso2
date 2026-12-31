package com.flusso.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flusso.app.ui.model.EvidenzaFilter
import com.flusso.app.ui.model.FlussoSection
import com.flusso.app.ui.model.RedditSort
import com.flusso.app.ui.model.RefreshProgress
import com.flusso.app.ui.theme.FlussoColors
// [PODCASTS-MODULE:BEGIN]
import com.flusso.app.features.podcasts.ui.PodcastColors
// [PODCASTS-MODULE:END]
import java.util.Locale

@Composable
fun FlussoHeader(
    activeSection: FlussoSection,
    headerScrolled: Boolean,
    inboxUnreadOnly: Boolean,
    redditSort: RedditSort,
    isSearchOpen: Boolean,
    searchQuery: String,
    evidenzaFilter: EvidenzaFilter,
    feeds: List<com.flusso.app.data.model.FeedEntity> = emptyList(),
    selectedSourceId: String = "all",
    subreddits: List<com.flusso.app.data.model.SubredditEntity> = emptyList(),
    selectedSubreddit: String = "all",
    // [PODCASTS-MODULE:BEGIN]
    podcastOptions: List<Pair<String, String>> = emptyList(),
    selectedPodcastId: String = "all",
    onPodcastChange: (String) -> Unit = {},
    // [PODCASTS-MODULE:END]
    progress: RefreshProgress?,
    onScrollToTop: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onEvidenzaChange: (EvidenzaFilter) -> Unit,
    onSourceChange: (String) -> Unit = {},
    onSubredditChange: (String) -> Unit = {},
    onSearchDrawerHeightChanged: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val headerBg by animateColorAsState(
        targetValue = when (activeSection) {
            FlussoSection.SAVED -> if (headerScrolled) FlussoColors.SavedBarGlassScrolled else FlussoColors.SavedBarGlass
            FlussoSection.INBOX -> if (headerScrolled) FlussoColors.InboxBarGlassScrolled else FlussoColors.InboxBarGlass
            // [PODCASTS-MODULE:BEGIN]
            FlussoSection.PODCASTS -> if (headerScrolled) PodcastColors.BarGlassScrolled else PodcastColors.BarGlass
            // [PODCASTS-MODULE:END]
            FlussoSection.REDDIT -> if (headerScrolled) FlussoColors.RedditBarGlassScrolled else FlussoColors.RedditBarGlass
        },
        animationSpec = tween(280),
        label = "headerBg"
    )
    val drawerBg by animateColorAsState(
        targetValue = when (activeSection) {
            FlussoSection.SAVED -> FlussoColors.SavedDrawerGlass
            FlussoSection.INBOX -> FlussoColors.InboxDrawerGlass
            // [PODCASTS-MODULE:BEGIN]
            FlussoSection.PODCASTS -> PodcastColors.DrawerGlass
            // [PODCASTS-MODULE:END]
            FlussoSection.REDDIT -> FlussoColors.RedditDrawerGlass
        },
        animationSpec = tween(280),
        label = "drawerBg"
    )
    val headerBorder by animateColorAsState(
        targetValue = when (activeSection) {
            FlussoSection.SAVED -> FlussoColors.SavedBarBorder
            FlussoSection.INBOX -> FlussoColors.InboxBarBorder
            // [PODCASTS-MODULE:BEGIN]
            FlussoSection.PODCASTS -> PodcastColors.BarBorder
            // [PODCASTS-MODULE:END]
            FlussoSection.REDDIT -> FlussoColors.RedditBarBorder
        },
        animationSpec = tween(280),
        label = "headerBorder"
    )

    val sectionAccent = when (activeSection) {
        FlussoSection.SAVED -> FlussoColors.SavedAmber
        FlussoSection.INBOX -> FlussoColors.InboxBlue
        // [PODCASTS-MODULE:BEGIN]
        FlussoSection.PODCASTS -> PodcastColors.Primary
        // [PODCASTS-MODULE:END]
        FlussoSection.REDDIT -> FlussoColors.RedditPurple
    }

    val pulseTransition = rememberInfiniteTransition(label = "statusDotPulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(headerBg)
            .drawBehind {
                drawLine(
                    color = headerBorder,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Logo + App title (tap to scroll to top)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onScrollToTop
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(sectionAccent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RssFeed,
                        contentDescription = "Flusso2",
                        tint = when (activeSection) {
                            FlussoSection.SAVED -> Color(0xFFFACC15)
                            FlussoSection.INBOX -> FlussoColors.InboxBlueLight
                            // [PODCASTS-MODULE:BEGIN]
                            FlussoSection.PODCASTS -> PodcastColors.Light
                            // [PODCASTS-MODULE:END]
                            FlussoSection.REDDIT -> FlussoColors.RedditPurpleLight
                        },
                        modifier = Modifier.size(24.dp)
                    )
                }

                Text(
                    text = "Flusso2",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White
                )
            }

            // Section right-side status pill (tap scrolls to top; switching happens on Bottom Bar)
            AnimatedContent(
                targetState = activeSection,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                label = "headerStatusPill"
            ) { section ->
                when (section) {
                    FlussoSection.INBOX -> {
                        StatusDotPill(
                            label = if (inboxUnreadOnly) "Unread" else "All",
                            accent = FlussoColors.InboxBlueLight,
                            dotColor = FlussoColors.InboxBlue,
                            dotAlpha = pulseAlpha,
                            onClick = onScrollToTop
                        )
                    }
                    FlussoSection.SAVED -> {
                        StatusDotPill(
                            label = "Saved",
                            accent = Color(0xFFFACC15),
                            dotColor = FlussoColors.SavedAmber,
                            dotAlpha = 1f,
                            onClick = onScrollToTop
                        )
                    }
                    // [PODCASTS-MODULE:BEGIN]
                    FlussoSection.PODCASTS -> {
                        StatusDotPill(
                            label = "New",
                            accent = PodcastColors.Light,
                            dotColor = PodcastColors.Primary,
                            dotAlpha = pulseAlpha,
                            onClick = onScrollToTop
                        )
                    }
                    // [PODCASTS-MODULE:END]
                    FlussoSection.REDDIT -> {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(FlussoColors.RedditPurple.copy(alpha = 0.12f))
                                .border(1.dp, FlussoColors.RedditPurple.copy(alpha = 0.25f), CircleShape)
                                .clickable(onClick = onScrollToTop)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (redditSort == RedditSort.HOT) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = FlussoColors.RedditPurpleLight,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "TRENDING",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FlussoColors.RedditPurpleLight
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .alpha(pulseAlpha)
                                        .clip(CircleShape)
                                        .background(FlussoColors.RedditPurple)
                                )
                                Text(
                                    text = "NEW",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FlussoColors.RedditPurpleLight
                                )
                            }
                        }
                    }
                }
            }
        }

        // Collapsible Search & Filter Panel
        AnimatedVisibility(
            visible = isSearchOpen,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
            modifier = Modifier.onSizeChanged { onSearchDrawerHeightChanged(it.height) }
        ) {
            DisposableEffect(Unit) {
                onDispose { onSearchDrawerHeightChanged(0) }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(drawerBg)
                    .border(0.5.dp, headerBorder)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                var searchFieldValue by remember {
                    mutableStateOf(
                        TextFieldValue(
                            text = searchQuery,
                            selection = TextRange(searchQuery.length)
                        )
                    )
                }
                LaunchedEffect(searchQuery) {
                    if (searchQuery != searchFieldValue.text) {
                        searchFieldValue = TextFieldValue(
                            text = searchQuery,
                            selection = TextRange(searchQuery.length)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = FlussoColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchFieldValue.text.isEmpty()) {
                            Text(
                                text = when (activeSection) {
                                    FlussoSection.REDDIT -> "Search Reddit posts..."
                                    // [PODCASTS-MODULE:BEGIN]
                                    FlussoSection.PODCASTS -> "Cerca episodi podcast..."
                                    // [PODCASTS-MODULE:END]
                                    else -> "Search articles..."
                                },
                                color = FlussoColors.TextSecondary,
                                fontSize = 15.sp
                            )
                        }
                        BasicTextField(
                            value = searchFieldValue,
                            onValueChange = { next ->
                                searchFieldValue = next
                                if (next.text != searchQuery) {
                                    onSearchQueryChange(next.text)
                                }
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                            cursorBrush = SolidColor(FlussoColors.InboxBlue),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchFieldValue.text.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                searchFieldValue = TextFieldValue("")
                                onSearchQueryChange("")
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = FlussoColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Filter chips row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // [PODCASTS-MODULE:BEGIN]
                    if (activeSection == FlussoSection.PODCASTS) {
                        val podLabel = podcastOptions.find { it.first == selectedPodcastId }?.second ?: "Tutti i podcast"
                        SimpleFilterDropdownPill(
                            label = podLabel,
                            options = listOf("all" to "Tutti i podcast") + podcastOptions,
                            onSelect = onPodcastChange
                        )
                    } else /* [PODCASTS-MODULE:END] */ if (activeSection != FlussoSection.REDDIT) {
                        val selectedFeedTitle = feeds.find { it.id == selectedSourceId }?.title ?: "All Sources"
                        SimpleFilterDropdownPill(
                            label = selectedFeedTitle,
                            options = listOf("all" to "All Sources") + feeds.map { it.id to it.title },
                            onSelect = onSourceChange
                        )
                        EvidenzaDropdownPill(
                            selected = evidenzaFilter,
                            onSelect = onEvidenzaChange
                        )
                    } else {
                        val subLabel = if (selectedSubreddit == "all") "All Subreddits" else "r/$selectedSubreddit"
                        SimpleFilterDropdownPill(
                            label = subLabel,
                            options = listOf("all" to "All Subreddits") + subreddits.map { it.name to "r/${it.name}" },
                            onSelect = onSubredditChange
                        )
                    }
                }
            }
        }

        // Refresh Progress Banner
        AnimatedVisibility(visible = progress != null) {
            progress?.let { p ->
                val mb = String.format(Locale.US, "%.2f", p.bytesDownloaded / (1024f * 1024f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(drawerBg)
                        .border(0.5.dp, headerBorder)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = p.status,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFD1D5DB)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "$mb MB",
                            fontSize = 12.sp,
                            color = FlussoColors.TextSecondary
                        )
                        Text(
                            text = "${p.current} / ${p.total}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = /* [PODCASTS-MODULE:BEGIN] */ if (activeSection == FlussoSection.PODCASTS) PodcastColors.Light else /* [PODCASTS-MODULE:END] */ FlussoColors.InboxBlueLight
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusDotPill(
    label: String,
    accent: Color,
    dotColor: Color,
    dotAlpha: Float,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(dotColor.copy(alpha = 0.12f))
            .border(1.dp, dotColor.copy(alpha = 0.25f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .alpha(dotAlpha)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label.uppercase(Locale.ROOT),
            style = MaterialTheme.typography.labelSmall,
            color = accent
        )
    }
}

@Composable
private fun SimpleFilterDropdownPill(
    label: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(FlussoColors.PillSurface)
                .clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                color = Color(0xFFD1D5DB)
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = FlussoColors.TextMuted,
                modifier = Modifier.size(14.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = FlussoColors.PureBlack
        ) {
            options.forEach { (id, title) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 13.sp
                        )
                    },
                    onClick = {
                        onSelect(id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun EvidenzaDropdownPill(
    selected: EvidenzaFilter,
    onSelect: (EvidenzaFilter) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(FlussoColors.PillSurface)
                .clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = selected.label,
                fontSize = 12.sp,
                color = Color(0xFFD1D5DB)
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = FlussoColors.TextMuted,
                modifier = Modifier.size(14.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = FlussoColors.PureBlack
        ) {
            EvidenzaFilter.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.label,
                            color = Color.White,
                            fontSize = 13.sp
                        )
                    },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}
