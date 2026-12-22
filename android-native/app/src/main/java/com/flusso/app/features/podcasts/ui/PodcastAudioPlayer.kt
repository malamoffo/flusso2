package com.flusso.app.features.podcasts.ui

import android.content.Context
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.features.podcasts.playback.PodcastPlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

data class PodcastPlaybackState(
    val activeEpisodeId: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionSec: Int = 0,
    val durationSec: Int = 0,
    val playbackRate: Float = 1.0f,
    val error: String? = null
)

/**
 * Thin ViewModel-facing facade over [PodcastPlaybackManager] & [PodcastPlaybackService].
 * Audio ownership lives in the foreground media service so playback survives Activity/ViewModel
 * teardown, screen lock, and app switching, with MediaStyle notification & MediaSession controls.
 */
class PodcastAudioPlayer(
    context: Context,
    @Suppress("UNUSED_PARAMETER") scope: CoroutineScope,
    @Suppress("UNUSED_PARAMETER") onPersistPosition: (episodeId: String, positionSec: Int) -> Unit
) {
    private val appContext = context.applicationContext

    init {
        PodcastPlaybackManager.init(appContext)
    }

    val state: StateFlow<PodcastPlaybackState> = PodcastPlaybackManager.state
    val activeEpisode: StateFlow<PodcastEpisodeEntity?> = PodcastPlaybackManager.activeEpisode

    fun togglePlayEpisode(episode: PodcastEpisodeEntity, startAtSec: Int? = null) {
        PodcastPlaybackManager.togglePlayEpisode(appContext, episode, startAtSec)
    }

    fun togglePlayPause() {
        PodcastPlaybackManager.togglePlayPause(appContext)
    }

    fun loadAndPlay(episode: PodcastEpisodeEntity, startAtSec: Int? = null) {
        PodcastPlaybackManager.loadAndPlay(appContext, episode, startAtSec)
    }

    fun seekTo(targetSec: Int, episode: PodcastEpisodeEntity? = null) {
        PodcastPlaybackManager.seekTo(targetSec, appContext, episode)
    }

    fun skipBy(deltaSec: Int, episode: PodcastEpisodeEntity? = null) {
        PodcastPlaybackManager.skipBy(deltaSec, appContext, episode)
    }

    fun cyclePlaybackRate() {
        PodcastPlaybackManager.cyclePlaybackRate()
    }

    fun stopAndClose() {
        PodcastPlaybackManager.stopAndClose()
    }

    /**
     * Intentionally does NOT stop background playback when a ViewModel is cleared.
     * Playback is only stopped via [stopAndClose], the notification Close action,
     * or removing the currently playing podcast.
     */
    fun release() {
        // Managed by PodcastPlaybackService / PodcastPlaybackManager.
    }
}
