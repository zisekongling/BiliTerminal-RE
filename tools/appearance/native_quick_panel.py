"""navigation.quick_panel_v1：右角快捷面板只允许宿主登记的安全目的地。"""
import re

ACTIONS = ("@shortcut/menu", "@shortcut/favorites", "@shortcut/watch_later", "@shortcut/history")
_INTS = {"distanceDp": (20, 64), "safeInsetDp": (0, 24), "slotStepDeg": (14, 30), "labelSizeSp": (10, 20)}
_FLAGS = {"labels", "edgeFade", "crownScroll"}
_FIELDS = {"enabledSetting", "corner", "actions", *_INTS, *_FLAGS}


def validate(obj):
    """只检查模块本身；不接受隐式转换（例如 1 不是 true）。"""
    if not isinstance(obj, dict) or set(obj) - _FIELDS:
        raise ValueError("快捷面板必须为对象，且只能使用已登记字段")
    name = obj.get("enabledSetting")
    if not isinstance(name, str) or not re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", name):
        raise ValueError("快捷面板必须引用本主题的独立开关")
    if obj.get("corner", "upperRight") not in ("upperRight", "lowerRight", "both"):
        raise ValueError("快捷面板角落无效")
    if "actions" in obj:
        act = obj["actions"]
        if (not isinstance(act, list) or not 1 <= len(act) <= len(ACTIONS)
                or any(not isinstance(a, str) or a not in ACTIONS for a in act) or len(set(act)) != len(act)):
            raise ValueError("快捷面板需有 1–4 个不重复的宿主安全动作")
    for k, (lo, hi) in _INTS.items():
        if k in obj and (type(obj[k]) is not int or not lo <= obj[k] <= hi):
            raise ValueError(f"快捷面板 {k} 必须为 {lo}–{hi} 间的整数")
    for k in _FLAGS:
        if k in obj and type(obj[k]) is not bool:
            raise ValueError(f"快捷面板 {k} 必须为布尔值")


def validate_settings(obj, settings):
    """开关只使用声明模块的包内命名空间，不接到宿主全局偏好。"""
    validate(obj)
    found = [s for s in settings if isinstance(s, dict) and s.get("id") == obj["enabledSetting"]] if isinstance(settings, list) else []
    if len(found) == 1:
        item = found[0]
        if (item.get("type") == "switch" and (item.get("default") is False or item.get("default") == "false")
                and item.get("bindTarget") is None):
            return
    raise ValueError("快捷面板需引用本主题无绑定、默认关闭的 switch：" + obj["enabledSetting"])
