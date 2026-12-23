import React, { useState } from 'react';
import { ChevronDown, ChevronRight, ChevronUp, Download, Headphones, Loader2, Upload } from 'lucide-react';
import { downloadFile } from '../../utils/backupEngine';
import { exportPodcastOpml, fetchPodcastFeed, parsePodcastOpml } from './podcastEngine';
import { Podcast, PodcastEpisode, PodcastSearchResult } from './types';
import { PodcastInfoModal } from './PodcastInfoModal';

interface PodcastsImportOptionTileProps {
  onImportOpml: (
    items: { title: string; feedUrl: string; link?: string }[]
  ) => Promise<{ added: number; skipped: number; failed: number }>;
}

export const PodcastsImportOptionTile: React.FC<PodcastsImportOptionTileProps> = ({
  onImportOpml,
}) => {
  const [isImporting, setIsImporting] = useState(false);
  const [statusText, setStatusText] = useState<string | null>(null);
  const inputRef = React.useRef<HTMLInputElement>(null);

  const handleChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setIsImporting(true);
    setStatusText(null);
    try {
      const text = await file.text();
      const parsed = parsePodcastOpml(text);
      if (parsed.length === 0) {
        setStatusText('Vuoto');
        return;
      }
      const res = await onImportOpml(parsed);
      setStatusText(`+${res.added}`);
    } catch {
      setStatusText('Errore');
    } finally {
      setIsImporting(false);
    }
  };

  return (
    <>
      <input
        ref={inputRef}
        type="file"
        accept=".opml,.xml,text/xml,application/xml,text/x-opml"
        onChange={handleChange}
        className="hidden"
      />
      <button
        type="button"
        disabled={isImporting}
        onClick={() => inputRef.current?.click()}
        className="flex flex-col items-center p-3 rounded-xl bg-emerald-950/40 text-emerald-300 border border-emerald-500/30 hover:bg-emerald-900/30 cursor-pointer disabled:opacity-60"
      >
        {isImporting ? (
          <Loader2 className="w-4 h-4 mb-1 animate-spin" />
        ) : (
          <Upload className="w-4 h-4 mb-1" />
        )}
        <span className="text-[10px] font-bold uppercase tracking-wider text-center">
          OPML<br />{statusText ? `(${statusText})` : '(Podcast)'}
        </span>
      </button>
    </>
  );
};

interface PodcastsExportOptionTileProps {
  podcasts: Podcast[];
}

export const PodcastsExportOptionTile: React.FC<PodcastsExportOptionTileProps> = ({
  podcasts,
}) => {
  const handleExport = () => {
    const opml = exportPodcastOpml(podcasts);
    downloadFile(opml, 'flusso2-podcasts.opml', 'text/xml');
  };

  return (
    <button
      type="button"
      onClick={handleExport}
      className="flex flex-col items-center p-3 rounded-xl bg-emerald-950/40 text-emerald-300 border border-emerald-500/30 hover:bg-emerald-900/30 cursor-pointer"
    >
      <Download className="w-4 h-4 mb-1" />
      <span className="text-[10px] font-bold uppercase tracking-wider text-center">
        OPML<br />(Podcast)
      </span>
    </button>
  );
};

interface PodcastsSettingsAccordionProps {
  podcasts: Podcast[];
  episodes: PodcastEpisode[];
  onRemovePodcast: (podcastId: string) => void;
  onAddPodcast?: (candidate: {
    feedUrl: string;
    title?: string;
    author?: string;
    artworkUrl?: string;
    description?: string;
    source?: 'apple' | 'spreaker' | 'rss';
  }) => Promise<void>;
  onOpenWebUrl: (url: string) => void;
  onSelectEpisode?: (episode: PodcastEpisode) => void;
}

const normUrl = (u: string) =>
  (u || '').trim().toLowerCase().replace(/^https?:\/\//, '').replace(/^www\./, '').replace(/\/+$/, '');

export const PodcastsSettingsAccordion: React.FC<PodcastsSettingsAccordionProps> = ({
  podcasts,
  episodes,
  onRemovePodcast,
  onAddPodcast,
  onOpenWebUrl,
  onSelectEpisode,
}) => {
  const [expanded, setExpanded] = useState(false);
  const [selectedPodcastId, setSelectedPodcastId] = useState<string | null>(null);
  const [relatedTarget, setRelatedTarget] = useState<PodcastSearchResult | null>(null);
  const [relatedPodcast, setRelatedPodcast] = useState<Podcast | null>(null);
  const [relatedEpisodes, setRelatedEpisodes] = useState<PodcastEpisode[]>([]);
  const [isLoadingRelatedPreview, setIsLoadingRelatedPreview] = useState(false);
  const [isSubscribingRelated, setIsSubscribingRelated] = useState(false);

  const selectedSubscribed = selectedPodcastId
    ? podcasts.find((p) => p.id === selectedPodcastId) || null
    : null;

  const activePodcast = relatedPodcast || selectedSubscribed;
  const isRelatedSubscribed = relatedTarget
    ? podcasts.some((p) => normUrl(p.feedUrl) === normUrl(relatedTarget.feedUrl))
    : true;

  const handleSelectRelated = async (item: PodcastSearchResult) => {
    const existing = podcasts.find((p) => normUrl(p.feedUrl) === normUrl(item.feedUrl));
    if (existing) {
      setRelatedTarget(null);
      setRelatedPodcast(null);
      setRelatedEpisodes([]);
      setSelectedPodcastId(existing.id);
      return;
    }

    setRelatedTarget(item);
    setRelatedEpisodes([]);
    setRelatedPodcast({
      id: item.id,
      title: item.title,
      author: item.author,
      feedUrl: item.feedUrl,
      artworkUrl: item.artworkUrl,
      description: item.description,
      source: item.sources.includes('apple') ? 'apple' : 'spreaker',
    });
    setIsLoadingRelatedPreview(true);
    try {
      const parsed = await fetchPodcastFeed(item.feedUrl, {
        id: item.id,
        title: item.title,
        author: item.author,
        artworkUrl: item.artworkUrl,
        description: item.description,
        source: item.sources.includes('apple') ? 'apple' : 'spreaker',
      });
      setRelatedPodcast(parsed.podcast);
      setRelatedEpisodes(parsed.episodes.slice(0, 10));
    } catch {
      // keep stub info
    } finally {
      setIsLoadingRelatedPreview(false);
    }
  };

  const handleSubscribeRelated = async () => {
    if (!relatedTarget || !onAddPodcast || isRelatedSubscribed || isSubscribingRelated) return;
    setIsSubscribingRelated(true);
    try {
      await onAddPodcast({
        feedUrl: relatedTarget.feedUrl,
        title: relatedPodcast?.title || relatedTarget.title,
        author: relatedPodcast?.author || relatedTarget.author,
        artworkUrl: relatedPodcast?.artworkUrl || relatedTarget.artworkUrl,
        description: relatedPodcast?.description || relatedTarget.description,
        source: relatedTarget.sources.includes('apple') ? 'apple' : 'spreaker',
      });
      setRelatedTarget(null);
      setRelatedPodcast(null);
      setRelatedEpisodes([]);
    } finally {
      setIsSubscribingRelated(false);
    }
  };

  const sortedPodcasts = React.useMemo(() => {
    const latestMap = new Map<string, number>();
    for (const ep of episodes) {
      const prev = latestMap.get(ep.podcastId) || 0;
      if (ep.pubDate > prev) latestMap.set(ep.podcastId, ep.pubDate);
    }
    return [...podcasts].sort((a, b) => {
      const dateA = Math.max(latestMap.get(a.id) || 0, a.lastEpisodePubDate || 0);
      const dateB = Math.max(latestMap.get(b.id) || 0, b.lastEpisodePubDate || 0);
      return dateB - dateA;
    });
  }, [podcasts, episodes]);

  return (
    <>
      <div className="border border-white/10 rounded-2xl overflow-hidden bg-black">
        <button
          onClick={() => setExpanded((prev) => !prev)}
          className="w-full flex items-center justify-between p-4 bg-white/5 hover:bg-white/10 transition-colors cursor-pointer"
        >
          <span className="text-xs font-bold uppercase tracking-wider text-emerald-300 flex items-center gap-2">
            <Headphones className="w-4 h-4" /> Podcasts ({podcasts.length})
          </span>
          {expanded ? <ChevronUp className="w-4 h-4 text-gray-500" /> : <ChevronDown className="w-4 h-4 text-gray-500" />}
        </button>
        {expanded && (
          <div className="p-2">
            {podcasts.length === 0 ? (
              <p className="p-4 text-center text-xs text-gray-500">Nessun podcast aggiunto.</p>
            ) : (
              <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
                {sortedPodcasts.map((pod) => (
                  <div
                    key={pod.id}
                    onClick={() => {
                      setRelatedTarget(null);
                      setRelatedPodcast(null);
                      setRelatedEpisodes([]);
                      setSelectedPodcastId(pod.id);
                    }}
                    className="flex flex-col items-center text-center p-3 rounded-2xl bg-white/[0.03] hover:bg-emerald-500/10 border border-emerald-400/20 transition-colors gap-2 cursor-pointer"
                  >
                    {pod.artworkUrl ? (
                      <div className="w-14 h-14 rounded-xl overflow-hidden bg-black/60 border border-emerald-400/30 flex items-center justify-center shadow-md">
                        <img
                          src={pod.artworkUrl}
                          alt=""
                          className="w-full h-full object-cover"
                        />
                      </div>
                    ) : (
                      <div className="w-14 h-14 rounded-xl bg-emerald-500/20 text-emerald-400 flex items-center justify-center shadow-md">
                        <Headphones className="w-6 h-6" />
                      </div>
                    )}
                    <div className="min-w-0 w-full">
                      <p className="text-xs font-bold text-white truncate w-full">{pod.title}</p>
                      {pod.author && (
                        <p className="text-[10px] text-emerald-300/85 truncate w-full">{pod.author}</p>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </div>

      <PodcastInfoModal
        podcast={activePodcast}
        episodes={relatedPodcast ? relatedEpisodes : episodes}
        subscribedPodcasts={podcasts}
        mode={relatedPodcast ? 'discover' : 'subscribed'}
        isSubscribed={relatedPodcast ? isRelatedSubscribed : true}
        isSubscribing={isSubscribingRelated}
        isLoadingPreview={relatedPodcast ? isLoadingRelatedPreview : false}
        onClose={() => {
          setSelectedPodcastId(null);
          setRelatedTarget(null);
          setRelatedPodcast(null);
          setRelatedEpisodes([]);
        }}
        onRemovePodcast={onRemovePodcast}
        onSubscribe={handleSubscribeRelated}
        onSelectRelated={handleSelectRelated}
        onOpenWebUrl={onOpenWebUrl}
        onSelectEpisode={onSelectEpisode}
      />
    </>
  );
};

interface PodcastDetailModalHostProps {
  podcastId: string | null;
  podcasts: Podcast[];
  episodes: PodcastEpisode[];
  onClose: () => void;
  onRemovePodcast: (podcastId: string) => void;
  onAddPodcast?: (candidate: {
    feedUrl: string;
    title?: string;
    author?: string;
    artworkUrl?: string;
    description?: string;
    source?: 'apple' | 'spreaker' | 'rss';
  }) => Promise<void>;
  onOpenWebUrl: (url: string) => void;
  onSelectEpisode?: (episode: PodcastEpisode) => void;
}

export const PodcastDetailModalHost: React.FC<PodcastDetailModalHostProps> = ({
  podcastId,
  podcasts,
  episodes,
  onClose,
  onRemovePodcast,
  onAddPodcast,
  onOpenWebUrl,
  onSelectEpisode,
}) => {
  const [overridePodcastId, setOverridePodcastId] = useState<string | null>(null);
  const [relatedTarget, setRelatedTarget] = useState<PodcastSearchResult | null>(null);
  const [relatedPodcast, setRelatedPodcast] = useState<Podcast | null>(null);
  const [relatedEpisodes, setRelatedEpisodes] = useState<PodcastEpisode[]>([]);
  const [isLoadingRelatedPreview, setIsLoadingRelatedPreview] = useState(false);
  const [isSubscribingRelated, setIsSubscribingRelated] = useState(false);

  React.useEffect(() => {
    setOverridePodcastId(null);
    setRelatedTarget(null);
    setRelatedPodcast(null);
    setRelatedEpisodes([]);
  }, [podcastId]);

  const effectiveId = overridePodcastId || podcastId;
  const selectedSubscribed = effectiveId
    ? podcasts.find((p) => p.id === effectiveId) || null
    : null;

  const activePodcast = relatedPodcast || selectedSubscribed;
  const isRelatedSubscribed = relatedTarget
    ? podcasts.some((p) => normUrl(p.feedUrl) === normUrl(relatedTarget.feedUrl))
    : true;

  const handleSelectRelated = async (item: PodcastSearchResult) => {
    const existing = podcasts.find((p) => normUrl(p.feedUrl) === normUrl(item.feedUrl));
    if (existing) {
      setRelatedTarget(null);
      setRelatedPodcast(null);
      setRelatedEpisodes([]);
      setOverridePodcastId(existing.id);
      return;
    }

    setRelatedTarget(item);
    setRelatedEpisodes([]);
    setRelatedPodcast({
      id: item.id,
      title: item.title,
      author: item.author,
      feedUrl: item.feedUrl,
      artworkUrl: item.artworkUrl,
      description: item.description,
      source: item.sources.includes('apple') ? 'apple' : 'spreaker',
    });
    setIsLoadingRelatedPreview(true);
    try {
      const parsed = await fetchPodcastFeed(item.feedUrl, {
        id: item.id,
        title: item.title,
        author: item.author,
        artworkUrl: item.artworkUrl,
        description: item.description,
        source: item.sources.includes('apple') ? 'apple' : 'spreaker',
      });
      setRelatedPodcast(parsed.podcast);
      setRelatedEpisodes(parsed.episodes.slice(0, 10));
    } catch {
      // keep stub info
    } finally {
      setIsLoadingRelatedPreview(false);
    }
  };

  const handleSubscribeRelated = async () => {
    if (!relatedTarget || !onAddPodcast || isRelatedSubscribed || isSubscribingRelated) return;
    setIsSubscribingRelated(true);
    try {
      await onAddPodcast({
        feedUrl: relatedTarget.feedUrl,
        title: relatedPodcast?.title || relatedTarget.title,
        author: relatedPodcast?.author || relatedTarget.author,
        artworkUrl: relatedPodcast?.artworkUrl || relatedTarget.artworkUrl,
        description: relatedPodcast?.description || relatedTarget.description,
        source: relatedTarget.sources.includes('apple') ? 'apple' : 'spreaker',
      });
      setRelatedTarget(null);
      setRelatedPodcast(null);
      setRelatedEpisodes([]);
    } finally {
      setIsSubscribingRelated(false);
    }
  };

  return (
    <PodcastInfoModal
      podcast={activePodcast}
      episodes={relatedPodcast ? relatedEpisodes : episodes}
      subscribedPodcasts={podcasts}
      mode={relatedPodcast ? 'discover' : 'subscribed'}
      isSubscribed={relatedPodcast ? isRelatedSubscribed : true}
      isSubscribing={isSubscribingRelated}
      isLoadingPreview={relatedPodcast ? isLoadingRelatedPreview : false}
      onClose={() => {
        setOverridePodcastId(null);
        setRelatedTarget(null);
        setRelatedPodcast(null);
        setRelatedEpisodes([]);
        onClose();
      }}
      onRemovePodcast={(id) => {
        onRemovePodcast(id);
        onClose();
      }}
      onSubscribe={handleSubscribeRelated}
      onSelectRelated={handleSelectRelated}
      onOpenWebUrl={onOpenWebUrl}
      onSelectEpisode={(ep) => {
        onClose();
        onSelectEpisode?.(ep);
      }}
    />
  );
};

