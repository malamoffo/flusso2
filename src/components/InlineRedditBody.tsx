import React, { useEffect, useMemo, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { ChevronUp, MessageSquare } from 'lucide-react';
import { cleanRedditSelftextHtml, fetchRedditComments } from '../services/redditEngine';
import { getSafeUrl } from '../services/rssEngine';
import { RedditComment, RedditPost } from '../types';

interface InlineRedditBodyProps {
  post: RedditPost;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
  onUpdateStats: (postId: string, score: number, numComments: number) => void;
  onCollapse: () => void;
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

const InlineCommentNode: React.FC<{
  comment: RedditComment;
  depth?: number;
  parentAuthor?: string;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
}> = ({ comment, depth = 0, parentAuthor, onImageClick, onOpenWebUrl }) => {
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
        className={`py-2.5 pl-3 pr-2.5 rounded-r-xl bg-white/[0.03] border transition-colors ${
          depth === 0 ? 'border-purple-500/35' : 'border-purple-500/20'
        }`}
      >
        <div className="flex items-center flex-wrap gap-1.5 mb-1.5 select-none">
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
        </div>

        <div
          onClick={handleBodyClick}
          className="text-gray-200 pl-1 break-words text-sm leading-relaxed [&_p]:mb-2 [&_a]:text-purple-400 [&_a]:underline [&_pre]:overflow-x-auto [&_pre]:bg-white/5 [&_pre]:p-2 [&_pre]:rounded-lg [&_code]:text-purple-300"
          dangerouslySetInnerHTML={{ __html: comment.bodyHtml }}
        />
        {comment.mediaUrls && comment.mediaUrls.length > 0 && (
          <div className="mt-2 pl-1 space-y-2">
            {comment.mediaUrls.map((url, idx) => (
              <button
                key={`${url}-${idx}`}
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  onImageClick(url);
                }}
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
      </div>

      {/* Cap visual nesting indentation at level 4 (depth < 4) */}
      {comment.replies && comment.replies.length > 0 && (
        <div
          className={`mt-2.5 space-y-2.5 ${
            depth < 4 ? 'pl-3.5 border-l-2 border-purple-500/35 ml-1.5' : 'pl-0 ml-0 border-l-0'
          }`}
        >
          {comment.replies.map((reply, idx) => (
            <InlineCommentNode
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

export const InlineRedditBody: React.FC<InlineRedditBodyProps> = ({
  post,
  onImageClick,
  onOpenWebUrl,
  onUpdateStats,
  onCollapse,
}) => {
  const [comments, setComments] = useState<RedditComment[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setIsLoading(true);
    setError(null);
    setComments([]);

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
    return cleanRedditSelftextHtml(
      post.selftextHtml,
      `https://www.reddit.com${post.permalink}`,
      post.imageUrl,
      post.url
    );
  }, [post.selftextHtml, post.permalink, post.imageUrl, post.url]);

  const totalComments = useMemo(() => countAllComments(comments), [comments]);

  return (
    <div
      className="flex flex-col select-text cursor-auto"
      onClick={(e) => e.stopPropagation()}
    >
      {/* Expressive stats summary */}
      <div className="flex items-center gap-4 py-2.5 px-3.5 rounded-2xl bg-purple-500/10 border border-purple-400/25 text-xs font-medium text-gray-200 mb-3">
        <span className="flex items-center gap-1.5 font-semibold text-white">
          <span className="text-purple-300 text-sm">↑</span> {post.score}
        </span>
        <span className="flex items-center gap-1.5">
          <MessageSquare className="w-3.5 h-3.5 text-purple-300" />
          {Math.max(post.numComments || 0, totalComments)} Commenti
        </span>
      </div>

      {sanitizedSelftext && (
        <div
          onClick={(e) => {
            const a = (e.target as HTMLElement | null)?.closest('a');
            const href = a?.getAttribute('href');
            if (href) {
              e.preventDefault();
              e.stopPropagation();
              onOpenWebUrl(href);
            }
          }}
          className="text-gray-200 text-[15px] leading-[1.68] space-y-2.5 mb-3.5 bg-white/[0.035] p-3.5 rounded-2xl border border-purple-400/20 break-words [&_a]:text-purple-300 [&_a]:underline [&_p]:mb-2.5 [&_pre]:overflow-x-auto [&_pre]:rounded-xl [&_pre]:bg-white/5 [&_pre]:p-3 [&_pre]:text-xs"
          dangerouslySetInnerHTML={{ __html: sanitizedSelftext }}
        />
      )}

      {/* Expressive divider */}
      <div
        className="h-px w-full mb-3.5"
        style={{
          background: 'linear-gradient(90deg, transparent, rgba(192,132,252,0.5), transparent)',
        }}
      />

      {isLoading && (
        <div className="h-[3px] w-full bg-white/8 overflow-hidden rounded-full mb-3.5">
          <motion.div
            className="h-full w-1/2 rounded-full origin-left transform-gpu will-change-transform"
            style={{
              background: 'linear-gradient(90deg, #a855f7, #e879f9)',
            }}
            animate={{ x: ['-100%', '220%'], scaleX: [0.65, 1.2, 0.65] }}
            transition={{ duration: 1.4, repeat: Infinity, ease: 'easeInOut' }}
          />
        </div>
      )}

      <AnimatePresence mode="wait">
        {comments.length > 0 ? (
          <motion.div
            key={`inline-comments-${post.id}`}
            initial={{ opacity: 0, y: 8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.25 }}
            className="space-y-2.5"
          >
            {comments.map((comment, idx) => (
              <InlineCommentNode
                key={`${comment.id}-${idx}`}
                comment={comment}
                onImageClick={onImageClick}
                onOpenWebUrl={onOpenWebUrl}
              />
            ))}
          </motion.div>
        ) : isLoading ? (
          <div key="inline-reddit-skeleton" className="space-y-2.5 animate-pulse">
            <div className="h-14 bg-white/[0.06] rounded-xl w-full" />
            <div className="h-12 bg-white/[0.06] rounded-xl w-11/12 ml-3" />
            <div className="h-14 bg-white/[0.06] rounded-xl w-full" />
          </div>
        ) : error ? (
          <div key="inline-reddit-error" className="text-center py-5 px-3">
            <p className="text-red-400 mb-2 font-medium text-xs">{error}</p>
            <button
              type="button"
              onClick={() => setReloadKey((k) => k + 1)}
              className="px-4 py-1.5 rounded-full bg-purple-500/20 border border-purple-400/40 text-xs text-purple-200 font-semibold cursor-pointer hover:brightness-110"
            >
              Riprova
            </button>
          </div>
        ) : (
          <p key="inline-reddit-empty" className="text-center text-gray-500 py-5 text-xs">
            Nessun commento ancora.
          </p>
        )}
      </AnimatePresence>

      {/* Bottom divider + collapse button */}
      <div
        className="h-px w-full mt-4 mb-3"
        style={{
          background: 'linear-gradient(90deg, transparent, rgba(192,132,252,0.35), transparent)',
        }}
      />
      <button
        type="button"
        onClick={(e) => {
          e.stopPropagation();
          onCollapse();
        }}
        className="w-full py-2.5 px-4 rounded-full border border-purple-400/45 bg-purple-500/20 text-purple-100 flex items-center justify-center gap-2 hover:brightness-110 transition-[filter,transform] cursor-pointer text-xs font-bold uppercase tracking-wider"
        aria-label="Chiudi post"
      >
        <ChevronUp className="w-4 h-4" />
        <span>Chiudi post</span>
      </button>
    </div>
  );
};
