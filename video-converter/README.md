# VidForge — Video Converter & Compressor

A good-looking, easy-to-use video converter that runs **entirely on your own computer**.
It converts any format to any format, compresses videos to save space, and lets you
**trim, crop, resize, rotate, flip, speed up or slow down** clips before converting.

![VidForge screenshot](screenshot.png)

![formats](https://img.shields.io/badge/formats-20%2B-7c5cff) ![codecs](https://img.shields.io/badge/H.265%20%7C%20AV1%20%7C%20VP9%20%7C%20H.264-22d3ee)

## Features

| | |
|---|---|
| **Any input** | Anything FFmpeg can read: MP4, MKV, MOV, AVI, WMV, FLV, WebM, M4V, 3GP, TS/MTS/M2TS, MPEG, VOB, OGV, GIF, audio files… |
| **Any output** | Video: MP4, MKV, WebM, MOV, M4V, AVI, TS, FLV, 3GP, WMV, MPEG, OGV · Animated: GIF · Audio: MP3, M4A, AAC, OPUS, OGG, FLAC, WAV |
| **High compression** | H.265/HEVC (default), AV1, VP9, H.264 with tuned quality presets, from *Visually lossless* to *Tiny*. Often 70–90 % smaller with no visible loss. |
| **Target file size** | Type e.g. "25 MB" and VidForge uses 2-pass encoding to land on that size. |
| **Size estimate** | Test-encodes 3 short samples to predict the final size *before* you convert. |
| **Trim** | Drag the yellow handles on the thumbnail timeline, or press **I** / **O** at the playhead. |
| **Crop** | Drag a crop box on the video, with presets for 16:9, 9:16 (Reels/TikTok), 1:1, 4:3, 4:5 and 21:9, or type exact pixels. |
| **Resize** | 4K, 1440p, 1080p, 720p, 480p, 360p or a custom size. Works for portrait video too, and never upscales unless you allow it. |
| **Rotate / flip / speed** | 90° steps, horizontal/vertical flip, 0.25×–4× speed (audio pitch stays natural). |
| **Audio** | Pick codec and bitrate, change volume (0–300 %) or remove the audio track. |
| **Fast copy** | Change the container instantly with no quality loss (no re-encode). |
| **Batch** | Add many files and convert them all. Each file keeps its own trim/crop. |
| **Extras** | 10-bit encoding, metadata stripping (GPS etc.), frame-rate change, live progress with ETA, *Show FFmpeg command*. |

Privacy: the server listens on `127.0.0.1` only and refuses requests from other websites.
Your videos never leave your machine.

## Install (one time)

1. **Python 3.8+** — https://www.python.org/downloads/ (on Windows, tick *"Add Python to PATH"*).
2. **FFmpeg**
   - Windows: `winget install Gyan.FFmpeg`, or download it from https://www.gyan.dev/ffmpeg/builds/ and put `ffmpeg.exe` and `ffprobe.exe` next to `app.py`.
   - macOS: `brew install ffmpeg`
   - Linux: `sudo apt install ffmpeg` (or your distro's equivalent)

No other packages are needed.

## Run

- **Windows:** double-click `run.bat`
- **macOS:** double-click `run.command`
- **Linux / terminal:** `./run.sh` or `python3 app.py`

Your browser opens the app. Converted files are saved to `Videos/VidForge` (change the
folder with the button at the top right), and each one can also be downloaded from the
*Conversions* list.

```
python app.py --out "D:\My Videos"   # custom output folder
python app.py --port 9000            # custom port
python app.py --no-browser           # don't auto-open the browser
```

## Tips for the best compression

- **H.265 + Balanced** is the sweet spot: it plays on nearly every modern phone, TV and computer.
- **AV1** gives the smallest files (about 20–30 % smaller than H.265) but encodes more slowly.
- Under *Advanced*, set **Encoding speed → Smallest** for an extra 5–10 % saving if you can wait.
- Lowering the resolution (for example 4K → 1080p) saves the most space for phone or laptop viewing.
- Use **H.264** only if the video must play on very old devices.

## Files

```
app.py            Python server (stdlib only), FFmpeg command builder, job queue
static/index.html The whole UI (HTML/CSS/JS, no internet/CDN needed)
run.bat / run.command / run.sh   launchers
```
