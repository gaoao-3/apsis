#!/usr/bin/env python3
"""
Apsis Schema v4 (v3-compatible) Theme Pack Validator, Optimizer & Publisher.

Usage:
  python3 pack_theme.py --src /tmp/my_theme_stage --publish-host [--polyglot]
  python3 pack_theme.py --src /tmp/my_theme_stage --out /tmp/my-theme.apsis-theme.zip
"""
import argparse
import io
import json
import os
import re
import shutil
import sys
import tempfile
import zipfile
from pathlib import Path

try:
    from PIL import Image, ImageDraw
    HAS_PIL = True
except ImportError:
    HAS_PIL = False

VALID_LAYOUTS = {"FOLIO_STAGE", "ORBIT_FLOAT", "ATELIER_RAIL", "ZEN_SCROLL", "BENTO_STUDIO"}
VALID_MATERIAL_STYLES = {
    "", "LUMINOUS_GLASS", "COLOROS_GLASS", "OPTICAL_FROST",
    "LIQUID_GLASS", "Y2K_ACRYLIC", "Y2K_WINDOW", "FROSTED_BLUR", "FROST_GLASS", "TRANSLUCENT", "GLASS_LIGHT",
}
VALID_COMPOSER_STYLES = {"", "DEFAULT", "Y2K_WINDOW"}
VALID_BUBBLE_STYLES = {"", "DEFAULT", "Y2K_ACRYLIC", "WASHI_FOLIO", "ORBIT_PRISM", "ATELIER_BLUEPRINT", "ZEN_MANUSCRIPT", "IMAGE_CROP"}
VALID_ATMOSPHERES = {"", "NONE", "LUMINOUS_RIPPLE", "SAKURA", "GOLD_DUST", "RAIN", "FIREFLIES", "STARFIELD", "SPIRIT_ORBS"}
VALID_DSL_SURFACES = {
    "LUMINOUS_GLASS", "COLOROS_GLASS", "LIQUID_GLASS",
    "HARD_BEZEL", "DOUBLE_BEZEL", "SOLID_CARD", "SOFT_TINT", "TONAL_FLAT", "BARE", "FRAMELESS_RAIL", "FROSTED",
}
VALID_DSL_BACKDROPS = {"FULL_WALLPAPER", "CLEAN_WALLPAPER", "MICRO_DOT", "BLUEPRINT_GRID", "SOLID_CANVAS", "FEATHERED_TOP"}
VALID_DSL_TONES = {"BORDER", "WHITE_DARK", "ACCENT", "ACCENT2"}
VALID_DSL_HERO_STYLES = {"PORTRAIT", "CANOPY", "CINEMA"}
VALID_DSL_RECENT_STYLES = {"SPLIT_RAIL_CARDS", "SOFT_PILL_CARDS", "SINGLE_CARD", "INDEX_LIST", "QUIET_FLAT"}
VALID_DSL_CHAT_STAGE_KINDS = {"NONE", "INSET_CARD"}
VALID_DSL_CHAT_STAGES = {"NONE", "SCROLL_AWAY_HERO", "COLLAPSIBLE_CANOPY"}
VALID_DSL_AI_FOOTERS = {"ICON_ROW", "HARDWARE_CHIPS"}
VALID_DSL_COMP_HEADERS = {"DEFAULT", "Y2K_WINDOW_BAR", "COMPACT_TELEMETRY", "NONE"}
VALID_DSL_SEND_STYLES = {"CIRCLE_ORB", "SOLID_RECT", "GRADIENT_RECT"}
VALID_DSL_DRAWER_THREADS = {"FLAT_TREE", "CARDED"}
VALID_DSL_DRAWER_DOCKS = {"HAIRLINE_TRAY", "GRID_3X2"}
VALID_DSL_QUICK_ACTIONS = {"new_chat", "scheduled", "capabilities", "appearance", "usage", "browser", "external_sessions"}
VALID_DSL_NODE_TYPES = {
    "row", "column", "hero_card", "kpi_card", "host_card",
    "telemetry_strip", "quick_dock", "recent_threads", "prompt_chips", "spacer",
}
HEX_RE = re.compile(r"^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")


def validate_layout_json(layout_path: Path, errors: list, warnings: list):
    try:
        raw = layout_path.read_text("utf-8")
        if len(raw.encode("utf-8")) > 256 * 1024:
            errors.append("layout.json exceeds 256 KB limit")
            return
        data = json.loads(raw)
    except Exception as exc:
        errors.append(f"Invalid layout.json: {exc}")
        return
    if not isinstance(data, dict):
        errors.append("layout.json root must be a JSON object")
        return
    ver = data.get("schemaVersion", 4)
    if ver != 4:
        warnings.append(f"layout.json schemaVersion={ver} (expected 4)")

    def check_enum(obj, key, allowed, label):
        if isinstance(obj, dict) and obj.get(key) is not None:
            val = str(obj[key]).upper()
            if val not in allowed:
                errors.append(f"layout.json invalid {label}.{key}: {val}")

    check_enum(data.get("backdrop"), "kind", VALID_DSL_BACKDROPS, "backdrop")
    check_enum(data.get("darkBackdrop"), "kind", VALID_DSL_BACKDROPS, "darkBackdrop")
    top = data.get("topBar")
    check_enum(top, "surface", VALID_DSL_SURFACES, "topBar")
    check_enum(top, "bezelTone", VALID_DSL_TONES, "topBar")

    drawer = data.get("drawer")
    if isinstance(drawer, dict):
        check_enum(drawer.get("backdrop"), "kind", VALID_DSL_BACKDROPS, "drawer.backdrop")
        check_enum(drawer.get("darkBackdrop"), "kind", VALID_DSL_BACKDROPS, "drawer.darkBackdrop")
        check_enum(drawer, "bannerSurface", VALID_DSL_SURFACES, "drawer")
        check_enum(drawer, "bannerBezelTone", VALID_DSL_TONES, "drawer")
        check_enum(drawer, "threadsStyle", VALID_DSL_DRAWER_THREADS, "drawer")
        check_enum(drawer, "dockStyle", VALID_DSL_DRAWER_DOCKS, "drawer")

    chat = data.get("chat")
    if isinstance(chat, dict):
        check_enum(chat.get("backdrop"), "kind", VALID_DSL_BACKDROPS, "chat.backdrop")
        check_enum(chat.get("darkBackdrop"), "kind", VALID_DSL_BACKDROPS, "chat.darkBackdrop")
        stage = chat.get("stage")
        check_enum(stage, "kind", VALID_DSL_CHAT_STAGE_KINDS, "chat.stage")
        if isinstance(stage, dict):
            for ck in ("fill", "fillHex", "darkFill", "darkFillHex"):
                cv = stage.get(ck)
                if cv is not None and not HEX_RE.match(str(cv).strip()):
                    errors.append(f"layout.json invalid chat.stage.{ck}: {cv!r}")
        hs = chat.get("headerStage")
        check_enum(hs, "kind", VALID_DSL_CHAT_STAGES, "chat.headerStage")
        check_enum(hs, "surface", VALID_DSL_SURFACES, "chat.headerStage")
        ub = chat.get("userBubble")
        check_enum(ub, "surface", VALID_DSL_SURFACES, "chat.userBubble")
        check_enum(ub, "innerBezelTone", VALID_DSL_TONES, "chat.userBubble")
        ai = chat.get("aiBlock")
        check_enum(ai, "surface", VALID_DSL_SURFACES, "chat.aiBlock")
        check_enum(ai, "footerStyle", VALID_DSL_AI_FOOTERS, "chat.aiBlock")
        comp = chat.get("composer")
        check_enum(comp, "surface", VALID_DSL_SURFACES, "chat.composer")
        check_enum(comp, "bezelTone", VALID_DSL_TONES, "chat.composer")
        check_enum(comp, "headerStyle", VALID_DSL_COMP_HEADERS, "chat.composer")
        check_enum(comp, "sendStyle", VALID_DSL_SEND_STYLES, "chat.composer")
        if isinstance(comp, dict) and comp.get("showPeekSticker"):
            warnings.append("layout.json chat.composer.showPeekSticker is deprecated (peek sticker runtime removed)")

    node_count = [0]

    def walk(node, depth):
        if not isinstance(node, dict):
            errors.append("layout.json home node must be an object")
            return
        if depth > 4:
            errors.append("layout.json home tree exceeds max depth 4")
            return
        node_count[0] += 1
        if node_count[0] > 24:
            errors.append("layout.json home tree exceeds max 24 nodes")
            return
        ntype = str(node.get("type") or "").lower()
        if ntype not in VALID_DSL_NODE_TYPES:
            errors.append(f"layout.json unknown home node type: {ntype!r}")
            return
        if ntype == "hero_card":
            check_enum(node, "style", VALID_DSL_HERO_STYLES, "hero_card")
            check_enum(node, "surface", VALID_DSL_SURFACES, "hero_card")
        elif ntype == "recent_threads":
            check_enum(node, "style", VALID_DSL_RECENT_STYLES, "recent_threads")
        elif ntype == "quick_dock":
            acts = node.get("actions")
            if isinstance(acts, list):
                for a in acts:
                    if str(a).lower() not in VALID_DSL_QUICK_ACTIONS:
                        warnings.append(f"layout.json unknown quick_dock action (will be ignored): {a!r}")
        elif ntype in ("row", "column"):
            children = node.get("children")
            if not isinstance(children, list) or not children:
                errors.append(f"layout.json {ntype} node requires non-empty children")
            else:
                for ch in children:
                    walk(ch, depth + 1)

    home = data.get("home")
    if home is not None:
        if not isinstance(home, list):
            errors.append("layout.json home must be an array")
        else:
            for item in home:
                walk(item, 1)


def parse_hex_rgb(raw: str):
    if not isinstance(raw, str):
        return None
    s = raw.strip()
    if not HEX_RE.match(s):
        return None
    h = s[1:]
    if len(h) == 8:
        h = h[2:]
    return int(h[0:2], 16) / 255.0, int(h[2:4], 16) / 255.0, int(h[4:6], 16) / 255.0


def relative_luminance(rgb):
    def chan(c):
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = rgb
    return 0.2126 * chan(r) + 0.7152 * chan(g) + 0.0722 * chan(b)


def contrast_ratio(hex_a: str, hex_b: str):
    a, b = parse_hex_rgb(hex_a), parse_hex_rgb(hex_b)
    if not a or not b:
        return None
    la, lb = relative_luminance(a), relative_luminance(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def audit_palette(label: str, pal: dict, warnings: list):
    if not isinstance(pal, dict) or not pal:
        return
    card = pal.get("card") or pal.get("canvas") or pal.get("background")
    fg = pal.get("fg")
    accent = pal.get("accent")
    user_bg = pal.get("userBg")
    user_fg = pal.get("userFg")

    if fg and card:
        cr = contrast_ratio(fg, card)
        if cr is not None and cr < 4.5:
            warnings.append(f"[{label}] fg({fg}) vs card({card}) contrast={cr:.2f} (< 4.5 WCAG AA)")
    if accent and card:
        cr = contrast_ratio(accent, card)
        if cr is not None and cr < 3.0:
            warnings.append(f"[{label}] accent({accent}) vs card({card}) contrast={cr:.2f} (< 3.0)")
    if user_fg and user_bg:
        cr = contrast_ratio(user_fg, user_bg)
        if cr is not None and cr < 4.5:
            warnings.append(f"[{label}] userFg({user_fg}) vs userBg({user_bg}) contrast={cr:.2f} (< 4.5 WCAG AA)")


def validate_svg(path: Path, errors: list):
    try:
        txt = path.read_text("utf-8")
    except Exception as exc:
        errors.append(f"SVG unreadable ({path.name}): {exc}")
        return
    low = txt.lower()
    if "<svg" not in low:
        errors.append(f"Invalid SVG (missing <svg>): {path}")
    if "<script" in low or "<foreignobject" in low:
        errors.append(f"Disallowed tag in SVG (<script>/<foreignObject>): {path}")


def optimize_image_if_needed(src: Path, dst: Path, slot_hint: str):
    dst.parent.mkdir(parents=True, exist_ok=True)
    if not HAS_PIL or src.suffix.lower() == ".svg":
        shutil.copy2(src, dst)
        return
    name_low = dst.name.lower()
    if name_low.endswith(".png") and ("peek" in name_low or "crest" in name_low or "app_icon" in name_low or "chat_fg" in name_low or "chatfg" in slot_hint):
        # Preserve lossless alpha PNG
        im = Image.open(src).convert("RGBA")
        max_side = 1440 if ("chat_fg" in name_low or "chatfg" in slot_hint) else (512 if "app_icon" in name_low else (256 if "crest" in name_low else 768))
        im.thumbnail((max_side, max_side), Image.Resampling.LANCZOS)
        im.save(dst, format="PNG", optimize=True)
        return
    if name_low.endswith(".webp"):
        im = Image.open(src)
        mode = "RGBA" if "A" in im.getbands() else "RGB"
        im = im.convert(mode)
        if "avatar" in slot_hint:
            side = min(im.width, im.height)
            left = (im.width - side) // 2
            top = (im.height - side) // 4
            im = im.crop((left, top, left + side, top + side)).resize((512, 512), Image.Resampling.LANCZOS)
            im.save(dst, format="WEBP", quality=90, method=5)
        elif any(k in slot_hint for k in ("topbar", "composer")):
            im.thumbnail((1280, 1280), Image.Resampling.LANCZOS)
            im.save(dst, format="WEBP", quality=86, method=5)
        else:
            im.thumbnail((2160, 2160), Image.Resampling.LANCZOS)
            im.save(dst, format="WEBP", quality=86, method=5)
        return
    shutil.copy2(src, dst)


def build_polyglot_png(stage_dir: Path, manifest: dict, zip_bytes: bytes, out_png: Path):
    if not HAS_PIL:
        raise RuntimeError("Pillow is required for --polyglot PNG card generation")
    assets = manifest.get("assets", {})
    cover_rel = assets.get("homeBg") or assets.get("chatBg") or assets.get("aiAvatar")
    cover_path = (stage_dir / cover_rel) if cover_rel else None
    if cover_path and cover_path.is_file():
        im = Image.open(cover_path).convert("RGB")
        im.thumbnail((960, 1440), Image.Resampling.LANCZOS)
    else:
        im = Image.new("RGB", (720, 960), (24, 38, 42))
    buf = io.BytesIO()
    im.save(buf, format="PNG", optimize=True)
    out_png.write_bytes(buf.getvalue() + zip_bytes)


def main():
    parser = argparse.ArgumentParser(description="Validate, optimize & pack an Apsis schema v3 theme pack.")
    parser.add_argument("--src", required=True, help="Directory containing manifest.json and theme assets")
    parser.add_argument("--out", help="Output .apsis-theme.zip path")
    parser.add_argument("--publish-host", action="store_true", help="Publish directly to ~/.keycode/themes/ for Apsis Theme Workshop")
    parser.add_argument("--polyglot", action="store_true", help="Also generate a shareable .apsis-theme.png polyglot card")
    parser.add_argument("--no-optimize", action="store_true", help="Copy image assets as-is without WebP re-encoding")
    args = parser.parse_args()

    src_dir = Path(args.src).resolve()
    manifest_file = src_dir / "manifest.json"
    if not manifest_file.is_file():
        print(f"ERROR: manifest.json not found in {src_dir}", file=sys.stderr)
        return 1

    manifest = json.loads(manifest_file.read_text("utf-8"))
    errors = []
    warnings = []

    pack_id = str(manifest.get("id") or "").strip()
    if not pack_id or not re.match(r"^[a-zA-Z0-9._-]+$", pack_id):
        errors.append(f"Invalid manifest.id: {pack_id!r} (use a-z, 0-9, -, _, .)")
    if not str(manifest.get("name") or "").strip():
        errors.append("Missing manifest.name")

    layout = str(manifest.get("layoutArchetype") or "FOLIO_STAGE").upper()
    if layout not in VALID_LAYOUTS:
        errors.append(f"Invalid layoutArchetype: {layout} (expected one of {sorted(VALID_LAYOUTS)})")

    mat_style = str(manifest.get("materialStyle") or "").upper()
    if mat_style not in VALID_MATERIAL_STYLES:
        errors.append(f"Invalid materialStyle: {mat_style} (expected one of {sorted(x for x in VALID_MATERIAL_STYLES if x)})")

    composer = manifest.get("composer") or {}
    c_style = str(composer.get("style") or "").upper()
    if c_style not in VALID_COMPOSER_STYLES:
        errors.append(f"Invalid composer.style: {c_style} (expected one of {sorted(x for x in VALID_COMPOSER_STYLES if x)})")

    bubble = manifest.get("bubble") or {}
    b_style = str(bubble.get("style") or "").upper()
    if b_style not in VALID_BUBBLE_STYLES:
        errors.append(f"Invalid bubble.style: {b_style}")

    env = manifest.get("environment") or {}
    if isinstance(env, dict) and env:
        for k in ("atmosphere", "darkAtmosphere"):
            v = str(env.get(k) or "").upper()
            if v not in VALID_ATMOSPHERES:
                errors.append(f"Invalid environment.{k}: {v}")
        warnings.append(
            "manifest.environment is deprecated (atmosphere particles, 2.5D gyro parallax, and peek quotes were removed in Apsis); safe to omit."
        )

    audit_palette("light", manifest.get("palette") or {}, warnings)
    audit_palette("dark", manifest.get("darkPalette") or {}, warnings)

    # Warn about legacy flat userBubbleBg without 9-slice insets
    for sec in ("assets", "darkAssets"):
        block = manifest.get(sec) or {}
        if block.get("userBubbleBg") and int(bubble.get("sliceInsetsDp") or 0) <= 0 and b_style != "IMAGE_CROP":
            warnings.append(
                f"{sec}.userBubbleBg is set without bubble.sliceInsetsDp > 0; Apsis will use sculpted vector bubbles + bubbleCrest instead."
            )

    # Collect referenced files
    referenced = {}
    for sec in ("assets", "darkAssets", "icons", "darkIcons"):
        block = manifest.get(sec) or {}
        if not isinstance(block, dict):
            continue
        for k, v in block.items():
            if k == "tintMode" or not isinstance(v, str) or not v.strip():
                continue
            rel = v.strip().lstrip("/")
            if ".." in Path(rel).parts:
                errors.append(f"Unsafe path in {sec}.{k}: {rel}")
                continue
            fpath = src_dir / rel
            if not fpath.is_file():
                errors.append(f"Missing asset referenced by {sec}.{k}: {rel}")
            else:
                referenced[rel] = k
                if fpath.suffix.lower() == ".svg":
                    validate_svg(fpath, errors)

    layout_json_path = src_dir / "layout.json"
    has_layout_json = False
    if layout_json_path.is_file():
        validate_layout_json(layout_json_path, errors, warnings)
        has_layout_json = True

    if warnings:
        for w in warnings:
            print(f"WARN: {w}")
    if errors:
        for e in errors:
            print(f"ERROR: {e}", file=sys.stderr)
        return 1

    with tempfile.TemporaryDirectory(prefix="apsis-pack-") as tmp:
        stage = Path(tmp)
        (stage / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), "utf-8")
        if has_layout_json:
            shutil.copy2(layout_json_path, stage / "layout.json")
        for rel, slot_key in referenced.items():
            src_file = src_dir / rel
            dst_file = stage / rel
            if args.no_optimize:
                dst_file.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(src_file, dst_file)
            else:
                optimize_image_if_needed(src_file, dst_file, slot_key.lower())

        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
            for root, _, files in os.walk(stage):
                for fn in sorted(files):
                    full = Path(root) / fn
                    arc = full.relative_to(stage).as_posix()
                    zf.write(full, arc)
        zip_bytes = buf.getvalue()

        targets = []
        if args.out:
            out_path = Path(args.out).resolve()
            out_path.parent.mkdir(parents=True, exist_ok=True)
            out_path.write_bytes(zip_bytes)
            targets.append(out_path)

        if args.publish_host:
            host_dir = Path(os.environ.get("KEYCODE_THEMES_DIR") or (Path.home() / ".keycode" / "themes")).resolve()
            host_dir.mkdir(parents=True, exist_ok=True)
            host_zip = host_dir / f"{pack_id}.apsis-theme.zip"
            host_zip.write_bytes(zip_bytes)
            targets.append(host_zip)

        if not targets:
            default_out = src_dir.parent / f"{pack_id}.apsis-theme.zip"
            default_out.write_bytes(zip_bytes)
            targets.append(default_out)

        if args.polyglot:
            primary_zip = targets[0]
            poly_out = primary_zip.with_suffix(".png")
            build_polyglot_png(stage, manifest, zip_bytes, poly_out)
            print(f"POLYGLOT: {poly_out} ({poly_out.stat().st_size / 1024:.1f} KB)")

        for t in targets:
            print(f"PACKED: {t} ({len(zip_bytes) / 1024:.1f} KB, {len(referenced) + 1 + (1 if has_layout_json else 0)} files)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
