#!/usr/bin/env bash
set -euo pipefail

HERMES_SHARED_HOST=${1:?missing deployment host}
case "$HERMES_SHARED_HOST" in
  docker.local|192.168.0.33) ;;
  *)
    echo "Refusing Hermes deployment outside the Docker VM."
    exit 1
    ;;
esac
if [ "$(getent ahostsv4 "$HERMES_SHARED_HOST" | awk '{print $1}' | sort -u)" != "192.168.0.33" ]; then
  echo "Hermes deployment hostname must resolve to 192.168.0.33."
  exit 1
fi
