/**
 * xHamster toolkit — standalone, ESM, tanpa Chromium (opsional Chromium).
 *
 * Scraper ini memakai halaman HTML dan API publik yang dipanggil xhamster.com
 * (hasil inspeksi DevTools/Network):
 *
 *   GET  https://xhamster.com/                         beranda
 *   GET  https://xhamster.com/gay                      beranda mode gay
 *   GET  https://xhamster.com/shemale                  beranda mode transgender
 *   GET  https://xhamster.com/search/<query>           pencarian (+ ?page=N)
 *   GET  https://xhamster.com/videos/<slug>-<hash>     detail + rekomendasi
 *   GET  https://xhamster.com/api/front/search/suggest?searchValue=..&searchScope=videos&orientation=..
 *   GET  https://xhamster.com/api/front/player/video-list/<id>?preferredLang=en
 *   GET  https://xhamster.com/movies/<hash>/download/<quality>
 *
 * Detail video membawa `window.initials` berisi `videoModel`, `videoEntity`,
 * `relatedVideosComponent`, `videoTagsComponent`, dan `xplayerSettings` yang
 * memuat sumber streaming (HLS + MP4). Sebagian URL sumber diacak dengan
 * ciphertext hex (byte algoritma + seed + XOR) dan dibuka di sini.
 *
 * Mode konten dipilih lewat cookie `x_content_preference_index`
 * (`straight`, `gay`, `shemale`) sekaligus path beranda yang sesuai.
 *
 * Pemakaian:
 *
 *   import xhamster, { xhamsterVideo, xhamsterSearch } from './xhamster-toolkit.js';
 *
 *   const beranda = await xhamster('https://xhamster.com/', { orientation: 'gay' });
 *   const cari = await xhamsterSearch('test', { orientation: 'shemale' });
 *   const detail = await xhamsterVideo('https://xhamster.com/videos/xhk0PeT');
 *   console.log(detail.result.streams, detail.result.recommended);
 *
 *   await xhamsterVideo('https://xhamster.com/videos/xhk0PeT', {
 *      quality: '720',
 *      outputPath: 'out/video.mp4',
 *   });
 */
import { mkdir, open, rm } from 'node:fs/promises';
import path from 'node:path';
import { Readable, Transform } from 'node:stream';
import { pipeline } from 'node:stream/promises';

const SITE_URL = 'https://xhamster.com';
const USER_AGENT =
   'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) ' +
   'Chrome/131.0.0.0 Safari/537.36';
const DEFAULT_TIMEOUT_MS = 45_000;
const DEFAULT_DOWNLOAD_TIMEOUT_MS = 180_000;
const DEFAULT_MAX_DOWNLOAD_BYTES = 1024 * 1024 * 1024;
const RETRYABLE_STATUSES = new Set([408, 425, 429, 500, 502, 503, 504, 520, 522]);
const DOWNLOAD_QUALITIES = ['144p', '240p', '480p', '720p', '1080p'];
const ACCEPT_COOKIES = '%7B%22e%22%3A1%2C%22f%22%3A1%2C%22t%22%3A1%2C%22a%22%3A1%7D';

const ORIENTATIONS = Object.freeze({
   straight: { label: 'Straight', prefix: '', cookie: 'straight' },
   gay: { label: 'Gay', prefix: '/gay', cookie: 'gay' },
   shemale: { label: 'Transgender', prefix: '/shemale', cookie: 'shemale' },
});

const ORIENTATION_ALIASES = Object.freeze({
   straight: 'straight',
   hetero: 'straight',
   heteroseksual: 'straight',
   normal: 'straight',
   gay: 'gay',
   homo: 'gay',
   homoseksual: 'gay',
   shemale: 'shemale',
   trans: 'shemale',
   transgender: 'shemale',
   transsexual: 'shemale',
   tranny: 'shemale',
   ladyboy: 'shemale',
});

export class XhamsterError extends Error {
   /**
    * @param {string} message
    * @param {{ code?: string, status?: number|null, details?: unknown, cause?: unknown }} [options]
    */
   constructor(message, options = {}) {
      super(message, options.cause ? { cause: options.cause } : undefined);
      this.name = 'XhamsterError';
      this.code = options.code ?? 'XHAMSTER_FAILED';
      this.status = options.status ?? null;
      this.details = options.details ?? null;
   }

   toJSON() {
      return { name: this.name, code: this.code, status: this.status, message: this.message };
   }
}

// ---------------------------------------------------------------------------
// Utilitas kecil
// ---------------------------------------------------------------------------

function i32(value) {
   return value | 0;
}

function decodeEntities(value) {
   return String(value ?? '')
      .replace(/&#x([0-9a-f]+);/gi, (_m, hex) => String.fromCodePoint(parseInt(hex, 16)))
      .replace(/&#(\d+);/g, (_m, dec) => String.fromCodePoint(Number(dec)))
      .replace(/&quot;/gi, '"')
      .replace(/&apos;|&#39;/gi, "'")
      .replace(/&lt;/gi, '<')
      .replace(/&gt;/gi, '>')
      .replace(/&nbsp;/gi, ' ')
      .replace(/&amp;/gi, '&');
}

function stripTags(value) {
   return decodeEntities(String(value ?? '').replace(/<[^>]*>/g, ' ')).replace(/\s+/g, ' ').trim();
}

/**
 * Ubah "20:39", "1:02:03", atau angka detik menjadi detik.
 * @param {unknown} value
 * @returns {number|null}
 */
export function parseDuration(value) {
   if (typeof value === 'number' && Number.isFinite(value)) return Math.round(value);
   const text = String(value ?? '').trim();
   if (!text) return null;
   if (/^\d+$/.test(text)) return Number(text);
   const parts = text.split(':').map(Number);
   if (parts.some((part) => !Number.isFinite(part))) return null;
   return parts.reduce((total, part) => total * 60 + part, 0);
}

/**
 * Ubah "4.4M views" / "971.5K" / "1,234" menjadi angka.
 * @param {unknown} value
 * @returns {number|null}
 */
export function parseCount(value) {
   const text = String(value ?? '').trim();
   const match = text.match(/([\d.,]+)\s*([kmb])?/i);
   if (!match) return null;
   const base = Number(match[1].replace(/,/g, ''));
   if (!Number.isFinite(base)) return null;
   const suffix = (match[2] || '').toLowerCase();
   const scale = suffix === 'k' ? 1e3 : suffix === 'm' ? 1e6 : suffix === 'b' ? 1e9 : 1;
   return Math.round(base * scale);
}

function formatDuration(seconds) {
   if (!Number.isFinite(seconds) || seconds <= 0) return null;
   const total = Math.round(seconds);
   const h = Math.floor(total / 3600);
   const m = Math.floor((total % 3600) / 60);
   const s = total % 60;
   const mm = h > 0 ? String(m).padStart(2, '0') : String(m);
   return `${h > 0 ? `${h}:` : ''}${mm}:${String(s).padStart(2, '0')}`;
}

function safeTitle(title) {
   return (
      String(title || 'xhamster-video')
         .normalize('NFKC')
         .replace(/[\\/:*?"<>|\u0000-\u001f]/g, '')
         .replace(/\s+/g, ' ')
         .replace(/[. ]+$/g, '')
         .trim()
         .slice(0, 160) || 'xhamster-video'
   );
}

/**
 * @param {unknown} title
 * @param {unknown} quality
 * @param {string} [ext]
 * @returns {string}
 */
export function fileNameFor(title, quality, ext = 'mp4') {
   const label = String(quality ?? '').trim();
   const suffix = label && label !== 'auto' ? ` ${label}` : '';
   return `${safeTitle(title)}${suffix}.${ext}`;
}

function absoluteUrl(value, base = SITE_URL) {
   if (typeof value !== 'string' || !value) return null;
   const text = value.trim();
   if (text.startsWith('//')) return `https:${text}`;
   if (/^https?:\/\//i.test(text)) return text;
   if (text.startsWith('/')) return `${base}${text}`;
   return null;
}

function mediaExtension(url, fallback = 'mp4') {
   const clean = String(url ?? '').split(/[?#]/)[0];
   const match = clean.match(/\.([a-z0-9]{2,5})$/i);
   return match ? match[1].toLowerCase() : fallback;
}

// ---------------------------------------------------------------------------
// Orientasi dan URL
// ---------------------------------------------------------------------------

/**
 * @param {unknown} value
 * @returns {'straight'|'gay'|'shemale'}
 */
export function normalizeOrientation(value = 'straight') {
   const text = String(value ?? 'straight').trim().toLowerCase();
   const orientation = ORIENTATION_ALIASES[text];
   if (!orientation) {
      throw new XhamsterError(`Orientasi tidak didukung: ${value}`, {
         code: 'XHAMSTER_BAD_INPUT',
         details: { supported: Object.keys(ORIENTATIONS) },
      });
   }
   return orientation;
}

/**
 * @param {unknown} orientation
 * @returns {string} origin + prefix, mis. https://xhamster.com/gay
 */
export function orientationBase(orientation = 'straight') {
   return `${SITE_URL}${ORIENTATIONS[normalizeOrientation(orientation)].prefix}`;
}

/**
 * @returns {Array<{ key: string, label: string, base_url: string, cookie: string }>}
 */
/**
 * Tebak orientasi dari path URL (mis. /gay/videos/...).
 * @param {unknown} url
 * @returns {'straight'|'gay'|'shemale'}
 */
export function inferOrientationFromUrl(url) {
   let pathname = String(url ?? '');
   try {
      pathname = new URL(pathname).pathname;
   } catch {
      // biarkan sebagai path mentah
   }
   if (/^\/gay(?:\/|$)/i.test(pathname)) return 'gay';
   if (/^\/shemale(?:\/|$)/i.test(pathname)) return 'shemale';
   return 'straight';
}

export function listOrientations() {
   return Object.entries(ORIENTATIONS).map(([key, value]) => ({
      key,
      label: value.label,
      base_url: `${SITE_URL}${value.prefix}`,
      cookie: `x_content_preference_index=${value.cookie}`,
   }));
}

function cleanTrailingPunctuation(value) {
   return value.replace(/[)\]}>.,;:!?'"`]+$/, '');
}

/**
 * Terima URL video, embed, atau xembed. Juga menerima teks yang memuat URL.
 * @param {unknown} value
 * @returns {{ url: string, hash: string|null, numeric_id: string|null, is_video: boolean }}
 */
export function parseXhamsterUrl(value) {
   const text = String(value ?? '').trim();
   if (!text) throw new XhamsterError('URL tidak boleh kosong', { code: 'XHAMSTER_BAD_INPUT' });

   const embedded = text.match(/https?:\/\/[^\s<>"']+/i);
   let candidate = embedded ? cleanTrailingPunctuation(embedded[0]) : cleanTrailingPunctuation(text);
   if (!/^[a-z][a-z\d+.-]*:\/\//i.test(candidate)) {
      if (/^(?:[a-z0-9-]+\.)+[a-z]{2,}(?:\/|$)/i.test(candidate)) candidate = `https://${candidate}`;
   }

   let url;
   try {
      url = new URL(candidate);
   } catch {
      throw new XhamsterError('URL xHamster tidak valid', { code: 'XHAMSTER_BAD_INPUT' });
   }

   const host = url.hostname.toLowerCase().replace(/\.$/, '');
   const validHost =
      host === 'xhamster.com' ||
      host.endsWith('.xhamster.com') ||
      /^xhamster\d+\.(?:com|desi|one)$/.test(host) ||
      host === 'xhday.com' ||
      host === 'xhvid.com' ||
      host === 'xhms.pro';
   if (!['http:', 'https:'].includes(url.protocol) || !validHost) {
      throw new XhamsterError('URL harus mengarah ke xhamster.com', { code: 'XHAMSTER_BAD_INPUT' });
   }

   const pathname = url.pathname.replace(/\/+$/, '');
   let hash = null;
   let numericId = null;
   let isVideo = false;

   let match = pathname.match(/^\/videos\/(?:[^/]+-)?([A-Za-z0-9]{5,})$/);
   if (match) {
      const slug = pathname.slice('/videos/'.length);
      // Slug lama memakai id numerik; slug baru memakai hash pendek.
      if (/^\d+$/.test(match[1])) numericId = match[1];
      else hash = match[1];
      if (/-\d+$/.test(slug)) numericId = slug.split('-').pop();
      isVideo = true;
   }

   if (!isVideo) {
      match = pathname.match(/^\/embed\/([A-Za-z0-9]+)$/);
      if (match) {
         if (/^\d+$/.test(match[1])) numericId = match[1];
         else hash = match[1];
         isVideo = true;
      }
   }

   if (!isVideo && /\/xembed\.php$/i.test(pathname)) {
      const id = url.searchParams.get('video');
      if (id && /^[A-Za-z0-9]+$/.test(id)) {
         if (/^\d+$/.test(id)) numericId = id;
         else hash = id;
         isVideo = true;
      }
   }

   const normalized = new URL(url.href);
   normalized.hash = '';
   return {
      url: normalized.href,
      hash,
      numeric_id: numericId,
      is_video: isVideo,
   };
}

/**
 * URL kanonik halaman listing (beranda, kategori, tag, channel, creator, user).
 * @param {string} [path]
 * @param {{ orientation?: string, page?: number|null }} [options]
 */
export function buildListingUrl(path = '/', options = {}) {
   const orientation = normalizeOrientation(options.orientation ?? 'straight');
   const base = orientationBase(orientation);
   const page = Number(options.page);

   let suffix = String(path || '/');
   if (!suffix.startsWith('/')) suffix = `/${suffix}`;
   if (/^\/[a-z]{2}(?:-[a-z]{2})?\//i.test(suffix) && !/^\/(?:gay|shemale)\//i.test(suffix)) {
      // Path berbahasa (mis. /de/...) tetap dibiarkan apa adanya.
      const url = new URL(`${SITE_URL}${suffix}`);
      if (Number.isInteger(page) && page > 1) url.searchParams.set('page', String(page));
      return url.href;
   }
   if (ORIENTATIONS[orientation].prefix && !/^\/(?:gay|shemale)(?:\/|$)/i.test(suffix)) {
      if (suffix === '/') suffix = '';
      suffix = `${ORIENTATIONS[orientation].prefix}${suffix}`;
   } else if (suffix === '/') {
      suffix = ORIENTATIONS[orientation].prefix || '/';
   }

   const url = new URL(`${SITE_URL}${suffix}`);
   if (Number.isInteger(page) && page > 1) url.searchParams.set('page', String(page));
   return url.href;
}

/**
 * @param {unknown} query
 * @param {{ orientation?: string, page?: number, sort?: string|null }} [options]
 */
export function buildSearchUrl(query, options = {}) {
   const text = String(query ?? '').trim();
   if (!text) throw new XhamsterError('Kata kunci pencarian tidak boleh kosong', { code: 'XHAMSTER_BAD_INPUT' });
   const base = orientationBase(options.orientation ?? 'straight');
   const url = new URL(`${base}/search/${encodeURIComponent(text)}`);
   const page = Number(options.page);
   if (Number.isInteger(page) && page > 1) url.searchParams.set('page', String(page));
   if (options.sort) url.searchParams.set('sort', String(options.sort));
   return url.href;
}

/**
 * @param {string} hashOrId
 * @param {{ orientation?: string }} [options]
 */
export function buildVideoUrl(hashOrId, options = {}) {
   const value = String(hashOrId ?? '').trim();
   if (!value) throw new XhamsterError('ID video tidak boleh kosong', { code: 'XHAMSTER_BAD_INPUT' });
   return `${orientationBase(options.orientation ?? 'straight')}/videos/${value}`;
}

// ---------------------------------------------------------------------------
// Cookie jar
// ---------------------------------------------------------------------------

function splitSetCookie(header) {
   if (!header) return [];
   // Pisahkan beberapa cookie dalam satu header tanpa memecah atribut Expires.
   return String(header)
      .split(/,(?=\s*[^;=,\s]+=[^;]*)/)
      .map((item) => item.trim())
      .filter(Boolean);
}

function readSetCookies(response) {
   if (typeof response.headers?.getSetCookie === 'function') return response.headers.getSetCookie();
   return splitSetCookie(response.headers?.get?.('set-cookie'));
}

export class CookieJar {
   /** @param {string|Record<string,string>|Array<{name:string,value:string}>} [input] */
   constructor(input) {
      /** @type {Map<string,string>} */
      this.cookies = new Map();
      if (!input) return;
      if (typeof input === 'string') {
         for (const part of input.split(';')) {
            const index = part.indexOf('=');
            if (index <= 0) continue;
            this.cookies.set(part.slice(0, index).trim(), part.slice(index + 1).trim());
         }
         return;
      }
      if (Array.isArray(input)) {
         for (const cookie of input) {
            if (cookie && cookie.name) this.cookies.set(cookie.name, String(cookie.value ?? ''));
         }
         return;
      }
      for (const [name, value] of Object.entries(input)) {
         if (value !== undefined && value !== null) this.cookies.set(name, String(value));
      }
   }

   set(name, value) {
      if (value === '' || value === null || value === undefined) this.cookies.delete(name);
      else this.cookies.set(name, String(value));
      return this;
   }

   get(name) {
      return this.cookies.get(name) ?? null;
   }

   update(response) {
      for (const cookie of readSetCookies(response)) {
         const pair = cookie.split(';', 1)[0];
         const index = pair.indexOf('=');
         if (index <= 0) continue;
         const name = pair.slice(0, index).trim();
         const value = pair.slice(index + 1).trim();
         if (value) this.cookies.set(name, value);
      }
      return this;
   }

   toHeader() {
      return [...this.cookies].map(([name, value]) => `${name}=${value}`).join('; ');
   }

   toObject() {
      return Object.fromEntries(this.cookies);
   }
}

function createJar(options) {
   const jar = new CookieJar(options.cookies);
   jar.set('x_csrf_token', jar.get('x_csrf_token') || '1');
   jar.set('cookie_accept_v2', jar.get('cookie_accept_v2') || ACCEPT_COOKIES);
   jar.set('x_content_preference_index', normalizeOrientation(options.orientation ?? 'straight'));
   return jar;
}

// ---------------------------------------------------------------------------
// Pembuka ciphertext hex sumber streaming
// ---------------------------------------------------------------------------

const BYTE_ALGORITHMS = Object.freeze({
   1(s) {
      return i32(Math.imul(s, 1664525) + 1013904223);
   },
   2(s) {
      s = i32(s ^ (s << 13));
      s = i32(s ^ ((s >>> 0) >>> 17));
      return i32(s ^ (s << 5));
   },
   3(s) {
      s = i32(s + 0x9e3779b9);
      s = i32(s ^ ((s >>> 0) >>> 16));
      s = i32(Math.imul(s, 0x85ebca77));
      s = i32(s ^ ((s >>> 0) >>> 13));
      s = i32(Math.imul(s, 0xc2b2ae3d));
      return i32(s ^ ((s >>> 0) >>> 16));
   },
   4(s) {
      s = i32(s + 0x6d2b79f5);
      s = i32((s << 7) | ((s >>> 0) >>> 25));
      s = i32(s + 0x9e3779b9);
      s = i32(s ^ ((s >>> 0) >>> 11));
      return i32(Math.imul(s, 0x27d4eb2d));
   },
   5(s) {
      s = i32(s ^ (s << 7));
      s = i32(s ^ ((s >>> 0) >>> 9));
      s = i32(s ^ (s << 8));
      return i32(s + 0xa5a5a5a5);
   },
   6(s) {
      s = i32(Math.imul(s, 0x2c9277b5) + 0xac564b05);
      const mixed = i32(s ^ ((s >>> 0) >>> 18));
      const shift = ((s >>> 0) >>> 27) & 31;
      return i32((mixed >>> 0) >>> shift);
   },
   7(s) {
      s = i32(s + 0x9e3779b9);
      let e = i32(s ^ (s << 5));
      e = i32(Math.imul(e, 0x7feb352d));
      e = i32(e ^ ((e >>> 0) >>> 15));
      return i32(Math.imul(e, 0x846ca68b));
   },
});

/**
 * Buka string hex xHamster: byte 0 = id algoritma, byte 1..4 = seed (int32 LE),
 * byte 5.. = payload XOR dengan byte stream algoritma tersebut.
 *
 * @param {string} hex
 * @param {string} [label]
 * @returns {string}
 */
export function decipherHexString(hex, label = 'stream') {
   if (typeof hex !== 'string' || !/^[0-9a-f]+$/i.test(hex) || hex.length % 2 !== 0 || hex.length < 12) {
      throw new XhamsterError(`Ciphertext ${label} tidak valid`, { code: 'XHAMSTER_BAD_CIPHER' });
   }
   const bytes = Buffer.from(hex, 'hex');
   const algorithm = BYTE_ALGORITHMS[bytes[0]];
   if (!algorithm) {
      throw new XhamsterError(`Algoritma ciphertext ${bytes[0]} tidak dikenal (${label})`, {
         code: 'XHAMSTER_BAD_CIPHER',
      });
   }

   let state = bytes.readInt32LE(1);
   const output = Buffer.allocUnsafe(bytes.length - 5);
   for (let index = 5; index < bytes.length; index += 1) {
      state = algorithm(state);
      output[index - 5] = bytes[index] ^ (state & 0xff);
   }
   return output.toString('latin1');
}

function isHexPayload(value) {
   return typeof value === 'string' && /^[0-9a-f]{12,}$/i.test(value) && value.length % 2 === 0;
}

/**
 * Terima ciphertext utuh atau URL yang path-nya diawali ciphertext.
 * @param {unknown} value
 * @param {string} [label]
 * @returns {string|null}
 */
export function decipherFormatUrl(value, label = 'stream') {
   if (typeof value !== 'string' || !value.trim()) return null;
   const text = value.trim();
   if (isHexPayload(text)) {
      try {
         return decipherHexString(text, label);
      } catch {
         return null;
      }
   }
   if (!/^https?:\/\//i.test(text)) return null;

   let url;
   try {
      url = new URL(text);
   } catch {
      return null;
   }
   const match = url.pathname.match(/^\/([0-9a-fA-F]{12,})([/,].*)$/);
   if (!match) return text;
   try {
      const decoded = decipherHexString(match[1], label);
      return `${url.origin}/${decoded}${match[2]}${url.search}`;
   } catch {
      return null;
   }
}

// ---------------------------------------------------------------------------
// HTTP
// ---------------------------------------------------------------------------

function createRequestSignal(parentSignal, timeoutMs, label) {
   const controller = new AbortController();
   let timedOut = false;
   let timer = null;

   const abortFromParent = () => controller.abort(parentSignal?.reason);
   if (parentSignal?.aborted) abortFromParent();
   else parentSignal?.addEventListener?.('abort', abortFromParent, { once: true });

   if (Number.isFinite(timeoutMs) && timeoutMs > 0) {
      timer = setTimeout(() => {
         timedOut = true;
         controller.abort(new XhamsterError(`Timeout ${timeoutMs}ms: ${label}`, { code: 'XHAMSTER_TIMEOUT' }));
      }, timeoutMs);
   }

   return {
      signal: controller.signal,
      timedOut: () => timedOut,
      cleanup() {
         if (timer) clearTimeout(timer);
         parentSignal?.removeEventListener?.('abort', abortFromParent);
      },
   };
}

async function request(url, options = {}) {
   const {
      fetchImpl = globalThis.fetch,
      timeoutMs = DEFAULT_TIMEOUT_MS,
      retries = 2,
      signal,
      jar,
      method = 'GET',
      accept = 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
      referer,
      json = false,
      headers = {},
   } = options;

   if (typeof fetchImpl !== 'function') throw new TypeError('fetch tidak tersedia di runtime ini');
   let lastError;

   for (let attempt = 0; attempt <= retries; attempt += 1) {
      const lease = createRequestSignal(signal, timeoutMs, url);
      try {
         const requestHeaders = {
            'User-Agent': USER_AGENT,
            Accept: accept,
            'Accept-Language': 'en-US,en;q=0.9',
            Referer: referer || `${SITE_URL}/`,
            ...(jar && jar.toHeader() ? { Cookie: jar.toHeader() } : {}),
            ...headers,
         };
         if (json || /\/api\/front\//.test(url)) requestHeaders['x-csrf-token'] = jar?.get('x_csrf_token') || '1';

         const response = await fetchImpl(url, {
            method,
            headers: requestHeaders,
            redirect: 'follow',
            signal: lease.signal,
         });
         jar?.update(response);

         if (!response.ok) {
            const error = new XhamsterError(`xHamster mengembalikan HTTP ${response.status}`, {
               code: response.status === 403 || response.status === 401 ? 'XHAMSTER_BLOCKED' : 'XHAMSTER_HTTP_ERROR',
               status: response.status,
            });
            error.retryable = RETRYABLE_STATUSES.has(response.status);
            throw error;
         }

         return { response, url: response.url || url };
      } catch (error) {
         lastError =
            error instanceof XhamsterError
               ? error
               : new XhamsterError(`Gagal menghubungi xHamster: ${error?.message ?? error}`, {
                    code: lease.timedOut() ? 'XHAMSTER_TIMEOUT' : 'XHAMSTER_NETWORK_ERROR',
                    cause: error,
                 });
         if (attempt === retries || !lastError.retryable) break;
         await new Promise((resolve) => setTimeout(resolve, 600 * (attempt + 1)));
      } finally {
         lease.cleanup();
      }
   }

   throw lastError;
}

// ---------------------------------------------------------------------------
// Parser window.initials
// ---------------------------------------------------------------------------

/**
 * Ambil objek JSON setelah `window.initials=` dengan menghitung kurung kurawal
 * agar aman terhadap string yang memuat karakter kurung.
 *
 * @param {string} html
 * @returns {Record<string, any>|null}
 */
export function parseInitials(html) {
   const text = String(html ?? '');
   const marker = text.search(/window\.initials\s*=\s*\{/);
   if (marker < 0) return null;
   const start = text.indexOf('{', marker);

   let depth = 0;
   let inString = false;
   let escaped = false;
   for (let index = start; index < text.length; index += 1) {
      const char = text[index];
      if (inString) {
         if (escaped) escaped = false;
         else if (char === '\\') escaped = true;
         else if (char === '"') inString = false;
         continue;
      }
      if (char === '"') inString = true;
      else if (char === '{') depth += 1;
      else if (char === '}') {
         depth -= 1;
         if (depth === 0) {
            try {
               return JSON.parse(text.slice(start, index + 1));
            } catch {
               return null;
            }
         }
      }
   }
   return null;
}

/**
 * @param {string} html
 * @returns {Record<string, any>|null}
 */
export function parseJsonLd(html) {
   const text = String(html ?? '');
   for (const match of text.matchAll(/<script[^>]+type=["']application\/ld\+json["'][^>]*>([\s\S]*?)<\/script>/gi)) {
      try {
         const data = JSON.parse(match[1].trim());
         const list = Array.isArray(data) ? data : [data];
         const video = list.find((item) => /video/i.test(String(item?.['@type'] ?? '')));
         if (video) return video;
      } catch {
         // lewati blok yang bukan JSON valid
      }
   }
   return null;
}

// ---------------------------------------------------------------------------
// Parser listing
// ---------------------------------------------------------------------------

function extractAttribute(html, name) {
   const match = html.match(new RegExp(`${name}="([^"]*)"`, 'i'));
   return match ? decodeEntities(match[1]).trim() : null;
}

/**
 * Conservative preview classification, matching XhamsterParser. Only call for
 * explicit preview fields. The suffix is a fallback while live media inspection
 * is blocked by the regional age wall; it is not proof of media availability.
 * Never pass full playback sources here.
 */
function previewVideoUrl(value) {
   if (typeof value !== 'string') return null;
   const raw = decodeEntities(value).trim();
   if (!raw || /[\s\\]/.test(raw)) return null;
   try {
      const url = new URL(raw, SITE_URL);
      if (!['https:', 'http:'].includes(url.protocol) || url.username || url.password) return null;
      if (!/\.(webm|mp4)$/i.test(url.pathname)) return null;
      return url.href;
   } catch {
      return null;
   }
}

/**
 * Ubah satu blok kartu menjadi objek video ringkas.
 * @param {string} block
 */
function parseCard(block) {
   const id = extractAttribute(block, 'data-video-id');
   if (!id) return null;
   const type = extractAttribute(block, 'data-video-type') || 'video';

   const anchor = block.match(/<a\b[^>]*class="[^"]*video-thumb__image-container[^"]*"[^>]*>/i);
   const href = (anchor && extractAttribute(anchor[0], 'href')) || extractAttribute(block, 'href');
   const preview = anchor ? extractAttribute(anchor[0], 'data-previewvideo') : null;

   const imageTag = block.match(/<img\b[^>]*class="[^"]*thumb-image-container__image[^"]*"[^>]*>/i);
   let thumbnail = imageTag ? extractAttribute(imageTag[0], 'src') : null;
   if (!thumbnail) {
      const bg = block.match(/data-background-image="([^"]+)"/i);
      thumbnail = bg ? decodeEntities(bg[1]) : null;
   }
   const alt = imageTag ? extractAttribute(imageTag[0], 'alt') : null;

   const titleTag = block.match(/<a\b[^>]*class="[^"]*video-thumb-info__name[^"]*"[^>]*>([\s\S]*?)<\/a>/i);
   const titleAttr = titleTag ? extractAttribute(titleTag[0], 'title') : null;
   const title = titleAttr || alt || (titleTag ? stripTags(titleTag[1]) : null) || null;

   const durationTag = block.match(/class="[^"]*thumb-image-container__duration[^"]*"[^>]*>([\s\S]*?)<\/div>\s*<\/div>/i);
   let durationText = durationTag ? stripTags(durationTag[1]).match(/\d+(?::\d+)+/)?.[0] ?? null : null;
   if (!durationText) {
      const fallback = block.match(/class="[^"]*\bduration-[^"]*"[^>]*>([\s\S]*?)<\/div>/i);
      durationText = fallback ? stripTags(fallback[1]).match(/\d+(?::\d+)+/)?.[0] ?? null : null;
   }

   const viewsTag = block.match(/class="[^"]*video-thumb-views[^"]*"[^>]*>([\s\S]*?)<\/div>/i);
   const viewsText = viewsTag ? stripTags(viewsTag[1]) : null;

   const uploaderTag = block.match(/class="[^"]*video-uploader__name[^"]*"[^>]*>([\s\S]*?)<\/a>/i);
   const uploader = uploaderTag ? stripTags(uploaderTag[1]) : null;

   const qualityTag = block.match(/class="[^"]*quality-[^"]*"[^>]*>([\s\S]*?)<\/div>/i);
   const quality = qualityTag ? stripTags(qualityTag[1]).toUpperCase() : null;

   return {
      type,
      id,
      url: absoluteUrl(href),
      title,
      duration: durationText,
      duration_seconds: parseDuration(durationText),
      thumbnail: absoluteUrl(thumbnail),
      preview: previewVideoUrl(preview),
      views: parseCount(viewsText),
      views_text: viewsText,
      uploader,
      quality,
      is_hd: Boolean(quality && /HD|4K|FHD|UHD/.test(quality)),
   };
}

/**
 * Ambil semua kartu video dari HTML listing, dikelompokkan per blok.
 *
 * @param {string} html
 * @returns {{ items: Array<Record<string, any>>, sections: Array<{ name: string|null, title: string|null, items: Array<Record<string, any>> }>, pagination: { next: string|null, previous: string|null, pages: Array<{ page: number, url: string|null }>, current_page: number|null } }}
 */
export function parseListing(html) {
   const text = String(html ?? '');
   const blockMarkers = [...text.matchAll(/data-role="thumb-list-block"/g)];
   const sections = [];

   const parseBlock = (chunk, name) => {
      const titleTag = chunk.match(/<h2[^>]*>([\s\S]{0,200}?)<\/h2>/i);
      const items = [];
      const seen = new Set();
      const cards = [...chunk.matchAll(/data-video-id="(\d+)"/g)];
      for (let index = 0; index < cards.length; index += 1) {
         const start = cards[index].index;
         const end = index + 1 < cards.length ? cards[index + 1].index : chunk.length;
         const card = parseCard(chunk.slice(start, end));
         if (!card || !card.id || seen.has(card.id)) continue;
         seen.add(card.id);
         items.push(card);
      }
      return { name, title: titleTag ? stripTags(titleTag[1]) || null : null, items };
   };

   if (blockMarkers.length === 0) {
      sections.push(parseBlock(text, null));
   } else {
      for (let index = 0; index < blockMarkers.length; index += 1) {
         const start = blockMarkers[index].index;
         const end = index + 1 < blockMarkers.length ? blockMarkers[index + 1].index : text.length;
         const chunk = text.slice(start, end);
         const name = extractAttribute(chunk.slice(0, 300), 'data-block');
         const section = parseBlock(chunk, name);
         if (section.items.length > 0 || section.title) sections.push(section);
      }
   }

   const unique = [];
   const seenIds = new Set();
   for (const section of sections) {
      for (const item of section.items) {
         if (seenIds.has(item.id)) continue;
         seenIds.add(item.id);
         unique.push(item);
      }
   }

   const nextMatch = text.match(/<a\b[^>]*data-page="next"[^>]*>/i);
   const prevMatch = text.match(/<a\b[^>]*data-page="prev"[^>]*>/i);
   const pages = [];
   let currentPage = null;
   for (const match of text.matchAll(/<a\b[^>]*class="[^"]*xh-paginator-button[^"]*"[^>]*>/gi)) {
      const page = extractAttribute(match[0], 'data-page');
      if (!page || page === 'next' || page === 'prev') continue;
      if (/\bactive\b/.test(match[0])) currentPage = Number(page);
      pages.push({ page: Number(page), url: absoluteUrl(extractAttribute(match[0], 'href')) });
   }

   return {
      items: unique,
      sections,
      pagination: {
         next: nextMatch ? absoluteUrl(extractAttribute(nextMatch[0], 'href')) : null,
         previous: prevMatch ? absoluteUrl(extractAttribute(prevMatch[0], 'href')) : null,
         pages,
         current_page: currentPage,
      },
   };
}

// ---------------------------------------------------------------------------
// Parser detail video
// ---------------------------------------------------------------------------

function mapThumbItem(item) {
   if (!item || typeof item !== 'object') return null;
   const id = item.id ?? item.videoId ?? null;
   if (!id) return null;
   return {
      type: item.videoType || 'video',
      id: String(id),
      url: absoluteUrl(item.pageURL),
      title: item.title || item.titleLocalized || null,
      duration: formatDuration(Number(item.duration)),
      duration_seconds: Number.isFinite(Number(item.duration)) ? Number(item.duration) : null,
      thumbnail: absoluteUrl(item.imageURL || item.thumbURL),
      // previewThumbURL is often a WebP sprite; trailerURL is the video
      // candidate in the captured thumbnail props. Keep thumbnail separate.
      preview: previewVideoUrl(item.trailerURL) ?? previewVideoUrl(item.previewThumbURL),
      views: Number.isFinite(Number(item.views)) ? Number(item.views) : null,
      views_text: null,
      uploader: null,
      quality: item.isUHD ? '4K' : item.isHD || item.isFHD ? 'HD' : null,
      is_uhd: Boolean(item.isUHD),
      is_vr: Boolean(item.isVR),
      created: Number.isFinite(Number(item.created)) ? Number(item.created) : null,
   };
}

function classifyTag(tag) {
   if (tag.isPornstar) return 'pornstar';
   if (tag.isCategory) return 'category';
   if (tag.isTag) return 'tag';
   if (tag.isChannel) return 'channel';
   if (tag.isCreator) return 'creator';
   if (tag.isUser) return 'user';
   if (tag.isCeleb) return 'celebrity';
   return 'tag';
}

function collectTags(tags = []) {
   const groups = { categories: [], tags: [], pornstars: [], channels: [], creators: [], users: [], celebrities: [] };
   for (const tag of Array.isArray(tags) ? tags : []) {
      if (!tag || !tag.name) continue;
      const entry = {
         id: tag.id ?? null,
         name: tag.name,
         slug: tag.slug ?? null,
         url: absoluteUrl(tag.url),
         verified: Boolean(tag.isVerified),
      };
      const kind = classifyTag(tag);
      if (kind === 'pornstar') groups.pornstars.push(entry);
      else if (kind === 'category') groups.categories.push(entry);
      else if (kind === 'celebrity') groups.celebrities.push(entry);
      else if (kind === 'channel') groups.channels.push(entry);
      else if (kind === 'creator') groups.creators.push(entry);
      else if (kind === 'user') groups.users.push(entry);
      else groups.tags.push(entry);
   }
   return groups;
}

/**
 * Ubah objek `window.initials` menjadi detail video lengkap.
 *
 * @param {Record<string, any>} initials
 * @param {{ url?: string, orientation?: string }} [options]
 * @returns {Record<string, any>}
 */
export function parseVideoInitials(initials, options = {}) {
   const model = initials?.videoModel;
   if (!model || typeof model !== 'object') {
      throw new XhamsterError('Halaman video tidak memuat data video', { code: 'XHAMSTER_NO_VIDEO_DATA' });
   }

   const entity = initials.videoEntity && typeof initials.videoEntity === 'object' ? initials.videoEntity : {};
   const tags = collectTags(initials.videoTagsComponent?.tags);
   const author = model.author && typeof model.author === 'object' ? model.author : {};
   const channel = model.channelModel && typeof model.channelModel === 'object' ? model.channelModel : null;
   const landing = model.landing && typeof model.landing === 'object' ? model.landing : null;

   const relatedProps =
      initials.relatedVideosComponent?.videoTabInitialData?.videoListProps?.videoThumbProps ?? [];
   const recommended = (Array.isArray(relatedProps) ? relatedProps : []).map(mapThumbItem).filter(Boolean);

   const tabs = Array.isArray(initials.relatedVideosComponent?.relatedTabs)
      ? initials.relatedVideosComponent.relatedTabs
           .map((tab) => tab?.title || tab?.name || tab?.label || tab?.id)
           .filter(Boolean)
      : [];

   const durationSeconds = Number.isFinite(Number(model.duration)) ? Number(model.duration) : null;
   const hash = model.idHashSlug || null;
   const numericId = model.id ?? entity.id ?? null;

   return {
      video_id: hash || (numericId !== null ? String(numericId) : null),
      numeric_id: numericId !== null ? String(numericId) : null,
      hash,
      id_hash: hash,
      url: absoluteUrl(model.pageURL) || options.url || null,
      embed_url: hash ? `${SITE_URL}/embed/${hash}` : null,
      title: model.title || model.titleLocalized || entity.title || null,
      title_localized: model.titleLocalized || null,
      description: model.description ?? entity.description ?? null,
      orientation: entity.orientation || initials.xhlMlSource?.payload?.orientation || options.orientation || null,
      duration: formatDuration(durationSeconds),
      duration_seconds: durationSeconds,
      thumbnail: absoluteUrl(model.thumbURL || entity.thumbBig),
      preview_thumbnail: absoluteUrl(model.previewThumbURL),
      animation_preview: absoluteUrl(model.trailerURL),
      views: Number.isFinite(Number(model.views)) ? Number(model.views) : null,
      comments: Number.isFinite(Number(model.comments)) ? Number(model.comments) : null,
      rating: Number.isFinite(Number(model.rating?.value)) ? Number(model.rating.value) : null,
      created: Number.isFinite(Number(model.created)) ? Number(model.created) : null,
      uploaded_at: Number.isFinite(Number(model.created)) ? new Date(Number(model.created) * 1000).toISOString() : null,
      uploaded_ago: entity.dateAgo || null,
      is_hd: Boolean(model.isHD || model.isFHD || model.isUHD),
      is_vr: Boolean(model.isVR || entity.isVr),
      resolution: Array.isArray(model.resolution) ? model.resolution : null,
      max_resolution: entity.maxResolution ?? null,
      downloadable: entity.isDownloadable !== false,
      download_url: absoluteUrl(model.downloadFile),
      author: {
         id: author.id ?? null,
         name: author.name || landing?.name || null,
         url: absoluteUrl(author.pageURL || landing?.link),
         verified: Boolean(author.verified),
         avatar: absoluteUrl(landing?.logo),
      },
      channel: channel
         ? {
              id: channel.id ?? null,
              name: channel.title || channel.name || null,
              url: absoluteUrl(channel.pageURL || channel.link),
           }
         : null,
      categories: tags.categories,
      pornstars: tags.pornstars,
      tags: tags.tags,
      channels: tags.channels,
      creators: tags.creators,
      users: tags.users,
      celebrities: tags.celebrities,
      recommended,
      recommended_tabs: tabs,
      related_total: recommended.length,
   };
}

// ---------------------------------------------------------------------------
// Sumber streaming
// ---------------------------------------------------------------------------

function pushStream(list, seen, entry) {
   if (!entry?.url || seen.has(entry.url)) return;
   seen.add(entry.url);
   list.push(entry);
}

function normalizeQuality(value) {
   if (value === null || value === undefined) return null;
   const text = String(value).trim();
   if (!text) return null;
   if (/^\d{3,4}$/.test(text)) return `${text}p`;
   return text;
}

/**
 * Kumpulkan sumber streaming dari `xplayerSettings`, `videoModel.sources`,
 * dan `videoModel.downloadFile`.
 *
 * @param {Record<string, any>} initials
 * @returns {{ streams: Array<Record<string, any>>, hls: string|null, hls_fallback: string|null }}
 */
export function collectStreams(initials) {
   const streams = [];
   const seen = new Set();
   let hls = null;
   let hlsFallback = null;

   const xplayerSources = initials?.xplayerSettings?.sources ?? {};
   const hlsSource = xplayerSources.hls && typeof xplayerSources.hls === 'object' ? xplayerSources.hls : null;
   if (hlsSource) {
      hls = decipherFormatUrl(hlsSource.url, 'hls');
      hlsFallback = decipherFormatUrl(hlsSource.fallback, 'hls-fallback');
      if (hls) {
         pushStream(streams, seen, {
            type: 'hls',
            url: hls,
            quality: 'auto',
            label: 'HLS (auto)',
            height: null,
            source: 'xplayer',
         });
      }
      if (hlsFallback) {
         pushStream(streams, seen, {
            type: 'hls',
            url: hlsFallback,
            quality: 'auto',
            label: 'HLS fallback',
            height: null,
            source: 'xplayer',
         });
      }
   }

   const standard = xplayerSources.standard && typeof xplayerSources.standard === 'object' ? xplayerSources.standard : {};
   for (const [identifier, formats] of Object.entries(standard)) {
      for (const format of Array.isArray(formats) ? formats : []) {
         if (!format || typeof format !== 'object') continue;
         for (const key of ['url', 'fallback']) {
            const decoded = decipherFormatUrl(format[key], `${identifier}-${key}`);
            if (!decoded) continue;
            const quality = normalizeQuality(format.quality ?? format.label ?? format.resolution);
            const isHls = /m3u8/i.test(decoded);
            pushStream(streams, seen, {
               type: isHls ? 'hls' : 'http',
               url: decoded,
               quality: quality || 'auto',
               label: format.label ? String(format.label) : `${identifier}${quality ? ` ${quality}` : ''}`,
               height: Number(format.height) || (quality ? Number(String(quality).replace(/\D/g, '')) || null : null),
               filesize: Number(format.filesize ?? format.size) || null,
               source: `standard:${identifier}`,
            });
         }
      }
   }

   const modelSources = initials?.videoModel?.sources;
   if (modelSources && typeof modelSources === 'object') {
      for (const [identifier, formats] of Object.entries(modelSources)) {
         if (!formats || typeof formats !== 'object') continue;
         for (const [quality, rawUrl] of Object.entries(formats)) {
            if (identifier === 'download') continue;
            const decoded = decipherFormatUrl(rawUrl, `${identifier}-${quality}`);
            if (!decoded) continue;
            pushStream(streams, seen, {
               type: /m3u8/i.test(decoded) ? 'hls' : 'http',
               url: decoded,
               quality: normalizeQuality(quality),
               label: `${identifier} ${quality}`,
               height: Number(String(quality).replace(/\D/g, '')) || null,
               source: 'videoModel',
            });
         }
      }
   }

   const trailer = absoluteUrl(initials?.videoModel?.trailerURL);
   if (trailer) pushStream(streams, seen, { type: 'http', url: trailer, quality: 'trailer', label: 'Trailer', height: null, source: 'trailer' });

   const downloadFile = absoluteUrl(initials?.videoModel?.downloadFile);
   const downloadTemplates = buildDownloadTemplates(initials?.videoModel?.downloadFile);
   for (const entry of downloadTemplates) {
      pushStream(streams, seen, entry);
   }
   if (downloadFile) {
      pushStream(streams, seen, {
         type: 'http',
         url: downloadFile,
         quality: 'download',
         label: 'Download',
         height: null,
         source: 'download',
      });
   }

   return { streams, hls, hls_fallback: hlsFallback };
}

/**
 * Bangun daftar URL unduhan `/movies/<hash>/download/<quality>`.
 * @param {unknown} downloadFile
 * @returns {Array<Record<string, any>>}
 */
export function buildDownloadTemplates(downloadFile) {
   const base = absoluteUrl(downloadFile);
   if (!base) return [];
   const match = base.match(/^(https?:\/\/[^/]+\/movies\/[^/]+\/download\/)([^/?#]+)$/);
   if (!match) return [];
   return DOWNLOAD_QUALITIES.map((quality) => ({
      type: 'http',
      url: `${match[1]}${quality}`,
      quality,
      label: `Download ${quality}`,
      height: Number(quality.replace(/\D/g, '')) || null,
      source: 'download-template',
   }));
}

function streamHeight(stream) {
   if (Number.isFinite(Number(stream.height)) && Number(stream.height) > 0) return Number(stream.height);
   const match = String(stream.quality ?? '').match(/(\d{3,4})/);
   return match ? Number(match[1]) : 0;
}

/**
 * Pilih stream sesuai kualitas. `auto`/`best` memilih MP4 tertinggi, lalu HLS.
 * @param {Array<Record<string, any>>} streams
 * @param {string|number} [quality]
 * @returns {Record<string, any>}
 */
export function chooseStream(streams, quality = 'auto') {
   const usable = (Array.isArray(streams) ? streams : []).filter(
      (stream) => stream?.url && stream.source !== 'download-template',
   );
   if (usable.length === 0) {
      throw new XhamsterError('Tidak ada sumber streaming pada halaman ini', {
         code: 'XHAMSTER_NO_STREAM',
      });
   }

   const wanted = String(quality ?? 'auto').trim().toLowerCase().replace(/p$/, '');
   const http = usable.filter((stream) => stream.type === 'http' && stream.quality !== 'trailer');
   const byHeight = (list) => [...list].sort((a, b) => streamHeight(b) - streamHeight(a));

   if (/^(auto|best|max|highest)$/.test(wanted)) {
      const bestHttp = byHeight(http.filter((stream) => stream.source !== 'download' && stream.source !== 'download-template'))[0];
      if (bestHttp) return bestHttp;
      const bestAny = byHeight(http)[0];
      if (bestAny) return bestAny;
      return usable.find((stream) => stream.type === 'hls') ?? usable[0];
   }

   if (/^\d{2,4}$/.test(wanted)) {
      const height = Number(wanted);
      const exact = usable.filter((stream) => streamHeight(stream) === height);
      if (exact.length > 0) return exact[0];
      const available = usable.map((stream) => stream.quality).filter(Boolean);
      throw new XhamsterError(`Kualitas ${height}p tidak tersedia`, {
         code: 'XHAMSTER_FORMAT_UNAVAILABLE',
         details: { quality: height, available },
      });
   }

   const named = usable.find((stream) => String(stream.quality).toLowerCase() === wanted);
   if (named) return named;
   throw new XhamsterError(`Kualitas tidak dikenal: ${quality}`, {
      code: 'XHAMSTER_FORMAT_UNAVAILABLE',
      details: { available: usable.map((stream) => stream.quality).filter(Boolean) },
   });
}

/**
 * Baca master playlist HLS dan kembalikan daftar varian.
 *
 * @param {string} text
 * @param {string} [baseUrl]
 * @returns {Array<{ bandwidth: number|null, resolution: string|null, height: number|null, codecs: string|null, url: string }>}
 */
export function parseM3u8Master(text, baseUrl = SITE_URL) {
   const lines = String(text ?? '')
      .split(/\r?\n/)
      .map((line) => line.trim())
      .filter(Boolean);
   const variants = [];

   for (let index = 0; index < lines.length; index += 1) {
      if (!lines[index].startsWith('#EXT-X-STREAM-INF')) continue;
      const attrs = {};
      const body = lines[index].slice(lines[index].indexOf(':') + 1);
      for (const part of body.match(/([A-Z0-9-]+)=("[^"]*"|[^,]*)/g) ?? []) {
         const eq = part.indexOf('=');
         attrs[part.slice(0, eq)] = part.slice(eq + 1).replace(/^"|"$/g, '');
      }
      let uri = null;
      for (let next = index + 1; next < lines.length; next += 1) {
         if (lines[next].startsWith('#')) continue;
         uri = lines[next];
         break;
      }
      if (!uri) continue;
      const resolution = attrs.RESOLUTION || null;
      let resolved = uri;
      try {
         resolved = new URL(uri, baseUrl).href;
      } catch {
         resolved = uri;
      }
      variants.push({
         bandwidth: Number(attrs['AVERAGE-BANDWIDTH'] || attrs.BANDWIDTH) || null,
         resolution,
         height: resolution ? Number(resolution.split('x')[1]) || null : null,
         codecs: attrs.CODECS || null,
         url: resolved,
      });
   }

   return variants.sort((a, b) => (b.height ?? 0) - (a.height ?? 0));
}

// ---------------------------------------------------------------------------
// Media: probe dan unduh
// ---------------------------------------------------------------------------

function fileNameFromDisposition(value) {
   if (!value) return null;
   const utf8 = value.match(/filename\*=UTF-8''([^;]+)/i);
   if (utf8) {
      try {
         return decodeURIComponent(utf8[1].trim());
      } catch {
         return utf8[1].trim();
      }
   }
   const plain = value.match(/filename="?([^";]+)"?/i);
   return plain?.[1]?.trim() || null;
}

async function resolveMediaUrl(url, { fetchImpl, jar, timeoutMs, signal, referer }) {
   const lease = createRequestSignal(signal, timeoutMs, 'resolve media');
   try {
      const response = await fetchImpl(url, {
         method: 'GET',
         headers: {
            'User-Agent': USER_AGENT,
            Accept: '*/*',
            Referer: referer || `${SITE_URL}/`,
            ...(jar && jar.toHeader() ? { Cookie: jar.toHeader() } : {}),
            Range: 'bytes=0-0',
         },
         redirect: 'follow',
         signal: lease.signal,
      });
      jar?.update(response);
      const contentType = (response.headers.get('content-type') || '').toLowerCase();
      const range = response.headers.get('content-range');
      const total = range ? Number(range.split('/')[1]) : Number(response.headers.get('content-length'));
      const result = {
         status: response.status,
         ok: response.ok,
         url: response.url || url,
         content_type: contentType || null,
         content_length: Number.isFinite(total) && total > 0 ? total : null,
         server_file_name: fileNameFromDisposition(response.headers.get('content-disposition')),
         is_media: /^(video|audio|application\/(octet-stream|vnd\.apple\.mpegurl|x-mpegurl))/.test(contentType),
      };
      await response.body?.cancel?.();
      return result;
   } finally {
      lease.cleanup();
   }
}

async function saveMedia(url, outputPath, options) {
   const lease = createRequestSignal(options.signal, options.timeoutMs, 'download media');
   const absolute = path.resolve(outputPath);
   let file;
   let created = false;

   try {
      const response = await options.fetchImpl(url, {
         headers: {
            'User-Agent': USER_AGENT,
            Accept: 'video/mp4,video/webm,application/octet-stream;q=0.9,*/*;q=0.5',
            Referer: options.referer || `${SITE_URL}/`,
            ...(options.jar && options.jar.toHeader() ? { Cookie: options.jar.toHeader() } : {}),
         },
         redirect: 'follow',
         signal: lease.signal,
      });
      options.jar?.update(response);

      const contentType = (response.headers.get('content-type') || '').toLowerCase();
      if (!response.ok || !response.body || contentType.includes('text/html') || contentType.includes('application/json')) {
         await response.body?.cancel?.();
         throw new XhamsterError(`URL media mengembalikan HTTP ${response.status} (${contentType || 'tanpa content-type'})`, {
            code: 'XHAMSTER_BAD_MEDIA',
            status: response.status,
         });
      }

      const maxBytes = options.maxBytes ?? DEFAULT_MAX_DOWNLOAD_BYTES;
      if (!Number.isFinite(maxBytes) || maxBytes <= 0) throw new TypeError('maxDownloadBytes harus angka positif');

      await mkdir(path.dirname(absolute), { recursive: true });
      try {
         file = await open(absolute, 'wx');
         created = true;
      } catch (error) {
         if (error.code === 'EEXIST') {
            throw new XhamsterError(`Berkas ${outputPath} sudah ada`, { code: 'XHAMSTER_FILE_EXISTS', cause: error });
         }
         throw error;
      }

      let bytes = 0;
      await pipeline(
         Readable.fromWeb(response.body),
         new Transform({
            transform(chunk, _encoding, callback) {
               bytes += chunk.length;
               if (bytes > maxBytes) {
                  callback(new XhamsterError(`Unduhan melebihi batas ${maxBytes} byte`, { code: 'XHAMSTER_TOO_LARGE' }));
                  return;
               }
               callback(null, chunk);
            },
         }),
         file.createWriteStream(),
         { signal: lease.signal },
      );

      return {
         path: outputPath,
         bytes,
         content_type: contentType,
         server_file_name: fileNameFromDisposition(response.headers.get('content-disposition')),
      };
   } catch (error) {
      await file?.close().catch(() => {});
      if (created) await rm(absolute, { force: true }).catch(() => {});
      if (error instanceof XhamsterError) throw error;
      throw new XhamsterError(`Gagal mengunduh media: ${error?.message ?? error}`, {
         code: lease.timedOut() ? 'XHAMSTER_TIMEOUT' : 'XHAMSTER_DOWNLOAD_ERROR',
         cause: error,
      });
   } finally {
      lease.cleanup();
   }
}

async function saveText(text, outputPath) {
   const absolute = path.resolve(outputPath);
   await mkdir(path.dirname(absolute), { recursive: true });
   const file = await open(absolute, 'wx');
   try {
      await file.writeFile(text, 'utf8');
   } finally {
      await file.close();
   }
   return { path: outputPath, bytes: Buffer.byteLength(text), content_type: 'application/vnd.apple.mpegurl' };
}

// ---------------------------------------------------------------------------
// Chromium opsional (Playwright)
// ---------------------------------------------------------------------------

async function loadPlaywright() {
   for (const name of ['playwright-core', 'playwright']) {
      try {
         const mod = await import(name);
         if (mod?.chromium) return mod.chromium;
      } catch {
         // lanjut ke paket berikutnya
      }
   }
   return null;
}

async function renderWithBrowser(url, options) {
   const chromium = await loadPlaywright();
   if (!chromium) {
      throw new XhamsterError('Playwright/Chromium tidak terpasang; pakai mode fetch atau set browser:false', {
         code: 'XHAMSTER_BROWSER_MISSING',
      });
   }

   const browser = await chromium.launch({
      executablePath: options.executablePath || process.env.CHROME_PATH || undefined,
      args: ['--no-sandbox', '--disable-dev-shm-usage'],
      headless: options.headless !== false,
   });
   try {
      const context = await browser.newContext({
         userAgent: USER_AGENT,
         viewport: { width: 1366, height: 900 },
         locale: 'en-US',
      });
      const cookies = new CookieJar(options.cookies).toObject();
      if (options.orientation) cookies.x_content_preference_index = normalizeOrientation(options.orientation);
      cookies.x_csrf_token = cookies.x_csrf_token || '1';
      await context.addCookies(
         Object.entries(cookies).map(([name, value]) => ({ name, value: String(value), domain: '.xhamster.com', path: '/' })),
      );

      const page = await context.newPage();
      const media = new Set();
      page.on('request', (request) => {
         const target = request.url();
         if (/\.m3u8(\?|$)|\.mp4(\?|$)|xhls/i.test(target)) media.add(target);
      });

      await page.goto(url, { waitUntil: 'domcontentloaded', timeout: options.timeoutMs ?? DEFAULT_TIMEOUT_MS });
      await page
         .waitForFunction(() => Boolean(window.initials?.videoModel) || document.querySelector('[data-video-id]'), {
            timeout: Math.min(options.timeoutMs ?? DEFAULT_TIMEOUT_MS, 15_000),
         })
         .catch(() => {});
      if (options.scroll) {
         await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight)).catch(() => {});
      }
      const html = await page.content();
      const finalUrl = page.url();
      return { html, url: finalUrl, media: [...media] };
   } finally {
      await browser.close().catch(() => {});
   }
}

// ---------------------------------------------------------------------------
// Pengambilan halaman
// ---------------------------------------------------------------------------

async function fetchDocument(url, options) {
   const jar = options.jar;
   const mode = options.browser ?? 'auto';

   if (mode === true) {
      const rendered = await renderWithBrowser(url, options);
      return { ...rendered, jar };
   }

   const { response } = await request(url, {
      fetchImpl: options.fetchImpl,
      timeoutMs: options.timeoutMs,
      retries: options.retries,
      signal: options.signal,
      jar,
      referer: options.referer,
   });
   const html = await response.text();
   if (html && html.length > 64_000) return { html, url: response.url || url, media: [], jar };

   if (mode === 'auto') {
      try {
         const rendered = await renderWithBrowser(url, options);
         return { ...rendered, jar };
      } catch {
         // Chromium tidak tersedia; tetap pakai HTML fetch.
      }
   }
   return { html, url: response.url || url, media: [], jar };
}

function detectWall(html) {
   const text = String(html ?? '');
   if (/window\.initials\s*=\s*\{/.test(text) || /data-video-id="/.test(text)) return null;
   if (/age verification|verification process|sign up|log in|login|AgeVerification/i.test(text)) {
      return 'xHamster menampilkan verifikasi usia / login untuk wilayah ini. Set cookies sesi lewat opsi `cookies`, atau jalankan dari wilayah lain.';
   }
   return 'Halaman xHamster tidak memuat data konten (kemungkinan verifikasi usia, login, atau pemblokiran wilayah).';
}

function envelope(message, result) {
   return { status: 200, success: true, message, source: 'xhamster', result };
}

// ---------------------------------------------------------------------------
// Aksi tingkat tinggi
// ---------------------------------------------------------------------------

/**
 * Konten beranda / halaman listing apa pun.
 *
 * @param {{ path?: string, orientation?: string, page?: number, url?: string }} [options]
 */
export async function xhamsterHome(options = {}) {
   const orientation = normalizeOrientation(options.orientation ?? 'straight');
   const url = options.url || buildListingUrl(options.path ?? '/', { orientation, page: options.page });
   const jar = createJar({ ...options, orientation });
   const doc = await fetchDocument(url, { ...options, orientation, jar });

   const wall = detectWall(doc.html);
   if (wall) throw new XhamsterError(wall, { code: 'XHAMSTER_AGE_VERIFICATION' });

   const listing = parseListing(doc.html);
   const initials = parseInitials(doc.html);
   const titleTag = doc.html.match(/<title[^>]*>([\s\S]*?)<\/title>/i);

   if (listing.items.length === 0) {
      throw new XhamsterError(
         'Tidak ada kartu video pada halaman ini (kemungkinan verifikasi usia, login, atau pemblokiran wilayah). Kirim cookies sesi lewat opsi `cookies`.',
         {
            code: 'XHAMSTER_EMPTY_LISTING',
            details: { url, orientation },
         },
      );
   }

   const rootSection = listing.sections.find((section) => section.items.length > 0);
   return envelope('Konten xHamster berhasil diambil', {
      kind: 'listing',
      url: doc.url || url,
      orientation,
      page: Number(options.page) || 1,
      title: titleTag ? stripTags(titleTag[1]) : null,
      block: rootSection?.name ?? null,
      total: listing.items.length,
      items: listing.items,
      sections: listing.sections.map((section) => ({
         name: section.name,
         title: section.title,
         total: section.items.length,
         items: section.items,
      })),
      pagination: listing.pagination,
      language: initials?.language || initials?.preferredLang || null,
   });
}

/**
 * Pencarian video.
 *
 * @param {string} query
 * @param {{ orientation?: string, page?: number, sort?: string, suggest?: boolean }} [options]
 */
export async function xhamsterSearch(query, options = {}) {
   const orientation = normalizeOrientation(options.orientation ?? 'straight');
   const url = buildSearchUrl(query, { orientation, page: options.page, sort: options.sort });
   const jar = createJar({ ...options, orientation });
   const doc = await fetchDocument(url, { ...options, orientation, jar });

   const wall = detectWall(doc.html);
   if (wall) throw new XhamsterError(wall, { code: 'XHAMSTER_AGE_VERIFICATION' });

   const listing = parseListing(doc.html);
   let hints = [];
   if (options.suggest !== false) {
      hints = await xhamsterSuggest(query, { ...options, orientation, jar }).catch(() => []);
   }

   return envelope('Pencarian xHamster berhasil', {
      kind: 'search',
      query: String(query),
      url: doc.url || url,
      orientation,
      page: Number(options.page) || 1,
      total: listing.items.length,
      items: listing.items,
      sections: listing.sections.map((section) => ({ name: section.name, title: section.title, total: section.items.length, items: section.items })),
      pagination: listing.pagination,
      suggestions: hints,
   });
}

/**
 * Saran pencarian dari endpoint `/api/front/search/suggest`.
 *
 * @param {string} query
 * @param {{ orientation?: string, scope?: string }} [options]
 * @returns {Promise<Array<Record<string, any>>>}
 */
export async function xhamsterSuggest(query, options = {}) {
   const text = String(query ?? '').trim();
   if (!text) return [];
   const orientation = normalizeOrientation(options.orientation ?? 'straight');
   const jar = options.jar || createJar({ ...options, orientation });
   const url = new URL(`${SITE_URL}/api/front/search/suggest`);
   url.searchParams.set('searchValue', text);
   url.searchParams.set('searchScope', options.scope || 'videos');
   url.searchParams.set('orientation', orientation);

   const { response } = await request(url.href, {
      fetchImpl: options.fetchImpl,
      timeoutMs: options.timeoutMs,
      retries: options.retries ?? 1,
      signal: options.signal,
      jar,
      json: true,
      accept: 'application/json',
      referer: orientationBase(orientation),
   });

   let data;
   try {
      data = await response.json();
   } catch {
      return [];
   }
   if (!Array.isArray(data)) return [];
   return data.map((item) => ({
      text: item.plainText || stripTags(item.text),
      html: item.text ?? null,
      type: item.type2 || item.type || null,
      url: absoluteUrl(item.link),
      count: Number.isFinite(Number(item.count)) ? Number(item.count) : null,
      avatar: absoluteUrl(item.avatar),
   }));
}

/**
 * Rekomendasi video untuk satu video (endpoint player + komponen halaman).
 *
 * @param {string|Record<string, any>} input URL video atau hasil xhamsterVideo
 * @param {{ limit?: number, orientation?: string, fetch?: boolean }} [options]
 */
export async function xhamsterRelated(input, options = {}) {
   const orientation = normalizeOrientation(options.orientation ?? 'straight');
   let videoId = null;
   let hash = null;
   let title = null;
   let items = [];
   let tabs = [];
   let videoOrientation = null;

   if (input && typeof input === 'object') {
      videoId = input.numeric_id ?? null;
      hash = input.video_id ?? input.hash ?? null;
      title = input.title ?? null;
      items = Array.isArray(input.recommended) ? input.recommended : [];
      tabs = Array.isArray(input.recommended_tabs) ? input.recommended_tabs : [];
      videoOrientation = input.orientation ?? null;
   } else {
      const details = await xhamsterVideo(input, { ...options, orientation, includeRelated: true, includeStreams: false });
      videoId = details.result.numeric_id;
      hash = details.result.video_id;
      title = details.result.title;
      items = details.result.recommended;
      tabs = details.result.recommended_tabs;
      videoOrientation = details.result.orientation;
   }

   const jar = createJar({ ...options, orientation });
   if (options.fetch !== false && (hash || videoId)) {
      for (const id of [videoId, hash].filter(Boolean)) {
         try {
            const url = `${SITE_URL}/api/front/player/video-list/${encodeURIComponent(id)}?preferredLang=en`;
            const { response } = await request(url, {
               fetchImpl: options.fetchImpl,
               timeoutMs: options.timeoutMs,
               retries: 0,
               signal: options.signal,
               jar,
               json: true,
               accept: 'application/json',
               referer: orientationBase(orientation),
            });
            const data = await response.json();
            if (Array.isArray(data) && data.length > 0) {
               items = data.map(mapThumbItem).filter(Boolean);
               break;
            }
         } catch {
            // endpoint opsional; pakai rekomendasi dari halaman bila gagal
         }
      }
   }

   const limit = Number(options.limit);
   if (Number.isInteger(limit) && limit > 0) items = items.slice(0, limit);
   return envelope('Rekomendasi video xHamster berhasil', {
      kind: 'related',
      video_id: hash || videoId,
      numeric_id: videoId,
      title,
      orientation: videoOrientation || orientation,
      total: items.length,
      items,
      tabs,
   });
}

/**
 * Detail video + rekomendasi + sumber streaming.
 *
 * @param {string} input URL video, embed, atau xembed
 * @param {object} [options]
 * @param {boolean} [options.includeRelated]
 * @param {boolean} [options.includeStreams]
 * @param {boolean} [options.hls]
 * @param {string|number} [options.quality]
 * @param {string} [options.outputPath]
 */
export async function xhamsterVideo(input, options = {}) {
   const parsed = parseXhamsterUrl(input);
   if (!parsed.is_video) {
      throw new XhamsterError('URL bukan halaman video xHamster', {
         code: 'XHAMSTER_BAD_INPUT',
         details: { url: parsed.url },
      });
   }

   const orientation = normalizeOrientation(options.orientation ?? 'straight');
   const jar = createJar({ ...options, orientation });
   const doc = await fetchDocument(parsed.url, { ...options, orientation, jar });
   const initials = parseInitials(doc.html);

   if (!initials?.videoModel) {
      const wall = detectWall(doc.html);
      const message =
         wall ||
         'Halaman xHamster tidak memuat data video (kemungkinan verifikasi usia, login, atau pemblokiran wilayah). Kirim cookies sesi lewat opsi `cookies`.';
      throw new XhamsterError(message, {
         code: wall ? 'XHAMSTER_AGE_VERIFICATION' : 'XHAMSTER_NO_VIDEO_DATA',
         details: { url: doc.url || parsed.url },
      });
   }

   const detail = parseVideoInitials(initials, { url: doc.url || parsed.url, orientation });
   if (!detail.video_id) detail.video_id = parsed.hash || parsed.numeric_id;
   if (!detail.numeric_id) detail.numeric_id = parsed.numeric_id;
   if (!detail.url) detail.url = parsed.url;

   const { streams, hls, hls_fallback } = collectStreams(initials);
   if (Array.isArray(doc.media) && doc.media.length > 0) {
      for (const url of doc.media) {
         if (!streams.some((stream) => stream.url === url)) {
            streams.push({
               type: /\.m3u8/i.test(url) ? 'hls' : 'http',
               url,
               quality: 'auto',
               label: 'Network capture',
               height: null,
               source: 'browser-network',
            });
         }
      }
   }

   const result = {
      ...detail,
      streams,
      hls_master: hls,
      hls_fallback,
      hls_variants: [],
      selected_stream: null,
      download_urls: buildDownloadTemplates(initials?.videoModel?.downloadFile).map((entry) => ({
         quality: entry.quality,
         url: entry.url,
      })),
   };

   if (options.includeStreams !== false && hls) {
      try {
         const { response } = await request(hls, {
            fetchImpl: options.fetchImpl,
            timeoutMs: options.timeoutMs,
            retries: 0,
            signal: options.signal,
            jar,
            accept: 'application/vnd.apple.mpegurl,*/*',
            referer: doc.url || parsed.url,
         });
         result.hls_variants = parseM3u8Master(await response.text(), hls);
      } catch (error) {
         result.hls_error = error?.message ?? String(error);
      }
   }

   if (options.includeRelated !== false) {
      if (result.recommended.length === 0) {
         const related = await xhamsterRelated(result, { ...options, orientation, jar }).catch(() => null);
         if (related?.result?.items?.length) {
            result.recommended = related.result.items;
            result.related_total = related.result.total;
         }
      }
      result.related_total = result.recommended.length;
   } else {
      result.recommended = [];
      result.related_total = 0;
   }

   if (options.quality) {
      result.selected_stream = chooseStream(streams, options.quality);
   }

   const targetPath = options.outputPath ?? options.downloadPath ?? null;
   if (targetPath) {
      const selected = result.selected_stream ?? chooseStream(streams, options.quality ?? 'auto');
      result.selected_stream = selected;
      if (selected.type === 'hls') {
         result.file = await saveText(selected.url, targetPath);
         result.file.note = 'Playlist HLS disimpan; gabungkan segmen dengan ffmpeg bila perlu video utuh.';
      } else {
         result.file = await saveMedia(selected.url, targetPath, {
            fetchImpl: options.fetchImpl,
            timeoutMs: options.downloadTimeoutMs ?? DEFAULT_DOWNLOAD_TIMEOUT_MS,
            maxBytes: options.maxDownloadBytes,
            jar,
            signal: options.signal,
            referer: doc.url || parsed.url,
         });
      }
      result.download_url = selected.url;
      result.quality = selected.quality;
      result.file_name = fileNameFor(result.title, selected.quality, mediaExtension(selected.url));
   }

   return envelope('Detail video xHamster berhasil', result);
}

/**
 * Resolve satu tautan streaming (HLS/MP4) lalu opsional unduh.
 *
 * @param {string} input URL video / embed / tautan media
 * @param {{ quality?: string|number, outputPath?: string }} [options]
 */
export async function xhamsterStream(input, options = {}) {
   const text = String(input ?? '');
   const looksLikeMedia = /^https?:\/\//i.test(text) && /\.(?:m3u8|mp4|webm)(?:\?|#|$)/i.test(text);
   if (looksLikeMedia) {
      const resolved = await resolveMediaUrl(text, {
         fetchImpl: options.fetchImpl ?? globalThis.fetch,
         jar: createJar(options),
         timeoutMs: options.timeoutMs ?? DEFAULT_TIMEOUT_MS,
         signal: options.signal,
         referer: SITE_URL,
      });
      return envelope('Tautan media xHamster diperiksa', {
         kind: 'stream',
         url: resolved.url,
         content_type: resolved.content_type,
         content_length: resolved.content_length,
         is_media: resolved.is_media,
         status: resolved.status,
      });
   }

   const details = await xhamsterVideo(input, { ...options, includeRelated: false });
   const streams = details.result.streams;
   const selected = chooseStream(streams, options.quality ?? 'auto');
   const resolved = await resolveMediaUrl(selected.url, {
      fetchImpl: options.fetchImpl ?? globalThis.fetch,
      jar: createJar(options),
      timeoutMs: options.timeoutMs ?? DEFAULT_TIMEOUT_MS,
      signal: options.signal,
      referer: details.result.url,
   });

   const result = {
      kind: 'stream',
      video_id: details.result.video_id,
      title: details.result.title,
      duration: details.result.duration,
      quality: selected.quality,
      label: selected.label,
      stream_type: selected.type,
      download_url: selected.url,
      resolved_url: resolved.url,
      content_type: resolved.content_type,
      content_length: resolved.content_length,
      is_media: resolved.is_media,
      streams,
      hls_variants: details.result.hls_variants,
   };

   if (options.outputPath) {
      if (selected.type === 'hls') result.file = await saveText(selected.url, options.outputPath);
      else
         result.file = await saveMedia(selected.url, options.outputPath, {
            fetchImpl: options.fetchImpl ?? globalThis.fetch,
            timeoutMs: options.downloadTimeoutMs ?? DEFAULT_DOWNLOAD_TIMEOUT_MS,
            maxBytes: options.maxDownloadBytes,
            jar: createJar(options),
            signal: options.signal,
            referer: details.result.url,
         });
   }

   return envelope('Stream xHamster berhasil diresolve', result);
}

/**
 * Dispatcher utama. Input bisa URL video, URL listing, atau kata kunci.
 *
 * @param {string} input
 * @param {object} [options]
 * @param {'home'|'search'|'video'|'related'|'stream'|'list'|'suggest'} [options.action]
 */
export async function xhamsterToolkit(input, options = {}) {
   const action = options.action ? String(options.action).toLowerCase() : null;

   if (action === 'home' || action === 'list') return xhamsterHome({ ...options, url: input || undefined });
   if (action === 'search') return xhamsterSearch(input, options);
   if (action === 'related') return xhamsterRelated(input, options);
   if (action === 'stream') return xhamsterStream(input, options);
   if (action === 'suggest') return envelope('Saran pencarian xHamster', await xhamsterSuggest(input, options));

   const text = String(input ?? '').trim();
   if (!text) throw new XhamsterError('Sertakan URL xHamster atau kata kunci', { code: 'XHAMSTER_BAD_INPUT' });

   if (/^https?:\/\//i.test(text) || /^(?:[a-z0-9-]+\.)+[a-z]{2,}\//i.test(text)) {
      const parsed = parseXhamsterUrl(text);
      const orientation = options.orientation ?? inferOrientationFromUrl(parsed.url);
      if (parsed.is_video) return xhamsterVideo(parsed.url, { ...options, orientation });
      return xhamsterHome({ ...options, orientation, url: parsed.url });
   }

   return xhamsterSearch(text, options);
}

export { xhamsterToolkit as xhamster };
export { xhamsterToolkit as xhamsterDownloader };
export { xhamsterVideo as xhamsterDetail };

export default xhamsterToolkit;
