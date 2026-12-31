/**
 * flusso2 Web Preview Companion (1:1 UI/UX parity with `android-native/` Jetpack Compose app).
 *
 * Key invariants for future maintainers / AI agents:
 * - **RSS Inbox auto-read**: Unread articles become read immediately when exiting even partially
 *   past the top edge (only if previously seen at/below viewport) OR after `DWELL_READ_MS` (2000 ms)
 *   continuously at least partially visible on screen — including while scrolled to the top.
 * - **Refresh policy**: Manual pull/button or app startup ONLY (no background RSS polling or
 *   new-content notifications). Always keep the "Mark All as Read" action accessible in RSS Inbox.
 * - **Modular podcasts**: All podcast imports, state, UI, and handlers are wrapped in balanced
 *   `[PODCASTS-MODULE:BEGIN]` / `[PODCASTS-MODULE:END]` markers for clean removal or auditing.
 * - **Favorite accents**: Saved podcast episodes use the amber/yellow accent everywhere (cards,
 *   expanded media controls panel, and mini/badge styling).
 */
import React, { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Check,
  ChevronDown,
  Flame,
  // [PODCASTS-MODULE:BEGIN]
  Headphones,
  // [PODCASTS-MODULE:END]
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
import { SettingsModal } from './components/SettingsModal';
import {
  discoverFeedUrl,
  parseRssOrAtom,
  proxyFetch,
  refreshAllFeedsClient,
} from './services/rssEngine';
import { fetchSubredditPosts, resolveSubreddit } from './services/redditEngine';
import { preloadImages } from './utils/imagePreloader';
import { useDebouncedStorage } from './utils/useDebouncedStorage';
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
// [PODCASTS-MODULE:BEGIN]
import {
  PodcastDetailModalHost,
  PodcastEpisodeCard,
  PodcastMiniPlayer,
  PodcastSearchDialog,
  PodcastsExportOptionTile,
  PodcastsImportOptionTile,
  PodcastsSection,
  PodcastsSettingsAccordion,
  usePodcastsFeature,
} from './features/podcasts';
// [PODCASTS-MODULE:END]

// [PODCASTS-MODULE:BEGIN]
const SECTIONS: FlussoSection[] = ['saved', 'inbox', 'podcasts', 'reddit'];
// [PODCASTS-MODULE:END]
const STORAGE_FEEDS_KEY = 'flusso2_feeds_v1';
const STORAGE_ARTICLES_KEY = 'flusso2_articles_v1';
const STORAGE_SUBREDDITS_KEY = 'flusso2_subreddits_v1';
const STORAGE_REDDIT_POSTS_KEY = 'flusso2_reddit_posts_v1';
const STORAGE_SETTINGS_KEY = 'flusso2_settings_v1';

const defaultSettings: AppSettings = {
  swipeLeftAction: 'none',
  swipeRightAction: 'none',
  fontSize: 'large',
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
  const [settings] = useState<AppSettings>(() =>
    normalizeSettings(loadStored<AppSettings>(STORAGE_SETTINGS_KEY, defaultSettings))
  );
  const [errorLogs, setErrorLogs] = useState<string[]>([]);

  const [isSearchOpen, setIsSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const appViewportRef = useRef<HTMLDivElement | null>(null);
  const searchDrawerObserverRef = useRef<ResizeObserver | null>(null);
  const setSearchDrawerEl = useCallback((el: HTMLDivElement | null) => {
    searchDrawerObserverRef.current?.disconnect();
    searchDrawerObserverRef.current = null;
    const viewport = appViewportRef.current;
    if (!el) {
      viewport?.style.setProperty('--search-drawer-offset', '0px');
      return;
    }
    const updateOffset = () => {
      const target = appViewportRef.current;
      if (!target) return;
      const h = el.getBoundingClientRect().height;
      const mt = h > 0 ? Math.min(h, parseFloat(getComputedStyle(el).marginTop) || 0) : 0;
      target.style.setProperty('--search-drawer-offset', `${Math.round(h + mt)}px`);
    };
    updateOffset();
    if (typeof ResizeObserver !== 'undefined') {
      const ro = new ResizeObserver(updateOffset);
      ro.observe(el);
      searchDrawerObserverRef.current = ro;
    }
  }, []);
  useEffect(() => () => {
    searchDrawerObserverRef.current?.disconnect();
    searchDrawerObserverRef.current = null;
  }, []);
  // [PODCASTS-MODULE:BEGIN]
  const podcastsFeature = usePodcastsFeature(searchQuery);
  const [openPodcastInfoId, setOpenPodcastInfoId] = useState<string | null>(null);
  const handleOpenPodcastInfo = useCallback((podcastId: string) => {
    setOpenPodcastInfoId(podcastId);
  }, []);
  // [PODCASTS-MODULE:END]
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
  // [PODCASTS-MODULE:BEGIN]
  const podcastsScrollRef = useRef<HTMLDivElement>(null);
  // [PODCASTS-MODULE:END]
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
    if (shouldRefresh) {
      const canRefresh = section === 'inbox' ? feeds.length > 0 : subreddits.length > 0;
      if (canRefresh) {
        setPullIndicatorVisual(section, PULL_REFRESH_THRESHOLD, true);
        if (section === 'inbox') {
          handleRefreshFeeds();
        } else {
          handleRefreshReddit();
        }
        return;
      }
    }
    setPullIndicatorVisual(section, 0, true);
  };

  useEffect(() => {
    if (!isRefreshing) {
      setPullIndicatorVisual('inbox', 0, true);
    }
  }, [isRefreshing]);

  useEffect(() => {
    if (!isRedditRefreshing) {
      setPullIndicatorVisual('reddit', 0, true);
    }
  }, [isRedditRefreshing]);

  useDebouncedStorage(STORAGE_FEEDS_KEY, feeds, 600);
  useDebouncedStorage(STORAGE_ARTICLES_KEY, articles, 700);
  useDebouncedStorage(STORAGE_SUBREDDITS_KEY, subreddits, 600);
  useDebouncedStorage(STORAGE_REDDIT_POSTS_KEY, redditPosts, 700);
  useDebouncedStorage(STORAGE_SETTINGS_KEY, settings, 400);

  const scrollToTop = useCallback(() => {
    const activeRef =
      filter === 'saved'
        ? savedScrollRef.current
        // [PODCASTS-MODULE:BEGIN]
        : filter === 'podcasts'
          ? podcastsScrollRef.current
        // [PODCASTS-MODULE:END]
        : filter === 'reddit'
          ? redditScrollRef.current
          : inboxScrollRef.current;
    activeRef?.scrollTo({ top: 0, behavior: 'smooth' });
  }, [filter]);

  const prevSelectedArticleIdRef = useRef<string | null>(null);
  const articleExpandedAtRef = useRef<number>(0);
  const skipArticleRestoreScrollRef = useRef<boolean>(false);
  const [autoCollapsedArticleId, setAutoCollapsedArticleId] = useState<string | null>(null);
  const articleScrollAnchorRef = useRef<{ scrollRoot: HTMLElement; selector: string; oldTop: number } | null>(null);
  const pendingNextArticleIdRef = useRef<string | null>(null);
  const currentArticleListRef = useRef<Article[]>([]);

  const redditExpandedAtRef = useRef<number>(0);
  const skipRedditRestoreScrollRef = useRef<boolean>(false);
  const [autoCollapsedRedditId, setAutoCollapsedRedditId] = useState<string | null>(null);
  const redditScrollAnchorRef = useRef<{ scrollRoot: HTMLElement; selector: string; oldTop: number } | null>(null);

  const captureVisibleAnchor = (
    scrollRoot: HTMLElement,
    itemSelector: string,
    excludeEl: HTMLElement,
    rootTop: number,
    rootBottom: number
  ): { scrollRoot: HTMLElement; selector: string; oldTop: number } | null => {
    const candidates = Array.from(scrollRoot.querySelectorAll<HTMLElement>(itemSelector));
    let best: HTMLElement | null = null;
    let bestTop = Infinity;
    for (const node of candidates) {
      if (node === excludeEl) continue;
      const r = node.getBoundingClientRect();
      if (r.bottom > rootTop + 8 && r.top < rootBottom - 8 && r.top < bestTop) {
        best = node;
        bestTop = r.top;
      }
    }
    if (!best) return null;
    let selector = '';
    if (best.dataset.savedArticleId) {
      selector = `[data-saved-article-id="${CSS.escape(best.dataset.savedArticleId)}"]`;
    } else if (best.dataset.inboxArticleId) {
      selector = `[data-inbox-article-id="${CSS.escape(best.dataset.inboxArticleId)}"]`;
    } else if (best.dataset.redditPostId) {
      selector = `[data-reddit-post-id="${CSS.escape(best.dataset.redditPostId)}"]`;
    } else if (best.dataset.podcastEpisodeId) {
      selector = `[data-podcast-episode-id="${CSS.escape(best.dataset.podcastEpisodeId)}"]`;
    }
    return selector ? { scrollRoot, selector, oldTop: bestTop } : null;
  };

  useLayoutEffect(() => {
    if (selectedArticleId !== null) return;
    const anchor = articleScrollAnchorRef.current;
    if (!anchor) return;
    articleScrollAnchorRef.current = null;
    const node = anchor.scrollRoot.querySelector<HTMLElement>(anchor.selector);
    if (node) {
      const delta = node.getBoundingClientRect().top - anchor.oldTop;
      if (Math.abs(delta) > 0.5) {
        anchor.scrollRoot.scrollTop = Math.max(0, anchor.scrollRoot.scrollTop + delta);
        lastScrollTopRef.current = anchor.scrollRoot.scrollTop;
      }
    }
    const raf = window.requestAnimationFrame(() => setAutoCollapsedArticleId(null));
    return () => window.cancelAnimationFrame(raf);
  }, [selectedArticleId]);

  useLayoutEffect(() => {
    if (selectedRedditPostId !== null) return;
    const anchor = redditScrollAnchorRef.current;
    if (!anchor) return;
    redditScrollAnchorRef.current = null;
    const node = anchor.scrollRoot.querySelector<HTMLElement>(anchor.selector);
    if (node) {
      const delta = node.getBoundingClientRect().top - anchor.oldTop;
      if (Math.abs(delta) > 0.5) {
        anchor.scrollRoot.scrollTop = Math.max(0, anchor.scrollRoot.scrollTop + delta);
        lastScrollTopRef.current = anchor.scrollRoot.scrollTop;
      }
    }
    const raf = window.requestAnimationFrame(() => setAutoCollapsedRedditId(null));
    return () => window.cancelAnimationFrame(raf);
  }, [selectedRedditPostId]);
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
      articleExpandedAtRef.current = performance.now();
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
      if (skipArticleRestoreScrollRef.current) {
        skipArticleRestoreScrollRef.current = false;
        pendingNextArticleIdRef.current = null;
        scheduleVisibleRefresh([0, 60, 160, 280, 380]);
        prevSelectedArticleIdRef.current = null;
        return () => {
          timers.forEach((t) => window.clearTimeout(t));
        };
      }
      setNavBarVisible(true);
      const pendingNextId = pendingNextArticleIdRef.current;
      pendingNextArticleIdRef.current = null;
      const scrollRoot = getScrollRoot();
      const scrollToNext = (behavior: ScrollBehavior) => {
        if (!scrollRoot) return;
        const prevEl = getArticleEl(prevId);
        const targetEl =
          (pendingNextId ? getArticleEl(pendingNextId) : null) ||
          (prevEl?.nextElementSibling as HTMLElement | null) ||
          prevEl;
        if (!targetEl) return;
        const rootTop = scrollRoot.getBoundingClientRect().top;
        const elTop = targetEl.getBoundingClientRect().top;
        const maxScroll = Math.max(0, scrollRoot.scrollHeight - scrollRoot.clientHeight);
        const targetTop = Math.min(maxScroll, Math.max(0, scrollRoot.scrollTop + (elTop - rootTop) - 66));
        lastScrollTopRef.current = targetTop;
        scrollRoot.scrollTo({ top: targetTop, behavior });
      };
      raf1 = window.requestAnimationFrame(() => {
        raf2 = window.requestAnimationFrame(() => {
          scrollToNext('smooth');
          timers.push(window.setTimeout(() => {
            scrollToNext('auto');
            setAutoCollapsedArticleId((curr) => (curr === prevId ? null : curr));
          }, 260));
        });
      });
      scheduleVisibleRefresh([0, 60, 160, 280, 380]);
      prevSelectedArticleIdRef.current = null;
      return () => {
        if (raf1) window.cancelAnimationFrame(raf1);
        if (raf2) window.cancelAnimationFrame(raf2);
        timers.forEach((t) => window.clearTimeout(t));
      };
    }

    prevSelectedArticleIdRef.current = selectedArticleId;
  }, [selectedArticleId, filter]);

  const prevSelectedRedditPostIdRef = useRef<string | null>(null);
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

    const scrollRoot = redditScrollRef.current;
    const getPostEl = (id: string) => document.querySelector<HTMLElement>(`[data-reddit-post-id="${id}"]`);
    const prevId = prevSelectedRedditPostIdRef.current;

    if (selectedRedditPostId && selectedRedditPostId !== prevId) {
      const id = selectedRedditPostId;
      redditExpandedAtRef.current = performance.now();
      setNavBarVisible(true);
      raf1 = window.requestAnimationFrame(() => {
        raf2 = window.requestAnimationFrame(() => {
          const el = getPostEl(id);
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
      prevSelectedRedditPostIdRef.current = selectedRedditPostId;
      return () => {
        if (raf1) window.cancelAnimationFrame(raf1);
        if (raf2) window.cancelAnimationFrame(raf2);
        timers.forEach((t) => window.clearTimeout(t));
      };
    }

    if (prevId && !selectedRedditPostId) {
      if (skipRedditRestoreScrollRef.current) {
        skipRedditRestoreScrollRef.current = false;
        scheduleVisibleRefresh([0, 60, 160, 280, 380]);
        prevSelectedRedditPostIdRef.current = null;
        return () => {
          timers.forEach((t) => window.clearTimeout(t));
        };
      }
      setNavBarVisible(true);
      const el = getPostEl(prevId);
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
      prevSelectedRedditPostIdRef.current = null;
      return () => {
        timers.forEach((t) => window.clearTimeout(t));
      };
    }

    prevSelectedRedditPostIdRef.current = selectedRedditPostId;
  }, [selectedRedditPostId]);

  // [PODCASTS-MODULE:BEGIN]
  const prevSelectedPodcastEpIdRef = useRef<string | null>(null);
  const podcastExpandedAtRef = useRef<number>(0);
  const skipPodcastRestoreScrollRef = useRef<boolean>(false);
  const [autoCollapsedPodcastEpId, setAutoCollapsedPodcastEpId] = useState<string | null>(null);
  const podcastScrollAnchorRef = useRef<{ scrollRoot: HTMLElement; selector: string; oldTop: number } | null>(null);
  useLayoutEffect(() => {
    if (podcastsFeature.selectedEpisodeId !== null) return;
    const anchor = podcastScrollAnchorRef.current;
    if (!anchor) return;
    podcastScrollAnchorRef.current = null;
    const node = anchor.scrollRoot.querySelector<HTMLElement>(anchor.selector);
    if (node) {
      const delta = node.getBoundingClientRect().top - anchor.oldTop;
      if (Math.abs(delta) > 0.5) {
        anchor.scrollRoot.scrollTop = Math.max(0, anchor.scrollRoot.scrollTop + delta);
        lastScrollTopRef.current = anchor.scrollRoot.scrollTop;
      }
    }
    const raf = window.requestAnimationFrame(() => setAutoCollapsedPodcastEpId(null));
    return () => window.cancelAnimationFrame(raf);
  }, [podcastsFeature.selectedEpisodeId]);
  useEffect(() => {
    const timers: number[] = [];
    let raf1 = 0;
    let raf2 = 0;
    const scrollRoot = filter === 'saved' ? savedScrollRef.current : podcastsScrollRef.current;
    const getEpEl = (id: string) => scrollRoot?.querySelector<HTMLElement>(`[data-podcast-episode-id="${id}"]`) || null;
    const prevId = prevSelectedPodcastEpIdRef.current;
    const curId = podcastsFeature.selectedEpisodeId;
    const scheduleVisibleRefresh = (delays: number[]) => {
      window.dispatchEvent(new Event('flusso:refresh-visible'));
      for (const ms of delays) {
        timers.push(window.setTimeout(() => window.dispatchEvent(new Event('flusso:refresh-visible')), ms));
      }
    };
    if (curId && curId !== prevId) {
      podcastExpandedAtRef.current = performance.now();
      setNavBarVisible(true);
      raf1 = window.requestAnimationFrame(() => {
        raf2 = window.requestAnimationFrame(() => {
          const el = getEpEl(curId);
          if (el && scrollRoot) {
            const rootTop = scrollRoot.getBoundingClientRect().top;
            const elTop = el.getBoundingClientRect().top;
            const maxScroll = Math.max(0, scrollRoot.scrollHeight - scrollRoot.clientHeight);
            const targetTop = Math.min(maxScroll, Math.max(0, scrollRoot.scrollTop + (elTop - rootTop) - 66));
            lastScrollTopRef.current = targetTop;
            scrollRoot.scrollTo({ top: targetTop, behavior: 'smooth' });
          }
          scheduleVisibleRefresh([60, 180, 340, 420]);
        });
      });
      prevSelectedPodcastEpIdRef.current = curId;
      return () => {
        if (raf1) window.cancelAnimationFrame(raf1);
        if (raf2) window.cancelAnimationFrame(raf2);
        timers.forEach((t) => window.clearTimeout(t));
      };
    }
    if (prevId && !curId) {
      if (skipPodcastRestoreScrollRef.current) {
        skipPodcastRestoreScrollRef.current = false;
        scheduleVisibleRefresh([0, 60, 160, 280, 380]);
        prevSelectedPodcastEpIdRef.current = null;
        return () => {
          timers.forEach((t) => window.clearTimeout(t));
        };
      }
      setNavBarVisible(true);
      const el = getEpEl(prevId);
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
      prevSelectedPodcastEpIdRef.current = null;
      return () => {
        timers.forEach((t) => window.clearTimeout(t));
      };
    }
    prevSelectedPodcastEpIdRef.current = curId;
  }, [podcastsFeature.selectedEpisodeId, filter]);
  // [PODCASTS-MODULE:END]

  const DWELL_READ_MS = 2000;
  const pendingReadSinceRef = useRef<Map<string, number>>(new Map());
  const readTimeoutRef = useRef<number | null>(null);
  const eligibleForTopPassRef = useRef<Set<string>>(new Set());
  const isRefreshingRef = useRef(isRefreshing);
  const postRefreshGuardUntilRef = useRef<number>(0);
  const [isPageVisible, setIsPageVisible] = useState(
    () => (typeof document === 'undefined' ? true : !document.hidden)
  );
  const isInboxDwellPaused =
    isSettingsOpen ||
    Boolean(selectedImageUrl) ||
    Boolean(webViewUrl) ||
    isMarkAllReadOpen ||
    isAddFeedOpen ||
    isAddSubredditOpen ||
    // [PODCASTS-MODULE:BEGIN]
    podcastsFeature.isAddOpen ||
    // [PODCASTS-MODULE:END]
    !isPageVisible;
  const isInboxDwellPausedRef = useRef(isInboxDwellPaused);

  useEffect(() => {
    isInboxDwellPausedRef.current = isInboxDwellPaused;
  }, [isInboxDwellPaused]);

  useEffect(() => {
    const onVisibilityChange = () => setIsPageVisible(!document.hidden);
    document.addEventListener('visibilitychange', onVisibilityChange);
    return () => document.removeEventListener('visibilitychange', onVisibilityChange);
  }, []);

  useEffect(() => {
    isRefreshingRef.current = isRefreshing;
  }, [isRefreshing]);

  const clearPendingReadTimers = useCallback(() => {
    pendingReadSinceRef.current.clear();
    if (readTimeoutRef.current !== null) {
      window.clearTimeout(readTimeoutRef.current);
      readTimeoutRef.current = null;
    }
  }, []);

  useEffect(() => {
    return () => clearPendingReadTimers();
  }, [clearPendingReadTimers]);

  const commitMarkRead = useCallback((ids: string[]) => {
    if (ids.length === 0) return;
    const idSet = new Set(ids);
    const now = Date.now();
    if (inboxUnreadOnly) {
      setStickyUnreadIds((prev) => {
        const next = new Set(prev);
        idSet.forEach((id) => next.add(id));
        return next;
      });
    }
    setArticles((prev) =>
      prev.map((a) => (idSet.has(a.id) && !a.isRead ? { ...a, isRead: 1, readAt: now } : a))
    );
  }, [inboxUnreadOnly]);

  const markArticlesReadNow = useCallback((ids: string[]) => {
    if (ids.length === 0) return;
    ids.forEach((id) => pendingReadSinceRef.current.delete(id));
    commitMarkRead(ids);
  }, [commitMarkRead]);

  const scheduleNextDwellFlush = useCallback(() => {
    if (readTimeoutRef.current !== null) {
      window.clearTimeout(readTimeoutRef.current);
      readTimeoutRef.current = null;
    }
    if (pendingReadSinceRef.current.size === 0) return;

    const now = Date.now();
    let nextWaitMs = DWELL_READ_MS;
    pendingReadSinceRef.current.forEach((sinceMs) => {
      const remaining = DWELL_READ_MS - (now - sinceMs);
      if (remaining < nextWaitMs) nextWaitMs = remaining;
    });

    readTimeoutRef.current = window.setTimeout(() => {
      readTimeoutRef.current = null;
      if (isRefreshingRef.current || isInboxDwellPausedRef.current || Date.now() < postRefreshGuardUntilRef.current) {
        clearPendingReadTimers();
        return;
      }
      const flushNow = Date.now();
      const readyIds: string[] = [];
      pendingReadSinceRef.current.forEach((sinceMs, id) => {
        if (flushNow - sinceMs >= DWELL_READ_MS) {
          readyIds.push(id);
          pendingReadSinceRef.current.delete(id);
        }
      });
      if (readyIds.length > 0) {
        commitMarkRead(readyIds);
      }
      scheduleNextDwellFlush();
    }, Math.max(50, nextWaitMs));
  }, [clearPendingReadTimers, commitMarkRead]);

  const syncVisibleReadTimers = useCallback((visibleIds: string[]) => {
    const visibleSet = new Set(visibleIds);
    const now = Date.now();
    let changed = false;
    pendingReadSinceRef.current.forEach((_sinceMs, id) => {
      if (!visibleSet.has(id)) {
        pendingReadSinceRef.current.delete(id);
        changed = true;
      }
    });
    visibleSet.forEach((id) => {
      if (!pendingReadSinceRef.current.has(id)) {
        pendingReadSinceRef.current.set(id, now);
        changed = true;
      }
    });
    if (pendingReadSinceRef.current.size === 0) {
      if (readTimeoutRef.current !== null) {
        window.clearTimeout(readTimeoutRef.current);
        readTimeoutRef.current = null;
      }
    } else if (changed || readTimeoutRef.current === null) {
      scheduleNextDwellFlush();
    }
  }, [scheduleNextDwellFlush]);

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
        let cursor = 0;
        const workerCount = Math.min(3, subreddits.length);

        await Promise.all(
          Array.from({ length: workerCount }, async () => {
            while (cursor < subreddits.length) {
              const sub = subreddits[cursor++];
              try {
                const res = await fetchSubredditPosts(sub, sort);
                if (res.after) redditCursorsRef.current[sub.name.toLowerCase()] = res.after;
                fetchedAll.push(...res.posts);
              } catch (err: any) {
                lastErr = err?.message || `Errore su r/${sub.name}`;
              }
            }
          })
        );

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
      return;
    }

    if (target === filter) {
      if (filter === 'inbox') {
        setStickyUnreadIds(new Set());
        setInboxUnreadOnly((prev) => !prev);
        inboxScrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
      } else if (filter === 'saved') {
        savedScrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
      // [PODCASTS-MODULE:BEGIN]
      } else if (filter === 'podcasts') {
        podcastsScrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
      // [PODCASTS-MODULE:END]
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
    setSelectedRedditPostId(null);
    // [PODCASTS-MODULE:BEGIN]
    podcastsFeature.handleCollapseEpisode();
    podcastsFeature.setPodcastFilter('all');
    // [PODCASTS-MODULE:END]
    setFilter(target);
    setSourceFilter('all');
    setSubredditFilter('all');
    setSearchQuery('');
    setIsSearchOpen(false);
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
    setSelectedRedditPostId(null);
    // [PODCASTS-MODULE:BEGIN]
    podcastsFeature.handleCollapseEpisode();
    podcastsFeature.setPodcastFilter('all');
    // [PODCASTS-MODULE:END]
    setFilter(target);
    setSourceFilter('all');
    setSubredditFilter('all');
    setSearchQuery('');
    setIsSearchOpen(false);
    if (target === 'reddit' && redditPosts.length === 0 && subreddits.length > 0) {
      handleRefreshReddit(redditSort);
    }
  };

  const handleRefreshFeeds = useCallback(async (silent = false) => {
    if (isRefreshing) {
      refreshAbortRef.current?.abort();
      refreshAbortRef.current = null;
      setIsRefreshing(false);
      setProgress(null);
      return;
    }
    if (feeds.length === 0) return;

    setStickyUnreadIds(new Set());
    clearPendingReadTimers();
    eligibleForTopPassRef.current.clear();
    isRefreshingRef.current = true;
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
      clearPendingReadTimers();
      eligibleForTopPassRef.current.clear();
      postRefreshGuardUntilRef.current = Date.now() + (silent ? 250 : 900);
      isRefreshingRef.current = false;
      setIsRefreshing(false);
      setProgress(null);
      refreshAbortRef.current = null;
      if (!silent) {
        scrollToTop();
      }
    }
  }, [isRefreshing, feeds, articles, clearPendingReadTimers, scrollToTop]);

  const hasAutoRefreshedOnStartupRef = useRef(false);
  useEffect(() => {
    if (hasAutoRefreshedOnStartupRef.current) return;
    hasAutoRefreshedOnStartupRef.current = true;
    if (feeds.length > 0) {
      void handleRefreshFeeds(true);
    }
    if (subreddits.length > 0) {
      void handleRefreshReddit();
    }
    // [PODCASTS-MODULE:BEGIN]
    if (podcastsFeature.podcasts.length > 0) {
      void podcastsFeature.startupSyncPodcasts();
    }
    // [PODCASTS-MODULE:END]
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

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

  const handleArticleClick = useCallback(
    (article: Article) => {
      if (selectedArticleId === article.id) {
        const list = currentArticleListRef.current;
        const idx = list.findIndex((a) => a.id === article.id);
        pendingNextArticleIdRef.current = idx >= 0 ? (list[idx + 1]?.id ?? null) : null;
        setAutoCollapsedArticleId(article.id);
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
    if (selectedArticleId) {
      const list = currentArticleListRef.current;
      const idx = list.findIndex((a) => a.id === selectedArticleId);
      pendingNextArticleIdRef.current = idx >= 0 ? (list[idx + 1]?.id ?? null) : null;
      setAutoCollapsedArticleId(selectedArticleId);
    }
    setSelectedArticleId(null);
  }, [selectedArticleId]);

  const handleRedditPostClick = useCallback((post: RedditPost) => {
    if (selectedRedditPostId === post.id) {
      setSelectedRedditPostId(null);
      return;
    }
    if (!post.isRead) {
      setRedditPosts((prev) =>
        prev.map((p) => (p.id === post.id ? { ...p, isRead: 1, readAt: Date.now() } : p))
      );
    }
    setSelectedRedditPostId(post.id);
  }, [selectedRedditPostId]);

  const handleCollapseRedditPost = useCallback(() => {
    setSelectedRedditPostId(null);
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
    // [PODCASTS-MODULE:BEGIN]
    } else if (filter === 'podcasts') {
      podcastsFeature.markAllVisible();
    // [PODCASTS-MODULE:END]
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

  currentArticleListRef.current = filter === 'saved' ? savedArticles : inboxArticles;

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

  const unreadInboxIdSet = useMemo(() => {
    const ids = new Set<string>();
    for (const a of inboxArticles) {
      if (!a.isRead) ids.add(a.id);
    }
    return ids;
  }, [inboxArticles]);

  const [listLimits, setListLimits] = useState({ saved: 60, inbox: 60, reddit: 60 });
  useEffect(() => {
    setListLimits({ saved: 60, inbox: 60, reddit: 60 });
  }, [inboxUnreadOnly, sourceFilter, evidenzaFilter, subredditFilter, searchQuery, redditSort]);

  const visibleInboxArticles = useMemo(() => {
    let limit = listLimits.inbox;
    if (selectedArticleId) {
      const idx = inboxArticles.findIndex((a) => a.id === selectedArticleId);
      if (idx >= limit) limit = idx + 15;
    }
    return inboxArticles.length > limit ? inboxArticles.slice(0, limit) : inboxArticles;
  }, [inboxArticles, listLimits.inbox, selectedArticleId]);

  const visibleSavedArticles = useMemo(() => {
    let limit = listLimits.saved;
    if (selectedArticleId) {
      const idx = savedArticles.findIndex((a) => a.id === selectedArticleId);
      if (idx >= limit) limit = idx + 15;
    }
    return savedArticles.length > limit ? savedArticles.slice(0, limit) : savedArticles;
  }, [savedArticles, listLimits.saved, selectedArticleId]);

  // [PODCASTS-MODULE:BEGIN]
  const podcastArtworkById = useMemo(() => {
    const map = new Map<string, string>();
    for (const p of podcastsFeature.podcasts) {
      if (p.artworkUrl) map.set(p.id, p.artworkUrl);
    }
    return map;
  }, [podcastsFeature.podcasts]);

  const visibleSavedEpisodes = useMemo(() => {
    const savedEps = podcastsFeature.savedEpisodes;
    let limit = Math.max(30, listLimits.saved);
    if (podcastsFeature.selectedEpisodeId) {
      const idx = savedEps.findIndex((ep) => ep.id === podcastsFeature.selectedEpisodeId);
      if (idx >= limit) limit = idx + 15;
    }
    return savedEps.length > limit ? savedEps.slice(0, limit) : savedEps;
  }, [podcastsFeature.savedEpisodes, podcastsFeature.selectedEpisodeId, listLimits.saved]);
  // [PODCASTS-MODULE:END]

  const pagedRedditPosts = useMemo(() => {
    let limit = listLimits.reddit;
    if (selectedRedditPostId) {
      const idx = visibleRedditPosts.findIndex((p) => p.id === selectedRedditPostId);
      if (idx >= limit) limit = idx + 15;
    }
    return visibleRedditPosts.length > limit ? visibleRedditPosts.slice(0, limit) : visibleRedditPosts;
  }, [visibleRedditPosts, listLimits.reddit, selectedRedditPostId]);

  const unreadCount = useMemo(() => articles.filter((a) => !a.isRead).length, [articles]);
  // [PODCASTS-MODULE:BEGIN]
  const savedCount = useMemo(
    () => articles.filter((a) => Boolean(a.isFavorite)).length + podcastsFeature.savedCount,
    [articles, podcastsFeature.savedCount]
  );
  // [PODCASTS-MODULE:END]
  const redditUnreadCount = useMemo(() => redditPosts.filter((p) => !p.isRead).length, [redditPosts]);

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
        // [PODCASTS-MODULE:BEGIN]
        : filter === 'podcasts'
          ? podcastsScrollRef.current
        // [PODCASTS-MODULE:END]
        : filter === 'reddit'
          ? redditScrollRef.current
          : inboxScrollRef.current;
    if (activeRef) {
      activeRef.scrollTop = 0;
    }
    lastScrollTopRef.current = 0;
    setNavBarVisible(true);
    clearPendingReadTimers();
    eligibleForTopPassRef.current.clear();
  }, [filter, isSettingsOpen, inboxUnreadOnly, clearPendingReadTimers]);

  const scrollInspectRafRef = useRef<Partial<Record<FlussoSection, number>>>({});
  useEffect(() => {
    const rafs = scrollInspectRafRef.current;
    return () => {
      Object.values(rafs).forEach((id) => {
        if (typeof id === 'number') window.cancelAnimationFrame(id);
      });
    };
  }, []);

  // Mark scrolled Inbox items as read immediately while keeping them sticky in Unread view until leaving section
  const handlePanelScroll = (e: React.UIEvent<HTMLDivElement>, section: FlussoSection) => {
    const el = e.currentTarget;
    const scrollTop = el.scrollTop;
    const scrollDelta = scrollTop - lastScrollTopRef.current;

    if (Math.abs(scrollDelta) > 6) {
      if (scrollDelta > 0 && scrollTop > 50) {
        setNavBarVisible(false); // scrolling down -> hide bar
      } else if (scrollDelta < 0 || scrollTop < 20) {
        setNavBarVisible(true); // scrolling up or near top -> show bar
      }
      lastScrollTopRef.current = scrollTop;
    }

    if (scrollDelta > 0 && el.scrollTop + el.clientHeight >= el.scrollHeight - 900) {
      if (section === 'inbox' && inboxArticles.length > listLimits.inbox) {
        setListLimits((prev) => ({ ...prev, inbox: Math.min(inboxArticles.length, prev.inbox + 60) }));
      } else if (section === 'reddit' && visibleRedditPosts.length > listLimits.reddit) {
        setListLimits((prev) => ({ ...prev, reddit: Math.min(visibleRedditPosts.length, prev.reddit + 60) }));
      } else if (
        section === 'saved' &&
        (savedArticles.length > listLimits.saved || /* [PODCASTS-MODULE:BEGIN] */ podcastsFeature.savedEpisodes.length > listLimits.saved /* [PODCASTS-MODULE:END] */)
      ) {
        setListLimits((prev) => ({ ...prev, saved: prev.saved + 60 }));
      }
    }

    if (scrollTop <= 4 && section !== 'inbox') {
      return;
    }
    if (scrollInspectRafRef.current[section] !== undefined) return;

    const scrolledDown = scrollDelta > 0;
    scrollInspectRafRef.current[section] = window.requestAnimationFrame(() => {
      delete scrollInspectRafRef.current[section];
      const now = performance.now();
      const rootRect = el.getBoundingClientRect();

      // Auto-collapse any expanded card once scrolled completely past the top edge
      if (scrolledDown) {
        if ((section === 'inbox' || section === 'saved') && selectedArticleId && now - articleExpandedAtRef.current > 550) {
          const selector = section === 'saved'
            ? `[data-saved-article-id="${selectedArticleId}"]`
            : `[data-inbox-article-id="${selectedArticleId}"]`;
          const openNode = el.querySelector<HTMLElement>(selector);
          if (openNode && openNode.getBoundingClientRect().bottom <= rootRect.top + 8) {
            const itemSelector = section === 'saved'
              ? '[data-saved-article-id], [data-podcast-episode-id]'
              : '[data-inbox-article-id]';
            articleScrollAnchorRef.current = captureVisibleAnchor(el, itemSelector, openNode, rootRect.top, rootRect.bottom);
            setAutoCollapsedArticleId(selectedArticleId);
            skipArticleRestoreScrollRef.current = true;
            setSelectedArticleId(null);
          }
        }

        if (section === 'reddit' && selectedRedditPostId && now - redditExpandedAtRef.current > 550) {
          const openNode = el.querySelector<HTMLElement>(`[data-reddit-post-id="${selectedRedditPostId}"]`);
          if (openNode && openNode.getBoundingClientRect().bottom <= rootRect.top + 8) {
            redditScrollAnchorRef.current = captureVisibleAnchor(el, '[data-reddit-post-id]', openNode, rootRect.top, rootRect.bottom);
            setAutoCollapsedRedditId(selectedRedditPostId);
            skipRedditRestoreScrollRef.current = true;
            setSelectedRedditPostId(null);
          }
        }

        // [PODCASTS-MODULE:BEGIN]
        if ((section === 'podcasts' || section === 'saved') && podcastsFeature.selectedEpisodeId && now - podcastExpandedAtRef.current > 550) {
          const openNode = el.querySelector<HTMLElement>(`[data-podcast-episode-id="${podcastsFeature.selectedEpisodeId}"]`);
          if (openNode && openNode.getBoundingClientRect().bottom <= rootRect.top + 8) {
            const itemSelector = section === 'saved'
              ? '[data-saved-article-id], [data-podcast-episode-id]'
              : '[data-podcast-episode-id]';
            podcastScrollAnchorRef.current = captureVisibleAnchor(el, itemSelector, openNode, rootRect.top, rootRect.bottom);
            setAutoCollapsedPodcastEpId(podcastsFeature.selectedEpisodeId);
            skipPodcastRestoreScrollRef.current = true;
            podcastsFeature.handleCollapseEpisode();
          }
        }
        // [PODCASTS-MODULE:END]
      }

      if (section === 'inbox' && unreadInboxIdSet.size > 0) {
        if (isRefreshingRef.current || Date.now() < postRefreshGuardUntilRef.current) {
          clearPendingReadTimers();
          return;
        }
        const topPaddingPx = parseFloat(window.getComputedStyle(el).paddingTop) || 0;
        const containerHeight = el.clientHeight || rootRect.height;
        const unreadPassedTop: string[] = [];
        const unreadPartiallyVisible: string[] = [];
        el.querySelectorAll<HTMLElement>('[data-inbox-article-id][data-unread="1"]').forEach((node) => {
          const id = node.dataset.inboxArticleId;
          if (!id || !unreadInboxIdSet.has(id)) return;
          // Use layout offsetTop relative to scroll container when available so ScrollFadeCard CSS transforms never skew top-pass detection
          let itemTop: number;
          let itemBottom: number;
          if (node.offsetParent === el && node.offsetHeight > 0) {
            itemTop = node.offsetTop - el.scrollTop;
            itemBottom = itemTop + node.offsetHeight;
          } else {
            const r = node.getBoundingClientRect();
            itemTop = r.top - rootRect.top;
            itemBottom = r.bottom - rootRect.top;
          }
          if (itemTop < 0) {
            if (itemBottom > topPaddingPx) {
              eligibleForTopPassRef.current.add(id);
            }
            if (eligibleForTopPassRef.current.has(id)) {
              unreadPassedTop.push(id);
            }
          } else if (itemBottom > 0 && itemTop < containerHeight) {
            eligibleForTopPassRef.current.add(id);
            unreadPartiallyVisible.push(id);
          }
        });

        if (unreadPassedTop.length > 0) {
          markArticlesReadNow(unreadPassedTop);
        }
        if (isInboxDwellPausedRef.current) {
          clearPendingReadTimers();
        } else {
          syncVisibleReadTimers(unreadPartiallyVisible);
        }
      }
    });
  };

  // Start/sync 2-second dwell timer (and immediate top-pass check) for unread Inbox articles
  // at least partially visible without requiring an initial scroll (and right after a refresh guard settles).
  useEffect(() => {
    if (filter !== 'inbox' || isRefreshing || unreadInboxIdSet.size === 0) {
      if (isInboxDwellPaused) clearPendingReadTimers();
      return;
    }
    if (isInboxDwellPaused) {
      clearPendingReadTimers();
    }
    const checkVisible = () => {
      const el = inboxScrollRef.current;
      if (!el || isRefreshingRef.current || Date.now() < postRefreshGuardUntilRef.current) return;
      const rootRect = el.getBoundingClientRect();
      const topPaddingPx = parseFloat(window.getComputedStyle(el).paddingTop) || 0;
      const containerHeight = el.clientHeight || rootRect.height;
      const unreadPassedTop: string[] = [];
      const unreadPartiallyVisible: string[] = [];
      el.querySelectorAll<HTMLElement>('[data-inbox-article-id][data-unread="1"]').forEach((node) => {
        const id = node.dataset.inboxArticleId;
        if (!id || !unreadInboxIdSet.has(id)) return;
        let itemTop: number;
        let itemBottom: number;
        if (node.offsetParent === el && node.offsetHeight > 0) {
          itemTop = node.offsetTop - el.scrollTop;
          itemBottom = itemTop + node.offsetHeight;
        } else {
          const r = node.getBoundingClientRect();
          itemTop = r.top - rootRect.top;
          itemBottom = r.bottom - rootRect.top;
        }
        if (itemTop < 0) {
          if (itemBottom > topPaddingPx) {
            eligibleForTopPassRef.current.add(id);
          }
          if (eligibleForTopPassRef.current.has(id)) {
            unreadPassedTop.push(id);
          }
        } else if (itemBottom > 0 && itemTop < containerHeight) {
          eligibleForTopPassRef.current.add(id);
          unreadPartiallyVisible.push(id);
        }
      });
      if (unreadPassedTop.length > 0) {
        markArticlesReadNow(unreadPassedTop);
      }
      if (!isInboxDwellPausedRef.current) {
        syncVisibleReadTimers(unreadPartiallyVisible);
      }
    };
    const guardRemaining = Math.max(0, postRefreshGuardUntilRef.current - Date.now());
    const timer = window.setTimeout(checkVisible, guardRemaining + 60);
    return () => window.clearTimeout(timer);
  }, [
    filter,
    isInboxDwellPaused,
    isRefreshing,
    unreadInboxIdSet,
    clearPendingReadTimers,
    markArticlesReadNow,
    syncVisibleReadTimers,
  ]);

  // Preload offscreen article, podcast & Reddit post images in background so scrolling feels instant
  useEffect(() => {
    const activeUrls =
      filter === 'saved'
        ? savedArticles.slice(0, 16).map((a) => a.imageUrl)
        // [PODCASTS-MODULE:BEGIN]
        : filter === 'podcasts'
          ? podcastsFeature.visibleEpisodes.slice(0, 16).map((ep) => ep.artworkUrl)
        // [PODCASTS-MODULE:END]
        : filter === 'reddit'
          ? visibleRedditPosts.slice(0, 16).map((p) => p.imageUrl)
          : inboxArticles.slice(0, 16).map((a) => a.imageUrl);
    if (activeUrls.length > 0) {
      preloadImages(activeUrls, true);
    }

    const secondaryUrls: Array<string | undefined> = [];
    if (filter !== 'inbox') secondaryUrls.push(...inboxArticles.slice(0, 6).map((a) => a.imageUrl));
    if (filter !== 'saved') secondaryUrls.push(...savedArticles.slice(0, 6).map((a) => a.imageUrl));
    // [PODCASTS-MODULE:BEGIN]
    if (filter !== 'podcasts') secondaryUrls.push(...podcastsFeature.visibleEpisodes.slice(0, 6).map((ep) => ep.artworkUrl));
    // [PODCASTS-MODULE:END]
    if (filter !== 'reddit') secondaryUrls.push(...visibleRedditPosts.slice(0, 6).map((p) => p.imageUrl));
    if (secondaryUrls.length > 0) {
      preloadImages(secondaryUrls, false);
    }
  }, [filter, inboxArticles, savedArticles, visibleRedditPosts, podcastsFeature.visibleEpisodes]);

  const activeProgress =
    /* [PODCASTS-MODULE:BEGIN] */ filter === 'podcasts' ? podcastsFeature.refreshProgress : /* [PODCASTS-MODULE:END] */ progress;
  const headerVisible = navBarVisible || isSearchOpen || Boolean(activeProgress);

  const blobColors = useMemo(() => {
    switch (filter) {
      case 'saved':
        return [
          'radial-gradient(circle at center, rgba(245, 158, 11, 0.36) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(234, 179, 8, 0.30) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(251, 146, 60, 0.28) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(251, 191, 36, 0.24) 0%, transparent 70%)',
        ];
      // [PODCASTS-MODULE:BEGIN]
      case 'podcasts':
        return [
          'radial-gradient(circle at center, rgba(16, 185, 129, 0.36) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(34, 197, 94, 0.30) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(20, 184, 166, 0.30) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(52, 211, 153, 0.24) 0%, transparent 70%)',
        ];
      // [PODCASTS-MODULE:END]
      case 'reddit':
        return [
          'radial-gradient(circle at center, rgba(168, 85, 247, 0.36) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(217, 70, 239, 0.30) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(139, 92, 246, 0.30) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(249, 115, 22, 0.24) 0%, transparent 70%)',
        ];
      case 'inbox':
      default:
        return [
          'radial-gradient(circle at center, rgba(59, 130, 246, 0.36) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(99, 102, 241, 0.30) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(14, 165, 233, 0.30) 0%, transparent 70%)',
          'radial-gradient(circle at center, rgba(96, 165, 250, 0.26) 0%, transparent 70%)',
        ];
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
      // [PODCASTS-MODULE:BEGIN]
      case 'podcasts':
        return {
          canvas: 'bg-[#061810]',
          bar: 'bg-[#081f15]/92 border-emerald-400/25',
          drawer: 'bg-[#071a12]/95 border-emerald-400/20',
        };
      // [PODCASTS-MODULE:END]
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
      selectedImageUrl ||
      webViewUrl ||
      isMarkAllReadOpen ||
      isSettingsOpen ||
      isAddFeedOpen ||
      isAddSubredditOpen ||
      // [PODCASTS-MODULE:BEGIN]
      podcastsFeature.isAddOpen
      // [PODCASTS-MODULE:END]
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

  const hasModalBlur =
    isSettingsOpen ||
    isMarkAllReadOpen ||
    isAddFeedOpen ||
    isAddSubredditOpen ||
    // [PODCASTS-MODULE:BEGIN]
    podcastsFeature.isAddOpen;
    // [PODCASTS-MODULE:END]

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
          ref={appViewportRef}
          className={`flex-1 flex flex-col min-h-0 overflow-hidden relative transform-gpu transition-[filter] duration-200 ${
            hasModalBlur ? 'blur-md' : ''
          }`}
        >
        {/* Background Ambient Blobs */}
        <div className="absolute inset-0 z-0 pointer-events-none overflow-hidden">
          <div
            className="absolute -top-[18%] -left-[18%] w-[95%] h-[78%] transition-opacity duration-700"
            style={{ background: blob1 }}
          />
          <div
            className="absolute top-[10%] -right-[22%] w-[85%] h-[72%] transition-opacity duration-700"
            style={{ background: blob2 }}
          />
          <div
            className="absolute -bottom-[20%] left-0 w-[85%] h-[72%] transition-opacity duration-700"
            style={{ background: blob3 }}
          />
          <div
            className="absolute bottom-0 right-[6%] w-[88%] h-[70%] transition-opacity duration-700"
            style={{ background: blob4 }}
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
                      // [PODCASTS-MODULE:BEGIN]
                      : filter === 'podcasts'
                        ? 'rgba(16, 185, 129, 0.14)'
                      // [PODCASTS-MODULE:END]
                      : filter === 'saved'
                        ? 'rgba(234, 179, 8, 0.12)'
                        : 'rgba(37, 99, 235, 0.12)',
                }}
              >
                <Rss
                  className={`w-6 h-6 transition-colors ${
                    filter === 'reddit'
                      ? 'text-purple-400'
                      // [PODCASTS-MODULE:BEGIN]
                      : filter === 'podcasts'
                        ? 'text-emerald-400'
                      // [PODCASTS-MODULE:END]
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

                {/* [PODCASTS-MODULE:BEGIN] */}
                {filter === 'podcasts' && (
                  <motion.button
                    key="podcasts-pill"
                    type="button"
                    whileTap={{ scale: 0.95 }}
                    onClick={scrollToTop}
                    initial={{ opacity: 0, scale: 0.9, y: -2 }}
                    animate={{ opacity: 1, scale: 1, y: 0 }}
                    exit={{ opacity: 0, scale: 0.9, y: 2 }}
                    transition={{ duration: 0.15 }}
                    title="Torna all'inizio"
                    className="text-[10px] font-bold uppercase tracking-widest text-emerald-400 bg-emerald-500/10 px-2.5 py-1 rounded-full border border-emerald-500/25 flex items-center gap-1.5 shadow-sm cursor-pointer"
                  >
                    <span className="w-1.5 h-1.5 rounded-full bg-emerald-500 animate-pulse" />
                    New
                  </motion.button>
                )}
                {/* [PODCASTS-MODULE:END] */}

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
                ref={setSearchDrawerEl}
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
                      placeholder={
                        filter === 'reddit'
                          ? 'Search Reddit posts...'
                          // [PODCASTS-MODULE:BEGIN]
                          : filter === 'podcasts'
                            ? 'Cerca episodi podcast...'
                          // [PODCASTS-MODULE:END]
                          : 'Search articles...'
                      }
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
                    {/* [PODCASTS-MODULE:BEGIN] */}
                    {filter === 'podcasts' ? (
                      <div className="relative">
                        <select
                          value={podcastsFeature.podcastFilter}
                          onChange={(e) => podcastsFeature.setPodcastFilter(e.target.value)}
                          className="appearance-none text-xs bg-white/10 text-gray-300 rounded-full pl-3 pr-8 py-1.5 outline-none"
                        >
                          <option value="all">Tutti i podcast</option>
                          {podcastsFeature.podcasts.map((pod) => (
                            <option key={pod.id} value={pod.id}>
                              {pod.title}
                            </option>
                          ))}
                        </select>
                        <ChevronDown className="w-3.5 h-3.5 absolute right-2.5 top-1/2 -translate-y-1/2 text-gray-500 pointer-events-none" />
                      </div>
                    ) : /* [PODCASTS-MODULE:END] */ filter !== 'reddit' ? (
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
            {activeProgress && (
              <motion.div
                key="refresh-progress"
                initial={{ height: 0, opacity: 0 }}
                animate={{ height: 'auto', opacity: 1 }}
                exit={{ height: 0, opacity: 0 }}
                className={`overflow-hidden mt-2 backdrop-blur-xl px-4 py-2 text-xs text-gray-300 flex items-center justify-between border-t transition-colors duration-500 ${sectionChrome.drawer}`}
              >
                <span className="font-medium tracking-wide">{activeProgress.status}</span>
                <div className="flex items-center gap-3">
                  <span className="opacity-70">
                    {(activeProgress.bytesDownloaded / (1024 * 1024)).toFixed(2)} MB
                  </span>
                  <span
                    className={`font-semibold ${
                      /* [PODCASTS-MODULE:BEGIN] */ filter === 'podcasts'
                        ? 'text-emerald-400'
                        : /* [PODCASTS-MODULE:END] */ 'text-blue-400'
                    }`}
                  >
                    {activeProgress.current} / {activeProgress.total}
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
                style={{ paddingTop: 'calc(62px + var(--search-drawer-offset, 0px))' }}
                className={`w-full h-full overflow-y-auto overscroll-y-contain px-1.5 relative z-10 ${
                  /* [PODCASTS-MODULE:BEGIN] */
                  podcastsFeature.player.activeEpisode && !selectedImageUrl && !webViewUrl && !isSettingsOpen
                    ? 'pb-48'
                    : /* [PODCASTS-MODULE:END] */ 'pb-28'
                }`}
              >
                {savedArticles.length === 0 && /* [PODCASTS-MODULE:BEGIN] */ podcastsFeature.savedEpisodes.length === 0 /* [PODCASTS-MODULE:END] */ ? (
                  <div className="h-full flex flex-col items-center justify-center px-6 text-center">
                    <Star className="w-16 h-16 mb-4 text-yellow-500/45 drop-shadow-[0_0_20px_rgba(234,179,8,0.2)]" />
                    <p className="text-lg font-medium text-white mb-1.5">No favorites yet</p>
                    <p className="text-sm text-gray-500 leading-relaxed">
                      Tieni premuto su un articolo o episodio per salvarlo nei preferiti.
                    </p>
                  </div>
                ) : (
                  <div className="space-y-1.5">
                    {visibleSavedArticles.map((art) => (
                      <RssArticleCard
                        key={`saved-${art.id}`}
                        article={art}
                        feed={feedsMap.get(art.feedId)}
                        feedName={feedsMap.get(art.feedId)?.title || 'Feed'}
                        isSavedSection={true}
                        isExpanded={selectedArticleId === art.id && filter === 'saved'}
                        instantCollapse={Boolean(selectedArticleId && selectedArticleId !== art.id) || autoCollapsedArticleId === art.id}
                        scrollRootRef={savedScrollRef}
                        onClick={handleArticleClick}
                        onCollapse={handleCollapseArticle}
                        onToggleFavorite={handleToggleFavorite}
                        onImageClick={setSelectedImageUrl}
                        onOpenWebUrl={setWebViewUrl}
                      />
                    ))}
                    {/* [PODCASTS-MODULE:BEGIN] */}
                    {visibleSavedEpisodes.map((ep) => (
                      <PodcastEpisodeCard
                        key={`saved-pod-${ep.id}`}
                        episode={ep}
                        podcastArtworkUrl={podcastArtworkById.get(ep.podcastId)}
                        isSavedSection={true}
                        isExpanded={podcastsFeature.selectedEpisodeId === ep.id && filter === 'saved'}
                        instantCollapse={Boolean(podcastsFeature.selectedEpisodeId && podcastsFeature.selectedEpisodeId !== ep.id) || autoCollapsedPodcastEpId === ep.id}
                        scrollRootRef={savedScrollRef}
                        onClick={podcastsFeature.handleEpisodeClick}
                        onCollapse={podcastsFeature.handleCollapseEpisode}
                        onToggleFavorite={podcastsFeature.toggleFavorite}
                        onImageClick={setSelectedImageUrl}
                        onOpenWebUrl={setWebViewUrl}
                        onOpenPodcast={handleOpenPodcastInfo}
                        player={podcastsFeature.player}
                      />
                    ))}
                    {/* [PODCASTS-MODULE:END] */}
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
                style={{ paddingTop: 'calc(62px + var(--search-drawer-offset, 0px))' }}
                className={`w-full h-full overflow-y-auto overscroll-y-contain touch-pan-y px-1.5 relative z-10 ${
                  /* [PODCASTS-MODULE:BEGIN] */
                  podcastsFeature.player.activeEpisode && !selectedImageUrl && !webViewUrl && !isSettingsOpen
                    ? 'pb-48'
                    : /* [PODCASTS-MODULE:END] */ 'pb-28'
                }`}
              >
                {inboxArticles.length === 0 ? (
                  <div className="min-h-full flex flex-col items-center justify-center px-6 text-center">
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
                    {visibleInboxArticles.map((art) => (
                      <RssArticleCard
                        key={art.id}
                        article={art}
                        feed={feedsMap.get(art.feedId)}
                        feedName={feedsMap.get(art.feedId)?.title || 'Feed'}
                        isSavedSection={false}
                        isExpanded={selectedArticleId === art.id && filter === 'inbox'}
                        instantCollapse={Boolean(selectedArticleId && selectedArticleId !== art.id) || autoCollapsedArticleId === art.id}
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

            {/* [PODCASTS-MODULE:BEGIN] */}
            {/* Panel 2: Podcasts */}
            <PodcastsSection
              isActive={filter === 'podcasts'}
              isDragging={isDragging}
              podcasts={podcastsFeature.podcasts}
              episodes={podcastsFeature.visibleEpisodes}
              isRefreshing={podcastsFeature.isRefreshing}
              selectedEpisodeId={podcastsFeature.selectedEpisodeId}
              autoCollapsedEpisodeId={autoCollapsedPodcastEpId}
              scrollRef={podcastsScrollRef}
              onScroll={(e) => handlePanelScroll(e, 'podcasts')}
              onEpisodeClick={podcastsFeature.handleEpisodeClick}
              onCollapseEpisode={podcastsFeature.handleCollapseEpisode}
              onToggleFavorite={podcastsFeature.toggleFavorite}
              onImageClick={setSelectedImageUrl}
              onOpenWebUrl={setWebViewUrl}
              onOpenPodcast={handleOpenPodcastInfo}
              onRefresh={podcastsFeature.refreshPodcasts}
              onOpenAddDialog={() => podcastsFeature.setIsAddOpen(true)}
              player={podcastsFeature.player}
              hasMiniPlayer={Boolean(podcastsFeature.player.activeEpisode) && !selectedImageUrl && !webViewUrl && !isSettingsOpen}
            />
            {/* [PODCASTS-MODULE:END] */}

            {/* Panel 3: Reddit */}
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
                style={{ paddingTop: 'calc(62px + var(--search-drawer-offset, 0px))' }}
                className={`w-full h-full overflow-y-auto overscroll-y-contain touch-pan-y px-1.5 relative z-10 ${
                  /* [PODCASTS-MODULE:BEGIN] */
                  podcastsFeature.player.activeEpisode && !selectedImageUrl && !webViewUrl && !isSettingsOpen
                    ? 'pb-48'
                    : /* [PODCASTS-MODULE:END] */ 'pb-28'
                }`}
              >
                {visibleRedditPosts.length === 0 ? (
                  <div className="min-h-full flex flex-col items-center justify-center px-6 text-center">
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
                    {pagedRedditPosts.map((post) => (
                      <RedditPostCard
                        key={post.id}
                        post={post}
                        isExpanded={selectedRedditPostId === post.id && filter === 'reddit'}
                        instantCollapse={Boolean(selectedRedditPostId && selectedRedditPostId !== post.id) || autoCollapsedRedditId === post.id}
                        scrollRootRef={redditScrollRef}
                        onClick={handleRedditPostClick}
                        onCollapse={handleCollapseRedditPost}
                        onImageClick={(url) => setSelectedImageUrl(url)}
                        onOpenWebUrl={setWebViewUrl}
                        onUpdateStats={handleUpdateRedditStats}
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

        {/* [PODCASTS-MODULE:BEGIN] */}
        <PodcastMiniPlayer
          player={podcastsFeature.player}
          navBarVisible={navBarVisible && !selectedImageUrl && !webViewUrl}
          hidden={
            Boolean(selectedImageUrl) ||
            Boolean(webViewUrl) ||
            Boolean(isSettingsOpen)
          }
          onOpenEpisode={(ep) => {
            const targetSection: FlussoSection = ep.isRead && ep.isFavorite ? 'saved' : 'podcasts';
            setFilter(targetSection);
            if (targetSection === 'podcasts' && podcastsFeature.podcastFilter !== 'all' && podcastsFeature.podcastFilter !== ep.podcastId) {
              podcastsFeature.setPodcastFilter('all');
            }
            if (podcastsFeature.selectedEpisodeId !== ep.id) {
              podcastsFeature.handleEpisodeClick(ep);
            }
            window.setTimeout(() => {
              const root = targetSection === 'saved' ? savedScrollRef.current : podcastsScrollRef.current;
              const node = root?.querySelector<HTMLElement>(`[data-podcast-episode-id="${ep.id}"]`);
              if (node && root) {
                const rootTop = root.getBoundingClientRect().top;
                const elTop = node.getBoundingClientRect().top;
                const maxScroll = Math.max(0, root.scrollHeight - root.clientHeight);
                const targetTop = Math.min(maxScroll, Math.max(0, root.scrollTop + (elTop - rootTop) - 66));
                lastScrollTopRef.current = targetTop;
                root.scrollTo({ top: targetTop, behavior: 'smooth' });
              }
            }, 120);
          }}
        />
        {/* [PODCASTS-MODULE:END] */}

        {/* Floating Action Stack */}
        <div
          className={`absolute right-6 flex flex-col gap-4 z-30 items-center transition-[transform,opacity,bottom] duration-300 ease-[cubic-bezier(0.22,1,0.36,1)] transform-gpu will-change-[transform,opacity] ${
            /* [PODCASTS-MODULE:BEGIN] */
            Boolean(podcastsFeature.player.activeEpisode) && !selectedImageUrl && !webViewUrl && !isSettingsOpen
              ? 'bottom-[172px]'
              : /* [PODCASTS-MODULE:END] */ 'bottom-24'
          } ${
            navBarVisible && !selectedImageUrl && !webViewUrl
              ? 'translate-x-0 opacity-100'
              : 'translate-x-24 opacity-0 pointer-events-none'
          }`}
        >
          <motion.button
            whileTap={{ scale: 0.9 }}
            onClick={() => setIsSearchOpen((prev) => !prev)}
            className={`relative w-10 h-10 rounded-full shadow-lg flex items-center justify-center transition-colors cursor-pointer ${
              isSearchOpen
                ? 'bg-indigo-600 text-white'
                : searchQuery.trim().length > 0
                  ? 'bg-gray-800 text-indigo-300 ring-1 ring-indigo-400 hover:bg-gray-700'
                  : 'bg-gray-800 text-indigo-400 hover:bg-gray-700'
            }`}
            aria-label={isSearchOpen ? 'Close search' : 'Open search'}
          >
            <Search className="w-5 h-5" />
            {!isSearchOpen && searchQuery.trim().length > 0 && (
              <span className="absolute -top-0.5 -right-0.5 w-2.5 h-2.5 rounded-full bg-indigo-400 ring-2 ring-gray-800" />
            )}
          </motion.button>

          {(filter === 'inbox' || filter === 'reddit' || /* [PODCASTS-MODULE:BEGIN] */ filter === 'podcasts' /* [PODCASTS-MODULE:END] */) && (
            <motion.button
              whileTap={{ scale: 0.9 }}
              onClick={() =>
                filter === 'reddit'
                  ? handleRefreshReddit()
                  // [PODCASTS-MODULE:BEGIN]
                  : filter === 'podcasts'
                    ? podcastsFeature.refreshPodcasts()
                  // [PODCASTS-MODULE:END]
                    : handleRefreshFeeds()
              }
              className={`w-10 h-10 rounded-full shadow-lg flex items-center justify-center transition-all border cursor-pointer ${
                (filter === 'reddit'
                  ? isRedditRefreshing
                  // [PODCASTS-MODULE:BEGIN]
                  : filter === 'podcasts'
                    ? podcastsFeature.isRefreshing
                  // [PODCASTS-MODULE:END]
                    : isRefreshing)
                  ? 'bg-red-950/90 text-red-400 border-red-500/60'
                  : 'bg-gray-800 text-indigo-400 hover:bg-gray-700 border-transparent'
              }`}
              aria-label="Aggiorna"
            >
              {(filter === 'reddit'
                ? isRedditRefreshing
                // [PODCASTS-MODULE:BEGIN]
                : filter === 'podcasts'
                  ? podcastsFeature.isRefreshing
                // [PODCASTS-MODULE:END]
                  : isRefreshing) ? (
                <div className="relative flex items-center justify-center w-full h-full">
                  <RefreshCw className="w-5 h-5 animate-spin text-red-400/30 absolute" />
                  <X className="w-4 h-4 text-red-400 relative z-10" />
                </div>
              ) : (
                <RefreshCw className="w-5 h-5" />
              )}
            </motion.button>
          )}

          {(filter === 'inbox' ||
            /* [PODCASTS-MODULE:BEGIN] */ filter === 'podcasts' || /* [PODCASTS-MODULE:END] */
            filter === 'reddit') && (
            <motion.button
              whileTap={{ scale: 0.9 }}
              onClick={() => setIsMarkAllReadOpen(true)}
              className={`w-14 h-14 text-white rounded-full shadow-lg flex items-center justify-center transition-colors cursor-pointer ${
                filter === 'reddit'
                  ? 'bg-purple-600 hover:bg-purple-700 shadow-purple-500/20'
                  // [PODCASTS-MODULE:BEGIN]
                  : filter === 'podcasts'
                    ? 'bg-emerald-600 hover:bg-emerald-700 shadow-emerald-500/20'
                  // [PODCASTS-MODULE:END]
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
            navBarVisible && !selectedImageUrl && !webViewUrl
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

          {/* [PODCASTS-MODULE:BEGIN] */}
          <motion.button
            whileTap={{ scale: 0.9 }}
            onClick={() => handleBottomBarTap('podcasts')}
            className={`relative p-2.5 rounded-full outline-none transition-colors cursor-pointer ${
              !isSettingsOpen && filter === 'podcasts'
                ? 'text-emerald-400'
                : 'text-gray-500 hover:text-gray-300'
            }`}
            aria-label="Podcasts"
          >
            {!isSettingsOpen && filter === 'podcasts' && (
              <motion.div
                layoutId="activeNavPill"
                className="absolute inset-0 rounded-full bg-emerald-500/15 border border-emerald-500/30 shadow-[0_0_12px_rgba(16,185,129,0.25)]"
                transition={{ type: 'spring', stiffness: 400, damping: 32 }}
              />
            )}
            <Headphones
              className={`w-6 h-6 relative z-10 transition-transform ${
                !isSettingsOpen && filter === 'podcasts'
                  ? 'scale-105 drop-shadow-[0_0_8px_rgba(16,185,129,0.5)]'
                  : ''
              }`}
            />
            {podcastsFeature.unreadCount > 0 && (
              <span className="absolute -top-1 -right-1 bg-emerald-500 text-white text-[10px] font-bold px-1.5 py-0.5 rounded-full border-2 border-black z-20">
                {podcastsFeature.unreadCount > 99 ? '99+' : podcastsFeature.unreadCount}
              </span>
            )}
          </motion.button>
          {/* [PODCASTS-MODULE:END] */}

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
                <h3 className="text-lg font-bold mb-2 text-gray-100">
                  {/* [PODCASTS-MODULE:BEGIN] */}
                  {filter === 'podcasts'
                    ? 'Segna tutti come Read?'
                    : /* [PODCASTS-MODULE:END] */ 'Mark all as read?'}
                </h3>
                <p className="text-sm text-gray-400 mb-6">
                  {/* [PODCASTS-MODULE:BEGIN] */}
                  {filter === 'podcasts'
                    ? 'Tutti gli episodi podcast nella vista New saranno segnati come letti (i preferiti restano in Saved).'
                    : /* [PODCASTS-MODULE:END] */ 'This will mark all articles in the current view as read.'}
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
                        // [PODCASTS-MODULE:BEGIN]
                        : filter === 'podcasts'
                          ? 'bg-emerald-600 hover:bg-emerald-700'
                        // [PODCASTS-MODULE:END]
                          : 'bg-blue-600 hover:bg-blue-700'
                    }`}
                  >
                    {/* [PODCASTS-MODULE:BEGIN] */}
                    {filter === 'podcasts'
                      ? 'Segna Read'
                      : /* [PODCASTS-MODULE:END] */ 'Mark All'}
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
          feeds={feeds}
          articles={articles}
          subreddits={subreddits}
          onAddFeedClick={() => setIsAddFeedOpen(true)}
          onAddSubredditClick={() => setIsAddSubredditOpen(true)}
          onUpdateFeed={handleUpdateFeed}
          onRemoveFeed={handleRemoveFeed}
          onRemoveSubreddit={handleRemoveSubreddit}
          onImportOpmlFeeds={handleImportOpmlFeeds}
          errorLogs={errorLogs}
          onClearErrorLogs={() => setErrorLogs([])}
          // [PODCASTS-MODULE:BEGIN]
          extraAddActionSlot={
            <button
              onClick={() => podcastsFeature.setIsAddOpen(true)}
              className="py-3 px-2.5 rounded-2xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-semibold flex items-center justify-center gap-1 cursor-pointer shadow-lg shadow-emerald-500/20"
            >
              <Plus className="w-3.5 h-3.5 shrink-0" /> Podcast
            </button>
          }
          extraImportOptionSlot={
            <PodcastsImportOptionTile onImportOpml={podcastsFeature.importPodcastsOpml} />
          }
          extraExportOptionSlot={
            <PodcastsExportOptionTile podcasts={podcastsFeature.podcasts} />
          }
          extraSubscriptionsSlot={
            <PodcastsSettingsAccordion
              podcasts={podcastsFeature.podcasts}
              episodes={podcastsFeature.episodes}
              onRemovePodcast={podcastsFeature.removePodcast}
              onAddPodcast={podcastsFeature.addPodcast}
              onOpenWebUrl={setWebViewUrl}
              onSelectEpisode={(ep) => {
                setIsSettingsOpen(false);
                setFilter('podcasts');
                podcastsFeature.openAndExpandEpisode(ep);
              }}
            />
          }
          // [PODCASTS-MODULE:END]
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

        {/* [PODCASTS-MODULE:BEGIN] */}
        <PodcastSearchDialog
          isOpen={podcastsFeature.isAddOpen}
          isAdding={podcastsFeature.isAdding}
          addError={podcastsFeature.addError}
          subscribedPodcasts={podcastsFeature.podcasts}
          onClose={() => {
            podcastsFeature.setIsAddOpen(false);
            podcastsFeature.clearAddError();
          }}
          onAddPodcast={podcastsFeature.addPodcast}
          onOpenWebUrl={setWebViewUrl}
        />
        <PodcastDetailModalHost
          podcastId={openPodcastInfoId}
          podcasts={podcastsFeature.podcasts}
          episodes={podcastsFeature.episodes}
          onClose={() => setOpenPodcastInfoId(null)}
          onRemovePodcast={podcastsFeature.removePodcast}
          onAddPodcast={podcastsFeature.addPodcast}
          onOpenWebUrl={setWebViewUrl}
          onSelectEpisode={(ep) => {
            setFilter('podcasts');
            podcastsFeature.openAndExpandEpisode(ep);
          }}
        />
        {/* [PODCASTS-MODULE:END] */}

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
