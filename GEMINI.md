---
description: AniStation TV build, versioning, and verification rules
---

# AniStation TV — Project Rules

## Versioning & APK Delivery
- Before every new APK build after changes, increment `versionCode` (+1) and `versionName` (e.g., `1.0.1` -> `1.0.2`) in `app/build.gradle.kts`.
- Export the signed release APK to project root as `AniStation-v<versionName>.apk` and remove outdated `AniStation-v*.apk` files from the project root.
- Verify `versionCode` and `versionName` with `aapt2 dump badging AniStation-v<versionName>.apk` and confirm unit tests (`testDebugUnitTest`) pass before finishing.

## Local Build Environment (macOS)
- `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`
- `ANDROID_HOME=/Users/belevd/Library/Android/sdk`
- `aapt2`: `/Users/belevd/Library/Android/sdk/build-tools/35.0.0/aapt2`
- `adb`: `/Users/belevd/Library/Android/sdk/platform-tools/adb`
