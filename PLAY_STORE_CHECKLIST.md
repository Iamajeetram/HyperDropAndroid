# Google Play Store Publishing Checklist — HyperDrop (Xtreme AG Apps)

Developed by **Xtreme AG Apps** | Support Email: `ajeetram3@gmail.com`

## 1. Mandatory URLs to Host (Ready-Made Files Included)
Upload the two HTML files inside `play_store_legal/` to GitHub Pages, Firebase Hosting, or your website, and paste their public HTTPS URLs in **Google Play Console → App content**:
- **Privacy Policy URL:** `play_store_legal/privacy_policy.html`
- **Terms & Conditions URL (optional in console, linked in-app):** `play_store_legal/terms_and_conditions.html`
- **Developer Contact Email:** `ajeetram3@gmail.com`

## 2. Google Play Data Safety Form Answers
- **Does your app collect or share any of the required user data types?** → **No** (HyperDrop transfers files 100% locally over LAN/Hotspot with zero cloud backend).
- **Is all of the user data collected by your app encrypted in transit?** → N/A (no data collected).

## 3. Foreground Service Declaration (`FOREGROUND_SERVICE_DATA_SYNC`)
In **Play Console → App content → Foreground service permissions**, select **Data sync** and provide this justification:
> *"HyperDrop transfers large user-initiated files (multi-gigabyte videos and photo batches) directly over local Wi-Fi/Hotspot. A foreground service with ongoing progress notification prevents Android Doze from killing active peer-to-peer transfers when the user switches apps or turns off the screen."*

## 4. Permissions Declaration
- `NEARBY_WIFI_DEVICES` includes `android:usesPermissionFlags="neverForLocation"` (so Play Store knows it is NOT used for location tracking).
- `ACCESS_FINE_LOCATION` is strictly capped at `android:maxSdkVersion="32"` (Android 12 and below only, where Android OS requires it for `LocalOnlyHotspot`).
- First-launch **Prominent Disclosure Dialog** is built into `MainScreen.kt` before runtime permissions are requested.

## 5. Build Signed Release Bundle (.aab)
1. In Android Studio: **Build → Generate Signed App Bundle / APK → Android App Bundle (.aab)**.
2. Create or select your **Xtreme AG Apps** upload keystore (keep keystore & passwords backed up safely).
3. Verify `applicationId` in `app/build.gradle.kts` (`com.xtremeagapps.hyperdrop` — already configured for Xtreme AG Apps).
4. Target SDK is already set to **API 35 (Android 15)** as required by Google Play.
