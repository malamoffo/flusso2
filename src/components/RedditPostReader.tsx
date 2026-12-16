import React, { useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { ArrowLeft, ChevronDown, ChevronUp, MessageSquare } from 'lucide-react';
import { fetchRedditComments } from '../services/redditEngine';
import { getSafeUrl } from '../services/rssEngine';
import { RedditComment, RedditPost } from '../types';
import { sanitizeArticleHtml } from '../utils/articleExtractor';

interface RedditPostReaderProps {
  post: RedditPost;
  onClose: () => void;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
  onUpdateStats: (postId: string, score: number, numComments: number) => void;
  onPrev?: () => void;
  onNext?: () => void;
  hasPrev?: boolean;
  hasNext?: boolean;
}

function formatDateTime(ts: number): string {
  try {
    return new Intl.DateTimeFormat('it-IT', {
      hour: '2-digit',
      minute: '2-digit',
      day: '2-digit',
      month: '2-digit',
      year: '2-digit',
    }).format(new Date(ts));
  } catch {
    return '';
  }
}

function countAllComments(list: RedditComment[]): number {
  return list.reduce((acc, c) => acc + 1 + (c.replies ? countAllComments(c.replies) : 0), 0);
}

const CommentNode: React.FC<{
  comment: RedditComment;
  depth?: number;
  parentAuthor?: string;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
}> = ({ comment, depth = 0, parentAuthor, onImageClick, onOpenWebUrl }) => {
  const [isCollapsed, setIsCollapsed] = useState(false);

  const handleBodyClick = (e: React.MouseEvent<HTMLDivElement>) => {
    const target = e.target as HTMLElement | null;
    const anchor = target?.closest('a');
    if (anchor) {
      const href = anchor.getAttribute('href');
      if (href) {
        e.preventDefault();
        e.stopPropagation();
        onOpenWebUrl(href);
      }
    }
  };

  return (
    <div className="text-sm">
      <div
        className={`py-2.5 pl-3 pr-2.5 rounded-r-xl bg-white/[0.025] border transition-colors ${
          depth === 0 ? 'border-purple-500/35' : 'border-purple-500/20'
        }`}
      >
        <div
          className="flex items-center flex-wrap gap-1.5 mb-1.5 cursor-pointer select-none"
          onClick={() => setIsCollapsed((c) => !c)}
        >
          <span className="font-semibold text-purple-300 text-xs">u/{comment.author}</span>
          {parentAuthor && depth >= 3 && (
            <>
              <span className="text-[10px] text-purple-300/70">(→ u/{parentAuthor})</span>
              <span className="text-[9px] px-1.5 py-0.5 rounded-full bg-purple-500/15 text-purple-300 border border-purple-500/30">
                Livello {depth + 1}
              </span>
            </>
          )}
          <span className="text-gray-500 text-[10px] whitespace-nowrap">
            • {formatDateTime(comment.createdUtc)}
          </span>
          <span className="text-gray-500 text-[10px] whitespace-nowrap">• ↑ {comment.score}</span>
          <span className="text-gray-500 text-[10px] ml-auto font-mono">
            {isCollapsed ? '[+]' : '[-]'}
          </span>
        </div>

        {!isCollapsed && (
          <>
            <div
              onClick={handleBodyClick}
              className="text-gray-300 pl-1 break-words text-sm leading-relaxed [&_p]:mb-2 [&_a]:text-purple-400 [&_a]:underline [&_pre]:overflow-x-auto [&_pre]:bg-white/5 [&_pre]:p-2 [&_pre]:rounded-lg [&_code]:text-purple-300"
              dangerouslySetInnerHTML={{ __html: comment.bodyHtml }}
            />
            {comment.mediaUrls && comment.mediaUrls.length > 0 && (
              <div className="mt-2 pl-1 space-y-2">
                {comment.mediaUrls.map((url, idx) => (
                  <button
                    key={`${url}-${idx}`}
                    type="button"
                    onClick={() => onImageClick(url)}
                    className="block w-full overflow-hidden rounded-xl border border-white/15 bg-black/30 cursor-pointer"
                  >
                    <img
                      src={getSafeUrl(url)}
                      alt="Comment attachment"
                      referrerPolicy="no-referrer"
                      className="w-full h-auto object-contain max-h-[280px]"
                    />
                  </button>
                ))}
              </div>
            )}
          </>
        )}
      </div>

      {/* Cap visual nesting indentation at level 3 (depth < 3) */}
      {!isCollapsed && comment.replies && comment.replies.length > 0 && (
        <div
          className={`mt-2.5 space-y-2.5 ${
            depth < 3 ? 'pl-3.5 border-l-2 border-purple-500/35 ml-1.5' : 'pl-0 ml-0 border-l-0'
          }`}
        >
          {comment.replies.map((reply, idx) => (
            <CommentNode
              key={`${reply.id}-${idx}`}
              comment={reply}
              depth={depth + 1}
              parentAuthor={comment.author}
              onImageClick={onImageClick}
              onOpenWebUrl={onOpenWebUrl}
            />
          ))}
        </div>
      )}
    </div>
  );
};

export const RedditPostReader: React.FC<RedditPostReaderProps> = ({
  post,
  onClose,
  onImageClick,
  onOpenWebUrl,
  onUpdateStats,
  onPrev,
  onNext,
  hasPrev = false,
  hasNext = false,
}) => {
  const [comments, setComments] = useState<RedditComment[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const scrollContainerRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    scrollContainerRef.current?.scrollTo({ top: 0 });
  }, [post.id]);

  useEffect(() => {
    const controller = new AbortController();
    setIsLoading(true);
    setError(null);

    fetchRedditComments(post, reloadKey > 0, controller.signal)
      .then((res) => {
        if (controller.signal.aborted) return;
        setComments(res.comments);
        const total = countAllComments(res.comments);
        const nextScore = Math.max(post.score, res.score ?? 1);
        const nextComments = Math.max(post.numComments, res.numComments ?? 0, total);
        if (nextScore !== post.score || nextComments !== post.numComments) {
          onUpdateStats(post.id, nextScore, nextComments);
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setError('Errore di connessione a Reddit. Riprova più tardi.');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setIsLoading(false);
      });

    return () => controller.abort();
  }, [post.id, post.permalink, reloadKey]);

  const sanitizedSelftext = useMemo(() => {
    if (!post.selftextHtml) return '';
    return sanitizeArticleHtml(post.selftextHtml, `https://www.reddit.com${post.permalink}`);
  }, [post.selftextHtml, post.permalink]);

  const totalComments = useMemo(() => countAllComments(comments), [comments]);
  const safeImage = getSafeUrl(post.imageUrl);

  return (
    <motion.div
      initial={{ opacity: 0, y: 20 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 20 }}
      transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
      className="absolute inset-0 z-40 bg-[#110b18]/95 backdrop-blur-3xl flex flex-col overflow-hidden text-gray-100"
    >
      <header className="px-4 py-3.5 flex items-center justify-between bg-gradient-to-b from-[#110b18] via-[#110b18]/80 to-transparent border-b border-white/10 z-20">
        <button
          type="button"
          onClick={onClose}
          className="w-10 h-10 rounded-full bg-black/45 border border-white/20 flex items-center justify-center text-white hover:bg-white/15 transition-colors shadow-lg cursor-pointer"
          aria-label="Chiudi post"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>

        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={!hasPrev}
            onClick={onPrev}
            className="w-10 h-10 rounded-full bg-black/45 border border-white/20 flex items-center justify-center text-white hover:bg-white/15 disabled:opacity-30 transition-all shadow-lg cursor-pointer disabled:cursor-default"
            aria-label="Post precedente"
          >
            <ChevronUp className="w-5 h-5" />
          </button>
          <button
            type="button"
            disabled={!hasNext}
            onClick={onNext}
            className="w-10 h-10 rounded-full bg-black/45 border border-white/20 flex items-center justify-center text-white hover:bg-white/15 disabled:opacity-30 transition-all shadow-lg cursor-pointer disabled:cursor-default"
            aria-label="Post successivo"
          >
            <ChevronDown className="w-5 h-5" />
          </button>
        </div>
      </header>

      <div ref={scrollContainerRef} className="flex-1 overflow-y-auto px-4 pt-3 pb-24 space-y-6">
        <div>
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1 mb-2.5">
            <span className="text-sm font-bold text-purple-400">r/{post.subredditName}</span>
            <span className="text-xs text-gray-500">• u/{post.author}</span>
            <span className="text-xs text-gray-500">• {formatDateTime(post.createdUtc)}</span>
          </div>

          <button
            type="button"
            onClick={() => onOpenWebUrl(getSafeUrl(post.url))}
            className="text-left text-xl font-bold text-white leading-snug tracking-tight hover:text-purple-300 transition-colors cursor-pointer mb-4"
          >
            {post.title}
          </button>

          {safeImage && (
            <button
              type="button"
              onClick={() => onImageClick(safeImage)}
              className="w-full mb-4 overflow-hidden rounded-2xl border border-purple-400/20 bg-black/30 flex items-center justify-center shadow-2xl cursor-pointer"
            >
              <img
                src={safeImage}
                alt=""
                referrerPolicy="no-referrer"
                className="w-full h-auto object-contain max-h-[420px]"
              />
            </button>
          )}

          {sanitizedSelftext && (
            <div
              onClick={(e) => {
                const a = (e.target as HTMLElement | null)?.closest('a');
                const href = a?.getAttribute('href');
                if (href) {
                  e.preventDefault();
                  onOpenWebUrl(href);
                }
              }}
              className="text-gray-300 text-base leading-relaxed space-y-3 mb-4 bg-white/[0.03] p-4 rounded-2xl border border-white/10 [&_a]:text-purple-400 [&_a]:underline [&_p]:mb-3"
              dangerouslySetInnerHTML={{ __html: sanitizedSelftext }}
            />
          )}

          <div className="flex items-center gap-6 py-3 px-4 rounded-2xl bg-white/[0.04] border border-white/10 text-sm font-medium text-gray-300">
            <span className="flex items-center gap-1.5 font-semibold text-white">
              <span className="text-purple-400 text-base">↑</span> {post.score}
            </span>
            <span className="flex items-center gap-1.5">
              <MessageSquare className="w-4 h-4 text-purple-400" />{' '}
              {Math.max(post.numComments || 0, totalComments)} Comments
            </span>
          </div>
        </div>

        <AnimatePresence mode="wait">
          {isLoading ? (
            <motion.div
              key="loading"
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              exit={{ opacity: 0 }}
              className="flex justify-center py-8"
            >
              <div className="w-6 h-6 border-2 border-purple-500 border-t-transparent rounded-full animate-spin" />
            </motion.div>
          ) : error ? (
            <motion.div
              key="error"
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              className="text-center py-8 px-4"
            >
              <p className="text-red-400 mb-2 font-medium text-sm">{error}</p>
              <button
                type="button"
                onClick={() => setReloadKey((k) => k + 1)}
                className="text-xs text-purple-400 underline cursor-pointer"
              >
                Riprova
              </button>
            </motion.div>
          ) : comments.length > 0 ? (
            <motion.div
              key="comments"
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              className="space-y-3"
            >
              {comments.map((comment, idx) => (
                <CommentNode
                  key={`${comment.id}-${idx}`}
                  comment={comment}
                  onImageClick={onImageClick}
                  onOpenWebUrl={onOpenWebUrl}
                />
              ))}
            </motion.div>
          ) : (
            <p key="empty" className="text-center text-gray-500 py-8 text-sm">No comments yet.</p>
          )}
        </AnimatePresence>
      </div>
    </motion.div>
  );
};
