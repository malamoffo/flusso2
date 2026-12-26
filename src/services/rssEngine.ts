import DOMPurify from 'dompurify';
import { Article, EvidenzaLevel, Feed, RefreshProgress } from '../types';

const IGNORED_IMAGE_PATTERN =
  /1x1|pixel|tracker|stats|gravatar|avatar|wp-includes\/images\/smilies|share|button|badge|advert|spinner|loading|(?:facebook|twitter|instagram|linkedin|social)[-_]?logo/i;
const FAVICON_PATTERN = /favicon|\.ico(\?|$)|apple-touch-icon/i;
const YOUTUBE_PATTERN =
  /(?:youtube(?:-nocookie)?\.com\/(?:embed\/|watch\?v=|v\/|shorts\/)|youtu\.be\/)([a-zA-Z0-9_-]{11})/i;

const NAMED_HTML_ENTITIES: Record<string, string> = {
  amp: '&',
  lt: '<',
  gt: '>',
  quot: '"',
  apos: "'",
  nbsp: ' ',
  rsquo: '\u2019',
  lsquo: '\u2018',
  rdquo: '\u201D',
  ldquo: '\u201C',
  mdash: '\u2014',
  ndash: '\u2013',
  hellip: '\u2026',
  euro: '\u20AC',
  copy: '\u00A9',
  reg: '\u00AE',
  trade: '\u2122',
  laquo: '\u00AB',
  raquo: '\u00BB',
  bull: '\u2022',
  middot: '\u00B7',
  eacute: '\u00E9',
  egrave: '\u00E8',
  agrave: '\u00E0',
  igrave: '\u00EC',
  ograve: '\u00F2',
  ugrave: '\u00F9',
};

export function decodeHtmlEntities(input: string): string {
  if (!input) return '';
  return input
    .replace(/&#(\d+);/g, (_, dec) => {
      const code = Number.parseInt(dec, 10);
      return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : '';
    })
    .replace(/&#x([0-9a-fA-F]+);/g, (_, hex) => {
      const code = Number.parseInt(hex, 16);
      return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : '';
    })
    .replace(/&([a-zA-Z]+);/g, (full, name) => NAMED_HTML_ENTITIES[name.toLowerCase()] ?? full)
    .replace(/\s+/g, ' ')
    .trim();
}

export function getSafeUrl(url?: string): string {
  if (!url) return '';
  try {
    const parsed = new URL(url.trim());
    if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
      return parsed.toString();
    }
  } catch {
    // ignore
  }
  return '';
}

function resolveUrl(candidate: string, base: string): string {
  try {
    return new URL(candidate.trim(), base).toString();
  } catch {
    return candidate.trim();
  }
}

export function parseFeedDate(dateStr?: string): number {
  const now = Date.now();
  const clean = (dateStr || '').replace(/\s+/g, ' ').trim();
  if (!clean) return now;

  const direct = Date.parse(clean);
  if (!Number.isNaN(direct)) {
    return direct > now ? now : direct;
  }

  // Fallback for RFC-822/1123 variants without weekday or seconds (e.g. "14 Oct 2026 23:19 +0000")
  const months: Record<string, number> = {
    jan: 0,
    feb: 1,
    mar: 2,
    apr: 3,
    may: 4,
    jun: 5,
    jul: 6,
    aug: 7,
    sep: 8,
    oct: 9,
    nov: 10,
    dec: 11,
  };
  const rfcMatch = clean.match(
    /^(?:[A-Za-z]{3},\s*)?(\d{1,2})\s+([A-Za-z]{3})\s+(\d{4})(?:\s+(\d{1,2}):(\d{2})(?::(\d{2}))?)?(?:\s*(GMT|UTC|Z|[+-]\d{2}:?\d{2}))?$/i
  );
  if (rfcMatch) {
    const day = Number.parseInt(rfcMatch[1], 10);
    const month = months[rfcMatch[2].toLowerCase()];
    const year = Number.parseInt(rfcMatch[3], 10);
    const hour = rfcMatch[4] ? Number.parseInt(rfcMatch[4], 10) : 0;
    const min = rfcMatch[5] ? Number.parseInt(rfcMatch[5], 10) : 0;
    const sec = rfcMatch[6] ? Number.parseInt(rfcMatch[6], 10) : 0;
    if (month !== undefined) {
      let utcMs = Date.UTC(year, month, day, hour, min, sec);
      const tz = rfcMatch[7];
      if (tz && /^[+-]\d{2}:?\d{2}$/.test(tz)) {
        const sign = tz[0] === '-' ? -1 : 1;
        const digits = tz.slice(1).replace(':', '');
        const tzH = Number.parseInt(digits.slice(0, 2), 10);
        const tzM = Number.parseInt(digits.slice(2, 4), 10);
        utcMs -= sign * (tzH * 60 + tzM) * 60_000;
      }
      if (!Number.isNaN(utcMs)) {
        return utcMs > now ? now : utcMs;
      }
    }
  }

  return now;
}

export function computeEvidenza(pubDate: number, hasImage: boolean): EvidenzaLevel {
  const ageHours = Math.max(0, Date.now() - pubDate) / 3_600_000;
  if (ageHours <= 6 && hasImage) return 'alta';
  if (ageHours <= 24 || hasImage) return 'media';
  return 'bassa';
}

function snippetFromHtml(html: string): string {
  if (!html) return '';
  const body = DOMPurify.sanitize(html, {
    RETURN_DOM: true,
    ALLOWED_TAGS: [],
    ALLOWED_ATTR: [],
  });
  if (!body) return '';
  const text = (body.textContent || '').replace(/\s+/g, ' ').trim();
  return text.length > 220 ? text.slice(0, 217) + '...' : text;
}

function extractBestImage(html: string, baseUrl: string): string | undefined {
  if (!html) return undefined;
  const ytMatch = html.match(YOUTUBE_PATTERN);
  if (ytMatch?.[1]) {
    return `https://img.youtube.com/vi/${ytMatch[1]}/hqdefault.jpg`;
  }
  try {
    const body = DOMPurify.sanitize(html, {
      RETURN_DOM: true,
      ALLOWED_TAGS: ['img'],
      ALLOWED_ATTR: ['src', 'data-src', 'width', 'height'],
    });
    if (!body) return undefined;
    const imgs = Array.from(body.querySelectorAll('img'));
    for (const img of imgs) {
      const rawSrc = img.getAttribute('src') || img.getAttribute('data-src') || '';
      if (!rawSrc || rawSrc.startsWith('data:')) continue;
      const resolved = resolveUrl(rawSrc, baseUrl);
      if (IGNORED_IMAGE_PATTERN.test(resolved) || FAVICON_PATTERN.test(resolved)) continue;
      const w = parseInt(img.getAttribute('width') || '999', 10);
      const h = parseInt(img.getAttribute('height') || '999', 10);
      if (w < 40 || h < 40) continue;
      return getSafeUrl(resolved) || undefined;
    }
  } catch {
    // ignore
  }
  return undefined;
}

const AUDIO_EXT_REGEX = /\.(mp3|m4a|aac|ogg|oga|wav|flac|opus)(\?.*)?$/i;
const VIDEO_EXT_REGEX = /\.(mp4|m4v|webm|mov|ogv)(\?.*)?$/i;

function escapeAttr(value: string): string {
  return value.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

function buildMediaEnclosureHtml(parent: Element, baseUrl: string, existingContent: string): string {
  const candidates = [
    ...Array.from(parent.getElementsByTagName('enclosure')),
    ...Array.from(parent.getElementsByTagNameNS('*', 'content')),
    ...Array.from(parent.getElementsByTagName('link')).filter(
      (l) => (l.getAttribute('rel') || '').toLowerCase() === 'enclosure'
    ),
  ];

  const seen = new Set<string>();
  const tags: string[] = [];

  for (const node of candidates) {
    const rawUrl = node.getAttribute('url') || node.getAttribute('href') || '';
    if (!rawUrl) continue;
    const safeUrl = getSafeUrl(resolveUrl(rawUrl, baseUrl));
    if (!safeUrl || seen.has(safeUrl) || existingContent.includes(safeUrl)) continue;

    const mime = (node.getAttribute('type') || '').toLowerCase().trim();
    const medium = (node.getAttribute('medium') || '').toLowerCase().trim();
    const isAudio = mime.startsWith('audio/') || medium === 'audio' || AUDIO_EXT_REGEX.test(safeUrl);
    const isVideo = mime.startsWith('video/') || medium === 'video' || VIDEO_EXT_REGEX.test(safeUrl);

    if (isAudio) {
      seen.add(safeUrl);
      const typeAttr = /^[a-z0-9/+.-]+$/i.test(mime) ? ` type="${escapeAttr(mime)}"` : '';
      tags.push(`<figure><audio controls preload="metadata" src="${escapeAttr(safeUrl)}"${typeAttr}></audio></figure>`);
    } else if (isVideo) {
      seen.add(safeUrl);
      const typeAttr = /^[a-z0-9/+.-]+$/i.test(mime) ? ` type="${escapeAttr(mime)}"` : '';
      tags.push(`<figure><video controls playsinline preload="metadata" src="${escapeAttr(safeUrl)}"${typeAttr}></video></figure>`);
    }
  }

  return tags.join('\n');
}

function getFirstTagText(parent: Element, names: string[]): string {
  for (const name of names) {
    const direct = parent.getElementsByTagName(name)[0];
    if (direct?.textContent?.trim()) return direct.textContent.trim();
    const local = name.includes(':') ? name.split(':')[1] : name;
    const ns = parent.getElementsByTagNameNS('*', local)[0];
    if (ns?.textContent?.trim()) return ns.textContent.trim();
  }
  return '';
}

export async function proxyFetch(
  url: string,
  etag?: string,
  lastModified?: string,
  signal?: AbortSignal,
  bypassCache = false,
  streamOpts?: { sincePubDateMs?: number; maxItems?: number }
): Promise<{ body: string; bytes: number; etag?: string; lastModified?: string; notModified?: boolean }> {
  const headers: Record<string, string> = {};
  if (etag) headers['X-If-None-Match'] = etag;
  if (lastModified) headers['X-If-Modified-Since'] = lastModified;
  if (bypassCache) headers['Cache-Control'] = 'no-cache';

  const params = new URLSearchParams({ url });
  if (streamOpts?.sincePubDateMs && streamOpts.sincePubDateMs > 0) {
    params.set('since', String(Math.floor(streamOpts.sincePubDateMs)));
  }
  if (streamOpts?.maxItems && streamOpts.maxItems > 0) {
    params.set('maxItems', String(Math.floor(streamOpts.maxItems)));
  }

  const res = await fetch(`/api/proxy?${params.toString()}`, {
    headers,
    signal,
    ...(bypassCache ? { cache: 'no-store' as RequestCache } : {}),
  });

  const wireBytesHeader = Number(res.headers.get('X-Upstream-Wire-Bytes'));
  const reportedWireBytes =
    Number.isFinite(wireBytesHeader) && wireBytesHeader >= 0 ? wireBytesHeader : undefined;

  if (res.status === 304) {
    return {
      body: '',
      bytes: reportedWireBytes ?? 0,
      etag: res.headers.get('X-Upstream-Etag') || etag,
      lastModified: res.headers.get('X-Upstream-Last-Modified') || lastModified,
      notModified: true,
    };
  }

  if (!res.ok) {
    if (res.status === 429 || res.status === 503) {
      const retryHeader = res.headers.get('Retry-After');
      const retrySec = retryHeader ? parseInt(retryHeader, 10) : 1;
      const waitMs = isNaN(retrySec) ? 1000 : Math.min(Math.max(retrySec, 1) * 1000, 8000);
      await new Promise((resolve) => setTimeout(resolve, waitMs));
    }
    throw new Error(`Feed HTTP ${res.status}`);
  }

  const body = await res.text();
  return {
    body,
    bytes: reportedWireBytes ?? new TextEncoder().encode(body).length,
    etag: res.headers.get('X-Upstream-Etag') || undefined,
    lastModified: res.headers.get('X-Upstream-Last-Modified') || undefined,
  };
}

export async function discoverFeedUrl(rawInput: string): Promise<string> {
  const trimmed = rawInput.trim();
  const normalized = /^https?:\/\//i.test(trimmed) ? trimmed : `https://${trimmed}`;

  try {
    const initial = await proxyFetch(normalized);
    const body = initial.body.trimStart();
    if (body.startsWith('<?xml') || /^<(rss|feed)\b/i.test(body)) {
      return normalized;
    }

    const doc = new DOMParser().parseFromString(initial.body, 'text/html');
    const alternates = Array.from(doc.querySelectorAll('link[rel="alternate"]'));
    for (const link of alternates) {
      const type = (link.getAttribute('type') || '').toLowerCase();
      const href = link.getAttribute('href');
      if (href && (type.includes('rss') || type.includes('atom') || type.includes('xml'))) {
        return resolveUrl(href, normalized);
      }
    }

    const anchors = Array.from(doc.querySelectorAll('a[href]'));
    for (const a of anchors) {
      const href = a.getAttribute('href') || '';
      const label = `${a.getAttribute('title') || ''} ${a.textContent || ''}`.toLowerCase();
      if (
        label.includes('rss') ||
        label.includes('feed') ||
        label.includes('atom') ||
        /\.(xml|rss|atom)(\?.*)?$/i.test(href) ||
        href.includes('/rss') ||
        href.includes('/feed')
      ) {
        const candidate = resolveUrl(href, normalized);
        try {
          const check = await proxyFetch(candidate);
          const checkBody = check.body.trimStart();
          if (checkBody.startsWith('<?xml') || /^<(rss|feed)\b/i.test(checkBody)) {
            return candidate;
          }
        } catch {
          // continue
        }
      }
    }

    const base = normalized.endsWith('/') ? normalized : `${normalized}/`;
    for (const p of ['feed', 'rss', 'rss.xml', 'atom.xml', 'feed.xml', 'index.xml']) {
      try {
        const candidate = resolveUrl(p, base);
        const check = await proxyFetch(candidate);
        const checkBody = check.body.trimStart();
        if (checkBody.startsWith('<?xml') || /^<(rss|feed)\b/i.test(checkBody)) {
          return candidate;
        }
      } catch {
        // continue
      }
    }
  } catch {
    // fallback
  }

  return normalized;
}

export function parseRssOrAtom(
  xmlText: string,
  feedUrl: string,
  existingFeedId?: string
): { feed: Feed; articles: Article[] } {
  const parser = new DOMParser();
  const doc = parser.parseFromString(xmlText.replace(/^\uFEFF/, '').trim(), 'application/xml');
  if (doc.querySelector('parsererror')) {
    throw new Error('Formato XML RSS/Atom non valido');
  }

  const feedId = existingFeedId || crypto.randomUUID();
  const isAtom = !!doc.querySelector('feed') && !doc.querySelector('rss');

  if (isAtom) {
    const feedEl = doc.querySelector('feed')!;
    const rawTitle = getFirstTagText(feedEl, ['title']) || new URL(feedUrl).hostname.replace(/^www\./, '');
    const rawSubtitle = getFirstTagText(feedEl, ['subtitle']);
    const feedLinkEl =
      Array.from(feedEl.children).find(
        (el) => el.tagName.toLowerCase() === 'link' && (!el.getAttribute('rel') || el.getAttribute('rel') === 'alternate')
      ) || null;
    const feedLink = resolveUrl(feedLinkEl?.getAttribute('href') || feedUrl, feedUrl);

    const entries = Array.from(doc.querySelectorAll('entry'));
    const articles: Article[] = entries.map((entry) => {
      const title = decodeHtmlEntities(getFirstTagText(entry, ['title'])) || 'Untitled';
      const linkEl =
        Array.from(entry.children).find(
          (el) => el.tagName.toLowerCase() === 'link' && (!el.getAttribute('rel') || el.getAttribute('rel') === 'alternate')
        ) || entry.querySelector('link');
      const link = getSafeUrl(resolveUrl(linkEl?.getAttribute('href') || getFirstTagText(entry, ['id']), feedUrl)) || feedLink;
      const dateStr = getFirstTagText(entry, ['published', 'updated']);
      const pubDate = parseFeedDate(dateStr);

      const rawContent = getFirstTagText(entry, ['content', 'summary']);
      const mediaHtml = buildMediaEnclosureHtml(entry, feedUrl, rawContent);
      const fullContent = mediaHtml ? `${mediaHtml}\n${rawContent}` : rawContent;
      const thumbEl = entry.getElementsByTagNameNS('*', 'thumbnail')[0] || entry.getElementsByTagNameNS('*', 'content')[0];
      const thumbUrl = thumbEl?.getAttribute('url');
      const imageUrl =
        (thumbUrl && !FAVICON_PATTERN.test(thumbUrl) ? getSafeUrl(resolveUrl(thumbUrl, feedUrl)) : undefined) ||
        extractBestImage(rawContent, link);

      return {
        id: crypto.randomUUID(),
        feedId,
        title,
        link,
        pubDate,
        contentSnippet: snippetFromHtml(rawContent),
        content: fullContent,
        imageUrl,
        isRead: 0,
        isFavorite: 0,
        evidenza: computeEvidenza(pubDate, !!imageUrl),
      };
    });

    return {
      feed: {
        id: feedId,
        title: decodeHtmlEntities(rawTitle),
        description: snippetFromHtml(rawSubtitle),
        link: feedLink,
        feedUrl,
        lastFetched: Date.now(),
        lastArticleDate: articles[0]?.pubDate,
        lastRefreshStatus: 'success',
      },
      articles,
    };
  }

  const channel = doc.querySelector('channel') || doc.documentElement;
  const rawFeedTitle = getFirstTagText(channel, ['title']) || new URL(feedUrl).hostname.replace(/^www\./, '');
  const rawFeedLink = getFirstTagText(channel, ['link']) || feedUrl;
  const feedLink = resolveUrl(rawFeedLink, feedUrl);
  const rawDesc = getFirstTagText(channel, ['description', 'itunes:summary']);

  const items = Array.from(doc.querySelectorAll('item'));
  const articles: Article[] = items.map((item) => {
    const rawContent = getFirstTagText(item, ['content:encoded', 'content', 'description', 'summary']);
    const title =
      decodeHtmlEntities(getFirstTagText(item, ['title', 'dc:title'])) ||
      snippetFromHtml(rawContent).slice(0, 55) ||
      'Untitled';
    const link = getSafeUrl(resolveUrl(getFirstTagText(item, ['link', 'guid']), feedUrl)) || feedLink;
    const dateStr = getFirstTagText(item, ['pubDate', 'published', 'updated', 'dc:date']);
    const pubDate = parseFeedDate(dateStr);

    let imageUrl: string | undefined;
    const mediaNodes = [
      ...Array.from(item.getElementsByTagName('enclosure')),
      ...Array.from(item.getElementsByTagNameNS('*', 'thumbnail')),
      ...Array.from(item.getElementsByTagNameNS('*', 'content')),
      ...Array.from(item.getElementsByTagNameNS('*', 'image')),
    ];
    for (const node of mediaNodes) {
      const candidate = node.getAttribute('url') || node.getAttribute('href') || '';
      const type = node.getAttribute('type') || '';
      const medium = node.getAttribute('medium') || '';
      if (
        candidate &&
        (type.startsWith('image/') ||
          medium === 'image' ||
          /\.(jpg|jpeg|png|gif|webp)(\?|$)/i.test(candidate) ||
          node.nodeName.toLowerCase().includes('thumbnail'))
      ) {
        const resolved = resolveUrl(candidate, feedUrl);
        if (!FAVICON_PATTERN.test(resolved)) {
          imageUrl = getSafeUrl(resolved) || undefined;
          break;
        }
      }
    }
    if (!imageUrl) {
      imageUrl = extractBestImage(rawContent, link);
    }
    const mediaHtml = buildMediaEnclosureHtml(item, feedUrl, rawContent);
    const fullContent = mediaHtml ? `${mediaHtml}\n${rawContent}` : rawContent;

    return {
      id: crypto.randomUUID(),
      feedId,
      title,
      link,
      pubDate,
      contentSnippet: snippetFromHtml(rawContent),
      content: fullContent,
      imageUrl,
      isRead: 0,
      isFavorite: 0,
      evidenza: computeEvidenza(pubDate, !!imageUrl),
    };
  });

  return {
    feed: {
      id: feedId,
      title: decodeHtmlEntities(rawFeedTitle),
      description: snippetFromHtml(rawDesc),
      link: feedLink,
      feedUrl,
      lastFetched: Date.now(),
      lastArticleDate: articles[0]?.pubDate,
      lastRefreshStatus: 'success',
    },
    articles,
  };
}

export async function refreshAllFeedsClient(
  feeds: Feed[],
  existingArticles: Article[],
  onProgress: (p: RefreshProgress) => void,
  signal?: AbortSignal
): Promise<{ updatedFeeds: Feed[]; mergedArticles: Article[] }> {
  if (feeds.length === 0) {
    return { updatedFeeds: feeds, mergedArticles: existingArticles };
  }

  let completed = 0;
  let totalBytes = 0;
  onProgress({ current: 0, total: feeds.length, status: 'Updating feeds...', bytesDownloaded: 0 });

  const articleByLink = new Map<string, Article>(existingArticles.map((a) => [a.link, a]));
  const updatedFeeds: Feed[] = [...feeds];
  const queue = feeds.map((feed, index) => ({ feed, index }));
  const concurrency = Math.min(6, queue.length);

  const workers = Array.from({ length: concurrency }, async () => {
    while (queue.length > 0) {
      if (signal?.aborted) break;
      const next = queue.shift();
      if (!next) break;
      const { feed, index } = next;

      try {
        const res = await proxyFetch(
          feed.feedUrl,
          feed.etag,
          feed.lastModified,
          signal,
          false,
          {
            sincePubDateMs: feed.lastArticleDate && feed.lastArticleDate > 0 ? feed.lastArticleDate : undefined,
            maxItems: 60,
          }
        );
        totalBytes += res.bytes;

        if (!res.notModified && res.body) {
          const parsed = parseRssOrAtom(res.body, feed.feedUrl, feed.id);
          for (const art of parsed.articles) {
            const prev = articleByLink.get(art.link);
            if (prev) {
              articleByLink.set(art.link, {
                ...art,
                id: prev.id,
                isRead: prev.isRead,
                readAt: prev.readAt,
                isFavorite: prev.isFavorite,
              });
            } else {
              articleByLink.set(art.link, art);
            }
          }
          updatedFeeds[index] = {
            ...feed,
            lastFetched: Date.now(),
            lastArticleDate: parsed.feed.lastArticleDate ?? feed.lastArticleDate,
            lastRefreshStatus: 'success',
            error: undefined,
            etag: res.etag,
            lastModified: res.lastModified,
          };
        } else {
          updatedFeeds[index] = {
            ...feed,
            lastFetched: Date.now(),
            lastRefreshStatus: 'success',
            error: undefined,
            etag: res.etag ?? feed.etag,
            lastModified: res.lastModified ?? feed.lastModified,
          };
        }
      } catch (err: any) {
        if (signal?.aborted) break;
        updatedFeeds[index] = {
          ...feed,
          lastRefreshStatus: 'error',
          error: err?.message || 'Errore aggiornamento',
        };
      } finally {
        completed++;
        onProgress({
          current: completed,
          total: feeds.length,
          status: signal?.aborted ? 'Interrotto' : 'Updating feeds...',
          bytesDownloaded: totalBytes,
        });
      }
    }
  });

  await Promise.all(workers);

  const mergedArticles = Array.from(articleByLink.values()).sort((a, b) => b.pubDate - a.pubDate);
  return { updatedFeeds, mergedArticles };
}
