import React, { useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Loader2, Plus, X } from 'lucide-react';

interface AddSubredditDialogProps {
  isOpen: boolean;
  isLoading: boolean;
  error: string | null;
  onClose: () => void;
  onAddSubreddit: (name: string) => void;
}

export const AddSubredditDialog: React.FC<AddSubredditDialogProps> = ({
  isOpen,
  isLoading,
  error,
  onClose,
  onAddSubreddit,
}) => {
  const [name, setName] = useState('');

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || isLoading) return;
    onAddSubreddit(name.trim());
  };

  return (
    <AnimatePresence>
      {isOpen && (
        <div
          key="add-subreddit-dialog"
          className="absolute inset-0 z-50 flex items-center justify-center p-4 bg-black/60 backdrop-blur-sm"
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.95 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 0.95 }}
            className="w-full max-w-sm p-6 rounded-3xl backdrop-blur-xl border border-white/10 bg-[#0d0d12]/90 shadow-[0_8px_32px_rgba(0,0,0,0.6)]"
          >
            <div className="flex items-center justify-between mb-4">
              <h3 className="text-lg font-bold text-white">Aggiungi Subreddit</h3>
              <button
                type="button"
                onClick={onClose}
                className="p-1.5 rounded-full text-gray-400 hover:text-white hover:bg-white/10 cursor-pointer"
                aria-label="Chiudi"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <form onSubmit={handleSubmit} className="space-y-4">
              <div>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="r/italy o nome subreddit"
                  className="w-full px-4 py-3 rounded-2xl bg-black/50 border border-white/15 text-sm text-white placeholder:text-gray-500 focus:outline-none focus:border-purple-500"
                  autoFocus
                />
                {error && <p className="text-xs text-red-400 mt-2">{error}</p>}
              </div>

              <div className="flex gap-3">
                <button
                  type="button"
                  onClick={onClose}
                  className="flex-1 py-2.5 rounded-xl text-sm font-medium bg-gray-800 text-gray-200 cursor-pointer"
                >
                  Annulla
                </button>
                <button
                  type="submit"
                  disabled={isLoading || !name.trim()}
                  className="flex-1 py-2.5 rounded-full text-sm font-semibold text-white bg-purple-600 hover:bg-purple-700 disabled:opacity-50 flex items-center justify-center gap-2 cursor-pointer"
                >
                  {isLoading ? (
                    <>
                      <Loader2 className="w-4 h-4 animate-spin" />
                      Cerco...
                    </>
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
