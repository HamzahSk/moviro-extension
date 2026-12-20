import { writeFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';

const output = process.env.MOVIEBOX_AUDIT_OUTPUT;
const api = 'https://h5-api.aoneroom.com';
const origin = 'https://themoviebox.org';
const rankings = [
  ['Trending', '872031290915189720'],
  ['K-Drama: New Release', '4380734070238626200'],
  ['Trending Indonesia', '6528093688173053896'],
];
const report = { observedAt: new Date().toISOString(), host: new URL(api).host, sections: [], errors: [] };
const headers = {
  Accept: 'application/json',
  'User-Agent': 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36',
  'X-Client-Info': '{"timezone":"Asia/Jakarta"}',
  'X-Request-Lang': 'en',
  'X-Client-Token': (() => { const ts = Math.floor(Date.now() / 1000); return `${ts},${createHash('md5').update(String(ts).split('').reverse().join('')).digest('hex')}`; })(),
  Referer: `${origin}/`,
};

for (const [name, id] of rankings) {
  const section = { name, pagesChecked: 0, items: 0, uniqueTitles: 0, hasMore: false };
  const titles = new Set();
  try {
    for (let page = 1; page <= 3; page++) {
      const url = new URL('/wefeed-h5api-bff/ranking-list/content', api);
      url.search = new URLSearchParams({ id, page: String(page), perPage: '30' });
      const response = await fetch(url, { headers, signal: AbortSignal.timeout(12000) });
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      const json = await response.json();
      const data = json?.data;
      const items = Array.isArray(data?.subjectList) ? data.subjectList : [];
      section.pagesChecked++;
      section.items += items.length;
      for (const item of items) if (typeof item?.title === 'string' && item.title.trim()) titles.add(item.title.trim());
      if (!items.length) break;
      // The API's ranking response has no stable pager contract; stop once a short page is returned.
      if (items.length < 30) break;
    }
    section.uniqueTitles = titles.size;
  } catch (error) {
    report.errors.push(`${name}: ${String(error?.message ?? error).slice(0, 160)}`);
  }
  report.sections.push(section);
}

if (output) await writeFile(output, `${JSON.stringify(report, null, 2)}\n`);
console.log(JSON.stringify(report, null, 2));
if (report.sections.every((section) => section.items === 0)) process.exitCode = 1;
