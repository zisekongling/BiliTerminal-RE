"""P3 单一数据源配色资源生成器：从 themes_source.json 幂等生成暗/亮/玻璃/弹窗/窗口主题 XML 与 Kotlin 索引。"""
import argparse
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_SOURCE = Path(__file__).resolve().parent / "themes_source.json"
DEFAULT_OUT = ROOT / "outputs/theme-audit/generated-themes"

OLD_PAPER_LAB = {
    "bg": (89.5, 1.4, 9.5),
    "surface": (94.0, 1.0, 7.5),
    "card": (97.2, 0.6, 5.5),
    "card2": (95.0, 0.9, 7.0),
    "border": (86.0, 1.2, 8.0),
    "divider": (89.0, 1.0, 7.5),
}


def lab_to_rgb(l_val, a_val, b_val):
    fy = (l_val + 16.0) / 116.0
    fx = fy + a_val / 500.0
    fz = fy - b_val / 200.0

    def finv(t):
        return t ** 3 if t ** 3 > 0.008856 else (t - 16.0 / 116.0) / 7.787

    x = 0.95047 * finv(fx)
    y = 1.00000 * finv(fy)
    z = 1.08883 * finv(fz)
    lin = (
        3.2406 * x - 1.5372 * y - 0.4986 * z,
        -0.9689 * x + 1.8758 * y + 0.0415 * z,
        0.0557 * x - 0.2040 * y + 1.0570 * z,
    )

    def gam(v):
        v = max(0.0, min(1.0, v))
        v = 12.92 * v if v <= 0.0031308 else 1.055 * (v ** (1.0 / 2.4)) - 0.055
        return round(v * 255)

    r, g, b = (gam(v) for v in lin)
    return (r << 16) | (g << 8) | b


def with_alpha(hex_color, alpha_byte):
    rgb = int(hex_color.lstrip("#")[-6:], 16)
    return f"#{alpha_byte:02X}{rgb:06X}"


def derive_light_surfaces(scheme, cream_lab, tint_scale):
    out = {}
    if scheme.get("isOldPaper"):
        for layer, lab in OLD_PAPER_LAB.items():
            out[layer] = f"#FF{lab_to_rgb(*lab):06X}"
        out["card"] = with_alpha(out["card"], 0xCC)
        return out
    da, db = scheme.get("tintLab", [0.0, 0.0])
    for layer, (l_v, a_v, b_v) in cream_lab.items():
        s = tint_scale[layer]
        out[layer] = f"#FF{lab_to_rgb(l_v, a_v + da * s, b_v + db * s):06X}"
    return out


def derive_glass_palette(scheme):
    primary = scheme["dark"]["primary"]
    card = scheme["dark"]["card"]
    return {
        "card": with_alpha(card, 0xC8),
        "stroke": with_alpha(primary, 0x44),
        "btn_bg": with_alpha(primary, 0x38),
        "btn_bg_fill": with_alpha(primary, 0x48),
        "btn_stroke": with_alpha(primary, 0x7A),
        "btn_text": scheme["dark"]["textPrimary"],
        "ripple": with_alpha(primary, 0x33),
    }


def generate_artifacts(source_data):
    """返回 {相对文件名: 文件内容字符串}，确保顺序确定、两次生成零差异。"""
    cream_lab = source_data["creamLab"]
    tint_scale = source_data["tintScale"]
    schemes = source_data["schemes"]

    dark_colors = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- 由 tools/appearance/gen_themes.py 自动生成，请勿手改 -->", "<resources>"]
    light_colors = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- 亮色覆盖（CIELAB 暖米白自动推导，请勿手改） -->", "<resources>"]
    glass_colors = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- 玻璃材质色板（单一数据源派生，请勿手改） -->", "<resources>"]
    themes_xml = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- 主题、禁右滑窗口、弹窗、玻璃覆盖层与经典调色板（自动生成） -->", "<resources>"]

    kotlin_lines = [
        "package com.RobinNotBad.BiliClient.ui.appearance.theme",
        "",
        "/** 由 tools/appearance/gen_themes.py 从 themes_source.json 自动生成的配色索引。 */",
        "object GeneratedSchemeIndex {",
        "    data class Entry(",
        "        val id: String,",
        "        val legacyKey: String,",
        "        val displayName: String,",
        "        val xmlPrefix: String,",
        "        val glassSuffix: String",
        "    )",
        "",
        "    val ENTRIES: List<Entry> = listOf(",
    ]

    for idx, sc in enumerate(schemes):
        prefix = sc["xmlPrefix"]
        suffix = sc["glassSuffix"]
        dark = sc["dark"]
        light_in = sc.get("light", dark)
        light_surf = derive_light_surfaces(sc, cream_lab, tint_scale)
        glass = derive_glass_palette(sc)

        dark_colors.append(f"    <!-- {sc['displayName']} -->")
        for key, val in sorted(dark.items()):
            dark_colors.append(f'    <color name="gen_{prefix}_{key}">{val}</color>')

        light_colors.append(f"    <!-- {sc['displayName']}（亮色） -->")
        merged_light = dict(light_in)
        merged_light.update(
            background=light_surf["bg"],
            surface=light_surf["surface"],
            card=light_surf["card"],
            cardSecondary=light_surf["card2"],
            border=light_surf["border"],
            divider=light_surf["divider"],
        )
        for key, val in sorted(merged_light.items()):
            light_colors.append(f'    <color name="gen_{prefix}_{key}">{val}</color>')

        glass_colors.append(f"    <!-- {sc['displayName']}（玻璃） -->")
        for key, val in sorted(glass.items()):
            glass_colors.append(f'    <color name="gen_glass_{key}_{prefix}">{val}</color>')

        # 主题族：主主题 + NoSwipe + 弹窗 Overlay + 玻璃 Overlay + 玻璃两档预设 + 经典调色板
        themes_xml.extend([
            f"    <!-- ===== {sc['displayName']} ({sc['legacyKey']}) ===== -->",
            f'    <style name="ThemeOverlay.Gen.{suffix}.Dialog" parent="ThemeOverlay.ReBili.TextDefaults">',
            f'        <item name="colorSurface">@color/gen_{prefix}_surface</item>',
            f'        <item name="colorOnSurface">@color/gen_{prefix}_textPrimary</item>',
            f'        <item name="colorError">@color/error</item>',
            "    </style>",
            f'    <style name="Theme.Gen.{suffix}" parent="Base.Theme.BiliTerminal">',
            f'        <item name="colorPrimary">@color/gen_{prefix}_primary</item>',
            f'        <item name="colorSecondary">@color/gen_{prefix}_secondary</item>',
            f'        <item name="colorSurface">@color/gen_{prefix}_surface</item>',
            f'        <item name="colorOnSurface">@color/gen_{prefix}_textPrimary</item>',
            f'        <item name="alertDialogTheme">@style/ThemeOverlay.Gen.{suffix}.Dialog</item>',
            "    </style>",
            f'    <style name="Theme.Gen.{suffix}.NoSwipe" parent="Theme.Gen.{suffix}">',
            '        <item name="android:windowIsTranslucent">false</item>',
            "    </style>",
            f'    <style name="GlassOverlay.Gen.{suffix}" parent="">',
            f'        <item name="choiceCardColor">@color/gen_glass_card_{prefix}</item>',
            f'        <item name="actionCardColor">@color/gen_glass_btn_bg_fill_{prefix}</item>',
            f'        <item name="actionCardStroke">@color/gen_glass_btn_stroke_{prefix}</item>',
            '        <item name="secondaryButtonTint">@color/glass_btn_secondary</item>',
            "    </style>",
            f'    <style name="GlassPresetOverlay.Gen.{suffix}.Steady" parent="GlassOverlay.Gen.{suffix}" />',
            f'    <style name="GlassPresetOverlay.Gen.{suffix}.Crystal" parent="GlassOverlay.Gen.{suffix}" />',
        ])

        comma = "," if idx + 1 < len(schemes) else ""
        kotlin_lines.append(
            f'        Entry("{sc["id"]}", "{sc["legacyKey"]}", "{sc["displayName"]}", "{prefix}", "{suffix}"){comma}'
        )

    dark_colors.append("</resources>\n")
    light_colors.append("</resources>\n")
    glass_colors.append("</resources>\n")
    themes_xml.append("</resources>\n")
    kotlin_lines.extend(["    )", "}", ""])

    return {
        "res/values/colors_generated.xml": "\n".join(dark_colors),
        "res/values-notnight/colors_light_generated.xml": "\n".join(light_colors),
        "res/values/colors_glass_generated.xml": "\n".join(glass_colors),
        "res/values/themes_generated.xml": "\n".join(themes_xml),
        "kotlin/GeneratedSchemeIndex.kt": "\n".join(kotlin_lines),
    }


def write_and_hash(source_data, out_dir):
    out = Path(out_dir)
    artifacts = generate_artifacts(source_data)
    hashes = {}
    for rel, content in sorted(artifacts.items()):
        target = out / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        raw = content.encode("utf-8")
        target.write_bytes(raw)
        hashes[rel] = hashlib.sha256(raw).hexdigest()
    return hashes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", default=str(DEFAULT_SOURCE))
    parser.add_argument("--out", default=str(DEFAULT_OUT))
    parser.add_argument("--verify-idempotent", action="store_true")
    args = parser.parse_args()
    data = json.loads(Path(args.source).read_text(encoding="utf-8"))
    h1 = write_and_hash(data, args.out)
    if args.verify_idempotent:
        h2 = write_and_hash(data, args.out)
        if h1 != h2:
            raise SystemExit("幂等校验失败：两次生成产物哈希不一致")
    print(json.dumps(dict(schemes=len(data["schemes"]), matrixSize=len(data["schemes"]) * 24, files=h1),
                     ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
