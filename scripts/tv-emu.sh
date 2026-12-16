#!/usr/bin/env bash
# Local Android TV (1080p ARM64) emulator helper for AniStation TV on macOS.
# Usage:
#   ./scripts/tv-emu.sh setup                 # Install emulator + Android TV API 33 ARM64 image & create AVD
#   ./scripts/tv-emu.sh start [--headless]    # Start AVD and wait until fully booted
#   ./scripts/tv-emu.sh run [--release]       # Build/install APK and launch AniStation TV on emulator
#   ./scripts/tv-emu.sh remote <key>          # Send TV remote key: up|down|left|right|ok|back|home|menu|playpause
#   ./scripts/tv-emu.sh screenshot [file.png] # Save PNG screenshot from emulator
#   ./scripts/tv-emu.sh companion             # Forward port 8765 to test QR companion web UI in Mac browser
#   ./scripts/tv-emu.sh logcat                # Stream filtered AniStation / ExoPlayer / crash logs
#   ./scripts/tv-emu.sh stop                  # Shut down running emulator

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export AVDMANAGER_OPTS="${AVDMANAGER_OPTS:--Dcom.android.sdkmanager.toolsdir=$ANDROID_HOME/cmdline-tools/latest}"
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:/opt/homebrew/bin:$PATH"

AVD_NAME="${ANISTATION_AVD:-AniStation_TV_1080p}"
SYSTEM_IMAGE="${ANISTATION_TV_IMAGE:-system-images;android-33;android-tv;arm64-v8a}"
DEBUG_PKG="com.anistation.tv.debug"
RELEASE_PKG="com.anistation.tv"
MAIN_ACTIVITY="com.anistation.tv.MainActivity"

ADB="$ANDROID_HOME/platform-tools/adb"
EMULATOR="$ANDROID_HOME/emulator/emulator"

log() { printf '[tv-emu] %s\n' "$*"; }
err() { printf '[tv-emu] ERROR: %s\n' "$*" >&2; }

emulator_serial() {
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
  # Fallback to first online emulator if AVD name did not match
  "$ADB" devices 2>/dev/null | awk '/^emulator-[0-9]+[[:space:]]+device$/ { print $1; exit }'
}

wait_for_boot() {
  local serial=""
  log "Waiting for emulator to appear on adb..."
  for _ in $(seq 1 90); do
    serial="$(emulator_serial || true)"
    if [[ -n "$serial" ]]; then
      break
    fi
    sleep 1
  done
  if [[ -z "$serial" ]]; then
    err "Emulator did not come online in time."
    return 1
  fi

  log "Connected to $serial — waiting for Android TV boot_completed..."
  for _ in $(seq 1 120); do
    local booted
    booted="$("$ADB" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r\n' || true)"
    if [[ "$booted" == "1" ]]; then
      # Dismiss any system keyguard/screensaver and wake screen
      "$ADB" -s "$serial" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
      "$ADB" -s "$serial" shell wm dismiss-keyguard >/dev/null 2>&1 || true
      log "Android TV emulator ($serial) is booted and ready!"
      return 0
    fi
    sleep 2
  done
  err "Timed out waiting for sys.boot_completed=1 on $serial."
  return 1
}

cmd_setup() {
  if ! command -v sdkmanager >/dev/null 2>&1 || ! command -v avdmanager >/dev/null 2>&1; then
    err "sdkmanager / avdmanager not found in PATH."
    exit 1
  fi

  log "Ensuring emulator & Android TV ARM64 image ($SYSTEM_IMAGE) are installed..."
  yes | sdkmanager --sdk_root="$ANDROID_HOME" --licenses >/dev/null 2>&1 || true
  sdkmanager --sdk_root="$ANDROID_HOME" "emulator" "$SYSTEM_IMAGE"

  if "$EMULATOR" -list-avds 2>/dev/null | grep -qx "$AVD_NAME"; then
    log "AVD '$AVD_NAME' already exists."
  else
    log "Creating AVD '$AVD_NAME' (1080p Android TV)..."
    echo "no" | avdmanager create avd \
      --force \
      --name "$AVD_NAME" \
      --package "$SYSTEM_IMAGE" \
      --device "tv_1080p" \
      --abi "arm64-v8a"
  fi

  local cfg="$HOME/.android/avd/${AVD_NAME}.avd/config.ini"
  if [[ -f "$cfg" ]]; then
    # Guarantee hardware D-pad, keyboard input, 1080p xhdpi, and generous RAM for ExoPlayer + Coil
    python3 - "$cfg" <<'PY'
import sys, pathlib
p = pathlib.Path(sys.argv[1])
lines = p.read_text().splitlines()
overrides = {
    "hw.dPad": "yes",
    "hw.keyboard": "yes",
    "hw.ramSize": "3072",
    "vm.heapSize": "512",
    "hw.gpu.enabled": "yes",
    "hw.gpu.mode": "auto",
    "hw.lcd.width": "1920",
    "hw.lcd.height": "1080",
    "hw.lcd.density": "320",
    "hw.initialOrientation": "landscape",
    "disk.dataPartition.size": "4096M",
}
out = []
seen = set()
for line in lines:
    if "=" in line:
        k = line.split("=", 1)[0].strip()
        if k in overrides:
            out.append(f"{k}={overrides[k]}")
            seen.add(k)
            continue
    out.append(line)
for k, v in overrides.items():
    if k not in seen:
        out.append(f"{k}={v}")
p.write_text("\n".join(out) + "\n")
PY
    log "Configured $cfg (1920x1080 @ 320dpi, D-pad + keyboard enabled, 3 GB RAM)."
  fi
}

cmd_start() {
  local headless=false
  if [[ "${1:-}" == "--headless" ]]; then
    headless=true
  fi

  local existing
  existing="$(emulator_serial || true)"
  if [[ -n "$existing" ]]; then
    log "Emulator is already running ($existing)."
    wait_for_boot
    return 0
  fi

  if [[ ! -x "$EMULATOR" ]] || ! "$EMULATOR" -list-avds 2>/dev/null | grep -qx "$AVD_NAME"; then
    cmd_setup
  fi

  local log_dir="$ROOT_DIR/.tv-test-artifacts"
  mkdir -p "$log_dir"
  local emu_log="$log_dir/emulator.log"

  local flags=(
    -avd "$AVD_NAME"
    -no-boot-anim
    -no-snapshot-save
    -gpu host
  )
  if [[ "$headless" == true ]]; then
    flags+=(-no-window -no-audio)
    log "Starting '$AVD_NAME' in headless mode (log: $emu_log)..."
  else
    log "Starting '$AVD_NAME' with interactive macOS window (arrows = D-pad, Enter = OK, Esc = Back)..."
  fi

  nohup "$EMULATOR" "${flags[@]}" >"$emu_log" 2>&1 </dev/null &
  disown || true
  wait_for_boot
}

cmd_run() {
  local mode="debug"
  if [[ "${1:-}" == "--release" ]]; then
    mode="release"
  fi

  local serial
  serial="$(emulator_serial || true)"
  if [[ -z "$serial" ]]; then
    cmd_start
    serial="$(emulator_serial)"
  fi

  if [[ "$mode" == "release" ]]; then
    log "Building release APK..."
    (cd "$ROOT_DIR" && ./gradlew assembleRelease)
    local apk
    apk="$(ls -t "$ROOT_DIR"/app/build/outputs/apk/release/*.apk | head -n 1)"
    log "Installing release APK ($apk) onto $serial..."
    "$ADB" -s "$serial" install -r "$apk"
    "$ADB" -s "$serial" shell am start -n "$RELEASE_PKG/$MAIN_ACTIVITY"
    log "Launched $RELEASE_PKG on $serial."
  else
    log "Building & installing debug APK onto $serial..."
    (cd "$ROOT_DIR" && ANDROID_SERIAL="$serial" ./gradlew installDebug)
    "$ADB" -s "$serial" shell am start -n "$DEBUG_PKG/$MAIN_ACTIVITY"
    log "Launched $DEBUG_PKG on $serial."
  fi
}

cmd_remote() {
  local key="${1:-}"
  local serial
  serial="$(emulator_serial || true)"
  if [[ -z "$serial" ]]; then
    err "No running emulator found. Run './scripts/tv-emu.sh start' first."
    exit 1
  fi

  local keycode=""
  case "$key" in
    up)        keycode="KEYCODE_DPAD_UP" ;;
    down)      keycode="KEYCODE_DPAD_DOWN" ;;
    left)      keycode="KEYCODE_DPAD_LEFT" ;;
    right)     keycode="KEYCODE_DPAD_RIGHT" ;;
    ok|enter)  keycode="KEYCODE_DPAD_CENTER" ;;
    back)      keycode="KEYCODE_BACK" ;;
    home)      keycode="KEYCODE_HOME" ;;
    menu)      keycode="KEYCODE_MENU" ;;
    playpause) keycode="KEYCODE_MEDIA_PLAY_PAUSE" ;;
    *)
      err "Unknown remote key '$key'. Use: up|down|left|right|ok|back|home|menu|playpause"
      exit 1
      ;;
  esac
  "$ADB" -s "$serial" shell input keyevent "$keycode"
}

cmd_screenshot() {
  local serial
  serial="$(emulator_serial || true)"
  if [[ -z "$serial" ]]; then
    err "No running emulator found."
    exit 1
  fi
  local out="${1:-$ROOT_DIR/.tv-test-artifacts/screen-$(date +%Y%m%d-%H%M%S).png}"
  mkdir -p "$(dirname "$out")"
  "$ADB" -s "$serial" exec-out screencap -p > "$out"
  log "Saved screenshot -> $out"
}

cmd_companion() {
  local serial
  serial="$(emulator_serial || true)"
  if [[ -z "$serial" ]]; then
    err "No running emulator found."
    exit 1
  fi
  "$ADB" -s "$serial" forward tcp:8765 tcp:8765
  log "Forwarded emulator companion server -> http://127.0.0.1:8765"
  log "Open Account/Settings -> QR login or Wi-Fi update in AniStation TV, then open http://127.0.0.1:8765 in your Mac browser."
}

cmd_logcat() {
  local serial
  serial="$(emulator_serial || true)"
  if [[ -z "$serial" ]]; then
    err "No running emulator found."
    exit 1
  fi
  "$ADB" -s "$serial" logcat -v time AndroidRuntime:E ExoPlayer:I AniStation:V KodikExtractor:V NetworkHelper:V '*:S'
}

cmd_stop() {
  local serial
  serial="$(emulator_serial || true)"
  if [[ -z "$serial" ]]; then
    log "No running emulator found."
    return 0
  fi
  log "Stopping $serial..."
  "$ADB" -s "$serial" emu kill || true
}

case "${1:-help}" in
  setup)      shift; cmd_setup "$@" ;;
  start)      shift; cmd_start "$@" ;;
  run)        shift; cmd_run "$@" ;;
  remote)     shift; cmd_remote "$@" ;;
  screenshot) shift; cmd_screenshot "$@" ;;
  companion)  shift; cmd_companion "$@" ;;
  logcat)     shift; cmd_logcat "$@" ;;
  stop)       shift; cmd_stop "$@" ;;
  *)
    sed -n '2,12p' "$0"
    ;;
esac
