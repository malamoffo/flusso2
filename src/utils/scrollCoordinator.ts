export interface ScrollRootBounds {
  top: number;
  bottom: number;
  height: number;
}

type ScrollSubscriber = (rootRect: ScrollRootBounds) => void;

interface RootEntry {
  subscribers: Set<ScrollSubscriber>;
  rafId: number;
  resizeObserver: ResizeObserver | null;
  cleanup: () => void;
}

const elementRoots = new WeakMap<HTMLElement, RootEntry>();
let windowRoot: RootEntry | null = null;

function createRootEntry(root: HTMLElement | null): RootEntry {
  const subscribers = new Set<ScrollSubscriber>();

  const flush = () => {
    entry.rafId = 0;
    const rect: ScrollRootBounds = root
      ? root.getBoundingClientRect()
      : { top: 0, bottom: window.innerHeight, height: window.innerHeight };

    subscribers.forEach((cb) => {
      cb(rect);
    });
  };

  const schedule = () => {
    if (entry.rafId === 0) {
      entry.rafId = window.requestAnimationFrame(flush);
    }
  };

  const target: HTMLElement | Window = root ?? window;
  target.addEventListener('scroll', schedule, { passive: true });
  window.addEventListener('resize', schedule, { passive: true });
  window.addEventListener('flusso:refresh-visible', schedule);

  let resizeObserver: ResizeObserver | null = null;
  if (root && typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(schedule);
    resizeObserver.observe(root);
  }

  const entry: RootEntry = {
    subscribers,
    rafId: 0,
    resizeObserver,
    cleanup: () => {
      if (entry.rafId !== 0) {
        window.cancelAnimationFrame(entry.rafId);
        entry.rafId = 0;
      }
      target.removeEventListener('scroll', schedule);
      window.removeEventListener('resize', schedule);
      window.removeEventListener('flusso:refresh-visible', schedule);
      resizeObserver?.disconnect();
    },
  };

  return entry;
}

/**
 * Shared scroll/resize frame coordinator per scroll container.
 * Avoids attaching hundreds of per-card listeners/ResizeObservers and reads
 * the scroll container bounding rect once per animation frame.
 */
export function subscribeScrollRoot(
  root: HTMLElement | null,
  subscriber: ScrollSubscriber
): { trigger: () => void; unsubscribe: () => void } {
  let entry: RootEntry;
  if (root) {
    const existing = elementRoots.get(root);
    if (existing) {
      entry = existing;
    } else {
      entry = createRootEntry(root);
      elementRoots.set(root, entry);
    }
  } else {
    if (!windowRoot) {
      windowRoot = createRootEntry(null);
    }
    entry = windowRoot;
  }

  entry.subscribers.add(subscriber);

  const trigger = () => {
    const rect: ScrollRootBounds = root
      ? root.getBoundingClientRect()
      : { top: 0, bottom: window.innerHeight, height: window.innerHeight };
    subscriber(rect);
  };

  const unsubscribe = () => {
    entry.subscribers.delete(subscriber);
    if (entry.subscribers.size === 0) {
      entry.cleanup();
      if (root) {
        elementRoots.delete(root);
      } else if (windowRoot === entry) {
        windowRoot = null;
      }
    }
  };

  return { trigger, unsubscribe };
}
