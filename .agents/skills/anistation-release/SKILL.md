---
name: anistation-release
description: >-
  Use this skill when preparing, building, verifying, tagging, and publishing a
  new release of AniStation TV (APK build, version bump, changelog update,
  signature check, and GitHub Release tag push).
---

# AniStation TV Release Runbook

Follow these steps in order whenever cutting a new `vX.Y.Z` release of AniStation TV.

## 1. Prepare Branch & Version Metadata
1. Ensure work is on a clean feature/fix branch cut from `main`.
2. In `app/build.gradle.kts`, increment `versionCode` by `+1` and bump `versionName` (`MAJOR.MINOR.PATCH`).
3. Add a `## [X.Y.Z] - YYYY-MM-DD (versionCode = N)` section at the top of `CHANGELOG.md`.
4. Keep `README.md` version-agnostic (no hardcoded release numbers — badges link to `releases/latest`); update `README.md` only when adding or removing major user-facing capabilities.

## 2. Run Tests, Lint & Signed Release Build
Run from `/Users/belevd/Projects/AniStation`:
```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/Users/belevd/Library/Android/sdk
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:/opt/homebrew/bin:$PATH"
./gradlew testDebugUnitTest lintVitalRelease assembleRelease --no-daemon
```
*(If Gradle wrapper download is slow or offline, use the cached local Gradle 8.11.1 binary if present.)*

## 3. Export & Verify APK Artifact
```bash
rm -f AniStation-v*.apk
cp app/build/outputs/apk/release/app-release.apk "AniStation-v<VERSION>.apk"
/Users/belevd/Library/Android/sdk/build-tools/35.0.0/aapt2 dump badging "AniStation-v<VERSION>.apk" | head -n 3
/Users/belevd/Library/Android/sdk/build-tools/35.0.0/apksigner verify --print-certs "AniStation-v<VERSION>.apk" | head -n 2
```
Confirm:
- `package: name='com.anistation.tv' versionCode='<N>' versionName='<VERSION>'`
- `Signer #1 certificate DN: CN=AniStation TV, ...` (never Android Debug)
- Only one `AniStation-v<VERSION>.apk` exists in the repository root.

## 4. Commit, Merge, Tag & Push
```bash
git status -sb   # verify no .apk, keystore.properties, release-keystore.jks, or local.properties are staged
git add CHANGELOG.md app/build.gradle.kts app/src/
git commit -m "<type>(<scope>): <summary> (v<VERSION>)"
git checkout main
git merge --no-ff <branch> -m "Merge branch '<branch>' (v<VERSION>)"
git tag -a "v<VERSION>" -m "Release v<VERSION> (versionCode <N>): <short summary>"
git push origin main "v<VERSION>"
git branch -d <branch>
```
Pushing tag `v<VERSION>` automatically triggers `.github/workflows/release.yml`, which builds, signs with repository secrets, and publishes the APK asset to GitHub Releases for in-app OTA updates.
