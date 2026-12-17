#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 3 || -z "$3" ]]; then
  echo "Usage: $0 <uin> <password> <host> [port] [search_csv]"
  echo "Example: $0 100004 EXAMPLE_PASSWORD oscar.example.com 5190 100002,100003"
  exit 2
fi

UIN="$1"
PASSWORD="$2"
HOST="$3"
PORT="${4:-5190}"
SEARCH="${5:-100002,100003}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

cd "${ANDROID_DIR}"

./gradlew :legacy-core:classes >/tmp/legacy-probe-build.log

java -cp legacy-core/build/classes/java/main \
  org.jimm.legacy.tools.LegacyServerProbe \
  --uin="${UIN}" \
  --password="${PASSWORD}" \
  --host="${HOST}" \
  --port="${PORT}" \
  --search="${SEARCH}"
