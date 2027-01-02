package com.flusso.app.features.podcasts.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionError
import com.flusso.app.MainActivity
import com.flusso.app.R
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.network.FlussoHttpClient
import com.flusso.app.features.podcasts.data.DismissedPodcastEpisodeEntity
import com.flusso.app.features.podcasts.data.PodcastDatabase
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.features.podcasts.data.PodcastRepository
import com.flusso.app.features.podcasts.data.isEpisodeNearlyCompleted
import com.flusso.app.features.podcasts.data.toEpisodeEntity
import com.flusso.app.features.podcasts.ui.PodcastPlaybackState
import com.flusso.app.widget.FlussoLatestWidgetProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Application-scoped podcast playback engine powered by Media3 [ExoPlayer] and
 * integrated with [PodcastPlaybackService] ([MediaLibraryService]) for background playback,
 * system media notifications, lockscreen controls, and Android Auto.
 *
 * Architecture & invariants for future maintainers / AI agents:
 * - **Library tree (Android Auto)**:
 *   - `ROOT_ID` (`"root"`): exposes three browsable folders with live DB-backed counts:
 *     - `NODE_QUEUE` (`"auto_queue"`): unread/queued + active episodes from `podcast_episodes`.
 *     - `NODE_RECENT` (`"auto_recent"`): latest 10 published episodes across subscribed shows,
 *       served **cache-first** from `podcast_recent_cache` (offline safe) and refreshed silently
 *       in the background when older than 5 minutes (guarded by an `AtomicBoolean`).
 *     - `NODE_ARTICLES` (`"auto_articles"`): unread RSS articles synthesized via Android TTS into
 *       cached seekable WAV files played through ExoPlayer; marked read once playback starts.
 * - **Artwork URIs**: Every playable `MediaItem` maps artwork through
 *   [PodcastArtworkProvider] (`content://com.flusso.app.podcast.artwork/...`) with fallback to
 *   the parent podcast/feed cover. Blank `artworkUrl` values must use `takeIf { it.isNotBlank() }`.
 *   Do **NOT** set `artworkUri` on root-level browsable tabs (`NODE_QUEUE`, `NODE_RECENT`,
 *   `NODE_ARTICLES`): Android Auto tints tab icons as monochrome alpha masks, so opaque covers
 *   render as solid white rounded squares above the tab text.
 * - **Article vs Podcast isolation**: Article items use `PREFIX_ARTICLE` (`"article:"`) and
 *   `EXTRA_IS_ARTICLE = true`. [extractEpisodeId] always returns `null` for articles so podcast
 *   completion/deletion/position-persistence logic never touches them.
 * - **Progress extras**: Android Auto playback bars use both `android.media.extra.PLAYBACK_STATUS`
 *   and `androidx.media.MediaItem.Extras.COMPLETION_PERCENTAGE` (Double in `0.0..1.0`).
 * - **Voice search & playback resumption**:
 *   - `onSearch` / `onGetSearchResult` merge DB rows, `podcast_recent_cache`, and unread articles.
 *   - `onSetMediaItems` supports `requestMetadata.searchQuery` for voice-initiated playback.
 *   - `onPlaybackResumption` returns a failed future (`UnsupportedOperationException`) when empty
 *     and avoids side effects when `isForPlayback == false`.
 * - **Audio focus & call interruptions**: ExoPlayer handles focus loss; transient call pauses
 *   are tracked to auto-resume cleanly once audio focus returns.
 * - **State persistence**: Previous track position is persisted when switching tracks or loading
 *   externally (`syncStateFromExternalLoad`). Podcast read/unread status is NEVER changed on play.
 */
@OptIn(UnstableApi::class)
object PodcastPlaybackManager {
    const val ROOT_ID = "root"
    const val NODE_QUEUE = "auto_queue"
    const val NODE_RECENT = "auto_recent"
    const val NODE_ARTICLES = "auto_articles"

    private const val PREFIX_QUEUE = "queue:"
    private const val PREFIX_RECENT = "recent:"
    private const val PREFIX_ARTICLE = "article:"
    private const val EXTRA_EPISODE_ID = "flusso_episode_id"
    private const val EXTRA_SOURCE_LIST = "flusso_source_list"
    const val EXTRA_IS_ARTICLE = "flusso_is_article"
    const val EXTRA_ARTICLE_ID = "flusso_article_id"
    private const val PREFS_NAME = "flusso_podcasts_playback"
    private const val KEY_LAST_EPISODE_ID = "last_episode_id"
    private const val KEY_LAST_POSITION_SEC = "last_position_sec"

    private const val SKIP_INCREMENT_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val speedSteps = listOf(1.0f, 1.25f, 1.5f, 2.0f)

    private var appContext: Context? = null
    private var exoPlayer: ExoPlayer? = null
    private var librarySession: MediaLibraryService.MediaLibrarySession? = null

    private val episodeCache: MutableMap<String, PodcastEpisodeEntity> =
        Collections.synchronizedMap(object : LinkedHashMap<String, PodcastEpisodeEntity>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PodcastEpisodeEntity>?): Boolean {
                return size > 100
            }
        })
    private val completedIds = Collections.synchronizedSet(HashSet<String>())

    private var currentTrackId: String? = null
    private var lastTrackPosSec: Int = 0
    private var lastTrackDurSec: Int = 0
    private var lastPersistedSec = -1
    private var lastPersistedEpisodeId: String? = null
    private var tickerJob: Job? = null

    private var manualPauseRequested = false
    private var resumeOnCallEnd = false
    private var lastAudioMode: Int = AudioManager.MODE_NORMAL
    private var audioModeListenerRegistered = false
    private var pendingResumeJob: Job? = null
    private var callModePollJob: Job? = null

    private val _state = MutableStateFlow(PodcastPlaybackState())
    val state: StateFlow<PodcastPlaybackState> = _state.asStateFlow()

    private val _activeEpisode = MutableStateFlow<PodcastEpisodeEntity?>(null)
    val activeEpisode: StateFlow<PodcastEpisodeEntity?> = _activeEpisode.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            val epId = extractEpisodeId(player.currentMediaItem) ?: currentTrackId ?: _state.value.activeEpisodeId
            val durMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val durSec = (durMs / 1000L).toInt()
            val posSec = (player.currentPosition.coerceAtLeast(0L) / 1000L).toInt()
            if (durSec > 0) lastTrackDurSec = durSec
            lastTrackPosSec = posSec

            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.update {
                        it.copy(
                            isBuffering = true,
                            durationSec = if (durSec > 0) durSec else it.durationSec
                        )
                    }
                }
                Player.STATE_READY -> {
                    _state.update {
                        it.copy(
                            isBuffering = false,
                            durationSec = if (durSec > 0) durSec else it.durationSec,
                            currentPositionSec = posSec,
                            error = null
                        )
                    }
                }
                Player.STATE_ENDED -> {
                    stopTicker()
                    val currentItem = player.currentMediaItem
                    if (isArticleItem(currentItem)) {
                        extractArticleId(currentItem)?.let { markArticleAsReadAsync(it) }
                    } else {
                        val finishedId = epId
                        if (finishedId != null) {
                            markCompletedAndRemoveAsync(finishedId)
                        }
                    }
                    stopAndClose(persistPrevious = false)
                }
                Player.STATE_IDLE -> {
                    _state.update { it.copy(isBuffering = false, isPlaying = false) }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = exoPlayer
            val posSec = ((player?.currentPosition ?: 0L).coerceAtLeast(0L) / 1000L).toInt()
            val durSec = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L }
                ?.let { (it / 1000L).toInt() } ?: _state.value.durationSec
            lastTrackPosSec = posSec
            if (durSec > 0) lastTrackDurSec = durSec
            _state.update { it.copy(isPlaying = isPlaying, currentPositionSec = posSec) }
            if (isPlaying) {
                manualPauseRequested = false
                resumeOnCallEnd = false
                pendingResumeJob?.cancel()
                stopCallModePolling()
                startTicker()
            } else {
                stopTicker()
                persistCurrentPosition(force = true)
            }
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            when (playbackSuppressionReason) {
                Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS -> {
                    if (!manualPauseRequested && isInCallAudioMode(appContext)) {
                        resumeOnCallEnd = true
                        pendingResumeJob?.cancel()
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                            startCallModePollingIfNeeded()
                        }
                    }
                }
                Player.PLAYBACK_SUPPRESSION_REASON_NONE -> {
                    val player = exoPlayer ?: return
                    if (resumeOnCallEnd && !manualPauseRequested && !isInCallAudioMode(appContext)) {
                        if (player.mediaItemCount > 0 &&
                            player.playbackState != Player.STATE_ENDED &&
                            player.playbackState != Player.STATE_IDLE
                        ) {
                            scheduleAutoResumeIfNeeded(delayMs = 500L)
                        }
                    }
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                manualPauseRequested = false
                return
            }
            when (reason) {
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> {
                    // Explicit pause from app, notification, headphones, Android Auto, or unplugged audio
                    markExplicitUserPause()
                }
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> {
                    if (isInCallAudioMode(appContext) && !manualPauseRequested) {
                        resumeOnCallEnd = true
                        pendingResumeJob?.cancel()
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                            startCallModePollingIfNeeded()
                        }
                    } else {
                        markExplicitUserPause()
                    }
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val prevId = currentTrackId
            val isNextArticle = isArticleItem(mediaItem)
            val nextEpId = if (isNextArticle) null else extractEpisodeId(mediaItem)

            if (prevId != null && prevId != nextEpId) {
                if (!isNextArticle &&
                    (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                        isEpisodeNearlyCompleted(lastTrackPosSec, lastTrackDurSec))
                ) {
                    markCompletedAndRemoveAsync(prevId)
                } else {
                    persistPositionAsync(prevId, lastTrackPosSec, lastTrackDurSec)
                }
            }

            if (isNextArticle) {
                currentTrackId = null
                lastTrackPosSec = 0
                lastTrackDurSec = 0
                lastPersistedEpisodeId = null
                lastPersistedSec = -1
                _activeEpisode.value = null
                val player = exoPlayer
                val durSec = ((player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L) / 1000L).toInt()
                val posSec = ((player?.currentPosition ?: 0L).coerceAtLeast(0L) / 1000L).toInt()
                extractArticleId(mediaItem)?.let { markArticleAsReadAsync(it) }
                _state.update {
                    it.copy(
                        activeEpisodeId = null,
                        currentPositionSec = posSec,
                        durationSec = durSec,
                        error = null
                    )
                }
                return
            }

            currentTrackId = nextEpId
            if (nextEpId == null) {
                lastTrackPosSec = 0
                lastTrackDurSec = 0
                _activeEpisode.value = null
                return
            }

            lastPersistedEpisodeId = nextEpId
            lastPersistedSec = -1
            val player = exoPlayer
            val durSec = ((player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L) / 1000L).toInt()
            val posSec = ((player?.currentPosition ?: 0L).coerceAtLeast(0L) / 1000L).toInt()
            lastTrackPosSec = posSec
            lastTrackDurSec = durSec

            val cached = episodeCache[nextEpId]
            if (cached != null) {
                _activeEpisode.value = cached
                saveLastPlayedPrefs(nextEpId, posSec)
            } else {
                scope.launch {
                    val loaded = loadEpisodeFromDb(nextEpId)
                    if (loaded != null && _state.value.activeEpisodeId == nextEpId) {
                        episodeCache[nextEpId] = loaded
                        _activeEpisode.value = loaded
                        saveLastPlayedPrefs(nextEpId, posSec)
                    }
                }
            }

            _state.update {
                it.copy(
                    activeEpisodeId = nextEpId,
                    currentPositionSec = posSec,
                    durationSec = if (durSec > 0) durSec else (cached?.durationSec ?: 0),
                    error = null
                )
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            val posSec = (newPosition.positionMs.coerceAtLeast(0L) / 1000L).toInt()
            val durSec = exoPlayer?.duration?.takeIf { it != C.TIME_UNSET && it > 0L }
                ?.let { (it / 1000L).toInt() } ?: _state.value.durationSec
            lastTrackPosSec = posSec
            if (durSec > 0) lastTrackDurSec = durSec
            _state.update { it.copy(currentPositionSec = posSec) }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _state.update { it.copy(playbackRate = playbackParameters.speed) }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopTicker()
            val playingArticle = isArticleItem(exoPlayer?.currentMediaItem)
            val msg = if (playingArticle) {
                "Impossibile leggere questo articolo ad alta voce."
            } else {
                when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                        "Connessione internet assente. La riproduzione riprenderà quando torna la rete."
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                        "Flusso audio temporaneamente non disponibile sul server."
                    else -> "Impossibile riprodurre questo episodio."
                }
            }
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    error = msg
                )
            }
            if (!playingArticle) {
                persistCurrentPosition(force = true)
            }
        }
    }

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    fun ensurePlayer(context: Context): ExoPlayer {
        init(context)
        exoPlayer?.let { return it }

        val ctx = context.applicationContext
        val audioOkHttp = FlussoHttpClient.okHttp.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val okHttpFactory = OkHttpDataSource.Factory(audioOkHttp)
        val dataSourceFactory = DefaultDataSource.Factory(ctx, okHttpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(ctx).setDataSourceFactory(dataSourceFactory)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 120_000,
                /* bufferForPlaybackMs = */ 2_500,
                /* bufferForPlaybackAfterRebufferMs = */ 5_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()

        return ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SKIP_INCREMENT_MS)
            .setSeekForwardIncrementMs(SKIP_INCREMENT_MS)
            .build()
            .apply {
                pauseAtEndOfMediaItems = true
                addListener(playerListener)
                setPlaybackSpeed(_state.value.playbackRate)
                exoPlayer = this
                registerAudioModeListener(ctx)
            }
    }

    fun attachSession(session: MediaLibraryService.MediaLibrarySession) {
        librarySession = session
    }

    fun detachSession(session: MediaLibraryService.MediaLibrarySession) {
        if (librarySession === session) {
            librarySession = null
        }
    }

    @Volatile
    private var cachedRemoteRecentEpisodes: List<PodcastEpisodeEntity> = emptyList()
    @Volatile
    private var cachedRemoteRecentAtMs: Long = 0L

    fun getCachedRemoteRecentEpisodes(): List<PodcastEpisodeEntity> = cachedRemoteRecentEpisodes

    fun cacheRemoteRecentEpisodes(episodes: List<PodcastEpisodeEntity>) {
        cachedRemoteRecentEpisodes = episodes
        cachedRemoteRecentAtMs = System.currentTimeMillis()
        episodes.forEach { episodeCache[it.id] = it }
    }

    fun isRemoteRecentCacheFresh(maxAgeMs: Long = 60_000L): Boolean {
        return cachedRemoteRecentEpisodes.isNotEmpty() &&
            (System.currentTimeMillis() - cachedRemoteRecentAtMs) < maxAgeMs
    }

    fun notifyLibraryChanged() {
        val session = librarySession ?: return
        scope.launch {
            runCatching {
                val ctx = appContext ?: return@launch
                val db = PodcastDatabase.getInstance(ctx)
                val (favCount, recentCount, unreadArticleCount) = withContext(Dispatchers.IO) {
                    val fav = db.episodeDao().getFavoriteEpisodes().size
                    val rec = db.recentCacheDao().countLatestAcrossAll(10)
                    val articles = runCatching {
                        FlussoDatabase.getInstance(ctx).articleDao().getUnreadCount()
                    }.getOrDefault(0)
                    Triple(fav, rec, articles)
                }
                session.notifyChildrenChanged(ROOT_ID, 3, null)
                session.notifyChildrenChanged(NODE_QUEUE, favCount, null)
                session.notifyChildrenChanged(NODE_RECENT, recentCount, null)
                session.notifyChildrenChanged(NODE_ARTICLES, unreadArticleCount, null)
            }
        }
    }

    fun togglePlayEpisode(context: Context, episode: PodcastEpisodeEntity, startAtSec: Int? = null) {
        init(context)
        val currentId = _state.value.activeEpisodeId
        if (currentId == episode.id && startAtSec == null) {
            togglePlayPause(context)
            return
        }
        loadAndPlay(context, episode, startAtSec)
    }

    fun togglePlayPause(context: Context) {
        init(context)
        val player = ensurePlayer(context)
        val epId = _state.value.activeEpisodeId ?: return
        if (player.mediaItemCount == 0) {
            _activeEpisode.value?.let { loadAndPlay(context, it, _state.value.currentPositionSec) }
            return
        }
        if (player.isPlaying) {
            markExplicitUserPause()
            player.pause()
        } else {
            manualPauseRequested = false
            resumeOnCallEnd = false
            pendingResumeJob?.cancel()
            stopCallModePolling()
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
            saveLastPlayedPrefs(epId, _state.value.currentPositionSec)
            ensureServiceStarted(context, promoteForeground = true)
        }
    }

    fun loadAndPlay(context: Context, episode: PodcastEpisodeEntity, startAtSec: Int? = null) {
        init(context)
        val ctx = appContext ?: return
        val audioUrl = episode.audioUrl?.takeIf { it.startsWith("http", true) }
        if (audioUrl == null) {
            _state.update {
                it.copy(
                    error = "Audio non disponibile per questo episodio.",
                    isBuffering = false,
                    isPlaying = false
                )
            }
            return
        }

        val player = ensurePlayer(ctx)
        episodeCache[episode.id] = episode
        completedIds.remove(episode.id)

        val currentId = _state.value.activeEpisodeId
        manualPauseRequested = false
        resumeOnCallEnd = false
        pendingResumeJob?.cancel()
        stopCallModePolling()
        if (currentId == episode.id && player.mediaItemCount > 0 && player.playbackState != Player.STATE_IDLE) {
            _activeEpisode.value = episode
            if (startAtSec != null) {
                seekTo(startAtSec, ctx, episode)
            }
            player.play()
            ensureServiceStarted(ctx, promoteForeground = true)
            return
        }

        persistCurrentPosition(force = true)

        val initialSec = (startAtSec ?: episode.playbackPositionSec).coerceAtLeast(0)
        val initialMs = initialSec.toLong() * 1000L
        lastPersistedEpisodeId = episode.id
        lastPersistedSec = -1
        _activeEpisode.value = episode

        _state.update {
            it.copy(
                activeEpisodeId = episode.id,
                isPlaying = false,
                isBuffering = true,
                currentPositionSec = initialSec,
                durationSec = episode.durationSec ?: 0,
                error = null
            )
        }

        saveLastPlayedPrefs(episode.id, initialSec)
        PodcastAudioCache.prefetch(ctx, audioUrl)

        val mediaItem = buildPlayableMediaItem(
            episode = episode,
            mediaId = episode.id,
            albumTitle = episode.podcastTitle,
            sourceList = null
        )
        player.setMediaItem(mediaItem, initialMs)
        player.setPlaybackSpeed(_state.value.playbackRate)
        player.prepare()
        player.play()
        ensureServiceStarted(ctx, promoteForeground = true)
    }

    fun seekTo(targetSec: Int, context: Context? = null, episode: PodcastEpisodeEntity? = null) {
        if (context != null) init(context)
        val safeSec = targetSec.coerceAtLeast(0)
        if (episode != null && _state.value.activeEpisodeId != episode.id) {
            val ctx = context ?: appContext ?: return
            loadAndPlay(ctx, episode, safeSec)
            return
        }
        val player = exoPlayer ?: return
        val maxSec = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            ?.let { (it / 1000L).toInt() } ?: _state.value.durationSec
        val clamped = if (maxSec > 0) safeSec.coerceIn(0, maxSec) else safeSec

        player.seekTo(clamped.toLong() * 1000L)
        lastTrackPosSec = clamped
        if (maxSec > 0) lastTrackDurSec = maxSec
        _state.update { it.copy(currentPositionSec = clamped) }
        val epId = currentTrackId ?: _state.value.activeEpisodeId
        if (epId != null) {
            lastPersistedEpisodeId = epId
            lastPersistedSec = clamped
            if (epId !in completedIds) {
                persistPositionAsync(epId, clamped, maxSec)
            }
            saveLastPlayedPrefs(epId, clamped)
        }
    }

    fun skipBy(deltaSec: Int, context: Context? = null, episode: PodcastEpisodeEntity? = null) {
        if (context != null) init(context)
        if (episode != null && _state.value.activeEpisodeId != episode.id) {
            val ctx = context ?: appContext ?: return
            val base = episode.playbackPositionSec.coerceAtLeast(0)
            loadAndPlay(ctx, episode, (base + deltaSec).coerceAtLeast(0))
            return
        }
        val base = _state.value.currentPositionSec
        seekTo((base + deltaSec).coerceAtLeast(0), context, episode)
    }

    fun cyclePlaybackRate() {
        val cur = _state.value.playbackRate
        val idx = speedSteps.indexOfFirst { abs(it - cur) < 0.01f }
        val next = speedSteps[(idx + 1) % speedSteps.size]
        _state.update { it.copy(playbackRate = next) }
        exoPlayer?.setPlaybackSpeed(next)
    }

    fun stopAndClose(persistPrevious: Boolean = true) {
        val prevId = currentTrackId ?: _state.value.activeEpisodeId
        val prevPos = lastTrackPosSec.coerceAtLeast(_state.value.currentPositionSec)
        val prevDur = if (lastTrackDurSec > 0) lastTrackDurSec else _state.value.durationSec
        if (persistPrevious && prevId != null) {
            maybeCompleteNearlyFinished(prevId, prevPos, prevDur)
            if (prevId !in completedIds) {
                persistCurrentPosition(force = true)
            }
        }
        stopTicker()
        markExplicitUserPause()
        exoPlayer?.let { player ->
            runCatching {
                player.stop()
                player.clearMediaItems()
            }
        }
        currentTrackId = null
        lastTrackPosSec = 0
        lastTrackDurSec = 0
        _activeEpisode.value = null
        lastPersistedEpisodeId = null
        lastPersistedSec = -1
        _state.value = PodcastPlaybackState(playbackRate = _state.value.playbackRate)
    }

    fun buildPlayableMediaItem(
        episode: PodcastEpisodeEntity,
        mediaId: String,
        albumTitle: String,
        sourceList: String?,
        fallbackArtworkUrl: String? = null
    ): MediaItem {
        episodeCache[episode.id] = episode
        val rawArt = episode.artworkUrl?.takeIf { it.isNotBlank() && it.startsWith("http", true) }
            ?: fallbackArtworkUrl?.takeIf { it.isNotBlank() && it.startsWith("http", true) }

        val contentArtUri = appContext?.let { ctx ->
            PodcastArtworkProvider.getArtworkContentUri(ctx, rawArt)
        } ?: rawArt?.let { Uri.parse(it) }

        val durationSec = episode.durationSec?.takeIf { it > 0 } ?: 0
        val posSec = episode.playbackPositionSec.coerceAtLeast(0)
        val completionStatus = when {
            isEpisodeNearlyCompleted(posSec, episode.durationSec) -> 2 // DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
            posSec > 0 -> 1 // DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
            else -> 0 // DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED
        }
        val completionPercentage = if (durationSec > 0 && posSec > 0) {
            (posSec.toDouble() / durationSec.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        val extras = bundleOf(EXTRA_EPISODE_ID to episode.id).apply {
            if (sourceList != null) putString(EXTRA_SOURCE_LIST, sourceList)
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
            putInt("android.media.extra.PLAYBACK_STATUS", completionStatus)
            if (completionStatus == 1 && completionPercentage > 0.0) {
                putDouble("androidx.media.MediaItem.Extras.COMPLETION_PERCENTAGE", completionPercentage)
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(episode.podcastTitle)
            .setAlbumTitle(albumTitle)
            .setSubtitle(episode.podcastTitle)
            .setDescription(episode.description.take(240))
            .setArtworkUri(contentArtUri)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setDurationMs(durationSec.takeIf { it > 0 }?.toLong()?.times(1000L))
            .setExtras(extras)
            .build()

        val rawAudioUrl = episode.audioUrl?.takeIf { it.startsWith("http", true) }
        val playableUri = if (rawAudioUrl != null) {
            appContext?.let { PodcastAudioCache.getPlayableUri(it, rawAudioUrl) } ?: Uri.parse(rawAudioUrl)
        } else {
            null
        }

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .apply { if (playableUri != null) setUri(playableUri) }
            .setMediaMetadata(metadata)
            .build()
    }

    fun buildArticleMediaItem(
        article: ArticleEntity,
        feedTitle: String,
        fallbackFeedArt: String?,
        localAudioFile: File? = null
    ): MediaItem {
        val rawArt = article.imageUrl?.takeIf { it.isNotBlank() && it.startsWith("http", true) }
            ?: fallbackFeedArt?.takeIf { it.isNotBlank() && it.startsWith("http", true) }
        val contentArtUri = appContext?.let { ctx ->
            PodcastArtworkProvider.getArtworkContentUri(ctx, rawArt)
        } ?: rawArt?.let { Uri.parse(it) }

        val cleanExcerpt = article.contentSnippet
            .orEmpty()
            .replace(Regex("<[^>]*>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(240)

        val durationMs = localAudioFile?.let { ArticleTtsAudioHelper.getWavDurationMs(it) }
        val extras = bundleOf(
            EXTRA_IS_ARTICLE to true,
            EXTRA_ARTICLE_ID to article.id,
            EXTRA_SOURCE_LIST to NODE_ARTICLES
        ).apply {
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
            putInt("android.media.extra.PLAYBACK_STATUS", if (article.isRead) 2 else 0)
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(article.title)
            .setArtist(feedTitle)
            .setAlbumTitle("Articoli")
            .setSubtitle(feedTitle)
            .setDescription(cleanExcerpt)
            .apply { if (contentArtUri != null) setArtworkUri(contentArtUri) }
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MIXED)
            .apply { if (durationMs != null && durationMs > 0L) setDurationMs(durationMs) }
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(mediaIdForArticle(article.id))
            .apply { if (localAudioFile != null) setUri(Uri.fromFile(localAudioFile)) }
            .setMediaMetadata(metadata)
            .build()
    }

    fun isArticleMediaId(mediaId: String?): Boolean {
        return !mediaId.isNullOrBlank() && mediaId.startsWith(PREFIX_ARTICLE)
    }

    fun isArticleItem(mediaItem: MediaItem?): Boolean {
        if (mediaItem == null) return false
        if (isArticleMediaId(mediaItem.mediaId)) return true
        return mediaItem.mediaMetadata.extras?.getBoolean(EXTRA_IS_ARTICLE, false) == true
    }

    fun mediaIdForArticle(articleId: String): String = "$PREFIX_ARTICLE$articleId"

    fun extractArticleId(mediaItem: MediaItem?): String? {
        if (mediaItem == null) return null
        val extraId = mediaItem.mediaMetadata.extras?.getString(EXTRA_ARTICLE_ID)
        if (!extraId.isNullOrBlank()) return extraId
        return if (isArticleMediaId(mediaItem.mediaId)) {
            mediaItem.mediaId.removePrefix(PREFIX_ARTICLE).takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    fun prepareForArticlePlayback() {
        val prevId = currentTrackId ?: _state.value.activeEpisodeId
        if (prevId != null && prevId !in completedIds) {
            persistCurrentPosition(force = true)
        }
        manualPauseRequested = false
        resumeOnCallEnd = false
        pendingResumeJob?.cancel()
        stopCallModePolling()
        currentTrackId = null
        lastTrackPosSec = 0
        lastTrackDurSec = 0
        lastPersistedEpisodeId = null
        lastPersistedSec = -1
        _activeEpisode.value = null
        _state.update {
            it.copy(
                activeEpisodeId = null,
                isPlaying = false,
                isBuffering = true,
                currentPositionSec = 0,
                durationSec = 0,
                error = null
            )
        }
    }

    fun markArticleAsReadAsync(articleId: String) {
        val ctx = appContext ?: return
        scope.launch {
            val didMark = withContext(Dispatchers.IO) {
                runCatching {
                    val dao = FlussoDatabase.getInstance(ctx).articleDao()
                    val existing = dao.getById(articleId)
                    if (existing != null && !existing.isRead) {
                        dao.setRead(articleId, true, System.currentTimeMillis())
                        true
                    } else {
                        false
                    }
                }.getOrDefault(false)
            }
            if (didMark) {
                withContext(Dispatchers.IO) {
                    runCatching { FlussoLatestWidgetProvider.updateAll(ctx) }
                }
                notifyLibraryChanged()
            }
        }
    }

    fun extractEpisodeId(mediaItem: MediaItem?): String? {
        if (mediaItem == null || isArticleItem(mediaItem)) return null
        val extraId = mediaItem.mediaMetadata.extras?.getString(EXTRA_EPISODE_ID)
        if (!extraId.isNullOrBlank()) return extraId
        return stripListPrefix(mediaItem.mediaId).first
    }

    fun stripListPrefix(mediaId: String): Pair<String, String?> {
        return when {
            mediaId.startsWith(PREFIX_QUEUE) -> mediaId.removePrefix(PREFIX_QUEUE) to NODE_QUEUE
            mediaId.startsWith(PREFIX_RECENT) -> mediaId.removePrefix(PREFIX_RECENT) to NODE_RECENT
            mediaId.startsWith(PREFIX_ARTICLE) -> mediaId.removePrefix(PREFIX_ARTICLE) to NODE_ARTICLES
            else -> mediaId to null
        }
    }

    fun mediaIdForQueue(episodeId: String): String = "$PREFIX_QUEUE$episodeId"

    fun mediaIdForRecent(episodeId: String): String = "$PREFIX_RECENT$episodeId"

    fun getLastPlayedPrefs(): Pair<String?, Int> {
        val ctx = appContext ?: return null to 0
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val id = prefs.getString(KEY_LAST_EPISODE_ID, null)
        val sec = prefs.getInt(KEY_LAST_POSITION_SEC, 0).coerceAtLeast(0)
        return id to sec
    }

    fun syncStateFromExternalLoad(episode: PodcastEpisodeEntity, startPosSec: Int) {
        val prevId = currentTrackId ?: _state.value.activeEpisodeId
        if (prevId != null && prevId != episode.id && prevId !in completedIds) {
            persistCurrentPosition(force = true)
        }
        episodeCache[episode.id] = episode
        completedIds.remove(episode.id)
        currentTrackId = episode.id
        lastTrackPosSec = startPosSec.coerceAtLeast(0)
        lastTrackDurSec = episode.durationSec ?: 0
        lastPersistedEpisodeId = episode.id
        lastPersistedSec = startPosSec.coerceAtLeast(0)
        _activeEpisode.value = episode
        _state.update {
            it.copy(
                activeEpisodeId = episode.id,
                currentPositionSec = startPosSec.coerceAtLeast(0),
                durationSec = episode.durationSec ?: 0,
                error = null
            )
        }
        saveLastPlayedPrefs(episode.id, startPosSec)
        appContext?.let { ctx ->
            PodcastAudioCache.prefetch(ctx, episode.audioUrl)
            episode.artworkUrl?.takeIf { it.isNotBlank() }?.let { art ->
                PodcastArtworkProvider.prefetchArtworks(ctx, listOf(art), pinned = true)
            }
        }
    }

    private fun saveLastPlayedPrefs(episodeId: String, posSec: Int) {
        val ctx = appContext ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_EPISODE_ID, episodeId)
            .putInt(KEY_LAST_POSITION_SEC, posSec.coerceAtLeast(0))
            .apply()
    }

    fun markExplicitUserPause() {
        manualPauseRequested = true
        resumeOnCallEnd = false
        pendingResumeJob?.cancel()
        stopCallModePolling()
    }

    private fun isCallAudioMode(mode: Int): Boolean {
        if (mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION
        ) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mode == AudioManager.MODE_CALL_SCREENING) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mode == AudioManager.MODE_CALL_REDIRECT) {
            return true
        }
        return false
    }

    private fun isInCallAudioMode(context: Context?): Boolean {
        val ctx = context ?: appContext ?: return false
        return runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am != null && isCallAudioMode(am.mode)
        }.getOrDefault(false)
    }

    private fun registerAudioModeListener(context: Context) {
        if (audioModeListenerRegistered) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        lastAudioMode = runCatching { am.mode }.getOrDefault(AudioManager.MODE_NORMAL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                am.addOnModeChangedListener(ContextCompat.getMainExecutor(context)) { mode ->
                    handleAudioModeChange(mode)
                }
                audioModeListenerRegistered = true
            }
        }
    }

    private fun handleAudioModeChange(mode: Int) {
        val prevInCall = isCallAudioMode(lastAudioMode)
        val nowInCall = isCallAudioMode(mode)
        lastAudioMode = mode

        if (nowInCall) {
            val player = exoPlayer
            if (player != null && (player.isPlaying || player.playWhenReady) && !manualPauseRequested) {
                resumeOnCallEnd = true
                pendingResumeJob?.cancel()
            }
        } else if (prevInCall && mode == AudioManager.MODE_NORMAL) {
            if (resumeOnCallEnd && !manualPauseRequested) {
                scheduleAutoResumeIfNeeded(delayMs = 700L)
            }
        }
    }

    private fun startCallModePollingIfNeeded() {
        if (callModePollJob?.isActive == true) return
        callModePollJob = scope.launch {
            var elapsedMs = 0L
            while (isActive && resumeOnCallEnd && !manualPauseRequested && elapsedMs < 3_600_000L) {
                delay(600L)
                elapsedMs += 600L
                val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val mode = runCatching { am?.mode ?: AudioManager.MODE_NORMAL }.getOrDefault(AudioManager.MODE_NORMAL)
                if (!isCallAudioMode(mode) && mode == AudioManager.MODE_NORMAL) {
                    val player = exoPlayer
                    if (player != null &&
                        player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                        !manualPauseRequested
                    ) {
                        scheduleAutoResumeIfNeeded(delayMs = 500L)
                        break
                    }
                }
            }
        }
    }

    private fun stopCallModePolling() {
        callModePollJob?.cancel()
        callModePollJob = null
    }

    private fun scheduleAutoResumeIfNeeded(delayMs: Long) {
        pendingResumeJob?.cancel()
        pendingResumeJob = scope.launch {
            delay(delayMs)
            val ctx = appContext ?: return@launch
            val player = exoPlayer ?: return@launch
            if (manualPauseRequested || !resumeOnCallEnd || isInCallAudioMode(ctx)) return@launch
            if (player.mediaItemCount == 0 ||
                player.playbackState == Player.STATE_ENDED ||
                player.playbackState == Player.STATE_IDLE
            ) {
                return@launch
            }
            resumeOnCallEnd = false
            stopCallModePolling()
            if (!player.isPlaying) {
                ensureServiceStarted(ctx, promoteForeground = true)
                player.play()
            }
        }
    }

    private fun ensureServiceStarted(context: Context, promoteForeground: Boolean = false) {
        val ctx = context.applicationContext
        val intent = Intent(ctx, PodcastPlaybackService::class.java).apply {
            if (promoteForeground) {
                action = PodcastPlaybackService.ACTION_START_PLAYBACK
            }
        }
        if (promoteForeground) {
            runCatching {
                ContextCompat.startForegroundService(ctx, intent)
            }.onFailure {
                runCatching { ctx.startService(intent) }
            }
        } else {
            runCatching { ctx.startService(intent) }
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(250L)
                val player = exoPlayer
                if (player != null && player.isPlaying) {
                    val posSec = (player.currentPosition.coerceAtLeast(0L) / 1000L).toInt()
                    val durSec = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                        ?.let { (it / 1000L).toInt() } ?: _state.value.durationSec
                    lastTrackPosSec = posSec
                    if (durSec > 0) lastTrackDurSec = durSec
                    _state.update {
                        it.copy(
                            currentPositionSec = posSec,
                            durationSec = if (durSec > 0) durSec else it.durationSec
                        )
                    }
                    persistCurrentPosition(force = false)
                }
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun maybeCompleteNearlyFinished(episodeId: String, posSec: Int, durSec: Int) {
        if (durSec <= 0) return
        if (isEpisodeNearlyCompleted(posSec, durSec) && completedIds.add(episodeId)) {
            markCompletedAndRemoveAsync(episodeId)
        }
    }

    private fun persistCurrentPosition(force: Boolean) {
        val epId = _state.value.activeEpisodeId ?: return
        if (epId in completedIds) return
        val sec = _state.value.currentPositionSec.coerceAtLeast(0)
        if (!force && lastPersistedEpisodeId == epId && abs(sec - lastPersistedSec) < 5) return
        lastPersistedEpisodeId = epId
        lastPersistedSec = sec
        persistPositionAsync(epId, sec, _state.value.durationSec)
        saveLastPlayedPrefs(epId, sec)
    }

    private fun persistPositionAsync(episodeId: String, positionSec: Int, @Suppress("UNUSED_PARAMETER") durationSec: Int) {
        if (episodeId in completedIds) return
        val ctx = appContext ?: return
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val dao = PodcastDatabase.getInstance(ctx).episodeDao()
                    dao.updatePlaybackPosition(episodeId, positionSec.coerceAtLeast(0))
                }
            }
        }
    }

    private fun markCompletedAndRemoveAsync(episodeId: String) {
        completedIds.add(episodeId)
        val ctx = appContext ?: return
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { completeInDb(ctx, episodeId) }
            }
            notifyLibraryChanged()
        }
    }

    private suspend fun completeInDb(context: Context, episodeId: String) {
        val db = PodcastDatabase.getInstance(context)
        val existing = db.episodeDao().getById(episodeId) ?: episodeCache[episodeId]
        PodcastAudioCache.delete(context, existing?.audioUrl)
        db.dismissedDao().insertAll(listOf(DismissedPodcastEpisodeEntity(id = episodeId)))
        db.episodeDao().deleteById(episodeId)
        db.dismissedDao().trimToMax(2000)
    }

    private suspend fun loadEpisodeFromDb(episodeId: String): PodcastEpisodeEntity? {
        val ctx = appContext ?: return null
        return withContext(Dispatchers.IO) {
            PodcastDatabase.getInstance(ctx).episodeDao().getById(episodeId)
        }
    }
}

/**
 * Media3 [MediaLibraryService] hosting [PodcastPlaybackManager]'s [ExoPlayer] and
 * exposing the Android Auto browse tree (`Coda` = all favorites, `Recenti` = latest 10 episodes,
 * `Articoli` = unread RSS articles read aloud via TTS).
 */
@OptIn(UnstableApi::class)
class PodcastPlaybackService : MediaLibraryService() {

    companion object {
        const val CHANNEL_ID = "flusso2_podcast_playback"
        const val NOTIFICATION_ID = 2002
        const val ACTION_START_PLAYBACK = "com.flusso.app.action.START_PODCAST_PLAYBACK"
        private const val STALE_RECENT_CACHE_MS = 5 * 60_000L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentRefreshInFlight = AtomicBoolean(false)
    private var mediaLibrarySession: MediaLibrarySession? = null

    private val libraryCallback = object : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val skipBackBtn = buildSkipBackButton()
            val skipForwardBtn = buildSkipForwardButton()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS)
                .setMediaButtonPreferences(ImmutableList.of(skipBackBtn, skipForwardBtn))
                .build()
        }

        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent
        ): Boolean {
            @Suppress("DEPRECATION")
            val event = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
            if (event != null) {
                if (event.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                        session.player.isCommandAvailable(Player.COMMAND_SEEK_FORWARD)
                    ) {
                        session.player.seekForward()
                    }
                    return true
                }
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_MEDIA_PAUSE,
                        KeyEvent.KEYCODE_MEDIA_STOP -> {
                            PodcastPlaybackManager.markExplicitUserPause()
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                        KeyEvent.KEYCODE_HEADSETHOOK -> {
                            if (session.player.isPlaying || session.player.playWhenReady) {
                                PodcastPlaybackManager.markExplicitUserPause()
                            }
                        }
                    }
                }
            }
            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val extras = Bundle().apply {
                putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
                putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
                putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1)
            }
            val rootMeta = MediaMetadata.Builder()
                .setTitle("Flusso Podcast")
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS)
                .setExtras(extras)
                .build()
            val rootItem = MediaItem.Builder()
                .setMediaId(PodcastPlaybackManager.ROOT_ID)
                .setMediaMetadata(rootMeta)
                .build()
            val rootParams = LibraryParams.Builder()
                .setOffline(true)
                .setExtras(extras)
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(rootItem, rootParams))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                runCatching {
                    val db = PodcastDatabase.getInstance(applicationContext)
                    val dao = db.episodeDao()
                    val podcastArtMap = runCatching {
                        db.podcastDao().getAll().associate { it.id to it.artworkUrl?.takeIf { u -> u.isNotBlank() } }
                    }.getOrDefault(emptyMap())

                    val allItems: List<MediaItem> = when (parentId) {
                        PodcastPlaybackManager.ROOT_ID -> {
                            val favorites = dao.getFavoriteEpisodes()
                            val favCount = favorites.size
                            val cachedRecents = PodcastRepository.getCachedRecentEpisodesAcrossSubscriptions(db, limit = 10)
                            val recentCount = cachedRecents.size
                            val recentSubtitle = if (recentCount > 0) "Ultimi $recentCount episodi" else "Ultimi 10 episodi"
                            val unreadArticlesCount = runCatching {
                                FlussoDatabase.getInstance(applicationContext).articleDao().getUnreadCount()
                            }.getOrDefault(0)
                            val articlesSubtitle = if (unreadArticlesCount == 1) "1 non letto" else "$unreadArticlesCount non letti"
                            val queueArt = favorites.firstOrNull()?.let { ep ->
                                resolveArtworkUrl(ep, podcastArtMap)
                            }
                            val recentArt = cachedRecents.firstOrNull()?.let { ep ->
                                resolveArtworkUrl(ep, podcastArtMap)
                            }
                            val warmUrls = listOfNotNull(queueArt, recentArt)
                            if (warmUrls.isNotEmpty()) {
                                PodcastArtworkProvider.prefetchArtworks(applicationContext, warmUrls, pinned = true)
                            }
                            listOf(
                                buildFolderItem(
                                    id = PodcastPlaybackManager.NODE_QUEUE,
                                    title = "Coda",
                                    subtitle = if (favCount == 1) "1 preferito" else "$favCount preferiti"
                                ),
                                buildFolderItem(
                                    id = PodcastPlaybackManager.NODE_RECENT,
                                    title = "Recenti",
                                    subtitle = recentSubtitle
                                ),
                                buildFolderItem(
                                    id = PodcastPlaybackManager.NODE_ARTICLES,
                                    title = "Articoli",
                                    subtitle = articlesSubtitle,
                                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                                )
                            )
                        }
                        PodcastPlaybackManager.NODE_QUEUE -> {
                            val favorites = dao.getFavoriteEpisodes()
                            if (favorites.isEmpty()) {
                                listOf(
                                    buildEmptyNoticeItem(
                                        id = "empty_queue",
                                        title = "Nessun episodio in coda",
                                        subtitle = "Aggiungi episodi ai preferiti nell'app"
                                    )
                                )
                            } else {
                                val artUrls = favorites.mapNotNull { resolveArtworkUrl(it, podcastArtMap) }
                                PodcastArtworkProvider.prefetchArtworks(applicationContext, artUrls, pinned = true)

                                favorites.map { ep ->
                                    PodcastPlaybackManager.buildPlayableMediaItem(
                                        episode = ep,
                                        mediaId = PodcastPlaybackManager.mediaIdForQueue(ep.id),
                                        albumTitle = "Coda",
                                        sourceList = PodcastPlaybackManager.NODE_QUEUE,
                                        fallbackArtworkUrl = podcastArtMap[ep.podcastId]
                                    )
                                }
                            }
                        }
                        PodcastPlaybackManager.NODE_RECENT -> {
                            val recents = loadCachedRecentEpisodesAndRefreshIfNeeded(db)
                            if (recents.isEmpty()) {
                                listOf(
                                    buildEmptyNoticeItem(
                                        id = "empty_recents",
                                        title = "Nessun episodio recente",
                                        subtitle = "Verifica la connessione o le iscrizioni podcast"
                                    )
                                )
                            } else {
                                val artUrls = recents.mapNotNull { resolveArtworkUrl(it, podcastArtMap) }
                                PodcastArtworkProvider.prefetchArtworks(applicationContext, artUrls, pinned = true)

                                recents.map { ep ->
                                    PodcastPlaybackManager.buildPlayableMediaItem(
                                        episode = ep,
                                        mediaId = PodcastPlaybackManager.mediaIdForRecent(ep.id),
                                        albumTitle = "Recenti",
                                        sourceList = PodcastPlaybackManager.NODE_RECENT,
                                        fallbackArtworkUrl = podcastArtMap[ep.podcastId]
                                    )
                                }
                            }
                        }
                        PodcastPlaybackManager.NODE_ARTICLES -> {
                            val flussoDb = FlussoDatabase.getInstance(applicationContext)
                            val unreadArticles = flussoDb.articleDao().getUnreadLatest(25)
                            if (unreadArticles.isEmpty()) {
                                listOf(
                                    buildEmptyNoticeItem(
                                        id = "empty_articles",
                                        title = "Nessun articolo non letto",
                                        subtitle = "Hai già letto tutti gli articoli"
                                    )
                                )
                            } else {
                                val feedMap = runCatching {
                                    flussoDb.feedDao().getAll().associateBy { it.id }
                                }.getOrDefault(emptyMap())
                                val artUrls = unreadArticles.mapNotNull { art ->
                                    art.imageUrl?.takeIf { it.isNotBlank() && it.startsWith("http", true) }
                                        ?: feedMap[art.feedId]?.imageUrl?.takeIf { it.isNotBlank() && it.startsWith("http", true) }
                                }
                                if (artUrls.isNotEmpty()) {
                                    PodcastArtworkProvider.prefetchArtworks(applicationContext, artUrls, pinned = false)
                                }
                                unreadArticles.map { art ->
                                    val feed = feedMap[art.feedId]
                                    val feedTitle = feed?.title?.takeIf { it.isNotBlank() } ?: "Flusso"
                                    val cachedWav = ArticleTtsAudioHelper.getCachedAudioFile(applicationContext, art.id)
                                    PodcastPlaybackManager.buildArticleMediaItem(
                                        article = art,
                                        feedTitle = feedTitle,
                                        fallbackFeedArt = feed?.imageUrl,
                                        localAudioFile = cachedWav
                                    )
                                }
                            }
                        }
                        else -> emptyList()
                    }
                    val sliced = paginateList(allItems, page, pageSize)
                    LibraryResult.ofItemList(ImmutableList.copyOf(sliced), params)
                }.onSuccess { result ->
                    future.set(result)
                }.onFailure {
                    future.set(
                        LibraryResult.ofError(
                            SessionError(SessionError.ERROR_UNKNOWN, "Errore caricamento catalogo podcast")
                        )
                    )
                }
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch {
                runCatching {
                    val db = PodcastDatabase.getInstance(applicationContext)
                    val dao = db.episodeDao()
                    val podcastArtMap = runCatching {
                        db.podcastDao().getAll().associate { it.id to it.artworkUrl?.takeIf { u -> u.isNotBlank() } }
                    }.getOrDefault(emptyMap())
                    when (mediaId) {
                        PodcastPlaybackManager.ROOT_ID -> LibraryResult.ofItem(
                            buildFolderItem(PodcastPlaybackManager.ROOT_ID, "Flusso Podcast", null),
                            null
                        )
                        PodcastPlaybackManager.NODE_QUEUE -> {
                            val favorites = dao.getFavoriteEpisodes()
                            val favCount = favorites.size
                            LibraryResult.ofItem(
                                buildFolderItem(
                                    PodcastPlaybackManager.NODE_QUEUE,
                                    "Coda",
                                    if (favCount == 1) "1 preferito" else "$favCount preferiti"
                                ),
                                null
                            )
                        }
                        PodcastPlaybackManager.NODE_RECENT -> {
                            val cachedRecents = PodcastRepository.getCachedRecentEpisodesAcrossSubscriptions(db, limit = 10)
                            val recentCount = cachedRecents.size
                            val recentSubtitle = if (recentCount > 0) "Ultimi $recentCount episodi" else "Ultimi 10 episodi"
                            LibraryResult.ofItem(
                                buildFolderItem(
                                    PodcastPlaybackManager.NODE_RECENT,
                                    "Recenti",
                                    recentSubtitle
                                ),
                                null
                            )
                        }
                        PodcastPlaybackManager.NODE_ARTICLES -> {
                            val unreadCount = runCatching {
                                FlussoDatabase.getInstance(applicationContext).articleDao().getUnreadCount()
                            }.getOrDefault(0)
                            LibraryResult.ofItem(
                                buildFolderItem(
                                    PodcastPlaybackManager.NODE_ARTICLES,
                                    "Articoli",
                                    if (unreadCount == 1) "1 non letto" else "$unreadCount non letti",
                                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                                ),
                                null
                            )
                        }
                        else -> {
                            if (PodcastPlaybackManager.isArticleMediaId(mediaId)) {
                                val (articleId, _) = PodcastPlaybackManager.stripListPrefix(mediaId)
                                val flussoDb = FlussoDatabase.getInstance(applicationContext)
                                val article = flussoDb.articleDao().getById(articleId)
                                if (article == null) {
                                    LibraryResult.ofError(SessionError(SessionError.ERROR_BAD_VALUE, "Articolo non trovato"))
                                } else {
                                    val feed = runCatching {
                                        flussoDb.feedDao().getAll().firstOrNull { it.id == article.feedId }
                                    }.getOrNull()
                                    val feedTitle = feed?.title?.takeIf { it.isNotBlank() } ?: "Flusso"
                                    val cachedWav = ArticleTtsAudioHelper.getCachedAudioFile(applicationContext, article.id)
                                    LibraryResult.ofItem(
                                        PodcastPlaybackManager.buildArticleMediaItem(
                                            article = article,
                                            feedTitle = feedTitle,
                                            fallbackFeedArt = feed?.imageUrl,
                                            localAudioFile = cachedWav
                                        ),
                                        null
                                    )
                                }
                            } else {
                                val (rawId, sourceList) = PodcastPlaybackManager.stripListPrefix(mediaId)
                                val ep = findEpisodeById(db, rawId, preferRecent = sourceList == PodcastPlaybackManager.NODE_RECENT)
                                if (ep == null) {
                                    LibraryResult.ofError(SessionError(SessionError.ERROR_BAD_VALUE, "Episodio non trovato"))
                                } else {
                                    val fallbackArt = podcastArtMap[ep.podcastId]
                                    val album = when (sourceList) {
                                        PodcastPlaybackManager.NODE_QUEUE -> "Coda"
                                        PodcastPlaybackManager.NODE_RECENT -> "Recenti"
                                        else -> ep.podcastTitle
                                    }
                                    LibraryResult.ofItem(
                                        PodcastPlaybackManager.buildPlayableMediaItem(
                                            episode = ep,
                                            mediaId = mediaId,
                                            albumTitle = album,
                                            sourceList = sourceList,
                                            fallbackArtworkUrl = fallbackArt
                                        ),
                                        null
                                    )
                                }
                            }
                        }
                    }
                }.onSuccess { result ->
                    future.set(result)
                }.onFailure {
                    future.set(LibraryResult.ofError(SessionError(SessionError.ERROR_UNKNOWN, "Errore caricamento episodio")))
                }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch {
                val count = runCatching {
                    val db = PodcastDatabase.getInstance(applicationContext)
                    val epCount = searchEpisodesMerged(db, query).size
                    val q = query.trim()
                    val artCount = if (q.isNotEmpty()) {
                        FlussoDatabase.getInstance(applicationContext).articleDao().searchUnreadArticles(q, 15).size
                    } else {
                        0
                    }
                    epCount + artCount
                }.getOrDefault(0)
                session.notifySearchResultChanged(browser, query, count, params)
                future.set(LibraryResult.ofVoid(params))
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                runCatching {
                    val db = PodcastDatabase.getInstance(applicationContext)
                    val podcastArtMap = runCatching {
                        db.podcastDao().getAll().associate { it.id to it.artworkUrl?.takeIf { u -> u.isNotBlank() } }
                    }.getOrDefault(emptyMap())
                    val matches = searchEpisodesMerged(db, query)
                    val mappedEpisodes = matches.map { ep ->
                        PodcastPlaybackManager.buildPlayableMediaItem(
                            episode = ep,
                            mediaId = ep.id,
                            albumTitle = ep.podcastTitle,
                            sourceList = null,
                            fallbackArtworkUrl = podcastArtMap[ep.podcastId]
                        )
                    }
                    val q = query.trim()
                    val mappedArticles = if (q.isNotEmpty()) {
                        val flussoDb = FlussoDatabase.getInstance(applicationContext)
                        val feedMap = runCatching {
                            flussoDb.feedDao().getAll().associateBy { it.id }
                        }.getOrDefault(emptyMap())
                        flussoDb.articleDao().searchUnreadArticles(q, 15).map { art ->
                            val feed = feedMap[art.feedId]
                            val feedTitle = feed?.title?.takeIf { it.isNotBlank() } ?: "Flusso"
                            PodcastPlaybackManager.buildArticleMediaItem(
                                article = art,
                                feedTitle = feedTitle,
                                fallbackFeedArt = feed?.imageUrl,
                                localAudioFile = ArticleTtsAudioHelper.getCachedAudioFile(applicationContext, art.id)
                            )
                        }
                    } else {
                        emptyList()
                    }
                    val mapped = mappedEpisodes + mappedArticles
                    val sliced = paginateList(mapped, page, pageSize)
                    LibraryResult.ofItemList(ImmutableList.copyOf(sliced), params)
                }.onSuccess { result ->
                    future.set(result)
                }.onFailure {
                    future.set(
                        LibraryResult.ofError(
                            SessionError(SessionError.ERROR_UNKNOWN, "Errore ricerca podcast")
                        )
                    )
                }
            }
            return future
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaItemsWithStartPosition>()
            serviceScope.launch {
                val db = PodcastDatabase.getInstance(applicationContext)
                val dao = db.episodeDao()
                val podcastArtMap = runCatching {
                    db.podcastDao().getAll().associate { it.id to it.artworkUrl?.takeIf { u -> u.isNotBlank() } }
                }.getOrDefault(emptyMap())

                if (mediaItems.isEmpty()) {
                    future.set(MediaItemsWithStartPosition(emptyList(), 0, 0L))
                    return@launch
                }

                val first = mediaItems.getOrNull(startIndex.coerceIn(0, mediaItems.size - 1))
                    ?: mediaItems.first()

                // Voice search support ("Riproduci <podcast> su Flusso" via MEDIA_PLAY_FROM_SEARCH)
                val voiceQuery = first.requestMetadata.searchQuery?.trim()
                if (!voiceQuery.isNullOrEmpty() && mediaItems.size == 1 && first.mediaId.isBlank()) {
                    val matches = searchEpisodesMerged(db, voiceQuery)
                    if (matches.isNotEmpty()) {
                        val selected = matches.first()
                        val items = matches.map { ep ->
                            PodcastPlaybackManager.buildPlayableMediaItem(
                                episode = ep,
                                mediaId = ep.id,
                                albumTitle = ep.podcastTitle,
                                sourceList = null,
                                fallbackArtworkUrl = podcastArtMap[ep.podcastId]
                            )
                        }
                        val posMs = selected.playbackPositionSec.toLong().coerceAtLeast(0L) * 1000L
                        withContext(Dispatchers.Main) {
                            PodcastPlaybackManager.syncStateFromExternalLoad(selected, (posMs / 1000L).toInt())
                        }
                        future.set(MediaItemsWithStartPosition(items, 0, posMs))
                        return@launch
                    }
                    val flussoDb = FlussoDatabase.getInstance(applicationContext)
                    val articleMatch = runCatching {
                        flussoDb.articleDao().searchUnreadArticles(voiceQuery, 1).firstOrNull()
                    }.getOrNull()
                    if (articleMatch != null) {
                        runCatching {
                            val feed = runCatching {
                                flussoDb.feedDao().getAll().firstOrNull { it.id == articleMatch.feedId }
                            }.getOrNull()
                            val feedTitle = feed?.title?.takeIf { it.isNotBlank() } ?: "Flusso"
                            val wavFile = ArticleTtsAudioHelper.synthesizeArticleWav(applicationContext, articleMatch, feedTitle)
                            val playable = PodcastPlaybackManager.buildArticleMediaItem(
                                article = articleMatch,
                                feedTitle = feedTitle,
                                fallbackFeedArt = feed?.imageUrl,
                                localAudioFile = wavFile
                            )
                            withContext(Dispatchers.Main) {
                                PodcastPlaybackManager.prepareForArticlePlayback()
                            }
                            PodcastPlaybackManager.markArticleAsReadAsync(articleMatch.id)
                            MediaItemsWithStartPosition(listOf(playable), 0, 0L)
                        }.onSuccess { result ->
                            future.set(result)
                        }.onFailure { err ->
                            future.setException(err)
                        }
                        return@launch
                    }
                }

                if (mediaItems.size == 1 && PodcastPlaybackManager.isArticleItem(first)) {
                    val articleId = PodcastPlaybackManager.extractArticleId(first)
                    if (articleId.isNullOrBlank()) {
                        future.setException(IllegalArgumentException("Articolo non valido"))
                        return@launch
                    }
                    runCatching {
                        val flussoDb = FlussoDatabase.getInstance(applicationContext)
                        val article = flussoDb.articleDao().getById(articleId)
                            ?: throw IllegalArgumentException("Articolo non trovato")
                        val feed = runCatching {
                            flussoDb.feedDao().getAll().firstOrNull { it.id == article.feedId }
                        }.getOrNull()
                        val feedTitle = feed?.title?.takeIf { it.isNotBlank() } ?: "Flusso"
                        val wavFile = ArticleTtsAudioHelper.synthesizeArticleWav(applicationContext, article, feedTitle)
                        val playable = PodcastPlaybackManager.buildArticleMediaItem(
                            article = article,
                            feedTitle = feedTitle,
                            fallbackFeedArt = feed?.imageUrl,
                            localAudioFile = wavFile
                        )
                        val posMs = if (startPositionMs != C.TIME_UNSET && startPositionMs > 0L) startPositionMs else 0L
                        withContext(Dispatchers.Main) {
                            PodcastPlaybackManager.prepareForArticlePlayback()
                        }
                        PodcastPlaybackManager.markArticleAsReadAsync(article.id)
                        MediaItemsWithStartPosition(listOf(playable), 0, posMs)
                    }.onSuccess { result ->
                        future.set(result)
                    }.onFailure { err ->
                        future.setException(err)
                    }
                    return@launch
                }

                if (mediaItems.size == 1) {
                    val (rawId, sourceList) = PodcastPlaybackManager.stripListPrefix(first.mediaId)
                    if (sourceList == PodcastPlaybackManager.NODE_QUEUE ||
                        sourceList == PodcastPlaybackManager.NODE_RECENT
                    ) {
                        val list = if (sourceList == PodcastPlaybackManager.NODE_QUEUE) {
                            dao.getFavoriteEpisodes().filter { !it.audioUrl.isNullOrBlank() }
                        } else {
                            loadCachedRecentEpisodesAndRefreshIfNeeded(db).filter { !it.audioUrl.isNullOrBlank() }
                        }
                        if (list.isNotEmpty()) {
                            val idx = list.indexOfFirst { it.id == rawId }.coerceAtLeast(0)
                            val selected = list[idx]
                            val resolvedPosMs = if (startPositionMs != C.TIME_UNSET && startPositionMs > 0L) {
                                startPositionMs
                            } else {
                                selected.playbackPositionSec.toLong().coerceAtLeast(0L) * 1000L
                            }
                            val album = if (sourceList == PodcastPlaybackManager.NODE_QUEUE) "Coda" else "Recenti"
                            val resolvedItems = list.map { ep ->
                                val itemMediaId = if (sourceList == PodcastPlaybackManager.NODE_QUEUE) {
                                    PodcastPlaybackManager.mediaIdForQueue(ep.id)
                                } else {
                                    PodcastPlaybackManager.mediaIdForRecent(ep.id)
                                }
                                PodcastPlaybackManager.buildPlayableMediaItem(
                                    episode = ep,
                                    mediaId = itemMediaId,
                                    albumTitle = album,
                                    sourceList = sourceList,
                                    fallbackArtworkUrl = podcastArtMap[ep.podcastId]
                                )
                            }
                            withContext(Dispatchers.Main) {
                                PodcastPlaybackManager.syncStateFromExternalLoad(
                                    selected,
                                    (resolvedPosMs / 1000L).toInt()
                                )
                            }
                            future.set(MediaItemsWithStartPosition(resolvedItems, idx, resolvedPosMs))
                            return@launch
                        }
                    }
                }

                // Fallback: resolve requested individual items from DB or recent cache
                val resolvedEpisodes = mutableListOf<PodcastEpisodeEntity?>()
                val resolvedItems = mutableListOf<MediaItem>()
                for (item in mediaItems) {
                    if (PodcastPlaybackManager.isArticleItem(item)) {
                        val articleId = PodcastPlaybackManager.extractArticleId(item)
                        val flussoDb = FlussoDatabase.getInstance(applicationContext)
                        val article = articleId?.let { flussoDb.articleDao().getById(it) }
                        if (article != null) {
                            val feed = runCatching {
                                flussoDb.feedDao().getAll().firstOrNull { it.id == article.feedId }
                            }.getOrNull()
                            val feedTitle = feed?.title?.takeIf { it.isNotBlank() } ?: "Flusso"
                            val wavFile = runCatching {
                                ArticleTtsAudioHelper.synthesizeArticleWav(applicationContext, article, feedTitle)
                            }.getOrNull()
                            if (wavFile != null) {
                                resolvedEpisodes.add(null)
                                resolvedItems.add(
                                    PodcastPlaybackManager.buildArticleMediaItem(
                                        article = article,
                                        feedTitle = feedTitle,
                                        fallbackFeedArt = feed?.imageUrl,
                                        localAudioFile = wavFile
                                    )
                                )
                            }
                        }
                        continue
                    }
                    val (rawId, sourceList) = PodcastPlaybackManager.stripListPrefix(item.mediaId)
                    val ep = findEpisodeById(db, rawId, preferRecent = sourceList == PodcastPlaybackManager.NODE_RECENT)
                    if (ep != null && !ep.audioUrl.isNullOrBlank()) {
                        resolvedEpisodes.add(ep)
                        resolvedItems.add(
                            PodcastPlaybackManager.buildPlayableMediaItem(
                                episode = ep,
                                mediaId = item.mediaId,
                                albumTitle = ep.podcastTitle,
                                sourceList = sourceList,
                                fallbackArtworkUrl = podcastArtMap[ep.podcastId]
                            )
                        )
                    } else if (item.localConfiguration?.uri != null) {
                        resolvedEpisodes.add(null)
                        resolvedItems.add(item)
                    }
                }
                val safeIdx = startIndex.coerceIn(0, (resolvedItems.size - 1).coerceAtLeast(0))
                val targetItem = resolvedItems.getOrNull(safeIdx)
                val targetEp = resolvedEpisodes.getOrNull(safeIdx)
                val posMs = when {
                    startPositionMs != C.TIME_UNSET && startPositionMs > 0L -> startPositionMs
                    targetEp != null -> targetEp.playbackPositionSec.toLong().coerceAtLeast(0L) * 1000L
                    else -> 0L
                }
                if (targetEp != null) {
                    withContext(Dispatchers.Main) {
                        PodcastPlaybackManager.syncStateFromExternalLoad(targetEp, (posMs / 1000L).toInt())
                    }
                } else if (PodcastPlaybackManager.isArticleItem(targetItem)) {
                    withContext(Dispatchers.Main) {
                        PodcastPlaybackManager.prepareForArticlePlayback()
                    }
                    PodcastPlaybackManager.extractArticleId(targetItem)?.let {
                        PodcastPlaybackManager.markArticleAsReadAsync(it)
                    }
                }
                future.set(MediaItemsWithStartPosition(resolvedItems, safeIdx, posMs))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val future = SettableFuture.create<MutableList<MediaItem>>()
            serviceScope.launch {
                val db = PodcastDatabase.getInstance(applicationContext)
                val podcastArtMap = runCatching {
                    db.podcastDao().getAll().associate { it.id to it.artworkUrl?.takeIf { u -> u.isNotBlank() } }
                }.getOrDefault(emptyMap())
                val updated = mediaItems.map { item ->
                    if (PodcastPlaybackManager.isArticleItem(item)) {
                        val articleId = PodcastPlaybackManager.extractArticleId(item)
                        val flussoDb = FlussoDatabase.getInstance(applicationContext)
                        val article = articleId?.let { flussoDb.articleDao().getById(it) }
                        if (article != null) {
                            val feed = runCatching {
                                flussoDb.feedDao().getAll().firstOrNull { it.id == article.feedId }
                            }.getOrNull()
                            val feedTitle = feed?.title?.takeIf { it.isNotBlank() } ?: "Flusso"
                            val wavFile = runCatching {
                                ArticleTtsAudioHelper.synthesizeArticleWav(applicationContext, article, feedTitle)
                            }.getOrNull()
                            if (wavFile != null) {
                                PodcastPlaybackManager.buildArticleMediaItem(
                                    article = article,
                                    feedTitle = feedTitle,
                                    fallbackFeedArt = feed?.imageUrl,
                                    localAudioFile = wavFile
                                )
                            } else {
                                item
                            }
                        } else {
                            item
                        }
                    } else {
                        val (rawId, sourceList) = PodcastPlaybackManager.stripListPrefix(item.mediaId)
                        val ep = findEpisodeById(db, rawId, preferRecent = sourceList == PodcastPlaybackManager.NODE_RECENT)
                        if (ep != null && !ep.audioUrl.isNullOrBlank()) {
                            PodcastPlaybackManager.buildPlayableMediaItem(
                                episode = ep,
                                mediaId = item.mediaId,
                                albumTitle = ep.podcastTitle,
                                sourceList = sourceList,
                                fallbackArtworkUrl = podcastArtMap[ep.podcastId]
                            )
                        } else {
                            item
                        }
                    }
                }.toMutableList()
                future.set(updated)
            }
            return future
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaItemsWithStartPosition>()
            serviceScope.launch {
                val db = PodcastDatabase.getInstance(applicationContext)
                val dao = db.episodeDao()
                val podcastArtMap = runCatching {
                    db.podcastDao().getAll().associate { it.id to it.artworkUrl?.takeIf { u -> u.isNotBlank() } }
                }.getOrDefault(emptyMap())
                val (lastId, savedSec) = PodcastPlaybackManager.getLastPlayedPrefs()
                val lastCandidate = lastId?.let { id ->
                    findEpisodeById(db, id, preferRecent = false)
                }?.takeIf { ep ->
                    !ep.audioUrl.isNullOrBlank() &&
                        !isEpisodeNearlyCompleted(if (ep.id == lastId && savedSec > 0) savedSec else ep.playbackPositionSec, ep.durationSec)
                }
                val target = (lastCandidate
                    ?: dao.getFavoriteEpisodes().firstOrNull { !it.audioUrl.isNullOrBlank() }
                    ?: PodcastRepository.getCachedRecentEpisodesAcrossSubscriptions(db, limit = 1).firstOrNull { !it.audioUrl.isNullOrBlank() }
                    ?: dao.getRecentEpisodes(1).firstOrNull { !it.audioUrl.isNullOrBlank() })

                if (target == null) {
                    future.setException(UnsupportedOperationException("Nessun episodio disponibile da riprendere"))
                    return@launch
                }

                val resumeSec = if (target.id == lastId && savedSec > 0) savedSec else target.playbackPositionSec
                val fallbackArt = podcastArtMap[target.podcastId]
                resolveArtworkUrl(target, podcastArtMap)?.let { artUrl ->
                    PodcastArtworkProvider.prefetchArtworks(applicationContext, listOf(artUrl), pinned = true)
                }
                val item = PodcastPlaybackManager.buildPlayableMediaItem(
                    episode = target,
                    mediaId = target.id,
                    albumTitle = target.podcastTitle,
                    sourceList = null,
                    fallbackArtworkUrl = fallbackArt
                )
                if (isForPlayback) {
                    withContext(Dispatchers.Main) {
                        PodcastPlaybackManager.syncStateFromExternalLoad(target, resumeSec.coerceAtLeast(0))
                    }
                }
                future.set(
                    MediaItemsWithStartPosition(
                        listOf(item),
                        0,
                        resumeSec.toLong().coerceAtLeast(0L) * 1000L
                    )
                )
            }
            return future
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setNotificationId(NOTIFICATION_ID)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_stat_flusso)
            }
        setMediaNotificationProvider(notificationProvider)

        val player = buildSessionPlayer(PodcastPlaybackManager.ensurePlayer(this))
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_SECTION, "podcasts")
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            200,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setId("flusso_podcast_library")
            .setSessionActivity(sessionActivity)
            .setMediaButtonPreferences(ImmutableList.of(buildSkipBackButton(), buildSkipForwardButton()))
            .build()
            .also { session ->
                addSession(session)
                PodcastPlaybackManager.attachSession(session)
            }

        // Warm up memory cache & pinned artworks so Android Auto has covers/recents even on cold start
        serviceScope.launch {
            runCatching {
                val db = PodcastDatabase.getInstance(applicationContext)
                val cachedRecents = PodcastRepository.getCachedRecentEpisodesAcrossSubscriptions(db, limit = 10)
                if (cachedRecents.isNotEmpty()) {
                    PodcastPlaybackManager.cacheRemoteRecentEpisodes(cachedRecents)
                }
                PodcastRepository.syncPinnedArtworksForDb(db, applicationContext)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        mediaLibrarySession?.let { session ->
            if (!isSessionAdded(session)) {
                addSession(session)
            }
            if (intent?.action == ACTION_START_PLAYBACK &&
                (session.player.playWhenReady || session.player.isPlaying)
            ) {
                onUpdateNotification(session, true)
            }
        }
        return result
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            PodcastPlaybackManager.stopAndClose()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mediaLibrarySession?.let { session ->
            PodcastPlaybackManager.detachSession(session)
            if (isSessionAdded(session)) {
                removeSession(session)
            }
            session.release()
        }
        mediaLibrarySession = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildSessionPlayer(player: Player): Player {
        return object : ForwardingPlayer(player) {
            override fun seekToNext() {
                if (isCommandAvailable(Player.COMMAND_SEEK_FORWARD)) {
                    seekForward()
                }
            }

            override fun seekToNextMediaItem() {
                if (isCommandAvailable(Player.COMMAND_SEEK_FORWARD)) {
                    seekForward()
                }
            }
        }
    }

    private fun buildSkipBackButton(): CommandButton {
        return CommandButton.Builder(CommandButton.ICON_SKIP_BACK_15)
            .setDisplayName("-15s")
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setSlots(CommandButton.SLOT_BACK)
            .build()
    }

    private fun buildSkipForwardButton(): CommandButton {
        return CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_15)
            .setDisplayName("+15s")
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setSlots(CommandButton.SLOT_FORWARD)
            .build()
    }

    private fun buildFolderItem(
        id: String,
        title: String,
        subtitle: String?,
        artworkUrl: String? = null,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS
    ): MediaItem {
        val extras = Bundle().apply {
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
        }
        val contentArtUri = artworkUrl?.takeIf { it.isNotBlank() && it.startsWith("http", true) }?.let { url ->
            PodcastArtworkProvider.getArtworkContentUri(applicationContext, url)
        }
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .apply { if (contentArtUri != null) setArtworkUri(contentArtUri) }
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(meta)
            .build()
    }

    private fun buildEmptyNoticeItem(id: String, title: String, subtitle: String): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setIsBrowsable(false)
            .setIsPlayable(false)
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(meta)
            .build()
    }

    private fun resolveArtworkUrl(
        episode: PodcastEpisodeEntity,
        podcastArtMap: Map<String, String?>
    ): String? {
        return episode.artworkUrl?.takeIf { it.isNotBlank() && it.startsWith("http", true) }
            ?: podcastArtMap[episode.podcastId]?.takeIf { it.isNotBlank() && it.startsWith("http", true) }
    }

    private fun <T> paginateList(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (items.isEmpty()) return emptyList()
        val safePage = page.coerceAtLeast(0).toLong()
        val safeSize = pageSize.coerceAtLeast(1).toLong()
        val total = items.size.toLong()
        val from = (safePage * safeSize).coerceAtMost(total).toInt()
        val to = (from.toLong() + safeSize).coerceAtMost(total).toInt()
        return if (from >= to) emptyList() else items.subList(from, to)
    }

    private suspend fun findEpisodeById(
        db: PodcastDatabase,
        rawId: String,
        preferRecent: Boolean
    ): PodcastEpisodeEntity? {
        return if (preferRecent) {
            PodcastRepository.getCachedRecentEpisodeById(db, rawId)
                ?: PodcastPlaybackManager.getCachedRemoteRecentEpisodes().firstOrNull { it.id == rawId }
                ?: db.episodeDao().getById(rawId)
        } else {
            db.episodeDao().getById(rawId)
                ?: PodcastRepository.getCachedRecentEpisodeById(db, rawId)
                ?: PodcastPlaybackManager.getCachedRemoteRecentEpisodes().firstOrNull { it.id == rawId }
        }
    }

    private suspend fun searchEpisodesMerged(
        db: PodcastDatabase,
        rawQuery: String
    ): List<PodcastEpisodeEntity> {
        val q = rawQuery.trim()
        if (q.isEmpty()) return emptyList()
        val localMatches = db.episodeDao().searchEpisodes(q)
        val cachedMatches = db.recentCacheDao().searchEpisodes(q).map { it.toEpisodeEntity() }
        val localById = localMatches.associateBy { it.id }
        val seen = HashSet<String>()
        val merged = mutableListOf<PodcastEpisodeEntity>()
        for (ep in localMatches) {
            if (!ep.audioUrl.isNullOrBlank() && seen.add(ep.id)) merged.add(ep)
        }
        for (ep in cachedMatches) {
            if (!ep.audioUrl.isNullOrBlank() && seen.add(ep.id)) {
                merged.add(localById[ep.id] ?: ep)
            }
        }
        merged.sortByDescending { it.pubDate }
        return merged.take(25)
    }

    /**
     * Cache-first loader for Android Auto `Recenti`:
     * - Returns persistent DB cache immediately so offline opens are never empty.
     * - Triggers a non-blocking background refresh when cache is stale (> 5 min).
     * - Only blocks on network if DB cache is completely empty (very first run ever).
     */
    private suspend fun loadCachedRecentEpisodesAndRefreshIfNeeded(
        db: PodcastDatabase
    ): List<PodcastEpisodeEntity> {
        val cached = PodcastRepository.getCachedRecentEpisodesAcrossSubscriptions(db, limit = 10)
        if (cached.isNotEmpty()) {
            PodcastPlaybackManager.cacheRemoteRecentEpisodes(cached)
            val oldestAt = runCatching { db.recentCacheDao().getOldestCachedAt() }.getOrNull() ?: 0L
            val isStale = (System.currentTimeMillis() - oldestAt) > STALE_RECENT_CACHE_MS
            if (isStale) {
                triggerBackgroundRecentRefresh()
            }
            return cached
        }
        // Cold empty cache (first run ever): try fetching once
        val fresh = runCatching {
            PodcastRepository.fetchLatestEpisodesAcrossSubscriptions(db, limit = 10)
        }.getOrDefault(emptyList())
        if (fresh.isNotEmpty()) {
            PodcastPlaybackManager.cacheRemoteRecentEpisodes(fresh)
            return fresh
        }
        return emptyList()
    }

    private fun triggerBackgroundRecentRefresh() {
        if (!recentRefreshInFlight.compareAndSet(false, true)) return
        serviceScope.launch {
            try {
                val db = PodcastDatabase.getInstance(applicationContext)
                val fresh = runCatching {
                    PodcastRepository.fetchLatestEpisodesAcrossSubscriptions(db, limit = 10)
                }.getOrDefault(emptyList())
                if (fresh.isNotEmpty()) {
                    PodcastPlaybackManager.cacheRemoteRecentEpisodes(fresh)
                    PodcastRepository.syncPinnedArtworksForDb(db, applicationContext)
                    mediaLibrarySession?.notifyChildrenChanged(PodcastPlaybackManager.NODE_RECENT, fresh.size, null)
                    mediaLibrarySession?.notifyChildrenChanged(PodcastPlaybackManager.ROOT_ID, 3, null)
                }
            } finally {
                recentRefreshInFlight.set(false)
            }
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Riproduzione Podcast",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Controlli multimediali per la riproduzione podcast in background e Android Auto"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }
}
