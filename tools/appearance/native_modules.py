"""Bounded native module envelope; synced with the host's standalone packer."""
import re

if __package__:
    from . import native_menu, native_message, native_player, native_quick_panel
else:  # host tools/appearance/theme_pack.py
    import native_menu, native_message, native_player, native_quick_panel

PLAYER = "player.controls_v2"
MENU = "menu.wheel_v2"
QUICK = "navigation.quick_panel_v1"
MESSAGE = "message.presentation_v2"
VALIDATORS = {PLAYER: native_player.validate, MENU: native_menu.validate,
              QUICK: native_quick_panel.validate, MESSAGE: native_message.validate}
_ID = re.compile(r"[a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_]*)+_v[1-9][0-9]{0,2}")


def validate_modules(manifest, theme):
    modules = theme.get("nativeModules", {})
    if not isinstance(modules, dict) or len(modules) > 16:
        return ["nativeModules: expected an object with at most 16 entries"]
    req, opt = (manifest.get(k, []) for k in ("requires", "optional"))
    if not all(isinstance(ids, list) and all(isinstance(k, str) for k in ids) for ids in (req, opt)):
        return ["manifest.requires / optional: expected arrays of capability IDs"]
    errors = []
    for key in VALIDATORS:
        n = req.count(key) + opt.count(key)
        if n > 1 or (key in req and key not in modules):
            errors.append(f"nativeModules.{key}: duplicate declaration or missing required payload")
    if not manifest.get("extends"):
        layouts = theme.get("layouts", {})
        if not isinstance(layouts, dict):
            layouts = {}
        if (PLAYER in req and "player.hud" not in layouts and not
                all("player.controls." + k in layouts for k in ("normal", "more", "locked", "fullscreen"))):
            errors.append(f"nativeModules.{PLAYER}: player.hud or four player.controls layouts are required")
        if MENU in req and "menu.surface" not in layouts:
            errors.append(f"nativeModules.{MENU}: menu.surface layout is required")
    for key, obj in modules.items():
        if not isinstance(key, str) or len(key) > 96 or not _ID.fullmatch(key):
            errors.append("nativeModules: invalid versioned module ID")
            continue
        if req.count(key) + opt.count(key) != 1 or not isinstance(obj, dict):
            errors.append(f"nativeModules.{key}: declare once and provide an object")
        elif key in VALIDATORS:
            try:
                VALIDATORS[key](obj)
                if key == QUICK:
                    native_quick_panel.validate_settings(obj, theme.get("settings", []))
            except ValueError as exc:
                errors.append(f"nativeModules.{key}: {exc}")
        elif key not in opt:
            errors.append(f"nativeModules: unsupported required capability {key}")
    return errors

GLYPH_CAP = "assets.host_glyphs_v1"
GLYPHS = ("back", "clock", "pause", "play", "sleep")


def validate_glyph(node, target, declared):
    if "hostGlyph" in node and (GLYPH_CAP not in declared or target == "menu.surface"
            or node["hostGlyph"] not in GLYPHS or node.get("type") != "button" or "svgAsset" in node
            or not isinstance(node.get("text"), str) or not node["text"].strip()):
        return ["hostGlyph: requires a registered alias on a labelled text button, and " + GLYPH_CAP]
    return []
