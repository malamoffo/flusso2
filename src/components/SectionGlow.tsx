import React, { memo } from 'react';

export type SectionGlowVariant = 'saved' | 'inbox' | 'reddit';

interface SectionGlowProps {
  variant: SectionGlowVariant;
  themeColorRgb?: string;
  className?: string;
}

export const SectionGlow: React.FC<SectionGlowProps> = memo(({
  variant,
  themeColorRgb = '59, 130, 246',
  className = '',
}) => {
  return (
    <div
      className={`pointer-events-none absolute inset-0 overflow-hidden select-none z-0 ${className}`}
      aria-hidden="true"
    >
      {variant === 'saved' && (
        <>
          <div
            className="absolute -top-[16%] left-1/2 -translate-x-1/2 w-[135%] h-[68%] opacity-90"
            style={{
              background:
                'radial-gradient(ellipse at center, rgba(245, 158, 11, 0.28) 0%, rgba(217, 119, 6, 0.14) 38%, transparent 72%)',
            }}
          />
          <div
            className="absolute top-[26%] -right-[20%] w-[85vw] h-[58vh] opacity-75"
            style={{
              background:
                'radial-gradient(circle at center, rgba(234, 179, 8, 0.20) 0%, rgba(245, 158, 11, 0.08) 42%, transparent 72%)',
            }}
          />
          <div
            className="absolute -bottom-[14%] -left-[16%] w-[80vw] h-[52vh] opacity-70"
            style={{
              background: 'radial-gradient(circle at center, rgba(217, 119, 6, 0.18) 0%, rgba(217, 119, 6, 0.06) 40%, transparent 70%)',
            }}
          />
        </>
      )}

      {variant === 'inbox' && (
        <>
          <div
            className="absolute -top-[18%] left-1/2 -translate-x-1/2 w-[138%] h-[70%] opacity-95"
            style={{
              background: `radial-gradient(ellipse at center, rgba(${themeColorRgb}, 0.30) 0%, rgba(79, 70, 229, 0.15) 38%, transparent 72%)`,
            }}
          />
          <div
            className="absolute top-[22%] -left-[20%] w-[85vw] h-[58vh] opacity-75"
            style={{
              background: `radial-gradient(circle at center, rgba(${themeColorRgb}, 0.21) 0%, rgba(59, 130, 246, 0.08) 42%, transparent 72%)`,
            }}
          />
          <div
            className="absolute -bottom-[16%] -right-[16%] w-[82vw] h-[54vh] opacity-70"
            style={{
              background: 'radial-gradient(circle at center, rgba(99, 102, 241, 0.19) 0%, rgba(99, 102, 241, 0.06) 40%, transparent 70%)',
            }}
          />
        </>
      )}

      {variant === 'reddit' && (
        <>
          <div
            className="absolute -top-[16%] left-1/2 -translate-x-1/2 w-[135%] h-[68%] opacity-95"
            style={{
              background:
                'radial-gradient(ellipse at center, rgba(168, 85, 247, 0.30) 0%, rgba(147, 51, 234, 0.15) 38%, transparent 72%)',
            }}
          />
          <div
            className="absolute top-[20%] -right-[18%] w-[82vw] h-[58vh] opacity-80"
            style={{
              background:
                'radial-gradient(circle at center, rgba(249, 115, 22, 0.21) 0%, rgba(234, 88, 12, 0.09) 42%, transparent 72%)',
            }}
          />
          <div
            className="absolute -bottom-[14%] -left-[16%] w-[82vw] h-[54vh] opacity-70"
            style={{
              background: 'radial-gradient(circle at center, rgba(192, 38, 211, 0.19) 0%, rgba(192, 38, 211, 0.06) 40%, transparent 70%)',
            }}
          />
        </>
      )}
    </div>
  );
});

SectionGlow.displayName = 'SectionGlow';
