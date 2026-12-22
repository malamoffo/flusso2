// [PODCASTS-MODULE:BEGIN]
export type FlussoSection = 'saved' | 'inbox' | 'podcasts' | 'reddit';
// [PODCASTS-MODULE:END]
export type RedditSort = 'hot' | 'new';
export type EvidenzaLevel = 'alta' | 'media' | 'bassa';
export type SwipeAction = 'toggleFavorite' | 'remove' | 'none';

export interface Feed {
  id: string;
  title: string;
  description?: string;
  link: string;
  feedUrl: string;
  imageUrl?: string;
  lastFetched?: number;
  lastArticleDate?: number;
  lastRefreshStatus?: 'success' | 'error';
  error?: string;
  etag?: string;
  lastModified?: string;
}

export interface Article {
  id: string;
  feedId: string;
  title: string;
  link: string;
  pubDate: number;
  contentSnippet?: string;
  content?: string;
  imageUrl?: string;
  isRead: number;
  readAt?: number;
  isFavorite: number;
  evidenza: EvidenzaLevel;
}

export interface Subreddit {
  id: string;
  name: string;
  iconUrl?: string;
  addedAt: number;
  lastFetched?: number;
}

export interface RedditPost {
  id: string;
  originalId?: string;
  subredditId: string;
  subredditName: string;
  title: string;
  author: string;
  url: string;
  permalink: string;
  score: number;
  numComments: number;
  createdUtc: number;
  selftextHtml?: string;
  imageUrl?: string;
  isRead: number;
  readAt?: number;
  isFavorite: number;
}

export interface RedditComment {
  id: string;
  author: string;
  bodyHtml: string;
  score: number;
  createdUtc: number;
  depth: number;
  replies?: RedditComment[];
  mediaUrls?: string[];
  parentId?: string;
}

export interface RefreshProgress {
  current: number;
  total: number;
  status: string;
  bytesDownloaded: number;
}

export interface AppSettings {
  swipeLeftAction: SwipeAction;
  swipeRightAction: SwipeAction;
  fontSize: 'medium' | 'large';
  refreshInterval: number;
  themeColor: string;
  autoCheckUpdates: boolean;
  theme: 'dark' | 'light';
  pureBlack: boolean;
  redditRetentionDays: number;
  articleRetentionDays: number;
}

export interface ConsoleLogEntry {
  timestamp: number;
  type: 'log' | 'info' | 'warn' | 'error';
  tag: string;
  message: string;
}
