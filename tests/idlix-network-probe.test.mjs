import test from 'node:test';
import assert from 'node:assert/strict';
import { DEFAULT_IDLIX_URL, redactProbeUrl, summarizeJson } from '../scripts/idlix-network-probe.mjs';

test('probe defaults to the reported Idlix movie page', () => {
  assert.equal(DEFAULT_IDLIX_URL, 'https://z4.idlixku.com/movie/dune-2021');
});

test('URL redaction preserves query names but never values', () => {
  assert.equal(
    redactProbeUrl('https://cdn.example/v/master.m3u8?token=secret&expires=123'),
    'https://cdn.example/v/master.m3u8?token=<redacted>&expires=<redacted>',
  );
});

test('JSON summaries expose catalog pagination shape but not row values', () => {
  const result = summarizeJson({
    data: [{ title: 'Dune', slug: 'dune-2021', token: 'private' }],
    pagination: { hasNext: true, total: 400 },
    auth: 'private-token',
  });
  assert.equal(result.dataCount, 1);
  assert.deepEqual(result.dataItemKeys, ['title', 'slug', 'token']);
  assert.equal(result.pagination.hasNext, true);
  assert.equal(result.pagination.total, 400);
  assert.equal(JSON.stringify(result).includes('private'), false);
});
