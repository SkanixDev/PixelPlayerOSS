import assert from 'node:assert/strict';
import { test } from 'node:test';
import { bestMatch, normalize, findTarget, playlistNames, toTrack } from './sync.mjs';

const track = { title: 'One More Time', artists: ['Daft Punk'], seconds: 320, isrc: 'GBDUW0000053' };
const song = (id, extra = {}) => ({ id, title: 'One More Time', artist: 'Daft Punk', duration: 320, ...extra });

test('remasters and features are the same recording, remixes are not', () => {
  assert.equal(normalize('Harder Better - Remastered 2011'), 'harder better');
  assert.equal(normalize('Stay (feat. Mikky Ekko)'), 'stay');
  assert.notEqual(normalize('Strobe (Club Remix)'), normalize('Strobe'));
});

test('a library copy wins over an external one', () => {
  assert.equal(bestMatch(track, [song('ext-deezer-song-1'), song('abc')]).id, 'abc');
});

test('isrc matches despite different tags', () => {
  const tagged = song('abc', { title: 'Un autre titre', isrc: ['gbduw0000053'] });
  assert.equal(bestMatch(track, [tagged]).id, 'abc');
});

test('another artist or another length is not the track', () => {
  assert.equal(bestMatch(track, [song('a', { artist: 'Karaoke Band' }), song('b', { duration: 200 })]), undefined);
});

test('playlist entries are read in both Spotify shapes, skipping local files and episodes', () => {
  const item = { id: '1', name: 'T', artists: [{ name: 'A' }], duration_ms: 1000, type: 'track' };
  assert.equal(toTrack({ item }).title, 'T');
  assert.equal(toTrack({ track: item }).seconds, 1);
  assert.equal(toTrack({ item: { ...item, is_local: true } }), null);
  assert.equal(toTrack({ item: { ...item, type: 'episode' } }), null);
  assert.equal(toTrack({ item: null }), null);
});

test('playlists sharing a name are numbered', () => {
  assert.deepEqual(playlistNames([{ name: 'Mix' }, { name: 'Mix' }]), ['Mix', 'Mix (2)']);
});

test('a playlist made by hand is never taken over by its name', () => {
  const mine = { id: '1', name: 'Mix' };
  const legacy = { id: '2', name: '♫ Mix' };
  const marked = { id: '3', name: 'Renamed', comment: 'spotify-sync:abc' };
  assert.equal(findTarget([mine], {}, 'abc', 'Mix'), undefined);
  assert.equal(findTarget([mine, legacy], {}, 'abc', 'Mix'), legacy);
  assert.equal(findTarget([mine, legacy, marked], {}, 'abc', 'Mix'), marked);
  assert.equal(findTarget([mine, marked], { navidromeId: '1' }, 'abc', 'Mix'), mine);
});
