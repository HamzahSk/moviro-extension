import { readFile } from 'node:fs/promises';
import assert from 'node:assert/strict';
import test from 'node:test';
import { parseListing, parseRelated, videoPreviewUrl } from '../xvideos-toolkit.js';

const listingHtml = await readFile(
   new URL('../lib/xvideosextractor/src/test/resources/xvideos/preview-listing.html', import.meta.url),
   'utf8',
);
const relatedHtml = await readFile(
   new URL('../lib/xvideosextractor/src/test/resources/xvideos/preview-related.html', import.meta.url),
   'utf8',
);

const expectedListingPreviews = [
   'https://media.example/preview.mp4?token=fixture%2Bvalue&x=1',
   'https://www.xvideos.com/preview.webm?q=fixture%2Fvalue',
   null,
   null,
   'https://www.xvideos.com/fallback.mp4',
   null,
];

test('toolkit maps only explicit video preview candidates on listing cards', () => {
   const listing = parseListing(listingHtml, {
      kind: 'search',
      url: 'https://www.xvideos.com/?k=fixture&p=1',
   });
   assert.deepEqual(listing.videos.map((item) => item.preview), expectedListingPreviews);
   assert.equal(listing.videos[0].thumbnail, '/poster.jpg');
   assert.equal(listing.videos[0].url, 'https://www.xvideos.com/video.aaaa1111/example');
});

test('toolkit recommendations use ipu and keep poster/mosaic metadata separate', () => {
   const related = parseRelated(relatedHtml);
   assert.deepEqual(related.map((item) => item.preview), [
      'https://media.example/preview.mp4?token=fixture%2Bvalue',
      null,
      null,
      'https://www.xvideos.com/preview.webm',
   ]);
   assert.equal(related[0].thumbnail, '/poster.jpg');
});

test('preview validator rejects images, unknown formats, unsafe URLs and non-HTTP protocols', () => {
   for (const value of [
      '/sprite.webp?file=preview.mp4',
      '/media?id=preview.mp4',
      'javascript:preview.mp4',
      'ftp://media.example/preview.mp4',
      'https://user:password@media.example/preview.mp4',
      '',
   ]) {
      assert.equal(videoPreviewUrl(value), null, value);
   }
   assert.equal(
      videoPreviewUrl('//media.example/clip.WEBM?signature=a%2Fb%2Bc'),
      'https://media.example/clip.WEBM?signature=a%2Fb%2Bc',
   );
});
