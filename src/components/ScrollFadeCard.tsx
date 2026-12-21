import React, { useEffect, useRef } from 'react';

interface ScrollFadeCardProps {
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  className?: string;
  bottomObstruction?: number;
  topInset?: number;
  disabled?: boolean;
  children: React.ReactNode;
  [key: `data-${string}`]: string | undefined;
}

function findScrollParent(el: HTMLElement | null): HTMLElement | null {
  let node = el?.parentElement ?? null;
  while (node) {
    const style = window.getComputedStyle(node);
    const overflowY = style.overflowY;
    if ((overflowY === 'auto' || overflowY === 'scroll') && node.scrollHeight >= node.clientHeight) {
      return node;
    }
    node = node.parentElement;
  }
  return null;
}

export const ScrollFadeCard = React.memo(function ScrollFadeCard({
  scrollRootRef,
  className = '',
  bottomObstruction = 88,
  topInset = 10,
  disabled = false,
  children,
  ...rest
}: ScrollFadeCardProps) {
  const wrapperRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const el = wrapperRef.current;
    if (!el) return;

    if (disabled) {
      el.style.opacity = '1';
      el.style.transform = 'none';
      el.style.filter = 'none';
      el.style.willChange = 'auto';
      return;
    }

    const scrollEl = scrollRootRef?.current ?? findScrollParent(el);
    let rafId = 0;
    let lastMode: 'none' | 'visible' | 'hidden' | 'fading' = 'none';
    let lastEased = -1;
    let lastTopFlag = false;

    const updateFade = () => {
      rafId = 0;
      const rect = el.getBoundingClientRect();
      if (rect.height <= 0) return;

      const rootRect = scrollEl
        ? scrollEl.getBoundingClientRect()
        : { top: 0, bottom: window.innerHeight, height: window.innerHeight };

      if (rect.bottom < rootRect.top - 120 || rect.top > rootRect.bottom + 120) {
        if (lastMode !== 'hidden') {
          el.style.opacity = '0';
          el.style.filter = 'none';
          el.style.willChange = 'auto';
          lastMode = 'hidden';
          lastEased = 0;
        }
        return;
      }

      const effectiveTop = rootRect.top + topInset;
      const effectiveBottom = Math.max(effectiveTop + 1, rootRect.bottom - bottomObstruction);
      const fadeZone = Math.max(1, Math.min(260, rect.height * 0.85));

      const topVis = Math.max(0, Math.min(1, (rect.bottom - effectiveTop) / fadeZone));
      const bottomVis = Math.max(0, Math.min(1, (effectiveBottom - rect.top) / fadeZone));
      const raw = Math.min(topVis, bottomVis);
      const eased = raw * raw * (3 - 2 * raw);

      if (eased >= 0.999) {
        if (lastMode !== 'visible') {
          el.style.opacity = '1';
          el.style.transform = 'none';
          el.style.filter = 'none';
          el.style.willChange = 'auto';
          lastMode = 'visible';
          lastEased = 1;
        }
        return;
      }

      if (eased <= 0.001) {
        if (lastMode !== 'hidden') {
          el.style.opacity = '0';
          el.style.filter = 'none';
          el.style.willChange = 'auto';
          lastMode = 'hidden';
          lastEased = 0;
        }
        return;
      }

      const isExitingTop = topVis < bottomVis;
      if (
        lastMode === 'fading' &&
        isExitingTop === lastTopFlag &&
        Math.abs(eased - lastEased) < 0.002
      ) {
        return;
      }

      const driftY = (1 - eased) * (isExitingTop ? -22 : 22);
      const scale = 0.84 + 0.16 * eased;
      const blurPx = (1 - eased) * 12;

      if (lastMode !== 'fading') {
        el.style.willChange = 'opacity, transform, filter';
        lastMode = 'fading';
      }
      lastEased = eased;
      lastTopFlag = isExitingTop;

      el.style.opacity = eased.toFixed(3);
      el.style.transform = `translate3d(0, ${driftY.toFixed(2)}px, 0) scale(${scale.toFixed(4)})`;
      el.style.filter = blurPx >= 0.25 ? `blur(${blurPx.toFixed(1)}px)` : 'none';
    };

    const scheduleUpdate = () => {
      if (rafId === 0) {
        rafId = window.requestAnimationFrame(updateFade);
      }
    };

    updateFade();

    const target: HTMLElement | Window = scrollEl ?? window;
    target.addEventListener('scroll', scheduleUpdate, { passive: true });
    window.addEventListener('resize', scheduleUpdate, { passive: true });
    window.addEventListener('flusso:refresh-visible', scheduleUpdate);

    let resizeObserver: ResizeObserver | null = null;
    if (typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver(scheduleUpdate);
      resizeObserver.observe(el);
    }

    return () => {
      if (rafId !== 0) window.cancelAnimationFrame(rafId);
      target.removeEventListener('scroll', scheduleUpdate);
      window.removeEventListener('resize', scheduleUpdate);
      window.removeEventListener('flusso:refresh-visible', scheduleUpdate);
      resizeObserver?.disconnect();
    };
  }, [scrollRootRef, bottomObstruction, topInset, disabled]);

  return (
    <div
      ref={wrapperRef}
      style={{ transformOrigin: 'center center', contain: 'layout style' }}
      className={className}
      {...rest}
    >
      {children}
    </div>
  );
});
