#!/usr/bin/env python3
"""
VidForge - a local video converter / compressor with trim, crop and resize.

Runs a small web server on 127.0.0.1 and opens the UI in your browser.
All processing happens on your own machine with FFmpeg - nothing is uploaded
to the internet.

Requirements: Python 3.8+ and FFmpeg (ffmpeg + ffprobe) on your PATH.
No third-party Python packages are needed.

Usage:
    python app.py                 # start and open the browser
    python app.py --port 9000     # choose a port
    python app.py --out D:/Videos # choose the output folder
    python app.py --no-browser    # don't open the browser automatically
"""

import argparse
import json
import mimetypes
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time
import uuid
import webbrowser
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, quote, unquote, urlparse

APP_NAME = "VidForge"
APP_DIR = Path(__file__).resolve().parent
STATIC_DIR = APP_DIR / "static"
IS_WINDOWS = os.name == "nt"
NO_WINDOW = 0x08000000 if IS_WINDOWS else 0  # CREATE_NO_WINDOW

# --------------------------------------------------------------------------
# FFmpeg discovery
# --------------------------------------------------------------------------


def find_tool(name):
    """Find ffmpeg/ffprobe on PATH, next to this script, or in common places."""
    exe = name + (".exe" if IS_WINDOWS else "")
    local = [APP_DIR / exe, APP_DIR / "ffmpeg" / exe, APP_DIR / "ffmpeg" / "bin" / exe]
    for p in local:
        if p.is_file():
            return str(p)
    found = shutil.which(name)
    if found:
        return found
    extra = ["/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "C:/ffmpeg/bin"]
    for d in extra:
        p = Path(d) / exe
        if p.is_file():
            return str(p)
    return None


FFMPEG = find_tool("ffmpeg")
FFPROBE = find_tool("ffprobe")


def run_quiet(cmd, timeout=30):
    return subprocess.run(
        cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        timeout=timeout, creationflags=NO_WINDOW,
    )


def list_encoders():
    if not FFMPEG:
        return set()
    try:
        out = run_quiet([FFMPEG, "-hide_banner", "-encoders"]).stdout.decode("utf-8", "replace")
    except Exception:
        return set()
    names = set()
    for line in out.splitlines():
        m = re.match(r"^\s*[VAS][\.FSXBD]{5}\s+(\S+)", line)
        if m:
            names.add(m.group(1))
    return names


def ffmpeg_version():
    if not FFMPEG:
        return None
    try:
        first = run_quiet([FFMPEG, "-version"]).stdout.decode("utf-8", "replace").splitlines()[0]
        m = re.search(r"version\s+(\S+)", first)
        return m.group(1) if m else first
    except Exception:
        return None


ENCODERS = list_encoders()

# --------------------------------------------------------------------------
# Codec / format catalogue
# --------------------------------------------------------------------------

# Video codecs: label, ffmpeg encoder candidates (first available wins)
VCODECS = {
    "h265": {"label": "H.265 / HEVC", "enc": ["libx265"], "note": "Best size/quality, very compatible"},
    "h264": {"label": "H.264 / AVC", "enc": ["libx264"], "note": "Plays everywhere"},
    "av1": {"label": "AV1", "enc": ["libsvtav1", "libaom-av1"], "note": "Smallest files, slower"},
    "vp9": {"label": "VP9", "enc": ["libvpx-vp9"], "note": "Web friendly"},
    "mpeg4": {"label": "MPEG-4 Part 2", "enc": ["mpeg4"], "note": "Legacy players"},
    "mpeg2": {"label": "MPEG-2", "enc": ["mpeg2video"], "note": "DVD style"},
    "wmv2": {"label": "WMV 8", "enc": ["wmv2"], "note": "Windows Media"},
    "theora": {"label": "Theora", "enc": ["libtheora"], "note": "Ogg video"},
    "prores": {"label": "ProRes 422", "enc": ["prores_ks"], "note": "Editing (large files)"},
    "gif": {"label": "GIF", "enc": ["gif"], "note": "Animated image"},
}

ACODECS = {
    "aac": {"label": "AAC", "enc": ["aac"]},
    "opus": {"label": "Opus", "enc": ["libopus"]},
    "mp3": {"label": "MP3", "enc": ["libmp3lame"]},
    "vorbis": {"label": "Vorbis", "enc": ["libvorbis"]},
    "flac": {"label": "FLAC (lossless)", "enc": ["flac"]},
    "pcm": {"label": "PCM (WAV)", "enc": ["pcm_s16le"]},
    "mp2": {"label": "MP2", "enc": ["mp2"]},
    "wmav2": {"label": "WMA", "enc": ["wmav2"]},
    "alac": {"label": "ALAC (lossless)", "enc": ["alac"]},
}

# Output formats. kind: video | audio | image
FORMATS = {
    "mp4": {"label": "MP4", "kind": "video", "v": ["h265", "h264", "av1"], "a": ["aac", "mp3", "opus"], "mux": "mp4"},
    "mkv": {"label": "MKV", "kind": "video", "v": ["h265", "h264", "av1", "vp9"], "a": ["opus", "aac", "mp3", "flac", "vorbis"], "mux": "matroska"},
    "webm": {"label": "WebM", "kind": "video", "v": ["vp9", "av1"], "a": ["opus", "vorbis"], "mux": "webm"},
    "mov": {"label": "MOV", "kind": "video", "v": ["h265", "h264", "prores"], "a": ["aac", "pcm", "alac"], "mux": "mov"},
    "m4v": {"label": "M4V", "kind": "video", "v": ["h264", "h265"], "a": ["aac"], "mux": "mp4"},
    "avi": {"label": "AVI", "kind": "video", "v": ["h264", "mpeg4"], "a": ["mp3", "pcm"], "mux": "avi"},
    "ts": {"label": "TS", "kind": "video", "v": ["h264", "h265", "mpeg2"], "a": ["aac", "mp3", "mp2"], "mux": "mpegts"},
    "flv": {"label": "FLV", "kind": "video", "v": ["h264"], "a": ["aac", "mp3"], "mux": "flv"},
    "3gp": {"label": "3GP", "kind": "video", "v": ["h264"], "a": ["aac"], "mux": "3gp"},
    "wmv": {"label": "WMV", "kind": "video", "v": ["wmv2"], "a": ["wmav2"], "mux": "asf"},
    "mpg": {"label": "MPEG", "kind": "video", "v": ["mpeg2"], "a": ["mp2"], "mux": "mpeg"},
    "ogv": {"label": "OGV", "kind": "video", "v": ["theora"], "a": ["vorbis"], "mux": "ogg"},
    "gif": {"label": "GIF", "kind": "image", "v": ["gif"], "a": [], "mux": "gif"},
    "mp3": {"label": "MP3", "kind": "audio", "v": [], "a": ["mp3"], "mux": "mp3"},
    "m4a": {"label": "M4A", "kind": "audio", "v": [], "a": ["aac", "alac"], "mux": "ipod"},
    "aac": {"label": "AAC", "kind": "audio", "v": [], "a": ["aac"], "mux": "adts"},
    "opus": {"label": "OPUS", "kind": "audio", "v": [], "a": ["opus"], "mux": "opus"},
    "ogg": {"label": "OGG", "kind": "audio", "v": [], "a": ["vorbis", "opus"], "mux": "ogg"},
    "flac": {"label": "FLAC", "kind": "audio", "v": [], "a": ["flac"], "mux": "flac"},
    "wav": {"label": "WAV", "kind": "audio", "v": [], "a": ["pcm"], "mux": "wav"},
}

# Quality levels 1 (best) .. 5 (smallest).  CRF-like values per codec.
CRF = {
    "h264": [18, 21, 23, 26, 30],
    "h265": [20, 23, 26, 29, 33],
    "av1": [24, 30, 35, 41, 48],
    "vp9": [24, 30, 34, 39, 45],
}
QSCALE = {  # lower = better
    "mpeg4": [2, 4, 6, 9, 13],
    "mpeg2": [2, 4, 6, 9, 13],
    "wmv2": [2, 4, 6, 9, 13],
}
THEORA_Q = [9, 8, 6, 5, 3]  # higher = better
PRORES_PROFILE = [3, 2, 2, 1, 0]  # HQ, standard, standard, LT, proxy
AUDIO_KBPS = {"aac": 128, "opus": 96, "mp3": 160, "vorbis": 128, "mp2": 192, "wmav2": 128}
LOSSLESS_AUDIO = {"flac", "pcm", "alac"}

SPEED = {
    "x26x": {"fast": "faster", "balanced": "medium", "slow": "slow"},
    "svtav1": {"fast": "10", "balanced": "7", "slow": "5"},
    "aom": {"fast": "7", "balanced": "5", "slow": "4"},
    "vp9": {"fast": "4", "balanced": "2", "slow": "1"},
}


def pick_encoder(table, key):
    for enc in table[key]["enc"]:
        if enc in ENCODERS:
            return enc
    return None


def catalogue():
    """Formats/codecs filtered to what this FFmpeg build can actually encode."""
    vc = {k: dict(label=v["label"], note=v["note"], enc=pick_encoder(VCODECS, k))
          for k, v in VCODECS.items() if pick_encoder(VCODECS, k)}
    ac = {k: dict(label=v["label"], enc=pick_encoder(ACODECS, k))
          for k, v in ACODECS.items() if pick_encoder(ACODECS, k)}
    fm = {}
    for k, f in FORMATS.items():
        v = [c for c in f["v"] if c in vc]
        a = [c for c in f["a"] if c in ac]
        if f["kind"] in ("video", "image") and not v:
            continue
        if f["kind"] == "audio" and not a:
            continue
        fm[k] = dict(label=f["label"], kind=f["kind"], v=v, a=a)
    return {"formats": fm, "vcodecs": vc, "acodecs": ac}


# --------------------------------------------------------------------------
# State
# --------------------------------------------------------------------------

WORK_DIR = Path(tempfile.mkdtemp(prefix="vidforge_"))
UPLOAD_DIR = WORK_DIR / "uploads"
UPLOAD_DIR.mkdir(parents=True, exist_ok=True)


def default_output_dir():
    home = Path.home()
    base = home / "Videos" if (home / "Videos").is_dir() else (home / "Movies" if (home / "Movies").is_dir() else home)
    return base / "VidForge"


STATE = {
    "output_dir": default_output_dir(),
    "files": {},  # id -> {id, name, path, size, info}
    "jobs": {},   # id -> Job
}
LOCK = threading.Lock()


def safe_name(name):
    name = os.path.basename(name or "video")
    name = re.sub(r'[\\/:*?"<>|\x00-\x1f]', "_", name).strip(" .")
    return name[:180] or "video"


# --------------------------------------------------------------------------
# Probing
# --------------------------------------------------------------------------


def _num(v, default=0.0):
    try:
        return float(v)
    except (TypeError, ValueError):
        return default


def _rate(r):
    try:
        n, d = str(r).split("/")
        d = float(d)
        return float(n) / d if d else 0.0
    except Exception:
        return _num(r)


def probe(path):
    info = {"duration": 0.0, "size": os.path.getsize(path), "format": "", "bitrate": 0,
            "video": None, "audio": None, "streams": 0}
    if FFPROBE:
        r = run_quiet([FFPROBE, "-v", "error", "-print_format", "json",
                       "-show_format", "-show_streams", str(path)], timeout=60)
        data = json.loads(r.stdout.decode("utf-8", "replace") or "{}")
        fmt = data.get("format", {})
        info["duration"] = _num(fmt.get("duration"))
        info["format"] = fmt.get("format_long_name") or fmt.get("format_name", "")
        info["bitrate"] = int(_num(fmt.get("bit_rate")))
        streams = data.get("streams", [])
        info["streams"] = len(streams)
        for s in streams:
            ctype = s.get("codec_type")
            if ctype == "video" and info["video"] is None and not s.get("disposition", {}).get("attached_pic"):
                rot = 0
                for sd in s.get("side_data_list", []) or []:
                    if "rotation" in sd:
                        rot = int(_num(sd["rotation"]))
                if not rot and "rotate" in s.get("tags", {}):
                    rot = -int(_num(s["tags"]["rotate"]))
                w, h = int(s.get("width", 0)), int(s.get("height", 0))
                if abs(rot) % 180 == 90:
                    w, h = h, w
                fps = _rate(s.get("avg_frame_rate")) or _rate(s.get("r_frame_rate"))
                info["video"] = {
                    "codec": s.get("codec_name", "?"), "width": w, "height": h,
                    "fps": round(fps, 3), "pix_fmt": s.get("pix_fmt", ""),
                    "bitrate": int(_num(s.get("bit_rate"))), "rotation": rot,
                }
                if not info["duration"]:
                    info["duration"] = _num(s.get("duration"))
            elif ctype == "audio" and info["audio"] is None:
                info["audio"] = {
                    "codec": s.get("codec_name", "?"),
                    "channels": int(s.get("channels", 0) or 0),
                    "sample_rate": int(_num(s.get("sample_rate"))),
                    "bitrate": int(_num(s.get("bit_rate"))),
                }
    else:  # fallback: parse "ffmpeg -i" banner
        r = run_quiet([FFMPEG, "-hide_banner", "-i", str(path)], timeout=60)
        txt = r.stderr.decode("utf-8", "replace")
        m = re.search(r"Duration:\s*(\d+):(\d+):([\d.]+)", txt)
        if m:
            info["duration"] = int(m.group(1)) * 3600 + int(m.group(2)) * 60 + float(m.group(3))
        m = re.search(r"Stream.*Video:\s*(\w+).*?(\d{2,5})x(\d{2,5})", txt)
        if m:
            fps = re.search(r"([\d.]+)\s*fps", txt)
            info["video"] = {"codec": m.group(1), "width": int(m.group(2)), "height": int(m.group(3)),
                             "fps": float(fps.group(1)) if fps else 0, "pix_fmt": "", "bitrate": 0, "rotation": 0}
        m = re.search(r"Stream.*Audio:\s*(\w+)", txt)
        if m:
            info["audio"] = {"codec": m.group(1), "channels": 2, "sample_rate": 0, "bitrate": 0}
    if not info["bitrate"] and info["duration"]:
        info["bitrate"] = int(info["size"] * 8 / info["duration"])
    return info


# --------------------------------------------------------------------------
# Command building
# --------------------------------------------------------------------------


class SettingsError(ValueError):
    pass


def _clamp(v, lo, hi):
    return max(lo, min(hi, v))


def normalize(settings, info):
    """Validate and fill defaults. Returns a clean dict."""
    cat = catalogue()
    s = dict(settings or {})
    fmt = s.get("format", "mp4")
    if fmt not in cat["formats"]:
        raise SettingsError(f"Output format '{fmt}' is not available")
    f = cat["formats"][fmt]
    kind = f["kind"]
    has_video = bool(info.get("video"))
    has_audio = bool(info.get("audio"))
    if kind in ("video", "image") and not has_video:
        raise SettingsError("This file has no video stream - choose an audio format instead")
    if kind == "audio" and not has_audio:
        raise SettingsError("This file has no audio stream")

    out = {"format": fmt, "kind": kind}
    out["remux"] = bool(s.get("remux")) and kind != "image"
    vc = s.get("vcodec")
    out["vcodec"] = vc if vc in f["v"] else (f["v"][0] if f["v"] else None)
    ac = s.get("acodec", "auto")
    if ac == "none" or not f["a"] or not has_audio:
        out["acodec"] = None
    elif ac in f["a"]:
        out["acodec"] = ac
    else:
        out["acodec"] = f["a"][0]
    out["abitrate"] = int(_clamp(_num(s.get("abitrate"), 0), 0, 512)) or None
    out["volume"] = _clamp(_num(s.get("volume"), 1.0), 0.0, 4.0)
    out["mode"] = "size" if s.get("mode") == "size" else "quality"
    out["quality"] = int(_clamp(_num(s.get("quality"), 3), 1, 5))
    out["target_mb"] = _clamp(_num(s.get("target_mb"), 0), 0, 100000)
    out["speed"] = s.get("speed") if s.get("speed") in ("fast", "balanced", "slow") else "balanced"
    out["tenbit"] = bool(s.get("tenbit")) and out["vcodec"] in ("h265", "av1")
    out["no_upscale"] = s.get("no_upscale", True) is not False

    dur = info.get("duration") or 0
    start = _clamp(_num(s.get("start"), 0), 0, dur or 1e9)
    end = _num(s.get("end"), 0)
    if end <= start or (dur and end > dur):
        end = dur
    out["start"], out["end"] = start, end
    out["out_duration"] = max(0.01, (end or dur) - start) if (end or dur) else 0

    v = info.get("video") or {}
    W, H = v.get("width", 0), v.get("height", 0)
    crop = s.get("crop")
    out["crop"] = None
    if crop and W and H:
        cx, cy = int(_num(crop.get("x"))), int(_num(crop.get("y")))
        cw, ch = int(_num(crop.get("w"))), int(_num(crop.get("h")))
        cx, cy = _clamp(cx, 0, W - 2), _clamp(cy, 0, H - 2)
        cw, ch = _clamp(cw, 2, W - cx), _clamp(ch, 2, H - cy)
        cw, ch = cw // 2 * 2, ch // 2 * 2
        if (cw, ch) != (W, H):
            out["crop"] = {"x": cx, "y": cy, "w": cw, "h": ch}
            W, H = cw, ch

    rot = int(_num(s.get("rotate"), 0)) % 360
    out["rotate"] = rot if rot in (0, 90, 180, 270) else 0
    out["hflip"], out["vflip"] = bool(s.get("hflip")), bool(s.get("vflip"))

    # Resolution: "orig", a short-side preset like "1080", or "custom"
    res = str(s.get("res", "orig"))
    tw = th = None
    if res == "custom":
        tw = int(_num(s.get("width"), 0)) or None
        th = int(_num(s.get("height"), 0)) or None
    elif res.isdigit() and W and H:
        short = int(res)
        if not (out["no_upscale"] and short >= min(W, H)):
            if W >= H:
                th = short
            else:
                tw = short
    if fmt == "gif" and res == "orig" and W > 640:
        tw = 480
    if tw and tw > 0:
        tw = int(_clamp(tw, 16, 8192)) // 2 * 2
    if th and th > 0:
        th = int(_clamp(th, 16, 8192)) // 2 * 2
    if out["no_upscale"] and res == "custom":
        if tw and tw > W:
            tw = None
        if th and th > H:
            th = None
    out["scale"] = (tw, th) if (tw or th) else None

    fps = s.get("fps", "orig")
    out["fps"] = _clamp(_num(fps, 0), 1, 240) if str(fps) != "orig" and _num(fps, 0) > 0 else None
    if fmt == "gif" and not out["fps"]:
        out["fps"] = 12
    out["speed_factor"] = _clamp(_num(s.get("speed_factor"), 1.0), 0.25, 4.0)
    if out["speed_factor"] != 1.0:
        out["out_duration"] /= out["speed_factor"]
    out["strip_meta"] = bool(s.get("strip_meta"))

    edited = out["crop"] or out["scale"] or out["fps"] or out["rotate"] or out["hflip"] or out["vflip"] \
        or out["speed_factor"] != 1.0 or out["volume"] != 1.0
    if edited:
        out["remux"] = False
    return out


def video_filters(o, info):
    vf = []
    if o["crop"]:
        c = o["crop"]
        vf.append(f"crop={c['w']}:{c['h']}:{c['x']}:{c['y']}")
    if o["scale"]:
        tw, th = o["scale"]
        vf.append(f"scale={tw or -2}:{th or -2}:flags=lanczos")
    if o["rotate"] == 90:
        vf.append("transpose=1")
    elif o["rotate"] == 180:
        vf.append("transpose=1,transpose=1")
    elif o["rotate"] == 270:
        vf.append("transpose=2")
    if o["hflip"]:
        vf.append("hflip")
    if o["vflip"]:
        vf.append("vflip")
    if o["speed_factor"] != 1.0:
        vf.append(f"setpts=PTS/{o['speed_factor']}")
    if o["fps"]:
        vf.append(f"fps={o['fps']:g}")
    # make sure dimensions are even for 4:2:0 encoders
    if o["vcodec"] not in ("gif", "prores") and not o["scale"]:
        vf.append("scale=trunc(iw/2)*2:trunc(ih/2)*2")
    return vf


def audio_filters(o):
    af = []
    sf = o["speed_factor"]
    while sf > 2.0:
        af.append("atempo=2.0")
        sf /= 2.0
    while sf < 0.5:
        af.append("atempo=0.5")
        sf /= 0.5
    if sf != 1.0:
        af.append(f"atempo={sf:.4f}")
    if o["volume"] != 1.0:
        af.append(f"volume={o['volume']:.2f}")
    return af


def video_bitrate_for_target(o):
    """kbps for target-size mode."""
    total_kbit = o["target_mb"] * 8 * 1024 * 1024 / 1000
    dur = o["out_duration"] or 1
    a = audio_kbps(o) if o["acodec"] else 0
    v = total_kbit / dur - a - 2  # small muxing overhead allowance
    return max(50, int(v * 0.95))


def audio_kbps(o):
    if not o["acodec"] or o["acodec"] in LOSSLESS_AUDIO:
        return 0
    if o["abitrate"]:
        return o["abitrate"]
    base = AUDIO_KBPS.get(o["acodec"], 128)
    if o["mode"] == "quality" and o["quality"] >= 5:
        base = int(base * 0.6)
    elif o["mode"] == "quality" and o["quality"] == 4:
        base = int(base * 0.8)
    return base


def build_commands(src, dst, o, info, workdir):
    """Return a list of ffmpeg argv lists (1 or 2 for two-pass)."""
    fmtd = FORMATS[o["format"]]
    base = [FFMPEG, "-hide_banner", "-nostdin", "-y", "-loglevel", "error"]
    seek = []
    if o["start"] > 0:
        seek += ["-ss", f"{o['start']:.3f}"]
    dur_in = (o["end"] - o["start"]) if o["end"] else 0
    if dur_in > 0 and (not info.get("duration") or o["end"] < info["duration"] - 0.01 or o["start"] > 0):
        seek += ["-t", f"{dur_in:.3f}"]  # input option: limits what is read
    seek += ["-i", str(src)]

    common_tail = ["-progress", "pipe:1", "-nostats"]
    kind = o["kind"]

    # ---- stream copy / remux
    if o["remux"]:
        cmd = base + seek
        if kind == "audio":
            cmd += ["-vn", "-map", "0:a:0", "-c:a", "copy"]
        else:
            cmd += ["-map", "0:v:0", "-map", "0:a?", "-c", "copy"]
        if fmtd["mux"] in ("mp4", "mov"):
            cmd += ["-movflags", "+faststart"]
        cmd += ["-map_metadata", "-1" if o["strip_meta"] else "0"]
        cmd += ["-f", fmtd["mux"]] + common_tail + [str(dst)]
        return [cmd]

    # ---- GIF
    if o["format"] == "gif":
        vf = ",".join(video_filters(o, info))
        graph = (f"[0:v:0]{vf},split[a][b];[a]palettegen=stats_mode=diff:max_colors="
                 f"{[256, 256, 192, 128, 64][o['quality'] - 1]}[p];"
                 f"[b][p]paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle[out]")
        cmd = base + seek + ["-filter_complex", graph, "-map", "[out]", "-loop", "0", "-f", "gif"] + common_tail + [str(dst)]
        return [cmd]

    v_args, a_args, maps = [], [], []
    two_pass = False
    passlog = "vidforge_pass"
    vcodec = o["vcodec"] if kind == "video" else None

    if vcodec:
        enc = pick_encoder(VCODECS, vcodec)
        maps += ["-map", "0:v:0"]
        vf = video_filters(o, info)
        if vf:
            v_args += ["-vf", ",".join(vf)]
        v_args += ["-c:v", enc]
        q = o["quality"] - 1
        target = video_bitrate_for_target(o) if o["mode"] == "size" and o["target_mb"] > 0 else None
        pix = "yuv420p10le" if o["tenbit"] else "yuv420p"

        if enc in ("libx264", "libx265"):
            v_args += ["-preset", SPEED["x26x"][o["speed"]]]
            if target:
                v_args += ["-b:v", f"{target}k"]
                two_pass = True
            else:
                v_args += ["-crf", str(CRF[vcodec][q])]
            v_args += ["-pix_fmt", pix if enc == "libx265" else "yuv420p"]
            if enc == "libx265":
                if fmtd["mux"] in ("mp4", "mov"):
                    v_args += ["-tag:v", "hvc1"]
            else:
                v_args += ["-profile:v", "high"]
        elif enc == "libsvtav1":
            v_args += ["-preset", SPEED["svtav1"][o["speed"]], "-pix_fmt", pix]
            if target:
                v_args += ["-b:v", f"{target}k"]
            else:
                v_args += ["-crf", str(CRF["av1"][q])]
            v_args += ["-svtav1-params", "tune=0"]
        elif enc == "libaom-av1":
            v_args += ["-cpu-used", SPEED["aom"][o["speed"]], "-row-mt", "1", "-pix_fmt", pix]
            if target:
                v_args += ["-b:v", f"{target}k"]
                two_pass = True
            else:
                v_args += ["-crf", str(CRF["av1"][q]), "-b:v", "0"]
        elif enc == "libvpx-vp9":
            v_args += ["-deadline", "good", "-cpu-used", SPEED["vp9"][o["speed"]],
                       "-row-mt", "1", "-pix_fmt", "yuv420p"]
            if target:
                v_args += ["-b:v", f"{target}k"]
            else:
                v_args += ["-crf", str(CRF["vp9"][q]), "-b:v", "0"]
            two_pass = True  # VP9 is markedly better in two-pass
        elif enc in ("mpeg4", "mpeg2video", "wmv2"):
            if target:
                v_args += ["-b:v", f"{target}k"]
            else:
                v_args += ["-q:v", str(QSCALE[vcodec][q])]
            v_args += ["-pix_fmt", "yuv420p"]
            if enc == "mpeg4" and o["format"] == "avi":
                v_args += ["-vtag", "xvid"]
        elif enc == "libtheora":
            if target:
                v_args += ["-b:v", f"{target}k"]
            else:
                v_args += ["-q:v", str(THEORA_Q[q])]
            v_args += ["-pix_fmt", "yuv420p"]
        elif enc == "prores_ks":
            v_args += ["-profile:v", str(PRORES_PROFILE[q]), "-pix_fmt", "yuv422p10le"]
    else:
        v_args += ["-vn"]

    if o["acodec"]:
        aenc = pick_encoder(ACODECS, o["acodec"])
        maps += ["-map", "0:a:0?"]
        af = audio_filters(o)
        if af:
            a_args += ["-af", ",".join(af)]
        a_args += ["-c:a", aenc]
        kb = audio_kbps(o)
        if kb:
            a_args += ["-b:a", f"{kb}k"]
        if aenc == "libopus":
            a_args += ["-ar", "48000"]
        elif aenc == "wmav2" or aenc == "mp2":
            a_args += ["-ar", "44100"]
        if o["format"] in ("3gp",):
            a_args += ["-ac", "2", "-ar", "44100"]
    else:
        a_args += ["-an"]

    if kind == "audio":
        maps = ["-map", "0:a:0"]

    tail = []
    if fmtd["mux"] in ("mp4", "mov", "ipod", "3gp"):
        tail += ["-movflags", "+faststart"]
    tail += ["-map_metadata", "-1" if o["strip_meta"] else "0"]
    tail += ["-max_muxing_queue_size", "1024", "-f", fmtd["mux"]]

    if two_pass and vcodec:
        enc = pick_encoder(VCODECS, vcodec)
        if enc == "libx265":
            p1 = v_args + ["-x265-params", f"pass=1:stats={passlog}.log:log-level=error"]
            p2 = v_args + ["-x265-params", f"pass=2:stats={passlog}.log:log-level=error"]
        else:
            p1 = v_args + ["-pass", "1", "-passlogfile", passlog]
            p2 = v_args + ["-pass", "2", "-passlogfile", passlog]
        cmd1 = base + seek + ["-map", "0:v:0"] + p1 + ["-an", "-f", "null"] + common_tail + [os.devnull]
        cmd2 = base + seek + maps + p2 + a_args + tail + common_tail + [str(dst)]
        return [cmd1, cmd2]

    if vcodec == "h265":
        v_args += ["-x265-params", "log-level=error"]
    return [base + seek + maps + v_args + a_args + tail + common_tail + [str(dst)]]


# --------------------------------------------------------------------------
# Jobs
# --------------------------------------------------------------------------


def unique_path(folder, stem, ext):
    folder.mkdir(parents=True, exist_ok=True)
    p = folder / f"{stem}.{ext}"
    i = 1
    while p.exists():
        p = folder / f"{stem} ({i}).{ext}"
        i += 1
    return p


class Job:
    def __init__(self, file_rec, settings):
        self.id = uuid.uuid4().hex[:12]
        self.file = file_rec
        self.settings = settings
        self.status = "queued"   # queued|running|done|error|cancelled
        self.progress = 0.0
        self.speed = ""
        self.eta = None
        self.error = ""
        self.output = None
        self.out_size = 0
        self.started = None
        self.finished = None
        self.proc = None
        self.cancelled = False
        self.pass_label = ""
        self.workdir = WORK_DIR / f"job_{self.id}"

    def to_dict(self):
        return {
            "id": self.id, "file_id": self.file["id"], "name": self.file["name"],
            "status": self.status, "progress": round(self.progress, 4),
            "speed": self.speed, "eta": self.eta, "error": self.error,
            "output": str(self.output) if self.output else None,
            "output_name": self.output.name if self.output else None,
            "in_size": self.file["size"], "out_size": self.out_size,
            "format": self.settings.get("format"), "pass": self.pass_label,
            "elapsed": round((self.finished or time.time()) - self.started, 1) if self.started else 0,
        }

    def run(self):
        info = self.file["info"]
        try:
            o = normalize(self.settings, info)
        except SettingsError as e:
            self.status, self.error = "error", str(e)
            return
        stem = Path(self.file["name"]).stem + "_vidforge"
        self.output = unique_path(Path(STATE["output_dir"]), stem, o["format"])
        self.workdir.mkdir(parents=True, exist_ok=True)
        cmds = build_commands(self.file["path"], self.output, o, info, self.workdir)
        total = o["out_duration"] or info.get("duration") or 0
        self.status = "running"
        self.started = time.time()
        n = len(cmds)
        try:
            for i, cmd in enumerate(cmds):
                if self.cancelled:
                    break
                self.pass_label = f"Pass {i + 1}/{n}" if n > 1 else ""
                ok = self._run_one(cmd, total, i, n)
                if not ok:
                    break
        finally:
            self.finished = time.time()
            shutil.rmtree(self.workdir, ignore_errors=True)
        if self.cancelled:
            self.status = "cancelled"
            if self.output and self.output.exists():
                try:
                    self.output.unlink()
                except OSError:
                    pass
            return
        if self.status == "running":
            if self.output.exists() and self.output.stat().st_size > 0:
                self.status = "done"
                self.progress = 1.0
                self.out_size = self.output.stat().st_size
                self.eta = 0
            else:
                self.status = "error"
                self.error = self.error or "FFmpeg produced no output"

    def _run_one(self, cmd, total, idx, n):
        log_tail = []
        self.proc = subprocess.Popen(
            cmd, cwd=str(self.workdir), stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            stdin=subprocess.DEVNULL, creationflags=NO_WINDOW,
        )

        def drain():
            for line in self.proc.stderr:
                log_tail.append(line.decode("utf-8", "replace").rstrip())
                del log_tail[:-25]

        t = threading.Thread(target=drain, daemon=True)
        t.start()
        for raw in self.proc.stdout:
            line = raw.decode("utf-8", "replace").strip()
            if "=" not in line:
                continue
            key, val = line.split("=", 1)
            if key in ("out_time_us", "out_time_ms") and total:
                try:
                    secs = int(val) / 1_000_000
                except ValueError:
                    continue
                part = _clamp(secs / total, 0, 1)
                self.progress = (idx + part) / n
                el = time.time() - self.started
                if self.progress > 0.01:
                    self.eta = round(el / self.progress - el)
            elif key == "speed":
                self.speed = val.strip()
        self.proc.wait()
        t.join(timeout=2)
        if self.cancelled:
            return False
        if self.proc.returncode != 0:
            self.status = "error"
            msg = "\n".join(l for l in log_tail if l.strip())[-1500:]
            self.error = msg or f"FFmpeg exited with code {self.proc.returncode}"
            return False
        return True

    def cancel(self):
        self.cancelled = True
        if self.proc and self.proc.poll() is None:
            try:
                self.proc.terminate()
                try:
                    self.proc.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    self.proc.kill()
            except OSError:
                pass


class Worker(threading.Thread):
    """Processes jobs one at a time (FFmpeg already uses all cores)."""

    def __init__(self):
        super().__init__(daemon=True)
        self.event = threading.Event()

    def run(self):
        while True:
            self.event.wait(1.0)
            self.event.clear()
            while True:
                with LOCK:
                    nxt = next((j for j in STATE["jobs"].values() if j.status == "queued"), None)
                if not nxt:
                    break
                try:
                    nxt.run()
                except Exception as e:  # never kill the worker
                    nxt.status, nxt.error = "error", f"Internal error: {e}"


WORKER = Worker()


def estimate_size(file_rec, settings):
    """Encode a few short samples and extrapolate the final file size."""
    info = file_rec["info"]
    o = normalize(settings, info)
    total = o["out_duration"] or info.get("duration") or 0
    if total <= 0:
        return {"bytes": 0, "method": "unknown"}
    if o["remux"]:
        span = (o["end"] or info["duration"]) - o["start"]
        return {"bytes": int(info["size"] * span / max(info["duration"], 0.01)), "method": "remux"}
    if o["mode"] == "size" and o["target_mb"] > 0 and o["format"] != "gif":
        return {"bytes": int(o["target_mb"] * 1024 * 1024), "method": "target"}
    if o["kind"] == "audio":
        kb = audio_kbps(o)
        if kb:
            return {"bytes": int(kb * 1000 / 8 * total), "method": "bitrate"}
    seg = 2.0
    span_start = o["start"]
    span_len = (o["end"] or info["duration"]) - o["start"]
    if span_len <= seg * 3.5:
        points = [(span_start, span_len)]
    else:
        points = [(span_start + span_len * f - seg / 2, seg) for f in (0.2, 0.5, 0.8)]
    wd = WORK_DIR / f"est_{uuid.uuid4().hex[:8]}"
    wd.mkdir(parents=True, exist_ok=True)
    used, got = 0.0, 0
    try:
        for i, (st, ln) in enumerate(points):
            so = dict(settings)
            so.update(start=st, end=st + ln, mode="quality")
            oo = normalize(so, info)
            if o["mode"] == "size":
                oo["quality"] = 3
            dst = wd / f"s{i}.{o['format']}"
            cmds = build_commands(file_rec["path"], dst, oo, info, wd)
            cmd = [c for c in cmds[-1] if c not in ("-progress", "pipe:1", "-nostats")]
            if len(cmds) > 1:  # sample in single pass - close enough
                cmd = []
                skip = 0
                for c in cmds[-1]:
                    if skip:
                        skip -= 1
                        continue
                    if c in ("-pass", "-passlogfile"):
                        skip = 1
                        continue
                    if c in ("-progress",):
                        skip = 1
                        continue
                    if c == "-nostats":
                        continue
                    if c.startswith("pass=2:"):
                        c = "log-level=error"
                    cmd.append(c)
            r = subprocess.run(cmd, cwd=str(wd), stdout=subprocess.DEVNULL, stderr=subprocess.PIPE,
                               timeout=180, creationflags=NO_WINDOW)
            if r.returncode == 0 and dst.exists():
                got += dst.stat().st_size
                used += ln / o["speed_factor"]
    finally:
        shutil.rmtree(wd, ignore_errors=True)
    if not used:
        return {"bytes": 0, "method": "failed"}
    return {"bytes": int(got / used * total), "method": "sample"}


# --------------------------------------------------------------------------
# HTTP server
# --------------------------------------------------------------------------


def open_folder(path):
    path = str(path)
    try:
        if IS_WINDOWS:
            os.startfile(path)  # noqa
        elif sys.platform == "darwin":
            subprocess.Popen(["open", path])
        else:
            subprocess.Popen(["xdg-open", path])
        return True
    except Exception:
        return False


class Handler(BaseHTTPRequestHandler):
    server_version = APP_NAME
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):  # quiet
        pass

    # -- helpers
    def _json(self, obj, status=200):
        body = json.dumps(obj).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        if status >= 400:
            self.send_header("Connection", "close")
            self.close_connection = True
        self.end_headers()
        self.wfile.write(body)

    def _err(self, msg, status=400):
        self._json({"error": msg}, status)

    def _body_json(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n > 5_000_000:
            raise SettingsError("Request too large")
        raw = self.rfile.read(n) if n else b"{}"
        return json.loads(raw.decode("utf-8") or "{}")

    def _check_origin(self):
        """Block cross-site requests from other web pages."""
        origin = self.headers.get("Origin")
        if not origin:
            return True
        host = self.headers.get("Host", "")
        return urlparse(origin).netloc == host

    def _send_file(self, path, ctype=None, download_name=None):
        path = Path(path)
        if not path.is_file():
            return self._err("Not found", 404)
        size = path.stat().st_size
        ctype = ctype or mimetypes.guess_type(str(path))[0] or "application/octet-stream"
        rng = self.headers.get("Range")
        start, end = 0, size - 1
        status = 200
        if rng:
            m = re.match(r"bytes=(\d*)-(\d*)", rng)
            if m:
                if m.group(1):
                    start = int(m.group(1))
                    if m.group(2):
                        end = min(int(m.group(2)), size - 1)
                elif m.group(2):
                    start = max(0, size - int(m.group(2)))
                if start > end or start >= size:
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{size}")
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                status = 206
        length = end - start + 1
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(length))
        if status == 206:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        if download_name:
            self.send_header("Content-Disposition", f"attachment; filename*=UTF-8''{quote(download_name)}")
        self.end_headers()
        try:
            with open(path, "rb") as f:
                f.seek(start)
                remaining = length
                while remaining > 0:
                    chunk = f.read(min(1024 * 512, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass

    def _file(self, fid):
        with LOCK:
            return STATE["files"].get(fid)

    # -- routing
    def do_GET(self):
        url = urlparse(self.path)
        p = url.path
        qs = parse_qs(url.query)
        if p in ("/", "/index.html"):
            return self._send_file(STATIC_DIR / "index.html", "text/html; charset=utf-8")
        if p == "/api/info":
            return self._json({
                "app": APP_NAME, "ffmpeg": bool(FFMPEG), "ffprobe": bool(FFPROBE),
                "version": ffmpeg_version(), "output_dir": str(STATE["output_dir"]),
                **catalogue(),
            })
        if p == "/api/jobs":
            with LOCK:
                jobs = [j.to_dict() for j in STATE["jobs"].values()]
            return self._json({"jobs": jobs})
        m = re.match(r"^/api/media/([0-9a-f]{12})$", p)
        if m:
            rec = self._file(m.group(1))
            return self._send_file(rec["path"]) if rec else self._err("Not found", 404)
        m = re.match(r"^/api/frame/([0-9a-f]{12})$", p)
        if m:
            return self._frame(m.group(1), qs)
        m = re.match(r"^/api/download/([0-9a-f]{12})$", p)
        if m:
            with LOCK:
                job = STATE["jobs"].get(m.group(1))
            if not job or job.status != "done":
                return self._err("Not ready", 404)
            return self._send_file(job.output, download_name=job.output.name)
        return self._err("Not found", 404)

    def do_POST(self):
        if not self._check_origin():
            return self._err("Forbidden", 403)
        url = urlparse(self.path)
        p = url.path
        qs = parse_qs(url.query)
        try:
            if p == "/api/upload":
                return self._upload(qs)
            if p == "/api/convert":
                data = self._body_json()
                rec = self._file(data.get("file_id", ""))
                if not rec:
                    return self._err("File not found", 404)
                normalize(data.get("settings", {}), rec["info"])  # validate early
                job = Job(rec, data.get("settings", {}))
                with LOCK:
                    STATE["jobs"][job.id] = job
                WORKER.event.set()
                return self._json(job.to_dict())
            if p == "/api/estimate":
                data = self._body_json()
                rec = self._file(data.get("file_id", ""))
                if not rec:
                    return self._err("File not found", 404)
                return self._json(estimate_size(rec, data.get("settings", {})))
            if p == "/api/command":
                data = self._body_json()
                rec = self._file(data.get("file_id", ""))
                if not rec:
                    return self._err("File not found", 404)
                o = normalize(data.get("settings", {}), rec["info"])
                cmds = build_commands(Path("input" + Path(rec["name"]).suffix),
                                      Path("output." + o["format"]), o, rec["info"], WORK_DIR)
                pretty = []
                for c in cmds:
                    c = [x for x in c if x not in ("-progress", "pipe:1", "-nostats")]
                    c[0] = "ffmpeg"
                    pretty.append(" ".join(f'"{x}"' if (" " in x or ";" in x) else x for x in c))
                return self._json({"commands": pretty})
            m = re.match(r"^/api/cancel/([0-9a-f]{12})$", p)
            if m:
                with LOCK:
                    job = STATE["jobs"].get(m.group(1))
                if job and job.status in ("queued", "running"):
                    if job.status == "queued":
                        job.status = "cancelled"
                    job.cancel()
                return self._json({"ok": True})
            m = re.match(r"^/api/remove-job/([0-9a-f]{12})$", p)
            if m:
                with LOCK:
                    job = STATE["jobs"].get(m.group(1))
                    if job and job.status not in ("running",):
                        STATE["jobs"].pop(job.id, None)
                return self._json({"ok": True})
            m = re.match(r"^/api/remove-file/([0-9a-f]{12})$", p)
            if m:
                with LOCK:
                    rec = STATE["files"].pop(m.group(1), None)
                busy = rec and any(j.file is rec and j.status in ("queued", "running")
                                   for j in STATE["jobs"].values())
                if rec and not busy:
                    try:
                        os.remove(rec["path"])
                    except OSError:
                        pass
                return self._json({"ok": True})
            if p == "/api/open-folder":
                data = self._body_json()
                target = Path(STATE["output_dir"])
                if data.get("job_id"):
                    with LOCK:
                        job = STATE["jobs"].get(data["job_id"])
                    if job and job.output:
                        target = job.output.parent
                target.mkdir(parents=True, exist_ok=True)
                return self._json({"ok": open_folder(target)})
            if p == "/api/output-dir":
                data = self._body_json()
                d = Path(os.path.expanduser(str(data.get("path", "")).strip()))
                if not str(d).strip() or not d.is_absolute():
                    return self._err("Please enter a full folder path")
                try:
                    d.mkdir(parents=True, exist_ok=True)
                except OSError as e:
                    return self._err(f"Cannot use that folder: {e}")
                STATE["output_dir"] = d
                return self._json({"output_dir": str(d)})
        except SettingsError as e:
            return self._err(str(e))
        except Exception as e:
            return self._err(f"Server error: {e}", 500)
        return self._err("Not found", 404)

    def _upload(self, qs):
        name = safe_name(unquote(qs.get("name", ["video"])[0]))
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0:
            return self._err("Empty upload")
        fid = uuid.uuid4().hex[:12]
        path = UPLOAD_DIR / f"{fid}_{name}"
        remaining = length
        try:
            with open(path, "wb") as f:
                while remaining > 0:
                    chunk = self.rfile.read(min(1024 * 1024, remaining))
                    if not chunk:
                        break
                    f.write(chunk)
                    remaining -= len(chunk)
        except OSError as e:
            path.unlink(missing_ok=True)
            return self._err(f"Could not save file: {e}", 500)
        if remaining:
            path.unlink(missing_ok=True)
            return self._err("Upload interrupted")
        try:
            info = probe(path)
        except Exception as e:
            path.unlink(missing_ok=True)
            return self._err(f"Could not read this file: {e}")
        if not info.get("video") and not info.get("audio"):
            path.unlink(missing_ok=True)
            return self._err("This file doesn't contain any video or audio FFmpeg can read")
        rec = {"id": fid, "name": name, "path": str(path), "size": info["size"], "info": info}
        with LOCK:
            STATE["files"][fid] = rec
        return self._json({k: rec[k] for k in ("id", "name", "size", "info")})

    def _frame(self, fid, qs):
        rec = self._file(fid)
        if not rec or not rec["info"].get("video"):
            return self._err("Not found", 404)
        t = _clamp(_num(qs.get("t", ["0"])[0]), 0, max(0, rec["info"]["duration"] - 0.05))
        w = int(_clamp(_num(qs.get("w", ["0"])[0]), 0, 1920))
        cmd = [FFMPEG, "-hide_banner", "-loglevel", "error", "-ss", f"{t:.3f}", "-i", rec["path"],
               "-frames:v", "1"]
        if w:
            cmd += ["-vf", f"scale={w}:-2"]
        cmd += ["-q:v", "4", "-f", "image2", "-c:v", "mjpeg", "pipe:1"]
        try:
            r = run_quiet(cmd, timeout=30)
        except subprocess.TimeoutExpired:
            return self._err("Timeout", 504)
        if r.returncode != 0 or not r.stdout:
            # retry from the start (some files can't seek near the end)
            cmd[cmd.index("-ss") + 1] = "0"
            r = run_quiet(cmd, timeout=30)
            if not r.stdout:
                return self._err("Could not extract frame", 500)
        self.send_response(200)
        self.send_header("Content-Type", "image/jpeg")
        self.send_header("Content-Length", str(len(r.stdout)))
        self.send_header("Cache-Control", "max-age=3600")
        self.end_headers()
        self.wfile.write(r.stdout)


def cleanup():
    with LOCK:
        jobs = list(STATE["jobs"].values())
    for j in jobs:
        if j.status in ("running", "queued"):
            j.cancel()
    shutil.rmtree(WORK_DIR, ignore_errors=True)


def main():
    ap = argparse.ArgumentParser(description=f"{APP_NAME} video converter")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--host", default="127.0.0.1", help="Interface to bind (default: localhost only)")
    ap.add_argument("--out", help="Output folder")
    ap.add_argument("--no-browser", action="store_true")
    args = ap.parse_args()

    if args.out:
        STATE["output_dir"] = Path(os.path.expanduser(args.out)).resolve()

    if not FFMPEG:
        print("\n  FFmpeg was not found!\n")
        print("  Install it, then run this app again:")
        print("    Windows : winget install Gyan.FFmpeg   (or put ffmpeg.exe + ffprobe.exe next to app.py)")
        print("    macOS   : brew install ffmpeg")
        print("    Linux   : sudo apt install ffmpeg\n")
        sys.exit(1)

    server = None
    for port in range(args.port, args.port + 20):
        try:
            server = ThreadingHTTPServer((args.host, port), Handler)
            break
        except OSError:
            continue
    if not server:
        print("Could not find a free port.")
        sys.exit(1)
    server.daemon_threads = True
    WORKER.start()

    url = f"http://{'127.0.0.1' if args.host in ('0.0.0.0', '') else args.host}:{server.server_address[1]}/"
    print(f"\n  {APP_NAME} is running  ->  {url}")
    print(f"  FFmpeg {ffmpeg_version()}  |  output folder: {STATE['output_dir']}")
    print("  Press Ctrl+C to quit.\n")
    if not args.no_browser:
        threading.Timer(0.6, lambda: webbrowser.open(url)).start()

    def stop(*_):
        raise KeyboardInterrupt

    try:
        signal.signal(signal.SIGTERM, stop)
    except (ValueError, OSError):
        pass
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        print("\n  Shutting down...")
        server.server_close()
        cleanup()


if __name__ == "__main__":
    main()
