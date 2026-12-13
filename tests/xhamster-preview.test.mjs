import { readFile } from 'node:fs/promises';
import assert from 'node:assert/strict';
import test from 'node:test';
import { parseListing, parseVideoInitials, xhamsterRelated } from '../xhamster-toolkit.js';

const cards = JSON.parse(await readFile(new URL('../lib/xhamsterextractor/src/test/resources/fixtures/xhamster_preview_cards.json', import.meta.url)));
const expected = ['https://media.example/preview.webm?fixture=a%2Fb%2Bc', null, null,
   'https://xhamster.com/preview/fixture.mp4?fixture=%2F', null];

test('home/search HTML preview remains separate from poster/detail and rejects images', () => {
   for (const section of ['home', 'search']) {
      const html = `<div data-role="thumb-list-block" data-block="${section}">` +
         cards.map((card, i) => `<div data-video-id="${card.id}"><a class="video-thumb__image-container" href="${card.pageURL}" data-previewvideo="${expected[i] ?? (i === 1 ? '/sprite.webp' : '')}"><img class="thumb-image-container__image" src="/poster.webp" alt="Fixture"></a></div>`).join('') + '</div>';
      const items = parseListing(html).items;
      assert.deepEqual(items.map(x => x.preview), expected);
      assert.equal(items[0].thumbnail, 'https://xhamster.com/poster.webp');
      assert.equal(items[0].url, 'https://xhamster.com/videos/fixture-one');
   }
});

test('detail and related API use trailer first and never use sprites as videos', async () => {
   const detail = parseVideoInitials({videoModel: {id: 100, title: 'Fixture'},
      relatedVideosComponent: {videoTabInitialData: {videoListProps: {videoThumbProps: cards}}}});
   assert.deepEqual(detail.recommended.map(x => x.preview), expected);
   let requests = 0;
   const result = await xhamsterRelated({numeric_id: 100}, {fetchImpl: async () => {
      requests++;
      return new Response(JSON.stringify(cards), {headers: {'content-type': 'application/json'}});
   }});
   assert.equal(requests, 1);
   assert.deepEqual(result.result.items.map(x => x.preview), expected);
   assert.equal(result.result.items[0].thumbnail, cards[0].imageURL);
});
