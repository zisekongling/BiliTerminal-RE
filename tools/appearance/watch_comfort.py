def check_watch_comfort(manifest, theme):
    """检查舒适度协议；只接受声明过的三个字段。"""
    if "watchComfort" not in theme:
        return []
    block = theme["watchComfort"]
    if not isinstance(block, dict):
        return ["watchComfort 必须是对象"]
    errors = []
    if not any(isinstance(manifest.get(k), list) and "watch.comfort_v1" in manifest[k]
               for k in ("requires", "optional")):
        errors.append("watchComfort 必须声明 watch.comfort_v1")
    for key in block:
        if key not in {"roundInsetDp", "highContrast", "reduceMotion"}:
            errors.append(f"watchComfort.{key}: 未知字段")
    n = block.get("roundInsetDp", 0)
    if type(n) not in (int, float) or not 0 <= n <= 24 or n != int(n):
        errors.append("watchComfort.roundInsetDp 仅可为 0–24 的整数")
    for key in ("highContrast", "reduceMotion"):
        if key in block and not isinstance(block[key], bool):
            errors.append(f"watchComfort.{key} 必须是布尔值")
    return errors
