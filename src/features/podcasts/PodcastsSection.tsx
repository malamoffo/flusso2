import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Headphones, Plus, RefreshCw } from 'lucide-react';
import { PodcastEpisodeCard } from './PodcastEpisodeCard';
import { Podcast, PodcastEpisode, PodcastPlayerController } from './types';

interface PodcastsSectionProps {
  isActive: boolean;
  isDragging: boolean;
  podcasts: Podcast[];
  episodes: PodcastEpisode[];
  podcastsUnreadOnly: boolean;
  isRefreshing: boolean;
  refreshError: string | null;
  selectedEpisodeId: string | null;
  scrollRef: React.RefObject<HTMLDivElement | null>;
  onScroll: (e: React.UIEvent<HTMLDivElement>) => void;
  onEpisodeClick: (episode: PodcastEpisode) => void;
  onCollapseEpisode: () => void;
  onToggleFavorite: (id: string) => void;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
  onOpenPodcast?: (podcastId: string) => void;
  onRefresh: () => void;
  onOpenAddDialog: () => void;
  player?: PodcastPlayerController;
  hasMiniPlayer?: boolean;
  autoCollapsedEpisodeId?: string | null;
}

const PULL_REFRESH_THRESHOLD = 64;

export const PodcastsSectionGlow: React.FC = () => (
  <div
    className="pointer-events-none absolute inset-0 overflow-hidden select-none z-0"
    aria-hidden="true"
  >
    <div
      className="absolute -top-[17%] left-1/2 -translate-x-1/2 w-[136%] h-[68%] opacity-95"
      style={{
        background:
          'radial-gradient(ellipse at center, rgba(16, 185, 129, 0.30) 0%, rgba(5, 150, 105, 0.16) 38%, transparent 72%)',
      }}
    />
    <div
      className="absolute top-[22%] -right-[18%] w-[82vw] h-[58vh] opacity-80"
      style={{
        background:
          'radial-gradient(circle at center, rgba(34, 197, 94, 0.20) 0%, rgba(16, 185, 129, 0.08) 42%, transparent 72%)',
      }}
    />
    <div
      className="absolute -bottom-[15%] -left-[16%] w-[82vw] h-[54vh] opacity-70"
      style={{
        background:
          'radial-gradient(circle at center, rgba(20, 184, 166, 0.19) 0%, rgba(20, 184, 166, 0.06) 40%, transparent 70%)',
      }}
    />
  </div>
);

export const PodcastsSection: React.FC<PodcastsSectionProps> = ({
  isActive,
  isDragging,
  podcasts,
  episodes,
  podcastsUnreadOnly,
  isRefreshing,
  refreshError,
  selectedEpisodeId,
  scrollRef,
  onScroll,
  onEpisodeClick,
  onCollapseEpisode,
  onToggleFavorite,
  onImageClick,
  onOpenWebUrl,
  onOpenPodcast,
  onRefresh,
  onOpenAddDialog,
  player,
  hasMiniPlayer = false,
  autoCollapsedEpisodeId = null,
}) => {
  const [visibleLimit, setVisibleLimit] = useState(60);
  const pullIndicatorRef = useRef<HTMLDivElement>(null);
  const pullRef = useRef<{ startX: number; startY: number; distance: number; active: boolean }>({
    startX: 0,
    startY: 0,
    distance: 0,
    active: false,
  });

  useEffect(() => {
    setVisibleLimit(60);
  }, [podcastsUnreadOnly]);

  const podcastArtworkById = useMemo(() => {
    const map = new Map<string, string>();
    for (const p of podcasts) {
      if (p.artworkUrl) map.set(p.id, p.artworkUrl);
    }
    return map;
  }, [podcasts]);

  const effectiveEpisodes = useMemo(() => {
    let limit = visibleLimit;
    if (selectedEpisodeId) {
      const idx = episodes.findIndex((ep) => ep.id === selectedEpisodeId);
      if (idx >= limit) limit = idx + 15;
    }
    return episodes.length > limit ? episodes.slice(0, limit) : episodes;
  }, [episodes, visibleLimit, selectedEpisodeId]);

  const handleContainerScroll = (e: React.UIEvent<HTMLDivElement>) => {
    const el = e.currentTarget;
    if (
      episodes.length > visibleLimit &&
      el.scrollTop + el.clientHeight >= el.scrollHeight - 900
    ) {
      setVisibleLimit((prev) => Math.min(episodes.length, prev + 60));
    }
    onScroll(e);
  };

  const setPullVisual = (dist: number, animate: boolean) => {
    const el = pullIndicatorRef.current;
    if (!el) return;
    const progress = Math.min(1, dist / PULL_REFRESH_THRESHOLD);
    el.style.transition = animate ? 'transform 220ms cubic-bezier(0.22,1,0.36,1), opacity 180ms ease' : 'none';
    el.style.opacity = dist > 2 ? progress.toFixed(3) : '0';
    el.style.transform = `translate3d(-50%, ${Math.round(dist)}px, 0) scale(${(0.75 + 0.25 * progress).toFixed(3)}) rotate(${Math.round(progress * 270)}deg)`;
  };

  useEffect(() => {
    if (!isRefreshing) setPullVisual(0, true);
  }, [isRefreshing]);

  const handlePullStart = (e: React.TouchEvent<HTMLDivElement>) => {
    if (e.currentTarget.scrollTop > 1 || isRefreshing) return;
    const t = e.touches[0];
    pullRef.current = { startX: t.clientX, startY: t.clientY, distance: 0, active: false };
  };

  const handlePullMove = (e: React.TouchEvent<HTMLDivElement>) => {
    const state = pullRef.current;
    if (e.currentTarget.scrollTop > 1 && !state.active) return;
    const t = e.touches[0];
    const dy = t.clientY - state.startY;
    const dx = t.clientX - state.startX;
    if (!state.active) {
      if (dy > 8 && dy > Math.abs(dx) * 1.25 && e.currentTarget.scrollTop <= 1) {
        state.active = true;
      } else {
        return;
      }
    }
    const damped = Math.max(0, Math.min(104, dy * 0.55));
    state.distance = damped;
    setPullVisual(damped, false);
  };

  const handlePullEnd = () => {
    const state = pullRef.current;
    const shouldRefresh = state.active && state.distance >= PULL_REFRESH_THRESHOLD;
    pullRef.current = { startX: 0, startY: 0, distance: 0, active: false };
    if (shouldRefresh && podcasts.length > 0) {
      setPullVisual(PULL_REFRESH_THRESHOLD, true);
      onRefresh();
      return;
    }
    setPullVisual(0, true);
  };

  return (
    <div
      className="w-full h-full flex-shrink-0 relative overflow-hidden bg-[#061810]/75"
      style={{
        opacity: isActive ? 1 : isDragging ? 0.7 : 0.35,
        transform: isActive ? 'scale(1)' : 'scale(0.985)',
        transition: isDragging
          ? 'none'
          : 'opacity 0.38s cubic-bezier(0.22, 1, 0.36, 1), transform 0.38s cubic-bezier(0.22, 1, 0.36, 1)',
      }}
    >
      <PodcastsSectionGlow />
      <div
        ref={pullIndicatorRef}
        aria-hidden="true"
        className="pointer-events-none absolute top-[18px] left-1/2 z-30 w-9 h-9 rounded-full bg-[#0a261a]/95 border border-emerald-400/50 shadow-lg flex items-center justify-center opacity-0 transform-gpu will-change-[transform,opacity]"
        style={{ transform: 'translate3d(-50%, 0px, 0) scale(0.75)' }}
      >
        <RefreshCw className={`w-4 h-4 text-emerald-300 ${isRefreshing ? 'animate-spin' : ''}`} />
      </div>

      <div
        ref={scrollRef}
        onScroll={handleContainerScroll}
        onTouchStart={handlePullStart}
        onTouchMove={handlePullMove}
        onTouchEnd={handlePullEnd}
        onTouchCancel={handlePullEnd}
        className={`w-full h-full overflow-y-auto overscroll-y-contain touch-pan-y pt-[62px] px-1.5 relative z-10 ${
          hasMiniPlayer ? 'pb-48' : 'pb-28'
        }`}
      >
        {episodes.length === 0 ? (
          <div className="min-h-full flex flex-col items-center justify-center px-6 text-center">
            <Headphones className="w-16 h-16 mb-4 text-emerald-500/45 drop-shadow-[0_0_20px_rgba(16,185,129,0.25)]" />
            <p className="text-lg font-medium text-white mb-1.5">
              {podcasts.length === 0
                ? 'Nessun podcast'
                : podcastsUnreadOnly
                  ? 'Nessun nuovo episodio'
                  : 'Nessun episodio letto'}
            </p>
            <p className="text-sm text-gray-500 leading-relaxed mb-5">
              {podcasts.length === 0
                ? 'Cerca su Apple Podcasts o Spreaker per seguire i tuoi podcast preferiti.'
                : refreshError
                  ? refreshError
                  : 'Tocca Podcast nella barra in basso per passare tra New e Read.'}
            </p>
            {podcasts.length === 0 && (
              <button
                onClick={onOpenAddDialog}
                className="px-5 py-2.5 rounded-full bg-emerald-600 hover:bg-emerald-700 text-white text-sm font-semibold flex items-center gap-2 shadow-lg shadow-emerald-500/20 cursor-pointer"
              >
                <Plus className="w-4 h-4" />
                Aggiungi podcast
              </button>
            )}
          </div>
        ) : (
          <div className="space-y-1.5">
            {effectiveEpisodes.map((ep) => (
              <PodcastEpisodeCard
                key={ep.id}
                episode={ep}
                podcastArtworkUrl={podcastArtworkById.get(ep.podcastId)}
                isSavedSection={false}
                isExpanded={selectedEpisodeId === ep.id && isActive}
                instantCollapse={Boolean((selectedEpisodeId && selectedEpisodeId !== ep.id) || autoCollapsedEpisodeId === ep.id)}
                scrollRootRef={scrollRef}
                onClick={onEpisodeClick}
                onCollapse={onCollapseEpisode}
                onToggleFavorite={onToggleFavorite}
                onImageClick={onImageClick}
                onOpenWebUrl={onOpenWebUrl}
                onOpenPodcast={onOpenPodcast}
                player={player}
              />
            ))}
          </div>
        )}
      </div>
    </div>
  );
};
