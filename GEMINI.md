---
description: AniStation TV build, signing, and Jetpack Compose for TV UX guardrails
---

# AniStation TV — Project Rules

## Versioning, Signing & APK Delivery
- Before every new APK build after changes, increment `versionCode` (+1) and `versionName` (SemVer) in `app/build.gradle.kts` and document changes in `CHANGELOG.md`.
- Always sign release builds with the persistent release keystore (`CN=AniStation TV`, `release-keystore.jks` + `keystore.properties`, gitignored) so OTA/Wi-Fi updates install cleanly over previous versions without data loss.
- Export the signed APK to project root as `AniStation-v<versionName>.apk` and delete older `AniStation-v*.apk` files from the root.
- Verify `versionCode`/`versionName` via `aapt2 dump badging`, certificate DN via `apksigner verify --print-certs`, and ensure `testDebugUnitTest` + `lintVitalRelease` pass before reporting complete.
- Never commit `.apk`, `local.properties`, `release-keystore.jks`, or `keystore.properties`; before switching repository visibility to public, audit git history for secrets.

## Jetpack Compose for TV Guardrails (Yandex TV Station / Android TV)
- **Single Focus Target**: Never chain `.focusable()` after `.clickable()` (Compose 1.7+ `clickable` already creates a `FocusableNode`; nested focus nodes cause D-pad bounce, scroll jitter, and missed presses).
- **Zero-Recomposition Focus Animations**: Never read `animateFloatAsState` via `.scale(scale)` in composition; read `scaleState.value` inside `.graphicsLayer { scaleX = ...; scaleY = ... }` to keep scrolling at 60fps.
- **Stable Scroll Geometry**: Enforce `minLines = 2, maxLines = 2` on poster titles, add vertical `contentPadding` headroom on `LazyRow`s with scaled cards, keep border width constant on focus, and gate `HeroBanner` updates on banner visibility via a lambda `itemProvider`.
- **Navigation Layers & Focus Restore**: Render only the active top navigation layer (do not keep obscured screens composed behind overlays), preserve tab/scroll state in `NavigationStateStore`, and never fall back to `focusRequesters.values.firstOrNull()` (which yanks scroll to the top).
- **Responsive Grids & Long Pickers**: Build multi-column grids with `BoxWithConstraints` + `calculateGridColumns` + `Modifier.weight(1f)` + trailing spacers; for long lists (dubbings, episode ranges), use compact trigger buttons opening isolated `Dialog` pickers rather than competing horizontal rows.
- **First-Press Back Reliability**: Handle Back on secondary tabs (return to Home); in the player, exit immediately on Back when paused (`!isPlaying`) and avoid silent Back interception; set `isFocusable = false` and `isFocusableInTouchMode = false` on `PlayerView` and `WebView`.
- **Complete TV Action Flows**: On TV (no browser/mouse), avoid half-finished read-only actions — e.g., update checkers must download and launch the installer directly via `FileProvider` rather than only displaying a URL.

## Local Build Environment (macOS)
- `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`
- `ANDROID_HOME=/Users/belevd/Library/Android/sdk`
- `aapt2`: `/Users/belevd/Library/Android/sdk/build-tools/35.0.0/aapt2`
- `apksigner`: `/Users/belevd/Library/Android/sdk/build-tools/35.0.0/apksigner`
- `adb`: `/Users/belevd/Library/Android/sdk/platform-tools/adb`
