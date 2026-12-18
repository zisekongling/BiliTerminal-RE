"""桌面只声明宿主面板的顺序和单双列，不接受数据、命令或设备目标。"""
CAPABILITY = "home.dashboard_v1"
PANELS = ("continue", "downloads", "favorites")
LAYOUTS = ("list", "pairs")


def validate_dashboard(manifest, theme):
    if "dashboard" not in theme:
        return []
    declaration = theme["dashboard"]
    required = manifest.get("requires", [])
    optional = manifest.get("optional", [])
    if not any(isinstance(items, list) and CAPABILITY in items for items in (required, optional)):
        return ["dashboard 需要在 requires 或 optional 声明 " + CAPABILITY]
    if not isinstance(declaration, dict) or set(declaration) - {"panels", "layout"}:
        return ["dashboard 仅支持 panels 与 layout"]
    panels = declaration.get("panels")
    if (not isinstance(panels, list) or not 1 <= len(panels) <= len(PANELS)
            or not all(isinstance(p, str) and p in PANELS for p in panels)
            or len(set(panels)) != len(panels)):
        return ["dashboard.panels 必须是 1–3 个不重复的宿主面板"]
    if declaration.get("layout", "list") not in LAYOUTS:
        return ["dashboard.layout 仅支持 list 或 pairs"]
    return []
