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
1. Sync refs first (`git fetch origin --tags`) and inspect `git log --all --oneline -n 10` plus `git tag --sort=-v:refname | head -n 5` so `versionCode` and `versionName` are strictly higher than the latest `origin/main` release (parallel chats may have shipped a newer version).
2. Ensure work is on a clean feature/fix branch cut from `main`.
3. In `app/build.gradle.kts`, increment `versionCode` by `+1` above the latest `main` and bump `versionName` (`MAJOR.MINOR.PATCH`).
4. Add a `## [X.Y.Z] - YYYY-MM-DD (versionCode = N)` section at the top of `CHANGELOG.md`.
5. Keep `README.md` version-agnostic (no hardcoded release numbers — badges link to `releases/latest`); update `README.md` only when adding or removing major user-facing capabilities.

## 2. Run Tests, Lint & Signed Release Build
> [!IMPORTANT]
> **Worktree signing pitfall:** gitignored signing files (`release-keystore.jks`, `keystore.properties`, `local.properties`) live only in the primary checkout `/Users/belevd/Projects/AniStation`, not in git worktrees. Running `assembleRelease` inside a worktree silently falls back to the debug key.
> Either build from `/Users/belevd/Projects/AniStation` after merging `--no-ff`, **or** (for pre-merge verification builds inside a worktree) export `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` from `/Users/belevd/Projects/AniStation/keystore.properties` without copying secret files into the worktree.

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
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
rm -f AniStation-v*.apk
cp app/build/outputs/apk/release/app-release.apk "AniStation-v<VERSION>.apk"
/Users/belevd/Library/Android/sdk/build-tools/35.0.0/aapt2 dump badging "AniStation-v<VERSION>.apk" | head -n 3
/Users/belevd/Library/Android/sdk/build-tools/35.0.0/apksigner verify --print-certs "AniStation-v<VERSION>.apk" | head -n 2
```
Confirm:
- `package: name='com.anistation.tv' versionCode='<N>' versionName='<VERSION>'`
- `Signer #1 certificate DN: CN=AniStation TV, ...` (never Android Debug)
- Only one `AniStation-v<VERSION>.apk` exists in the repository root.

## 4. Commit, Merge, Tag, Push & Cleanup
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
When releasing from a git worktree (after `git push origin main "v<VERSION>"` succeeds):
```bash
# Run from /Users/belevd/Projects/AniStation after confirming `git status -s` in the worktree is clean.
# Note: removing the current chat's CWD worktree disables further shell commands in that chat — do this last.
git -C /Users/belevd/Projects/AniStation worktree remove <worktree-path>
git -C /Users/belevd/Projects/AniStation worktree prune
git -C /Users/belevd/Projects/AniStation branch -d <branch>
```
## 5. Verify GitHub Release (OTA) & Close Issues
The user updates the TV directly via GitHub Releases OTA. After pushing tag `v<VERSION>`, wait for the `Release APK` workflow to finish and confirm the asset is published before reporting complete:
```bash
RUN_ID="$(gh run list --workflow 'Release APK' --limit 1 --json databaseId --jq '.[0].databaseId')"
gh run watch "$RUN_ID" --exit-status
gh release view "v<VERSION>" --json tagName,url,assets
```
Then close resolved GitHub issues referencing the release tag and merge commit (`gh issue close <N> --comment "..."`), and perform worktree cleanup as the final shell action.
