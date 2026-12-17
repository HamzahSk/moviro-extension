import { chromium } from 'playwright';
import { appendFile, writeFile } from 'node:fs/promises';

const movieBase = (process.env.LK21_MOVIE_URL ?? 'https://tv13.lk21official.cc').replace(/\/$/, '');
const seriesBase = (process.env.LK21_SERIES_URL ?? 'https://tv1.nontondrama.vip').replace(/\/$/, '');
const outputPath = process.env.LK21_AUDIT_OUTPUT ?? 'lk21-catalogue-audit.json';
const paths = [
  ['Film Terbaru', `${movieBase}/latest/`],
  ['Film Populer', `${movieBase}/populer/`],
  ['Top Movies / Box Office', `${movieBase}/top-movie-today/`],
  ['Film Rating Tertinggi', `${movieBase}/rating/`],
  ...[
    'action', 'adventure', 'animation', 'comedy', 'crime', 'drama', 'fantasy',
    'horror', 'mystery', 'romance', 'sci-fi', 'thriller', 'war',
  ].map((genre) => [genre, `${movieBase}/genre/${genre}/`]),
  ['Series Terbaru', `${seriesBase}/latest/`],
  ['Series Populer', `${seriesBase}/populer/`],
  ['Series Ongoing', `${seriesBase}/series/ongoing/`],
  ['Series Komplit', `${seriesBase}/series/complete/`],
  ['Drama Asia', `${seriesBase}/series/asian/`],
  ['West Series', `${seriesBase}/series/west/`],
];

const cardSelectors = 'article[itemscope], article, .movie-item, .film-item, .poster-item, .item';
const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({
  userAgent: 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
  viewport: { width: 1440, height: 1000 },
});
const report = {
  inspectedAt: new Date().toISOString(),
  browser: 'Chromium via Playwright',
  movieBase,
  seriesBase,
  categories: [],
  detailProbe: null,
};

async function inspect(page, url) {
  try {
    const response = await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 35000 });
    await page.waitForTimeout(800);
    const data = await page.evaluate(({ cardSelectors }) => {
      const cards = [...document.querySelectorAll(cardSelectors)];
      const seen = new Set();
      const titles = [];
      for (const card of cards) {
        const link = card.querySelector('a[href]');
        if (!link) continue;
        const href = link.href;
        if (!href || seen.has(href)) continue;
        seen.add(href);
        const image = card.querySelector('img');
        const title = card.querySelector('h3, h2, [itemprop="name"]')?.textContent?.trim()
          || link.getAttribute('title')?.trim()
          || image?.alt?.trim()
          || link.textContent?.trim()
          || '';
        if (title) titles.push({ title, href, poster: image?.currentSrc || image?.src || '' });
      }
      const next = document.querySelector(
        'a[rel="next"], .pagination a.next, .pagination .next a, nav.pagination a.next, .page-numbers.next, a.next.page-numbers, .pagination a[aria-label*="Next"]',
      );
      return {
        pageTitle: document.title,
        cardCount: titles.length,
        cards: titles.slice(0, 8),
        hasNext: Boolean(next?.href && !next.closest('.disabled')),
        nextHref: next?.href || null,
        paginationText: document.querySelector('.pagination, nav[aria-label*="Pagination"]')?.innerText?.trim()?.slice(0, 300) || '',
      };
    }, { cardSelectors });
    return { requestedUrl: url, status: response?.status() ?? null, finalUrl: page.url(), ...data };
  } catch (error) {
    return { requestedUrl: url, error: String(error).slice(0, 500), cardCount: 0, cards: [], hasNext: false };
  }
}

try {
  const page = await context.newPage();
  for (const [name, url] of paths) {
    const first = await inspect(page, url);
    let pageTwo = null;
    if (first.hasNext) {
      const secondUrl = first.nextHref || `${url.replace(/\/$/, '')}/page/2/`;
      pageTwo = await inspect(page, secondUrl);
    }
    report.categories.push({ name, firstPage: first, ...(pageTwo ? { nextPage: pageTwo } : {}) });
    console.log(`${name}: HTTP ${first.status ?? 'n/a'}, ${first.cardCount} cards, next=${first.hasNext}`);
  }

  const sample = report.categories.flatMap(({ firstPage }) => firstPage.cards ?? [])[0];
  if (sample?.href) {
    try {
      const response = await page.goto(sample.href, { waitUntil: 'domcontentloaded', timeout: 35000 });
      await page.waitForTimeout(800);
      const detail = await page.evaluate(() => {
        const relatedSections = [...document.querySelectorAll(
          '.related, .related-posts, .related-movies, .related-films, .recommendations, .similar, #related, #recommendations, .you-may-like, [class*=related], [id*=related], [class*=recommend], [id*=recommend], [class*=similar]',
        )];
        const related = new Map();
        for (const section of relatedSections) {
          let cards = [...section.querySelectorAll('article, .movie-item, .film-item, .poster-item, .item')];
          if (!cards.length) cards = section.matches('a[href]') ? [section] : [...section.querySelectorAll('a[href]')];
          for (const card of cards) {
            const link = card.matches('a[href]') ? card : card.querySelector('a[href]');
            if (!link?.href || related.has(link.href)) continue;
            const image = card.querySelector('img');
            related.set(link.href, {
              title: card.querySelector('h3, h2, [itemprop="name"]')?.textContent?.trim()
                || link.getAttribute('title')?.trim() || image?.alt?.trim() || link.textContent?.trim() || '',
              href: link.href,
            });
          }
        }
        const metadataRows = [...document.querySelectorAll(
          '.detail p, .detail li, .details p, .details li, .meta-info p, .meta-info li, .movie-info p, .movie-info li, .info p, .info li, dl > div, table tr',
        )].map((row) => row.innerText.trim().replace(/\s+/g, ' ')).filter(Boolean).slice(0, 40);
        return {
          pageTitle: document.title,
          heading: document.querySelector('h1')?.innerText?.trim() || '',
          synopsisFound: Boolean(document.querySelector('div.synopsis, [itemprop="description"], meta[property="og:description"]')),
          genreLinks: [...document.querySelectorAll('main a[href*="/genre/"], .meta-info a[href*="/genre/"], a[rel="tag"]')]
            .map((a) => a.innerText.trim()).filter(Boolean).slice(0, 20),
          metadataRows,
          actorNodes: document.querySelectorAll('[itemprop="actor"], .cast a, .casts a, .actors a, .movie-cast a, a[href*="/actor/"], a[href*="/cast/"]').length,
          relatedCount: related.size,
          relatedSamples: [...related.values()].slice(0, 10),
        };
      });
      report.detailProbe = { requestedUrl: sample.href, status: response?.status() ?? null, ...detail };
      console.log(`Detail probe: HTTP ${report.detailProbe.status ?? 'n/a'}, related=${detail.relatedCount}, actorNodes=${detail.actorNodes}`);
    } catch (error) {
      report.detailProbe = { requestedUrl: sample.href, error: String(error).slice(0, 500) };
    }
  }
} finally {
  await browser.close();
}

await writeFile(outputPath, `${JSON.stringify(report, null, 2)}\n`);
const reachable = report.categories.filter(({ firstPage }) => firstPage.status >= 200 && firstPage.status < 400).length;
console.log(`Saved ${report.categories.length} category observations (${reachable} pages returned HTTP 2xx/3xx) to ${outputPath}`);
if (process.env.GITHUB_STEP_SUMMARY) {
  const rows = report.categories.map(({ name, firstPage, nextPage }) => {
    const status = firstPage.status ?? 'n/a';
    const next = firstPage.hasNext ? `yes (${nextPage?.cardCount ?? 'not fetched'} cards on following page)` : 'no';
    return `| ${name} | ${status} | ${firstPage.cardCount ?? 0} | ${next} |`;
  });
  const summary = [
    '## LK21 catalogue audit (Chromium)',
    `Observed ${reachable}/${report.categories.length} category pages with HTTP 2xx/3xx. Full card samples and final URLs are in the uploaded JSON artifact.`,
    '',
    '| Category | HTTP | Cards | Next page |',
    '| --- | ---: | ---: | --- |',
    ...rows,
    '',
    `### Detail sample: ${report.detailProbe?.status ?? 'not available'} HTTP; ${report.detailProbe?.relatedCount ?? 0} related links; ${report.detailProbe?.actorNodes ?? 0} actor nodes`,
    `Metadata rows and recommendation samples are in the JSON artifact.`,
    ''
  ].join('\n');
  await appendFile(process.env.GITHUB_STEP_SUMMARY, summary);
}
// This is a live-site observation artifact, not a CI gate: upstream outages or
// anti-bot challenges must not break a plugin build or pull request validation.
