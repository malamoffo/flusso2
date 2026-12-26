import React, { useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { AnimatePresence, motion } from 'motion/react';
import {
  Check,
  Clock,
  ExternalLink,
  Headphones,
  Loader2,
  Plus,
  Trash2,
  X,
} from 'lucide-react';
import { getSafeUrl } from '../../services/rssEngine';
import {
  fetchPodcastFeed,
  fetchRelatedPodcasts,
  formatDuration,
  formatEpisodeDate,
  getCachedRecentEpisodesForPodcast,
  isPodcastDetailInCooldown,
  recordPodcastRefreshFailure,
  recordPodcastRefreshSuccess,
  setCachedRecentEpisodesForPodcast,
} from './podcastEngine';
import { Podcast, PodcastEpisode, PodcastSearchResult } from './types';

interface PodcastInfoModalProps {
  podcast: Podcast | null;
  episodes: PodcastEpisode[];
  subscribedPodcasts?: Podcast[];
  mode?: 'subscribed' | 'discover';
  isSubscribed?: boolean;
  isSubscribing?: boolean;
  isLoadingPreview?: boolean;
  onClose: () => void;
  onRemovePodcast?: (podcastId: string) => void;
  onSubscribe?: () => void;
  onSelectRelated?: (item: PodcastSearchResult) => void;
  onOpenWebUrl: (url: string) => void;
  onSelectEpisode?: (episode: PodcastEpisode) => void;
}

const normUrl = (u: string) =>
  (u || '').trim().toLowerCase().replace(/^https?:\/\//, '').replace(/^www\./, '').replace(/\/+$/, '');

const RelatedThumbnail: React.FC<{
  item: PodcastSearchResult;
  isSubscribed: boolean;
  onClick: () => void;
}> = ({ item, isSubscribed, onClick }) => {
  const [imgFailed, setImgFailed] = useState(false);

  return (
    <button
      type="button"
      onClick={onClick}
      className="group text-left flex flex-col gap-1.5 cursor-pointer focus:outline-none"
    >
      <div className="relative w-full aspect-square rounded-xl overflow-hidden bg-emerald-950/60 border border-emerald-400/20 group-hover:border-emerald-400/65 transition-colors flex items-center justify-center">
        {item.artworkUrl && !imgFailed ? (
          <img
            src={item.artworkUrl}
            alt={item.title}
            loading="lazy"
            decoding="async"
            referrerPolicy="no-referrer"
            onError={() => setImgFailed(true)}
            className="w-full h-full object-cover group-hover:scale-[1.03] transition-transform duration-200"
          />
        ) : (
          <Headphones className="w-6 h-6 text-emerald-400/75" />
        )}
        {isSubscribed && (
          <span className="absolute top-1 right-1 w-4 h-4 rounded-full bg-emerald-500 text-[#031a10] flex items-center justify-center shadow-md">
            <Check className="w-2.5 h-2.5 stroke-[3]" />
          </span>
        )}
      </div>
      <p className="text-[10px] font-medium text-gray-300 leading-tight line-clamp-2 group-hover:text-emerald-200 transition-colors">
        {item.title}
      </p>
    </button>
  );
};

/**
 * Detail modal for both subscribed podcasts (`mode === 'subscribed'`) and search/related previews
 * (`mode === 'discover'`).
 *
 * Key invariants for future maintainers / AI agents:
 * - In `'subscribed'` mode, the "Ultimi 10 episodi" list hydrates immediately from the persistent
 *   recent cache (`getCachedRecentEpisodesForPodcast`), refreshes silently in the background, and
 *   retains cached data on network errors (setting `remoteError = 'offline_cached'` with a retry pill).
 * - Clicking ANY episode in `'subscribed'` mode MUST invoke `onSelectEpisode` so the episode opens
 *   inside the in-app Podcasts section card — never fall through to `onOpenWebUrl`. Only `'discover'`
 *   mode falls back to opening the episode URL in the in-app browser.
 */
export const PodcastInfoModal: React.FC<PodcastInfoModalProps> = ({
  podcast,
  episodes,
  subscribedPodcasts = [],
  mode = 'subscribed',
  isSubscribed = true,
  isSubscribing = false,
  isLoadingPreview = false,
  onClose,
  onRemovePodcast,
  onSubscribe,
  onSelectRelated,
  onOpenWebUrl,
  onSelectEpisode,
}) => {
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [imgFailed, setImgFailed] = useState(false);
  const [related, setRelated] = useState<PodcastSearchResult[]>([]);
  const [isLoadingRelated, setIsLoadingRelated] = useState(false);
  const [remoteEpisodes, setRemoteEpisodes] = useState<PodcastEpisode[]>([]);
  const [isLoadingRemote, setIsLoadingRemote] = useState(false);
  const [remoteError, setRemoteError] = useState<string | null>(null);
  const [remoteReloadKey, setRemoteReloadKey] = useState(0);

  useEffect(() => {
    setConfirmDelete(false);
    setImgFailed(false);
  }, [podcast?.id, podcast?.feedUrl]);

  useEffect(() => {
    if (!podcast || mode !== 'subscribed' || !podcast.feedUrl) {
      setRemoteEpisodes([]);
      setIsLoadingRemote(false);
      setRemoteError(null);
      return;
    }
    const controller = new AbortController();
    const cached = getCachedRecentEpisodesForPodcast(podcast.id);
    setRemoteEpisodes(cached);
    setRemoteError(null);
    setIsLoadingRemote(cached.length === 0);

    const hasCache = cached.length > 0;
    const isForcedRetry = remoteReloadKey > 0;
    if (!isForcedRetry && hasCache && isPodcastDetailInCooldown(podcast.id)) {
      setIsLoadingRemote(false);
      return () => controller.abort();
    }

    fetchPodcastFeed(
      podcast.feedUrl,
      hasCache ? podcast : { ...podcast, etag: undefined, lastModified: undefined },
      controller.signal,
      false,
      {
        sincePubDateMs: hasCache ? podcast.lastEpisodePubDate : undefined,
        maxItems: 10,
      }
    )
      .then((parsed) => {
        if (controller.signal.aborted) return;
        recordPodcastRefreshSuccess(podcast.id);
        if (parsed.notModified) {
          setRemoteError(null);
          return;
        }
        const fresh = parsed.episodes
          .slice()
          .sort((a, b) => b.pubDate - a.pubDate)
          .slice(0, 10);
        if (fresh.length > 0) {
          setCachedRecentEpisodesForPodcast(podcast.id, fresh);
          setRemoteEpisodes(fresh);
          setRemoteError(null);
        }
      })
      .catch(() => {
        if (controller.signal.aborted) return;
        recordPodcastRefreshFailure(podcast.id);
        setRemoteError(cached.length > 0 ? 'offline_cached' : 'Impossibile caricare gli episodi dalla fonte.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setIsLoadingRemote(false);
      });

    return () => controller.abort();
  }, [podcast?.id, podcast?.feedUrl, mode, remoteReloadKey]);

  useEffect(() => {
    if (!podcast || !podcast.title) {
      setRelated([]);
      setIsLoadingRelated(false);
      return;
    }
    const controller = new AbortController();
    setRelated([]);
    setIsLoadingRelated(true);
    fetchRelatedPodcasts(
      {
        title: podcast.title,
        author: podcast.author,
        feedUrl: podcast.feedUrl,
      },
      controller.signal
    )
      .then((items) => {
        if (!controller.signal.aborted) setRelated(items);
      })
      .catch(() => {
        if (!controller.signal.aborted) setRelated([]);
      })
      .finally(() => {
        if (!controller.signal.aborted) setIsLoadingRelated(false);
      });
    return () => controller.abort();
  }, [podcast?.feedUrl, podcast?.title, podcast?.author]);

  const localEpisodesForPodcast = useMemo(() => {
    if (!podcast || mode !== 'subscribed') return [];
    return episodes.filter((ep) => ep.podcastId === podcast.id);
  }, [podcast, episodes, mode]);

  const latestEpisodes = useMemo(() => {
    if (!podcast) return [];
    const source = mode === 'subscribed' ? remoteEpisodes : episodes;
    return source
      .slice()
      .sort((a, b) => b.pubDate - a.pubDate)
      .slice(0, 10);
  }, [podcast, episodes, remoteEpisodes, mode]);

  const effectiveLoadingEpisodes = mode === 'subscribed' ? isLoadingRemote : isLoadingPreview;

  const subscribedKeys = useMemo(
    () => new Set(subscribedPodcasts.map((p) => normUrl(p.feedUrl))),
    [subscribedPodcasts]
  );

  const safeWebsiteUrl = podcast ? getSafeUrl(podcast.websiteUrl) : '';
  const safeArt = podcast && !imgFailed ? getSafeUrl(podcast.artworkUrl) : '';

  const modalContent = (
    <AnimatePresence>
      {podcast && (
        <div
          key="podcast-info-modal-overlay"
          className="fixed inset-0 z-[80] flex items-center justify-center p-3 sm:p-4 bg-black/75 backdrop-blur-md overflow-y-auto"
          onClick={onClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.94, y: 12 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.94, y: 12 }}
            transition={{ type: 'spring', damping: 26, stiffness: 260 }}
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-md my-auto max-h-[86dvh] rounded-[28px] border border-emerald-400/35 bg-zinc-950/96 backdrop-blur-2xl shadow-[0_20px_60px_rgba(0,0,0,0.65),0_0_32px_rgba(16,185,129,0.18)] flex flex-col overflow-hidden text-white"
          >
            {/* Header */}
            <div className="flex items-center justify-between px-5 py-4 border-b border-white/10 shrink-0">
              <div className="flex items-center gap-2 text-emerald-300 text-xs font-bold uppercase tracking-wider">
                <Headphones className="w-4 h-4" />
                <span>Dettagli Podcast</span>
              </div>
              <button
                type="button"
                onClick={onClose}
                className="p-1.5 rounded-full bg-white/5 hover:bg-white/15 text-gray-300 cursor-pointer"
                aria-label="Chiudi"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {/* Body */}
            <div className="flex-1 overflow-y-auto p-5 space-y-4">
              <div className="flex items-start gap-3.5">
                <div className="w-20 h-20 rounded-2xl overflow-hidden bg-black/60 border border-emerald-400/30 flex items-center justify-center shrink-0">
                  {safeArt ? (
                    <img
                      src={safeArt}
                      alt={podcast.title}
                      referrerPolicy="no-referrer"
                      onError={() => setImgFailed(true)}
                      className="w-full h-full object-contain"
                    />
                  ) : (
                    <Headphones className="w-8 h-8 text-emerald-400" />
                  )}
                </div>
                <div className="min-w-0 flex-1 space-y-1">
                  <h3 className="text-base font-bold text-white leading-snug">{podcast.title}</h3>
                  {podcast.author && (
                    <p className="text-xs text-emerald-300/90 truncate">{podcast.author}</p>
                  )}
                  <div className="flex items-center gap-2 pt-1 flex-wrap">
                    {podcast.source && (
                      <span className="px-2 py-0.5 rounded-full text-[10px] font-semibold uppercase tracking-wide bg-emerald-500/15 border border-emerald-400/30 text-emerald-200">
                        {podcast.source}
                      </span>
                    )}
                    {podcast.lastFetched && (
                      <span className="text-[10px] text-gray-400">
                        Agg. {formatEpisodeDate(podcast.lastFetched)}
                      </span>
                    )}
                  </div>
                </div>
              </div>

              {podcast.description ? (
                <p className="text-xs text-gray-300 leading-relaxed">{podcast.description}</p>
              ) : isLoadingPreview ? (
                <p className="text-xs text-emerald-300/70 italic flex items-center gap-1.5">
                  <Loader2 className="w-3 h-3 animate-spin" />
                  Caricamento descrizione...
                </p>
              ) : null}

              <div className="flex gap-2 flex-wrap">
                {safeWebsiteUrl && (
                  <button
                    type="button"
                    onClick={() => onOpenWebUrl(safeWebsiteUrl)}
                    className="flex-1 py-2.5 px-3.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                  >
                    <ExternalLink className="w-3.5 h-3.5" />
                    Apri pagina podcast
                  </button>
                )}

                {mode === 'discover' ? (
                  <button
                    type="button"
                    disabled={isSubscribed || isSubscribing}
                    onClick={() => onSubscribe?.()}
                    className={`py-2.5 px-4 rounded-xl text-xs font-semibold border flex items-center justify-center gap-1.5 transition-colors ${
                      isSubscribed
                        ? 'bg-emerald-500/15 border-emerald-400/35 text-emerald-200 cursor-default'
                        : 'bg-emerald-600 hover:bg-emerald-700 border-emerald-500 text-white cursor-pointer disabled:opacity-60'
                    } ${!safeWebsiteUrl ? 'flex-1' : ''}`}
                  >
                    {isSubscribing ? (
                      <>
                        <Loader2 className="w-3.5 h-3.5 animate-spin" />
                        Iscrizione...
                      </>
                    ) : isSubscribed ? (
                      <>
                        <Check className="w-3.5 h-3.5" />
                        Già iscritto
                      </>
                    ) : (
                      <>
                        <Plus className="w-3.5 h-3.5" />
                        Iscriviti
                      </>
                    )}
                  </button>
                ) : onRemovePodcast ? (
                  <button
                    type="button"
                    onClick={() => {
                      if (confirmDelete) {
                        onRemovePodcast(podcast.id);
                        onClose();
                      } else {
                        setConfirmDelete(true);
                      }
                    }}
                    className={`py-2.5 px-3.5 rounded-xl text-xs font-semibold border flex items-center justify-center gap-1.5 cursor-pointer transition-colors ${
                      confirmDelete
                        ? 'bg-red-600 border-red-500 text-white'
                        : 'bg-white/5 border-white/10 text-gray-300 hover:text-red-300 hover:border-red-500/40'
                    }`}
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                    {confirmDelete ? 'Conferma' : 'Rimuovi'}
                  </button>
                ) : null}
              </div>

              <div className="pt-2 border-t border-white/10 space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <p className="text-[11px] font-bold uppercase tracking-wider text-emerald-300">
                    Ultimi 10 episodi ({latestEpisodes.length})
                  </p>
                  {mode === 'subscribed' && remoteError === 'offline_cached' && (
                    <button
                      type="button"
                      onClick={() => setRemoteReloadKey((k) => k + 1)}
                      className="px-2 py-0.5 rounded-md bg-emerald-500/15 border border-emerald-400/35 text-emerald-200 text-[9px] font-bold uppercase tracking-wider cursor-pointer shrink-0"
                    >
                      Riprova
                    </button>
                  )}
                </div>
                {effectiveLoadingEpisodes && latestEpisodes.length === 0 ? (
                  <div className="py-4 flex items-center justify-center gap-2 text-xs text-emerald-300/80">
                    <Loader2 className="w-4 h-4 animate-spin" />
                    Caricamento episodi dalla fonte...
                  </div>
                ) : mode === 'subscribed' && remoteError && remoteError !== 'offline_cached' && latestEpisodes.length === 0 ? (
                  <div className="py-3 px-3 rounded-xl border border-red-500/30 bg-red-950/30 flex items-center justify-between gap-2">
                    <p className="text-xs text-red-300">{remoteError}</p>
                    <button
                      type="button"
                      onClick={() => setRemoteReloadKey((k) => k + 1)}
                      className="px-2.5 py-1 rounded-lg bg-emerald-500/20 border border-emerald-400/40 text-emerald-200 text-[10px] font-bold uppercase tracking-wider cursor-pointer shrink-0"
                    >
                      Riprova
                    </button>
                  </div>
                ) : latestEpisodes.length === 0 ? (
                  <p className="text-xs text-gray-500 italic py-2">Nessun episodio disponibile.</p>
                ) : (
                  <div className="space-y-1.5">
                    {latestEpisodes.map((ep) => {
                      const dur = formatDuration(ep.durationSec);
                      const epUrl = getSafeUrl(ep.episodeUrl || ep.audioUrl);
                      const localMatch =
                        mode === 'subscribed'
                          ? localEpisodesForPodcast.find(
                              (loc) =>
                                loc.id === ep.id ||
                                (ep.audioUrl && loc.audioUrl && loc.audioUrl === ep.audioUrl)
                            )
                          : undefined;
                      return (
                        <button
                          key={ep.id}
                          type="button"
                          onClick={() => {
                            if (mode === 'subscribed' && onSelectEpisode) {
                              const targetEpisode = localMatch || {
                                ...ep,
                                podcastId: podcast.id,
                                podcastTitle: ep.podcastTitle || podcast.title,
                                artworkUrl: ep.artworkUrl || podcast.artworkUrl,
                              };
                              onSelectEpisode(targetEpisode);
                              onClose();
                            } else if (epUrl) {
                              onOpenWebUrl(epUrl);
                            }
                          }}
                          className="w-full text-left p-2.5 rounded-xl border border-white/10 bg-white/[0.03] hover:bg-emerald-500/12 hover:border-emerald-400/30 transition-colors cursor-pointer space-y-1"
                        >
                          <p className="text-xs font-medium text-white leading-snug line-clamp-2">
                            {ep.title}
                          </p>
                          <div className="flex items-center gap-2 text-[10px] text-gray-400">
                            <span>{formatEpisodeDate(ep.pubDate)}</span>
                            {dur && (
                              <span className="inline-flex items-center gap-0.5 text-emerald-300/90">
                                <Clock className="w-2.5 h-2.5" />
                                {dur}
                              </span>
                            )}
                            {mode === 'subscribed' && localMatch && (
                              <span
                                className={`ml-auto px-1.5 py-0.5 rounded-full text-[9px] font-bold uppercase ${
                                  localMatch.isRead
                                    ? 'bg-white/10 text-gray-400'
                                    : 'bg-emerald-500/20 text-emerald-300 border border-emerald-400/30'
                                }`}
                              >
                                {localMatch.isRead ? 'READ' : 'NEW'}
                              </span>
                            )}
                          </div>
                        </button>
                      );
                    })}
                  </div>
                )}
              </div>

              {(isLoadingRelated || related.length > 0) && (
                <div className="pt-3 border-t border-white/10 space-y-2.5">
                  <p className="text-[11px] font-bold uppercase tracking-wider text-emerald-300">
                    Podcast simili
                  </p>
                  {isLoadingRelated ? (
                    <div className="py-4 flex items-center justify-center gap-2 text-xs text-emerald-300/80">
                      <Loader2 className="w-4 h-4 animate-spin" />
                      Cerco podcast simili...
                    </div>
                  ) : (
                    <div className="grid grid-cols-3 gap-2.5">
                      {related.map((item) => (
                        <RelatedThumbnail
                          key={item.id}
                          item={item}
                          isSubscribed={subscribedKeys.has(normUrl(item.feedUrl))}
                          onClick={() => onSelectRelated?.(item)}
                        />
                      ))}
                    </div>
                  )}
                </div>
              )}
            </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );

  if (typeof document !== 'undefined') {
    return createPortal(modalContent, document.body);
  }
  return modalContent;
};
