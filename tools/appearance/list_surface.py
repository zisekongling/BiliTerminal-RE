"""宿主列表页面布局：结构可以调换，原生标题、工具、列表、页脚必须全部保留。"""
import re

PREFIX = "list.surface."
EXTENSION_ID = re.compile(r"ext\.[a-z][a-z0-9_]{0,31}\.[a-z][a-z0-9_]{0,47}")
CAPABILITY = "list.surface_v1"
PAGES = ("home.recommend", "dynamic.feed", "favorite.folders", "favorite.videos", "user.history",
        "home.live", "home.hotsearch", "home.follow", "home.watch_later")
REGIONS = ("header", "tools", "body", "footer")
STATES = ("loading", "empty", "error")
COLORS = ("$primary", "$secondary", "$background", "$surface", "$card")


def validate_list_surface(doc, target, requires):
    if not isinstance(doc, dict):
        return ["列表布局必须是对象"] if target.startswith(PREFIX) else []
    actual = doc.get("target")
    if not target.startswith(PREFIX) and not (isinstance(actual, str) and actual.startswith(PREFIX)):
        return []
    name = target[len(PREFIX):] if target.startswith(PREFIX) else ""
    if (name not in PAGES and not EXTENSION_ID.fullmatch(name)) or actual != target or CAPABILITY not in requires:
        return [f"{target}: 不支持该页面、映射不一致或未声明 {CAPABILITY}"]

    def fields(obj, names):
        if not isinstance(obj, dict) or not obj.keys() <= set(names):
            raise ValueError("含未知字段或对象类型错误")

    def bounded(obj, key, lo, hi):
        if key in obj and (type(obj[key]) not in (int, float) or not lo <= obj[key] <= hi):
            raise ValueError(f"{key} 数值越界")

    def bg(obj):
        if "bg" in obj and obj["bg"] not in COLORS:
            raise ValueError("bg 只接受语义色")

    try:
        fields(doc, ("target", "dslVersion", "root"))
        if type(doc.get("dslVersion")) is not int or doc["dslVersion"] != 2:
            raise ValueError("需要显式 dslVersion=2")
        root = doc.get("root")
        fields(root, ("type", "children", "bg", "paddingDp"))
        rows = root.get("children")
        if root.get("type") != "column" or not isinstance(rows, list) or len(rows) != len(REGIONS):
            raise ValueError("根须为含四个区域的 column")
        bg(root)
        bounded(root, "paddingDp", 0, 12)
        seen = set()
        for r in rows:
            fields(r, ("type", "slot", "bg", "children") if isinstance(r, dict) and r.get("slot") == "body"
                   else ("type", "slot", "bg"))
            slot = r.get("slot")
            if slot not in REGIONS or r.get("type") != "slot" or slot in seen:
                raise ValueError("非法或重复的区域")
            seen.add(slot)
            bg(r)
            templates = r.get("children", [])
            if not isinstance(templates, list) or len(templates) > len(STATES):
                raise ValueError("body 状态过多或格式错误")
            states = set()
            for s in templates:
                fields(s, ("type", "slot", "gravity", "paddingDp", "textSizeSp", "bold"))
                name = s.get("slot")
                if name not in STATES or s.get("type") != "slot" or name in states:
                    raise ValueError("非法或重复的状态")
                states.add(name)
                if s.get("gravity", "center") not in ("top", "center", "bottom") or type(s.get("bold", False)) is not bool:
                    raise ValueError("非法状态对齐或字重")
                bounded(s, "paddingDp", 0, 16)
                bounded(s, "textSizeSp", 12, 24)
    except ValueError as e:
        return [f"{target}: {e}"]
    return []
