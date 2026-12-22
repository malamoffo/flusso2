package com.flusso.app.features.podcasts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.flusso.app.features.podcasts.data.PodcastEntity
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.features.podcasts.data.PodcastSearchResult
import com.flusso.app.features.podcasts.data.PodcastSearchService
import com.flusso.app.features.podcasts.data.PodcastSource
import com.flusso.app.ui.theme.FlussoColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PodcastSearchDialog(
    subscribedPodcasts: List<PodcastEntity>,
    results: List<PodcastSearchResult>,
    isSearching: Boolean,
    searchError: String?,
    isAdding: Boolean,
    addError: String?,
    activeCategoryId: String? = null,
    categoryResults: List<PodcastSearchResult> = emptyList(),
    isLoadingCategory: Boolean = false,
    categoryError: String? = null,
    previewTarget: PodcastSearchResult? = null,
    previewPodcast: PodcastEntity? = null,
    previewEpisodes: List<PodcastEpisodeEntity> = emptyList(),
    isLoadingPreview: Boolean = false,
    onQueryChange: (String) -> Unit,
    onToggleCategory: (String) -> Unit = {},
    onOpenPreview: (PodcastSearchResult) -> Unit = {},
    onDismissPreview: () -> Unit = {},
    onAddResult: (PodcastSearchResult) -> Unit,
    onAddDirectUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val trimmed = query.trim()
    val isDirectUrl = trimmed.let { it.startsWith("http://", true) || it.startsWith("https://", true) }
    val isQueryActive = isDirectUrl || trimmed.length >= 2
    val subscribedKeys = remember(subscribedPodcasts) {
        subscribedPodcasts.map { PodcastSearchService.normalizeUrlKey(it.feedUrl) }.toSet()
    }
    val activeCategoryLabel = remember(activeCategoryId) {
        activeCategoryId?.let { id -> PodcastSearchService.PODCAST_CATEGORIES.firstOrNull { it.id == id }?.label }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xF5061610))
                .border(1.dp, PodcastColors.BarBorder, RoundedCornerShape(28.dp))
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(PodcastColors.Primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = PodcastColors.Light,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Cerca Podcast",
                            color = FlussoColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "APPLE PODCASTS · SPREAKER · RSS",
                            color = PodcastColors.Soft.copy(alpha = 0.8f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.7.sp
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Chiudi",
                        tint = FlussoColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    onQueryChange(it)
                },
                placeholder = { Text("Nome podcast o URL RSS...", color = FlussoColors.TextMuted, fontSize = 14.sp) },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = PodcastColors.Light, modifier = Modifier.size(18.dp))
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = PodcastColors.Light.copy(alpha = 0.7f),
                    unfocusedBorderColor = PodcastColors.BarBorder,
                    focusedContainerColor = Color.Black.copy(alpha = 0.45f),
                    unfocusedContainerColor = Color.Black.copy(alpha = 0.45f)
                ),
                modifier = Modifier.fillMaxWidth()
            )

            // Category tag pills below search box
            if (!isQueryActive) {
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 116.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PodcastSearchService.PODCAST_CATEGORIES.forEach { cat ->
                        val active = activeCategoryId == cat.id
                        Text(
                            text = cat.label,
                            color = if (active) Color(0xFFD1FAE5) else Color(0xFFD1D5DB),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (active) PodcastColors.Primary.copy(alpha = 0.28f)
                                    else Color.White.copy(alpha = 0.06f)
                                )
                                .border(
                                    1.dp,
                                    if (active) PodcastColors.Light.copy(alpha = 0.75f)
                                    else Color.White.copy(alpha = 0.12f),
                                    CircleShape
                                )
                                .clickable { onToggleCategory(cat.id) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (isDirectUrl) {
                val already = subscribedKeys.contains(PodcastSearchService.normalizeUrlKey(query))
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { onAddDirectUrl(trimmed) },
                    enabled = !isAdding && !already,
                    colors = ButtonDefaults.buttonColors(containerColor = PodcastColors.Deep),
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isAdding) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(if (already) Icons.Rounded.Check else Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (already) "Già seguito" else "Aggiungi da URL RSS", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            val errMsg = addError ?: searchError ?: if (!isQueryActive) categoryError else null
            if (!errMsg.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = errMsg, color = FlussoColors.ErrorRed, fontSize = 12.sp)
            }

            Spacer(modifier = Modifier.height(12.dp))

            when {
                isQueryActive && isSearching -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = PodcastColors.Light, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = "Ricerca su Apple Podcasts e Spreaker...",
                            color = PodcastColors.Soft,
                            fontSize = 12.sp
                        )
                    }
                }
                isQueryActive && results.isEmpty() -> {
                    Text(
                        text = if (isDirectUrl) {
                            "Premi il pulsante sopra per aggiungere questo feed RSS."
                        } else {
                            "Nessun podcast trovato."
                        },
                        color = FlussoColors.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp)
                    )
                }
                isQueryActive -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(results, key = { it.id }) { item ->
                            val already = subscribedKeys.contains(PodcastSearchService.normalizeUrlKey(item.feedUrl))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                                    .clickable { onOpenPreview(item) }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (!item.artworkUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = item.artworkUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(PodcastColors.Bg)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(PodcastColors.Primary.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Headphones, contentDescription = null, tint = PodcastColors.Light)
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.author.isNotBlank()) {
                                        Text(
                                            text = item.author,
                                            color = FlussoColors.TextSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(top = 4.dp)
                                    ) {
                                        item.sources.forEach { src ->
                                            val badgeColor = if (src == PodcastSource.APPLE) PodcastColors.Light else PodcastColors.Teal
                                            Text(
                                                text = src.label.uppercase(),
                                                color = badgeColor,
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(badgeColor.copy(alpha = 0.14f))
                                                    .border(0.5.dp, badgeColor.copy(alpha = 0.35f), CircleShape)
                                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (already) PodcastColors.Primary.copy(alpha = 0.2f)
                                            else PodcastColors.Deep
                                        )
                                        .clickable(enabled = !already && !isAdding) { onAddResult(item) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (already) Icons.Rounded.Check else Icons.Rounded.Add,
                                        contentDescription = if (already) "Già seguito" else "Aggiungi",
                                        tint = if (already) PodcastColors.Soft else Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                activeCategoryId != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = (activeCategoryLabel ?: "").uppercase(),
                                color = PodcastColors.Soft,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "Chiudi",
                                color = FlussoColors.TextSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.clickable { onToggleCategory(activeCategoryId) }
                            )
                        }
                        when {
                            isLoadingCategory -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(color = PodcastColors.Light, modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                                    Text(
                                        text = "Caricamento ${activeCategoryLabel ?: ""}...",
                                        color = PodcastColors.Soft,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            categoryResults.isEmpty() -> {
                                Text(
                                    text = "Nessun podcast trovato per questa categoria.",
                                    color = FlussoColors.TextMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(vertical = 20.dp)
                                )
                            }
                            else -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    categoryResults.chunked(3).forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowItems.forEach { item ->
                                                val already = subscribedKeys.contains(
                                                    PodcastSearchService.normalizeUrlKey(item.feedUrl)
                                                )
                                                CategoryThumbnailTile(
                                                    item = item,
                                                    isSubscribed = already,
                                                    onClick = { onOpenPreview(item) },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            repeat(3 - rowItems.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        text = "Scrivi il titolo di un podcast, incolla un feed RSS oppure seleziona una categoria qui sopra per esplorare i più popolari.",
                        color = FlussoColors.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 18.dp, horizontal = 6.dp)
                    )
                }
            }
        }
    }

    if (previewPodcast != null && previewTarget != null) {
        val already = subscribedKeys.contains(PodcastSearchService.normalizeUrlKey(previewTarget.feedUrl))
        PodcastInfoDialog(
            podcast = previewPodcast,
            latestEpisodes = previewEpisodes,
            isSubscribedMode = false,
            isSubscribed = already,
            isSubscribing = isAdding,
            isLoadingPreview = isLoadingPreview,
            subscribedPodcasts = subscribedPodcasts,
            onDismiss = onDismissPreview,
            onSubscribe = { onAddResult(previewTarget) },
            onSelectRelated = onOpenPreview
        )
    }
}

@Composable
private fun CategoryThumbnailTile(
    item: PodcastSearchResult,
    isSubscribed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var imgFailed by remember(item.artworkUrl) { mutableStateOf(false) }

    Column(
        modifier = modifier.clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(PodcastColors.Bg)
                .border(1.dp, PodcastColors.Light.copy(alpha = 0.22f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (!item.artworkUrl.isNullOrBlank() && !imgFailed) {
                AsyncImage(
                    model = item.artworkUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    onError = { imgFailed = true },
                    modifier = Modifier.matchParentSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = PodcastColors.Light.copy(alpha = 0.75f),
                    modifier = Modifier.size(28.dp)
                )
            }
            if (isSubscribed) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(PodcastColors.Primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Già iscritto",
                        tint = Color(0xFF04170F),
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
        Text(
            text = item.title,
            color = Color(0xFFE5E7EB),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
