import React, { memo, useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Clock, Headphones, Star, Volume2 } from 'lucide-react';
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

const PodcastTitleMarquee: React.FC<{ title: string }> = memo(({ title }) => {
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
          className="flusso-podcast-marquee-track text-[10px] font-bold uppercase tracking-wider text-emerald-300"
          style={{ ['--marquee-duration' as string]: `${durationSec.toFixed(1)}s` }}
        >
          <span className="pr-8 whitespace-nowrap">{title}</span>
          <span className="pr-8 whitespace-nowrap" aria-hidden="true">{title}</span>
        </div>
      ) : (
        <span className="block text-[10px] font-bold uppercase tracking-wider text-emerald-300 whitespace-nowrap truncate">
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
              ? 'select-text bg-[#0d281c]/96 border-emerald-400/65 shadow-[0_12px_38px_rgba(0,0,0,0.52),0_0_28px_rgba(16,185,129,0.30),inset_0_1px_1px_0_rgba(255,255,255,0.14)]'
              : `select-none bg-[#0b2419]/88 ${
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
                className="h-full bg-emerald-400 transition-all duration-300"
                style={{ width: `${progressPct}%` }}
              />
            </div>
          )}
          {/* Ambient radial green glow when expanded */}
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
                  background:
                    'radial-gradient(ellipse 85% 70% at 15% 0%, rgba(16, 185, 129, 0.34), transparent 68%), radial-gradient(ellipse 75% 60% at 88% 12%, rgba(20, 184, 166, 0.24), transparent 72%)',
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


          <div className="relative z-10 flex items-start gap-3">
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
                className={`relative shrink-0 rounded-2xl overflow-hidden bg-black/50 border border-emerald-400/25 flex items-center justify-center ${
                  isExpanded ? 'w-20 h-20 cursor-zoom-in' : 'w-[72px] h-[72px]'
                }`}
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

            <div className="min-w-0 flex-1 flex flex-col gap-1.5">
              <div className="flex items-center justify-between gap-2 min-w-0 flex-nowrap">
                <div
                  className={`flex items-center gap-1 min-w-0 flex-1 transition-[background-color,border-color] duration-500 ${
                    isExpanded
                      ? 'px-2 py-0.5 rounded-full border border-emerald-400/45 bg-emerald-500/20 max-w-fit'
                      : ''
                  }`}
                >
                  <Headphones className="w-3 h-3 text-emerald-400 flex-shrink-0" />
                  <PodcastTitleMarquee title={episode.podcastTitle} />
                </div>

                <div className="flex items-center justify-end gap-1.5 shrink-0 tabular-nums">
                  <span className="w-3 h-3 flex items-center justify-center shrink-0">
                    {Boolean(episode.isFavorite) && (
                      <Star className="w-3 h-3 text-yellow-500 fill-yellow-500 shrink-0" />
                    )}
                  </span>

                  <span className="min-w-[44px] flex items-center justify-end shrink-0">
                    {durationLabel ? (
                      <span className="text-[10px] font-semibold text-emerald-200/90 bg-emerald-500/15 border border-emerald-400/25 px-1.5 py-0.5 rounded-full inline-flex items-center gap-0.5 whitespace-nowrap shrink-0">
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

              <h3
                onClick={
                  isExpanded
                    ? (e) => {
                        e.stopPropagation();
                        onCollapse();
                      }
                    : undefined
                }
                className={`font-bold leading-tight text-gray-100 transition-colors duration-300 ${
                  isExpanded
                    ? 'text-[18px] font-black text-white tracking-tight cursor-pointer active:opacity-80'
                    : 'text-[15.5px] line-clamp-3'
                }`}
              >
                {episode.title}
              </h3>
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
                <div className="pt-2 border-t border-emerald-400/20 space-y-4">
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
                        className="px-3 py-1.5 rounded-full text-xs font-semibold border border-emerald-400/35 bg-emerald-500/15 text-emerald-200 flex items-center gap-1.5 hover:bg-emerald-500/25 cursor-pointer"
                      >
                        <Headphones className="w-3.5 h-3.5" />
                        Apri podcast
                      </button>
                    )}
                  </div>

                  {player && (
                    <PodcastPlayerPanel episode={episode} player={player} />
                  )}

                  {sanitizedNotes ? (
                    <div
                      className="text-sm text-gray-200 leading-relaxed space-y-2 [&_a]:text-emerald-300 [&_a]:underline [&_ul]:list-disc [&_ul]:pl-5 [&_ol]:list-decimal [&_ol]:pl-5 [&_p]:mb-2"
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
                      className="px-4 py-1.5 rounded-full text-[11px] font-bold uppercase tracking-widest bg-emerald-500/15 border border-emerald-400/35 text-emerald-200 hover:bg-emerald-500/25 cursor-pointer"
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
          <span className="pointer-events-none absolute top-0 left-5 z-30 px-2 py-0.5 bg-emerald-500/95 backdrop-blur-md text-[9px] font-black text-[#04170f] rounded-full shadow-[0_0_12px_rgba(16,185,129,0.75)] flex items-center gap-1 uppercase tracking-wider">
            <Volume2 className={`w-2.5 h-2.5 ${player.isPlaying ? 'animate-pulse' : ''}`} />
            {player.isPlaying ? 'IN PLAY' : 'IN PAUSA'}
          </span>
        )}
        {!isExpanded && isUnread && (
          <span className="pointer-events-none absolute top-0 right-5 z-30 px-2.5 py-0.5 bg-emerald-600/95 backdrop-blur-md text-[9px] font-black text-white rounded-full shadow-[0_0_12px_rgba(16,185,129,0.8)] border border-emerald-400 uppercase tracking-widest animate-pulse flex items-center gap-1">
            <span className="w-1.5 h-1.5 rounded-full bg-emerald-200 animate-ping" />
            NEW
          </span>
        )}
      </div>
    </ScrollFadeCard>
  );
});

PodcastEpisodeCard.displayName = 'PodcastEpisodeCard';
