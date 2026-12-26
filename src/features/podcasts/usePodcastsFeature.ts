import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useDebouncedStorage } from '../../utils/useDebouncedStorage';
import {
  clearPodcastDirectoryMiss,
  fetchPodcastFeed,
  getCachedRecentEpisodesForPodcast,
  isEpisodeNearlyCompleted,
  recordPodcastDirectoryMiss,
  recordPodcastRefreshFailure,
  recordPodcastRefreshSuccess,
  removePodcastRecentCache,
  removePodcastSyncMeta,
  resolveRssPodcastFromDirectories,
  setCachedRecentEpisodesForPodcast,
  shouldSkipPodcastAutoRefresh,
  shouldSkipPodcastDirectoryLookup,
  STORAGE_PODCAST_DISMISSED_KEY,
  STORAGE_PODCAST_EPISODES_KEY,
  STORAGE_PODCASTS_KEY,
} from './podcastEngine';
import { RefreshProgress } from '../../types';
import { Podcast, PodcastChapter, PodcastEpisode } from './types';
import { usePodcastAudioPlayer } from './usePodcastAudioPlayer';

const MAX_DISMISSED_IDS = 2000;

/**
 * Self-contained React state controller for the Web Podcasts module (1:1 parity with Android's
 * `PodcastViewModel`).
 *
 * Key invariants for future maintainers / AI agents:
 * - **Read/unread policy**: Opening, scrolling past, or playing an episode NEVER marks it as read.
 *   Only favoriting or clicking "Mark all" changes read status.
 * - **Transient `inspectedEpisode`**: When a user clicks one of the latest-10 episodes inside a
 *   subscribed podcast modal and that episode is already read or not in the local unread queue,
 *   `openAndExpandEpisode()` displays it transiently at the top of `visibleEpisodes` without
 *   inserting it as unread or counting it in `unreadCount`. It is cleared on collapse, excluded from
 *   `markAllVisible()`, included in `playerEpisodes` for seamless playback, and promoted into
 *   `episodes` (as `isFavorite: 1, isRead: 1`) if the user taps the favorite button.
 * - **Startup sync**: Upgrades raw RSS subscriptions via Apple/Spreaker directories and refreshes
 *   all latest-10 episode caches in the background without wiping existing cache on error.
 */
function appendDismissedIds(prev: string[], additions: string[]): string[] {
  if (additions.length === 0) return prev;
  const seen = new Set(prev);
  let changed = false;
  const next = [...prev];
  for (const id of additions) {
    if (id && !seen.has(id)) {
      seen.add(id);
      next.push(id);
      changed = true;
    }
  }
  if (!changed) return prev;
  return next.length > MAX_DISMISSED_IDS ? next.slice(next.length - MAX_DISMISSED_IDS) : next;
}

function loadStored<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

function normalizeUrlKey(url: string): string {
  return (url || '').trim().toLowerCase().replace(/^https?:\/\//, '').replace(/^www\./, '').replace(/\/+$/, '');
}

function ensureUniquePodcasts(items: Podcast[]): Podcast[] {
  const seenIds = new Set<string>();
  const seenUrls = new Set<string>();
  const out: Podcast[] = [];
  for (const item of items) {
    if (!item || typeof item !== 'object') continue;
    const urlKey = normalizeUrlKey(item.feedUrl);
    if (urlKey && seenUrls.has(urlKey)) continue;
    if (urlKey) seenUrls.add(urlKey);
    const id = item.id && !seenIds.has(item.id) ? item.id : crypto.randomUUID();
    seenIds.add(id);
    out.push(id === item.id ? item : { ...item, id });
  }
  return out;
}

function ensureUniqueEpisodes(items: PodcastEpisode[]): PodcastEpisode[] {
  const seenIds = new Set<string>();
  const out: PodcastEpisode[] = [];
  for (const item of items) {
    if (!item || typeof item !== 'object') continue;
    if (!item.id || seenIds.has(item.id)) continue;
    seenIds.add(item.id);
    out.push(item);
  }
  return out.sort((a, b) => b.pubDate - a.pubDate);
}

/**
 * Self-contained React hook owning ALL Podcast Phase 1 state & business logic.
 * - NO scroll or view auto-read.
 * - Read/Unread changes ONLY via mark-all button or favoriting.
 */
export function usePodcastsFeature(searchQuery: string) {
  const [podcasts, setPodcasts] = useState<Podcast[]>(() =>
    ensureUniquePodcasts(loadStored<Podcast[]>(STORAGE_PODCASTS_KEY, []))
  );

  const initialBootstrap = useMemo(() => {
    const rawDismissed = loadStored<string[]>(STORAGE_PODCAST_DISMISSED_KEY, []);
    const validDismissed = Array.isArray(rawDismissed)
      ? rawDismissed.filter((x): x is string => typeof x === 'string' && x.length > 0)
      : [];
    const dismissedSet = new Set(validDismissed);
    const rawEpisodes = ensureUniqueEpisodes(
      loadStored<PodcastEpisode[]>(STORAGE_PODCAST_EPISODES_KEY, [])
    );
    const autoPrunedIds: string[] = [];
    const kept = rawEpisodes.filter((ep) => {
      if (dismissedSet.has(ep.id)) return false;
      if (isEpisodeNearlyCompleted(ep.playbackPositionSec, ep.durationSec)) {
        autoPrunedIds.push(ep.id);
        return false;
      }
      if (ep.isRead && !ep.isFavorite) {
        autoPrunedIds.push(ep.id);
        return false;
      }
      return true;
    });
    return {
      dismissed: appendDismissedIds(validDismissed, autoPrunedIds),
      episodes: kept,
    };
  }, []);

  const [dismissedIds, setDismissedIds] = useState<string[]>(initialBootstrap.dismissed);
  const dismissedIdsRef = useRef<Set<string>>(new Set(initialBootstrap.dismissed));
  useEffect(() => {
    dismissedIdsRef.current = new Set(dismissedIds);
  }, [dismissedIds]);

  const [episodes, setEpisodes] = useState<PodcastEpisode[]>(initialBootstrap.episodes);
  const [podcastFilter, setPodcastFilter] = useState<string>('all');
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [refreshProgress, setRefreshProgress] = useState<RefreshProgress | null>(null);
  const [isAddOpen, setIsAddOpen] = useState(false);
  const [isAdding, setIsAdding] = useState(false);
  const [addError, setAddError] = useState<string | null>(null);
  const [refreshError, setRefreshError] = useState<string | null>(null);
  const [selectedEpisodeId, setSelectedEpisodeId] = useState<string | null>(null);
  const [inspectedEpisode, setInspectedEpisode] = useState<PodcastEpisode | null>(null);
  const refreshAbortRef = useRef<AbortController | null>(null);

  useDebouncedStorage(STORAGE_PODCASTS_KEY, podcasts, 600);
  useDebouncedStorage(STORAGE_PODCAST_EPISODES_KEY, episodes, 600);
  useDebouncedStorage(STORAGE_PODCAST_DISMISSED_KEY, dismissedIds, 600);

  const visibleEpisodes = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    const base = episodes.filter((ep) => {
      if (ep.isRead) return false;
      if (podcastFilter !== 'all' && ep.podcastId !== podcastFilter) return false;
      if (q) {
        const hitTitle = ep.title.toLowerCase().includes(q);
        const hitPodcast = ep.podcastTitle.toLowerCase().includes(q);
        const hitDesc = ep.description.toLowerCase().includes(q);
        if (!hitTitle && !hitPodcast && !hitDesc) return false;
      }
      return true;
    });
    if (
      inspectedEpisode &&
      selectedEpisodeId === inspectedEpisode.id &&
      !base.some((ep) => ep.id === inspectedEpisode.id)
    ) {
      const liveMatch = episodes.find((ep) => ep.id === inspectedEpisode.id);
      return [liveMatch || inspectedEpisode, ...base];
    }
    return base;
  }, [episodes, podcastFilter, searchQuery, inspectedEpisode, selectedEpisodeId]);

  const savedEpisodes = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return episodes.filter((ep) => {
      if (!ep.isFavorite) return false;
      if (q) {
        const hitTitle = ep.title.toLowerCase().includes(q);
        const hitPodcast = ep.podcastTitle.toLowerCase().includes(q);
        const hitDesc = ep.description.toLowerCase().includes(q);
        if (!hitTitle && !hitPodcast && !hitDesc) return false;
      }
      return true;
    });
  }, [episodes, searchQuery]);

  const unreadCount = useMemo(
    () => episodes.filter((ep) => !ep.isRead).length,
    [episodes]
  );

  const savedCount = useMemo(
    () => episodes.filter((ep) => Boolean(ep.isFavorite)).length,
    [episodes]
  );

  const handleEpisodeClick = useCallback((episode: PodcastEpisode) => {
    // Deliberately does NOT mark as read on view/open (requirement #5)
    setSelectedEpisodeId((prev) => {
      const next = prev === episode.id ? null : episode.id;
      if (next === null) {
        setInspectedEpisode(null);
      } else {
        setInspectedEpisode((cur) => (cur && cur.id === next ? cur : null));
      }
      return next;
    });
  }, []);

  const openAndExpandEpisode = useCallback((episode: PodcastEpisode) => {
    setPodcastFilter((prev) => (prev !== 'all' && prev !== episode.podcastId ? 'all' : prev));
    const alreadyUnread = episodes.some((ep) => ep.id === episode.id && !ep.isRead);
    setInspectedEpisode(alreadyUnread ? null : episode);
    setSelectedEpisodeId(episode.id);
  }, [episodes]);

  const handleCollapseEpisode = useCallback(() => {
    setSelectedEpisodeId(null);
    setInspectedEpisode(null);
  }, []);

  const addDismissed = useCallback((ids: string[]) => {
    if (ids.length === 0) return;
    ids.forEach((id) => dismissedIdsRef.current.add(id));
    setDismissedIds((prev) => appendDismissedIds(prev, ids));
  }, []);

  const completeAndRemoveEpisode = useCallback((episodeId: string) => {
    addDismissed([episodeId]);
    setEpisodes((prev) => prev.filter((ep) => ep.id !== episodeId));
    setSelectedEpisodeId((prev) => (prev === episodeId ? null : prev));
    setInspectedEpisode((prev) => (prev?.id === episodeId ? null : prev));
  }, [addDismissed]);

  const toggleFavorite = useCallback((episodeId: string) => {
    const now = Date.now();
    let shouldDismiss = false;
    setEpisodes((prev) => {
      const exists = prev.some((ep) => ep.id === episodeId);
      if (!exists && inspectedEpisode && inspectedEpisode.id === episodeId) {
        return ensureUniqueEpisodes([
          {
            ...inspectedEpisode,
            isFavorite: 1,
            isRead: 1,
            readAt: now,
          },
          ...prev,
        ]);
      }
      return prev.flatMap((ep) => {
        if (ep.id !== episodeId) return [ep];
        const nextFav = ep.isFavorite ? 0 : 1;
        if (!nextFav && ep.isRead) {
          shouldDismiss = true;
          return [];
        }
        // Favoriting is the only action besides the mark-all button allowed to change read/unread status
        return [{
          ...ep,
          isFavorite: nextFav,
          isRead: nextFav ? 1 : ep.isRead,
          readAt: nextFav ? now : ep.readAt,
        }];
      });
    });
    if (shouldDismiss) {
      addDismissed([episodeId]);
      setSelectedEpisodeId((prev) => (prev === episodeId ? null : prev));
      setInspectedEpisode((prev) => (prev?.id === episodeId ? null : prev));
    }
  }, [addDismissed, inspectedEpisode]);

  const markAllVisible = useCallback(() => {
    const targets = visibleEpisodes.filter(
      (ep) => !ep.isRead && ep.id !== inspectedEpisode?.id
    );
    const visibleIds = new Set(targets.map((ep) => ep.id));
    if (visibleIds.size === 0) return;
    const removedNonFavIds = targets
      .filter((ep) => !ep.isFavorite)
      .map((ep) => ep.id);
    addDismissed(removedNonFavIds);
    setEpisodes((prev) =>
      prev.filter((ep) => {
        if (!visibleIds.has(ep.id)) return true;
        return Boolean(ep.isFavorite);
      })
    );
  }, [visibleEpisodes, addDismissed, inspectedEpisode]);

  const saveEpisodePosition = useCallback((episodeId: string, positionSec: number) => {
    setEpisodes((prev) => {
      let changed = false;
      const next = prev.map((ep) => {
        if (ep.id !== episodeId) return ep;
        if ((ep.playbackPositionSec || 0) === positionSec) return ep;
        changed = true;
        return { ...ep, playbackPositionSec: positionSec };
      });
      return changed ? next : prev;
    });
    setInspectedEpisode((prev) =>
      prev && prev.id === episodeId && (prev.playbackPositionSec || 0) !== positionSec
        ? { ...prev, playbackPositionSec: positionSec }
        : prev
    );
  }, []);

  const saveEpisodeChapters = useCallback((episodeId: string, chapters: PodcastChapter[]) => {
    if (chapters.length === 0) return;
    setEpisodes((prev) =>
      prev.map((ep) => (ep.id === episodeId ? { ...ep, chapters } : ep))
    );
    setInspectedEpisode((prev) =>
      prev && prev.id === episodeId ? { ...prev, chapters } : prev
    );
  }, []);

  const playerEpisodes = useMemo(() => {
    if (inspectedEpisode && !episodes.some((ep) => ep.id === inspectedEpisode.id)) {
      return [inspectedEpisode, ...episodes];
    }
    return episodes;
  }, [episodes, inspectedEpisode]);

  const player = usePodcastAudioPlayer({
    episodes: playerEpisodes,
    onSavePosition: saveEpisodePosition,
    onSaveChapters: saveEpisodeChapters,
    onCompleteAndRemove: completeAndRemoveEpisode,
  });

  const addPodcast = useCallback(async (candidate: {
    feedUrl: string;
    title?: string;
    author?: string;
    artworkUrl?: string;
    description?: string;
    source?: 'apple' | 'spreaker' | 'rss';
  }) => {
    setIsAdding(true);
    setAddError(null);
    try {
      const targetUrl = candidate.feedUrl.trim();
      const targetKey = normalizeUrlKey(targetUrl);
      if (podcasts.some((p) => normalizeUrlKey(p.feedUrl) === targetKey)) {
        setAddError('Podcast già presente.');
        return;
      }
      const parsed = await fetchPodcastFeed(targetUrl, {
        title: candidate.title,
        author: candidate.author,
        artworkUrl: candidate.artworkUrl,
        description: candidate.description,
        source: candidate.source || 'rss',
      });
      const maxPub = parsed.episodes.reduce((max, ep) => (ep.pubDate > max ? ep.pubDate : max), 0);
      const podcastWithPubDate: Podcast =
        maxPub > 0 ? { ...parsed.podcast, lastEpisodePubDate: maxPub } : parsed.podcast;
      setPodcasts((prev) => ensureUniquePodcasts([...prev, podcastWithPubDate]));
      if (parsed.episodes.length > 0) {
        setCachedRecentEpisodesForPodcast(podcastWithPubDate.id, parsed.episodes);
        setEpisodes((prev) => {
          const map = new Map(prev.map((ep) => [ep.id, ep]));
          for (const ep of parsed.episodes) {
            if (dismissedIdsRef.current.has(ep.id)) continue;
            if (!map.has(ep.id)) map.set(ep.id, ep);
          }
          return ensureUniqueEpisodes(Array.from(map.values()));
        });
      }
      setIsAddOpen(false);
    } catch (err: any) {
      setAddError(err?.message || 'Impossibile leggere il feed del podcast.');
    } finally {
      setIsAdding(false);
    }
  }, [podcasts]);

  const removePodcast = useCallback((podcastId: string) => {
    if (player.activeEpisode?.podcastId === podcastId) {
      player.stopAndClose();
    }
    removePodcastRecentCache(podcastId);
    removePodcastSyncMeta(podcastId);
    setPodcasts((prev) => prev.filter((p) => p.id !== podcastId));
    setEpisodes((prev) => prev.filter((ep) => ep.podcastId !== podcastId));
    setPodcastFilter((prev) => (prev === podcastId ? 'all' : prev));
    setSelectedEpisodeId(null);
    setInspectedEpisode(null);
  }, [player]);

  const refreshPodcasts = useCallback(async (podcastsOverride?: Podcast[], isManual = true) => {
    const activePodcasts = podcastsOverride ?? podcasts;
    if (isRefreshing) {
      refreshAbortRef.current?.abort();
      refreshAbortRef.current = null;
      setIsRefreshing(false);
      setRefreshProgress(null);
      return;
    }
    if (activePodcasts.length === 0) return;

    const controller = new AbortController();
    refreshAbortRef.current = controller;
    setIsRefreshing(true);
    setRefreshError(null);
    const total = activePodcasts.length;
    let completed = 0;
    let bytesDownloaded = 0;
    setRefreshProgress({
      current: 0,
      total,
      status: 'Aggiornamento podcast...',
      bytesDownloaded: 0,
    });

    try {
      const updatedPodcasts: Podcast[] = new Array(total);
      const fetchedEpisodes: PodcastEpisode[] = [];
      let lastErr: string | null = null;
      let cursor = 0;

      const workerCount = Math.min(4, total);
      await Promise.all(
        Array.from({ length: workerCount }, async () => {
          while (cursor < total) {
            if (controller.signal.aborted) break;
            const idx = cursor++;
            const pod = activePodcasts[idx];
            const hasRecentCache = getCachedRecentEpisodesForPodcast(pod.id).length > 0;
            const needsFullFetch = !pod.artworkUrl || !hasRecentCache;
            if (!isManual && !needsFullFetch && shouldSkipPodcastAutoRefresh(pod.id)) {
              updatedPodcasts[idx] = pod;
              completed += 1;
              setRefreshProgress({
                current: completed,
                total,
                status: 'Aggiornamento podcast...',
                bytesDownloaded,
              });
              continue;
            }
            const fetchMeta = needsFullFetch
              ? { ...pod, etag: undefined, lastModified: undefined }
              : pod;
            const streamOpts =
              !needsFullFetch && pod.lastEpisodePubDate && pod.lastEpisodePubDate > 0
                ? { sincePubDateMs: pod.lastEpisodePubDate }
                : undefined;
            try {
              const res = await fetchPodcastFeed(
                pod.feedUrl,
                fetchMeta,
                controller.signal,
                false,
                streamOpts
              );
              bytesDownloaded += res.bytesDownloaded || 0;
              recordPodcastRefreshSuccess(pod.id);
              const maxPub = res.episodes.reduce((max, ep) => (ep.pubDate > max ? ep.pubDate : max), 0);
              const resolvedLastPub = Math.max(pod.lastEpisodePubDate || 0, maxPub);
              updatedPodcasts[idx] =
                resolvedLastPub > 0
                  ? { ...res.podcast, lastEpisodePubDate: resolvedLastPub }
                  : res.podcast;
              if (!res.notModified && res.episodes.length > 0) {
                setCachedRecentEpisodesForPodcast(pod.id, res.episodes);
                fetchedEpisodes.push(...res.episodes);
              }
            } catch (err: any) {
              if (controller.signal.aborted) return;
              recordPodcastRefreshFailure(pod.id);
              const errMsg: string = err?.message || `Errore su ${pod.title}`;
              lastErr = errMsg;
              updatedPodcasts[idx] = {
                ...pod,
                lastRefreshStatus: 'error',
                error: errMsg,
              };
            } finally {
              if (!controller.signal.aborted) {
                completed += 1;
                setRefreshProgress({
                  current: completed,
                  total,
                  status: 'Aggiornamento podcast...',
                  bytesDownloaded,
                });
              }
            }
          }
        })
      );

      if (!controller.signal.aborted) {
        setPodcasts(ensureUniquePodcasts(updatedPodcasts.filter(Boolean)));
        if (fetchedEpisodes.length > 0) {
          setEpisodes((prev) => {
            const map = new Map(prev.map((ep) => [ep.id, ep]));
            for (const ep of fetchedEpisodes) {
              if (dismissedIdsRef.current.has(ep.id)) continue;
              const old = map.get(ep.id);
              if (old) {
                map.set(ep.id, {
                  ...ep,
                  artworkUrl: ep.artworkUrl || old.artworkUrl,
                  isRead: old.isRead,
                  readAt: old.readAt,
                  isFavorite: old.isFavorite,
                  playbackPositionSec: old.playbackPositionSec,
                  chapters:
                    ep.chapters && ep.chapters.length > 0 ? ep.chapters : old.chapters,
                });
              } else {
                map.set(ep.id, ep);
              }
            }
            return ensureUniqueEpisodes(Array.from(map.values()));
          });
        }
        if (lastErr && fetchedEpisodes.length === 0) {
          setRefreshError(lastErr);
        }
      }
    } finally {
      setIsRefreshing(false);
      setRefreshProgress(null);
      refreshAbortRef.current = null;
    }
  }, [isRefreshing, podcasts, episodes]);

  const startupSyncPodcasts = useCallback(async () => {
    if (podcasts.length === 0) return;
    const rssIndices = podcasts
      .map((pod, index) => (!pod.source || pod.source === 'rss' ? index : -1))
      .filter((idx) => idx >= 0);

    let effectiveList = podcasts;
    if (rssIndices.length > 0) {
      const ownerByFeedKey = new Map(
        podcasts.map((p) => [normalizeUrlKey(p.feedUrl), p.id] as const)
      );
      const nextPodcasts = [...podcasts];
      let anyUpdated = false;
      let cursor = 0;
      const workerCount = Math.min(3, rssIndices.length);

      await Promise.all(
        Array.from({ length: workerCount }, async () => {
          while (cursor < rssIndices.length) {
            const idx = rssIndices[cursor++];
            const pod = podcasts[idx];
            if (shouldSkipPodcastDirectoryLookup(pod.id)) continue;
            try {
              const match = await resolveRssPodcastFromDirectories(pod);
              if (!match) {
                recordPodcastDirectoryMiss(pod.id);
                continue;
              }
              clearPodcastDirectoryMiss(pod.id);
              const newSource: 'apple' | 'spreaker' = match.sources.includes('apple') ? 'apple' : 'spreaker';
              const currentFeedKey = normalizeUrlKey(pod.feedUrl);
              const matchFeedKey = normalizeUrlKey(match.feedUrl);
              const ownerId = ownerByFeedKey.get(matchFeedKey);
              const canUseMatchFeed = Boolean(matchFeedKey && (!ownerId || ownerId === pod.id));
              const resolvedFeedUrl = canUseMatchFeed ? match.feedUrl : pod.feedUrl;
              const feedUrlChanged = matchFeedKey !== currentFeedKey && canUseMatchFeed;
              const nextLastPub = Math.max(pod.lastEpisodePubDate || 0, match.lastReleaseDate || 0);

              nextPodcasts[idx] = {
                ...pod,
                title: match.title?.trim() || pod.title,
                author: match.author?.trim() || pod.author,
                feedUrl: resolvedFeedUrl,
                artworkUrl: match.artworkUrl || pod.artworkUrl,
                description: match.description?.trim() || pod.description,
                source: newSource,
                etag: feedUrlChanged ? undefined : pod.etag,
                lastModified: feedUrlChanged ? undefined : pod.lastModified,
                lastEpisodePubDate: nextLastPub > 0 ? nextLastPub : pod.lastEpisodePubDate,
              };
              anyUpdated = true;
            } catch {
              // ignore individual lookup errors
            }
          }
        })
      );

      if (anyUpdated) {
        effectiveList = ensureUniquePodcasts(nextPodcasts);
        setPodcasts(effectiveList);
      }
    }

    await refreshPodcasts(effectiveList, false);

    // Only backfill latest-10 metadata cache for podcasts that don't have cached entries yet
    // (avoiding a redundant full download of every unchanged feed at startup).
    const missingCacheList = effectiveList.filter(
      (pod) => pod?.feedUrl && getCachedRecentEpisodesForPodcast(pod.id).length === 0
    );
    if (missingCacheList.length > 0) {
      void (async () => {
        let cursor = 0;
        const total = missingCacheList.length;
        const workerCount = Math.min(4, total);
        await Promise.all(
          Array.from({ length: workerCount }, async () => {
            while (cursor < total) {
              const pod = missingCacheList[cursor++];
              if (!pod?.feedUrl) continue;
              try {
                const parsed = await fetchPodcastFeed(
                  pod.feedUrl,
                  { ...pod, etag: undefined, lastModified: undefined },
                  undefined,
                  false,
                  { maxItems: 10 }
                );
                if (parsed.episodes.length > 0) {
                  setCachedRecentEpisodesForPodcast(pod.id, parsed.episodes);
                }
              } catch {
                // preserve existing cache on error
              }
            }
          })
        );
      })();
    }
  }, [podcasts, refreshPodcasts]);

  const importPodcastsOpml = useCallback(async (
    items: { title: string; feedUrl: string; link?: string }[]
  ): Promise<{ added: number; skipped: number; failed: number }> => {
    const existingKeys = new Set(podcasts.map((p) => normalizeUrlKey(p.feedUrl)));
    let added = 0;
    let skipped = 0;
    let failed = 0;
    const newPodcasts: Podcast[] = [];
    const newEpisodes: PodcastEpisode[] = [];
    const pendingItems: { title: string; feedUrl: string }[] = [];

    for (const item of items) {
      const feedUrl = item.feedUrl.trim();
      const key = normalizeUrlKey(feedUrl);
      if (!feedUrl || existingKeys.has(key)) {
        skipped += 1;
        continue;
      }
      existingKeys.add(key);
      pendingItems.push({ title: item.title, feedUrl });
    }

    let cursor = 0;
    const workerCount = Math.min(4, Math.max(1, pendingItems.length));
    if (pendingItems.length > 0) {
      await Promise.all(
        Array.from({ length: workerCount }, async () => {
          while (cursor < pendingItems.length) {
            const item = pendingItems[cursor++];
            try {
              const parsed = await fetchPodcastFeed(item.feedUrl, {
                title: item.title,
                source: 'rss',
              });
              const maxPub = parsed.episodes.reduce((max, ep) => (ep.pubDate > max ? ep.pubDate : max), 0);
              newPodcasts.push(
                maxPub > 0 ? { ...parsed.podcast, lastEpisodePubDate: maxPub } : parsed.podcast
              );
              if (parsed.episodes.length > 0) {
                newEpisodes.push(...parsed.episodes);
              }
              added += 1;
            } catch {
              failed += 1;
            }
          }
        })
      );
    }

    if (newPodcasts.length > 0) {
      setPodcasts((prev) => ensureUniquePodcasts([...prev, ...newPodcasts]));
    }
    if (newEpisodes.length > 0) {
      setEpisodes((prev) => {
        const map = new Map(prev.map((ep) => [ep.id, ep]));
        for (const ep of newEpisodes) {
          if (dismissedIdsRef.current.has(ep.id)) continue;
          if (!map.has(ep.id)) map.set(ep.id, ep);
        }
        return ensureUniqueEpisodes(Array.from(map.values()));
      });
    }
    return { added, skipped, failed };
  }, [podcasts]);

  return {
    podcasts,
    episodes,
    visibleEpisodes,
    savedEpisodes,
    unreadCount,
    savedCount,
    podcastFilter,
    isRefreshing,
    refreshProgress,
    isAddOpen,
    isAdding,
    addError,
    refreshError,
    selectedEpisodeId,
    setPodcastFilter,
    setIsAddOpen,
    clearAddError: () => setAddError(null),
    handleEpisodeClick,
    openAndExpandEpisode,
    handleCollapseEpisode,
    toggleFavorite,
    markAllVisible,
    addPodcast,
    removePodcast,
    refreshPodcasts,
    startupSyncPodcasts,
    importPodcastsOpml,
    player,
  };
}
