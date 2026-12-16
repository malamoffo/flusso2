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

const DIRTY_CHARS_REGEX = /[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF\u00AD\uFFFC\uFFFD\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g;
const UNICODE_SPACES_REGEX = /[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]/g;

function cleanText(raw: string): string {
  return raw
    .replace(DIRTY_CHARS_REGEX, '')
    .replace(UNICODE_SPACES_REGEX, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

export function sanitizeArticleHtml(rawHtml: string, baseUrl: string, articleTitle?: string): string {
  if (!rawHtml || !rawHtml.trim()) return '';
  const doc = new DOMParser().parseFromString(rawHtml, 'text/html');
  const normalizedTitle = articleTitle ? cleanText(articleTitle).toLowerCase() : '';

  const cleanNode = (node: Node): Node | null => {
    if (node.nodeType === Node.TEXT_NODE) {
      const cleaned = (node.textContent || '')
        .replace(DIRTY_CHARS_REGEX, '')
        .replace(UNICODE_SPACES_REGEX, ' ');
      return document.createTextNode(cleaned);
    }
    if (node.nodeType !== Node.ELEMENT_NODE) {
      return null;
    }

    const el = node as Element;
    const tag = el.tagName.toLowerCase();

    if (
      [
        'script',
        'style',
        'noscript',
        'iframe',
        'object',
        'embed',
        'svg',
        'canvas',
        'form',
        'button',
        'input',
        'select',
        'textarea',
        'template',
        'nav',
        'header',
        'footer',
        'aside',
      ].includes(tag) ||
      el.hasAttribute('hidden') ||
      el.getAttribute('aria-hidden') === 'true' ||
      el.classList.contains('sr-only') ||
      el.classList.contains('visually-hidden') ||
      el.classList.contains('screen-reader-text')
    ) {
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
      if (alt) out.setAttribute('alt', cleanText(alt));
    }

    Array.from(el.childNodes).forEach((child) => {
      const cleaned = cleanNode(child);
      if (cleaned) out.appendChild(cleaned);
    });

    if (['p', 'li', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'blockquote', 'div', 'span'].includes(tag)) {
      const hasImg = Boolean(out.querySelector('img'));
      if (!hasImg) {
        const txt = cleanText(out.textContent || '');
        if (!txt) return null;
        if (tag === 'li' && txt.length <= 2 && !/[a-zA-Z0-9]/.test(txt)) return null;
        if ((tag === 'h1' || tag === 'h2') && normalizedTitle && txt.toLowerCase() === normalizedTitle) {
          return null;
        }
      }
    }
    if ((tag === 'ul' || tag === 'ol') && out.querySelectorAll('li').length === 0) {
      return null;
    }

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
    .querySelectorAll(
      'script, style, nav, footer, aside, header, noscript, form, button, input, select, textarea, template, svg, canvas, iframe, object, embed, [hidden], [aria-hidden="true"], .sr-only, .visually-hidden, .screen-reader-text, .ads, .advertisement, .social-share, .share-buttons, .sharedaddy, .jp-relatedposts, .related-posts, .newsletter-signup, .comments-area, .sidebar, #sidebar, .widget, .nav-links, .pagination, .author-box, .bio, .cookie-banner, .popup, .modal, .menu, .nav, .footer, .header, .related, .sharing, .social'
    )
    .forEach((n) => n.remove());

  const title = cleanText(
    doc.querySelector('meta[property="og:title"]')?.getAttribute('content') ||
      doc.querySelector('h1')?.textContent ||
      doc.title ||
      article.title
  );

  const byline = cleanText(doc.querySelector('meta[name="author"]')?.getAttribute('content') || '');
  const siteName = cleanText(doc.querySelector('meta[property="og:site_name"]')?.getAttribute('content') || '');

  const candidates = Array.from(
    doc.querySelectorAll(
      'article, main, [role="main"], [itemprop="articleBody"], .post-content, .article-content, .entry-content, .article-body, div, section'
    )
  );

  let bestEl: Element | null = null;
  let bestScore = -1;

  for (const el of candidates) {
    const text = cleanText(el.textContent || '');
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

  // Prune any lingering sidebars or widgets inside bestEl
  bestEl.querySelectorAll('.sidebar, #sidebar, .widget, .related-posts, .comments-area, .social-share, footer, header, nav, aside').forEach(n => n.remove());

  const sanitized = sanitizeArticleHtml(bestEl.innerHTML, article.link, article.title);
  const plainDoc = new DOMParser().parseFromString(sanitized, 'text/html');
  const plain = cleanText(plainDoc.body.textContent || '');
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
  const sanitizedFallback = sanitizeArticleHtml(rawFallback, article.link, article.title);
  const plainDoc = new DOMParser().parseFromString(sanitizedFallback, 'text/html');
  const plain = cleanText(plainDoc.body.textContent || '');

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
