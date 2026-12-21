import React, { useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  ArrowLeft,
  Check,
  ChevronDown,
  ChevronUp,
  FileText,
  Share2,
  Star,
} from 'lucide-react';
import { getSafeUrl } from '../services/rssEngine';
import { Article, Feed } from '../types';
import {
  ArticleContentData,
  extractPrimaryArticleImage,
  getOrFetchArticleContent,
  stripCoverImageFromHtml,
} from '../utils/articleExtractor';
import { extractFaviconPalette, getCachedFaviconPalette } from '../utils/faviconColor';

interface ArticleReaderProps {
  article: Article;
  feed?: Feed;
  onClose: () => void;
  onToggleFavorite: (id: string) => void;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
  onNext?: () => void;
  onPrev?: () => void;
  hasNext?: boolean;
  hasPrev?: boolean;
}

export const ArticleReader: React.FC<ArticleReaderProps> = ({
  article,
  feed,
  onClose,
  onToggleFavorite,
  onImageClick,
  onOpenWebUrl,
  onNext,
  onPrev,
  hasNext = false,
  hasPrev = false,
}) => {
  const [content, setContent] = useState<ArticleContentData | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [copiedNotice, setCopiedNotice] = useState(false);
  const scrollContainerRef = useRef<HTMLDivElement>(null);

  const domain = useMemo(() => {
    try {
      return new URL(article.link).hostname;
    } catch {
      return '';
    }
  }, [article.link]);

  const [palette, setPalette] = useState(() => getCachedFaviconPalette(domain));

  useEffect(() => {
    setPalette(getCachedFaviconPalette(domain));
    if (!domain) return;
    const controller = new AbortController();
    extractFaviconPalette(domain, controller.signal).then((next) => {
      if (!controller.signal.aborted) {
        setPalette(next);
      }
    });
    return () => controller.abort();
  }, [domain]);

  useEffect(() => {
    scrollContainerRef.current?.scrollTo({ top: 0 });
    const controller = new AbortController();
    setIsLoading(true);
    setContent(null);

    getOrFetchArticleContent(article, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) {
          setContent(data);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setIsLoading(false);
        }
      });

    return () => controller.abort();
  }, [article.id]);

  const rawSanitizedHtml = useMemo(() => {
    return content?.contentHtml || '';
  }, [content]);

  const primaryImage = useMemo(() => {
    return extractPrimaryArticleImage(article, rawSanitizedHtml, feed?.imageUrl);
  }, [article, rawSanitizedHtml, feed?.imageUrl]);

  const sanitizedHtml = useMemo(() => {
    return stripCoverImageFromHtml(rawSanitizedHtml, [primaryImage, article.imageUrl]);
  }, [rawSanitizedHtml, primaryImage, article.imageUrl]);

  const readTime = useMemo(() => {
    const wordsText = content?.textContent || article.contentSnippet || article.title;
    const words = wordsText.trim().split(/\s+/).length;
    return Math.max(1, Math.ceil(words / 200));
  }, [content?.textContent, article.contentSnippet, article.title]);

  const formattedDate = useMemo(() => {
    try {
      return new Intl.DateTimeFormat('it-IT', {
        day: 'numeric',
        month: 'short',
        year: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
      }).format(new Date(article.pubDate));
    } catch {
      return '';
    }
  }, [article.pubDate]);

  const handleContentClick = (e: React.MouseEvent<HTMLDivElement>) => {
    const target = e.target as HTMLElement | null;
    if (!target) return;

    const img = target.closest('img');
    if (img) {
      const src = img.getAttribute('src');
      if (src) {
        e.preventDefault();
        e.stopPropagation();
        onImageClick(src);
        return;
      }
    }

    const anchor = target.closest('a');
    if (anchor) {
      const href = anchor.getAttribute('href');
      if (href) {
        e.preventDefault();
        e.stopPropagation();
        onOpenWebUrl(href);
      }
    }
  };

  const handleShare = async () => {
    const shareData = {
      title: article.title,
      text: article.title,
      url: article.link,
    };
    try {
      if (navigator.share) {
        await navigator.share(shareData);
      } else {
        await navigator.clipboard.writeText(`${article.title}\n${article.link}`);
        setCopiedNotice(true);
        setTimeout(() => setCopiedNotice(false), 2000);
      }
    } catch {
      // cancelled share
    }
  };

  const cssVars = {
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
  } as React.CSSProperties;

  return (
    <motion.div
      initial={{ opacity: 0, y: 18 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 18 }}
      transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
      style={{
        ...cssVars,
        backgroundColor: palette.surface,
      }}
      className="absolute inset-0 z-40 backdrop-blur-2xl flex flex-col overflow-hidden transition-colors duration-500"
    >
      {/* Material 3 Expressive ambient favicon-derived glow */}
      <div
        className="pointer-events-none absolute inset-x-0 top-0 h-[420px] z-0 transition-all duration-700"
        style={{
          background: `radial-gradient(ellipse 85% 70% at 18% 0%, ${palette.glowPrimary}, transparent 68%), radial-gradient(ellipse 75% 60% at 88% 12%, ${palette.glowSecondary}, transparent 72%)`,
        }}
      />

      {/* Sticky Reader Top Bar */}
      <div
        style={{
          backgroundColor: palette.surfaceTopBar,
          borderColor: palette.outline,
        }}
        className="relative px-4 py-3 flex items-center justify-between backdrop-blur-xl border-b z-20 transform-gpu transition-colors duration-500"
      >
        <button
          type="button"
          onClick={onClose}
          style={{
            backgroundColor: palette.primaryContainer,
            borderColor: palette.outline,
            color: palette.onPrimaryContainer,
          }}
          className="w-10 h-10 rounded-full border flex items-center justify-center hover:brightness-110 transition-all shadow-lg cursor-pointer"
          aria-label="Chiudi articolo"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>

        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={!hasPrev}
            onClick={onPrev}
            style={{
              backgroundColor: palette.surfaceElevated,
              borderColor: palette.outline,
              color: palette.onPrimaryContainer,
            }}
            className="w-10 h-10 rounded-full border flex items-center justify-center hover:brightness-110 disabled:opacity-30 transition-all shadow-lg cursor-pointer disabled:cursor-default"
            aria-label="Articolo precedente"
          >
            <ChevronUp className="w-5 h-5" />
          </button>
          <button
            type="button"
            disabled={!hasNext}
            onClick={onNext}
            style={{
              backgroundColor: palette.surfaceElevated,
              borderColor: palette.outline,
              color: palette.onPrimaryContainer,
            }}
            className="w-10 h-10 rounded-full border flex items-center justify-center hover:brightness-110 disabled:opacity-30 transition-all shadow-lg cursor-pointer disabled:cursor-default"
            aria-label="Articolo successivo"
          >
            <ChevronDown className="w-5 h-5" />
          </button>
        </div>
      </div>

      {/* Scrollable Reader Body */}
      <div
        ref={scrollContainerRef}
        className="relative z-10 flex-1 overflow-y-auto pb-20"
      >
        {primaryImage && (
          <div
            onClick={() => onImageClick(primaryImage)}
            style={{ borderColor: palette.outline }}
            className="relative w-full aspect-[16/10] max-h-[380px] overflow-hidden rounded-b-[28px] mb-6 bg-black/50 border-b shadow-lg cursor-pointer transform-gpu transition-colors duration-500"
          >
            <img
              src={primaryImage}
              alt=""
              referrerPolicy="no-referrer"
              className="w-full h-full object-cover block"
            />
          </div>
        )}

        <div className="px-5">
          <header className="flex flex-col items-center text-center mb-6 pt-2">
            <div className="flex items-center flex-wrap justify-center gap-3 mb-3.5">
              <div
                style={{
                  backgroundColor: palette.primaryContainer,
                  borderColor: palette.outlineStrong,
                }}
                className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full border shadow-sm transition-colors duration-500"
              >
                {domain && (
                  <img
                    src={`https://www.google.com/s2/favicons?domain=${domain}&sz=32`}
                    alt=""
                    className="w-4 h-4 rounded-full"
                    referrerPolicy="no-referrer"
                  />
                )}
                <span
                  style={{ color: palette.onPrimaryContainer }}
                  className="text-[11px] font-bold uppercase tracking-widest transition-colors duration-500"
                >
                  {feed?.title || 'Feed'}
                </span>
              </div>
              {formattedDate && (
                <span className="text-[11px] font-medium uppercase tracking-wider text-gray-400">
                  {formattedDate}
                </span>
              )}
            </div>

            <button
              type="button"
              onClick={() => onOpenWebUrl(getSafeUrl(article.link))}
              className="text-2xl font-black text-white tracking-tight leading-tight hover:text-[var(--m3-primary)] transition-colors cursor-pointer mb-2.5"
            >
              {article.title}
            </button>

            <p
              style={{ color: palette.secondary }}
              className="text-[10px] font-black uppercase tracking-[0.2em] transition-colors duration-500"
            >
              {readTime} MIN READ
            </p>

            <div className="flex items-center justify-center gap-6 mt-4">
              <button
                type="button"
                onClick={handleShare}
                style={{
                  backgroundColor: palette.surfaceElevated,
                  borderColor: palette.outline,
                  color: palette.onPrimaryContainer,
                }}
                className="h-10 px-4 rounded-full border flex items-center gap-2 hover:brightness-110 transition-all cursor-pointer text-xs font-semibold"
                aria-label="Condividi articolo"
              >
                {copiedNotice ? (
                  <>
                    <Check className="w-4 h-4 text-emerald-400" />
                    <span className="text-emerald-400">Copiato</span>
                  </>
                ) : (
                  <>
                    <Share2 className="w-4 h-4" />
                    <span>Condividi</span>
                  </>
                )}
              </button>

              <button
                type="button"
                onClick={() => onToggleFavorite(article.id)}
                style={{
                  backgroundColor: article.isFavorite ? 'rgba(234, 179, 8, 0.16)' : palette.surfaceElevated,
                  borderColor: article.isFavorite ? 'rgba(234, 179, 8, 0.45)' : palette.outline,
                  color: article.isFavorite ? '#facc15' : palette.onPrimaryContainer,
                }}
                className="h-10 px-4 rounded-full border flex items-center gap-2 hover:brightness-110 transition-all cursor-pointer text-xs font-semibold"
                aria-label={article.isFavorite ? 'Rimuovi dai preferiti' : 'Aggiungi ai preferiti'}
              >
                <Star className={`w-4 h-4 ${article.isFavorite ? 'fill-current' : ''}`} />
                <span>{article.isFavorite ? 'Salvato' : 'Salva'}</span>
              </button>
            </div>
          </header>

          <div
            className="h-px w-full mb-5 transition-colors duration-500"
            style={{
              background: `linear-gradient(90deg, transparent, ${palette.outlineStrong}, transparent)`,
            }}
          />

          {isLoading && (
            <div className="h-[3px] w-full bg-white/8 overflow-hidden rounded-full mb-5">
              <motion.div
                className="h-full rounded-full"
                style={{
                  background: `linear-gradient(90deg, ${palette.primary}, ${palette.secondary})`,
                }}
                animate={{ x: ['-100%', '100%'], width: ['25%', '55%', '25%'] }}
                transition={{ duration: 1.4, repeat: Infinity, ease: 'easeInOut' }}
              />
            </div>
          )}

          <AnimatePresence mode="wait">
            {sanitizedHtml ? (
              <motion.div
                key={`body-${article.id}`}
                initial={{ opacity: 0, y: 10 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0 }}
                transition={{ duration: 0.3 }}
                onClick={handleContentClick}
                className="text-[16px] leading-[1.75] text-gray-100 max-w-none break-words
                  [&_p]:mb-5 [&_h1]:text-2xl [&_h1]:font-black [&_h1]:text-white [&_h1]:mt-8 [&_h1]:mb-3
                  [&_h2]:text-xl [&_h2]:font-black [&_h2]:text-white [&_h2]:mt-7 [&_h2]:mb-3
                  [&_h3]:text-lg [&_h3]:font-bold [&_h3]:text-white [&_h3]:mt-6 [&_h3]:mb-2
                  [&_a]:text-[var(--m3-link)] [&_a]:underline [&_a]:underline-offset-4
                  [&_blockquote]:border-l-4 [&_blockquote]:border-[var(--m3-primary)] [&_blockquote]:bg-[var(--m3-container)]
                  [&_blockquote]:py-4 [&_blockquote]:px-5 [&_blockquote]:rounded-r-2xl [&_blockquote]:my-6
                  [&_blockquote]:italic [&_blockquote]:text-[var(--m3-on-container)]
                  [&_img]:rounded-2xl [&_img]:max-w-full [&_img]:max-h-[440px] [&_img]:mx-auto [&_img]:my-5 [&_img]:object-contain [&_img]:cursor-zoom-in
                  [&_video]:w-full [&_video]:rounded-2xl [&_video]:my-5 [&_video]:bg-black [&_video]:border [&_video]:border-[var(--m3-outline)] [&_video]:shadow-lg
                  [&_audio]:w-full [&_audio]:my-5 [&_audio]:rounded-2xl
                  [&_iframe]:w-full [&_iframe]:rounded-2xl [&_iframe]:my-5 [&_iframe]:border [&_iframe]:border-[var(--m3-outline)] [&_iframe]:bg-black/60 [&_iframe]:shadow-lg
                  [&_iframe[data-embed-kind='video']]:aspect-video [&_iframe[data-embed-kind='audio']]:h-[152px]
                  [&_ul]:list-disc [&_ul]:pl-5 [&_ul]:space-y-2 [&_ul]:mb-5
                  [&_ol]:list-decimal [&_ol]:pl-5 [&_ol]:space-y-2 [&_ol]:mb-5
                  [&_pre]:overflow-x-auto [&_pre]:rounded-2xl [&_pre]:bg-white/5 [&_pre]:border [&_pre]:border-[var(--m3-outline)] [&_pre]:p-4 [&_pre]:text-xs [&_pre]:mb-5
                  [&_code]:text-[var(--m3-primary)] [&_code]:font-mono"
                dangerouslySetInnerHTML={{ __html: sanitizedHtml }}
              />
            ) : isLoading ? (
              <div key="skeleton" className="space-y-4 mt-4 animate-pulse">
                <div className="h-4 bg-white/8 rounded w-3/4" />
                <div className="h-4 bg-white/8 rounded w-full" />
                <div className="h-4 bg-white/8 rounded w-5/6" />
                <div className="h-4 bg-white/8 rounded w-full" />
                <div className="h-40 bg-white/8 rounded-2xl w-full mt-6" />
              </div>
            ) : (
              <div key="fallback" className="text-center py-8">
                <FileText className="w-12 h-12 mx-auto mb-3 opacity-60" style={{ color: palette.primary }} />
                <p className="text-sm text-gray-300 mb-4">
                  Non è stato possibile caricare il contenuto completo dell&apos;articolo.
                </p>
                <button
                  type="button"
                  onClick={() => onOpenWebUrl(getSafeUrl(article.link))}
                  style={{
                    backgroundColor: palette.primaryContainer,
                    borderColor: palette.outlineStrong,
                    color: palette.onPrimaryContainer,
                  }}
                  className="px-5 py-2.5 rounded-full border hover:brightness-110 text-xs font-semibold cursor-pointer transition-all"
                >
                  Leggi l&apos;articolo originale
                </button>
              </div>
            )}
          </AnimatePresence>
        </div>
      </div>
    </motion.div>
  );
};
