// Mirrors a user's Spotify playlists and liked songs into Navidrome. Tracks are searched through
// octo-fiesta, which downloads the ones the library lacks. Spotify is the source of truth: a
// synced playlist is rewritten to match it, and takes its cover.
import { createHash, randomBytes } from 'node:crypto';
import { mkdir, readFile, rename, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

const env = process.env;
const CLIENT_ID = env.SPOTIFY_CLIENT_ID ?? '';
const USER = env.SUBSONIC_USERNAME ?? '';
const PASSWORD = env.SUBSONIC_PASSWORD ?? '';
// Searches and downloads go through octo-fiesta; playlist writes go straight to Navidrome.
const SEARCH_URL = (env.SUBSONIC_URL ?? 'http://octo-fiesta:8080').replace(/\/$/, '');
const LIBRARY_URL = (env.NAVIDROME_URL ?? 'http://navidrome:4533').replace(/\/$/, '');
const STATE_DIR = env.STATE_DIR ?? '/state';
const CHECK_MINUTES = Number(env.CHECK_INTERVAL_MINUTES ?? 60);
const PAUSE_MS = Number(env.TRACK_PAUSE_SECONDS ?? 5) * 1000;
const MAX_DOWNLOADS = Number(env.MAX_DOWNLOADS_PER_RUN ?? 200);
// Comma-separated playlist names to limit the sync to; empty means all of them.
const ONLY = (env.ONLY_PLAYLISTS ?? '').split(',').map((name) => name.trim()).filter(Boolean);
const DRY_RUN = env.DRY_RUN === 'true';
const RUN_ONCE = env.RUN_ONCE === 'true';

const SPOTIFY = 'https://api.spotify.com/v1';
// Synced playlists used to carry this prefix; they are renamed on the next run.
const LEGACY_PREFIX = '♫ ';
export const LIKED = 'Titres likés';
const WRITE_CHUNK = 200;
const SEARCH_PAUSE_MS = 300;
const SAVE_EVERY = 10;
const RETRY_MISSING_MS = 7 * 24 * 3600 * 1000;
const SCAN_WAITS_MS = [5_000, 10_000, 20_000, 30_000];

const log = (message) => console.log(`${new Date().toISOString()} ${message}`);
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// --- Matching ---------------------------------------------------------------------------------

const VERSION_WORDS = '(remaster(ed)?|radio edit|single edit|single version|album version|mono|stereo)';

export const normalize = (text) => (text ?? '')
  .normalize('NFKD')
  .replace(/\p{Diacritic}/gu, '')
  .toLowerCase()
  // Only the parts that keep it the same recording are dropped: a remix or live take stays.
  .replace(new RegExp(`\\s*[([][^)\\]]*\\b${VERSION_WORDS}\\b[^)\\]]*[)\\]]`, 'g'), '')
  .replace(new RegExp(`\\s+-\\s+[^-]*\\b${VERSION_WORDS}\\b.*$`), '')
  .replace(/\s*[([]\s*(feat|ft|featuring|with)\b[^)\]]*[)\]]/g, '')
  .replace(/\s+(feat|ft|featuring)\b.*$/, '')
  .replace(/[^\p{L}\p{N}]+/gu, ' ')
  .trim();

export const isExternal = (id) => id.startsWith('ext-');

const isrcsOf = (song) => [song.isrc ?? []].flat().map((isrc) => isrc.toUpperCase());

/** The server song that is this Spotify track, preferring one already in the library. */
export function bestMatch(track, songs) {
  const title = normalize(track.title);
  const artists = track.artists.map(normalize).filter(Boolean);
  const gap = (song) => Math.abs((song.duration ?? 0) - track.seconds);
  const sameIsrc = (song) => Boolean(track.isrc) && isrcsOf(song).includes(track.isrc.toUpperCase());
  const sameTags = (song) => {
    const songArtist = normalize(song.artist);
    return normalize(song.title) === title && songArtist !== ''
      && artists.some((artist) => songArtist.includes(artist) || artist.includes(songArtist))
      && gap(song) <= 5;
  };
  const rank = (song) => [isExternal(song.id) ? 1 : 0, sameIsrc(song) ? 0 : 1, gap(song)];
  return songs
    .filter((song) => sameIsrc(song) || sameTags(song))
    .sort((a, b) => {
      const [x, y] = [rank(a), rank(b)];
      return x[0] - y[0] || x[1] - y[1] || x[2] - y[2];
    })[0];
}

/** A Spotify playlist or saved-track entry as the fields the sync needs, or null to skip it. */
export function toTrack(entry) {
  const item = entry?.item ?? entry?.track;
  if (!item?.id || item.is_local || (item.type && item.type !== 'track')) return null;
  return {
    spotifyId: item.id,
    title: item.name,
    artists: (item.artists ?? []).map((artist) => artist.name),
    seconds: Math.round((item.duration_ms ?? 0) / 1000),
    isrc: item.external_ids?.isrc,
  };
}

// --- Spotify ----------------------------------------------------------------------------------

async function readJson(file, fallback) {
  try {
    return JSON.parse(await readFile(file, 'utf8'));
  } catch (error) {
    if (error.code === 'ENOENT') return fallback;
    throw error;
  }
}

async function writeJson(file, value) {
  await mkdir(STATE_DIR, { recursive: true });
  await writeFile(`${file}.tmp`, JSON.stringify(value, null, 2), { mode: 0o600 });
  await rename(`${file}.tmp`, file);
}

const tokenFile = () => join(STATE_DIR, 'token.json');
let access = { token: '', expiresAt: 0 };

async function accessToken() {
  if (Date.now() < access.expiresAt) return access.token;
  const stored = await readJson(tokenFile(), null);
  if (!stored?.refresh_token) throw new Error('No Spotify token: run auth.mjs once');
  const response = await fetch('https://accounts.spotify.com/api/token', {
    method: 'POST',
    body: new URLSearchParams({
      grant_type: 'refresh_token',
      refresh_token: stored.refresh_token,
      client_id: CLIENT_ID,
    }),
  });
  const body = await response.json();
  if (!response.ok) {
    throw new Error(body.error === 'invalid_grant'
      ? 'Spotify authorization expired: run auth.mjs again'
      : `Spotify token HTTP ${response.status} ${body.error ?? ''}`);
  }
  // Spotify may rotate the refresh token, and then the old one stops working.
  if (body.refresh_token) await writeJson(tokenFile(), { ...stored, refresh_token: body.refresh_token });
  access = { token: body.access_token, expiresAt: Date.now() + (body.expires_in - 60) * 1000 };
  return access.token;
}

async function spotify(url) {
  for (let attempt = 1; ; attempt += 1) {
    const response = await fetch(url.startsWith('http') ? url : `${SPOTIFY}${url}`, {
      headers: { Authorization: `Bearer ${await accessToken()}` },
    });
    if (response.ok) return response.json();
    const reason = (await response.json().catch(() => ({})))?.reason;
    const wait = Number(response.headers.get('retry-after') ?? 5);
    if (response.status !== 429 || reason === 'QUOTA_EXCEEDED' || attempt === 4 || wait > 300) {
      const error = new Error(`Spotify HTTP ${response.status}${reason ? ` ${reason}` : ''} for ${url}`);
      error.status = response.status;
      throw error;
    }
    await sleep(wait * 1000);
  }
}

async function spotifyAll(path) {
  const entries = [];
  for (let next = path; next;) {
    const page = await spotify(next);
    entries.push(...page.items);
    next = page.next;
  }
  return entries;
}

// --- Subsonic ---------------------------------------------------------------------------------

function subsonicRequest(base, endpoint, params) {
  const salt = randomBytes(8).toString('hex');
  const body = new URLSearchParams({
    u: USER,
    t: createHash('md5').update(PASSWORD + salt).digest('hex'),
    s: salt,
    v: '1.16.1',
    c: 'spotify-sync',
    f: 'json',
  });
  for (const [key, value] of Object.entries(params)) {
    for (const each of [value].flat()) body.append(key, each);
  }
  return fetch(`${base}/rest/${endpoint}`, { method: 'POST', body });
}

async function subsonic(base, endpoint, params = {}) {
  const response = await subsonicRequest(base, endpoint, params);
  const answer = (await response.json())['subsonic-response'];
  if (answer?.status !== 'ok') {
    throw new Error(`${endpoint}: ${answer?.error?.message ?? `HTTP ${response.status}`}`);
  }
  return answer;
}

async function search(track) {
  const query = `${track.artists[0] ?? ''} ${normalize(track.title)}`.trim();
  const answer = await subsonic(SEARCH_URL, 'search3', {
    query, songCount: 20, albumCount: 0, artistCount: 0,
  });
  return bestMatch(track, answer.searchResult3?.song ?? []);
}

/** octo-fiesta downloads an external track when it is streamed; the library copy follows. */
async function download(track, externalId) {
  const response = await subsonicRequest(SEARCH_URL, 'stream', { id: externalId });
  const type = response.headers.get('content-type') ?? '';
  if (!response.ok || type.includes('json') || type.includes('xml')) {
    throw new Error(`download refused (HTTP ${response.status})`);
  }
  for await (const chunk of response.body) void chunk;
  for (const wait of SCAN_WAITS_MS) {
    await sleep(wait);
    const song = await search(track);
    if (song && !isExternal(song.id)) return song.id;
  }
  return null;
}

// --- Sync -------------------------------------------------------------------------------------

/**
 * The library id of a track, downloading it if needed. Null when it cannot be had for now:
 * a track not found is only searched again after a week.
 */
async function resolve(track, state, budget) {
  const known = state.tracks[track.spotifyId];
  const override = state.overrides[track.spotifyId];
  if (override) return override;
  if (known?.id) return known.id;
  if (known?.missingAt && Date.now() - known.missingAt < RETRY_MISSING_MS) return null;

  const label = `${track.artists.join(', ')} - ${track.title}`;
  // The provider behind octo-fiesta limits how fast it can be searched.
  await sleep(SEARCH_PAUSE_MS);
  const song = await search(track);
  if (!song) {
    state.tracks[track.spotifyId] = { label, missingAt: Date.now() };
    log(`  not found: ${label}`);
    return null;
  }
  let id = song.id;
  if (isExternal(id)) {
    if (DRY_RUN) log(`  would download: ${label}`);
    if (DRY_RUN || budget.downloads <= 0) return null;
    budget.downloads -= 1;
    id = await download(track, id);
    await sleep(PAUSE_MS);
    if (!id) {
      log(`  downloaded, not scanned yet: ${label}`);
      return null;
    }
    log(`  downloaded: ${label}`);
  }
  state.tracks[track.spotifyId] = { label, id };
  return id;
}

const sameList = (a, b) => a.length === b.length && a.every((value, index) => value === b[index]);

async function libraryPlaylists() {
  const answer = await subsonic(LIBRARY_URL, 'getPlaylists');
  return answer.playlists?.playlist ?? [];
}

const marker = (key) => `spotify-sync:${key}`;

/**
 * The playlist this source was already written to. A bare name is never enough: a playlist made
 * by hand with the same name as a Spotify one must not be overwritten.
 */
export function findTarget(existing, entry, key, name) {
  return existing.find((playlist) => playlist.id === entry.navidromeId)
    ?? existing.find((playlist) => playlist.comment === marker(key))
    ?? existing.find((playlist) => playlist.name === `${LEGACY_PREFIX}${name}`);
}

/** Makes the Navidrome playlist hold exactly [ids]. Never empties one. */
async function writePlaylist(entry, key, name, ids) {
  if (DRY_RUN || ids.length === 0) return;
  const existing = await libraryPlaylists();
  let target = findTarget(existing, entry, key, name);
  if (target) {
    const answer = await subsonic(LIBRARY_URL, 'getPlaylist', { id: target.id });
    const current = (answer.playlist.entry ?? []).map((song) => song.id);
    entry.navidromeId = target.id;
    if (target.comment !== marker(key)) {
      await subsonic(LIBRARY_URL, 'updatePlaylist', { playlistId: target.id, comment: marker(key) });
    }
    if (sameList(current, ids) && target.name === name) return;
    if (target.name !== name) {
      await subsonic(LIBRARY_URL, 'updatePlaylist', { playlistId: target.id, name });
    }
    await subsonic(LIBRARY_URL, 'createPlaylist', {
      playlistId: target.id, songId: ids.slice(0, WRITE_CHUNK),
    });
  } else {
    const answer = await subsonic(LIBRARY_URL, 'createPlaylist', {
      name, songId: ids.slice(0, WRITE_CHUNK),
    });
    target = answer.playlist
      ?? (await libraryPlaylists()).findLast((playlist) => playlist.name === name);
    entry.navidromeId = target.id;
    await subsonic(LIBRARY_URL, 'updatePlaylist', { playlistId: target.id, comment: marker(key) });
  }
  for (let start = WRITE_CHUNK; start < ids.length; start += WRITE_CHUNK) {
    await subsonic(LIBRARY_URL, 'updatePlaylist', {
      playlistId: target.id, songIdToAdd: ids.slice(start, start + WRITE_CHUNK),
    });
  }
}

// --- Covers -----------------------------------------------------------------------------------

// Subsonic cannot set a playlist's image: this goes through Navidrome's own API.
let libraryToken = '';

async function libraryLogin() {
  const response = await fetch(`${LIBRARY_URL}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: USER, password: PASSWORD }),
  });
  if (!response.ok) throw new Error(`Navidrome login HTTP ${response.status}`);
  libraryToken = (await response.json()).token;
}

/** Gives the Navidrome playlist the Spotify image, once per image. */
async function writeCover(entry, image) {
  if (DRY_RUN || !image || !entry.navidromeId) return;
  // The query of a Spotify image address is a signature that changes between calls.
  const cover = `${entry.navidromeId} ${image.split('?')[0]}`;
  if (entry.cover === cover) return;
  const source = await fetch(image);
  if (!source.ok) throw new Error(`image HTTP ${source.status}`);
  const form = new FormData();
  form.append('image', await source.blob(), 'cover');
  if (!libraryToken) await libraryLogin();
  const upload = () => fetch(`${LIBRARY_URL}/api/playlist/${entry.navidromeId}/image`, {
    method: 'POST',
    headers: { 'X-ND-Authorization': `Bearer ${libraryToken}` },
    body: form,
  });
  let response = await upload();
  if (response.status === 401) {
    await libraryLogin();
    response = await upload();
  }
  if (!response.ok) throw new Error(`upload HTTP ${response.status}`);
  entry.cover = cover;
}

// --- Playlists --------------------------------------------------------------------------------

async function syncPlaylist(source, name, state, budget, save) {
  const entry = state.playlists[source.key] ??= {};
  // An unchanged snapshot with nothing left to resolve needs no call to Spotify.
  const unchanged = source.snapshot && entry.snapshot === source.snapshot && entry.tracks;
  const tracks = unchanged
    ? entry.tracks
    : (await spotifyAll(source.path)).map(toTrack).filter(Boolean);
  entry.tracks = tracks;
  entry.snapshot = source.snapshot;

  const ids = [];
  let resolved = 0;
  for (const track of tracks) {
    const isNew = !state.tracks[track.spotifyId]?.id;
    try {
      const id = await resolve(track, state, budget);
      if (id) ids.push(id);
      if (id && isNew && (resolved += 1) % SAVE_EVERY === 0) await save();
    } catch (error) {
      log(`  failed: ${track.artists[0]} - ${track.title} (${error.message})`);
    }
  }
  const unique = [...new Set(ids)];
  await writePlaylist(entry, source.key, name, unique);
  try {
    await writeCover(entry, source.image);
  } catch (error) {
    log(`  cover not set for ${name}: ${error.message}`);
  }
  if (source.key === 'liked') await star(unique, entry);
  log(`${name}: ${unique.length}/${tracks.length} tracks`);
  await save();
}

async function star(ids, entry) {
  if (DRY_RUN) return;
  const starred = new Set(entry.starred ?? []);
  const fresh = ids.filter((id) => !starred.has(id));
  for (let start = 0; start < fresh.length; start += WRITE_CHUNK) {
    await subsonic(LIBRARY_URL, 'star', { id: fresh.slice(start, start + WRITE_CHUNK) });
  }
  entry.starred = [...starred, ...fresh];
}

async function sources() {
  const playlists = (await spotifyAll('/me/playlists?limit=50'))
    .filter(Boolean)
    .map((playlist) => ({
      key: playlist.id,
      name: playlist.name,
      snapshot: playlist.snapshot_id,
      image: playlist.images?.[0]?.url,
      path: `/playlists/${playlist.id}/items?limit=50`,
    }));
  return [{ key: 'liked', name: LIKED, path: '/me/tracks?limit=50' }, ...playlists];
}

/** Navidrome names for the sources, numbering the ones Spotify lets share a name. */
export function playlistNames(list) {
  const count = {};
  return list.map(({ name }) => {
    count[name] = (count[name] ?? 0) + 1;
    return `${name}${count[name] > 1 ? ` (${count[name]})` : ''}`;
  });
}

async function syncAll() {
  const stateFile = join(STATE_DIR, 'state.json');
  const state = { tracks: {}, playlists: {}, ...await readJson(stateFile, {}) };
  // Hand-made corrections: {"<spotify track id>": "<navidrome song id>"}.
  const overrides = await readJson(join(STATE_DIR, 'overrides.json'), {});
  const save = () => (DRY_RUN ? null : writeJson(stateFile, { ...state, overrides: undefined }));
  state.overrides = overrides;

  const all = await sources();
  const names = playlistNames(all);
  const budget = { downloads: MAX_DOWNLOADS };
  for (const [index, source] of all.entries()) {
    if (ONLY.length && !ONLY.includes(source.name)) continue;
    try {
      await syncPlaylist(source, names[index], state, budget, save);
    } catch (error) {
      // Spotify hides the tracks of some playlists the user only follows.
      if (error.status !== 403 && error.status !== 404) throw error;
      log(`${names[index]}: not readable (HTTP ${error.status}), skipped`);
    }
  }
  const missing = Object.values(state.tracks).filter((track) => track.missingAt);
  if (!DRY_RUN) {
    await mkdir(STATE_DIR, { recursive: true });
    await writeFile(join(STATE_DIR, 'unmatched.txt'), missing.map((track) => `${track.label}\n`).join(''));
  }
  log(`Done: ${MAX_DOWNLOADS - budget.downloads} downloads, ${missing.length} not found`);
}

async function main() {
  for (const [name, value] of Object.entries({
    SPOTIFY_CLIENT_ID: CLIENT_ID, SUBSONIC_USERNAME: USER, SUBSONIC_PASSWORD: PASSWORD,
  })) {
    if (!value) throw new Error(`${name} is not set`);
  }
  for (;;) {
    try {
      await syncAll();
    } catch (error) {
      log(`Sync failed: ${error.cause?.code ?? error.message}`);
      if (RUN_ONCE) process.exitCode = 1;
    }
    if (RUN_ONCE) return;
    await sleep(CHECK_MINUTES * 60_000);
  }
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) await main();
