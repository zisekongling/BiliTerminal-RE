"""圆屏快捷手势：引用主题自己的专属设置，宿主只执行固定的本机导航。"""
import math

CAPABILITY = "navigation.corner_shortcuts_v1"
OFF = "@shortcut/off"
ACTIONS = frozenset({OFF, "@shortcut/menu", "@shortcut/favorites", "@shortcut/watch_later", "@shortcut/history"})


def validate_corner_shortcuts(theme, manifest):
    if "cornerShortcuts" not in theme:
        return []
    spec = theme["cornerShortcuts"]
    if not isinstance(spec, dict) or not set(spec) <= {"upperRight", "lowerRight", "distanceDp"} or not all(
        isinstance(v, str) and v.strip() for v in spec.values()
    ):
        return ["cornerShortcuts 仅允许 upperRight、lowerRight、distanceDp 设置项 ID"]
    errors = []
    if not isinstance(manifest.get("requires"), list) or CAPABILITY not in manifest["requires"]:
        errors.append(f"cornerShortcuts 需要 requires: {CAPABILITY}")
    ids = [spec[k] for k in ("upperRight", "lowerRight") if k in spec]
    if not ids or len(set(ids)) != len(ids):
        errors.append("至少绑定一处角落；两处必须使用独立设置")
    settings = theme.get("settings")
    settings = settings if isinstance(settings, list) else []

    def get(key):
        found = [s for s in settings if isinstance(s, dict) and s.get("id") == key]
        return found[0] if len(found) == 1 else {}

    for key in ids:
        s = get(key)
        choices = s.get("options")
        if (s.get("type") != "single_choice" or s.get("default") != OFF or s.get("bindTarget") is not None
                or not isinstance(choices, list) or not 2 <= len(choices) <= len(ACTIONS)
                or not all(isinstance(v, str) and v in ACTIONS for v in choices)
                or OFF not in choices or len(set(choices)) != len(choices)):
            errors.append(f"角落 {key} 需要默认关闭的独立 single_choice，且仅限 @shortcut 白名单选项")
    if "distanceDp" in spec:
        s = get(spec["distanceDp"])
        lo, hi, dv = (s.get(k) for k in ("min", "max", "default"))
        if (s.get("type") != "slider" or s.get("bindTarget") is not None
                or not all(type(n) in (int, float) and -1e6 < n < 1e6 and math.isfinite(n) for n in (lo, hi, dv))
                or not 20 <= lo < hi <= 64 or not lo <= dv <= hi):
            errors.append("触发距离需要独立 slider：20 ≤ min < max ≤ 64 dp，默认值须在范围内")
    return errors
