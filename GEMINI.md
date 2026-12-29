---
description: AniStation TV project map, engineering workflow, signing, and Jetpack Compose for TV UX guardrails
---

# AniStation TV — Project Rules

## Project Overview & Architecture Map
- **Product**: **AniStation TV** (`com.anistation.tv`) — native Android TV / Yandex TV Station (YaOS) anime streaming app built with Kotlin, Jetpack Compose for TV (`compose-bom:2025.02.00`), Media3 ExoPlayer, Coil 3, OkHttp (with built-in DNS-over-HTTPS), Room (`v4` with local profiles, per-anime dubbing preferences & explicit migrations), and DataStore.
- **Repository & Backlog**: Public GitHub repo `belevd/AniStation` (`gh` CLI authenticated as `belevd`). Track bugs/features in GitHub Issues, document major decisions in `docs/adr/` (`ADR-0001`–`0007`), and update `CHANGELOG.md` on every release.
- **Key Packages** (`app/src/main/java/com/anistation/tv/`):
  - `MainActivity.kt` & `ui/navigation/NavigationState.kt` — top-layer navigation shell, left rail, and preserved tab/scroll/focus state.
  - `ui/screens/` & `ui/components/TvComponents.kt` — Home, Search, Library, Catalog, Schedule, Details, Account/Settings, and reusable TV UI widgets.
  - `player/` — Media3 ExoPlayer (`AnimePlayerScreen.kt`), timeline preview loader (`TimelinePreviewLoader.kt`), WebView fallback (`WebViewStreamSniffer.kt`), and pure unit-tested playback/filler/scrub logic (`PlayerLogic.kt`).
  - `data/remote/` — pluggable catalog providers (`YummyAnimeProvider`, `AniLibriaProvider`, `ShikimoriProvider`), Kodik stream & preview-tiles extractor (`KodikStreamExtractor.kt`), `NetworkHelper` (DoH), `NetworkDiagnostics`, `GitHubUpdateChecker` (1-click OTA download + install).
  - `data/local/` & `data/AnimeRepository.kt` — Room entities/DAOs/migrations, DataStore settings, cloud sync, Watch Next channel.
  - `auth/CompanionAuthServer.kt` — local Wi-Fi QR companion server for phone login and Wi-Fi APK upload + `FileProvider` installer.

## Engineering Workflow & Multi-Chat Conventions
- **Language**: Communicate concisely with the user in **Russian**; keep code, identifiers, commit messages, and ADRs clean and consistent.
- **Context First**: Before making architectural changes, check `docs/adr/README.md` and `CONTRIBUTING.md`; record new significant architectural decisions as the next `docs/adr/00XX-*.md`.
- **Git Discipline**: Work on feature/fix branches (`feat/...`, `fix/...`), merge with `--no-ff` into `main`, cut annotated tags `vX.Y.Z`, and clean up temporary worktrees + merged branches after release (use the `anistation-release` skill).
- **Parallel Chats Safety**: Never revert, discard, or overwrite unrelated uncommitted changes in the working tree (another chat or IDE session may be working concurrently); stage only the files you intentionally changed.
- **Database Safety**: Preserve user watch history & profiles across upgrades — never use `fallbackToDestructiveMigration()`; always write an explicit Room `Migration` when changing schema.

## Versioning, Signing & APK Delivery
- Before every new APK build after changes, increment `versionCode` (+1) and `versionName` (SemVer) in `app/build.gradle.kts` and document changes in `CHANGELOG.md`.
- Always sign release builds with the persistent release keystore (`CN=AniStation TV`, `release-keystore.jks` + `keystore.properties`, gitignored) so OTA/Wi-Fi updates install cleanly over previous versions without data loss.
- Export the signed APK to project root as `AniStation-v<versionName>.apk` and delete older `AniStation-v*.apk` files from the root.
- Verify `versionCode`/`versionName` via `aapt2 dump badging`, certificate DN via `apksigner verify --print-certs`, and ensure `testDebugUnitTest` + `lintVitalRelease` pass before reporting complete.
- Never commit `.apk`, `local.properties`, `release-keystore.jks`, or `keystore.properties`; before switching repository visibility to public, audit git history for secrets.

## Jetpack Compose for TV Guardrails (Yandex TV Station / Android TV)
- **Single-Spotlight Focus (Kinopoisk TV Style)**: Follow the "one spotlight per screen" principle so any user immediately sees where the remote cursor is without learning the UI first. Never give unfocused buttons, chips, or primary CTAs bright solid accent fills or competing colored borders — all unfocused controls use calm dark glass/surface tones (and unfocused player transport icons stay bare without circles/borders). Only the single currently focused control lights up with the signature coral gradient (`#FF4D6D` → `#FF758F`), crisp white content, and smooth `graphicsLayer` scale (`1.05f`–`1.16f`) — never add `Modifier.shadow` or outer glow halos on TV buttons (they clip awkwardly inside containers and disrupt layout). Represent `selected`/active states only via quiet indicators (`✓` checkmark, tinted icon, or `▶ Сейчас` badge that stays legible in focus), always auto-focus the primary CTA on screen entry (e.g., «Смотреть»), and show an explicit text caption for focused icon-only buttons.
- **Single Focus Target**: Never chain `.focusable()` after `.clickable()` (Compose 1.7+ `clickable` already creates a `FocusableNode`; nested focus nodes cause D-pad bounce, scroll jitter, and missed presses).
- **Zero-Recomposition Focus Animations**: Never read `animateFloatAsState` via `.scale(scale)` in composition; read `scaleState.value` inside `.graphicsLayer { scaleX = ...; scaleY = ... }` to keep scrolling at 60fps.
- **Stable Scroll Geometry**: Enforce `minLines = 2, maxLines = 2` on poster titles, add vertical `contentPadding` headroom on `LazyRow`s with scaled cards, keep border width constant on focus, and gate `HeroBanner` updates on banner visibility via a lambda `itemProvider`.
- **Navigation Layers & Focus Restore**: Render only the active top navigation layer (do not keep obscured screens composed behind overlays), preserve tab/scroll state in `NavigationStateStore`, and never fall back to `focusRequesters.values.firstOrNull()` (which yanks scroll to the top).
- **Responsive Grids & Long Pickers**: Build multi-column grids with `BoxWithConstraints` + `calculateGridColumns` + `Modifier.weight(1f)` + trailing spacers; for long lists (dubbings, episode ranges), use compact trigger buttons opening isolated `Dialog` pickers rather than competing horizontal rows.
- **First-Press Back Reliability & No Ancestor `.focusable()`**: Never place `.focusable()` on a parent container wrapping interactive children/drawers — in Compose 1.7+, `KEYCODE_BACK` triggers `FocusDirection.Exit` to the focusable ancestor and swallows the first `BackHandler` press. Place hidden-mode focus anchors as sibling nodes with `focusProperties { canFocus = ... }`. In the player, first Back closes any open nested menu (restoring focus to its triggering button/row) or hides open controls (both when playing and when paused, without unpausing); Back when controls are hidden saves progress and exits. Set `isFocusable = false` and `isFocusableInTouchMode = false` on `PlayerView` and `WebView`.
- **Disappearing Focus Targets & Tall Top Banners**: Whenever a contextual floating button (e.g., Skip Opening / Next Episode) can disappear via `AnimatedVisibility` while focused, track its focus and explicitly restore focus to the active control bar or root anchor on click/hide so D-pad never stalls. For tall top `LazyColumn` items whose focusable buttons sit near the bottom (`HeroBanner`), trigger `animateScrollToItem(0, 0)` after `withFrameNanos {}` when focus enters from below so the full item becomes visible on the first Up press.
- **Capability Gating on YaOS / Android TV**: Never silently swallow `ActivityNotFoundException` for optional system features (e.g., voice search `RecognizerIntent`). Declare Android 11+ `<queries>` in `AndroidManifest.xml`, check availability upfront, style unavailable controls as muted, and show explicit Russian user feedback on missing support, denied permissions, or errors.
- **JVM & Robolectric Test Pitfalls**: Because `unitTests.isReturnDefaultValues = true`, Android framework calls like `android.util.Base64.decode` return `null` instead of throwing in pure JVM unit tests — use null-coalescing (`?:`) fallbacks to JDK APIs rather than `runCatching { ... }.getOrElse { ... }`. In Robolectric Compose tests collecting Room `Flow`s, move the Activity to `Lifecycle.State.DESTROYED` in `@After` before closing `AppDatabase` to avoid `SQLiteConnectionPool closed` races.
- **Complete TV Action Flows**: On TV (no browser/mouse), avoid half-finished read-only actions — e.g., update checkers must download and launch the installer directly via `FileProvider` rather than only displaying a URL.
- **Tab & Rail Focus Boundaries**: On screens with horizontal category tabs beside the left rail, group the screen with `focusGroup()` + `focusProperties { enter / exit }` so entering from the rail lands on the active tab (not the geometrically closest lower row), `Up` from tab content returns to the active tab, and `Down` at the bottom of a tab does not leak sideways into the left rail (`FocusRequester.Cancel`); keep `CompanionAuthServer` running only while a QR dialog is actually open.

## Local Build Environment (macOS)
- `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`
- `ANDROID_HOME=/Users/belevd/Library/Android/sdk`
- `aapt2`: `/Users/belevd/Library/Android/sdk/build-tools/35.0.0/aapt2`
- `apksigner`: `/Users/belevd/Library/Android/sdk/build-tools/35.0.0/apksigner`
- `adb`: `/Users/belevd/Library/Android/sdk/platform-tools/adb`
