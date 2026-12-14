# Bubble Blaster: Dragon Pop — Build & Publish

- Play Console app ID: `com.bubbleblaster.dragonadventure` (must never change)
- Current version: versionCode 2 / versionName 1.1 — increase versionCode by 1 for every new upload

## Build the .aab
Android Studio → Build → Generate Signed App Bundle or APK → Android App Bundle →
choose your existing upload key (alias `upload`) → release → Create.
Output: app/release/app-release.aab

Always use the SAME upload key. Never commit .jks or .keystore files (they are in .gitignore).

## Debug runs
Android Studio needs `debug.keystore` in the project root (alias androiddebugkey, password android).
