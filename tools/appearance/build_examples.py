"""生成并校验 P6 规定的 7 套真实示例 `.rebtheme` 主题包（零第三方依赖）。"""
import argparse
import json
import struct
import zlib
from pathlib import Path

import theme_pack


def _encode_png_rgba(width, height, rgba_rows):
    """纯标准库生成无版权依赖的标准 RGBA PNG 字节流（零第三方依赖）。"""
    def chunk(tag, data):
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    raw = bytearray()
    for row in rgba_rows:
        raw.append(0)  # filter type 0
        raw.extend(row)
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(bytes(raw), level=6))
        + chunk(b"IEND", b"")
    )


def _generate_canary_grid_png(size=480):
    """生成 480×480 深祖母绿×翡翠网格+边角琥珀金标尺的诊断背景图。"""
    bg = bytes((0x08, 0x1C, 0x15, 0xFF))
    grid = bytes((0x1B, 0x5E, 0x43, 0xFF))
    gold = bytes((0xFF, 0xB7, 0x03, 0xFF))
    diag = bytes((0x11, 0x35, 0x28, 0xFF))
    rows = []
    for y in range(size):
        row = bytearray()
        is_h_grid = (y % 48 == 0)
        is_border = (y < 6 or y >= size - 6)
        for x in range(size):
            is_v_grid = (x % 48 == 0)
            is_corner = ((x < 28 or x >= size - 28) and (y < 28 or y >= size - 28) and (is_border or x < 6 or x >= size - 6))
            if is_corner:
                row.extend(gold)
            elif is_h_grid or is_v_grid:
                row.extend(grid)
            elif (x + y) % 96 < 2:
                row.extend(diag)
            else:
                row.extend(bg)
        rows.append(row)
    return _encode_png_rgba(size, size, rows)


def _generate_canary_star_svg():
    """生成高辨识度矢量四角星芒 SVG（使用 $primary/$secondary 动态随主题与单页变色）。"""
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">\n'
        '  <path d="M12 1.5 L14.8 9.2 L22.5 12 L14.8 14.8 L12 22.5 L9.2 14.8 L1.5 12 L9.2 9.2 Z"'
        ' fill="$primary" stroke="$secondary" stroke-width="1.2"/>\n'
        '  <circle cx="12" cy="12" r="2.2" fill="$textPrimary"/>\n'
        '</svg>\n'
    ).encode("utf-8")


def _generate_canary_card_corner_svg():
    """生成贴合卡片边角的矢量折线+棱星装饰 SVG（供无 SVG 卡片叠加 ViewOverlay）。"""
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 36 36">\n'
        '  <path d="M8 4 L32 4 L32 28" fill="none" stroke="$primary" stroke-width="2.2"/>\n'
        '  <path d="M16 9 L27 9 L27 20" fill="none" stroke="$secondary" stroke-width="1.2" opacity="0.8"/>\n'
        '  <path d="M22 10 L23.6 13.8 L27.4 15.4 L23.6 17 L22 20.8 L20.4 17 L16.6 15.4 L20.4 13.8 Z"'
        ' fill="$primary"/>\n'
        '</svg>\n'
    ).encode("utf-8")


def _generate_canary_star_icon_png(size=64):
    """生成 64×64 透明底明金棱星诊断图标。"""
    clear = bytes((0, 0, 0, 0))
    gold = bytes((0xFF, 0xB7, 0x03, 0xFF))
    core = bytes((0xFF, 0xF8, 0xDC, 0xFF))
    half = size / 2.0
    rows = []
    for y in range(size):
        row = bytearray()
        dy = abs(y - half)
        for x in range(size):
            dx = abs(x - half)
            # 四角星形状：|dx|^(0.65) + |dy|^(0.65) <= r
            dist = (dx ** 0.65) + (dy ** 0.65)
            if dist <= (half * 0.88) ** 0.65:
                row.extend(core if (dx + dy) < half * 0.25 else gold)
            else:
                row.extend(clear)
        rows.append(row)
    return _encode_png_rgba(size, size, rows)

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT = ROOT / "outputs/theme-audit/example-themes"

EXAMPLE_SPECS = [
    (
        "01-minimal-primary",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.minimal_ocean",
            "name": "示例1·极简深海主色",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["colors.semantic"],
            "optional": [],
            "supportedScopes": ["global"],
        },
        {
            "colors": {
                "primary": "#398BFF",
                "secondary": "#24C8D8",
            }
        },
    ),
    (
        "02-custom-components",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.custom_components",
            "name": "示例2·自定义组件风格",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["shapes.radius", "shapes.stroke"],
            "optional": ["effects.glass"],
            "supportedScopes": ["global", "component"],
        },
        {
            "shapes": {
                "cardRadiusDp": "14dp",
                "buttonRadiusDp": "999dp",
                "dialogRadiusDp": "16dp",
                "cardStrokeDp": "2dp",
            },
            "typography": {
                "pageTitleSp": "13sp",
                "cardTitleSp": "12sp",
            },
        },
    ),
    (
        "03-full-light-dark",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.full_day_night",
            "name": "示例3·完整明暗琥珀",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["colors.semantic", "shapes.radius"],
            "optional": ["effects.ambient_glow"],
            "supportedScopes": ["global"],
        },
        {
            "colors": {
                "primary": "#FF9F43",
                "primaryDark": "#D97B1E",
                "primaryLight": "#FFC078",
                "secondary": "#54A0FF",
                "background": "#161412",
                "surface": "#221E1A",
                "card": "#2B2520",
                "textPrimary": "#F5EFE8",
                "textSecondary": "#B8ADA2",
                "onPrimary": "#1A1208",
                "error": "#FF6B6B",
                "link": "#74B9FF",
            },
            "light": {
                "colors": {
                    "primary": "#D97706",
                    "primaryDark": "#B45309",
                    "primaryLight": "#F59E0B",
                    "secondary": "#2563EB",
                    "background": "#F6EFE4",
                    "surface": "#FBF6EE",
                    "card": "#FFFDF8",
                    "textPrimary": "#2B2118",
                    "textSecondary": "#6E5D4E",
                    "onPrimary": "#FFFFFF",
                    "error": "#DC2626",
                    "link": "#1D4ED8",
                }
            },
            "shapes": {"cardRadiusDp": "10dp", "cardStrokeDp": "1dp"},
        },
    ),
    (
        "04-video-detail-only",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.video_detail_compact",
            "name": "示例4·仅修改视频详情页",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["scope.page", "layout.template"],
            "optional": [],
            "supportedScopes": ["page", "region"],
        },
        {
            "pages": {
                "video.detail": {
                    "region": "actions",
                    "template": "compact",
                    "colors": {"primary": "#00D2D3"},
                    "shapes": {"cardRadiusDp": "12dp", "cardStrokeDp": "1dp"},
                }
            }
        },
    ),
    (
        "05-card-component-only",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.card_mixin",
            "name": "示例5·仅卡片组件混搭包",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "requires": ["scope.component", "shapes.radius", "shapes.stroke"],
            "optional": [],
            "supportedScopes": ["component"],
        },
        {
            "colors": {"card": "#232B3A"},
            "shapes": {"cardRadiusDp": "16dp", "cardStrokeDp": "1.5dp"},
        },
    ),
    (
        "06-adaptive-round-compact",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.adaptive_watch",
            "name": "示例6·圆屏与紧凑屏自适应",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["shapes.radius", "typography.scale"],
            "optional": [],
            "supportedScopes": ["global"],
        },
        {
            "shapes": {"cardRadiusDp": "8dp", "cardStrokeDp": "1dp"},
            "rules": [
                {
                    "id": "round_big_radius",
                    "when": {"shape": "round"},
                    "apply": {"shapes": {"cardRadiusDp": "16dp"}},
                },
                {
                    "id": "compact_screen_tight_title",
                    "when": {"maxWidthDp": 200},
                    "apply": {
                        "typography": {"pageTitleSp": "12sp", "cardTitleSp": "11sp"},
                        "shapes": {"cardRadiusDp": "6dp", "cardStrokeDp": "0dp"},
                    },
                },
                {
                    "id": "low_power_static",
                    "when": {"lowPowerOnly": True},
                    "apply": {"effects": {"glassEnabled": "@off", "ambientGlowEnabled": "@off"}},
                },
            ],
        },
    ),
    (
        "07-with-custom-settings",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.configurable",
            "name": "示例7·带独立设置项主题",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["settings.declarative", "colors.semantic"],
            "optional": ["effects.glass"],
            "supportedScopes": ["global"],
        },
        {
            "colors": {"primary": "#7C5CFF", "secondary": "#38BDF8", "background": "#12101C"},
            "shapes": {"cardRadiusDp": "12dp", "cardStrokeDp": "1dp"},
            "settings": [
                {
                    "id": "section_visual",
                    "title": "外观微调（修改后实时预览生效）",
                    "type": "section",
                    "default": "",
                },
                {
                    "id": "accent_color",
                    "title": "主题强调主色",
                    "type": "color",
                    "default": "#7C5CFF",
                    "bindTarget": "colors.primary",
                },
                {
                    "id": "card_radius",
                    "title": "卡片圆角大小",
                    "type": "slider",
                    "min": 0,
                    "max": 24,
                    "default": 12,
                    "unit": "dp",
                    "bindTarget": "shapes.cardRadiusDp",
                },
                {
                    "id": "card_stroke",
                    "title": "卡片描边粗细",
                    "type": "number",
                    "min": 0,
                    "max": 4,
                    "default": 1,
                    "unit": "dp",
                    "bindTarget": "shapes.cardStrokeDp",
                },
                {
                    "id": "glass_switch",
                    "title": "启用玻璃质感",
                    "type": "switch",
                    "default": "false",
                    "bindTarget": "effects.glassEnabled",
                },
            ],
        },
    ),
    (
        "08-canary-full-audit",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.canary_full_audit",
            "name": "示例8·金丝雀全覆盖诊断",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": [
                "colors.semantic",
                "typography.scale",
                "shapes.radius",
                "shapes.stroke",
                "layout.template",
                "settings.declarative",
                "scope.page",
                "scope.component",
            ],
            "optional": ["effects.glass", "effects.ambient_glow"],
            "supportedScopes": ["global", "page", "region", "component"],
        },
        {
            "colors": {
                "primary": "#FFB703",
                "primaryDark": "#FB8500",
                "primaryLight": "#FFD166",
                "secondary": "#00F5D4",
                "background": "#081C15",
                "surface": "#102A22",
                "card": "#1B4332",
                "textPrimary": "#FFF8DC",
                "textSecondary": "#74C69D",
                "onPrimary": "#1A1200",
                "error": "#FF4D6D",
                "link": "#00F5D4",
            },
            "light": {
                "colors": {
                    "primary": "#5B21B6",
                    "primaryDark": "#4C1D95",
                    "primaryLight": "#8B5CF6",
                    "secondary": "#0284C7",
                    "background": "#E8ECFF",
                    "surface": "#F4F6FF",
                    "card": "#FFFFFF",
                    "textPrimary": "#1E1B4B",
                    "textSecondary": "#6366F1",
                    "onPrimary": "#FFFFFF",
                    "error": "#DC2626",
                    "link": "#0284C7",
                }
            },
            "typography": {
                "pageTitleSp": "15sp",
                "cardTitleSp": "13sp",
                "lineSpacingMultiplier": 1.28,
            },
            "shapes": {
                "cardRadiusDp": "20dp",
                "buttonRadiusDp": "999dp",
                "dialogRadiusDp": "20dp",
                "cardStrokeDp": "2.5dp",
            },
            "effects": {
                "glassEnabled": "@off",
                "backgroundAsset": "assets/backgrounds/canary_grid.png",
            },
            "icons": {
                "canary_badge": "assets/icons/canary_star.svg",
                "btn_more": "assets/icons/canary_star.svg",
                "button_icon": "assets/icons/canary_star.svg",
                "icon_like": "assets/icons/canary_star.svg",
                "icon_fav": "assets/icons/canary_star.svg",
            },
            "cardSvg": {
                "asset": "assets/icons/canary_card_corner.svg",
                "gravity": "top_end",
                "sizeDp": 30,
                "alpha": 0.42,
                "tint": "primary",
            },
            "pages": {
                "video.detail": {
                    "template": "compact",
                    "colors": {
                        "primary": "#FF2E93",
                        "background": "#1E0B1A",
                        "card": "#33122C",
                    },
                    "shapes": {"cardRadiusDp": "16dp", "cardStrokeDp": "2dp"},
                    "cardSvg": {
                        "asset": "assets/icons/canary_card_corner.svg",
                        "gravity": "bottom_end",
                        "sizeDp": 32,
                        "alpha": 0.55,
                        "tint": "#FF2E93",
                    },
                },
                "downloads.list": {
                    "template": "compact",
                    "hiddenComponents": ["topbar_clock"],
                    "colors": {
                        "primary": "#00E5FF",
                        "background": "#061B24",
                        "card": "#0D2F3F",
                    },
                    "shapes": {"cardRadiusDp": "18dp", "cardStrokeDp": "2dp"},
                    "cardSvg": {
                        "asset": "assets/icons/canary_card_corner.svg",
                        "gravity": "top_end",
                        "sizeDp": 32,
                        "alpha": 0.55,
                        "tint": "#00E5FF",
                    },
                },
            },
            "rules": [
                {
                    "id": "canary_round_watch",
                    "when": {"shape": "round"},
                    "apply": {"shapes": {"cardRadiusDp": "22dp"}},
                },
                {
                    "id": "canary_tiny_watch",
                    "when": {"maxWidthDp": 200},
                    "apply": {"shapes": {"cardRadiusDp": "12dp", "cardStrokeDp": "1.5dp"}},
                },
                {
                    "id": "canary_low_power",
                    "when": {"lowPowerOnly": True},
                    "apply": {"effects": {"glassEnabled": "@off", "ambientGlowEnabled": "@off"}},
                },
            ],
            "settings": [
                {
                    "id": "sec_colors",
                    "title": "诊断配色（实时改色排查未覆盖区域）",
                    "type": "section",
                    "default": "",
                },
                {
                    "id": "canary_primary",
                    "title": "强调主色（默认琥珀金）",
                    "type": "color",
                    "default": "#FFB703",
                    "bindTarget": "colors.primary",
                },
                {
                    "id": "canary_bg",
                    "title": "窗口底色（默认深祖母绿）",
                    "type": "color",
                    "default": "#081C15",
                    "bindTarget": "colors.background",
                },
                {
                    "id": "canary_card",
                    "title": "卡片底色（默认翠绿）",
                    "type": "color",
                    "default": "#1B4332",
                    "bindTarget": "colors.card",
                },
                {
                    "id": "sec_shape",
                    "title": "极端几何与排版（排查方角/行距漏网控件）",
                    "type": "section",
                    "default": "",
                },
                {
                    "id": "canary_radius",
                    "title": "卡片圆角（默认 20dp）",
                    "type": "slider",
                    "min": 0,
                    "max": 24,
                    "default": 20,
                    "unit": "dp",
                    "bindTarget": "shapes.cardRadiusDp",
                },
                {
                    "id": "canary_stroke",
                    "title": "卡片描边（默认 2.5dp）",
                    "type": "number",
                    "min": 0,
                    "max": 4,
                    "default": 2.5,
                    "unit": "dp",
                    "bindTarget": "shapes.cardStrokeDp",
                },
                {
                    "id": "canary_spacing",
                    "title": "正文行距倍数（默认 1.28）",
                    "type": "slider",
                    "min": 0.85,
                    "max": 1.5,
                    "default": 1.28,
                    "unit": "x",
                    "bindTarget": "typography.lineSpacingMultiplier",
                },
                {
                    "id": "canary_bg_asset",
                    "title": "包内网格背景图（切默认可看纯色底）",
                    "type": "image",
                    "options": ["assets/backgrounds/canary_grid.png"],
                    "default": "assets/backgrounds/canary_grid.png",
                    "bindTarget": "effects.backgroundAsset",
                },
                {
                    "id": "canary_glass",
                    "title": "叠加玻璃质感",
                    "type": "switch",
                    "default": "false",
                    "bindTarget": "effects.glassEnabled",
                },
            ],
        },
    ),
]


EXTRA_EXAMPLE_ASSETS = {
    "08-canary-full-audit": {
        "assets/backgrounds/canary_grid.png": _generate_canary_grid_png,
        "assets/icons/canary_star.png": _generate_canary_star_icon_png,
        "assets/icons/canary_star.svg": _generate_canary_star_svg,
        "assets/icons/canary_card_corner.svg": _generate_canary_card_corner_svg,
    }
}


def build_all_examples(out_dir=DEFAULT_OUT):
    out = Path(out_dir)
    src_root = out / "src"
    pkg_root = out / "packages"
    src_root.mkdir(parents=True, exist_ok=True)
    pkg_root.mkdir(parents=True, exist_ok=True)
    summary = []
    for slug, manifest, theme in EXAMPLE_SPECS:
        d = src_root / slug
        d.mkdir(parents=True, exist_ok=True)
        (d / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
        (d / "theme.json").write_text(json.dumps(theme, ensure_ascii=False, indent=2), encoding="utf-8")
        for rel_asset, gen_fn in EXTRA_EXAMPLE_ASSETS.get(slug, {}).items():
            target = d / rel_asset
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(gen_fn())
        pkg = pkg_root / f"{slug}.rebtheme"
        res = theme_pack.pack_directory(d, pkg)
        summary.append(dict(slug=slug, id=res["manifest"]["id"], file=str(pkg), ok=res["ok"]))
    return summary


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", default=str(DEFAULT_OUT))
    args = parser.parse_args()
    summary = build_all_examples(args.out)
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
