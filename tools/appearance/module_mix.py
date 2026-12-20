"""宿主固定模块，不接受其他包名、资产路径或用户选择作为包清单字段。"""

# 与 Kotlin 包解码器中实际可声明的颜色字段相同，不以未知键或空值伪造可用模块。
COLOR_KEYS = frozenset((
    "primary", "primaryDark", "primaryLight", "secondary", "surface", "surfaceContainerHigh",
    "surfaceContainerHighest", "card", "background", "textPrimary", "textSecondary", "textTertiary",
    "onPrimary", "onSurface", "error", "warning", "success", "outlineVariant", "link",
))

SLOTS = ("player", "menu", "palette")


def validate_module_exports(manifest, theme):
    if "moduleExports" not in manifest:
        return []
    slots = manifest["moduleExports"]
    if not isinstance(slots, list) or any(not isinstance(s, str) or s not in SLOTS for s in slots):
        return ["moduleExports 必须是已知模块组成的字符串数组"]
    if len(slots) != len(set(slots)):
        return ["moduleExports 不能重复"]
    layouts = theme.get("layouts")
    layouts = layouts if isinstance(layouts, dict) else {}
    light = theme.get("light")
    colors = [theme.get("colors"), light.get("colors") if isinstance(light, dict) else None]
    native = theme.get("nativeModules")
    four_scene_donor = (isinstance(native, dict) and isinstance(native.get("player.controls_v2"), dict)
                        and all("player.controls." + scene in layouts for scene in ("normal", "more", "locked", "fullscreen")))
    has_payload = {
        "player": "player.hud" in layouts or four_scene_donor,
        "menu": "menu.surface" in layouts,
        "palette": any(isinstance(c, dict) and any(c.get(k) is not None for k in COLOR_KEYS) for c in colors),
    }
    return [f"未提供对应内容的模块：{s}" for s in slots if not has_payload[s]]
