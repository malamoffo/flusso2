import { getSafeUrl, proxyFetch } from '../services/rssEngine';
import { Article } from '../types';

export interface ArticleContentData {
  id: string;
  title: string;
  contentHtml: string;
  textContent: string;
  length: number;
  excerpt: string;
  byline: string;
  siteName: string;
  isScraped: boolean;
}

const YOUTUBE_IFRAME_REGEX =
  /<iframe[^>]+src=["'](?:https?:)?\/\/(?:www\.)?(?:youtube(?:-nocookie)?\.com\/(?:embed\/|v\/|watch\?v=)|youtu\.be\/)([a-zA-Z0-9_-]{11})[^"']*["'][^>]*><\/iframe>/gi;

const ALLOWED_TAGS = new Set([
  'p',
  'br',
  'h1',
  'h2',
  'h3',
  'h4',
  'h5',
  'h6',
  'blockquote',
  'pre',
  'code',
  'ul',
  'ol',
  'li',
  'strong',
  'b',
  'em',
  'i',
  'u',
  's',
  'a',
  'img',
  'figure',
  'figcaption',
  'hr',
  'div',
  'span',
  'table',
  'thead',
  'tbody',
  'tr',
  'th',
  'td',
]);

const contentCache = new Map<string, ArticleContentData>();
const STORAGE_CACHE_KEY = 'flusso_article_content_cache_v1';

function loadDiskCache(): Record<string, ArticleContentData> {
  try {
    const raw = localStorage.getItem(STORAGE_CACHE_KEY);
    return raw ? (JSON.parse(raw) as Record<string, ArticleContentData>) : {};
  } catch {
    return {};
  }
}

function saveToDiskCache(entry: ArticleContentData): void {
  try {
    const current = loadDiskCache();
    current[entry.id] = entry;
    const keys = Object.keys(current);
    if (keys.length > 40) {
      delete current[keys[0]];
    }
    localStorage.setItem(STORAGE_CACHE_KEY, JSON.stringify(current));
  } catch {
    // ignore storage quota
  }
}

function resolveUrl(candidate: string, base: string): string {
  try {
    return new URL(candidate.trim(), base).toString();
  } catch {
    return candidate.trim();
  }
}

export function sanitizeArticleHtml(rawHtml: string, baseUrl: string): string {
  if (!rawHtml || !rawHtml.trim()) return '';
  const doc = new DOMParser().parseFromString(rawHtml, 'text/html');

  const cleanNode = (node: Node): Node | null => {
    if (node.nodeType === Node.TEXT_NODE) {
      return document.createTextNode(node.textContent || '');
    }
    if (node.nodeType !== Node.ELEMENT_NODE) {
      return null;
    }

    const el = node as Element;
    const tag = el.tagName.toLowerCase();

    if (['script', 'style', 'noscript', 'iframe', 'object', 'embed', 'svg', 'form', 'button', 'input'].includes(tag)) {
      return null;
    }

    if (!ALLOWED_TAGS.has(tag)) {
      const frag = document.createDocumentFragment();
      Array.from(el.childNodes).forEach((child) => {
        const cleaned = cleanNode(child);
        if (cleaned) frag.appendChild(cleaned);
      });
      return frag;
    }

    const out = document.createElement(tag);

    if (tag === 'a') {
      const href = el.getAttribute('href') || '';
      const resolved = resolveUrl(href, baseUrl);
      const safeHref = getSafeUrl(resolved);
      if (safeHref) {
        out.setAttribute('href', safeHref);
        out.setAttribute('target', '_blank');
        out.setAttribute('rel', 'noopener noreferrer');
      }
    } else if (tag === 'img') {
      const rawSrc =
        el.getAttribute('src') ||
        el.getAttribute('data-src') ||
        el.getAttribute('data-lazy-src') ||
        '';
      const resolved = resolveUrl(rawSrc, baseUrl);
      const safeSrc = getSafeUrl(resolved);
      if (!safeSrc) return null;
      out.setAttribute('src', safeSrc);
      out.setAttribute('referrerpolicy', 'no-referrer');
      const alt = el.getAttribute('alt');
      if (alt) out.setAttribute('alt', alt);
    }

    Array.from(el.childNodes).forEach((child) => {
      const cleaned = cleanNode(child);
      if (cleaned) out.appendChild(cleaned);
    });

    return out;
  };

  const container = document.createElement('div');
  Array.from(doc.body.childNodes).forEach((child) => {
    const cleaned = cleanNode(child);
    if (cleaned) container.appendChild(cleaned);
  });

  return container.innerHTML.trim();
}

function extractReadableContent(rawHtml: string, article: Article): ArticleContentData | null {
  const prepared = rawHtml
    .replace(/<media:thumbnail[^>]+url=["']([^"']+)["'][^>]*\/?>/gi, '<img src="$1" />')
    .replace(/<media:content[^>]+url=["']([^"']+)["'][^>]*\/?>/gi, '<img src="$1" />')
    .replace(
      YOUTUBE_IFRAME_REGEX,
      '<figure><img src="https://img.youtube.com/vi/$1/hqdefault.jpg" alt="Video" /></figure>'
    );

  const doc = new DOMParser().parseFromString(prepared, 'text/html');
  doc
    .querySelectorAll('script, style, nav, footer, aside, noscript, form, iframe, .ads, .advertisement, .social-share')
    .forEach((n) => n.remove());

  const title =
    doc.querySelector('meta[property="og:title"]')?.getAttribute('content')?.trim() ||
    doc.querySelector('h1')?.textContent?.trim() ||
    doc.title.trim() ||
    article.title;

  const byline = doc.querySelector('meta[name="author"]')?.getAttribute('content')?.trim() || '';
  const siteName = doc.querySelector('meta[property="og:site_name"]')?.getAttribute('content')?.trim() || '';

  const candidates = Array.from(
    doc.querySelectorAll('article, main, [role="main"], .post-content, .article-content, .entry-content, div, section')
  );

  let bestEl: Element | null = null;
  let bestScore = -1;

  for (const el of candidates) {
    const text = (el.textContent || '').trim();
    const textLen = text.length;
    if (textLen < 180) continue;

    const linkTextLen = Array.from(el.querySelectorAll('a')).reduce(
      (sum, a) => sum + (a.textContent || '').length,
      0
    );
    const linkDensity = linkTextLen / Math.max(1, textLen);
    if (linkDensity > 0.45) continue;

    const paragraphs = el.querySelectorAll(':scope > p, :scope > div > p').length;
    const commas = (text.match(/[,.]/g) || []).length;

    let score = textLen * (1 - linkDensity) + paragraphs * 45 + commas * 4;
    const tag = el.tagName.toLowerCase();
    if (tag === 'article' || tag === 'main') score *= 1.35;

    if (score > bestScore) {
      bestScore = score;
      bestEl = el;
    }
  }

  if (!bestEl) return null;

  const sanitized = sanitizeArticleHtml(bestEl.innerHTML, article.link);
  const plainDoc = new DOMParser().parseFromString(sanitized, 'text/html');
  const plain = (plainDoc.body.textContent || '').replace(/\s+/g, ' ').trim();
  if (plain.length < 120) return null;

  return {
    id: article.id,
    title,
    contentHtml: sanitized,
    textContent: plain,
    length: plain.length,
    excerpt: plain.slice(0, 180),
    byline,
    siteName,
    isScraped: true,
  };
}

export async function getOrFetchArticleContent(article: Article, signal?: AbortSignal): Promise<ArticleContentData> {
  const mem = contentCache.get(article.id);
  if (mem && mem.isScraped && mem.contentHtml.length > 200) {
    return mem;
  }

  const disk = loadDiskCache()[article.id];
  if (disk && disk.isScraped && disk.contentHtml.length > 200) {
    contentCache.set(article.id, disk);
    return disk;
  }

  try {
    const res = await proxyFetch(article.link, undefined, undefined, signal);
    if (res.body) {
      const scraped = extractReadableContent(res.body, article);
      if (scraped && scraped.contentHtml.length > 200) {
        contentCache.set(article.id, scraped);
        saveToDiskCache(scraped);
        return scraped;
      }
    }
  } catch {
    // fallback to RSS content
  }

  const rawFallback =
    (article.content && article.content.trim()) ||
    `<p>${article.contentSnippet || article.title}</p>`;
  const sanitizedFallback = sanitizeArticleHtml(rawFallback, article.link);
  const plainDoc = new DOMParser().parseFromString(sanitizedFallback, 'text/html');
  const plain = (plainDoc.body.textContent || '').replace(/\s+/g, ' ').trim();

  const fallback: ArticleContentData = {
    id: article.id,
    title: article.title,
    contentHtml: sanitizedFallback,
    textContent: plain,
    length: plain.length,
    excerpt: article.contentSnippet || plain.slice(0, 180),
    byline: '',
    siteName: '',
    isScraped: false,
  };
  contentCache.set(article.id, fallback);
  return fallback;
}
