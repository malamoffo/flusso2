import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { getSafeUrl } from '../../services/rssEngine';
import {
  fetchPodcastChapters,
  isEpisodeNearlyCompleted,
  parseChaptersFromShowNotes,
} from './podcastEngine';
import {
  PodcastChapter,
  PodcastEpisode,
  PodcastPlaybackClockSnapshot,
  PodcastPlayerController,
} from './types';

const SPEED_STEPS = [1, 1.25, 1.5, 2];
const SKIP_SECONDS = 15;

interface UsePodcastAudioPlayerOptions {
  episodes: PodcastEpisode[];
  onSavePosition: (episodeId: string, positionSec: number) => void;
  onSaveChapters: (episodeId: string, chapters: PodcastChapter[]) => void;
  onCompleteAndRemove: (episodeId: string) => void;
}

/**
 * Self-contained HTML5 audio playback engine for Podcast Phase 2.
 * High-frequency playback clock updates (currentTime/duration) are emitted through an
 * external store subscription so MiniPlayer & expanded PlayerPanel update smoothly
 * without re-rendering App root or card lists 4x/sec.
 * Automatically completes and removes episodes on end or when < 30s remain.
 */
export function usePodcastAudioPlayer({
  episodes,
  onSavePosition,
  onSaveChapters,
  onCompleteAndRemove,
}: UsePodcastAudioPlayerOptions): PodcastPlayerController {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const loadedEpisodeIdRef = useRef<string | null>(null);
  const activeEpisodeSnapshotRef = useRef<PodcastEpisode | null>(null);
  const pendingSeekRef = useRef<number | null>(null);
  const lastSavedSecRef = useRef<number>(-1);
  const fetchedChaptersAttemptedRef = useRef<Set<string>>(new Set());
  const completedIdsRef = useRef<Set<string>>(new Set());

  const clockSnapshotRef = useRef<PodcastPlaybackClockSnapshot>({ currentTime: 0, duration: 0 });
  const timeListenersRef = useRef<Set<() => void>>(new Set());

  const [activeEpisodeId, setActiveEpisodeId] = useState<string | null>(null);
  const [isPlaying, setIsPlaying] = useState(false);
  const [isBuffering, setIsBuffering] = useState(false);
  const [playbackRate, setPlaybackRate] = useState(1);
  const [error, setError] = useState<string | null>(null);
  const [loadingChaptersId, setLoadingChaptersId] = useState<string | null>(null);

  const updateClock = useCallback((nextTime?: number, nextDuration?: number) => {
    const prev = clockSnapshotRef.current;
    const t = nextTime !== undefined ? nextTime : prev.currentTime;
    const d = nextDuration !== undefined ? nextDuration : prev.duration;
    if (Math.abs(t - prev.currentTime) < 0.05 && Math.abs(d - prev.duration) < 0.05) {
      return;
    }
    clockSnapshotRef.current = { currentTime: t, duration: d };
    timeListenersRef.current.forEach((listener) => listener());
  }, []);

  const subscribeTime = useCallback((listener: () => void) => {
    timeListenersRef.current.add(listener);
    return () => {
      timeListenersRef.current.delete(listener);
    };
  }, []);

  const getTimeSnapshot = useCallback(() => clockSnapshotRef.current, []);

  const episodesById = useMemo(() => {
    const map = new Map<string, PodcastEpisode>();
    for (const ep of episodes) map.set(ep.id, ep);
    return map;
  }, [episodes]);

  const activeEpisode = useMemo(() => {
    if (!activeEpisodeId) {
      activeEpisodeSnapshotRef.current = null;
      return null;
    }
    const found = episodesById.get(activeEpisodeId);
    if (found) {
      activeEpisodeSnapshotRef.current = found;
      return found;
    }
    return activeEpisodeSnapshotRef.current?.id === activeEpisodeId
      ? activeEpisodeSnapshotRef.current
      : null;
  }, [activeEpisodeId, episodesById]);

  const ensureAudio = useCallback(() => {
    if (!audioRef.current) {
      const audio = new Audio();
      audio.preload = 'metadata';
      audioRef.current = audio;
    }
    return audioRef.current;
  }, []);

  const maybeTriggerNearCompletion = useCallback(
    (episodeId: string, posSec: number, durSec?: number) => {
      if (completedIdsRef.current.has(episodeId)) return;
      const effectiveDur =
        durSec && Number.isFinite(durSec) && durSec > 0
          ? durSec
          : activeEpisodeSnapshotRef.current?.id === episodeId
            ? activeEpisodeSnapshotRef.current.durationSec
            : undefined;
      if (isEpisodeNearlyCompleted(posSec, effectiveDur)) {
        completedIdsRef.current.add(episodeId);
        onCompleteAndRemove(episodeId);
      }
    },
    [onCompleteAndRemove]
  );

  const persistPosition = useCallback(
    (episodeId: string, sec: number, force = false) => {
      const floored = Math.max(0, Math.floor(sec));
      if (!force && Math.abs(floored - lastSavedSecRef.current) < 5) return;
      lastSavedSecRef.current = floored;
      onSavePosition(episodeId, floored);
    },
    [onSavePosition]
  );

  // Wire HTML5 audio events once
  useEffect(() => {
    const audio = ensureAudio();

    const handleLoadedMetadata = () => {
      const dur = Number.isFinite(audio.duration) && audio.duration > 0 ? audio.duration : undefined;
      if (pendingSeekRef.current !== null) {
        const target = Math.max(0, pendingSeekRef.current);
        pendingSeekRef.current = null;
        try {
          audio.currentTime = Number.isFinite(audio.duration)
            ? Math.min(target, Math.max(0, audio.duration - 0.5))
            : target;
          updateClock(audio.currentTime, dur);
        } catch {
          if (dur !== undefined) updateClock(undefined, dur);
        }
      } else if (dur !== undefined) {
        updateClock(undefined, dur);
      }
      setIsBuffering(false);
    };

    const handleDurationChange = () => {
      if (Number.isFinite(audio.duration) && audio.duration > 0) {
        updateClock(undefined, audio.duration);
      }
    };

    const handleTimeUpdate = () => {
      updateClock(audio.currentTime, undefined);
      const id = loadedEpisodeIdRef.current;
      if (id) {
        persistPosition(id, audio.currentTime, false);
      }
    };

    const handlePlay = () => {
      setIsPlaying(true);
      setError(null);
    };

    const handlePause = () => {
      setIsPlaying(false);
      const id = loadedEpisodeIdRef.current;
      if (id) {
        persistPosition(id, audio.currentTime, true);
        const dur =
          Number.isFinite(audio.duration) && audio.duration > 0
            ? audio.duration
            : clockSnapshotRef.current.duration;
        maybeTriggerNearCompletion(id, audio.currentTime, dur);
      }
    };

    const handleWaiting = () => setIsBuffering(true);
    const handleCanPlay = () => setIsBuffering(false);

    const handleEnded = () => {
      setIsPlaying(false);
      setIsBuffering(false);
      const id = loadedEpisodeIdRef.current;
      if (id && !completedIdsRef.current.has(id)) {
        completedIdsRef.current.add(id);
        onCompleteAndRemove(id);
      }
      loadedEpisodeIdRef.current = null;
      activeEpisodeSnapshotRef.current = null;
      pendingSeekRef.current = null;
      setActiveEpisodeId(null);
      updateClock(0, 0);
    };

    const handleError = () => {
      setIsPlaying(false);
      setIsBuffering(false);
      setError('Impossibile riprodurre questo episodio.');
    };

    audio.addEventListener('loadedmetadata', handleLoadedMetadata);
    audio.addEventListener('durationchange', handleDurationChange);
    audio.addEventListener('timeupdate', handleTimeUpdate);
    audio.addEventListener('play', handlePlay);
    audio.addEventListener('pause', handlePause);
    audio.addEventListener('waiting', handleWaiting);
    audio.addEventListener('canplay', handleCanPlay);
    audio.addEventListener('ended', handleEnded);
    audio.addEventListener('error', handleError);

    return () => {
      audio.removeEventListener('loadedmetadata', handleLoadedMetadata);
      audio.removeEventListener('durationchange', handleDurationChange);
      audio.removeEventListener('timeupdate', handleTimeUpdate);
      audio.removeEventListener('play', handlePlay);
      audio.removeEventListener('pause', handlePause);
      audio.removeEventListener('waiting', handleWaiting);
      audio.removeEventListener('canplay', handleCanPlay);
      audio.removeEventListener('ended', handleEnded);
      audio.removeEventListener('error', handleError);
      audio.pause();
      audio.src = '';
    };
  }, [ensureAudio, maybeTriggerNearCompletion, onCompleteAndRemove, persistPosition, updateClock]);

  // Keep playback rate synced
  useEffect(() => {
    if (audioRef.current) {
      audioRef.current.playbackRate = playbackRate;
    }
  }, [playbackRate]);

  const getChaptersForEpisode = useCallback((episode: PodcastEpisode): PodcastChapter[] => {
    if (episode.chapters && episode.chapters.length > 0) return episode.chapters;
    return parseChaptersFromShowNotes(episode.showNotesHtml || episode.description, episode.durationSec);
  }, []);

  const ensureChaptersLoaded = useCallback(
    (episode: PodcastEpisode) => {
      if (episode.chapters && episode.chapters.length > 0) return;
      if (!episode.chaptersUrl) return;
      if (fetchedChaptersAttemptedRef.current.has(episode.id)) return;
      fetchedChaptersAttemptedRef.current.add(episode.id);
      setLoadingChaptersId(episode.id);
      fetchPodcastChapters(episode.chaptersUrl)
        .then((chapters) => {
          if (chapters.length > 0) {
            onSaveChapters(episode.id, chapters);
          }
        })
        .catch(() => {
          // silent fallback to show notes timestamps if any
        })
        .finally(() => {
          setLoadingChaptersId((prev) => (prev === episode.id ? null : prev));
        });
    },
    [onSaveChapters]
  );

  const loadAndPlay = useCallback(
    (episode: PodcastEpisode, startAtSec?: number) => {
      const safeAudio = getSafeUrl(episode.audioUrl);
      if (!safeAudio) {
        setError('Audio non disponibile per questo episodio.');
        return;
      }

      const audio = ensureAudio();
      const prevId = loadedEpisodeIdRef.current;
      if (prevId && prevId !== episode.id) {
        persistPosition(prevId, audio.currentTime, true);
      }

      ensureChaptersLoaded(episode);
      setError(null);
      activeEpisodeSnapshotRef.current = episode;
      setActiveEpisodeId(episode.id);

      const initialPos =
        startAtSec !== undefined
          ? Math.max(0, startAtSec)
          : Math.max(0, episode.playbackPositionSec || 0);

      if (loadedEpisodeIdRef.current !== episode.id) {
        loadedEpisodeIdRef.current = episode.id;
        lastSavedSecRef.current = -1;
        updateClock(initialPos, episode.durationSec || 0);
        setIsBuffering(true);
        pendingSeekRef.current = initialPos > 0 ? initialPos : null;
        audio.src = safeAudio;
        audio.playbackRate = playbackRate;
        audio.load();
        // Best-effort offline background caching via Cache API (CORS-safe)
        if (typeof caches !== 'undefined') {
          caches
            .open('flusso2-podcast-audio-v1')
            .then((cache) => cache.match(safeAudio).then((hit) => (hit ? undefined : cache.add(safeAudio))))
            .catch(() => {
              // ignore opaque/CORS/quota failures
            });
        }
      } else if (startAtSec !== undefined) {
        try {
          audio.currentTime = Number.isFinite(audio.duration)
            ? Math.min(initialPos, Math.max(0, audio.duration - 0.5))
            : initialPos;
          updateClock(audio.currentTime, undefined);
          persistPosition(episode.id, audio.currentTime, true);
        } catch {
          pendingSeekRef.current = initialPos;
        }
      }

      audio.play().catch((err) => {
        if (err?.name === 'AbortError') return;
        setIsBuffering(false);
        setIsPlaying(false);
        setError('Riproduzione bloccata dal browser o audio non raggiungibile.');
      });
    },
    [ensureAudio, ensureChaptersLoaded, persistPosition, playbackRate, updateClock]
  );

  const togglePlayEpisode = useCallback(
    (episode: PodcastEpisode) => {
      const audio = ensureAudio();
      if (loadedEpisodeIdRef.current === episode.id) {
        if (audio.paused) {
          audio.play().catch(() => {
            setError('Impossibile avviare la riproduzione.');
          });
        } else {
          audio.pause();
        }
        return;
      }
      loadAndPlay(episode);
    },
    [ensureAudio, loadAndPlay]
  );

  const togglePlayPause = useCallback(() => {
    if (!activeEpisode) return;
    togglePlayEpisode(activeEpisode);
  }, [activeEpisode, togglePlayEpisode]);

  const seekTo = useCallback(
    (seconds: number, episode?: PodcastEpisode) => {
      const target = Math.max(0, seconds);
      if (episode && loadedEpisodeIdRef.current !== episode.id) {
        loadAndPlay(episode, target);
        return;
      }
      const audio = audioRef.current;
      if (!audio || !loadedEpisodeIdRef.current) return;
      const maxDur =
        Number.isFinite(audio.duration) && audio.duration > 0
          ? audio.duration
          : clockSnapshotRef.current.duration;
      const clamped = maxDur > 0 ? Math.min(target, maxDur) : target;
      try {
        audio.currentTime = clamped;
        updateClock(clamped, undefined);
        const id = loadedEpisodeIdRef.current;
        persistPosition(id, clamped, true);
        if (audio.paused) {
          maybeTriggerNearCompletion(id, clamped, maxDur);
        }
      } catch {
        pendingSeekRef.current = clamped;
      }
    },
    [loadAndPlay, maybeTriggerNearCompletion, persistPosition, updateClock]
  );

  const skipBy = useCallback(
    (deltaSeconds: number, episode?: PodcastEpisode) => {
      const targetEp = episode || activeEpisode;
      if (!targetEp) return;
      if (loadedEpisodeIdRef.current !== targetEp.id) {
        const base = Math.max(0, targetEp.playbackPositionSec || 0);
        loadAndPlay(targetEp, Math.max(0, base + deltaSeconds));
        return;
      }
      const base = audioRef.current ? audioRef.current.currentTime : clockSnapshotRef.current.currentTime;
      seekTo(base + deltaSeconds, targetEp);
    },
    [activeEpisode, loadAndPlay, seekTo]
  );

  const jumpToChapter = useCallback(
    (episode: PodcastEpisode, startTime: number) => {
      loadAndPlay(episode, Math.max(0, startTime));
    },
    [loadAndPlay]
  );

  const cyclePlaybackRate = useCallback(() => {
    setPlaybackRate((prev) => {
      const idx = SPEED_STEPS.indexOf(prev);
      return SPEED_STEPS[(idx + 1) % SPEED_STEPS.length];
    });
  }, []);

  const stopAndClose = useCallback(() => {
    const audio = audioRef.current;
    const prevId = loadedEpisodeIdRef.current;
    if (audio && prevId) {
      const dur =
        Number.isFinite(audio.duration) && audio.duration > 0
          ? audio.duration
          : clockSnapshotRef.current.duration;
      if (!completedIdsRef.current.has(prevId)) {
        persistPosition(prevId, audio.currentTime, true);
        maybeTriggerNearCompletion(prevId, audio.currentTime, dur);
      }
      audio.pause();
      audio.src = '';
    }
    loadedEpisodeIdRef.current = null;
    activeEpisodeSnapshotRef.current = null;
    pendingSeekRef.current = null;
    setActiveEpisodeId(null);
    setIsPlaying(false);
    setIsBuffering(false);
    updateClock(0, 0);
    setError(null);
  }, [maybeTriggerNearCompletion, persistPosition, updateClock]);

  // Media Session integration for lockscreen & media keys
  useEffect(() => {
    if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;
    const ms = navigator.mediaSession;
    if (!activeEpisode) {
      ms.metadata = null;
      return;
    }
    try {
      ms.metadata = new MediaMetadata({
        title: activeEpisode.title,
        artist: activeEpisode.podcastTitle,
        artwork: activeEpisode.artworkUrl
          ? [{ src: activeEpisode.artworkUrl, sizes: '512x512', type: 'image/jpeg' }]
          : [],
      });
      ms.setActionHandler('play', () => togglePlayPause());
      ms.setActionHandler('pause', () => togglePlayPause());
      ms.setActionHandler('seekbackward', () => skipBy(-SKIP_SECONDS));
      ms.setActionHandler('seekforward', () => skipBy(SKIP_SECONDS));
      ms.setActionHandler('seekto', (details) => {
        if (typeof details.seekTime === 'number') seekTo(details.seekTime);
      });
    } catch {
      // ignore unsupported MediaSession handlers
    }
  }, [activeEpisode, seekTo, skipBy, togglePlayPause]);

  return useMemo(
    () => ({
      activeEpisode,
      isPlaying,
      isBuffering,
      get currentTime() {
        return clockSnapshotRef.current.currentTime;
      },
      get duration() {
        return clockSnapshotRef.current.duration;
      },
      playbackRate,
      error,
      loadingChaptersId,
      subscribeTime,
      getTimeSnapshot,
      getChaptersForEpisode,
      ensureChaptersLoaded,
      togglePlayEpisode,
      togglePlayPause,
      seekTo,
      skipBy,
      jumpToChapter,
      cyclePlaybackRate,
      stopAndClose,
    }),
    [
      activeEpisode,
      isPlaying,
      isBuffering,
      playbackRate,
      error,
      loadingChaptersId,
      subscribeTime,
      getTimeSnapshot,
      getChaptersForEpisode,
      ensureChaptersLoaded,
      togglePlayEpisode,
      togglePlayPause,
      seekTo,
      skipBy,
      jumpToChapter,
      cyclePlaybackRate,
      stopAndClose,
    ]
  );
}
