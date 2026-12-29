// Prototype of the "Découverte" playlist: prints candidates, downloads and writes nothing.
// Usage: node discover.mjs <ListenBrainz user> [spotify-sync state.json]
import { readFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
import { normalize } from '../spotify-sync/sync.mjs';

const LISTEN_PAGES = 20;
const SEEDS = 30;
const RECENT_DAYS = 45;
const PICKS = 15;
const SMALL_ARTIST_FANS = 100_000;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function getJson(url) {
  for (let attempt = 1; ; attempt += 1) {
    const response = await fetch(url);
    const json = (response.headers.get('content-type') ?? '').includes('json');
    if (response.ok && !json) throw new Error(`not JSON (bot check?) from ${url}`);
    const body = response.ok ? await response.json() : null;
    // Deezer answers 200 with error code 4 when it is asked too fast.
    if (body && body.error?.code !== 4) return body;
    if (attempt === 4) throw new Error(`HTTP ${response.status} for ${url}`);
    await sleep(5000);
  }
}

async function deezer(path) {
  await sleep(120);
  return getJson(`https://api.deezer.com${path}`);
}

async function listens(user) {
  const all = [];
  let before = '';
  for (let page = 0; page < LISTEN_PAGES; page += 1) {
    const url = `https://api.listenbrainz.org/1/user/${encodeURIComponent(user)}/listens?count=1000${before}`;
    const batch = (await getJson(url)).payload.listens;
    if (batch.length === 0) break;
    all.push(...batch);
    before = `&max_ts=${batch.at(-1).listened_at}`;
    await sleep(500);
  }
  return all;
}

export const trackKey = (artist, title) => `${normalize(artist.split(',')[0])}|${normalize(title)}`;

/** Artists by weight: recent listens count most, older ones and saved tracks less. */
export function rankArtists(history, saved, now = Date.now() / 1000) {
  const score = new Map();
  const add = (name, weight) => {
    const key = normalize(name);
    if (!key) return;
    const artist = score.get(key) ?? { name, weight: 0 };
    artist.weight += weight;
    score.set(key, artist);
  };
  for (const listen of history) {
    const age = (now - listen.listened_at) / 86_400;
    add(listen.track_metadata.artist_name.split(/,| feat\.? | ft\.? | & /i)[0], age < 90 ? 3 : 1);
  }
  for (const { artist } of saved) add(artist, 5);
  return [...score.values()].sort((a, b) => b.weight - a.weight);
}

async function findArtist(name) {
  const { data } = await deezer(`/search/artist?q=${encodeURIComponent(name)}&limit=5`);
  return data.find((artist) => normalize(artist.name) === normalize(name));
}

const print = (title, picks) => {
  console.log(`\n=== ${title} ===`);
  for (const pick of picks) console.log(`${pick.artist} - ${pick.title}   [${pick.why}]`);
};

async function main() {
  const [user, stateFile] = process.argv.slice(2);
  if (!user) throw new Error('Usage: node discover.mjs <ListenBrainz user> [state.json]');
  const state = stateFile ? JSON.parse(await readFile(stateFile, 'utf8')) : { tracks: {} };
  const saved = Object.values(state.tracks).map(({ label }) => {
    const [artists, ...title] = label.split(' - ');
    return { artist: artists.split(',')[0], title: title.join(' - ') };
  });
  const history = await listens(user);

  const known = new Set([
    ...saved.map((track) => trackKey(track.artist, track.title)),
    ...history.map(({ track_metadata: t }) => trackKey(t.artist_name, t.track_name)),
  ]);
  const ranked = rankArtists(history, saved);
  const heard = new Set(ranked.map((artist) => normalize(artist.name)));
  console.log(`${history.length} listens, ${saved.length} saved tracks, ${ranked.length} artists`);

  const seeds = [];
  for (const { name } of ranked.slice(0, SEEDS)) {
    const artist = await findArtist(name);
    if (artist) seeds.push(artist);
  }

  // Artists close to several favourites, never listened to.
  const related = new Map();
  for (const seed of seeds) {
    for (const artist of (await deezer(`/artist/${seed.id}/related?limit=20`)).data) {
      if (heard.has(normalize(artist.name))) continue;
      const entry = related.get(artist.id) ?? { ...artist, from: [] };
      entry.from.push(seed.name);
      related.set(artist.id, entry);
    }
  }

  const since = new Date(Date.now() - RECENT_DAYS * 86_400_000).toISOString().slice(0, 10);
  const byLinks = [...related.values()].sort((a, b) => b.from.length - a.from.length);
  const fresh = [];
  for (const artist of [...seeds, ...byLinks.slice(0, 60)]) {
    if (fresh.length >= PICKS) break;
    const { data } = await deezer(`/artist/${artist.id}/albums?limit=100`);
    const latest = data
      .filter((album) => album.release_date >= since && album.release_date <= new Date().toISOString().slice(0, 10))
      .sort((a, b) => b.release_date.localeCompare(a.release_date))[0];
    if (!latest) continue;
    const tracks = (await deezer(`/album/${latest.id}/tracks?limit=20`)).data;
    const track = tracks
      .filter((each) => !known.has(trackKey(artist.name, each.title)))
      .sort((a, b) => b.rank - a.rank)[0];
    if (!track) continue;
    fresh.push({
      artist: artist.name,
      title: track.title,
      why: `${latest.release_date}${artist.from ? `, proche de ${artist.from[0]}` : ''}`,
    });
  }

  const discoveries = [];
  for (const artist of byLinks.filter((each) => each.nb_fan < SMALL_ARTIST_FANS)) {
    if (discoveries.length >= PICKS) break;
    const track = (await deezer(`/artist/${artist.id}/top?limit=5`)).data
      .find((each) => !/slowed|sped up|reverb/i.test(each.title) && !known.has(trackKey(artist.name, each.title)));
    if (!track) continue;
    discoveries.push({
      artist: artist.name,
      title: track.title,
      why: `proche de ${artist.from.slice(0, 3).join(', ')} ; ${artist.nb_fan} fans`,
    });
  }

  print(`Sorties des ${RECENT_DAYS} derniers jours`, fresh);
  print('Artistes jamais écoutés', discoveries);
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) await main();
