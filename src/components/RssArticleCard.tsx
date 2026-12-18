import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { motion } from 'motion/react';
import { Star } from 'lucide-react';
import { Article } from '../types';
import { getSafeUrl } from '../services/rssEngine';

interface RssArticleCardProps {
  article: Article;
  feedName: string;
  isSavedSection: boolean;
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  onClick: (article: Article) => void;
  onToggleFavorite: (id: string) => void;
}

const LONG_PRESS_DELAY_MS = 70;
const LONG_PRESS_DURATION_MS = 580;

const ScrollingFeedName = React.memo(function ScrollingFeedName({ feedName }: { feedName: string }) {
  const containerRef = useRef<HTMLDivElement>(null);
  const textRef = useRef<HTMLSpanElement>(null);
  const [shouldScroll, setShouldScroll] = useState(false);

  useEffect(() => {
    const check = () => {
      if (!containerRef.current || !textRef.current) return;
      setShouldScroll(textRef.current.scrollWidth > containerRef.current.clientWidth + 8);
    };
    const t = setTimeout(check, 60);
    window.addEventListener('resize', check, { passive: true });
    return () => {
      clearTimeout(t);
      window.removeEventListener('resize', check);
    };
  }, [feedName]);

  return (
    <div ref={containerRef} className="flex-1 overflow-hidden whitespace-nowrap min-w-0 relative">
      <motion.div
        className="inline-block"
        animate={shouldScroll ? { x: ['0%', '-50%'] } : { x: 0 }}
        transition={
          shouldScroll
            ? {
                repeat: Infinity,
                duration: 8,
                repeatType: 'loop',
                ease: 'linear',
                repeatDelay: 1,
              }
            : undefined
        }
      >
        <span
          ref={textRef}
          className="text-[10px] font-bold uppercase tracking-wider text-blue-500 inline-block"
        >
          {feedName}
        </span>
        {shouldScroll && (
          <span
            className="text-[10px] font-bold uppercase tracking-wider text-blue-500 inline-block"
            aria-hidden="true"
          >
            &nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;{feedName}
          </span>
        )}
      </motion.div>
    </div>
  );
});

function formatPubDate(ts: number): string {
  const d = new Date(ts);
  const now = new Date();
  const isToday =
    d.getFullYear() === now.getFullYear() &&
    d.getMonth() === now.getMonth() &&
    d.getDate() === now.getDate();

  if (isToday) {
    return d.toLocaleTimeString('it-IT', { hour: '2-digit', minute: '2-digit' });
  }
  return d.toLocaleDateString('it-IT', { day: '2-digit', month: 'short', year: 'numeric' });
}

export const RssArticleCard = React.memo(function RssArticleCard({
  article,
  feedName,
  isSavedSection,
  scrollRootRef,
  onClick,
  onToggleFavorite,
}: RssArticleCardProps) {
  const rafRef = useRef<number | null>(null);
  const pressStartRef = useRef<number>(0);
  const pointerStartPosRef = useRef<{ x: number; y: number } | null>(null);
  const longPressTriggered = useRef(false);
  const [holdProgress, setHoldProgress] = useState(0);
  const [imgFailed, setImgFailed] = useState(false);

  const isUnread = !article.isRead;
  const domain = useMemo(() => {
    try {
      return new URL(article.link).hostname.replace(/^www\./, '');
    } catch {
      return '';
    }
  }, [article.link]);

  const cancelLongPress = useCallback(() => {
    if (rafRef.current !== null) {
      cancelAnimationFrame(rafRef.current);
      rafRef.current = null;
    }
    pointerStartPosRef.current = null;
    setHoldProgress(0);
  }, []);

  useEffect(() => cancelLongPress, [cancelLongPress]);

  const handlePointerDown = (e: React.PointerEvent<HTMLElement>) => {
    if (e.button !== 0 && e.pointerType === 'mouse') return;
    longPressTriggered.current = false;
    cancelLongPress();
    pointerStartPosRef.current = { x: e.clientX, y: e.clientY };
    pressStartRef.current = performance.now();

    const step = (now: number) => {
      const elapsed = now - pressStartRef.current;
      if (elapsed >= LONG_PRESS_DELAY_MS) {
        const p = Math.min(1, (elapsed - LONG_PRESS_DELAY_MS) / LONG_PRESS_DURATION_MS);
        setHoldProgress(p);
        if (p >= 1) {
          longPressTriggered.current = true;
          rafRef.current = null;
          onToggleFavorite(article.id);
          setTimeout(() => setHoldProgress(0), 180);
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

  const evidenzaBorder =
    article.evidenza === 'alta'
      ? 'border-blue-400/80'
      : article.evidenza === 'media'
        ? 'border-cyan-400/70'
        : 'border-slate-400/50';

  const safeImageUrl = !imgFailed ? getSafeUrl(article.imageUrl) : '';

  return (
    <motion.div
      initial={{ opacity: 0, scale: 0.92, y: 12 }}
      whileInView={{ opacity: 1, scale: 1, y: 0 }}
      viewport={{
        once: false,
        root: scrollRootRef,
        amount: 0.14,
        margin: '-8px 0px -48px 0px',
      }}
      transition={{ duration: 0.36, ease: [0.22, 1, 0.36, 1] }}
      data-saved-article-id={isSavedSection ? article.id : undefined}
      data-inbox-article-id={!isSavedSection ? article.id : undefined}
      className="relative w-full"
    >
      <div className="relative w-full rounded-3xl shadow-md transform-gpu">
        <article
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={cancelLongPress}
          onPointerCancel={cancelLongPress}
          onPointerLeave={cancelLongPress}
          onContextMenu={(e) => e.preventDefault()}
          onClick={() => {
            if (longPressTriggered.current) {
              longPressTriggered.current = false;
              return;
            }
            onClick(article);
          }}
          className={`relative w-full p-3.5 flex flex-col gap-2.5 cursor-pointer select-none rounded-3xl border backdrop-blur-2xl transform-gpu overflow-hidden ${
            isSavedSection
              ? 'bg-[#1f1709]/55 border-amber-400/25 shadow-[0_0_20px_rgba(234,179,8,0.22),inset_0_1px_1px_0_rgba(255,255,255,0.15)]'
              : `bg-[#101e3b]/55 ${
                  isUnread ? evidenzaBorder : 'border-blue-400/25'
                } shadow-[0_0_20px_rgba(59,130,246,0.22),inset_0_1px_1px_0_rgba(255,255,255,0.15)]`
          }`}
        >
          {/* Yellow animated long-press progress bar along the card border */}
          {holdProgress > 0 && (
            <svg
              className="pointer-events-none absolute inset-0 w-full h-full z-30 overflow-visible"
              aria-hidden="true"
            >
              <rect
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
                strokeDashoffset={100 - holdProgress * 100}
                style={{
                  filter: 'drop-shadow(0 0 8px rgba(250, 204, 21, 0.85))',
                }}
              />
            </svg>
          )}

          {isUnread && !isSavedSection && (
            <>
              <span className="absolute top-1.5 right-4 z-30 px-2.5 py-0.5 bg-blue-600/90 backdrop-blur-md text-[9px] font-black text-white rounded-full shadow-[0_0_12px_rgba(59,130,246,0.8)] border border-blue-400 uppercase tracking-widest animate-pulse flex items-center gap-1">
                <span className="w-1.5 h-1.5 rounded-full bg-cyan-300 animate-ping" />
                NEW
              </span>
              <div
                className={`absolute inset-0 z-20 pointer-events-none rounded-3xl border-2 shadow-[0_0_24px_rgba(59,130,246,0.75),inset_0_0_16px_rgba(59,130,246,0.45)] animate-pulse ${evidenzaBorder}`}
                style={{ animationDuration: '3s' }}
              />
            </>
          )}

          {safeImageUrl && (
            <div className="relative overflow-hidden w-full rounded-2xl bg-black/30 border border-white/10 aspect-[16/9] min-h-[160px] max-h-[320px]">
              <img
                src={safeImageUrl}
                alt=""
                referrerPolicy="no-referrer"
                loading="lazy"
                onError={() => setImgFailed(true)}
                className="w-full h-full object-cover block"
              />
            </div>
          )}

          <div className="flex items-center justify-between w-full">
            <div className="flex items-center gap-2 min-w-0 flex-1">
              {domain && (
                <img
                  src={`https://www.google.com/s2/favicons?domain=${domain}&sz=64`}
                  alt=""
                  referrerPolicy="no-referrer"
                  className="w-3.5 h-3.5 rounded-sm flex-shrink-0"
                />
              )}
              <ScrollingFeedName feedName={feedName} />
            </div>

            <div className="flex items-center gap-1.5 flex-shrink-0 ml-2">
              {Boolean(article.isFavorite) && (
                <Star className="w-3 h-3 text-yellow-500 fill-yellow-500" />
              )}
              <span className="text-[10px] text-gray-400 whitespace-nowrap">
                {formatPubDate(article.pubDate)}
              </span>
            </div>
          </div>

          <div className="min-w-0">
            <h3 className="font-bold leading-tight text-gray-100 text-lg mb-1">
              {article.title}
            </h3>
            {article.contentSnippet && (
              <p className="text-gray-400 leading-snug text-sm line-clamp-3">
                {article.contentSnippet}
              </p>
            )}
          </div>
        </article>
      </div>
    </motion.div>
  );
});
