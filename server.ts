import express from 'express';
import dns from 'dns/promises';
import net from 'net';
import path from 'path';
import { fileURLToPath } from 'url';
import { createServer as createViteServer } from 'vite';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

function isPrivateIp(ip: string): boolean {
  if (net.isIPv4(ip)) {
    const parts = ip.split('.').map(Number);
    if (parts[0] === 10) return true;
    if (parts[0] === 127) return true;
    if (parts[0] === 0) return true;
    if (parts[0] === 169 && parts[1] === 254) return true;
    if (parts[0] === 172 && parts[1] >= 16 && parts[1] <= 31) return true;
    if (parts[0] === 192 && parts[1] === 168) return true;
    if (parts[0] === 100 && parts[1] >= 64 && parts[1] <= 127) return true;
    return false;
  }
  if (net.isIPv6(ip)) {
    const normalized = ip.toLowerCase();
    if (normalized === '::1' || normalized === '::') return true;
    if (normalized.startsWith('fc') || normalized.startsWith('fd')) return true;
    if (normalized.startsWith('fe80')) return true;
    if (normalized.startsWith('::ffff:')) {
      return isPrivateIp(normalized.slice(7));
    }
    return false;
  }
  return true;
}

async function assertSafeExternalUrl(rawUrl: string): Promise<URL> {
  const parsed = new URL(rawUrl);
  if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
    throw new Error('Unsupported protocol');
  }
  const hostname = parsed.hostname.toLowerCase();
  if (hostname === 'localhost' || hostname.endsWith('.local') || hostname.endsWith('.internal')) {
    throw new Error('Blocked host');
  }
  if (net.isIP(hostname)) {
    if (isPrivateIp(hostname)) throw new Error('Blocked private IP');
    return parsed;
  }
  const records = await dns.lookup(hostname, { all: true });
  if (!records.length || records.some((r) => isPrivateIp(r.address))) {
    throw new Error('Blocked DNS resolution');
  }
  return parsed;
}

async function startServer() {
  const app = express();
  const port = Number(process.env.PORT) || 3000;

  app.get('/api/health', (_req, res) => {
    res.json({ status: 'ok' });
  });

  // SSRF-safe RSS/Atom/HTML proxy for live browser testing of Step 2
  app.get('/api/proxy', async (req, res) => {
    const target = req.query.url;
    if (typeof target !== 'string' || !target.trim()) {
      res.status(400).json({ error: 'Missing url parameter' });
      return;
    }

    try {
      const safeUrl = await assertSafeExternalUrl(target.trim());
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), 10000);

      const headers: Record<string, string> = {
        'User-Agent':
          'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1',
        Accept: 'application/atom+xml, application/rss+xml, application/xml, text/xml, text/html, */*',
      };

      const ifNoneMatch = req.headers['x-if-none-match'];
      const ifModifiedSince = req.headers['x-if-modified-since'];
      if (typeof ifNoneMatch === 'string' && ifNoneMatch) headers['If-None-Match'] = ifNoneMatch;
      if (typeof ifModifiedSince === 'string' && ifModifiedSince) headers['If-Modified-Since'] = ifModifiedSince;

      const upstream = await fetch(safeUrl.toString(), {
        headers,
        redirect: 'follow',
        signal: controller.signal,
      });
      clearTimeout(timeout);

      if (upstream.status === 304) {
        res.status(304).end();
        return;
      }

      const text = await upstream.text();
      const etag = upstream.headers.get('etag');
      const lastModified = upstream.headers.get('last-modified');
      if (etag) res.setHeader('X-Upstream-Etag', etag);
      if (lastModified) res.setHeader('X-Upstream-Last-Modified', lastModified);

      res.status(upstream.status).type('text/plain; charset=utf-8').send(text);
    } catch (err: any) {
      res.status(502).json({ error: err?.message || 'Upstream fetch failed' });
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
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distPath, 'index.html'));
    });
  }

  app.listen(port, '0.0.0.0', () => {
    console.log(`Flusso preview server running on http://0.0.0.0:${port}`);
  });
}

startServer();
