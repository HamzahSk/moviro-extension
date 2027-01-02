// MovieBox network probe: deep audit of the current MovieBox web + h5 API.
//
// Two layers, both sanitized (no tokens, no signed stream URLs in the report):
//   1. Headless Chromium (Playwright) visits moviebox01.com and
//      officialmoviebox.com home / movie / tv-series / search / detail /
//      player pages and records every aoneroom API request the page itself
//      makes (path + query keys, status, top-level JSON shape).
//   2. Direct API replay of the endpoints the Kotlin extension uses, across
//      host= variants, so we can tell which host value returns the current
//      (Indonesian-localised) catalogue and whether detail/play/caption
//      contracts changed.
//
// The report is an observation artifact, not a CI gate: upstream blocks are
// recorded, not thrown. Playwright is imported dynamically so the pure
// helpers stay importable offline.
import { writeFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';
import { pathToFileURL } from 'node:url';

const API = 'https://h5-api.aoneroom.com';
const USER_AGENT =
  'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
const HOSTS = ['themoviebox.org', 'officialmoviebox.com', 'moviebox01.com', 'movibox.net'];
const ORIGINS = ['https://moviebox01.com', 'https://officialmoviebox.com'];
const OLD_RANKING_ID = '872031290915189720'; // "Trending" hard-coded in MovieBox.kt
const NEW_RANKING_ID = '567783349092340776'; // observed "More >" link on moviebox01 home
const THOR_DETAIL = 'thor-UejyJcWFym';
const THOR_ID = '305387159886909224';

// ---------------------------------------------------------------------------
// Pure helpers
// ---------------------------------------------------------------------------

export function clientToken(now = Date.now()) {
  const ts = Math.floor(now / 1000);
  const rev = String(ts).split('').reverse().join('');
  return `${ts},${createHash('md5').update(rev).digest('hex')}`;
}

/** Shape of a JSON value: keys and types only, depth-limited. */
export function shapeOf(value, depth = 0) {
  if (value === null) return 'null';
  if (Array.isArray(value)) {
    return value.length ? [`len=${value.length}`, shapeOf(value[0], depth + 1)] : '[]';
  }
  if (typeof value === 'object') {
    if (depth >= 3) return `{${Object.keys(value).join(',')}}`;
    const out = {};
    for (const [k, v] of Object.entries(value)) out[k] = shapeOf(v, depth + 1);
    return out;
  }
  return typeof value;
}

/** Redact a URL for the report: keep origin+path, query keys only. */
export function redactUrl(raw) {
  try {
    const u = new URL(raw);
    const keys = [...u.searchParams.keys()];
    return u.origin + u.pathname + (keys.length ? `?${keys.join('&')}` : '');
  } catch {
    return String(raw).slice(0, 120);
  }
}

/** Host + extension of a media URL, never the signed full URL. */
export function mediaRef(raw) {
  try {
    const u = new URL(raw);
    const ext = u.pathname.split('.').pop()?.slice(0, 8) ?? '';
    return `${u.host}/…${ext ? '.' + ext : ''}`;
  } catch {
    return 'unparseable';
  }
}

/**
 * Recursively collect catalogue sections: objects carrying a title/name plus
 * a numeric id (itemDataId/id) and, when present, subject items.
 */
export function collectSections(value, out = [], depth = 0) {
  if (!value || typeof value !== 'object' || depth > 8) return out;
  if (Array.isArray(value)) {
    for (const v of value) collectSections(v, out, depth + 1);
    return out;
  }
  const title = value.title ?? value.name ?? value.sectionName;
  const id = value.itemDataId ?? value.rankingId ?? value.id;
  const subjects = value.subjects ?? value.subjectList ?? value.items;
  if (typeof title === 'string' && title.trim() && id != null && /^\d{6,}$/.test(String(id))) {
    out.push({
      title: title.trim().slice(0, 80),
      id: String(id),
      type: value.type ?? value.sectionType ?? value.itemType ?? null,
      subjects: Array.isArray(subjects) ? subjects.length : null,
      sampleTitles: Array.isArray(subjects)
        ? subjects.slice(0, 3).map((s) => String(s?.title ?? '').slice(0, 60)).filter(Boolean)
        : [],
    });
  }
  for (const v of Object.values(value)) collectSections(v, out, depth + 1);
  return out;
}

/** Find keys matching a pattern anywhere in a JSON tree (path + value type). */
export function findKeys(value, pattern, path = '', out = [], depth = 0) {
  if (!value || typeof value !== 'object' || depth > 7 || out.length > 60) return out;
  for (const [k, v] of Object.entries(value)) {
    const p = path ? `${path}.${k}` : k;
    if (pattern.test(k)) {
      out.push({
        path: p,
        type: Array.isArray(v) ? `array(${v.length})` : typeof v,
        sample:
          typeof v === 'string'
            ? v.startsWith('http')
              ? mediaRef(v)
              : v.slice(0, 60)
            : typeof v === 'number' || typeof v === 'boolean'
              ? v
              : undefined,
      });
    }
    if (v && typeof v === 'object') findKeys(v, pattern, p, out, depth + 1);
  }
  return out;
}

function subjectSummary(s) {
  if (!s || typeof s !== 'object') return null;
  return {
    keys: Object.keys(s),
    title: s.title ?? null,
    detailPath: s.detailPath ?? null,
    subjectId: s.subjectId != null ? String(s.subjectId) : null,
    subjectType: s.subjectType ?? null,
    cover: s.cover?.url ? mediaRef(s.cover.url) : null,
    imdbRatingValue: s.imdbRatingValue ?? null,
    genre: s.genre ?? null,
    releaseDate: s.releaseDate ?? null,
    duration: s.duration ?? null,
    countryName: s.countryName ?? null,
    corner: s.corner ?? null,
    dubs: Array.isArray(s.dubs)
      ? s.dubs.map((d) => ({ lanName: d?.lanName, type: d?.type, subjectId: d?.subjectId != null ? String(d.subjectId) : null }))
      : null,
  };
}

// ---------------------------------------------------------------------------
// Direct API replay
// ---------------------------------------------------------------------------

function apiHeaders(origin, extra = {}) {
  return {
    Accept: 'application/json',
    'User-Agent': USER_AGENT,
    'X-Client-Info': '{"timezone":"Asia/Jakarta"}',
    'X-Request-Lang': 'en',
    'X-Client-Token': clientToken(),
    Authorization: '',
    Referer: `${origin}/`,
    ...extra,
  };
}

async function apiFetch(path, { origin = ORIGINS[0], method = 'GET', body, headers = {} } = {}) {
  const res = await fetch(`${API}${path}`, {
    method,
    headers: apiHeaders(origin, headers),
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(20000),
  });
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch { /* recorded below */ }
  return { status: res.status, headers: res.headers, json, textLength: text.length };
}

async function probeApi(report) {
  const api = (report.api = {});

  // home across host= variants: which catalogue does each return now?
  api.homeByHost = {};
  let bearer = '';
  for (const host of HOSTS) {
    try {
      const r = await apiFetch(`/wefeed-h5api-bff/home?host=${host}`);
      const xUser = r.headers.get('x-user') ?? '';
      let token = '';
      try { token = JSON.parse(xUser)?.token ?? ''; } catch { /* ignore */ }
      if (token && !bearer) bearer = token;
      const sections = collectSections(r.json?.data);
      api.homeByHost[host] = {
        status: r.status,
        code: r.json?.code ?? null,
        message: r.json?.message ?? null,
        dataKeys: r.json?.data ? Object.keys(r.json.data) : null,
        bearerInXUser: Boolean(token),
        sectionCount: sections.length,
        sections: sections.slice(0, 80),
      };
    } catch (e) {
      api.homeByHost[host] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // tab operating lists (movie tab is what the extension hard-coded from)
  api.tabOperating = {};
  for (const tabId of ['ONEROOM_MOVIE', 'ONEROOM_TV', 'ONEROOM_TV_SERIES', 'ONEROOM_ANIMATION', 'ONEROOM_ANIME']) {
    try {
      const r = await apiFetch(`/wefeed-h5api-bff/tab-operating?tabId=${tabId}`);
      const sections = collectSections(r.json?.data);
      api.tabOperating[tabId] = {
        status: r.status,
        code: r.json?.code ?? null,
        sectionCount: sections.length,
        sections: sections.slice(0, 60),
      };
    } catch (e) {
      api.tabOperating[tabId] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // ranking content: old hard-coded id vs newly observed id
  api.ranking = {};
  for (const [label, id] of [['oldTrending', OLD_RANKING_ID], ['newObserved', NEW_RANKING_ID]]) {
    try {
      const r = await apiFetch(`/wefeed-h5api-bff/ranking-list/content?id=${id}&page=1&perPage=30`);
      const list = r.json?.data?.subjectList ?? [];
      api.ranking[label] = {
        status: r.status,
        code: r.json?.code ?? null,
        dataKeys: r.json?.data ? Object.keys(r.json.data) : null,
        count: Array.isArray(list) ? list.length : null,
        first: subjectSummary(list?.[0]),
        titles: Array.isArray(list) ? list.slice(0, 5).map((s) => s?.title) : [],
      };
    } catch (e) {
      api.ranking[label] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // trending
  try {
    const r = await apiFetch('/wefeed-h5api-bff/subject/trending?page=0&perPage=30');
    const list = r.json?.data?.subjectList ?? [];
    api.trending = {
      status: r.status,
      code: r.json?.code ?? null,
      count: Array.isArray(list) ? list.length : null,
      first: subjectSummary(list?.[0]),
    };
  } catch (e) {
    api.trending = { error: String(e?.message ?? e).slice(0, 160) };
  }

  // search with bearer from home x-user (token itself never recorded)
  api.search = { bearerAvailable: Boolean(bearer) };
  if (bearer) {
    try {
      const r = await apiFetch('/wefeed-h5api-bff/subject/search', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${bearer}` },
        body: { keyword: 'Avengers', page: 1, perPage: 28, subjectType: 0 },
      });
      const items = r.json?.data?.items ?? [];
      api.search = {
        ...api.search,
        status: r.status,
        code: r.json?.code ?? null,
        dataKeys: r.json?.data ? Object.keys(r.json.data) : null,
        pager: r.json?.data?.pager ?? null,
        count: Array.isArray(items) ? items.length : null,
        first: subjectSummary(items?.[0]),
        titles: Array.isArray(items) ? items.slice(0, 8).map((s) => s?.title) : [],
      };
    } catch (e) {
      api.search.error = String(e?.message ?? e).slice(0, 160);
    }
  }

  // detail: new slug-code detailPath, plus whatever detailPath search returned
  api.detail = {};
  const detailPaths = [THOR_DETAIL];
  const searchPath = api.search?.first?.detailPath;
  if (searchPath && searchPath !== THOR_DETAIL) detailPaths.push(searchPath);
  for (const detailPath of detailPaths) {
    try {
      const r = await apiFetch(`/wefeed-h5api-bff/detail?detailPath=${encodeURIComponent(detailPath)}`);
      const data = r.json?.data ?? {};
      api.detail[detailPath] = {
        status: r.status,
        code: r.json?.code ?? null,
        dataKeys: Object.keys(data),
        subject: subjectSummary(data.subject),
        subjectKeys: data.subject ? Object.keys(data.subject) : null,
        resourceKeys: data.resource ? Object.keys(data.resource) : null,
        seasons: Array.isArray(data.resource?.seasons)
          ? data.resource.seasons.slice(0, 3).map((s) => ({ se: s?.se, maxEp: s?.maxEp, allEp: String(s?.allEp ?? '').slice(0, 60) }))
          : null,
        interestingKeys: findKeys(data, /trailer|preview|cast|star|actor|recommend|related|review|coming|booked|corner|badge/i),
        shape: shapeOf(data),
      };
    } catch (e) {
      api.detail[detailPath] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // play: Thor, both referer styles and streamSignType variants
  api.play = {};
  const playVariants = [
    ['moviebox01-referer-sign0', ORIGINS[0], 0],
    ['official-referer-sign0', ORIGINS[1], 0],
    ['moviebox01-referer-sign1', ORIGINS[0], 1],
  ];
  let firstStreamId = null;
  for (const [label, origin, sign] of playVariants) {
    try {
      const r = await apiFetch(
        `/wefeed-h5api-bff/subject/play?subjectId=${THOR_ID}&se=0&ep=0&detailPath=${THOR_DETAIL}&streamSignType=${sign}`,
        { origin, headers: { 'X-Vip-Restrict': '0', Referer: `${origin}/movies/${THOR_DETAIL}?id=${THOR_ID}&type=/movie/detail&detailSe=&detailEp=&lang=en` } },
      );
      const data = r.json?.data ?? {};
      const groups = {};
      for (const key of ['streams', 'hls', 'dash']) {
        const list = Array.isArray(data[key]) ? data[key] : [];
        groups[key] = list.map((s) => ({
          id: s?.id != null ? String(s.id) : null,
          resolutions: s?.resolutions ?? null,
          format: s?.format ?? null,
          size: s?.size ?? null,
          duration: s?.duration ?? null,
          url: s?.url ? mediaRef(s.url) : null,
          keys: s ? Object.keys(s) : null,
        }));
        if (!firstStreamId && list[0]?.id != null) firstStreamId = String(list[0].id);
      }
      api.play[label] = {
        status: r.status,
        code: r.json?.code ?? null,
        message: r.json?.message ?? null,
        dataKeys: Object.keys(data),
        hasResource: data.hasResource ?? null,
        groups,
        interestingKeys: findKeys(data, /vip|premium|preview|limit|free|resource|source/i),
      };
    } catch (e) {
      api.play[label] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // --- v2: authenticated variants (bearer + cookie + Origin, as the web
  // player and sibling aoneroom extensions send), search/filter/detail-rec,
  // play for fresh catalogue titles, and language localisation of /home.
  const auth = bearer
    ? { Authorization: `Bearer ${bearer}`, Cookie: `token=${bearer}`, Origin: ORIGINS[0] }
    : { Origin: ORIGINS[0] };
  api.v2 = {};

  api.v2.searchVariants = {};
  const searchVariants = [
    ['bearer-cookie-noSubjectType', { keyword: 'Avengers', page: 1, perPage: 20 }, auth],
    ['bearer-cookie-perPage0', { keyword: 'Avengers', page: 1, perPage: 0, subjectType: 0 }, auth],
    ['noAuth-perPage0', { keyword: 'Avengers', page: 1, perPage: 0, subjectType: 0 }, { Origin: ORIGINS[0] }],
    ['bearer-cookie-series', { keyword: 'Avengers', page: 1, perPage: 20, subjectType: 2 }, auth],
  ];
  for (const [label, body, headers] of searchVariants) {
    try {
      const r = await apiFetch('/wefeed-h5api-bff/subject/search', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...headers },
        body,
      });
      const items = r.json?.data?.items ?? [];
      api.v2.searchVariants[label] = {
        status: r.status,
        code: r.json?.code ?? null,
        message: r.json?.message ?? null,
        dataKeys: r.json?.data ? Object.keys(r.json.data) : null,
        pager: r.json?.data?.pager ?? null,
        counts: r.json?.data?.counts ?? null,
        count: Array.isArray(items) ? items.length : null,
        types: Array.isArray(items) ? [...new Set(items.map((s) => s?.subjectType))] : [],
        first: subjectSummary(items?.[0]),
        titles: Array.isArray(items) ? items.slice(0, 8).map((s) => s?.title) : [],
      };
    } catch (e) {
      api.v2.searchVariants[label] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // subject/filter channels (1 movie, 2 series, 1006 anime in sibling code)
  api.v2.filter = {};
  for (const [label, channelId, sort] of [
    ['movie-latest', 1, 'Latest'],
    ['series-latest', 2, 'Latest'],
    ['anime-hottest', 1006, 'Hottest'],
    ['shortdrama-guess7', 7, 'Latest'],
  ]) {
    try {
      const r = await apiFetch('/wefeed-h5api-bff/subject/filter', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...auth },
        body: { page: 1, perPage: 24, channelId, sort },
      });
      const items = r.json?.data?.items ?? r.json?.data?.subjectList ?? [];
      api.v2.filter[label] = {
        status: r.status,
        code: r.json?.code ?? null,
        dataKeys: r.json?.data ? Object.keys(r.json.data) : null,
        pager: r.json?.data?.pager ?? null,
        count: Array.isArray(items) ? items.length : null,
        types: Array.isArray(items) ? [...new Set(items.map((s) => s?.subjectType))] : [],
        first: subjectSummary(items?.[0]),
      };
    } catch (e) {
      api.v2.filter[label] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // GET /filter?channelId=2 as the tv-series page calls it
  try {
    const r = await apiFetch('/wefeed-h5api-bff/filter?channelId=2', { headers: auth });
    api.v2.filterPage = {
      status: r.status,
      code: r.json?.code ?? null,
      dataKeys: r.json?.data ? Object.keys(r.json.data) : null,
      shape: shapeOf(r.json?.data),
    };
  } catch (e) {
    api.v2.filterPage = { error: String(e?.message ?? e).slice(0, 160) };
  }

  // detail-rec recommendations
  try {
    const r = await apiFetch(
      `/wefeed-h5api-bff/subject/detail-rec?subjectId=${THOR_ID}&page=1&perPage=12`,
      { headers: auth },
    );
    const items = r.json?.data?.items ?? [];
    api.v2.detailRec = {
      status: r.status,
      code: r.json?.code ?? null,
      count: Array.isArray(items) ? items.length : null,
      first: subjectSummary(items?.[0]),
      titles: Array.isArray(items) ? items.slice(0, 6).map((s) => s?.title) : [],
    };
  } catch (e) {
    api.v2.detailRec = { error: String(e?.message ?? e).slice(0, 160) };
  }

  // home localisation: does X-Request-Lang change the operating list?
  api.v2.homeLang = {};
  for (const lang of ['id', 'in', 'id-ID']) {
    try {
      const r = await apiFetch('/wefeed-h5api-bff/home?host=moviebox01.com', {
        headers: { ...auth, 'X-Request-Lang': lang },
      });
      const sections = collectSections(r.json?.data);
      api.v2.homeLang[lang] = {
        status: r.status,
        code: r.json?.code ?? null,
        sectionCount: sections.length,
        titles: sections.map((s) => s.title),
      };
    } catch (e) {
      api.v2.homeLang[lang] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // play with full auth for Thor + fresh titles from ranking/trending/filter,
  // so a preview-only response can be told apart from the normal contract
  const playTargets = [
    ['thor-auth', THOR_ID, THOR_DETAIL, 0, 0],
    ['ranking-first', api.ranking?.oldTrending?.first?.subjectId, api.ranking?.oldTrending?.first?.detailPath, 0, 0],
    ['trending-first-series', api.trending?.first?.subjectId, api.trending?.first?.detailPath, 1, 1],
    ['filter-movie-first', api.v2.filter?.['movie-latest']?.first?.subjectId, api.v2.filter?.['movie-latest']?.first?.detailPath, 0, 0],
    ['filter-series-first', api.v2.filter?.['series-latest']?.first?.subjectId, api.v2.filter?.['series-latest']?.first?.detailPath, 1, 1],
  ];
  api.v2.playAuth = {};
  for (const [label, subjectId, detailPath, se, ep] of playTargets) {
    if (!subjectId || !detailPath) {
      api.v2.playAuth[label] = { skipped: 'no subject' };
      continue;
    }
    try {
      const r = await apiFetch(
        `/wefeed-h5api-bff/subject/play?subjectId=${subjectId}&se=${se}&ep=${ep}&detailPath=${encodeURIComponent(detailPath)}`,
        {
          headers: {
            ...auth,
            'X-Vip-Restrict': '0',
            Referer: `${ORIGINS[0]}/movies/${detailPath}?id=${subjectId}&type=/movie/detail&detailSe=${se}&detailEp=${ep}&lang=en`,
          },
        },
      );
      const data = r.json?.data ?? {};
      const groups = {};
      for (const key of ['streams', 'hls', 'dash']) {
        const list = Array.isArray(data[key]) ? data[key] : [];
        groups[key] = list.map((s) => ({
          id: s?.id != null ? String(s.id) : null,
          resolutions: s?.resolutions ?? null,
          format: s?.format ?? null,
          size: s?.size ?? null,
          duration: s?.duration ?? null,
          vipLocked: s?.vipLocked ?? null,
          hasSignCookie: Boolean(s?.signCookie),
          signHeaderKey: s?.signHeaderKey ?? null,
          url: s?.url ? mediaRef(s.url) : null,
        }));
        if (!firstStreamId && list[0]?.id != null && list[0]?.resolutions) firstStreamId = String(list[0].id);
      }
      api.v2.playAuth[label] = {
        subjectId: String(subjectId),
        detailPath,
        se,
        ep,
        status: r.status,
        code: r.json?.code ?? null,
        message: r.json?.message ?? null,
        hasResource: data.hasResource ?? null,
        vipLocked: data.vipLocked ?? null,
        limited: data.limited ?? null,
        freeNum: data.freeNum ?? null,
        groups,
      };
    } catch (e) {
      api.v2.playAuth[label] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // detail extras: trailer address, stars, cover.gif, watch limits
  try {
    const r = await apiFetch(`/wefeed-h5api-bff/detail?detailPath=${THOR_DETAIL}`, { headers: auth });
    const data = r.json?.data ?? {};
    const trailer = data.subject?.trailer?.videoAddress ?? {};
    api.v2.detailExtras = {
      watchTimeLimit: data.watchTimeLimit ?? null,
      isForbid: data.isForbid ?? null,
      adUnlockRequired: data.adUnlockRequired ?? null,
      unlockEpisodeCount: data.unlockEpisodeCount ?? null,
      accessStrategy: data.accessStrategy ?? null,
      resourceSource: data.resource?.source ?? null,
      trailer: {
        definition: trailer.definition ?? null,
        duration: trailer.duration ?? null,
        width: trailer.width ?? null,
        height: trailer.height ?? null,
        type: trailer.type ?? null,
        url: trailer.url ? mediaRef(trailer.url) : null,
      },
      coverGif: data.subject?.cover?.gif ? mediaRef(data.subject.cover.gif) : null,
      stills: data.subject?.stills?.url ? mediaRef(data.subject.stills.url) : null,
      subtitlesField: String(data.subject?.subtitles ?? '').slice(0, 120),
      starsSample: (data.stars ?? []).slice(0, 3).map((s) => ({
        name: s?.name,
        character: s?.character,
        staffType: s?.staffType,
        hasAvatar: Boolean(s?.avatarUrl),
      })),
      dubsSample: (data.subject?.dubs ?? []).slice(0, 3),
    };
  } catch (e) {
    api.v2.detailExtras = { error: String(e?.message ?? e).slice(0, 160) };
  }

  // v4 node-side: which bootstrap endpoint issues a token search accepts?
  // Web flow: country-code with empty Authorization + X-Client-Token, then
  // Bearer <x-user token> with x-vip-restrict/x-u-aid/x-no-high-risk-restrict.
  api.v2.bootstrapSearch = {};
  for (const [label, path] of [
    ['country-code', '/wefeed-h5api-bff/country-code'],
    ['home', '/wefeed-h5api-bff/home?host=moviebox01.com'],
    ['trending', '/wefeed-h5api-bff/subject/trending?page=0&perPage=1'],
    ['everyone-search', '/wefeed-h5api-bff/subject/everyone-search'],
  ]) {
    try {
      const boot = await apiFetch(path, { headers: { Authorization: '' } });
      let token = '';
      try { token = JSON.parse(boot.headers.get('x-user') ?? '')?.token ?? ''; } catch { /* ignore */ }
      const entry = { bootstrapStatus: boot.status, tokenLength: token.length };
      if (token) {
        const r = await apiFetch('/wefeed-h5api-bff/subject/search', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${token}`,
            'X-Vip-Restrict': '1',
            'X-U-Aid': '',
            'X-No-High-Risk-Restrict': '0',
          },
          body: { keyword: 'Avengers', page: 1, perPage: 0, subjectType: 0 },
        });
        entry.searchStatus = r.status;
        entry.searchCode = r.json?.code ?? null;
        entry.searchMessage = r.json?.message ?? null;
        entry.itemCount = Array.isArray(r.json?.data?.items) ? r.json.data.items.length : null;
        entry.counts = r.json?.data?.counts ?? null;
        entry.pager = r.json?.data?.pager ?? null;
        entry.first = subjectSummary(r.json?.data?.items?.[0]);
        // v5: exact web header set — no X-Client-Token, search-page referer
        const exact = await fetch(`${API}/wefeed-h5api-bff/subject/search`, {
          method: 'POST',
          headers: {
            Accept: 'application/json',
            'User-Agent': USER_AGENT,
            'Content-Type': 'application/json',
            Authorization: `Bearer ${token}`,
            'X-Vip-Restrict': '1',
            'X-U-Aid': '',
            'X-Client-Info': '{"timezone":"Asia/Jakarta"}',
            'X-No-High-Risk-Restrict': '0',
            'X-Request-Lang': 'en',
            Referer: 'https://moviebox01.com/web/searchResult?keyword=Avengers',
          },
          body: JSON.stringify({ keyword: 'Avengers', page: 1, perPage: 0, subjectType: 0 }),
          signal: AbortSignal.timeout(20000),
        });
        const exactJson = await exact.json().catch(() => null);
        entry.exactWebHeaders = {
          status: exact.status,
          code: exactJson?.code ?? null,
          message: exactJson?.message ?? null,
          itemCount: Array.isArray(exactJson?.data?.items) ? exactJson.data.items.length : null,
        };
      }
      api.v2.bootstrapSearch[label] = entry;
    } catch (e) {
      api.v2.bootstrapSearch[label] = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }

  // v6: play matrix with the exact web header contract (Bearer token, NO
  // X-Client-Token) across channels, to find which titles return full
  // streams instead of the 23s preview placeholder.
  api.v2.playMatrix = [];
  try {
    const boot = await apiFetch('/wefeed-h5api-bff/country-code', { headers: { Authorization: '' } });
    let token = '';
    try { token = JSON.parse(boot.headers.get('x-user') ?? '')?.token ?? ''; } catch { /* ignore */ }
    const webHeaders = {
      Accept: 'application/json',
      'User-Agent': USER_AGENT,
      Authorization: `Bearer ${token}`,
      'X-Vip-Restrict': '1',
      'X-U-Aid': '',
      'X-Client-Info': '{"timezone":"Asia/Jakarta"}',
      'X-No-High-Risk-Restrict': '0',
      'X-Request-Lang': 'en',
    };
    const targets = [];
    for (const [channel, channelId, sort] of [
      ['movie', 1, 'Latest'],
      ['series', 2, 'Latest'],
      ['anime', 1006, 'Hottest'],
      ['short', 7, 'Latest'],
    ]) {
      const r = await apiFetch('/wefeed-h5api-bff/subject/filter', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...auth },
        body: { page: 1, perPage: 6, channelId, sort },
      });
      const items = r.json?.data?.items ?? [];
      for (const item of items.slice(0, 3)) {
        targets.push({
          channel,
          title: item?.title,
          subjectId: item?.subjectId != null ? String(item.subjectId) : null,
          detailPath: item?.detailPath,
          subjectType: item?.subjectType,
          corner: item?.corner ?? null,
          hasResource: item?.hasResource ?? null,
        });
      }
    }
    for (const target of targets) {
      if (!target.subjectId || !target.detailPath) continue;
      const se = target.subjectType === 1 ? 0 : 1;
      const ep = target.subjectType === 1 ? 0 : 1;
      try {
        const res = await fetch(
          `${API}/wefeed-h5api-bff/subject/play?subjectId=${target.subjectId}&se=${se}&ep=${ep}&detailPath=${encodeURIComponent(target.detailPath)}`,
          {
            headers: {
              ...webHeaders,
              Referer: `https://moviebox01.com/movies/${target.detailPath}?id=${target.subjectId}&type=/movie/detail&detailSe=${se}&detailEp=${ep}&lang=en`,
            },
            signal: AbortSignal.timeout(20000),
          },
        );
        const json = await res.json().catch(() => null);
        const data = json?.data ?? {};
        api.v2.playMatrix.push({
          ...target,
          se,
          ep,
          status: res.status,
          code: json?.code ?? null,
          hasResource: data.hasResource ?? null,
          vipLocked: data.vipLocked ?? null,
          limited: data.limited ?? null,
          freeNum: data.freeNum ?? null,
          streams: (data.streams ?? []).map((s) => ({
            resolutions: s?.resolutions ?? null,
            duration: s?.duration ?? null,
            size: s?.size ?? null,
            vipLocked: s?.vipLocked ?? null,
          })),
          hls: (data.hls ?? []).map((s) => ({ resolutions: s?.resolutions ?? null, duration: s?.duration ?? null })),
          dashCount: (data.dash ?? []).length,
        });
      } catch (e) {
        api.v2.playMatrix.push({ ...target, error: String(e?.message ?? e).slice(0, 120) });
      }
    }
  } catch (e) {
    api.v2.playMatrix.push({ error: String(e?.message ?? e).slice(0, 160) });
  }

  // captions for the first stream found
  if (firstStreamId) {
    try {
      const r = await apiFetch(
        `/wefeed-h5api-bff/subject/caption?format=MP4&id=${firstStreamId}&subjectId=${THOR_ID}&detailPath=${THOR_DETAIL}`,
      );
      const captions = r.json?.data?.captions ?? [];
      api.caption = {
        status: r.status,
        code: r.json?.code ?? null,
        count: Array.isArray(captions) ? captions.length : null,
        languages: Array.isArray(captions)
          ? captions.map((c) => ({ lan: c?.lan, lanName: c?.lanName, url: c?.url ? mediaRef(c.url) : null }))
          : [],
      };
    } catch (e) {
      api.caption = { error: String(e?.message ?? e).slice(0, 160) };
    }
  }
}

// ---------------------------------------------------------------------------
// Chromium sniffing: what the real pages request
// ---------------------------------------------------------------------------

async function probeBrowser(report) {
  const pages = [
    ['moviebox01-home', 'https://moviebox01.com/'],
    ['moviebox01-movie', 'https://moviebox01.com/web/movie'],
    ['moviebox01-tv', 'https://moviebox01.com/web/tv-series'],
    ['moviebox01-search', 'https://moviebox01.com/web/searchResult?keyword=Avengers'],
    ['moviebox01-detail', `https://moviebox01.com/detail/${THOR_DETAIL}`],
    ['official-home', 'https://officialmoviebox.com/'],
  ];
  report.browser = {};
  let chromium;
  try {
    ({ chromium } = await import('playwright'));
  } catch (e) {
    report.browser.error = `playwright unavailable: ${String(e?.message ?? e).slice(0, 160)}`;
    return;
  }
  const browser = await chromium.launch({ args: ['--no-sandbox'] });
  try {
    for (const [label, url] of pages) {
      const entry = { url, requests: [], errors: [] };
      report.browser[label] = entry;
      const context = await browser.newContext({ userAgent: USER_AGENT, locale: 'id-ID', timezoneId: 'Asia/Jakarta' });
      const page = await context.newPage();
      const seen = new Map();
      page.on('response', async (res) => {
        const reqUrl = res.url();
        if (!reqUrl.includes('h5-api.aoneroom.com')) return;
        const key = `${res.request().method()} ${redactUrl(reqUrl)}`;
        if (seen.has(key)) return;
        seen.set(key, true);
        const item = { request: key, status: res.status() };
        try {
          const json = await res.json();
          item.code = json?.code ?? null;
          item.dataKeys = json?.data && typeof json.data === 'object' ? Object.keys(json.data) : null;
          const sections = collectSections(json?.data);
          if (sections.length) item.sections = sections.slice(0, 60);
          const list = json?.data?.subjectList ?? json?.data?.items;
          if (Array.isArray(list)) {
            item.subjectCount = list.length;
            item.firstSubject = subjectSummary(list[0]);
          }
          // keep the query values that identify catalogue calls (ids/tab/host),
          // never tokens
          const u = new URL(reqUrl);
          item.query = Object.fromEntries(
            [...u.searchParams.entries()].filter(([k]) => !/token|sign|auth/i.test(k)),
          );
          const body = res.request().postData();
          if (body) {
            try {
              const parsed = JSON.parse(body);
              item.postKeys = Object.keys(parsed);
              item.postSample = Object.fromEntries(
                Object.entries(parsed).filter(([k]) => !/token|sign|auth/i.test(k)),
              );
            } catch { /* non-JSON body */ }
          }
        } catch { /* non-JSON response */ }
        entry.requests.push(item);
      });
      try {
        await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 45000 });
        await page.waitForTimeout(9000);
        entry.finalUrl = page.url();
        entry.title = await page.title();
        entry.bodyTextSample = (await page.evaluate(() => document.body?.innerText ?? ''))
          .replace(/\s+/g, ' ')
          .slice(0, 600);
      } catch (e) {
        entry.errors.push(String(e?.message ?? e).slice(0, 200));
      } finally {
        await context.close().catch(() => {});
      }
    }
    await probeSession(report, browser);
  } finally {
    await browser.close().catch(() => {});
  }
}

// ---------------------------------------------------------------------------
// v3: real web session — what makes search/player work in the browser?
// Records header/cookie/storage NAMES and shapes only; token values are used
// inside the page for replay attempts and never leave it.
// ---------------------------------------------------------------------------

function sanitizeHeaders(headers) {
  const out = {};
  for (const [k, v] of Object.entries(headers ?? {})) {
    const key = k.toLowerCase();
    if (key === 'cookie') {
      out.cookieNames = String(v).split(';').map((c) => c.trim().split('=')[0]).filter(Boolean);
    } else if (/authorization|token|sign|auth/.test(key)) {
      out[key] = { present: true, length: String(v).length, scheme: String(v).split(' ')[0].slice(0, 12) };
    } else if (key.startsWith('x-') || key === 'origin' || key === 'referer' || key === 'content-type') {
      out[key] = String(v).slice(0, 120);
    }
  }
  return out;
}

async function probeSession(report, browser) {
  const session = (report.session = { requests: [], errors: [] });
  const context = await browser.newContext({
    userAgent: USER_AGENT,
    locale: 'id-ID',
    timezoneId: 'Asia/Jakarta',
  });
  const page = await context.newPage();
  // v5: capture the exact Authorization the page itself sends to search
  // (kept in memory only) so node-side replay can separate token vs headers.
  let capturedSearchHeaders = null;
  page.on('request', (req) => {
    if (req.url().includes('/subject/search') && req.method() === 'POST' && !capturedSearchHeaders) {
      capturedSearchHeaders = req.headers();
    }
  });
  page.on('response', async (res) => {
    const reqUrl = res.url();
    const interesting =
      reqUrl.includes('h5-api.aoneroom.com') || /unlock|ad[-_/]?reward|watch[-_/]?ad/i.test(reqUrl);
    if (!interesting) return;
    const item = {
      request: `${res.request().method()} ${redactUrl(reqUrl)}`,
      status: res.status(),
      requestHeaders: sanitizeHeaders(res.request().headers()),
      responseHeaderNames: Object.keys(res.headers()),
      xUserPresent: Boolean(res.headers()['x-user']),
      setCookieNames: (res.headers()['set-cookie'] ?? '')
        .split('\n')
        .map((c) => c.trim().split('=')[0])
        .filter(Boolean),
    };
    try {
      const json = await res.json();
      item.code = json?.code ?? null;
      item.message = json?.message ?? null;
      const data = json?.data ?? {};
      if (Array.isArray(data.items)) item.itemCount = data.items.length;
      if (Array.isArray(data.subjectList)) item.subjectCount = data.subjectList.length;
      if ('hasResource' in data) {
        item.hasResource = data.hasResource;
        item.vipLocked = data.vipLocked ?? null;
        item.limited = data.limited ?? null;
        item.groups = {};
        for (const key of ['streams', 'hls', 'dash']) {
          const list = Array.isArray(data[key]) ? data[key] : [];
          item.groups[key] = list.map((s) => ({
            resolutions: s?.resolutions ?? null,
            duration: s?.duration ?? null,
            size: s?.size ?? null,
            vipLocked: s?.vipLocked ?? null,
          }));
        }
      }
      const body = res.request().postData();
      if (body) {
        try {
          const parsed = JSON.parse(body);
          item.postKeys = Object.keys(parsed);
          item.postSample = Object.fromEntries(
            Object.entries(parsed).filter(([k]) => !/token|sign|auth/i.test(k)),
          );
        } catch { /* non-JSON */ }
      }
    } catch { /* non-JSON */ }
    session.requests.push(item);
  });

  try {
    await page.goto('https://moviebox01.com/web/searchResult?keyword=Avengers', {
      waitUntil: 'domcontentloaded',
      timeout: 45000,
    });
    await page.waitForTimeout(9000);
    session.afterSearchUrl = page.url();
    session.cookies = (await context.cookies()).map((c) => ({
      name: c.name,
      domain: c.domain,
      valueLength: c.value.length,
      httpOnly: c.httpOnly,
    }));
    session.storage = await page.evaluate(() => {
      const describe = (store) =>
        Object.keys(store).map((k) => ({ key: k, valueLength: String(store.getItem(k) ?? '').length }));
      return { local: describe(localStorage), session: describe(sessionStorage) };
    });

    // In-page replay: cookies ride along with credentials:'include'; also try
    // every storage value that looks like a JWT as a Bearer token. Only the
    // winning key NAME is reported, never a value.
    session.inPageSearch = await page.evaluate(async () => {
      const api = 'https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/search';
      const bodies = [
        ['perPage0-subjectType0', { keyword: 'Avengers', page: 1, perPage: 0, subjectType: 0 }],
        ['perPage20', { keyword: 'Avengers', page: 1, perPage: 20 }],
      ];
      const attempts = [];
      const run = async (label, headers, body, credentials) => {
        try {
          const res = await fetch(api, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', ...headers },
            body: JSON.stringify(body),
            credentials,
          });
          const json = await res.json().catch(() => null);
          attempts.push({
            label,
            status: res.status,
            code: json?.code ?? null,
            message: json?.message ?? null,
            itemCount: Array.isArray(json?.data?.items) ? json.data.items.length : null,
            xUserPresent: Boolean(res.headers.get('x-user')),
          });
        } catch (e) {
          attempts.push({ label, error: String(e?.message ?? e).slice(0, 120) });
        }
      };
      for (const [label, body] of bodies) {
        await run(`credentials-include:${label}`, {}, body, 'include');
        await run(`credentials-omit:${label}`, {}, body, 'omit');
      }
      const jwtLike = (v) => typeof v === 'string' && v.split('.').length === 3 && v.length > 40;
      const candidates = [];
      for (const storeName of ['localStorage', 'sessionStorage']) {
        const store = window[storeName];
        for (const k of Object.keys(store)) {
          const v = store.getItem(k) ?? '';
          if (jwtLike(v)) candidates.push([`${storeName}:${k}`, v]);
          try {
            const parsed = JSON.parse(v);
            const walk = (o, path) => {
              if (!o || typeof o !== 'object') return;
              for (const [kk, vv] of Object.entries(o)) {
                if (jwtLike(vv)) candidates.push([`${storeName}:${k}.${path}${kk}`, vv]);
                else if (vv && typeof vv === 'object') walk(vv, `${path}${kk}.`);
              }
            };
            walk(parsed, '');
          } catch { /* not JSON */ }
        }
      }
      attempts.push({ label: 'jwt-candidates', keys: candidates.map(([k]) => k) });
      for (const [key, token] of candidates.slice(0, 8)) {
        await run(`bearer-from:${key}`, { Authorization: `Bearer ${token}` }, bodies[0][1], 'omit');
        await run(`bearer+cookie-header-blocked:${key}`, { Authorization: `Bearer ${token}` }, bodies[0][1], 'include');
      }
      return attempts;
    });

    // v4: the web search request carries Bearer <mb_token cookie>. Replay
    // from inside the page using that cookie value (never recorded), and
    // scan the JS bundles for the header/source constants the player uses.
    session.inPageMbToken = await page.evaluate(async () => {
      const cookie = document.cookie
        .split(';')
        .map((c) => c.trim())
        .find((c) => c.startsWith('mb_token='));
      const token = cookie ? decodeURIComponent(cookie.slice('mb_token='.length)) : '';
      const attempts = [{ label: 'mb_token-cookie', present: Boolean(token), length: token.length }];
      const webHeaders = {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
        'X-Vip-Restrict': '1',
        'X-U-Aid': '',
        'X-Client-Info': '{"timezone":"Asia/Jakarta"}',
        'X-No-High-Risk-Restrict': '0',
        'X-Request-Lang': 'en',
      };
      const run = async (label, url, init) => {
        try {
          const res = await fetch(url, init);
          const json = await res.json().catch(() => null);
          const data = json?.data ?? {};
          attempts.push({
            label,
            status: res.status,
            code: json?.code ?? null,
            message: json?.message ?? null,
            itemCount: Array.isArray(data.items) ? data.items.length : null,
            hasResource: data.hasResource ?? null,
            streams: (data.streams ?? []).map((s) => ({
              resolutions: s?.resolutions ?? null,
              duration: s?.duration ?? null,
              size: s?.size ?? null,
            })),
            hlsCount: (data.hls ?? []).length,
            dashCount: (data.dash ?? []).length,
          });
        } catch (e) {
          attempts.push({ label, error: String(e?.message ?? e).slice(0, 120) });
        }
      };
      if (token) {
        await run('search-bearer-mb_token', 'https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/search', {
          method: 'POST',
          headers: webHeaders,
          body: JSON.stringify({ keyword: 'Avengers', page: 1, perPage: 0, subjectType: 0 }),
        });
        await run(
          'play-bearer-mb_token',
          'https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/play?subjectId=305387159886909224&se=0&ep=0&detailPath=thor-UejyJcWFym',
          { headers: webHeaders },
        );
        await run(
          'play-bearer-mb_token-vip0',
          'https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/play?subjectId=305387159886909224&se=0&ep=0&detailPath=thor-UejyJcWFym',
          { headers: { ...webHeaders, 'X-Vip-Restrict': '0' } },
        );
      }
      return attempts;
    });

    // v5 replay matrix with the captured page Authorization (never logged)
    session.capturedReplay = [];
    if (capturedSearchHeaders?.authorization) {
      const captured = capturedSearchHeaders;
      const variants = [
        ['captured-exact', { ...captured }],
        ['captured-no-client-token', { ...captured, 'x-client-token': undefined }],
        [
          'bearer-only-web-headers',
          {
            'Content-Type': 'application/json',
            Authorization: captured.authorization,
            'X-Vip-Restrict': '1',
            'X-U-Aid': '',
            'X-Client-Info': '{"timezone":"Asia/Jakarta"}',
            'X-No-High-Risk-Restrict': '0',
            'X-Request-Lang': 'en',
            Referer: 'https://moviebox01.com/web/searchResult?keyword=Avengers',
            'User-Agent': USER_AGENT,
          },
        ],
      ];
      for (const [label, headers] of variants) {
        const clean = Object.fromEntries(Object.entries(headers).filter(([, v]) => v !== undefined));
        try {
          const res = await fetch(`${API}/wefeed-h5api-bff/subject/search`, {
            method: 'POST',
            headers: clean,
            body: JSON.stringify({ keyword: 'Avengers', page: 1, perPage: 0, subjectType: 0 }),
            signal: AbortSignal.timeout(20000),
          });
          const json = await res.json().catch(() => null);
          session.capturedReplay.push({
            label,
            status: res.status,
            code: json?.code ?? null,
            message: json?.message ?? null,
            itemCount: Array.isArray(json?.data?.items) ? json.data.items.length : null,
            headerNames: Object.keys(clean),
          });
        } catch (e) {
          session.capturedReplay.push({ label, error: String(e?.message ?? e).slice(0, 120) });
        }
      }
    }

    session.bundleScan = await page.evaluate(async () => {
      const patterns = [
        'mb_token', 'mb_guest_token', 'tokenCookieKey', 'passport', 'Authorization', 'Bearer',
        'x-user', 'X-Source', 'subject/play', 'adUnlock', 'watchTimeLimit', 'x-u-aid',
      ];
      const scriptUrls = [...document.querySelectorAll('script[src]')].map((s) => s.src);
      const hits = [];
      for (const url of scriptUrls.slice(0, 40)) {
        try {
          const text = await (await fetch(url)).text();
          for (const pattern of patterns) {
            let idx = text.indexOf(pattern);
            let count = 0;
            while (idx >= 0 && count < 2) {
              hits.push({
                pattern,
                script: url.split('/').pop(),
                snippet: text.slice(Math.max(0, idx - 90), idx + 130).replace(/\s+/g, ' '),
              });
              idx = text.indexOf(pattern, idx + pattern.length);
              count++;
            }
          }
        } catch { /* skip */ }
      }
      return { scriptCount: scriptUrls.length, hits: hits.slice(0, 60) };
    });

    // Player page in the same session: what does it request, and does an
    // in-page play replay return more than the 23s preview?
    await page.goto(
      `https://moviebox01.com/movies/${THOR_DETAIL}?id=${THOR_ID}&type=/movie/detail&detailSe=&detailEp=&lang=en`,
      { waitUntil: 'domcontentloaded', timeout: 45000 },
    );
    await page.waitForTimeout(12000);
    session.playerUrl = page.url();
    session.playerTextSample = (await page.evaluate(() => document.body?.innerText ?? ''))
      .replace(/\s+/g, ' ')
      .slice(0, 800);
    session.inPagePlay = await page.evaluate(
      async ({ subjectId, detailPath }) => {
        const attempts = [];
        const urls = [
          ['plain', `https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/play?subjectId=${subjectId}&se=0&ep=0&detailPath=${detailPath}`],
          ['sign0', `https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/play?subjectId=${subjectId}&se=0&ep=0&detailPath=${detailPath}&streamSignType=0`],
        ];
        for (const [label, url] of urls) {
          for (const credentials of ['include', 'omit']) {
            try {
              const res = await fetch(url, { credentials });
              const json = await res.json().catch(() => null);
              const data = json?.data ?? {};
              attempts.push({
                label: `${label}:${credentials}`,
                status: res.status,
                code: json?.code ?? null,
                message: json?.message ?? null,
                hasResource: data.hasResource ?? null,
                vipLocked: data.vipLocked ?? null,
                limited: data.limited ?? null,
                freeNum: data.freeNum ?? null,
                streams: (data.streams ?? []).map((s) => ({
                  resolutions: s?.resolutions ?? null,
                  duration: s?.duration ?? null,
                  size: s?.size ?? null,
                })),
                hlsCount: (data.hls ?? []).length,
                dashCount: (data.dash ?? []).length,
              });
            } catch (e) {
              attempts.push({ label: `${label}:${credentials}`, error: String(e?.message ?? e).slice(0, 120) });
            }
          }
        }
        return attempts;
      },
      { subjectId: THOR_ID, detailPath: THOR_DETAIL },
    );
  } catch (e) {
    session.errors.push(String(e?.message ?? e).slice(0, 200));
  } finally {
    await context.close().catch(() => {});
  }
}

// ---------------------------------------------------------------------------

async function main() {
  const report = { observedAt: new Date().toISOString(), apiHost: new URL(API).host };
  await probeApi(report);
  await probeBrowser(report);
  const output = process.env.MOVIEBOX_PROBE_OUTPUT;
  if (output) await writeFile(output, `${JSON.stringify(report, null, 2)}\n`);
  console.log(JSON.stringify(report, null, 2));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch((e) => {
    console.error(e);
    process.exitCode = 1;
  });
}
