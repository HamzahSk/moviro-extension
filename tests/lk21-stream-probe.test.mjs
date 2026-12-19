// Offline tests for the pure helpers in scripts/lk21-stream-probe.mjs.
// Fixture IDs are synthetic; shapes mirror live LK21 player markup.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  parseVideoNodeRef,
  extractPlayerRefsFromHtml,
  sortPlayers,
  playCdnSlug,
  classifyEmbed,
  parseMasterPlaylist,
  redactUrlForSummary,
  escapeWorkflowValue,
  redactLongTokens,
  grHash,
  leadingZeroBits,
  leadingZeroBitsOfBytes,
  solvePow,
  solvePowSha256,
  extractPowSnippets,
  b64urlEncode,
  b64urlDecode,
} from '../scripts/lk21-stream-probe.mjs';

const DETAIL_SNIPPET = `
  <iframe id="main-player" src="https://videonode.de/iframe3/p2p/2mUBBmhmPEAKpgUEf8yPYg?v=1"></iframe>
  <ul id="player-list">
    <li><a href="https://videonode.de/iframe3/p2p/2mUBBmhmPEAKpgUEf8yPYg" class="active"
           data-url="https://videonode.de/iframe3/p2p/2mUBBmhmPEAKpgUEf8yPYg" data-server="p2p">P2P</a></li>
    <li><a href="https://videonode.de/iframe3/cast/2rlvShgwrGEbqB7yEyDIbA"
           data-url="https://videonode.de/iframe3/cast/2rlvShgwrGEbqB7yEyDIbA" data-server="cast">CAST</a></li>
    <li><a href="https://videonode.de/iframe3/hydrax/E_vdW8gguInZ_bFcLB3nbw"
           data-url="https://videonode.de/iframe3/hydrax/E_vdW8gguInZ_bFcLB3nbw" data-server="hydrax">HYDRAX</a></li>
  </ul>
  <select id="player-select">
    <option value="https://videonode.de/iframe3/p2p/2mUBBmhmPEAKpgUEf8yPYg" data-server="p2p" selected>GANTI PLAYER P2P</option>
  </select>`;

test('parseVideoNodeRef reads host/id and drops the ?v=1 query', () => {
  assert.deepEqual(
    parseVideoNodeRef('https://videonode.de/iframe3/p2p/2mUBBmhmPEAKpgUEf8yPYg?v=1'),
    {
      origin: 'https://videonode.de',
      host: 'p2p',
      id: '2mUBBmhmPEAKpgUEf8yPYg',
      rawUrl: 'https://videonode.de/iframe3/p2p/2mUBBmhmPEAKpgUEf8yPYg?v=1',
    },
  );
});

test('parseVideoNodeRef accepts mobile/ cast URLs and rejects foreign paths', () => {
  const cast = parseVideoNodeRef('https://videonode.de/mobile/cast/AbC123_-x');
  assert.equal(cast.host, 'cast');
  assert.equal(cast.id, 'AbC123_-x');
  assert.equal(parseVideoNodeRef('https://example.com/watch/abc'), null);
  assert.equal(parseVideoNodeRef(''), null);
  assert.equal(parseVideoNodeRef(null), null);
});

test('extractPlayerRefsFromHtml finds all three servers, deduped, p2p first', () => {
  const players = extractPlayerRefsFromHtml(DETAIL_SNIPPET);
  assert.deepEqual(players.map((p) => p.server), ['p2p', 'cast', 'hydrax']);
  assert.equal(new Set(players.map((p) => p.url)).size, 3);
});

test('sortPlayers ranks known servers and keeps unknown ones last', () => {
  const sorted = sortPlayers([
    { server: 'hydrax', url: 'https://videonode.de/iframe3/hydrax/a' },
    { server: 'other', url: 'https://videonode.de/iframe3/other/b' },
    { server: 'p2p', url: 'https://videonode.de/iframe3/p2p/c' },
  ]);
  assert.deepEqual(sorted.map((p) => p.server), ['p2p', 'hydrax', 'other']);
});

test('playCdnSlug drops the ?cb=3 cache-buster query', () => {
  assert.equal(playCdnSlug('https://playcdn.de/MjFmZjBjY2E2ZWFmM2YyMaR7QSxnc7w?cb=3'), 'MjFmZjBjY2E2ZWFmM2YyMaR7QSxnc7w');
  assert.equal(playCdnSlug('https://playcdn.de/a/b/xyz_1-2'), 'xyz_1-2');
});

test('classifyEmbed routes playcdn, hydrax-abyss, direct HLS and SPA embeds', () => {
  assert.equal(classifyEmbed('https://playcdn.de/abc?cb=3', 'p2p'), 'playcdn');
  assert.equal(classifyEmbed('https://stream.playcdn.de/x', 'cast'), 'playcdn');
  assert.equal(classifyEmbed('https://abyssplayer.com/v/abc', 'hydrax'), 'hydraxAbyss');
  assert.equal(classifyEmbed('https://playhydrax.com/v/abc', 'cast'), 'hydraxAbyss');
  assert.equal(classifyEmbed('https://cdn.example/master.m3u8?sig=1', 'cast'), 'directHls');
  assert.equal(classifyEmbed('https://embed.example/watch/abc', 'cast'), 'spa');
  assert.equal(classifyEmbed('not a url', 'p2p'), 'unknown');
});

test('parseMasterPlaylist resolves variants, sorted by bandwidth desc', () => {
  const master = [
    '#EXTM3U',
    '#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360',
    '360.m3u8',
    '#EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720',
    'https://cdn.example/hls/720.m3u8?sig=keepme',
    '#EXT-X-STREAM-INF:BANDWIDTH=1400000,RESOLUTION=854x480',
    '/hls/480.m3u8',
  ].join('\n');
  const variants = parseMasterPlaylist(master, 'https://cdn.example/hls/master.m3u8?sig=keepme');
  assert.deepEqual(variants.map((v) => v.resolution), ['1280x720', '854x480', '640x360']);
  assert.equal(variants[1].url, 'https://cdn.example/hls/480.m3u8');
  assert.equal(variants[0].url, 'https://cdn.example/hls/720.m3u8?sig=keepme');
});

test('workflow escaping and token redaction for free-form samples', () => {
  assert.equal(escapeWorkflowValue('a%b\nc\rd'), 'a%25b%0Ac%0Dd');
  assert.match(redactLongTokens('tok=ABCDEFGHIJKLMNOPQRSTUVWX rest'), /tok=ABCDEF…\(24\)/);
  assert.equal(redactLongTokens('short value'), 'short value');
});

test('byse grHash is deterministic and solvePow meets its difficulty', () => {
  const a = grHash(Buffer.from('test-nonce:0', 'latin1'));
  const b = grHash(Buffer.from('test-nonce:0', 'latin1'));
  assert.deepEqual([...a], [...b]);
  assert.equal(a.length, 8);
  // Regression vector: the phase-2 buffer pass runs TWICE (frontend `dr`
  // loop, mirrored by MMCrypto.grHash). One pass hashes differently and
  // the server rejects the solution with pow_failed.
  assert.deepEqual([...a], [608533203, 935577272, -207790324, -943442605, 626590783, -1720101505, 530353857, 35878868]);
  const solution = solvePow('test-nonce', 10);
  assert.match(String(solution), /^\d+$/);
  assert.ok(leadingZeroBits(grHash(Buffer.from(`test-nonce:${solution}`, 'latin1'))) >= 10);
  assert.equal(solvePow('anything', 0), '0');
});

test('sha256 pow solver meets its difficulty', () => {
  assert.equal(leadingZeroBitsOfBytes(Buffer.from([0, 0, 0x0f])), 20);
  assert.equal(leadingZeroBitsOfBytes(Buffer.from([0x80])), 0);
  const solution = solvePowSha256('test-nonce', 10);
  assert.match(String(solution), /^\d+$/);
  assert.equal(solvePowSha256('anything', 0), '0');
});

test('extractPowSnippets surfaces the solver code windows', () => {
  const fake = `${'x'.repeat(500)}function solve(nonce,difficulty){let s=0;while(!ok(sha256(nonce+":"+s)))s++;return solution=s}${'y'.repeat(500)}`;
  const snippets = extractPowSnippets(fake);
  assert.match(snippets, /nonce/);
  assert.match(snippets, /solution/);
  assert.equal(extractPowSnippets(''), '');
  assert.equal(extractPowSnippets(null), '');
});

test('b64url round-trips without padding', () => {
  const bytes = Buffer.from([0, 1, 250, 251, 252, 255, 128]);
  const encoded = b64urlEncode(bytes);
  assert.ok(!/[=+/]/.test(encoded));
  assert.deepEqual(b64urlDecode(encoded), bytes);
  assert.deepEqual(b64urlDecode(encoded.replace(/-/g, '+').replace(/_/g, '/')), bytes);
});

test('redactUrlForSummary keeps keys, truncates long signed values', () => {
  const out = redactUrlForSummary('https://cdn.example/x/master.m3u8?token=abcdefghijklmnop&exp=999');
  assert.match(out, /token=abcdef…\(16\)/);
  assert.match(out, /exp=999/);
  assert.equal(redactUrlForSummary('nope'), 'nope');
});
