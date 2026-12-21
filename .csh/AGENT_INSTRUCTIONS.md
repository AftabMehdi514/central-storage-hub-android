# ShipDeck Cloud Build — Coding Agent Instructions

This repository is managed by **ShipDeck** and linked to GitHub Actions Cloud Build.

## Repository & Release Target
- **App Name:** Central Storage Hub (Android)
- **App ID:** `central-storage-hub-android`
- **Platform:** `android` (`apk`) · **Stack:** `auto`
- **GitHub Repo:** https://github.com/AftabMehdi514/central-storage-hub-android
- **Branch:** `main`
- **Visibility:** `public`
- **Current Version:** `2.3.0`

## How Releases Are Triggered Automatically
1. Make your code changes in this folder.
2. Bump `version` in `.csh/cloud_app.json` (and `versionName`/`versionCode` in `app/build.gradle.kts` for Android, or `version` in `src-tauri/tauri.conf.json` for Tauri).
3. Commit and push to `origin main`.
4. **Automatic Cloud Build:** Pushing to `main` automatically runs `.github/workflows/csh-cloud-build.yml` on GitHub's cloud runner, compiles the release binary, and publishes it to Google Drive `.CentralAppStore/catalog.json`.
5. Every connected Windows PC and Android device running ShipDeck will automatically show the **Update** button.

## Important Safety Checks
- Before pushing a new build, check if `.csh/BINARY_OVERRIDE_NOTICE.md` exists. If it does, a manual binary (`.exe`/`.apk`) was uploaded directly to the Store outside Git — confirm with the user before overwriting it with a repo build.
- Never commit secrets, `.jks` keystores, or `local.properties`.
