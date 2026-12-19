// Idlix network observation probe. This only records what Chromium can load normally;
// it does not attempt to bypass site challenges or decode protected media.
// Run with IDLIX_PROBE_URL and Playwright installed. Pure helpers are offline-testable.
import { appendFile, writeFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';

export const DEFAULT_IDLIX_URL = 'https://z4.idlixku.com/movie/dune-2021';

export function redactProbeUrl(raw) {
  try {
    const url = new URL(raw);
    const safeQuery = [...url.searchParams.keys()].map((key) => `${key}=<redacted>`).join('&');
    return `${url.origin}${url.pathname}${safeQuery ? `?${safeQuery}` : ''}`;
  } catch {
    return String(raw || '').slice(0, 300);
  }
}

export function summarizeJson(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return { type: Array.isArray(value) ? 'array' : typeof value };
  const keys = Object.keys(value).slice(0, 60);
  const summary = { keys };
  for (const key of ['kind', 'contentType', 'type', 'title', 'slug', 'total', 'page', 'limit', 'hasNext', 'hasMore', 'nextPage']) {
    const v = value[key];
    if (typeof v === 'string' || typeof v === 'number' || typeof v === 'boolean') summary[key] = v;
  }
  for (const key of ['data', 'results', 'movies', 'series', 'episodes', 'subtitles']) {
    const v = value[key];
    if (Array.isArray(v)) {
      summary[`${key}Count`] = v.length;
      if (v[0] && typeof v[0] === 'object') summary[`${key}ItemKeys`] = Object.keys(v[0]).slice(0, 40);
    }
  }
  for (const key of ['pagination', 'meta', 'pageInfo', 'season']) {
    if (value[key] && typeof value[key] === 'object' && !Array.isArray(value[key])) {
      summary[key] = summarizeJson(value[key]);
    }
  }
  return summary;
}

export async function runProbe({ url = DEFAULT_IDLIX_URL, waitMs = 45_000 } = {}) {
  const { chromium } = await import('playwright');
  const report = {
    url: redactProbeUrl(url),
    startedAt: new Date().toISOString(),
    navigation: null,
    title: null,
    pageText: '',
    requests: [],
    responses: [],
    frames: [],
    errors: [],
    notes: [],
  };
  const browser = await chromium.launch({ headless: true });
  const context = await browser.newContext({
    userAgent: 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
    viewport: { width: 1365, height: 900 },
    locale: 'id-ID',
  });
  const page = await context.newPage();
  page.on('request', (request) => {
    if (report.requests.length < 1200) {
      report.requests.push({ method: request.method(), url: redactProbeUrl(request.url()), resourceType: request.resourceType() });
    }
  });
  page.on('response', async (response) => {
    const request = response.request();
    const entry = {
      status: response.status(),
      url: redactProbeUrl(response.url()),
      resourceType: request.resourceType(),
      contentType: response.headers()['content-type'] || '',
    };
    if (/json/i.test(entry.contentType) && report.responses.length < 400) {
      try {
        const body = await response.text();
        if (body.length <= 1_000_000) entry.json = summarizeJson(JSON.parse(body));
        else entry.bodyNote = `JSON response skipped (${body.length} bytes)`;
      } catch { /* non-JSON/challenge response: status and content type are enough */ }
    }
    if (report.responses.length < 1200) report.responses.push(entry);
  });
  page.on('requestfailed', (request) => {
    if (report.errors.length < 200) report.errors.push({ url: redactProbeUrl(request.url()), error: request.failure()?.errorText || 'request failed' });
  });
  page.on('pageerror', (error) => {
    if (report.errors.length < 200) report.errors.push({ pageError: String(error).slice(0, 300) });
  });
  try {
    const response = await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 60_000 });
    report.navigation = response ? { status: response.status(), url: redactProbeUrl(response.url()) } : { status: null };
    await page.waitForTimeout(8_000);
    report.title = await page.title().catch(() => null);
    report.pageText = (await page.locator('body').innerText({ timeout: 5_000 }).catch(() => '')).slice(0, 2_000);
    report.frames = page.frames().map((frame) => ({ url: redactProbeUrl(frame.url()), name: frame.name() })).slice(0, 100);

    // Click only visible, ordinary player/play controls. No challenge solving or hidden-token access.
    const controls = page.locator('button, [role="button"], a').filter({ hasText: /^(play|watch|nonton|mulai|putar)(\s|$)/i });
    const count = Math.min(await controls.count().catch(() => 0), 5);
    for (let i = 0; i < count; i++) {
      await controls.nth(i).click({ timeout: 1_500 }).catch(() => {});
      await page.waitForTimeout(1_000);
    }
    if (waitMs > 0) await page.waitForTimeout(Math.min(waitMs, 90_000));
    report.title = await page.title().catch(() => report.title);
    report.pageText = (await page.locator('body').innerText({ timeout: 5_000 }).catch(() => report.pageText)).slice(0, 2_000);
    report.frames = page.frames().map((frame) => ({ url: redactProbeUrl(frame.url()), name: frame.name() })).slice(0, 100);
  } catch (error) {
    report.navigation = report.navigation || { error: String(error).slice(0, 500) };
  } finally {
    report.finishedAt = new Date().toISOString();
    report.requestCount = report.requests.length;
    report.responseCount = report.responses.length;
    report.streamLikeResponses = report.responses.filter((r) => /m3u8|mpd|\.json/i.test(r.url) || /mpegurl|dash\+xml/i.test(r.contentType));
    const output = process.env.IDLIX_PROBE_OUTPUT || 'idlix-network-probe.json';
    await writeFile(output, `${JSON.stringify(report, null, 2)}\n`);
    await browser.close();
    const summary = {
      navigation: report.navigation,
      title: report.title,
      hosts: [...new Set(report.responses.map((item) => {
        try { return new URL(item.url).host; } catch { return ''; }
      }).filter(Boolean))].slice(0, 50),
      apiResponses: report.responses
        .filter((item) => /\/api\//i.test(item.url) && item.json)
        .map(({ status, url: apiUrl, json }) => ({ status, url: apiUrl, json }))
        .slice(0, 35),
      streamLikeResponses: report.streamLikeResponses.slice(0, 35),
      errors: report.errors.slice(0, 12),
      requestCount: report.requestCount,
      responseCount: report.responseCount,
    };
    const serializedSummary = JSON.stringify(summary);
    const escapedSummary = serializedSummary.replace(/%/g, '%25').replace(/\r/g, '%0D').replace(/\n/g, '%0A');
    console.log(`::notice::IDLIX_PROBE_SUMMARY ${escapedSummary}`);
    const markdown = [
      '# Idlix Chromium network probe',
      '',
      `- Navigation: ${JSON.stringify(summary.navigation)}`,
      `- Page title: ${JSON.stringify(summary.title)}`,
      `- Requests/responses: ${summary.requestCount}/${summary.responseCount}`,
      `- Hosts observed: ${summary.hosts.join(', ') || '(none)'}`,
      `- Stream-like responses: ${JSON.stringify(summary.streamLikeResponses)}`,
      '- API response shapes (values omitted):',
      '```json',
      JSON.stringify(summary.apiResponses, null, 2),
      '```',
      `- Errors: ${JSON.stringify(summary.errors)}`,
      '',
      'Signed query values are redacted; the full redacted trace is attached as an artifact.',
      '',
    ].join('\n');
    if (process.env.GITHUB_STEP_SUMMARY) await appendFile(process.env.GITHUB_STEP_SUMMARY, markdown);
    console.log(`Wrote ${output}; navigated=${report.navigation?.status ?? 'failed'}, requests=${report.requestCount}, responses=${report.responseCount}, stream-like=${report.streamLikeResponses.length}`);
  }
  return report;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const waitMs = Number(process.env.IDLIX_PROBE_WAIT_MS || Number(process.env.IDLIX_PROBE_WAIT_SECONDS || 45) * 1000);
  runProbe({ url: process.env.IDLIX_PROBE_URL || DEFAULT_IDLIX_URL, waitMs });
}
