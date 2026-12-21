import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Check,
  ChevronDown,
  Flame,
  Inbox,
  MessageSquare,
  Plus,
  RefreshCw,
  Rss,
  Search,
  Settings,
  Star,
  Trash2,
  X,
} from 'lucide-react';
import { SectionGlow } from './components/SectionGlow';
import { RssArticleCard } from './components/RssArticleCard';
import { AddFeedDialog } from './components/AddFeedDialog';
import { AddSubredditDialog } from './components/AddSubredditDialog';
import { ImageViewer } from './components/ImageViewer';
import { InAppWebView } from './components/InAppWebView';
import { RedditPostCard } from './components/RedditPostCard';
import { RedditPostReader } from './components/RedditPostReader';
import { SettingsModal } from './components/SettingsModal';
import {
  discoverFeedUrl,
  parseRssOrAtom,
  proxyFetch,
  refreshAllFeedsClient,
} from './services/rssEngine';
import { fetchSubredditPosts, resolveSubreddit } from './services/redditEngine';
import { preloadImages } from './utils/imagePreloader';
import {
  AppSettings,
  Article,
  EvidenzaLevel,
  Feed,
  FlussoSection,
  RedditPost,
  RedditSort,
  RefreshProgress,
  Subreddit,
} from './types';

const SECTIONS: FlussoSection[] = ['saved', 'inbox', 'reddit'];
const STORAGE_FEEDS_KEY = 'flusso2_feeds_v1';
const STORAGE_ARTICLES_KEY = 'flusso2_articles_v1';
const STORAGE_SUBREDDITS_KEY = 'flusso2_subreddits_v1';
const STORAGE_REDDIT_POSTS_KEY = 'flusso2_reddit_posts_v1';
const STORAGE_SETTINGS_KEY = 'flusso2_settings_v1';

const defaultSettings: AppSettings = {
  swipeLeftAction: 'none',
  swipeRightAction: 'none',
  fontSize: 'large',
  refreshInterval: 0,
  themeColor: '#4F46E5',
  autoCheckUpdates: false,
  theme: 'dark',
  pureBlack: true,
  redditRetentionDays: 3,
  articleRetentionDays: 3,
};

function normalizeSettings(raw: Partial<AppSettings>): AppSettings {
  return {
    ...defaultSettings,
    ...raw,
    swipeLeftAction: 'none',
    swipeRightAction: 'none',
    fontSize: 'large',
    themeColor: '#4F46E5',
    pureBlack: true,
    redditRetentionDays: 3,
    articleRetentionDays: 3,
  };
}

function normalizeItemId(rawId: unknown): string {
  return typeof rawId === 'string' ? rawId.trim() : '';
}

function ensureUniqueFeeds(items: Feed[]): Feed[] {
  const seenIds = new Set<string>();
  const seenUrls = new Set<string>();
  const result: Feed[] = [];
  for (const item of items) {
    if (!item || typeof item !== 'object') continue;
    const urlKey = (item.feedUrl || '').trim().toLowerCase();
    if (urlKey && seenUrls.has(urlKey)) continue;
    if (urlKey) seenUrls.add(urlKey);
    const cleanId = normalizeItemId(item.id);
    const id = cleanId && !seenIds.has(cleanId) ? cleanId : crypto.randomUUID();
    seenIds.add(id);
    result.push(id === item.id ? item : { ...item, id });
  }
  return result;
}

function ensureUniqueArticles(items: Article[]): Article[] {
  const seenIds = new Set<string>();
  const seenLinks = new Set<string>();
  const result: Article[] = [];
  for (const item of items) {
    if (!item || typeof item !== 'object') continue;
    const linkKey = (item.link || '').trim();
    if (linkKey) {
      if (seenLinks.has(linkKey)) continue;
      seenLinks.add(linkKey);
    }
    const cleanId = normalizeItemId(item.id);
    const id = cleanId && !seenIds.has(cleanId) ? cleanId : crypto.randomUUID();
    seenIds.add(id);
    result.push(id === item.id ? item : { ...item, id });
  }
  return result;
}

function ensureUniqueSubreddits(items: Subreddit[]): Subreddit[] {
  const seenIds = new Set<string>();
  const seenNames = new Set<string>();
  const result: Subreddit[] = [];
  for (const item of items) {
    if (!item || typeof item !== 'object') continue;
    const nameKey = (item.name || '').trim().toLowerCase();
    if (nameKey && seenNames.has(nameKey)) continue;
    if (nameKey) seenNames.add(nameKey);
    const cleanId = normalizeItemId(item.id);
    const id = cleanId && !seenIds.has(cleanId) ? cleanId : crypto.randomUUID();
    seenIds.add(id);
    result.push(id === item.id ? item : { ...item, id });
  }
  return result;
}

function ensureUniqueRedditPosts(items: RedditPost[]): RedditPost[] {
  const seenIds = new Set<string>();
  const result: RedditPost[] = [];
  for (const item of items) {
    if (!item || typeof item !== 'object') continue;
    const cleanId = normalizeItemId(item.id);
    if (cleanId && seenIds.has(cleanId)) continue;
    const id = cleanId || crypto.randomUUID();
    seenIds.add(id);
    result.push(id === item.id ? item : { ...item, id });
  }
  return result;
}

function loadStored<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

export default function App() {
  const [filter, setFilter] = useState<FlussoSection>('inbox');
  const [inboxUnreadOnly, setInboxUnreadOnly] = useState(true);
  const [redditSort, setRedditSort] = useState<RedditSort>('hot');

  const [feeds, setFeeds] = useState<Feed[]>(() =>
    ensureUniqueFeeds(loadStored<Feed[]>(STORAGE_FEEDS_KEY, []))
  );
  const [articles, setArticles] = useState<Article[]>(() =>
    ensureUniqueArticles(loadStored<Article[]>(STORAGE_ARTICLES_KEY, []))
  );
  const [subreddits, setSubreddits] = useState<Subreddit[]>(() =>
    ensureUniqueSubreddits(loadStored<Subreddit[]>(STORAGE_SUBREDDITS_KEY, []))
  );
  const [redditPosts, setRedditPosts] = useState<RedditPost[]>(() =>
    ensureUniqueRedditPosts(loadStored<RedditPost[]>(STORAGE_REDDIT_POSTS_KEY, []))
  );
  const [settings, setSettings] = useState<AppSettings>(() =>
    normalizeSettings(loadStored<AppSettings>(STORAGE_SETTINGS_KEY, defaultSettings))
  );
  const [errorLogs, setErrorLogs] = useState<string[]>([]);

  const [isSearchOpen, setIsSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [sourceFilter, setSourceFilter] = useState<string>('all');
  const [subredditFilter, setSubredditFilter] = useState<string>('all');
  const [evidenzaFilter, setEvidenzaFilter] = useState<'all' | EvidenzaLevel>('all');

  const [isRefreshing, setIsRefreshing] = useState(false);
  const [isRedditRefreshing, setIsRedditRefreshing] = useState(false);
  const [isLoadingMoreReddit, setIsLoadingMoreReddit] = useState(false);
  const [redditError, setRedditError] = useState<string | null>(null);
  const [progress, setProgress] = useState<RefreshProgress | null>(null);
  const refreshAbortRef = useRef<AbortController | null>(null);
  const redditCursorsRef = useRef<Record<string, string | undefined>>({});

  const [isMarkAllReadOpen, setIsMarkAllReadOpen] = useState(false);
  const [isAddFeedOpen, setIsAddFeedOpen] = useState(false);
  const [isAddingFeed, setIsAddingFeed] = useState(false);
  const [addFeedError, setAddFeedError] = useState<string | null>(null);
  const [isAddSubredditOpen, setIsAddSubredditOpen] = useState(false);
  const [isAddingSubreddit, setIsAddingSubreddit] = useState(false);
  const [addSubredditError, setAddSubredditError] = useState<string | null>(null);
  const [isSettingsOpen, setIsSettingsOpen] = useState(false);
  const [headerScrolled, setHeaderScrolled] = useState(false);
  const [stickyUnreadIds, setStickyUnreadIds] = useState<Set<string>>(() => new Set());
  const [selectedArticleId, setSelectedArticleId] = useState<string | null>(null);
  const [selectedRedditPostId, setSelectedRedditPostId] = useState<string | null>(null);
  const [selectedImageUrl, setSelectedImageUrl] = useState<string | null>(null);
  const [webViewUrl, setWebViewUrl] = useState<string | null>(null);

  const carouselRef = useRef<HTMLDivElement>(null);
  const touchStartX = useRef(0);
  const touchStartY = useRef(0);
  const touchStartTime = useRef(0);
  const swipePhase = useRef<'none' | 'undecided' | 'horizontal' | 'vertical'>('none');
  const [isDragging, setIsDragging] = useState(false);
  const dragOffsetRef = useRef(0);

  const savedScrollRef = useRef<HTMLDivElement>(null);
  const inboxScrollRef = useRef<HTMLDivElement>(null);
  const redditScrollRef = useRef<HTMLDivElement>(null);
  const lastScrollTopRef = useRef(0);
  const [navBarVisible, setNavBarVisible] = useState(true);

  const inboxPullIndicatorRef = useRef<HTMLDivElement>(null);
  const redditPullIndicatorRef = useRef<HTMLDivElement>(null);
  const pullRef = useRef<{
    section: 'inbox' | 'reddit' | null;
    startX: number;
    startY: number;
    distance: number;
    active: boolean;
  }>({ section: null, startX: 0, startY: 0, distance: 0, active: false });

  const PULL_REFRESH_THRESHOLD = 64;

  const setPullIndicatorVisual = (section: 'inbox' | 'reddit', dist: number, animate: boolean) => {
    const el = section === 'inbox' ? inboxPullIndicatorRef.current : redditPullIndicatorRef.current;
    if (!el) return;
    const progress = Math.min(1, dist / PULL_REFRESH_THRESHOLD);
    el.style.transition = animate ? 'transform 220ms cubic-bezier(0.22,1,0.36,1), opacity 180ms ease' : 'none';
    el.style.opacity = dist > 2 ? progress.toFixed(3) : '0';
    el.style.transform = `translate3d(-50%, ${Math.round(dist)}px, 0) scale(${(0.75 + 0.25 * progress).toFixed(3)}) rotate(${Math.round(progress * 270)}deg)`;
  };

  const handlePullStart = (e: React.TouchEvent<HTMLDivElement>, section: 'inbox' | 'reddit') => {
    const el = e.currentTarget;
    if (el.scrollTop > 1) return;
    const isBusy = section === 'inbox' ? isRefreshing : isRedditRefreshing;
    if (isBusy) return;
    const touch = e.touches[0];
    pullRef.current = { section, startX: touch.clientX, startY: touch.clientY, distance: 0, active: false };
  };

  const handlePullMove = (e: React.TouchEvent<HTMLDivElement>, section: 'inbox' | 'reddit') => {
    const state = pullRef.current;
    if (state.section !== section) return;
    const el = e.currentTarget;
    if (el.scrollTop > 1 && !state.active) {
      state.section = null;
      return;
    }
    const touch = e.touches[0];
    const dy = touch.clientY - state.startY;
    const dx = touch.clientX - state.startX;
    if (!state.active) {
      if (dy > 8 && dy > Math.abs(dx) * 1.25 && el.scrollTop <= 1) {
        state.active = true;
      } else if (Math.abs(dx) > 10 || dy < -6) {
        state.section = null;
        return;
      } else {
        return;
      }
    }
    const damped = Math.max(0, Math.min(104, dy * 0.55));
    state.distance = damped;
    setPullIndicatorVisual(section, damped, false);
  };

  const handlePullEnd = (section: 'inbox' | 'reddit') => {
    const state = pullRef.current;
    if (state.section !== section) return;
    const shouldRefresh = state.active && state.distance >= PULL_REFRESH_THRESHOLD;
    pullRef.current = { section: null, startX: 0, startY: 0, distance: 0, active: false };
    setPullIndicatorVisual(section, 0, true);
    if (shouldRefresh) {
      if (section === 'inbox') {
        handleRefreshFeeds();
      } else {
        handleRefreshReddit();
      }
    }
  };

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_FEEDS_KEY, JSON.stringify(feeds));
    } catch {
      // ignore quota
    }
  }, [feeds]);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_ARTICLES_KEY, JSON.stringify(articles));
    } catch {
      // ignore quota
    }
  }, [articles]);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_SUBREDDITS_KEY, JSON.stringify(subreddits));
    } catch {
      // ignore quota
    }
  }, [subreddits]);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_REDDIT_POSTS_KEY, JSON.stringify(redditPosts));
    } catch {
      // ignore quota
    }
  }, [redditPosts]);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_SETTINGS_KEY, JSON.stringify(settings));
    } catch {
      // ignore quota
    }
  }, [settings]);

  const scrollToTop = useCallback(() => {
    const activeRef =
      filter === 'saved'
        ? savedScrollRef.current
        : filter === 'reddit'
          ? redditScrollRef.current
          : inboxScrollRef.current;
    activeRef?.scrollTo({ top: 0, behavior: 'smooth' });
  }, [filter]);

  const prevSelectedArticleIdRef = useRef<string | null>(null);
  useEffect(() => {
    const timers: number[] = [];
    let raf1 = 0;
    let raf2 = 0;

    const scheduleVisibleRefresh = (delays: number[]) => {
      window.dispatchEvent(new Event('flusso:refresh-visible'));
      for (const ms of delays) {
        timers.push(window.setTimeout(() => {
          window.dispatchEvent(new Event('flusso:refresh-visible'));
        }, ms));
      }
    };

    const getScrollRoot = () => (filter === 'saved' ? savedScrollRef.current : inboxScrollRef.current);
    const getArticleEl = (id: string) => {
      const selector = filter === 'saved'
        ? `[data-saved-article-id="${id}"]`
        : `[data-inbox-article-id="${id}"]`;
      return document.querySelector<HTMLElement>(selector);
    };

    const prevId = prevSelectedArticleIdRef.current;

    if (selectedArticleId && selectedArticleId !== prevId) {
      const id = selectedArticleId;
      setNavBarVisible(true);
      const scrollRoot = getScrollRoot();
      raf1 = window.requestAnimationFrame(() => {
        raf2 = window.requestAnimationFrame(() => {
          const el = getArticleEl(id);
          if (el && scrollRoot) {
            const rootTop = scrollRoot.getBoundingClientRect().top;
            const elTop = el.getBoundingClientRect().top;
            const maxScroll = Math.max(0, scrollRoot.scrollHeight - scrollRoot.clientHeight);
            const targetTop = Math.min(maxScroll, Math.max(0, scrollRoot.scrollTop + (elTop - rootTop) - 66));
            lastScrollTopRef.current = targetTop;
            scrollRoot.scrollTo({ top: targetTop, behavior: 'smooth' });
          } else {
            el?.scrollIntoView({ block: 'start', behavior: 'smooth' });
          }
          scheduleVisibleRefresh([60, 180, 340, 420]);
        });
      });
      prevSelectedArticleIdRef.current = selectedArticleId;
      return () => {
        if (raf1) window.cancelAnimationFrame(raf1);
        if (raf2) window.cancelAnimationFrame(raf2);
        timers.forEach((t) => window.clearTimeout(t));
      };
    }

    if (prevId && !selectedArticleId) {
      setNavBarVisible(true);
      const scrollRoot = getScrollRoot();
      const el = getArticleEl(prevId);
      if (el && scrollRoot) {
        const rootTop = scrollRoot.getBoundingClientRect().top;
        const elTop = el.getBoundingClientRect().top;
        const targetTop = Math.max(0, scrollRoot.scrollTop + (elTop - rootTop) - 66);
        if (scrollRoot.scrollTop > targetTop + 8 || elTop < rootTop + 10) {
          lastScrollTopRef.current = targetTop;
          scrollRoot.scrollTo({ top: targetTop, behavior: 'auto' });
        }
      }
      scheduleVisibleRefresh([0, 60, 160, 280, 380]);
      prevSelectedArticleIdRef.current = null;
      return () => {
        timers.forEach((t) => window.clearTimeout(t));
      };
    }

    prevSelectedArticleIdRef.current = selectedArticleId;
  }, [selectedArticleId, filter]);

  const prevSelectedRedditPostIdRef = useRef<string | null>(null);
  useEffect(() => {
    if (prevSelectedRedditPostIdRef.current && !selectedRedditPostId) {
      const id = prevSelectedRedditPostIdRef.current;
      const el = document.querySelector(`[data-reddit-post-id="${id}"]`);
      el?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
    }
    prevSelectedRedditPostIdRef.current = selectedRedditPostId;
  }, [selectedRedditPostId]);

  const pendingReadIdsRef = useRef<Set<string>>(new Set());
  const readTimeoutRef = useRef<number | null>(null);

  const scheduleMarkRead = useCallback((ids: string[]) => {
    let added = false;
    for (const id of ids) {
      if (!pendingReadIdsRef.current.has(id)) {
        pendingReadIdsRef.current.add(id);
        added = true;
      }
    }
    if (added && !readTimeoutRef.current) {
      readTimeoutRef.current = window.setTimeout(() => {
        readTimeoutRef.current = null;
        const idsToMark = Array.from(pendingReadIdsRef.current);
        pendingReadIdsRef.current.clear();
        if (idsToMark.length > 0) {
          const now = Date.now();
          if (inboxUnreadOnly) {
            setStickyUnreadIds((prev) => {
              const next = new Set(prev);
              idsToMark.forEach((id) => next.add(id));
              return next;
            });
          }
          setArticles((prev) =>
            prev.map((a) => (idsToMark.includes(a.id) ? { ...a, isRead: 1, readAt: now } : a))
          );
        }
      }, 2000);
    }
  }, [inboxUnreadOnly]);

  const handleRefreshReddit = useCallback(
    async (sortOverride?: RedditSort) => {
      if (isRedditRefreshing || subreddits.length === 0) return;
      const sort = sortOverride || redditSort;
      setIsRedditRefreshing(true);
      setRedditError(null);
      redditCursorsRef.current = {};

      try {
        const fetchedAll: RedditPost[] = [];
        let lastErr: string | null = null;
        for (const sub of subreddits) {
          try {
            const res = await fetchSubredditPosts(sub, sort);
            if (res.after) redditCursorsRef.current[sub.name.toLowerCase()] = res.after;
            fetchedAll.push(...res.posts);
          } catch (err: any) {
            lastErr = err?.message || `Errore su r/${sub.name}`;
          }
        }

        if (fetchedAll.length > 0) {
          setRedditPosts((prev) => {
            const prevMap = new Map(prev.map((p) => [p.id, p]));
            for (const p of fetchedAll) {
              const old = prevMap.get(p.id);
              if (old) {
                prevMap.set(p.id, {
                  ...p,
                  score: Math.max(p.score, old.score),
                  numComments: Math.max(p.numComments, old.numComments),
                  isRead: old.isRead,
                  readAt: old.readAt,
                  isFavorite: old.isFavorite,
                });
              } else {
                prevMap.set(p.id, p);
              }
            }
            const retentionDays = 3;
            const cutoff = Date.now() - retentionDays * 24 * 60 * 60 * 1000;
            return ensureUniqueRedditPosts(
              Array.from(prevMap.values()).filter(
                (p) => Boolean(p.isFavorite) || p.createdUtc >= cutoff
              )
            );
          });
        } else if (lastErr) {
          setRedditError(lastErr);
        }
      } finally {
        setIsRedditRefreshing(false);
        scrollToTop();
      }
    },
    [isRedditRefreshing, subreddits, redditSort]
  );

  const handleLoadMoreReddit = useCallback(async () => {
    if (isLoadingMoreReddit || isRedditRefreshing || subreddits.length === 0) return;
    setIsLoadingMoreReddit(true);
    try {
      const more: RedditPost[] = [];
      for (const sub of subreddits) {
        const cursor = redditCursorsRef.current[sub.name.toLowerCase()];
        if (!cursor) continue;
        const res = await fetchSubredditPosts(sub, redditSort, cursor);
        redditCursorsRef.current[sub.name.toLowerCase()] = res.after;
        more.push(...res.posts);
      }
      if (more.length > 0) {
        setRedditPosts((prev) => {
          const prevMap = new Map(prev.map((p) => [p.id, p]));
          for (const p of more) {
            const old = prevMap.get(p.id);
            prevMap.set(p.id, old ? { ...p, isRead: old.isRead, isFavorite: old.isFavorite } : p);
          }
          return ensureUniqueRedditPosts(Array.from(prevMap.values()));
        });
      }
    } finally {
      setIsLoadingMoreReddit(false);
    }
  }, [isLoadingMoreReddit, isRedditRefreshing, subreddits, redditSort]);

  // Bottom bar tap logic matching Flusso2:
  // tapping active Inbox toggles Unread <-> All; tapping active Reddit toggles Trending <-> New
  const handleBottomBarTap = (target: FlussoSection) => {
    lastScrollTopRef.current = 0;
    setNavBarVisible(true);

    if (isSettingsOpen) {
      setIsSettingsOpen(false);
      setStickyUnreadIds(new Set());
      setFilter(target);
      setHeaderScrolled(false);
      return;
    }

    if (target === filter) {
      if (filter === 'inbox') {
        setStickyUnreadIds(new Set());
        setInboxUnreadOnly((prev) => !prev);
        inboxScrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
      } else if (filter === 'saved') {
        savedScrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
      } else if (filter === 'reddit') {
        const nextSort: RedditSort = redditSort === 'new' ? 'hot' : 'new';
        setRedditSort(nextSort);
        redditScrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
        handleRefreshReddit(nextSort);
      }
      return;
    }

    setStickyUnreadIds(new Set());
    setSelectedArticleId(null);
    setFilter(target);
    setSourceFilter('all');
    setSubredditFilter('all');
    setSearchQuery('');
    setIsSearchOpen(false);
    setHeaderScrolled(false);
    if (target === 'inbox') {
      setInboxUnreadOnly(false);
    } else if (target === 'reddit') {
      setRedditSort('new');
      if (redditPosts.length === 0 && subreddits.length > 0) {
        handleRefreshReddit('new');
      }
    }
  };

  const handleSwipeSectionChange = (target: FlussoSection) => {
    lastScrollTopRef.current = 0;
    setNavBarVisible(true);
    setStickyUnreadIds(new Set());
    setSelectedArticleId(null);
    setFilter(target);
    setSourceFilter('all');
    setSubredditFilter('all');
    setSearchQuery('');
    setIsSearchOpen(false);
    setHeaderScrolled(false);
    if (target === 'reddit' && redditPosts.length === 0 && subreddits.length > 0) {
      handleRefreshReddit(redditSort);
    }
  };

  const handleRefreshFeeds = useCallback(async () => {
    if (isRefreshing) {
      refreshAbortRef.current?.abort();
      refreshAbortRef.current = null;
      setIsRefreshing(false);
      setProgress(null);
      return;
    }
    if (feeds.length === 0) return;

    setStickyUnreadIds(new Set());
    const controller = new AbortController();
    refreshAbortRef.current = controller;
    setIsRefreshing(true);

    try {
      const { updatedFeeds, mergedArticles } = await refreshAllFeedsClient(
        feeds,
        articles,
        (p) => setProgress(p),
        controller.signal
      );
      setFeeds(ensureUniqueFeeds(updatedFeeds));
      const retentionDays = 3;
      const cutoff = Date.now() - retentionDays * 24 * 60 * 60 * 1000;

      setArticles((currentArticles) => {
        const currentMap = new Map(currentArticles.map((a) => [a.link, a]));
        for (const art of mergedArticles) {
          const old = currentMap.get(art.link);
          if (old) {
            currentMap.set(art.link, {
              ...art,
              id: old.id,
              isRead: old.isRead,
              readAt: old.readAt,
              isFavorite: old.isFavorite,
            });
          } else {
            currentMap.set(art.link, art);
          }
        }
        return ensureUniqueArticles(
          Array.from(currentMap.values()).filter(
            (a) => Boolean(a.isFavorite) || a.pubDate >= cutoff
          )
        );
      });

      const errs = updatedFeeds
        .filter((f) => f.lastRefreshStatus === 'error' && f.error)
        .map((f) => `[${f.title}] ${f.error}`);
      if (errs.length > 0) {
        setErrorLogs((prev) => [...errs, ...prev].slice(0, 50));
      }
    } finally {
      setIsRefreshing(false);
      setProgress(null);
      refreshAbortRef.current = null;
      scrollToTop();
    }
  }, [isRefreshing, feeds, articles]);

  const handleAddFeed = async (rawUrl: string) => {
    setIsAddingFeed(true);
    setAddFeedError(null);
    try {
      const feedUrl = await discoverFeedUrl(rawUrl);
      if (feeds.some((f) => f.feedUrl === feedUrl)) {
        setAddFeedError('Feed già presente.');
        setIsAddingFeed(false);
        return;
      }
      const res = await proxyFetch(feedUrl);
      const parsed = parseRssOrAtom(res.body, feedUrl);
      const newFeed: Feed = {
        ...parsed.feed,
        etag: res.etag,
        lastModified: res.lastModified,
      };
      setFeeds((prev) => ensureUniqueFeeds([...prev, newFeed]));
      setArticles((prev) => {
        const byLink = new Map(prev.map((a) => [a.link, a]));
        for (const art of parsed.articles) {
          if (!byLink.has(art.link)) byLink.set(art.link, art);
        }
        return ensureUniqueArticles(Array.from(byLink.values())).sort((a, b) => b.pubDate - a.pubDate);
      });
      setIsAddFeedOpen(false);
    } catch (err: any) {
      setAddFeedError(err?.message || 'Impossibile leggere il feed RSS/Atom');
    } finally {
      setIsAddingFeed(false);
    }
  };

  const handleAddSubreddit = async (rawName: string) => {
    setIsAddingSubreddit(true);
    setAddSubredditError(null);
    setRedditError(null);
    try {
      const resolved = await resolveSubreddit(rawName);
      if (subreddits.some((s) => s.name.toLowerCase() === resolved.name.toLowerCase())) {
        setAddSubredditError(`Subreddit r/${resolved.name} già presente.`);
        setIsAddingSubreddit(false);
        return;
      }
      const fetched = await fetchSubredditPosts(resolved, redditSort);
      setSubreddits((prev) => ensureUniqueSubreddits([...prev, resolved]));
      if (fetched.after) redditCursorsRef.current[resolved.name.toLowerCase()] = fetched.after;
      if (fetched.posts.length > 0) {
        setRedditPosts((prev) => {
          const map = new Map(prev.map((p) => [p.id, p]));
          for (const p of fetched.posts) {
            if (!map.has(p.id)) map.set(p.id, p);
          }
          return ensureUniqueRedditPosts(Array.from(map.values()));
        });
      }
      setIsAddSubredditOpen(false);
    } catch (err: any) {
      setAddSubredditError(err?.message || 'Impossibile aggiungere il subreddit');
    } finally {
      setIsAddingSubreddit(false);
    }
  };

  const handleRemoveFeed = (feedId: string) => {
    setFeeds((prev) => prev.filter((f) => f.id !== feedId));
    setArticles((prev) => prev.filter((a) => a.feedId !== feedId));
  };

  const handleRemoveSubreddit = (subId: string) => {
    setSubreddits((prev) => prev.filter((s) => s.id !== subId));
    setRedditPosts((prev) => prev.filter((p) => p.subredditId !== subId));
  };

  const handleUpdateFeed = (feedId: string, title: string, feedUrl: string) => {
    setFeeds((prev) =>
      prev.map((f) =>
        f.id === feedId ? { ...f, title: title.trim() || f.title, feedUrl: feedUrl.trim() || f.feedUrl } : f
      )
    );
  };

  const handleImportOpmlFeeds = (
    imported: { title: string; feedUrl: string; link: string }[],
    replace: boolean
  ) => {
    const existingUrls = new Set(replace ? [] : feeds.map((f) => f.feedUrl.toLowerCase()));
    const newFeeds: Feed[] = [];
    for (const item of imported) {
      if (existingUrls.has(item.feedUrl.toLowerCase())) continue;
      existingUrls.add(item.feedUrl.toLowerCase());
      newFeeds.push({
        id: crypto.randomUUID(),
        title: item.title,
        link: item.link,
        feedUrl: item.feedUrl,
      });
    }
    setFeeds((prev) => ensureUniqueFeeds([...(replace ? [] : prev), ...newFeeds]));
    if (replace) {
      setArticles([]);
    }
  };

  const handleImportJsonBackup = (data: any, replace: boolean) => {
    if (!data || typeof data !== 'object') return;
    if (replace) {
      if (Array.isArray(data.feeds)) setFeeds(ensureUniqueFeeds(data.feeds));
      if (Array.isArray(data.articles)) setArticles(ensureUniqueArticles(data.articles));
      if (Array.isArray(data.subreddits)) setSubreddits(ensureUniqueSubreddits(data.subreddits));
      if (Array.isArray(data.redditPosts)) setRedditPosts(ensureUniqueRedditPosts(data.redditPosts));
    } else {
      if (Array.isArray(data.feeds)) {
        setFeeds((prev) => {
          const map = new Map(prev.map((f) => [f.feedUrl.toLowerCase(), f]));
          for (const f of data.feeds) {
            if (!map.has(f.feedUrl.toLowerCase())) map.set(f.feedUrl.toLowerCase(), f);
          }
          return ensureUniqueFeeds(Array.from(map.values()));
        });
      }
      if (Array.isArray(data.articles)) {
        setArticles((prev) => {
          const map = new Map(prev.map((a) => [a.link, a]));
          for (const a of data.articles) {
            if (!map.has(a.link)) map.set(a.link, a);
          }
          return ensureUniqueArticles(Array.from(map.values()));
        });
      }
      if (Array.isArray(data.subreddits)) {
        setSubreddits((prev) => {
          const map = new Map(prev.map((s) => [s.name.toLowerCase(), s]));
          for (const s of data.subreddits) {
            if (!map.has(s.name.toLowerCase())) map.set(s.name.toLowerCase(), s);
          }
          return ensureUniqueSubreddits(Array.from(map.values()));
        });
      }
      if (Array.isArray(data.redditPosts)) {
        setRedditPosts((prev) => {
          const map = new Map(prev.map((p) => [p.id, p]));
          for (const p of data.redditPosts) {
            if (!map.has(p.id)) map.set(p.id, p);
          }
          return ensureUniqueRedditPosts(Array.from(map.values()));
        });
      }
    }
    if (data.settings && typeof data.settings === 'object') {
      setSettings((prev) => normalizeSettings({ ...prev, ...data.settings }));
    }
  };

  const handleArticleClick = useCallback(
    (article: Article) => {
      if (selectedArticleId === article.id) {
        setSelectedArticleId(null);
        return;
      }
      if (!article.isRead) {
        if (filter === 'inbox' && inboxUnreadOnly) {
          setStickyUnreadIds((prev) => new Set(prev).add(article.id));
        }
        setArticles((prev) =>
          prev.map((a) => (a.id === article.id ? { ...a, isRead: 1, readAt: Date.now() } : a))
        );
      }
      setSelectedArticleId(article.id);
    },
    [filter, inboxUnreadOnly, selectedArticleId]
  );

  const handleCollapseArticle = useCallback(() => {
    setSelectedArticleId(null);
  }, []);

  const handleRedditPostClick = useCallback((post: RedditPost) => {
    if (!post.isRead) {
      setRedditPosts((prev) =>
        prev.map((p) => (p.id === post.id ? { ...p, isRead: 1, readAt: Date.now() } : p))
      );
    }
    setSelectedRedditPostId(post.id);
  }, []);

  const handleUpdateRedditStats = useCallback((postId: string, score: number, numComments: number) => {
    setRedditPosts((prev) =>
      prev.map((p) => (p.id === postId ? { ...p, score, numComments } : p))
    );
  }, []);

  const handleToggleFavorite = useCallback((id: string) => {
    setArticles((prev) =>
      prev.map((a) => (a.id === id ? { ...a, isFavorite: a.isFavorite ? 0 : 1 } : a))
    );
  }, []);

  const handleMarkAllRead = () => {
    const now = Date.now();
    if (filter === 'inbox') {
      const visibleIds = new Set(inboxArticles.map((a) => a.id));
      setStickyUnreadIds(new Set());
      setArticles((prev) =>
        prev.map((a) => (visibleIds.has(a.id) && !a.isRead ? { ...a, isRead: 1, readAt: now } : a))
      );
    } else if (filter === 'reddit') {
      const visibleIds = new Set(visibleRedditPosts.map((p) => p.id));
      setRedditPosts((prev) =>
        prev.map((p) => (visibleIds.has(p.id) && !p.isRead ? { ...p, isRead: 1, readAt: now } : p))
      );
    }
    setIsMarkAllReadOpen(false);
  };

  const feedsMap = useMemo(() => new Map(feeds.map((f) => [f.id, f])), [feeds]);

  const inboxArticles = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    const seen = new Set<string>();
    return articles.filter((a) => {
      if (!a.id || seen.has(a.id)) return false;
      if (inboxUnreadOnly && a.isRead && !stickyUnreadIds.has(a.id)) return false;
      if (sourceFilter !== 'all' && a.feedId !== sourceFilter) return false;
      if (evidenzaFilter !== 'all' && a.evidenza !== evidenzaFilter) return false;
      if (q) {
        const hitTitle = a.title.toLowerCase().includes(q);
        const hitSnippet = (a.contentSnippet || '').toLowerCase().includes(q);
        if (!hitTitle && !hitSnippet) return false;
      }
      seen.add(a.id);
      return true;
    });
  }, [articles, inboxUnreadOnly, stickyUnreadIds, sourceFilter, evidenzaFilter, searchQuery]);

  const savedArticles = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    const seen = new Set<string>();
    return articles.filter((a) => {
      if (!a.id || seen.has(a.id)) return false;
      if (!a.isFavorite) return false;
      if (q) {
        const hitTitle = a.title.toLowerCase().includes(q);
        const hitSnippet = (a.contentSnippet || '').toLowerCase().includes(q);
        if (!hitTitle && !hitSnippet) return false;
      }
      seen.add(a.id);
      return true;
    });
  }, [articles, searchQuery]);

  const visibleRedditPosts = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    const seen = new Set<string>();
    const list = redditPosts.filter((p) => {
      if (!p.id || seen.has(p.id)) return false;
      if (subredditFilter !== 'all' && p.subredditName.toLowerCase() !== subredditFilter.toLowerCase()) {
        return false;
      }
      if (q) {
        const hitTitle = p.title.toLowerCase().includes(q);
        const hitSub = p.subredditName.toLowerCase().includes(q);
        const hitAuthor = p.author.toLowerCase().includes(q);
        if (!hitTitle && !hitSub && !hitAuthor) return false;
      }
      seen.add(p.id);
      return true;
    });
    if (redditSort === 'hot') {
      return [...list].sort((a, b) => b.score + b.numComments * 2 - (a.score + a.numComments * 2));
    }
    return [...list].sort((a, b) => b.createdUtc - a.createdUtc);
  }, [redditPosts, subredditFilter, searchQuery, redditSort]);

  const unreadCount = useMemo(() => articles.filter((a) => !a.isRead).length, [articles]);
  const savedCount = useMemo(() => articles.filter((a) => Boolean(a.isFavorite)).length, [articles]);
  const redditUnreadCount = useMemo(() => redditPosts.filter((p) => !p.isRead).length, [redditPosts]);

  const selectedRedditPost = useMemo(
    () => (selectedRedditPostId ? redditPosts.find((p) => p.id === selectedRedditPostId) || null : null),
    [redditPosts, selectedRedditPostId]
  );

  const selectedRedditIndex = selectedRedditPost
    ? visibleRedditPosts.findIndex((p) => p.id === selectedRedditPost.id)
    : -1;
  const hasPrevRedditPost = selectedRedditIndex > 0;
  const hasNextRedditPost =
    selectedRedditIndex >= 0 && selectedRedditIndex < visibleRedditPosts.length - 1;

  const handlePrevRedditPost = () => {
    if (hasPrevRedditPost) handleRedditPostClick(visibleRedditPosts[selectedRedditIndex - 1]);
  };

  const handleNextRedditPost = () => {
    if (hasNextRedditPost) handleRedditPostClick(visibleRedditPosts[selectedRedditIndex + 1]);
  };

  // Always reset scroll position to the top when opening any section
  const hasInitializedSectionRef = useRef(false);
  useEffect(() => {
    if (isSettingsOpen) return;
    if (!hasInitializedSectionRef.current) {
      hasInitializedSectionRef.current = true;
      return;
    }
    const activeRef =
      filter === 'saved'
        ? savedScrollRef.current
        : filter === 'reddit'
          ? redditScrollRef.current
          : inboxScrollRef.current;
    if (activeRef) {
      activeRef.scrollTop = 0;
    }
    lastScrollTopRef.current = 0;
    setNavBarVisible(true);
    setHeaderScrolled(false);
  }, [filter, isSettingsOpen, inboxUnreadOnly]);

  // Mark scrolled Inbox items as read immediately while keeping them sticky in Unread view until leaving section
  const handlePanelScroll = (e: React.UIEvent<HTMLDivElement>, section: FlussoSection) => {
    const el = e.currentTarget;
    const scrollTop = el.scrollTop;
    const scrollDelta = scrollTop - lastScrollTopRef.current;

    setHeaderScrolled(scrollTop > 16);

    if (Math.abs(scrollDelta) > 6) {
      if (scrollDelta > 0 && scrollTop > 50) {
        setNavBarVisible(false); // scrolling down -> hide bar
      } else if (scrollDelta < 0 || scrollTop < 20) {
        setNavBarVisible(true);  // scrolling up or near top -> show bar
      }
      lastScrollTopRef.current = scrollTop;
    }

    if (section === 'inbox' && scrollTop > 24) {
      const containerBottom = el.getBoundingClientRect().bottom;
      const scrolledOrVisibleIds = new Set<string>();
      el.querySelectorAll<HTMLElement>('[data-inbox-article-id]').forEach((node) => {
        if (node.getBoundingClientRect().top < containerBottom - 24) {
          const id = node.dataset.inboxArticleId;
          if (id) scrolledOrVisibleIds.add(id);
        }
      });
      const toMark = inboxArticles.filter((a) => !a.isRead && scrolledOrVisibleIds.has(a.id)).map((a) => a.id);
      if (toMark.length > 0) {
        scheduleMarkRead(toMark);
      }
    }
  };

  // Preload offscreen article & Reddit post images in background so scrolling feels instant
  useEffect(() => {
    const activeUrls =
      filter === 'saved'
        ? savedArticles.map((a) => a.imageUrl)
        : filter === 'reddit'
          ? visibleRedditPosts.map((p) => p.imageUrl)
          : inboxArticles.map((a) => a.imageUrl);
    if (activeUrls.length > 0) {
      preloadImages(activeUrls.slice(0, 36), true);
    }

    const secondaryUrls: Array<string | undefined> = [];
    if (filter !== 'inbox') secondaryUrls.push(...inboxArticles.slice(0, 12).map((a) => a.imageUrl));
    if (filter !== 'saved') secondaryUrls.push(...savedArticles.slice(0, 12).map((a) => a.imageUrl));
    if (filter !== 'reddit') secondaryUrls.push(...visibleRedditPosts.slice(0, 12).map((p) => p.imageUrl));
    if (secondaryUrls.length > 0) {
      preloadImages(secondaryUrls, false);
    }
  }, [filter, inboxArticles, savedArticles, visibleRedditPosts]);

  const headerVisible = navBarVisible || isSearchOpen || Boolean(progress);

  const blobColors = useMemo(() => {
    switch (filter) {
      case 'saved':
        return ['bg-amber-500/70', 'bg-yellow-500/60', 'bg-orange-400/55', 'bg-amber-400/45'];
      case 'reddit':
        return ['bg-purple-500/70', 'bg-fuchsia-500/60', 'bg-violet-500/60', 'bg-orange-500/45'];
      case 'inbox':
      default:
        return ['bg-blue-500/70', 'bg-indigo-500/60', 'bg-sky-500/60', 'bg-blue-400/50'];
    }
  }, [filter]);

  const sectionChrome = useMemo(() => {
    switch (filter) {
      case 'saved':
        return {
          canvas: 'bg-[#140f06]',
          bar: 'bg-[#201607]/92 border-amber-400/25',
          drawer: 'bg-[#181106]/95 border-amber-400/20',
        };
      case 'reddit':
        return {
          canvas: 'bg-[#150a22]',
          bar: 'bg-[#1b0c2b]/92 border-purple-400/25',
          drawer: 'bg-[#150922]/95 border-purple-400/20',
        };
      case 'inbox':
      default:
        return {
          canvas: 'bg-[#081122]',
          bar: 'bg-[#0b162c]/92 border-blue-400/25',
          drawer: 'bg-[#091224]/95 border-blue-400/20',
        };
    }
  }, [filter]);

  const bottomBarChrome = isSettingsOpen
    ? 'bg-[#111532]/95 border-indigo-400/25'
    : sectionChrome.bar;

  const [blob1, blob2, blob3, blob4] = blobColors;

  const beginSwipe = (clientX: number, clientY: number, target: EventTarget | null) => {
    if (
      selectedRedditPostId ||
      selectedImageUrl ||
      webViewUrl ||
      isMarkAllReadOpen ||
      isSettingsOpen ||
      isAddFeedOpen ||
      isAddSubredditOpen
    )
      return;
    const el = target as HTMLElement | null;
    if (el?.closest('button, input, select, a, [role="button"], article')) return;

    touchStartX.current = clientX;
    touchStartY.current = clientY;
    touchStartTime.current = Date.now();
    swipePhase.current = 'undecided';
  };

  const moveSwipe = (clientX: number, clientY: number) => {
    if (pullRef.current.active || swipePhase.current === 'none' || swipePhase.current === 'vertical') return;
    const dx = clientX - touchStartX.current;
    const dy = clientY - touchStartY.current;

    if (swipePhase.current === 'undecided') {
      if (Math.abs(dy) > 8 && Math.abs(dy) > Math.abs(dx)) {
        swipePhase.current = 'vertical';
        return;
      }
      if (Math.abs(dx) > 8 && Math.abs(dx) > Math.abs(dy)) {
        swipePhase.current = 'horizontal';
        setIsDragging(true);
      }
    }

    if (swipePhase.current === 'horizontal') {
      const idx = SECTIONS.indexOf(filter);
      let offset = dx;
      if ((idx === 0 && dx > 0) || (idx === SECTIONS.length - 1 && dx < 0)) {
        offset = dx * 0.28;
      }
      dragOffsetRef.current = offset;
      if (carouselRef.current) {
        carouselRef.current.style.transition = 'none';
        carouselRef.current.style.transform = `translate3d(calc(${-idx * 100}% + ${offset}px), 0, 0)`;
      }
    }
  };

  const endSwipe = (clientX?: number) => {
    if (swipePhase.current !== 'horizontal') {
      swipePhase.current = 'none';
      if (isDragging) setIsDragging(false);
      return;
    }

    const finalDx = clientX !== undefined ? clientX - touchStartX.current : dragOffsetRef.current;
    const elapsed = Math.max(Date.now() - touchStartTime.current, 1);
    const velocity = Math.abs(finalDx) / elapsed;
    const idx = SECTIONS.indexOf(filter);
    let targetIdx = idx;

    if (Math.abs(finalDx) > 55 || (Math.abs(finalDx) > 35 && velocity > 0.35)) {
      if (finalDx < 0 && idx < SECTIONS.length - 1) targetIdx = idx + 1;
      if (finalDx > 0 && idx > 0) targetIdx = idx - 1;
    }

    dragOffsetRef.current = 0;
    setIsDragging(false);
    swipePhase.current = 'none';

    if (carouselRef.current) {
      carouselRef.current.style.transition = 'transform 0.38s cubic-bezier(0.22, 1, 0.36, 1)';
      carouselRef.current.style.transform = `translate3d(${-targetIdx * 100}%, 0, 0)`;
    }

    if (targetIdx !== idx) {
      handleSwipeSectionChange(SECTIONS[targetIdx]);
    }
  };

  const currentIdx = SECTIONS.indexOf(filter);

  const hasModalBlur = isSettingsOpen || isMarkAllReadOpen || isAddFeedOpen || isAddSubredditOpen;

  return (
    <div className="min-h-[100dvh] w-full bg-black flex items-center justify-center sm:p-4 font-sans">
      <div
        className={`w-full sm:max-w-[430px] h-[100dvh] sm:h-[880px] sm:max-h-[94dvh] sm:rounded-[38px] sm:border sm:border-white/10 overflow-hidden flex flex-col relative shadow-2xl select-none transition-colors duration-500 ${sectionChrome.canvas}`}
        onTouchStart={(e) => beginSwipe(e.touches[0].clientX, e.touches[0].clientY, e.target)}
        onTouchMove={(e) => moveSwipe(e.touches[0].clientX, e.touches[0].clientY)}
        onTouchEnd={(e) => endSwipe(e.changedTouches[0]?.clientX)}
        onMouseDown={(e) => beginSwipe(e.clientX, e.clientY, e.target)}
        onMouseMove={(e) => moveSwipe(e.clientX, e.clientY)}
        onMouseUp={(e) => endSwipe(e.clientX)}
        onMouseLeave={() => endSwipe()}
      >
        <div
          className={`flex-1 flex flex-col min-h-0 overflow-hidden relative transform-gpu transition-[filter] duration-200 ${
            hasModalBlur ? 'blur-md' : ''
          }`}
        >
        {/* Background Ambient Blobs */}
        <div className="absolute inset-0 z-0 pointer-events-none overflow-hidden transform-gpu will-change-transform">
          <div
            className={`absolute -top-[10%] -left-[10%] w-[75%] h-[58%] rounded-full blur-[80px] transform-gpu opacity-55 transition-colors duration-700 ${blob1}`}
          />
          <div
            className={`absolute top-[20%] -right-[10%] w-[65%] h-[52%] rounded-full blur-[80px] transform-gpu opacity-45 transition-colors duration-700 ${blob2}`}
          />
          <div
            className={`absolute -bottom-[10%] left-[10%] w-[65%] h-[52%] rounded-full blur-[80px] transform-gpu opacity-40 transition-colors duration-700 ${blob3}`}
          />
          <div
            className={`absolute bottom-[10%] right-[20%] w-[72%] h-[52%] rounded-full blur-[80px] transform-gpu opacity-40 transition-colors duration-700 ${blob4}`}
          />
        </div>

        {/* Sticky Frosted Header (slides up out of view on scroll for full-screen reading) */}
        <div
          className={`absolute top-0 left-0 right-0 z-30 py-2 backdrop-blur-2xl border-b shadow-lg transform-gpu will-change-[transform,opacity] transition-[transform,opacity] duration-300 ease-[cubic-bezier(0.22,1,0.36,1)] ${sectionChrome.bar} ${
            headerVisible
              ? 'translate-y-0 opacity-100'
              : '-translate-y-full opacity-0 pointer-events-none'
          }`}
        >
          <header className="px-4 flex items-center justify-between">
            <motion.button
              whileTap={{ scale: 0.95 }}
              onClick={scrollToTop}
              className="flex items-center gap-3 active:opacity-70 transition-opacity rounded-lg px-1 outline-none cursor-pointer"
              aria-label="Scroll to top"
            >
              <div
                className="w-10 h-10 rounded-full flex items-center justify-center transition-colors"
                style={{
                  backgroundColor:
                    filter === 'reddit'
                      ? 'rgba(147, 51, 234, 0.12)'
                      : filter === 'saved'
                        ? 'rgba(234, 179, 8, 0.12)'
                        : 'rgba(37, 99, 235, 0.12)',
                }}
              >
                <Rss
                  className={`w-6 h-6 transition-colors ${
                    filter === 'reddit'
                      ? 'text-purple-400'
                      : filter === 'saved'
                        ? 'text-yellow-400'
                        : 'text-blue-400'
                  }`}
                />
              </div>
              <h1 className="text-xl font-bold text-white tracking-tight">Flusso2</h1>
            </motion.button>

            {/* Top-right status pill: tap scrolls to top; filter switching happens in Bottom Bar */}
            <div className="flex items-center gap-2">
              <AnimatePresence mode="wait">
                {filter === 'inbox' && (
                  <motion.button
                    key="inbox-pill"
                    type="button"
                    whileTap={{ scale: 0.95 }}
                    onClick={scrollToTop}
                    initial={{ opacity: 0, scale: 0.9, y: -2 }}
                    animate={{ opacity: 1, scale: 1, y: 0 }}
                    exit={{ opacity: 0, scale: 0.9, y: 2 }}
                    transition={{ duration: 0.15 }}
                    title="Torna all'inizio"
                    className="text-[10px] font-bold uppercase tracking-widest text-blue-400 bg-blue-500/10 px-2.5 py-1 rounded-full border border-blue-500/25 flex items-center gap-1.5 shadow-sm cursor-pointer"
                  >
                    <span className="w-1.5 h-1.5 rounded-full bg-blue-500 animate-pulse" />
                    {inboxUnreadOnly ? 'Unread' : 'All'}
                  </motion.button>
                )}

                {filter === 'saved' && (
                  <motion.button
                    key="saved-pill"
                    type="button"
                    whileTap={{ scale: 0.95 }}
                    onClick={scrollToTop}
                    initial={{ opacity: 0, scale: 0.9, y: -2 }}
                    animate={{ opacity: 1, scale: 1, y: 0 }}
                    exit={{ opacity: 0, scale: 0.9, y: 2 }}
                    transition={{ duration: 0.15 }}
                    title="Torna all'inizio"
                    className="text-[10px] font-bold uppercase tracking-widest text-yellow-400 bg-yellow-500/10 px-2.5 py-1 rounded-full border border-yellow-500/25 flex items-center gap-1.5 shadow-sm cursor-pointer"
                  >
                    <span className="w-1.5 h-1.5 rounded-full bg-yellow-500" />
                    Saved
                  </motion.button>
                )}

                {filter === 'reddit' && (
                  <motion.button
                    key="reddit-pill"
                    type="button"
                    whileTap={{ scale: 0.95 }}
                    onClick={scrollToTop}
                    initial={{ opacity: 0, scale: 0.9, y: -2 }}
                    animate={{ opacity: 1, scale: 1, y: 0 }}
                    exit={{ opacity: 0, scale: 0.9, y: 2 }}
                    transition={{ duration: 0.15 }}
                    title="Torna all'inizio"
                    className="text-[10px] font-bold uppercase tracking-widest text-purple-400 bg-purple-500/10 px-2.5 py-1 rounded-full border border-purple-500/25 flex items-center gap-1 shadow-sm cursor-pointer"
                  >
                    {redditSort === 'hot' ? (
                      <>
                        <Flame className="w-3 h-3 text-purple-400 animate-pulse" />
                        Trending
                      </>
                    ) : (
                      <>
                        <span className="w-1.5 h-1.5 rounded-full bg-purple-500" />
                        New
                      </>
                    )}
                  </motion.button>
                )}
              </AnimatePresence>
            </div>
          </header>

          {/* Expandable Search & Filter Drawer */}
          <AnimatePresence>
            {isSearchOpen && (
              <motion.div
                key="search-drawer"
                initial={{ height: 0, opacity: 0 }}
                animate={{ height: 'auto', opacity: 1 }}
                exit={{ height: 0, opacity: 0 }}
                className={`overflow-hidden border-t backdrop-blur-xl mt-2 transition-colors duration-500 ${sectionChrome.drawer}`}
              >
                <div className="px-4 py-3 flex flex-col gap-3">
                  <div className="flex items-center gap-2">
                    <Search className="w-5 h-5 text-gray-400" />
                    <input
                      type="text"
                      value={searchQuery}
                      onChange={(e) => setSearchQuery(e.target.value)}
                      placeholder={filter === 'reddit' ? 'Search Reddit posts...' : 'Search articles...'}
                      className="flex-1 bg-transparent text-white placeholder:text-gray-500 focus:outline-none text-sm"
                      autoFocus
                    />
                    {searchQuery && (
                      <button
                        onClick={() => setSearchQuery('')}
                        className="text-gray-400 hover:text-white cursor-pointer"
                        aria-label="Clear search"
                      >
                        <X className="w-4 h-4" />
                      </button>
                    )}
                  </div>

                  <div className="flex items-center gap-2 overflow-x-auto pb-0.5 scrollbar-hide">
                    {filter !== 'reddit' ? (
                      <>
                        <div className="relative">
                          <select
                            value={sourceFilter}
                            onChange={(e) => setSourceFilter(e.target.value)}
                            className="appearance-none text-xs bg-white/10 text-gray-300 rounded-full pl-3 pr-8 py-1.5 outline-none"
                          >
                            <option value="all">All Sources</option>
                            {feeds.map((f) => (
                              <option key={f.id} value={f.id}>
                                {f.title}
                              </option>
                            ))}
                          </select>
                          <ChevronDown className="w-3.5 h-3.5 absolute right-2.5 top-1/2 -translate-y-1/2 text-gray-500 pointer-events-none" />
                        </div>
                        <div className="relative">
                          <select
                            value={evidenzaFilter}
                            onChange={(e) => setEvidenzaFilter(e.target.value as any)}
                            className="appearance-none text-xs bg-white/10 text-gray-300 rounded-full pl-3 pr-8 py-1.5 outline-none"
                          >
                            <option value="all">Tutte le evidenze</option>
                            <option value="alta">⚡ Evidenza Alta</option>
                            <option value="media">✦ Evidenza Media</option>
                            <option value="bassa">• Evidenza Bassa</option>
                          </select>
                          <ChevronDown className="w-3.5 h-3.5 absolute right-2.5 top-1/2 -translate-y-1/2 text-gray-500 pointer-events-none" />
                        </div>
                      </>
                    ) : (
                      <div className="relative">
                        <select
                          value={subredditFilter}
                          onChange={(e) => setSubredditFilter(e.target.value)}
                          className="appearance-none text-xs bg-white/10 text-gray-300 rounded-full pl-3 pr-8 py-1.5 outline-none"
                        >
                          <option value="all">All Subreddits</option>
                          {subreddits.map((s) => (
                            <option key={s.id} value={s.name}>
                              r/{s.name}
                            </option>
                          ))}
                        </select>
                        <ChevronDown className="w-3.5 h-3.5 absolute right-2.5 top-1/2 -translate-y-1/2 text-gray-500 pointer-events-none" />
                      </div>
                    )}
                  </div>
                </div>
              </motion.div>
            )}
          </AnimatePresence>

          {/* Refresh Progress Banner */}
          <AnimatePresence>
            {progress && (
              <motion.div
                key="refresh-progress"
                initial={{ height: 0, opacity: 0 }}
                animate={{ height: 'auto', opacity: 1 }}
                exit={{ height: 0, opacity: 0 }}
                className={`overflow-hidden mt-2 backdrop-blur-xl px-4 py-2 text-xs text-gray-300 flex items-center justify-between border-t transition-colors duration-500 ${sectionChrome.drawer}`}
              >
                <span className="font-medium tracking-wide">{progress.status}</span>
                <div className="flex items-center gap-3">
                  <span className="opacity-70">
                    {(progress.bytesDownloaded / (1024 * 1024)).toFixed(2)} MB
                  </span>
                  <span className="font-semibold text-blue-400">
                    {progress.current} / {progress.total}
                  </span>
                </div>
              </motion.div>
            )}
          </AnimatePresence>
        </div>

        {/* Horizontal 3-Panel Pager (Saved | Inbox | Reddit) */}
        <div className="flex-1 relative overflow-hidden w-full">
          <div
            ref={carouselRef}
            className="w-full h-full flex flex-row flex-nowrap transform-gpu will-change-transform"
            style={{
              transform: `translate3d(${-currentIdx * 100}%, 0, 0)`,
              transition: isDragging ? 'none' : 'transform 0.38s cubic-bezier(0.22, 1, 0.36, 1)',
            }}
          >
            {/* Panel 0: Saved */}
            <div
              className="w-full h-full flex-shrink-0 relative overflow-hidden bg-[#140f06]/75"
              style={{
                opacity: filter === 'saved' ? 1 : isDragging ? 0.7 : 0.35,
                transform: filter === 'saved' ? 'scale(1)' : 'scale(0.985)',
                transition: isDragging
                  ? 'none'
                  : 'opacity 0.38s cubic-bezier(0.22, 1, 0.36, 1), transform 0.38s cubic-bezier(0.22, 1, 0.36, 1)',
              }}
            >
              <SectionGlow variant="saved" />
              <div
                ref={savedScrollRef}
                onScroll={(e) => handlePanelScroll(e, 'saved')}
                className="w-full h-full overflow-y-auto overscroll-y-contain pb-28 pt-[62px] px-1.5 relative z-10"
              >
                {savedArticles.length === 0 ? (
                  <div className="h-full flex flex-col items-center justify-center px-6 text-center">
                    <Star className="w-16 h-16 mb-4 text-yellow-500/45 drop-shadow-[0_0_20px_rgba(234,179,8,0.2)]" />
                    <p className="text-lg font-medium text-white mb-1.5">No favorites yet</p>
                    <p className="text-sm text-gray-500 leading-relaxed">
                      Tieni premuto su un articolo per salvarlo nei preferiti.
                    </p>
                  </div>
                ) : (
                  <div className="space-y-1.5">
                    {savedArticles.map((art) => (
                      <RssArticleCard
                        key={`saved-${art.id}`}
                        article={art}
                        feed={feedsMap.get(art.feedId)}
                        feedName={feedsMap.get(art.feedId)?.title || 'Feed'}
                        isSavedSection={true}
                        isExpanded={selectedArticleId === art.id && filter === 'saved'}
                        instantCollapse={Boolean(selectedArticleId && selectedArticleId !== art.id)}
                        scrollRootRef={savedScrollRef}
                        onClick={handleArticleClick}
                        onCollapse={handleCollapseArticle}
                        onToggleFavorite={handleToggleFavorite}
                        onImageClick={setSelectedImageUrl}
                        onOpenWebUrl={setWebViewUrl}
                      />
                    ))}
                  </div>
                )}
              </div>
            </div>

            {/* Panel 1: Inbox */}
            <div
              className="w-full h-full flex-shrink-0 relative overflow-hidden bg-[#081122]/75"
              style={{
                opacity: filter === 'inbox' ? 1 : isDragging ? 0.7 : 0.35,
                transform: filter === 'inbox' ? 'scale(1)' : 'scale(0.985)',
                transition: isDragging
                  ? 'none'
                  : 'opacity 0.38s cubic-bezier(0.22, 1, 0.36, 1), transform 0.38s cubic-bezier(0.22, 1, 0.36, 1)',
              }}
            >
              <SectionGlow variant="inbox" />
              <div
                ref={inboxPullIndicatorRef}
                aria-hidden="true"
                className="pointer-events-none absolute top-[18px] left-1/2 z-30 w-9 h-9 rounded-full bg-[#0f1f40]/95 border border-blue-400/50 shadow-lg flex items-center justify-center opacity-0 transform-gpu will-change-[transform,opacity]"
                style={{ transform: 'translate3d(-50%, 0px, 0) scale(0.75)' }}
              >
                <RefreshCw className={`w-4 h-4 text-blue-300 ${isRefreshing ? 'animate-spin' : ''}`} />
              </div>
              <div
                ref={inboxScrollRef}
                onScroll={(e) => handlePanelScroll(e, 'inbox')}
                onTouchStart={(e) => handlePullStart(e, 'inbox')}
                onTouchMove={(e) => handlePullMove(e, 'inbox')}
                onTouchEnd={() => handlePullEnd('inbox')}
                onTouchCancel={() => handlePullEnd('inbox')}
                className="w-full h-full overflow-y-auto overscroll-y-contain pb-28 pt-[62px] px-1.5 relative z-10"
              >
                {inboxArticles.length === 0 ? (
                  <div className="h-full flex flex-col items-center justify-center px-6 text-center">
                    <Inbox className="w-16 h-16 mb-4 text-blue-500/45 drop-shadow-[0_0_20px_rgba(59,130,246,0.2)]" />
                    <p className="text-lg font-medium text-white mb-1.5">
                      {feeds.length === 0 ? 'Nessun feed RSS' : 'Tutto letto'}
                    </p>
                    <p className="text-sm text-gray-500 leading-relaxed mb-5">
                      {feeds.length === 0
                        ? 'Aggiungi un feed RSS o Atom per testare lo Step 2 dal vivo.'
                        : 'Tocca Inbox nella barra in basso per passare tra Unread e All.'}
                    </p>
                    {feeds.length === 0 && (
                      <button
                        onClick={() => setIsAddFeedOpen(true)}
                        className="px-5 py-2.5 rounded-full bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold flex items-center gap-2 shadow-lg shadow-blue-500/20 cursor-pointer"
                      >
                        <Plus className="w-4 h-4" />
                        Aggiungi feed RSS
                      </button>
                    )}
                  </div>
                ) : (
                  <div className="space-y-1.5">
                    {inboxArticles.map((art) => (
                      <RssArticleCard
                        key={art.id}
                        article={art}
                        feed={feedsMap.get(art.feedId)}
                        feedName={feedsMap.get(art.feedId)?.title || 'Feed'}
                        isSavedSection={false}
                        isExpanded={selectedArticleId === art.id && filter === 'inbox'}
                        instantCollapse={Boolean(selectedArticleId && selectedArticleId !== art.id)}
                        scrollRootRef={inboxScrollRef}
                        onClick={handleArticleClick}
                        onCollapse={handleCollapseArticle}
                        onToggleFavorite={handleToggleFavorite}
                        onImageClick={setSelectedImageUrl}
                        onOpenWebUrl={setWebViewUrl}
                      />
                    ))}
                  </div>
                )}
              </div>
            </div>

            {/* Panel 2: Reddit */}
            <div
              className="w-full h-full flex-shrink-0 relative overflow-hidden bg-[#150a22]/75"
              style={{
                opacity: filter === 'reddit' ? 1 : isDragging ? 0.7 : 0.35,
                transform: filter === 'reddit' ? 'scale(1)' : 'scale(0.985)',
                transition: isDragging
                  ? 'none'
                  : 'opacity 0.38s cubic-bezier(0.22, 1, 0.36, 1), transform 0.38s cubic-bezier(0.22, 1, 0.36, 1)',
              }}
            >
              <SectionGlow variant="reddit" />
              <div
                ref={redditPullIndicatorRef}
                aria-hidden="true"
                className="pointer-events-none absolute top-[18px] left-1/2 z-30 w-9 h-9 rounded-full bg-[#24103a]/95 border border-purple-400/50 shadow-lg flex items-center justify-center opacity-0 transform-gpu will-change-[transform,opacity]"
                style={{ transform: 'translate3d(-50%, 0px, 0) scale(0.75)' }}
              >
                <RefreshCw className={`w-4 h-4 text-purple-300 ${isRedditRefreshing ? 'animate-spin' : ''}`} />
              </div>
              <div
                ref={redditScrollRef}
                onScroll={(e) => handlePanelScroll(e, 'reddit')}
                onTouchStart={(e) => handlePullStart(e, 'reddit')}
                onTouchMove={(e) => handlePullMove(e, 'reddit')}
                onTouchEnd={() => handlePullEnd('reddit')}
                onTouchCancel={() => handlePullEnd('reddit')}
                className="w-full h-full overflow-y-auto overscroll-y-contain pb-28 pt-[62px] px-1.5 relative z-10"
              >
                {visibleRedditPosts.length === 0 ? (
                  <div className="h-full flex flex-col items-center justify-center px-6 text-center">
                    <MessageSquare className="w-16 h-16 mb-4 text-purple-500/45 drop-shadow-[0_0_20px_rgba(168,85,247,0.2)]" />
                    <p className="text-lg font-medium text-white mb-1.5">
                      {subreddits.length === 0
                        ? 'Nessun subreddit'
                        : isRedditRefreshing
                          ? 'Caricamento post...'
                          : `Reddit (${redditSort === 'hot' ? 'Trending' : 'New'})`}
                    </p>
                    <p className="text-sm text-gray-500 leading-relaxed mb-5">
                      {subreddits.length === 0
                        ? 'Aggiungi un subreddit (es. italy, technology, androiddev) per leggere post e commenti annidati.'
                        : redditError
                          ? redditError
                          : 'Tocca Reddit in basso per cambiare tra New e Trending o premi Aggiorna.'}
                    </p>
                    {subreddits.length === 0 ? (
                      <button
                        onClick={() => setIsAddSubredditOpen(true)}
                        className="px-5 py-2.5 rounded-full bg-purple-600 hover:bg-purple-700 text-white text-sm font-semibold flex items-center gap-2 shadow-lg shadow-purple-500/20 cursor-pointer"
                      >
                        <Plus className="w-4 h-4" />
                        Aggiungi subreddit
                      </button>
                    ) : (
                      <button
                        onClick={() => handleRefreshReddit(redditSort)}
                        disabled={isRedditRefreshing}
                        className="px-5 py-2.5 rounded-full bg-purple-600 hover:bg-purple-700 disabled:opacity-50 text-white text-sm font-semibold flex items-center gap-2 shadow-lg shadow-purple-500/20 cursor-pointer"
                      >
                        <RefreshCw className={`w-4 h-4 ${isRedditRefreshing ? 'animate-spin' : ''}`} />
                        {isRedditRefreshing ? 'Caricamento...' : 'Carica post'}
                      </button>
                    )}
                  </div>
                ) : (
                  <div className="space-y-1.5">
                    {visibleRedditPosts.map((post) => (
                      <RedditPostCard
                        key={post.id}
                        post={post}
                        scrollRootRef={redditScrollRef}
                        onClick={handleRedditPostClick}
                        onImageClick={(url) => setSelectedImageUrl(url)}
                      />
                    ))}

                    <div className="py-8 flex justify-center">
                      <button
                        type="button"
                        disabled={isLoadingMoreReddit}
                        onClick={handleLoadMoreReddit}
                        className="flex items-center gap-2 text-purple-400 bg-purple-500/10 hover:bg-purple-500/20 px-4 py-2 rounded-full border border-purple-500/25 shadow-[0_0_15px_rgba(168,85,247,0.15)] text-xs font-semibold uppercase tracking-wider cursor-pointer disabled:opacity-50"
                      >
                        <RefreshCw className={`w-3.5 h-3.5 ${isLoadingMoreReddit ? 'animate-spin' : ''}`} />
                        {isLoadingMoreReddit ? 'Loading More Posts' : 'Carica altri post'}
                      </button>
                    </div>
                  </div>
                )}
              </div>
            </div>
          </div>
        </div>

        {/* Floating Action Stack */}
        <div
          className={`absolute right-6 bottom-24 flex flex-col gap-4 z-30 items-center transition-[transform,opacity] duration-300 ease-[cubic-bezier(0.22,1,0.36,1)] transform-gpu will-change-[transform,opacity] ${
            navBarVisible && !selectedRedditPostId && !selectedImageUrl && !webViewUrl
              ? 'translate-x-0 opacity-100'
              : 'translate-x-24 opacity-0 pointer-events-none'
          }`}
        >
          <motion.button
            whileTap={{ scale: 0.9 }}
            onClick={() => setIsSearchOpen((prev) => !prev)}
            className={`w-10 h-10 rounded-full shadow-lg flex items-center justify-center transition-colors cursor-pointer ${
              isSearchOpen
                ? 'bg-indigo-600 text-white'
                : 'bg-gray-800 text-indigo-400 hover:bg-gray-700'
            }`}
            aria-label={isSearchOpen ? 'Close search' : 'Open search'}
          >
            <Search className="w-5 h-5" />
          </motion.button>

          {(filter === 'inbox' || filter === 'reddit') && (
            <motion.button
              whileTap={{ scale: 0.9 }}
              onClick={() => (filter === 'reddit' ? handleRefreshReddit() : handleRefreshFeeds())}
              className={`w-10 h-10 rounded-full shadow-lg flex items-center justify-center transition-all border cursor-pointer ${
                (filter === 'reddit' ? isRedditRefreshing : isRefreshing)
                  ? 'bg-red-950/90 text-red-400 border-red-500/60'
                  : 'bg-gray-800 text-indigo-400 hover:bg-gray-700 border-transparent'
              }`}
              aria-label="Aggiorna"
            >
              {(filter === 'reddit' ? isRedditRefreshing : isRefreshing) ? (
                <div className="relative flex items-center justify-center w-full h-full">
                  <RefreshCw className="w-5 h-5 animate-spin text-red-400/30 absolute" />
                  <X className="w-4 h-4 text-red-400 relative z-10" />
                </div>
              ) : (
                <RefreshCw className="w-5 h-5" />
              )}
            </motion.button>
          )}

          {filter !== 'saved' && (
            <motion.button
              whileTap={{ scale: 0.9 }}
              onClick={() => setIsMarkAllReadOpen(true)}
              className={`w-14 h-14 text-white rounded-full shadow-lg flex items-center justify-center transition-colors cursor-pointer ${
                filter === 'reddit'
                  ? 'bg-purple-600 hover:bg-purple-700 shadow-purple-500/20'
                  : 'bg-blue-600 hover:bg-blue-700 shadow-blue-500/20'
              }`}
              aria-label="Mark all as read"
            >
              <Check className="w-6 h-6" />
            </motion.button>
          )}
        </div>

        {/* Floating Rounded Bottom Navigation Bar with Hide on Scroll */}
        <div
          className={`absolute bottom-5 left-4 right-4 z-40 flex justify-around py-3 px-4 rounded-3xl backdrop-blur-2xl shadow-2xl border transition-[transform,opacity] duration-300 ease-[cubic-bezier(0.22,1,0.36,1)] transform-gpu will-change-[transform,opacity] ${bottomBarChrome} ${
            navBarVisible && !selectedRedditPostId && !selectedImageUrl && !webViewUrl
              ? 'translate-y-0 opacity-100'
              : 'translate-y-24 opacity-0 pointer-events-none'
          }`}
        >
          <motion.button
            whileTap={{ scale: 0.9 }}
            onClick={() => handleBottomBarTap('saved')}
            className={`relative p-2.5 rounded-full outline-none transition-colors cursor-pointer ${
              !isSettingsOpen && filter === 'saved'
                ? 'text-yellow-500'
                : 'text-gray-500 hover:text-gray-300'
            }`}
            aria-label="Saved articles"
          >
            {!isSettingsOpen && filter === 'saved' && (
              <motion.div
                layoutId="activeNavPill"
                className="absolute inset-0 rounded-full bg-yellow-500/15 border border-yellow-500/30 shadow-[0_0_12px_rgba(234,179,8,0.25)]"
                transition={{ type: 'spring', stiffness: 400, damping: 32 }}
              />
            )}
            <Star
              className={`w-6 h-6 relative z-10 transition-transform ${
                !isSettingsOpen && filter === 'saved'
                  ? 'scale-105 drop-shadow-[0_0_8px_rgba(234,179,8,0.5)]'
                  : ''
              }`}
            />
            {savedCount > 0 && (
              <span className="absolute -top-1 -right-1 bg-yellow-500 text-black text-[10px] font-bold px-1.5 py-0.5 rounded-full border-2 border-black z-20">
                {savedCount > 99 ? '99+' : savedCount}
              </span>
            )}
          </motion.button>

          <motion.button
            whileTap={{ scale: 0.9 }}
            onClick={() => handleBottomBarTap('inbox')}
            className={`relative p-2.5 rounded-full outline-none transition-colors cursor-pointer ${
              !isSettingsOpen && filter === 'inbox'
                ? 'text-blue-500'
                : 'text-gray-500 hover:text-gray-300'
            }`}
            aria-label="Inbox"
          >
            {!isSettingsOpen && filter === 'inbox' && (
              <motion.div
                layoutId="activeNavPill"
                className="absolute inset-0 rounded-full bg-blue-500/15 border border-blue-500/30 shadow-[0_0_12px_rgba(59,130,246,0.25)]"
                transition={{ type: 'spring', stiffness: 400, damping: 32 }}
              />
            )}
            <Inbox
              className={`w-6 h-6 relative z-10 transition-transform ${
                !isSettingsOpen && filter === 'inbox'
                  ? 'scale-105 drop-shadow-[0_0_8px_rgba(59,130,246,0.5)]'
                  : ''
              }`}
            />
            {unreadCount > 0 && (
              <span className="absolute -top-1 -right-1 bg-blue-500 text-white text-[10px] font-bold px-1.5 py-0.5 rounded-full border-2 border-black z-20">
                {unreadCount > 99 ? '99+' : unreadCount}
              </span>
            )}
          </motion.button>

          <motion.button
            whileTap={{ scale: 0.9 }}
            onClick={() => handleBottomBarTap('reddit')}
            className={`relative p-2.5 rounded-full outline-none transition-colors cursor-pointer ${
              !isSettingsOpen && filter === 'reddit'
                ? 'text-purple-500'
                : 'text-gray-500 hover:text-gray-300'
            }`}
            aria-label="Reddit"
          >
            {!isSettingsOpen && filter === 'reddit' && (
              <motion.div
                layoutId="activeNavPill"
                className="absolute inset-0 rounded-full bg-purple-500/15 border border-purple-500/30 shadow-[0_0_12px_rgba(168,85,247,0.25)]"
                transition={{ type: 'spring', stiffness: 400, damping: 32 }}
              />
            )}
            <MessageSquare
              className={`w-6 h-6 relative z-10 transition-transform ${
                !isSettingsOpen && filter === 'reddit'
                  ? 'scale-105 drop-shadow-[0_0_8px_rgba(168,85,247,0.5)]'
                  : ''
              }`}
            />
            {redditUnreadCount > 0 && (
              <span className="absolute -top-1 -right-1 bg-purple-500 text-white text-[10px] font-bold px-1.5 py-0.5 rounded-full border-2 border-black z-20">
                {redditUnreadCount > 99 ? '99+' : redditUnreadCount}
              </span>
            )}
          </motion.button>

          <motion.button
            whileTap={{ scale: 0.9 }}
            onClick={() => setIsSettingsOpen((prev) => !prev)}
            className={`relative p-2.5 rounded-full outline-none transition-colors cursor-pointer ${
              isSettingsOpen ? 'text-indigo-400' : 'text-gray-500 hover:text-gray-300'
            }`}
            aria-label="Settings"
          >
            {isSettingsOpen && (
              <motion.div
                layoutId="activeNavPill"
                className="absolute inset-0 rounded-full bg-indigo-500/15 border border-indigo-500/30 shadow-[0_0_12px_rgba(79,70,229,0.25)]"
                transition={{ type: 'spring', stiffness: 400, damping: 32 }}
              />
            )}
            <Settings className="w-6 h-6 relative z-10" />
          </motion.button>
        </div>
        </div>

        {/* Mark All As Read Confirmation Dialog */}
        <AnimatePresence>
          {isMarkAllReadOpen && (
            <div
              key="mark-all-read-modal"
              className="absolute inset-0 z-50 flex items-center justify-center p-4 bg-black/55 backdrop-blur-sm"
            >
              <motion.div
                initial={{ opacity: 0, scale: 0.95 }}
                animate={{ opacity: 1, scale: 1 }}
                exit={{ opacity: 0, scale: 0.95 }}
                className="w-full max-w-sm p-6 rounded-3xl backdrop-blur-xl border border-white/10 bg-black/60 shadow-[0_8px_32px_rgba(0,0,0,0.45)]"
              >
                <h3 className="text-lg font-bold mb-2 text-gray-100">Mark all as read?</h3>
                <p className="text-sm text-gray-400 mb-6">
                  This will mark all articles in the current view as read.
                </p>
                <div className="flex gap-3">
                  <button
                    onClick={() => setIsMarkAllReadOpen(false)}
                    className="flex-1 py-2.5 rounded-xl font-medium bg-gray-800 text-gray-100 cursor-pointer"
                  >
                    Cancel
                  </button>
                  <button
                    onClick={handleMarkAllRead}
                    className={`flex-1 py-2.5 rounded-full font-medium text-white transition-colors cursor-pointer ${
                      filter === 'reddit'
                        ? 'bg-purple-600 hover:bg-purple-700'
                        : 'bg-blue-600 hover:bg-blue-700'
                    }`}
                  >
                    Mark All
                  </button>
                </div>
              </motion.div>
            </div>
          )}
        </AnimatePresence>

        {/* Settings Modal (Step 5) */}
        <SettingsModal
          isOpen={isSettingsOpen}
          onClose={() => setIsSettingsOpen(false)}
          settings={settings}
          onUpdateSettings={setSettings}
          feeds={feeds}
          articles={articles}
          subreddits={subreddits}
          redditPosts={redditPosts}
          onAddFeedClick={() => setIsAddFeedOpen(true)}
          onAddSubredditClick={() => setIsAddSubredditOpen(true)}
          onUpdateFeed={handleUpdateFeed}
          onRemoveFeed={handleRemoveFeed}
          onRemoveSubreddit={handleRemoveSubreddit}
          onImportOpmlFeeds={handleImportOpmlFeeds}
          onImportJsonBackup={handleImportJsonBackup}
          errorLogs={errorLogs}
          onClearErrorLogs={() => setErrorLogs([])}
        />

        <AddFeedDialog
          isOpen={isAddFeedOpen}
          isLoading={isAddingFeed}
          error={addFeedError}
          onClose={() => {
            setIsAddFeedOpen(false);
            setAddFeedError(null);
          }}
          onAddFeed={handleAddFeed}
        />

        <AddSubredditDialog
          isOpen={isAddSubredditOpen}
          isLoading={isAddingSubreddit}
          error={addSubredditError}
          onClose={() => {
            setIsAddSubredditOpen(false);
            setAddSubredditError(null);
          }}
          onAddSubreddit={handleAddSubreddit}
        />

        <AnimatePresence>
          {selectedRedditPost && (
            <RedditPostReader
              key="reddit-reader-overlay"
              post={selectedRedditPost}
              onClose={() => setSelectedRedditPostId(null)}
              onImageClick={(url) => setSelectedImageUrl(url)}
              onOpenWebUrl={(url) => setWebViewUrl(url)}
              onUpdateStats={handleUpdateRedditStats}
              onPrev={handlePrevRedditPost}
              onNext={handleNextRedditPost}
              hasPrev={hasPrevRedditPost}
              hasNext={hasNextRedditPost}
            />
          )}
        </AnimatePresence>

        <AnimatePresence>
          {webViewUrl && (
            <InAppWebView
              key="in-app-webview"
              url={webViewUrl}
              onClose={() => setWebViewUrl(null)}
            />
          )}
        </AnimatePresence>

        <AnimatePresence>
          {selectedImageUrl && (
            <ImageViewer
              key="fullscreen-image-viewer"
              imageUrl={selectedImageUrl}
              onClose={() => setSelectedImageUrl(null)}
            />
          )}
        </AnimatePresence>
      </div>
    </div>
  );
}
