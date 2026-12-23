import { RedditComment, RedditPost, RedditSort, Subreddit } from '../types';
import { decodeHtmlEntities, getSafeUrl, proxyFetch } from './rssEngine';
import { normalizeImageSignature, sanitizeArticleHtml, stripCoverImageFromHtml } from '../utils/articleExtractor';

const MAX_COMMENTS_CACHE = 50;
const commentsCache = new Map<string, { comments: RedditComment[]; score?: number; numComments?: number }>();

function setCommentsCache(permalink: string, result: { comments: RedditComment[]; score?: number; numComments?: number }) {
  if (commentsCache.size >= MAX_COMMENTS_CACHE) {
    const oldestKey = commentsCache.keys().next().value;
    if (oldestKey) commentsCache.delete(oldestKey);
  }
  commentsCache.set(permalink, result);
}

function parseHttpUrl(rawUrl: string): URL | null {
  try {
    const parsed = new URL(rawUrl);
    return parsed.protocol === 'http:' || parsed.protocol === 'https:' ? parsed : null;
  } catch {
    return null;
  }
}

function isHostOrSubdomain(hostname: string, rootDomain: string): boolean {
  const h = hostname.toLowerCase();
  return h === rootDomain || h.endsWith(`.${rootDomain}`);
}

async function redditFetch(url: string, signal?: AbortSignal): Promise<{ body: string }> {
  const parsed = parseHttpUrl(url);
  const host = parsed?.hostname.toLowerCase() ?? '';
  const isRedditHost = isHostOrSubdomain(host, 'reddit.com');
  const tryDirectFirst =
    Boolean(parsed?.pathname.toLowerCase().endsWith('.json')) ||
    host === 'arctic-shift.photon-reddit.com' ||
    host === 'api.rss2json.com';

  if (tryDirectFirst) {
    try {
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), 3500);
      const onAbort = () => controller.abort();
      signal?.addEventListener('abort', onAbort, { once: true });
      const direct = await fetch(url, { signal: controller.signal });
      clearTimeout(timeout);
      signal?.removeEventListener('abort', onAbort);
      if (direct.ok) {
        const body = await direct.text();
        const trimmed = body.trimStart();
        if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
          return { body };
        }
      }
      if (isRedditHost && (direct.status === 403 || direct.status === 429)) {
        throw new Error(`Reddit direct HTTP ${direct.status}`);
      }
    } catch {
      if (signal?.aborted) throw new Error('Aborted');
      if (isRedditHost) {
        // Skip slow proxy call on known datacenter-blocked Reddit hosts unless called explicitly
      }
    }
  }
  return proxyFetch(url, undefined, undefined, signal);
}

function parseJsonSafe(raw: string): any | null {
  const trimmed = raw.trim();
  const firstBrace = trimmed.indexOf('{');
  const firstBracket = trimmed.indexOf('[');
  let start = -1;
  if (firstBrace !== -1 && (firstBracket === -1 || firstBrace < firstBracket)) start = firstBrace;
  else if (firstBracket !== -1) start = firstBracket;
  if (start === -1) return null;
  try {
    return JSON.parse(trimmed.slice(start));
  } catch {
    return null;
  }
}

function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function markdownToSimpleHtml(md: string): string {
  if (!md || !md.trim()) return '';
  let text = escapeHtml(md.trim());
  text = text.replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
  text = text.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
  text = text.replace(/`([^`]+)`/g, '<code>$1</code>');
  const blocks = text.split(/\n{2,}/);
  return blocks
    .map((block) => {
      const trimmed = block.trim();
      if (!trimmed) return '';
      if (trimmed.startsWith('&gt;')) {
        return `<blockquote>${trimmed.replace(/^&gt;\s?/gm, '').replace(/\n/g, '<br/>')}</blockquote>`;
      }
      return `<p>${trimmed.replace(/\n/g, '<br/>')}</p>`;
    })
    .filter(Boolean)
    .join('');
}

export async function resolveSubreddit(rawInput: string): Promise<Subreddit> {
  let clean = rawInput.trim();
  if (/reddit\.com\/r\//i.test(clean)) {
    clean = clean.split(/reddit\.com\/r\//i)[1].split('/')[0];
  } else if (/^r\//i.test(clean)) {
    clean = clean.slice(2);
  }
  clean = clean.replace(/[^a-zA-Z0-9_]/g, '');
  if (!clean) throw new Error('Nome subreddit non valido');

  let displayName = clean;
  let iconUrl: string | undefined;
  let id = `sub_${clean.toLowerCase()}`;

  for (const aboutUrl of [
    `https://www.reddit.com/r/${clean}/about.json`,
    `https://arctic-shift.photon-reddit.com/api/subreddits/search?subreddit=${encodeURIComponent(clean)}&limit=1`,
  ]) {
    try {
      const res = await redditFetch(aboutUrl);
      const parsed = parseJsonSafe(res.body);
      const subData = Array.isArray(parsed?.data) ? parsed.data[0] : parsed?.data;
      if (subData) {
        displayName = subData.display_name || clean;
        id = subData.name || id;
        const rawIcon = decodeHtmlEntities(subData.community_icon || subData.icon_img || '');
        if (rawIcon.startsWith('http')) iconUrl = getSafeUrl(rawIcon) || undefined;
        break;
      }
    } catch {
      // try next
    }
  }

  return {
    id,
    name: displayName,
    iconUrl,
    addedAt: Date.now(),
  };
}

function extractPostImage(post: any): string | undefined {
  let raw: string | undefined;
  if (post.preview?.images?.[0]?.source?.url) {
    raw = post.preview.images[0].source.url;
  } else if (post.url && /\.(jpg|jpeg|png|gif|webp)(\?.*)?$/i.test(post.url)) {
    raw = post.url;
  } else if (post.thumbnail && post.thumbnail.startsWith('http')) {
    raw = post.thumbnail;
  }
  return raw ? getSafeUrl(decodeHtmlEntities(raw)) || undefined : undefined;
}

export function cleanRedditSelftextHtml(
  rawHtml: string | undefined,
  baseUrl: string,
  heroImageUrl?: string,
  postUrl?: string
): string {
  if (!rawHtml || !rawHtml.trim()) return '';

  let working = rawHtml.replace(/<!--\s*SC_(?:OFF|ON)\s*-->/gi, '');
  try {
    const doc = new DOMParser().parseFromString(working, 'text/html');

    // Remove Reddit Atom feed wrapper tables ("submitted by /u/... [link] [comments]")
    Array.from(doc.body.querySelectorAll('table')).forEach((table) => {
      const txt = (table.textContent || '').replace(/\s+/g, ' ').trim();
      const hasRedditMeta =
        /\bsubmitted by\b/i.test(txt) ||
        /\[\s*comments\s*\]/i.test(txt) ||
        Boolean(table.querySelector('a[href*="/user/"]'));
      if (hasRedditMeta) {
        const mdBlocks = Array.from(table.querySelectorAll('.md'));
        if (mdBlocks.length > 0 && table.parentNode) {
          mdBlocks.forEach((md) => table.parentNode!.insertBefore(md, table));
        }
        table.remove();
      }
    });

    // Remove trailing RSS feed boilerplate links like "Comments", "[comments]", "[link]"
    Array.from(doc.body.querySelectorAll('a')).forEach((a) => {
      const href = a.getAttribute('href') || '';
      const txt = (a.textContent || '').replace(/\s+/g, ' ').trim();
      const isRssMetaLink =
        /^(?:\[?\s*comments?\s*\]?|\[?\s*link\s*\]?)$/i.test(txt) &&
        (/reddit\.com\/r\/[^/]+\/comments\//i.test(href) || !postUrl || href === postUrl);
      if (isRssMetaLink) {
        a.remove();
      }
    });

    // Remove duplicate anchors/links that point directly to the already displayed hero image
    const coverCandidates = [heroImageUrl, postUrl].filter((u): u is string => Boolean(u && u.trim()));
    const coverSigs = coverCandidates.map((u) => normalizeImageSignature(u));
    const isHeroMatch = (candidate?: string | null): boolean => {
      if (!candidate || !candidate.trim()) return false;
      const sig = normalizeImageSignature(candidate);
      return coverSigs.some(
        (cov) =>
          cov.exact === sig.exact ||
          (cov.pathKey && cov.pathKey === sig.pathKey) ||
          (cov.fileStem && cov.fileStem === sig.fileStem)
      );
    };

    if (coverSigs.length > 0) {
      Array.from(doc.body.querySelectorAll('img')).forEach((img) => {
        const src = img.getAttribute('src') || img.getAttribute('data-src') || '';
        if (!src || isHeroMatch(src)) {
          const anchor = img.closest('a');
          img.remove();
          if (anchor && !anchor.querySelector('img') && !(anchor.textContent || '').trim()) {
            anchor.remove();
          }
        }
      });

      Array.from(doc.body.querySelectorAll('a')).forEach((a) => {
        const href = a.getAttribute('href') || '';
        if (!isHeroMatch(href)) return;
        const txt = (a.textContent || '').replace(/\s+/g, ' ').trim();
        const isUrlOrImageLabel =
          !txt ||
          /^https?:\/\//i.test(txt) ||
          isHeroMatch(txt) ||
          /\.(jpg|jpeg|png|gif|webp)$/i.test(txt);
        if (isUrlOrImageLabel && !a.querySelector('img')) {
          a.remove();
        }
      });
    }

    working = doc.body.innerHTML;
  } catch {
    // keep working
  }

  const sanitized = sanitizeArticleHtml(working, baseUrl);
  const deduped = stripCoverImageFromHtml(sanitized, [heroImageUrl, postUrl]);
  return deduped
    .replace(/^(?:\s*<br\s*\/?>)+|(?:\s*<br\s*\/?>)+$/gi, '')
    .trim();
}

function mapRawRedditPost(p: any, subreddit: Subreddit): RedditPost {
  const originalId = String(p.id || p.name || crypto.randomUUID().slice(0, 10));
  const permalink = p.permalink || `/r/${subreddit.name}/comments/${originalId}/`;
  const imageUrl = extractPostImage(p);
  const safePostUrl = getSafeUrl(p.url) || `https://www.reddit.com${permalink}`;
  const rawSelftextHtml = p.selftext_html
    ? decodeHtmlEntities(p.selftext_html)
    : typeof p.selftext === 'string' && p.selftext.trim()
      ? markdownToSimpleHtml(p.selftext)
      : undefined;
  const selftextHtml = rawSelftextHtml
    ? cleanRedditSelftextHtml(rawSelftextHtml, `https://www.reddit.com${permalink}`, imageUrl, safePostUrl) || undefined
    : undefined;

  return {
    id: `${p.subreddit || subreddit.name}/${originalId}`,
    originalId,
    subredditId: p.subreddit_id || subreddit.id,
    subredditName: p.subreddit || subreddit.name,
    title: decodeHtmlEntities(p.title || ''),
    author: p.author || 'reddit_user',
    url: safePostUrl,
    permalink,
    score: typeof p.score === 'number' ? p.score : typeof p.ups === 'number' ? p.ups : 1,
    numComments: typeof p.num_comments === 'number' ? p.num_comments : 0,
    createdUtc: (p.created_utc || Date.now() / 1000) * 1000,
    selftextHtml,
    imageUrl,
    isRead: 0,
    isFavorite: 0,
  };
}

function parseOldRedditHtmlListing(html: string, subreddit: Subreddit): { posts: RedditPost[]; after?: string } {
  const doc = new DOMParser().parseFromString(html, 'text/html');
  const things = Array.from(doc.querySelectorAll('#siteTable .thing.link[data-fullname^="t3_"]'));
  const posts: RedditPost[] = [];
  let lastFullname: string | undefined;

  for (const el of things) {
    const fullname = el.getAttribute('data-fullname') || '';
    lastFullname = fullname;
    const originalId = fullname.replace(/^t3_/, '');
    const subName = el.getAttribute('data-subreddit') || subreddit.name;
    const title = el.querySelector('a.title')?.textContent?.trim();
    if (!title) continue;

    const permalink = el.getAttribute('data-permalink') || `/r/${subName}/comments/${originalId}/`;
    const outboundUrl = el.getAttribute('data-url') || `https://old.reddit.com${permalink}`;
    const author = el.getAttribute('data-author') || 'reddit_user';
    const score = Math.max(1, parseInt(el.getAttribute('data-score') || '1', 10) || 1);
    const numComments = Math.max(0, parseInt(el.getAttribute('data-comments-count') || '0', 10) || 0);
    const createdUtc = parseInt(el.getAttribute('data-timestamp') || '', 10) || Date.now();

    let imageUrl: string | undefined;
    const thumbSrc = el.querySelector('a.thumbnail img')?.getAttribute('src') || '';
    if (thumbSrc && !/^(self|default|nsfw|spoiler|image)$/i.test(thumbSrc)) {
      imageUrl = thumbSrc.startsWith('//') ? `https:${thumbSrc}` : thumbSrc;
    } else if (/\.(jpg|jpeg|png|gif|webp)(\?.*)?$/i.test(outboundUrl)) {
      imageUrl = outboundUrl;
    }

    posts.push({
      id: `${subName}/${originalId}`,
      originalId,
      subredditId: subreddit.id,
      subredditName: subName,
      title,
      author,
      url: getSafeUrl(outboundUrl) || `https://www.reddit.com${permalink}`,
      permalink,
      score,
      numComments,
      createdUtc,
      imageUrl: imageUrl ? getSafeUrl(decodeHtmlEntities(imageUrl)) || undefined : undefined,
      isRead: 0,
      isFavorite: 0,
    });
  }

  let after = lastFullname;
  const nextHref = doc.querySelector('span.next-button a')?.getAttribute('href');
  if (nextHref) {
    try {
      const nextAfter = new URL(nextHref, 'https://old.reddit.com').searchParams.get('after');
      if (nextAfter) after = nextAfter;
    } catch {
      // ignore
    }
  }

  return { posts, after };
}

function parseRedditAtom(xml: string, subreddit: Subreddit): RedditPost[] {
  const doc = new DOMParser().parseFromString(xml.replace(/^\uFEFF/, '').trim(), 'application/xml');
  const entries = Array.from(doc.querySelectorAll('entry'));
  return entries.map((entry) => {
    const rawId = entry.querySelector('id')?.textContent || '';
    const postIdMatch = rawId.match(/t3_([a-zA-Z0-9_]+)/);
    const originalId = postIdMatch?.[1] || crypto.randomUUID().slice(0, 10);
    const title = decodeHtmlEntities(entry.querySelector('title')?.textContent || 'Reddit Post');
    const link = entry.querySelector('link')?.getAttribute('href') || '';
    let permalink = `/r/${subreddit.name}/comments/${originalId}/`;
    try {
      permalink = new URL(link).pathname;
    } catch {
      // keep default
    }
    const author = (entry.querySelector('author > name')?.textContent || 'reddit_user').replace(/^\/?u\//, '');
    const dateStr = entry.querySelector('updated')?.textContent || entry.querySelector('published')?.textContent;
    const createdUtc = dateStr ? new Date(dateStr).getTime() || Date.now() : Date.now();
    const contentHtml = entry.querySelector('content')?.textContent || '';
    const thumb = entry.getElementsByTagNameNS('*', 'thumbnail')[0]?.getAttribute('url');
    let imageUrl = thumb ? getSafeUrl(decodeHtmlEntities(thumb)) || undefined : undefined;
    let outboundUrl = getSafeUrl(link) || `https://www.reddit.com${permalink}`;

    if (contentHtml) {
      try {
        const htmlDoc = new DOMParser().parseFromString(contentHtml, 'text/html');
        const bodyImg = htmlDoc.querySelector('img')?.getAttribute('src');
        const safeBodyImg = bodyImg ? getSafeUrl(decodeHtmlEntities(bodyImg)) : '';
        if (safeBodyImg && (!imageUrl || /width=(?:108|140)\b/i.test(imageUrl))) {
          imageUrl = safeBodyImg;
        }
        const linkAnchor = Array.from(htmlDoc.querySelectorAll('a')).find(
          (a) => /^\[\s*link\s*\]$/i.test((a.textContent || '').trim())
        );
        const safeOutbound = linkAnchor?.getAttribute('href') ? getSafeUrl(linkAnchor.getAttribute('href')!) : '';
        if (safeOutbound) outboundUrl = safeOutbound;
      } catch {
        // ignore HTML inspection errors
      }
    }

    const cleanedBody = contentHtml
      ? cleanRedditSelftextHtml(contentHtml, `https://www.reddit.com${permalink}`, imageUrl, outboundUrl) || undefined
      : undefined;

    return {
      id: `${subreddit.name}/${originalId}`,
      originalId,
      subredditId: subreddit.id,
      subredditName: subreddit.name,
      title,
      author,
      url: outboundUrl,
      permalink,
      score: 1,
      numComments: 0,
      createdUtc,
      selftextHtml: cleanedBody,
      imageUrl,
      isRead: 0,
      isFavorite: 0,
    };
  });
}

async function fetchViaRss2Json(
  subreddit: Subreddit,
  sort: RedditSort,
  signal?: AbortSignal
): Promise<RedditPost[]> {
  const rssTarget = `https://www.reddit.com/r/${subreddit.name}/${sort}.rss`;
  const url = `https://api.rss2json.com/v1/api.json?rss_url=${encodeURIComponent(rssTarget)}`;
  const res = await redditFetch(url, signal);
  const parsed = parseJsonSafe(res.body);
  const items = parsed?.items;
  if (!Array.isArray(items) || items.length === 0) return [];

  return items.map((item: any) => {
    const rawGuid = String(item.guid || item.link || '');
    const idMatch = rawGuid.match(/t3_([a-zA-Z0-9_]+)/) || String(item.link || '').match(/\/comments\/([a-zA-Z0-9_]+)/);
    const originalId = idMatch?.[1] || crypto.randomUUID().slice(0, 10);
    const link = String(item.link || '');
    let permalink = `/r/${subreddit.name}/comments/${originalId}/`;
    try {
      permalink = new URL(link).pathname;
    } catch {
      // keep default
    }
    const rawAuthor = String(item.author || 'reddit_user').replace(/^\/?u\//, '').trim();
    const pubMs = item.pubDate ? new Date(`${String(item.pubDate).replace(' ', 'T')}Z`).getTime() || Date.now() : Date.now();
    const rawThumb = decodeHtmlEntities(item.thumbnail || item.enclosure?.thumbnail || item.enclosure?.link || '');
    const imageUrl = rawThumb.startsWith('http') ? getSafeUrl(rawThumb) || undefined : undefined;
    const score = typeof item.stats?.likes === 'number' ? item.stats.likes : 1;
    const numComments = typeof item.stats?.comments === 'number' ? item.stats.comments : 0;
    const safePostUrl = getSafeUrl(link) || `https://www.reddit.com${permalink}`;
    const rawBody = item.content || item.description || undefined;
    const selftextHtml = rawBody
      ? cleanRedditSelftextHtml(rawBody, `https://www.reddit.com${permalink}`, imageUrl, safePostUrl) || undefined
      : undefined;

    return {
      id: `${subreddit.name}/${originalId}`,
      originalId,
      subredditId: subreddit.id,
      subredditName: subreddit.name,
      title: decodeHtmlEntities(item.title || 'Reddit Post'),
      author: rawAuthor || 'reddit_user',
      url: safePostUrl,
      permalink,
      score,
      numComments,
      createdUtc: pubMs,
      selftextHtml,
      imageUrl,
      isRead: 0,
      isFavorite: 0,
    };
  });
}

async function fetchViaArcticShift(
  subreddit: Subreddit,
  sort: RedditSort,
  after?: string,
  signal?: AbortSignal
): Promise<{ posts: RedditPost[]; after?: string }> {
  const beforeEpoch = after?.startsWith('epoch:') ? after.slice(6) : undefined;
  const limit = sort === 'hot' && !beforeEpoch ? 40 : 25;
  const url = `https://arctic-shift.photon-reddit.com/api/posts/search?subreddit=${encodeURIComponent(subreddit.name)}&limit=${limit}&sort=desc${beforeEpoch ? `&before=${beforeEpoch}` : ''}`;

  const res = await redditFetch(url, signal);
  const parsed = parseJsonSafe(res.body);
  const rows = parsed?.data;
  if (!Array.isArray(rows) || rows.length === 0) return { posts: [] };

  let posts = rows.map((row: any) => mapRawRedditPost(row, subreddit));
  if (sort === 'hot') {
    posts = [...posts].sort((a, b) => b.score + b.numComments * 2 - (a.score + a.numComments * 2));
  }
  const minCreatedSec = rows.reduce((min: number, r: any) => {
    const t = typeof r.created_utc === 'number' ? r.created_utc : min;
    return t < min ? t : min;
  }, Math.floor(Date.now() / 1000));

  return {
    posts,
    after: minCreatedSec > 0 ? `epoch:${minCreatedSec}` : undefined,
  };
}

export async function fetchSubredditPosts(
  subreddit: Subreddit,
  sort: RedditSort = 'new',
  after?: string,
  signal?: AbortSignal
): Promise<{ posts: RedditPost[]; after?: string }> {
  const isEpochCursor = Boolean(after?.startsWith('epoch:'));

  // 1. Native Reddit JSON endpoint (fast direct CORS check on www.reddit.com)
  if (!isEpochCursor) {
    const cursor = after ? (after.startsWith('t3_') ? after : `t3_${after}`) : undefined;
    try {
      const directUrl = `https://www.reddit.com/r/${subreddit.name}/${sort}.json?limit=25&raw_json=1${cursor ? `&after=${cursor}` : ''}`;
      const res = await redditFetch(directUrl, signal);
      const parsed = parseJsonSafe(res.body);
      const children = parsed?.data?.children;
      if (Array.isArray(children) && children.length > 0) {
        const posts: RedditPost[] = children.map((c: any) => mapRawRedditPost(c.data, subreddit));
        return { posts, after: parsed.data.after || undefined };
      }
    } catch {
      if (signal?.aborted) return { posts: [] };
    }

    // 2. RSS2JSON bridge for hot/new Reddit RSS (fast, reliable, includes likes + comments stats!)
    if (!cursor) {
      try {
        const bridgePosts = await fetchViaRss2Json(subreddit, sort, signal);
        if (bridgePosts.length > 0) {
          const minSec = Math.floor(
            bridgePosts.reduce((min, p) => (p.createdUtc < min ? p.createdUtc : min), Date.now()) / 1000
          );
          return { posts: bridgePosts, after: `epoch:${minSec}` };
        }
      } catch {
        if (signal?.aborted) return { posts: [] };
      }
    }

    // 3. Direct Reddit Atom RSS feed
    try {
      const rssUrl = `https://www.reddit.com/r/${subreddit.name}/${sort}.rss?limit=25${cursor ? `&after=${cursor}` : ''}`;
      const res = await redditFetch(rssUrl, signal);
      if (res.body.includes('<entry')) {
        const rawPosts = parseRedditAtom(res.body, subreddit);
        if (rawPosts.length > 0) return { posts: rawPosts };
      }
    } catch {
      if (signal?.aborted) return { posts: [] };
    }

    // 4. old.reddit.com HTML listing fallback
    try {
      const htmlUrl = `https://old.reddit.com/r/${subreddit.name}/${sort}/${cursor ? `?after=${cursor}` : ''}`;
      const res = await redditFetch(htmlUrl, signal);
      if (/data-fullname=["']t3_/i.test(res.body)) {
        const parsed = parseOldRedditHtmlListing(res.body, subreddit);
        if (parsed.posts.length > 0) return parsed;
      }
    } catch {
      if (signal?.aborted) return { posts: [] };
    }
  }

  // 5. Arctic Shift full JSON mirror (works everywhere incl. cloud preview & pagination)
  try {
    const arcticRes = await fetchViaArcticShift(subreddit, sort, after, signal);
    if (arcticRes.posts.length > 0) return arcticRes;
  } catch {
    if (signal?.aborted) return { posts: [] };
  }

  throw new Error(`Impossibile caricare i post per r/${subreddit.name}`);
}

function extractCommentMedia(data: any): string[] {
  const urls = new Set<string>();
  if (data.media_metadata) {
    Object.values(data.media_metadata).forEach((item: any) => {
      if (item?.status === 'valid') {
        const candidate = item.s?.u || item.s?.gif;
        if (candidate) {
          const safe = getSafeUrl(decodeHtmlEntities(candidate));
          if (safe) urls.add(safe);
        }
      }
    });
  }
  const bodyText = data.body || '';
  const directRe = /https?:\/\/\S+?\.(?:png|jpg|jpeg|gif|webp)(?:\?\S+)?/gi;
  let m: RegExpExecArray | null;
  while ((m = directRe.exec(bodyText)) !== null) {
    const safe = getSafeUrl(m[0]);
    if (safe) urls.add(safe);
  }
  const giphyRe = /https?:\/\/giphy\.com\/gifs\/\S+?-(\w+)(?:\/\S+)?/gi;
  while ((m = giphyRe.exec(bodyText)) !== null) {
    urls.add(`https://media.giphy.com/media/${m[1]}/giphy.gif`);
  }
  return Array.from(urls);
}

function parseJsonComments(children: any[], depth: number, permalink: string): RedditComment[] {
  if (!Array.isArray(children)) return [];
  const out: RedditComment[] = [];
  for (const child of children) {
    if (child?.kind && child.kind !== 't1') continue;
    const d = child?.kind === 't1' ? child.data : child?.data && !child?.body ? child.data : child;
    if (!d || (d.body === undefined && d.body_html === undefined)) continue;

    const repliesRaw = d.replies?.data?.children || (Array.isArray(d.replies) ? d.replies : []);
    const replies = parseJsonComments(repliesRaw, depth + 1, permalink);

    const isRemovedShell =
      (d.author === '[deleted]' || d.body === '[removed]' || d.body === '[deleted]') &&
      replies.length === 0 &&
      (d.body === '[removed]' || d.body === '[deleted]');
    if (isRemovedShell) continue;

    const rawHtml = d.body_html
      ? decodeHtmlEntities(d.body_html)
      : d.body
        ? markdownToSimpleHtml(d.body)
        : '';

    out.push({
      id: d.id || crypto.randomUUID(),
      author: String(d.author || 'unknown').replace(/^\/?u\//, ''),
      bodyHtml: sanitizeArticleHtml(rawHtml, `https://www.reddit.com${permalink}`),
      score: typeof d.score === 'number' ? d.score : typeof d.ups === 'number' ? d.ups : 1,
      createdUtc: (d.created_utc || Math.floor(Date.now() / 1000)) * 1000,
      depth,
      replies,
      mediaUrls: extractCommentMedia(d),
      parentId: d.parent_id,
    });
  }
  return depth === 0 ? buildCommentTree(out) : out;
}

function buildCommentTree(comments: RedditComment[]): RedditComment[] {
  if (!Array.isArray(comments) || comments.length === 0) return [];

  const normalizeDepth = (comment: RedditComment, depth: number): RedditComment => ({
    ...comment,
    depth,
    replies: (comment.replies || []).map((reply) => normalizeDepth(reply, depth + 1)),
  });

  // Preserve already nested comment trees (e.g. Reddit .json or nested Arctic Shift response)
  if (comments.some((c) => Array.isArray(c.replies) && c.replies.length > 0)) {
    return comments.map((c) => normalizeDepth(c, 0));
  }

  const map = new Map<string, RedditComment & { children: RedditComment[] }>();
  const roots: (RedditComment & { children: RedditComment[] })[] = [];

  for (const c of comments) {
    const cleanId = c.id.replace(/^t1_/i, '');
    map.set(cleanId, { ...c, replies: [], children: [] });
  }

  for (const c of comments) {
    const cleanId = c.id.replace(/^t1_/i, '');
    const node = map.get(cleanId);
    if (!node) continue;
    const rawParent = c.parentId || '';
    const parentId = /^t3_/i.test(rawParent) ? '' : rawParent.replace(/^t1_/i, '');
    const parentNode = parentId ? map.get(parentId) : undefined;
    if (parentNode && parentNode.id !== node.id) {
      parentNode.children.push(node);
    } else {
      roots.push(node);
    }
  }

  const toImmutable = (node: RedditComment & { children?: RedditComment[] }, depth: number): RedditComment => {
    const replies = (node.children || []).map((child) => toImmutable(child, depth + 1));
    return {
      ...node,
      depth,
      replies,
    };
  };

  return roots.map((root) => toImmutable(root, 0));
}

function parseRedditAtomComments(xml: string, postId: string, permalink: string): RedditComment[] {
  const doc = new DOMParser().parseFromString(xml.replace(/^\uFEFF/, '').trim(), 'application/xml');
  if (doc.querySelector('parsererror')) return [];
  const entries = Array.from(doc.querySelectorAll('entry'));
  const out: RedditComment[] = [];

  for (let idx = 0; idx < entries.length; idx++) {
    const entry = entries[idx];
    const rawId = (entry.querySelector('id')?.textContent || '').trim();
    if (/^t3_/i.test(rawId)) continue;
    if (postId && rawId === postId) continue;

    const titleText = decodeHtmlEntities(entry.querySelector('title')?.textContent || '');
    const authorEl = entry.querySelector('author > name')?.textContent || '';
    const titleAuthorMatch = titleText.match(/^\/?u\/([^\s]+)\s+on\s+/i);
    // In Atom comment feeds without t1_ id, only keep entries structured as comment items
    if (!/^t1_/i.test(rawId) && !titleAuthorMatch) continue;

    const author = (authorEl || titleAuthorMatch?.[1] || 'unknown').replace(/^\/?u\//, '').trim() || 'unknown';
    const rawContent = entry.querySelector('content')?.textContent || '';
    const sanitized = sanitizeArticleHtml(
      rawContent.replace(/<!--\s*SC_(?:OFF|ON)\s*-->/gi, ''),
      `https://www.reddit.com${permalink}`
    );
    const plain = sanitized.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
    if (!plain || ((plain === '[deleted]' || plain === '[removed]') && author === '[deleted]')) {
      continue;
    }

    const dateStr = entry.querySelector('updated')?.textContent || entry.querySelector('published')?.textContent;
    const createdUtc = dateStr ? new Date(dateStr).getTime() || Date.now() : Date.now();
    const commentId = rawId.replace(/^t1_/, '') || `atom_${idx}`;

    out.push({
      id: commentId,
      author,
      bodyHtml: sanitized,
      score: 1,
      createdUtc,
      depth: 0,
      replies: [],
      mediaUrls: extractCommentMedia({ body: rawContent }),
    });
  }
  return out;
}

function parseRss2JsonComments(rawBody: string, permalink: string): RedditComment[] {
  const parsed = parseJsonSafe(rawBody);
  const items = parsed?.items;
  if (!Array.isArray(items) || items.length === 0) return [];

  const out: RedditComment[] = [];
  for (let idx = 0; idx < items.length; idx++) {
    const item = items[idx];
    const guid = String(item.guid || '');
    if (/^t3_/i.test(guid)) continue;
    const title = String(item.title || '');
    const titleAuthorMatch = title.match(/^\/?u\/([^\s]+)\s+on\s+/i);
    if (!/^t1_/i.test(guid) && !titleAuthorMatch) continue;

    const author = String(item.author || titleAuthorMatch?.[1] || 'unknown').replace(/^\/?u\//, '').trim() || 'unknown';
    const rawContent = String(item.content || item.description || '');
    const sanitized = sanitizeArticleHtml(
      rawContent.replace(/<!--\s*SC_(?:OFF|ON)\s*-->/gi, ''),
      `https://www.reddit.com${permalink}`
    );
    const plain = sanitized.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
    if (!plain || plain === '[deleted]' || plain === '[removed]') continue;

    const pubMs = item.pubDate
      ? new Date(`${String(item.pubDate).replace(' ', 'T')}Z`).getTime() || Date.now()
      : Date.now();
    out.push({
      id: guid.replace(/^t1_/, '') || `r2j_${idx}_${author}`,
      author,
      bodyHtml: sanitized,
      score: 1,
      createdUtc: pubMs,
      depth: 0,
      replies: [],
      mediaUrls: extractCommentMedia({ body: rawContent }),
    });
  }
  return out;
}

function parseShredditHtmlComments(doc: Document, permalink: string): RedditComment[] {
  const els = Array.from(doc.querySelectorAll('shreddit-comment'));
  if (els.length === 0) return [];

  interface MutableNode {
    id: string;
    parentId: string | null;
    depth: number;
    author: string;
    bodyHtml: string;
    score: number;
    children: MutableNode[];
  }

  const nodes: MutableNode[] = [];
  const byId = new Map<string, MutableNode>();

  els.forEach((el, idx) => {
    const id = (el.getAttribute('thingid') || `shreddit_${idx}`).replace(/^t1_/i, '');
    const rawParent = (el.getAttribute('parentid') || '').trim();
    const attrParentId =
      !rawParent || /^t3_/i.test(rawParent) ? null : rawParent.replace(/^t1_/i, '') || null;
    const domParentEl = el.parentElement?.closest('shreddit-comment');
    const domParentId = domParentEl?.getAttribute('thingid')?.replace(/^t1_/i, '') || null;
    const parentId = attrParentId || domParentId;

    const depth = Number.parseInt(el.getAttribute('depth') || '0', 10) || 0;
    const author = (el.getAttribute('author') || 'unknown').replace(/^\/?u\//, '').trim() || 'unknown';
    const score = Number.parseInt(el.getAttribute('score') || '1', 10) || 1;

    const directSlot = Array.from(el.children).find((c) => c.getAttribute('slot') === 'comment');
    const bodyEl =
      directSlot ||
      Array.from(el.querySelectorAll('[slot="comment"]')).find((c) => c.closest('shreddit-comment') === el) ||
      Array.from(el.querySelectorAll('.md')).find((c) => c.closest('shreddit-comment') === el);
    const bodyText = bodyEl?.textContent?.trim() || '';
    const rawHtml = bodyEl?.innerHTML || (bodyText ? `<p>${escapeHtml(bodyText)}</p>` : '');
    if (!bodyText || byId.has(id)) return;

    const node: MutableNode = {
      id,
      parentId,
      depth,
      author,
      bodyHtml: sanitizeArticleHtml(rawHtml, `https://www.reddit.com${permalink}`),
      score,
      children: [],
    };
    nodes.push(node);
    byId.set(id, node);
  });

  const hasExplicitNesting = nodes.some(
    (n) => n.parentId && byId.has(n.parentId) && n.parentId !== n.id
  );
  const roots: MutableNode[] = [];

  if (hasExplicitNesting) {
    for (const node of nodes) {
      const parent = node.parentId ? byId.get(node.parentId) : undefined;
      if (parent && parent !== node) {
        parent.children.push(node);
      } else {
        roots.push(node);
      }
    }
  } else {
    // Reconstruct hierarchy from depth attribute order when parentid and DOM nesting are absent
    const stack: MutableNode[] = [];
    for (const node of nodes) {
      const targetDepth = Math.max(0, node.depth);
      while (stack.length > targetDepth) {
        stack.pop();
      }
      const parent = stack[stack.length - 1];
      if (parent && parent !== node) {
        parent.children.push(node);
      } else {
        roots.push(node);
      }
      stack.push(node);
    }
  }

  const toImmutable = (node: MutableNode, depth: number): RedditComment => ({
    id: node.id,
    author: node.author,
    bodyHtml: node.bodyHtml,
    score: node.score,
    createdUtc: Date.now(),
    depth,
    replies: node.children.map((c) => toImmutable(c, depth + 1)),
  });

  return roots.map((r) => toImmutable(r, 0));
}

function parseOldRedditComments(doc: Document, permalink: string): RedditComment[] {
  const walkThing = (el: Element, depth: number, path: string): RedditComment | null => {
    const id = (el.getAttribute('data-fullname') || `scraped_${path}`).replace(/^t1_/, '');
    const entry = Array.from(el.children).find((c) => c.classList.contains('entry'));
    const md = entry?.querySelector('.usertext-body .md') || entry?.querySelector('.md');
    const bodyHtml = md?.innerHTML || '';
    const bodyText = md?.textContent?.trim() || '';
    const author = (el.getAttribute('data-author') || entry?.querySelector('.tagline .author')?.textContent || 'unknown')
      .replace(/^u\//, '')
      .trim();
    const scoreRaw =
      entry?.querySelector('.tagline .score.unvoted')?.getAttribute('title') ||
      entry?.querySelector('.tagline .score')?.textContent ||
      '1';
    const score = parseInt(scoreRaw.replace(/[^0-9-]/g, ''), 10) || 1;
    const dt = entry?.querySelector('.tagline time[datetime]')?.getAttribute('datetime');
    const createdUtc = dt ? new Date(dt).getTime() || Date.now() : Date.now();

    const childBox = Array.from(el.children).find((c) => c.classList.contains('child'));
    const childTable = childBox ? Array.from(childBox.children).find((c) => c.classList.contains('sitetable')) : undefined;
    const childThings = childTable
      ? Array.from(childTable.children).filter((c) => c.classList.contains('comment') || c.getAttribute('data-type') === 'comment')
      : [];
    const replies = childThings
      .map((child, idx) => walkThing(child, depth + 1, `${path}_${idx}`))
      .filter((c): c is RedditComment => Boolean(c));

    if (!bodyText && replies.length === 0) return null;

    return {
      id,
      author,
      bodyHtml: sanitizeArticleHtml(bodyHtml || `<p>${bodyText || '[deleted]'}</p>`, `https://old.reddit.com${permalink}`),
      score,
      createdUtc,
      depth,
      replies,
    };
  };

  const nested = doc.querySelector('.commentarea > .sitetable.nestedlisting') || doc.querySelector('.sitetable.nestedlisting');
  if (!nested) return [];
  return Array.from(nested.children)
    .filter((c) => c.classList.contains('comment') || c.getAttribute('data-type') === 'comment')
    .map((el, idx) => walkThing(el, 0, `${idx}`))
    .filter((c): c is RedditComment => Boolean(c));
}

export async function fetchRedditComments(
  post: RedditPost,
  forceRefresh = false,
  signal?: AbortSignal
): Promise<{ comments: RedditComment[]; score?: number; numComments?: number }> {
  if (!forceRefresh) {
    const cached = commentsCache.get(post.permalink);
    if (cached) return cached;
  }

  let cleanPath = post.permalink
    .trim()
    .replace(/^https?:\/\/(?:[a-zA-Z0-9_-]+\.)?reddit\.com/i, '')
    .split('?')[0]
    .split('#')[0]
    .replace(/\/+$/, '');
  if (!cleanPath.startsWith('/')) cleanPath = `/${cleanPath}`;
  const postId = cleanPath.match(/\/comments\/([a-zA-Z0-9_]+)/i)?.[1] || post.originalId || '';
  const subPath =
    postId && post.subredditName
      ? `/r/${post.subredditName}/comments/${postId}`
      : cleanPath;

  const jsonUrls = [
    ...(postId
      ? [
          `https://old.reddit.com/comments/${postId}.json?raw_json=1`,
          `https://api.reddit.com/comments/${postId}.json?raw_json=1`,
        ]
      : []),
    `https://www.reddit.com${cleanPath}.json?raw_json=1`,
  ];

  for (const url of jsonUrls) {
    try {
      const res = await redditFetch(url, signal);
      const parsed = parseJsonSafe(res.body);
      if (Array.isArray(parsed) && parsed.length >= 2 && Array.isArray(parsed[1]?.data?.children)) {
        const postData = parsed[0]?.data?.children?.[0]?.data;
        const comments = parseJsonComments(parsed[1].data.children, 0, cleanPath);
        const result = {
          comments,
          score: typeof postData?.score === 'number' ? postData.score : undefined,
          numComments: typeof postData?.num_comments === 'number' ? postData.num_comments : undefined,
        };
        setCommentsCache(post.permalink, result);
        return result;
      }
    } catch {
      if (signal?.aborted) throw new Error('Aborted');
    }
  }

  const rssPaths = Array.from(new Set([subPath, cleanPath].filter((p) => p.includes('/r/') && p.includes('/comments/'))));

  // Fallback 1: Arctic Shift comment tree (preserves full nested reply hierarchy)
  if (postId) {
    const arcticCandidates = [
      `https://arctic-shift.photon-reddit.com/api/comments/tree?link_id=${encodeURIComponent(`t3_${postId}`)}&limit=100`,
      `https://arctic-shift.photon-reddit.com/api/comments/tree?link_id=${encodeURIComponent(postId)}&limit=100`,
    ];
    for (const treeUrl of arcticCandidates) {
      try {
        const res = await redditFetch(treeUrl, signal);
        const parsed = parseJsonSafe(res.body);
        if (Array.isArray(parsed?.data)) {
          const comments = parseJsonComments(parsed.data, 0, cleanPath);
          if (comments.length > 0) {
            const result = { comments };
            setCommentsCache(post.permalink, result);
            return result;
          }
        }
      } catch {
        if (signal?.aborted) throw new Error('Aborted');
      }
    }
  }

  // Fallback 2: HTML scraping (Shreddit fragment, old.reddit + shreddit-comment preserve nesting)
  for (const htmlUrl of [
    ...(postId && post.subredditName
      ? [`https://www.reddit.com/svc/shreddit/comments/r/${encodeURIComponent(post.subredditName)}/t3_${postId}`]
      : []),
    ...(postId ? [`https://old.reddit.com/comments/${postId}`, `https://www.reddit.com/comments/${postId}`] : []),
    `https://old.reddit.com${cleanPath}`,
  ]) {
    try {
      const res = await redditFetch(htmlUrl, signal);
      const doc = new DOMParser().parseFromString(res.body, 'text/html');
      const oldComments = parseOldRedditComments(doc, cleanPath);
      if (oldComments.length > 0) {
        const result = { comments: oldComments };
        setCommentsCache(post.permalink, result);
        return result;
      }
      const shredditComments = parseShredditHtmlComments(doc, cleanPath);
      if (shredditComments.length > 0) {
        const result = { comments: shredditComments };
        setCommentsCache(post.permalink, result);
        return result;
      }
    } catch {
      // continue
    }
  }

  // Fallback 3: Reddit Atom comment feed (flat fallback when threaded sources are blocked)
  for (const pathItem of rssPaths) {
    try {
      const rssUrl = `https://www.reddit.com${pathItem}/.rss`;
      const res = await proxyFetch(rssUrl, undefined, undefined, signal);
      if (res.body.includes('<entry')) {
        const atomComments = parseRedditAtomComments(res.body, postId, cleanPath);
        if (atomComments.length > 0 || post.numComments === 0) {
          const result = { comments: atomComments };
          setCommentsCache(post.permalink, result);
          return result;
        }
      }
    } catch {
      if (signal?.aborted) throw new Error('Aborted');
    }
  }

  // Fallback 4: RSS2JSON comment feed bridge
  for (const pathItem of rssPaths) {
    try {
      const targetRss = `https://www.reddit.com${pathItem}/.rss`;
      const r2jUrl = `https://api.rss2json.com/v1/api.json?rss_url=${encodeURIComponent(targetRss)}`;
      const res = await redditFetch(r2jUrl, signal);
      const r2jComments = parseRss2JsonComments(res.body, cleanPath);
      if (r2jComments.length > 0) {
        const result = { comments: r2jComments };
        setCommentsCache(post.permalink, result);
        return result;
      }
    } catch {
      if (signal?.aborted) throw new Error('Aborted');
    }
  }

  return { comments: [] };
}
