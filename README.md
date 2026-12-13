# NEXUS VIDEO

Premium native Android video player built with Kotlin, XML layouts and AndroidX Media3 ExoPlayer.

## Project

- Application ID: `com.getmoddevicehelp.nexusvideo`
- Minimum Android version: Android 8.0 (API 26)
- UI: Native Android Views and XML (ViewBinding)
- Playback: Media3 ExoPlayer with HLS support
- Local library: permission-on-demand MediaStore video discovery, Android Photo Picker and Storage Access Framework folder selection
- Data: Room and Kotlin Coroutines
- Release optimization: R8 and resource shrinking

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

## Local video access

The app does not request media-library permission at launch. It requests video access only when the user opens the Local Videos tab. Users can alternatively choose individual videos with the Android Photo Picker or grant access to a folder through the Storage Access Framework.

## Verification status

Build and device compatibility must be confirmed from the current GitHub Actions run and real-device testing. APK size, playback compatibility, download recovery, and low-memory performance are not claimed as verified by this README.

## License

MIT. See [LICENSE](LICENSE).
