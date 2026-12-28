import DOMPurify from 'dompurify';
import { getSafeUrl, proxyFetch } from '../../services/rssEngine';
import { Podcast, PodcastChapter, PodcastEpisode, PodcastSearchResult } from './types';

/**
 * Web companion podcast engine mirroring Android's `PodcastParser`, `PodcastSearchService`,
 * and the latest-10 cache portion of `PodcastRepository`.
 *
 * Storage contract (`localStorage`):
 * - `STORAGE_PODCASTS_KEY`: subscribed podcasts (with Apple/Spreaker directory metadata upgrades).
 * - `STORAGE_PODCAST_EPISODES_KEY`: active unread episodes + saved favorites.
 * - `STORAGE_PODCAST_DISMISSED_KEY`: capped ring of read/dismissed episode IDs to prevent re-adding.
 * - `STORAGE_PODCAST_RECENT_CACHE_KEY`: map of `podcastId -> latest 10 PodcastEpisode[]` kept
 *   separate from the unread queue so Subscriptions modals open instantly offline. Network errors
 *   must preserve existing cached entries instead of clearing them.
 */
export const STORAGE_PODCASTS_KEY = 'flusso2_podcasts_v1';
export const STORAGE_PODCAST_EPISODES_KEY = 'flusso2_podcast_episodes_v1';
export const STORAGE_PODCAST_DISMISSED_KEY = 'flusso2_podcast_dismissed_v1';
export const STORAGE_PODCAST_RECENT_CACHE_KEY = 'flusso2_podcast_recent_cache_v1';

const MAX_EPISODES_PER_PODCAST = 60;
const MAX_CACHED_RECENT_PER_PODCAST = 10;

type RecentCacheMap = Record<string, PodcastEpisode[]>;

export function loadPodcastRecentCache(): RecentCacheMap {
  try {
    const raw = localStorage.getItem(STORAGE_PODCAST_RECENT_CACHE_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? (parsed as RecentCacheMap) : {};
  } catch {
    return {};
  }
}

function savePodcastRecentCache(map: RecentCacheMap): void {
  try {
    localStorage.setItem(STORAGE_PODCAST_RECENT_CACHE_KEY, JSON.stringify(map));
  } catch {
    // ignore quota errors
  }
}

export function getCachedRecentEpisodesForPodcast(podcastId: string): PodcastEpisode[] {
  if (!podcastId) return [];
  const map = loadPodcastRecentCache();
  const list = map[podcastId];
  if (!Array.isArray(list)) return [];
  return list
    .slice()
    .sort((a, b) => b.pubDate - a.pubDate)
    .slice(0, MAX_CACHED_RECENT_PER_PODCAST);
}

export function setCachedRecentEpisodesForPodcast(podcastId: string, episodes: PodcastEpisode[]): void {
  if (!podcastId || !Array.isArray(episodes) || episodes.length === 0) return;
  const top = episodes
    .slice()
    .sort((a, b) => b.pubDate - a.pubDate)
    .slice(0, MAX_CACHED_RECENT_PER_PODCAST);
  const map = loadPodcastRecentCache();
  map[podcastId] = top;
  savePodcastRecentCache(map);
}

export function removePodcastRecentCache(podcastId: string): void {
  if (!podcastId) return;
  const map = loadPodcastRecentCache();
  if (podcastId in map) {
    delete map[podcastId];
    savePodcastRecentCache(map);
  }
}

export const STORAGE_PODCAST_SYNC_META_KEY = 'flusso2_podcast_sync_meta_v1';
export const PODCAST_COOLDOWN_MS = 15 * 60 * 1000;
export const PODCAST_DIR_MISS_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const PODCAST_BACKOFF_STEPS_MS = [
  15 * 60 * 1000,
  60 * 60 * 1000,
  4 * 60 * 60 * 1000,
  12 * 60 * 60 * 1000,
  24 * 60 * 60 * 1000,
];

interface PodcastSyncMetaEntry {
  lastSuccessAt: number;
  lastDirMissAt: number;
  consecutiveFailures: number;
  nextRetryAt: number;
}

type PodcastSyncMetaMap = Record<string, PodcastSyncMetaEntry>;

function loadPodcastSyncMeta(): PodcastSyncMetaMap {
  try {
    const raw = localStorage.getItem(STORAGE_PODCAST_SYNC_META_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed)
      ? (parsed as PodcastSyncMetaMap)
      : {};
  } catch {
    return {};
  }
}

function savePodcastSyncMeta(map: PodcastSyncMetaMap): void {
  try {
    localStorage.setItem(STORAGE_PODCAST_SYNC_META_KEY, JSON.stringify(map));
  } catch {
    // ignore quota errors
  }
}

export function shouldSkipPodcastAutoRefresh(podcastId: string, nowMs = Date.now()): boolean {
  const entry = loadPodcastSyncMeta()[podcastId];
  if (!entry) return false;
  if (entry.nextRetryAt > nowMs) return true;
  if (entry.lastSuccessAt > 0 && nowMs - entry.lastSuccessAt >= 0 && nowMs - entry.lastSuccessAt < PODCAST_COOLDOWN_MS) {
    return true;
  }
  return false;
}

export function isPodcastDetailInCooldown(podcastId: string, nowMs = Date.now()): boolean {
  const entry = loadPodcastSyncMeta()[podcastId];
  if (!entry || entry.lastSuccessAt <= 0) return false;
  const age = nowMs - entry.lastSuccessAt;
  return age >= 0 && age < PODCAST_COOLDOWN_MS;
}

export function shouldSkipPodcastDirectoryLookup(podcastId: string, nowMs = Date.now()): boolean {
  const entry = loadPodcastSyncMeta()[podcastId];
  if (!entry || entry.lastDirMissAt <= 0) return false;
  const age = nowMs - entry.lastDirMissAt;
  return age >= 0 && age < PODCAST_DIR_MISS_TTL_MS;
}

export function recordPodcastRefreshSuccess(podcastId: string, nowMs = Date.now()): void {
  if (!podcastId) return;
  const map = loadPodcastSyncMeta();
  const prev = map[podcastId];
  map[podcastId] = {
    lastSuccessAt: nowMs,
    lastDirMissAt: prev?.lastDirMissAt || 0,
    consecutiveFailures: 0,
    nextRetryAt: 0,
  };
  savePodcastSyncMeta(map);
}

export function recordPodcastRefreshFailure(podcastId: string, nowMs = Date.now()): void {
  if (!podcastId) return;
  const map = loadPodcastSyncMeta();
  const prev = map[podcastId];
  const failures = (prev?.consecutiveFailures || 0) + 1;
  const delayMs = PODCAST_BACKOFF_STEPS_MS[Math.min(failures - 1, PODCAST_BACKOFF_STEPS_MS.length - 1)];
  map[podcastId] = {
    lastSuccessAt: prev?.lastSuccessAt || 0,
    lastDirMissAt: prev?.lastDirMissAt || 0,
    consecutiveFailures: failures,
    nextRetryAt: nowMs + delayMs,
  };
  savePodcastSyncMeta(map);
}

export function recordPodcastDirectoryMiss(podcastId: string, nowMs = Date.now()): void {
  if (!podcastId) return;
  const map = loadPodcastSyncMeta();
  const prev = map[podcastId];
  map[podcastId] = {
    lastSuccessAt: prev?.lastSuccessAt || 0,
    lastDirMissAt: nowMs,
    consecutiveFailures: prev?.consecutiveFailures || 0,
    nextRetryAt: prev?.nextRetryAt || 0,
  };
  savePodcastSyncMeta(map);
}

export function clearPodcastDirectoryMiss(podcastId: string): void {
  if (!podcastId) return;
  const map = loadPodcastSyncMeta();
  if (!map[podcastId]) return;
  map[podcastId] = { ...map[podcastId], lastDirMissAt: 0 };
  savePodcastSyncMeta(map);
}

export function removePodcastSyncMeta(podcastId: string): void {
  if (!podcastId) return;
  const map = loadPodcastSyncMeta();
  if (podcastId in map) {
    delete map[podcastId];
    savePodcastSyncMeta(map);
  }
}

export function isEpisodeNearlyCompleted(positionSec?: number, durationSec?: number): boolean {
  if (!durationSec || !Number.isFinite(durationSec) || durationSec <= 0) return false;
  if (!positionSec || !Number.isFinite(positionSec) || positionSec <= 0) return false;
  const remaining = durationSec - positionSec;
  if (durationSec > 30) return remaining < 30;
  return remaining <= 2;
}

export function sanitizeShowNotesHtml(html?: string): string {
  if (!html) return '';
  return DOMPurify.sanitize(html, {
    ALLOWED_TAGS: ['p', 'br', 'strong', 'b', 'em', 'i', 'u', 'a', 'ul', 'ol', 'li', 'h3', 'h4', 'blockquote', 'code'],
    ALLOWED_ATTR: ['href', 'target', 'rel'],
  });
}

const HTML_ENTITY_MAP: Record<string, string> = {
  '&amp;': '&',
  '&lt;': '<',
  '&gt;': '>',
  '&quot;': '"',
  '&#39;': "'",
  '&apos;': "'",
  '&nbsp;': ' ',
  '&ndash;': '–',
  '&mdash;': '—',
};

function decodeHtmlEntitiesOnce(input: string): string {
  return input.replace(
    /&(amp|lt|gt|quot|#39|apos|nbsp|ndash|mdash|#x[0-9a-f]+|#\d+);/gi,
    (entity) => {
      const lower = entity.toLowerCase();
      if (lower in HTML_ENTITY_MAP) return HTML_ENTITY_MAP[lower];
      if (lower.startsWith('&#x')) {
        const code = parseInt(lower.slice(3, -1), 16);
        return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : entity;
      }
      if (lower.startsWith('&#')) {
        const code = parseInt(lower.slice(2, -1), 10);
        return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : entity;
      }
      return entity;
    }
  );
}

export function stripHtmlToText(html?: string): string {
  if (!html) return '';
  const stripped = DOMPurify.sanitize(html, {
    ALLOWED_TAGS: [],
    ALLOWED_ATTR: [],
  });
  return decodeHtmlEntitiesOnce(stripped).replace(/\s+/g, ' ').trim();
}

export function parseDurationToSeconds(raw?: string | null): number | undefined {
  if (!raw) return undefined;
  const trimmed = raw.trim();
  if (!trimmed) return undefined;
  if (/^\d+$/.test(trimmed)) {
    const sec = Number(trimmed);
    return Number.isFinite(sec) && sec > 0 ? sec : undefined;
  }
  const parts = trimmed.split(':').map((p) => Number(p.trim()));
  if (parts.some((n) => !Number.isFinite(n) || n < 0)) return undefined;
  if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
  if (parts.length === 2) return parts[0] * 60 + parts[1];
  return undefined;
}

export function formatDuration(seconds?: number): string {
  if (!seconds || !Number.isFinite(seconds) || seconds <= 0) return '';
  const total = Math.floor(seconds);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  if (h > 0) return `${h}h ${m}m`;
  if (m > 0) return `${m} min`;
  return `${total}s`;
}

export function formatTimecode(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds < 0) return '00:00';
  const total = Math.floor(seconds);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  if (h > 0) return `${h}:${pad(m)}:${pad(s)}`;
  return `${pad(m)}:${pad(s)}`;
}

export function parseTimecodeToSeconds(raw?: string | null): number | undefined {
  if (!raw) return undefined;
  const cleaned = raw.trim().replace(/,/, '.');
  if (!cleaned) return undefined;
  const parts = cleaned.split(':').map((p) => Number(p.trim()));
  if (parts.some((n) => !Number.isFinite(n) || n < 0)) return undefined;
  if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
  if (parts.length === 2) return parts[0] * 60 + parts[1];
  if (parts.length === 1) return parts[0];
  return undefined;
}

function getPodloveChapters(item: Element): PodcastChapter[] {
  const nodes = item.getElementsByTagName('*');
  const chapters: PodcastChapter[] = [];
  for (let i = 0; i < nodes.length; i++) {
    const node = nodes[i];
    const tag = node.tagName.toLowerCase();
    if (tag === 'psc:chapter' || (node.localName === 'chapter' && node.getAttribute('start'))) {
      const start = parseTimecodeToSeconds(node.getAttribute('start'));
      const title = (node.getAttribute('title') || '').trim();
      if (start === undefined || !title) continue;
      const href = node.getAttribute('href')?.trim();
      const image = node.getAttribute('image')?.trim();
      chapters.push({
        startTime: Math.max(0, start),
        title,
        url: href && /^https?:\/\//i.test(href) ? getSafeUrl(href) : undefined,
        img: image && /^https?:\/\//i.test(image) ? getSafeUrl(image) : undefined,
      });
    }
  }
  chapters.sort((a, b) => a.startTime - b.startTime);
  return chapters;
}

function getPodcastChaptersUrl(item: Element): string | undefined {
  const nodes = item.getElementsByTagName('*');
  for (let i = 0; i < nodes.length; i++) {
    const node = nodes[i];
    if (node.tagName.toLowerCase() === 'podcast:chapters' || (node.localName === 'chapters' && node.getAttribute('url'))) {
      const url = node.getAttribute('url')?.trim();
      if (url && /^https?:\/\//i.test(url)) return getSafeUrl(url);
    }
  }
  return undefined;
}

export function parseChaptersFromShowNotes(htmlOrText?: string, durationSec?: number): PodcastChapter[] {
  if (!htmlOrText) return [];
  const normalized = htmlOrText
    .replace(/<br\s*\/?>/gi, '\n')
    .replace(/<\/(p|li|div|h[1-6])>/gi, '\n')
    .replace(/<[^>]*>/g, ' ')
    .replace(/&(nbsp|amp|ndash|mdash|#8211|#8212);/gi, (entity) => {
      switch (entity.toLowerCase()) {
        case '&nbsp;':
          return ' ';
        case '&amp;':
          return '&';
        default:
          return '-';
      }
    });

  const lines = normalized.split(/\r?\n/);
  const re = /^\s*(?:[-*•]\s*)?[\[\(]?((?:\d{1,2}:)?\d{1,2}:\d{2})[\]\)]?\s*(?:[-–—:|]\s*)?(.{2,140}?)\s*$/;
  const parsed: PodcastChapter[] = [];
  const seen = new Set<number>();

  for (const line of lines) {
    const match = line.match(re);
    if (!match) continue;
    const start = parseTimecodeToSeconds(match[1]);
    const title = match[2].replace(/\s+/g, ' ').trim();
    if (start === undefined || !title) continue;
    if (durationSec && durationSec > 0 && start > durationSec + 5) continue;
    if (seen.has(Math.floor(start))) continue;
    seen.add(Math.floor(start));
    parsed.push({ startTime: Math.floor(start), title });
  }

  if (parsed.length < 2) return [];
  parsed.sort((a, b) => a.startTime - b.startTime);
  return parsed;
}

export async function fetchPodcastChapters(
  chaptersUrl: string,
  signal?: AbortSignal
): Promise<PodcastChapter[]> {
  const safe = getSafeUrl(chaptersUrl);
  if (!safe) return [];
  const res = await fetch(`/api/podcasts/chapters?url=${encodeURIComponent(safe)}`, { signal });
  if (!res.ok) return [];
  const data = await res.json();
  if (!Array.isArray(data?.chapters)) return [];
  return data.chapters
    .filter(
      (ch: any): ch is PodcastChapter =>
        typeof ch?.startTime === 'number' &&
        Number.isFinite(ch.startTime) &&
        typeof ch?.title === 'string' &&
        ch.title.trim().length > 0
    )
    .map((ch: PodcastChapter) => ({
      startTime: Math.max(0, ch.startTime),
      title: ch.title.trim(),
      url: ch.url ? getSafeUrl(ch.url) || undefined : undefined,
      img: ch.img ? getSafeUrl(ch.img) || undefined : undefined,
    }))
    .sort((a: PodcastChapter, b: PodcastChapter) => a.startTime - b.startTime);
}

export function stripChapterLinesFromShowNotes(
  htmlOrText: string | undefined,
  chapters: PodcastChapter[]
): string {
  if (!htmlOrText || chapters.length === 0) return htmlOrText || '';
  const chapterStarts = new Set(chapters.map((c) => Math.floor(c.startTime)));
  const timestampLineRe =
    /^\s*(?:[-*•]\s*)?[\[\(]?((?:\d{1,2}:)?\d{1,2}:\d{2})[\]\)]?\s*(?:[-–—:|]\s*)?(?:.{1,180})?\s*$/;
  const chapterHeadingRe =
    /^\s*(?:capitoli|chapters?|timestamps?|indice(?:\s+dei\s+capitoli)?|scaletta|chapter\s+list)\s*[:\-–—]?\s*$/i;

  let strippedAnyChapterLine = false;
  const shouldStripPlainText = (rawText: string): boolean => {
    const plain = rawText.replace(/\s+/g, ' ').trim();
    if (!plain) return false;
    const match = plain.match(timestampLineRe);
    if (!match) return false;
    const sec = parseTimecodeToSeconds(match[1]);
    if (sec === undefined) return false;
    if (chapterStarts.has(Math.floor(sec)) || (plain.length <= 160 && /\S+\s+\S+/.test(plain))) {
      strippedAnyChapterLine = true;
      return true;
    }
    return false;
  };

  const filterBrSeparatedLines = (container: Element, ownerDoc: Document): boolean => {
    const groups: Node[][] = [[]];
    for (const child of Array.from(container.childNodes)) {
      if (child.nodeType === Node.ELEMENT_NODE && (child as Element).tagName === 'BR') {
        groups.push([]);
      } else {
        groups[groups.length - 1].push(child);
      }
    }
    const keptGroups = groups.filter((group) => {
      const text = group.map((n) => n.textContent || '').join('');
      return !shouldStripPlainText(text);
    });
    if (keptGroups.length === groups.length) return false;

    const nonEmptyGroups = keptGroups.filter((group) =>
      group.some((n) => (n.textContent || '').trim().length > 0 || n.nodeType === Node.ELEMENT_NODE)
    );
    if (nonEmptyGroups.length === 0) {
      container.replaceChildren();
      return true;
    }
    const frag = ownerDoc.createDocumentFragment();
    nonEmptyGroups.forEach((group, idx) => {
      if (idx > 0) frag.appendChild(ownerDoc.createElement('br'));
      for (const node of group) {
        frag.appendChild(node);
      }
    });
    container.replaceChildren(frag);
    return true;
  };

  try {
    const body = DOMPurify.sanitize(htmlOrText, {
      RETURN_DOM: true,
      ALLOWED_TAGS: [
        'p', 'br', 'strong', 'b', 'em', 'i', 'u', 'a', 'ul', 'ol', 'li',
        'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'blockquote', 'code', 'div', 'span',
      ],
      ALLOWED_ATTR: ['href', 'target', 'rel'],
    });
    if (!body) return htmlOrText;
    const ownerDoc = body.ownerDocument;

    // Remove list items that are chapter entries
    for (const li of Array.from(body.querySelectorAll('li'))) {
      if (shouldStripPlainText(li.textContent || '')) {
        li.remove();
      }
    }

    // Remove empty lists left over
    for (const list of Array.from(body.querySelectorAll('ul, ol'))) {
      if ((list.textContent || '').trim() === '' && list.children.length === 0) {
        list.remove();
      }
    }

    // Process paragraphs/divs/blockquotes by splitting child nodes on <br> (no innerHTML reassignment)
    for (const block of Array.from(body.querySelectorAll('p, div, blockquote'))) {
      if (block.querySelector('p, div, ul, ol, blockquote')) continue;
      if (filterBrSeparatedLines(block, ownerDoc)) {
        if ((block.textContent || '').replace(/\s+/g, ' ').trim() === '' && block.children.length === 0) {
          block.remove();
        }
      }
    }

    // Handle bare text nodes + <br> directly inside <body>
    if (!body.querySelector('p, div, ul, ol, li, blockquote')) {
      filterBrSeparatedLines(body, ownerDoc);
      return body.innerHTML.trim();
    }

    // Remove orphaned "Capitoli:" / "Chapters:" headings if chapter lines were removed
    if (strippedAnyChapterLine) {
      for (const el of Array.from(body.querySelectorAll('h1, h2, h3, h4, h5, h6, p, div, strong, b'))) {
        if (el.children.length > 0 && el.tagName !== 'P' && el.tagName !== 'DIV') continue;
        const text = (el.textContent || '').replace(/\s+/g, ' ').trim();
        if (chapterHeadingRe.test(text)) {
          el.remove();
        }
      }
    }

    return body.innerHTML
      .replace(/(?:<br\s*\/?>\s*){3,}/gi, '<br><br>')
      .replace(/^(?:\s*<br\s*\/?>)+|(?:\s*<br\s*\/?>)+$/gi, '')
      .trim();
  } catch {
    return htmlOrText
      .split(/\r?\n/)
      .filter((line) => !shouldStripPlainText(line))
      .join('\n')
      .trim();
  }
}

export function formatEpisodeDate(ts: number): string {
  const date = new Date(ts);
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

function getTagText(parent: Element, localNames: string[]): string {
  for (const name of localNames) {
    const nodes = parent.getElementsByTagName('*');
    for (let i = 0; i < nodes.length; i++) {
      const node = nodes[i];
      if (node.parentElement !== parent) continue;
      if (node.localName === name || node.tagName.toLowerCase() === name.toLowerCase()) {
        const val = (node.textContent || '').trim();
        if (val) return val;
      }
    }
  }
  return '';
}

function extractFirstImageFromHtml(html?: string): string | undefined {
  if (!html) return undefined;
  const match = html.match(/<img\b[^>]*?\bsrc\s*=\s*(['"])(https?:\/\/[^'"]+)\1/i);
  if (match?.[2]) {
    return getSafeUrl(match[2].trim()) || undefined;
  }
  return undefined;
}

function getItunesImage(parent: Element): string | undefined {
  const imageTags = new Set(['itunes:image', 'podcast:images', 'media:content', 'media:thumbnail', 'image']);
  const readUrlFromNode = (el: Element): string | undefined => {
    const attr = el.getAttribute('href') || el.getAttribute('url') || el.getAttribute('src');
    if (attr && /^https?:\/\//i.test(attr.trim())) {
      return getSafeUrl(attr.trim()) || undefined;
    }
    const children = el.children;
    for (let j = 0; j < children.length; j++) {
      const child = children[j];
      if ((child.localName || child.tagName).toLowerCase() === 'url') {
        const textUrl = child.textContent?.trim();
        if (textUrl && /^https?:\/\//i.test(textUrl)) {
          return getSafeUrl(textUrl) || undefined;
        }
      }
    }
    return undefined;
  };

  // First pass: direct children (handles <channel>/<itunes:image> and <item>/<itunes:image>)
  const directChildren = parent.children;
  for (let i = 0; i < directChildren.length; i++) {
    const el = directChildren[i];
    const tag = el.tagName.toLowerCase();
    const local = (el.localName || '').toLowerCase();
    if (imageTags.has(tag) || local === 'image' || local === 'images' || local === 'thumbnail') {
      const hit = readUrlFromNode(el);
      if (hit) return hit;
    }
  }

  // Second pass: nested descendants (e.g. <media:group><media:content .../>)
  const descendants = parent.getElementsByTagName('*');
  for (let i = 0; i < descendants.length; i++) {
    const el = descendants[i];
    const tag = el.tagName.toLowerCase();
    const local = (el.localName || '').toLowerCase();
    if (imageTags.has(tag) || local === 'image' || local === 'images' || local === 'thumbnail') {
      const isMediaImg =
        tag === 'media:content'
          ? !el.getAttribute('type') || /^image\//i.test(el.getAttribute('type') || '') || el.getAttribute('medium') === 'image'
          : true;
      if (!isMediaImg) continue;
      const hit = readUrlFromNode(el);
      if (hit) return hit;
    }
  }

  return undefined;
}

function stableEpisodeId(podcastId: string, guidOrKey: string): string {
  let hash = 5381;
  const input = `${podcastId}::${guidOrKey}`;
  for (let i = 0; i < input.length; i++) {
    hash = ((hash << 5) + hash + input.charCodeAt(i)) | 0;
  }
  return `pod_ep_${Math.abs(hash).toString(36)}_${input.length}`;
}

export interface PodcastCategory {
  id: string;
  label: string;
}

export const PODCAST_CATEGORIES: PodcastCategory[] = [
  { id: '1318', label: 'Tecnologia' },
  { id: '1489', label: 'Notizie' },
  { id: '1533', label: 'Scienza' },
  { id: '1324', label: 'Società' },
  { id: '1321', label: 'Business' },
  { id: '1303', label: 'Comedy' },
  { id: '1487', label: 'Storia' },
  { id: '1488', label: 'True Crime' },
  { id: '1545', label: 'Sport' },
  { id: '1512', label: 'Salute' },
  { id: '1310', label: 'Musica' },
  { id: '1309', label: 'Cinema e TV' },
  { id: '1304', label: 'Educazione' },
  { id: '1301', label: 'Arte' },
];

export async function searchPodcasts(
  query: string,
  signal?: AbortSignal
): Promise<{ results: PodcastSearchResult[]; partialError?: string }> {
  const trimmed = query.trim();
  if (trimmed.length < 2) return { results: [] };

  const res = await fetch(`/api/podcasts/search?q=${encodeURIComponent(trimmed)}`, { signal });
  if (!res.ok) {
    throw new Error(`Ricerca podcast fallita (HTTP ${res.status})`);
  }
  const data = await res.json();
  const results = Array.isArray(data?.results) ? (data.results as PodcastSearchResult[]) : [];
  const failedSources: string[] = [];
  if (data?.sources?.apple === 'error') failedSources.push('Apple Podcasts');
  if (data?.sources?.spreaker === 'error') failedSources.push('Spreaker');
  return {
    results,
    partialError: failedSources.length > 0 && failedSources.length < 2
      ? `Risultati parziali (${failedSources.join(', ')} non raggiungibile)`
      : undefined,
  };
}

export async function fetchPodcastsByCategory(
  genreId: string,
  signal?: AbortSignal
): Promise<PodcastSearchResult[]> {
  const res = await fetch(
    `/api/podcasts/category?genreId=${encodeURIComponent(genreId)}&limit=18`,
    { signal }
  );
  if (!res.ok) {
    throw new Error(`Impossibile caricare la categoria (HTTP ${res.status})`);
  }
  const data = await res.json();
  return Array.isArray(data?.results) ? (data.results as PodcastSearchResult[]) : [];
}

export async function fetchRelatedPodcasts(
  params: { title: string; author?: string; feedUrl?: string; genre?: string },
  signal?: AbortSignal
): Promise<PodcastSearchResult[]> {
  const qs = new URLSearchParams();
  if (params.title) qs.set('title', params.title);
  if (params.author) qs.set('author', params.author);
  if (params.feedUrl) qs.set('feedUrl', params.feedUrl);
  if (params.genre) qs.set('genre', params.genre);
  const res = await fetch(`/api/podcasts/related?${qs.toString()}`, { signal });
  if (!res.ok) return [];
  const data = await res.json();
  return Array.isArray(data?.results) ? (data.results as PodcastSearchResult[]) : [];
}

export async function resolveRssPodcastFromDirectories(
  podcast: Podcast,
  signal?: AbortSignal
): Promise<PodcastSearchResult | null> {
  const qs = new URLSearchParams();
  if (podcast.title) qs.set('title', podcast.title);
  if (podcast.author) qs.set('author', podcast.author);
  if (podcast.feedUrl) qs.set('feedUrl', podcast.feedUrl);
  const res = await fetch(`/api/podcasts/resolve?${qs.toString()}`, { signal });
  if (!res.ok) return null;
  const data = await res.json();
  return (data?.match as PodcastSearchResult | null) || null;
}

function stripXmlCommentsLinear(input: string): string {
  let out = '';
  let pos = 0;
  while (pos < input.length) {
    const start = input.indexOf('<!--', pos);
    if (start === -1) {
      out += input.slice(pos);
      break;
    }
    out += input.slice(pos, start);
    const end = input.indexOf('-->', start + 4);
    if (end === -1) {
      throw new Error('File OPML non valido o corrotto.');
    }
    pos = end + 3;
  }
  return out;
}

function parseXmlAttributes(rawAttrs: string): Record<string, string> {
  const attrs: Record<string, string> = {};
  let i = 0;
  const n = rawAttrs.length;
  while (i < n) {
    while (i < n && /\s/.test(rawAttrs[i])) i++;
    if (i >= n || rawAttrs[i] === '/') break;
    const nameStart = i;
    while (i < n && /[a-zA-Z0-9_.:-]/.test(rawAttrs[i])) i++;
    const name = rawAttrs.slice(nameStart, i).toLowerCase();
    while (i < n && /\s/.test(rawAttrs[i])) i++;
    if (rawAttrs[i] !== '=') {
      while (i < n && !/\s/.test(rawAttrs[i])) i++;
      continue;
    }
    i++; // skip '='
    while (i < n && /\s/.test(rawAttrs[i])) i++;
    const quote = rawAttrs[i];
    if (quote !== '"' && quote !== "'") break;
    i++; // skip opening quote
    const valStart = i;
    const valEnd = rawAttrs.indexOf(quote, valStart);
    if (valEnd === -1) {
      throw new Error('File OPML non valido o corrotto.');
    }
    const rawVal = rawAttrs.slice(valStart, valEnd);
    if (name) {
      attrs[name] = decodeHtmlEntitiesOnce(rawVal).trim();
    }
    i = valEnd + 1;
  }
  return attrs;
}

export function parsePodcastOpml(xml: string): { title: string; feedUrl: string; link?: string }[] {
  if (!xml || typeof xml !== 'string') {
    throw new Error('File OPML non valido o corrotto.');
  }
  const withoutComments = stripXmlCommentsLinear(xml);
  if (!/<opml\b/i.test(withoutComments) || !/<\/opml\s*>/i.test(withoutComments)) {
    throw new Error('File OPML non valido o corrotto.');
  }

  const results: { title: string; feedUrl: string; link?: string }[] = [];
  const seen = new Set<string>();
  const lower = withoutComments.toLowerCase();
  let pos = 0;

  while (pos < withoutComments.length) {
    const start = lower.indexOf('<outline', pos);
    if (start === -1) break;
    const nextChar = lower[start + 8] || '';
    if (nextChar !== ' ' && nextChar !== '\t' && nextChar !== '\n' && nextChar !== '\r' && nextChar !== '/' && nextChar !== '>') {
      pos = start + 8;
      continue;
    }

    // Find the closing '>' outside quoted attribute strings
    let i = start + 8;
    let inQuote: string | null = null;
    while (i < withoutComments.length) {
      const ch = withoutComments[i];
      if (inQuote) {
        if (ch === inQuote) inQuote = null;
      } else if (ch === '"' || ch === "'") {
        inQuote = ch;
      } else if (ch === '>') {
        break;
      }
      i++;
    }
    if (i >= withoutComments.length || inQuote) {
      throw new Error('File OPML non valido o corrotto.');
    }

    const attrs = parseXmlAttributes(withoutComments.slice(start + 8, i));
    pos = i + 1;

    const rawXml = attrs.xmlurl || '';
    const safeFeedUrl = rawXml && /^https?:\/\//i.test(rawXml) ? getSafeUrl(rawXml) : '';
    if (!safeFeedUrl) continue;
    const key = safeFeedUrl.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);

    const title = (attrs.title || attrs.text || safeFeedUrl).trim();
    const rawHtmlUrl = attrs.htmlurl || '';
    const safeLink = rawHtmlUrl && /^https?:\/\//i.test(rawHtmlUrl) ? getSafeUrl(rawHtmlUrl) || undefined : undefined;
    results.push({ title, feedUrl: safeFeedUrl, link: safeLink });
  }

  return results;
}

export function exportPodcastOpml(podcasts: Podcast[]): string {
  const escapeXml = (s: string) =>
    (s || '')
      .replace(/&/g, '&amp;')
      .replace(/"/g, '&quot;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;');

  const outlines = [...podcasts]
    .sort((a, b) => a.title.localeCompare(b.title))
    .map(
      (p) =>
        `    <outline type="rss" text="${escapeXml(p.title)}" title="${escapeXml(p.title)}" xmlUrl="${escapeXml(p.feedUrl)}" htmlUrl="${escapeXml(p.websiteUrl || p.feedUrl)}" />`
    )
    .join('\n');

  return `<?xml version="1.0" encoding="UTF-8"?>
<opml version="1.0">
  <head>
    <title>Flusso2 Podcasts</title>
  </head>
  <body>
${outlines}
  </body>
</opml>`;
}

export function parsePodcastRss(
  xmlString: string,
  feedUrl: string,
  existingPodcast?: Partial<Podcast>
): { podcast: Podcast; episodes: PodcastEpisode[] } {
  const parser = new DOMParser();
  const doc = parser.parseFromString(xmlString, 'application/xml');
  const parseErr = doc.querySelector('parsererror');
  if (parseErr) {
    throw new Error('Feed XML del podcast non valido.');
  }

  const channel = doc.querySelector('channel') || doc.documentElement;
  if (!channel) {
    throw new Error('Struttura RSS del podcast mancante.');
  }

  const podcastId = existingPodcast?.id || crypto.randomUUID();
  const keepDirectoryMeta =
    Boolean(existingPodcast?.source && existingPodcast.source !== 'rss' && existingPodcast?.title?.trim());
  const title =
    (keepDirectoryMeta ? existingPodcast?.title?.trim() : '') ||
    getTagText(channel, ['title']) ||
    existingPodcast?.title ||
    'Podcast';
  const author =
    (keepDirectoryMeta ? existingPodcast?.author?.trim() : '') ||
    getTagText(channel, ['itunes:author', 'author', 'managingEditor']) ||
    existingPodcast?.author ||
    '';
  const description = stripHtmlToText(
    (keepDirectoryMeta ? existingPodcast?.description?.trim() : '') ||
      getTagText(channel, ['itunes:summary', 'description', 'subtitle']) ||
      existingPodcast?.description ||
      ''
  );
  const websiteUrl = getSafeUrl(getTagText(channel, ['link']) || existingPodcast?.websiteUrl || '');
  const freshChannelArt = getItunesImage(channel);
  // Keep cached podcast cover if already stored; otherwise populate from feed
  const artworkUrl = (existingPodcast?.artworkUrl && getSafeUrl(existingPodcast.artworkUrl)) || freshChannelArt;

  const podcast: Podcast = {
    id: podcastId,
    title,
    author,
    feedUrl,
    websiteUrl: websiteUrl || undefined,
    artworkUrl,
    description: description || undefined,
    source: existingPodcast?.source || 'rss',
    lastFetched: Date.now(),
    lastRefreshStatus: 'success',
    error: undefined,
    etag: existingPodcast?.etag,
    lastModified: existingPodcast?.lastModified,
  };

  const items = Array.from(channel.getElementsByTagName('item')).slice(0, MAX_EPISODES_PER_PODCAST);
  const episodes: PodcastEpisode[] = [];
  const seenIds = new Set<string>();

  for (const item of items) {
    const epTitle = getTagText(item, ['title', 'itunes:title']);
    if (!epTitle) continue;

    const enclosure = item.getElementsByTagName('enclosure')[0];
    const audioRaw = enclosure?.getAttribute('url')?.trim() || '';
    const audioUrl = audioRaw && /^https?:\/\//i.test(audioRaw) ? getSafeUrl(audioRaw) : undefined;

    const guid = getTagText(item, ['guid']) || audioUrl || `${epTitle}-${getTagText(item, ['pubDate'])}`;
    const id = stableEpisodeId(podcastId, guid);
    if (seenIds.has(id)) continue;
    seenIds.add(id);

    const rawHtml = getTagText(item, ['content:encoded', 'description', 'itunes:summary']);
    const showNotesHtml = rawHtml ? sanitizeShowNotesHtml(rawHtml) : undefined;
    const descriptionText = stripHtmlToText(rawHtml);

    const rawDate = getTagText(item, ['pubDate', 'published', 'dc:date']);
    const parsedTime = rawDate ? Date.parse(rawDate) : NaN;
    const pubDate = Number.isFinite(parsedTime) ? parsedTime : Date.now();

    const durationSec = parseDurationToSeconds(getTagText(item, ['itunes:duration', 'duration']));
    const epArt = getItunesImage(item) || extractFirstImageFromHtml(rawHtml) || freshChannelArt || artworkUrl;
    const episodeUrl = getSafeUrl(getTagText(item, ['link']) || websiteUrl || '');
    const epNumRaw = Number(getTagText(item, ['itunes:episode']));
    const seasonNumRaw = Number(getTagText(item, ['itunes:season']));
    const chaptersUrl = getPodcastChaptersUrl(item);
    const podloveChapters = getPodloveChapters(item);
    const chapters =
      podloveChapters.length > 0
        ? podloveChapters
        : parseChaptersFromShowNotes(rawHtml || descriptionText, durationSec);

    episodes.push({
      id,
      podcastId,
      podcastTitle: title,
      title: epTitle,
      description: descriptionText,
      showNotesHtml,
      pubDate,
      audioUrl,
      durationSec,
      artworkUrl: epArt,
      episodeUrl: episodeUrl || undefined,
      episodeNumber: Number.isFinite(epNumRaw) && epNumRaw > 0 ? epNumRaw : undefined,
      seasonNumber: Number.isFinite(seasonNumRaw) && seasonNumRaw > 0 ? seasonNumRaw : undefined,
      chaptersUrl: chaptersUrl || undefined,
      chapters: chapters.length > 0 ? chapters : undefined,
      isRead: 0,
      isFavorite: 0,
    });
  }

  episodes.sort((a, b) => b.pubDate - a.pubDate);
  return { podcast, episodes };
}

export async function fetchPodcastFeed(
  feedUrl: string,
  meta?: Partial<Podcast>,
  signal?: AbortSignal,
  bypassCache = false,
  streamOpts?: { sincePubDateMs?: number; maxItems?: number }
): Promise<{ podcast: Podcast; episodes: PodcastEpisode[]; notModified?: boolean; bytesDownloaded?: number }> {
  const effectiveMaxItems = streamOpts?.maxItems ?? MAX_EPISODES_PER_PODCAST;
  const res = await proxyFetch(
    feedUrl,
    meta?.etag,
    meta?.lastModified,
    signal,
    bypassCache,
    {
      sincePubDateMs: streamOpts?.sincePubDateMs,
      maxItems: effectiveMaxItems,
    }
  );
  if (res.notModified) {
    return {
      podcast: {
        ...(meta as Podcast),
        feedUrl,
        lastFetched: Date.now(),
        lastRefreshStatus: 'success',
        error: undefined,
        etag: res.etag ?? meta?.etag,
        lastModified: res.lastModified ?? meta?.lastModified,
      },
      episodes: [],
      notModified: true,
      bytesDownloaded: res.bytes,
    };
  }
  const parsed = parsePodcastRss(res.body, feedUrl, {
    ...meta,
    etag: res.etag,
    lastModified: res.lastModified,
  });
  return { ...parsed, bytesDownloaded: res.bytes };
}
