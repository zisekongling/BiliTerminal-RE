"""player.hud_v1: additional checks on the bounded layout walk. No evaluation of expressions."""
import math
import re

HUD_TARGET = "player.hud"
HUD_CAPABILITY = "player.hud_v1"
HUD_ACTIONS = frozenset("@player/" + a for a in (
    "toggle", "back", "seek_back", "seek_forward", "more", "lock", "quality", "danmaku",
    "speed", "volume_down", "volume_up", "loop",
))
HUD_TEXT = frozenset("player." + b for b in (
    "elapsed", "duration", "remaining", "playLabel", "clock", "battery", "title", "actionLabel",
))


def validate_hud_layout(doc, target, capabilities, settings=None):
    """Check binding target against the manifest's *required* caps. Safe for malformed documents."""
    if not isinstance(doc, dict):
        return ["布局必须为对象"]
    hud = target == HUD_TARGET
    errors = []
    if hud and (doc.get("target") != HUD_TARGET or doc.get("dslVersion", 2) != 2):
        errors.append("player.hud 需要 target=player.hud、dslVersion=2")
    if not hud and doc.get("target") == HUD_TARGET:
        errors.append("player.hud 不得映射到其他页面")
    if hud and HUD_CAPABILITY not in capabilities:
        errors.append("player.hud 缺少 requires: player.hud_v1")
    defs = {s['id']: s for s in settings or [] if isinstance(s, dict) and isinstance(s.get('id'), str)}
    seen = 0
    required = [set(), set()]

    def walk(node, path, depth, states):
        nonlocal seen
        seen += 1
        if seen > 80 or depth > 12 or not isinstance(node, dict):
            return  # Base layout validator emits these errors.
        kind = str(node.get('type', '')).strip().lower()
        action, bind = node.get("action"), node.get("bind")
        for key, low, high in (("startDeg", -360, 360), ("sweepDeg", -360, 360), ("radiusFraction", 0, 1)):
            if key in node and not (type(node[key]) in (int, float) and low <= node[key] <= high and math.isfinite(node[key])):
                errors.append(f"{path}.{key}: 非法角度或半径")
        alpha = node.get("alpha", 1)
        try:
            visible = float(alpha) > 0
        except (ValueError, TypeError, OverflowError):
            visible = True  # host defaults invalid alpha to 1
        states = {i for i in states if "visibleSetting" not in node and visible and
                  node.get("visibleWhen") in (None, ("collapsed", "expanded")[i])}
        if hud and "actionSetting" not in node and isinstance(action, str):
            for i in states:
                required[i].add(action)
        fields = ("visibleWhen", "actionSetting", "visibleSetting", "orderSetting", "gesture")
        if not hud:
            if kind == "seek" or str(action).startswith("@player/") or str(bind).startswith("player.") or any(k in node for k in fields):
                errors.append(f"{path}: 播放器能力只允许在 player.hud")
        else:
            if node.get("children") and kind not in ("column", "row", "stack", "grid", "radial", "card"):
                errors.append(f"{path}: 叶节点不渲染 children")
            if kind == "slot" or (action is not None and (not isinstance(action, str) or action not in HUD_ACTIONS)):
                errors.append(f"{path}: HUD 不允许槽位或未授权动作")
            if bind is not None and (not isinstance(bind, str) or bind not in HUD_TEXT or kind not in ("text", "button") or
                    (kind == "button" and node.get("svgAsset"))):
                errors.append(f"{path}: HUD 文本绑定不合法")
            if "visibleWhen" in node and node["visibleWhen"] not in ("expanded", "collapsed"):
                errors.append(f"{path}: 非法 visibleWhen")
            if kind == "seek" and (node.get("children") or action is not None or "actionSetting" in node):
                errors.append(f"{path}: seek 是独立交互控件")
            if "gesture" in node and not (node["gesture"] == "dialSeek" and kind == "button" and
                    action == "@player/toggle" and "actionSetting" not in node):
                errors.append(f"{path}: dialSeek 仅支持固定播放按钮")
            for k, types in (("actionSetting", ("single_choice",)), ("visibleSetting", ("switch",)), ("orderSetting", ("number", "slider"))):
                if k not in node:
                    continue
                ref = node[k]
                if not isinstance(ref, str) or not re.fullmatch(r"[a-z][a-z0-9_]{0,63}", ref):
                    errors.append(f"{path}.{k}: 设置键非法")
                    continue
                if settings is not None:
                    d = defs.get(ref, {})
                    opts = d.get('options', [])
                    if d.get('type') not in types or (k == "actionSetting" and (not isinstance(opts, list) or not opts or
                            not isinstance(d.get('default'), str) or d['default'] not in HUD_ACTIONS or any(not isinstance(o, str) or o not in HUD_ACTIONS for o in opts))):
                        errors.append(f"{path}.{k}: 缺少匹配的设置或动作白名单")
        children = node.get("children", [])
        if isinstance(children, list) and len(children) <= 32:
            for i, ch in enumerate(children):
                if seen > 80:
                    break
                walk(ch, f"{path}.children[{i}]", depth + 1, states)
    walk(doc.get("root", doc), "root", 1, {0, 1})
    if hud and any(not {"@player/back", "@player/toggle"} <= actions for actions in required):
        errors.append("HUD 收起与展开态均须保留固定返回、播放按钮")
    return errors
