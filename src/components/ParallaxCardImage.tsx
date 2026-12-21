import React, { useEffect, useRef } from 'react';
import { isImagePreloaded } from '../utils/imagePreloader';

interface ParallaxCardImageProps {
  src: string;
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  className?: string;
  onError?: () => void;
  onClick?: (e: React.MouseEvent<HTMLDivElement>) => void;
  imgClassName?: string;
}

const PARALLAX_SCALE = 1.28;
const PARALLAX_MAX_PCT = 12.5; // < 14% bleed from 1.28 scale -> zero empty edge gaps for any height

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

export const ParallaxCardImage = React.memo(function ParallaxCardImage({
  src,
  scrollRootRef,
  className = '',
  onError,
  onClick,
  imgClassName = '',
}: ParallaxCardImageProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const imgRef = useRef<HTMLImageElement>(null);

  useEffect(() => {
    const containerEl = containerRef.current;
    const imgEl = imgRef.current;
    if (!containerEl || !imgEl) return;

    const scrollEl = scrollRootRef?.current ?? findScrollParent(containerEl);
    let rafId = 0;
    let lastShiftPct = Number.NaN;

    const updateParallax = () => {
      rafId = 0;
      const rect = containerEl.getBoundingClientRect();
      if (rect.height <= 0) return;

      const rootRect = scrollEl
        ? scrollEl.getBoundingClientRect()
        : { top: 0, bottom: window.innerHeight, height: window.innerHeight };

      if (rect.bottom < rootRect.top - 100 || rect.top > rootRect.bottom + 100) {
        return;
      }

      const rootCenterY = rootRect.top + rootRect.height * 0.5;
      const cardCenterY = rect.top + rect.height * 0.5;
      const travelRange = Math.max(1, (rootRect.height + rect.height) * 0.5);
      const progress = Math.max(-1, Math.min(1, (cardCenterY - rootCenterY) / travelRange));

      // Move opposite to scroll travel so the image glides smoothly inside its rounded frame
      const shiftPct = -progress * PARALLAX_MAX_PCT;
      if (!Number.isNaN(lastShiftPct) && Math.abs(shiftPct - lastShiftPct) < 0.01) {
        return;
      }
      lastShiftPct = shiftPct;
      imgEl.style.transform = `translate3d(0, ${shiftPct.toFixed(3)}%, 0) scale(${PARALLAX_SCALE})`;
    };

    const scheduleUpdate = () => {
      if (rafId === 0) {
        rafId = window.requestAnimationFrame(updateParallax);
      }
    };

    updateParallax();

    const target: HTMLElement | Window = scrollEl ?? window;
    target.addEventListener('scroll', scheduleUpdate, { passive: true });
    window.addEventListener('resize', scheduleUpdate, { passive: true });
    window.addEventListener('flusso:refresh-visible', scheduleUpdate);
    imgEl.addEventListener('load', scheduleUpdate);

    let resizeObserver: ResizeObserver | null = null;
    if (typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver(scheduleUpdate);
      resizeObserver.observe(containerEl);
    }

    return () => {
      if (rafId !== 0) window.cancelAnimationFrame(rafId);
      target.removeEventListener('scroll', scheduleUpdate);
      window.removeEventListener('resize', scheduleUpdate);
      window.removeEventListener('flusso:refresh-visible', scheduleUpdate);
      imgEl.removeEventListener('load', scheduleUpdate);
      resizeObserver?.disconnect();
    };
  }, [src, scrollRootRef]);

  return (
    <div
      ref={containerRef}
      onClick={onClick}
      style={{ contain: 'paint' }}
      className={`relative overflow-hidden w-full rounded-2xl bg-black/30 border border-white/10 ${className}`}
    >
      <img
        ref={imgRef}
        src={src}
        alt=""
        referrerPolicy="no-referrer"
        decoding="async"
        loading={isImagePreloaded(src) ? 'eager' : 'lazy'}
        onError={onError}
        style={{
          transform: `translate3d(0, 0%, 0) scale(${PARALLAX_SCALE})`,
          transformOrigin: 'center center',
        }}
        className={`w-full h-auto block will-change-transform ${imgClassName}`}
      />
    </div>
  );
});
