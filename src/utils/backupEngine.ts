import { AppSettings, Article, Feed, RedditPost, Subreddit } from '../types';

function isRedditFeedUrl(rawUrl: string): boolean {
  try {
    const host = new URL(rawUrl).hostname.toLowerCase();
    return host === 'reddit.com' || host.endsWith('.reddit.com');
  } catch {
    return false;
  }
}

export function exportOpml(feeds: Feed[]): string {
  const filtered = feeds.filter((f) => !isRedditFeedUrl(f.feedUrl));
  const escapeXml = (s: string) =>
    (s || '')
      .replace(/&/g, '&amp;')
      .replace(/"/g, '&quot;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;');

  const outlines = filtered
    .map(
      (f) =>
        `    <outline type="rss" text="${escapeXml(f.title)}" title="${escapeXml(f.title)}" xmlUrl="${escapeXml(f.feedUrl)}" htmlUrl="${escapeXml(f.link || f.feedUrl)}" />`
    )
    .join('\n');

  return `<?xml version="1.0" encoding="UTF-8"?>
<opml version="1.0">
  <head>
    <title>Flusso2 Subscriptions</title>
  </head>
  <body>
${outlines}
  </body>
</opml>`;
}

export function parseOpml(xml: string): { title: string; feedUrl: string; link: string }[] {
  const parser = new DOMParser();
  const doc = parser.parseFromString(xml, 'application/xml');
  const outlines = Array.from(doc.querySelectorAll('outline[xmlUrl], outline[xmlurl]'));
  const results: { title: string; feedUrl: string; link: string }[] = [];
  const seen = new Set<string>();

  for (const el of outlines) {
    const rawXml = (el.getAttribute('xmlUrl') || el.getAttribute('xmlurl') || '').trim();
    if (!rawXml || (!rawXml.startsWith('http://') && !rawXml.startsWith('https://'))) continue;
    if (seen.has(rawXml.toLowerCase())) continue;
    seen.add(rawXml.toLowerCase());

    const title = el.getAttribute('title') || el.getAttribute('text') || rawXml;
    const link = el.getAttribute('htmlUrl') || el.getAttribute('htmlurl') || rawXml;
    results.push({ title, feedUrl: rawXml, link });
  }

  return results;
}

export function exportJsonBackup(data: {
  feeds: Feed[];
  articles: Article[];
  subreddits: Subreddit[];
  redditPosts: RedditPost[];
  settings: AppSettings;
}): string {
  return JSON.stringify(
    {
      app: 'flusso2',
      version: 2,
      exportedAt: Date.now(),
      ...data,
    },
    null,
    2
  );
}

export function downloadFile(content: string, filename: string, mimeType: string) {
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}
