import { useEffect, useRef } from 'react';

const pendingGetters = new Map<string, () => unknown>();
let listenersAttached = false;

function flushAllPending(): void {
  if (pendingGetters.size === 0) return;
  pendingGetters.forEach((getValue, key) => {
    try {
      localStorage.setItem(key, JSON.stringify(getValue()));
    } catch {
      // ignore storage quota errors
    }
  });
  pendingGetters.clear();
}

function ensureFlushListeners(): void {
  if (listenersAttached || typeof window === 'undefined') return;
  listenersAttached = true;

  window.addEventListener('pagehide', flushAllPending);
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') {
      flushAllPending();
    }
  });
}

/**
 * Debounces JSON serialization + synchronous localStorage writes so rapid state
 * transitions (scroll-to-read, favorites, podcast playback seeks) don't stall frames.
 * Defers JSON.stringify until timer flush or pagehide/visibilitychange=hidden.
 */
export function useDebouncedStorage<T>(key: string, value: T, delayMs = 600): void {
  const isFirstRenderRef = useRef(true);
  const timerRef = useRef<number | null>(null);
  const latestValueRef = useRef<T>(value);
  latestValueRef.current = value;

  useEffect(() => {
    ensureFlushListeners();
  }, []);

  useEffect(() => {
    if (isFirstRenderRef.current) {
      isFirstRenderRef.current = false;
      return;
    }

    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current);
    }

    pendingGetters.set(key, () => latestValueRef.current);

    timerRef.current = window.setTimeout(() => {
      timerRef.current = null;
      pendingGetters.delete(key);
      try {
        localStorage.setItem(key, JSON.stringify(latestValueRef.current));
      } catch {
        // ignore quota errors
      }
    }, delayMs);

    return () => {
      if (timerRef.current !== null) {
        window.clearTimeout(timerRef.current);
        timerRef.current = null;
      }
    };
  }, [key, value, delayMs]);
}
