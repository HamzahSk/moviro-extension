/**
 * XVideos toolkit — standalone, ESM, satu file, tanpa dependency.
 *
 * Scraper ini memakai halaman publik xvideos.com yang sudah dirender server,
 * jadi bisa jalan hanya dengan `fetch` bawaan Node 22. Chromium (Playwright)
 * hanya dipakai bila diminta lewat `{ chromium: true }`, misalnya ketika IP
 * kena tantangan anti-bot.
 *
 * Alur jaringan hasil inspeksi DevTools/Chromium:
 *
 *   GET  /                          daftar "new" (beranda)
 *   GET  /new/1                     halaman 2 beranda
 *   GET  /gay, /gay/1               mode gay
 *   GET  /trans, /trans/1           mode trans
 *   GET  /tags/<tag>[/n]            tag / mode lesbian
 *   GET  /best/<YYYY-MM>[/n]        terpopuler bulanan
 *   GET  /?k=<q>[&p=<n>][&sort=]    pencarian
 *   GET  /home/<n>                  "Show more" beranda (fragment HTML)
 *   GET  /video.<eid>/<slug>        detail video
 *   GET  <hls>.m3u8                 master playlist HLS (240p–1080p)
 *   GET  <mp4-cdn>/video_240p.mp4   MP4 progresif (Range/206)
 *   POST /video-download/<eid>/     metadata tombol Download
 *   POST /threads/video-comments/get-posts/top/<id>/0/0   komentar (JSON)
 *   POST /switch-sexual-orientation/<mode>/<from>         ganti orientasi
 *
 * Pemakaian:
 *
 *   import xvideos, { createXvideosSession } from './xvideos-toolkit.js';
 *
 *   // beranda (default straight), 2 halaman
 *   const home = await xvideos(null, { action: 'home', mode: 'gay', pages: 2 });
 *
 *   // pencarian
 *   const hasil = await xvideos('query', { action: 'search', sort: 'views', limit: 20 });
 *
 *   // detail + rekomendasi + komentar + cek stream
 *   const video = await xvideos('https://www.xvideos.com/video.abc123ef/slug', {
 *      action: 'video', comments: true, relatedLimit: 12,
 *   });
 *   console.log(video.result.streams.hls.variants);
 *
 *   // unduh MP4 progresif
 *   await xvideos(url, { action: 'download', quality: 'high', outputPath: 'out/video.mp4' });
 *
 * Mode: straight | gay | lesbian | trans (alias: hetero, lez, shemale).
 * Cookie: `{ cookies: 'session_token=...; xv=...' }` dipakai untuk sesi login
 * (premium) atau saat ingin mempertahankan orientasi dari browser.
 *
 * CLI:
 *   node xvideos-toolkit.js home --mode gay --pages 2 --limit 10
 *   node xvideos-toolkit.js search "query" --sort views --mode straight
 *   node xvideos-toolkit.js video <url> --comments --related
 *   node xvideos-toolkit.js stream <url>
 *   node xvideos-toolkit.js download <url> --quality high --out out/video.mp4
 *   node xvideos-toolkit.js modes
 */

import { mkdir, open, rm } from 'node:fs/promises';
import path from 'node:path';
import { Readable, Transform } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { fileURLToPath } from 'node:url';

const SITE_URL = 'https://www.xvideos.com';
const USER_AGENT =
   'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) ' +
   'Chrome/131.0.0.0 Safari/537.36';
const DEFAULT_TIMEOUT_MS = 30_000;
const DEFAULT_DOWNLOAD_TIMEOUT_MS = 180_000;
const DEFAULT_MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024 * 1024;
const DEFAULT_LANGUAGE = 'en-US,en;q=0.9';
const RETRYABLE_STATUSES = new Set([408, 425, 429, 500, 502, 503, 504, 520, 522]);

/** Orientasi yang didukung situs beserta pola URL listing-nya. */
const MODES = Object.freeze({
   straight: {
      id: 'straight',
      label: 'Straight',
      home: '/',
      page: (page) => (page <= 1 ? '/' : `/new/${page - 1}`),
      aliases: ['straight', 'hetero', 'str', 'default', 'normal'],
   },
   gay: {
      id: 'gay',
      label: 'Gay',
      home: '/gay',
      page: (page) => (page <= 1 ? '/gay' : `/gay/${page - 1}`),
      aliases: ['gay', 'homosexual'],
   },
   lesbian: {
      id: 'lesbian',
      label: 'Lesbian',
      home: '/tags/lesbian',
      page: (page) => (page <= 1 ? '/tags/lesbian' : `/tags/lesbian/${page - 1}`),
      aliases: ['lesbian', 'lez', 'lesbi'],
   },
   trans: {
      id: 'trans',
      label: 'Trans',
      home: '/trans',
      page: (page) => (page <= 1 ? '/trans' : `/trans/${page - 1}`),
      aliases: ['trans', 'shemale', 'tranny', 'transgender'],
   },
});

const SEARCH_SORTS = Object.freeze(['relevance', 'uploaddate', 'rating', 'length', 'views', 'random']);
const SEARCH_DATES = Object.freeze(['all', 'today', 'week', 'month', 'year']);

export class XvideosError extends Error {
   /**
    * @param {string} message
    * @param {{ code?: string, status?: number|null, details?: unknown, cause?: unknown }} [options]
    */
   constructor(message, options = {}) {
      super(message, options.cause ? { cause: options.cause } : undefined);
      this.name = 'XvideosError';
      this.code = options.code ?? 'XVIDEOS_FAILED';
      this.status = options.status ?? null;
      this.details = options.details ?? null;
   }

   toJSON() {
      return { name: this.name, code: this.code, status: this.status, message: this.message };
   }
}

/* -------------------------------------------------------------------------- */
/* Utilitas teks & HTML                                                       */
/* -------------------------------------------------------------------------- */

const ENTITIES = {
   amp: '&',
   lt: '<',
   gt: '>',
   quot: '"',
   apos: "'",
   nbsp: ' ',
   excl: '!',
   quest: '?',
   colon: ':',
   semi: ';',
   comma: ',',
   period: '.',
   laquo: '«',
   raquo: '»',
   hellip: '…',
   rsquo: '’',
   lsquo: '‘',
   ldquo: '“',
   rdquo: '”',
   ndash: '–',
   mdash: '—',
   copy: '©',
   reg: '®',
   trade: '™',
   euro: '€',
   pound: '£',
   middot: '·',
   bull: '•',
   deg: '°',
};

/** @param {unknown} value */
export function decodeEntities(value) {
   return String(value ?? '').replace(/&(#x?[0-9a-f]+|[a-z][a-z0-9]*);/gi, (match, code) => {
      if (code[0] === '#') {
         const hex = code[1] === 'x' || code[1] === 'X';
         const point = hex ? Number.parseInt(code.slice(2), 16) : Number.parseInt(code.slice(1), 10);
         return Number.isFinite(point) && point > 0 ? String.fromCodePoint(point) : match;
      }
      const entity = ENTITIES[code.toLowerCase()];
      return entity ?? match;
   });
}

/** @param {unknown} value */
function stripTags(value) {
   return decodeEntities(String(value ?? '').replace(/<[^>]*>/g, ' '))
      .replace(/\s+/g, ' ')
      .trim();
}

/** Ambil atribut pertama dari potongan tag HTML. */
function attrFrom(tag, name) {
   if (!tag) return null;
   const pattern = new RegExp(`\\b${name}\\s*=\\s*(?:"([^"]*)"|'([^']*)')`, 'i');
   const match = String(tag).match(pattern);
   if (!match) return null;
   return decodeEntities(match[1] ?? match[2] ?? '');
}

/** Ubah "2.2M", "554.8k", "12,687" menjadi angka. */
export function parseCount(value) {
   const text = String(value ?? '')
      .replace(/\s+/g, '')
      .replace(/,/g, '');
   const match = text.match(/^([\d.]+)\s*([KMB])?/i);
   if (!match) return null;
   const number = Number.parseFloat(match[1]);
   if (!Number.isFinite(number)) return null;
   const unit = (match[2] || '').toUpperCase();
   const factor = unit === 'K' ? 1_000 : unit === 'M' ? 1_000_000 : unit === 'B' ? 1_000_000_000 : 1;
   return Math.round(number * factor);
}

/** Ubah "10 min", "34 sec", "1 h 5 min" menjadi detik. */
export function parseDurationSeconds(value) {
   const text = String(value ?? '').toLowerCase();
   let total = 0;
   const hour = text.match(/(\d+)\s*h/);
   const minute = text.match(/(\d+)\s*m(?:in)?/);
   const second = text.match(/(\d+)\s*s(?:ec)?/);
   if (hour) total += Number(hour[1]) * 3600;
   if (minute) total += Number(minute[1]) * 60;
   if (second) total += Number(second[1]);
   return total > 0 ? total : null;
}

/** Ubah "PT00H00M34S" menjadi detik. */
function parseIsoDuration(value) {
   const match = String(value ?? '').match(/P(?:(\d+)D)?T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?/i);
   if (!match) return null;
   const [, day, hour, minute, second] = match;
   const total = Number(day || 0) * 86400 + Number(hour || 0) * 3600 + Number(minute || 0) * 60 + Number(second || 0);
   return total > 0 ? total : null;
}

/** Gabungkan URL relatif situs menjadi absolut; tolak host lain. */
function absoluteUrl(value, base = SITE_URL) {
   if (!value) return null;
   try {
      const url = new URL(decodeEntities(value), base);
      if (!/(^|\.)xvideos\.com$/i.test(url.hostname)) return null;
      return url.href;
   } catch {
      return null;
   }
}

function isXvideosHost(value) {
   try {
      const host = new URL(value).hostname.toLowerCase().replace(/\.$/, '');
      return host === 'xvideos.com' || host.endsWith('.xvideos.com');
   } catch {
      return false;
   }
}

/** Host media resmi (MP4/HLS) yang dipakai halaman video. */
function isMediaHost(value) {
   try {
      const host = new URL(value).hostname.toLowerCase().replace(/\.$/, '');
      return (
         host === 'xvideos.com' ||
         host.endsWith('.xvideos.com') ||
         host === 'xvideos-cdn.com' ||
         host.endsWith('.xvideos-cdn.com')
      );
   } catch {
      return false;
   }
}

/**
 * A catalogue preview is distinct from posters, sprites and player streams.
 * Only explicit preview fields are passed here; require a usable video-shaped
 * HTTP URL while retaining signed query parameters exactly as supplied.
 */
export function videoPreviewUrl(value, base = SITE_URL) {
   if (typeof value !== 'string' || !value.trim()) return null;
   try {
      const url = new URL(decodeEntities(value.trim()), base);
      if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password) return null;
      if (!/\.(?:mp4|webm)$/i.test(url.pathname)) return null;
      return url.href;
   } catch {
      return null;
   }
}

/** Baca array/objek JSON mulai dari posisi tertentu tanpa terpengaruh string. */
function readJsonValue(text, start) {
   let depth = 0;
   let inString = false;
   let quote = '';
   let escaped = false;
   for (let index = start; index < text.length; index += 1) {
      const char = text[index];
      if (inString) {
         if (escaped) escaped = false;
         else if (char === '\\') escaped = true;
         else if (char === quote) inString = false;
         continue;
      }
      if (char === '"' || char === "'") {
         inString = true;
         quote = char;
         continue;
      }
      if (char === '[' || char === '{') depth += 1;
      else if (char === ']' || char === '}') {
         depth -= 1;
         if (depth === 0) return text.slice(start, index + 1);
      }
   }
   return null;
}

/** @param {unknown} value */
export function normalizeMode(value) {
   const normalized = String(value ?? 'straight')
      .trim()
      .toLowerCase()
      .replace(/[\s_-]+/g, '');
   for (const mode of Object.values(MODES)) {
      if (mode.id === normalized || mode.aliases.includes(normalized)) return mode.id;
   }
   throw new XvideosError(`Mode tidak didukung: ${value}`, {
      code: 'XVIDEOS_BAD_MODE',
      details: { supported: Object.keys(MODES) },
   });
}

/** Daftar mode beserta URL beranda dan jumlah halaman. */
export function listModes() {
   return Object.values(MODES).map((mode) => ({
      id: mode.id,
      label: mode.label,
      url: absoluteUrl(mode.home),
      aliases: mode.aliases,
   }));
}

function currentMonth(date = new Date()) {
   return `${date.getUTCFullYear()}-${String(date.getUTCMonth() + 1).padStart(2, '0')}`;
}

function safeFileName(title, suffix = '') {
   const base = String(title || 'xvideos')
      .normalize('NFKC')
      .replace(/[\\/:*?"<>|\u0000-\u001f]/g, '')
      .replace(/\s+/g, ' ')
      .replace(/[. ]+$/g, '')
      .trim()
      .slice(0, 140)
      .trim();
   return `${base || 'xvideos'}${suffix}`;
}

/* -------------------------------------------------------------------------- */
/* Parser halaman                                                             */
/* -------------------------------------------------------------------------- */

/** Ambil blok video dari HTML listing, mendukung markup lama dan baru. */
export function parseThumbBlocks(html) {
   const source = String(html ?? '');
   const starts = [
      ...source.matchAll(/<div\b[^>]*\bid="video(?:[_-]thumb)?[-_][a-z0-9]{4,}"[^>]*>/gi),
   ];
   const blocks = [];
   for (let index = 0; index < starts.length; index += 1) {
      const start = starts[index].index;
      const end = index + 1 < starts.length ? starts[index + 1].index : source.length;
      blocks.push(source.slice(start, end));
   }
   return blocks;
}

function parseThumbBlock(block, baseUrl = SITE_URL) {
   const head = block.slice(0, block.indexOf('>') + 1);
   const dataMatch = block.match(/data-video='([\s\S]*?)'/);
   let data = {};
   if (dataMatch) {
      try {
         data = JSON.parse(decodeEntities(dataMatch[1]));
      } catch {
         data = {};
      }
   }

   const headerId = attrFrom(head, 'id') || '';
   const eid =
      (typeof data.id === 'string' && data.id) ||
      attrFrom(head, 'data-eid') ||
      (headerId.match(/video(?:[_-]thumb)?[-_](.+)$/i) || [])[1] ||
      null;

   const linkTag = (block.match(/<a\b[^>]*href="\/video\.[^"]*"[^>]*>/i) || [])[0] || null;
   const url = absoluteUrl(attrFrom(linkTag, 'href'));
   const numericId = attrFrom(head, 'data-id') || (block.match(/data-videoid="(\d+)"/) || [])[1] || null;

   const titleFromAnchor = block.match(/<a\b[^>]*href="\/video\.[^"]*"[^>]*\btitle="([^"]*)"/i);
   const titleFromContainer = block.match(/<(?:div|p)\b[^>]*class="title"[^>]*\btitle="([^"]*)"/i);
   const titleFromText = block.match(/<(?:div|p)\b[^>]*class="title"[^>]*>([\s\S]*?)<\/(?:div|p)>/i);
   const title = titleFromAnchor
      ? decodeEntities(titleFromAnchor[1]).trim()
      : titleFromContainer
        ? decodeEntities(titleFromContainer[1]).trim()
        : stripTags(titleFromText ? titleFromText[1] : '');

   if (!eid || !url || !title) return null;

   let viewsText = (block.match(/class="views-count"[^>]*>([^<]*)</i) || [])[1] || null;
   if (!viewsText) {
      const legacyMeta =
         (block.match(/<p class="metadata">([\s\S]*?)<\/p>/i) || [])[1] ||
         (block.match(/<div class="video-metadata">([\s\S]*?)<\/div>/i) || [])[1] ||
         '';
      const metaText = stripTags(legacyMeta);
      viewsText = (metaText.match(/([\d.,]+\s*[KMB]?)\s*Views?/i) || [])[1] || null;
   }

   let channel = null;
   const modernChannel = block.match(/<a\b[^>]*class="name"[^>]*>([\s\S]*?)<\/a>/i);
   const legacyChannel = block.match(
      /<a\b[^>]*href="(\/[^"]*)"[^>]*>\s*<span class=['"]name['"]>([^<]*)<\/span>/i,
   );
   if (modernChannel) {
      channel = {
         name: stripTags(modernChannel[1]) || null,
         username: (absoluteUrl(attrFrom(modernChannel[0], 'href')) || '').split('/').filter(Boolean).pop() || null,
         url: absoluteUrl(attrFrom(modernChannel[0], 'href')),
      };
   } else if (legacyChannel) {
      channel = {
         name: decodeEntities(legacyChannel[2]).trim() || null,
         username: legacyChannel[1].split('/').filter(Boolean).pop() || null,
         url: absoluteUrl(legacyChannel[1]),
      };
   }

   const durationText = stripTags((block.match(/<span class="duration">([^<]*)<\/span>/i) || [])[1] || '');
   const thumbnail =
      attrFrom((block.match(/<img\b[^>]*data-src="[^"]*"[^>]*>/i) || [])[0], 'data-src') ||
      (block.match(/data-src="([^"]+)"/i) || [])[1] ||
      null;
   const thumbnailAvif =
      (block.match(/data-srcset="([^"]+\.avif[^"]*)"/i) || [])[1] ||
      (block.match(/data-src-avif="([^"]+)"/i) || [])[1] ||
      null;
   const preview =
      videoPreviewUrl((block.match(/data-pvv="([^"]+)"/i) || [])[1] || null, baseUrl) ||
      videoPreviewUrl(typeof data.previewVideo === 'string' ? data.previewVideo : null, baseUrl);

   return {
      id: numericId ? Number(numericId) : null,
      eid,
      url,
      title,
      duration: durationText || null,
      duration_seconds: parseDurationSeconds(durationText),
      thumbnail: thumbnail ? decodeEntities(thumbnail) : null,
      thumbnail_avif: thumbnailAvif ? decodeEntities(thumbnailAvif) : null,
      preview: preview ? decodeEntities(preview) : null,
      hd: (block.match(/class="video-hd-mark"[^>]*>([^<]+)</i) || [])[1] || null,
      cc: /class="video-cc-mark"/i.test(block),
      views: parseCount(viewsText),
      views_text: viewsText ? stripTags(viewsText) : null,
      channel,
      sfw:
         /data-issfw="1"/i.test(block) ||
         data.isSfwContent === true ||
         /sfw-zone-on-home|sfw-zone-thumb/.test(block),
      is_channel: attrFrom(head, 'data-is-channel') === '1' || data.isChannel === true,
   };
}

/** Daftar video pada sebuah halaman listing. */
export function parseListing(html, options = {}) {
   const source = String(html ?? '');
   const videos = [];
   const seen = new Set();
   for (const block of parseThumbBlocks(source)) {
      const item = parseThumbBlock(block, options.url ?? SITE_URL);
      if (!item || seen.has(item.eid)) continue;
      seen.add(item.eid);
      videos.push(item);
   }

   const meta = parsePageMeta(source);
   return {
      type: 'listing',
      kind: options.kind ?? 'listing',
      mode: options.mode ?? null,
      url: options.url ?? meta.canonical ?? null,
      title: meta.title || null,
      description: meta.description || null,
      videos,
      count: videos.length,
      sfw_count: videos.filter((video) => video.sfw).length,
      page_main_cat: meta.mode,
      pagination: parsePagination(source),
   };
}

/** Judul, deskripsi, canonical, dan mode dari `<head>` + config situs. */
export function parsePageMeta(html) {
   const source = String(html ?? '');
   const titleTag = source.match(/<title[^>]*>([\s\S]*?)<\/title>/i);
   const heading =
      (source.match(/<h1\b[^>]*>([\s\S]*?)<\/h1>/i) || [])[1] ||
      (source.match(/<(?:h2|div|p)\b[^>]*class="page-title"[^>]*>([\s\S]*?)<\/(?:h2|div|p)>/i) || [])[1] ||
      '';
   const title = (stripTags(heading) || stripTags(titleTag ? titleTag[1] : '') || '')
      .replace(/\(\s*[\d,.]*\s*results?\s*\)/gi, '')
      .replace(/\s*\bReport\s*$/i, '')
      .replace(/\s{2,}/g, ' ')
      .trim();
   return {
      title: title || null,
      description: attrFrom((source.match(/<meta\b[^>]*name="description"[^>]*>/i) || [])[0], 'content'),
      canonical: absoluteUrl(attrFrom((source.match(/<link\b[^>]*rel="canonical"[^>]*>/i) || [])[0], 'href')),
      og_image: absoluteUrl(attrFrom((source.match(/<meta\b[^>]*property="og:image"[^>]*>/i) || [])[0], 'content')),
      mode: (source.match(/"page_main_cat":"([a-z]+)"/i) || [])[1] || null,
      total_results: parseTotalResults(source),
   };
}

function parseTotalResults(html) {
   const source = String(html ?? '');
   const match =
      source.match(/([\d.,]+)\s+results?\b/i) ||
      source.match(/([\d.,]+)\s+videos?\s+found/i) ||
      source.match(/class="nb-results[^"]*"[^>]*>([\s\S]*?)</i);
   if (!match) return null;
   return parseCount(stripTags(match[1]));
}

/** Pagination: halaman aktif, total halaman, URL berikutnya. */
export function parsePagination(html) {
   const source = String(html ?? '');
   const result = {
      page: null,
      total_pages: null,
      next_page_url: null,
      prev_page_url: null,
      links: [],
   };

   const containers = [
      ...source.matchAll(/<div\b[^>]*class="[^"]*\bpagination\b[^"]*"[^>]*>([\s\S]*?)<\/div>/gi),
   ].map((match) => match[1]);
   const scope = containers.length ? containers.join('\n') : source;

   for (const match of scope.matchAll(/<a\b([^>]*)>([\s\S]*?)<\/a>/gi)) {
      const attrs = match[1];
      const label = stripTags(match[2]);
      const href = attrFrom(attrs, 'href');
      const dataPage = attrFrom(attrs, 'data-page');
      const classes = attrFrom(attrs, 'class') || '';
      const numeric = /^\d+$/.test(label) ? Number(label) : null;
      if (numeric) {
         result.links.push({ page: numeric, url: href ? absoluteUrl(href) : null, current: /active|current/.test(classes) });
      }
      if (numeric && /active|current/.test(classes)) result.page = numeric;
      if (/\blast-page\b/.test(classes) && numeric) result.total_pages = numeric;
      if (/\bnext-page\b/.test(classes) && href) result.next_page_url = absoluteUrl(href);
      if (/\bprev-page\b/.test(classes) && href) result.prev_page_url = absoluteUrl(href);
      if (dataPage !== null && href) {
         result.total_pages = Math.max(result.total_pages || 0, Number(dataPage) + 1);
      }
   }

   if (!result.next_page_url) {
      const dataPages = [
         ...scope.matchAll(/<a\b([^>]*)>([\s\S]*?)<\/a>/gi),
      ]
         .map((match) => {
            const page = attrFrom(match[1], 'data-page');
            if (page === null) return null;
            return {
               dataPage: Number(page),
               current: /\b(?:current|active)\b/.test(attrFrom(match[1], 'class') || ''),
               url: absoluteUrl(attrFrom(match[1], 'href')),
            };
         })
         .filter(Boolean);
      if (dataPages.length) {
         const active = dataPages.find((entry) => entry.current) || dataPages[0];
         const next = dataPages.find((entry) => entry.dataPage === active.dataPage + 1);
         if (next?.url) result.next_page_url = next.url;
      }
   }

   if (!result.total_pages && result.links.length) {
      result.total_pages = Math.max(...result.links.map((link) => link.page));
   }
   if (result.page === null && result.links.length) result.page = 1;
   return result;
}

/** Konfigurasi player HTML5 dari halaman detail. */
export function parsePlayerConfig(html) {
   const source = String(html ?? '');
   const pick = (pattern) => {
      const match = source.match(pattern);
      return match ? decodeEntities(match[1]).replace(/\\\//g, '/') : null;
   };
   return {
      title: pick(/setVideoTitle\('((?:[^'\\]|\\.)*)'\)/),
      eid: pick(/setEncodedIdVideo\('([^']+)'\)/),
      uploader: pick(/setUploaderName\('((?:[^'\\]|\\.)*)'\)/),
      id: pick(/HTML5Player\(\s*'[^']*'\s*,\s*'(\d+)'/),
      thumbnail: pick(/setThumbUrl\('([^']+)'\)/),
      thumbnail_large: pick(/setThumbUrl169\('([^']+)'\)/),
      thumb_slide: pick(/setThumbSlide\('([^']+)'\)/),
      thumb_slide_big: pick(/setThumbSlideBig\('([^']+)'\)/),
      mp4_low: pick(/setVideoUrlLow\('([^']+)'\)/),
      mp4_high: pick(/setVideoUrlHigh\('([^']+)'\)/),
      hls: pick(/setVideoHLS\('([^']+)'\)/),
   };
}

/** Rekomendasi "video_related" pada halaman detail. */
export function parseRelated(html) {
   const source = String(html ?? '');
   const marker = source.indexOf('var video_related');
   if (marker < 0) return [];
   const bracket = source.indexOf('[', marker);
   if (bracket < 0) return [];
   const raw = readJsonValue(source, bracket);
   if (!raw) return [];

   let list;
   try {
      list = JSON.parse(raw);
   } catch {
      return [];
   }
   if (!Array.isArray(list)) return [];

   return list.map((item) => ({
      id: item.id ?? null,
      eid: item.eid ?? null,
      url: absoluteUrl(item.u),
      title: item.t || item.tf || null,
      duration: item.d || null,
      duration_seconds: parseDurationSeconds(item.d),
      thumbnail: item.i || null,
      thumbnail_avif: item.ia || null,
      preview: videoPreviewUrl(item.ipu),
      mozaique: item.mu || null,
      rating: item.r || null,
      views: parseCount(item.n),
      views_text: item.n || null,
      hd: Boolean(item.hm),
      is_channel: Boolean(item.ch),
      is_premium: Boolean(item.pm),
      channel: item.p
         ? {
              name: item.pn || null,
              username: item.pu ? item.pu.split('/').filter(Boolean).pop() : item.p,
              url: absoluteUrl(item.pu || `/${item.p}`),
           }
         : null,
   }));
}

function extractJsonLd(html) {
   const source = String(html ?? '');
   for (const match of source.matchAll(/<script\b[^>]*type="application\/ld\+json"[^>]*>([\s\S]*?)<\/script>/gi)) {
      try {
         const data = JSON.parse(decodeEntities(match[1]).replace(/&quot;/g, '"'));
         if (Array.isArray(data)) {
            const video = data.find((entry) => entry && entry['@type'] === 'VideoObject');
            if (video) return video;
         } else if (data && data['@type'] === 'VideoObject') {
            return data;
         }
      } catch {
         // Lanjut ke script berikutnya.
      }
   }
   return null;
}

/** Detail lengkap satu video: metadata, tag, komentar, stream, rekomendasi. */
export function parseVideoPage(html, options = {}) {
   const source = String(html ?? '');
   const jsonLd = extractJsonLd(source);
   const player = parsePlayerConfig(source);
   const meta = parsePageMeta(source);

   const headingHtml =
      (source.match(/<h2\b[^>]*class="page-title"[^>]*>([\s\S]*?)<\/h2>/i) || [])[1] || '';
   const heading = stripTags(headingHtml.replace(/<span\b[^>]*class="(?:duration|video-hd-mark|video-cc-mark)"[^>]*>[\s\S]*?<\/span>/gi, ''));

   const viewsBlock = (source.match(/id="v-views"[^>]*>([\s\S]*?)<\/div>/i) || [])[1] || '';
   const viewsText =
      (stripTags(viewsBlock).match(/([\d.,]+\s*[KMB]?)/i) || [])[1] ||
      (jsonLd?.interactionStatistic?.userInteractionCount
         ? String(jsonLd.interactionStatistic.userInteractionCount)
         : null);

   const uploaderBlock = (source.match(/<li\b[^>]*class="main-uploader"[^>]*>([\s\S]*?)<\/li>/i) || [])[1] || '';
   const uploaderAnchor = (uploaderBlock.match(/<a\b[^>]*href="[^"]*"[^>]*>/i) || [])[0] || '';
   const uploaderName = (() => {
      const marker = uploaderBlock.indexOf('class="name"');
      if (marker < 0) return '';
      const rest = uploaderBlock.slice(marker + 'class="name"'.length);
      const end = Math.min(
         ...['<span class="user-subscribe"', '</a>']
            .map((token) => rest.indexOf(token))
            .filter((index) => index >= 0),
      );
      const chunk = Number.isFinite(end) ? rest.slice(0, end) : rest;
      return stripTags(chunk.replace(/^[^>]*>/, ''));
   })();

   const models = [];
   for (const match of source.matchAll(/<li\b[^>]*class="model"[^>]*>([\s\S]*?)<\/li>/gi)) {
      const anchor = (match[1].match(/<a\b[^>]*href="[^"]*"[^>]*>/i) || [])[0];
      const name = stripTags((match[1].match(/<span\b[^>]*class="name"[^>]*>([\s\S]*?)<\/span>/i) || [])[1] || '');
      if (!name) continue;
      models.push({
         name,
         username: (absoluteUrl(attrFrom(anchor, 'href')) || '').split('/').filter(Boolean).pop() || null,
         url: absoluteUrl(attrFrom(anchor, 'href')),
         id: attrFrom(anchor, 'data-id') ? Number(attrFrom(anchor, 'data-id')) : null,
      });
   }

   const tags = [];
   for (const match of source.matchAll(
      /<a\b([^>]*class="[^"]*\bis-keyword\b[^"]*"[^>]*)>([\s\S]*?)<\/a>/gi,
   )) {
      const name = stripTags(match[2]);
      const url = absoluteUrl(attrFrom(match[1], 'href'));
      if (name) tags.push({ name, url, slug: url ? decodeURIComponent(url).split('/').filter(Boolean).pop() : null });
   }

   const ratingGood = Number.parseFloat(
      (source.match(/rating-good-perc[^>]*>([\d.]+)/i) || [])[1] || '',
   );
   const ratingBad = Number.parseFloat(
      (source.match(/rating-bad-perc[^>]*>([\d.]+)/i) || [])[1] || '',
   );
   const votesText = stripTags((source.match(/rating-total-txt[^>]*>([\s\S]*?)<\/span>/i) || [])[1] || '');
   const votes = parseCount((votesText.match(/([\d.,]+)/) || [])[1] || '');

   const commentsCount = Number(
      (source.match(/nb-comments-(\d+)/i) || [])[1] ||
         (source.match(/thread-node-children-count[^>]*>(\d+)/i) || [])[1] ||
         0,
   );

   const mp4Low = player.mp4_low;
   const mp4High = player.mp4_high;
   const streams = {
      mp4_low: mp4Low
         ? { quality: '240p', url: mp4Low, format: 'mp4', content_type: 'video/mp4' }
         : null,
      mp4_high: mp4High
         ? { quality: '360p', url: mp4High, format: 'mp4', content_type: 'video/mp4' }
         : null,
      hls: player.hls ? { url: player.hls, format: 'hls', content_type: 'application/vnd.apple.mpegurl' } : null,
      best: mp4High || mp4Low || player.hls || null,
   };

   const durationSeconds =
      parseIsoDuration(jsonLd?.duration) ||
      Number((source.match(/property="og:duration"\s+content="(\d+)"/i) || [])[1]) ||
      parseDurationSeconds(headingHtml.match(/class="duration">([^<]+)</i)?.[1]) ||
      null;

   return {
      type: 'video',
      id: player.id ? Number(player.id) : options.id ? Number(options.id) : null,
      eid: player.eid || (options.url ? (options.url.match(/video\.([a-z0-9]+)/i) || [])[1] : null) || null,
      url: options.url ?? meta.canonical ?? null,
      canonical_url: meta.canonical ?? null,
      title: heading || player.title || jsonLd?.name || meta.title || null,
      description: stripTags(jsonLd?.description || '') || meta.description || null,
      upload_date: jsonLd?.uploadDate || null,
      duration: (headingHtml.match(/class="duration">([^<]+)</i) || [])[1] || null,
      duration_seconds: durationSeconds,
      thumbnail: player.thumbnail || (Array.isArray(jsonLd?.thumbnailUrl) ? jsonLd.thumbnailUrl[0] : jsonLd?.thumbnailUrl) || null,
      thumbnail_large: player.thumbnail_large || null,
      thumb_slide: player.thumb_slide || null,
      thumb_slide_big: player.thumb_slide_big || null,
      views: parseCount(viewsText),
      views_text: viewsText ? stripTags(viewsText) : null,
      rating: {
         percent: Number.isFinite(ratingGood) ? ratingGood : null,
         percent_bad: Number.isFinite(ratingBad) ? ratingBad : null,
         votes: votes ?? null,
      },
      comments_count: commentsCount,
      mode: meta.mode,
      uploader: uploaderName
         ? {
              name: uploaderName,
              username: (absoluteUrl(attrFrom(uploaderAnchor, 'href')) || '').split('/').filter(Boolean).pop() || null,
              url: absoluteUrl(attrFrom(uploaderAnchor, 'href')),
              subscribers_text:
                 stripTags((uploaderBlock.match(/<span class="count">([\s\S]*?)<\/span>/i) || [])[1] || '') || null,
           }
         : null,
      display_uploader: player.uploader || null,
      models,
      tags,
      streams,
      related: parseRelated(source),
   };
}

/** Master/media playlist HLS menjadi daftar varian/segmen. */
export function parseHlsPlaylist(text, baseUrl) {
   const lines = String(text ?? '')
      .split(/\r?\n/)
      .map((line) => line.trim())
      .filter(Boolean);
   const variants = [];
   const segments = [];
   let mediaSequence = null;
   let targetDuration = null;
   let pending = null;

   const abs = (value) => {
      try {
         return new URL(value, baseUrl).href;
      } catch {
         return null;
      }
   };

   for (const line of lines) {
      if (line.startsWith('#EXT-X-STREAM-INF:')) {
         const attrs = line.slice('#EXT-X-STREAM-INF:'.length);
         const resolution = (attrs.match(/RESOLUTION=(\d+x\d+)/i) || [])[1] || null;
         const bandwidth = Number((attrs.match(/BANDWIDTH=(\d+)/i) || [])[1] || 0) || null;
         const name = (attrs.match(/NAME="([^"]+)"/i) || [])[1] || null;
         const codecs = (attrs.match(/CODECS="([^"]+)"/i) || [])[1] || null;
         pending = { quality: name || (resolution ? resolution.split('x')[1] + 'p' : null), resolution, bandwidth, codecs };
         continue;
      }
      if (line.startsWith('#EXT-X-MEDIA-SEQUENCE:')) {
         mediaSequence = Number(line.split(':')[1]) || null;
         continue;
      }
      if (line.startsWith('#EXT-X-TARGETDURATION:')) {
         targetDuration = Number(line.split(':')[1]) || null;
         continue;
      }
      if (line.startsWith('#EXTINF:')) {
         const duration = Number.parseFloat(line.slice('#EXTINF:'.length)) || null;
         pending = { duration };
         continue;
      }
      if (line.startsWith('#')) continue;

      const url = abs(line);
      if (!url) continue;
      if (pending && pending.bandwidth !== undefined) {
         variants.push({ ...pending, url });
      } else if (pending) {
         segments.push({ ...pending, url });
      }
      pending = null;
   }

   const qualities = variants.map((variant) => variant.quality).filter(Boolean);
   return {
      type: variants.length ? 'master' : 'media',
      variants,
      segments,
      media_sequence: mediaSequence,
      target_duration: targetDuration,
      best: variants.length
         ? variants.reduce((best, variant) => ((variant.bandwidth || 0) > (best.bandwidth || 0) ? variant : best), variants[0])
         : null,
      qualities,
   };
}

/** Respons JSON endpoint komentar. */
export function parseComments(payload) {
   const body = typeof payload === 'string' ? JSON.parse(payload) : payload;
   const posts = body?.posts ?? {};
   const list = posts.posts && typeof posts.posts === 'object' ? posts.posts : {};
   const order = Array.isArray(posts.ids) ? posts.ids : Object.keys(list);
   const children = posts.children && typeof posts.children === 'object' ? posts.children : {};

   const comments = [];
   for (const id of order) {
      const post = list[id];
      if (!post) continue;
      const votes = post.votes || {};
      comments.push({
         id: String(post.id ?? id),
         author: {
            name: post.name || null,
            username: post.profile || null,
            url: absoluteUrl(post.url),
            avatar: post.pic || null,
            country: post.country || null,
            country_name: post.country_name || null,
         },
         date: post.date || null,
         relative_date: post.time_diff || null,
         text: post.message ? stripTags(post.message) : '',
         votes: {
            up: Number(votes.nb) || 0,
            down: Number(votes.nbb) || 0,
         },
         replies: Number(children[id]) || 0,
         is_reply: false,
      });
   }

   return {
      total: Number(posts.nb_posts_total) || comments.length,
      returned: comments.length,
      comments,
      can_post: Boolean(body?.can_post),
      allow_anonymous: Boolean(body?.allow_anonymous),
   };
}

/* -------------------------------------------------------------------------- */
/* Cookie jar + HTTP                                                          */
/* -------------------------------------------------------------------------- */

class CookieJar {
   constructor(initial) {
      this.map = new Map();
      this.load(initial);
   }

   load(input) {
      if (!input) return;
      if (typeof input === 'string') {
         for (const part of input.split(';')) {
            const pair = part.trim();
            const separator = pair.indexOf('=');
            if (separator <= 0) continue;
            this.map.set(pair.slice(0, separator).trim(), pair.slice(separator + 1).trim());
         }
         return;
      }
      if (Array.isArray(input)) {
         for (const item of input) {
            if (typeof item === 'string') this.load(item);
            else if (item && item.name) this.map.set(item.name, String(item.value ?? ''));
         }
         return;
      }
      if (typeof input === 'object') {
         for (const [name, value] of Object.entries(input)) {
            if (value === undefined || value === null) continue;
            this.map.set(name, String(value));
         }
      }
   }

   absorb(response) {
      const list =
         typeof response.headers.getSetCookie === 'function'
            ? response.headers.getSetCookie()
            : [response.headers.get('set-cookie')].filter(Boolean);
      for (const cookie of list) {
         const pair = cookie.split(';', 1)[0];
         const separator = pair.indexOf('=');
         if (separator <= 0) continue;
         const name = pair.slice(0, separator).trim();
         const value = pair.slice(separator + 1).trim();
         if (value) this.map.set(name, value);
         else this.map.delete(name);
      }
   }

   toString() {
      return [...this.map].map(([name, value]) => `${name}=${value}`).join('; ');
   }

   toObject() {
      return Object.fromEntries(this.map);
   }
}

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
         controller.abort(new XvideosError(`Timeout ${timeoutMs}ms: ${label}`, { code: 'XVIDEOS_TIMEOUT' }));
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

function isBlockedPage(html) {
   return /Just a moment\.\.\.|cf-challenge|challenge-platform|<title>Attention Required|Access Denied|Enable JavaScript and cookies/i.test(
      String(html ?? '').slice(0, 4000),
   );
}

/* -------------------------------------------------------------------------- */
/* Sesi                                                                       */
/* -------------------------------------------------------------------------- */

/**
 * Sesi scraper XVideos: cookie jar, mode, dan semua aksi.
 *
 * @param {object} [options]
 * @param {'straight'|'gay'|'lesbian'|'trans'} [options.mode]
 * @param {string|object|Array} [options.cookies] cookie awal (string `a=b; c=d`, objek, atau array)
 * @param {boolean} [options.chromium] render halaman dengan Chromium/Playwright
 * @param {string} [options.chromiumPath] path executable Chromium
 * @param {number} [options.timeoutMs]
 * @param {number} [options.retries]
 * @param {number} [options.delayMs] jeda antar halaman
 * @param {typeof fetch} [options.fetchImpl]
 * @param {AbortSignal} [options.signal]
 */
export class XvideosSession {
   constructor(options = {}) {
      this.mode = normalizeMode(options.mode ?? 'straight');
      this.cookies = new CookieJar(options.cookies);
      this.language = options.language || DEFAULT_LANGUAGE;
      this.timeoutMs = options.timeoutMs ?? DEFAULT_TIMEOUT_MS;
      this.downloadTimeoutMs = options.downloadTimeoutMs ?? DEFAULT_DOWNLOAD_TIMEOUT_MS;
      this.maxDownloadBytes = options.maxDownloadBytes ?? DEFAULT_MAX_DOWNLOAD_BYTES;
      this.retries = options.retries ?? 2;
      this.delayMs = options.delayMs ?? 250;
      this.fetchImpl = options.fetchImpl ?? globalThis.fetch;
      this.signal = options.signal;
      this.chromium = Boolean(options.chromium);
      this.chromiumPath = options.chromiumPath ?? process.env.CHROMIUM_PATH ?? null;
      this.blockedPages = 0;

      if (typeof this.fetchImpl !== 'function') throw new TypeError('fetch tidak tersedia di runtime ini');
      if (!Number.isFinite(this.timeoutMs) || this.timeoutMs <= 0) throw new TypeError('timeoutMs harus angka positif');
      if (!Number.isInteger(this.retries) || this.retries < 0) throw new TypeError('retries harus bilangan bulat >= 0');
   }

   headers(extra = {}) {
      const cookie = this.cookies.toString();
      return {
         'user-agent': USER_AGENT,
         'accept-language': this.language,
         accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
         ...(cookie ? { cookie } : {}),
         ...extra,
      };
   }

   /** Request mentah dengan retry dan pembaruan cookie. */
   async request(url, options = {}) {
      const target = new URL(url, SITE_URL);
      const hostAllowed = options.allowMedia ? isMediaHost(target.href) : isXvideosHost(target.href);
      if (!hostAllowed) {
         throw new XvideosError(`URL harus mengarah ke host XVideos: ${url}`, { code: 'XVIDEOS_BAD_URL' });
      }
      const method = (options.method || 'GET').toUpperCase();
      const retries = options.retries ?? (method === 'GET' ? this.retries : 0);
      const allowRedirect = Boolean(options.allowRedirect) || options.redirect === 'manual';
      let lastError = null;

      for (let attempt = 0; attempt <= retries; attempt += 1) {
         const lease = createRequestSignal(options.signal ?? this.signal, options.timeoutMs ?? this.timeoutMs, `${method} ${target.pathname}`);
         try {
            const response = await this.fetchImpl(target.href, {
               method,
               headers: this.headers(options.headers),
               body: options.body,
               redirect: options.redirect ?? 'follow',
               signal: lease.signal,
            });
            this.cookies.absorb(response);

            const status = response.status;
            const okRedirect = allowRedirect && status >= 300 && status < 400;
            if (!response.ok && !okRedirect) {
               await response.body?.cancel?.();
               const error = new XvideosError(`XVideos mengembalikan HTTP ${status} untuk ${target.pathname}`, {
                  code: status === 429 ? 'XVIDEOS_RATE_LIMITED' : status === 403 ? 'XVIDEOS_BLOCKED' : 'XVIDEOS_HTTP_ERROR',
                  status,
               });
               if (RETRYABLE_STATUSES.has(status) && attempt < retries) {
                  lastError = error;
                  await new Promise((resolve) => setTimeout(resolve, 600 * (attempt + 1)));
                  continue;
               }
               throw error;
            }

            const text = options.binary ? null : await response.text();
            if (!options.binary && isBlockedPage(text)) {
               this.blockedPages += 1;
               throw new XvideosError('XVideos menampilkan halaman tantangan anti-bot. Coba { chromium: true } atau cookie browser.', {
                  code: 'XVIDEOS_BLOCKED',
                  status,
               });
            }
            return { response, text, url: response.url || target.href, status };
         } catch (error) {
            lastError =
               error instanceof XvideosError
                  ? error
                  : new XvideosError(`Gagal menghubungi XVideos: ${error?.message ?? error}`, {
                       code: lease.timedOut() ? 'XVIDEOS_TIMEOUT' : 'XVIDEOS_NETWORK_ERROR',
                       cause: error,
                    });
            if (attempt < retries && (lastError.code === 'XVIDEOS_TIMEOUT' || lastError.code === 'XVIDEOS_NETWORK_ERROR')) {
               continue;
            }
            throw lastError;
         } finally {
            lease.cleanup();
         }
      }
      throw lastError;
   }

   /** Ambil HTML; memakai Chromium bila sesi dibuat dengan `{ chromium: true }`. */
   async getHtml(url, options = {}) {
      if (this.chromium) {
         return this.renderWithChromium(url, options);
      }
      const { text, url: finalUrl, response } = await this.request(url, {
         ...options,
         headers: { accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8', ...(options.headers || {}) },
      });
      return { html: text, url: finalUrl, status: response.status };
   }

   /** Render halaman dengan Chromium (Playwright) lalu kembalikan HTML akhir. */
   async renderWithChromium(url, options = {}) {
      let chromium;
      try {
         ({ chromium } = await import('playwright'));
      } catch {
         throw new XvideosError('Playwright tidak terpasang; jalankan `npm i playwright` atau pakai fetch biasa.', {
            code: 'XVIDEOS_BROWSER_MISSING',
         });
      }

      const browser = await chromium.launch({
         ...(this.chromiumPath ? { executablePath: this.chromiumPath } : {}),
         args: ['--no-sandbox', '--disable-dev-shm-usage'],
         headless: true,
      });
      try {
         const context = await browser.newContext({
            userAgent: USER_AGENT,
            locale: 'en-US',
            viewport: { width: 1366, height: 900 },
         });
         const cookies = Object.entries(this.cookies.toObject()).map(([name, value]) => ({
            name,
            value,
            domain: '.xvideos.com',
            path: '/',
         }));
         if (cookies.length) await context.addCookies(cookies);

         const page = await context.newPage();
         const timeout = options.timeoutMs ?? this.timeoutMs;
         await page.goto(url, { waitUntil: 'domcontentloaded', timeout });
         await page.waitForSelector('#content', { timeout }).catch(() => {});
         if (options.waitForSelector) {
            await page.waitForSelector(options.waitForSelector, { timeout }).catch(() => {});
         }
         if (options.scroll) {
            for (let index = 0; index < (options.scrollPages ?? 2); index += 1) {
               await page.mouse.wheel(0, 20_000);
               await page.waitForTimeout(1200);
            }
         }
         const html = await page.content();
         for (const cookie of await context.cookies()) this.cookies.map.set(cookie.name, cookie.value);
         return { html, url: page.url(), status: 200, browser: true };
      } catch (error) {
         if (error instanceof XvideosError) throw error;
         throw new XvideosError(`Chromium gagal memuat ${url}: ${error?.message ?? error}`, {
            code: 'XVIDEOS_BROWSER_ERROR',
            cause: error,
         });
      } finally {
         await browser.close().catch(() => {});
      }
   }

   /**
    * Ganti orientasi situs (mode). Cookie `session_token` disimpan di sesi.
    * @param {string} mode
    */
   async setOrientation(mode) {
      const next = normalizeMode(mode);
      const previous = this.mode;
      if (next === previous && this.cookies.map.has('session_token')) {
         return { mode: next, changed: false, cookies: this.cookies.toObject() };
      }
      const url = `${SITE_URL}/switch-sexual-orientation/${next}/${previous}`;
      const { response, status } = await this.request(url, {
         method: 'POST',
         body: '',
         redirect: 'manual',
         allowRedirect: true,
         headers: {
            'content-type': 'application/x-www-form-urlencoded; charset=UTF-8',
            'x-requested-with': 'XMLHttpRequest',
            origin: SITE_URL,
            referer: `${SITE_URL}/`,
         },
      });
      this.mode = next;
      return {
         mode: next,
         changed: true,
         status,
         location: response.headers.get('location'),
         cookies: this.cookies.toObject(),
      };
   }

   /** Daftar mode + URL beranda. */
   modes() {
      return listModes();
   }

   /**
    * Ambil daftar video dari beranda/listing, pencarian, tag, atau best.
    *
    * @param {object} [options]
    * @param {'home'|'search'|'tag'|'best'|'url'} [options.kind]
    * @param {string} [options.query]
    * @param {string} [options.tag]
    * @param {string} [options.period] `YYYY-MM` untuk best
    * @param {string} [options.mode]
    * @param {number} [options.page] halaman awal (1-based)
    * @param {number} [options.pages] jumlah halaman
    * @param {number} [options.limit]
    * @param {'relevance'|'uploaddate'|'rating'|'length'|'views'|'random'} [options.sort]
    * @param {'all'|'today'|'week'|'month'|'year'} [options.date]
    */
   async listing(options = {}) {
      const kind = options.kind ?? 'home';
      const mode = normalizeMode(options.mode ?? this.mode);
      const page = Number(options.page ?? 1);
      const pages = Math.max(1, Number(options.pages ?? 1));
      const limit = options.limit ? Number(options.limit) : null;
      if (!Number.isInteger(page) || page < 1) throw new TypeError('page harus bilangan bulat >= 1');
      if (!Number.isInteger(pages) || pages < 1) throw new TypeError('pages harus bilangan bulat >= 1');

      let url = options.url ?? buildListingUrl({ ...options, kind, mode, page });
      const collected = [];
      const seen = new Set();
      const visited = [];
      let totalPages = null;
      let totalResults = null;
      let title = null;
      let nextUrl = null;
      let pageMode = null;

      for (let index = 0; index < pages; index += 1) {
         visited.push(url);
         const { html, url: finalUrl } = await this.getHtml(url);
         const parsed = parseListing(html, { kind, mode, url: finalUrl });
         pageMode = parsed.page_main_cat ?? pageMode;
         if (index === 0) {
            totalPages = parsed.pagination.total_pages;
            totalResults = parseTotalResults(html);
            title = parsed.title;
         }
         for (const video of parsed.videos) {
            if (seen.has(video.eid)) continue;
            seen.add(video.eid);
            collected.push(video);
            if (limit && collected.length >= limit) break;
         }
         nextUrl = parsed.pagination.next_page_url;
         if ((limit && collected.length >= limit) || index + 1 >= pages) break;
         if (!nextUrl) break;
         url = nextUrl;
         if (this.delayMs) await new Promise((resolve) => setTimeout(resolve, this.delayMs));
      }

      return {
         type: 'listing',
         kind,
         mode,
         url: visited[0],
         final_url: visited[visited.length - 1],
         title,
         page,
         pages_fetched: visited.length,
         total_pages: totalPages,
         total_results: totalResults,
         next_page_url: nextUrl,
         count: collected.length,
         videos: limit ? collected.slice(0, limit) : collected,
         visited_urls: visited,
         page_main_cat: pageMode,
      };
   }

   home(options = {}) {
      return this.listing({ ...options, kind: 'home' });
   }

   search(query, options = {}) {
      const text = String(query ?? '').trim();
      if (!text) throw new XvideosError('Query pencarian tidak boleh kosong', { code: 'XVIDEOS_BAD_INPUT' });
      if (options.sort && !SEARCH_SORTS.includes(options.sort)) {
         throw new XvideosError(`Sort tidak didukung: ${options.sort}`, {
            code: 'XVIDEOS_BAD_INPUT',
            details: { supported: SEARCH_SORTS },
         });
      }
      if (options.date && !SEARCH_DATES.includes(options.date)) {
         throw new XvideosError(`Filter tanggal tidak didukung: ${options.date}`, {
            code: 'XVIDEOS_BAD_INPUT',
            details: { supported: SEARCH_DATES },
         });
      }
      return this.listing({ ...options, kind: 'search', query: text });
   }

   tag(tag, options = {}) {
      const slug = String(tag ?? '')
         .trim()
         .toLowerCase()
         .replace(/^\/?tags\//, '')
         .replace(/\s+/g, '-');
      if (!slug) throw new XvideosError('Tag tidak boleh kosong', { code: 'XVIDEOS_BAD_INPUT' });
      return this.listing({ ...options, kind: 'tag', tag: slug });
   }

   best(period, options = {}) {
      const value = period ?? currentMonth();
      if (!/^\d{4}(?:-\d{2})?$/.test(String(value))) {
         throw new XvideosError('Period best harus YYYY atau YYYY-MM', { code: 'XVIDEOS_BAD_INPUT' });
      }
      return this.listing({ ...options, kind: 'best', period: String(value) });
   }

   /**
    * Detail video: metadata, tag, model, stream, rekomendasi, dan komentar.
    *
    * @param {string} target URL video atau eid
    */
   async video(target, options = {}) {
      const { url, eid } = normalizeVideoTarget(target);
      const { html, url: finalUrl } = await this.getHtml(url);
      const data = parseVideoPage(html, { url: finalUrl });

      if (!data.title) {
         throw new XvideosError('Halaman video tidak dapat dibaca (mungkin dihapus atau dibatasi negara).', {
            code: 'XVIDEOS_VIDEO_NOT_FOUND',
            status: 200,
         });
      }

      data.eid = data.eid || eid;
      data.id = await this.resolveNumericId(html, data.id);
      data.mode = data.mode || this.mode;
      if (options.relatedLimit) {
         const limit = Number(options.relatedLimit);
         if (Number.isFinite(limit) && limit > 0) data.related = data.related.slice(0, limit);
      }

      if (options.probe !== false) {
         data.streams = await this.probeStreams(data.streams, { hls: options.hls !== false });
      }

      if (options.comments) {
         try {
            data.comments = await this.comments(data.id ?? data.eid, { all: options.allComments !== false });
         } catch (error) {
            data.comments_error = { code: error.code ?? 'XVIDEOS_COMMENTS_FAILED', message: error.message };
         }
      }

      if (options.downloadInfo) {
         data.download = await this.downloadInfo(data.eid);
      }

      return data;
   }

   async resolveNumericId(html, fallback) {
      if (fallback) return Number(fallback);
      const fromPage =
         (String(html).match(/data-id="(\d{4,})"/) || [])[1] ||
         (String(html).match(/\/threads\/video-comments\/[^/]+\/[^/]+\/(\d{4,})/) || [])[1] ||
         null;
      return fromPage ? Number(fromPage) : null;
   }

   /** Rekomendasi video untuk sebuah halaman detail. */
   async recommendations(target, options = {}) {
      const video = await this.video(target, { ...options, probe: false, comments: false });
      const limit = options.limit ? Number(options.limit) : null;
      return {
         type: 'recommendations',
         video_id: video.id,
         eid: video.eid,
         url: video.url,
         count: limit ? Math.min(limit, video.related.length) : video.related.length,
         related: limit ? video.related.slice(0, limit) : video.related,
      };
   }

   /**
    * Komentar video (endpoint JSON yang dipanggil tab Comments).
    * @param {string|number} target URL video, eid, atau id numerik
    */
   async comments(target, options = {}) {
      let id;
      let referer;
      const text = String(target ?? '').trim();
      if (/^\d{4,}$/.test(text)) {
         id = Number(text);
         referer = `${SITE_URL}/`;
      } else {
         const video = await this.video(text, { probe: false, relatedLimit: 1 });
         id = video.id;
         referer = video.url;
      }
      if (!id) throw new XvideosError('ID numerik video tidak ditemukan', { code: 'XVIDEOS_BAD_INPUT' });

      const { text: body, status } = await this.request(
         `${SITE_URL}/threads/video-comments/get-posts/top/${id}/0/0`,
         {
            method: 'POST',
            body: `loaded_ids=&load_all=${options.all === false ? 0 : 1}&site=`,
            headers: {
               'content-type': 'application/x-www-form-urlencoded; charset=UTF-8',
               'x-requested-with': 'XMLHttpRequest',
               origin: SITE_URL,
               referer,
               accept: 'application/json, text/javascript, */*; q=0.01',
            },
         },
      );

      let payload;
      try {
         payload = JSON.parse(body);
      } catch {
         throw new XvideosError('Endpoint komentar tidak mengembalikan JSON', {
            code: 'XVIDEOS_BAD_JSON',
            status,
         });
      }

      const parsed = parseComments(payload);
      return { type: 'comments', video_id: id, url: `${SITE_URL}/video.${id}`, ...parsed };
   }

   /** Ambil URL stream + (opsional) verifikasi HTTP Range. */
   async streams(target, options = {}) {
      const video = await this.video(target, { ...options, probe: false, comments: false });
      const streams = await this.probeStreams(video.streams, { hls: options.hls !== false });
      return {
         type: 'streams',
         video_id: video.id,
         eid: video.eid,
         url: video.url,
         title: video.title,
         duration_seconds: video.duration_seconds,
         streams,
      };
   }

   /** Verifikasi MP4/HLS dengan request nyata (Range bytes=0-0). */
   async probeStreams(streams, options = {}) {
      const result = { ...streams };
      for (const key of ['mp4_low', 'mp4_high']) {
         const stream = result[key];
         if (!stream?.url) continue;
         result[key] = { ...stream, probe: await this.probeMedia(stream.url) };
      }

      if (result.hls?.url && options.hls !== false) {
         try {
            const master = await this.fetchPlaylist(result.hls.url);
            const variants = [];
            for (const variant of master.variants) {
               variants.push({ ...variant, probe: await this.probeMedia(variant.url, { range: null }) });
            }
            result.hls = {
               ...result.hls,
               probe: await this.probeMedia(result.hls.url, { range: null }),
               variants,
               playlist: master,
            };
         } catch (error) {
            result.hls = { ...result.hls, error: error?.message ?? String(error) };
         }
      }

      return result;
   }

   async fetchPlaylist(url) {
      const { text } = await this.request(url, { allowMedia: true, headers: { accept: '*/*' } });
      return parseHlsPlaylist(text, url);
   }

   async probeMedia(url, options = {}) {
      const lease = createRequestSignal(this.signal, this.timeoutMs, 'probe media');
      try {
         const response = await this.fetchImpl(url, {
            headers: {
               'user-agent': USER_AGENT,
               accept: '*/*',
               referer: `${SITE_URL}/`,
               ...(options.range === null ? {} : { range: options.range || 'bytes=0-0' }),
            },
            signal: lease.signal,
         });
         const contentRange = response.headers.get('content-range');
         const lengthHeader = response.headers.get('content-length');
         const total = contentRange
            ? Number(contentRange.split('/').pop())
            : lengthHeader === null
              ? null
              : Number(lengthHeader);
         const probe = {
            status: response.status,
            ok: response.ok || response.status === 206,
            content_type: (response.headers.get('content-type') || '').split(';')[0] || null,
            content_length: Number.isFinite(total) && total >= 0 ? total : null,
            accept_ranges: response.headers.get('accept-ranges'),
            seekable: response.status === 206,
         };
         await response.body?.cancel?.();
         return probe;
      } catch (error) {
         return { ok: false, error: error?.message ?? String(error) };
      } finally {
         lease.cleanup();
      }
   }

   /** Endpoint tombol Download (metadata saja; tautan ada di stream MP4). */
   async downloadInfo(eid) {
      const { text, status } = await this.request(`${SITE_URL}/video-download/${eid}/`, {
         method: 'POST',
         body: '',
         headers: {
            'content-type': 'application/x-www-form-urlencoded; charset=UTF-8',
            'x-requested-with': 'XMLHttpRequest',
            origin: SITE_URL,
            referer: `${SITE_URL}/video.${eid}/`,
            accept: 'application/json, text/javascript, */*; q=0.01',
         },
      });
      try {
         return { ...JSON.parse(text), status };
      } catch {
         return { result: false, status, raw: text.slice(0, 500) };
      }
   }

   /**
    * Unduh MP4 progresif ke disk (streaming, batas ukuran, cleanup saat gagal).
    *
    * @param {string} target URL video / eid
    * @param {string} outputPath
    * @param {object} [options]
    * @param {'high'|'low'} [options.quality]
    * @param {number} [options.maxDownloadBytes]
    * @param {number} [options.downloadTimeoutMs]
    * @param {boolean} [options.overwrite]
    */
   async download(target, outputPath, options = {}) {
      if (!outputPath) throw new TypeError('outputPath wajib diisi');
      const video = await this.video(target, { probe: false, comments: false });
      const quality = String(options.quality ?? 'high').toLowerCase();
      const stream =
         quality === 'low' || quality === '240' || quality === '240p'
            ? video.streams.mp4_low
            : video.streams.mp4_high || video.streams.mp4_low;
      if (!stream?.url) {
         throw new XvideosError('Tautan MP4 tidak tersedia untuk video ini', { code: 'XVIDEOS_MEDIA_UNAVAILABLE' });
      }

      const extension = '.mp4';
      const file = await saveMedia(stream.url, outputPath, {
         fetchImpl: this.fetchImpl,
         timeoutMs: options.downloadTimeoutMs ?? this.downloadTimeoutMs,
         maxBytes: options.maxDownloadBytes ?? this.maxDownloadBytes,
         signal: options.signal ?? this.signal,
         overwrite: Boolean(options.overwrite),
      });

      return {
         ...video,
         file,
         selected_quality: stream.quality,
         suggestion: safeFileName(video.title, ` [${stream.quality || 'mp4'}]${extension}`),
      };
   }
}

/** @param {object} [options] */
export function createXvideosSession(options = {}) {
   return new XvideosSession(options);
}

function buildListingUrl(options) {
   const { kind, mode = 'straight', page = 1, query, tag, period, sort, date } = options;
   if (kind === 'search') {
      const url = new URL('/', SITE_URL);
      url.searchParams.set('k', String(query ?? ''));
      if (page > 1) url.searchParams.set('p', String(page - 1));
      if (sort) url.searchParams.set('sort', sort);
      if (date && date !== 'all') url.searchParams.set('datef', date);
      return url.href;
   }
   if (kind === 'tag') {
      const slug = String(tag ?? '').replace(/^\/?tags\//, '').replace(/\s+/g, '-');
      return `${SITE_URL}/tags/${slug}${page > 1 ? `/${page - 1}` : ''}`;
   }
   if (kind === 'best') {
      return `${SITE_URL}/best/${period}${page > 1 ? `/${page - 1}` : ''}`;
   }
   const normalized = normalizeMode(mode);
   return `${SITE_URL}${MODES[normalized].page(page)}`;
}

/** Terima URL video, eid, atau id numerik. */
export function normalizeVideoTarget(value) {
   const text = String(value ?? '').trim();
   if (!text) throw new XvideosError('URL/eid video tidak boleh kosong', { code: 'XVIDEOS_BAD_INPUT' });

   if (/^\d{4,}$/.test(text)) {
      return { url: `${SITE_URL}/video.${text}`, eid: null, id: Number(text) };
   }

   const embedded = text.match(/https?:\/\/[^\s<>"']+/i);
   const candidate = embedded ? embedded[0] : text;
   if (/^\/(?:video\.|video\/)/i.test(candidate) || /^video\.[a-z0-9]+/i.test(candidate)) {
      const url = new URL(candidate.startsWith('/') ? candidate : `/${candidate}`, SITE_URL);
      return { url: url.href, eid: (url.pathname.match(/video\.([a-z0-9]+)/i) || [])[1] ?? null, id: null };
   }
   if (/^[a-z0-9]{6,16}$/i.test(candidate)) {
      return { url: `${SITE_URL}/video.${candidate}`, eid: candidate.toLowerCase(), id: null };
   }

   let url;
   try {
      url = new URL(candidate);
   } catch {
      throw new XvideosError('URL video tidak valid', { code: 'XVIDEOS_BAD_INPUT' });
   }
   if (!isXvideosHost(url.href) || !/\/video[./]/i.test(url.pathname)) {
      throw new XvideosError('URL harus halaman video xvideos.com', { code: 'XVIDEOS_BAD_INPUT' });
   }
   const eid = (url.pathname.match(/video\.([a-z0-9]+)/i) || [])[1] || null;
   return { url: url.href, eid: eid ? eid.toLowerCase() : null, id: null };
}

/* -------------------------------------------------------------------------- */
/* Unduhan                                                                    */
/* -------------------------------------------------------------------------- */

async function saveMedia(url, outputPath, options) {
   const lease = createRequestSignal(options.signal, options.timeoutMs, 'download media');
   let file = null;
   let created = false;
   try {
      const response = await options.fetchImpl(url, {
         headers: {
            'user-agent': USER_AGENT,
            accept: 'video/mp4,application/octet-stream;q=0.9,*/*;q=0.5',
            referer: `${SITE_URL}/`,
         },
         signal: lease.signal,
      });
      const contentType = (response.headers.get('content-type') || '').toLowerCase();
      if (!response.ok || !response.body || contentType.includes('text/html') || contentType.includes('application/json')) {
         await response.body?.cancel?.();
         throw new XvideosError(`URL media mengembalikan HTTP ${response.status} (${contentType || 'tanpa content-type'})`, {
            code: 'XVIDEOS_BAD_MEDIA',
            status: response.status,
         });
      }

      const maxBytes = options.maxBytes ?? DEFAULT_MAX_DOWNLOAD_BYTES;
      if (!Number.isFinite(maxBytes) || maxBytes <= 0) {
         await response.body.cancel();
         throw new TypeError('maxDownloadBytes harus angka positif');
      }

      const absolute = path.resolve(outputPath);
      await mkdir(path.dirname(absolute), { recursive: true });
      try {
         file = await open(absolute, options.overwrite ? 'w' : 'wx');
         created = true;
      } catch (error) {
         if (error.code === 'EEXIST') {
            throw new XvideosError(`Berkas ${outputPath} sudah ada`, { code: 'XVIDEOS_FILE_EXISTS', cause: error });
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
                  callback(new XvideosError(`Unduhan melebihi batas ${maxBytes} byte`, { code: 'XVIDEOS_TOO_LARGE' }));
                  return;
               }
               callback(null, chunk);
            },
         }),
         file.createWriteStream(),
         { signal: lease.signal },
      );

      return { path: outputPath, bytes, content_type: contentType, server_status: response.status };
   } catch (error) {
      await file?.close().catch(() => {});
      if (created) await rm(outputPath, { force: true }).catch(() => {});
      if (lease.timedOut()) {
         throw new XvideosError(`Timeout mengunduh media setelah ${options.timeoutMs}ms`, {
            code: 'XVIDEOS_TIMEOUT',
            cause: error,
         });
      }
      throw error;
   } finally {
      lease.cleanup();
   }
}

/* -------------------------------------------------------------------------- */
/* Entry point tunggal                                                        */
/* -------------------------------------------------------------------------- */

function detectAction(input, options) {
   if (options.action) return options.action;
   if (options.query) return 'search';
   if (options.tag) return 'tag';
   if (options.period) return 'best';
   const text = typeof input === 'string' ? input.trim() : '';
   if (/^https?:\/\//i.test(text) && /\/video[./]/i.test(text)) return 'video';
   if (/^video\./i.test(text)) return 'video';
   if (text && !/^https?:\/\//i.test(text)) return 'search';
   return 'home';
}

const MESSAGES = {
   home: 'Beranda XVideos berhasil diambil',
   listing: 'Listing XVideos berhasil diambil',
   search: 'Hasil pencarian XVideos berhasil diambil',
   tag: 'Daftar tag XVideos berhasil diambil',
   best: 'Daftar terpopuler XVideos berhasil diambil',
   video: 'Detail video XVideos berhasil diambil',
   recommendations: 'Rekomendasi video XVideos berhasil diambil',
   streams: 'Stream video XVideos berhasil diambil',
   comments: 'Komentar video XVideos berhasil diambil',
   modes: 'Daftar mode XVideos berhasil diambil',
   download: 'Media XVideos berhasil diunduh',
};

/**
 * Ambil konten XVideos dalam satu pemanggilan.
 *
 * @param {string|object|null} input URL video, kata kunci, tag, atau `null`
 * @param {object} [options] lihat `XvideosSession` + `action`
 * @returns {Promise<{status:number, success:boolean, message:string, source:string, result:object}>}
 */
export async function xvideosToolkit(input, options = {}) {
   const session = options.session instanceof XvideosSession ? options.session : createXvideosSession(options);
   const action = detectAction(input, options);
   const target = typeof input === 'string' ? input.trim() : '';

   let result;
   switch (action) {
      case 'modes':
         result = { type: 'modes', modes: session.modes(), current: session.mode, cookies: session.cookies.toObject() };
         break;
      case 'video':
         if (!target) throw new XvideosError('URL video wajib diisi', { code: 'XVIDEOS_BAD_INPUT' });
         result = await session.video(target, options);
         break;
      case 'comments':
         if (!target) throw new XvideosError('URL/eid video wajib diisi', { code: 'XVIDEOS_BAD_INPUT' });
         result = await session.comments(target, options);
         break;
      case 'streams':
      case 'stream':
         if (!target) throw new XvideosError('URL video wajib diisi', { code: 'XVIDEOS_BAD_INPUT' });
         result = await session.streams(target, options);
         break;
      case 'recommendations':
         if (!target) throw new XvideosError('URL video wajib diisi', { code: 'XVIDEOS_BAD_INPUT' });
         result = await session.recommendations(target, options);
         break;
      case 'search':
         result = await session.search(options.query ?? target, options);
         break;
      case 'tag':
         result = await session.tag(options.tag ?? target, options);
         break;
      case 'best':
         result = await session.best(options.period, options);
         break;
      case 'download': {
         if (!target) throw new XvideosError('URL video wajib diisi', { code: 'XVIDEOS_BAD_INPUT' });
         if (!options.outputPath) throw new XvideosError('outputPath wajib diisi untuk download', { code: 'XVIDEOS_BAD_INPUT' });
         const downloaded = await session.download(target, options.outputPath, options);
         result = downloaded;
         break;
      }
      case 'home':
      case 'listing':
      default:
         result = await session.listing({ ...options, kind: options.kind ?? 'home', url: /^https?:\/\//i.test(target) ? target : undefined });
         break;
   }

   return {
      status: 200,
      success: true,
      message: MESSAGES[action] ?? MESSAGES.listing,
      source: 'xvideos',
      mode: session.mode,
      result,
   };
}

/** Alias agar nyaman dipakai. */
export const xvideos = xvideosToolkit;
export const xvideosScraper = xvideosToolkit;
export default xvideosToolkit;

/* -------------------------------------------------------------------------- */
/* CLI                                                                        */
/* -------------------------------------------------------------------------- */

function parseCliArgs(argv) {
   const flags = {};
   const positional = [];
   const alias = { out: 'outputPath', o: 'outputPath', q: 'quality' };
   for (let index = 0; index < argv.length; index += 1) {
      const arg = argv[index];
      if (!arg.startsWith('--')) {
         positional.push(arg);
         continue;
      }
      const [rawKey, inline] = arg.slice(2).split('=');
      const key = alias[rawKey] ?? rawKey;
      if (inline !== undefined) {
         flags[key] = inline;
         continue;
      }
      const next = argv[index + 1];
      if (next !== undefined && !next.startsWith('--')) {
         flags[key] = next;
         index += 1;
      } else {
         flags[key] = true;
      }
   }
   return { flags, positional };
}

async function runCli() {
   const { flags, positional } = parseCliArgs(process.argv.slice(2));
   const action = (positional[0] || 'home').toLowerCase();
   const target = positional[1] ?? (action === 'search' ? positional.slice(1).join(' ') : undefined);

   const options = {
      mode: flags.mode,
      page: flags.page ? Number(flags.page) : undefined,
      pages: flags.pages ? Number(flags.pages) : undefined,
      limit: flags.limit ? Number(flags.limit) : undefined,
      sort: flags.sort,
      date: flags.date,
      comments: Boolean(flags.comments),
      relatedLimit: flags.related ? Number(flags.related) || 12 : undefined,
      probe: flags.probe !== 'false' && flags['no-probe'] !== true,
      chromium: Boolean(flags.chromium),
      outputPath: flags.outputPath,
      quality: flags.quality,
      overwrite: Boolean(flags.overwrite),
      cookies: flags.cookie || flags.cookies,
      allComments: flags.all !== 'false',
   };

   const session = createXvideosSession(options);
   let payload;
   switch (action) {
      case 'modes':
         payload = await xvideosToolkit(null, { ...options, action: 'modes', session });
         break;
      case 'video':
         payload = await xvideosToolkit(target, { ...options, action: 'video', session });
         break;
      case 'stream':
      case 'streams':
         payload = await xvideosToolkit(target, { ...options, action: 'streams', session });
         break;
      case 'comments':
         payload = await xvideosToolkit(target, { ...options, action: 'comments', session });
         break;
      case 'recommendations':
         payload = await xvideosToolkit(target, { ...options, action: 'recommendations', session });
         break;
      case 'search':
         payload = await xvideosToolkit(null, { ...options, action: 'search', query: target ?? '', session });
         break;
      case 'tag':
         payload = await xvideosToolkit(null, { ...options, action: 'tag', tag: target ?? '', session });
         break;
      case 'best':
         payload = await xvideosToolkit(null, { ...options, action: 'best', period: target, session });
         break;
      case 'download':
         payload = await xvideosToolkit(target, { ...options, action: 'download', session });
         delete payload.result.related;
         delete payload.result.streams?.hls?.playlist;
         break;
      case 'home':
      case 'new':
      default:
         payload = await session.home({ ...options, limit: options.limit });
         payload = {
            status: 200,
            success: true,
            message: MESSAGES.home,
            source: 'xvideos',
            mode: session.mode,
            result: payload,
         };
         break;
   }

   process.stdout.write(`${JSON.stringify(payload, null, 2)}\n`);
}

const isDirectRun =
   process.argv[1] &&
   path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url));

if (isDirectRun) {
   runCli().catch((error) => {
      process.stderr.write(
         `${JSON.stringify(
            {
               status: error.status ?? 500,
               success: false,
               source: 'xvideos',
               error: { code: error.code ?? 'XVIDEOS_FAILED', message: error.message },
            },
            null,
            2,
         )}\n`,
      );
      process.exitCode = 1;
   });
}
