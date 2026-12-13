# Privacy Policy — NEXUS VIDEO

**Effective Date:** November 29, 2026  
**Application:** NEXUS VIDEO (v1.0.0)  
**Lead Developer:** Md Jubair  
**Organization:** GETMODDEVICE  
**Support Contact:** getmoddeviceofficial@gmail.com  

---

## 1. Zero Data Collection
NEXUS VIDEO operates strictly as a client-side media playback engine. The application does not collect, harvest, transmit, sell, or share personal information, device identifiers, viewing history, crash telemetry, or behavioral analytics with GETMODDEVICE or any external party.

## 2. 100% On-Device Local Storage
All user-created records remain exclusively inside the application's private sandbox on your device:
- **Local Database (Room SQLite):** Stream playback history, custom folders, sub-folders, and saved HTTPS stream links are stored locally in `nexus_video.db`.
- **Offline Media Cache (Media3):** Downloaded MP4 and HLS (`.m3u8`) streams are cached inside app-private internal storage via AndroidX Media3 `DownloadManager`.
- **Device Media Access:** The app does not request media-library permission at launch. It requests Android video-library access only when the user opens the Local Videos tab for MediaStore discovery. Users may instead select individual videos with the zero-permission Android Photo Picker (`PickVisualMedia`) or grant access to a chosen folder through the Storage Access Framework (`OpenDocumentTree`).
- **Backup Disabled:** `android:allowBackup="false"` is enforced in the manifest so private playback history and links are not uploaded automatically to cloud backup providers.

## 3. Strict HTTPS-Only Network Security
NEXUS VIDEO enforces strict transport encryption via `network_security_config.xml` (`cleartextTrafficPermitted="false"`) and manifest hardening (`android:usesCleartextTraffic="false"`). Network stream URLs are validated to require `https://` before initiating playback or offline caching.

## 4. Zero Third-Party Ads or Trackers
The application contains zero advertising SDKs, zero third-party tracking libraries, zero social login SDKs, and zero remote telemetry beacons.

## 5. Data Deletion & User Control
You retain complete control over your local records at all times. Individual history items, saved links, and cached offline downloads can be deleted directly inside the application, or all stored data can be removed permanently by clearing application storage in Android System Settings or uninstalling NEXUS VIDEO.

## 6. Contact
For security disclosures, licensing inquiries, or support regarding this policy, contact:

- **Email:** getmoddeviceofficial@gmail.com  
- **Organization:** GETMODDEVICE  

© 2026 GETMODDEVICE. All rights reserved.
