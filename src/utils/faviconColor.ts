export interface ExpressivePalette {
  seedHex: string;
  primary: string;
  primaryContainer: string;
  onPrimaryContainer: string;
  secondary: string;
  tertiary: string;
  surface: string;
  surfaceTopBar: string;
  surfaceElevated: string;
  outline: string;
  outlineStrong: string;
  glowPrimary: string;
  glowSecondary: string;
  link: string;
}

const DEFAULT_PALETTE: ExpressivePalette = buildPaletteFromHsl(232, 0.72);
const paletteCache = new Map<string, ExpressivePalette>();

function clamp(value: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, value));
}

function wrapHue(deg: number): number {
  const m = deg % 360;
  return m < 0 ? m + 360 : m;
}

function hslToRgb(h: number, s: number, l: number): [number, number, number] {
  const hue = wrapHue(h) / 360;
  const sat = clamp(s, 0, 1);
  const lig = clamp(l, 0, 1);

  if (sat === 0) {
    const v = Math.round(lig * 255);
    return [v, v, v];
  }

  const q = lig < 0.5 ? lig * (1 + sat) : lig + sat - lig * sat;
  const p = 2 * lig - q;
  const hue2rgb = (t: number) => {
    let tt = t;
    if (tt < 0) tt += 1;
    if (tt > 1) tt -= 1;
    if (tt < 1 / 6) return p + (q - p) * 6 * tt;
    if (tt < 1 / 2) return q;
    if (tt < 2 / 3) return p + (q - p) * (2 / 3 - tt) * 6;
    return p;
  };

  return [
    Math.round(hue2rgb(hue + 1 / 3) * 255),
    Math.round(hue2rgb(hue) * 255),
    Math.round(hue2rgb(hue - 1 / 3) * 255),
  ];
}

function rgbToHex(r: number, g: number, b: number): string {
  const toHex = (n: number) => clamp(Math.round(n), 0, 255).toString(16).padStart(2, '0');
  return `#${toHex(r)}${toHex(g)}${toHex(b)}`;
}

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const l = (max + min) / 2;

  if (max === min) return [0, 0, l];

  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  let h = 0;
  if (max === rn) h = (gn - bn) / d + (gn < bn ? 6 : 0);
  else if (max === gn) h = (bn - rn) / d + 2;
  else h = (rn - gn) / d + 4;
  return [h * 60, s, l];
}

function hsla(h: number, s: number, l: number, a = 1): string {
  const [r, g, b] = hslToRgb(h, s, l);
  return a >= 1 ? `rgb(${r}, ${g}, ${b})` : `rgba(${r}, ${g}, ${b}, ${a})`;
}

export function buildPaletteFromHsl(hue: number, saturation: number): ExpressivePalette {
  const h = wrapHue(hue);
  const expressiveChroma = clamp(saturation * 1.15, 0.48, 0.92);
  const [sr, sg, sb] = hslToRgb(h, expressiveChroma, 0.56);
  const secondaryHue = wrapHue(h + 32);
  const tertiaryHue = wrapHue(h - 32);

  return {
    seedHex: rgbToHex(sr, sg, sb),
    primary: hsla(h, clamp(expressiveChroma, 0.62, 0.92), 0.76),
    primaryContainer: hsla(h, clamp(expressiveChroma * 0.72, 0.34, 0.64), 0.23, 0.88),
    onPrimaryContainer: hsla(h, clamp(expressiveChroma * 0.85, 0.55, 0.90), 0.92),
    secondary: hsla(secondaryHue, clamp(expressiveChroma * 0.95, 0.55, 0.88), 0.74),
    tertiary: hsla(tertiaryHue, clamp(expressiveChroma * 0.88, 0.50, 0.84), 0.74),
    surface: hsla(h, clamp(expressiveChroma * 0.46, 0.18, 0.40), 0.085, 0.97),
    surfaceTopBar: hsla(h, clamp(expressiveChroma * 0.50, 0.20, 0.44), 0.115, 0.94),
    surfaceElevated: hsla(h, clamp(expressiveChroma * 0.42, 0.18, 0.38), 0.16, 0.72),
    outline: hsla(h, clamp(expressiveChroma * 0.80, 0.42, 0.78), 0.68, 0.26),
    outlineStrong: hsla(h, clamp(expressiveChroma * 0.86, 0.48, 0.85), 0.72, 0.44),
    glowPrimary: hsla(h, expressiveChroma, 0.56, 0.30),
    glowSecondary: hsla(secondaryHue, clamp(expressiveChroma * 0.92, 0.45, 0.85), 0.54, 0.20),
    link: hsla(h, clamp(expressiveChroma, 0.66, 0.94), 0.78),
  };
}

function seedPaletteFromDomain(domain: string): ExpressivePalette {
  if (!domain) return DEFAULT_PALETTE;
  let hash = 0;
  for (let i = 0; i < domain.length; i++) {
    hash = (hash * 31 + domain.charCodeAt(i)) | 0;
  }
  const hue = Math.abs(hash) % 360;
  return buildPaletteFromHsl(hue, 0.62);
}

function extractVibrantHslFromImage(img: HTMLImageElement): [number, number] | null {
  const size = 32;
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d', { willReadFrequently: true });
  if (!ctx) return null;

  ctx.clearRect(0, 0, size, size);
  ctx.drawImage(img, 0, 0, size, size);
  const { data } = ctx.getImageData(0, 0, size, size);

  const buckets = new Float64Array(36);
  const satSums = new Float64Array(36);
  const countSums = new Float64Array(36);

  let fallbackWeight = 0;
  let fallbackHueSum = 0;
  let fallbackSatSum = 0;

  for (let i = 0; i < data.length; i += 4) {
    const a = data[i + 3];
    if (a < 120) continue;
    const r = data[i];
    const g = data[i + 1];
    const b = data[i + 2];
    const [h, s, l] = rgbToHsl(r, g, b);

    // Ignore near-white, near-black, and neutral grays so brand pigment wins
    if (l < 0.08 || l > 0.94) continue;

    if (s >= 0.16) {
      const idx = Math.floor(wrapHue(h) / 10) % 36;
      const midLightWeight = 1 - Math.abs(l - 0.52) * 1.45;
      const weight = (a / 255) * (0.35 + s * 2.1) * Math.max(0.2, midLightWeight);
      buckets[idx] += weight;
      satSums[idx] += s * weight;
      countSums[idx] += weight;
    } else {
      fallbackWeight += a / 255;
      fallbackHueSum += h * (a / 255);
      fallbackSatSum += s * (a / 255);
    }
  }

  let bestIdx = -1;
  let bestScore = 0;
  for (let i = 0; i < 36; i++) {
    // Include small neighbor smoothing for crisp hue peak detection
    const smoothed =
      buckets[i] + buckets[(i + 35) % 36] * 0.35 + buckets[(i + 1) % 36] * 0.35;
    if (smoothed > bestScore) {
      bestScore = smoothed;
      bestIdx = i;
    }
  }

  if (bestIdx >= 0 && countSums[bestIdx] > 0) {
    const avgSat = satSums[bestIdx] / countSums[bestIdx];
    return [bestIdx * 10 + 5, clamp(avgSat, 0.42, 0.92)];
  }

  if (fallbackWeight > 0) {
    const avgSat = fallbackSatSum / fallbackWeight;
    if (avgSat >= 0.10) {
      return [fallbackHueSum / fallbackWeight, avgSat];
    }
  }
  return null;
}

export function getCachedFaviconPalette(domain: string): ExpressivePalette {
  const clean = domain.trim().toLowerCase().replace(/^www\./, '');
  if (!clean) return DEFAULT_PALETTE;
  return paletteCache.get(clean) || seedPaletteFromDomain(clean);
}

export function extractFaviconPalette(domain: string, signal?: AbortSignal): Promise<ExpressivePalette> {
  const clean = domain.trim().toLowerCase().replace(/^www\./, '');
  if (!clean) return Promise.resolve(DEFAULT_PALETTE);

  const cached = paletteCache.get(clean);
  if (cached) return Promise.resolve(cached);

  return new Promise((resolve) => {
    const img = new Image();
    let settled = false;

    const finish = (palette: ExpressivePalette, cacheable = true) => {
      if (settled) return;
      settled = true;
      if (cacheable) {
        paletteCache.set(clean, palette);
      }
      resolve(palette);
    };

    const onAbort = () => finish(seedPaletteFromDomain(clean), false);
    signal?.addEventListener('abort', onAbort, { once: true });

    img.onload = () => {
      signal?.removeEventListener('abort', onAbort);
      try {
        const extracted = extractVibrantHslFromImage(img);
        if (extracted) {
          finish(buildPaletteFromHsl(extracted[0], extracted[1]), true);
          return;
        }
      } catch {
        // Canvas read failed; fall through to deterministic domain hue
      }
      finish(seedPaletteFromDomain(clean), true);
    };

    img.onerror = () => {
      signal?.removeEventListener('abort', onAbort);
      finish(seedPaletteFromDomain(clean), true);
    };

    // Same-origin SSRF-safe favicon proxy endpoint prevents CORS canvas tainting
    img.src = `/api/favicon?domain=${encodeURIComponent(clean)}`;
  });
}
