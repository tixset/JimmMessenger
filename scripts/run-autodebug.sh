#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
APP_ID="org.jimm.android"
RECEIVER="$APP_ID/.DebugAutomationReceiver"
ACTION="org.jimm.android.DEBUG_AUTOMATION_RUN"
APK_PATH="$ROOT_DIR/app/build/outputs/apk/debug/app-debug.apk"
SCENARIO="${1:-connect-search}"
QUERY="${2:-100003}"
DEVICE_SERIAL="${DEVICE_SERIAL:-${3:-}}"
TIMEOUT_SEC="${AUTODEBUG_TIMEOUT_SEC:-90}"
RUN_ID="$(date +%Y%m%d-%H%M%S)"
OUTPUT_NAME="autodebug-${RUN_ID}.txt"
REMOTE_PATH="/sdcard/Android/data/$APP_ID/files/logs/$OUTPUT_NAME"
LOCAL_DIR="$ROOT_DIR/build/autodebug"
LOCAL_PATH="$LOCAL_DIR/$OUTPUT_NAME"

mkdir -p "$LOCAL_DIR"

ADB=(adb)
if [[ -n "$DEVICE_SERIAL" ]]; then
  ADB+=( -s "$DEVICE_SERIAL" )
fi

echo "[autodebug] building APK"
(cd "$ROOT_DIR" && ./gradlew :app:assembleDebug >/dev/null)

echo "[autodebug] installing APK"
"${ADB[@]}" install -r --no-streaming "$APK_PATH" >/dev/null

echo "[autodebug] broadcasting scenario '$SCENARIO' query='$QUERY' output='$OUTPUT_NAME'"
"${ADB[@]}" shell am broadcast -n "$RECEIVER" -a "$ACTION" \
  --es scenario "$SCENARIO" \
  --es query "$QUERY" \
  --es output_name "$OUTPUT_NAME" \
  --ei timeout_ms 30000 \
  --ez clear_logs true >/dev/null

echo "[autodebug] waiting for log file $REMOTE_PATH"
for ((i=0; i<TIMEOUT_SEC; i++)); do
  if "${ADB[@]}" shell test -f "$REMOTE_PATH"; then
    break
  fi
  sleep 1
done

if ! "${ADB[@]}" shell test -f "$REMOTE_PATH"; then
  echo "[autodebug] timeout waiting for remote log: $REMOTE_PATH" >&2
  exit 1
fi

echo "[autodebug] pulling $REMOTE_PATH"
"${ADB[@]}" pull "$REMOTE_PATH" "$LOCAL_PATH" >/dev/null

echo "[autodebug] local log: $LOCAL_PATH"
cat "$LOCAL_PATH"