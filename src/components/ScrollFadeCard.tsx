import React, { useEffect, useRef } from 'react';

interface ScrollFadeCardProps {
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  className?: string;
  bottomObstruction?: number;
  topInset?: number;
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
  children,
  ...rest
}: ScrollFadeCardProps) {
  const wrapperRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const el = wrapperRef.current;
    if (!el) return;

    const scrollEl = scrollRootRef?.current ?? findScrollParent(el);
    let rafId = 0;

    const updateFade = () => {
      rafId = 0;
      const rect = el.getBoundingClientRect();
      if (rect.height <= 0) return;

      const rootRect = scrollEl
        ? scrollEl.getBoundingClientRect()
        : { top: 0, bottom: window.innerHeight, height: window.innerHeight };

      const effectiveTop = rootRect.top + topInset;
      const effectiveBottom = Math.max(effectiveTop + 1, rootRect.bottom - bottomObstruction);
      const fadeZone = Math.max(1, Math.min(200, rect.height * 0.65));

      const topVis = Math.max(0, Math.min(1, (rect.bottom - effectiveTop) / fadeZone));
      const bottomVis = Math.max(0, Math.min(1, (effectiveBottom - rect.top) / fadeZone));
      const raw = Math.min(topVis, bottomVis);
      const eased = raw * raw * (3 - 2 * raw);

      const isExitingTop = topVis < bottomVis;
      const driftY = (1 - eased) * (isExitingTop ? -12 : 12);
      const scale = 0.9 + 0.1 * eased;
      const blurPx = (1 - eased) * 6.5;

      el.style.opacity = eased.toFixed(3);
      el.style.transform =
        eased >= 0.999
          ? 'translate3d(0, 0px, 0) scale(1)'
          : `translate3d(0, ${driftY.toFixed(2)}px, 0) scale(${scale.toFixed(4)})`;
      el.style.filter = blurPx >= 0.25 ? `blur(${blurPx.toFixed(2)}px)` : 'none';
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

    let resizeObserver: ResizeObserver | null = null;
    if (typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver(scheduleUpdate);
      resizeObserver.observe(el);
    }

    return () => {
      if (rafId !== 0) window.cancelAnimationFrame(rafId);
      target.removeEventListener('scroll', scheduleUpdate);
      window.removeEventListener('resize', scheduleUpdate);
      resizeObserver?.disconnect();
    };
  }, [scrollRootRef, bottomObstruction, topInset]);

  return (
    <div
      ref={wrapperRef}
      style={{ transformOrigin: 'center center' }}
      className={`will-change-[opacity,transform,filter] ${className}`}
      {...rest}
    >
      {children}
    </div>
  );
});
