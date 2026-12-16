import React, { useEffect, useMemo, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { getSafeUrl } from '../services/rssEngine';

interface RotatingImageCarouselProps {
  urls: string[];
  intervalDuration?: number;
  className?: string;
  onClick?: (url: string) => void;
}

const YOUTUBE_PATTERN =
  /(?:youtube(?:-nocookie)?\.com\/(?:embed\/|watch\?v=|v\/|shorts\/)|youtu\.be\/)([a-zA-Z0-9_-]{11})/i;

export function RotatingImageCarousel({
  urls,
  intervalDuration = 4500,
  className = '',
  onClick,
}: RotatingImageCarouselProps) {
  const [slideState, setSlideState] = useState<{ index: number; seq: number }>({
    index: 0,
    seq: 0,
  });

  const sanitizedUrls = useMemo(() => {
    const urlsSet = new Set<string>();
    urls.forEach((url) => {
      if (url && url.trim()) {
        const trimmed = url.trim();
        const lower = trimmed.toLowerCase();
        if (
          lower.includes('favicon') ||
          lower.endsWith('.ico') ||
          lower.includes('pixel.gif') ||
          lower.includes('tracker') ||
          lower.includes('/sprite') ||
          lower.includes('doubleclick')
        ) {
          return;
        }
        const safe = getSafeUrl(trimmed);
        if (safe) urlsSet.add(safe);
      }
    });
    return Array.from(urlsSet);
  }, [urls]);

  useEffect(() => {
    setSlideState((prev) => ({ index: 0, seq: prev.seq + 1 }));
  }, [sanitizedUrls]);

  useEffect(() => {
    if (sanitizedUrls.length <= 1) return;
    const timer = setInterval(() => {
      setSlideState((prev) => ({
        index: (prev.index + 1) % sanitizedUrls.length,
        seq: prev.seq + 1,
      }));
    }, intervalDuration);
    return () => clearInterval(timer);
  }, [sanitizedUrls.length, intervalDuration]);

  if (sanitizedUrls.length === 0) return null;

  const activeIndex = slideState.index % sanitizedUrls.length;
  const currentUrl = sanitizedUrls[activeIndex];

  if (sanitizedUrls.length === 1) {
    return (
      <div
        className={`relative overflow-hidden w-full cursor-pointer ${className}`}
        onClick={() => onClick?.(currentUrl)}
      >
        <img
          src={currentUrl}
          alt=""
          className="w-full h-full object-cover block rounded-[inherit]"
          referrerPolicy="no-referrer"
        />
      </div>
    );
  }

  return (
    <div
      className={`relative overflow-hidden w-full bg-[#121c33]/20 select-none cursor-pointer ${className}`}
      onClick={() => onClick?.(currentUrl)}
    >
      <AnimatePresence initial={false} mode="popLayout">
        <motion.div
          key={`carousel-${slideState.seq}-${activeIndex}`}
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.6, ease: 'easeInOut' }}
          className="w-full h-full"
        >
          <img
            src={currentUrl}
            alt=""
            className="w-full h-full object-cover block rounded-[inherit]"
            referrerPolicy="no-referrer"
          />
        </motion.div>
      </AnimatePresence>

      <div className="absolute bottom-3 left-1/2 -translate-x-1/2 flex items-center gap-1.5 z-20 bg-black/50 backdrop-blur-[2px] px-2.5 py-1 rounded-full shadow-lg border border-white/10">
        {sanitizedUrls.map((url, i) => (
          <button
            key={`${url}-${i}`}
            type="button"
            aria-label={`Image ${i + 1}`}
            className={`w-1.5 h-1.5 rounded-full transition-all duration-300 cursor-pointer ${
              i === activeIndex
                ? 'bg-white scale-110 shadow-[0_0_8px_rgba(255,255,255,0.8)]'
                : 'bg-white/30 hover:bg-white/50'
            }`}
            onClick={(e) => {
              e.stopPropagation();
              setSlideState((prev) => ({ index: i, seq: prev.seq + 1 }));
            }}
          />
        ))}
      </div>
    </div>
  );
}

function getImagesFromHtmlString(html: string): string[] {
  const images: string[] = [];
  const imgRegex = /<img[^>]+src=["']([^"'>]+)["']/gi;
  let match: RegExpExecArray | null;
  while ((match = imgRegex.exec(html)) !== null) {
    const src = match[1];
    if (src && !src.startsWith('data:')) images.push(src);
  }
  return images;
}

export function extractArticleImages(
  article: { imageUrl?: string; content?: string },
  fullContentHtml?: string,
  fallbackImageUrl?: string
): string[] {
  const urlsSet = new Set<string>();
  if (article.imageUrl) urlsSet.add(article.imageUrl);
  if (article.content) getImagesFromHtmlString(article.content).forEach((u) => urlsSet.add(u));
  if (fullContentHtml) getImagesFromHtmlString(fullContentHtml).forEach((u) => urlsSet.add(u));

  if (urlsSet.size === 0) {
    const raw = `${article.content || ''} ${fullContentHtml || ''}`.trim();
    const ytMatch = raw.match(YOUTUBE_PATTERN);
    if (ytMatch?.[1]) {
      urlsSet.add(`https://img.youtube.com/vi/${ytMatch[1]}/hqdefault.jpg`);
    }
  }

  if (urlsSet.size === 0 && fallbackImageUrl && fallbackImageUrl.trim()) {
    const lower = fallbackImageUrl.toLowerCase();
    if (!lower.includes('favicon') && !lower.endsWith('.ico') && !lower.includes('pixel.gif')) {
      urlsSet.add(fallbackImageUrl.trim());
    }
  }

  return Array.from(urlsSet);
}
