import React, { useEffect, useMemo, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Check,
  ChevronUp,
  ExternalLink,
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
import { ExpressivePalette } from '../utils/faviconColor';

interface InlineArticleBodyProps {
  article: Article;
  feed?: Feed;
  palette: ExpressivePalette;
  hasCardHeroImage: boolean;
  onToggleFavorite: (id: string) => void;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
  onCollapse: () => void;
}

export const InlineArticleBody: React.FC<InlineArticleBodyProps> = ({
  article,
  feed,
  palette,
  hasCardHeroImage,
  onToggleFavorite,
  onImageClick,
  onOpenWebUrl,
  onCollapse,
}) => {
  const [content, setContent] = useState<ArticleContentData | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [copiedNotice, setCopiedNotice] = useState(false);

  useEffect(() => {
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

  const rawSanitizedHtml = useMemo(() => content?.contentHtml || '', [content]);

  const primaryImage = useMemo(() => {
    if (hasCardHeroImage) return article.imageUrl || '';
    return extractPrimaryArticleImage(article, rawSanitizedHtml, feed?.imageUrl);
  }, [hasCardHeroImage, article, rawSanitizedHtml, feed?.imageUrl]);

  const sanitizedHtml = useMemo(() => {
    return stripCoverImageFromHtml(rawSanitizedHtml, [primaryImage, article.imageUrl]);
  }, [rawSanitizedHtml, primaryImage, article.imageUrl]);

  const readTime = useMemo(() => {
    const wordsText = content?.textContent || article.contentSnippet || article.title;
    const words = wordsText.trim().split(/\s+/).filter(Boolean).length;
    return Math.max(1, Math.ceil(words / 200));
  }, [content?.textContent, article.contentSnippet, article.title]);

  const handleContentClick = (e: React.MouseEvent<HTMLDivElement>) => {
    e.stopPropagation();
    const target = e.target as HTMLElement | null;
    if (!target) return;

    const img = target.closest('img');
    if (img) {
      const src = img.getAttribute('src');
      if (src) {
        e.preventDefault();
        onImageClick(src);
        return;
      }
    }

    const anchor = target.closest('a');
    if (anchor) {
      const href = anchor.getAttribute('href');
      if (href) {
        e.preventDefault();
        onOpenWebUrl(href);
      }
    }
  };

  const handleShare = async (e: React.MouseEvent<HTMLButtonElement>) => {
    e.stopPropagation();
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
    <div
      className="flex flex-col select-text cursor-auto"
      onClick={(e) => e.stopPropagation()}
    >
      {/* Expressive metadata + actions bar */}
      <div className="flex flex-wrap items-center justify-between gap-2 pt-1 pb-3">
        <span
          style={{ color: palette.secondary }}
          className="text-[10px] font-black uppercase tracking-[0.2em] transition-colors duration-500"
        >
          {readTime} MIN READ
        </span>

        <div className="flex items-center gap-1.5">
          <button
            type="button"
            onClick={handleShare}
            style={{
              backgroundColor: palette.surfaceElevated,
              borderColor: palette.outline,
              color: palette.onPrimaryContainer,
            }}
            className="h-8 px-3 rounded-full border flex items-center gap-1.5 hover:brightness-110 transition-[filter,transform] cursor-pointer text-[11px] font-semibold"
            aria-label="Condividi articolo"
          >
            {copiedNotice ? (
              <>
                <Check className="w-3.5 h-3.5 text-emerald-400" />
                <span className="text-emerald-400">Copiato</span>
              </>
            ) : (
              <>
                <Share2 className="w-3.5 h-3.5" />
                <span>Condividi</span>
              </>
            )}
          </button>

          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onToggleFavorite(article.id);
            }}
            style={{
              backgroundColor: article.isFavorite ? 'rgba(234, 179, 8, 0.16)' : palette.surfaceElevated,
              borderColor: article.isFavorite ? 'rgba(234, 179, 8, 0.45)' : palette.outline,
              color: article.isFavorite ? '#facc15' : palette.onPrimaryContainer,
            }}
            className="h-8 px-3 rounded-full border flex items-center gap-1.5 hover:brightness-110 transition-[filter,transform] cursor-pointer text-[11px] font-semibold"
            aria-label={article.isFavorite ? 'Rimuovi dai preferiti' : 'Aggiungi ai preferiti'}
          >
            <Star className={`w-3.5 h-3.5 ${article.isFavorite ? 'fill-current' : ''}`} />
            <span>{article.isFavorite ? 'Salvato' : 'Salva'}</span>
          </button>

          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onOpenWebUrl(getSafeUrl(article.link));
            }}
            style={{
              backgroundColor: palette.surfaceElevated,
              borderColor: palette.outline,
              color: palette.onPrimaryContainer,
            }}
            className="w-8 h-8 rounded-full border flex items-center justify-center hover:brightness-110 transition-[filter,transform] cursor-pointer"
            aria-label="Apri articolo originale"
            title="Apri articolo originale"
          >
            <ExternalLink className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>

      {/* Extracted hero image only if the collapsed card didn't already show one */}
      {!hasCardHeroImage && primaryImage && (
        <div
          onClick={(e) => {
            e.stopPropagation();
            onImageClick(primaryImage);
          }}
          style={{ borderColor: palette.outline }}
          className="relative w-full overflow-hidden rounded-2xl mb-4 bg-black/40 border shadow-md cursor-zoom-in"
        >
          <img
            src={primaryImage}
            alt=""
            referrerPolicy="no-referrer"
            className="w-full h-auto max-h-[380px] object-cover block"
          />
        </div>
      )}

      {/* Expressive divider */}
      <div
        className="h-px w-full mb-4 transition-colors duration-500"
        style={{
          background: `linear-gradient(90deg, transparent, ${palette.outlineStrong}, transparent)`,
        }}
      />

      {isLoading && (
        <div className="h-[3px] w-full bg-white/8 overflow-hidden rounded-full mb-4">
          <motion.div
            className="h-full w-1/2 rounded-full origin-left transform-gpu will-change-transform"
            style={{
              background: `linear-gradient(90deg, ${palette.primary}, ${palette.secondary})`,
            }}
            animate={{ x: ['-100%', '220%'], scaleX: [0.65, 1.2, 0.65] }}
            transition={{ duration: 1.4, repeat: Infinity, ease: 'easeInOut' }}
          />
        </div>
      )}

      <AnimatePresence mode="wait">
        {sanitizedHtml ? (
          <motion.div
            key={`inline-body-${article.id}`}
            initial={{ opacity: 0, y: 8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.25 }}
            onClick={handleContentClick}
            className="text-[15.5px] leading-[1.72] text-gray-100 max-w-none break-words
              [&_p]:mb-4 [&_h1]:text-xl [&_h1]:font-black [&_h1]:text-white [&_h1]:mt-6 [&_h1]:mb-2.5
              [&_h2]:text-lg [&_h2]:font-black [&_h2]:text-white [&_h2]:mt-5 [&_h2]:mb-2.5
              [&_h3]:text-base [&_h3]:font-bold [&_h3]:text-white [&_h3]:mt-5 [&_h3]:mb-2
              [&_a]:text-[var(--m3-link)] [&_a]:underline [&_a]:underline-offset-4
              [&_blockquote]:border-l-4 [&_blockquote]:border-[var(--m3-primary)] [&_blockquote]:bg-[var(--m3-container)]
              [&_blockquote]:py-3 [&_blockquote]:px-4 [&_blockquote]:rounded-r-2xl [&_blockquote]:my-5
              [&_blockquote]:italic [&_blockquote]:text-[var(--m3-on-container)]
              [&_img]:rounded-2xl [&_img]:max-w-full [&_img]:max-h-[420px] [&_img]:mx-auto [&_img]:my-4 [&_img]:object-contain [&_img]:cursor-zoom-in
              [&_video]:w-full [&_video]:rounded-2xl [&_video]:my-4 [&_video]:bg-black [&_video]:border [&_video]:border-[var(--m3-outline)] [&_video]:shadow-lg
              [&_audio]:w-full [&_audio]:my-4 [&_audio]:rounded-2xl
              [&_iframe]:w-full [&_iframe]:rounded-2xl [&_iframe]:my-4 [&_iframe]:border [&_iframe]:border-[var(--m3-outline)] [&_iframe]:bg-black/60 [&_iframe]:shadow-lg
              [&_iframe[data-embed-kind='video']]:aspect-video [&_iframe[data-embed-kind='audio']]:h-[152px]
              [&_ul]:list-disc [&_ul]:pl-5 [&_ul]:space-y-1.5 [&_ul]:mb-4
              [&_ol]:list-decimal [&_ol]:pl-5 [&_ol]:space-y-1.5 [&_ol]:mb-4
              [&_pre]:overflow-x-auto [&_pre]:rounded-2xl [&_pre]:bg-white/5 [&_pre]:border [&_pre]:border-[var(--m3-outline)] [&_pre]:p-3.5 [&_pre]:text-xs [&_pre]:mb-4
              [&_code]:text-[var(--m3-primary)] [&_code]:font-mono"
            dangerouslySetInnerHTML={{ __html: sanitizedHtml }}
          />
        ) : isLoading ? (
          <div key="inline-skeleton" className="space-y-3 mt-1 mb-4 animate-pulse">
            <div className="h-3.5 bg-white/8 rounded w-3/4" />
            <div className="h-3.5 bg-white/8 rounded w-full" />
            <div className="h-3.5 bg-white/8 rounded w-5/6" />
            <div className="h-3.5 bg-white/8 rounded w-full" />
            <div className="h-28 bg-white/8 rounded-2xl w-full mt-4" />
          </div>
        ) : (
          <div key="inline-fallback" className="text-center py-6">
            <FileText className="w-10 h-10 mx-auto mb-2.5 opacity-60" style={{ color: palette.primary }} />
            <p className="text-sm text-gray-300 mb-3.5">
              Non è stato possibile caricare il contenuto completo dell&apos;articolo.
            </p>
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                onOpenWebUrl(getSafeUrl(article.link));
              }}
              style={{
                backgroundColor: palette.primaryContainer,
                borderColor: palette.outlineStrong,
                color: palette.onPrimaryContainer,
              }}
              className="px-4 py-2 rounded-full border hover:brightness-110 text-xs font-semibold cursor-pointer transition-[filter,transform]"
            >
              Leggi l&apos;articolo originale
            </button>
          </div>
        )}
      </AnimatePresence>

      {/* Bottom Expressive divider + collapse button */}
      <div
        className="h-px w-full mt-4 mb-3 transition-colors duration-500"
        style={{
          background: `linear-gradient(90deg, transparent, ${palette.outline}, transparent)`,
        }}
      />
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
        className="w-full py-2.5 px-4 rounded-full border flex items-center justify-center gap-2 hover:brightness-110 transition-[filter,transform] cursor-pointer text-xs font-bold uppercase tracking-wider"
        aria-label="Chiudi articolo"
      >
        <ChevronUp className="w-4 h-4" />
        <span>Chiudi articolo</span>
      </button>
    </div>
  );
};
