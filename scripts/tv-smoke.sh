#!/usr/bin/env bash
# End-to-end visual + crash smoke test for AniStation TV on the local Android TV emulator.
# Launches the app, drives TV D-pad navigation across tabs & Details, verifies zero crashes/ANRs,
# and generates a 1080p HTML screenshot gallery for quick visual review.
#
# Usage:
#   ./scripts/tv-smoke.sh [--headless] [--keep-running] [--no-build]

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"
EMU_HELPER="$ROOT_DIR/scripts/tv-emu.sh"

HEADLESS=false
KEEP_RUNNING=false
NO_BUILD=false

for arg in "$@"; do
  case "$arg" in
    --headless)     HEADLESS=true ;;
    --keep-running) KEEP_RUNNING=true ;;
    --no-build)     NO_BUILD=true ;;
    *)
      echo "Unknown option: $arg" >&2
      echo "Usage: $0 [--headless] [--keep-running] [--no-build]" >&2
      exit 1
      ;;
  esac
done

PKG="com.anistation.tv.debug"
ACTIVITY="com.anistation.tv.MainActivity"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT_DIR="$ROOT_DIR/.tv-test-artifacts/smoke-$STAMP"
mkdir -p "$OUT_DIR"

log() { printf '[tv-smoke] %s\n' "$*"; }

AVD_NAME="${ANISTATION_AVD:-AniStation_TV_1080p}"

find_avd_serial() {
  if [[ -n "${ANISTATION_SERIAL:-}" ]]; then
    if "$ADB" devices 2>/dev/null | awk '{print $1, $2}' | grep -qx "${ANISTATION_SERIAL} device"; then
      printf '%s\n' "$ANISTATION_SERIAL"
      return 0
    fi
  fi
  local s name
  while read -r s; do
    [[ -z "$s" ]] && continue
    name="$("$ADB" -s "$s" emu avd name 2>/dev/null | head -n 1 | tr -d '\r\n' || true)"
    if [[ "$name" == "$AVD_NAME" ]]; then
      printf '%s\n' "$s"
      return 0
    fi
  done < <("$ADB" devices 2>/dev/null | awk '/^emulator-[0-9]+[[:space:]]+device$/ { print $1 }')
}

WAS_RUNNING=false
if [[ -n "$(find_avd_serial || true)" ]]; then
  WAS_RUNNING=true
fi

cleanup() {
  if [[ "$WAS_RUNNING" == false && "$KEEP_RUNNING" == false ]]; then
    log "Stopping emulator started by smoke test..."
    "$EMU_HELPER" stop >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

if [[ "$WAS_RUNNING" == false ]]; then
  if [[ "$HEADLESS" == true ]]; then
    "$EMU_HELPER" start --headless
  else
    "$EMU_HELPER" start
  fi
fi

SERIAL="$(find_avd_serial || true)"
if [[ -z "$SERIAL" ]]; then
  SERIAL="$("$ADB" devices | awk '/^emulator-[0-9]+[[:space:]]+device$/ { print $1; exit }')"
fi
if [[ -z "$SERIAL" ]]; then
  echo "[tv-smoke] ERROR: no emulator connected." >&2
  exit 1
fi

if [[ "$NO_BUILD" == false ]]; then
  log "Building & installing debug APK onto $SERIAL..."
  (cd "$ROOT_DIR" && ANDROID_SERIAL="$SERIAL" ./gradlew installDebug)
fi

snap() {
  local name="$1"
  local label="$2"
  local file="$OUT_DIR/$name.png"
  "$ADB" -s "$SERIAL" exec-out screencap -p > "$file"
  printf '%s|%s\n' "$name.png" "$label" >> "$OUT_DIR/manifest.txt"
  log "Captured $name.png ($label)"
}

key() {
  "$ADB" -s "$SERIAL" shell input keyevent "$1"
  sleep "${2:-0.9}"
}

assert_app_alive() {
  local pid
  pid="$("$ADB" -s "$SERIAL" shell pidof "$PKG" 2>/dev/null | tr -d '\r\n' || true)"
  if [[ -z "$pid" ]]; then
    echo "[tv-smoke] FAIL: $PKG process is no longer running!" >&2
    return 1
  fi
}

# Reset logcat and force-stop app for clean cold start
"$ADB" -s "$SERIAL" logcat -c
"$ADB" -s "$SERIAL" shell am force-stop "$PKG" || true
sleep 0.5

log "Cold-launching $PKG/$ACTIVITY..."
"$ADB" -s "$SERIAL" shell am start -W -n "$PKG/$ACTIVITY"
sleep 6
assert_app_alive
snap "01-home" "01. Главная (холодный старт + загрузка секций)"

# Navigate down on Home to inspect Hero/sections focus
key KEYCODE_DPAD_DOWN 1.0
key KEYCODE_DPAD_RIGHT 0.8
assert_app_alive
snap "02-home-focus" "02. Главная (навигация по карточкам D-pad)"

# Move focus to Left Navigation Rail and walk tabs
key KEYCODE_DPAD_LEFT 0.6
key KEYCODE_DPAD_LEFT 0.6
key KEYCODE_DPAD_LEFT 0.6

# Switch to Search
key KEYCODE_DPAD_DOWN 0.6
key KEYCODE_DPAD_CENTER 1.5
assert_app_alive
snap "03-search" "03. Поиск"

# Switch to Library
key KEYCODE_DPAD_LEFT 0.6
key KEYCODE_DPAD_DOWN 0.6
key KEYCODE_DPAD_CENTER 1.5
assert_app_alive
snap "04-library" "04. Моё (Библиотека)"

# Switch to Catalog
key KEYCODE_DPAD_LEFT 0.6
key KEYCODE_DPAD_DOWN 0.6
key KEYCODE_DPAD_CENTER 2.5
assert_app_alive
snap "05-catalog" "05. Каталог"

# Switch to Schedule
key KEYCODE_DPAD_LEFT 0.6
key KEYCODE_DPAD_DOWN 0.6
key KEYCODE_DPAD_CENTER 2.5
assert_app_alive
snap "06-schedule" "06. Расписание"

# Switch to Account / Settings
key KEYCODE_DPAD_LEFT 0.6
key KEYCODE_DPAD_DOWN 0.6
key KEYCODE_DPAD_CENTER 1.5
assert_app_alive
snap "07-settings" "07. Аккаунт и настройки"

# First-press Back from secondary tab must return to Home
key KEYCODE_BACK 1.5
assert_app_alive
snap "08-back-to-home" "08. Возврат на Главную по первому нажатию Back"

# Collect logcat and check for crashes / ANRs
"$ADB" -s "$SERIAL" logcat -d > "$OUT_DIR/logcat.txt"
CRASH_COUNT=0
if grep -E "FATAL EXCEPTION|ANR in $PKG|Process: $PKG.*PID:" "$OUT_DIR/logcat.txt" > "$OUT_DIR/crashes.txt" 2>/dev/null; then
  CRASH_COUNT="$(wc -l < "$OUT_DIR/crashes.txt" | tr -d ' ')"
fi

# Generate dark TV-styled visual HTML gallery for instant eye-check
python3 - "$OUT_DIR" "$STAMP" "$CRASH_COUNT" <<'PY'
import sys, pathlib, html

out_dir = pathlib.Path(sys.argv[1])
stamp = sys.argv[2]
crash_count = int(sys.argv[3])
manifest = (out_dir / "manifest.txt").read_text().splitlines()

cards = []
for line in manifest:
    img, label = line.split("|", 1)
    cards.append(f"""
    <figure class="card">
      <a href="{html.escape(img)}" target="_blank">
        <img src="{html.escape(img)}" alt="{html.escape(label)}" loading="lazy" />
      </a>
      <figcaption>{html.escape(label)}</figcaption>
    </figure>""")

status_badge = (
    '<span class="badge ok">PASS — 0 crashes / ANRs</span>'
    if crash_count == 0
    else f'<span class="badge fail">FAIL — {crash_count} crash lines (see crashes.txt)</span>'
)

page = f"""<!doctype html>
<html lang="ru">
<head>
  <meta charset="utf-8" />
  <title>AniStation TV Smoke Report ({html.escape(stamp)})</title>
  <style>
    body {{ margin: 0; padding: 28px; background: #0c0e14; color: #f3f5fa; font-family: -apple-system, BlinkMacSystemFont, sans-serif; }}
    header {{ display: flex; align-items: center; justify-content: space-between; margin-bottom: 24px; gap: 16px; flex-wrap: wrap; }}
    h1 {{ margin: 0; font-size: 22px; }}
    .meta {{ color: #9aa4b8; font-size: 13px; }}
    .badge {{ padding: 6px 12px; border-radius: 999px; font-weight: 600; font-size: 13px; }}
    .badge.ok {{ background: rgba(16, 185, 129, 0.18); color: #34d399; border: 1px solid rgba(52, 211, 153, 0.35); }}
    .badge.fail {{ background: rgba(239, 68, 68, 0.18); color: #f87171; border: 1px solid rgba(248, 113, 113, 0.35); }}
    .grid {{ display: grid; grid-template-columns: repeat(auto-fill, minmax(460px, 1fr)); gap: 18px; }}
    .card {{ margin: 0; background: #151924; border: 1px solid #262c3d; border-radius: 12px; overflow: hidden; }}
    .card img {{ width: 100%; display: block; aspect-ratio: 16 / 9; object-fit: cover; background: #000; }}
    .card figcaption {{ padding: 10px 14px; font-size: 14px; color: #e2e8f0; }}
  </style>
</head>
<body>
  <header>
    <div>
      <h1>AniStation TV — Visual Smoke Report</h1>
      <div class="meta">Run: {html.escape(stamp)} · Emulator 1920×1080 (Android TV API 33 ARM64) · <a href="logcat.txt" style="color:#60a5fa">logcat.txt</a></div>
    </div>
    {status_badge}
  </header>
  <main class="grid">
    {"".join(cards)}
  </main>
</body>
</html>
"""
(out_dir / "index.html").write_text(page)
PY

log "Visual gallery generated -> $OUT_DIR/index.html"
if [[ "$CRASH_COUNT" -gt 0 ]]; then
  echo "[tv-smoke] FAIL: Detected crash/ANR lines in logcat ($OUT_DIR/crashes.txt):" >&2
  cat "$OUT_DIR/crashes.txt" >&2
  exit 1
fi

log "PASS: Smoke test completed with 0 crashes/ANRs!"
