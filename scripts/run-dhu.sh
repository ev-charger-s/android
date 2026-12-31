#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
WEB_DIR="$(cd "${ANDROID_DIR}/../web" && pwd)"
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
ADB="${SDK_DIR}/platform-tools/adb"
DHU="${SDK_DIR}/extras/google/auto/desktop-head-unit"
APK="${ANDROID_DIR}/app/build/outputs/apk/debug/app-debug.apk"
PKG="com.mobulum.evchargers.debug"
SKIP_LAUNCH="${SKIP_LAUNCH:-0}"
TMP_DIR=""

cleanup() {
  if [[ -n "${TMP_DIR}" && -d "${TMP_DIR}" ]]; then
    rm -rf "${TMP_DIR}"
  fi
}
trap cleanup EXIT

if [[ ! -x "${DHU}" ]]; then
  echo "Error: desktop-head-unit not found at ${DHU}" >&2
  echo "Install it with: sdkmanager --install 'extras;google;auto'" >&2
  exit 1
fi

if [[ ! -f "${APK}" ]]; then
  echo "Error: debug APK not found at ${APK}" >&2
  echo "Build it first with: ./gradlew assembleDebug" >&2
  exit 1
fi

DEVICES="$("${ADB}" devices | awk 'NR>1 && $2=="device" {print $1}')"
if [[ -z "${DEVICES}" ]]; then
  echo "No connected Android device detected via adb." >&2
  echo "Connect and unlock your phone (with USB debugging enabled), then retry." >&2
  exit 1
fi

SERIAL="$(printf '%s\n' "${DEVICES}" | head -n 1)"
echo "Using device: ${SERIAL}"

echo "Installing ${APK}..."
"${ADB}" -s "${SERIAL}" install -r "${APK}"

echo "Granting location permissions to ${PKG}..."
"${ADB}" -s "${SERIAL}" shell pm grant "${PKG}" android.permission.ACCESS_FINE_LOCATION
"${ADB}" -s "${SERIAL}" shell pm grant "${PKG}" android.permission.ACCESS_COARSE_LOCATION

if [[ -f "${WEB_DIR}/public/eipa.db.json" ]]; then
  echo "Building and seeding Poland (EIPA) offline pack..."
  TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/ev-dhu-seed.XXXXXX")"
  SINGLE_IN="${TMP_DIR}/in"
  OUT_DIR="${TMP_DIR}/out"
  mkdir -p "${SINGLE_IN}" "${OUT_DIR}"
  ln -s "${WEB_DIR}/public/eipa.db.json" "${SINGLE_IN}/eipa.db.json"
  node "${WEB_DIR}/scripts/build-sqlite.mjs" --in "${SINGLE_IN}" --out "${OUT_DIR}"

  gunzip -c "${OUT_DIR}/pl.sqlite.gz" > "${OUT_DIR}/pl.sqlite"
  node -e '
    const fs = require("node:fs");
    const m = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
    const pl = m.countries.find((c) => c.code === "pl");
    if (!pl) process.exit(1);
    const installed = [{
      code: pl.code,
      generated_at: pl.generated_at,
      sha256: pl.sha256,
      stations: pl.stations,
      sqlite_bytes: pl.sqlite_bytes,
    }];
    fs.writeFileSync(process.argv[2], JSON.stringify(installed));
  ' "${OUT_DIR}/manifest.json" "${OUT_DIR}/installed_packs.json"

  "${ADB}" -s "${SERIAL}" push "${OUT_DIR}/pl.sqlite" /data/local/tmp/ev_pl.sqlite >/dev/null
  "${ADB}" -s "${SERIAL}" push "${OUT_DIR}/installed_packs.json" /data/local/tmp/ev_installed_packs.json >/dev/null
  "${ADB}" -s "${SERIAL}" shell "run-as ${PKG} mkdir -p files/packs && run-as ${PKG} cp /data/local/tmp/ev_pl.sqlite files/packs/pl.sqlite && run-as ${PKG} cp /data/local/tmp/ev_installed_packs.json files/packs/installed_packs.json && rm -f /data/local/tmp/ev_pl.sqlite /data/local/tmp/ev_installed_packs.json"
  echo "Seeded PL offline pack into ${PKG}."
else
  echo "Warning: ${WEB_DIR}/public/eipa.db.json not found — skipping PL pack seeding."
fi

echo "Forwarding tcp:5277 -> tcp:5277..."
"${ADB}" -s "${SERIAL}" forward tcp:5277 tcp:5277

if [[ "${SKIP_LAUNCH}" == "1" ]]; then
  echo "SKIP_LAUNCH=1 set; skipping desktop-head-unit launch."
  exit 0
fi

echo "Launching Android Auto Desktop Head Unit..."
echo "(Make sure 'Start head unit server' is running in Android Auto Developer settings on the phone.)"
exec "${DHU}"
