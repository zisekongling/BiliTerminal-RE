"""由宿主列表提供事件与固定动作；配置不能包含私有数据、反射、可执行表达式。"""
CAPABILITY = "page.scroll_overlay_v1"
PAGES = ("home.recommend", "dynamic.feed", "user.history", "favorite.videos", "favorite.folders",
         "home.watch_later", "home.follow", "home.live", "home.hotsearch", "downloads.list")
ACTIONS = ("menu", "refresh", "top")
FIELDS = {"actions", "status", "hideWhileScrolling", "idleCollapseMs", "endPaddingDp", "cardDepth", "excludePages"}


def validate_scroll_overlay(theme, requires):
    if "scrollOverlay" not in theme:
        return []
    o = theme["scrollOverlay"]
    errors = []
    if not isinstance(requires, list) or CAPABILITY not in requires:
        errors.append(f"scrollOverlay 须声明 requires: {CAPABILITY}")
    if not isinstance(o, dict):
        return errors + ["scrollOverlay 必须是对象"]
    if o.keys() - FIELDS:
        errors.append("scrollOverlay 含未知字段")
    for key, allowed in (("actions", ACTIONS), ("excludePages", PAGES)):
        if key not in o:
            continue
        val = o[key]
        if (not isinstance(val, list) or len(val) > len(allowed)
                or not all(isinstance(item, str) and item in allowed for item in val)
                or len(val) != len(set(val))):
            errors.append(f"scrollOverlay.{key} 含未知项或重复项")
    if o.get("status", "clockBattery") not in ("off", "clock", "clockBattery"):
        errors.append("scrollOverlay.status 未知")
    for key in ("cardDepth", "hideWhileScrolling"):
        if key in o and type(o[key]) is not bool:
            errors.append(f"scrollOverlay.{key} 必须是真假值")
    for key, low, high in (("idleCollapseMs", 1000, 10000), ("endPaddingDp", 0, 80)):
        num = o.get(key, 0)
        if type(num) is not int or not (num == 0 or low <= num <= high):
            errors.append(f"scrollOverlay.{key} 超限或类型错误")
    return errors
