"""P3 单一数据源与生产源码双向一致性守门校验：核对 themes_source.json 与 ColorScheme.kt / themes_glass.xml / SettingGroupActivity.kt。"""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE_JSON = Path(__file__).resolve().parent / "themes_source.json"
COLOR_SCHEME_KT = ROOT / "app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/ColorScheme.kt"
THEMES_GLASS_XML = ROOT / "app/src/main/res/values/themes_glass.xml"
SETTING_GROUP_KT = ROOT / "app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt"

KEY_TO_KOTLIN_OBJECT = {
    "theme_classic_terminal": "ClassicTerminal",
    "theme_bilibili_pink": "BilibiliPink",
    "theme_zhihu_blue": "ZhihuBlue",
    "theme_iqiyi_green": "IQIYIGreen",
    "theme_purple_fantasy": "PurpleFantasy",
    "theme_rainbow_fantasy": "RainbowFantasy",
    "theme_classic_gray": "ClassicGray",
}


def extract_kotlin_dark_colors(kt_text, obj_name):
    match = re.search(rf"object\s+{obj_name}\s*:\s*ThemeColors\((.*?)\n\s*\)", kt_text, re.S)
    if not match:
        raise ValueError(f"ColorScheme.kt 找不到 {obj_name}")
    block = match[1]
    out = {}
    for field, hex_val in re.findall(r"(\w+)\s*=\s*0x([0-9A-Fa-f]{8})\.toInt\(\)", block):
        out[field] = "#" + hex_val.upper()
    return out


def extract_kotlin_light_colors(kt_text, obj_name):
    match = re.search(rf"{obj_name}\s+to\s+LightPalette\((.*?)\n\s*\)", kt_text, re.S)
    if not match:
        raise ValueError(f"ColorScheme.kt LIGHT_PALETTES 找不到 {obj_name}")
    block = match[1]
    out = {}
    for field, hex_val in re.findall(r"(\w+)\s*=\s*0x([0-9A-Fa-f]{8})\.toInt\(\)", block):
        out[field] = "#" + hex_val.upper()
    return out


def verify_single_source():
    """返回差异列表；空列表表示 themes_source.json 与生产 7 套配色、玻璃覆盖层与设置选项完全对齐。"""
    data = json.loads(SOURCE_JSON.read_text(encoding="utf-8"))
    kt_text = COLOR_SCHEME_KT.read_text(encoding="utf-8")
    glass_xml = THEMES_GLASS_XML.read_text(encoding="utf-8")
    setting_kt = SETTING_GROUP_KT.read_text(encoding="utf-8")

    diffs = []
    schemes = data["schemes"]

    # 1. 核对配色数量与设置选项键名对齐
    source_keys = {s["legacyKey"] for s in schemes}
    const_map = dict(re.findall(r'const val (THEME_\w+) = "([^"]+)"', kt_text))
    opt_match = re.search(r"Options\.THEME -> listOf\(.*?\) to listOf\((.*?)\)", setting_kt, re.S)
    if not opt_match:
        diffs.append("SettingGroupActivity.kt 缺少 Options.THEME 声明")
    else:
        opt_keys = {const_map[n.strip().split(".")[-1]] for n in opt_match[1].split(",") if n.strip()}
        if opt_keys != source_keys:
            diffs.append(f"设置选项与单一数据源不一致：settings={sorted(opt_keys)} vs source={sorted(source_keys)}")

    # 2. 逐套核对 10 项暗色字段与玻璃覆盖层存在性
    field_map = {
        "primary": "PRIMARY",
        "primaryDark": "PRIMARY_DARK",
        "primaryLight": "PRIMARY_LIGHT",
        "secondary": "SECONDARY",
        "background": "BACKGROUND",
        "surface": "SURFACE",
        "card": "CARD",
        "textPrimary": "TEXT_PRIMARY",
        "textSecondary": "TEXT_SECONDARY",
        "textTertiary": "TEXT_TERTIARY",
    }
    for sc in schemes:
        legacy_key = sc["legacyKey"]
        obj_name = KEY_TO_KOTLIN_OBJECT.get(legacy_key)
        if not obj_name:
            diffs.append(f"未映射的 Kotlin 色表对象：{legacy_key}")
            continue
        kt_colors = extract_kotlin_dark_colors(kt_text, obj_name)
        for src_k, kt_k in field_map.items():
            src_v = sc["dark"][src_k].upper()
            kt_v = kt_colors.get(kt_k)
            if kt_v != src_v:
                diffs.append(f"{legacy_key}.dark.{src_k} 漂移：source={src_v} vs ColorScheme.{obj_name}.{kt_k}={kt_v}")

        # 3. 逐套核对 8 项亮色字段与 ColorScheme.LIGHT_PALETTES 一致
        kt_light = extract_kotlin_light_colors(kt_text, obj_name)
        for light_k in ("primary", "primaryDark", "primaryLight", "secondary",
                        "textPrimary", "textSecondary", "textTertiary", "link"):
            src_lv = sc["light"][light_k].upper()
            kt_lv = kt_light.get(light_k)
            if kt_lv != src_lv:
                diffs.append(f"{legacy_key}.light.{light_k} 漂移：source={src_lv} vs LightPalette({obj_name}).{light_k}={kt_lv}")

        suffix = sc["glassSuffix"]
        for style_name in (
            f"GlassOverlay.{suffix}",
            f"GlassPresetOverlay.{suffix}.Steady",
            f"GlassPresetOverlay.{suffix}.Crystal",
        ):
            if f'name="{style_name}"' not in glass_xml:
                diffs.append(f"themes_glass.xml 缺少 {style_name}")

    return diffs


def main():
    diffs = verify_single_source()
    if diffs:
        for d in diffs:
            print("DIFF:", d)
        raise SystemExit(1)
    print("OK: themes_source.json 与 ColorScheme.kt / themes_glass.xml / SettingGroupActivity.kt 7 套核心色值与覆盖层完全同步")


if __name__ == "__main__":
    main()
