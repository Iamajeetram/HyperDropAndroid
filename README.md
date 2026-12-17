# HyperDrop — Universal High-Speed Cross-Platform File Transfer (Android Project)

Complete native Android Studio project (Kotlin + Jetpack Compose + Ktor CIO) designed to work across **Android, Windows, macOS, and iOS** while fixing the speed and reliability bottlenecks of Quick Share and AirDrop.

## Key Features Implemented

1. **Universal Cross-Platform Support (Android ↔ Windows / macOS / iOS):**
   - **Zero-Install Web UI (`assets/web_ui/index.html`):** Embedded Ktor HTTP server lets any Windows, macOS, or iOS browser upload & download files at full Wi-Fi speed without installing an app.
   - **Auto-Discovery (`NsdDiscoveryManager`):** Advertises & discovers `_hyperdrop._tcp.` peers on local Wi-Fi.
   - **Offline Hotspot + Dual QR (`LocalHotspotManager` + `QrCodeGenerator`):** Works with zero router/internet — scan the Wi-Fi QR on iPhone/Mac/Windows/Android, then scan the Web QR.
2. **4x Parallel Chunked Transfers + Auto-Resume (`TurboTransferClient` + `TurboHttpServer`):**
   - Large files split into 4 MB chunks uploaded across 4 concurrent streams directly into `RandomAccessFile`.
   - Deterministic session IDs allow interrupted uploads to skip already-received chunks automatically.
   - Downloads support standard HTTP `Range` (206 Partial Content) for parallel/resumable downloads.
3. **Small-File Single-Stream Batching (`TarStreamBundler`):**
   - Automatically activates when sending 3+ small files (< 4 MB) to eliminate per-file handshake overhead.
4. **Zero-Loss Integrity & Diagnostics:**
   - Streaming **SHA-256 verification** and original `lastModified` timestamp preservation.
   - **NetworkDiagnosticsManager:** Detects active VPNs and 2.4 GHz Wi-Fi connections and alerts the user live.
   - **TransferForegroundService:** Holds `WIFI_MODE_FULL_LOW_LATENCY` and partial `WakeLock` so Android doesn't throttle background transfers.
   - **Android Share Sheet:** Supports `ACTION_SEND` and `ACTION_SEND_MULTIPLE` directly from Gallery or File Manager.

## How to Open & Build

1. Extract `HyperDrop_Android_Complete_Project.zip`.
2. Open the `HyperDropAndroid` folder in **Android Studio (Ladybug 2024.2+)** with JDK 17.
3. Let Gradle sync download Ktor, Compose, and ZXing dependencies.
4. Run on a physical Android device (Android 8.0 / API 26+).

## Open Wire Protocol (For Native Windows / macOS / iOS Clients)

- `GET /api/info` — Device metadata & 5 GHz capability
- `GET /api/files` — JSON list of shared files
- `GET /api/download/{fileId}` — Resumable `Range`-capable file download
- `GET /api/download-batch` — Continuous Tar-Stream batch download
- `POST /api/upload/init` — Start or resume chunked upload (`returns completedChunks[]`)
- `PUT /api/upload/{sessionId}/chunk/{chunkIndex}` — Parallel chunk upload
- `POST /api/upload/{sessionId}/complete` — Finalize, verify SHA-256, restore timestamp
- `POST /api/upload/batch` — Continuous Tar-Stream batch upload

## Build APK Automatically on GitHub Actions

1. Create a new GitHub repository and push the contents of `HyperDropAndroid/` to the `main` branch (make sure `.github/workflows/build-apk.yml` is at the repo root).
2. Open the **Actions** tab on GitHub — the **Build HyperDrop Android APK** workflow runs automatically (or click **Run workflow** manually).
3. Once green, download **`HyperDrop-Debug-APK`** from the **Artifacts** section and install it directly on your Android phone.
