"""受限的可选表冠／方向键契约。只声明步距，不允许键码、自由动作或监听。"""

CAPABILITY = "input.hardware_v1"
LIST_PAGES = ("home.recommend", "dynamic.feed", "user.history", "favorite.videos", "favorite.folders")
BOUNDS = {"listStepDp": (8, 96), "playerSeekSeconds": (1, 10)}


def validate_hardware_input(manifest, theme, errors):
    if "hardwareInput" not in theme:
        return
    declared = any(isinstance(manifest.get(k), list) and CAPABILITY in manifest[k]
                   for k in ("optional", "requires"))
    if not declared:
        errors.append(f"hardwareInput 必须在 optional 或 requires 声明 {CAPABILITY}")
    spec = theme["hardwareInput"]
    if not isinstance(spec, dict) or not spec:
        errors.append("hardwareInput 必须是非空对象")
        return
    for key, value in spec.items():
        if key in BOUNDS:
            lo, hi = BOUNDS[key]
            if type(value) is not int or not lo <= value <= hi:
                errors.append(f"hardwareInput.{key} 必须为 {lo}..{hi} 范围的整数")
        elif key == "playerDpad":
            if value != "focus":
                errors.append("hardwareInput.playerDpad 只允许 focus")
        else:
            errors.append(f"hardwareInput 不支持字段：{key}")
