# VidForge for Android

A light, fast, fully offline video converter and editor for Android. It compresses, converts, trims, crops, resizes, rotates, changes speed, extracts audio and makes GIFs, all on your phone using its hardware video encoder.

| Home | Editor · Trim | Editor · Crop | Export options | Done |
|---|---|---|---|---|
| ![](docs/screenshots/1_home_dark.png) | ![](docs/screenshots/3_editor_trim.png) | ![](docs/screenshots/4_editor_crop.png) | ![](docs/screenshots/6_export_sheet.png) | ![](docs/screenshots/8_done.png) |

Light theme follows the system setting: [home](docs/screenshots/2_home_light.png) · [rotate](docs/screenshots/5_editor_rotate.png) · [exporting](docs/screenshots/7_exporting.png)

## Install

1. Copy `release/VidForge-1.0.2.apk` to your phone (USB, cable, Nearby Share, etc.).
2. Tap it and allow **Install unknown apps** for your file manager when Android asks.
3. Open **VidForge**. It needs Android 10 or newer.

The APK is 3.6 MB.

## Features

- **Compress**: pick by quality (5 levels, Lossless → Tiny) or a **target file size** in MB. A live estimate shows the expected size and saving before you export.
- **Codecs**: H.265/HEVC (default, about 40% smaller than H.264 at the same quality), H.264 for maximum compatibility, and AV1 on phones that have an AV1 encoder. Codecs your phone can't encode are hidden automatically.
- **Convert**: reads anything your phone can decode (MP4, MOV, MKV, WebM, 3GP, TS and more). Writes **MP4** video, **M4A** audio or **GIF** animation.
- **Trim**: a thumbnail timeline with draggable handles, ±0.1 s nudge buttons and "set to playhead". **Keep original quality** trims without re-encoding (fast, lossless).
- **Crop**: drag or resize the crop box, with presets for Free, Original, 16:9, 9:16, 1:1, 4:3, 4:5 and 21:9. Shows the output pixel size live.
- **Resize**: Original, 4K, 1440p, 1080p, 720p, 480p, 360p (never upscales). Frame rate: Original, 60, 30 or 24 (only rates below the source are offered).
- **Rotate and flip**: 90° steps, mirror and vertical flip, previewed live.
- **Speed**: 0.25× to 4×.
- **Audio**: volume 0–200%, mute, or audio bitrate 64–256 kbps. **Extract audio** saves an M4A.
- **Make GIF**: width and fps controls, with a palette tuned for each frame.
- **Snapshot**: saves the current frame as a JPG.
- **Background export**: a notification shows progress with a Cancel button, so you can switch apps.
- **Recent exports** on the home screen, with play, share and delete.
- Open videos from other apps via **Share → VidForge** or **Open with**.

Output is saved to `Movies/VidForge`, `Music/VidForge` or `Pictures/VidForge`, where your gallery and file manager can see it.

## Privacy

- **No internet permission.** The app cannot reach the network at all; the permission is stripped from the manifest at build time.
- **No storage permission.** You choose each file with the system picker, and the app only sees that file.
- **No backups.** `allowBackup="false"` and backup or device-transfer rules exclude everything.
- No analytics, ads, accounts or tracking. The only permissions are the foreground service (for background export) and the wake lock (so the phone doesn't sleep mid-export).
- **Crash reports stay on the phone.** If the app ever closes unexpectedly, the details are saved in its private storage and shown on the next launch with a **Copy details** button, so you can choose to send them. Nothing is uploaded.

## Build from source

You need JDK 17+ and the Android SDK (platform 36).

```bash
cd android-app
echo "sdk.dir=/path/to/Android/sdk" > local.properties
./gradlew :core:test              # unit tests: size planner, crop math, GIF encoder
./gradlew :app:assembleRelease    # → app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest  # renders the screenshots above into app/build/screenshots
```

### Project layout

```
core/   Pure-Kotlin logic with JVM unit tests: models, bitrate/size planner, crop math, GIF encoder
app/    Android app: Jetpack Compose UI, Media3 Transformer export, MediaStore saving, foreground service
```

The stack is Kotlin, Jetpack Compose (Material 3) and AndroidX Media3 Transformer (hardware MediaCodec encoding). R8 shrinks the release build.

## Notes and limitations

- Video output is MP4 only (Media3 muxes MP4). MKV, WebM, AVI and others are accepted as input but not written as output.
- Export speed and the codecs offered depend on your phone's hardware encoders.
- The bundled release APK is signed with a debug key, which is fine for sideloading. Sign with your own key before publishing it to a store.
