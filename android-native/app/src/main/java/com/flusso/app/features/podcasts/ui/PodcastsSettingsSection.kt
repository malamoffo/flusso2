package com.flusso.app.features.podcasts.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.flusso.app.features.podcasts.data.PodcastEntity
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.features.podcasts.data.PodcastParser
import com.flusso.app.features.podcasts.data.PodcastRepository
import com.flusso.app.features.podcasts.data.PodcastSearchResult
import com.flusso.app.features.podcasts.data.PodcastSearchService
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.util.BrowserHelper
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PodcastsImportOptionTile(
    isImportingOpml: Boolean = false,
    onImportOpmlXml: (String) -> Unit,
    onLaunched: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val opmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { xml ->
                if (xml.isNotBlank()) onImportOpmlXml(xml)
            }
        }
        onLaunched()
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .border(1.dp, PodcastColors.Light.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .clickable(enabled = !isImportingOpml) {
                opmlLauncher.launch(arrayOf("text/xml", "application/xml", "text/x-opml", "application/octet-stream", "*/*"))
            }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (isImportingOpml) {
            CircularProgressIndicator(
                color = PodcastColors.Light,
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Headphones,
                contentDescription = null,
                tint = PodcastColors.Soft,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = if (isImportingOpml) "Import..." else "OPML\n(Podcast)",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            lineHeight = 14.sp
        )
    }
}

@Composable
fun PodcastsExportOptionTile(
    podcasts: List<PodcastEntity>,
    onLaunched: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val opmlSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/xml")
    ) { uri ->
        if (uri != null) {
            val xml = PodcastSearchService.buildOpml(podcasts)
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(xml) }
            }
        }
        onLaunched()
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .border(1.dp, PodcastColors.Light.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .clickable { opmlSaveLauncher.launch("flusso2-podcasts.opml") }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Headphones,
            contentDescription = null,
            tint = PodcastColors.Soft,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = "OPML\n(Podcast)",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            lineHeight = 14.sp
        )
    }
}

@Composable
fun PodcastsSettingsAccordion(
    podcasts: List<PodcastEntity>,
    allEpisodes: List<PodcastEpisodeEntity>,
    isAdding: Boolean = false,
    onRemovePodcast: (String) -> Unit,
    onAddPodcast: ((PodcastSearchResult) -> Unit)? = null,
    onSelectEpisode: (PodcastEpisodeEntity) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var selectedPodcastId by remember { mutableStateOf<String?>(null) }
    var relatedPreviewTarget by remember { mutableStateOf<PodcastSearchResult?>(null) }
    var relatedPreviewPodcast by remember { mutableStateOf<PodcastEntity?>(null) }
    var relatedPreviewEpisodes by remember { mutableStateOf<List<PodcastEpisodeEntity>>(emptyList()) }
    var isLoadingRelatedPreview by remember { mutableStateOf(false) }
    val selectedPodcast = selectedPodcastId?.let { id -> podcasts.firstOrNull { it.id == id } }
    val subscribedKeys = remember(podcasts) {
        podcasts.map { PodcastSearchService.normalizeUrlKey(it.feedUrl) }.toSet()
    }
    val sortedPodcasts = remember(podcasts, allEpisodes) {
        val latestByPod = HashMap<String, Long>()
        for (ep in allEpisodes) {
            val prev = latestByPod[ep.podcastId] ?: 0L
            if (ep.pubDate > prev) latestByPod[ep.podcastId] = ep.pubDate
        }
        podcasts.sortedWith(
            compareByDescending<PodcastEntity> {
                maxOf(latestByPod[it.id] ?: 0L, it.lastEpisodePubDate ?: 0L)
            }.thenBy { it.title.lowercase(Locale.ROOT) }
        )
    }

    fun openRelatedPreview(item: PodcastSearchResult) {
        val existingSub = podcasts.firstOrNull {
            PodcastSearchService.normalizeUrlKey(it.feedUrl) == PodcastSearchService.normalizeUrlKey(item.feedUrl)
        }
        if (existingSub != null) {
            relatedPreviewTarget = null
            relatedPreviewPodcast = null
            relatedPreviewEpisodes = emptyList()
            selectedPodcastId = existingSub.id
            return
        }
        selectedPodcastId = null
        relatedPreviewTarget = item
        val src = if (item.sources.any { it.name.equals("APPLE", true) }) "apple" else "spreaker"
        relatedPreviewPodcast = PodcastEntity(
            id = item.id,
            title = item.title,
            author = item.author,
            feedUrl = item.feedUrl,
            websiteUrl = null,
            artworkUrl = item.artworkUrl,
            description = item.description,
            source = src,
            lastFetched = null
        )
        relatedPreviewEpisodes = emptyList()
        isLoadingRelatedPreview = true
        scope.launch {
            runCatching {
                val fetched = com.flusso.app.data.network.FlussoHttpClient.fetchText(item.feedUrl, isRss = true)
                val parsed = PodcastParser.parseRss(fetched.body, item.feedUrl)
                parsed.podcast.copy(
                    id = item.id,
                    title = parsed.podcast.title.ifBlank { item.title },
                    author = parsed.podcast.author.ifBlank { item.author },
                    artworkUrl = parsed.podcast.artworkUrl ?: item.artworkUrl,
                    description = parsed.podcast.description ?: item.description,
                    source = src
                ) to parsed.episodes.sortedByDescending { it.pubDate }.take(10)
            }.onSuccess { (pod, eps) ->
                if (relatedPreviewTarget?.feedUrl == item.feedUrl) {
                    relatedPreviewPodcast = pod
                    relatedPreviewEpisodes = eps
                    isLoadingRelatedPreview = false
                }
            }.onFailure {
                if (relatedPreviewTarget?.feedUrl == item.feedUrl) {
                    isLoadingRelatedPreview = false
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, Color(0xFF1F2937), RoundedCornerShape(18.dp))
            .background(Color.Black)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF111827).copy(alpha = 0.65f))
                .clickable { expanded = !expanded }
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = PodcastColors.Soft,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "PODCASTS (${podcasts.size})",
                    color = PodcastColors.Soft,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = Color(0xFF6B7280)
            )
        }

        AnimatedVisibility(visible = expanded) {
            val platformContext = LocalPlatformContext.current
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (sortedPodcasts.isEmpty()) {
                    Text(
                        text = "Nessun podcast aggiunto.",
                        color = Color(0xFF6B7280),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(8.dp)
                    )
                } else {
                    sortedPodcasts.chunked(3).forEach { rowPods ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowPods.forEach { pod ->
                                var thumbFailed by remember(pod.artworkUrl) { mutableStateOf(false) }
                                val thumbRequest = remember(pod.artworkUrl, platformContext) {
                                    pod.artworkUrl?.takeIf { it.startsWith("http", true) }?.let { url ->
                                        ImageRequest.Builder(platformContext)
                                            .data(url)
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .diskCachePolicy(CachePolicy.ENABLED)
                                            .build()
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { selectedPodcastId = pod.id }
                                        .padding(4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(PodcastColors.Bg)
                                            .border(1.dp, PodcastColors.Light.copy(alpha = 0.25f), RoundedCornerShape(12.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (thumbRequest != null && !thumbFailed) {
                                            AsyncImage(
                                                model = thumbRequest,
                                                contentDescription = pod.title,
                                                contentScale = ContentScale.Crop,
                                                onError = { thumbFailed = true },
                                                modifier = Modifier.matchParentSize()
                                            )
                                        } else {
                                            Icon(
                                                Icons.Rounded.Headphones,
                                                contentDescription = null,
                                                tint = PodcastColors.Light.copy(alpha = 0.8f),
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = pod.title,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 14.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (pod.author.isNotBlank()) {
                                        Text(
                                            text = pod.author,
                                            color = FlussoColors.TextSecondary,
                                            fontSize = 9.5.sp,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            repeat(3 - rowPods.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (selectedPodcast != null) {
        val localEpisodes = remember(selectedPodcast.id, allEpisodes) {
            allEpisodes
                .filter { it.podcastId == selectedPodcast.id }
                .sortedByDescending { it.pubDate }
        }
        PodcastInfoDialog(
            podcast = selectedPodcast,
            latestEpisodes = localEpisodes,
            isSubscribedMode = true,
            isSubscribed = true,
            subscribedPodcasts = podcasts,
            onDismiss = { selectedPodcastId = null },
            onRemovePodcast = {
                onRemovePodcast(selectedPodcast.id)
                selectedPodcastId = null
            },
            onSelectEpisode = { ep ->
                selectedPodcastId = null
                onSelectEpisode(ep)
            },
            onSelectRelated = { rel -> openRelatedPreview(rel) }
        )
    } else if (relatedPreviewPodcast != null && relatedPreviewTarget != null) {
        val target = relatedPreviewTarget!!
        val already = subscribedKeys.contains(PodcastSearchService.normalizeUrlKey(target.feedUrl))
        PodcastInfoDialog(
            podcast = relatedPreviewPodcast!!,
            latestEpisodes = relatedPreviewEpisodes,
            isSubscribedMode = false,
            isSubscribed = already,
            isSubscribing = isAdding,
            isLoadingPreview = isLoadingRelatedPreview,
            subscribedPodcasts = podcasts,
            onDismiss = {
                relatedPreviewTarget = null
                relatedPreviewPodcast = null
                relatedPreviewEpisodes = emptyList()
            },
            onSubscribe = {
                onAddPodcast?.invoke(target)
                relatedPreviewTarget = null
                relatedPreviewPodcast = null
                relatedPreviewEpisodes = emptyList()
            },
            onSelectRelated = { rel -> openRelatedPreview(rel) }
        )
    }
}

@Composable
fun PodcastDetailDialogHost(
    podcastId: String?,
    podcasts: List<PodcastEntity>,
    allEpisodes: List<PodcastEpisodeEntity>,
    isAdding: Boolean = false,
    onDismiss: () -> Unit,
    onRemovePodcast: (String) -> Unit,
    onAddPodcast: ((PodcastSearchResult) -> Unit)? = null,
    onSelectEpisode: (PodcastEpisodeEntity) -> Unit = {}
) {
    if (podcastId == null) return
    val scope = rememberCoroutineScope()
    var overridePodcastId by remember(podcastId) { mutableStateOf<String?>(null) }
    var relatedPreviewTarget by remember(podcastId) { mutableStateOf<PodcastSearchResult?>(null) }
    var relatedPreviewPodcast by remember(podcastId) { mutableStateOf<PodcastEntity?>(null) }
    var relatedPreviewEpisodes by remember(podcastId) { mutableStateOf<List<PodcastEpisodeEntity>>(emptyList()) }
    var isLoadingRelatedPreview by remember(podcastId) { mutableStateOf(false) }

    val effectiveId = overridePodcastId ?: podcastId
    val selectedPodcast = podcasts.firstOrNull { it.id == effectiveId }
    val subscribedKeys = remember(podcasts) {
        podcasts.map { PodcastSearchService.normalizeUrlKey(it.feedUrl) }.toSet()
    }

    fun openRelatedPreview(item: PodcastSearchResult) {
        val existingSub = podcasts.firstOrNull {
            PodcastSearchService.normalizeUrlKey(it.feedUrl) == PodcastSearchService.normalizeUrlKey(item.feedUrl)
        }
        if (existingSub != null) {
            relatedPreviewTarget = null
            relatedPreviewPodcast = null
            relatedPreviewEpisodes = emptyList()
            overridePodcastId = existingSub.id
            return
        }
        relatedPreviewTarget = item
        val src = if (item.sources.any { it.name.equals("APPLE", true) }) "apple" else "spreaker"
        relatedPreviewPodcast = PodcastEntity(
            id = item.id,
            title = item.title,
            author = item.author,
            feedUrl = item.feedUrl,
            websiteUrl = null,
            artworkUrl = item.artworkUrl,
            description = item.description,
            source = src,
            lastFetched = null
        )
        relatedPreviewEpisodes = emptyList()
        isLoadingRelatedPreview = true
        scope.launch {
            runCatching {
                val fetched = com.flusso.app.data.network.FlussoHttpClient.fetchText(item.feedUrl, isRss = true)
                val parsed = PodcastParser.parseRss(fetched.body, item.feedUrl)
                parsed.podcast.copy(
                    id = item.id,
                    title = parsed.podcast.title.ifBlank { item.title },
                    author = parsed.podcast.author.ifBlank { item.author },
                    artworkUrl = parsed.podcast.artworkUrl ?: item.artworkUrl,
                    description = parsed.podcast.description ?: item.description,
                    source = src
                ) to parsed.episodes.sortedByDescending { it.pubDate }.take(10)
            }.onSuccess { (pod, eps) ->
                if (relatedPreviewTarget?.feedUrl == item.feedUrl) {
                    relatedPreviewPodcast = pod
                    relatedPreviewEpisodes = eps
                    isLoadingRelatedPreview = false
                }
            }.onFailure {
                if (relatedPreviewTarget?.feedUrl == item.feedUrl) {
                    isLoadingRelatedPreview = false
                }
            }
        }
    }

    if (relatedPreviewPodcast != null && relatedPreviewTarget != null) {
        val target = relatedPreviewTarget!!
        val already = subscribedKeys.contains(PodcastSearchService.normalizeUrlKey(target.feedUrl))
        PodcastInfoDialog(
            podcast = relatedPreviewPodcast!!,
            latestEpisodes = relatedPreviewEpisodes,
            isSubscribedMode = false,
            isSubscribed = already,
            isSubscribing = isAdding,
            isLoadingPreview = isLoadingRelatedPreview,
            subscribedPodcasts = podcasts,
            onDismiss = {
                relatedPreviewTarget = null
                relatedPreviewPodcast = null
                relatedPreviewEpisodes = emptyList()
                onDismiss()
            },
            onSubscribe = {
                onAddPodcast?.invoke(target)
                relatedPreviewTarget = null
                relatedPreviewPodcast = null
                relatedPreviewEpisodes = emptyList()
                onDismiss()
            },
            onSelectRelated = { rel -> openRelatedPreview(rel) }
        )
    } else if (selectedPodcast != null) {
        val localEpisodes = remember(selectedPodcast.id, allEpisodes) {
            allEpisodes
                .filter { it.podcastId == selectedPodcast.id }
                .sortedByDescending { it.pubDate }
        }
        PodcastInfoDialog(
            podcast = selectedPodcast,
            latestEpisodes = localEpisodes,
            isSubscribedMode = true,
            isSubscribed = true,
            subscribedPodcasts = podcasts,
            onDismiss = onDismiss,
            onRemovePodcast = {
                onRemovePodcast(selectedPodcast.id)
                onDismiss()
            },
            onSelectEpisode = { ep ->
                onDismiss()
                onSelectEpisode(ep)
            },
            onSelectRelated = { rel -> openRelatedPreview(rel) }
        )
    }
}


/**
 * Detail dialog for both subscribed podcasts (`isSubscribedMode = true`) and search/related
 * previews (`isSubscribedMode = false`).
 *
 * Key invariants for future maintainers / AI agents:
 * - In subscribed mode, loads the cached latest-10 episodes from `podcast_recent_cache` immediately
 *   for instant offline display, refreshes silently in the background via
 *   [PodcastRepository.refreshPodcastRecentCache], and keeps cached rows visible on error
 *   (`remoteError = "offline_cached"` with a `RIPROVA` action).
 * - Clicking ANY episode in subscribed mode ALWAYS calls `onSelectEpisode` (passing the live DB
 *   match when available, or the enriched cached episode otherwise) so the full episode card opens
 *   in-app in the Podcasts section — never launching an external browser page.
 * - Remember to include `podcast.id` in `remember` keys so switching between related podcasts resets
 *   all transient dialog state properly.
 */
@Composable
fun PodcastInfoDialog(
    podcast: PodcastEntity,
    latestEpisodes: List<PodcastEpisodeEntity>,
    isSubscribedMode: Boolean = true,
    isSubscribed: Boolean = true,
    isSubscribing: Boolean = false,
    isLoadingPreview: Boolean = false,
    subscribedPodcasts: List<PodcastEntity> = emptyList(),
    onDismiss: () -> Unit,
    onRemovePodcast: () -> Unit = {},
    onSubscribe: () -> Unit = {},
    onSelectEpisode: (PodcastEpisodeEntity) -> Unit = {},
    onSelectRelated: ((PodcastSearchResult) -> Unit)? = null
) {
    val context = LocalContext.current
    var confirmDelete by remember(podcast.id) { mutableStateOf(false) }
    var imageFailed by remember(podcast.id) { mutableStateOf(false) }
    var related by remember(podcast.feedUrl) { mutableStateOf<List<PodcastSearchResult>>(emptyList()) }
    var isLoadingRelated by remember(podcast.feedUrl) { mutableStateOf(false) }
    var remoteEpisodes by remember(podcast.id, podcast.feedUrl, isSubscribedMode) { mutableStateOf<List<PodcastEpisodeEntity>>(emptyList()) }
    var isLoadingRemote by remember(podcast.id, podcast.feedUrl, isSubscribedMode) { mutableStateOf(isSubscribedMode && podcast.feedUrl.isNotBlank()) }
    var remoteError by remember(podcast.id, podcast.feedUrl, isSubscribedMode) { mutableStateOf<String?>(null) }
    var remoteReloadKey by remember(podcast.id, podcast.feedUrl, isSubscribedMode) { mutableStateOf(0) }
    val subscribedKeys = remember(subscribedPodcasts) {
        subscribedPodcasts.map { PodcastSearchService.normalizeUrlKey(it.feedUrl) }.toSet()
    }

    val appContext = context.applicationContext
    val db = remember(appContext) {
        com.flusso.app.features.podcasts.data.PodcastDatabase.getInstance(appContext)
    }

    LaunchedEffect(podcast.id, podcast.feedUrl, isSubscribedMode, remoteReloadKey) {
        if (!isSubscribedMode || podcast.feedUrl.isBlank()) {
            remoteEpisodes = emptyList()
            isLoadingRemote = false
            remoteError = null
            return@LaunchedEffect
        }
        remoteError = null
        // 1. Show cached latest-10 episodes immediately (instant + offline-ready)
        val cached = runCatching {
            PodcastRepository.getCachedEpisodesForPodcast(db = db, podcastId = podcast.id, limit = 10)
        }.getOrDefault(emptyList())
        if (cached.isNotEmpty() && remoteEpisodes.isEmpty()) {
            remoteEpisodes = cached
        }
        isLoadingRemote = remoteEpisodes.isEmpty()

        // 2. Refresh metadata from source in background and persist to cache on success
        val fetchedResult = runCatching {
            PodcastRepository.refreshPodcastRecentCache(
                db = db,
                podcast = podcast,
                limit = 10,
                appContext = appContext,
                force = remoteReloadKey > 0
            )
        }
        fetchedResult.onSuccess { eps ->
            if (eps.isNotEmpty()) {
                remoteEpisodes = eps
                remoteError = null
            } else if (remoteEpisodes.isEmpty()) {
                remoteEpisodes = emptyList()
            }
        }.onFailure {
            if (remoteEpisodes.isEmpty()) {
                remoteError = "Impossibile caricare gli episodi dalla fonte."
            } else {
                // Keep cached episodes visible silently when offline or source fails
                remoteError = "offline_cached"
            }
        }
        isLoadingRemote = false
    }

    LaunchedEffect(podcast.feedUrl, podcast.title) {
        isLoadingRelated = true
        related = runCatching {
            PodcastSearchService.fetchRelatedPodcasts(
                title = podcast.title,
                author = podcast.author,
                feedUrl = podcast.feedUrl,
                description = podcast.description.orEmpty()
            )
        }.getOrDefault(emptyList())
        isLoadingRelated = false
    }

    val displayedEpisodes = if (isSubscribedMode) remoteEpisodes else latestEpisodes
    val effectiveLoadingEpisodes = if (isSubscribedMode) isLoadingRemote else isLoadingPreview

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF0A0D0C))
                .border(1.dp, PodcastColors.Light.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Headphones,
                        contentDescription = null,
                        tint = PodcastColors.Light,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "DETTAGLI PODCAST",
                        color = PodcastColors.Soft,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Chiudi",
                        tint = Color(0xFF9CA3AF),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.08f))
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    val platformContext = LocalPlatformContext.current
                    val coverRequest = remember(podcast.artworkUrl, platformContext) {
                        podcast.artworkUrl?.takeIf { it.startsWith("http", true) }?.let { url ->
                            ImageRequest.Builder(platformContext)
                                .data(url)
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .build()
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.6f))
                            .border(1.dp, PodcastColors.Light.copy(alpha = 0.30f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (coverRequest != null && !imageFailed) {
                            AsyncImage(
                                model = coverRequest,
                                contentDescription = podcast.title,
                                contentScale = ContentScale.Crop,
                                onError = { imageFailed = true },
                                modifier = Modifier.matchParentSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = PodcastColors.Light,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = podcast.title,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 20.sp
                        )
                        if (podcast.author.isNotBlank()) {
                            Text(
                                text = podcast.author,
                                color = PodcastColors.Soft,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = podcast.source.uppercase(Locale.ROOT),
                                color = PodcastColors.Soft,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(PodcastColors.Primary.copy(alpha = 0.16f))
                                    .border(1.dp, PodcastColors.Light.copy(alpha = 0.3f), CircleShape)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                            podcast.lastFetched?.let { ts ->
                                Text(
                                    text = "Agg. ${formatShortDate(ts)}",
                                    color = FlussoColors.TextMuted,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }

                if (!podcast.description.isNullOrBlank()) {
                    Text(
                        text = podcast.description,
                        color = Color(0xFFD1D5DB),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                } else if (isLoadingPreview) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = PodcastColors.Light,
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.5.dp
                        )
                        Text(
                            text = "Caricamento descrizione...",
                            color = PodcastColors.Soft.copy(alpha = 0.75f),
                            fontSize = 12.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!podcast.websiteUrl.isNullOrBlank()) {
                        Button(
                            onClick = { BrowserHelper.openInAppBrowser(context, podcast.websiteUrl) },
                            colors = ButtonDefaults.buttonColors(containerColor = PodcastColors.Deep),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Apri pagina", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (isSubscribedMode) {
                        OutlinedButton(
                            onClick = {
                                if (confirmDelete) onRemovePodcast() else confirmDelete = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (confirmDelete) Color(0xFFDC2626) else Color.Transparent,
                                contentColor = if (confirmDelete) Color.White else Color(0xFFD1D5DB)
                            )
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (confirmDelete) "Conferma" else "Rimuovi", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Button(
                            onClick = onSubscribe,
                            enabled = !isSubscribed && !isSubscribing,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSubscribed) PodcastColors.Primary.copy(alpha = 0.25f) else PodcastColors.Deep
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = if (podcast.websiteUrl.isNullOrBlank()) Modifier.fillMaxWidth() else Modifier
                        ) {
                            if (isSubscribing) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Iscrizione...", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            } else {
                                Icon(
                                    imageVector = if (isSubscribed) Icons.Rounded.Check else Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (isSubscribed) "Già iscritto" else "Iscriviti",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.08f))
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ULTIMI 10 EPISODI (${displayedEpisodes.size})",
                        color = PodcastColors.Soft,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    if (isSubscribedMode && remoteError == "offline_cached") {
                        Text(
                            text = "RIPROVA",
                            color = PodcastColors.Soft,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PodcastColors.Primary.copy(alpha = 0.18f))
                                .border(1.dp, PodcastColors.Light.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                .clickable { remoteReloadKey++ }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                if (effectiveLoadingEpisodes && displayedEpisodes.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = PodcastColors.Light,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Caricamento episodi dalla fonte...",
                            color = PodcastColors.Soft,
                            fontSize = 12.sp
                        )
                    }
                } else if (isSubscribedMode && remoteError != null && remoteError != "offline_cached" && displayedEpisodes.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x337F1D1D))
                            .border(1.dp, Color(0x55EF4444), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = remoteError.orEmpty(),
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "RIPROVA",
                            color = PodcastColors.Soft,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(PodcastColors.Primary.copy(alpha = 0.22f))
                                .border(1.dp, PodcastColors.Light.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                .clickable { remoteReloadKey++ }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                } else if (displayedEpisodes.isEmpty()) {
                    Text(
                        text = "Nessun episodio disponibile.",
                        color = FlussoColors.TextMuted,
                        fontSize = 12.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        displayedEpisodes.forEach { ep ->
                            val dur = remember(ep.durationSec) { PodcastParser.formatDuration(ep.durationSec) }
                            val localMatch = remember(ep.id, ep.audioUrl, latestEpisodes, isSubscribedMode) {
                                if (!isSubscribedMode) null
                                else latestEpisodes.firstOrNull { loc ->
                                    loc.id == ep.id || (!ep.audioUrl.isNullOrBlank() && loc.audioUrl == ep.audioUrl)
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.04f))
                                    .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (isSubscribedMode) {
                                            val targetEpisode = localMatch ?: ep.copy(
                                                podcastId = podcast.id,
                                                podcastTitle = ep.podcastTitle.ifBlank { podcast.title },
                                                artworkUrl = ep.artworkUrl?.takeIf { it.isNotBlank() } ?: podcast.artworkUrl
                                            )
                                            onSelectEpisode(targetEpisode)
                                        } else {
                                            val url = ep.episodeUrl ?: ep.audioUrl
                                            if (!url.isNullOrBlank()) {
                                                BrowserHelper.openInAppBrowser(context, url)
                                            }
                                        }
                                    }
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = ep.title,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 16.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = formatShortDate(ep.pubDate),
                                            color = FlussoColors.TextMuted,
                                            fontSize = 10.sp
                                        )
                                        if (dur.isNotEmpty()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Schedule,
                                                    contentDescription = null,
                                                    tint = PodcastColors.Soft,
                                                    modifier = Modifier.size(10.dp)
                                                )
                                                Text(
                                                    text = dur,
                                                    color = PodcastColors.Soft,
                                                    fontSize = 10.sp
                                                )
                                            }
                                        }
                                    }
                                    if (isSubscribedMode && localMatch != null) {
                                        Text(
                                            text = if (localMatch.isRead) "READ" else "NEW",
                                            color = if (localMatch.isRead) Color(0xFF9CA3AF) else PodcastColors.Soft,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(
                                                    if (localMatch.isRead) Color.White.copy(alpha = 0.08f)
                                                    else PodcastColors.Primary.copy(alpha = 0.18f)
                                                )
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Similar / recommended podcasts grid below latest episodes
                if (isLoadingRelated || related.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color.White.copy(alpha = 0.08f))
                    )
                    Text(
                        text = "PODCAST SIMILI",
                        color = PodcastColors.Soft,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    if (isLoadingRelated && related.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                color = PodcastColors.Light,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Ricerca podcast simili...",
                                color = PodcastColors.Soft,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            related.chunked(3).forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowItems.forEach { rel ->
                                        val already = subscribedKeys.contains(
                                            PodcastSearchService.normalizeUrlKey(rel.feedUrl)
                                        )
                                        RelatedPodcastTile(
                                            item = rel,
                                            isSubscribed = already,
                                            onClick = { onSelectRelated?.invoke(rel) },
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
    }
}

@Composable
private fun RelatedPodcastTile(
    item: PodcastSearchResult,
    isSubscribed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var imgFailed by remember(item.artworkUrl) { mutableStateOf(false) }
    Column(
        modifier = modifier.clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(PodcastColors.Bg)
                .border(1.dp, PodcastColors.Light.copy(alpha = 0.22f), RoundedCornerShape(12.dp)),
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
                    modifier = Modifier.size(24.dp)
                )
            }
            if (isSubscribed) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(PodcastColors.Primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Già iscritto",
                        tint = Color(0xFF04170F),
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
        Text(
            text = item.title,
            color = Color(0xFFE5E7EB),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatShortDate(ts: Long): String =
    SimpleDateFormat("dd MMM yyyy", Locale.ITALIAN).format(Date(ts))
