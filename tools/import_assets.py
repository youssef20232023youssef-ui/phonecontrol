#!/usr/bin/env python3
"""Repeatable asset pipeline. Run from repo root: python3 tools/import_assets.py
- renames Arabic folders (robot/, app_files/) if still Arabic
- crops+downsizes cursors (never recolours/redraws), measures hotspots -> cursor_config.json
- generates launcher icons (adaptive + legacy) and a monochrome notification icon
- copies .webm + manifest (NOT Preview_with_names/, NOT 4096px PNGs) into app assets
- measures bubble safe text rect and tail tips + robot head anchor -> bubble_config.json
Videos are copied byte-for-byte (no re-encode)."""
import json, os, shutil, subprocess, sys
from pathlib import Path
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
ASSET = ROOT / "asset"
MAIN = ROOT / "app/src/main"

def rename_arabic():
    for ar, en in (("الروبوت", "robot"), ("ملفات التطبيق", "app_files")):
        if (ASSET / ar).exists() and not (ASSET / en).exists():
            (ASSET / ar).rename(ASSET / en)

def crop_alpha(im):
    a = np.array(im.convert("RGBA"))[:, :, 3]
    ys, xs = np.where(a > 8)
    return im.crop((xs.min(), ys.min(), xs.max() + 1, ys.max() + 1))

def hotspot(im, kind):
    a = np.array(im)[:, :, 3]
    h, w = a.shape
    if kind == "keyboard":
        return 0.5, 0.5
    ys, xs = np.where(a > 128)
    if kind == "mouse":  # arrow tip: opaque pixel closest to the top-left corner
        d = xs.astype(float) ** 2 + ys.astype(float) ** 2
    else:  # hand: index fingertip = top-most opaque pixels
        top = ys.min()
        sel = ys <= top + max(2, int(h * 0.02))
        return float(xs[sel].mean() / w), 0.0
    i = d.argmin()
    return float(xs[i] / w), float(ys[i] / h)

def cursors():
    out = MAIN / "assets/cursors"
    out.mkdir(parents=True, exist_ok=True)
    cfg = {}
    for fn, kind in (("MouseCursor.png", "mouse"), ("HandCursor.png", "hand"), ("KeyboardCursor.png", "keyboard")):
        im = crop_alpha(Image.open(ASSET / "app_files" / fn).convert("RGBA"))
        im.thumbnail((256, 256), Image.LANCZOS)
        name = fn.replace("Cursor.png", "").lower() + ".png"
        im.save(out / name, optimize=True)
        hx, hy = hotspot(im, kind)
        cfg[kind] = {"file": name, "width": im.width, "height": im.height, "hotspot_x": round(hx, 4), "hotspot_y": round(hy, 4)}
    (out / "cursor_config.json").write_text(json.dumps(cfg, indent=1))
    print("cursors", cfg)

def icons():
    src = Image.open(ASSET / "app_files" / "app_icon.jpg").convert("RGB")
    bg = (0x2C, 0x2F, 0x3E)
    # foreground: the glyph occupies the centre; keep the safe zone (66%) free
    s = src.copy(); s.thumbnail((1024, 1024), Image.LANCZOS)
    fg_size = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
    leg_size = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    arr = np.array(s).astype(int)
    diff = np.abs(arr - np.array(bg)).sum(axis=2)
    alpha = np.clip((diff - 18) * 6, 0, 255).astype("uint8")  # key out the flat background
    rgba = np.dstack([arr.astype("uint8"), alpha])
    glyph = Image.fromarray(rgba, "RGBA")
    ys, xs = np.where(alpha > 40)
    glyph = glyph.crop((xs.min(), ys.min(), xs.max() + 1, ys.max() + 1))
    for dens, px in fg_size.items():
        d = MAIN / f"res/mipmap-{dens}"; d.mkdir(parents=True, exist_ok=True)
        canvas = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        g = glyph.copy(); g.thumbnail((int(px * 0.60), int(px * 0.60)), Image.LANCZOS)
        canvas.paste(g, ((px - g.width) // 2, (px - g.height) // 2), g)
        canvas.save(d / "ic_launcher_foreground.png")
        lp = leg_size[dens]
        legacy = s.resize((lp, lp), Image.LANCZOS)
        legacy.save(d / "ic_launcher.png"); legacy.save(d / "ic_launcher_round.png")
    # monochrome notification icon (white silhouette of the glyph)
    d = MAIN / "res/drawable"; d.mkdir(parents=True, exist_ok=True)
    mono = glyph.copy(); mono.thumbnail((96, 96), Image.LANCZOS)
    m = np.array(mono); m[:, :, 0:3] = 255
    Image.fromarray(m, "RGBA").save(d / "ic_stat_robot.png")
    s.resize((512, 512), Image.LANCZOS).save(MAIN / "assets/app_icon_512.png")
    # welcome-screen robot still (downsized reference)
    r = Image.open(ASSET / "robot/yousef_robot.png").convert("RGBA"); r.thumbnail((512, 512), Image.LANCZOS)
    r.save(MAIN / "assets/robot/robot_still.png", optimize=True)

def bubbles_and_robot(lib):
    cfg = {"character_canvas": [640, 640], "bubble_canvas": [960, 480], "character_anchor": [320, 575]}
    for tag, fn in (("right", "speech_bubble_reference.png"), ("left", "speech_bubble_reference_tail_left.png")):
        im = Image.open(lib / "Reference" / fn).convert("RGBA").resize((960, 480), Image.LANCZOS)
        a = np.array(im)
        alpha = a[:, :, 3] > 128
        ys, xs = np.where(alpha)
        # tail tip = lowest opaque pixel (ties -> extreme x on the tail side)
        low = ys.max(); lx = xs[ys >= low - 1]
        tip = (int(lx.max() if tag == "right" else lx.min()), int(low))
        white = (a[:, :, 0] > 235) & (a[:, :, 1] > 235) & (a[:, :, 2] > 235) & alpha
        # largest inscribed axis-aligned rect via row/col extents of the central white band
        cy = (white.sum(axis=1)).argmax()
        row = np.where(white[cy])[0]
        col = np.where(white[:, 480])[0]
        x0, x1, y0, y1 = int(row.min()), int(row.max()), int(col.min()), int(col.max())
        pad = 18
        cfg[tag] = {"tail_tip": list(tip), "text_rect": [x0 + pad, y0 + pad, x1 - pad, y1 - pad]}
    # robot head top & centre from the idle rest frame (alpha-aware libvpx decode)
    tmp = ROOT / "build_tmp"; tmp.mkdir(exist_ok=True)
    png = tmp / "idle.png"
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-c:v", "libvpx-vp9", "-i", str(lib / "Character/idle.webm"), "-frames:v", "1", str(png)], check=True)
    a = np.array(Image.open(png).convert("RGBA"))[:, :, 3]
    ys, xs = np.where(a > 20)
    cfg["robot_head"] = [int((xs.min() + xs.max()) // 2), int(ys.min())]
    cfg["robot_bbox"] = [int(xs.min()), int(ys.min()), int(xs.max()), int(ys.max())]
    shutil.rmtree(tmp, ignore_errors=True)
    (MAIN / "assets/robot/bubble_config.json").write_text(json.dumps(cfg, indent=1))
    print("bubble_config", cfg)

def copy_videos(lib):
    dst = MAIN / "assets/robot/anim"
    if dst.exists(): shutil.rmtree(dst)
    for p in lib.rglob("*.webm"):
        rel = p.relative_to(lib)
        if "Preview_with_names" in rel.parts: continue
        t = dst / p.name  # flat: ids are unique file stems
        t.parent.mkdir(parents=True, exist_ok=True); shutil.copy2(p, t)
    shutil.copy2(lib / "Documentation/animation_manifest.json", MAIN / "assets/robot/animation_manifest.json")
    shutil.copy2(lib / "Documentation/transition_guide.txt", MAIN / "assets/robot/transition_guide.txt")
    print("videos:", len(list(dst.glob("*.webm"))))

if __name__ == "__main__":
    rename_arabic()
    lib = ASSET / "robot/Robot_Animation_Library"
    if not lib.exists(): sys.exit("missing " + str(lib))
    cursors(); icons(); bubbles_and_robot(lib); copy_videos(lib)
    print("OK")
