# NEXUS VIDEO

A lightweight native Android video player and direct-link downloader built with Kotlin, XML layouts, AndroidX Media3 ExoPlayer, and Media3 DownloadService.

## Product scope

NEXUS VIDEO is an API-free client application. It does not require provider API keys, resolver subscriptions, cloud conversion, or a custom backend.

- **Local playback:** Play videos selected with Android Photo Picker, discovered through MediaStore, or opened from a user-selected folder.
- **Direct-link playback:** Play supported direct HTTPS media URLs, including MP4 and HLS M3U8 streams.
- **Downloads:** Queue supported direct MP4 and HLS downloads with background progress, pause/resume, retry, and offline playback.
- **Library:** Keep recent playback history, saved direct links, and local folder organization on-device.
- **Player controls:** Seek, playback speed, loop, fit/fill/zoom, brightness and volume gestures, and playback lock.

## Important link limitation

The app plays or downloads supported direct media URLs that the server makes available to the device. TeraBox (including common mirrors), Flezen, and Diskwala share/media hosts are explicitly excluded and are not sent to the generic page extractor. No dedicated resolver, provider API, or third-party resolver service is included for these providers. Other share-page URLs are not guaranteed to be media URLs. Links requiring a provider app, login, DRM license, CAPTCHA, or a protected session may not play or download. NEXUS VIDEO does not bypass those controls.

## Technical stack

- Application ID: `com.getmoddevicehelp.nexusvideo`
- Minimum Android version: Android 8.0 (API 26)
- UI: Native Android Views and XML (ViewBinding); no Compose or Flutter
- Playback: Media3 ExoPlayer with HLS support
- Downloads: Media3 DownloadService and DownloadManager
- Local data: Room and Kotlin Coroutines
- Release optimization: R8, resource shrinking, and ARM ABI filters

## Build

Use the Gradle wrapper from the repository root:

```bash
./gradlew assembleDebug
./gradlew test
./gradlew assembleRelease
```

The GitHub Actions workflow `.github/workflows/build_apk.yml` builds the release APK on pushes to `main` and manual dispatch.

## Signing

Configure the repository Actions secrets `KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` with the same persistent upload keystore to produce consistently signed update builds. If those secrets are not configured, CI creates a temporary signing key; that APK is not suitable for updating an installation signed with a different key.

## Privacy

Playback history, saved links, folders, and download metadata are stored locally. Network access is used only to contact direct HTTPS media URLs selected by the user. The app does not need a resolver API key or provider account credentials.

## Verification status

Build success does not prove that every third-party URL is playable. Verify playback and download behavior with real, authorized direct MP4 and HLS test URLs on a physical device. APK size, download recovery, and low-memory performance must be checked from the current build and device tests.

## License

MIT. See [LICENSE](LICENSE).
