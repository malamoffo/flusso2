import React, { useRef } from 'react';
import { motion, useReducedMotion, useScroll, useTransform } from 'motion/react';

interface ParallaxCardImageProps {
  src: string;
  scrollRootRef?: React.RefObject<HTMLDivElement | null>;
  className?: string;
  onError?: () => void;
  onClick?: (e: React.MouseEvent<HTMLDivElement>) => void;
  imgClassName?: string;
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
  const prefersReducedMotion = useReducedMotion();

  const { scrollYProgress } = useScroll({
    target: containerRef,
    container: scrollRootRef,
    offset: ['start end', 'end start'],
  });

  // Gentle vertical drift (-3.5% to +3.5%) paired with scale 1.08 (+4% bleed per side)
  // prevents empty edge gaps for any image height without cropping tall images.
  const parallaxY = useTransform(scrollYProgress, [0, 1], ['-3.5%', '3.5%']);

  return (
    <div
      ref={containerRef}
      onClick={onClick}
      className={`relative overflow-hidden w-full rounded-2xl bg-black/30 border border-white/10 ${className}`}
    >
      <motion.img
        src={src}
        alt=""
        referrerPolicy="no-referrer"
        loading="lazy"
        onError={onError}
        style={
          prefersReducedMotion
            ? undefined
            : { y: parallaxY, scale: 1.08 }
        }
        className={`w-full h-auto block will-change-transform ${imgClassName}`}
      />
    </div>
  );
});
