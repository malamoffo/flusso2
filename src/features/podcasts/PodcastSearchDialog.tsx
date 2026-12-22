import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Check, Headphones, Loader2, Plus, Search, X } from 'lucide-react';
import {
  fetchPodcastFeed,
  fetchPodcastsByCategory,
  PODCAST_CATEGORIES,
  searchPodcasts,
} from './podcastEngine';
import { PodcastInfoModal } from './PodcastInfoModal';
import { Podcast, PodcastEpisode, PodcastSearchResult } from './types';

interface PodcastSearchDialogProps {
  isOpen: boolean;
  isAdding: boolean;
  addError: string | null;
  subscribedPodcasts: Podcast[];
  onClose: () => void;
  onAddPodcast: (candidate: {
    feedUrl: string;
    title?: string;
    author?: string;
    artworkUrl?: string;
    description?: string;
    source?: 'apple' | 'spreaker' | 'rss';
  }) => Promise<void>;
  onOpenWebUrl?: (url: string) => void;
}

const CategoryThumbnailCard: React.FC<{
  item: PodcastSearchResult;
  isSubscribed: boolean;
  onSelect: () => void;
}> = ({ item, isSubscribed, onSelect }) => {
  const [imgFailed, setImgFailed] = useState(false);

  return (
    <button
      type="button"
      onClick={onSelect}
      className="group text-left flex flex-col gap-1.5 cursor-pointer focus:outline-none"
    >
      <div className="relative w-full aspect-square rounded-2xl overflow-hidden bg-emerald-950/60 border border-emerald-400/20 group-hover:border-emerald-400/65 transition-colors flex items-center justify-center">
        {item.artworkUrl && !imgFailed ? (
          <img
            src={item.artworkUrl}
            alt={item.title}
            loading="lazy"
            decoding="async"
            referrerPolicy="no-referrer"
            onError={() => setImgFailed(true)}
            className="w-full h-full object-cover group-hover:scale-[1.03] transition-transform duration-200"
          />
        ) : (
          <Headphones className="w-7 h-7 text-emerald-400/75" />
        )}
        {isSubscribed && (
          <span className="absolute top-1.5 right-1.5 w-5 h-5 rounded-full bg-emerald-500 text-[#031a10] flex items-center justify-center shadow-md">
            <Check className="w-3 h-3 stroke-[3]" />
          </span>
        )}
      </div>
      <p className="text-[11px] font-medium text-gray-200 leading-tight line-clamp-2 group-hover:text-emerald-200 transition-colors">
        {item.title}
      </p>
    </button>
  );
};

export const PodcastSearchDialog: React.FC<PodcastSearchDialogProps> = ({
  isOpen,
  isAdding,
  addError,
  subscribedPodcasts,
  onClose,
  onAddPodcast,
  onOpenWebUrl,
}) => {
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<PodcastSearchResult[]>([]);
  const [isSearching, setIsSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [addingFeedUrl, setAddingFeedUrl] = useState<string | null>(null);

  const [activeCategoryId, setActiveCategoryId] = useState<string | null>(null);
  const [categoryResults, setCategoryResults] = useState<PodcastSearchResult[]>([]);
  const [isLoadingCategory, setIsLoadingCategory] = useState(false);
  const [categoryError, setCategoryError] = useState<string | null>(null);

  const [previewTarget, setPreviewTarget] = useState<PodcastSearchResult | null>(null);
  const [previewPodcast, setPreviewPodcast] = useState<Podcast | null>(null);
  const [previewEpisodes, setPreviewEpisodes] = useState<PodcastEpisode[]>([]);
  const [isLoadingPreview, setIsLoadingPreview] = useState(false);

  const abortRef = useRef<AbortController | null>(null);
  const categoryAbortRef = useRef<AbortController | null>(null);
  const previewAbortRef = useRef<AbortController | null>(null);

  const isDirectUrl = /^https?:\/\/\S+$/i.test(query.trim());
  const isQueryActive = isDirectUrl || query.trim().length >= 2;

  useEffect(() => {
    if (!isOpen) {
      abortRef.current?.abort();
      categoryAbortRef.current?.abort();
      previewAbortRef.current?.abort();
      setSearchError(null);
      setAddingFeedUrl(null);
      setPreviewTarget(null);
      setPreviewPodcast(null);
      setPreviewEpisodes([]);
      return;
    }
    const trimmed = query.trim();
    if (isDirectUrl || trimmed.length < 2) {
      abortRef.current?.abort();
      setResults([]);
      setIsSearching(false);
      setSearchError(null);
      return;
    }

    const timer = window.setTimeout(async () => {
      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;
      setIsSearching(true);
      setSearchError(null);
      try {
        const res = await searchPodcasts(trimmed, controller.signal);
        if (!controller.signal.aborted) {
          setResults(res.results);
          if (res.partialError) setSearchError(res.partialError);
        }
      } catch (err: any) {
        if (!controller.signal.aborted) {
          setSearchError(err?.message || 'Errore nella ricerca podcast.');
          setResults([]);
        }
      } finally {
        if (!controller.signal.aborted) setIsSearching(false);
      }
    }, 350);

    return () => {
      window.clearTimeout(timer);
    };
  }, [query, isOpen, isDirectUrl]);

  const handleToggleCategory = async (genreId: string) => {
    if (activeCategoryId === genreId) {
      categoryAbortRef.current?.abort();
      setActiveCategoryId(null);
      setCategoryResults([]);
      setCategoryError(null);
      setIsLoadingCategory(false);
      return;
    }

    categoryAbortRef.current?.abort();
    const controller = new AbortController();
    categoryAbortRef.current = controller;
    setActiveCategoryId(genreId);
    setCategoryResults([]);
    setCategoryError(null);
    setIsLoadingCategory(true);
    try {
      const items = await fetchPodcastsByCategory(genreId, controller.signal);
      if (!controller.signal.aborted) {
        setCategoryResults(items);
      }
    } catch (err: any) {
      if (!controller.signal.aborted) {
        setCategoryError(err?.message || 'Impossibile caricare i podcast della categoria.');
      }
    } finally {
      if (!controller.signal.aborted) setIsLoadingCategory(false);
    }
  };

  const handleOpenPreview = async (item: PodcastSearchResult) => {
    previewAbortRef.current?.abort();
    const controller = new AbortController();
    previewAbortRef.current = controller;

    setPreviewTarget(item);
    setPreviewEpisodes([]);
    setPreviewPodcast({
      id: item.id,
      title: item.title,
      author: item.author,
      feedUrl: item.feedUrl,
      artworkUrl: item.artworkUrl,
      description: item.description,
      source: item.sources.includes('apple') ? 'apple' : 'spreaker',
    });
    setIsLoadingPreview(true);

    try {
      const parsed = await fetchPodcastFeed(
        item.feedUrl,
        {
          id: item.id,
          title: item.title,
          author: item.author,
          artworkUrl: item.artworkUrl,
          description: item.description,
          source: item.sources.includes('apple') ? 'apple' : 'spreaker',
        },
        controller.signal
      );
      if (!controller.signal.aborted) {
        setPreviewPodcast(parsed.podcast);
        setPreviewEpisodes(parsed.episodes.slice(0, 10));
      }
    } catch {
      // Keep basic search metadata visible if feed preview fails
    } finally {
      if (!controller.signal.aborted) setIsLoadingPreview(false);
    }
  };

  const subscribedKeys = new Set(
    subscribedPodcasts.map((p) =>
      p.feedUrl.trim().toLowerCase().replace(/^https?:\/\//, '').replace(/^www\./, '').replace(/\/+$/, '')
    )
  );

  const isSubscribed = (url: string) =>
    subscribedKeys.has(url.trim().toLowerCase().replace(/^https?:\/\//, '').replace(/^www\./, '').replace(/\/+$/, ''));

  const handleSelectResult = async (item: PodcastSearchResult) => {
    if (isAdding || isSubscribed(item.feedUrl)) return;
    setAddingFeedUrl(item.feedUrl);
    try {
      await onAddPodcast({
        feedUrl: item.feedUrl,
        title: item.title,
        author: item.author,
        artworkUrl: item.artworkUrl,
        description: item.description,
        source: item.sources.includes('apple') ? 'apple' : 'spreaker',
      });
    } finally {
      setAddingFeedUrl(null);
    }
  };

  const handleSubscribeFromModal = async () => {
    if (!previewTarget || isAdding || isSubscribed(previewTarget.feedUrl)) return;
    setAddingFeedUrl(previewTarget.feedUrl);
    try {
      await onAddPodcast({
        feedUrl: previewTarget.feedUrl,
        title: previewPodcast?.title || previewTarget.title,
        author: previewPodcast?.author || previewTarget.author,
        artworkUrl: previewPodcast?.artworkUrl || previewTarget.artworkUrl,
        description: previewPodcast?.description || previewTarget.description,
        source: previewTarget.sources.includes('apple') ? 'apple' : 'spreaker',
      });
      setPreviewTarget(null);
      setPreviewPodcast(null);
      setPreviewEpisodes([]);
    } finally {
      setAddingFeedUrl(null);
    }
  };

  const handleSubmitDirectUrl = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!isDirectUrl || isAdding) return;
    setAddingFeedUrl(query.trim());
    try {
      await onAddPodcast({ feedUrl: query.trim(), source: 'rss' });
      setQuery('');
    } finally {
      setAddingFeedUrl(null);
    }
  };

  const activeCategoryLabel = activeCategoryId
    ? PODCAST_CATEGORIES.find((c) => c.id === activeCategoryId)?.label
    : null;

  return (
    <>
      <AnimatePresence>
        {isOpen && (
          <div
            key="add-podcast-dialog"
            className="absolute inset-0 z-50 flex items-center justify-center p-4 bg-black/65 backdrop-blur-sm"
          >
            <motion.div
              initial={{ opacity: 0, scale: 0.95 }}
              animate={{ opacity: 1, scale: 1 }}
              exit={{ opacity: 0, scale: 0.95 }}
              className="w-full max-w-md max-h-[84vh] flex flex-col p-5 rounded-3xl backdrop-blur-xl border border-emerald-400/25 bg-[#061610]/95 shadow-[0_8px_36px_rgba(0,0,0,0.55)]"
            >
              <div className="flex items-center justify-between mb-3.5 shrink-0">
                <div className="flex items-center gap-2.5">
                  <div className="w-8 h-8 rounded-full bg-emerald-500/15 flex items-center justify-center">
                    <Headphones className="w-4 h-4 text-emerald-400" />
                  </div>
                  <div>
                    <h3 className="text-base font-bold text-gray-100 leading-tight">Cerca Podcast</h3>
                    <p className="text-[10px] text-emerald-300/75 uppercase tracking-wider font-semibold">
                      Apple Podcasts · Spreaker · RSS
                    </p>
                  </div>
                </div>
                <button
                  onClick={onClose}
                  className="p-1.5 rounded-full text-gray-400 hover:text-white cursor-pointer"
                  aria-label="Chiudi"
                >
                  <X className="w-4 h-4" />
                </button>
              </div>

              <form onSubmit={handleSubmitDirectUrl} className="relative mb-3 shrink-0">
                <Search className="w-4 h-4 text-emerald-400/75 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                <input
                  type="text"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder="Nome podcast o URL RSS..."
                  className="w-full pl-10 pr-9 py-2.5 rounded-2xl bg-black/50 border border-emerald-400/25 text-white text-sm placeholder:text-gray-500 focus:outline-none focus:border-emerald-400/70"
                  autoFocus
                />
                {query && (
                  <button
                    type="button"
                    onClick={() => setQuery('')}
                    className="absolute right-3 top-1/2 -translate-y-1/2 text-gray-400 hover:text-white cursor-pointer"
                    aria-label="Pulisci ricerca"
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                )}
              </form>

              {/* Category tags */}
              {!isQueryActive && (
                <div className="mb-3 shrink-0">
                  <div className="flex flex-wrap gap-1.5 max-h-[112px] overflow-y-auto pr-0.5">
                    {PODCAST_CATEGORIES.map((cat) => {
                      const active = activeCategoryId === cat.id;
                      return (
                        <button
                          key={cat.id}
                          type="button"
                          onClick={() => handleToggleCategory(cat.id)}
                          className={`px-2.5 py-1 rounded-full text-[11px] font-semibold border transition-colors cursor-pointer ${
                            active
                              ? 'bg-emerald-500/25 border-emerald-400/70 text-emerald-100 shadow-[0_0_12px_rgba(16,185,129,0.22)]'
                              : 'bg-white/5 border-white/10 text-gray-300 hover:bg-emerald-500/12 hover:border-emerald-400/35 hover:text-emerald-200'
                          }`}
                        >
                          {cat.label}
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}

              {isDirectUrl && (
                <button
                  type="button"
                  disabled={isAdding || isSubscribed(query.trim())}
                  onClick={handleSubmitDirectUrl}
                  className="mb-3 w-full py-2.5 rounded-2xl bg-emerald-600 hover:bg-emerald-700 disabled:opacity-50 text-white text-xs font-semibold flex items-center justify-center gap-2 cursor-pointer shrink-0"
                >
                  {isAdding && addingFeedUrl === query.trim() ? (
                    <Loader2 className="w-4 h-4 animate-spin" />
                  ) : isSubscribed(query.trim()) ? (
                    <>
                      <Check className="w-4 h-4" /> Già seguito
                    </>
                  ) : (
                    <>
                      <Plus className="w-4 h-4" /> Aggiungi da URL RSS
                    </>
                  )}
                </button>
              )}

              {(addError || searchError || (!isQueryActive && categoryError)) && (
                <p className="text-xs text-red-400 mb-2 shrink-0">
                  {addError || searchError || categoryError}
                </p>
              )}

              <div className="flex-1 min-h-[140px] overflow-y-auto pr-0.5">
                {isQueryActive ? (
                  isSearching ? (
                    <div className="py-12 flex flex-col items-center justify-center text-emerald-300/80 gap-2">
                      <Loader2 className="w-6 h-6 animate-spin" />
                      <span className="text-xs">Ricerca su Apple Podcasts e Spreaker...</span>
                    </div>
                  ) : results.length === 0 ? (
                    <div className="py-10 text-center text-xs text-gray-500 px-3">
                      {isDirectUrl
                        ? 'Premi il pulsante sopra per aggiungere questo feed RSS.'
                        : 'Nessun podcast trovato.'}
                    </div>
                  ) : (
                    <div className="space-y-2">
                      {results.map((item) => {
                        const alreadyAdded = isSubscribed(item.feedUrl);
                        const rowBusy = isAdding && addingFeedUrl === item.feedUrl;
                        return (
                          <div
                            key={item.id}
                            onClick={() => handleOpenPreview(item)}
                            className="flex items-center gap-3 p-2.5 rounded-2xl bg-white/5 border border-white/5 hover:border-emerald-400/25 transition-colors cursor-pointer"
                          >
                            {item.artworkUrl ? (
                              <img
                                src={item.artworkUrl}
                                alt=""
                                className="w-11 h-11 rounded-xl object-cover flex-shrink-0 bg-emerald-950"
                              />
                            ) : (
                              <div className="w-11 h-11 rounded-xl bg-emerald-500/15 flex items-center justify-center flex-shrink-0">
                                <Headphones className="w-5 h-5 text-emerald-400" />
                              </div>
                            )}
                            <div className="min-w-0 flex-1">
                              <p className="text-sm font-semibold text-white truncate">{item.title}</p>
                              {item.author && (
                                <p className="text-[11px] text-gray-400 truncate">{item.author}</p>
                              )}
                              <div className="flex items-center gap-1 mt-1 flex-wrap">
                                {item.sources.map((src) => (
                                  <span
                                    key={src}
                                    className={`text-[9px] font-bold uppercase tracking-wider px-1.5 py-0.5 rounded-full border ${
                                      src === 'apple'
                                        ? 'bg-emerald-500/15 text-emerald-300 border-emerald-400/30'
                                        : 'bg-teal-500/15 text-teal-300 border-teal-400/30'
                                    }`}
                                  >
                                    {src === 'apple' ? 'Apple' : 'Spreaker'}
                                  </span>
                                ))}
                              </div>
                            </div>
                            <button
                              type="button"
                              disabled={alreadyAdded || isAdding}
                              onClick={(e) => {
                                e.stopPropagation();
                                handleSelectResult(item);
                              }}
                              className={`w-8 h-8 rounded-full flex items-center justify-center flex-shrink-0 transition-colors cursor-pointer ${
                                alreadyAdded
                                  ? 'bg-emerald-500/20 text-emerald-300 border border-emerald-400/40'
                                  : 'bg-emerald-600 hover:bg-emerald-700 text-white disabled:opacity-50'
                              }`}
                              aria-label={alreadyAdded ? 'Già aggiunto' : `Aggiungi ${item.title}`}
                            >
                              {rowBusy ? (
                                <Loader2 className="w-4 h-4 animate-spin" />
                              ) : alreadyAdded ? (
                                <Check className="w-4 h-4" />
                              ) : (
                                <Plus className="w-4 h-4" />
                              )}
                            </button>
                          </div>
                        );
                      })}
                    </div>
                  )
                ) : activeCategoryId ? (
                  <div className="space-y-2.5 pt-1">
                    <div className="flex items-center justify-between px-0.5">
                      <span className="text-[11px] font-bold uppercase tracking-wider text-emerald-300">
                        {activeCategoryLabel}
                      </span>
                      <button
                        type="button"
                        onClick={() => handleToggleCategory(activeCategoryId)}
                        className="text-[11px] text-gray-400 hover:text-white cursor-pointer"
                      >
                        Chiudi
                      </button>
                    </div>
                    {isLoadingCategory ? (
                      <div className="py-10 flex flex-col items-center justify-center text-emerald-300/80 gap-2">
                        <Loader2 className="w-6 h-6 animate-spin" />
                        <span className="text-xs">Caricamento {activeCategoryLabel}...</span>
                      </div>
                    ) : categoryResults.length === 0 ? (
                      <p className="py-8 text-center text-xs text-gray-500">
                        Nessun podcast trovato per questa categoria.
                      </p>
                    ) : (
                      <div className="grid grid-cols-3 gap-2.5 pb-2">
                        {categoryResults.map((item) => (
                          <CategoryThumbnailCard
                            key={item.id}
                            item={item}
                            isSubscribed={isSubscribed(item.feedUrl)}
                            onSelect={() => handleOpenPreview(item)}
                          />
                        ))}
                      </div>
                    )}
                  </div>
                ) : (
                  <div className="py-8 text-center text-xs text-gray-500 px-3">
                    Scrivi il titolo di un podcast, incolla un feed RSS oppure seleziona una categoria qui sopra per esplorare i più popolari.
                  </div>
                )}
              </div>
            </motion.div>
          </div>
        )}
      </AnimatePresence>

      <PodcastInfoModal
        podcast={previewPodcast}
        episodes={previewEpisodes}
        subscribedPodcasts={subscribedPodcasts}
        mode="discover"
        isSubscribed={previewTarget ? isSubscribed(previewTarget.feedUrl) : false}
        isSubscribing={Boolean(previewTarget && isAdding && addingFeedUrl === previewTarget.feedUrl)}
        isLoadingPreview={isLoadingPreview}
        onClose={() => {
          previewAbortRef.current?.abort();
          setPreviewTarget(null);
          setPreviewPodcast(null);
          setPreviewEpisodes([]);
        }}
        onSubscribe={handleSubscribeFromModal}
        onSelectRelated={handleOpenPreview}
        onOpenWebUrl={(url) => {
          if (onOpenWebUrl) onOpenWebUrl(url);
        }}
      />
    </>
  );
};
