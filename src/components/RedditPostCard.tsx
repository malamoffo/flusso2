import React, { memo } from 'react';
import { motion } from 'motion/react';
import { MessageSquare } from 'lucide-react';
import { getSafeUrl } from '../services/rssEngine';
import { RedditPost } from '../types';

interface RedditPostCardProps {
  post: RedditPost;
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  onClick: (post: RedditPost) => void;
  onImageClick: (url: string) => void;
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

export const RedditPostCard: React.FC<RedditPostCardProps> = memo(({ post, scrollRootRef, onClick, onImageClick }) => {
  const isUnread = !post.isRead;
  const safeImage = getSafeUrl(post.imageUrl);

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
      data-reddit-post-id={post.id}
      className={`relative w-full ${isUnread ? 'z-20' : 'z-10'}`}
    >
      <article
        onClick={() => onClick(post)}
        className={`relative w-full p-3.5 flex flex-col gap-2.5 cursor-pointer select-none rounded-3xl transition-colors duration-200 border bg-[#1a0e28]/75 backdrop-blur-md shadow-[0_6px_20px_0_rgba(0,0,0,0.32),inset_0_1px_1px_0_rgba(255,255,255,0.12)] ${
          isUnread
            ? 'border-purple-400/75 shadow-[0_0_20px_rgba(168,85,247,0.35),inset_0_1px_1px_0_rgba(255,255,255,0.15)]'
            : 'border-purple-400/25 shadow-[0_0_20px_rgba(168,85,247,0.15)]'
        }`}
      >
        {isUnread && (
          <span className="absolute top-1.5 right-4 z-30 px-2 py-0.5 bg-purple-600/90 text-[9px] font-black text-white rounded-full shadow-[0_0_10px_rgba(168,85,247,0.7)] border border-purple-400 uppercase tracking-widest">
            NEW
          </span>
        )}

        {safeImage && (
          <div
            onClick={(e) => {
              e.stopPropagation();
              onImageClick(safeImage);
            }}
            className="relative overflow-hidden w-full rounded-2xl bg-black/30 border border-white/10 aspect-[16/9] min-h-[160px] max-h-[300px]"
          >
            <img
              src={safeImage}
              alt=""
              loading="lazy"
              referrerPolicy="no-referrer"
              className="w-full h-full object-cover block rounded-[inherit]"
            />
          </div>
        )}

        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5 min-w-0">
            <span className="text-[10px] font-bold uppercase tracking-wider truncate text-purple-400">
              r/{post.subredditName}
            </span>
            <span className="text-[10px] text-gray-400 truncate tracking-wide">
              u/{post.author}
            </span>
          </div>
          <span className="text-[10px] text-gray-500 whitespace-nowrap">
            {formatPostDate(post.createdUtc)}
          </span>
        </div>

        <h3 className="font-semibold leading-tight text-[17px] text-gray-100">
          {post.title}
        </h3>

        <div className="flex items-center gap-3 text-xs text-gray-500 font-medium">
          <span className="flex items-center gap-1">
            <span className="text-purple-400">↑</span> {post.score}
          </span>
          <span className="flex items-center gap-1">
            <MessageSquare className="w-3 h-3 text-purple-400" /> {post.numComments}
          </span>
        </div>
      </article>
    </motion.div>
  );
});
