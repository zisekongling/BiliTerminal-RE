"""Validate bounded native composer slots, never content or action bindings."""
CAPABILITY = "message.composer_v1"
FIELD = "messageComposer"
TOOLS = ("image", "emote", "newline", "phrases")


def validate_message_composer(theme, requires):
    declared = isinstance(requires, list) and CAPABILITY in requires
    if FIELD not in theme:
        return [f"{CAPABILITY} requires {FIELD}"] if declared else []
    config = theme[FIELD]
    if not declared or not isinstance(config, dict):
        return [f"{FIELD} must be an object and declare requires: {CAPABILITY}"]
    errors = []
    if set(config) - {"launcher", "controls", "tools", "jumpOnNew"}:
        errors.append(f"{FIELD}: unsupported field; native layout choices only")
    if config.get("launcher", "full") not in ("full", "center"):
        errors.append(f"{FIELD}.launcher: expected full or center")
    if config.get("controls", "stacked") not in ("stacked", "row"):
        errors.append(f"{FIELD}.controls: expected stacked or row")
    if "tools" in config:
        seq = config["tools"]
        if (not isinstance(seq, list) or len(seq) != len(TOOLS) or
                not all(isinstance(t, str) for t in seq) or set(seq) != set(TOOLS)):
            errors.append(f"{FIELD}.tools: list the four native tools exactly once")
    if type(config.get("jumpOnNew", False)) is not bool:
        errors.append(f"{FIELD}.jumpOnNew: expected boolean")
    return errors
