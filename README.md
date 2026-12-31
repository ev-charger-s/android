# EV Chargers — Android & Android Auto (`com.mobulum.evchargers`)

Open-source, account-free, offline-first European EV charger finder for **Android** and **Android Auto** (`androidx.car.app.category.POI`).

## Architecture

- **Phone UI**: Kotlin + Jetpack Compose + Material 3 + **MapLibre Native** (OpenFreeMap/OSM vector tiles, zero Google Maps billing).
- **Offline Storage**: Per-country gzipped **SQLite + R-Tree** packs downloaded from `https://chargers.mobulum.com/mobile/manifest.json` (built automatically by `ev-charger-s/web`), with SHA-256 verification and automatic B-Tree fallback.
- **Live Status**: Optional non-blocking calls to `https://api.chargers.mobulum.com` (`ev-charger-s/worker`) for live availability and pricing (Poland EIPA out of the box).
- **Android Auto (`POI`)**: `PlaceListMapTemplate` (strictly capped at 6 items), `SearchTemplate`, `PaneTemplate` with one-tap `ACTION_NAVIGATE` handoff to Google Maps / Waze, and `PermissionPromptScreen` when location permission is missing.
- **No Google Play Services required** for core location (`LocationManager`) or map rendering (MapLibre).

## Build & Test

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest assembleDebug
```

## Testing on Android Auto Desktop Head Unit (DHU) on macOS

1. Install **Android Auto Desktop Head Unit Emulator** from Android Studio SDK Manager (`SDK Tools`).
2. Enable **Developer settings → Unknown sources** inside Android Auto on your phone.
3. Forward the DHU socket over USB and start DHU:
   ```bash
   adb forward tcp:5277 tcp:5277
   "$HOME/Library/Android/sdk/extras/google/auto/desktop-head-unit"
   ```
4. Launch **EV Chargers (Debug)** on the head unit screen. (`BuildConfig.DEBUG` allows DHU via `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR`; release builds restrict to allowlisted hosts.)

## Data Sources

- **Official NAP registries**: EIPA (Poland, live status/pricing), BNetzA (Germany), IRVE (France), NDW (Netherlands), BEEV (Belgium)
- **Pan-European fallback**: OpenChargeMap (CC BY 4.0) for countries without official NAP packs
- **Basemap**: OpenFreeMap / OpenStreetMap
