#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ $EUID != 0 ]]; then echo "Run with sudo"; exit 1; fi
DOMAIN=${1:-}
if [[ ! "$DOMAIN" =~ ^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$ ]]; then
  echo "Usage: sudo bash install.sh stats.example.com"
  exit 1
fi
docker compose version
command -v curl >/dev/null
export DOMAIN
docker compose config -q
if [[ -e .env && "$(cat .env)" != "DOMAIN=$DOMAIN" ]]; then
  echo "Already configured. Check .env before changing the domain."
  exit 1
fi
umask 077
printf 'DOMAIN=%s\n' "$DOMAIN" >.env
install -d -m 700 -o 65534 -g 65534 data
chmod 644 server.py Caddyfile
docker compose up -d
for attempt in {1..40}; do
  if curl -fs --max-time 4 "https://$DOMAIN/health" | grep -q '"ok": true'; then
    echo "Ready: https://$DOMAIN"
    exit 0
  fi
  sleep 3
done
echo 'Check DNS and firewall, then run docker compose logs --tail 40'
exit 1
