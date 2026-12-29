# Serveur de musique (Raspberry Pi)

Services : Navidrome, octo-fiesta, octo-proxy (port 5274), `listenbrainz-sync`, `spotify-sync`.
Le code des deux synchros est dans `tools/`.

## Mettre à jour

    ~/docker/navidrome/repo/deploy/update.sh

## Installer

    mkdir -p ~/docker/navidrome && cd ~/docker/navidrome
    git clone --depth 1 --filter=blob:none --sparse https://github.com/SkanixDev/PixelPlayerOSS.git repo
    git -C repo sparse-checkout set tools deploy
    ln -s repo/deploy/compose.yaml compose.yaml
    cp repo/deploy/.env.example .env && chmod 600 .env   # puis remplir
    mkdir -p data backup octo-data listenbrainz-sync/state spotify-sync/state
    docker compose up -d --build

Spotify demande en plus une connexion : voir `tools/spotify-sync/README.md`.

## Restent sur le Pi seulement

`.env` (secrets), `data`, `backup`, `octo-data` et les dossiers `state`.
