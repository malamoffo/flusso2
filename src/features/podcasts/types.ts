export type PodcastSource = 'apple' | 'spreaker';

export interface PodcastSearchResult {
  id: string;
  title: string;
  author: string;
  feedUrl: string;
  artworkUrl?: string;
  description?: string;
  episodeCount?: number;
  genres?: string[];
  lastReleaseDate?: number;
  sources: PodcastSource[];
}

export interface Podcast {
  id: string;
  title: string;
  author: string;
  feedUrl: string;
  websiteUrl?: string;
  artworkUrl?: string;
  description?: string;
  source?: PodcastSource | 'rss';
  lastFetched?: number;
  lastRefreshStatus?: 'success' | 'error';
  error?: string;
  etag?: string;
  lastModified?: string;
  lastEpisodePubDate?: number;
}

export interface PodcastChapter {
  startTime: number;
  title: string;
  url?: string;
  img?: string;
}

export interface PodcastEpisode {
  id: string;
  podcastId: string;
  podcastTitle: string;
  title: string;
  description: string;
  showNotesHtml?: string;
  pubDate: number;
  audioUrl?: string;
  durationSec?: number;
  artworkUrl?: string;
  episodeUrl?: string;
  episodeNumber?: number;
  seasonNumber?: number;
  chaptersUrl?: string;
  chapters?: PodcastChapter[];
  playbackPositionSec?: number;
  isRead: number;
  readAt?: number;
  isFavorite: number;
}

export interface PodcastPlaybackClockSnapshot {
  currentTime: number;
  duration: number;
}

export interface PodcastPlayerController {
  activeEpisode: PodcastEpisode | null;
  isPlaying: boolean;
  isBuffering: boolean;
  currentTime: number;
  duration: number;
  playbackRate: number;
  error: string | null;
  loadingChaptersId: string | null;
  subscribeTime?: (listener: () => void) => () => void;
  getTimeSnapshot?: () => PodcastPlaybackClockSnapshot;
  getChaptersForEpisode: (episode: PodcastEpisode) => PodcastChapter[];
  ensureChaptersLoaded: (episode: PodcastEpisode) => void;
  togglePlayEpisode: (episode: PodcastEpisode) => void;
  togglePlayPause: () => void;
  seekTo: (seconds: number, episode?: PodcastEpisode) => void;
  skipBy: (deltaSeconds: number, episode?: PodcastEpisode) => void;
  jumpToChapter: (episode: PodcastEpisode, startTime: number) => void;
  cyclePlaybackRate: () => void;
  stopAndClose: () => void;
}
