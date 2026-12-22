import React, { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Headphones, Loader2, Pause, Play, RotateCw, X } from 'lucide-react';
import { getSafeUrl } from '../../services/rssEngine';
import { formatTimecode } from './podcastEngine';
import { PodcastEpisode, PodcastPlaybackClockSnapshot, PodcastPlayerController } from './types';

interface PodcastMiniPlayerProps {
  player: PodcastPlayerController;
  onOpenEpisode: (episode: PodcastEpisode) => void;
  navBarVisible?: boolean;
  hidden?: boolean;
}

const FALLBACK_NOOP_UNSUB = () => () => {};
const FALLBACK_CLOCK: PodcastPlaybackClockSnapshot = { currentTime: 0, duration: 0 };

const MarqueeTitle: React.FC<{ text: string }> = ({ text }) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const measureRef = useRef<HTMLSpanElement>(null);
  const [overflowing, setOverflowing] = useState(false);
  const [durationSec, setDurationSec] = useState(10);

  useEffect(() => {
    const check = () => {
      const containerW = containerRef.current?.clientWidth || 0;
      const textW = measureRef.current?.scrollWidth || 0;
      const isOver = containerW > 0 && textW > containerW + 4;
      setOverflowing(isOver);
      if (isOver) {
        setDurationSec(Math.max(8, Math.min(28, (textW + 48) / 36)));
      }
    };
    check();
    const ro = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(check) : null;
    if (ro && containerRef.current) ro.observe(containerRef.current);
    return () => ro?.disconnect();
  }, [text]);

  return (
    <div ref={containerRef} className="relative overflow-hidden w-full">
      {/* Hidden measurement span */}
      <span
        ref={measureRef}
        aria-hidden="true"
        className="text-xs font-semibold whitespace-nowrap invisible absolute pointer-events-none"
      >
        {text}
      </span>

      {overflowing ? (
        <div
          className="flusso-podcast-marquee-track text-xs font-semibold text-white"
          style={{ ['--marquee-duration' as string]: `${durationSec.toFixed(1)}s` }}
        >
          <span className="pr-10">{text}</span>
          <span className="pr-10" aria-hidden="true">{text}</span>
        </div>
      ) : (
        <p className="text-xs font-semibold text-white truncate">{text}</p>
      )}
    </div>
  );
};

export const PodcastMiniPlayer: React.FC<PodcastMiniPlayerProps> = ({
  player,
  onOpenEpisode,
  navBarVisible = true,
  hidden = false,
}) => {
  const clock = useSyncExternalStore(
    player.subscribeTime || FALLBACK_NOOP_UNSUB,
    player.getTimeSnapshot || (() => FALLBACK_CLOCK)
  );
  const ep = player.activeEpisode;
  const currentTime = player.subscribeTime ? clock.currentTime : player.currentTime;
  const liveDuration = player.subscribeTime ? clock.duration : player.duration;
  const effectiveDuration = liveDuration > 0 ? liveDuration : ep?.durationSec || 0;
  const remaining = effectiveDuration > 0 ? Math.max(0, effectiveDuration - currentTime) : 0;
  const progressPct =
    effectiveDuration > 0 ? Math.min(100, Math.max(0, (currentTime / effectiveDuration) * 100)) : 0;
  const safeArt = ep ? getSafeUrl(ep.artworkUrl) : '';

  return (
    <AnimatePresence>
      {ep && !hidden && (
        <motion.div
          key="podcast-mini-player"
          initial={{ y: 24, opacity: 0 }}
          animate={{ y: 0, opacity: 1 }}
          exit={{ y: 24, opacity: 0 }}
          transition={{ duration: 0.28, ease: [0.22, 1, 0.36, 1] }}
          className={`absolute left-4 right-4 z-40 rounded-3xl border border-emerald-400/45 bg-[#072116]/94 backdrop-blur-2xl shadow-[0_10px_30px_rgba(0,0,0,0.5),0_0_24px_rgba(16,185,129,0.22)] overflow-hidden transform-gpu transition-[bottom] duration-300 ease-[cubic-bezier(0.22,1,0.36,1)] ${
            navBarVisible ? 'bottom-[94px]' : 'bottom-5'
          }`}
        >
          {/* Progress hairline at top */}
          <div className="w-full h-[2.5px] bg-white/10">
            <div
              className="h-full bg-gradient-to-r from-emerald-400 to-teal-300 transition-[width] duration-150"
              style={{ width: `${progressPct}%` }}
            />
          </div>

          <div className="px-3 py-2.5 flex items-center gap-2.5">
            <button
              type="button"
              onClick={() => onOpenEpisode(ep)}
              className="flex items-center gap-2.5 min-w-0 flex-1 text-left cursor-pointer"
            >
              {safeArt ? (
                <div className="w-10 h-10 rounded-xl overflow-hidden border border-emerald-400/30 flex-shrink-0 bg-black/50 flex items-center justify-center">
                  <img
                    src={safeArt}
                    alt={ep.title}
                    className="w-full h-full object-contain"
                  />
                </div>
              ) : (
                <div className="w-10 h-10 rounded-xl bg-emerald-500/20 border border-emerald-400/30 flex items-center justify-center flex-shrink-0">
                  <Headphones className="w-5 h-5 text-emerald-300" />
                </div>
              )}
              <div className="min-w-0 flex-1">
                <MarqueeTitle text={ep.title} />
                <p className="text-[10px] text-emerald-200/80 truncate font-mono tabular-nums mt-0.5">
                  {ep.podcastTitle} · {formatTimecode(currentTime)}
                  {effectiveDuration > 0 ? ` / -${formatTimecode(remaining)}` : ''}
                </p>
              </div>
            </button>

            <button
              type="button"
              onClick={() => player.skipBy(15)}
              className="relative w-8 h-8 rounded-full border border-emerald-400/30 bg-emerald-500/12 text-emerald-100 flex items-center justify-center hover:bg-emerald-500/25 cursor-pointer flex-shrink-0"
              aria-label="Avanti di 15 secondi"
            >
              <RotateCw className="w-4 h-4" />
              <span className="absolute text-[6.5px] font-black mt-0.5 select-none">15</span>
            </button>

            <button
              type="button"
              onClick={player.togglePlayPause}
              className="w-9 h-9 rounded-full bg-emerald-400 text-[#051a11] flex items-center justify-center hover:brightness-110 active:scale-95 transition-[filter,transform] cursor-pointer flex-shrink-0"
              aria-label={player.isPlaying ? 'Pausa' : 'Riproduci'}
            >
              {player.isBuffering ? (
                <Loader2 className="w-4 h-4 animate-spin" />
              ) : player.isPlaying ? (
                <Pause className="w-4 h-4 fill-current" />
              ) : (
                <Play className="w-4 h-4 fill-current ml-0.5" />
              )}
            </button>

            <button
              type="button"
              onClick={player.stopAndClose}
              className="w-7 h-7 rounded-full text-emerald-200/70 hover:text-white hover:bg-white/10 flex items-center justify-center cursor-pointer flex-shrink-0"
              aria-label="Chiudi player"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
