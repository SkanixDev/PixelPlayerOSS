# spotify-sync

Mirrors your Spotify playlists and liked songs into Navidrome, as playlists of the same name, with their Spotify cover.
Missing tracks are downloaded through octo-fiesta. Spotify is the source of truth: edit synced
playlists there, not in the app.

## Setup

1. On https://developer.spotify.com/dashboard, create an app for the Web API with the redirect
   URI `http://127.0.0.1:8912/callback`. Spotify requires a Premium account for this.
2. On a computer with a browser: `node auth.mjs <client id> token.json`, open the printed
   address and accept. Copy `token.json` into the service's state folder, then delete the
   local copy. The authorization lasts 180 days.
3. Add the service to the compose file, next to octo-fiesta and Navidrome:

```yaml
  spotify-sync:
    build: ./spotify-sync
    user: "1000:1000"
    restart: unless-stopped
    depends_on:
      - octo-fiesta
    volumes:
      - ./spotify-sync/state:/state
    environment:
      - SPOTIFY_CLIENT_ID=${SPOTIFY_CLIENT_ID:-}
      - SUBSONIC_USERNAME=${SUBSONIC_USERNAME:-}
      - SUBSONIC_PASSWORD=${SUBSONIC_PASSWORD:-}
```

## Options

| Variable | Default | |
| --- | --- | --- |
| `ONLY_PLAYLISTS` | all | Comma-separated Spotify names; liked songs are `Titres likés` |
| `DRY_RUN` | `false` | Search and report only: no download, no write |
| `CHECK_INTERVAL_MINUTES` | `60` | |
| `MAX_DOWNLOADS_PER_RUN` | `200` | The rest waits for the next run |
| `TRACK_PAUSE_SECONDS` | `5` | Pause between downloads |

In the state folder, `unmatched.txt` lists the tracks not found, and `overrides.json`
(`{"<spotify track id>": "<navidrome song id>"}`) corrects a match by hand.

Playlists you follow but do not own may not be readable; they are skipped and logged.

## Tests

`node --test`
