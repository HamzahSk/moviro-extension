/**
 * Melolo toolkit — standalone, ESM, tanpa dependency.
 *
 * Scraper/klien untuk Melolo (https://www.melolo.com), short-drama app
 * ByteDance (com.worldance.drama). Referensi implementasi ini dipakai oleh
 * ekstensi CloudStream `Melolo`.
 *
 * Sumber data yang dipakai:
 *
 *   1. API resmi aplikasi (api.tmtreader.com) — hasil reverse APK (tanpa
 *      signing MetaSec untuk endpoint inti):
 *        GET  /i18n_novel/search/page/v1/?query=&offset=0&count=20
 *        GET  /i18n_novel/book/directory/info/v1/?book_id=
 *        POST /novel/player/video_model/v1/  (body JSON RPC)
 *
 *   2. Situs publik melolo.com (fallback/discovery web):
 *        GET  /sitemap/movie.xml
 *        GET  /api/series/getSeriesBySlug?language=id&series_slug=&pageType=play
 *
 * Stream dari API aplikasi adalah MP4 langsung (CDN melolostatic). URL
 * kualitas di dalam video_model ter-encode base64.
 *
 * Pemakaian:
 *
 *   import melolo, { searchMelolo, getDrama, getStream } from './melolo-toolkit.js';
 *
 *   const hasil = await searchMelolo('love', { offset: 0, count: 10 });
 *   const drama = await getDrama('7689370093171526661');
 *   const stream = await getStream(drama.episodes[0].videoId);
 *   console.log(stream.variants);
 *
 * CLI:
 *   node melolo-toolkit.js search "cinta"
 *   node melolo-toolkit.js detail <bookId>
 *   node melolo-toolkit.js stream <videoId>
 *   node melolo-toolkit.js sitemap
 */
import { fileURLToPath } from 'node:url';

const API_BASE = 'https://api.tmtreader.com';
const SITE_BASE = 'https://www.melolo.com';
const USER_AGENT_API = 'okhttp/4.12.0';
const USER_AGENT_WEB =
  'Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 ' +
  '(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36';
const DEFAULT_TIMEOUT_MS = 30_000;
const DEFAULT_APP_ID = '645713';
const DEFAULT_VERSION_NAME = '5.1.8';
const DEFAULT_DEVICE_ID = '7268586056781432322';

export class MeloloError extends Error {
  /**
   * @param {string} message
   * @param {{ code?: string|number|null, status?: number|null, details?: unknown, cause?: unknown }} [options]
   */
  constructor(message, options = {}) {
    super(message, options.cause ? { cause: options.cause } : undefined);
    this.name = 'MeloloError';
    this.code = options.code ?? 'MELOLO_FAILED';
    this.status = options.status ?? null;
    this.details = options.details ?? null;
  }
}

function isObject(value) {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function asString(value) {
  if (typeof value === 'string') {
    const t = value.trim();
    return t || undefined;
  }
  if (typeof value === 'number' && Number.isFinite(value)) {
    // preserve integer ids
    if (Number.isInteger(value)) return String(value);
    return String(value);
  }
  return undefined;
}

function asInt(value) {
  if (typeof value === 'number' && Number.isFinite(value)) return Math.trunc(value);
  if (typeof value === 'string' && value.trim()) {
    const n = Number(value);
    return Number.isFinite(n) ? Math.trunc(n) : undefined;
  }
  return undefined;
}

function asBool(value) {
  if (typeof value === 'boolean') return value;
  if (typeof value === 'number') return value !== 0;
  if (typeof value === 'string') {
    const t = value.trim().toLowerCase();
    if (t === 'true' || t === '1') return true;
    if (t === 'false' || t === '0') return false;
  }
  return undefined;
}

function buildUrl(base, path, params = {}) {
  const url = new URL(path, base);
  for (const [k, v] of Object.entries(params)) {
    if (v === undefined || v === null || v === '') continue;
    url.searchParams.set(k, String(v));
  }
  return url.toString();
}

async function fetchJson(url, options = {}) {
  const {
    method = 'GET',
    headers = {},
    body,
    timeoutMs = DEFAULT_TIMEOUT_MS,
  } = options;

  const res = await fetch(url, {
    method,
    headers,
    body,
    signal: AbortSignal.timeout(timeoutMs),
  });

  const text = await res.text().catch(() => '');
  if (!res.ok) {
    throw new MeloloError(`HTTP ${res.status} untuk ${url}`, {
      code: 'HTTP_ERROR',
      status: res.status,
      details: text.slice(0, 500),
    });
  }

  try {
    return JSON.parse(text);
  } catch (cause) {
    throw new MeloloError(`Respons bukan JSON valid dari ${url}`, {
      code: 'INVALID_JSON',
      status: res.status,
      details: text.slice(0, 500),
      cause,
    });
  }
}

export function commonParams(options = {}) {
  return {
    app_id: options.appId ?? DEFAULT_APP_ID,
    version_name: options.versionName ?? DEFAULT_VERSION_NAME,
    device_id: options.deviceId ?? DEFAULT_DEVICE_ID,
  };
}

export async function apiGet(path, extra = {}, options = {}) {
  const url = buildUrl(options.apiBase ?? API_BASE, path, {
    ...commonParams(options),
    ...extra,
  });
  const json = await fetchJson(url, {
    method: 'GET',
    headers: {
      'user-agent': USER_AGENT_API,
      accept: 'application/json',
      ...(options.headers || {}),
    },
    timeoutMs: options.timeoutMs,
  });
  assertApiOk(json, path);
  return json;
}

export async function apiPost(path, body, extra = {}, options = {}) {
  const url = buildUrl(options.apiBase ?? API_BASE, path, {
    ...commonParams(options),
    ...extra,
  });
  const json = await fetchJson(url, {
    method: 'POST',
    headers: {
      'user-agent': USER_AGENT_API,
      accept: 'application/json',
      'content-type': 'application/json',
      ...(options.headers || {}),
    },
    body: JSON.stringify(body),
    timeoutMs: options.timeoutMs,
  });
  assertApiOk(json, path);
  return json;
}

function assertApiOk(json, path) {
  if (!isObject(json)) return;
  const code = asInt(json.code);
  if (code !== undefined && code !== 0) {
    const message = asString(json.message) ?? `code ${code}`;
    throw new MeloloError(`Melolo API ${path}: ${message}`, {
      code,
      details: json,
    });
  }
}

function normalizeBook(raw) {
  if (!isObject(raw)) return null;
  const id = asString(raw.book_id) ?? asString(raw.series_id) ?? asString(raw.id);
  const title = asString(raw.book_name) ?? asString(raw.series_name) ?? asString(raw.title);
  if (!id || !title) return null;

  const cover = asString(raw.thumb_url) ?? asString(raw.cover) ?? asString(raw.series_cover) ?? null;
  const genre = raw.genre;
  const tags = Array.isArray(genre)
    ? genre.map(asString).filter(Boolean)
    : typeof genre === 'string' && !/^\d+$/.test(genre.trim())
      ? [genre.trim()]
      : [];

  return {
    id,
    title,
    author: asString(raw.author) ?? null,
    cover,
    abstract: asString(raw.abstract) ?? asString(raw.sub_abstract) ?? null,
    episodeCount: asInt(raw.serial_count) ?? asInt(raw.episode_count) ?? null,
    language: asString(raw.language) ?? asString(raw.original_language) ?? null,
    tags,
    raw,
  };
}

function extractBooksFromSearchData(data) {
  if (!isObject(data)) return [];
  const searchData = Array.isArray(data.search_data) ? data.search_data : null;
  const out = [];

  if (searchData) {
    for (const group of searchData) {
      if (!isObject(group)) continue;
      const books = Array.isArray(group.books) ? group.books : null;
      if (books) {
        for (const b of books) {
          const book = normalizeBook(b);
          if (book) out.push(book);
        }
        continue;
      }
      // sometimes the item itself is a book
      const direct = normalizeBook(group);
      if (direct) out.push(direct);
    }
  }

  // fallback: data.books
  if (out.length === 0 && Array.isArray(data.books)) {
    for (const b of data.books) {
      const book = normalizeBook(b);
      if (book) out.push(book);
    }
  }

  return out;
}

export async function searchMelolo(query, options = {}) {
  if (!query || !String(query).trim()) {
    throw new MeloloError('Query pencarian kosong', { code: 'INVALID_QUERY' });
  }
  const offset = options.offset ?? 0;
  const count = options.count ?? options.limit ?? 20;

  const json = await apiGet(
    '/i18n_novel/search/page/v1/',
    {
      query: String(query).trim(),
      offset: String(offset),
      count: String(count),
    },
    options,
  );

  const data = isObject(json.data) ? json.data : {};
  const books = extractBooksFromSearchData(data);
  const hasMore = asBool(data.has_more) ?? asBool(data.hasMore) ?? books.length >= count;
  const nextOffset = asInt(data.next_offset) ?? asInt(data.nextOffset) ?? (offset + count);

  return {
    query: String(query).trim(),
    offset,
    count,
    hasMore,
    nextOffset,
    items: books,
  };
}

export function directoryItems(directoryData) {
  const data = isObject(directoryData?.data) ? directoryData.data : isObject(directoryData) ? directoryData : {};
  const itemIds = [];
  const paidIds = new Set();

  const itemList = Array.isArray(data.item_list) ? data.item_list : [];
  for (const item of itemList) {
    const id = asString(item);
    if (id) itemIds.push(id);
  }

  const paidList = Array.isArray(data.item_paid_info_list) ? data.item_paid_info_list : [];
  for (const p of paidList) {
    if (!isObject(p)) continue;
    const paid = asBool(p.is_paid);
    const id = asString(p.item_id);
    if (paid && id) paidIds.add(id);
  }

  const paidSet = Array.isArray(data.paid_item_id_set) ? data.paid_item_id_set : [];
  for (const p of paidSet) {
    const id = asString(p);
    if (id) paidIds.add(id);
  }

  return { itemIds, paidIds };
}

export async function getDrama(bookId, options = {}) {
  const id = asString(bookId);
  if (!id) throw new MeloloError('bookId tidak valid', { code: 'INVALID_BOOK_ID' });

  const json = await apiGet(
    '/i18n_novel/book/directory/info/v1/',
    { book_id: id },
    options,
  );

  const data = isObject(json.data) ? json.data : {};
  const bookInfo = isObject(data.book_info) ? normalizeBook(data.book_info) : null;
  const { itemIds, paidIds } = directoryItems(data);

  const episodes = itemIds.map((videoId, index) => ({
    index: index + 1,
    episode: index + 1,
    videoId,
    locked: paidIds.has(videoId),
  }));

  return {
    id,
    book: bookInfo,
    title: bookInfo?.title ?? null,
    cover: bookInfo?.cover ?? null,
    abstract: bookInfo?.abstract ?? null,
    episodeCount: episodes.length || bookInfo?.episodeCount || null,
    episodes,
    raw: options.includeRaw ? json : undefined,
  };
}

export function decodeBase64Url(value) {
  const s = asString(value);
  if (!s) return null;
  if (s.startsWith('http://') || s.startsWith('https://')) return s;
  try {
    const decoded = Buffer.from(s, 'base64').toString('utf8').trim();
    if (decoded.startsWith('http://') || decoded.startsWith('https://')) return decoded;
  } catch {
    // ignore
  }
  return null;
}

export function parseVideoModel(videoModelInput) {
  let model = videoModelInput;
  if (typeof model === 'string') {
    const trimmed = model.trim();
    if (!trimmed) return { variants: [] };
    try {
      model = JSON.parse(trimmed);
    } catch {
      return { variants: [] };
    }
  }

  if (!isObject(model)) return { variants: [] };

  const videoList = isObject(model.video_list) ? model.video_list : {};
  const variants = [];

  for (const [key, rawVariant] of Object.entries(videoList)) {
    if (!isObject(rawVariant)) continue;
    const url = decodeBase64Url(rawVariant.main_url)
      ?? decodeBase64Url(rawVariant.backup_url_1)
      ?? decodeBase64Url(rawVariant.backup_url);
    if (!url) continue;

    variants.push({
      key,
      definition: asString(rawVariant.definition) ?? null,
      quality: asString(rawVariant.definition) ?? null,
      height: asInt(rawVariant.vheight) ?? asInt(rawVariant.quality) ?? null,
      width: asInt(rawVariant.vwidth) ?? asInt(rawVariant.vreal) ?? null,
      bitrate: asInt(rawVariant.bitrate) ?? null,
      codec: asString(rawVariant.codec_type) ?? asString(rawVariant.codec) ?? null,
      url,
      backupUrl: decodeBase64Url(rawVariant.backup_url_1) ?? decodeBase64Url(rawVariant.backup_url) ?? null,
    });
  }

  // Sort best quality first
  variants.sort((a, b) => (b.height ?? 0) - (a.height ?? 0) || (b.bitrate ?? 0) - (a.bitrate ?? 0));

  // Deduplicate by URL (keep highest quality entry)
  const seen = new Set();
  const unique = [];
  for (const v of variants) {
    if (seen.has(v.url)) continue;
    seen.add(v.url);
    unique.push(v);
  }

  return {
    duration: typeof model.video_duration === 'number' ? model.video_duration : asInt(model.video_duration) ?? null,
    poster: asString(model.poster_url) ?? null,
    variants: unique,
  };
}

/**
 * Ambil stream untuk satu episode (video_id/item_id).
 *
 * @param {string|number} videoId
 * @param {object} [options]
 * @param {'best'|'worst'|string|number} [options.quality] - 'best', 'worst', '720p', 720, dst.
 */
export async function getStream(videoId, options = {}) {
  const id = asString(videoId);
  if (!id) throw new MeloloError('videoId tidak valid', { code: 'INVALID_VIDEO_ID' });

  const body = {
    video_id: id,
    biz_param: {
      video_platform: 1024,
      need_all_video_definition: true,
      use_os_player: false,
      video_id_type: 0,
      caller_scene: 'series',
    },
  };

  const json = await apiPost('/novel/player/video_model/v1/', body, {}, options);
  const data = isObject(json.data) ? json.data : {};
  const parsed = parseVideoModel(data.video_model);

  const selected = pickVariant(parsed.variants, options.quality ?? 'best');

  return {
    videoId: id,
    duration: parsed.duration,
    poster: parsed.poster,
    selected,
    variants: parsed.variants,
    expireTime: asInt(data.expire_time) ?? null,
    raw: options.includeRaw ? json : undefined,
  };
}

function pickVariant(variants, quality) {
  if (!variants || variants.length === 0) return null;
  if (quality === 'worst') return variants[variants.length - 1];

  if (quality === 'best' || quality === undefined || quality === null) {
    return variants[0];
  }

  // numeric height or string like "720p"
  const wanted = typeof quality === 'number'
    ? quality
    : asInt(String(quality).replace(/p$/i, ''));

  if (wanted) {
    // exact or closest
    let best = variants[0];
    let bestDist = Math.abs((best.height ?? 0) - wanted);
    for (const v of variants) {
      const dist = Math.abs((v.height ?? 0) - wanted);
      if (dist < bestDist) {
        best = v;
        bestDist = dist;
      }
    }
    return best;
  }

  return variants[0];
}

// ---------------------------------------------------------------------------
// Web scrape (melolo.com) — fallback / discovery
// ---------------------------------------------------------------------------

export async function fetchSitemapSlugs(options = {}) {
  const sitemapUrl = options.sitemapUrl ?? `${SITE_BASE}/sitemap/movie.xml`;
  const res = await fetch(sitemapUrl, {
    headers: {
      'user-agent': USER_AGENT_WEB,
      accept: 'application/xml,text/xml,*/*',
    },
    signal: AbortSignal.timeout(options.timeoutMs ?? DEFAULT_TIMEOUT_MS),
  });
  if (!res.ok) {
    throw new MeloloError(`Gagal mengambil sitemap: HTTP ${res.status}`, {
      code: 'HTTP_ERROR',
      status: res.status,
    });
  }
  const xml = await res.text();
  const slugs = [];
  const seen = new Set();
  const re = /<loc>([^<]+)<\/loc>/g;
  let m;
  while ((m = re.exec(xml)) !== null) {
    const loc = m[1].trim();
    const match = loc.match(/\/dramas\/([a-z0-9-]+)\/?$/i);
    if (!match) continue;
    const slug = match[1];
    if (seen.has(slug)) continue;
    seen.add(slug);
    slugs.push(slug);
  }
  return slugs;
}

export async function fetchSeriesBySlug(slug, options = {}) {
  const clean = String(slug || '').trim().replace(/^\/+|\/+$/g, '');
  if (!clean) throw new MeloloError('Slug kosong', { code: 'INVALID_SLUG' });

  const language = options.language ?? 'id';
  const refresh = `${Date.now()}-${Math.random()}`;
  const url = buildUrl(options.siteBase ?? SITE_BASE, '/api/series/getSeriesBySlug', {
    language,
    series_slug: clean,
    pageType: 'play',
    _refresh: refresh,
    ...(options.episodeId ? { episode_id: String(options.episodeId) } : {}),
  });

  const json = await fetchJson(url, {
    headers: {
      'user-agent': USER_AGENT_WEB,
      referer: `${options.siteBase ?? SITE_BASE}/`,
      accept: 'application/json',
    },
    timeoutMs: options.timeoutMs,
  });

  const data = isObject(json) ? json.data : null;
  const series = Array.isArray(data) ? data[0] : isObject(data) ? data : null;
  if (!isObject(series)) {
    throw new MeloloError(`Series tidak ditemukan untuk slug: ${clean}`, {
      code: 'NOT_FOUND',
      details: json,
    });
  }

  const episodesRaw = Array.isArray(series.episode_list) ? series.episode_list : [];
  const episodes = episodesRaw.map((ep, i) => {
    if (!isObject(ep)) return null;
    const episodeId = asInt(ep.episode_id) ?? asInt(ep.vid) ?? (i + 1);
    return {
      index: i + 1,
      episode: episodeId,
      episodeId,
      url: asString(ep.url) ?? asString(ep.main_url) ?? null,
      cover: asString(ep.cover) ?? asString(ep.poster) ?? null,
      duration: asInt(ep.duration) ?? null,
      locked: asBool(ep.lock) ?? asBool(ep.is_locked) ?? false,
      raw: options.includeRaw ? ep : undefined,
    };
  }).filter(Boolean);

  return {
    slug: clean,
    seriesId: asString(series.series_id) ?? asString(series.book_id) ?? null,
    title: asString(series.series_name) ?? asString(series.title) ?? asString(series.book_name) ?? clean,
    cover: asString(series.series_cover) ?? asString(series.cover) ?? asString(series.thumb_url) ?? null,
    abstract: asString(series.series_intro) ?? asString(series.abstract) ?? asString(series.description) ?? null,
    episodeCount: episodes.length || asInt(series.episode_count) || null,
    episodes,
    raw: options.includeRaw ? json : undefined,
  };
}

/**
 * Ambil URL stream dari web melolo.com untuk satu episode.
 * Berguna sebagai fallback jika stream API aplikasi tidak tersedia.
 */
export async function getWebStream(slug, episodeId, options = {}) {
  const series = await fetchSeriesBySlug(slug, { ...options, episodeId });
  const ep = series.episodes.find((e) => String(e.episode) === String(episodeId) || String(e.episodeId) === String(episodeId));
  if (!ep) {
    throw new MeloloError(`Episode ${episodeId} tidak ditemukan untuk slug ${slug}`, {
      code: 'EPISODE_NOT_FOUND',
    });
  }
  if (!ep.url) {
    throw new MeloloError(`URL stream kosong untuk episode ${episodeId} (${slug})`, {
      code: 'NO_STREAM_URL',
      details: ep,
    });
  }
  return {
    slug: series.slug,
    title: series.title,
    episode: ep.episode,
    url: ep.url,
    cover: ep.cover ?? series.cover,
    duration: ep.duration,
  };
}

/**
 * Convenience wrapper.
 *
 * @param {string} input - query, bookId, videoId, slug, atau URL
 * @param {object} [options]
 * @param {'search'|'detail'|'stream'|'web'|'sitemap'} [options.action]
 */
export default async function melolo(input, options = {}) {
  const action = options.action ?? 'search';

  switch (action) {
    case 'search':
      return searchMelolo(input, options);
    case 'detail':
    case 'drama':
    case 'book':
      return getDrama(input, options);
    case 'stream':
    case 'video':
      return getStream(input, options);
    case 'web':
    case 'slug':
      return fetchSeriesBySlug(input, options);
    case 'web-stream':
      return getWebStream(options.slug ?? input, options.episode ?? options.episodeId ?? 1, options);
    case 'sitemap':
      return fetchSitemapSlugs(options);
    default:
      throw new MeloloError(`Action tidak dikenal: ${action}`, { code: 'INVALID_ACTION' });
  }
}

// ---------------------------------------------------------------------------
// CLI
// ---------------------------------------------------------------------------

function printUsage() {
  console.log(`Melolo toolkit

Usage:
  node melolo-toolkit.js search <query> [--offset N] [--count N]
  node melolo-toolkit.js detail <bookId>
  node melolo-toolkit.js stream <videoId> [--quality 720p]
  node melolo-toolkit.js sitemap [--limit N]
  node melolo-toolkit.js web <slug> [--lang id]
  node melolo-toolkit.js web-stream <slug> <episode>

Examples:
  node melolo-toolkit.js search "cinta"
  node melolo-toolkit.js detail 7689370093171526661
  node melolo-toolkit.js stream 7689370562480573445 --quality best
`);
}

function getArg(args, name) {
  const idx = args.indexOf(name);
  if (idx === -1) return undefined;
  return args[idx + 1];
}

async function runCli(argv) {
  const [command, ...rest] = argv;
  if (!command || command === '-h' || command === '--help' || command === 'help') {
    printUsage();
    return;
  }

  if (command === 'search') {
    const query = rest.find((a) => !a.startsWith('--'));
    if (!query) throw new MeloloError('Query diperlukan. Contoh: search "cinta"', { code: 'INVALID_QUERY' });
    const offset = asInt(getArg(rest, '--offset')) ?? 0;
    const count = asInt(getArg(rest, '--count')) ?? asInt(getArg(rest, '--limit')) ?? 20;
    const result = await searchMelolo(query, { offset, count });
    console.log(JSON.stringify(result, null, 2));
    return;
  }

  if (command === 'detail' || command === 'drama' || command === 'book') {
    const bookId = rest.find((a) => !a.startsWith('--'));
    if (!bookId) throw new MeloloError('bookId diperlukan.', { code: 'INVALID_BOOK_ID' });
    const result = await getDrama(bookId);
    console.log(JSON.stringify(result, null, 2));
    return;
  }

  if (command === 'stream' || command === 'video') {
    const videoId = rest.find((a) => !a.startsWith('--'));
    if (!videoId) throw new MeloloError('videoId diperlukan.', { code: 'INVALID_VIDEO_ID' });
    const quality = getArg(rest, '--quality') ?? 'best';
    const result = await getStream(videoId, { quality });
    console.log(JSON.stringify(result, null, 2));
    return;
  }

  if (command === 'sitemap') {
    const limit = asInt(getArg(rest, '--limit'));
    const slugs = await fetchSitemapSlugs();
    const out = limit ? slugs.slice(0, limit) : slugs;
    console.log(JSON.stringify({ count: out.length, slugs: out }, null, 2));
    return;
  }

  if (command === 'web' || command === 'slug') {
    const slug = rest.find((a) => !a.startsWith('--'));
    if (!slug) throw new MeloloError('Slug diperlukan.', { code: 'INVALID_SLUG' });
    const language = getArg(rest, '--lang') ?? getArg(rest, '--language') ?? 'id';
    const result = await fetchSeriesBySlug(slug, { language });
    console.log(JSON.stringify(result, null, 2));
    return;
  }

  if (command === 'web-stream') {
    const positional = rest.filter((a) => !a.startsWith('--'));
    const slug = positional[0];
    const episode = positional[1] ?? '1';
    if (!slug) throw new MeloloError('Slug dan episode diperlukan.', { code: 'INVALID_INPUT' });
    const result = await getWebStream(slug, episode, { language: getArg(rest, '--lang') ?? 'id' });
    console.log(JSON.stringify(result, null, 2));
    return;
  }

  throw new MeloloError(`Perintah tidak dikenal: ${command}`, { code: 'UNKNOWN_COMMAND' });
}

const isMain = (() => {
  try {
    const self = fileURLToPath(import.meta.url);
    const arg = process.argv[1];
    return !!arg && (self === arg);
  } catch {
    return false;
  }
})();

if (isMain) {
  runCli(process.argv.slice(2)).catch((err) => {
    const message = err instanceof Error ? err.message : String(err);
    console.error(message);
    if (err && typeof err === 'object' && 'details' in err && err.details) {
      console.error(JSON.stringify(err.details, null, 2));
    }
    process.exit(1);
  });
}
