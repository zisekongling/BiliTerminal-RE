"""应用内前台提示样式：纯数据白名单，不提供通知订阅。"""
import re

CAPABILITY = "notice.presentation_v1"
SHAKE = "notice.shake_dismiss_v1"
FIELD = "noticePresentation"


def validate_notice(manifest, theme):
    required = manifest.get("requires", [])
    has_capability = isinstance(required, list) and CAPABILITY in required
    optional = manifest.get("optional", [])
    shake = (isinstance(required, list) and SHAKE in required) or (isinstance(optional, list) and SHAKE in optional)
    if shake and not has_capability:
        return [f"{SHAKE} 需要 manifest.requires 声明 {CAPABILITY}"]
    if FIELD not in theme:
        return [f"{CAPABILITY} 必须声明 theme.{FIELD}"] if has_capability else []
    errors = [] if has_capability else [f"theme.{FIELD} 缺少 manifest.requires 能力： {CAPABILITY}"]
    spec = theme[FIELD]
    if not isinstance(spec, dict):
        return errors + [f"{FIELD} 必须是对象"]
    if set(spec) - {"form", "edge", "timing", "background", "unreadHint"}:
        errors.append(f"{FIELD}: 不支持的字段")
    for key, allowed, default in (("form", ("banner", "capsule"), None), ("edge", ("top", "bottom"), "bottom"),
                                  ("timing", ("host", "reading"), "host")):
        if spec.get(key, default) not in allowed:
            errors.append(f"{FIELD}.{key}: 取值不受支持")
    color = spec.get("background", "#27272A")
    if not isinstance(color, str) or not re.fullmatch(r"#[0-9a-fA-F]{6}", color):
        errors.append(f"{FIELD}.background 必须是不透明的 #RRGGBB 颜色")
    if not isinstance(spec.get("unreadHint", False), bool):
        errors.append(f"{FIELD}.unreadHint 必须是布尔值")
    return errors
