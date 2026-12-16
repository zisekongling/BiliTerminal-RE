"""生成并校验 P6 规定的 7 套真实示例 `.rebtheme` 主题包（零第三方依赖）。"""
import argparse
import json
from pathlib import Path

import theme_pack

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
]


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
