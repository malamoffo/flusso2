import React, { memo, useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { ChevronUp, MessageSquare } from 'lucide-react';
import { getSafeUrl } from '../services/rssEngine';
import { RedditPost } from '../types';
import { InlineRedditBody } from './InlineRedditBody';
import { ParallaxCardImage } from './ParallaxCardImage';
import { ScrollFadeCard } from './ScrollFadeCard';

interface RedditPostCardProps {
  post: RedditPost;
  isExpanded: boolean;
  instantCollapse?: boolean;
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  onClick: (post: RedditPost) => void;
  onCollapse: () => void;
  onImageClick: (url: string) => void;
  onOpenWebUrl: (url: string) => void;
  onUpdateStats: (postId: string, score: number, numComments: number) => void;
}

function formatPostDate(timestamp: number): string {
  const date = new Date(timestamp);
  const now = new Date();
  const isToday =
    date.getFullYear() === now.getFullYear() &&
    date.getMonth() === now.getMonth() &&
    date.getDate() === now.getDate();

  if (isToday) {
    return new Intl.DateTimeFormat('it-IT', { hour: '2-digit', minute: '2-digit' }).format(date);
  }
  return new Intl.DateTimeFormat('it-IT', { day: '2-digit', month: 'short', year: 'numeric' }).format(date);
}

export const RedditPostCard: React.FC<RedditPostCardProps> = memo(({
  post,
  isExpanded,
  instantCollapse = false,
  scrollRootRef,
  onClick,
  onCollapse,
  onImageClick,
  onOpenWebUrl,
  onUpdateStats,
}) => {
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

  const isUnread = !post.isRead;
  const safeImage = getSafeUrl(post.imageUrl);

  return (
    <ScrollFadeCard
      scrollRootRef={scrollRootRef}
      disabled={isExpanded}
      data-reddit-post-id={post.id}
      className="relative w-full"
    >
      <div className="relative w-full pt-2">
        <div className="relative w-full rounded-3xl shadow-md transform-gpu">
        <article
          onClick={() => onClick(post)}
          className={`relative w-full p-3.5 flex flex-col gap-2.5 cursor-pointer rounded-3xl border transform-gpu overflow-hidden transition-[background-color,border-color] duration-500 ${
            isExpanded
              ? 'select-text bg-[#1f1033]/96 border-purple-400/65 shadow-[0_12px_38px_rgba(0,0,0,0.52),0_0_28px_rgba(168,85,247,0.32),inset_0_1px_1px_0_rgba(255,255,255,0.14)]'
              : `select-none bg-[#1b0f2c]/88 ${
                  isUnread
                    ? 'border-purple-400/75 shadow-[0_0_20px_rgba(168,85,247,0.35),inset_0_1px_1px_0_rgba(255,255,255,0.15)]'
                    : 'border-purple-400/25 shadow-[0_0_20px_rgba(168,85,247,0.15)]'
                }`
          }`}
        >
          {/* Ambient radial glow when expanded (opacity-only GPU fade) */}
          <AnimatePresence>
            {isExpanded && (
              <motion.div
                key="reddit-expressive-glow"
                initial={{ opacity: 0 }}
                animate={{ opacity: 1 }}
                exit={{ opacity: 0 }}
                transition={{ duration: 0.45 }}
                className="pointer-events-none absolute inset-x-0 top-0 h-[320px] z-0 transform-gpu will-change-[opacity]"
                style={{
                  background:
                    'radial-gradient(ellipse 85% 70% at 15% 0%, rgba(168, 85, 247, 0.34), transparent 68%), radial-gradient(ellipse 75% 60% at 88% 12%, rgba(232, 121, 249, 0.22), transparent 72%)',
                }}
              />
            )}
          </AnimatePresence>


          {safeImage && (
            <div className="relative z-10">
              <ParallaxCardImage
                src={safeImage}
                scrollRootRef={scrollRootRef}
                className={isExpanded ? 'cursor-zoom-in' : ''}
                onClick={
                  isExpanded
                    ? (e) => {
                        e.stopPropagation();
                        onImageClick(safeImage);
                      }
                    : undefined
                }
                imgClassName="rounded-[inherit]"
              />
            </div>
          )}

          <div className="relative z-10 flex items-center justify-between gap-2">
            <div
              className={`flex items-center gap-1.5 min-w-0 transition-[background-color,border-color] duration-500 ${
                isExpanded
                  ? 'px-2.5 py-1 rounded-full border border-purple-400/45 bg-purple-500/20 max-w-[70%]'
                  : 'flex-1'
              }`}
            >
              <span className="text-[10px] font-bold uppercase tracking-wider truncate text-purple-300">
                r/{post.subredditName}
              </span>
              <span className="text-[10px] text-gray-400 truncate tracking-wide">
                u/{post.author}
              </span>
            </div>

            <div className="flex items-center gap-1.5 flex-shrink-0">
              <span className="text-[10px] text-gray-400 whitespace-nowrap">
                {formatPostDate(post.createdUtc)}
              </span>
              {isExpanded && (
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    onCollapse();
                  }}
                  className="ml-1 w-7 h-7 rounded-full border border-purple-400/45 bg-purple-500/20 text-purple-100 flex items-center justify-center hover:brightness-110 transition-[filter,transform] cursor-pointer"
                  aria-label="Chiudi post"
                >
                  <ChevronUp className="w-4 h-4" />
                </button>
              )}
            </div>
          </div>

          <h3
            onClick={
              isExpanded
                ? (e) => {
                    e.stopPropagation();
                    onOpenWebUrl(getSafeUrl(post.url));
                  }
                : undefined
            }
            className={`relative z-10 font-semibold leading-tight text-gray-100 transition-colors duration-300 ${
              isExpanded
                ? 'text-xl font-black text-white tracking-tight cursor-pointer hover:underline decoration-purple-300/50 underline-offset-4'
                : 'text-[17px]'
            }`}
          >
            {post.title}
          </h3>

          {!isExpanded && (
            <div className="relative z-10 flex items-center gap-3 text-xs text-gray-500 font-medium">
              <span className="flex items-center gap-1">
                <span className="text-purple-400">↑</span> {post.score}
              </span>
              <span className="flex items-center gap-1">
                <MessageSquare className="w-3 h-3 text-purple-400" /> {post.numComments}
              </span>
            </div>
          )}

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
                <InlineRedditBody
                  post={post}
                  onImageClick={onImageClick}
                  onOpenWebUrl={onOpenWebUrl}
                  onUpdateStats={onUpdateStats}
                  onCollapse={onCollapse}
                />
              </div>
            </div>
          )}
        </article>
        </div>
        {!isExpanded && isUnread && (
          <span className="pointer-events-none absolute top-0 right-5 z-30 px-2 py-0.5 bg-purple-600/95 text-[9px] font-black text-white rounded-full shadow-[0_0_10px_rgba(168,85,247,0.7)] border border-purple-400 uppercase tracking-widest">
            NEW
          </span>
        )}
      </div>
    </ScrollFadeCard>
  );
});
