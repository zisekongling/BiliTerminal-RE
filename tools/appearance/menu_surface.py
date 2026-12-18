"""Host-fed dynamic menu surface; templates cannot manufacture or navigate to destinations."""
TARGET = "menu.surface"
CAPABILITY = "menu.surface_v1"
FAN_CAPABILITY = "menu.fan_v1"


def validate_menu_surface(doc, target, required):
    if not isinstance(doc, dict):
        return []
    root = doc.get("root", doc)
    if not isinstance(root, dict):
        return []
    if target != TARGET:
        if doc.get("target") == TARGET:
            return ["menu.surface 不得映射到其他页面"]
        nodes = [(root, 1)]; seen = 0
        while nodes and seen <= 80:
            node, depth = nodes.pop(); seen += 1
            if not isinstance(node, dict) or depth > 12:
                continue
            if "menuGeometry" in node:
                return ["menuGeometry 只允许在 menu.surface 根节点"]
            if str(node.get("items", "")).startswith("menu.") or str(node.get("bind", "")).startswith("menu."):
                return ["动态菜单绑定只允许在 menu.surface"]
            children = node.get("children")
            if isinstance(children, list) and len(children) <= 32:
                nodes.extend((c, depth + 1) for c in children)
        return []
    errors = []
    if doc.get("target") != TARGET or doc.get("dslVersion", 2) != 2 or CAPABILITY not in required:
        errors.append("menu.surface 需要显式 target、dslVersion=2、requires: menu.surface_v1")
    ch = root.get("children")
    if (root.get("type") != "radial" or root.get("items") != "menu.enabled" or root.get("startDeg",0) != 0
            or root.get("sweepDeg",360) != 360 or root.get("pageSize",8) not in (4,6,8)
            or root.get("activation","tap") not in ("tap","doubleTap") or type(root.get("showIcons",False)) is not bool
            or not isinstance(ch,list) or len(ch) != 1 or root.get("action") is not None or root.get("bind") is not None):
        errors.append("menu.surface 根须是完整 radial，绑定 menu.enabled，分页 4/6/8，tap/doubleTap，且只含一个模板")
    t = ch[0] if isinstance(ch,list) and len(ch) == 1 and isinstance(ch[0],dict) else {}
    if root.get("menuGeometry", "wheel") not in ("wheel", "fan") or "menuGeometry" in t:
        errors.append("menuGeometry 仅可写在菜单根节点，取值 wheel 或 fan")
    if root.get("menuGeometry") == "fan" and FAN_CAPABILITY not in required:
        errors.append("扇叶菜单须声明 requires: menu.fan_v1")
    if (t.get("type") != "button" or t.get("bind") != "menu.label" or t.get("children") or t.get("action") is not None
            or t.get("svgAsset") or t.get("items") is not None):
        errors.append("动态菜单仅允许无动作的 menu.label 按钮模板")
    return errors
