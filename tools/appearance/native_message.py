"""Authoring contract for native message and ordinary-dialog geometry only."""

_CHAT = {
    "bubbleRadiusDp": (0, 24),
    "bubbleInsetDp": (4, 16),
    "rowGapDp": (0, 12),
    "toolColumns": (1, 2),
}
_DIALOG = {
    "panelRadiusDp": (0, 28),
    "rowGapDp": (0, 8),
    "rowMinHeightDp": (48, 64),
}


def _check_fields(obj, bounds, path, extra=()):
    if not isinstance(obj, dict) or not obj:
        raise ValueError(f"{path} must be a nonempty object")
    for key, value in obj.items():
        if key in extra:
            continue
        if key not in bounds:
            raise ValueError(f"{path}.{key} is not supported")
        lo, hi = bounds[key]
        # bool is a subclass of int, but never an accepted JSON number here.
        if type(value) is not int or not lo <= value <= hi:
            raise ValueError(f"{path}.{key} must be an integer in {lo}..{hi}")


def validate(obj) -> None:
    """Reject invalid author input, preserving omitted fields as native defaults."""
    path = "message.presentation_v2"
    _check_fields(obj, _CHAT, path, ("ordinaryDialog",))
    if "ordinaryDialog" in obj:
        _check_fields(obj["ordinaryDialog"], _DIALOG, path + ".ordinaryDialog")
