import React, { useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  AlertCircle,
  ArrowLeft,
  Calendar,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ChevronUp,
  Clock,
  Code,
  Copy,
  Database,
  Download,
  ExternalLink,
  FileText,
  Info,
  LayoutList,
  MessageSquare,
  Plus,
  RefreshCw,
  Search,
  ShieldCheck,
  Sliders,
  Terminal,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import { AppSettings, Article, Feed, RedditPost, Subreddit } from '../types';
import { downloadFile, exportJsonBackup, exportOpml, parseOpml } from '../utils/backupEngine';
import { proxyFetch } from '../services/rssEngine';
import { ConsoleLogsModal } from './ConsoleLogsModal';

interface SettingsModalProps {
  isOpen: boolean;
  onClose: () => void;
  settings: AppSettings;
  onUpdateSettings: (updater: (prev: AppSettings) => AppSettings) => void;
  feeds: Feed[];
  articles: Article[];
  subreddits: Subreddit[];
  redditPosts: RedditPost[];
  onAddFeedClick: () => void;
  onAddSubredditClick: () => void;
  onUpdateFeed: (feedId: string, title: string, feedUrl: string) => void;
  onRemoveFeed: (feedId: string) => void;
  onRemoveSubreddit: (subredditId: string, name: string) => void;
  onImportOpmlFeeds: (imported: { title: string; feedUrl: string; link: string }[], replace: boolean) => void;
  onImportJsonBackup: (data: any, replace: boolean) => void;
  errorLogs: string[];
  onClearErrorLogs: () => void;
}

type TabType = 'main' | 'general' | 'subscriptions' | 'retention' | 'about';

export function SettingsModal({
  isOpen,
  onClose,
  settings,
  onUpdateSettings,
  feeds,
  articles,
  subreddits,
  redditPosts,
  onAddFeedClick,
  onAddSubredditClick,
  onUpdateFeed,
  onRemoveFeed,
  onRemoveSubreddit,
  onImportOpmlFeeds,
  onImportJsonBackup,
  errorLogs,
  onClearErrorLogs,
}: SettingsModalProps) {
  const [activeTab, setActiveTab] = useState<TabType>('main');
  const [selectedFeedId, setSelectedFeedId] = useState<string | null>(null);
  const [editTitle, setEditTitle] = useState('');
  const [editUrl, setEditUrl] = useState('');
  const [isConfirmingDelete, setIsConfirmingDelete] = useState(false);

  const [expandedArticles, setExpandedArticles] = useState(true);
  const [expandedSubreddits, setExpandedSubreddits] = useState(true);

  const [importFlowState, setImportFlowState] = useState<'none' | 'menu' | 'mode_opml' | 'mode_json'>('none');
  const [exportFlowState, setExportFlowState] = useState<'none' | 'menu'>('none');
  const fileInputRef = useRef<HTMLInputElement>(null);
  const jsonInputRef = useRef<HTMLInputElement>(null);
  const [pendingReplace, setPendingReplace] = useState(false);

  const [showXml, setShowXml] = useState(false);
  const [xmlContent, setXmlContent] = useState<string | null>(null);
  const [isXmlLoading, setIsXmlLoading] = useState(false);
  const [xmlError, setXmlError] = useState<string | null>(null);
  const [xmlSearch, setXmlSearch] = useState('');
  const [xmlCopied, setXmlCopied] = useState(false);

  const [isConsoleLogsOpen, setIsConsoleLogsOpen] = useState(false);
  const [isCheckingUpdate, setIsCheckingUpdate] = useState(false);
  const [updateInfo, setUpdateInfo] = useState<{ hasUpdate: boolean; version?: string } | null>(null);

  const selectedFeed = useMemo(() => feeds.find((f) => f.id === selectedFeedId), [feeds, selectedFeedId]);

  const articlesByFeed = useMemo(() => {
    const map = new Map<string, { count: number; latest: number }>();
    for (const art of articles) {
      const cur = map.get(art.feedId) || { count: 0, latest: 0 };
      map.set(art.feedId, {
        count: cur.count + 1,
        latest: Math.max(cur.latest, art.pubDate),
      });
    }
    return map;
  }, [articles]);

  const getFeedHealth = (feed: Feed) => {
    const stats = articlesByFeed.get(feed.id);
    const isError = feed.lastRefreshStatus === 'error' || Boolean(feed.error);
    const count = stats?.count || (feed.lastArticleDate ? 1 : 0);
    const latest = stats?.latest || feed.lastArticleDate || null;

    if (isError) {
      return {
        color: 'bg-red-500',
        latest,
        isError: true,
        motivation: feed.error || "Il feed non è raggiungibile o ha generato un errore.",
      };
    }
    if (count === 0 && !latest) {
      return {
        color: 'bg-red-500',
        latest: null,
        isError: true,
        motivation: 'Nessun articolo trovato per questo feed.',
      };
    }
    if (latest) {
      const oneWeekAgo = Date.now() - 7 * 24 * 60 * 60 * 1000;
      if (latest >= oneWeekAgo) {
        return { color: 'bg-green-500', latest, isError: false };
      }
      return {
        color: 'bg-yellow-500',
        latest,
        isError: false,
        motivation: 'Il feed non viene aggiornato da più di una settimana.',
      };
    }
    return { color: 'bg-red-500', latest: null, isError: true, motivation: 'Nessun dato registrato.' };
  };

  const handleViewXml = async () => {
    if (!selectedFeed) return;
    setShowXml(true);
    setIsXmlLoading(true);
    setXmlError(null);
    try {
      const res = await proxyFetch(editUrl || selectedFeed.feedUrl);
      setXmlContent(res.body);
    } catch (err: any) {
      setXmlError(err?.message || 'Impossibile caricare il file XML del feed.');
    } finally {
      setIsXmlLoading(false);
    }
  };

  const handleCopyXml = () => {
    if (!xmlContent) return;
    navigator.clipboard.writeText(xmlContent);
    setXmlCopied(true);
    setTimeout(() => setXmlCopied(false), 2000);
  };

  const handleOpmlFileChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = (event) => {
      const text = String(event.target?.result || '');
      try {
        const parsed = parseOpml(text);
        if (parsed.length === 0) throw new Error('Nessun feed trovato nel file OPML');
        onImportOpmlFeeds(parsed, pendingReplace);
        setImportFlowState('none');
      } catch (err: any) {
        alert(err?.message || 'Errore durante la lettura del file OPML');
      }
    };
    reader.readAsText(file);
    e.target.value = '';
  };

  const handleJsonFileChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = (event) => {
      const text = String(event.target?.result || '');
      try {
        const parsed = JSON.parse(text);
        onImportJsonBackup(parsed, pendingReplace);
        setImportFlowState('none');
      } catch {
        alert('File JSON non valido o corrotto');
      }
    };
    reader.readAsText(file);
    e.target.value = '';
  };

  const handleCheckUpdates = async () => {
    setIsCheckingUpdate(true);
    try {
      const res = await fetch('https://api.github.com/repos/malamoffo/flusso/releases/latest');
      if (res.ok) {
        const data = await res.json();
        const tag = String(data.tag_name || '1.1.0').replace(/^v/, '');
        setUpdateInfo({ hasUpdate: false, version: tag });
      } else {
        setUpdateInfo({ hasUpdate: false });
      }
    } catch {
      setUpdateInfo({ hasUpdate: false });
    } finally {
      setIsCheckingUpdate(false);
    }
  };

  const accentColor = settings.themeColor || '#4F46E5';
  const swatches = ['#4F46E5', '#2563EB', '#9333EA', '#059669', '#E11D48'];

  return (
    <AnimatePresence>
      {isOpen && (
        <div className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/60 backdrop-blur-md">
          <motion.div
            initial={{ y: '100%', opacity: 0 }}
            animate={{ y: 0, opacity: 1 }}
            exit={{ y: '100%', opacity: 0 }}
            transition={{ type: 'spring', damping: 25, stiffness: 220 }}
            className="w-full max-w-lg max-h-[90vh] bg-zinc-950/95 border-t sm:border border-white/10 rounded-t-[28px] sm:rounded-[28px] flex flex-col overflow-hidden shadow-2xl backdrop-blur-2xl text-white"
          >
            {/* Header */}
            <div className="sticky top-0 z-20 flex items-center justify-between p-5 border-b border-white/5 bg-zinc-950/90 backdrop-blur-xl shrink-0">
              <div className="flex items-center gap-3">
                {(activeTab !== 'main' || selectedFeed) && (
                  <button
                    onClick={() => {
                      if (showXml) {
                        setShowXml(false);
                      } else if (selectedFeed) {
                        setSelectedFeedId(null);
                        setIsConfirmingDelete(false);
                      } else {
                        setActiveTab('main');
                      }
                    }}
                    className="p-1.5 rounded-full hover:bg-white/10 text-gray-300 cursor-pointer"
                    aria-label="Back"
                  >
                    <ArrowLeft className="w-5 h-5" />
                  </button>
                )}
                <h2 className="text-xl font-bold text-white">
                  {selectedFeed
                    ? showXml
                      ? 'Feed XML Code'
                      : 'Feed Details'
                    : activeTab === 'main'
                      ? 'Settings'
                      : activeTab === 'general'
                        ? 'General'
                        : activeTab === 'subscriptions'
                          ? 'Subscriptions'
                          : activeTab === 'retention'
                            ? 'Retention'
                            : 'About flusso2'}
                </h2>
              </div>
              <button
                onClick={() => {
                  if (showXml) setShowXml(false);
                  if (selectedFeed) setSelectedFeedId(null);
                  onClose();
                }}
                className="p-2 rounded-full bg-white/5 hover:bg-white/10 text-gray-300 cursor-pointer"
                aria-label="Close"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            {/* Hidden File Inputs */}
            <input
              type="file"
              ref={fileInputRef}
              accept=".opml,.xml,text/xml"
              className="hidden"
              onChange={handleOpmlFileChange}
            />
            <input
              type="file"
              ref={jsonInputRef}
              accept=".json,application/json"
              className="hidden"
              onChange={handleJsonFileChange}
            />

            {/* Scrollable Body */}
            <div className="flex-1 overflow-y-auto p-5 space-y-5">
              {/* Selected Feed: XML Viewer */}
              {selectedFeed && showXml ? (
                <div className="space-y-4">
                  {isXmlLoading ? (
                    <div className="py-20 flex flex-col items-center justify-center gap-3 text-center">
                      <RefreshCw className="w-8 h-8 text-indigo-400 animate-spin" />
                      <p className="text-xs text-gray-400">Caricamento del file XML del feed...</p>
                    </div>
                  ) : xmlError ? (
                    <div className="p-6 rounded-2xl bg-red-500/10 border border-red-500/25 text-center space-y-3">
                      <AlertCircle className="w-8 h-8 text-red-400 mx-auto" />
                      <p className="text-sm font-semibold text-red-200">Errore di caricamento</p>
                      <p className="text-xs text-gray-400">{xmlError}</p>
                      <div className="flex gap-2 justify-center pt-2">
                        <button
                          onClick={handleViewXml}
                          className="px-4 py-2 bg-indigo-600 hover:bg-indigo-700 text-white rounded-xl text-xs font-semibold cursor-pointer"
                        >
                          Riprova
                        </button>
                        <button
                          onClick={() => setShowXml(false)}
                          className="px-4 py-2 bg-white/10 hover:bg-white/15 text-gray-300 rounded-xl text-xs font-semibold cursor-pointer"
                        >
                          Torna indietro
                        </button>
                      </div>
                    </div>
                  ) : (
                    <div className="space-y-3">
                      <div className="flex gap-2 items-center">
                        <div className="relative flex-1">
                          <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-gray-500" />
                          <input
                            type="text"
                            placeholder="Cerca nel codice XML..."
                            value={xmlSearch}
                            onChange={(e) => setXmlSearch(e.target.value)}
                            className="w-full pl-9 pr-3 py-2 bg-black border border-white/10 rounded-xl text-xs text-white outline-none focus:border-indigo-500"
                          />
                        </div>
                        <button
                          onClick={handleCopyXml}
                          className="px-3.5 py-2 bg-white/5 border border-white/10 rounded-xl text-indigo-400 text-xs font-semibold flex items-center gap-1.5 hover:bg-white/10 cursor-pointer"
                        >
                          {xmlCopied ? (
                            <>
                              <Check className="w-4 h-4 text-green-400" />
                              <span>Copiato!</span>
                            </>
                          ) : (
                            <>
                              <Copy className="w-4 h-4" />
                              <span>Copia</span>
                            </>
                          )}
                        </button>
                      </div>

                      <div className="max-h-[55vh] overflow-auto p-3.5 bg-black rounded-2xl border border-white/10 font-mono text-[11px] leading-relaxed">
                        {(xmlContent || '').split('\n').map((line, idx) => {
                          const hit = xmlSearch.trim() && line.toLowerCase().includes(xmlSearch.toLowerCase());
                          return (
                            <div
                              key={idx}
                              className={`flex gap-3 py-0.5 ${hit ? 'bg-indigo-600/25 px-1 rounded' : ''}`}
                            >
                              <span className="text-gray-600 select-none w-8 text-right shrink-0">
                                {idx + 1}
                              </span>
                              <pre className={`m-0 font-mono break-all whitespace-pre-wrap ${hit ? 'text-white' : 'text-gray-300'}`}>
                                {line}
                              </pre>
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  )}
                </div>
              ) : selectedFeed ? (
                /* Selected Feed: Details */
                <div className="space-y-4">
                  <div className="text-center mb-4">
                    <div className="flex items-center justify-center gap-2 mb-1.5">
                      <span className={`w-2.5 h-2.5 rounded-full ${getFeedHealth(selectedFeed).color}`} />
                      <h3 className="text-lg font-bold text-white">{selectedFeed.title}</h3>
                    </div>
                    {getFeedHealth(selectedFeed).latest && (
                      <div className="inline-flex items-center gap-1.5 text-xs text-indigo-400 bg-indigo-500/10 px-3 py-1 rounded-full border border-indigo-500/20">
                        <Calendar className="w-3 h-3" />
                        <span>
                          Last update: {new Date(getFeedHealth(selectedFeed).latest!).toLocaleString()}
                        </span>
                      </div>
                    )}
                  </div>

                  {getFeedHealth(selectedFeed).motivation && (
                    <div
                      className={`p-3.5 rounded-2xl border text-xs leading-relaxed flex items-start gap-2.5 ${
                        getFeedHealth(selectedFeed).isError
                          ? 'bg-red-500/10 border-red-500/20 text-red-200'
                          : 'bg-yellow-500/10 border-yellow-500/20 text-yellow-200'
                      }`}
                    >
                      <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                      <div>
                        <p className="font-bold uppercase tracking-wider text-[10px] mb-0.5">
                          {getFeedHealth(selectedFeed).isError ? 'Stato: Errore' : 'Stato: Attenzione'}
                        </p>
                        <p className="opacity-90">{getFeedHealth(selectedFeed).motivation}</p>
                      </div>
                    </div>
                  )}

                  <div>
                    <label className="block text-xs font-semibold text-gray-400 uppercase tracking-wider mb-1.5">
                      Title
                    </label>
                    <input
                      value={editTitle}
                      onChange={(e) => setEditTitle(e.target.value)}
                      className="w-full p-3 rounded-xl border border-white/10 bg-black text-white text-sm outline-none focus:border-indigo-500"
                    />
                  </div>

                  <div>
                    <label className="block text-xs font-semibold text-gray-400 uppercase tracking-wider mb-1.5">
                      URL
                    </label>
                    <input
                      value={editUrl}
                      onChange={(e) => setEditUrl(e.target.value)}
                      className="w-full p-3 rounded-xl border border-white/10 bg-black text-white text-sm outline-none focus:border-indigo-500"
                    />
                  </div>

                  <button
                    type="button"
                    onClick={handleViewXml}
                    className="w-full p-3 rounded-xl bg-white/5 hover:bg-white/10 border border-white/10 text-indigo-300 font-semibold text-xs flex items-center justify-center gap-2 cursor-pointer transition-colors"
                  >
                    <Code className="w-4 h-4" />
                    Visualizza XML del feed
                  </button>

                  <div className="flex gap-2.5">
                    <button
                      onClick={() => {
                        onUpdateFeed(selectedFeed.id, editTitle, editUrl);
                        setSelectedFeedId(null);
                      }}
                      className="flex-1 py-3 bg-indigo-600 hover:bg-indigo-700 text-white rounded-xl text-sm font-semibold cursor-pointer"
                    >
                      Save Changes
                    </button>
                    {selectedFeed.link && (
                      <a
                        href={selectedFeed.link}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="p-3 bg-white/5 hover:bg-white/10 rounded-xl flex items-center justify-center text-gray-300 hover:text-white border border-white/10"
                        title="Go to source"
                      >
                        <ExternalLink className="w-5 h-5" />
                      </a>
                    )}
                  </div>

                  <button
                    onClick={() => {
                      if (isConfirmingDelete) {
                        onRemoveFeed(selectedFeed.id);
                        setSelectedFeedId(null);
                        setIsConfirmingDelete(false);
                      } else {
                        setIsConfirmingDelete(true);
                      }
                    }}
                    className={`w-full py-3 rounded-xl font-semibold text-xs transition-colors cursor-pointer flex items-center justify-center gap-2 ${
                      isConfirmingDelete
                        ? 'bg-red-600 hover:bg-red-700 text-white'
                        : 'bg-red-500/10 text-red-400 hover:bg-red-500/20'
                    }`}
                  >
                    <Trash2 className="w-4 h-4" />
                    {isConfirmingDelete ? 'Confirm Removal' : 'Remove Feed'}
                  </button>
                  {isConfirmingDelete && (
                    <p className="text-[10px] text-center text-red-400 animate-pulse font-bold tracking-wider uppercase">
                      Tap again to permanently delete
                    </p>
                  )}
                </div>
              ) : activeTab === 'main' ? (
                /* Main Menu */
                <div className="space-y-3">
                  <button
                    onClick={() => setActiveTab('subscriptions')}
                    className="w-full flex items-center justify-between p-4 rounded-2xl bg-white/5 hover:bg-white/10 border border-white/5 transition-colors cursor-pointer"
                  >
                    <div className="flex items-center gap-3.5">
                      <LayoutList className="w-5 h-5 text-indigo-400" />
                      <div className="text-left">
                        <p className="font-semibold text-sm text-white">Subscriptions</p>
                        <p className="text-xs text-gray-400">
                          {feeds.length} feed RSS · {subreddits.length} subreddit · OPML/JSON
                        </p>
                      </div>
                    </div>
                    <ChevronRight className="w-5 h-5 text-gray-500" />
                  </button>

                  <button
                    onClick={() => setActiveTab('general')}
                    className="w-full flex items-center justify-between p-4 rounded-2xl bg-white/5 hover:bg-white/10 border border-white/5 transition-colors cursor-pointer"
                  >
                    <div className="flex items-center gap-3.5">
                      <Sliders className="w-5 h-5 text-indigo-400" />
                      <div className="text-left">
                        <p className="font-semibold text-sm text-white">General</p>
                        <p className="text-xs text-gray-400">
                          OLED Pure Black, colore accento, font, gesti swipe
                        </p>
                      </div>
                    </div>
                    <ChevronRight className="w-5 h-5 text-gray-500" />
                  </button>

                  <button
                    onClick={() => setActiveTab('retention')}
                    className="w-full flex items-center justify-between p-4 rounded-2xl bg-white/5 hover:bg-white/10 border border-white/5 transition-colors cursor-pointer"
                  >
                    <div className="flex items-center gap-3.5">
                      <Clock className="w-5 h-5 text-indigo-400" />
                      <div className="text-left">
                        <p className="font-semibold text-sm text-white">Retention</p>
                        <p className="text-xs text-gray-400">
                          Pulizia automatica ({settings.articleRetentionDays} giorni)
                        </p>
                      </div>
                    </div>
                    <ChevronRight className="w-5 h-5 text-gray-500" />
                  </button>

                  <button
                    onClick={() => setActiveTab('about')}
                    className="w-full flex items-center justify-between p-4 rounded-2xl bg-white/5 hover:bg-white/10 border border-white/5 transition-colors cursor-pointer"
                  >
                    <div className="flex items-center gap-3.5">
                      <Info className="w-5 h-5 text-indigo-400" />
                      <div className="text-left">
                        <p className="font-semibold text-sm text-white">About flusso2</p>
                        <p className="text-xs text-gray-400">Versione 1.1.0, update check e console log</p>
                      </div>
                    </div>
                    <ChevronRight className="w-5 h-5 text-gray-500" />
                  </button>
                </div>
              ) : activeTab === 'general' ? (
                /* General Settings */
                <div className="space-y-6">
                  {/* Pure Black OLED */}
                  <div className="flex items-center justify-between p-4 rounded-2xl bg-white/5 border border-white/5">
                    <div>
                      <p className="text-sm font-semibold text-white">Pure Black (OLED)</p>
                      <p className="text-xs text-gray-400 mt-0.5">
                        Sfondo nero assoluto #000000 per display AMOLED
                      </p>
                    </div>
                    <button
                      onClick={() =>
                        onUpdateSettings((prev) => ({ ...prev, pureBlack: !prev.pureBlack }))
                      }
                      className={`w-12 h-7 rounded-full p-1 transition-colors cursor-pointer ${
                        settings.pureBlack ? 'bg-indigo-600' : 'bg-gray-800'
                      }`}
                    >
                      <div
                        className={`w-5 h-5 rounded-full bg-white transition-transform ${
                          settings.pureBlack ? 'translate-x-5' : 'translate-x-0'
                        }`}
                      />
                    </button>
                  </div>

                  {/* Accent Color */}
                  <div>
                    <label className="block text-xs font-bold uppercase tracking-wider text-gray-400 mb-2.5">
                      Accent Color
                    </label>
                    <div className="flex gap-3">
                      {swatches.map((hex) => (
                        <button
                          key={hex}
                          onClick={() => onUpdateSettings((prev) => ({ ...prev, themeColor: hex }))}
                          className={`w-10 h-10 rounded-full cursor-pointer transition-transform ${
                            settings.themeColor.toLowerCase() === hex.toLowerCase()
                              ? 'scale-110 ring-2 ring-white ring-offset-2 ring-offset-black'
                              : 'opacity-80 hover:opacity-100'
                          }`}
                          style={{ backgroundColor: hex }}
                        />
                      ))}
                    </div>
                  </div>

                  {/* Font Size */}
                  <div>
                    <label className="block text-xs font-bold uppercase tracking-wider text-gray-400 mb-2.5">
                      Font Size
                    </label>
                    <div className="grid grid-cols-2 gap-2.5">
                      {(['medium', 'large'] as const).map((size) => (
                        <button
                          key={size}
                          onClick={() => onUpdateSettings((prev) => ({ ...prev, fontSize: size }))}
                          className={`p-3 rounded-xl border text-xs font-semibold capitalize cursor-pointer transition-all ${
                            settings.fontSize === size
                              ? 'bg-indigo-600/25 border-indigo-500 text-white shadow-lg shadow-indigo-500/20'
                              : 'bg-white/5 border-white/5 text-gray-400 hover:text-white'
                          }`}
                        >
                          {size} {size === 'large' ? '(Default)' : ''}
                        </button>
                      ))}
                    </div>
                  </div>

                  {/* Swipe Gestures */}
                  <div className="space-y-3">
                    <label className="block text-xs font-bold uppercase tracking-wider text-gray-400">
                      Swipe Gestures
                    </label>
                    <div>
                      <p className="text-xs text-gray-400 mb-1.5">Swipe Left Action</p>
                      <div className="grid grid-cols-3 gap-2">
                        {(['toggleFavorite', 'remove', 'none'] as const).map((action) => (
                          <button
                            key={`left-${action}`}
                            onClick={() =>
                              onUpdateSettings((prev) => ({ ...prev, swipeLeftAction: action }))
                            }
                            className={`p-2.5 rounded-xl border text-[11px] font-semibold cursor-pointer ${
                              settings.swipeLeftAction === action
                                ? 'bg-indigo-600/25 border-indigo-500 text-white'
                                : 'bg-white/5 border-white/5 text-gray-400 hover:text-white'
                            }`}
                          >
                            {action === 'toggleFavorite' ? 'Preferiti' : action === 'remove' ? 'Rimuovi' : 'Nessuna'}
                          </button>
                        ))}
                      </div>
                    </div>
                    <div>
                      <p className="text-xs text-gray-400 mb-1.5">Swipe Right Action</p>
                      <div className="grid grid-cols-3 gap-2">
                        {(['toggleFavorite', 'remove', 'none'] as const).map((action) => (
                          <button
                            key={`right-${action}`}
                            onClick={() =>
                              onUpdateSettings((prev) => ({ ...prev, swipeRightAction: action }))
                            }
                            className={`p-2.5 rounded-xl border text-[11px] font-semibold cursor-pointer ${
                              settings.swipeRightAction === action
                                ? 'bg-indigo-600/25 border-indigo-500 text-white'
                                : 'bg-white/5 border-white/5 text-gray-400 hover:text-white'
                            }`}
                          >
                            {action === 'toggleFavorite' ? 'Preferiti' : action === 'remove' ? 'Rimuovi' : 'Nessuna'}
                          </button>
                        ))}
                      </div>
                    </div>
                  </div>
                </div>
              ) : activeTab === 'retention' ? (
                /* Retention Settings */
                <div className="space-y-4">
                  <label className="block text-xs font-bold uppercase tracking-wider text-gray-400">
                    Data Retention
                  </label>
                  <div className="space-y-2">
                    {[3, 7, 14, 30].map((days) => (
                      <button
                        key={days}
                        onClick={() =>
                          onUpdateSettings((prev) => ({
                            ...prev,
                            articleRetentionDays: days,
                            redditRetentionDays: days,
                          }))
                        }
                        className={`w-full flex items-center justify-between p-4 rounded-2xl border transition-all cursor-pointer ${
                          settings.articleRetentionDays === days
                            ? 'bg-indigo-600/25 border-indigo-500 text-white shadow-lg shadow-indigo-500/15'
                            : 'bg-white/5 border-white/5 text-gray-300 hover:bg-white/10'
                        }`}
                      >
                        <span className="font-semibold text-sm">
                          {days} Days {days === 3 ? '(Default)' : ''}
                        </span>
                        {settings.articleRetentionDays === days && (
                          <CheckCircle2 className="w-5 h-5 text-indigo-400" />
                        )}
                      </button>
                    ))}
                  </div>
                  <p className="text-xs text-gray-400 leading-relaxed pt-2">
                    Gli articoli non salvati nei preferiti e più vecchi del periodo di retention vengono rimossi
                    automaticamente per mantenere l'app scattante e leggera.
                  </p>
                </div>
              ) : activeTab === 'subscriptions' ? (
                /* Subscriptions Tab */
                <div className="space-y-5">
                  <div className="grid grid-cols-2 gap-2.5">
                    <button
                      onClick={onAddFeedClick}
                      className="py-3 px-3 rounded-2xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer shadow-lg shadow-blue-500/20"
                    >
                      <Plus className="w-4 h-4" /> Feed RSS
                    </button>
                    <button
                      onClick={onAddSubredditClick}
                      className="py-3 px-3 rounded-2xl bg-purple-600 hover:bg-purple-700 text-white text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer shadow-lg shadow-purple-500/20"
                    >
                      <Plus className="w-4 h-4" /> Subreddit
                    </button>
                  </div>

                  {/* Articles Section Accordion */}
                  <div className="border border-white/10 rounded-2xl overflow-hidden bg-black">
                    <button
                      onClick={() => setExpandedArticles((prev) => !prev)}
                      className="w-full flex items-center justify-between p-4 bg-white/5 hover:bg-white/10 transition-colors cursor-pointer"
                    >
                      <span className="text-xs font-bold uppercase tracking-wider text-gray-300 flex items-center gap-2">
                        <FileText className="w-4 h-4" /> Articles ({feeds.length})
                      </span>
                      {expandedArticles ? <ChevronUp className="w-4 h-4 text-gray-500" /> : <ChevronDown className="w-4 h-4 text-gray-500" />}
                    </button>
                    {expandedArticles && (
                      <div className="p-2 space-y-1">
                        {feeds.length === 0 ? (
                          <p className="p-4 text-center text-xs text-gray-500">Nessun feed RSS aggiunto.</p>
                        ) : (
                          feeds.map((feed) => {
                            const health = getFeedHealth(feed);
                            return (
                              <div
                                key={feed.id}
                                onClick={() => {
                                  setSelectedFeedId(feed.id);
                                  setEditTitle(feed.title);
                                  setEditUrl(feed.feedUrl);
                                  setIsConfirmingDelete(false);
                                  setShowXml(false);
                                }}
                                className="flex items-center justify-between p-3 rounded-xl hover:bg-white/5 transition-colors cursor-pointer"
                              >
                                <div className="min-w-0 flex-1 pr-3">
                                  <p className="text-sm font-medium text-white truncate">{feed.title}</p>
                                  <p className="text-[11px] text-gray-400 mt-0.5">
                                    {health.latest
                                      ? `Last update: ${new Date(health.latest).toLocaleDateString()} ${new Date(
                                          health.latest
                                        ).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
                                      : 'No articles found'}
                                  </p>
                                </div>
                                <span className={`w-2 h-2 rounded-full ${health.color} shrink-0`} />
                              </div>
                            );
                          })
                        )}
                      </div>
                    )}
                  </div>

                  {/* Subreddits Section Accordion */}
                  <div className="border border-white/10 rounded-2xl overflow-hidden bg-black">
                    <button
                      onClick={() => setExpandedSubreddits((prev) => !prev)}
                      className="w-full flex items-center justify-between p-4 bg-white/5 hover:bg-white/10 transition-colors cursor-pointer"
                    >
                      <span className="text-xs font-bold uppercase tracking-wider text-gray-300 flex items-center gap-2">
                        <MessageSquare className="w-4 h-4" /> Subreddits ({subreddits.length})
                      </span>
                      {expandedSubreddits ? <ChevronUp className="w-4 h-4 text-gray-500" /> : <ChevronDown className="w-4 h-4 text-gray-500" />}
                    </button>
                    {expandedSubreddits && (
                      <div className="p-2 space-y-1">
                        {subreddits.length === 0 ? (
                          <p className="p-4 text-center text-xs text-gray-500">Nessun subreddit aggiunto.</p>
                        ) : (
                          subreddits.map((sub) => (
                            <div
                              key={sub.id}
                              className="flex items-center justify-between p-2.5 rounded-xl hover:bg-white/5 transition-colors"
                            >
                              <div className="flex items-center gap-2.5 min-w-0">
                                {sub.iconUrl ? (
                                  <img
                                    src={sub.iconUrl}
                                    alt=""
                                    className="w-6 h-6 rounded-full object-cover shrink-0"
                                  />
                                ) : (
                                  <div className="w-6 h-6 rounded-full bg-purple-500/20 text-purple-400 flex items-center justify-center text-[10px] font-bold">
                                    r/
                                  </div>
                                )}
                                <span className="text-sm font-medium text-white truncate">r/{sub.name}</span>
                              </div>
                              <button
                                onClick={() => onRemoveSubreddit(sub.id, sub.name)}
                                className="p-1.5 text-gray-500 hover:text-red-400 cursor-pointer transition-colors"
                              >
                                <Trash2 className="w-4 h-4" />
                              </button>
                            </div>
                          ))
                        )}
                      </div>
                    )}
                  </div>

                  {/* Import Flow */}
                  {importFlowState === 'none' ? (
                    <button
                      onClick={() => setImportFlowState('menu')}
                      className="w-full flex items-center justify-center gap-2 p-3.5 rounded-2xl bg-indigo-900/20 text-indigo-200 hover:bg-indigo-900/35 border border-indigo-500/25 transition-colors font-medium text-sm cursor-pointer"
                    >
                      <Upload className="w-4 h-4" />
                      Import Subscriptions
                    </button>
                  ) : importFlowState === 'menu' ? (
                    <div className="p-4 rounded-2xl bg-indigo-900/15 border border-indigo-500/25 space-y-3">
                      <p className="text-xs text-center text-indigo-200 font-medium">Choose import format:</p>
                      <div className="grid grid-cols-2 gap-2">
                        <button
                          onClick={() => {
                            if (feeds.length > 0) {
                              setImportFlowState('mode_opml');
                            } else {
                              setPendingReplace(false);
                              fileInputRef.current?.click();
                            }
                          }}
                          className="flex flex-col items-center p-3 rounded-xl bg-indigo-950/40 text-indigo-400 border border-indigo-500/25 hover:bg-indigo-900/30 cursor-pointer"
                        >
                          <FileText className="w-4 h-4 mb-1" />
                          <span className="text-[10px] font-bold uppercase tracking-wider text-center">
                            OPML<br />(Only RSS)
                          </span>
                        </button>
                        <button
                          onClick={() => {
                            if (feeds.length > 0 || subreddits.length > 0) {
                              setImportFlowState('mode_json');
                            } else {
                              setPendingReplace(false);
                              jsonInputRef.current?.click();
                            }
                          }}
                          className="flex flex-col items-center p-3 rounded-xl bg-indigo-950/40 text-indigo-400 border border-indigo-500/25 hover:bg-indigo-900/30 cursor-pointer"
                        >
                          <Database className="w-4 h-4 mb-1" />
                          <span className="text-[10px] font-bold uppercase tracking-wider text-center">
                            JSON<br />(Everything)
                          </span>
                        </button>
                      </div>
                      <button
                        onClick={() => setImportFlowState('none')}
                        className="w-full py-1 text-xs text-gray-500 hover:text-gray-400 cursor-pointer"
                      >
                        Cancel
                      </button>
                    </div>
                  ) : (
                    <div className="p-4 rounded-2xl bg-indigo-900/15 border border-indigo-500/25 space-y-3">
                      <p className="text-xs text-center text-indigo-200 font-medium">You have existing subscriptions.</p>
                      <div className="grid grid-cols-2 gap-2">
                        <button
                          onClick={() => {
                            setPendingReplace(true);
                            if (importFlowState === 'mode_opml') fileInputRef.current?.click();
                            else jsonInputRef.current?.click();
                          }}
                          className="flex flex-col items-center p-3 rounded-xl bg-red-950/30 text-red-400 border border-red-500/25 hover:bg-red-950/50 cursor-pointer"
                        >
                          <Trash2 className="w-4 h-4 mb-1" />
                          <span className="text-[10px] font-bold uppercase tracking-wider">Replace All</span>
                        </button>
                        <button
                          onClick={() => {
                            setPendingReplace(false);
                            if (importFlowState === 'mode_opml') fileInputRef.current?.click();
                            else jsonInputRef.current?.click();
                          }}
                          className="flex flex-col items-center p-3 rounded-xl bg-indigo-950/40 text-indigo-400 border border-indigo-500/25 hover:bg-indigo-900/30 cursor-pointer"
                        >
                          <Plus className="w-4 h-4 mb-1" />
                          <span className="text-[10px] font-bold uppercase tracking-wider">Add to List</span>
                        </button>
                      </div>
                      <button
                        onClick={() => setImportFlowState('menu')}
                        className="w-full py-1 text-xs text-gray-500 hover:text-gray-400 cursor-pointer"
                      >
                        Back
                      </button>
                    </div>
                  )}

                  {/* Export Flow */}
                  {exportFlowState === 'none' ? (
                    <button
                      onClick={() => setExportFlowState('menu')}
                      className="w-full flex items-center justify-center gap-2 p-3.5 rounded-2xl bg-indigo-900/20 text-indigo-200 hover:bg-indigo-900/35 border border-indigo-500/25 transition-colors font-medium text-sm cursor-pointer"
                    >
                      <Download className="w-4 h-4" />
                      Export Subscriptions
                    </button>
                  ) : (
                    <div className="p-4 rounded-2xl bg-indigo-900/15 border border-indigo-500/25 space-y-3">
                      <p className="text-xs text-center text-indigo-200 font-medium">Choose export format:</p>
                      <div className="grid grid-cols-2 gap-2">
                        <button
                          onClick={() => {
                            const opml = exportOpml(feeds);
                            downloadFile(opml, 'flusso2-subscriptions.opml', 'text/xml');
                            setExportFlowState('none');
                          }}
                          className="flex flex-col items-center p-3 rounded-xl bg-indigo-600/40 text-white hover:bg-indigo-600/60 cursor-pointer"
                        >
                          <FileText className="w-4 h-4 mb-1" />
                          <span className="text-[10px] font-bold uppercase tracking-wider text-center">
                            OPML<br />(Only RSS)
                          </span>
                        </button>
                        <button
                          onClick={() => {
                            const json = exportJsonBackup({ feeds, articles, subreddits, redditPosts, settings });
                            downloadFile(json, 'flusso2-backup.json', 'application/json');
                            setExportFlowState('none');
                          }}
                          className="flex flex-col items-center p-3 rounded-xl bg-indigo-600/40 text-white hover:bg-indigo-600/60 cursor-pointer"
                        >
                          <Database className="w-4 h-4 mb-1" />
                          <span className="text-[10px] font-bold uppercase tracking-wider text-center">
                            JSON<br />(Everything)
                          </span>
                        </button>
                      </div>
                      <button
                        onClick={() => setExportFlowState('none')}
                        className="w-full py-1 text-xs text-gray-500 hover:text-gray-400 cursor-pointer"
                      >
                        Cancel
                      </button>
                    </div>
                  )}
                </div>
              ) : (
                /* About Tab */
                <div className="space-y-6">
                  <div className="flex flex-col items-center text-center py-2">
                    <div
                      className="w-16 h-16 rounded-2xl flex items-center justify-center shadow-lg mb-3"
                      style={{ backgroundColor: accentColor }}
                    >
                      <RefreshCw className="w-8 h-8 text-white" />
                    </div>
                    <h3 className="text-xl font-bold text-white">flusso2</h3>
                    <p className="text-gray-400 text-[10px] uppercase font-bold tracking-widest mt-0.5">
                      Version 1.1.0
                    </p>
                  </div>

                  {/* Updates Card */}
                  <div className="space-y-3">
                    <button
                      onClick={handleCheckUpdates}
                      disabled={isCheckingUpdate}
                      className="w-full flex items-center justify-between p-4 rounded-2xl bg-white/5 hover:bg-white/10 border border-white/5 transition-colors cursor-pointer disabled:opacity-60"
                    >
                      <div className="flex items-center gap-3">
                        {isCheckingUpdate ? (
                          <RefreshCw className="w-5 h-5 text-indigo-400 animate-spin" />
                        ) : updateInfo ? (
                          <CheckCircle2 className="w-5 h-5 text-green-400" />
                        ) : (
                          <ShieldCheck className="w-5 h-5 text-gray-500" />
                        )}
                        <span className="text-sm font-medium text-white">
                          {isCheckingUpdate
                            ? 'Checking for updates...'
                            : updateInfo
                              ? 'App is up to date'
                              : 'Check for updates'}
                        </span>
                      </div>
                      <span className="text-xs text-gray-400">
                        {updateInfo ? 'Checked just now' : 'Manual check'}
                      </span>
                    </button>

                    <div className="p-4 rounded-2xl bg-white/5 border border-white/5 space-y-3">
                      <p className="text-sm font-semibold text-white">App Information</p>
                      <p className="text-xs text-gray-400 leading-relaxed">
                        flusso2 è un lettore RSS e Reddit mobile-first focalizzato su prestazioni, OLED Pure Black, Reader Mode completo con estrazione testo/immagini e backup OPML/JSON.
                      </p>
                      <button
                        onClick={() => setIsConsoleLogsOpen(true)}
                        className="w-full flex items-center justify-center gap-2 p-3 rounded-xl bg-black border border-white/10 text-gray-300 hover:text-white text-xs font-bold uppercase tracking-wider cursor-pointer"
                      >
                        <Terminal className="w-4 h-4 text-indigo-400" />
                        View Console Logs
                      </button>
                    </div>

                    {errorLogs.length > 0 && (
                      <div className="p-4 rounded-2xl bg-red-950/20 border border-red-500/20 space-y-2">
                        <div className="flex justify-between items-center">
                          <p className="text-xs font-bold text-red-400 flex items-center gap-1.5">
                            <AlertCircle className="w-4 h-4" /> Error Logs ({errorLogs.length})
                          </p>
                          <button
                            onClick={onClearErrorLogs}
                            className="text-[10px] font-bold uppercase tracking-widest text-red-500 hover:text-red-400 cursor-pointer"
                          >
                            Clear Logs
                          </button>
                        </div>
                        <div className="max-h-32 overflow-y-auto space-y-1 font-mono text-[10px] text-red-300/80">
                          {errorLogs.map((log, i) => (
                            <div key={i} className="border-b border-red-500/10 pb-1">
                              {log}
                            </div>
                          ))}
                        </div>
                      </div>
                    )}

                    <a
                      href="https://github.com/malamoffo/flusso"
                      target="_blank"
                      rel="noopener noreferrer"
                      className="w-full flex items-center justify-between p-4 rounded-2xl bg-white/5 hover:bg-white/10 border border-white/5 text-white transition-colors"
                    >
                      <span className="text-sm font-medium">GitHub Repository</span>
                      <ExternalLink className="w-4 h-4 opacity-50" />
                    </a>
                  </div>
                </div>
              )}
            </div>
          </motion.div>
        </div>
      )}

      {/* Embedded Console Logs Modal */}
      <ConsoleLogsModal
        isOpen={isConsoleLogsOpen}
        onClose={() => setIsConsoleLogsOpen(false)}
      />
    </AnimatePresence>
  );
}
