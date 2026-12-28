import DOMPurify from 'dompurify';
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

export interface AllowedEmbed {
  src: string;
  kind: 'video' | 'audio';
  provider: string;
}

const ALLOWED_EMBED_EXACT_HOSTS = new Set([
  'www.youtube-nocookie.com',
  'player.vimeo.com',
  'open.spotify.com',
  'w.soundcloud.com',
  'embed.podcasts.apple.com',
  'bandcamp.com',
  'www.dailymotion.com',
  'dailymotion.com',
  'geo.dailymotion.com',
  'rumble.com',
  'odysee.com',
  'player.twitch.tv',
  'substack.com',
]);

function isSafeEmbedHost(hostname: string): boolean {
  const lower = hostname.toLowerCase();
  if (ALLOWED_EMBED_EXACT_HOSTS.has(lower)) return true;
  if (lower.endsWith('.substack.com')) {
    const sub = lower.slice(0, -'.substack.com'.length);
    return /^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$/i.test(sub);
  }
  return false;
}

function getVerifiedHttpsEmbedSrc(rawUrl: string): string | null {
  const safe = getSafeUrl(rawUrl);
  if (!safe) return null;
  try {
    const parsed = new URL(safe);
    if (parsed.protocol !== 'https:' || parsed.username || parsed.password) return null;
    if (!isSafeEmbedHost(parsed.hostname)) return null;
    return parsed.toString();
  } catch {
    return null;
  }
}

function hasUnsafePathSegments(pathname: string): boolean {
  const decoded = (() => {
    try {
      return decodeURIComponent(pathname);
    } catch {
      return pathname;
    }
  })();
  return decoded.split('/').some((seg) => seg === '..' || seg === '.') || decoded.includes('\\');
}

function escapeHtmlAttr(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

function stripTrailingSlashes(path: string): string {
  let end = path.length;
  while (end > 0 && path.charCodeAt(end - 1) === 47) {
    end--;
  }
  return end === path.length ? path : path.slice(0, end);
}

export function normalizeAllowedEmbedUrl(rawUrl: string): AllowedEmbed | null {
  const trimmed = (rawUrl || '').trim();
  if (!trimmed) return null;
  const candidate = trimmed.startsWith('//') ? `https:${trimmed}` : trimmed;
  let parsed: URL;
  try {
    parsed = new URL(candidate);
  } catch {
    return null;
  }
  if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') return null;
  if (parsed.username || parsed.password) return null;

  const host = parsed.hostname.toLowerCase();
  const path = parsed.pathname;
  if (hasUnsafePathSegments(path)) return null;

  // YouTube / YouTube NoCookie / youtu.be (extract ID strictly from parsed path or query)
  let ytId: string | null = null;
  if (host === 'youtu.be') {
    const seg = path.slice(1).split('/')[0] || '';
    if (/^[a-zA-Z0-9_-]{11}$/.test(seg)) ytId = seg;
  } else if (
    host === 'youtube.com' ||
    host === 'www.youtube.com' ||
    host === 'm.youtube.com' ||
    host === 'youtube-nocookie.com' ||
    host === 'www.youtube-nocookie.com'
  ) {
    const fromPath = path.match(/^\/(?:embed|v|shorts)\/([a-zA-Z0-9_-]{11})(?:\/|$)/)?.[1];
    const fromQuery = path === '/watch' ? parsed.searchParams.get('v') : null;
    if (fromPath) {
      ytId = fromPath;
    } else if (fromQuery && /^[a-zA-Z0-9_-]{11}$/.test(fromQuery)) {
      ytId = fromQuery;
    }
  }
  if (ytId) {
    const out = new URL(`https://www.youtube-nocookie.com/embed/${encodeURIComponent(ytId)}`);
    out.search = '?rel=0&playsinline=1&modestbranding=1&autoplay=0';
    return { src: out.toString(), kind: 'video', provider: 'YouTube' };
  }

  // Vimeo
  if (host === 'player.vimeo.com') {
    const id = path.match(/^\/video\/(\d+)(?:\/|$)/)?.[1];
    if (id) {
      return {
        src: new URL(`https://player.vimeo.com/video/${id}`).toString(),
        kind: 'video',
        provider: 'Vimeo',
      };
    }
  }
  if (host === 'vimeo.com' || host === 'www.vimeo.com') {
    const id = path.match(/^\/(\d+)(?:\/|$)/)?.[1];
    if (id) {
      return {
        src: new URL(`https://player.vimeo.com/video/${id}`).toString(),
        kind: 'video',
        provider: 'Vimeo',
      };
    }
  }

  // Spotify
  if (host === 'open.spotify.com') {
    const match = path.match(/^\/(?:embed\/)?(track|album|playlist|episode|show)\/([a-zA-Z0-9]+)\/?$/);
    if (match) {
      return {
        src: new URL(`https://open.spotify.com/embed/${match[1]}/${match[2]}`).toString(),
        kind: 'audio',
        provider: 'Spotify',
      };
    }
  }

  // SoundCloud
  if (host === 'w.soundcloud.com' && path.startsWith('/player/')) {
    const scUrlRaw = parsed.searchParams.get('url');
    const safeScUrl = scUrlRaw ? getSafeUrl(scUrlRaw) : '';
    if (safeScUrl) {
      const out = new URL('https://w.soundcloud.com/player/');
      out.searchParams.set('url', safeScUrl);
      out.searchParams.set('color', '#ff5500');
      out.searchParams.set('auto_play', 'false');
      out.searchParams.set('hide_related', 'true');
      out.searchParams.set('show_comments', 'false');
      return { src: out.toString(), kind: 'audio', provider: 'SoundCloud' };
    }
  }

  // Apple Podcasts
  if (host === 'embed.podcasts.apple.com') {
    const out = new URL(`https://embed.podcasts.apple.com${path}`);
    out.search = parsed.search;
    return { src: out.toString(), kind: 'audio', provider: 'Apple Podcasts' };
  }

  // Bandcamp
  if (host === 'bandcamp.com' && path.startsWith('/EmbeddedPlayer/')) {
    const out = new URL(`https://bandcamp.com${path}`);
    return { src: out.toString(), kind: 'audio', provider: 'Bandcamp' };
  }

  // Dailymotion
  if (
    (host === 'www.dailymotion.com' || host === 'dailymotion.com' || host === 'geo.dailymotion.com') &&
    /^\/(embed|player)\//.test(path)
  ) {
    const out = new URL(`https://${host}${path}`);
    out.search = parsed.search;
    return { src: out.toString(), kind: 'video', provider: 'Dailymotion' };
  }

  // Rumble
  if (host === 'rumble.com' && path.startsWith('/embed/')) {
    return {
      src: new URL(`https://rumble.com${path}`).toString(),
      kind: 'video',
      provider: 'Rumble',
    };
  }

  // Odysee
  if (host === 'odysee.com' && path.startsWith('/$/embed/')) {
    return {
      src: new URL(`https://odysee.com${path}`).toString(),
      kind: 'video',
      provider: 'Odysee',
    };
  }

  // Twitch player
  if (host === 'player.twitch.tv') {
    const out = new URL(`https://player.twitch.tv${path}`);
    out.search = parsed.search;
    return { src: out.toString(), kind: 'video', provider: 'Twitch' };
  }

  // Substack podcast/video embeds
  if (isSafeEmbedHost(host) && (host === 'substack.com' || host.endsWith('.substack.com')) && /\/embed\/?/.test(path)) {
    return {
      src: new URL(`https://${host}${path}`).toString(),
      kind: 'audio',
      provider: 'Substack',
    };
  }

  return null;
}

const SAFE_MEDIA_MIME_REGEX = /^(audio|video)\/[a-z0-9.+-]+$/i;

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
  'video',
  'audio',
  'source',
  'iframe',
]);

const NOISE_ATTR_TOKEN_REGEX =
  /(?:^|[\s_-])(ads|ad-slot|ad-unit|ad-wrapper|ad-container|advert|advertiser|advertisement|sponsored|sponsored-content|native-ad|nativead|concert|outbrain|taboola|mgid|comments?|comment-section|comment-list|comment-form|respond|disqus|coral-talk|fb-comments|join-conversation|related|related-posts|related-articles|related-stories|related-links|related-content|jp-relatedposts|more-stories|more-articles|more-from|read-next|read-more|also-read|you-might-like|recommended|trending|popular-posts|most-read|most-popular|popular-widget|top-stories|recirculation|bottom-recirc|further-reading|leggi-anche|potrebbe-interessarti|articoli-correlati|notizie-correlate|correlati|newsletter-signup|newsletter-form|newsletter-box|newsletter-cta|newsletter-banner|newsletter-popup|newsletter-widget|newsletter-card|newsletter-subscribe|newsletter-embed|newsletter-colophon|cta--newsletter|subscribe|subscribe-box|subscribe-form|subscribe-widget|subscribe-cta|signup|sign-up|signup-box|signup-form|signup-widget|paywall|membership-wall|piano-offer|promo|promo-box|promotion|sharedaddy|share-buttons|share-bar|share-links|social-share|social-links|follow-us|follow-topics?|follow-authors?|follow-widget|author-follow|addthis|sharethis|sidebar|breadcrumb|breadcrumbs|tag-list|post-tags|article-tags|author-bio|author-box|author-card|article-footer|entry-footer|post-footer|story-footer|cookie-banner|cookie-consent|gdpr|masthead|site-header|site-footer|nav-links|pagination|post-navigation|prev-next|widget|popup|modal|drawer|sr-only|visually-hidden|screen-reader-text|ampimg|canary-link)(?:$|[\s_-])/i;

const CONTENT_CONTAINER_PROTECT_REGEX =
  /(?:^|[\s_-])(newsletter-container|newsletter-body|newsletter-content|newsletter-wrapper|newsletter-article|newsletter-post|newsletter-main|newsletter-email|article-body|article-content|entry-content|post-content)(?:$|[\s_-])/i;

const BOILERPLATE_TEXT_REGEX =
  /^(leggi anche|potrebbe interessarti|continua a leggere|articoli correlati|notizie correlate|ti potrebbe interessare|read more|read next|also read|related articles|related stories|more from|recommended for you|subscribe to|sign up for|iscriviti alla newsletter|seguici su|follow us on|follow topics and authors|advertiser content(?:\s+from)?|this is the title for the native ad|sponsored content|contenuto sponsorizzato|most popular|popular stories|top stories|più letti|i più letti|più popolari|share this article|condividi questo articolo|the post .* appeared first on|copyright ©|all rights reserved|tutti i diritti riservati|cookie policy|privacy policy)\b/i;

const RELATED_HEADING_REGEX =
  /^(leggi anche|potrebbe interessarti|articoli correlati|notizie correlate|related|related articles|related posts|related stories|more stories|more from|recommended|trending|most popular|popular stories|top stories|più letti|i più letti|più popolari|advertiser content(?:\s+from)?|comments|commenti)\b:?$/i;

const TERMINAL_SECTION_REGEX =
  /^(most popular|popular stories|top stories|trending now|più letti|i più letti|più popolari|related articles|related stories|related posts|articoli correlati|notizie correlate|more from\b|altro da\b|follow topics and authors|advertiser content(?:\s+from)?|this is the title for the native ad|join the conversation|comments|commenti)\b/i;

const NOISE_ROLES = new Set([
  'complementary',
  'banner',
  'navigation',
  'contentinfo',
  'dialog',
  'search',
  'menubar',
  'toolbar',
]);

const MAX_CONTENT_CACHE = 60;
const contentCache = new Map<string, ArticleContentData>();

function setContentCache(id: string, data: ArticleContentData): void {
  if (contentCache.size >= MAX_CONTENT_CACHE && !contentCache.has(id)) {
    const oldestKey = contentCache.keys().next().value;
    if (oldestKey) {
      contentCache.delete(oldestKey);
    }
  }
  contentCache.set(id, data);
}
const STORAGE_CACHE_KEY = 'flusso2_article_content_cache_v6';
const STALE_NOISE_MARKER_REGEX =
  /follow topics and authors|advertiser content from|this is the title for the native ad|\bmost popular\b|where to buy:|sign up to get the best deals|posts from this author will be added|kill the newsletter!\s*feed settings/i;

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

function isNoiseElement(el: Element): boolean {
  const tag = el.tagName.toLowerCase();
  if (tag === 'body' || tag === 'html') return false;
  const style = (el.getAttribute('style') || '').toLowerCase();
  if (/display\s*:\s*none|visibility\s*:\s*hidden/.test(style)) return true;

  const descriptor = [
    el.id || '',
    typeof el.className === 'string' ? el.className : '',
    el.getAttribute('data-testid') || '',
    el.getAttribute('data-component') || '',
    el.getAttribute('aria-label') || '',
  ]
    .join(' ')
    .trim();

  if (descriptor.length > 0 && CONTENT_CONTAINER_PROTECT_REGEX.test(descriptor)) {
    return false;
  }

  const role = (el.getAttribute('role') || '').toLowerCase();
  if (NOISE_ROLES.has(role)) return true;

  return descriptor.length > 0 && NOISE_ATTR_TOKEN_REGEX.test(descriptor);
}

function stripKillTheNewsletterFooter(root: Element): void {
  const ktnLinks = Array.from(root.querySelectorAll('a[href*="kill-the-newsletter.com/feeds/"]')).filter((a) => {
    const txt = cleanText(a.textContent || '');
    return /kill the newsletter/i.test(txt) && /feed settings/i.test(txt);
  });
  if (ktnLinks.length === 0) return;

  const totalTextLen = cleanText(root.textContent || '').length;
  if (totalTextLen < 120) return;

  for (const a of ktnLinks) {
    const containerP = a.closest('p') || a.closest('small') || a;
    const prev = containerP.previousElementSibling;
    if (prev && prev.tagName.toLowerCase() === 'hr') {
      prev.remove();
    }
    containerP.remove();
  }
}

function stripExternalSections(root: Element): void {
  root
    .querySelectorAll(
      'script, style, nav, footer, aside, header, noscript, form, button, input, select, textarea, template, svg, canvas, object, embed, [hidden], [aria-hidden="true"], [role="complementary"], [role="banner"], [role="navigation"], [role="contentinfo"], [role="dialog"], [role="search"], .wp-block-latest-posts, .wp-block-tag-cloud, .ampimg, .canary-link'
    )
    .forEach((n) => n.remove());

  Array.from(root.querySelectorAll('iframe')).forEach((iframe) => {
    const src = iframe.getAttribute('src') || iframe.getAttribute('data-src') || '';
    if (!normalizeAllowedEmbedUrl(src)) {
      iframe.remove();
    }
  });

  Array.from(root.querySelectorAll('*')).forEach((el) => {
    if (el.isConnected && el.tagName.toLowerCase() !== 'iframe' && !el.querySelector('iframe, video, audio') && isNoiseElement(el)) {
      el.remove();
    }
  });

  stripKillTheNewsletterFooter(root);
}

export function sanitizeArticleHtml(rawHtml: string, baseUrl: string, articleTitle?: string): string {
  if (!rawHtml || !rawHtml.trim()) return '';
  const doc = new DOMParser().parseFromString(rawHtml, 'text/html');
  stripExternalSections(doc.body);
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
      (tag !== 'iframe' && tag !== 'video' && tag !== 'audio' && !el.querySelector('iframe, video, audio') && isNoiseElement(el))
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

    if (tag === 'iframe') {
      const rawSrc = el.getAttribute('src') || el.getAttribute('data-src') || '';
      const embed = normalizeAllowedEmbedUrl(resolveUrl(rawSrc, baseUrl));
      const safeEmbedSrc = embed ? getVerifiedHttpsEmbedSrc(embed.src) : null;
      if (!embed || !safeEmbedSrc) return null;
      const outIframe = document.createElement('iframe');
      outIframe.setAttribute('src', safeEmbedSrc);
      outIframe.setAttribute('title', cleanText(el.getAttribute('title') || '') || `${embed.provider} player`);
      outIframe.setAttribute('loading', 'lazy');
      outIframe.setAttribute('allow', 'accelerometer; encrypted-media; gyroscope; picture-in-picture; fullscreen');
      outIframe.setAttribute('sandbox', 'allow-scripts allow-same-origin allow-presentation allow-popups');
      outIframe.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
      outIframe.setAttribute('allowfullscreen', '');
      outIframe.setAttribute('data-embed-kind', embed.kind);
      return outIframe;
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
    } else if (tag === 'video' || tag === 'audio') {
      const rawSrc = el.getAttribute('src') || el.getAttribute('data-src') || '';
      const safeSrc = rawSrc ? getSafeUrl(resolveUrl(rawSrc, baseUrl)) : '';
      if (safeSrc) out.setAttribute('src', safeSrc);
      const typeAttr = (el.getAttribute('type') || '').trim();
      if (SAFE_MEDIA_MIME_REGEX.test(typeAttr)) out.setAttribute('type', typeAttr);
      out.setAttribute('controls', '');
      out.setAttribute('preload', 'metadata');
      if (tag === 'video') {
        out.setAttribute('playsinline', '');
        const rawPoster = el.getAttribute('poster') || '';
        const safePoster = rawPoster ? getSafeUrl(resolveUrl(rawPoster, baseUrl)) : '';
        if (safePoster) out.setAttribute('poster', safePoster);
      }
    } else if (tag === 'source') {
      const rawSrc = el.getAttribute('src') || '';
      const safeSrc = getSafeUrl(resolveUrl(rawSrc, baseUrl));
      if (!safeSrc) return null;
      out.setAttribute('src', safeSrc);
      const typeAttr = (el.getAttribute('type') || '').trim();
      if (SAFE_MEDIA_MIME_REGEX.test(typeAttr)) out.setAttribute('type', typeAttr);
      return out;
    }

    Array.from(el.childNodes).forEach((child) => {
      const cleaned = cleanNode(child);
      if (cleaned) out.appendChild(cleaned);
    });

    if (tag === 'video' || tag === 'audio') {
      const hasSrc = Boolean(out.getAttribute('src'));
      const hasSource = Boolean(out.querySelector('source[src]'));
      if (!hasSrc && !hasSource) return null;
      return out;
    }

    if (['p', 'li', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'blockquote', 'div', 'span', 'a'].includes(tag)) {
      const hasMedia = Boolean(out.querySelector('img, video, audio, iframe'));
      if (!hasMedia) {
        const txt = cleanText(out.textContent || '');
        if (!txt) return null;
        if (tag === 'li' && txt.length <= 2 && !/[a-zA-Z0-9]/.test(txt)) return null;
        if ((tag === 'h1' || tag === 'h2') && normalizedTitle && txt.toLowerCase() === normalizedTitle) {
          return null;
        }
        if (tag === 'p' && txt.length <= 220 && BOILERPLATE_TEXT_REGEX.test(txt)) {
          return null;
        }
      }
    }
    if (tag === 'ul' || tag === 'ol') {
      const items = out.querySelectorAll('li');
      if (items.length === 0) return null;
      const listTextLen = cleanText(out.textContent || '').length;
      const linkTextLen = Array.from(out.querySelectorAll('a')).reduce(
        (sum, a) => sum + cleanText(a.textContent || '').length,
        0
      );
      if (listTextLen > 0 && items.length >= 3 && linkTextLen / listTextLen > 0.85) {
        return null;
      }
    }

    return out;
  };

  const container = document.createElement('div');
  Array.from(doc.body.childNodes).forEach((child) => {
    const cleaned = cleanNode(child);
    if (cleaned) container.appendChild(cleaned);
  });

  // Truncate trailing post-article widgets (e.g. Most Popular, Follow topics/authors, Advertiser Content)
  let cumulativeTextLen = 0;
  const blocks = Array.from(container.querySelectorAll('h1, h2, h3, h4, h5, h6, p, div, section, span'));
  for (const el of blocks) {
    if (!el.isConnected) continue;
    const txt = cleanText(el.textContent || '');
    if (!txt) continue;

    if (
      cumulativeTextLen >= 220 &&
      txt.length <= 320 &&
      TERMINAL_SECTION_REGEX.test(txt)
    ) {
      let current: Element | null = el;
      while (current && current !== container) {
        let sib = current.nextElementSibling;
        while (sib) {
          const nextSib = sib.nextElementSibling;
          sib.remove();
          sib = nextSib;
        }
        const parent: HTMLElement | null = current.parentElement;
        current.remove();
        if (
          !parent ||
          parent === container ||
          cleanText(parent.textContent || '').length > 0 ||
          parent.querySelector('img')
        ) {
          break;
        }
        current = parent;
      }
      break;
    }

    if (el.tagName.toLowerCase() === 'p' && !BOILERPLATE_TEXT_REGEX.test(txt)) {
      cumulativeTextLen += txt.length;
    }
  }

  // Remove related-post / follow-topic heading + following link/tag list blocks
  Array.from(container.querySelectorAll('h2, h3, h4, h5, h6, strong, p')).forEach((heading) => {
    if (!heading.isConnected) return;
    const txt = cleanText(heading.textContent || '');
    const isFollowPrompt = /^follow topics and authors\b/i.test(txt);
    if (RELATED_HEADING_REGEX.test(txt) || isFollowPrompt) {
      const next = heading.nextElementSibling;
      if (next && (next.tagName.toLowerCase() === 'ul' || next.tagName.toLowerCase() === 'ol')) {
        const items = Array.from(next.querySelectorAll('li'));
        const nextLen = Math.max(1, cleanText(next.textContent || '').length);
        const nextLinkLen = Array.from(next.querySelectorAll('a')).reduce(
          (sum, a) => sum + cleanText(a.textContent || '').length,
          0
        );
        const shortTagList =
          isFollowPrompt && items.length <= 12 && items.every((li) => cleanText(li.textContent || '').length <= 60);
        if (nextLinkLen / nextLen > 0.55 || shortTagList) {
          next.remove();
        }
      }
      heading.remove();
    }
  });

  // Final pass removing any remaining standalone boilerplate paragraphs
  Array.from(container.querySelectorAll('p, div, span')).forEach((el) => {
    if (!el.isConnected || el.querySelector('img, video, audio, iframe')) return;
    const txt = cleanText(el.textContent || '');
    if (txt.length <= 260 && BOILERPLATE_TEXT_REGEX.test(txt)) {
      el.remove();
    }
  });

  return container.innerHTML.trim();
}

function extractReadableContent(rawHtml: string, article: Article): ArticleContentData | null {
  const prepared = rawHtml
    .replace(/<media:thumbnail[^>]+url=["']([^"']+)["'][^>]*\/?>/gi, (_full, url) => {
      const safe = getSafeUrl(url);
      return safe ? `<img src="${escapeHtmlAttr(safe)}" />` : '';
    })
    .replace(/<media:content[^>]+url=["']([^"']+)["'][^>]*\/?>/gi, (full, url) => {
      const safe = getSafeUrl(url);
      if (!safe) return '';
      const attrUrl = escapeHtmlAttr(safe);
      if (/\bmedium=["']audio["']|\btype=["']audio\//i.test(full) || /\.(mp3|m4a|aac|ogg|wav|flac)(\?|$)/i.test(safe)) {
        return `<audio controls preload="metadata" src="${attrUrl}"></audio>`;
      }
      if (/\bmedium=["']video["']|\btype=["']video\//i.test(full) || /\.(mp4|m4v|webm|mov)(\?|$)/i.test(safe)) {
        return `<video controls playsinline preload="metadata" src="${attrUrl}"></video>`;
      }
      return `<img src="${attrUrl}" />`;
    });

  const doc = new DOMParser().parseFromString(prepared, 'text/html');
  stripExternalSections(doc.body);

  const title = cleanText(
    doc.querySelector('meta[property="og:title"]')?.getAttribute('content') ||
      doc.querySelector('h1')?.textContent ||
      doc.title ||
      article.title
  );

  const byline = cleanText(doc.querySelector('meta[name="author"]')?.getAttribute('content') || '');
  const siteName = cleanText(doc.querySelector('meta[property="og:site_name"]')?.getAttribute('content') || '');

  // The Verge / Duet CMS: extract strictly the article body <p> paragraphs, excluding widgets/cards/CTAs
  const vergeParagraphs = Array.from(
    doc.querySelectorAll(
      '.duet--article--article-body-component:not(.duet--article--block-placement) p, p.duet--article--standard-paragraph'
    )
  ).filter((p) => {
    if (p.closest('form, .duet--cta--newsletter, .duet--article--product-card, .tly2fw0')) {
      return false;
    }
    const txt = cleanText(p.textContent || '');
    return txt.length > 0 && !BOILERPLATE_TEXT_REGEX.test(txt);
  });

  if (vergeParagraphs.length > 0) {
    const vergeWrapper = doc.createElement('div');
    for (const p of vergeParagraphs) {
      vergeWrapper.appendChild(p.cloneNode(true));
    }
    const vergeSanitized = sanitizeArticleHtml(vergeWrapper.innerHTML, article.link, article.title);
    const vergeBody = DOMPurify.sanitize(vergeSanitized, {
      RETURN_DOM: true,
      ALLOWED_TAGS: [],
      ALLOWED_ATTR: [],
    });
    const vergePlain = cleanText(vergeBody?.textContent || '');
    if (vergePlain.length >= 80) {
      return {
        id: article.id,
        title,
        contentHtml: vergeSanitized,
        textContent: vergePlain,
        length: vergePlain.length,
        excerpt: vergePlain.slice(0, 180),
        byline,
        siteName,
        isScraped: true,
      };
    }
  }

  const semanticSelector =
    '[itemprop="articleBody"], .article-body, .article-content, .entry-content, .post-content, .story-body, .post-body, .article__body, .story__body, .newsletter-body, .newsletter-content';
  const candidates = Array.from(
    doc.querySelectorAll(`article, main, [role="main"], ${semanticSelector}, div, section`)
  );

  let bestEl: Element | null = null;
  let bestScore = -1;

  for (const el of candidates) {
    const tag = el.tagName.toLowerCase();
    // Skip outer multi-article listing/grid containers
    if (tag !== 'article' && el.querySelectorAll('article').length >= 2) continue;

    const text = cleanText(el.textContent || '');
    const textLen = text.length;
    if (textLen < 180) continue;

    const linkTextLen = Array.from(el.querySelectorAll('a')).reduce(
      (sum, a) => sum + cleanText(a.textContent || '').length,
      0
    );
    const linkDensity = linkTextLen / Math.max(1, textLen);
    if (linkDensity > 0.38) continue;

    const proseParagraphs = Array.from(el.querySelectorAll('p')).filter((p) => {
      const pText = cleanText(p.textContent || '');
      return pText.length >= 25 && !BOILERPLATE_TEXT_REGEX.test(pText);
    });
    const pTextLen = proseParagraphs.reduce((sum, p) => sum + cleanText(p.textContent || '').length, 0);
    if (pTextLen < 100 && proseParagraphs.length === 0) continue;

    const directParagraphs = el.querySelectorAll(':scope > p, :scope > div > p').length;
    const commas = (text.match(/[,.]/g) || []).length;
    const nonProseLen = Math.max(0, textLen - pTextLen);

    let score = (pTextLen * 1.65 + nonProseLen * 0.25) * (1 - linkDensity) + directParagraphs * 45 + commas * 3.5;

    if (el.matches(semanticSelector)) {
      score *= 1.95;
    } else if (tag === 'article') {
      score *= 1.55;
    } else if (tag === 'main' || el.getAttribute('role') === 'main') {
      score *= 1.05;
    }

    if (pTextLen > 120 && textLen > pTextLen * 2.2) {
      score *= 0.42;
    }

    if (score > bestScore) {
      bestScore = score;
      bestEl = el;
    }
  }

  if (!bestEl) return null;

  const workingCopy = bestEl.cloneNode(true) as Element;
  stripExternalSections(workingCopy);

  const sanitized = sanitizeArticleHtml(workingCopy.innerHTML, article.link, article.title);
  const plainBody = DOMPurify.sanitize(sanitized, {
    RETURN_DOM: true,
    ALLOWED_TAGS: [],
    ALLOWED_ATTR: [],
  });
  const plain = cleanText(plainBody?.textContent || '');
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
  const isTheVergeArticle = (() => {
    try {
      const host = new URL(article.link).hostname.toLowerCase();
      return host === 'theverge.com' || host.endsWith('.theverge.com');
    } catch {
      return false;
    }
  })();

  const isKillTheNewsletterArticle = (() => {
    try {
      const host = new URL(article.link).hostname.toLowerCase();
      return host === 'kill-the-newsletter.com' || host.endsWith('.kill-the-newsletter.com');
    } catch {
      return false;
    }
  })();

  const isCacheValid = (entry?: ArticleContentData): entry is ArticleContentData => {
    if (!entry || !entry.isScraped || entry.contentHtml.length <= 120) return false;
    if (STALE_NOISE_MARKER_REGEX.test(entry.textContent)) return false;
    if (isKillTheNewsletterArticle && entry.textContent.length < 300) return false;
    if (isTheVergeArticle && /<(h[1-6]|ul|ol|form)\b/i.test(entry.contentHtml)) {
      return false;
    }
    return true;
  };

  const mem = contentCache.get(article.id);
  if (isCacheValid(mem)) {
    return mem;
  }

  const disk = loadDiskCache()[article.id];
  if (isCacheValid(disk)) {
    setContentCache(article.id, disk);
    return disk;
  }

  try {
    const res = await proxyFetch(article.link, undefined, undefined, signal);
    if (res.body) {
      const scraped = extractReadableContent(res.body, article);
      if (scraped && scraped.contentHtml.length > 100) {
        setContentCache(article.id, scraped);
        saveToDiskCache(scraped);
        return scraped;
      }
    }
  } catch {
    // fallback to RSS content
  }

  const rawFallback =
    (article.content && article.content.trim()) ||
    `<p>${escapeHtmlAttr(article.contentSnippet || article.title)}</p>`;
  const sanitizedFallback = sanitizeArticleHtml(rawFallback, article.link, article.title);
  const plainBody = DOMPurify.sanitize(sanitizedFallback, {
    RETURN_DOM: true,
    ALLOWED_TAGS: [],
    ALLOWED_ATTR: [],
  });
  const plain = cleanText(plainBody?.textContent || '');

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
  setContentCache(article.id, fallback);
  return fallback;
}

const YOUTUBE_PATTERN =
  /(?:youtube(?:-nocookie)?\.com\/(?:embed\/|watch\?v=|v\/|shorts\/)|youtu\.be\/)([a-zA-Z0-9_-]{11})/i;

function isValidArticleImage(url: string): string | null {
  const trimmed = url.trim();
  if (!trimmed || trimmed.startsWith('data:')) return null;
  const lower = trimmed.toLowerCase();
  if (
    lower.includes('favicon') ||
    lower.endsWith('.ico') ||
    lower.includes('pixel.gif') ||
    lower.includes('tracker') ||
    lower.includes('/sprite') ||
    lower.includes('doubleclick')
  ) {
    return null;
  }
  return getSafeUrl(trimmed) || null;
}

export function extractPrimaryArticleImage(
  article: { imageUrl?: string; content?: string },
  fullContentHtml?: string,
  fallbackImageUrl?: string
): string | null {
  if (article.imageUrl) {
    const valid = isValidArticleImage(article.imageUrl);
    if (valid) return valid;
  }

  const sources = [article.content || '', fullContentHtml || ''];
  const imgRegex = /<img[^>]+src=["']([^"'>]+)["']/gi;
  for (const html of sources) {
    if (!html) continue;
    imgRegex.lastIndex = 0;
    let match: RegExpExecArray | null;
    while ((match = imgRegex.exec(html)) !== null) {
      const valid = isValidArticleImage(match[1]);
      if (valid) return valid;
    }
  }

  const ytMatch = `${article.content || ''} ${fullContentHtml || ''}`.match(YOUTUBE_PATTERN);
  if (ytMatch?.[1]) {
    return `https://img.youtube.com/vi/${ytMatch[1]}/hqdefault.jpg`;
  }

  if (fallbackImageUrl) {
    return isValidArticleImage(fallbackImageUrl);
  }
  return null;
}

export function normalizeImageSignature(rawUrl: string): { exact: string; pathKey: string; fileStem: string } {
  const exact = rawUrl.trim().toLowerCase();
  try {
    const parsed = new URL(rawUrl.trim());
    const host = parsed.hostname.toLowerCase().replace(/^www\./, '');
    const path = stripTrailingSlashes(parsed.pathname.toLowerCase());
    const base = path.split('/').pop() || '';
    const fileStem = base
      .replace(/-\d+x\d+(?=\.[a-z0-9]+$)/i, '')
      .replace(/\.[a-z0-9]+$/i, '');
    return {
      exact,
      pathKey: `${host}${path}`,
      fileStem: fileStem.length >= 8 && !/^(image|photo|cover|thumb|thumbnail|default|banner|featured)$/.test(fileStem) ? fileStem : '',
    };
  } catch {
    return { exact, pathKey: exact, fileStem: '' };
  }
}

export function stripCoverImageFromHtml(html: string, coverUrls: Array<string | null | undefined>): string {
  if (!html) return '';
  const coverSigs = coverUrls
    .filter((u): u is string => Boolean(u && u.trim()))
    .map((u) => normalizeImageSignature(u));
  if (coverSigs.length === 0) return html;

  const isCoverMatch = (candidateUrl: string): boolean => {
    const cand = normalizeImageSignature(candidateUrl);
    return coverSigs.some(
      (cov) =>
        cov.exact === cand.exact ||
        (cov.pathKey && cov.pathKey === cand.pathKey) ||
        (cov.fileStem && cov.fileStem === cand.fileStem)
    );
  };

  const body = DOMPurify.sanitize(html, {
    RETURN_DOM: true,
    ADD_TAGS: ['video', 'audio', 'source', 'iframe'],
    ADD_ATTR: [
      'target',
      'referrerpolicy',
      'controls',
      'playsinline',
      'preload',
      'poster',
      'type',
      'sandbox',
      'allow',
      'allowfullscreen',
      'loading',
      'title',
      'data-embed-kind',
    ],
  });
  if (!body) return html;

  // Re-verify every iframe src against our strict embed allowlist after DOMPurify
  Array.from(body.querySelectorAll('iframe')).forEach((iframe) => {
    const embed = normalizeAllowedEmbedUrl(iframe.getAttribute('src') || '');
    const safeEmbedSrc = embed ? getVerifiedHttpsEmbedSrc(embed.src) : null;
    if (!embed || !safeEmbedSrc) {
      iframe.remove();
    } else {
      iframe.setAttribute('src', safeEmbedSrc);
      iframe.setAttribute('sandbox', 'allow-scripts allow-same-origin allow-presentation allow-popups');
      iframe.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
      iframe.setAttribute(
        'allow',
        'accelerometer; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen'
      );
      iframe.setAttribute('allowfullscreen', '');
      iframe.setAttribute('loading', 'lazy');
      iframe.setAttribute('data-embed-kind', embed.kind);
    }
  });

  Array.from(body.querySelectorAll('img')).forEach((img) => {
    const src = img.getAttribute('src') || '';
    if (!src || !isCoverMatch(src)) return;
    const anchor = img.closest('a');
    const figure = img.closest('figure');
    img.remove();
    if (anchor && !anchor.querySelector('img, video, audio, iframe') && !cleanText(anchor.textContent || '')) {
      anchor.remove();
    }
    if (figure && !figure.querySelector('img, video, audio, iframe')) {
      figure.remove();
    }
  });

  Array.from(body.querySelectorAll('a, p, div, figure')).forEach((el) => {
    if (!el.querySelector('img, video, audio, iframe') && !cleanText(el.textContent || '')) {
      el.remove();
    }
  });

  return body.innerHTML.trim();
}
