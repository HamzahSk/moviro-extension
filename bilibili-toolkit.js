
import { mkdir, open, rm } from 'node:fs/promises';
import path from 'node:path';
import { Readable, Transform } from 'node:stream';
import { pipeline } from 'node:stream/promises';

const SITE_URL = 'https://www.bilibili.tv';
const API_BASE = 'https://api.bilibili.tv/intl/gateway/web';
const SPI_URL = 'https://api.bilibili.com/x/frontend/finger/spi';
const USER_AGENT =
  'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) ' +
  'Chrome/131.0.0.0 Safari/537.36';
const DEFAULT_TIMEOUT_MS = 30_000;
const DEFAULT_DOWNLOAD_TIMEOUT_MS = 120_000;
const DEFAULT_MAX_DOWNLOAD_BYTES = 1024 * 1024 * 1024;

const LOCALES = Object.freeze({
  id: 'id_ID',
  en: 'en_US',
  th: 'th_TH',
  vi: 'vi_VN',
  ms: 'ms_MY',
  km: 'km_KH',
  my: 'my_MM',
  zh: 'zh_CN',
  ja: 'ja_JP',
  ko: 'ko_KR',
  ar: 'ar_SA',
  pt: 'pt_BR',
  es: 'es_ES',
  ru: 'ru_RU',
  tr: 'tr_TR',
  de: 'de_DE',
  fr: 'fr_FR',
  hi: 'hi_IN',
  tl: 'en_US',
});

const QUALITY_LABELS = Object.freeze({
  5: '144P',
  6: '240P',
  16: '360P',
  32: '480P',
  64: '720P',
  74: '720P60',
  80: '1080P',
  112: '1080P+',
  116: '1080P60',
  120: '4K',
  125: 'HDR',
  126: 'Dolby Vision',
  127: '8K',
});

const AUDIO_QUALITY_LABELS = Object.freeze({
  30216: '64K',
  30232: '132K',
  30280: '192K',
  30250: 'Dolby Atmos',
  30251: 'Hi-Res',
});

const CODEC_FAMILIES = Object.freeze({
  7: 'AVC',
  12: 'HEVC',
  13: 'AV1',
  8: 'AVC',
});

const RETRYABLE_STATUSES = new Set([408, 425, 429, 500, 502, 503, 504, 520, 522]);

export class BilibiliTvError extends Error {
  /**
   * @param {string} message
   * @param {{ code?: string, status?: number|null, details?: unknown, cause?: unknown }} [options]
   */
  constructor(message, options = {}) {
    super(message, options.cause ? { cause: options.cause } : undefined);
    this.name = 'BilibiliTvError';
    this.code = options.code ?? 'BILIBILI_TV_FAILED';
    this.status = options.status ?? null;
    this.details = options.details ?? null;
  }

  toJSON() {
    return { name: this.name, code: this.code, status: this.status, message: this.message };
  }
}

function normalizeLocale(value) {
  const text = String(value ?? '').trim();
  if (!text) return 'id_ID';
  if (/^[a-z]{2}_[A-Z]{2}$/.test(text)) return text;
  const key = text.toLowerCase().replace('-', '_').split('_')[0];
  return LOCALES[key] || `${key}_${key.toUpperCase()}`;
}

function localeFromPath(pathname) {
  const first = pathname.split('/').filter(Boolean)[0];
  return first && LOCALES[first.toLowerCase()] ? first.toLowerCase() : 'id';
}

function cleanTrailingPunctuation(value) {
  return value.replace(/[)\]}>.,;:!?'"`]+$/, '');
}

/**
 * Terima URL bilibili.tv / biliintl.com (termasuk yang ditempel di tengah teks)
 * dan tentukan aksi yang sesuai.
 *
 * @param {unknown} value
 * @returns {{ action: string, url: string|null, season_id: string|null, ep_id: string|null, aid: string|null, keyword: string|null, locale: string }}
 */
export function parseBilibiliTvUrl(value) {
  const text = String(value ?? '').trim();
  if (!text) {
    throw new BilibiliTvError('URL Bilibili.tv tidak boleh kosong', { code: 'BILIBILI_TV_BAD_INPUT' });
  }

  const embedded = text.match(/https?:\/\/[^\s<>"']+/i);
  let candidate = cleanTrailingPunctuation(embedded ? embedded[0] : text);
  if (!/^[a-z][a-z\d+.-]*:\/\//i.test(candidate) && /^(?:www\.)?(?:bilibili\.tv|biliintl\.com)(?:\/|$)/i.test(candidate)) {
    candidate = `https://${candidate}`;
  }

  let url;
  try {
    url = new URL(candidate);
  } catch {
    throw new BilibiliTvError('URL Bilibili.tv tidak valid', { code: 'BILIBILI_TV_BAD_INPUT' });
  }

  const host = url.hostname.toLowerCase().replace(/\.$/, '');
  if (
    !['http:', 'https:'].includes(url.protocol) ||
    !(host === 'bilibili.tv' || host.endsWith('.bilibili.tv') || host === 'biliintl.com' || host.endsWith('.biliintl.com'))
  ) {
    throw new BilibiliTvError('URL harus mengarah ke bilibili.tv atau biliintl.com', {
      code: 'BILIBILI_TV_BAD_INPUT',
    });
  }

  const parts = url.pathname.split('/').filter(Boolean);
  const locale = localeFromPath(url.pathname);
  const segments = parts[0] && LOCALES[parts[0].toLowerCase()] ? parts.slice(1) : parts;
  const [head, second] = segments;
  const epFromQuery = url.searchParams.get('ep_id') || url.searchParams.get('epId') || url.searchParams.get('ep');

  if (!head) {
    return { action: 'home', url: url.href, season_id: null, ep_id: null, aid: null, keyword: null, locale };
  }
  if (head === 'play' && second) {
    return {
      action: epFromQuery ? 'episode' : 'media',
      url: url.href,
      season_id: second,
      ep_id: epFromQuery || null,
      aid: null,
      keyword: null,
      locale,
    };
  }
  if (head === 'media' && second) {
    return { action: 'media', url: url.href, season_id: second, ep_id: epFromQuery || null, aid: null, keyword: null, locale };
  }
  if (head === 'video' && second) {
    return { action: 'video', url: url.href, season_id: null, ep_id: null, aid: second, keyword: null, locale };
  }
  if (head === 'search' || head === 'search-result') {
    const keyword = url.searchParams.get('q') || url.searchParams.get('keyword') || url.searchParams.get('search');
    return { action: 'search', url: url.href, season_id: null, ep_id: null, aid: null, keyword, locale };
  }
  if (head === 'anime' || head === 'short-drama' || head === 'trending' || head === 'category') {
    return { action: 'anime', url: url.href, season_id: null, ep_id: null, aid: null, keyword: null, locale };
  }
  const keyword = url.searchParams.get('keyword') || url.searchParams.get('q');
  return {
    action: keyword ? 'search' : 'home',
    url: url.href,
    season_id: null,
    ep_id: null,
    aid: null,
    keyword,
    locale,
  };
}

export function qualityLabel(quality) {
  const key = Number(quality);
  return QUALITY_LABELS[key] || (Number.isFinite(key) ? `${key}` : 'unknown');
}

function normalizeUrl(value) {
  if (typeof value !== 'string' || !value) return null;
  if (value.startsWith('//')) return `https:${value}`;
  return value;
}

function normalizeUrlList(value) {
  const list = Array.isArray(value) ? value : value ? [value] : [];
  return list.map(normalizeUrl).filter(Boolean);
}

function round(value, digits = 3) {
  if (!Number.isFinite(value)) return null;
  return Number(value.toFixed(digits));
}

function parseFrameRate(value) {
  const text = String(value ?? '');
  if (!text) return null;
  const ratio = text.match(/^(\d+)\/(\d+)$/);
  if (ratio) {
    const denominator = Number(ratio[2]);
    return denominator > 0 ? round(Number(ratio[1]) / denominator, 2) : null;
  }
  const numeric = Number(text);
  return Number.isFinite(numeric) ? round(numeric, 2) : null;
}

function bytesHuman(bytes) {
  const size = Number(bytes);
  if (!Number.isFinite(size) || size < 0) return null;
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let value = size;
  let index = 0;
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024;
    index += 1;
  }
  return `${String(round(value, 1)).replace(/\.0$/, '')} ${units[index]}`;
}

function codecFamilyOf(resource) {
  const id = Number(resource.codec_id);
  if (CODEC_FAMILIES[id]) return CODEC_FAMILIES[id];
  const codecs = String(resource.codecs || '').toLowerCase();
  if (codecs.startsWith('hev1') || codecs.startsWith('hvc1')) return 'HEVC';
  if (codecs.startsWith('av01')) return 'AV1';
  if (codecs.startsWith('avc1')) return 'AVC';
  if (codecs.startsWith('mp4a')) return 'AAC';
  return codecs || null;
}

function decodeSegmentBase(value) {
  if (!value || typeof value !== 'object') return null;
  const range = String(value.range || '').match(/^(\d+)-(\d+)$/);
  const indexRange = String(value.index_range || value.indexRange || '').match(/^(\d+)-(\d+)$/);
  return {
    range: value.range || null,
    index_range: value.index_range || value.indexRange || null,
    range_bytes: range ? { start: Number(range[1]), end: Number(range[2]) } : null,
    index_range_bytes: indexRange ? { start: Number(indexRange[1]), end: Number(indexRange[2]) } : null,
    initialization: value.Initialization || value.initialization || null,
  };
}

/**
 * Terjemahkan satu resource stream (video/audio) menjadi descriptor siap pakai.
 * URL kosong berarti stream terkunci (premium/region) - bukan gagal decode.
 */
function decodeResource(resource, extra = {}) {
  const url = normalizeUrl(resource.url);
  const backups = normalizeUrlList(resource.backup_url ?? resource.backupUrl);
  const quality = Number(resource.quality ?? extra.quality ?? 0);
  const width = Number(resource.width) || null;
  const height = Number(resource.height) || null;
  const bandwidth = Number(resource.bandwidth) || null;
  const size = Number(resource.size) || null;
  const duration = Number(resource.duration) || null;

  return {
    quality,
    quality_label: extra.quality_label || qualityLabel(quality),
    width,
    height,
    resolution: width && height ? `${width}x${height}` : null,
    codec_id: Number(resource.codec_id) || null,
    codec: resource.codecs || extra.codecs || null,
    codec_family: codecFamilyOf(resource),
    frame_rate: resource.frame_rate || null,
    fps: parseFrameRate(resource.frame_rate),
    bandwidth,
    bandwidth_kbps: bandwidth ? round(bandwidth / 1000, 1) : null,
    size,
    size_human: bytesHuman(size),
    duration_ms: duration,
    duration_seconds: duration ? round(duration / 1000, 2) : null,
    mime_type: resource.mime_type || extra.mime_type || null,
    sar: resource.sar || null,
    start_with_sap: Boolean(resource.start_with_sap),
    container: resource.container ?? null,
    available: Boolean(url),
    locked: !url,
    lock_reason: url ? null : extra.lock_reason || 'premium_or_region',
    url,
    backup_urls: backups,
    segment_base: decodeSegmentBase(resource.segment_base || resource.segmentBase),
    resource_id: resource.id || null,
    ...(extra.audio_quality ? { audio_quality: Number(extra.audio_quality) } : {}),
  };
}

/**
 * Decode respons `playurl` (data mentah, `data.playurl`, atau envelope scraper)
 * menjadi daftar stream video/audio yang sudah dinormalisasi.
 *
 * @param {unknown} input
 * @param {{ preferQuality?: number|string, include_raw?: boolean }} [options]
 */
export function decodeStream(input, options = {}) {
  const payload = input && typeof input === 'object' && 'playurl' in input && input.playurl ? input.playurl : input;
  if (!payload || typeof payload !== 'object' || (!payload.video && !payload.audio_resource && !payload.durl)) {
    throw new BilibiliTvError('Data playurl tidak berisi stream yang bisa di-decode', {
      code: 'BILIBILI_TV_BAD_STREAM',
      details: payload ?? null,
    });
  }

  const videos = (Array.isArray(payload.video) ? payload.video : [])
    .map((entry) => {
      const resource = entry.video_resource || entry;
      return decodeResource(resource, {
        quality_label: entry.stream_info?.desc_words || qualityLabel(resource.quality),
        audio_quality: entry.audio_quality,
      });
    })
    .filter((stream, index, list) => list.findIndex((item) => item.resource_id === stream.resource_id && item.quality === stream.quality) === index)
    .sort((a, b) => (b.height || 0) - (a.height || 0) || (b.bandwidth || 0) - (a.bandwidth || 0));

  const audioSource = Array.isArray(payload.audio_resource)
    ? payload.audio_resource
    : Array.isArray(payload.audio)
      ? payload.audio
      : [];
  const audios = audioSource
    .map((entry) => decodeResource(entry.video_resource || entry, { quality_label: AUDIO_QUALITY_LABELS[entry.quality] }))
    .filter((stream, index, list) => list.findIndex((item) => item.resource_id === stream.resource_id) === index)
    .sort((a, b) => (b.bandwidth || 0) - (a.bandwidth || 0));

  const durl = (Array.isArray(payload.durl) ? payload.durl : []).map((segment, index) => ({
    order: segment.order ?? index + 1,
    length_ms: Number(segment.length) || null,
    size: Number(segment.size) || null,
    size_human: bytesHuman(segment.size),
    url: normalizeUrl(segment.url),
    backup_urls: normalizeUrlList(segment.backup_url),
  }));

  const availableVideos = videos.filter((stream) => stream.available);
  const requested = Number(options.preferQuality ?? payload.quality ?? 0);
  const preferred = availableVideos.find((stream) => stream.quality === requested);
  const best = preferred || availableVideos[0] || null;
  const bestAudio =
    (best && audios.find((stream) => stream.quality === Number(best.audio_quality))) || audios[0] || null;

  const qualities = [...new Map(
    videos.map((stream) => [
      stream.quality,
      {
        quality: stream.quality,
        label: stream.quality_label,
        available: videos.some((item) => item.quality === stream.quality && item.available),
        heights: [...new Set(videos.filter((item) => item.quality === stream.quality).map((item) => item.height).filter(Boolean))],
      },
    ]),
  ).values()];

  const durationMs = Number(payload.duration) || null;
  const expiresAt = Number(payload.expire_at) || null;
  const hasLocked = videos.some((stream) => stream.locked);

  return {
    quality: Number(payload.quality) || null,
    quality_label: qualityLabel(payload.quality),
    duration_ms: durationMs,
    duration_seconds: durationMs ? round(durationMs / 1000, 2) : null,
    expires_at: expiresAt,
    expires_at_iso: expiresAt ? new Date(expiresAt * 1000).toISOString() : null,
    videos,
    audios,
    durl,
    qualities,
    available_qualities: qualities.filter((item) => item.available).map((item) => item.quality),
    locked_qualities: hasLocked ? qualities.filter((item) => !item.available).map((item) => item.quality) : [],
    best,
    best_audio: bestAudio,
    playback: {
      format: videos.length > 0 ? 'dash' : durl.length > 0 ? 'durl' : 'unknown',
      video_url: best?.url || durl[0]?.url || null,
      audio_url: bestAudio?.url || null,
      backup_urls: best?.backup_urls || [],
      merge_required: Boolean(best && bestAudio),
      merge_hint: best && bestAudio
        ? 'Video dan audio DASH terpisah. Gabungkan: ffmpeg -i video.m4s -i audio.m4s -c copy output.mp4'
        : null,
      watchable: Boolean(best?.url || durl[0]?.url),
    },
    ...(options.include_raw ? { raw: payload } : {}),
  };
}

function baseHeaders(ctx) {
  const cookie = [...ctx.cookies].map(([name, value]) => `${name}=${value}`).join('; ');
  return {
    'User-Agent': USER_AGENT,
    Accept: 'application/json, text/plain, */*',
    'Accept-Language': ctx.locale.replace('_', '-'),
    Referer: `${SITE_URL}/${ctx.language}`,
    Origin: SITE_URL,
    ...(cookie ? { Cookie: cookie } : {}),
  };
}

function abortSignal(signal, timeoutMs) {
  const timeout = Number(timeoutMs);
  const timeoutSignal = Number.isFinite(timeout) && timeout > 0 ? AbortSignal.timeout(timeout) : null;
  if (!timeoutSignal) return signal || undefined;
  if (!signal) return timeoutSignal;
  return typeof AbortSignal.any === 'function' ? AbortSignal.any([signal, timeoutSignal]) : signal;
}

function mapAuthor(value) {
  if (!value || typeof value !== 'object') return null;
  return {
    mid: value.mid ?? value.uploader?.mid ?? null,
    nickname: value.nickname ?? value.name ?? null,
    avatar: normalizeUrl(value.avatar) || null,
  };
}

function cardUrl(card) {
  if (card.season_id) return `${SITE_URL}/id/play/${card.season_id}`;
  if (card.aid) return `${SITE_URL}/id/video/${card.aid}`;
  return null;
}

/**
 * Normalisasi kartu beranda/pencarian/jelajah menjadi bentuk yang konsisten.
 */
export function mapCard(card) {
  if (!card || typeof card !== 'object') return null;
  const isOgv = typeof card.card_type === 'string' && card.card_type.startsWith('ogv')
    ? true
    : Boolean(card.season_id) && !card.aid;
  return {
    type: isOgv ? 'ogv' : 'ugc',
    card_type: card.card_type || card.type || null,
    title: card.title || null,
    cover: normalizeUrl(card.cover) || null,
    url: cardUrl(card),
    season_id: card.season_id ? String(card.season_id) : null,
    aid: card.aid ? String(card.aid) : null,
    episode_id: card.episode_id ? String(card.episode_id) : null,
    views: card.view || card.views || null,
    duration: card.duration || null,
    index_show: card.index_show || null,
    styles: (card.style_list || []).filter(Boolean),
    author: mapAuthor(card.author),
    corner_mark: card.corner_mark || null,
    rank: card.rank_info?.rank ?? null,
    is_finished: card.is_finished ?? null,
    raw: card,
  };
}

function mapSeason(season) {
  if (!season || typeof season !== 'object') return null;
  return {
    season_id: season.season_id ? String(season.season_id) : null,
    title: season.title || null,
    original_title: season.origin_name || null,
    alias: season.alias_name || null,
    type: season.season_type || null,
    type_id: season.season_type_enum ?? null,
    status: season.index_show || null,
    is_finished: season.is_finished ?? null,
    description: season.description || null,
    cover: normalizeUrl(season.vertical_cover) || null,
    horizontal_cover: normalizeUrl(season.horizontal_cover) || null,
    styles: (season.styles || []).map((style) => style.title).filter(Boolean),
    area: season.area_names || null,
    release_date: season.player_date || null,
    release_text: season.player_time || null,
    total_episodes: season.total_episodes_text || null,
    views: season.view || null,
    likes: season.like_count || null,
    is_favored: season.is_favored ?? null,
    pay_policy: season.pay_policy || null,
    premium: Number(season.pay_policy_enum) === 1,
    content_rating: season.content_rating ?? null,
    rating: season.ranking ?? null,
    actors: season.actors || null,
    directors: season.directors || null,
    writers: season.writers || null,
    performers: season.performers || null,
    staff: season.staff || null,
    first_episode: season.first_episode
      ? { episode_id: String(season.first_episode.episode_id), title: season.first_episode.title_display || null }
      : null,
    allow_download: season.allow_download ?? null,
    limit_areas: season.limit_areas || [],
    raw: season,
  };
}

function mapEpisode(episode, sectionTitle = null) {
  if (!episode || typeof episode !== 'object') return null;
  return {
    episode_id: episode.episode_id ? String(episode.episode_id) : null,
    title: episode.title_display || episode.short_title_display || null,
    short_title: episode.short_title_display || null,
    long_title: episode.long_title_display || null,
    cover: normalizeUrl(episode.cover) || null,
    publish_time: episode.publish_time || null,
    premium: Number(episode.limit) > 0,
    limit_text: episode.limit_text || null,
    corner_mark: episode.corner_mark || null,
    section: sectionTitle,
  };
}

function mapArchive(archive) {
  if (!archive || typeof archive !== 'object') return null;
  return {
    aid: archive.aid ? String(archive.aid) : null,
    title: archive.title || null,
    description: archive.desc || null,
    cover: normalizeUrl(archive.cover) || null,
    duration_ms: Number(archive.duration) || null,
    duration_seconds: Number(archive.duration) ? round(Number(archive.duration) / 1000, 2) : null,
    publish_date: archive.formatted_pub_date || archive.pub_date || null,
    uploader: archive.uploader
      ? {
          mid: archive.uploader.mid ?? null,
          name: archive.uploader.name || null,
          avatar: normalizeUrl(archive.uploader.avatar) || null,
          following: archive.uploader.following ?? null,
        }
      : null,
    stats: archive.stat
      ? {
          views: archive.stat.views || null,
          followers: archive.stat.followers || null,
          videos: archive.stat.arcs || null,
          fans: archive.stat.fans || null,
          likes: archive.stat.like_count || null,
        }
      : null,
    download_allowed: Number(archive.rights?.download) === 1,
    repost_notice: archive.repost_forbidden || null,
    raw: archive,
  };
}

function apiError(payload, status) {
  const code = payload?.code;
  const message = payload?.message || `Bilibili.tv mengembalikan HTTP ${status}`;
  const locked = Number(code) === 10015001 || /地区|region|copyright/i.test(message);
  return new BilibiliTvError(
    locked ? 'Konten dibatasi untuk region ini (copyright/region lock)' : message,
    {
      code: locked ? 'BILIBILI_TV_REGION_LOCKED' : 'BILIBILI_TV_API_ERROR',
      status,
      details: payload ?? null,
    },
  );
}

function isRetryable(error) {
  if (error?.status && RETRYABLE_STATUSES.has(error.status)) return true;
  return ['BILIBILI_TV_TIMEOUT', 'BILIBILI_TV_NETWORK_ERROR'].includes(error?.code);
}

function createSession(options) {
  const cookies = new Map();
  const language = String(options.locale || 'id').split('_')[0].toLowerCase() || 'id';
  const ctx = {
    cookies,
    locale: normalizeLocale(options.locale || 'id'),
    language,
    fetchImpl: options.fetchImpl || globalThis.fetch,
    timeoutMs: options.timeoutMs ?? DEFAULT_TIMEOUT_MS,
    retries: options.retries ?? 2,
    signal: options.signal,
  };
  let bootstrapped = null;

  async function rawRequest(url, init, label) {
    const signal = abortSignal(ctx.signal, ctx.timeoutMs);
    try {
      return await ctx.fetchImpl(url, { ...init, signal });
    } catch (error) {
      if (error?.name === 'AbortError' || error?.name === 'TimeoutError') {
        throw new BilibiliTvError(`Timeout ${ctx.timeoutMs}ms: ${label}`, {
          code: 'BILIBILI_TV_TIMEOUT',
          cause: error,
        });
      }
      if (error instanceof BilibiliTvError) throw error;
      throw new BilibiliTvError(`Gagal menghubungi Bilibili.tv: ${error?.message ?? error}`, {
        code: 'BILIBILI_TV_NETWORK_ERROR',
        cause: error,
      });
    }
  }

  async function bootstrap() {
    if (bootstrapped) return bootstrapped;
    bootstrapped = (async () => {
      const response = await rawRequest(
        SPI_URL,
        { headers: { 'User-Agent': USER_AGENT, Accept: 'application/json' } },
        'bootstrap buvid',
      );
      if (!response.ok) {
        throw new BilibiliTvError(`Gagal membuat sesi buvid (HTTP ${response.status})`, {
          code: 'BILIBILI_TV_SESSION_FAILED',
          status: response.status,
        });
      }
      const payload = await response.json().catch(() => null);
      if (payload?.code !== 0 || !payload?.data) {
        throw new BilibiliTvError('Bilibili.tv tidak memberi cookie sesi buvid', {
          code: 'BILIBILI_TV_SESSION_FAILED',
          details: payload,
        });
      }
      if (payload.data.b_3) cookies.set('buvid3', payload.data.b_3);
      if (payload.data.b_4) cookies.set('buvid4', payload.data.b_4);
    })();
    return bootstrapped;
  }

  async function apiGet(endpoint, params = {}, label = endpoint) {
    await bootstrap();
    const url = new URL(`${API_BASE}/${endpoint}`);
    const query = { s_locale: ctx.locale, platform: 'web', ...params };
    for (const [key, value] of Object.entries(query)) {
      if (value !== undefined && value !== null && value !== '') url.searchParams.set(key, String(value));
    }

    let lastError;
    for (let attempt = 0; attempt <= ctx.retries; attempt += 1) {
      try {
        const response = await rawRequest(url, { headers: baseHeaders(ctx), redirect: 'follow' }, label);
        if (!response.ok) {
          throw new BilibiliTvError(`Bilibili.tv mengembalikan HTTP ${response.status}`, {
            code: 'BILIBILI_TV_HTTP_ERROR',
            status: response.status,
          });
        }
        const payload = await response.json().catch(() => null);
        if (!payload || typeof payload !== 'object') {
          throw new BilibiliTvError('Respons Bilibili.tv bukan JSON valid', {
            code: 'BILIBILI_TV_BAD_JSON',
            status: response.status,
          });
        }
        if (payload.code !== 0) throw apiError(payload, response.status);
        return payload.data;
      } catch (error) {
        lastError = error instanceof BilibiliTvError
          ? error
          : new BilibiliTvError(`Gagal memproses respons: ${error?.message ?? error}`, {
              code: 'BILIBILI_TV_NETWORK_ERROR',
              cause: error,
            });
        if (attempt === ctx.retries || !isRetryable(lastError)) break;
        await new Promise((resolve) => setTimeout(resolve, 400 * (attempt + 1)));
      }
    }
    throw lastError;
  }

  return { ctx, apiGet, bootstrap };
}

function pageSize(value, fallback = 20) {
  const size = Number(value);
  return Number.isInteger(size) && size > 0 && size <= 100 ? size : fallback;
}

function pageNumber(value) {
  const page = Number(value);
  return Number.isInteger(page) && page > 0 ? page : 1;
}

function requireSeasonId(params) {
  const seasonId = String(params.seasonId ?? params.season_id ?? '').trim();
  if (!/^\d+$/.test(seasonId)) {
    throw new BilibiliTvError('Sertakan season ID film/series', { code: 'BILIBILI_TV_BAD_INPUT' });
  }
  return seasonId;
}

function requireEpId(params) {
  const epId = String(params.epId ?? params.episode_id ?? params.episodeId ?? '').trim();
  if (!/^\d+$/.test(epId)) {
    throw new BilibiliTvError('Sertakan episode ID', { code: 'BILIBILI_TV_BAD_INPUT' });
  }
  return epId;
}

function requireAid(params) {
  const aid = String(params.aid ?? params.videoId ?? '').trim();
  if (!/^\d+$/.test(aid)) {
    throw new BilibiliTvError('Sertakan aid video', { code: 'BILIBILI_TV_BAD_INPUT' });
  }
  return aid;
}

function requestId() {
  const part = () => Number(Math.random().toString().slice(2, 5) + Date.now()).toString(36);
  return `${part()}-${part()}`;
}

function envelope(result, message) {
  return { status: 200, success: true, message, source: 'bilibili-tv', result };
}

function safeTitle(title) {
  return (
    String(title || 'bilibili')
      .normalize('NFKC')
      .replace(/[\\/:*?"<>|\u0000-\u001f]/g, '')
      .replace(/\s+/g, ' ')
      .replace(/[. ]+$/g, '')
      .trim()
      .slice(0, 160)
      .trim() || 'bilibili'
  );
}

async function saveStream(url, outputPath, options) {
  const signal = abortSignal(options.signal, options.timeoutMs);
  let file;
  let created = false;
  try {
    const response = await options.fetchImpl(url, {
      headers: {
        'User-Agent': USER_AGENT,
        Accept: 'video/mp4,audio/mp4,application/octet-stream;q=0.9,*/*;q=0.5',
        Referer: `${SITE_URL}/`,
        ...(options.headers || {}),
      },
      redirect: 'follow',
      signal,
    });
    const contentType = (response.headers.get('content-type') || '').toLowerCase();
    if (!response.ok || !response.body || contentType.includes('text/html') || contentType.includes('application/json')) {
      await response.body?.cancel();
      throw new BilibiliTvError(
        `URL stream mengembalikan HTTP ${response.status} (${contentType || 'tanpa content-type'})`,
        { code: 'BILIBILI_TV_BAD_MEDIA', status: response.status },
      );
    }

    const maxBytes = options.maxBytes ?? DEFAULT_MAX_DOWNLOAD_BYTES;
    if (!Number.isFinite(maxBytes) || maxBytes <= 0) {
      await response.body.cancel();
      throw new TypeError('maxDownloadBytes harus angka positif');
    }

    const absolute = path.resolve(outputPath);
    await mkdir(path.dirname(absolute), { recursive: true });
    try {
      file = await open(absolute, 'wx');
      created = true;
    } catch (error) {
      if (error.code === 'EEXIST') {
        throw new BilibiliTvError(`Berkas ${outputPath} sudah ada`, {
          code: 'BILIBILI_TV_FILE_EXISTS',
          cause: error,
        });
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
            callback(new BilibiliTvError(`Unduhan melebihi batas ${maxBytes} byte`, { code: 'BILIBILI_TV_TOO_LARGE' }));
            return;
          }
          callback(null, chunk);
        },
      }),
      file.createWriteStream(),
      { signal },
    );

    return { path: outputPath, bytes, content_type: contentType };
  } catch (error) {
    await file?.close().catch(() => {});
    if (created) await rm(outputPath, { force: true }).catch(() => {});
    throw error;
  }
}

async function fetchHome(params, session) {
  const page = pageNumber(params.page ?? params.pn);
  const size = pageSize(params.size ?? params.ps, 50);
  const data = await session.apiGet('v2/home/recommend', { pn: page, ps: size }, 'home/recommend');
  const cards = (data.cards || []).map(mapCard).filter(Boolean);
  const series = cards.filter((card) => card.type === 'ogv');
  const videos = cards.filter((card) => card.type === 'ugc');
  return envelope(
    {
      page,
      size,
      has_more: !data.is_end,
      total: cards.length,
      cards,
      videos,
      series,
      sections: [
        { id: 'series', title: 'Film & Series', count: series.length, cards: series },
        { id: 'videos', title: 'Rekomendasi Video', count: videos.length, cards: videos },
      ],
    },
    'Beranda Bilibili.tv berhasil diambil',
  );
}

async function fetchSearch(params, session) {
  const keyword = String(params.keyword ?? params.q ?? '').trim();
  if (!keyword) {
    throw new BilibiliTvError('Sertakan kata kunci pencarian', { code: 'BILIBILI_TV_BAD_INPUT' });
  }
  const page = pageNumber(params.page ?? params.pn);
  const size = pageSize(params.size ?? params.ps);
  const data = await session.apiGet(
    'v2/search_v2',
    {
      keyword,
      highlight: 1,
      pn: page,
      ps: size,
      qid: params.qid || '',
      sort: params.sort ?? 0,
      duration_type: params.duration_type ?? params.durationType ?? 0,
    },
    'search_v2',
  );

  const modules = (data.modules || []).map((module) => ({
    title: module.title || null,
    type: module.type || null,
    items: (module.items || []).map(mapCard).filter(Boolean),
  }));
  const videos = modules.flatMap((module) => module.items);
  return envelope(
    {
      keyword,
      page,
      size,
      qid: data.qid || null,
      has_more: Boolean(data.has_next),
      total: videos.length,
      modules,
      videos,
      suggestions: Array.isArray(data.suggestions) ? data.suggestions : [],
    },
    'Pencarian Bilibili.tv berhasil',
  );
}

async function fetchSuggest(params, session) {
  const keyword = String(params.keyword ?? params.q ?? '').trim();
  if (!keyword) {
    throw new BilibiliTvError('Sertakan kata kunci untuk saran pencarian', { code: 'BILIBILI_TV_BAD_INPUT' });
  }
  const data = await session.apiGet('v2/search_v2/suggest', { keyword }, 'search_v2/suggest');
  const items = (data.items || []).map((item) => ({
    keyword: item.keyword || null,
    type: item.type ?? null,
  }));
  return envelope({ keyword, items }, 'Saran pencarian Bilibili.tv berhasil');
}

async function fetchMediaData(seasonId, session) {
  const [info, episodes, series] = await Promise.all([
    session.apiGet('v2/ogv/play/season_info', { season_id: seasonId }, 'ogv/season_info'),
    session.apiGet('v2/ogv/play/episodes', { season_id: seasonId }, 'ogv/episodes'),
    session.apiGet('v2/ogv/play/series', { season_id: seasonId }, 'ogv/series').catch(() => null),
  ]);

  const sections = (episodes.sections || []).map((section) => ({
    title: section.title || '',
    ep_list_title: section.ep_list_title || null,
    count: (section.episodes || []).length,
    episodes: (section.episodes || []).map((episode) => mapEpisode(episode, section.title || null)).filter(Boolean),
  }));
  const allEpisodes = sections.flatMap((section) => section.episodes);
  const season = mapSeason(info.season);

  return {
    season,
    episodes: allEpisodes,
    sections,
    related: (series?.cards || []).map(mapCard).filter(Boolean),
    series: (series?.series || []).map((item) => ({
      title: item.title || null,
      season_id: item.season_id ? String(item.season_id) : null,
    })),
    total_episodes: allEpisodes.length,
    url: seasonId ? `${SITE_URL}/id/play/${seasonId}` : null,
  };
}

async function fetchMedia(params, session) {
  const seasonId = requireSeasonId(params);
  const data = await fetchMediaData(seasonId, session);
  return envelope(data, 'Detail film/series Bilibili.tv berhasil diambil');
}

async function fetchEpisodeStream(epId, params, session) {
  const qn = Number(params.qn ?? params.quality ?? 120);
  const data = await session.apiGet(
    'playurl',
    { ep_id: epId, qn: Number.isFinite(qn) ? qn : 120 },
    'playurl',
  );
  const decoded = decodeStream(data, { preferQuality: params.preferQuality ?? qn, include_raw: params.include_raw });
  return { decoded, raw: data };
}

async function fetchEpisode(params, session) {
  const epId = requireEpId(params);
  const seasonId = params.seasonId ?? params.season_id ? String(params.seasonId ?? params.season_id) : null;
  const [stream, episodeMeta, seasonData] = await Promise.all([
    fetchEpisodeStream(epId, params, session),
    session.apiGet('v2/ogv/play/episode', { episode_id: epId }, 'ogv/episode').catch(() => null),
    seasonId ? fetchMediaData(seasonId, session).catch(() => null) : Promise.resolve(null),
  ]);

  const episode = seasonData?.episodes.find((item) => item.episode_id === epId) || null;
  const result = {
    season_id: seasonId,
    episode_id: epId,
    episode,
    season: seasonData?.season || null,
    episodes: seasonData?.episodes || [],
    sections: seasonData?.sections || [],
    series: seasonData?.series || [],
    related: seasonData?.related || [],
    skip: episodeMeta?.skip
      ? {
          opening_start_ms: episodeMeta.skip.opening_start_time ?? null,
          opening_end_ms: episodeMeta.skip.opening_end_time ?? null,
          ending_start_ms: episodeMeta.skip.ending_start_time ?? null,
          ending_end_ms: episodeMeta.skip.ending_end_time ?? null,
        }
      : null,
    quality: stream.decoded.quality,
    quality_label: stream.decoded.quality_label,
    duration_ms: stream.decoded.duration_ms,
    duration_seconds: stream.decoded.duration_seconds,
    available_qualities: stream.decoded.available_qualities,
    videos: stream.decoded.videos,
    audios: stream.decoded.audios,
    playback: stream.decoded.playback,
    url: seasonId ? `${SITE_URL}/id/play/${seasonId}?ep_id=${epId}` : `${SITE_URL}/id/play/${epId}`,
  };
  return { result, decoded: stream.decoded };
}

async function fetchVideo(params, session) {
  const aid = requireAid(params);
  const qn = Number(params.qn ?? params.quality ?? 80);
  const [info, playurl] = await Promise.all([
    session.apiGet('v2/ugc/play/info', { aid }, 'ugc/info'),
    session.apiGet(
      'playurl',
      { aid, qn: Number.isFinite(qn) ? qn : 80, type: 0, device: 'wap', tf: 0 },
      'playurl',
    ),
  ]);
  const decoded = decodeStream(playurl, { preferQuality: params.preferQuality ?? qn, include_raw: params.include_raw });
  return {
    archive: mapArchive(info.archive),
    quality: decoded.quality,
    quality_label: decoded.quality_label,
    duration_ms: decoded.duration_ms,
    duration_seconds: decoded.duration_seconds,
    available_qualities: decoded.available_qualities,
    videos: decoded.videos,
    audios: decoded.audios,
    durl: decoded.durl,
    playback: decoded.playback,
    url: `${SITE_URL}/id/video/${aid}`,
  };
}

async function fetchAnime(params, session) {
  const page = pageNumber(params.page ?? params.pn);
  const size = pageSize(params.size ?? params.ps);
  const id = requestId();
  const pageType = Number(params.pageType ?? params.page_type ?? 4);
  const data = await session.apiGet(
    'v2/anime/page',
    { page_type: pageType, pn: page, ps: size, request_id: id },
    'anime/page',
  );

  const modules = (data.modules || []).map((module) => ({
    module_id: module.module_id ?? null,
    style: module.style ?? null,
    title: module.header?.title || null,
    cards: (module.cards || []).map(mapCard).filter(Boolean),
  }));
  const result = {
    page,
    size,
    page_type: pageType,
    has_more: Boolean(data.has_next),
    modules,
    total: modules.reduce((total, module) => total + module.cards.length, 0),
  };

  if (params.sections) {
    const [forYou, topHits, timeline] = await Promise.all([
      session.apiGet('v2/anime/for_you', { request_id: id }, 'anime/for_you').catch(() => null),
      session.apiGet('v2/anime/top_hits', { request_id: id }, 'anime/top_hits').catch(() => null),
      session.apiGet('v2/anime/timeline', { request_id: id }, 'anime/timeline').catch(() => null),
    ]);
    result.for_you = (forYou?.cards || []).map(mapCard).filter(Boolean);
    result.top_hits = (topHits?.cards || []).map(mapCard).filter(Boolean);
    result.timeline = (timeline?.items || []).map((item) => ({
      day: item.day_of_week || null,
      date: item.full_date_text || null,
      is_today: item.is_today ?? null,
      cards: (item.cards || []).map(mapCard).filter(Boolean),
    }));
  }

  return envelope(result, 'Jelajah anime Bilibili.tv berhasil diambil');
}

/**
 * Scrape Bilibili.tv tanpa Chromium.
 *
 * `target` bisa berupa URL bilibili.tv atau objek aksi:
 *   { action: 'home', page, size }
 *   { action: 'search', keyword, page, size, sort, durationType, qid }
 *   { action: 'suggest', keyword }
 *   { action: 'media', seasonId }
 *   { action: 'episode', epId, seasonId }
 *   { action: 'stream', epId | aid, qn, outputPath, audioOutputPath }
 *   { action: 'video', aid }
 *   { action: 'anime', page, size, pageType, sections }
 *
 * @param {string|object} target
 * @param {object} [options]
 */
export async function bilibiliTvToolkit(target, options = {}) {
  const fetchImpl = options.fetchImpl || globalThis.fetch;
  if (typeof fetchImpl !== 'function') throw new TypeError('fetch tidak tersedia di runtime ini');

  const input = target && typeof target === 'object' ? target : { url: target };
  const parsed = input.url ? parseBilibiliTvUrl(input.url) : { action: 'home', locale: 'id', keyword: null };
  const action = String(input.action || parsed.action || 'home').toLowerCase();
  const locale = normalizeLocale(options.locale || input.locale || parsed.locale || 'id');
  const session = createSession({ ...options, locale });

  const params = {
    ...parsed,
    ...input,
    seasonId: input.seasonId ?? input.season_id ?? parsed.season_id,
    epId: input.epId ?? input.episodeId ?? input.episode_id ?? parsed.ep_id,
    keyword: input.keyword ?? parsed.keyword,
  };

  if (action === 'home') return fetchHome(params, session);
  if (action === 'search' || action === 'search_v2') return fetchSearch(params, session);
  if (action === 'suggest' || action === 'suggestion') return fetchSuggest(params, session);
  if (action === 'media' || action === 'season' || action === 'detail') return fetchMedia(params, session);
  if (action === 'anime' || action === 'browse' || action === 'explore') return fetchAnime(params, session);

  if (action === 'stream') {
    const epId = params.epId ? requireEpId(params) : null;
    if (epId) {
      const { result, decoded } = await fetchEpisode(params, session);
      const output = { ...result };
      if (options.outputPath || input.outputPath) {
        const best = decoded.best;
        if (!best?.url) {
          throw new BilibiliTvError('Tidak ada stream video yang bisa diunduh (premium/region lock)', {
            code: 'BILIBILI_TV_MEDIA_UNAVAILABLE',
            details: decoded.playback,
          });
        }
        output.file = await saveStream(best.url, options.outputPath || input.outputPath, {
          fetchImpl,
          timeoutMs: input.downloadTimeoutMs ?? options.downloadTimeoutMs ?? DEFAULT_DOWNLOAD_TIMEOUT_MS,
          maxBytes: input.maxDownloadBytes ?? options.maxDownloadBytes,
          signal: options.signal,
        });
        const audioPath = options.audioOutputPath || input.audioOutputPath;
        if (audioPath && decoded.best_audio?.url) {
          output.audio_file = await saveStream(decoded.best_audio.url, audioPath, {
            fetchImpl,
            timeoutMs: input.downloadTimeoutMs ?? options.downloadTimeoutMs ?? DEFAULT_DOWNLOAD_TIMEOUT_MS,
            maxBytes: input.maxDownloadBytes ?? options.maxDownloadBytes,
            signal: options.signal,
          });
        }
      }
      return envelope(output, 'Stream episode Bilibili.tv berhasil di-decode');
    }
    const aid = requireAid(params);
    const result = await fetchVideo({ ...params, aid }, session);
    return envelope(result, 'Stream video Bilibili.tv berhasil di-decode');
  }

  if (action === 'episode' || action === 'play') {
    const { result } = await fetchEpisode(params, session);
    return envelope(result, 'Episode dan stream Bilibili.tv berhasil diambil');
  }

  if (action === 'video' || action === 'ugc') {
    const result = await fetchVideo(params, session);
    return envelope(result, 'Video Bilibili.tv berhasil diambil');
  }

  throw new BilibiliTvError(`Aksi tidak didukung: ${action}`, {
    code: 'BILIBILI_TV_BAD_INPUT',
    details: { supported: ['home', 'search', 'suggest', 'media', 'episode', 'stream', 'video', 'anime'] },
  });
}

export const bilibiliHome = (options) => bilibiliTvToolkit({ action: 'home', ...options });
export const bilibiliSearch = (keyword, options) => bilibiliTvToolkit({ action: 'search', keyword, ...options });
export const bilibiliSuggest = (keyword, options) => bilibiliTvToolkit({ action: 'suggest', keyword, ...options });
export const bilibiliMedia = (seasonId, options) => bilibiliTvToolkit({ action: 'media', seasonId, ...options });
export const bilibiliEpisode = (epId, options) => bilibiliTvToolkit({ action: 'episode', epId, ...options });
export const bilibiliVideo = (aid, options) => bilibiliTvToolkit({ action: 'video', aid, ...options });
export const bilibiliStream = (params, options) => bilibiliTvToolkit({ action: 'stream', ...params }, options);
export const bilibiliAnime = (options) => bilibiliTvToolkit({ action: 'anime', ...options });

export { fileNameForSafe as fileNameFor };

/**
 * Nama berkas aman untuk hasil unduhan.
 */
export function fileNameForSafe(title, quality) {
  const suffix = quality ? ` ${qualityLabel(quality)}` : '';
  return `${safeTitle(title)}${suffix}.mp4`;
}

export default bilibiliTvToolkit;
