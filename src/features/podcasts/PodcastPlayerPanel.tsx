import React, { useEffect, useMemo, useState, useSyncExternalStore } from 'react';
import {
  ListMusic,
  Loader2,
  Pause,
  Play,
  RotateCw,
  RotateCcw,
  Volume2,
} from 'lucide-react';
import { formatTimecode } from './podcastEngine';
import { PodcastEpisode, PodcastPlaybackClockSnapshot, PodcastPlayerController } from './types';

interface PodcastPlayerPanelProps {
  episode: PodcastEpisode;
  player: PodcastPlayerController;
}

const SKIP_SECONDS = 15;
const FALLBACK_NOOP_UNSUB = () => () => {};
const FALLBACK_CLOCK: PodcastPlaybackClockSnapshot = { currentTime: 0, duration: 0 };

export const PodcastPlayerPanel: React.FC<PodcastPlayerPanelProps> = ({ episode, player }) => {
  const isCurrent = player.activeEpisode?.id === episode.id;
  const hasAudio = Boolean(episode.audioUrl);
  const [dragSec, setDragSec] = useState<number | null>(null);
  const clock = useSyncExternalStore(
    isCurrent && player.subscribeTime ? player.subscribeTime : FALLBACK_NOOP_UNSUB,
    player.getTimeSnapshot || (() => FALLBACK_CLOCK)
  );

  const { ensureChaptersLoaded } = player;
  useEffect(() => {
    ensureChaptersLoaded(episode);
  }, [episode, ensureChaptersLoaded]);

  const rawDuration = player.subscribeTime ? clock.duration : player.duration;
  const rawTime = player.subscribeTime ? clock.currentTime : player.currentTime;
  const effectiveDuration =
    isCurrent && rawDuration > 0 ? rawDuration : episode.durationSec || 0;
  const livePosition = isCurrent ? rawTime : episode.playbackPositionSec || 0;
  const displayTime = dragSec !== null ? dragSec : livePosition;
  const clampedTime =
    effectiveDuration > 0 ? Math.min(Math.max(0, displayTime), effectiveDuration) : Math.max(0, displayTime);
  const remainingSec = effectiveDuration > 0 ? Math.max(0, effectiveDuration - clampedTime) : 0;
  const progressPct = effectiveDuration > 0 ? (clampedTime / effectiveDuration) * 100 : 0;

  const chapters = useMemo(() => player.getChaptersForEpisode(episode), [episode, player]);
  const isLoadingChapters = player.loadingChaptersId === episode.id;

  const activeChapterIndex = useMemo(() => {
    if (chapters.length === 0) return -1;
    let idx = -1;
    for (let i = 0; i < chapters.length; i++) {
      if (clampedTime >= chapters[i].startTime - 0.5) idx = i;
      else break;
    }
    return idx;
  }, [chapters, clampedTime]);

  if (!hasAudio) {
    return (
      <div className="rounded-2xl border border-emerald-400/20 bg-emerald-950/40 px-3.5 py-2.5 text-xs text-emerald-200/75 flex items-center gap-2">
        <Volume2 className="w-4 h-4 text-emerald-400/70 flex-shrink-0" />
        <span>Nessun flusso audio allegato a questo episodio.</span>
      </div>
    );
  }

  return (
    <div
      className="rounded-2xl border border-emerald-400/35 bg-[#061d13]/85 p-3.5 space-y-3.5 shadow-[inset_0_1px_0_rgba(255,255,255,0.08)]"
      onClick={(e) => e.stopPropagation()}
    >
      {/* Active chapter badge if available */}
      {activeChapterIndex >= 0 && chapters[activeChapterIndex] && (
        <div className="flex items-center gap-1.5 text-[11px] font-medium text-emerald-300/95 min-w-0">
          <ListMusic className="w-3.5 h-3.5 text-emerald-400 flex-shrink-0" />
          <span className="truncate">{chapters[activeChapterIndex].title}</span>
        </div>
      )}

      {/* Seek bar with elapsed (left) and remaining (right) */}
      <div className="space-y-1.5">
        <div className="relative h-5 flex items-center">
          <div className="w-full h-1.5 rounded-full bg-white/15 overflow-hidden">
            <div
              className="h-full rounded-full bg-gradient-to-r from-emerald-500 to-teal-300 transition-[width] duration-100"
              style={{ width: `${Math.min(100, Math.max(0, progressPct))}%` }}
            />
          </div>
          <input
            type="range"
            min={0}
            max={effectiveDuration > 0 ? effectiveDuration : 100}
            step={1}
            value={effectiveDuration > 0 ? clampedTime : 0}
            disabled={effectiveDuration <= 0}
            aria-label="Posizione di riproduzione"
            onChange={(e) => {
              const next = Number(e.target.value);
              setDragSec(next);
            }}
            onMouseUp={() => {
              if (dragSec !== null) {
                player.seekTo(dragSec, episode);
                setDragSec(null);
              }
            }}
            onTouchEnd={() => {
              if (dragSec !== null) {
                player.seekTo(dragSec, episode);
                setDragSec(null);
              }
            }}
            onKeyUp={() => {
              if (dragSec !== null) {
                player.seekTo(dragSec, episode);
                setDragSec(null);
              }
            }}
            className="absolute inset-0 w-full h-full opacity-0 cursor-pointer disabled:cursor-default"
          />
          {effectiveDuration > 0 && (
            <div
              className="pointer-events-none w-3.5 h-3.5 rounded-full bg-emerald-300 border-2 border-[#061d13] shadow-[0_0_8px_rgba(16,185,129,0.85)] absolute -translate-x-1/2"
              style={{ left: `${Math.min(100, Math.max(0, progressPct))}%` }}
            />
          )}
        </div>
        <div className="flex items-center justify-between text-[11px] font-mono tabular-nums text-emerald-200/85">
          <span>{formatTimecode(clampedTime)}</span>
          <span>{effectiveDuration > 0 ? `-${formatTimecode(remainingSec)}` : '--:--'}</span>
        </div>
      </div>

      {/* Controls: -15s, Play/Pause, +15s + speed */}
      <div className="relative flex items-center justify-center gap-5">
        <button
          type="button"
          onClick={() => player.skipBy(-SKIP_SECONDS, episode)}
          className="relative w-10 h-10 rounded-full border border-emerald-400/30 bg-emerald-500/12 text-emerald-100 flex items-center justify-center hover:bg-emerald-500/22 active:scale-95 transition-[background-color,transform] cursor-pointer"
          aria-label="Indietro di 15 secondi"
          title="-15s"
        >
          <RotateCcw className="w-5 h-5" />
          <span className="absolute text-[8px] font-black mt-0.5 select-none">15</span>
        </button>

        <button
          type="button"
          onClick={() => player.togglePlayEpisode(episode)}
          className="w-13 h-13 rounded-full bg-gradient-to-br from-emerald-400 to-teal-500 text-[#051a11] shadow-[0_6px_22px_rgba(16,185,129,0.45)] flex items-center justify-center hover:brightness-110 active:scale-95 transition-[filter,transform] cursor-pointer"
          aria-label={isCurrent && player.isPlaying ? 'Pausa' : 'Riproduci'}
        >
          {isCurrent && player.isBuffering ? (
            <Loader2 className="w-6 h-6 animate-spin" />
          ) : isCurrent && player.isPlaying ? (
            <Pause className="w-6 h-6 fill-current" />
          ) : (
            <Play className="w-6 h-6 fill-current ml-0.5" />
          )}
        </button>

        <button
          type="button"
          onClick={() => player.skipBy(SKIP_SECONDS, episode)}
          className="relative w-10 h-10 rounded-full border border-emerald-400/30 bg-emerald-500/12 text-emerald-100 flex items-center justify-center hover:bg-emerald-500/22 active:scale-95 transition-[background-color,transform] cursor-pointer"
          aria-label="Avanti di 15 secondi"
          title="+15s"
        >
          <RotateCw className="w-5 h-5" />
          <span className="absolute text-[8px] font-black mt-0.5 select-none">15</span>
        </button>

        <button
          type="button"
          onClick={player.cyclePlaybackRate}
          className="absolute right-0 px-2.5 py-1 rounded-full border border-emerald-400/30 bg-emerald-500/10 text-[11px] font-bold text-emerald-200 hover:bg-emerald-500/20 cursor-pointer tabular-nums"
          aria-label="Velocità di riproduzione"
          title="Cambia velocità"
        >
          {player.playbackRate}x
        </button>
      </div>

      {isCurrent && player.error && (
        <p className="text-[11px] text-rose-300 bg-rose-500/10 border border-rose-400/25 rounded-xl px-2.5 py-1.5 text-center">
          {player.error}
        </p>
      )}

      {/* Chapters list */}
      {(isLoadingChapters || chapters.length > 0) && (
        <div className="pt-2.5 border-t border-emerald-400/20 space-y-2">
          <div className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wider text-emerald-300">
            <ListMusic className="w-3.5 h-3.5" />
            <span>Capitoli{chapters.length > 0 ? ` (${chapters.length})` : ''}</span>
            {isLoadingChapters && <Loader2 className="w-3 h-3 animate-spin ml-1 text-emerald-400" />}
          </div>
          {chapters.length > 0 && (
            <div className="max-h-52 overflow-y-auto pr-0.5 space-y-1">
              {chapters.map((ch, idx) => {
                const isActiveChapter = idx === activeChapterIndex;
                return (
                  <button
                    key={`${ch.startTime}-${idx}`}
                    type="button"
                    onClick={() => player.jumpToChapter(episode, ch.startTime)}
                    className={`w-full text-left px-2.5 py-2 rounded-xl border flex items-center gap-2.5 transition-colors cursor-pointer ${
                      isActiveChapter
                        ? 'bg-emerald-500/22 border-emerald-400/55 text-white'
                        : 'bg-white/[0.03] border-white/[0.07] text-gray-200 hover:bg-emerald-500/12 hover:border-emerald-400/30'
                    }`}
                  >
                    <span className="font-mono text-[11px] font-semibold tabular-nums text-emerald-300 flex-shrink-0 w-12">
                      {formatTimecode(ch.startTime)}
                    </span>
                    <span className="text-xs font-medium leading-snug truncate flex-1">{ch.title}</span>
                  </button>
                );
              })}
            </div>
          )}
        </div>
      )}
    </div>
  );
};
