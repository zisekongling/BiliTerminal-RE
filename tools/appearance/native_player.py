"""Bounded player.controls_v2 presentation; actions/media remain native."""
import math
import re

_ID = re.compile(r"[a-z][a-z0-9_]{0,39}")


def _fields(obj, keys, path):
    if not isinstance(obj, dict) or not obj.keys() <= set(keys):
        raise ValueError(f"{path}: expected object with known fields")


def _number(x, lo, hi, path, *, integer=False):
    if (type(x) not in ((int,) if integer else (int, float)) or not lo <= x <= hi
            or not math.isfinite(x)):
        raise ValueError(f"{path}: expected {'integer' if integer else 'number'} in [{lo}, {hi}]")
    return x


def validate(obj):
    _fields(obj, ("buttonAngles", "radiusPermille", "moreArc", "playHold", "dial"), "player")
    if "buttonAngles" in obj:
        angles = obj["buttonAngles"]
        if not isinstance(angles, dict) or len(angles) > 24:
            raise ValueError("buttonAngles: expected up to 24 child IDs")
        for name, angle in angles.items():
            if not isinstance(name, str) or not _ID.fullmatch(name):
                raise ValueError("buttonAngles: invalid child ID")
            _number(angle, -360, 360, f"buttonAngles.{name}")
    if "radiusPermille" in obj:
        _number(obj["radiusPermille"], 100, 900, "radiusPermille", integer=True)
    if "moreArc" in obj:
        arc = obj["moreArc"]
        _fields(arc, ("id", "slotAngles"), "moreArc")
        if not isinstance(arc.get("id"), str) or not _ID.fullmatch(arc["id"]):
            raise ValueError("moreArc.id: invalid or missing child ID")
        seq = arc.get("slotAngles")
        if not isinstance(seq, list) or not 2 <= len(seq) <= 8:
            raise ValueError("moreArc.slotAngles: expected 2–8 angles")
        for i, x in enumerate(seq):
            _number(x, -360, 360, "moreArc.slotAngles")
            if i and x <= seq[i - 1]:
                raise ValueError("moreArc.slotAngles: angles must increase")
            for y in seq[:i]:
                delta = abs(x - y) % 360
                if min(delta, 360 - delta) < 10:
                    raise ValueError("moreArc.slotAngles: angular separation must be at least 10 degrees")
    mode = obj.get("playHold", "inherit")
    if mode not in ("inherit", "sleep_timer", "velocity_seek"):
        raise ValueError("playHold: expected inherit, sleep_timer or velocity_seek")
    if "dial" in obj:
        if mode != "velocity_seek":
            raise ValueError("dial requires playHold: velocity_seek")
        dial = obj["dial"]
        bounds = {"slowSecondsPerTurn": (5, 300, 60), "fastSecondsPerTurn": (10, 1800, 360),
                  "slowDegPerSec": (5, 300, 60), "fastDegPerSec": (10, 1800, 360)}
        _fields(dial, bounds, "dial")
        gains = {k: _number(dial.get(k, default), lo, hi, f"dial.{k}", integer=True)
                 for k, (lo, hi, default) in bounds.items()}
        if gains["fastSecondsPerTurn"] < gains["slowSecondsPerTurn"] or gains["fastDegPerSec"] <= gains["slowDegPerSec"]:
            raise ValueError("dial: fast gain must be >= slow gain, fast speed must be > slow speed")
