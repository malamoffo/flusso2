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

  const domain = useMemo(() => {
    try {
      return new URL(article.link).hostname;
    } catch {
      return '';
    }
  }, [article.link]);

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

  return (
    <motion.div
      initial={{ opacity: 0, y: 18 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 18 }}
      transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
      className="absolute inset-0 z-40 bg-[#0e182e]/95 backdrop-blur-2xl flex flex-col overflow-hidden"
    >
      {/* Sticky Reader Top Bar */}
      <div className="px-4 py-3 flex items-center justify-between bg-[#101c36]/95 backdrop-blur-xl border-b border-blue-400/20 z-20 transform-gpu">
        <button
          type="button"
          onClick={onClose}
          className="w-10 h-10 rounded-full bg-black/45 border border-white/20 flex items-center justify-center text-gray-200 hover:bg-black/70 transition-colors shadow-lg cursor-pointer"
          aria-label="Chiudi articolo"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>

        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={!hasPrev}
            onClick={onPrev}
            className="w-10 h-10 rounded-full bg-black/45 border border-white/20 flex items-center justify-center text-gray-200 hover:bg-black/70 disabled:opacity-30 transition-all shadow-lg cursor-pointer disabled:cursor-default"
            aria-label="Articolo precedente"
          >
            <ChevronUp className="w-5 h-5" />
          </button>
          <button
            type="button"
            disabled={!hasNext}
            onClick={onNext}
            className="w-10 h-10 rounded-full bg-black/45 border border-white/20 flex items-center justify-center text-gray-200 hover:bg-black/70 disabled:opacity-30 transition-all shadow-lg cursor-pointer disabled:cursor-default"
            aria-label="Articolo successivo"
          >
            <ChevronDown className="w-5 h-5" />
          </button>
        </div>
      </div>

      {/* Scrollable Reader Body */}
      <div
        ref={scrollContainerRef}
        className="flex-1 overflow-y-auto pb-20"
      >
        {primaryImage && (
          <div
            onClick={() => onImageClick(primaryImage)}
            className="relative w-full aspect-[16/10] max-h-[380px] overflow-hidden rounded-2xl mb-6 bg-black/50 border border-white/10 shadow-lg cursor-pointer transform-gpu"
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
          <header className="flex flex-col items-center text-center mb-6">
            <div className="flex items-center flex-wrap justify-center gap-3 mb-3.5">
              <div className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full bg-white/8 border border-white/15">
                {domain && (
                  <img
                    src={`https://www.google.com/s2/favicons?domain=${domain}&sz=32`}
                    alt=""
                    className="w-4 h-4 rounded-full"
                    referrerPolicy="no-referrer"
                  />
                )}
                <span className="text-[11px] font-bold uppercase tracking-widest text-indigo-300">
                  {feed?.title || 'Feed'}
                </span>
              </div>
              {formattedDate && (
                <span className="text-[11px] font-medium uppercase tracking-wider text-gray-500">
                  {formattedDate}
                </span>
              )}
            </div>

            <button
              type="button"
              onClick={() => onOpenWebUrl(getSafeUrl(article.link))}
              className="text-2xl font-black text-white tracking-tight leading-tight hover:text-indigo-300 transition-colors cursor-pointer mb-2.5"
            >
              {article.title}
            </button>

            <p className="text-[10px] font-black uppercase tracking-[0.2em] text-gray-500">
              {readTime} MIN READ
            </p>

            <div className="flex items-center justify-center gap-8 mt-4 text-gray-400">
              <button
                type="button"
                onClick={handleShare}
                className="flex items-center gap-1.5 hover:text-white transition-colors cursor-pointer"
                aria-label="Condividi articolo"
              >
                {copiedNotice ? (
                  <>
                    <Check className="w-5 h-5 text-emerald-400" />
                    <span className="text-xs text-emerald-400 font-semibold">Copiato</span>
                  </>
                ) : (
                  <Share2 className="w-5 h-5" />
                )}
              </button>

              <button
                type="button"
                onClick={() => onToggleFavorite(article.id)}
                className="hover:text-white transition-colors cursor-pointer"
                aria-label={article.isFavorite ? 'Rimuovi dai preferiti' : 'Aggiungi ai preferiti'}
              >
                <Star
                  className={`w-5 h-5 ${
                    article.isFavorite ? 'fill-current text-yellow-500' : 'text-gray-400'
                  }`}
                />
              </button>
            </div>
          </header>

          <div className="h-px bg-gradient-to-r from-transparent via-white/10 to-transparent w-full mb-5" />

          {isLoading && (
            <div className="h-[3px] w-full bg-white/5 overflow-hidden rounded-full mb-5">
              <motion.div
                className="h-full bg-indigo-500 rounded-full"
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
                className="text-[16px] leading-[1.75] text-gray-200 max-w-none break-words
                  [&_p]:mb-5 [&_h1]:text-2xl [&_h1]:font-black [&_h1]:text-white [&_h1]:mt-8 [&_h1]:mb-3
                  [&_h2]:text-xl [&_h2]:font-black [&_h2]:text-white [&_h2]:mt-7 [&_h2]:mb-3
                  [&_h3]:text-lg [&_h3]:font-bold [&_h3]:text-white [&_h3]:mt-6 [&_h3]:mb-2
                  [&_a]:text-blue-400 [&_a]:underline [&_a]:underline-offset-4
                  [&_blockquote]:border-l-4 [&_blockquote]:border-indigo-500 [&_blockquote]:bg-white/[0.04]
                  [&_blockquote]:py-4 [&_blockquote]:px-5 [&_blockquote]:rounded-r-2xl [&_blockquote]:my-6
                  [&_blockquote]:italic [&_blockquote]:text-gray-100
                  [&_img]:rounded-2xl [&_img]:max-w-full [&_img]:max-h-[440px] [&_img]:mx-auto [&_img]:my-5 [&_img]:object-contain [&_img]:cursor-zoom-in
                  [&_ul]:list-disc [&_ul]:pl-5 [&_ul]:space-y-2 [&_ul]:mb-5
                  [&_ol]:list-decimal [&_ol]:pl-5 [&_ol]:space-y-2 [&_ol]:mb-5
                  [&_pre]:overflow-x-auto [&_pre]:rounded-2xl [&_pre]:bg-white/5 [&_pre]:border [&_pre]:border-white/10 [&_pre]:p-4 [&_pre]:text-xs [&_pre]:mb-5
                  [&_code]:text-indigo-300 [&_code]:font-mono"
                dangerouslySetInnerHTML={{ __html: sanitizedHtml }}
              />
            ) : isLoading ? (
              <div key="skeleton" className="space-y-4 mt-4 animate-pulse">
                <div className="h-4 bg-white/5 rounded w-3/4" />
                <div className="h-4 bg-white/5 rounded w-full" />
                <div className="h-4 bg-white/5 rounded w-5/6" />
                <div className="h-4 bg-white/5 rounded w-full" />
                <div className="h-40 bg-white/5 rounded-2xl w-full mt-6" />
              </div>
            ) : (
              <div key="fallback" className="text-center py-8">
                <FileText className="w-12 h-12 text-gray-600 mx-auto mb-3" />
                <p className="text-sm text-gray-400 mb-4">
                  Non è stato possibile caricare il contenuto completo dell&apos;articolo.
                </p>
                <button
                  type="button"
                  onClick={() => onOpenWebUrl(getSafeUrl(article.link))}
                  className="px-4 py-2 rounded-xl bg-indigo-900/40 text-indigo-300 hover:bg-indigo-900/60 text-xs font-semibold cursor-pointer"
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
