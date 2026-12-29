// Copies the playlists ListenBrainz generates for a user into Navidrome, through octo-fiesta so
// that tracks missing from the library get downloaded. Runs forever and only acts when
// ListenBrainz has published a new playlist.
//
// It also bridges scrobbles: octo-proxy copies every scrobble here, and those from desktop clients
// with no ListenBrainz support of their own are sent on to ListenBrainz.
import { createHash, randomBytes } from 'node:crypto';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { dirname } from 'node:path';

const env = process.env;
const LB_USER = env.LISTENBRAINZ_USERNAME ?? '';
const LB_TOKEN = env.LISTENBRAINZ_TOKEN ?? '';
const SCROBBLE_CLIENTS = (env.SCROBBLE_CLIENTS ?? 'Feishin')
  .split(',').map((client) => client.trim().toLowerCase()).filter(Boolean);
const BRIDGE_PORT = 8090;
const SERVER = (env.SUBSONIC_URL ?? 'http://octo-fiesta:8080').replace(/\/$/, '');
const USER = env.SUBSONIC_USERNAME ?? '';
const PASSWORD = env.SUBSONIC_PASSWORD ?? '';
const MAX_TRACKS = Number(env.MAX_TRACKS_PER_PLAYLIST ?? 0);
const CHECK_HOURS = Number(env.CHECK_INTERVAL_HOURS ?? 1);
const TRACK_PAUSE_MS = Number(env.TRACK_PAUSE_SECONDS ?? 5) * 1000;
const DRY_RUN = env.DRY_RUN === 'true';
const RUN_ONCE = env.RUN_ONCE === 'true';
const STATE_FILE = env.STATE_FILE ?? '/state/state.json';

const PLAYLISTS = {
  'weekly-exploration': 'Weekly Exploration',
  'weekly-jams': 'Weekly Jams',
  'daily-jams': 'Daily Jams',
};
const WANTED = (env.PLAYLISTS ?? Object.keys(PLAYLISTS).join(','))
  .split(',').map((patch) => patch.trim()).filter((patch) => patch in PLAYLISTS);

const LISTENBRAINZ = 'https://api.listenbrainz.org/1';
const JSPF_PLAYLIST = 'https://musicbrainz.org/doc/jspf#playlist';
const NOT_FOUND = 70;
const ADD_ATTEMPTS = 6;
const ADD_RETRY_MS = 30_000;
const RETRY_DELAY_MS = 60_000;

const log = (message) => console.log(`${new Date().toISOString()} ${message}`);
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

class SubsonicError extends Error {
  constructor(code, message) {
    super(`Subsonic error ${code}: ${message}`);
    this.code = code;
  }
}

async function subsonic(endpoint, params = {}) {
  const salt = randomBytes(8).toString('hex');
  const url = new URL(`${SERVER}/rest/${endpoint}`);
  url.search = new URLSearchParams({
    ...params,
    u: USER,
    t: createHash('md5').update(PASSWORD + salt).digest('hex'),
    s: salt,
    v: '1.16.1',
    c: 'listenbrainz-sync',
    f: 'json',
  });
  const response = await fetch(url);
  const body = (await response.json())['subsonic-response'];
  if (body?.status !== 'ok') {
    throw new SubsonicError(body?.error?.code, body?.error?.message ?? `HTTP ${response.status}`);
  }
  return body;
}

async function listenBrainz(path) {
  const response = await fetch(`${LISTENBRAINZ}${path}`, {
    headers: { 'User-Agent': 'listenbrainz-sync' },
  });
  if (!response.ok) throw new Error(`ListenBrainz HTTP ${response.status} for ${path}`);
  return response.json();
}

// The newest playlist of each wanted kind, by "source patch" (weekly-jams, daily-jams...).
async function latestPlaylists() {
  const user = encodeURIComponent(LB_USER);
  const { playlists } = await listenBrainz(`/user/${user}/playlists/createdfor?count=100`);
  const latest = {};
  for (const { playlist } of playlists) {
    const extension = playlist.extension?.[JSPF_PLAYLIST];
    const patch = extension?.additional_metadata?.algorithm_metadata?.source_patch;
    if (!WANTED.includes(patch)) continue;
    if (!latest[patch] || playlist.date > latest[patch].date) latest[patch] = playlist;
  }
  return latest;
}

const normalize = (text) => text
  .normalize('NFKD')
  .replace(/\p{Diacritic}/gu, '')
  .toLowerCase()
  .replace(/\s*[([].*?[)\]]\s*/g, ' ')
  .replace(/\b(feat|ft|featuring)\b.*$/g, ' ')
  .replace(/[^\p{L}\p{N}]+/gu, ' ')
  .trim();

// Searches can return covers and karaoke versions, so title and artist must both match: a track
// left out is better than the wrong one.
export function bestMatch(track, songs) {
  const title = normalize(track.title);
  const artist = normalize(track.creator ?? '');
  const candidates = songs.filter((song) => {
    const songArtist = normalize(song.artist ?? '');
    return normalize(song.title ?? '') === title
      && songArtist !== '' && artist !== ''
      && (artist.includes(songArtist) || songArtist.includes(artist));
  });
  const seconds = (track.duration ?? 0) / 1000;
  const gap = (song) => Math.abs((song.duration ?? 0) - seconds);
  return candidates.sort((a, b) => gap(a) - gap(b))[0];
}

async function findSong(track) {
  const query = `${track.creator ?? ''} ${track.title}`.trim();
  const body = await subsonic('search3', { query, songCount: 10, albumCount: 0, artistCount: 0 });
  return bestMatch(track, body.searchResult3?.song ?? []);
}

// octo-fiesta downloads an external track before adding it, and answers "not found" while the
// library scan has not caught up.
async function addToPlaylist(playlistId, songId) {
  for (let attempt = 1; ; attempt += 1) {
    try {
      await subsonic('updatePlaylist', { playlistId, songIdToAdd: songId });
      return;
    } catch (error) {
      if (error.code !== NOT_FOUND || attempt === ADD_ATTEMPTS) throw error;
      await sleep(ADD_RETRY_MS);
    }
  }
}

async function targetPlaylist(name) {
  const { playlists } = await subsonic('getPlaylists');
  const existing = playlists?.playlist?.find((playlist) => playlist.name === name);
  if (existing) return existing;
  await subsonic('createPlaylist', { name });
  const refreshed = await subsonic('getPlaylists');
  return refreshed.playlists.playlist.find((playlist) => playlist.name === name);
}

async function syncPlaylist(patch, playlist) {
  const name = PLAYLISTS[patch];
  const { playlist: details } = await listenBrainz(`/playlist/${playlist.identifier.split('/').pop()}`);
  const tracks = MAX_TRACKS > 0 ? details.track.slice(0, MAX_TRACKS) : details.track;
  log(`${name}: ${tracks.length} tracks from "${playlist.title}"`);

  const target = DRY_RUN ? null : await targetPlaylist(name);
  const previousCount = target?.songCount ?? 0;
  const seen = new Set();
  const missing = [];
  let added = 0;

  for (const track of tracks) {
    const label = `${track.creator} - ${track.title}`;
    try {
      const song = await findSong(track);
      if (!song) {
        missing.push(label);
      } else if (!seen.has(song.id)) {
        seen.add(song.id);
        if (DRY_RUN) {
          log(`  match: ${label} -> ${song.id}`);
        } else {
          await addToPlaylist(target.id, song.id);
          log(`  added: ${label}`);
          await sleep(TRACK_PAUSE_MS);
        }
        added += 1;
      }
    } catch (error) {
      missing.push(label);
      log(`  failed: ${label} (${error.message})`);
    }
  }

  if (!DRY_RUN && added > 0) {
    // New tracks went in first, so a failed run never leaves an empty playlist behind.
    for (let index = 0; index < previousCount; index += 1) {
      await subsonic('updatePlaylist', { playlistId: target.id, songIndexToRemove: 0 });
    }
  }
  log(`${name}: ${added} added, ${missing.length} not found`);
  missing.forEach((label) => log(`  not found: ${label}`));
  return added > 0;
}

async function readState() {
  try {
    return JSON.parse(await readFile(STATE_FILE, 'utf8'));
  } catch {
    return {};
  }
}

async function saveState(state) {
  await mkdir(dirname(STATE_FILE), { recursive: true });
  await writeFile(STATE_FILE, JSON.stringify(state, null, 2));
}

async function syncAll() {
  const state = await readState();
  const latest = await latestPlaylists();
  for (const patch of WANTED) {
    const playlist = latest[patch];
    if (!playlist) {
      log(`${PLAYLISTS[patch]}: nothing published yet`);
    } else if (state[patch] !== playlist.identifier) {
      const synced = await syncPlaylist(patch, playlist);
      if (synced && !DRY_RUN) {
        state[patch] = playlist.identifier;
        await saveState(state);
      }
    }
  }
}

// With no listenedAt this is "Listening now" on the profile, not a finished listen.
async function submitListen(song, client, listenedAt) {
  const label = listenedAt ? 'listen sent' : 'playing now';
  const listen = {
    ...(listenedAt && { listened_at: listenedAt }),
    track_metadata: {
      artist_name: song.artist,
      track_name: song.title,
      release_name: song.album,
      additional_info: {
        media_player: client,
        submission_client: 'listenbrainz-sync',
        duration_ms: (song.duration ?? 0) * 1000,
      },
    },
  };
  if (DRY_RUN) {
    log(`  would send, ${label}: ${song.artist} - ${song.title} (${client})`);
    return;
  }
  const response = await fetch(`${LISTENBRAINZ}/submit-listens`, {
    method: 'POST',
    headers: { Authorization: `Token ${LB_TOKEN}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      listen_type: listenedAt ? 'single' : 'playing_now',
      payload: [listen],
    }),
  });
  if (!response.ok) throw new Error(`ListenBrainz HTTP ${response.status}`);
  log(`  ${label}: ${song.artist} - ${song.title} (${client})`);
}

// The song is looked up with the client's own credentials, so a scrobble only counts when the
// server accepts them. octo-fiesta also knows external tracks missing from Navidrome.
async function bridgeScrobble(params) {
  const client = params.get('c') ?? '';
  if (!SCROBBLE_CLIENTS.includes(client.toLowerCase())) return;
  const finished = params.get('submission') !== 'false';

  const times = params.getAll('time');
  const ids = params.getAll('id');
  for (const [index, id] of ids.entries()) {
    const lookup = new URLSearchParams({ id, f: 'json' });
    for (const key of ['u', 'p', 't', 's', 'v', 'c', 'apiKey']) {
      if (params.has(key)) lookup.set(key, params.get(key));
    }
    const response = await fetch(`${SERVER}/rest/getSong?${lookup}`);
    const body = (await response.json())['subsonic-response'];
    if (body?.status !== 'ok') throw new Error(`getSong failed for ${id}: ${body?.error?.message}`);
    const playedAt = Number(times[index]);
    const listenedAt = Math.floor((playedAt > 0 ? playedAt : Date.now()) / 1000);
    await submitListen(body.song, client, finished ? listenedAt : undefined);
  }
}

function startScrobbleBridge() {
  if (!LB_TOKEN && !DRY_RUN) {
    log('LISTENBRAINZ_TOKEN is not set, scrobble bridge is off');
    return;
  }
  createServer((request, response) => {
    let body = '';
    request.on('data', (chunk) => { body += chunk; });
    request.on('end', () => {
      // octo-proxy ignores this answer, so the client never waits on ListenBrainz.
      response.writeHead(202).end();
      const url = new URL(request.url, 'http://bridge');
      const params = new URLSearchParams(body);
      if (env.BRIDGE_DEBUG === 'true') {
        log(`bridge: ${request.method} ${url.pathname} type=${request.headers['content-type']} bytes=${body.length} keys=${[...params.keys()].join(',').slice(0, 80)} urlKeys=${[...url.searchParams.keys()].join(',')}`);
      }
      url.searchParams.forEach((value, key) => params.append(key, value));
      if (/^\/rest\/scrobble(\.view)?$/.test(url.pathname)) {
        bridgeScrobble(params).catch((error) => {
          log(`Scrobble bridge failed: ${error.cause?.message ?? error.message}`);
        });
      }
    });
  }).listen(BRIDGE_PORT, () => log(`Scrobble bridge on for ${SCROBBLE_CLIENTS.join(', ')}`));
}

async function main() {
  startScrobbleBridge();

  const required = {
    LISTENBRAINZ_USERNAME: LB_USER,
    SUBSONIC_USERNAME: USER,
    SUBSONIC_PASSWORD: PASSWORD,
  };
  for (const [name, value] of Object.entries(required)) {
    if (!value) {
      log(`${name} is not set, nothing to do`);
      if (RUN_ONCE) process.exit(1);
      await new Promise(() => setInterval(() => {}, 3_600_000));
    }
  }

  log(`Watching ${WANTED.join(', ')} for ${LB_USER}`);
  for (;;) {
    let delay = CHECK_HOURS * 3_600_000;
    try {
      await syncAll();
    } catch (error) {
      log(`Sync failed, trying again soon: ${error.cause?.code ?? error.cause?.message ?? error.message}`);
      delay = RETRY_DELAY_MS;
    }
    if (RUN_ONCE) return;
    await sleep(delay);
  }
}

if (process.argv[1]?.endsWith('sync.mjs')) await main();
