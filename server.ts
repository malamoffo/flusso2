import express from 'express';
import rateLimit from 'express-rate-limit';
import dns from 'dns/promises';
import http from 'http';
import https from 'https';
import net from 'net';
import path from 'path';
import { fileURLToPath } from 'url';
import { createServer as createViteServer } from 'vite';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const MAX_REDIRECTS = 3;
const MAX_PROXY_BYTES = 10 * 1024 * 1024;
const REQUEST_TIMEOUT_MS = 10_000;

function isPrivateIp(ip: string): boolean {
  if (net.isIPv4(ip)) {
    const parts = ip.split('.').map(Number);
    if (parts.length !== 4 || parts.some((n) => Number.isNaN(n) || n < 0 || n > 255)) return true;
    const [a, b, c] = parts;
    if (a === 0 || a === 10 || a === 127) return true;
    if (a === 100 && b >= 64 && b <= 127) return true; // CGNAT
    if (a === 169 && b === 254) return true; // Link-local / metadata
    if (a === 172 && b >= 16 && b <= 31) return true; // RFC1918
    if (a === 192 && b === 0 && (c === 0 || c === 2)) return true; // IETF / TEST-NET-1
    if (a === 192 && b === 168) return true; // RFC1918
    if (a === 198 && (b === 18 || b === 19)) return true; // Benchmark
    if (a === 198 && b === 51 && c === 100) return true; // TEST-NET-2
    if (a === 203 && b === 0 && c === 113) return true; // TEST-NET-3
    if (a >= 224) return true; // Multicast & reserved
    return false;
  }
  if (net.isIPv6(ip)) {
    const normalized = ip.toLowerCase();
    if (normalized === '::1' || normalized === '::') return true;
    if (normalized.startsWith('fc') || normalized.startsWith('fd')) return true; // ULA
    if (/^fe[89ab]/.test(normalized)) return true; // Link-local fe80::/10
    if (normalized.startsWith('ff')) return true; // Multicast
    if (normalized.startsWith('::ffff:')) {
      return isPrivateIp(normalized.slice(7));
    }
    return false;
  }
  return true;
}

interface VerifiedTarget {
  url: URL;
  address: string;
  family: 4 | 6;
}

async function assertSafeExternalUrl(rawUrl: string): Promise<VerifiedTarget> {
  const parsed = new URL(rawUrl);
  if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
    throw new Error('Unsupported protocol');
  }
  if (parsed.username || parsed.password) {
    throw new Error('Blocked URL credentials');
  }
  if (parsed.port && parsed.port !== '80' && parsed.port !== '443') {
    throw new Error('Blocked port');
  }

  const hostname = parsed.hostname.toLowerCase().replace(/^\[|\]$/g, '');
  if (
    !hostname ||
    hostname === 'localhost' ||
    hostname.endsWith('.localhost') ||
    hostname.endsWith('.local') ||
    hostname.endsWith('.internal')
  ) {
    throw new Error('Blocked host');
  }

  const literalFamily = net.isIP(hostname);
  if (literalFamily === 4 || literalFamily === 6) {
    if (isPrivateIp(hostname)) throw new Error('Blocked private IP');
    return { url: parsed, address: hostname, family: literalFamily };
  }

  const records = await dns.lookup(hostname, { all: true });
  if (!records.length || records.some((r) => isPrivateIp(r.address))) {
    throw new Error('Blocked DNS resolution');
  }
  const primary = records[0];
  const family: 4 | 6 = primary.family === 6 ? 6 : 4;
  return { url: parsed, address: primary.address, family };
}

async function fetchVerifiedExternal(
  initialRawUrl: string,
  extraHeaders: Record<string, string>,
  signal: AbortSignal
): Promise<{
  status: number;
  body: string;
  etag?: string;
  lastModified?: string;
}> {
  let currentUrl = initialRawUrl;

  for (let hop = 0; hop <= MAX_REDIRECTS; hop++) {
    const target = await assertSafeExternalUrl(currentUrl);
    const isHttps = target.url.protocol === 'https:';
    const transport = isHttps ? https : http;
    const port = target.url.port ? Number(target.url.port) : isHttps ? 443 : 80;
    const requestPath = `${target.url.pathname}${target.url.search}`;

    const pinnedLookup = (
      _host: string,
      opts: any,
      cb: (err: NodeJS.ErrnoException | null, address: any, family?: number) => void
    ) => {
      if (opts && typeof opts === 'object' && opts.all) {
        cb(null, [{ address: target.address, family: target.family }]);
      } else {
        cb(null, target.address, target.family);
      }
    };

    const result = await new Promise<{
      status: number;
      headers: http.IncomingHttpHeaders;
      body: string;
    }>((resolve, reject) => {
      const req = transport.request(
        {
          protocol: target.url.protocol,
          hostname: target.url.hostname,
          port,
          path: requestPath,
          method: 'GET',
          headers: extraHeaders,
          lookup: pinnedLookup as any,
          signal,
        },
        (upstreamRes) => {
          const status = upstreamRes.statusCode || 502;
          const chunks: Buffer[] = [];
          let totalBytes = 0;

          upstreamRes.on('data', (chunk: Buffer) => {
            totalBytes += chunk.length;
            if (totalBytes > MAX_PROXY_BYTES) {
              req.destroy(new Error('Response exceeded maximum size limit'));
              return;
            }
            chunks.push(chunk);
          });

          upstreamRes.on('end', () => {
            resolve({
              status,
              headers: upstreamRes.headers,
              body: Buffer.concat(chunks).toString('utf8'),
            });
          });

          upstreamRes.on('error', reject);
        }
      );

      req.on('error', reject);
      req.end();
    });

    if (
      (result.status === 301 ||
        result.status === 302 ||
        result.status === 303 ||
        result.status === 307 ||
        result.status === 308) &&
      typeof result.headers.location === 'string' &&
      result.headers.location.trim()
    ) {
      if (hop === MAX_REDIRECTS) {
        throw new Error('Too many redirects');
      }
      currentUrl = new URL(result.headers.location.trim(), target.url).toString();
      continue;
    }

    return {
      status: result.status,
      body: result.body,
      etag: typeof result.headers.etag === 'string' ? result.headers.etag : undefined,
      lastModified:
        typeof result.headers['last-modified'] === 'string'
          ? result.headers['last-modified']
          : undefined,
    };
  }

  throw new Error('Too many redirects');
}

async function startServer() {
  const app = express();
  app.set('trust proxy', 1);
  const port = Number(process.env.PORT) || 3000;

  const proxyLimiter = rateLimit({
    windowMs: 60 * 1000,
    max: 120,
    standardHeaders: true,
    legacyHeaders: false,
  });

  const spaFallbackLimiter = rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 300,
    standardHeaders: true,
    legacyHeaders: false,
  });

  app.get('/api/health', (_req, res) => {
    res.json({ status: 'ok' });
  });

  // SSRF-safe RSS/Atom/HTML proxy with DNS pinning, redirect re-validation, and rate limiting
  app.get('/api/proxy', proxyLimiter, async (req, res) => {
    const target = req.query.url;
    if (typeof target !== 'string' || !target.trim()) {
      res.status(400).json({ error: 'Missing url parameter' });
      return;
    }

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);

    try {
      const headers: Record<string, string> = {
        'User-Agent':
          'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1',
        Accept: 'application/atom+xml, application/rss+xml, application/xml, text/xml, text/html, */*',
      };

      const ifNoneMatch = req.headers['x-if-none-match'];
      const ifModifiedSince = req.headers['x-if-modified-since'];
      if (typeof ifNoneMatch === 'string' && ifNoneMatch) headers['If-None-Match'] = ifNoneMatch;
      if (typeof ifModifiedSince === 'string' && ifModifiedSince) {
        headers['If-Modified-Since'] = ifModifiedSince;
      }

      const upstream = await fetchVerifiedExternal(target.trim(), headers, controller.signal);

      if (upstream.status === 304) {
        res.status(304).end();
        return;
      }

      if (upstream.etag) res.setHeader('X-Upstream-Etag', upstream.etag);
      if (upstream.lastModified) res.setHeader('X-Upstream-Last-Modified', upstream.lastModified);

      res.status(upstream.status).type('text/plain; charset=utf-8').send(upstream.body);
    } catch (err: any) {
      res.status(502).json({ error: err?.message || 'Upstream fetch failed' });
    } finally {
      clearTimeout(timeout);
    }
  });

  if (process.env.NODE_ENV !== 'production') {
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distPath = path.resolve(__dirname, 'dist');
    app.use(express.static(distPath));
    app.get('*', spaFallbackLimiter, (_req, res) => {
      res.sendFile(path.join(distPath, 'index.html'));
    });
  }

  app.listen(port, '0.0.0.0', () => {
    console.log(`Flusso2 preview server running on http://0.0.0.0:${port}`);
  });
}

startServer();
