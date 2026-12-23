import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { ChevronUp, Star } from 'lucide-react';
import { Article, Feed } from '../types';
import { getSafeUrl } from '../services/rssEngine';
import { extractFaviconPalette, getCachedFaviconPalette } from '../utils/faviconColor';
import { InlineArticleBody } from './InlineArticleBody';
import { ParallaxCardImage } from './ParallaxCardImage';
import { ScrollFadeCard } from './ScrollFadeCard';

interface RssArticleCardProps {
  article: Article;
  feed?: Feed;
  feedName: string;
  isSavedSection: boolean;
  isExpanded: boolean;
  instantCollapse?: boolean;
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  onClick: (article: Article) => void;
  onCollapse: () => void;
  onToggleFavorite: (id: string) => void;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
}

const LONG_PRESS_DELAY_MS = 70;
const LONG_PRESS_DURATION_MS = 1580;

const ScrollingFeedName = React.memo(function ScrollingFeedName({
  feedName,
  color,
}: {
  feedName: string;
  color?: string;
}) {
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
          style={color ? { color } : undefined}
          className="text-[10px] font-bold uppercase tracking-wider text-blue-500 inline-block transition-colors duration-500"
        >
          {feedName}
        </span>
        {shouldScroll && (
          <span
            style={color ? { color } : undefined}
            className="text-[10px] font-bold uppercase tracking-wider text-blue-500 inline-block transition-colors duration-500"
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
  feed,
  feedName,
  isSavedSection,
  isExpanded,
  instantCollapse = false,
  scrollRootRef,
  onClick,
  onCollapse,
  onToggleFavorite,
  onImageClick,
  onOpenWebUrl,
}: RssArticleCardProps) {
  const rafRef = useRef<number | null>(null);
  const progressRectRef = useRef<SVGRectElement | null>(null);
  const pressStartRef = useRef<number>(0);
  const pointerStartPosRef = useRef<{ x: number; y: number } | null>(null);
  const longPressTriggered = useRef(false);
  const [isHolding, setIsHolding] = useState(false);
  const [imgFailed, setImgFailed] = useState(false);
  const [shouldRenderBody, setShouldRenderBody] = useState(isExpanded);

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

  const isUnread = !article.isRead;
  const domain = useMemo(() => {
    try {
      return new URL(article.link).hostname.replace(/^www\./, '');
    } catch {
      return '';
    }
  }, [article.link]);

  const [palette, setPalette] = useState(() => getCachedFaviconPalette(domain));

  useEffect(() => {
    if (!isExpanded || !domain) return;
    setPalette(getCachedFaviconPalette(domain));
    const controller = new AbortController();
    extractFaviconPalette(domain, controller.signal).then((next) => {
      if (!controller.signal.aborted) {
        setPalette(next);
      }
    });
    return () => controller.abort();
  }, [isExpanded, domain]);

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
          onToggleFavorite(article.id);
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

  const evidenzaBorder =
    article.evidenza === 'alta'
      ? 'border-blue-400/80'
      : article.evidenza === 'media'
        ? 'border-cyan-400/70'
        : 'border-slate-400/50';

  const safeImageUrl = !imgFailed ? getSafeUrl(article.imageUrl) : '';

  const expandedStyle = isExpanded
    ? ({
        '--m3-primary': palette.primary,
        '--m3-secondary': palette.secondary,
        '--m3-tertiary': palette.tertiary,
        '--m3-container': palette.primaryContainer,
        '--m3-on-container': palette.onPrimaryContainer,
        '--m3-surface': palette.surface,
        '--m3-surface-bar': palette.surfaceTopBar,
        '--m3-surface-elevated': palette.surfaceElevated,
        '--m3-outline': palette.outline,
        '--m3-outline-strong': palette.outlineStrong,
        '--m3-link': palette.link,
        backgroundColor: palette.surface,
        borderColor: palette.outlineStrong,
        boxShadow: `0 12px 38px rgba(0, 0, 0, 0.52), 0 0 28px ${palette.glowPrimary}, inset 0 1px 1px 0 rgba(255, 255, 255, 0.14)`,
      } as React.CSSProperties)
    : undefined;

  return (
    <ScrollFadeCard
      scrollRootRef={scrollRootRef}
      disabled={isExpanded}
      data-saved-article-id={isSavedSection ? article.id : undefined}
      data-inbox-article-id={!isSavedSection ? article.id : undefined}
      data-unread={!isSavedSection && isUnread ? '1' : undefined}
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
            onClick(article);
          }}
          style={expandedStyle}
          className={`relative w-full p-3.5 flex flex-col gap-2.5 cursor-pointer rounded-3xl border transform-gpu overflow-hidden transition-[background-color,border-color] duration-500 ${
            isExpanded
              ? 'select-text'
              : isSavedSection
                ? 'select-none bg-[#20170a]/88 border-amber-400/28 shadow-[0_0_20px_rgba(234,179,8,0.18),inset_0_1px_1px_0_rgba(255,255,255,0.14)]'
                : `select-none bg-[#101c36]/88 ${
                    isUnread ? evidenzaBorder : 'border-blue-400/25'
                  } shadow-[0_0_20px_rgba(59,130,246,0.18),inset_0_1px_1px_0_rgba(255,255,255,0.14)]`
          }`}
        >
          {/* Material 3 Expressive ambient radial glow when expanded (opacity-only GPU fade) */}
          <AnimatePresence>
            {isExpanded && (
              <motion.div
                key="expressive-glow"
                initial={{ opacity: 0 }}
                animate={{ opacity: 1 }}
                exit={{ opacity: 0 }}
                transition={{ duration: 0.45 }}
                className="pointer-events-none absolute inset-x-0 top-0 h-[340px] z-0 transform-gpu will-change-[opacity]"
                style={{
                  background: `radial-gradient(ellipse 85% 70% at 15% 0%, ${palette.glowPrimary}, transparent 68%), radial-gradient(ellipse 75% 60% at 88% 12%, ${palette.glowSecondary}, transparent 72%)`,
                }}
              />
            )}
          </AnimatePresence>

          {/* Yellow animated long-press progress bar updated directly on ref without React re-renders */}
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

          {!isExpanded && isUnread && !isSavedSection && (
            <div
              className={`absolute inset-0 z-20 pointer-events-none rounded-3xl border-2 shadow-[0_0_24px_rgba(59,130,246,0.75),inset_0_0_16px_rgba(59,130,246,0.45)] animate-pulse ${evidenzaBorder}`}
              style={{ animationDuration: '3s' }}
            />
          )}

          {safeImageUrl && (
            <div className="relative z-10">
              <ParallaxCardImage
                src={safeImageUrl}
                scrollRootRef={scrollRootRef}
                onError={() => setImgFailed(true)}
                className={isExpanded ? 'cursor-zoom-in' : ''}
                onClick={
                  isExpanded
                    ? (e) => {
                        e.stopPropagation();
                        onImageClick(safeImageUrl);
                      }
                    : undefined
                }
              />
            </div>
          )}

          <div className="relative z-10 flex items-center justify-between w-full gap-2">
            <div
              style={
                isExpanded
                  ? {
                      backgroundColor: palette.primaryContainer,
                      borderColor: palette.outlineStrong,
                    }
                  : undefined
              }
              className={`flex items-center gap-2 min-w-0 transition-[background-color,border-color] duration-500 ${
                isExpanded
                  ? 'px-2.5 py-1 rounded-full border max-w-[68%]'
                  : 'flex-1'
              }`}
            >
              {domain && (
                <img
                  src={`https://www.google.com/s2/favicons?domain=${domain}&sz=64`}
                  alt=""
                  referrerPolicy="no-referrer"
                  className="w-3.5 h-3.5 rounded-sm flex-shrink-0"
                />
              )}
              <ScrollingFeedName
                feedName={feedName}
                color={isExpanded ? palette.onPrimaryContainer : isSavedSection ? '#fbbf24' : undefined}
              />
            </div>

            <div className="flex items-center gap-1.5 flex-shrink-0">
              {Boolean(article.isFavorite) && (
                <Star className="w-3 h-3 text-yellow-500 fill-yellow-500" />
              )}
              <span className="text-[10px] text-gray-400 whitespace-nowrap">
                {formatPubDate(article.pubDate)}
              </span>
              {isExpanded && (
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    onCollapse();
                  }}
                  style={{
                    backgroundColor: palette.primaryContainer,
                    borderColor: palette.outlineStrong,
                    color: palette.onPrimaryContainer,
                  }}
                  className="ml-1 w-7 h-7 rounded-full border flex items-center justify-center hover:brightness-110 transition-[filter,transform] cursor-pointer"
                  aria-label="Chiudi articolo"
                >
                  <ChevronUp className="w-4 h-4" />
                </button>
              )}
            </div>
          </div>

          <div className="relative z-10 min-w-0">
            <h3
              onClick={
                isExpanded
                  ? (e) => {
                      e.stopPropagation();
                      onOpenWebUrl(getSafeUrl(article.link));
                    }
                  : undefined
              }
              className={`font-bold leading-tight text-gray-100 transition-colors duration-300 ${
                isExpanded
                  ? 'text-xl font-black text-white tracking-tight mb-1 cursor-pointer hover:underline decoration-white/40 underline-offset-4'
                  : 'text-lg mb-1'
              }`}
            >
              {article.title}
            </h3>
            {article.contentSnippet && (
              <div
                className={`grid ${
                  instantCollapse && !isExpanded
                    ? ''
                    : 'transition-[grid-template-rows,opacity] duration-[240ms] ease-[cubic-bezier(0.22,1,0.36,1)]'
                } transform-gpu ${
                  isExpanded ? 'grid-rows-[0fr] opacity-0' : 'grid-rows-[1fr] opacity-100'
                }`}
              >
                <p className="text-gray-400 leading-snug text-sm line-clamp-3 overflow-hidden min-h-0">
                  {article.contentSnippet}
                </p>
              </div>
            )}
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
                <InlineArticleBody
                  article={article}
                  feed={feed}
                  palette={palette}
                  hasCardHeroImage={Boolean(safeImageUrl)}
                  onToggleFavorite={onToggleFavorite}
                  onImageClick={onImageClick}
                  onOpenWebUrl={onOpenWebUrl}
                  onCollapse={onCollapse}
                />
              </div>
            </div>
          )}
        </article>
        </div>
        {!isExpanded && isUnread && !isSavedSection && (
          <span className="pointer-events-none absolute top-0 right-5 z-30 px-2.5 py-0.5 bg-blue-600/95 backdrop-blur-md text-[9px] font-black text-white rounded-full shadow-[0_0_12px_rgba(59,130,246,0.8)] border border-blue-400 uppercase tracking-widest animate-pulse flex items-center gap-1">
            <span className="w-1.5 h-1.5 rounded-full bg-cyan-300 animate-ping" />
            NEW
          </span>
        )}
      </div>
    </ScrollFadeCard>
  );
});
