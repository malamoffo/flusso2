import React, { useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Loader2, Plus, Rss, X } from 'lucide-react';

interface AddFeedDialogProps {
  isOpen: boolean;
  isLoading: boolean;
  error: string | null;
  onClose: () => void;
  onAddFeed: (url: string) => Promise<void>;
}

const SUGGESTED_FEEDS = [
  { label: 'Il Post', url: 'https://www.ilpost.it/feed/' },
  { label: 'ANSA', url: 'https://www.ansa.it/sito/ansait_rss.xml' },
  { label: 'The Verge', url: 'https://www.theverge.com/rss/index.xml' },
];

export const AddFeedDialog: React.FC<AddFeedDialogProps> = ({
  isOpen,
  isLoading,
  error,
  onClose,
  onAddFeed,
}) => {
  const [url, setUrl] = useState('');

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!url.trim() || isLoading) return;
    await onAddFeed(url.trim());
    setUrl('');
  };

  return (
    <AnimatePresence>
      {isOpen && (
        <div
          key="add-feed-dialog"
          className="absolute inset-0 z-50 flex items-center justify-center p-4 bg-black/60 backdrop-blur-sm"
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.95 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 0.95 }}
            className="w-full max-w-sm p-6 rounded-3xl backdrop-blur-xl border border-white/10 bg-[#0A0E17]/90 shadow-[0_8px_32px_rgba(0,0,0,0.45)]"
          >
            <div className="flex items-center justify-between mb-4">
              <div className="flex items-center gap-2.5">
                <div className="w-8 h-8 rounded-full bg-blue-500/15 flex items-center justify-center">
                  <Rss className="w-4 h-4 text-blue-400" />
                </div>
                <h3 className="text-lg font-bold text-gray-100">Aggiungi Feed RSS</h3>
              </div>
              <button
                onClick={onClose}
                className="p-1.5 rounded-full text-gray-400 hover:text-white cursor-pointer"
                aria-label="Chiudi"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <form onSubmit={handleSubmit} className="space-y-4">
              <input
                type="text"
                value={url}
                onChange={(e) => setUrl(e.target.value)}
                placeholder="https://sito.it oppure URL feed XML"
                className="w-full px-4 py-3 rounded-2xl bg-black/50 border border-white/10 text-white text-sm placeholder:text-gray-500 focus:outline-none focus:border-blue-500/60"
                autoFocus
              />

              <div className="flex flex-wrap gap-1.5">
                {SUGGESTED_FEEDS.map((s) => (
                  <button
                    key={s.url}
                    type="button"
                    onClick={() => setUrl(s.url)}
                    className="px-2.5 py-1 rounded-full text-[11px] bg-white/5 hover:bg-white/10 border border-white/10 text-gray-300 cursor-pointer"
                  >
                    {s.label}
                  </button>
                ))}
              </div>

              {error && <p className="text-xs text-red-400">{error}</p>}

              <div className="flex gap-3 pt-1">
                <button
                  type="button"
                  onClick={onClose}
                  className="flex-1 py-2.5 rounded-xl font-medium bg-gray-800 text-gray-100 text-sm cursor-pointer"
                >
                  Annulla
                </button>
                <button
                  type="submit"
                  disabled={isLoading || !url.trim()}
                  className="flex-1 py-2.5 rounded-full font-medium bg-blue-600 hover:bg-blue-700 disabled:opacity-50 text-white text-sm flex items-center justify-center gap-1.5 cursor-pointer"
                >
                  {isLoading ? (
                    <Loader2 className="w-4 h-4 animate-spin" />
                  ) : (
                    <>
                      <Plus className="w-4 h-4" />
                      Aggiungi
                    </>
                  )}
                </button>
              </div>
            </form>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );
};
