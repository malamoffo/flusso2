import React, { useEffect, useMemo, useRef, useState } from 'react';
import { motion, PanInfo, useAnimation, useMotionValue, useTransform } from 'motion/react';
import { Star, Trash2 } from 'lucide-react';
import { Article, SwipeAction } from '../types';
import { getSafeUrl } from '../services/rssEngine';

interface RssArticleCardProps {
  article: Article;
  feedName: string;
  isSavedSection: boolean;
  swipeLeftAction?: SwipeAction;
  swipeRightAction?: SwipeAction;
  onClick: (article: Article) => void;
  onToggleFavorite: (id: string) => void;
  onRemoveFromSaved: (id: string) => void;
}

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
  swipeLeftAction = 'toggleFavorite',
  swipeRightAction = 'none',
  onClick,
  onToggleFavorite,
  onRemoveFromSaved,
}: RssArticleCardProps) {
  const x = useMotionValue(0);
  const controls = useAnimation();
  const longPressTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const longPressTriggered = useRef(false);
  const [imgFailed, setImgFailed] = useState(false);

  const isUnread = !article.isRead;
  const domain = useMemo(() => {
    try {
      return new URL(article.link).hostname.replace(/^www\./, '');
    } catch {
      return '';
    }
  }, [article.link]);

  const canSwipeLeft = isSavedSection || swipeLeftAction !== 'none';
  const canSwipeRight = isSavedSection || swipeRightAction !== 'none';

  const bgTransform = useTransform(x, (val) => {
    if (isSavedSection && Math.abs(val) > 10) return 'rgba(255, 255, 255, 0.08)';
    if (val > 0 && swipeRightAction === 'toggleFavorite') return 'rgba(234, 179, 8, 1)';
    if (val < 0 && swipeLeftAction === 'toggleFavorite') return 'rgba(234, 179, 8, 1)';
    return 'rgba(0, 0, 0, 0)';
  });
  const bgOpacity = useTransform(x, [-100, 0, 100], [0.8, 0, 0.8]);
  const leftIconOpacity = useTransform(x, [10, 50], [0, 1], { clamp: true });
  const rightIconOpacity = useTransform(x, [-50, -10], [1, 0], { clamp: true });

  const clearLongPress = () => {
    if (longPressTimer.current) {
      clearTimeout(longPressTimer.current);
      longPressTimer.current = null;
    }
  };

  const handlePointerDown = () => {
    longPressTriggered.current = false;
    clearLongPress();
    longPressTimer.current = setTimeout(() => {
      longPressTriggered.current = true;
      onToggleFavorite(article.id);
    }, 1000);
  };

  const handleDragEnd = (_e: MouseEvent | TouchEvent | PointerEvent, info: PanInfo) => {
    clearLongPress();
    const threshold = 95;
    const isRight = info.offset.x > threshold;
    const isLeft = info.offset.x < -threshold;

    if ((isRight && canSwipeRight) || (isLeft && canSwipeLeft)) {
      if (isSavedSection) {
        controls.start({
          x: isRight ? '100%' : '-100%',
          opacity: 0,
          transition: { duration: 0.2, ease: 'easeOut' },
        });
        onRemoveFromSaved(article.id);
        return;
      }
      onToggleFavorite(article.id);
    }

    controls.start({
      x: 0,
      transition: { type: 'spring', stiffness: 400, damping: 30 },
    });
  };

  const evidenzaBorder =
    article.evidenza === 'alta'
      ? 'border-blue-400/80'
      : article.evidenza === 'media'
        ? 'border-cyan-400/70'
        : 'border-slate-400/50';

  const safeImageUrl = !imgFailed ? getSafeUrl(article.imageUrl) : '';

  return (
    <div
      data-saved-article={isSavedSection ? 'true' : undefined}
      className="relative w-full px-1 py-0.5"
    >
      <div className="relative w-full rounded-3xl shadow-md overflow-hidden">
        <motion.div
          className="absolute inset-0 z-0 border border-white/15 rounded-3xl"
          style={{ backgroundColor: bgTransform, opacity: bgOpacity }}
        />

        <div className="absolute inset-0 flex items-center justify-between px-6 z-10 pointer-events-none">
          <motion.div style={{ opacity: leftIconOpacity }}>
            {isSavedSection ? (
              <Trash2 className="w-6 h-6 text-red-500" />
            ) : (
              <Star className="w-6 h-6 text-yellow-500 fill-yellow-500" />
            )}
          </motion.div>
          <motion.div style={{ opacity: rightIconOpacity }}>
            {isSavedSection ? (
              <Trash2 className="w-6 h-6 text-red-500" />
            ) : (
              <Star className="w-6 h-6 text-yellow-500 fill-yellow-500" />
            )}
          </motion.div>
        </div>

        <motion.article
          animate={controls}
          style={{ x }}
          drag={canSwipeLeft || canSwipeRight ? 'x' : false}
          dragDirectionLock
          dragConstraints={{ left: 0, right: 0 }}
          dragElastic={{
            left: canSwipeLeft ? 0.8 : 0,
            right: canSwipeRight ? 0.8 : 0,
          }}
          onDragStart={clearLongPress}
          onDragEnd={handleDragEnd}
          onPointerDown={handlePointerDown}
          onPointerUp={clearLongPress}
          onPointerCancel={clearLongPress}
          onClick={() => {
            if (longPressTriggered.current) {
              longPressTriggered.current = false;
              return;
            }
            onClick(article);
          }}
          className={`relative w-full p-4 flex flex-col gap-3 cursor-pointer select-none rounded-3xl border bg-[#0f1b33]/45 backdrop-blur-2xl transform-gpu ${
            isUnread && !isSavedSection ? evidenzaBorder : 'border-blue-400/25'
          } ${
            isSavedSection
              ? 'shadow-[0_0_20px_rgba(234,179,8,0.2),inset_0_1px_1px_0_rgba(255,255,255,0.15)]'
              : 'shadow-[0_0_20px_rgba(59,130,246,0.2),inset_0_1px_1px_0_rgba(255,255,255,0.15)]'
          }`}
        >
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
        </motion.article>
      </div>
    </div>
  );
});
