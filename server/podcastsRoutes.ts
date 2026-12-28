import type { Express, RequestHandler } from 'express';

export type ExternalFetcher = (
  initialRawUrl: string,
  extraHeaders: Record<string, string>,
  signal: AbortSignal
) => Promise<{
  status: number;
  body: string;
  etag?: string;
  lastModified?: string;
}>;

interface NormalizedPodcastResult {
  id: string;
  title: string;
  author: string;
  feedUrl: string;
  artworkUrl?: string;
  description?: string;
  episodeCount?: number;
  genres?: string[];
  lastReleaseDate?: number;
  sources: Array<'apple' | 'spreaker'>;
}

const CATEGORY_MATCHERS: Array<{ id: string; label: string; keywords: string[] }> = [
  { id: '1301', label: 'Arte', keywords: ['arte', 'art', 'design', 'architettura', 'fotografia'] },
  { id: '1321', label: 'Business', keywords: ['business', 'economia', 'finanza', 'marketing', 'startup', 'investimenti'] },
  { id: '1303', label: 'Comedy', keywords: ['comedy', 'commedia', 'comicita', 'umorismo', 'satira', 'risate'] },
  { id: '1304', label: 'Educazione', keywords: ['educazione', 'education', 'formazione', 'scuola', 'imparare', 'lingue'] },
  { id: '1310', label: 'Musica', keywords: ['musica', 'music', 'canzoni', 'concerti', 'vinili'] },
  { id: '1489', label: 'Notizie', keywords: ['notizie', 'news', 'attualita', 'giornale', 'politica'] },
  { id: '1512', label: 'Salute', keywords: ['salute', 'health', 'benessere', 'fitness', 'medicina', 'psicologia', 'mente'] },
  { id: '1533', label: 'Scienza', keywords: ['scienza', 'science', 'fisica', 'spazio', 'astronomia', 'biologia', 'natura'] },
  { id: '1324', label: 'Società', keywords: ['societa', 'cultura', 'society', 'culture', 'filosofia', 'relazioni'] },
  { id: '1545', label: 'Sport', keywords: ['sport', 'calcio', 'formula 1', 'f1', 'basket', 'tennis', 'ciclismo'] },
  { id: '1487', label: 'Storia', keywords: ['storia', 'history', 'antica', 'medioevo', 'novecento'] },
  { id: '1318', label: 'Tecnologia', keywords: ['tecnologia', 'tech', 'technology', 'informatica', 'ai', 'digitale', 'software'] },
  { id: '1488', label: 'True Crime', keywords: ['true crime', 'crime', 'cronaca', 'cronaca nera', 'giallo', 'misteri', 'omicidi'] },
  { id: '1309', label: 'Cinema e TV', keywords: ['cinema', 'tv', 'film', 'serie tv', 'serie', 'movies'] },
  { id: '1323', label: 'Gaming', keywords: ['gaming', 'videogiochi', 'videogioco', 'giochi', 'games'] },
];

function stripAccents(value: string): string {
  return value
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .trim();
}

function findMatchingCategory(rawQuery: string): { id: string; label: string } | null {
  const q = stripAccents(rawQuery);
  if (!q || q.length < 2) return null;

  for (const cat of CATEGORY_MATCHERS) {
    if (stripAccents(cat.label) === q || cat.keywords.some((kw) => kw === q)) {
      return { id: cat.id, label: cat.label };
    }
  }
  for (const cat of CATEGORY_MATCHERS) {
    if (
      q.length >= 3 &&
      (stripAccents(cat.label).includes(q) ||
        q.includes(stripAccents(cat.label)) ||
        cat.keywords.some((kw) => kw.length >= 3 && (kw.includes(q) || q.includes(kw))))
    ) {
      return { id: cat.id, label: cat.label };
    }
  }
  return null;
}

function normalizeFeedUrlKey(url: string): string {
  const normalized = url
    .trim()
    .toLowerCase()
    .replace(/^https?:\/\//, '')
    .replace(/^www\./, '');
  let end = normalized.length;
  while (end > 0 && normalized.charCodeAt(end - 1) === 47) {
    end--;
  }
  return end === normalized.length ? normalized : normalized.slice(0, end);
}

function normalizeTitleKey(title: string): string {
  return stripAccents(title).replace(/[^a-z0-9]+/g, ' ').trim();
}

function normalizeTitleAuthorKey(title: string, author: string): string {
  return `${normalizeTitleKey(title)}|${normalizeTitleKey(author)}`;
}

function parseTimestamp(raw: unknown): number | undefined {
  if (typeof raw === 'number' && Number.isFinite(raw) && raw > 0) return raw;
  if (typeof raw === 'string' && raw.trim()) {
    const ms = Date.parse(raw.trim());
    if (Number.isFinite(ms) && ms > 0) return ms;
  }
  return undefined;
}

function mapAppleItem(item: any): NormalizedPodcastResult | null {
  const feedUrl = typeof item?.feedUrl === 'string' ? item.feedUrl.trim() : '';
  const title = typeof item?.collectionName === 'string' ? item.collectionName.trim() : '';
  if (!feedUrl || !title || !/^https?:\/\//i.test(feedUrl)) return null;
  const artwork =
    typeof item?.artworkUrl600 === 'string'
      ? item.artworkUrl600
      : typeof item?.artworkUrl100 === 'string'
        ? item.artworkUrl100
        : undefined;
  return {
    id: `apple:${item.collectionId || feedUrl}`,
    title,
    author: typeof item?.artistName === 'string' ? item.artistName.trim() : '',
    feedUrl,
    artworkUrl: artwork && /^https?:\/\//i.test(artwork) ? artwork : undefined,
    episodeCount: typeof item?.trackCount === 'number' ? item.trackCount : undefined,
    genres: Array.isArray(item?.genres)
      ? item.genres.filter((g: unknown): g is string => typeof g === 'string' && g !== 'Podcasts').slice(0, 4)
      : undefined,
    lastReleaseDate: parseTimestamp(item?.releaseDate),
    sources: ['apple'],
  };
}

async function fetchAppleSearchUrl(
  url: string,
  fetchVerifiedExternal: ExternalFetcher,
  signal: AbortSignal
): Promise<NormalizedPodcastResult[]> {
  const res = await fetchVerifiedExternal(
    url,
    {
      Accept: 'application/json',
      'User-Agent': 'Flusso2/1.2 (Podcast Search)',
    },
    signal
  );
  if (res.status < 200 || res.status >= 300) return [];
  const data = JSON.parse(res.body);
  const items = Array.isArray(data?.results) ? data.results : [];
  const out: NormalizedPodcastResult[] = [];
  for (const item of items) {
    const mapped = mapAppleItem(item);
    if (mapped) out.push(mapped);
  }
  return out;
}

async function searchApplePodcasts(
  query: string,
  fetchVerifiedExternal: ExternalFetcher,
  signal: AbortSignal,
  includeGlobal = false
): Promise<NormalizedPodcastResult[]> {
  const encoded = encodeURIComponent(query);
  const itUrl = `https://itunes.apple.com/search?media=podcast&entity=podcast&country=IT&limit=25&term=${encoded}`;
  if (!includeGlobal) {
    return fetchAppleSearchUrl(itUrl, fetchVerifiedExternal, signal);
  }
  const globalUrl = `https://itunes.apple.com/search?media=podcast&entity=podcast&limit=25&term=${encoded}`;
  const [itRes, globalRes] = await Promise.allSettled([
    fetchAppleSearchUrl(itUrl, fetchVerifiedExternal, signal),
    fetchAppleSearchUrl(globalUrl, fetchVerifiedExternal, signal),
  ]);
  const itList = itRes.status === 'fulfilled' ? itRes.value : [];
  const globalList = globalRes.status === 'fulfilled' ? globalRes.value : [];
  return mergeAndDedupe([itList, globalList]);
}

async function searchSpreakerShows(
  query: string,
  fetchVerifiedExternal: ExternalFetcher,
  signal: AbortSignal
): Promise<NormalizedPodcastResult[]> {
  const url = `https://api.spreaker.com/v2/search?type=shows&q=${encodeURIComponent(query)}&limit=25`;
  const res = await fetchVerifiedExternal(
    url,
    {
      Accept: 'application/json',
      'User-Agent': 'Flusso2/1.2 (Podcast Search)',
    },
    signal
  );
  if (res.status < 200 || res.status >= 300) return [];
  const data = JSON.parse(res.body);
  const items = Array.isArray(data?.response?.items) ? data.response.items : [];
  const out: NormalizedPodcastResult[] = [];
  for (const item of items) {
    const showId = item?.show_id;
    const title = typeof item?.title === 'string' ? item.title.trim() : '';
    if (!showId || !title) continue;
    const explicitRss = typeof item?.rss_url === 'string' ? item.rss_url.trim() : '';
    const feedUrl =
      explicitRss && /^https?:\/\//i.test(explicitRss)
        ? explicitRss
        : `https://www.spreaker.com/show/${encodeURIComponent(String(showId))}/episodes/feed`;
    const artwork =
      typeof item?.image_url === 'string'
        ? item.image_url
        : typeof item?.image_original_url === 'string'
          ? item.image_original_url
          : undefined;
    out.push({
      id: `spreaker:${showId}`,
      title,
      author: typeof item?.author?.fullname === 'string'
        ? item.author.fullname.trim()
        : typeof item?.author_name === 'string'
          ? item.author_name.trim()
          : '',
      feedUrl,
      artworkUrl: artwork && /^https?:\/\//i.test(artwork) ? artwork : undefined,
      description: typeof item?.description === 'string' ? item.description.trim() : undefined,
      episodeCount: typeof item?.episodes_count === 'number' ? item.episodes_count : undefined,
      lastReleaseDate: parseTimestamp(item?.last_episode_at || item?.updated_at),
      sources: ['spreaker'],
    });
  }
  return out;
}

async function fetchSpreakerShowById(
  showId: string,
  fetchVerifiedExternal: ExternalFetcher,
  signal: AbortSignal
): Promise<NormalizedPodcastResult | null> {
  try {
    const url = `https://api.spreaker.com/v2/shows/${encodeURIComponent(showId)}`;
    const res = await fetchVerifiedExternal(
      url,
      {
        Accept: 'application/json',
        'User-Agent': 'Flusso2/1.2 (Podcast Resolve)',
      },
      signal
    );
    if (res.status < 200 || res.status >= 300) return null;
    const data = JSON.parse(res.body);
    const item = data?.response?.show;
    const title = typeof item?.title === 'string' ? item.title.trim() : '';
    if (!item || !title) return null;
    const explicitRss = typeof item?.rss_url === 'string' ? item.rss_url.trim() : '';
    const feedUrl =
      explicitRss && /^https?:\/\//i.test(explicitRss)
        ? explicitRss
        : `https://www.spreaker.com/show/${encodeURIComponent(String(showId))}/episodes/feed`;
    const artwork =
      typeof item?.image_url === 'string'
        ? item.image_url
        : typeof item?.image_original_url === 'string'
          ? item.image_original_url
          : undefined;
    return {
      id: `spreaker:${showId}`,
      title,
      author: typeof item?.author?.fullname === 'string'
        ? item.author.fullname.trim()
        : typeof item?.author_name === 'string'
          ? item.author_name.trim()
          : '',
      feedUrl,
      artworkUrl: artwork && /^https?:\/\//i.test(artwork) ? artwork : undefined,
      description: typeof item?.description === 'string' ? item.description.trim() : undefined,
      episodeCount: typeof item?.episodes_count === 'number' ? item.episodes_count : undefined,
      lastReleaseDate: parseTimestamp(item?.last_episode_at || item?.updated_at),
      sources: ['spreaker'],
    };
  } catch {
    return null;
  }
}

function extractUrlHost(url: string): string {
  try {
    return new URL(url.trim()).hostname.toLowerCase().replace(/^www\./, '');
  } catch {
    return '';
  }
}

function pickBestDirectoryMatch(
  params: { title: string; author: string; feedUrl: string },
  candidates: NormalizedPodcastResult[]
): NormalizedPodcastResult | null {
  if (candidates.length === 0) return null;
  const podFeedKey = params.feedUrl ? normalizeFeedUrlKey(params.feedUrl) : '';
  const podHost = params.feedUrl ? extractUrlHost(params.feedUrl) : '';
  const podTitleNorm = normalizeTitleKey(params.title);
  const podAuthorNorm = normalizeTitleKey(params.author);

  const titleFreq = new Map<string, number>();
  for (const c of candidates) {
    const t = normalizeTitleKey(c.title);
    if (t) titleFreq.set(t, (titleFreq.get(t) || 0) + 1);
  }

  let bestItem: NormalizedPodcastResult | null = null;
  let bestScore = 0;
  for (const cand of candidates) {
    const candFeedKey = normalizeFeedUrlKey(cand.feedUrl);
    const candHost = extractUrlHost(cand.feedUrl);
    const candTitleNorm = normalizeTitleKey(cand.title);
    const candAuthorNorm = normalizeTitleKey(cand.author || '');

    const exactFeedMatch = Boolean(podFeedKey && candFeedKey === podFeedKey);
    const exactTitleMatch = Boolean(podTitleNorm && candTitleNorm === podTitleNorm);
    const compatibleAuthor = Boolean(
      podAuthorNorm &&
        candAuthorNorm &&
        (candAuthorNorm === podAuthorNorm ||
          candAuthorNorm.includes(podAuthorNorm) ||
          podAuthorNorm.includes(candAuthorNorm))
    );
    const sameHostMatch = Boolean(podHost && candHost === podHost);

    let score = 0;
    if (exactFeedMatch) score = 1000;
    else if (exactTitleMatch && compatibleAuthor) score = 600;
    else if (exactTitleMatch && sameHostMatch) score = 450;
    else if (
      exactTitleMatch &&
      !podAuthorNorm &&
      podTitleNorm.length >= 6 &&
      (titleFreq.get(candTitleNorm) || 0) === 1
    ) {
      score = 350;
    }

    if (score <= 0) continue;
    if (cand.sources.includes('apple')) score += 40;
    if (exactTitleMatch) score += 20;
    if (cand.artworkUrl) score += 5;

    if (score > bestScore) {
      bestScore = score;
      bestItem = cand;
    }
  }
  return bestItem;
}

function mergeAndDedupe(lists: NormalizedPodcastResult[][]): NormalizedPodcastResult[] {
  const byUrl = new Map<string, NormalizedPodcastResult>();
  const byTitleAuthor = new Map<string, NormalizedPodcastResult>();
  const ordered: NormalizedPodcastResult[] = [];

  for (const list of lists) {
    for (const item of list) {
      const urlKey = normalizeFeedUrlKey(item.feedUrl);
      const taKey = normalizeTitleAuthorKey(item.title, item.author);
      const existing = byUrl.get(urlKey) || (item.title && item.author ? byTitleAuthor.get(taKey) : undefined);
      if (existing) {
        for (const src of item.sources) {
          if (!existing.sources.includes(src)) existing.sources.push(src);
        }
        if (!existing.artworkUrl && item.artworkUrl) existing.artworkUrl = item.artworkUrl;
        if (!existing.description && item.description) existing.description = item.description;
        if (!existing.episodeCount && item.episodeCount) existing.episodeCount = item.episodeCount;
        if ((!existing.genres || existing.genres.length === 0) && item.genres?.length) {
          existing.genres = item.genres;
        }
        if (item.lastReleaseDate && (!existing.lastReleaseDate || item.lastReleaseDate > existing.lastReleaseDate)) {
          existing.lastReleaseDate = item.lastReleaseDate;
        }
      } else {
        const clone: NormalizedPodcastResult = { ...item, sources: [...item.sources] };
        byUrl.set(urlKey, clone);
        if (clone.title && clone.author) byTitleAuthor.set(taKey, clone);
        ordered.push(clone);
      }
    }
  }
  return ordered;
}

function hasWholeWord(text: string, term: string): boolean {
  const escaped = term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return new RegExp(`(?:^|[^a-z0-9])${escaped}(?:$|[^a-z0-9])`, 'i').test(text);
}

function rankSearchResults(
  results: NormalizedPodcastResult[],
  rawQuery: string,
  matchedCategory: { id: string; label: string } | null,
  categoryFeedKeys: Set<string>
): NormalizedPodcastResult[] {
  const qNorm = stripAccents(rawQuery);
  const catLabelNorm = matchedCategory ? stripAccents(matchedCategory.label) : '';

  const scoreItem = (item: NormalizedPodcastResult): { tier: number; subScore: number } => {
    const titleNorm = stripAccents(item.title);
    const descNorm = stripAccents(item.description || '');
    const authorNorm = stripAccents(item.author || '');
    const genresNorm = (item.genres || []).map(stripAccents);
    const feedKey = normalizeFeedUrlKey(item.feedUrl);

    // Tier 0: Query in title
    if (titleNorm === qNorm) return { tier: 0, subScore: 4 };
    if (titleNorm.startsWith(qNorm)) return { tier: 0, subScore: 3 };
    if (hasWholeWord(titleNorm, qNorm)) return { tier: 0, subScore: 2 };
    if (titleNorm.includes(qNorm)) return { tier: 0, subScore: 1 };

    // Tier 1: Matches category (via chart membership OR genre tag matching query/category)
    const genreHit = genresNorm.some(
      (g) => g.includes(qNorm) || (catLabelNorm && g.includes(catLabelNorm))
    );
    if (categoryFeedKeys.has(feedKey) || genreHit) {
      return { tier: 1, subScore: genreHit && categoryFeedKeys.has(feedKey) ? 2 : 1 };
    }

    // Tier 2: Query in description (or author)
    if (hasWholeWord(descNorm, qNorm)) return { tier: 2, subScore: 3 };
    if (descNorm.includes(qNorm)) return { tier: 2, subScore: 2 };
    if (authorNorm.includes(qNorm)) return { tier: 2, subScore: 1 };

    // Tier 3: Other API hits
    return { tier: 3, subScore: item.sources.length };
  };

  return results
    .map((item) => ({ item, ...scoreItem(item) }))
    .sort((a, b) => {
      if (a.tier !== b.tier) return a.tier - b.tier;
      if (a.subScore !== b.subScore) return b.subScore - a.subScore;
      const dateA = a.item.lastReleaseDate || 0;
      const dateB = b.item.lastReleaseDate || 0;
      if (dateA !== dateB) return dateB - dateA;
      return b.item.sources.length - a.item.sources.length;
    })
    .map((x) => x.item);
}

interface NormalizedChapter {
  startTime: number;
  title: string;
  url?: string;
  img?: string;
}

async function fetchAppleCategoryPodcasts(
  genreId: string,
  limit: number,
  fetchVerifiedExternal: ExternalFetcher,
  signal: AbortSignal
): Promise<NormalizedPodcastResult[]> {
  const safeLimit = Math.min(30, Math.max(6, limit));
  const chartUrl = `https://itunes.apple.com/it/rss/toppodcasts/limit=${safeLimit}/genre=${encodeURIComponent(genreId)}/json`;
  const chartRes = await fetchVerifiedExternal(
    chartUrl,
    {
      Accept: 'application/json',
      'User-Agent': 'Flusso2/1.2 (Podcast Categories)',
    },
    signal
  );

  let collectionIds: string[] = [];
  if (chartRes.status >= 200 && chartRes.status < 300) {
    try {
      const chartData = JSON.parse(chartRes.body);
      const rawEntries = chartData?.feed?.entry;
      const entries = Array.isArray(rawEntries) ? rawEntries : rawEntries ? [rawEntries] : [];
      collectionIds = entries
        .map((entry: any) => String(entry?.id?.attributes?.['im:id'] || '').trim())
        .filter((id: string) => /^\d+$/.test(id))
        .slice(0, safeLimit);
    } catch {
      collectionIds = [];
    }
  }

  let items: any[] = [];
  if (collectionIds.length > 0) {
    const lookupUrl = `https://itunes.apple.com/lookup?id=${collectionIds.join(',')}&entity=podcast&country=IT`;
    const lookupRes = await fetchVerifiedExternal(
      lookupUrl,
      {
        Accept: 'application/json',
        'User-Agent': 'Flusso2/1.2 (Podcast Categories)',
      },
      signal
    );
    if (lookupRes.status >= 200 && lookupRes.status < 300) {
      const lookupData = JSON.parse(lookupRes.body);
      items = Array.isArray(lookupData?.results) ? lookupData.results : [];
    }
  }

  if (items.length === 0) {
    const fallbackUrl = `https://itunes.apple.com/search?media=podcast&entity=podcast&country=IT&genreId=${encodeURIComponent(genreId)}&limit=${safeLimit}&term=podcast`;
    const fbRes = await fetchVerifiedExternal(
      fallbackUrl,
      {
        Accept: 'application/json',
        'User-Agent': 'Flusso2/1.2 (Podcast Categories)',
      },
      signal
    );
    if (fbRes.status >= 200 && fbRes.status < 300) {
      const fbData = JSON.parse(fbRes.body);
      items = Array.isArray(fbData?.results) ? fbData.results : [];
    }
  }

  const byId = new Map<string, NormalizedPodcastResult>();
  for (const item of items) {
    const mapped = mapAppleItem(item);
    if (!mapped) continue;
    const idStr = String(item.collectionId || item.feedUrl);
    byId.set(idStr, mapped);
  }

  if (collectionIds.length > 0) {
    const ordered: NormalizedPodcastResult[] = [];
    for (const id of collectionIds) {
      const hit = byId.get(id);
      if (hit) {
        ordered.push(hit);
        byId.delete(id);
      }
    }
    return [...ordered, ...Array.from(byId.values())];
  }

  return Array.from(byId.values());
}

/**
 * Isolated Podcast Phase 1 & 2 routes:
 * - GET /api/podcasts/search (Apple Podcasts + Spreaker unified search + category ranking)
 * - GET /api/podcasts/category (Apple Podcasts top charts by genre)
 * - GET /api/podcasts/related (Similar podcasts based on primary genre / keywords)
 * - GET /api/podcasts/chapters (Podcasting 2.0 JSON chapters proxy via SSRF-safe fetcher)
 * Delete this file and its 2-line mount in server.ts to remove atomically.
 */
export function registerPodcastRoutes(
  app: Express,
  rateLimiter: RequestHandler,
  fetchVerifiedExternal: ExternalFetcher
) {
  app.get('/api/podcasts/search', rateLimiter, async (req, res) => {
    const rawQuery = typeof req.query.q === 'string' ? req.query.q.trim() : '';
    if (rawQuery.length < 2) {
      res.status(400).json({ error: 'Query must be at least 2 characters' });
      return;
    }
    const query = rawQuery.slice(0, 120);
    const matchedCategory = findMatchingCategory(query);

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 9500);

    try {
      const [appleRes, spreakerRes, categoryRes] = await Promise.allSettled([
        searchApplePodcasts(query, fetchVerifiedExternal, controller.signal),
        searchSpreakerShows(query, fetchVerifiedExternal, controller.signal),
        matchedCategory
          ? fetchAppleCategoryPodcasts(matchedCategory.id, 24, fetchVerifiedExternal, controller.signal)
          : Promise.resolve([] as NormalizedPodcastResult[]),
      ]);

      const appleItems = appleRes.status === 'fulfilled' ? appleRes.value : [];
      const spreakerItems = spreakerRes.status === 'fulfilled' ? spreakerRes.value : [];
      const categoryItems = categoryRes.status === 'fulfilled' ? categoryRes.value : [];
      const categoryFeedKeys = new Set(categoryItems.map((i) => normalizeFeedUrlKey(i.feedUrl)));

      const merged = mergeAndDedupe([appleItems, spreakerItems, categoryItems]);
      const results = rankSearchResults(merged, query, matchedCategory, categoryFeedKeys);

      res.json({
        results,
        matchedCategory,
        sources: {
          apple: appleRes.status === 'fulfilled' ? 'ok' : 'error',
          spreaker: spreakerRes.status === 'fulfilled' ? 'ok' : 'error',
        },
      });
    } catch (err: any) {
      res.status(502).json({ error: err?.message || 'Podcast search failed' });
    } finally {
      clearTimeout(timeout);
    }
  });

  app.get('/api/podcasts/resolve', rateLimiter, async (req, res) => {
    const title = typeof req.query.title === 'string' ? req.query.title.trim().slice(0, 140) : '';
    const author = typeof req.query.author === 'string' ? req.query.author.trim().slice(0, 100) : '';
    const feedUrl = typeof req.query.feedUrl === 'string' ? req.query.feedUrl.trim().slice(0, 500) : '';
    if (!title && !feedUrl) {
      res.json({ match: null });
      return;
    }

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 9000);

    try {
      const spreakerIdMatch = feedUrl.match(/spreaker\.com\/show\/(\d+)/i);
      const spreakerDirectPromise = spreakerIdMatch?.[1]
        ? fetchSpreakerShowById(spreakerIdMatch[1], fetchVerifiedExternal, controller.signal)
        : Promise.resolve(null);

      const candidates: NormalizedPodcastResult[] = [];
      if (title.length >= 2 && !/^https?:\/\//i.test(title)) {
        const [appleRes, spreakerRes] = await Promise.allSettled([
          searchApplePodcasts(title, fetchVerifiedExternal, controller.signal, true),
          searchSpreakerShows(title, fetchVerifiedExternal, controller.signal),
        ]);
        if (appleRes.status === 'fulfilled') candidates.push(...appleRes.value);
        if (spreakerRes.status === 'fulfilled') candidates.push(...spreakerRes.value);
      }

      const spreakerDirect = await spreakerDirectPromise;
      if (spreakerDirect) candidates.push(spreakerDirect);

      let merged = mergeAndDedupe([candidates]);
      const podFeedKey = feedUrl ? normalizeFeedUrlKey(feedUrl) : '';
      const hasExactFeed = Boolean(podFeedKey && merged.some((c) => normalizeFeedUrlKey(c.feedUrl) === podFeedKey));

      if (
        !hasExactFeed &&
        author.length >= 2 &&
        author.toLowerCase() !== title.toLowerCase() &&
        !/^https?:\/\//i.test(author)
      ) {
        const [apple2, spreaker2] = await Promise.allSettled([
          searchApplePodcasts(author, fetchVerifiedExternal, controller.signal, true),
          searchSpreakerShows(author, fetchVerifiedExternal, controller.signal),
        ]);
        merged = mergeAndDedupe([
          merged,
          apple2.status === 'fulfilled' ? apple2.value : [],
          spreaker2.status === 'fulfilled' ? spreaker2.value : [],
        ]);
      }

      const match = pickBestDirectoryMatch({ title, author, feedUrl }, merged);
      res.json({ match });
    } catch {
      res.json({ match: null });
    } finally {
      clearTimeout(timeout);
    }
  });

  app.get('/api/podcasts/category', rateLimiter, async (req, res) => {
    const genreId = typeof req.query.genreId === 'string' ? req.query.genreId.trim() : '';
    if (!/^\d{3,6}$/.test(genreId)) {
      res.status(400).json({ error: 'Invalid genreId' });
      return;
    }
    const limitRaw = Number(req.query.limit);
    const limit = Number.isFinite(limitRaw) ? limitRaw : 18;

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 9000);

    try {
      const results = await fetchAppleCategoryPodcasts(
        genreId,
        limit,
        fetchVerifiedExternal,
        controller.signal
      );
      res.json({ results });
    } catch (err: any) {
      res.status(502).json({ error: err?.message || 'Podcast category fetch failed' });
    } finally {
      clearTimeout(timeout);
    }
  });

  app.get('/api/podcasts/related', rateLimiter, async (req, res) => {
    const title = typeof req.query.title === 'string' ? req.query.title.trim().slice(0, 120) : '';
    const author = typeof req.query.author === 'string' ? req.query.author.trim().slice(0, 80) : '';
    const feedUrl = typeof req.query.feedUrl === 'string' ? req.query.feedUrl.trim() : '';
    const genreHint = typeof req.query.genre === 'string' ? req.query.genre.trim().slice(0, 60) : '';
    if (!title && !genreHint) {
      res.json({ results: [] });
      return;
    }

    const excludeFeedKey = feedUrl ? normalizeFeedUrlKey(feedUrl) : '';
    const excludeTitleKey = title ? normalizeTitleKey(title) : '';

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 9000);

    try {
      let targetGenreId: string | null = null;
      let fallbackTerm = genreHint || '';

      if (title) {
        const lookupUrl = `https://itunes.apple.com/search?media=podcast&entity=podcast&country=IT&limit=5&term=${encodeURIComponent(title)}`;
        const lookupRes = await fetchVerifiedExternal(
          lookupUrl,
          { Accept: 'application/json', 'User-Agent': 'Flusso2/1.2 (Podcast Related)' },
          controller.signal
        );
        if (lookupRes.status >= 200 && lookupRes.status < 300) {
          const data = JSON.parse(lookupRes.body);
          const items = Array.isArray(data?.results) ? data.results : [];
          const best =
            items.find((it: any) => excludeFeedKey && typeof it?.feedUrl === 'string' && normalizeFeedUrlKey(it.feedUrl) === excludeFeedKey) ||
            items.find((it: any) => excludeTitleKey && typeof it?.collectionName === 'string' && normalizeTitleKey(it.collectionName) === excludeTitleKey) ||
            items[0];
          if (best) {
            if (typeof best.primaryGenreId === 'number' && best.primaryGenreId > 0) {
              targetGenreId = String(best.primaryGenreId);
            } else if (typeof best.genreIds?.[0] === 'string' && /^\d+$/.test(best.genreIds[0])) {
              targetGenreId = best.genreIds[0];
            }
            if (!fallbackTerm && typeof best.primaryGenreName === 'string') {
              fallbackTerm = best.primaryGenreName;
            }
          }
        }
      }

      if (!targetGenreId && genreHint) {
        targetGenreId = findMatchingCategory(genreHint)?.id || null;
      }

      const [catRes, kwRes] = await Promise.allSettled([
        targetGenreId
          ? fetchAppleCategoryPodcasts(targetGenreId, 16, fetchVerifiedExternal, controller.signal)
          : Promise.resolve([] as NormalizedPodcastResult[]),
        author || fallbackTerm
          ? searchApplePodcasts(fallbackTerm || author, fetchVerifiedExternal, controller.signal)
          : Promise.resolve([] as NormalizedPodcastResult[]),
      ]);

      const combined = mergeAndDedupe([
        catRes.status === 'fulfilled' ? catRes.value : [],
        kwRes.status === 'fulfilled' ? kwRes.value : [],
      ]).filter((item) => {
        if (excludeFeedKey && normalizeFeedUrlKey(item.feedUrl) === excludeFeedKey) return false;
        if (excludeTitleKey && normalizeTitleKey(item.title) === excludeTitleKey) return false;
        return true;
      });

      res.json({ results: combined.slice(0, 9) });
    } catch (err: any) {
      res.status(502).json({ error: err?.message || 'Related podcasts fetch failed' });
    } finally {
      clearTimeout(timeout);
    }
  });

  app.get('/api/podcasts/chapters', rateLimiter, async (req, res) => {
    const rawUrl = typeof req.query.url === 'string' ? req.query.url.trim() : '';
    if (!rawUrl || !/^https?:\/\//i.test(rawUrl)) {
      res.status(400).json({ error: 'Invalid chapters URL' });
      return;
    }

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 8000);

    try {
      const upstream = await fetchVerifiedExternal(
        rawUrl,
        {
          Accept: 'application/json+chapters, application/json, text/plain;q=0.5',
          'User-Agent': 'Flusso2/1.2 (Podcast Chapters)',
        },
        controller.signal
      );
      if (upstream.status < 200 || upstream.status >= 300) {
        res.status(502).json({ error: `Chapters fetch failed (HTTP ${upstream.status})` });
        return;
      }
      const data = JSON.parse(upstream.body);
      const rawChapters = Array.isArray(data?.chapters) ? data.chapters : [];
      const chapters: NormalizedChapter[] = [];
      for (const ch of rawChapters) {
        const start = typeof ch?.startTime === 'number' && Number.isFinite(ch.startTime) ? Math.max(0, ch.startTime) : NaN;
        const title = typeof ch?.title === 'string' ? ch.title.trim() : '';
        if (!Number.isFinite(start) || !title) continue;
        const chUrl = typeof ch?.url === 'string' && /^https?:\/\//i.test(ch.url.trim()) ? ch.url.trim() : undefined;
        const chImg = typeof ch?.img === 'string' && /^https?:\/\//i.test(ch.img.trim()) ? ch.img.trim() : undefined;
        chapters.push({ startTime: start, title, url: chUrl, img: chImg });
      }
      chapters.sort((a, b) => a.startTime - b.startTime);
      res.json({ chapters });
    } catch (err: any) {
      res.status(502).json({ error: err?.message || 'Failed to parse chapters JSON' });
    } finally {
      clearTimeout(timeout);
    }
  });
}
