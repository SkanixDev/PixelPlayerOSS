import test from 'node:test';
import assert from 'node:assert/strict';
import { rankArtists, trackKey } from './discover.mjs';

test('saved and recent artists outrank old listens', () => {
  const listen = (artist, days) => ({ listened_at: -days * 86_400, track_metadata: { artist_name: artist } });
  const ranked = rankArtists(
    [listen('Old', 400), listen('Old', 400), listen('New feat. Guest', 1)],
    [{ artist: 'Saved' }],
    0,
  );
  assert.deepEqual(ranked.map((artist) => artist.name), ['Saved', 'New', 'Old']);
});

test('a track key ignores featurings and accents', () => {
  assert.equal(trackKey('Yamê, Other', 'Song (feat. X)'), trackKey('Yame', 'Song'));
});
