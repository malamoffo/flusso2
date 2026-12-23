package com.flusso.app.features.podcasts.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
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
import com.flusso.app.data.network.FlussoHttpClient
import com.flusso.app.features.podcasts.data.DismissedPodcastEpisodeEntity
import com.flusso.app.features.podcasts.data.PodcastDatabase
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.features.podcasts.data.isEpisodeNearlyCompleted
import com.flusso.app.features.podcasts.ui.PodcastPlaybackState
import com.flusso.app.util.FeedNotificationManager
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Application-scoped podcast playback engine powered by Media3 [ExoPlayer] and
 * integrated with [PodcastPlaybackService] ([MediaLibraryService]) for background playback,
 * system media notifications, lockscreen controls, and Android Auto.
 */
@OptIn(UnstableApi::class)
object PodcastPlaybackManager {
    const val ROOT_ID = "root"
    const val NODE_QUEUE = "auto_queue"
    const val NODE_RECENT = "auto_recent"

    private const val PREFIX_QUEUE = "queue:"
    private const val PREFIX_RECENT = "recent:"
    private const val EXTRA_EPISODE_ID = "flusso_episode_id"
    private const val EXTRA_SOURCE_LIST = "flusso_source_list"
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
                    val finishedId = epId
                    if (finishedId != null) {
                        markCompletedAndRemoveAsync(finishedId)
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
                startTicker()
            } else {
                stopTicker()
                val epId = currentTrackId ?: _state.value.activeEpisodeId
                if (epId != null && player != null && player.playbackState != Player.STATE_BUFFERING) {
                    maybeCompleteNearlyFinished(epId, posSec, durSec)
                }
                persistCurrentPosition(force = true)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val prevId = currentTrackId
            val nextEpId = extractEpisodeId(mediaItem)

            if (prevId != null && prevId != nextEpId) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    isEpisodeNearlyCompleted(lastTrackPosSec, lastTrackDurSec)
                ) {
                    markCompletedAndRemoveAsync(prevId)
                } else {
                    persistPositionAsync(prevId, lastTrackPosSec, lastTrackDurSec)
                }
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
            val msg = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    "Connessione internet assente. La riproduzione riprenderà quando torna la rete."
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    "Flusso audio temporaneamente non disponibile sul server."
                else -> "Impossibile riprodurre questo episodio."
            }
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    error = msg
                )
            }
            persistCurrentPosition(force = true)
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

    fun notifyLibraryChanged() {
        val session = librarySession ?: return
        scope.launch {
            runCatching {
                val ctx = appContext ?: return@launch
                val db = PodcastDatabase.getInstance(ctx)
                val (favCount, recentCount) = withContext(Dispatchers.IO) {
                    db.episodeDao().getFavoriteEpisodes().size to db.episodeDao().getRecentEpisodes(10).size
                }
                session.notifyChildrenChanged(ROOT_ID, 2, null)
                session.notifyChildrenChanged(NODE_QUEUE, favCount, null)
                session.notifyChildrenChanged(NODE_RECENT, recentCount, null)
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
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
            saveLastPlayedPrefs(epId, _state.value.currentPositionSec)
            ensureServiceStarted(context)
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
        if (currentId == episode.id && player.mediaItemCount > 0 && player.playbackState != Player.STATE_IDLE) {
            _activeEpisode.value = episode
            if (startAtSec != null) {
                seekTo(startAtSec, ctx, episode)
            }
            player.play()
            ensureServiceStarted(ctx)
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
        ensureServiceStarted(ctx)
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
            if (exoPlayer?.isPlaying != true) {
                maybeCompleteNearlyFinished(epId, clamped, maxSec)
            }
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
        val rawArt = episode.artworkUrl?.takeIf { it.startsWith("http", true) }
            ?: fallbackArtworkUrl?.takeIf { it.startsWith("http", true) }

        val contentArtUri = appContext?.let { ctx ->
            PodcastArtworkProvider.getArtworkContentUri(ctx, rawArt)
        } ?: rawArt?.let { Uri.parse(it) }

        val extras = bundleOf(EXTRA_EPISODE_ID to episode.id).apply {
            if (sourceList != null) putString(EXTRA_SOURCE_LIST, sourceList)
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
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
            .setDurationMs(episode.durationSec?.takeIf { it > 0 }?.toLong()?.times(1000L))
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

    fun extractEpisodeId(mediaItem: MediaItem?): String? {
        if (mediaItem == null) return null
        val extraId = mediaItem.mediaMetadata.extras?.getString(EXTRA_EPISODE_ID)
        if (!extraId.isNullOrBlank()) return extraId
        return stripListPrefix(mediaItem.mediaId).first
    }

    fun stripListPrefix(mediaId: String): Pair<String, String?> {
        return when {
            mediaId.startsWith(PREFIX_QUEUE) -> mediaId.removePrefix(PREFIX_QUEUE) to NODE_QUEUE
            mediaId.startsWith(PREFIX_RECENT) -> mediaId.removePrefix(PREFIX_RECENT) to NODE_RECENT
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
        episodeCache[episode.id] = episode
        completedIds.remove(episode.id)
        lastPersistedEpisodeId = episode.id
        lastPersistedSec = startPosSec
        _activeEpisode.value = episode
        _state.update {
            it.copy(
                activeEpisodeId = episode.id,
                currentPositionSec = startPosSec,
                durationSec = episode.durationSec ?: 0,
                error = null
            )
        }
        saveLastPlayedPrefs(episode.id, startPosSec)
        appContext?.let { PodcastAudioCache.prefetch(it, episode.audioUrl) }
    }

    private fun saveLastPlayedPrefs(episodeId: String, posSec: Int) {
        val ctx = appContext ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_EPISODE_ID, episodeId)
            .putInt(KEY_LAST_POSITION_SEC, posSec.coerceAtLeast(0))
            .apply()
    }

    private fun ensureServiceStarted(context: Context) {
        runCatching {
            val intent = Intent(context.applicationContext, PodcastPlaybackService::class.java)
            context.applicationContext.startService(intent)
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
        val effectiveDur = if (durSec > 0) durSec else (_activeEpisode.value?.durationSec ?: 0)
        if (isEpisodeNearlyCompleted(posSec, effectiveDur) && completedIds.add(episodeId)) {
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
 * exposing the Android Auto browse tree (`Coda` = all favorites, `Recenti` = latest 10 episodes).
 */
@OptIn(UnstableApi::class)
class PodcastPlaybackService : MediaLibraryService() {

    companion object {
        const val CHANNEL_ID = "flusso2_podcast_playback"
        const val NOTIFICATION_ID = 2002
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
            val rootParams = LibraryParams.Builder().setExtras(extras).build()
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
                        db.podcastDao().getAll().associate { it.id to it.artworkUrl }
                    }.getOrDefault(emptyMap())

                    val allItems: List<MediaItem> = when (parentId) {
                        PodcastPlaybackManager.ROOT_ID -> {
                            val favCount = dao.getFavoriteEpisodes().size
                            val recentCount = dao.getRecentEpisodes(10).size
                            listOf(
                                buildFolderItem(
                                    id = PodcastPlaybackManager.NODE_QUEUE,
                                    title = "Coda",
                                    subtitle = if (favCount == 1) "1 preferito" else "$favCount preferiti"
                                ),
                                buildFolderItem(
                                    id = PodcastPlaybackManager.NODE_RECENT,
                                    title = "Recenti",
                                    subtitle = "Ultimi $recentCount episodi"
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
                                val artUrls = favorites.mapNotNull { it.artworkUrl ?: podcastArtMap[it.podcastId] }
                                PodcastArtworkProvider.prefetchArtworks(applicationContext, artUrls)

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
                            val recents = dao.getRecentEpisodes(10)
                            if (recents.isEmpty()) {
                                listOf(
                                    buildEmptyNoticeItem(
                                        id = "empty_recents",
                                        title = "Nessun episodio recente",
                                        subtitle = "Iscriviti ai podcast nell'app"
                                    )
                                )
                            } else {
                                val artUrls = recents.mapNotNull { it.artworkUrl ?: podcastArtMap[it.podcastId] }
                                PodcastArtworkProvider.prefetchArtworks(applicationContext, artUrls)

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
                        else -> emptyList()
                    }
                    val safeSize = pageSize.coerceAtLeast(1)
                    val from = (page * safeSize).coerceAtMost(allItems.size)
                    val to = (from + safeSize).coerceAtMost(allItems.size)
                    val sliced = allItems.subList(from, to)
                    LibraryResult.ofItemList(ImmutableList.copyOf(sliced), params)
                }.onSuccess { result ->
                    future.set(result)
                }.onFailure {
                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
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
                    val dao = PodcastDatabase.getInstance(applicationContext).episodeDao()
                    when (mediaId) {
                        PodcastPlaybackManager.ROOT_ID -> LibraryResult.ofItem(
                            buildFolderItem(PodcastPlaybackManager.ROOT_ID, "Flusso Podcast", null),
                            null
                        )
                        PodcastPlaybackManager.NODE_QUEUE -> {
                            val favCount = dao.getFavoriteEpisodes().size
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
                            val recentCount = dao.getRecentEpisodes(10).size
                            LibraryResult.ofItem(
                                buildFolderItem(
                                    PodcastPlaybackManager.NODE_RECENT,
                                    "Recenti",
                                    "Ultimi $recentCount episodi"
                                ),
                                null
                            )
                        }
                        else -> {
                            val (rawId, sourceList) = PodcastPlaybackManager.stripListPrefix(mediaId)
                            val ep = dao.getById(rawId)
                            if (ep == null) {
                                LibraryResult.ofError(SessionError(SessionError.ERROR_BAD_VALUE, "Episodio non trovato"))
                            } else {
                                val fallbackArt = runCatching {
                                    PodcastDatabase.getInstance(applicationContext).podcastDao().getById(ep.podcastId)?.artworkUrl
                                }.getOrNull()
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
                    val dao = PodcastDatabase.getInstance(applicationContext).episodeDao()
                    if (query.isBlank()) 0 else dao.searchEpisodes(query.trim()).size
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
                    val dao = PodcastDatabase.getInstance(applicationContext).episodeDao()
                    val matches = if (query.isBlank()) emptyList() else dao.searchEpisodes(query.trim())
                    val mapped = matches.filter { !it.audioUrl.isNullOrBlank() }.map { ep ->
                        PodcastPlaybackManager.buildPlayableMediaItem(
                            episode = ep,
                            mediaId = ep.id,
                            albumTitle = ep.podcastTitle,
                            sourceList = null
                        )
                    }
                    val safeSize = pageSize.coerceAtLeast(1)
                    val from = (page * safeSize).coerceAtMost(mapped.size)
                    val to = (from + safeSize).coerceAtMost(mapped.size)
                    LibraryResult.ofItemList(ImmutableList.copyOf(mapped.subList(from, to)), params)
                }.onSuccess { result ->
                    future.set(result)
                }.onFailure {
                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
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
                    db.podcastDao().getAll().associate { it.id to it.artworkUrl }
                }.getOrDefault(emptyMap())

                val first = mediaItems.getOrNull(startIndex.coerceIn(0, (mediaItems.size - 1).coerceAtLeast(0)))
                    ?: mediaItems.firstOrNull()

                if (first != null && mediaItems.size == 1) {
                    val (rawId, sourceList) = PodcastPlaybackManager.stripListPrefix(first.mediaId)
                    if (sourceList == PodcastPlaybackManager.NODE_QUEUE ||
                        sourceList == PodcastPlaybackManager.NODE_RECENT
                    ) {
                        val list = if (sourceList == PodcastPlaybackManager.NODE_QUEUE) {
                            dao.getFavoriteEpisodes().filter { !it.audioUrl.isNullOrBlank() }
                        } else {
                            dao.getRecentEpisodes(10).filter { !it.audioUrl.isNullOrBlank() }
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

                // Fallback: resolve requested individual items from DB
                val resolvedEpisodes = mutableListOf<PodcastEpisodeEntity>()
                val resolvedItems = mutableListOf<MediaItem>()
                for (item in mediaItems) {
                    val (rawId, sourceList) = PodcastPlaybackManager.stripListPrefix(item.mediaId)
                    val ep = dao.getById(rawId)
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
                        resolvedItems.add(item)
                    }
                }
                val safeIdx = startIndex.coerceIn(0, (resolvedItems.size - 1).coerceAtLeast(0))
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
                val dao = PodcastDatabase.getInstance(applicationContext).episodeDao()
                val updated = mediaItems.map { item ->
                    val (rawId, sourceList) = PodcastPlaybackManager.stripListPrefix(item.mediaId)
                    val ep = dao.getById(rawId)
                    if (ep != null && !ep.audioUrl.isNullOrBlank()) {
                        PodcastPlaybackManager.buildPlayableMediaItem(
                            episode = ep,
                            mediaId = item.mediaId,
                            albumTitle = ep.podcastTitle,
                            sourceList = sourceList
                        )
                    } else {
                        item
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
                val dao = PodcastDatabase.getInstance(applicationContext).episodeDao()
                val (lastId, savedSec) = PodcastPlaybackManager.getLastPlayedPrefs()
                val target = (lastId?.let { dao.getById(it) } ?: dao.getRecentEpisodes(1).firstOrNull())
                    ?.takeIf { !it.audioUrl.isNullOrBlank() }

                if (target == null) {
                    future.set(MediaItemsWithStartPosition(emptyList(), 0, 0L))
                    return@launch
                }

                val resumeSec = if (target.id == lastId && savedSec > 0) savedSec else target.playbackPositionSec
                val item = PodcastPlaybackManager.buildPlayableMediaItem(
                    episode = target,
                    mediaId = target.id,
                    albumTitle = target.podcastTitle,
                    sourceList = null
                )
                withContext(Dispatchers.Main) {
                    PodcastPlaybackManager.syncStateFromExternalLoad(target, resumeSec.coerceAtLeast(0))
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

        val player = PodcastPlaybackManager.ensurePlayer(this)
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(FeedNotificationManager.EXTRA_OPEN_SECTION, "podcasts")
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
            .also { PodcastPlaybackManager.attachSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            PodcastPlaybackManager.stopAndClose()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mediaLibrarySession?.let { session ->
            PodcastPlaybackManager.detachSession(session)
            session.release()
        }
        mediaLibrarySession = null
        super.onDestroy()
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

    private fun buildFolderItem(id: String, title: String, subtitle: String?): MediaItem {
        val extras = Bundle().apply {
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
        }
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS)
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
