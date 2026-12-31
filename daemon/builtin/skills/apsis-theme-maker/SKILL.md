---
name: apsis-theme-maker
description: Design, build, validate, and publish Apsis Schema v4 (v3-compatible) theme packs (.apsis-theme.zip & polyglot PNG cards) directly into the host Theme Workshop (~/.keycode/themes/) for one-tap installation on Android. Use whenever the user asks to create, redesign, upgrade, or customize an Apsis theme pack, bubble crest, icon set, or color palette.
---

# Apsis Theme Maker

Create museum-grade **Apsis Schema v4** theme packs (`.apsis-theme.zip`) with ColorOS 17 **Luminous Glass (`LUMINOUS_GLASS`)** surfaces and publish them straight to `~/.keycode/themes/` so the user can open **设置 → 主题工坊 → 工坊广场** on their phone and install them with a single tap.

## Core Design Principles

1. **Zero character hardcoding in App code**: All character/IP motifs (umbrella, ribbon, star, sword tassel, etc.) live strictly inside the theme pack itself — never edit Android source code for a personal theme pack.
2. **Never slice a character's face behind chat text**: Do **NOT** put a cropped wallpaper into `user_bubble_bg.webp` unless it is a genuine transparent 9-slice bubble frame (`bubble.sliceInsetsDp > 0`). Instead, pair one of Apsis's 6 sculpted GPU vector bubble styles (`Y2K_ACRYLIC`, `WASHI_FOLIO`, `ORBIT_PRISM`, `ATELIER_BLUEPRINT`, `ZEN_MANUSCRIPT`, `DEFAULT`) with optional Day & Night **`bubble_crest.svg`** edge emblems (`assets.bubbleCrest` / `darkAssets.bubbleCrest`).
3. **Restrained high-craft aesthetic**: Keep icons and crests minimal, geometric, and cohesive — avoid childish sticker clutter.
4. **WCAG 2.1 contrast**: Maintain `>= 7.0:1` for `fg` on `card`, `>= 4.5:1` for `userFg` on `userBg`, and `>= 3.5:1` for `accent` on `card`.

---

## Step-by-Step Workflow

### 1. Gather Inputs & Choose the Bound Skeleton

Pick the best `layoutArchetype` (strictly bound to the theme pack — users no longer override sliders manually):

| `layoutArchetype` | Visual Character | Best Paired `bubble.style` | Recommended `stage` |
| :--- | :--- | :--- | :--- |
| `FOLIO_STAGE` | Top wallpaper showcase + unified paper stage sheet | `WASHI_FOLIO` | `topSafeDp: 120`, `cardAlpha: 0.89`, `scrimAlpha: 0.10..0.12` |
| `ORBIT_FLOAT` | Frameless floating islands + split 3-panel drawer | `ORBIT_PRISM` | `topSafeDp: 128`, `cardAlpha: 0.88`, `scrimAlpha: 0.10` |
| `ATELIER_RAIL` | Crisp studio topbar + foldable right thumb rail | `ATELIER_BLUEPRINT` | `topSafeDp: 96`, `cardAlpha: 0.92`, `scrimAlpha: 0.12` |
| `ZEN_SCROLL` | Editorial frameless manuscript stream | `ZEN_MANUSCRIPT` | `topSafeDp: 88`, `cardAlpha: 0.94`, `scrimAlpha: 0.16` |
| `BENTO_STUDIO` | 14dp unified-rail Bento hero isolation + micro-dot pure reading canvas | `Y2K_ACRYLIC` | `topSafeDp: 0`, `cardAlpha: 1.0`, `scrimAlpha: 0.08` |

### 2. Author `manifest.json` (Schema v4)

Always target `schemaVersion: 4` (with optional `layout.json`) and provide complete **11-token** `palette` (and `darkPalette` for dual Day/Night packs):

```json
{
  "schemaVersion": 4,
  "id": "my-theme-dual",
  "version": "1.0.0",
  "name": "中文主题名 · 昼夜双生",
  "englishName": "MY THEME · DUAL",
  "author": "Apsis Workshop",
  "suggestedMode": "SYSTEM",
  "layoutArchetype": "FOLIO_STAGE",
  "materialStyle": "LUMINOUS_GLASS",
  "palette": {
    "canvas": "#F7F3EC",
    "card": "#FCFBF8",
    "cardAlt": "#EFECE3",
    "fg": "#232B27",
    "muted": "#6B756F",
    "accent": "#368262",
    "accent2": "#D14654",
    "accent3": "#D4B475",
    "userBg": "#265B4B",
    "userFg": "#F6FCF9",
    "border": "#DAE3DC"
  },
  "darkPalette": {
    "canvas": "#0C1418",
    "card": "#132025",
    "cardAlt": "#1A2B31",
    "fg": "#E8F3F1",
    "muted": "#7F9A96",
    "accent": "#68DFC0",
    "accent2": "#E55C6E",
    "accent3": "#E0C382",
    "userBg": "#183831",
    "userFg": "#EEF9F5",
    "border": "#284440"
  },
  "stage": {
    "topSafeDp": 120,
    "cardAlpha": 0.89,
    "scrimAlpha": 0.12,
    "wallpaperAlign": "TOP"
  },
  "composer": {
    "style": "DEFAULT",
    "hintText": "落笔提问，或输入 / 唤醒技能…",
    "darkHintText": "夜色已深，输入指令继续构建…",
    "cornerDp": 22,
    "borderTint": "#368262",
    "bgAlpha": 0.40
  },
  "bubble": {
    "style": "WASHI_FOLIO",
    "cornerDp": 16,
    "asymmetricTail": true,
    "bgAlpha": 0.36,
    "borderTint": "#368262"
  },
  "copy": {
    "homeGreeting": "今日想构建些什么？",
    "drawerBrand": "主题短标"
  },
  "darkCopy": {
    "homeGreeting": "夜色静谧，继续写代码吧",
    "drawerBrand": "夜幕短标"
  },
  "typography": {
    "uiFontPreset": "serif",
    "codeFontPreset": "apsis_mono",
    "lineHeightMultiplier": 1.08,
    "letterSpacingEm": 0.01
  },
  "assets": {
    "homeBg": "home_bg.webp",
    "chatBg": "chat_bg.webp",
    "drawerBg": "drawer_bg.webp",
    "topbarBg": "topbar_bg.webp",
    "bubbleCrest": "bubble_crest.svg",
    "composerBg": "composer_bg.webp",
    "aiAvatar": "ai_avatar.webp"
  },
  "darkAssets": {
    "homeBg": "dark/home_bg.webp",
    "chatBg": "dark/chat_bg.webp",
    "drawerBg": "dark/drawer_bg.webp",
    "topbarBg": "dark/topbar_bg.webp",
    "bubbleCrest": "dark/bubble_crest.svg",
    "composerBg": "dark/composer_bg.webp",
    "aiAvatar": "dark/ai_avatar.webp"
  },
  "icons": {
    "tintMode": "AUTO",
    "menu": "icons/menu.svg",
    "workspace": "icons/workspace.svg",
    "host": "icons/host.svg",
    "plus": "icons/plus.svg",
    "send": "icons/send.svg",
    "stop": "icons/stop.svg",
    "mic": "icons/mic.svg",
    "newChat": "icons/new_chat.svg",
    "folder": "icons/folder.svg",
    "search": "icons/search.svg",
    "terminal": "icons/terminal.svg",
    "settings": "icons/settings.svg"
  }
}
```

#### Allowed Enum Values
- `suggestedMode`: `"SYSTEM"` (dual-mode), `"LIGHT"`, `"DARK"`
- `materialStyle`: `"LUMINOUS_GLASS"` (default, ColorOS 17 frosted light-field glass — zero lens distortion, resting vibrancy, overhead diffuse light wash, 0.75dp top-bright rim, one-shot accent focus light sweep), `"Y2K_ACRYLIC"` (dual-layer hard acrylic bezel), `"FROSTED_BLUR"` (calm frosted glass), `"TRANSLUCENT"` (lightweight zero-blur). Legacy `"LIQUID_GLASS"` is silently aliased to `"LUMINOUS_GLASS"`.
- `composer.style`: `"DEFAULT"` (ColorOS 17 luminous-glass T3 minimal capsule), `"Y2K_WINDOW"` (Y2K Candy Window title bar with `— □ ✦` controls, squircle keycaps, and `QUICK_ADD` 2×4 icon grid)
- `typography.uiFontPreset`: `"apsis_mono_hybrid"`, `"apsis_dot_hybrid"`, `"apsis_mono_full"`, `"apsis_dot_full"`, `"serif"`, `"sans"`, `"mono"`, `"system"`, `"custom"` (pair with `assets.uiFont`)
- `typography.codeFontPreset`: `"apsis_mono"`, `"apsis_dot"`, `"mono"`, `"custom"` (pair with `assets.codeFont`)
- *Deprecated (ignored at runtime)*: `environment` (atmosphere particles, 2.5D gyro parallax, companion quotes, easter eggs) and `assets.composerPeek` / `composer.peekHeightDp` / `chat.composer.showPeekSticker` — omit them in new packs.

### 3. Craft Bespoke SVG Assets

1. **Bubble Crests (`bubble_crest.svg` & `dark/bubble_crest.svg`)**:
   - ViewBox `0 0 24 24`, rendered at `15dp` with **2x supersampling** in the top-left corner of user bubbles.
   - Use **2+ explicit hex colors** (no `currentColor`) so `ThemePackIconModelView(AUTO)` renders them in **full color**!
   - Keep paths crisp, bold enough to read at `15dp`, and free of `<script>`, `<foreignObject>`, or external `<image>` refs.
2. **12 Custom UI Icons (`icons/*.svg`)**:
   - ViewBox `0 0 24 24`, `stroke="currentColor"`, `stroke-width="1.85"`, `stroke-linecap="round"`, `stroke-linejoin="round"`.
   - Add subtle depth using a closed background shape with `fill="currentColor" fill-opacity="0.14" stroke="none"` (duotone craft).
   - Slots: `menu`, `workspace`, `host`, `plus`, `send`, `stop`, `mic`, `new_chat`, `folder`, `search`, `terminal`, `settings`.

### 4. Optimize Images, Validate & Publish to Theme Workshop

Put your staging folder (containing `manifest.json`, raw PNG/JPG/WebP images, and SVGs) in a temporary directory and run the bundled packager script:

```bash
python3 "$(dirname "$0")/scripts/pack_theme.py" \
  --src /tmp/my_theme_stage \
  --publish-host \
  --polyglot
```

Or invoke directly by absolute path (`<skill-dir>/scripts/pack_theme.py`):
- Automatically compresses wallpapers to crisp WebP (`home_bg`/`chat_bg`/`drawer_bg` <= 2160px, `topbar_bg`/`composer_bg` <= 1280px, `ai_avatar` square 512px), preserves lossless alpha PNG for `composer_peek.png`.
- Validates `manifest.json` structure, SVG safety, and **WCAG 2.1 contrast ratios** (warns or fails if unreadable).
- Writes `<id>.apsis-theme.zip` directly into **`~/.keycode/themes/`** (when `--publish-host` is passed) so it appears immediately in **Apsis → 设置 → 主题工坊 → 工坊广场**!
- Optionally emits a shareable polyglot **图种卡** `.apsis-theme.png` when `--polyglot` is passed.

### 5. Present to User

After publishing to `~/.keycode/themes/`:
1. Optionally create a compact interactive Apsis HTML preview artifact (`apsis-artifact create`) displaying the Day/Night color tokens, sculpted bubble with `bubble_crest.svg`, and custom icons.
2. Tell the user the pack is live in **设置 → 主题工坊 → 工坊广场** (tap refresh → **一键安装**).

### Optional: Schema v4 Hot-Pluggable Skeleton (`layout.json`)

To ship a **custom layout skeleton** inside the theme pack without updating the Android APK, place an optional declarative `layout.json` beside `manifest.json` (`pack_theme.py` validates & bundles it automatically):

- Pure JSON only (<= 256 KB, `home` tree depth <= 4, <= 24 nodes; falls back to `manifest.layoutArchetype` if absent/invalid).
- Shared primitives:
  - `backdrop` / `darkBackdrop`: `{ "kind": "CLEAN_WALLPAPER" | "SOLID_CANVAS" | "MICRO_DOT" | "BLUEPRINT_GRID" | "FEATHERED_TOP" | "FULL_WALLPAPER", "pitchDp": 14, "dotAlpha": 0.14 }`
  - `surface`: `"LUMINOUS_GLASS"` (preferred ColorOS 17 light-field glass) | `"SOFT_TINT"` | `"TONAL_FLAT"` | `"BARE"` | `"HARD_BEZEL"` | `"DOUBLE_BEZEL"` | `"SOLID_CARD"` | `"FROSTED"` | `"FRAMELESS_RAIL"`
  - `bezelTone`: `"BORDER"` | `"WHITE_DARK"` | `"ACCENT"` | `"ACCENT2"`
- `topBar`: `{ "heightDp": 38, "cornerDp": 18, "surface": "LUMINOUS_GLASS", "bezelTone": "BORDER", "accentRightIcon": true, "bareTitle": false, "bareButtons": true }`
- `home` nodes: `row`, `column`, `hero_card` (`PORTRAIT` / `CANOPY` / `CINEMA`), `kpi_card`, `host_card`, `telemetry_strip`, `quick_dock` (whitelist: `new_chat`, `scheduled`, `capabilities`, `appearance`, `usage`, `browser`, `external_sessions`), `recent_threads` (`SPLIT_RAIL_CARDS` / `SOFT_PILL_CARDS` / `SINGLE_CARD` / `INDEX_LIST` / `QUIET_FLAT`), `prompt_chips`, `spacer`.
- `drawer`: `bannerEnabled`, `bannerHeightDp`, `bannerCornerDp`, `bannerSurface`, `threadsStyle` (`FLAT_TREE` / `CARDED`), `dockStyle` (`HAIRLINE_TRAY` / `GRID_3X2`).
- `chat`: `stage` (`NONE` / `INSET_CARD` with `insetHorizontalDp`, `cornerDp`, `wrapComposer`, `fillHex`, `darkFillHex`), `headerStage` (`NONE` / `SCROLL_AWAY_HERO` / `COLLAPSIBLE_CANOPY`), `userBubble`, `aiBlock` (`footerStyle`: `ICON_ROW` / `HARDWARE_CHIPS`), `composer` (`headerStyle`: `DEFAULT` / `Y2K_WINDOW_BAR` / `COMPACT_TELEMETRY` / `NONE`, `sendStyle`: `CIRCLE_ORB` / `SOLID_RECT` / `GRADIENT_RECT`).
