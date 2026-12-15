# Central Storage Hub — Android (Native Kotlin + Jetpack Compose)

Mobile companion to **Central Storage Hub Desktop**, sharing the exact same Google Drive `Central Hub` folder, hidden `.CentralAppStore/catalog.json`, real PNG app icons, and Desktop OAuth JSON.

## Build Signed Release APK on Windows

Run `build_apk.bat` inside this project folder:

```bat
build_apk.bat
```

What `build_apk.bat` does automatically:
1. Creates a persistent release signing keystore once at `%USERPROFILE%\.central-storage-hub\android-release.jks` so every future APK update installs **in-place** without uninstalling.
2. Runs `gradle assembleRelease --no-daemon`.
3. Copies the signed APK to `dist\CentralStorageHub-Android.apk` so Windows Central Storage Hub's **Dev Patch & Build** pipeline auto-detects and publishes it in 1 click.

## Android Production Features Covered
- **Consistent Release Signing**: Persistent keystore outside the repo for seamless in-place updates & self-updates.
- **Vivo V2331 / OEM-Safe Installer**: Custom `ApkContentProvider` (`content://com.centralstoragehub.android.apkprovider/apks/...`) avoids Vivo's `PackageInstaller.Session` blocks.
- **Zero Extra OAuth Setup**: Chrome Custom Tabs + PKCE S256 loopback (`127.0.0.1`) reuses the exact OAuth JSON exported from Windows Desktop (`Settings -> Copy JSON`).
- **Scoped Storage (Zero Storage Permissions)**: Uploads via `OpenMultipleDocuments` (2 MiB chunked resumable) and downloads via `MediaStore.Downloads` into `Downloads/CentralHub/`.
- **Live PackageManager Sync & SHA-256 Verification**: Detects installed APK versions live on-device and verifies SHA-256 before launching the Android installer.
