# VidForge for Android

A light, fast, fully offline video converter and editor for Android. It compresses, converts, trims, crops, resizes, rotates, changes speed, extracts audio and makes GIFs, all on your phone using its hardware video encoder.

| Home | Editor · Trim | Editor · Crop | Export options | Done |
|---|---|---|---|---|
| ![](docs/screenshots/1_home_dark.png) | ![](docs/screenshots/3_editor_trim.png) | ![](docs/screenshots/4_editor_crop.png) | ![](docs/screenshots/6_export_sheet.png) | ![](docs/screenshots/8_done.png) |

| Batch compress | Batch results |
|---|---|
| ![](docs/screenshots/10_batch.png) | ![](docs/screenshots/12_batch_done.png) |

Light theme follows the system setting: [home](docs/screenshots/2_home_light.png) · [rotate](docs/screenshots/5_editor_rotate.png) · [exporting](docs/screenshots/7_exporting.png) · [empty batch](docs/screenshots/11_batch_empty.png)

## Install

1. Copy `release/VidForge-1.0.3.apk` to your phone (USB, cable, Nearby Share, etc.).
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
- **Batch compress**: add many videos at once (from Files, the gallery, or **Share → VidForge** with several selected), pick one set of settings, and compress them one after another in the background. The list shows each file's estimated size, output name and folder, plus the total saving. A summary at the end lists every file with its saving, and any file that failed (with the reason) stays in the list so you can retry it.
- **Background export**: a notification shows progress with a Cancel button, so you can switch apps.
- **Recent exports** on the home screen, with play, share and delete.
- Open videos from other apps via **Share → VidForge** or **Open with**.

### Where files are saved

Choose under **Save to** in the export sheet or batch screen (the choice is remembered):

- **Original folder** (default): the output goes next to the source file, keeping its name. For example, `DCIM/Camera/VID_1.mp4` becomes `DCIM/Camera/VID_1 (1).mp4`.
- **VidForge folder**: `Movies/VidForge`, `Music/VidForge` or `Pictures/VidForge`.
- **Choose a folder…**: any folder you pick with the system folder picker, including SD cards.

Nothing is ever overwritten. When a name is taken (by the original, an existing file, or another file in the same batch), the output is numbered `name (1).mp4`, `name (2).mp4` and so on. The originals are never changed.

Saving next to the original works for files opened with **Select video** on the home screen or **Add from Files** in a batch, which use the Files picker. **Pick from gallery** is also offered, but Android's gallery picker doesn't reveal which folder a video is in, so those files go to the VidForge folder, and the app says so. Android also limits which file types each top-level folder accepts: videos go in DCIM, Movies or Pictures; audio in Music, Recordings, Podcasts and similar; and anything in Download. When the original folder doesn't accept the output (for example, an M4A extracted from `DCIM/Camera`), it goes to the VidForge folder with a note.

## Privacy

- **No internet permission.** The app cannot reach the network at all; the permission is stripped from the manifest at build time.
- **No storage permission.** You choose each file with the system picker, and the app only sees those files. A chosen save folder is accessed only through the permission you grant in the folder picker.
- **No backups.** `allowBackup="false"` and backup or device-transfer rules exclude everything.
- No analytics, ads, accounts or tracking. The only permissions are the foreground service (for background export), the wake lock (so the phone doesn't sleep mid-export) and, on Android 13+, notifications (asked once at the first export so the progress and Cancel notification can show; exports work without it).
- **Crash reports stay on the phone.** If the app ever closes unexpectedly, the details are saved in its private storage and shown on the next launch with a **Copy details** button, so you can choose to send them. Nothing is uploaded.

## Build from source

You need JDK 17+ and the Android SDK (platform 36).

```bash
cd android-app
echo "sdk.dir=/path/to/Android/sdk" > local.properties
./gradlew :core:test              # unit tests: size planner, crop math, GIF encoder, output naming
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
- Batch files are compressed one at a time, which keeps memory use low on any phone. On Android 15 and newer, the system limits background media processing to 6 hours a day. A very long batch stops cleanly at that limit, and the files not yet done stay in the list.
- Export speed and the codecs offered depend on your phone's hardware encoders.
- The bundled release APK is signed with a debug key, which is fine for sideloading. Sign with your own key before publishing it to a store.
