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
      className={`pointer-events-none absolute inset-0 overflow-hidden select-none z-0 transform-gpu will-change-transform ${className}`}
      aria-hidden="true"
    >
      {variant === 'saved' && (
        <>
          <div
            className="absolute -top-[12%] left-1/2 -translate-x-1/2 w-[115%] h-[58%] rounded-full blur-[90px] transform-gpu will-change-transform opacity-90 transition-opacity duration-700"
            style={{
              background:
                'radial-gradient(ellipse at center, rgba(245, 158, 11, 0.34) 0%, rgba(217, 119, 6, 0.18) 48%, transparent 76%)',
            }}
          />
          <div
            className="absolute top-[32%] -right-[15%] w-[68vw] h-[48vh] rounded-full blur-[100px] transform-gpu will-change-transform opacity-75 transition-opacity duration-700"
            style={{
              background:
                'radial-gradient(circle at center, rgba(234, 179, 8, 0.24) 0%, rgba(245, 158, 11, 0.10) 50%, transparent 80%)',
            }}
          />
          <div
            className="absolute -bottom-[10%] -left-[10%] w-[65vw] h-[42vh] rounded-full blur-[90px] transform-gpu will-change-transform opacity-70 transition-opacity duration-700"
            style={{
              background: 'radial-gradient(circle at center, rgba(217, 119, 6, 0.22) 0%, transparent 72%)',
            }}
          />
        </>
      )}

      {variant === 'inbox' && (
        <>
          <div
            className="absolute -top-[14%] left-1/2 -translate-x-1/2 w-[118%] h-[60%] rounded-full blur-[90px] transform-gpu will-change-transform opacity-95 transition-opacity duration-700"
            style={{
              background: `radial-gradient(ellipse at center, rgba(${themeColorRgb}, 0.36) 0%, rgba(79, 70, 229, 0.19) 48%, transparent 76%)`,
            }}
          />
          <div
            className="absolute top-[28%] -left-[15%] w-[65vw] h-[48vh] rounded-full blur-[100px] transform-gpu will-change-transform opacity-75 transition-opacity duration-700"
            style={{
              background: `radial-gradient(circle at center, rgba(${themeColorRgb}, 0.25) 0%, rgba(59, 130, 246, 0.10) 50%, transparent 78%)`,
            }}
          />
          <div
            className="absolute -bottom-[12%] -right-[10%] w-[68vw] h-[46vh] rounded-full blur-[90px] transform-gpu will-change-transform opacity-70 transition-opacity duration-700"
            style={{
              background: 'radial-gradient(circle at center, rgba(99, 102, 241, 0.23) 0%, transparent 72%)',
            }}
          />
        </>
      )}

      {variant === 'reddit' && (
        <>
          <div
            className="absolute -top-[12%] left-1/2 -translate-x-1/2 w-[115%] h-[58%] rounded-full blur-[90px] transform-gpu will-change-transform opacity-95 transition-opacity duration-700"
            style={{
              background:
                'radial-gradient(ellipse at center, rgba(168, 85, 247, 0.36) 0%, rgba(147, 51, 234, 0.19) 48%, transparent 76%)',
            }}
          />
          <div
            className="absolute top-[25%] -right-[12%] w-[65vw] h-[48vh] rounded-full blur-[100px] transform-gpu will-change-transform opacity-80 transition-opacity duration-700"
            style={{
              background:
                'radial-gradient(circle at center, rgba(249, 115, 22, 0.25) 0%, rgba(234, 88, 12, 0.11) 50%, transparent 78%)',
            }}
          />
          <div
            className="absolute -bottom-[10%] -left-[10%] w-[68vw] h-[44vh] rounded-full blur-[90px] transform-gpu will-change-transform opacity-70 transition-opacity duration-700"
            style={{
              background: 'radial-gradient(circle at center, rgba(192, 38, 211, 0.23) 0%, transparent 72%)',
            }}
          />
        </>
      )}
    </div>
  );
});

SectionGlow.displayName = 'SectionGlow';
