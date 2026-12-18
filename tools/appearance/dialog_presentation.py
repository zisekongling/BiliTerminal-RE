"""Closed native dialog presentation slots (no content reads, arbitrary nodes or actions)."""
CAPABILITY = "dialog.presentation_v1"
KEY = "dialogPresentation"
BASE = {"layout": ("list", "cards"), "titleAlign": ("start", "center"),
        "textAlign": ("start", "center"), "density": ("regular", "comfortable")}
ROLES = {
    "menu": BASE, "selection": BASE, "notice": {**BASE, "closeLabel": ("native", "close")},
    "share": {**BASE, "icons": ("none", "host")},
}


def validate_dialog_presentation(manifest, theme):
    required = manifest.get("requires", [])
    declared = isinstance(required, list) and CAPABILITY in required
    if (KEY in theme) != declared:
        return [f"{KEY} and requires: {CAPABILITY} must be declared together"]
    if not declared:
        return []
    spec = theme[KEY]
    if not isinstance(spec, dict) or not 1 <= len(spec) <= len(ROLES):
        return [f"{KEY} must contain 1..4 native dialog roles"]
    errors = []
    for role, fields in spec.items():
        if role not in ROLES or not isinstance(fields, dict) or not fields:
            errors.append(f"{KEY}: unsupported or empty native dialog role")
            continue
        allowed = ROLES[role]
        for key, value in fields.items():
            if key not in allowed or not isinstance(value, str) or value not in allowed[key]:
                errors.append(f"{KEY}.{role}.{key}: unsupported property or value")
    return errors
