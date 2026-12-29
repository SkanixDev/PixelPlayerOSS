#!/bin/sh
# Updates the stack from the repository. Data, state and .env are left alone.
set -e
cd "$(dirname "$0")/../.."
git -C repo pull --ff-only
docker compose up -d --build
# nginx.conf is a mounted file: the container only sees a new version after a restart.
docker compose restart octo-proxy
docker compose ps
