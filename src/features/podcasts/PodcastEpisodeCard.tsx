import React, { memo, useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Clock, Headphones, Loader2, Pause, Play, Star, Volume2 } from 'lucide-react';
import { getSafeUrl } from '../../services/rssEngine';
import { ScrollFadeCard } from '../../components/ScrollFadeCard';
import {
  formatDuration,
  formatEpisodeDate,
  sanitizeShowNotesHtml,
  stripChapterLinesFromShowNotes,
} from './podcastEngine';
import { PodcastPlayerPanel } from './PodcastPlayerPanel';
import { PodcastEpisode, PodcastPlaybackClockSnapshot, PodcastPlayerController } from './types';

const FALLBACK_NOOP_UNSUB = () => () => {};
const FALLBACK_CLOCK: PodcastPlaybackClockSnapshot = { currentTime: 0, duration: 0 };

interface PodcastEpisodeCardProps {
  episode: PodcastEpisode;
  podcastArtworkUrl?: string;
  isSavedSection: boolean;
  isExpanded: boolean;
  instantCollapse?: boolean;
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  onClick: (episode: PodcastEpisode) => void;
  onCollapse: () => void;
  onToggleFavorite: (id: string) => void;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
  onOpenPodcast?: (podcastId: string) => void;
  player?: PodcastPlayerController;
}

const LONG_PRESS_DELAY_MS = 70;
const LONG_PRESS_DURATION_MS = 1580;

const PodcastTitleMarquee: React.FC<{ title: string; isSaved?: boolean }> = memo(({ title, isSaved = false }) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const measureRef = useRef<HTMLSpanElement>(null);
  const [overflowing, setOverflowing] = useState(false);
  const [durationSec, setDurationSec] = useState(10);

  useEffect(() => {
    const check = () => {
      const containerW = containerRef.current?.clientWidth || 0;
      const textW = measureRef.current?.scrollWidth || 0;
      const isOver = containerW > 0 && textW > containerW + 3;
      setOverflowing(isOver);
      if (isOver) {
        setDurationSec(Math.max(8, Math.min(28, (textW + 40) / 34)));
      }
    };
    check();
    const ro = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(check) : null;
    if (ro && containerRef.current) ro.observe(containerRef.current);
    return () => ro?.disconnect();
  }, [title]);

  const colorClass = isSaved ? 'text-amber-300' : 'text-emerald-300';

  return (
    <div ref={containerRef} className="relative overflow-hidden min-w-0 flex-1">
      <span
        ref={measureRef}
        aria-hidden="true"
        className="text-[10px] font-bold uppercase tracking-wider whitespace-nowrap invisible absolute pointer-events-none"
      >
        {title}
      </span>
      {overflowing ? (
        <div
          className={`flusso-podcast-marquee-track text-[10px] font-bold uppercase tracking-wider ${colorClass}`}
          style={{ ['--marquee-duration' as string]: `${durationSec.toFixed(1)}s` }}
        >
          <span className="pr-8 whitespace-nowrap">{title}</span>
          <span className="pr-8 whitespace-nowrap" aria-hidden="true">{title}</span>
        </div>
      ) : (
        <span className={`block text-[10px] font-bold uppercase tracking-wider ${colorClass} whitespace-nowrap truncate`}>
          {title}
        </span>
      )}
    </div>
  );
});

PodcastTitleMarquee.displayName = 'PodcastTitleMarquee';

export const PodcastEpisodeCard: React.FC<PodcastEpisodeCardProps> = memo(({
  episode,
  podcastArtworkUrl,
  isSavedSection,
  isExpanded,
  instantCollapse = false,
  scrollRootRef,
  onClick,
  onCollapse,
  onToggleFavorite,
  onImageClick,
  onOpenWebUrl,
  onOpenPodcast,
  player,
}) => {
  const rafRef = useRef<number | null>(null);
  const progressRectRef = useRef<SVGRectElement | null>(null);
  const pressStartRef = useRef<number>(0);
  const pointerStartPosRef = useRef<{ x: number; y: number } | null>(null);
  const longPressTriggered = useRef(false);
  const [isHolding, setIsHolding] = useState(false);
  const [imgFailed, setImgFailed] = useState(false);
  const [fallbackFailed, setFallbackFailed] = useState(false);
  const [shouldRenderBody, setShouldRenderBody] = useState(isExpanded);

  useEffect(() => {
    setImgFailed(false);
    setFallbackFailed(false);
  }, [episode.artworkUrl, podcastArtworkUrl]);

  useEffect(() => {
    if (isExpanded) {
      setShouldRenderBody(true);
      return;
    }
    if (instantCollapse) {
      setShouldRenderBody(false);
      return;
    }
    const timer = window.setTimeout(() => setShouldRenderBody(false), 360);
    return () => window.clearTimeout(timer);
  }, [isExpanded, instantCollapse]);

  const cancelLongPress = useCallback(() => {
    if (rafRef.current !== null) {
      cancelAnimationFrame(rafRef.current);
      rafRef.current = null;
    }
    pointerStartPosRef.current = null;
    setIsHolding(false);
    if (progressRectRef.current) {
      progressRectRef.current.style.strokeDashoffset = '100';
    }
  }, []);

  useEffect(() => cancelLongPress, [cancelLongPress]);
  useEffect(() => {
    if (isExpanded) cancelLongPress();
  }, [isExpanded, cancelLongPress]);

  const handlePointerDown = (e: React.PointerEvent<HTMLElement>) => {
    if (isExpanded) return;
    if (e.button !== 0 && e.pointerType === 'mouse') return;
    longPressTriggered.current = false;
    cancelLongPress();
    pointerStartPosRef.current = { x: e.clientX, y: e.clientY };
    pressStartRef.current = performance.now();

    let holdingShown = false;
    const step = (now: number) => {
      const elapsed = now - pressStartRef.current;
      if (elapsed >= LONG_PRESS_DELAY_MS) {
        if (!holdingShown) {
          holdingShown = true;
          setIsHolding(true);
        }
        const p = Math.min(1, (elapsed - LONG_PRESS_DELAY_MS) / LONG_PRESS_DURATION_MS);
        if (progressRectRef.current) {
          progressRectRef.current.style.strokeDashoffset = String(100 - p * 100);
        }
        if (p >= 1) {
          longPressTriggered.current = true;
          rafRef.current = null;
          onToggleFavorite(episode.id);
          window.setTimeout(() => setIsHolding(false), 180);
          return;
        }
      }
      rafRef.current = requestAnimationFrame(step);
    };

    rafRef.current = requestAnimationFrame(step);
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLElement>) => {
    if (!pointerStartPosRef.current) return;
    const dx = e.clientX - pointerStartPosRef.current.x;
    const dy = e.clientY - pointerStartPosRef.current.y;
    if (Math.hypot(dx, dy) > 8) {
      cancelLongPress();
    }
  };

  const isUnread = !episode.isRead;
  const primaryArt = getSafeUrl(episode.artworkUrl);
  const fallbackArt = getSafeUrl(podcastArtworkUrl);
  const safeImageUrl =
    !imgFailed && primaryArt
      ? primaryArt
      : !fallbackFailed && fallbackArt
        ? fallbackArt
        : '';
  const durationLabel = useMemo(() => formatDuration(episode.durationSec), [episode.durationSec]);
  const pubDateLabel = useMemo(() => formatEpisodeDate(episode.pubDate), [episode.pubDate]);
  const resolvedChapters = useMemo(
    () => (player ? player.getChaptersForEpisode(episode) : episode.chapters || []),
    [player, episode]
  );
  const hasChapters = resolvedChapters.length > 0;
  const shouldComputeBody = isExpanded || shouldRenderBody;
  const sanitizedNotes = useMemo(() => {
    if (!shouldComputeBody) return '';
    const raw = hasChapters
      ? stripChapterLinesFromShowNotes(episode.showNotesHtml || episode.description, resolvedChapters)
      : episode.showNotesHtml || '';
    return raw ? sanitizeShowNotesHtml(raw) : '';
  }, [shouldComputeBody, hasChapters, episode.showNotesHtml, episode.description, resolvedChapters]);
  const fallbackDescription = useMemo(() => {
    if (!episode.description) return '';
    if (!hasChapters) return episode.description;
    if (!shouldComputeBody) return '';
    return stripChapterLinesFromShowNotes(episode.description, resolvedChapters)
      .replace(/<[^>]+>/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();
  }, [episode.description, hasChapters, shouldComputeBody, resolvedChapters]);

  const isCurrent = player?.activeEpisode?.id === episode.id;
  const clock = useSyncExternalStore(
    isCurrent && player?.subscribeTime ? player.subscribeTime : FALLBACK_NOOP_UNSUB,
    player?.getTimeSnapshot || (() => FALLBACK_CLOCK)
  );
  const livePos = isCurrent
    ? (player?.subscribeTime ? clock.currentTime : player.currentTime)
    : (episode.playbackPositionSec || 0);
  const liveDur = isCurrent
    ? ((player?.subscribeTime ? clock.duration : player.duration) > 0
        ? (player?.subscribeTime ? clock.duration : player.duration)
        : (episode.durationSec || 0))
    : (episode.durationSec || 0);
  const progressPct = liveDur > 0 ? Math.min(100, Math.max(0, (livePos / liveDur) * 100)) : 0;

  return (
    <ScrollFadeCard
      scrollRootRef={scrollRootRef}
      disabled={isExpanded}
      data-podcast-episode-id={episode.id}
      className="relative w-full"
    >
      <div className="relative w-full pt-2">
        <div className="relative w-full rounded-3xl shadow-md transform-gpu">
        <article
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={cancelLongPress}
          onPointerCancel={cancelLongPress}
          onPointerLeave={cancelLongPress}
          onContextMenu={(e) => {
            if (!isExpanded) e.preventDefault();
          }}
          onClick={() => {
            if (longPressTriggered.current) {
              longPressTriggered.current = false;
              return;
            }
            onClick(episode);
          }}
          className={`relative w-full p-3.5 flex flex-col gap-2.5 cursor-pointer rounded-3xl border transform-gpu overflow-hidden transition-[background-color,border-color] duration-500 ${
            isExpanded
              ? isSavedSection
                ? 'select-text bg-[#261a0a]/96 border-amber-400/60 shadow-[0_12px_38px_rgba(0,0,0,0.52),0_0_28px_rgba(234,179,8,0.28),inset_0_1px_1px_0_rgba(255,255,255,0.14)]'
                : 'select-text bg-[#0d281c]/96 border-emerald-400/65 shadow-[0_12px_38px_rgba(0,0,0,0.52),0_0_28px_rgba(16,185,129,0.30),inset_0_1px_1px_0_rgba(255,255,255,0.14)]'
              : isSavedSection
                ? 'select-none h-[102px] bg-[#20170a]/88 border-amber-400/28 shadow-[0_0_20px_rgba(234,179,8,0.18),inset_0_1px_1px_0_rgba(255,255,255,0.14)]'
                : `select-none h-[102px] bg-[#0b2419]/88 ${
                    isUnread
                      ? 'border-emerald-400/70 shadow-[0_0_20px_rgba(16,185,129,0.30),inset_0_1px_1px_0_rgba(255,255,255,0.15)]'
                      : 'border-emerald-400/22 shadow-[0_0_20px_rgba(16,185,129,0.12)]'
                  }`
          }`}
        >
          {/* Bottom playback progress bar */}
          {progressPct > 0 && (
            <div className="absolute inset-x-0 bottom-0 h-1 bg-black/50 overflow-hidden rounded-b-3xl z-20">
              <div
                className={`h-full transition-all duration-300 ${isSavedSection ? 'bg-amber-400' : 'bg-emerald-400'}`}
                style={{ width: `${progressPct}%` }}
              />
            </div>
          )}
          {/* Ambient radial glow when expanded */}
          <AnimatePresence>
            {isExpanded && (
              <motion.div
                key="podcast-expressive-glow"
                initial={{ opacity: 0 }}
                animate={{ opacity: 1 }}
                exit={{ opacity: 0 }}
                transition={{ duration: 0.45 }}
                className="pointer-events-none absolute inset-x-0 top-0 h-[320px] z-0 transform-gpu will-change-[opacity]"
                style={{
                  background: isSavedSection
                    ? 'radial-gradient(ellipse 85% 70% at 15% 0%, rgba(234, 179, 8, 0.30), transparent 68%), radial-gradient(ellipse 75% 60% at 88% 12%, rgba(245, 158, 11, 0.22), transparent 72%)'
                    : 'radial-gradient(ellipse 85% 70% at 15% 0%, rgba(16, 185, 129, 0.34), transparent 68%), radial-gradient(ellipse 75% 60% at 88% 12%, rgba(20, 184, 166, 0.24), transparent 72%)',
                }}
              />
            )}
          </AnimatePresence>

          {/* Yellow long-press progress ring for favorites */}
          {!isExpanded && isHolding && (
            <svg
              className="pointer-events-none absolute inset-0 w-full h-full z-30 overflow-visible transform-gpu"
              aria-hidden="true"
            >
              <rect
                ref={progressRectRef}
                x="1.5"
                y="1.5"
                width="calc(100% - 3px)"
                height="calc(100% - 3px)"
                rx="22.5"
                ry="22.5"
                fill="none"
                stroke="#FACC15"
                strokeWidth="3.5"
                strokeLinecap="round"
                pathLength={100}
                strokeDasharray="100"
                strokeDashoffset="100"
                style={{
                  filter: 'drop-shadow(0 0 8px rgba(250, 204, 21, 0.85))',
                }}
              />
            </svg>
          )}


          <div className={`relative z-10 flex items-start gap-3 ${!isExpanded ? 'h-[72px]' : ''}`}>
            {safeImageUrl && (
              <div
                onClick={
                  isExpanded
                    ? (e) => {
                        e.stopPropagation();
                        onImageClick(safeImageUrl);
                      }
                    : undefined
                }
                className={`relative shrink-0 rounded-2xl overflow-hidden bg-black/50 border flex items-center justify-center ${
                  isSavedSection ? 'border-amber-400/30' : 'border-emerald-400/25'
                } ${isExpanded ? 'w-20 h-20 cursor-zoom-in' : 'w-[72px] h-[72px]'}`}
              >
                <img
                  src={safeImageUrl}
                  alt={episode.title}
                  referrerPolicy="no-referrer"
                  loading="lazy"
                  decoding="async"
                  onError={() => {
                    if (!imgFailed && primaryArt && safeImageUrl === primaryArt) {
                      setImgFailed(true);
                    } else {
                      setFallbackFailed(true);
                    }
                  }}
                  className="w-full h-full object-cover"
                />
              </div>
            )}

            <div className={`min-w-0 flex-1 flex flex-col gap-1.5 ${!isExpanded ? 'h-[72px] justify-between' : ''}`}>
              <div className="flex items-center justify-between gap-2 min-w-0 flex-nowrap shrink-0">
                <div
                  className={`flex items-center gap-1 min-w-0 flex-1 transition-[background-color,border-color] duration-500 ${
                    isExpanded
                      ? isSavedSection
                        ? 'px-2 py-0.5 rounded-full border border-amber-400/45 bg-amber-500/20 max-w-fit'
                        : 'px-2 py-0.5 rounded-full border border-emerald-400/45 bg-emerald-500/20 max-w-fit'
                      : ''
                  }`}
                >
                  <Headphones className={`w-3 h-3 flex-shrink-0 ${isSavedSection ? 'text-amber-400' : 'text-emerald-400'}`} />
                  <PodcastTitleMarquee title={episode.podcastTitle} isSaved={isSavedSection} />
                </div>

                <div className="flex items-center justify-end gap-1.5 shrink-0 tabular-nums">
                  <span className="w-3 h-3 flex items-center justify-center shrink-0">
                    {Boolean(episode.isFavorite) && (
                      <Star className="w-3 h-3 text-yellow-500 fill-yellow-500 shrink-0" />
                    )}
                  </span>

                  <span className="min-w-[44px] flex items-center justify-end shrink-0">
                    {durationLabel ? (
                      <span
                        className={`text-[10px] font-semibold px-1.5 py-0.5 rounded-full inline-flex items-center gap-0.5 whitespace-nowrap shrink-0 border ${
                          isSavedSection
                            ? 'text-amber-200/90 bg-amber-500/15 border-amber-400/25'
                            : 'text-emerald-200/90 bg-emerald-500/15 border-emerald-400/25'
                        }`}
                      >
                        <Clock className="w-2.5 h-2.5" />
                        {durationLabel}
                      </span>
                    ) : null}
                  </span>

                  <span className="min-w-[68px] text-right text-[10px] text-gray-400 whitespace-nowrap shrink-0">
                    {pubDateLabel}
                  </span>
                </div>
              </div>

              <div className={`flex items-center gap-2 min-w-0 ${!isExpanded ? 'flex-1' : ''}`}>
                <h3
                  onClick={
                    isExpanded
                      ? (e) => {
                          e.stopPropagation();
                          onCollapse();
                        }
                      : undefined
                  }
                  className={`min-w-0 flex-1 font-bold leading-snug text-gray-100 transition-colors duration-300 ${
                    isExpanded
                      ? 'text-[18px] font-black text-white tracking-tight leading-tight cursor-pointer active:opacity-80'
                      : 'text-[13.5px] leading-[1.3] line-clamp-2'
                  }`}
                >
                  {episode.title}
                </h3>

                {player && episode.audioUrl ? (
                  <button
                    type="button"
                    aria-label={isCurrent && player.isPlaying ? 'Metti in pausa' : 'Riproduci episodio'}
                    onPointerDown={(e) => e.stopPropagation()}
                    onClick={(e) => {
                      e.stopPropagation();
                      player.togglePlayEpisode(episode);
                    }}
                    className={`shrink-0 w-8 h-8 rounded-full border flex items-center justify-center transition-colors cursor-pointer active:scale-95 ${
                      isSavedSection
                        ? isCurrent && player.isPlaying
                          ? 'bg-amber-400 border-amber-300 text-[#1b1204] shadow-[0_0_12px_rgba(245,158,11,0.5)]'
                          : 'bg-amber-500/20 border-amber-400/45 text-amber-200 hover:bg-amber-500/30'
                        : isCurrent && player.isPlaying
                          ? 'bg-emerald-400 border-emerald-300 text-[#04170f] shadow-[0_0_12px_rgba(16,185,129,0.5)]'
                          : 'bg-emerald-500/20 border-emerald-400/45 text-emerald-200 hover:bg-emerald-500/30'
                    }`}
                  >
                    {isCurrent && player.isBuffering ? (
                      <Loader2 className="w-3.5 h-3.5 animate-spin" />
                    ) : isCurrent && player.isPlaying ? (
                      <Pause className="w-3.5 h-3.5 fill-current" />
                    ) : (
                      <Play className="w-3.5 h-3.5 fill-current ml-0.5" />
                    )}
                  </button>
                ) : (
                  <span className="shrink-0 w-8 h-8" aria-hidden="true" />
                )}
              </div>
            </div>
          </div>

          {shouldRenderBody && !(instantCollapse && !isExpanded) && (
            <div
              className={`relative z-10 grid transition-[grid-template-rows,opacity] duration-[340ms] ease-[cubic-bezier(0.22,1,0.36,1)] transform-gpu ${
                isExpanded ? 'grid-rows-[1fr] opacity-100' : 'grid-rows-[0fr] opacity-0'
              }`}
            >
              <div
                className={`overflow-hidden min-h-0 transition-transform duration-[340ms] ease-[cubic-bezier(0.22,1,0.36,1)] transform-gpu will-change-[transform,opacity] ${
                  isExpanded ? 'translate-y-0' : '-translate-y-2'
                }`}
              >
                <div className={`pt-2 border-t space-y-4 ${isSavedSection ? 'border-amber-400/20' : 'border-emerald-400/20'}`}>
                  <div className="flex items-center justify-between gap-2 flex-wrap">
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        onToggleFavorite(episode.id);
                      }}
                      className={`px-3 py-1.5 rounded-full text-xs font-semibold border flex items-center gap-1.5 cursor-pointer transition-colors ${
                        episode.isFavorite
                          ? 'bg-yellow-500/20 border-yellow-400/50 text-yellow-300'
                          : 'bg-white/5 border-white/15 text-gray-200 hover:bg-white/10'
                      }`}
                    >
                      <Star className={`w-3.5 h-3.5 ${episode.isFavorite ? 'fill-yellow-400 text-yellow-400' : ''}`} />
                      {episode.isFavorite ? 'Nei preferiti' : 'Salva'}
                    </button>

                    {onOpenPodcast && (
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onOpenPodcast(episode.podcastId);
                        }}
                        className={`px-3 py-1.5 rounded-full text-xs font-semibold border flex items-center gap-1.5 cursor-pointer ${
                          isSavedSection
                            ? 'border-amber-400/35 bg-amber-500/15 text-amber-200 hover:bg-amber-500/25'
                            : 'border-emerald-400/35 bg-emerald-500/15 text-emerald-200 hover:bg-emerald-500/25'
                        }`}
                      >
                        <Headphones className="w-3.5 h-3.5" />
                        Apri podcast
                      </button>
                    )}
                  </div>

                  {player && (
                    <PodcastPlayerPanel episode={episode} player={player} isSavedSection={isSavedSection} />
                  )}

                  {sanitizedNotes ? (
                    <div
                      className={`text-sm text-gray-200 leading-relaxed space-y-2 [&_a]:underline [&_ul]:list-disc [&_ul]:pl-5 [&_ol]:list-decimal [&_ol]:pl-5 [&_p]:mb-2 ${
                        isSavedSection ? '[&_a]:text-amber-300' : '[&_a]:text-emerald-300'
                      }`}
                      onClick={(e) => {
                        const anchor = (e.target as HTMLElement).closest('a');
                        if (anchor?.href) {
                          e.preventDefault();
                          e.stopPropagation();
                          onOpenWebUrl(getSafeUrl(anchor.href));
                        }
                      }}
                      dangerouslySetInnerHTML={{ __html: sanitizedNotes }}
                    />
                  ) : fallbackDescription ? (
                    <p className="text-sm text-gray-300 leading-relaxed">{fallbackDescription}</p>
                  ) : !hasChapters ? (
                    <p className="text-xs text-gray-500 italic">Nessuna nota disponibile per questo episodio.</p>
                  ) : null}

                  <div className="pt-1 pb-1 flex justify-center">
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        onCollapse();
                      }}
                      className={`px-4 py-1.5 rounded-full text-[11px] font-bold uppercase tracking-widest border cursor-pointer ${
                        isSavedSection
                          ? 'bg-amber-500/15 border-amber-400/35 text-amber-200 hover:bg-amber-500/25'
                          : 'bg-emerald-500/15 border-emerald-400/35 text-emerald-200 hover:bg-emerald-500/25'
                      }`}
                    >
                      Chiudi episodio
                    </button>
                  </div>
                </div>
              </div>
            </div>
          )}
        </article>
        </div>
        {!isExpanded && player?.activeEpisode?.id === episode.id && (
          <span
            className={`pointer-events-none absolute top-0 left-5 z-30 px-2 py-0.5 backdrop-blur-md text-[9px] font-black rounded-full flex items-center gap-1 uppercase tracking-wider ${
              isSavedSection
                ? 'bg-amber-400/95 text-[#1b1204] shadow-[0_0_12px_rgba(245,158,11,0.75)]'
                : 'bg-emerald-500/95 text-[#04170f] shadow-[0_0_12px_rgba(16,185,129,0.75)]'
            }`}
          >
            <Volume2 className={`w-2.5 h-2.5 ${player.isPlaying ? 'animate-pulse' : ''}`} />
            {player.isPlaying ? 'IN PLAY' : 'IN PAUSA'}
          </span>
        )}
        {!isExpanded && isUnread && (
          <span
            className={`pointer-events-none absolute top-0 right-5 z-30 px-2.5 py-0.5 backdrop-blur-md text-[9px] font-black text-white rounded-full border uppercase tracking-widest animate-pulse flex items-center gap-1 ${
              isSavedSection
                ? 'bg-amber-600/95 border-amber-300 shadow-[0_0_12px_rgba(245,158,11,0.8)]'
                : 'bg-emerald-600/95 border-emerald-400 shadow-[0_0_12px_rgba(16,185,129,0.8)]'
            }`}
          >
            <span className={`w-1.5 h-1.5 rounded-full animate-ping ${isSavedSection ? 'bg-amber-200' : 'bg-emerald-200'}`} />
            NEW
          </span>
        )}
      </div>
    </ScrollFadeCard>
  );
});

PodcastEpisodeCard.displayName = 'PodcastEpisodeCard';
