# Camera

Camera app for taking photos and recording videos using Android's camera API.

## Features

- Photo and video recording
- Front and back camera switch
- Tap-to-focus and flash toggle
- Zoom in and out
- Video quality up to 1080p

## Download

Grab the latest APK from the **[Releases](../../releases)** page of this repository,
or from the **[Demo Applications](https://sunflare94.pages.dev/apps)** page on SunFlare94.

- Package: `unknown`
- Platform: Android (min SDK 27)
- Price: **Free** — no ads, no accounts, no in-app purchases.

## Build

```powershell
.\gradlew.bat assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/`.

To sign it with your own keystore, add a `signingConfigs` block to
`app/build.gradle.kts` and set `signingConfig` inside `buildTypes.release`,
or sign the output manually with `apksigner`.

## Source

- Developer: **Mukul Pramanik (SunFlare94)**
- Website: [sunflare94.pages.dev](https://sunflare94.pages.dev)
