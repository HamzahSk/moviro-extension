// LK21 stream probe: deep-network audit of the p2p / cast / hydrax players.
//
// Opens one LK21 detail page in headless Chromium (Playwright), extracts the
// player list, then replays — and for SPA players passively sniffs — the whole
// resolution chain the Kotlin extractors use:
//
//   #player-list a[data-server]  -> https://<videonode>/iframe3/<server>/<id>
//   POST <videonode>/api.php  {host, id}          -> { embedUrl }
//   playcdn.de embed: GET /verify/<slug>          -> { fileUrl }  (HLS)
//   cast/hydrax embed: browser loads the SPA player, solves its JS challenge,
//                      and requests a (signed) master.m3u8 / mp4 — sniffed
//                      off the network layer, then verified end to end.
//
// The report is an observation artifact, not a CI gate: upstream outages or
// anti-bot blocks (datacenter IPs are commonly challenged) are recorded, not
// thrown. Set LK21_PROBE_STRICT=1 to fail the run when any server that was
// discovered does not resolve to a playable stream.
// Playwright is imported dynamically inside main() so the pure helpers below
// stay importable by offline tests (tests/lk21-stream-probe.test.mjs) where
// the playwright package is not installed.
import { appendFile, writeFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
import { createDecipheriv, createHash, generateKeyPairSync, randomBytes, sign as cryptoSign } from 'node:crypto';

export const DEFAULT_PROBE_URL = 'https://tv13.lk21official.cc/udta-teer-2026';
const USER_AGENT =
  'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
const SERVER_ORDER = { p2p: 0, cast: 1, hydrax: 2 };

// Player ids from the public lk21-cli test fixtures (movie_detail.html).
// Used only when the detail host refuses this IP outright, so the downstream
// videonode/playcdn/cast chains are still exercised end to end.
const FIXTURE_PLAYERS = [
  { server: 'p2p', url: 'https://videonode.de/iframe3/p2p/2mUBBmhmPEAKpgUEf8yPYg' },
  { server: 'cast', url: 'https://videonode.de/iframe3/cast/2rlvShgwrGEbqB7yEyDIbA' },
  { server: 'hydrax', url: 'https://videonode.de/iframe3/hydrax/E_vdW8gguInZ_bFcLB3nbw' },
];

// ---------------------------------------------------------------------------
// Pure helpers (unit-tested in tests/lk21-stream-probe.test.mjs)
// ---------------------------------------------------------------------------

/** Parse a videonode player URL: /iframe3/<server>/<id>, /mobile/<server>/<id>, ... */
export function parseVideoNodeRef(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') return null;
  let url;
  try {
    url = new URL(rawUrl.trim(), 'https://videonode.de/');
  } catch {
    return null;
  }
  const segments = url.pathname.split('/').filter(Boolean);
  const marker = segments.findIndex((s) => /^iframe\d*$|^mobile$|^player$/.test(s));
  if (marker < 0 || segments.length < marker + 3) return null;
  const host = decodeURIComponent(segments[marker + 1]);
  const id = decodeURIComponent(segments[marker + 2]);
  if (!host || !id) return null;
  return { origin: url.origin, host: host.toLowerCase(), id, rawUrl: url.href };
}

/** Fallback (regex) player extraction from raw HTML, used when DOM probing fails. */
export function extractPlayerRefsFromHtml(html) {
  const refs = new Map();
  const add = (server, rawUrl) => {
    const ref = parseVideoNodeRef(rawUrl);
    if (!ref) return;
    // Dedupe on origin/host/id: the main-player iframe carries ?v=1 while the
    // player-list links do not, but they are the same player.
    const key = `${ref.origin}|${ref.host}|${ref.id}`;
    if (!refs.has(key)) refs.set(key, { server: (server || ref.host || '').toLowerCase(), url: ref.rawUrl });
  };
  // <a ... data-url="...iframe3/..." data-server="p2p"> (attribute order varies)
  for (const m of String(html || '').matchAll(/<a\b[^>]*>/gi)) {
    const tag = m[0];
    const dataUrl = tag.match(/\bdata-url\s*=\s*"([^"]+)"/i)?.[1] || tag.match(/\bdata-url\s*=\s*'([^']+)'/i)?.[1];
    const href = tag.match(/\bhref\s*=\s*"([^"]+)"/i)?.[1] || tag.match(/\bhref\s*=\s*'([^']+)'/i)?.[1];
    const server = tag.match(/\bdata-server\s*=\s*"([^"]+)"/i)?.[1] || tag.match(/\bdata-server\s*=\s*'([^']+)'/i)?.[1];
    add(server, dataUrl || href);
  }
  for (const m of String(html || '').matchAll(/https?:\/\/[^"'\s<>]*videonode[^"'\s<>]*/gi)) {
    add(null, m[0].replace(/&quot;.*$/, '').replace(/[);]+$/, ''));
  }
  return sortPlayers([...refs.values()]);
}

export function sortPlayers(players) {
  return [...players].sort((a, b) => {
    const rank = (p) => SERVER_ORDER[(p.server || '').toLowerCase()] ?? 9;
    return rank(a) - rank(b) || String(a.url).localeCompare(String(b.url));
  });
}

/** playcdn embed slug: last path segment, query (?cb=3) dropped. */
export function playCdnSlug(embedUrl) {
  try {
    const url = new URL(embedUrl);
    const parts = url.pathname.split('/').filter(Boolean);
    return parts.length ? decodeURIComponent(parts[parts.length - 1]) : null;
  } catch {
    return null;
  }
}

/** Classify an api.php embedUrl into the resolver branch it needs. */
export function classifyEmbed(embedUrl, refHost) {
  const raw = String(embedUrl || '');
  let host = '';
  try {
    host = new URL(raw).hostname.toLowerCase();
  } catch {
    return 'unknown';
  }
  if (host === 'playcdn.de' || host.endsWith('.playcdn.de')) return 'playcdn';
  if (host.includes('abyssplayer') || host.includes('playhydrax') || host.includes('hydrax')) return 'hydraxAbyss';
  if (/\.m3u8($|\?)/i.test(raw)) return 'directHls';
  if ((refHost || '').toLowerCase() === 'hydrax') return 'hydraxAbyss';
  return 'spa';
}

/** Parse a master HLS playlist into variants with absolute URLs. */
export function parseMasterPlaylist(text, baseUrl) {
  const lines = String(text || '').split(/\r?\n/);
  const variants = [];
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line.startsWith('#EXT-X-STREAM-INF:')) continue;
    const bandwidth = Number(line.match(/BANDWIDTH=(\d+)/)?.[1] || 0);
    const resolution = line.match(/RESOLUTION=([0-9x]+)/i)?.[1] || null;
    const uriLine = (lines[i + 1] || '').trim();
    if (!uriLine || uriLine.startsWith('#')) continue;
    let absolute = uriLine;
    try {
      absolute = new URL(uriLine, baseUrl).href;
    } catch { /* keep raw */ }
    variants.push({ bandwidth, resolution, url: absolute });
  }
  return variants.sort((a, b) => b.bandwidth - a.bandwidth);
}

/** Keep origin + path + query keys for summaries; truncate signed values. */
export function redactUrlForSummary(rawUrl) {
  try {
    const url = new URL(rawUrl);
    const query = [...url.searchParams.entries()]
      .map(([k, v]) => `${k}=${v.length > 10 ? `${v.slice(0, 6)}…(${v.length})` : v}`)
      .join('&');
    return `${url.origin}${url.pathname}${query ? `?${query}` : ''}`;
  } catch {
    return String(rawUrl || '');
  }
}

/** Escape a value for a GitHub workflow command line. */
export function escapeWorkflowValue(value) {
  return String(value ?? '').replace(/%/g, '%25').replace(/\r/g, '%0D').replace(/\n/g, '%0A');
}

export function notice(message) {
  // No command properties: `::notice title=...` proved unreliable, plain
  // `::notice::` always becomes a job annotation.
  console.log(`::notice::${escapeWorkflowValue(message)}`);
}

/** Redact long token-like runs (>=24 chars) inside free-form samples. */
export function redactLongTokens(text) {
  return String(text || '').replace(/[A-Za-z0-9_\-]{24,}/g, (m) => `${m.slice(0, 6)}…(${m.length})`);
}

// --- Byse-family HTTP protocol (mirror of lib/multimovies MMFilemoon) ---
// Cast embeds (e.g. mfw09.org/e/<code>) are Byse players: challenge ->
// ECDSA attest -> captcha PoW (custom grHash) -> sealed AES-GCM playback.
// Exported helpers are exercised by tests/lk21-stream-probe.test.mjs.

export function b64urlEncode(bytes) {
  return Buffer.from(bytes).toString('base64').replace(/=/g, '').replace(/\+/g, '-').replace(/\//g, '_');
}

export function b64urlDecode(text) {
  let t = String(text || '').replace(/-/g, '+').replace(/_/g, '/');
  while (t.length % 4 !== 0) t += '=';
  return Buffer.from(t, 'base64');
}

const rotl32 = (x, n) => (x << n) | (x >>> (32 - n));

export function grHash(bytes) {
  const st = new Int32Array(4);
  st[0] = 1779033703; st[1] = 3144134277 | 0; st[2] = 1013904242; st[3] = 2773480762 | 0;
  const ye = () => {
    st[0] = (st[0] + st[1]) | 0;
    st[3] = rotl32(st[3] ^ st[0], 16);
    st[2] = (st[2] + st[3]) | 0;
    st[1] = rotl32(st[1] ^ st[2], 12);
    st[0] = (st[0] + st[1]) | 0;
    st[3] = rotl32(st[3] ^ st[0], 8);
    st[2] = (st[2] + st[3]) | 0;
    st[1] = rotl32(st[1] ^ st[2], 7);
  };
  for (const b of bytes) {
    st[0] = (st[0] + b) | 0;
    st[0] = rotl32(st[0], 7);
    ye();
  }
  for (let i = 0; i < 8; i++) ye();
  const r = new Int32Array(512);
  for (let i = 0; i < 512; i++) {
    ye();
    r[i] = (st[0] ^ st[2]) | 0;
  }
  // Two full passes over the 512-word buffer (the frontend's `dr` loop;
  // same structure as lib/multimovies MMCrypto.grHash). A single pass
  // produces a different hash and the server answers pow_failed.
  for (let round = 0; round < 2; round++) {
    for (let s = 0; s < 512; s++) {
      const a = r[s] & 511;
      let c = (r[s] + r[a]) | 0;
      c = rotl32(c, 13);
      c = (c ^ Math.imul(r[(s + 1) & 511], 2654435761 | 0)) | 0;
      r[s] = c;
      st[0] = (st[0] ^ c) | 0;
      ye();
    }
  }
  const out = new Int32Array(8);
  for (let i = 0; i < 8; i++) {
    ye();
    let s = st[0];
    const base = i * 64;
    for (let c = 0; c < 64; c++) {
      const d = r[base + c];
      s = (s + d) | 0;
      s = rotl32(s, 5);
      s = (s ^ Math.imul(d, 2246822519 | 0)) | 0;
    }
    out[i] = (s ^ st[2]) | 0;
  }
  return out;
}

export function leadingZeroBits(words) {
  let total = 0;
  for (const w of words) {
    if (w === 0) { total += 32; continue; }
    return total + Math.clz32(w);
  }
  return total;
}

export function leadingZeroBitsOfBytes(bytes) {
  let total = 0;
  for (const b of bytes) {
    if (b === 0) { total += 8; continue; }
    return total + Math.clz32(b) - 24;
  }
  return total;
}

/** SHA-256 hashcash variant: leading zero bits of sha256(`${nonce}:${s}`). */
export function solvePowSha256(nonce, difficulty, maxMillis = 15000) {
  if (!difficulty || difficulty <= 0) return '0';
  const start = Date.now();
  let s = 0;
  while (true) {
    const digest = createHash('sha256').update(`${nonce}:${s}`, 'latin1').digest();
    if (leadingZeroBitsOfBytes(digest) >= difficulty) return String(s);
    s++;
    if ((s & 8191) === 0 && Date.now() - start > maxMillis) return null;
  }
}

export function solvePow(nonce, difficulty, maxMillis = 15000) {
  if (!difficulty || difficulty <= 0) return '0';
  const start = Date.now();
  let s = 0;
  while (true) {
    const candidate = Buffer.from(`${nonce}:${s}`, 'latin1');
    if (leadingZeroBits(grHash(candidate)) >= difficulty) return String(s);
    s++;
    if ((s & 8191) === 0 && Date.now() - start > maxMillis) return null;
  }
}

/**
 * Pull the interesting windows out of a (minified) PoW bundle: code around
 * nonce/difficulty/solution/pow_token mentions, so the exact hash input
 * format can be read from the live frontend build.
 */
export function extractPowSnippets(text, maxWindows = 5) {
  const src = String(text || '').slice(0, 300000);
  if (!src) return '';
  const hits = [];
  // API field names appear only in app/solver code, not in vendored hash
  // internals — prioritise them; fall back to generic solver vocabulary.
  const re = /pow_nonce|pow_token|difficulty|solution(?![A-Za-z])|nonce(?![A-Za-z])/gi;
  let m;
  while ((m = re.exec(src)) && hits.length < 40) hits.push(m.index);
  if (!hits.length) {
    const re2 = /sha256|leading/i;
    while ((m = re2.exec(src)) && hits.length < 40) hits.push(m.index);
  }
  const windows = [];
  for (const idx of hits) {
    const start = Math.max(0, idx - 170);
    const end = Math.min(src.length, idx + 230);
    if (windows.some((w) => idx >= w.start && idx <= w.end)) continue;
    windows.push({ start, end, text: src.slice(start, end) });
    if (windows.length >= maxWindows) break;
  }
  // Bundlers tend to append app code after vendor blobs; always include a
  // tail window when the keyword hits did not already cover the end.
  const tailStart = Math.max(0, src.length - 1300);
  if (!windows.some((w) => w.end >= tailStart)) {
    windows.push({ start: tailStart, end: src.length, text: src.slice(tailStart) });
  }
  return windows.map((w) => w.text.replace(/\s+/g, ' ')).join(' … ');
}

function aesGcmDecrypt(key, iv, payload) {
  const tag = payload.subarray(payload.length - 16);
  const data = payload.subarray(0, payload.length - 16);
  const decipher = createDecipheriv(`aes-${key.length * 8}-gcm`, key, iv);
  decipher.setAuthTag(tag);
  return Buffer.concat([decipher.update(data), decipher.final()]);
}

function isChallengePage(title, bodyText) {
  const hay = `${title || ''} ${String(bodyText || '').slice(0, 2000)}`.toLowerCase();
  return hay.includes('just a moment') || hay.includes('attention required') ||
    hay.includes('cf-challenge') || hay.includes('checking your browser') ||
    hay.includes('verify you are human');
}

// ---------------------------------------------------------------------------
// Probe driver (only runs when executed directly, not when imported by tests)
// ---------------------------------------------------------------------------

const REQUEST_LOG_CAP = 600;

function attachNetworkLog(page, log) {
  const push = (entry) => {
    if (log.length < REQUEST_LOG_CAP) log.push(entry);
  };
  page.on('request', (req) => {
    let host = '';
    try { host = new URL(req.url()).host; } catch { /* ignore */ }
    const headers = req.headers();
    push({
      url: req.url(),
      method: req.method(),
      resourceType: req.resourceType(),
      host,
      referer: headers.referer || headers.Referer || null,
      origin: headers.origin || headers.Origin || null,
      contentType: headers['content-type'] || headers['Content-Type'] || null,
    });
  });
  page.on('response', (res) => {
    for (let i = log.length - 1; i >= 0; i--) {
      if (log[i].url === res.url() && log[i].status === undefined) {
        log[i].status = res.status();
        break;
      }
    }
  });
  page.on('requestfailed', (req) => {
    push({ url: req.url(), method: req.method(), failed: req.failure()?.errorText || 'failed' });
  });
}

async function verifyPlaylist(request, streamUrl, referer, userAgent = USER_AGENT) {
  const out = { url: streamUrl, fetched: false };
  try {
    const res = await request.get(streamUrl, {
      headers: { Referer: referer, 'User-Agent': userAgent },
      timeout: 25000,
    });
    out.status = res.status();
    const text = await res.text();
    out.isPlaylist = text.startsWith('#EXTM3U');
    out.sampleHead = text.split(/\r?\n/).slice(0, 6).join(' | ').slice(0, 300);
    if (!out.isPlaylist) return out;
    out.fetched = true;
    const variants = parseMasterPlaylist(text, streamUrl);
    out.kind = variants.length ? 'master' : 'media';
    out.variants = variants.map((v) => ({
      bandwidth: v.bandwidth,
      resolution: v.resolution,
      url: v.url,
    }));
    const target = variants[0]?.url || streamUrl;
    if (variants.length) {
      const vRes = await request.get(target, {
        headers: { Referer: referer, 'User-Agent': userAgent },
        timeout: 25000,
      });
      out.variantStatus = vRes.status();
      const vText = await vRes.text();
      const firstSegment = vText.split(/\r?\n/).map((s) => s.trim())
        .find((s) => s && !s.startsWith('#'));
      out.variantIsPlaylist = vText.startsWith('#EXTM3U');
      if (firstSegment && out.variantIsPlaylist) {
        const segUrl = new URL(firstSegment, target).href;
        const segRes = await request.get(segUrl, {
          headers: { Referer: referer, 'User-Agent': userAgent, Range: 'bytes=0-1023' },
          timeout: 25000,
        });
        out.segment = { url: segUrl, status: segRes.status() };
        out.segmentOk = out.segment.status >= 200 && out.segment.status < 400;
      }
    } else {
      const firstSegment = text.split(/\r?\n/).map((s) => s.trim())
        .find((s) => s && !s.startsWith('#'));
      if (firstSegment) {
        const segUrl = new URL(firstSegment, streamUrl).href;
        const segRes = await request.get(segUrl, {
          headers: { Referer: referer, 'User-Agent': userAgent, Range: 'bytes=0-1023' },
          timeout: 25000,
        });
        out.segment = { url: segUrl, status: segRes.status() };
        out.segmentOk = out.segment.status >= 200 && out.segment.status < 400;
      }
    }
  } catch (error) {
    out.error = String(error).slice(0, 300);
  }
  return out;
}

/** Let an SPA player (cast/hydrax embed) run, click play, sniff media requests. */
async function sniffSpaPlayer(context, embedUrl, playerOrigin) {
  const sniff = {
    embedUrl,
    mediaRequests: [],
    interestingRequests: [],
    interestingResponses: [],
    apiResponses: [],
    powText: null,
    scriptSrcs: [],
    pageTitle: null,
    error: null,
  };
  const page = await context.newPage();
  const onRequest = (req) => {
    const url = req.url();
    const rec = { url, method: req.method(), resourceType: req.resourceType() };
    if (/\.m3u8($|\?)/i.test(url) || /\.mp4($|\?)/i.test(url)) sniff.mediaRequests.push(rec);
    if (/challenge|pow|captcha|attest|verify|api\.php|\/api\//i.test(url)) {
      try {
        const postData = req.postData();
        if (postData) rec.postDataSample = postData.slice(0, 300);
      } catch { /* no body */ }
      if (/playback|captcha|attest|challenge/.test(url)) {
        try {
          const all = req.headers();
          const picked = {};
          for (const [k, v] of Object.entries(all)) {
            if (/^x-embed|^x-captcha|^origin$|^referer$/i.test(k)) picked[k] = String(v).slice(0, 160);
          }
          if (Object.keys(picked).length) rec.headersSample = picked;
        } catch { /* headers unavailable */ }
      }
      sniff.interestingRequests.push(rec);
    }
    if (req.resourceType() === 'script') sniff.scriptSrcs.push(url);
  };
  page.on('request', onRequest);
  const pendingBodies = [];
  page.on('response', (res) => {
    const url = res.url();
    if (/\/pow-[^/]+\.js(?:\?|$)/i.test(url) && !sniff.powText) {
      pendingBodies.push(res.text().then((body) => { sniff.powText = String(body || ''); }).catch(() => {}));
      return;
    }
    if (/access\/(challenge|attest)|\/embed\/(captcha|playback)/i.test(url)) {
      const entry = { tail: url.split('/').slice(-2).join('/').split('?')[0], status: res.status(), bodySample: '' };
      sniff.apiResponses.push(entry);
      pendingBodies.push(res.text().then((body) => { entry.bodySample = String(body || '').slice(0, 500); }).catch(() => {}));
    }
    if (!/challenge|pow|captcha|attest|verify|api\.php|\/api\//i.test(url)) return;
    if (sniff.interestingResponses.length >= 12) return;
    const entry = { url, status: res.status() };
    sniff.interestingResponses.push(entry);
    res.text().then((body) => {
      entry.bodySample = String(body || '').slice(0, 400);
    }).catch(() => {});
  });
  try {
    await page.goto(embedUrl, {
      waitUntil: 'domcontentloaded',
      timeout: 35000,
      referer: `${playerOrigin}/`,
    });
  } catch (error) {
    sniff.error = `goto: ${String(error).slice(0, 240)}`;
  }
  try {
    sniff.pageTitle = await page.title();
    await page.waitForTimeout(3000);
    // lk21dl's Chromium capture clicks the player centre once the challenge
    // has had time to solve; try a real click, then JS play fallbacks.
    await page.mouse.click(640, 360).catch(() => {});
    await page.evaluate(() => {
      try {
        const icon = document.querySelector('.jw-display-icon-container, .jw-icon-display, .vjs-big-play-button');
        if (icon) icon.click();
      } catch { /* ignore */ }
      try {
        if (window.jwplayer?.()) { window.jwplayer().setMute(true); window.jwplayer().play(); }
      } catch { /* ignore */ }
      try { document.querySelector('video')?.play()?.catch(() => {}); } catch { /* ignore */ }
    }).catch(() => {});
    for (let i = 0; i < 48 && sniff.mediaRequests.length === 0; i++) {
      await page.waitForTimeout(250);
    }
    if (sniff.mediaRequests.length === 0) {
      await page.mouse.click(640, 360).catch(() => {});
      for (let i = 0; i < 40 && sniff.mediaRequests.length === 0; i++) {
        await page.waitForTimeout(250);
      }
    }
  } catch (error) {
    sniff.error = sniff.error || String(error).slice(0, 240);
  } finally {
    // Let in-flight XHR/JS body reads settle before closing the page,
    // otherwise late bodies (captcha/verify/playback) are lost.
    await Promise.race([
      Promise.allSettled(pendingBodies),
      new Promise((resolve) => setTimeout(resolve, 4000)),
    ]);
    await page.close().catch(() => {});
  }
  sniff.scriptSrcs = [...new Set(sniff.scriptSrcs)].slice(0, 40);
  return sniff;
}

/**
 * Pure-HTTP Byse replay (same steps as lib/multimovies MMFilemoon, which the
 * Kotlin CastResolver delegates to): challenge -> ECDSA attest -> captcha
 * PoW -> verify -> sealed playback. Returns a summary record; never throws.
 */
async function probeByseHttp(context, embedUrl, playerOrigin) {
  const out = { attempted: false };
  const match = String(embedUrl || '').match(/^https?:\/\/([^/]+)\/e\/([A-Za-z0-9_-]+)(?:[?#]|$)/);
  if (!match) return out;
  out.attempted = true;
  const host = match[1];
  const code = match[2];
  out.host = host;
  out.code = code;
  const baseHeaders = {
    'User-Agent': 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36',
    Referer: embedUrl,
  };
  out.ua = baseHeaders['User-Agent'];
  // Cookies live in the BrowserContext jar (shared by page fetch and
  // context.request). A manual Cookie header would clobber the server-set
  // session cookie the PoW verify is bound to, so we never set one; the
  // byse_viewer_id/device_id pair is added to the jar after attest instead
  // (the same trick lib/multimovies MMNet uses with its own jar).
  const call = async (method, path, bodyObj, extraHeaders = {}) => {
    const headers = { ...baseHeaders, ...extraHeaders };
    const options = { headers, timeout: 25000 };
    let res;
    if (method === 'POST') {
      headers['Content-Type'] = 'application/json';
      options.data = JSON.stringify(bodyObj ?? {});
      res = await context.request.post(`https://${host}${path}`, options);
    } else {
      res = await context.request.get(`https://${host}${path}`, options);
    }
    const text = await res.text().catch(() => '');
    let json = null;
    try { json = JSON.parse(text); } catch { /* non-JSON */ }
    return { status: res.status(), json, text };
  };
  const steps = {};
  try {
    const challenge = await call('POST', '/api/videos/access/challenge', {});
    steps.challenge = challenge.status;
    const challengeId = challenge.json?.challenge_id;
    const nonce = challenge.json?.nonce;
    if (!challengeId || !nonce) { out.steps = steps; out.error = `challenge fields missing: ${challenge.text.slice(0, 160)}`; return out; }

    const { publicKey, privateKey } = generateKeyPairSync('ec', { namedCurve: 'P-256' });
    const jwk = publicKey.export({ format: 'jwk' });
    const signature = b64urlEncode(cryptoSign('sha256', Buffer.from(String(nonce), 'utf8'), { key: privateKey, dsaEncoding: 'ieee-p1363' }));
    const randomHash = () => b64urlEncode(randomBytes(32));
    const client = {
      user_agent: baseHeaders['User-Agent'],
      architecture: 'x86', bitness: '64', platform: 'Windows', platform_version: '19.0.0', model: '',
      ua_full_version: '131.0.0.0',
      brand_full_versions: [
        { brand: 'Chromium', version: '131.0.0.0' },
        { brand: 'Not A(Brand', version: '99.0.0.0' },
      ],
      pixel_ratio: 1, screen_width: 1920, screen_height: 1080, color_depth: 24,
      languages: ['en-US'], timezone: 'Asia/Kolkata', hardware_concurrency: 8, device_memory: 8,
      touch_points: 0, webgl_vendor: 'Google Inc. (AMD)', webgl_renderer: 'ANGLE (AMD, Radeon RX 560 Series (0x000067FF) Direct3D11 vs_5_0 ps_5_0, D3D11)',
      canvas_hash: randomHash(), audio_hash: randomHash(), webgl_params_hash: randomHash(),
      fonts_hash: randomHash(), codecs_hash: randomHash(), media_devices: 'ai1ao1vi1',
      pointer_type: 'fine,hover',
      extra: { vendor: 'Google Inc.', appVersion: 'Mozilla/5.0 (Windows NT 10.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36' },
    };
    const attest = await call('POST', '/api/videos/access/attest', {
      viewer_id: '', device_id: '', challenge_id: challengeId, nonce, signature,
      public_key: { kty: jwk.kty, crv: jwk.crv, x: jwk.x, y: jwk.y },
      client, storage: {}, attributes: { entropy: 'high' },
    });
    steps.attest = attest.status;
    const token = attest.json?.token;
    if (!token) { out.steps = steps; out.error = `attest token missing: ${attest.text.slice(0, 160)}`; return out; }
    const fingerprint = {
      token,
      viewer_id: attest.json.viewer_id || '',
      device_id: attest.json.device_id || '',
      confidence: attest.json.confidence ?? 0.5,
    };
    const byseCookies = [];
    if (fingerprint.viewer_id) byseCookies.push({ name: 'byse_viewer_id', value: fingerprint.viewer_id, domain: host, path: '/' });
    if (fingerprint.device_id) byseCookies.push({ name: 'byse_device_id', value: fingerprint.device_id, domain: host, path: '/' });
    if (byseCookies.length) await context.addCookies(byseCookies).catch(() => {});
    out.confidence = fingerprint.confidence;

    // Try both PoW families with a fresh captcha each: newer Byse frontends
    // (mfw09) hash with SHA-256, older ones (bysetayico) with the custom
    // grHash that lib/multimovies MMCrypto implements. A failed verify burns
    // its pow_token, so each attempt needs a new captcha.
    let captchaToken = null;
    out.powAttempts = {};
    for (const [algo, solver] of [['sha256', solvePowSha256], ['grHash', solvePow]]) {
      const captcha = await call('POST', `/api/videos/${code}/embed/captcha`, { fingerprint });
      steps.captcha = captcha.status;
      const powToken = captcha.json?.pow_token;
      const powNonce = captcha.json?.pow_nonce;
      const difficulty = captcha.json?.pow_difficulty || 0;
      out.powDifficulty = difficulty;
      out.powNonceSample = String(powNonce || '').slice(0, 24);
      if (!powToken || !powNonce) {
        out.powAttempts[algo] = { error: `captcha fields missing: ${captcha.text.slice(0, 120)}` };
        continue;
      }
      const solution = solver(powNonce, difficulty);
      if (solution === null) {
        out.powAttempts[algo] = { error: 'unsolved within budget' };
        continue;
      }
      const verify = await call('POST', `/api/videos/${code}/embed/captcha/verify`, { pow_token: powToken, solution, fingerprint });
      steps.verify = verify.status;
      out.powAttempts[algo] = { solution, verifyStatus: verify.status, reason: verify.json?.reason || verify.json?.status || 'ok' };
      if (verify.json?.token) {
        captchaToken = verify.json.token;
        out.powSolution = solution;
        out.powAlgo = algo;
        break;
      }
    }
    if (!captchaToken) { out.steps = steps; out.error = `verify failed for both algos: ${JSON.stringify(out.powAttempts).slice(0, 200)}`; return out; }

    // The server gates playback on the embedding origin: the embed host
    // itself (mfw09.org) is rejected with "embedding from <host> is not
    // allowed for this video". The parent player origin (videonode) is the
    // allowed embedder, so try it (bare host and full origin) before the
    // embed host itself. Each attempt is cheap; stop at the first sealed
    // payload.
    const playerHost = (() => { try { return new URL(playerOrigin).host; } catch { return ''; } })();
    const originCandidates = [
      ...(playerHost ? [playerHost, playerOrigin] : []),
      host,
    ];
    out.playbackAttempts = [];
    let playback = null;
    for (const origin of originCandidates) {
      const playbackRes = await call('POST', `/api/videos/${code}/embed/playback`, { fingerprint }, {
        'X-Captcha-Token': captchaToken,
        'X-Embed-Origin': origin,
        'X-Embed-Referer': embedUrl,
        'X-Embed-Parent': embedUrl,
      });
      steps.playback = playbackRes.status;
      out.playbackAttempts.push({ origin, status: playbackRes.status, error: playbackRes.json?.error || playbackRes.json?.reason || '' });
      if (playbackRes.json?.playback) { playback = playbackRes.json.playback; break; }
    }
    if (!playback) { out.steps = steps; out.error = `playback missing after ${out.playbackAttempts.length} attempts`; return out; }
    // Mirror MMFilemoon.assembleKey exactly: version is 1-based in 1..20,
    // the two key parts sit at (version, 31 - version) 1-based — i.e.
    // indices (version - 1, 30 - version) — blank parts are dropped.
    const version = parseInt(String(playback.version).trim(), 10);
    const parts = playback.key_parts || [];
    let key = null;
    if (version >= 1 && version <= 20) {
      const picked = [parts[version - 1], parts[30 - version]]
        .filter((p) => typeof p === 'string' && p.trim() !== '')
        .map((p) => b64urlDecode(p.trim()));
      if (picked.length === 2) key = Buffer.concat(picked);
    }
    out.keyLen = key ? key.length : 0;
    out.keyVersion = playback.version;
    if (!key) { out.steps = steps; out.error = `key assembly failed version=${playback.version} parts=${parts.length}`; return out; }
    const plain = JSON.parse(aesGcmDecrypt(key, b64urlDecode(playback.iv || ''), b64urlDecode(playback.payload || '')).toString('utf8'));
    out.sources = (plain.sources || []).map((s) => ({ label: s.label || '', url: s.url || '' }));
    out.steps = steps;
    out.playable = out.sources.length > 0;
  } catch (error) {
    out.steps = steps;
    out.error = String(error).slice(0, 300);
  }
  return out;
}

async function probeServer(context, player) {
  const result = {
    server: (player.server || '').toLowerCase() || null,
    playerUrl: player.url,
    ref: parseVideoNodeRef(player.url),
    apiPhp: null,
    branch: null,
    embedUrl: null,
    finalStream: null,
    playable: false,
    notes: [],
  };
  const ref = result.ref;
  if (!ref) {
    result.notes.push('player URL is not a videonode ref');
    return result;
  }
  result.server = result.server || ref.host;

  // 1) videonode api.php -> embedUrl (same request the Kotlin extractors make)
  try {
    const res = await context.request.post(`${ref.origin}/api.php`, {
      form: { host: ref.host, id: ref.id },
      headers: {
        'User-Agent': USER_AGENT,
        Referer: player.url,
        Origin: ref.origin,
        'Content-Type': 'application/x-www-form-urlencoded',
        'X-Requested-With': 'XMLHttpRequest',
      },
      timeout: 25000,
    });
    const text = await res.text();
    let embedUrl = null;
    try {
      embedUrl = JSON.parse(text)?.embedUrl || null;
    } catch { /* non-JSON */ }
    result.apiPhp = { status: res.status(), embedUrl, bodySample: text.slice(0, 200) };
    if (embedUrl) embedUrl = embedUrl.replace(/\\\//g, '/');
    result.embedUrl = embedUrl;
  } catch (error) {
    result.apiPhp = { error: String(error).slice(0, 300) };
  }
  if (!result.embedUrl) {
    result.notes.push('api.php returned no embedUrl');
    notice(`server=${result.server} api.php FAILED status=${result.apiPhp?.status ?? 'n/a'} error=${result.apiPhp?.error || 'none'} body=${redactLongTokens(result.apiPhp?.bodySample || '')}`);
    return result;
  }

  result.branch = classifyEmbed(result.embedUrl, ref.host);
  try { result.embedHost = new URL(result.embedUrl).host; } catch { result.embedHost = null; }
  notice(`server=${result.server} api.php HTTP=${result.apiPhp?.status ?? 'n/a'} embedHost=${result.embedHost} branch=${result.branch} embed=${redactUrlForSummary(result.embedUrl)}`);

  // 2a) P2P (and any playcdn embed): /verify/<slug> -> fileUrl -> playlist/segment
  if (result.branch === 'playcdn') {
    const slug = playCdnSlug(result.embedUrl);
    result.playCdnSlug = slug;
    try {
      const verifyOrigin = new URL(result.embedUrl).origin;
      const res = await context.request.get(`${verifyOrigin}/verify/${encodeURIComponent(slug)}`, {
        headers: {
          'User-Agent': USER_AGENT,
          Referer: result.embedUrl,
          'X-Requested-With': 'XMLHttpRequest',
        },
        timeout: 25000,
      });
      const text = await res.text();
      let fileUrl = null;
      let status = null;
      try {
        const json = JSON.parse(text);
        status = json?.status || null;
        fileUrl = json?.fileUrl ? String(json.fileUrl).replace(/\\\//g, '/') : null;
      } catch { /* non-JSON */ }
      result.verify = { status: res.status(), jsonStatus: status, fileUrl, bodySample: text.slice(0, 200) };
      if (fileUrl) {
        result.finalStream = await verifyPlaylist(context.request, fileUrl, `${verifyOrigin}/`);
        result.playable = Boolean(result.finalStream.fetched && (result.finalStream.segmentOk || !result.finalStream.segment));
        notice(`server=${result.server} verify HTTP=${res.status()} jsonStatus=${status} file=${redactUrlForSummary(fileUrl)} kind=${result.finalStream.kind || 'n/a'} playlist=${result.finalStream.isPlaylist} httpStatus=${result.finalStream.status} segmentStatus=${result.finalStream.segment?.status ?? 'none'} segmentOk=${result.finalStream.segmentOk ?? 'n/a'}`);
      } else {
        result.notes.push('verify returned no fileUrl');
      }
    } catch (error) {
      result.verify = { error: String(error).slice(0, 300) };
    }
    return result;
  }

  // 2b) Direct HLS embed
  if (result.branch === 'directHls') {
    result.finalStream = await verifyPlaylist(
      context.request, result.embedUrl, `${ref.origin}/`);
    result.playable = Boolean(result.finalStream.fetched);
    return result;
  }

  // 2c) SPA embed (cast HD player / hydrax): drive Chromium and sniff media
  // Pure-HTTP replay of the Byse-family endpoints (mirrors the Kotlin
  // layers): bare playback, challenge, and the embed settings/details the
  // SPA itself calls. One bundled notice — many small annotations get
  // dropped by the runner once a job emits too many.
  try {
    const embed = new URL(result.embedUrl);
    const code = embed.pathname.split('/').filter(Boolean).pop();
    const host = embed.host;
    const replay = async (label, promise) => {
      const res = await promise.catch((e) => ({ status: () => `err:${String(e).slice(0, 80)}`, text: async () => '' }));
      const body = redactLongTokens(await res.text().catch(() => '')).slice(0, 500);
      return `${label}[${res.status()} ${body}]`;
    };
    const h = { 'User-Agent': USER_AGENT, Referer: result.embedUrl, Accept: 'application/json, text/plain, */*' };
    const parts = [];
    parts.push(await replay('bare', context.request.get(`https://${host}/api/videos/${code}/`, { headers: h, timeout: 20000 })));
    parts.push(await replay('challenge', context.request.post(`https://${host}/api/videos/access/challenge`, {
      data: '{}', headers: { ...h, 'Content-Type': 'application/json' }, timeout: 20000,
    })));
    parts.push(await replay('settings', context.request.get(`https://${host}/api/videos/${code}/embed/settings`, { headers: h, timeout: 20000 })));
    parts.push(await replay('details', context.request.get(`https://${host}/api/videos/${code}/embed/details`, { headers: h, timeout: 20000 })));
    notice(`http-replay server=${result.server} ${parts.join(' ').slice(0, 1900)}`);
  } catch (error) {
    notice(`http-replay server=${result.server} FAILED ${String(error).slice(0, 200)}`);
  }

  const byseHttp = await probeByseHttp(context, result.embedUrl, ref.origin);
  if (byseHttp.attempted) {
    result.byseHttp = byseHttp;
    notice(`byse-http server=${result.server} steps=${JSON.stringify(byseHttp.steps || {})} confidence=${byseHttp.confidence ?? 'n/a'} powDiff=${byseHttp.powDifficulty ?? 'n/a'} powAlgo=${byseHttp.powAlgo || 'none'} powNonce=${byseHttp.powNonceSample || 'n/a'} attempts=${JSON.stringify(byseHttp.powAttempts || {})} sources=${(byseHttp.sources || []).map((s) => s.label).join(',')} playable=${byseHttp.playable || false} pbAttempts=${JSON.stringify(byseHttp.playbackAttempts || [])} error=${byseHttp.error || 'none'} first=${byseHttp.sources?.[0] ? redactUrlForSummary(byseHttp.sources[0].url) : 'none'}`.slice(0, 1900));
    if (byseHttp.playable && byseHttp.sources?.[0]) {
      const verified = await verifyPlaylist(context.request, byseHttp.sources[0].url, result.embedUrl, byseHttp.ua);
      result.byseHttp.verified = verified;
      notice(`byse-http-verify server=${result.server} kind=${verified.kind || 'n/a'} http=${verified.status} segment=${verified.segment?.status ?? 'none'} variants=${(verified.variants || []).map((v) => v.resolution || '?').join(',')}`.slice(0, 900));
    }
  }

  const sniff = await sniffSpaPlayer(context, result.embedUrl, ref.origin);
  result.browserSniff = sniff;
  const reqPart = sniff.interestingRequests.slice(0, 10)
    .map((r) => `${r.method} ${hostPath(r.url)}${r.postDataSample ? ` body=${redactLongTokens(r.postDataSample)}` : ''}`).join('; ');
  const resPart = (sniff.interestingResponses || []).slice(0, 8)
    .map((r) => `${r.status} ${hostPath(r.url)} body=${redactLongTokens(r.bodySample || '')}`).join('; ');
  const mediaPart = sniff.mediaRequests.slice(0, 4).map((r) => `${r.method} ${redactUrlForSummary(r.url)}`).join('; ');
  notice(`sniff-detail server=${result.server} title=${sniff.pageTitle || 'n/a'} error=${sniff.error || 'none'} scripts=${sniff.scriptSrcs.slice(0, 10).map(hostPath).join(',')} REQ[${reqPart}] RES[${resPart}] MEDIA[${mediaPart}]`.slice(0, 1900));
  const apiPart = (sniff.apiResponses || [])
    .map((r) => `${r.tail} ${r.status} ${redactLongTokens(r.bodySample || '')}`).join(' | ');
  if (apiPart) notice(`byse-sniff-api server=${result.server} ${apiPart}`.slice(0, 1900));
  const powSnippets = extractPowSnippets(sniff.powText);
  if (powSnippets) notice(`byse-pow-js server=${result.server} len=${(sniff.powText || '').length} ${redactLongTokens(powSnippets)}`.slice(0, 1900));
  const hdrRec = (sniff.interestingRequests || []).find((r) => /playback/i.test(r.url) && r.headersSample)
    || (sniff.interestingRequests || []).find((r) => r.headersSample);
  if (hdrRec) notice(`byse-hdrs server=${result.server} ${hostPath(hdrRec.url)} ${JSON.stringify(hdrRec.headersSample)}`.slice(0, 1900));
  const master = sniff.mediaRequests.find((r) => /master\.m3u8/i.test(r.url))
    || sniff.mediaRequests.find((r) => /\.m3u8($|\?)/i.test(r.url));
  const mp4 = sniff.mediaRequests.find((r) => /\.mp4($|\?)/i.test(r.url));
  if (master) {
    result.finalStream = await verifyPlaylist(context.request, master.url, result.embedUrl);
  } else if (mp4) {
    result.finalStream = { url: mp4.url, kind: 'mp4' };
    try {
      const res = await context.request.get(mp4.url, {
        headers: { Referer: result.embedUrl, 'User-Agent': USER_AGENT, Range: 'bytes=0-1023' },
        timeout: 25000,
      });
      result.finalStream.status = res.status();
      result.playable = res.status() >= 200 && res.status() < 400;
    } catch (error) {
      result.finalStream.error = String(error).slice(0, 300);
    }
  } else {
    result.notes.push('no .m3u8/.mp4 media request sniffed from SPA player (see browserSniff)');
  }
  if (result.finalStream && result.finalStream.fetched !== undefined) {
    result.playable = Boolean(result.finalStream.fetched &&
      (result.finalStream.segmentOk || !result.finalStream.segment));
  }
  return result;
}

function serverNoticeLine(s) {
  const variants = s.finalStream?.variants?.length
    ? s.finalStream.variants.map((v) => v.resolution || '?').join(',')
    : '-';
  return [
    `server=${s.server || '?'}`,
    `branch=${s.branch || 'n/a'}`,
    `embedHost=${s.embedHost || '-'}`,
    `playable=${s.playable}`,
    `final=${s.finalStream ? redactUrlForSummary(s.finalStream.url) : 'none'}`,
    `variants=${variants}`,
  ].join(' ');
}

function hostPath(url) {
  try {
    const u = new URL(url);
    return `${u.host}${u.pathname}`;
  } catch {
    return String(url || '');
  }
}

function buildPrComment(report) {
  const lines = [
    '<!-- lk21-stream-probe -->',
    '## LK21 stream probe (Chromium)',
    '',
    `- Target: ${report.targetUrl}`,
    `- Inspected at: ${report.inspectedAt}`,
    `- Detail page: HTTP ${report.detailPage?.status ?? 'n/a'} -> ${report.detailPage?.finalUrl || 'n/a'} | title: ${report.detailPage?.title || 'n/a'} | anti-bot challenge: ${report.blocked}`,
    `- Players found: ${(report.detailPage?.players || []).map((p) => `${p.server || '?'} ${p.url}`).join(' ; ') || 'none'}`,
    '',
    '| Server | Branch | Playable | Final stream | Variants |',
    '| --- | --- | --- | --- | --- |',
  ];
  for (const s of report.servers) {
    const variants = s.finalStream?.variants?.length
      ? s.finalStream.variants.map((v) => v.resolution || v.bandwidth || '?').join(', ')
      : '—';
    lines.push(`| ${s.server || '?'} | ${s.branch || 'n/a'} (${s.embedHost || '—'}) | ${s.playable ? 'yes' : 'no'} | ${s.finalStream ? redactUrlForSummary(s.finalStream.url) : 'none'} | ${variants} |`);
  }
  for (const s of report.servers) {
    lines.push('', `### ${s.server || '?'} player`, '', '```text');
    lines.push(`playerUrl: ${s.playerUrl}`);
    lines.push(`ref: ${JSON.stringify(s.ref)}`);
    lines.push(`api.php: ${redactLongTokens(JSON.stringify(s.apiPhp || {}))}`);
    lines.push(`embedUrl: ${s.embedUrl ? redactUrlForSummary(s.embedUrl) : 'none'}`);
    if (s.verify) lines.push(`verify: ${redactLongTokens(JSON.stringify(s.verify))}`);
    if (s.finalStream) lines.push(`finalStream: ${redactLongTokens(JSON.stringify(s.finalStream))}`);
    if (s.browserSniff) {
      const sniff = s.browserSniff;
      lines.push(`sniff title: ${sniff.pageTitle || 'n/a'} error: ${sniff.error || 'none'}`);
      lines.push(`sniff scripts: ${sniff.scriptSrcs.map(hostPath).join(', ')}`);
      for (const r of sniff.interestingRequests) {
        lines.push(`sniff interesting req: ${r.method} ${hostPath(r.url)}${r.postDataSample ? ` body=${redactLongTokens(r.postDataSample)}` : ''}`);
      }
      for (const r of sniff.interestingResponses || []) {
        lines.push(`sniff interesting res: ${r.status} ${hostPath(r.url)} body=${redactLongTokens(r.bodySample || '')}`);
      }
      for (const r of sniff.mediaRequests) {
        lines.push(`sniff media req: ${r.method} ${redactUrlForSummary(r.url)}`);
      }
    }
    if (s.notes?.length) lines.push(`notes: ${s.notes.join('; ')}`);
    lines.push('```');
  }
  lines.push('', '_Signed query values are truncated; full URLs are in the lk21-chromium-stream-probe artifact. Tokens expire quickly._');
  return lines.join('\n');
}

/** Post/update the probe report as a PR comment (best effort, PR runs only). */
async function upsertPrComment(report) {
  const repo = process.env.GITHUB_REPOSITORY;
  const prNumber = process.env.LK21_PROBE_PR_NUMBER;
  const token = process.env.GITHUB_TOKEN;
  console.log(`::warning::LK21 probe PR-comment env: pr=${prNumber || 'none'} repo=${repo || 'none'} token=${token ? 'set' : 'unset'}`);
  if (!repo || !prNumber || !token) return;
  const body = buildPrComment(report);
  const headers = {
    Authorization: `Bearer ${token}`,
    Accept: 'application/vnd.github+json',
    'Content-Type': 'application/json',
    'X-GitHub-Api-Version': '2022-11-28',
  };
  try {
    const listRes = await fetch(`https://api.github.com/repos/${repo}/issues/${prNumber}/comments?per_page=100`, { headers });
    if (listRes.ok) {
      const comments = await listRes.json();
      const existing = (Array.isArray(comments) ? comments : []).find((c) => String(c.body || '').includes('<!-- lk21-stream-probe -->'));
      if (existing) {
        const patchRes = await fetch(`https://api.github.com/repos/${repo}/issues/comments/${existing.id}`, {
          method: 'PATCH',
          headers,
          body: JSON.stringify({ body }),
        });
        console.log(`::warning::Updated LK21 probe PR comment (HTTP ${patchRes.status})`);
        return;
      }
      console.log(`::warning::LK21 probe comment list HTTP ${listRes.status}, creating new comment`);
    }
    console.log(`::warning::LK21 probe posting comment (${body.length} chars)`);
    const postRes = await fetch(`https://api.github.com/repos/${repo}/issues/${prNumber}/comments`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ body }),
      signal: AbortSignal.timeout(20000),
    });
    console.log(`::warning::Posted LK21 probe PR comment (HTTP ${postRes.status})`);
  } catch (error) {
    console.log(`::warning::PR comment skipped: ${String(error).slice(0, 200)}`);
  }
}

/** Open a detail/mirror page in a fresh tab and pull its player list. */
async function extractPlayersFromPage(context, url) {
  const page = await context.newPage();
  try {
    const response = await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 35000 }).catch(() => null);
    await page.waitForTimeout(800).catch(() => {});
    const players = await page.evaluate(() => {
      const found = [];
      const seen = new Set();
      const add = (server, u) => {
        if (!u || seen.has(u)) return;
        seen.add(u);
        found.push({ server, url: u });
      };
      document.querySelectorAll('#player-list a, a[data-server]').forEach((a) => {
        add((a.getAttribute('data-server') || '').toLowerCase() || null, a.getAttribute('data-url') || a.href || null);
      });
      document.querySelectorAll('#player-select option').forEach((o) => {
        add((o.getAttribute('data-server') || '').toLowerCase() || null, o.value || null);
      });
      const main = document.querySelector('iframe#main-player, iframe[src*="videonode"]');
      if (main) add(null, main.getAttribute('src') || main.src || null);
      return found;
    }).catch(() => []);
    if (players.length) return { status: response?.status() ?? null, players: sortPlayers(players) };
    const html = await page.content().catch(() => '');
    return { status: response?.status() ?? null, players: extractPlayerRefsFromHtml(html) };
  } finally {
    await page.close().catch(() => {});
  }
}

async function main() {
  const targetUrl = (process.env.LK21_PROBE_URL || DEFAULT_PROBE_URL).trim();
  const outputPath = process.env.LK21_PROBE_OUTPUT || 'lk21-stream-probe.json';
  const strict = process.env.LK21_PROBE_STRICT === '1';
  console.log(`::warning::LK21 probe main() entered, target=${targetUrl}`);
  // Placeholder report first: if the browser phase dies, the artifact still
  // shows how far the probe got instead of being silently absent.
  await writeFile(outputPath, `${JSON.stringify({ startedAt: new Date().toISOString(), targetUrl, phase: 'browser-launch' }, null, 2)}\n`).catch(() => {});

  const report = {
    inspectedAt: new Date().toISOString(),
    browser: 'Chromium via Playwright',
    targetUrl,
    detailPage: null,
    servers: [],
    verdict: {},
    blocked: false,
  };

  const { chromium } = await import('playwright');
  const browser = await chromium.launch({ headless: true });
  const context = await browser.newContext({
    userAgent: USER_AGENT,
    viewport: { width: 1280, height: 720 },
  });
  const networkLog = [];

  try {
    const page = await context.newPage();
    attachNetworkLog(page, networkLog);

    let status = null;
    try {
      const response = await page.goto(targetUrl, { waitUntil: 'domcontentloaded', timeout: 35000 });
      status = response?.status() ?? null;
    } catch (error) {
      report.detailPage = { url: targetUrl, error: String(error).slice(0, 400) };
    }
    await page.waitForTimeout(1200).catch(() => {});

    const dom = await page.evaluate(() => {
      const players = [];
      const seen = new Set();
      const add = (server, url, text) => {
        if (!url || seen.has(url)) return;
        seen.add(url);
        players.push({ server, url, text: (text || '').trim().slice(0, 80) });
      };
      document.querySelectorAll('#player-list a[data-server], #player-list a, a[data-server]').forEach((a) => {
        add(
          (a.getAttribute('data-server') || '').toLowerCase() || null,
          a.getAttribute('data-url') || a.href || null,
          a.textContent || '',
        );
      });
      document.querySelectorAll('#player-select option').forEach((o) => {
        add((o.getAttribute('data-server') || '').toLowerCase() || null, o.value || null, o.textContent || '');
      });
      const main = document.querySelector(
        'iframe#main-player, iframe[src*="videonode"], iframe[src*="/iframe3/"]',
      );
      return {
        title: document.title || '',
        players,
        mainPlayer: main ? (main.getAttribute('src') || main.src || null) : null,
        bodyTextSample: (document.body?.innerText || '').slice(0, 1500),
        bodyHtmlSample: (document.documentElement?.outerHTML || '').slice(0, 4000),
      };
    }).catch(() => null);

    let players = dom?.players || [];
    if (!players.length) {
      const html = await page.content().catch(() => '');
      players = extractPlayerRefsFromHtml(html);
      report.detailPage = { ...(report.detailPage || {}), playersFromHtmlFallback: players.length };
    }
    players = sortPlayers(players);

    if (!players.length) {
      // The detail host refused this IP outright (instant TLS/connection
      // failure is typical for datacenter runners). Try mirror hosts for the
      // same slug, then the public fixture players, so the videonode ->
      // playcdn/cast downstream chains are still probed for real.
      let slug = null;
      try { slug = new URL(targetUrl).pathname.split('/').filter(Boolean).pop() || null; } catch { /* ignore */ }
      const mirrors = slug
        ? [
          `https://lk21.de/${slug}`,
          `https://tv12.lk21official.cc/${slug}`,
          `https://tv.lk21official.us/${slug}`,
        ].filter((u) => u !== targetUrl)
        : [];
      for (const mirror of mirrors) {
        console.log(`::warning::LK21 probe detail unreachable, trying mirror ${mirror}`);
        const attempt = await extractPlayersFromPage(context, mirror).catch(() => null);
        console.log(`::warning::LK21 probe mirror ${mirror} -> HTTP ${attempt?.status ?? 'n/a'}, ${attempt?.players?.length || 0} players`);
        if (attempt?.players?.length) {
          players = attempt.players;
          report.detailPage = { ...(report.detailPage || {}), mirrorUsed: mirror, mirrorStatus: attempt.status };
          break;
        }
      }
      if (!players.length) {
        console.log('::warning::LK21 probe falling back to public fixture players (detail host unreachable from this IP)');
        players = FIXTURE_PLAYERS;
        report.detailPage = { ...(report.detailPage || {}), fixtureFallback: true };
      }
    }

    report.blocked = Boolean(dom && isChallengePage(dom.title, dom.bodyTextSample));
    report.detailPage = {
      ...(report.detailPage || {}),
      url: targetUrl,
      status,
      finalUrl: page.url(),
      title: dom?.title || null,
      mainPlayer: dom?.mainPlayer || null,
      players,
    };
    console.log(`Detail page: HTTP ${status ?? 'n/a'} -> ${page.url()} | players=${players.length} | blocked=${report.blocked}`);
    notice(`detail HTTP=${status ?? 'n/a'} finalUrl=${page.url()} players=${players.map((p) => p.server || '?').join(',') || 'none'} blocked=${report.blocked} error=${report.detailPage?.error || 'none'}`);

    if (!players.length) {
      report.verdict = { note: 'detail page served an anti-bot challenge; player list unavailable from this IP' };
    } else {
      for (const player of players.slice(0, 6)) {
        const result = await probeServer(context, player);
        report.servers.push(result);
        console.log(
          `${result.server || '?'}: branch=${result.branch || 'n/a'} embed=${result.embedHost || 'n/a'} ` +
          `final=${result.finalStream ? redactUrlForSummary(result.finalStream.url) : 'none'} playable=${result.playable}`,
        );
        notice(serverNoticeLine(result));
      }
      for (const server of report.servers) {
        report.verdict[server.server || 'unknown'] = server.playable;
      }
    }

    report.networkInteresting = networkLog.filter((e) =>
      /\.m3u8($|\?)/i.test(e.url || '') || /api\.php|\/verify\//i.test(e.url || '') ||
      /challenge|pow|captcha|attest/i.test(e.url || ''));
    await page.close().catch(() => {});
  } catch (error) {
    report.error = String(error).slice(0, 500);
    console.error(`Probe driver error: ${report.error}`);
  } finally {
    await browser.close().catch(() => {});
  }

  await writeFile(outputPath, `${JSON.stringify(report, null, 2)}\n`);
  await upsertPrComment(report);
  const playableCount = report.servers.filter((s) => s.playable).length;
  console.log(`Probe done: ${playableCount}/${report.servers.length} discovered servers playable; report at ${outputPath}`);

  if (process.env.GITHUB_STEP_SUMMARY) {
    const rows = report.servers.map((s) => {
      const variants = s.finalStream?.variants?.length
        ? s.finalStream.variants.map((v) => v.resolution || v.bandwidth || '?').join(', ')
        : '—';
      return `| ${s.server || '?'} | ${s.branch || 'n/a'} (${s.embedHost || '—'}) | ${s.finalStream ? redactUrlForSummary(s.finalStream.url) : 'none'} | ${variants} | ${s.playable ? '✅ yes' : '❌ no'} |`;
    });
    const summary = [
      '## LK21 stream probe (Chromium)',
      '',
      `- Target: ${targetUrl}`,
      `- Inspected at: ${report.inspectedAt}`,
      `- Detail page HTTP: ${report.detailPage?.status ?? 'n/a'} (final: ${report.detailPage?.finalUrl || 'n/a'})`,
      `- Anti-bot challenge observed: ${report.blocked ? '**yes — this IP was blocked/challenged**' : 'no'}`,
      '',
      '| Server | Branch (embed host) | Final stream | Variants | Playable |',
      '| --- | --- | --- | --- | --- |',
      ...rows,
      '',
      playableCount === 0 && report.servers.length === 0
        ? 'No servers resolved — see the uploaded JSON artifact for the full network log.'
        : `${playableCount}/${report.servers.length} discovered servers resolved to a playable stream. Full URLs, headers and sniffed requests are in the JSON artifact.`,
      '',
    ].join('\n');
    await appendFile(process.env.GITHUB_STEP_SUMMARY, summary);
  }

  if (strict && (report.blocked || report.servers.some((s) => !s.playable) || report.servers.length === 0)) {
    console.error('LK21_PROBE_STRICT=1 and not every discovered server is playable — failing.');
    process.exitCode = 1;
  }
}

const isMain = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isMain) {
  await main();
}
