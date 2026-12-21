import { getSafeUrl } from '../services/rssEngine';

const MAX_TRACKED_URLS = 500;
const MAX_CONCURRENT = 3;

const preloadedUrls = new Set<string>();
const failedUrls = new Set<string>();
const inFlightUrls = new Set<string>();
const queue: string[] = [];
const queuedSet = new Set<string>();
let activeCount = 0;
let drainScheduled = false;

function pruneSet(set: Set<string>): void {
  while (set.size > MAX_TRACKED_URLS) {
    const first = set.values().next().value;
    if (typeof first === 'string') {
      set.delete(first);
    } else {
      break;
    }
  }
}

function scheduleDrain(): void {
  if (drainScheduled) return;
  drainScheduled = true;

  const run = () => {
    drainScheduled = false;
    drainQueue();
  };

  if (typeof window === 'undefined') return;

  if (typeof window.requestIdleCallback === 'function') {
    window.requestIdleCallback(run, { timeout: 350 });
  } else {
    globalThis.setTimeout(run, 60);
  }
}

function drainQueue(): void {
  while (activeCount < MAX_CONCURRENT && queue.length > 0) {
    const nextUrl = queue.shift()!;
    queuedSet.delete(nextUrl);

    if (preloadedUrls.has(nextUrl) || failedUrls.has(nextUrl) || inFlightUrls.has(nextUrl)) {
      continue;
    }

    activeCount++;
    inFlightUrls.add(nextUrl);

    const img = new Image();
    img.referrerPolicy = 'no-referrer';
    img.decoding = 'async';

    const finish = (ok: boolean) => {
      inFlightUrls.delete(nextUrl);
      activeCount = Math.max(0, activeCount - 1);
      if (ok) {
        preloadedUrls.add(nextUrl);
        pruneSet(preloadedUrls);
      } else {
        failedUrls.add(nextUrl);
        pruneSet(failedUrls);
      }
      if (queue.length > 0) {
        scheduleDrain();
      }
    };

    img.onload = () => finish(true);
    img.onerror = () => finish(false);
    img.src = nextUrl;
  }
}

export function isImagePreloaded(url?: string): boolean {
  if (!url) return false;
  const safe = getSafeUrl(url);
  return Boolean(safe && preloadedUrls.has(safe));
}

export function preloadImages(rawUrls: Array<string | undefined | null>, priority = false): void {
  if (typeof window === 'undefined') return;
  let added = false;

  const list = priority ? [...rawUrls].reverse() : rawUrls;
  for (const raw of list) {
    if (!raw) continue;
    const safe = getSafeUrl(raw);
    if (!safe) continue;
    if (
      preloadedUrls.has(safe) ||
      failedUrls.has(safe) ||
      inFlightUrls.has(safe) ||
      queuedSet.has(safe)
    ) {
      continue;
    }
    if (priority) {
      queue.unshift(safe);
    } else {
      queue.push(safe);
    }
    queuedSet.add(safe);
    added = true;
  }

  if (added) {
    scheduleDrain();
  }
}
