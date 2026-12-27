#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
设备轮廓预览 / 样本校验工具（只用 Python 标准库，不装依赖）。

规则来源：docs/display-samples.md §7「控件边界规则」。
**如需改规则先改 docs/display-samples.md §7**，再改本文件与
app/src/test/java/com/RobinNotBad/BiliClient/util/view/DisplayProfileLayout.kt；
两边必须是同一套规则。具体参数（控件高度、阈值、场景语义）集中在
app/src/test/resources/display-profiles/layout-rules.json，Kotlin 测试与本工具共用同一份。

几何实现逐字镜像主源码：
  app/src/main/java/com/RobinNotBad/BiliClient/util/view/ScreenProfile.kt
  app/src/main/java/com/RobinNotBad/BiliClient/util/view/RoundInsets.kt
自检向量（--selftest）取自 app/src/test/java/.../ScreenProfileTest.kt。

用法：
  python -X utf8 scripts/display_profile_preview.py <sample.json> [--out out.svg] [--scale 4]
  python -X utf8 scripts/display_profile_preview.py --check [样本目录]
  python -X utf8 scripts/display_profile_preview.py --selftest

退出码：0 通过（可有警告）/ 1 有错误 / 2 用法或读文件失败。
"""
from __future__ import annotations

import json
import math
import os
import re
import sys
from dataclasses import dataclass, field

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
DEFAULT_RULES = os.path.normpath(os.path.join(
    SCRIPT_DIR, "..", "app", "src", "test", "resources", "display-profiles", "layout-rules.json"))
DEFAULT_SAMPLES_DIR = os.path.normpath(os.path.join(
    SCRIPT_DIR, "..", "app", "src", "test", "resources", "display-profiles"))

SHAPES = ("rect", "rounded", "circle", "ellipse")
SHAPE_ORDINAL = {"rect": 0, "rounded": 1, "circle": 2, "ellipse": 3}
INT_RE = re.compile(r"^[+-]?[0-9]+$")
IP_RE = re.compile(r"\b(?:\d{1,3}\.){3}\d{1,3}\b")

# 主源码 ScreenProfile.MIN_VISIBLE_PERCENT：可视区占物理尺寸的百分比下限（valid() 用）。
MIN_VISIBLE_PERCENT = 70


# ---------------------------------------------------------------- 几何镜像

def _clamp(v: int, lo: int, hi: int) -> int:
    return lo if v < lo else hi if v > hi else v


def _round_to_int(x: float) -> int:
    """镜像 Kotlin 的 Double.roundToInt()（= Math.round，.5 向上），不能用 Python 的银行家舍入。"""
    return math.floor(x + 0.5)


def round_insets_compute(width: int, height: int, pad_h: int, pad_top: int,
                         pad_bottom: int, round_mode: bool):
    """镜像 RoundInsets.compute（整数运算，round 只在样本里恒为 false）。"""
    h = width * _clamp(pad_h, 0, 30) // 100
    top = height * _clamp(pad_top, 0, 30) // 100
    bottom = height * _clamp(pad_bottom, 0, 30) // 100
    extra = int(height * 0.03) if round_mode else 0
    return (h, top, h, bottom + extra)


class ScreenProfile:
    """镜像 ScreenProfile（只依赖已公开语义：band / safe / valid / atRotation / encode / decode）。"""

    def __init__(self, width, height, rotation, shape="rect", left=0, top=0, right=0, bottom=0,
                 radii=(0, 0, 0, 0)):
        self.width = width
        self.height = height
        self.rotation = rotation
        self.shape = shape
        self.left = left
        self.top = top
        self.right = right
        self.bottom = bottom
        self.radii = list(radii)

    # 与 Kotlin 同名同义的派生量
    @property
    def w(self) -> int:
        return self.width - self.left - self.right

    @property
    def h(self) -> int:
        return self.height - self.top - self.bottom

    @property
    def max_radius(self) -> int:
        return min(self.w, self.h) // 2

    def __eq__(self, other) -> bool:
        return isinstance(other, ScreenProfile) and self.as_tuple() == other.as_tuple()

    def __hash__(self):
        return hash(self.as_tuple())

    def as_tuple(self):
        return (self.width, self.height, self.rotation, self.shape, self.left, self.top,
                self.right, self.bottom, tuple(self.radii))

    def __repr__(self):
        return "ScreenProfile%s" % (self.as_tuple(),)

    def copy(self, **changes) -> "ScreenProfile":
        """镜像 Kotlin data class 的 copy（自检向量里用它构造非法配置）。"""
        data = dict(width=self.width, height=self.height, rotation=self.rotation,
                    shape=self.shape, left=self.left, top=self.top, right=self.right,
                    bottom=self.bottom, radii=list(self.radii))
        data.update(changes)
        return ScreenProfile(**data)

    @property
    def visible_bottom(self) -> int:
        """纵向可视区的下沿（屏幕坐标）。非法配置下也不会小于 top，避免夹取区间翻转。"""
        return max(self.top, self.height - self.bottom)

    def valid(self) -> bool:
        return (16 <= self.width <= 65535 and 16 <= self.height <= 65535
                and 0 <= self.rotation <= 3
                and 0 <= self.left <= self.width and 0 <= self.right <= self.width
                and 0 <= self.top <= self.height and 0 <= self.bottom <= self.height
                and self.w * 100 >= self.width * MIN_VISIBLE_PERCENT
                and self.h * 100 >= self.height * MIN_VISIBLE_PERCENT
                and (self.shape != "circle" or self.w == self.h)
                and len(self.radii) == 4
                and all(0 <= r <= self.max_radius for r in self.radii))

    def at_rotation(self, target: int) -> "ScreenProfile":
        p = self
        for _ in range((target - self.rotation + 4) % 4):
            p = ScreenProfile(p.height, p.width, (p.rotation + 1) % 4, p.shape,
                              p.top, p.right, p.bottom, p.left,
                              p.radii[1:] + p.radii[:1])
        return p

    def _cut(self, y: int, upper: int, lower: int) -> int:
        def arc(rx: float, ry: float, distance: int) -> int:
            if distance >= ry:
                return 0
            t = (ry - distance) / ry
            return math.ceil(rx * (1 - math.sqrt(max(0.0, 1 - t * t))))

        if self.shape == "rect":
            return 0
        if self.shape == "rounded":
            return max(arc(float(upper), float(upper), y),
                       arc(float(lower), float(lower), self.h - y))
        return arc(self.w / 2.0, self.h / 2.0, min(y, self.h - y))

    def band(self, y_top: int, y_bottom: int):
        """镜像 band(屏幕坐标的纵向区间 [yTop, yBottom]，含端点)。

        返回 (left, top, right, bottom)：left/right 是该纵向区间的横向内缩，
        top/bottom 是**校准的纵向内缩**（band 只约束横向）。
        越界（区间伸到纵向可视区之外）**不抛异常**，先夹进可视区再算；
        需要判越界用 [contains_vertical]。
        """
        lo = _clamp(y_top, self.top, self.visible_bottom)
        hi = _clamp(y_bottom, lo, self.visible_bottom)
        dist_top = lo - self.top
        dist_bottom = self.visible_bottom - hi

        def side(a: int, z: int) -> int:
            return max(self._cut(dist_top, a, z), self._cut(self.h - dist_bottom, a, z))

        return (self.left + side(self.radii[0], self.radii[3]), self.top,
                self.right + side(self.radii[1], self.radii[2]), self.bottom)

    def contains_vertical(self, y_top: int, y_bottom: int) -> bool:
        """纵向区间是否整体落在校准的纵向可视区内（band 越界判定，规则见 §7）。"""
        return (y_top <= y_bottom and y_top >= self.top
                and y_bottom <= self.height - self.bottom)

    def safe(self, pad):
        old = round_insets_compute(self.width, self.height, pad[0], pad[1], pad[2], False)
        if self.shape == "rect":
            dy = 0
        elif self.shape == "rounded":
            dy = math.ceil(max(self.radii) * (1 - math.sqrt(0.5)))
        else:
            dy = math.ceil(self.h * (1 - math.sqrt(0.5)) / 2)
        inset_top = max(self.top + dy, old[1])
        inset_bottom = max(self.bottom + dy, old[3])
        box = self.band(inset_top, self.height - inset_bottom)
        return (max(box[0], old[0]), inset_top, max(box[2], old[2]), inset_bottom)

    def horizontal_floor(self, pad):
        """band 的横向下界：整屏可视区里最宽处的内缩。"""
        old = round_insets_compute(self.width, self.height, pad[0], pad[1], pad[2], False)
        return (max(self.left, old[0]), max(self.right, old[2]))

    def scaled_to(self, new_width: int, new_height: int):
        """分辨率变化后按比例换算四边与圆角；换算后不合法返回 None。"""
        if self.width <= 0 or self.height <= 0 or new_width <= 0 or new_height <= 0:
            return None
        sx = new_width / self.width
        sy = new_height / self.height
        sr = min(sx, sy)
        scaled = ScreenProfile(
            new_width, new_height, self.rotation, self.shape,
            _round_to_int(self.left * sx), _round_to_int(self.top * sy),
            _round_to_int(self.right * sx), _round_to_int(self.bottom * sy),
            [_round_to_int(r * sr) for r in self.radii])
        return scaled if scaled.valid() else None

    def encode(self) -> str:
        return ",".join(str(v) for v in (
            [self.width, self.height, self.rotation, SHAPE_ORDINAL[self.shape],
             self.left, self.top, self.right, self.bottom] + list(self.radii)))

    @staticmethod
    def parse(raw: str):
        """镜像 parse：返回 (profile, error)，error ∈ {None, "EMPTY", "MALFORMED", "INVALID"}。"""
        if not isinstance(raw, str):
            return None, "MALFORMED"
        if raw.strip() == "":
            return None, "EMPTY"
        if not (23 <= len(raw) <= 96):
            return None, "MALFORMED"
        values = []
        for part in raw.split(","):
            if not INT_RE.match(part):
                return None, "MALFORMED"
            v = int(part)
            if not (-2147483648 <= v <= 2147483647):
                return None, "MALFORMED"
            values.append(v)
        if len(values) != 12:
            return None, "MALFORMED"
        if values[3] not in (0, 1, 2, 3):
            return None, "MALFORMED"
        p = ScreenProfile(values[0], values[1], values[2], SHAPES[values[3]],
                          values[4], values[5], values[6], values[7], values[8:])
        return (p, None) if p.valid() else (None, "INVALID")

    @staticmethod
    def decode(raw: str):
        """只要配置；失败原因见 [parse]。"""
        return ScreenProfile.parse(raw)[0]


# ---- 镜像 CalibrationRecoveryPolicy（主源码语义，不属于契约 §7） ----
# 用来静态复核「合法样本不会触发开机自动回退」，以及回退策略各分支的可达性。
RECOVERY_MIN_VISIBLE_PERCENT = 40
RECOVERY_MIN_SHORT_EDGE_PX = 96
ROLLBACK_REASONS = ("INVALID", "VISIBLE_TOO_NARROW", "VISIBLE_TOO_SHORT", "SHORT_EDGE_TOO_SMALL",
                    "INSCRIBED_BOX_TOO_NARROW", "INSCRIBED_BOX_TOO_SHORT")


def rollback_reason(p: "ScreenProfile"):
    """镜像 CalibrationRecoveryPolicy.rollbackReason：返回原因名，没有则 None。"""
    if not p.valid():
        return "INVALID"
    if p.w * 100 < p.width * RECOVERY_MIN_VISIBLE_PERCENT:
        return "VISIBLE_TOO_NARROW"
    if p.h * 100 < p.height * RECOVERY_MIN_VISIBLE_PERCENT:
        return "VISIBLE_TOO_SHORT"
    if min(p.w, p.h) < RECOVERY_MIN_SHORT_EDGE_PX:
        return "SHORT_EDGE_TOO_SMALL"
    if p.shape == "rect":
        dy = 0
    elif p.shape == "rounded":
        dy = math.ceil(max(p.radii) * (1 - math.sqrt(0.5)))
    else:
        dy = math.ceil(p.h * (1 - math.sqrt(0.5)) / 2)
    box = p.band(p.top + dy, p.height - p.bottom - dy)
    if (p.width - box[0] - box[2]) * 100 < p.width * RECOVERY_MIN_VISIBLE_PERCENT:
        return "INSCRIBED_BOX_TOO_NARROW"
    if (p.h - 2 * dy) * 100 < p.height * RECOVERY_MIN_VISIBLE_PERCENT:
        return "INSCRIBED_BOX_TOO_SHORT"
    return None


# ---------------------------------------------------------------- 规则与样本

@dataclass
class ControlRule:
    id: str
    title: str
    source: str
    anchor: str
    order: int
    height_px: int
    height_frac_max_percent: int
    readable: bool = False
    margin_px: int = 0
    width_px: int = 0
    align: str = "fill"


@dataclass
class Rules:
    raw: dict
    contract: dict
    defaults: dict
    expect_keys: list
    pages: list
    controls: dict
    required_scenarios: list
    scenario_rules: dict

    @property
    def pad(self):
        p = self.defaults["paddingPercents"]
        return (p["h"], p["top"], p["bottom"])

    def thresholds(self, expect: dict):
        d = self.defaults
        return (
            int(expect.get("minUsableWidthPx", d["minUsableWidthPx"])),
            int(expect.get("minRowHeightPx", d["minRowHeightPx"])),
            int(expect.get("minTextWidthPx", d["minTextWidthPx"])),
            int(d["textInsetPx"]),
        )


def load_rules(path: str) -> Rules:
    with open(path, encoding="utf-8") as f:
        raw = json.load(f)
    controls = {}
    for c in raw["controls"]:
        controls[c["id"]] = ControlRule(
            id=c["id"], title=c["title"], source=c["source"], anchor=c["anchor"],
            order=int(c["order"]), height_px=int(c["heightPx"]),
            height_frac_max_percent=int(c["heightFracMaxPercent"]),
            readable=bool(c.get("readable", False)), margin_px=int(c.get("marginPx", 0)),
            width_px=int(c.get("widthPx", 0)), align=c.get("align", "fill"))
    for page in raw["pages"]:
        for cid in page["controls"]:
            if cid not in controls:
                raise ValueError("规则文件里页面 %s 引用了未知控件 %s" % (page["id"], cid))
    return Rules(raw=raw, contract=raw["contract"], defaults=raw["defaults"],
                 expect_keys=list(raw["expectKeys"]), pages=list(raw["pages"]),
                 controls=controls, required_scenarios=list(raw["requiredScenarios"]),
                 scenario_rules=dict(raw["scenarioRules"]))


class SampleError(Exception):
    def __init__(self, errors):
        super().__init__("; ".join(errors))
        self.errors = list(errors)


@dataclass
class Sample:
    path: str
    name: str
    category: str
    source: str
    device: dict
    display: dict
    calibration: dict
    expect: dict
    profile: ScreenProfile = field(default=None)

    @property
    def invalid(self) -> bool:
        return bool(self.expect.get("invalid", False))

    @property
    def scenarios(self):
        return list(self.expect.get("scenarios", []))

    @property
    def expect_out_of_bounds(self):
        return list(self.expect.get("expectOutOfBounds", []))

    @property
    def control_overrides(self):
        return dict(self.expect.get("controlOverrides", {}))


def _is_int(v) -> bool:
    if isinstance(v, bool):
        return False
    if isinstance(v, int):
        return True
    if isinstance(v, float):
        return math.isfinite(v) and v == math.floor(v) and -2147483648 <= v <= 2147483647
    return False


def _is_num(v) -> bool:
    if isinstance(v, bool):
        return False
    return isinstance(v, (int, float)) and math.isfinite(float(v))


def _reject_non_finite(constant: str):
    raise ValueError("JSON 里出现非有限数值：%s" % constant)


def parse_sample(obj, path: str, rules: Rules) -> Sample:
    """结构层解析：字段集、类型、枚举、数组长度。任何一条不满足都拒绝（不抛未捕获异常）。"""
    errors = []
    contract = rules.contract
    if not isinstance(obj, dict):
        raise SampleError(["顶层不是 JSON 对象"])
    for key in obj:
        if key in contract["forbiddenKeys"]:
            errors.append("出现禁字段 %s（导出必须脱敏）" % key)
        elif key not in contract["topLevelKeys"]:
            errors.append("顶层出现契约 §6 之外的字段 %s" % key)
    for key in contract["topLevelKeys"]:
        if key not in obj:
            errors.append("缺字段 %s" % key)
    if errors:
        raise SampleError(errors)

    if not _is_int(obj["profileVersion"]) or int(obj["profileVersion"]) != contract["profileVersion"]:
        errors.append("profileVersion 必须是 %d（收到 %r）" % (contract["profileVersion"], obj["profileVersion"]))
    if not isinstance(obj["name"], str) or not obj["name"].strip():
        errors.append("name 必须是非空字符串")
    if obj["category"] not in contract["categories"]:
        errors.append("category 必须是 %s 之一（收到 %r）" % ("/".join(contract["categories"]), obj["category"]))
    if obj["source"] not in contract["sources"]:
        errors.append("source 必须是 %s 之一（收到 %r）" % ("/".join(contract["sources"]), obj["source"]))

    device = obj["device"]
    if not isinstance(device, dict):
        errors.append("device 必须是对象")
    else:
        for key in device:
            if key in contract["forbiddenKeys"]:
                errors.append("device 出现禁字段 %s" % key)
            elif key not in contract["deviceKeys"]:
                errors.append("device 出现契约 §6 之外的字段 %s" % key)
        for key in ("brand", "model"):
            if key in device and not isinstance(device[key], str):
                errors.append("device.%s 必须是字符串" % key)
        if "sdkInt" not in device or not _is_int(device["sdkInt"]):
            errors.append("device.sdkInt 必须是整数")

    display = obj["display"]
    if not isinstance(display, dict):
        errors.append("display 必须是对象")
    else:
        for key in display:
            if key in contract["forbiddenKeys"]:
                errors.append("display 出现禁字段 %s" % key)
            elif key not in contract["displayKeys"]:
                errors.append("display 出现契约 §6 之外的字段 %s" % key)
        for key in contract["displayKeys"]:
            if key not in display:
                errors.append("display 缺字段 %s" % key)
        for key in ("physicalWidthPx", "physicalHeightPx", "densityDpi", "rotation"):
            if key in display and not _is_int(display[key]):
                errors.append("display.%s 必须是整数" % key)
        for key in ("fontScale", "uiScale"):
            if key in display and not _is_num(display[key]):
                errors.append("display.%s 必须是有限数值" % key)
        if "systemReportsRound" in display and not isinstance(display["systemReportsRound"], bool):
            errors.append("display.systemReportsRound 必须是 JSON 布尔")
        insets = display.get("insets")
        if not isinstance(insets, dict):
            errors.append("display.insets 必须是对象")
        else:
            for key in insets:
                if key not in contract["insetsKeys"]:
                    errors.append("display.insets 出现未知字段 %s" % key)
            for key in contract["insetsKeys"]:
                if key not in insets or not _is_int(insets[key]):
                    errors.append("display.insets.%s 必须是整数" % key)

    calibration = obj["calibration"]
    if not isinstance(calibration, dict):
        errors.append("calibration 必须是对象")
    else:
        for key in calibration:
            if key in contract["forbiddenKeys"]:
                errors.append("calibration 出现禁字段 %s" % key)
            elif key not in contract["calibrationKeys"]:
                errors.append("calibration 出现契约 §6 之外的字段 %s" % key)
        if calibration.get("shape") not in contract["shapes"]:
            errors.append("calibration.shape 必须是 %s 之一（收到 %r）"
                          % ("/".join(contract["shapes"]), calibration.get("shape")))
        bounds = calibration.get("bounds")
        if not isinstance(bounds, dict):
            errors.append("calibration.bounds 必须是对象")
        else:
            for key in bounds:
                if key not in contract["insetsKeys"]:
                    errors.append("calibration.bounds 出现未知字段 %s" % key)
            for key in contract["insetsKeys"]:
                if key not in bounds or not _is_int(bounds[key]):
                    errors.append("calibration.bounds.%s 必须是整数" % key)
        radii = calibration.get("radii")
        if not isinstance(radii, list) or len(radii) != 4 or not all(_is_int(r) for r in radii):
            errors.append("calibration.radii 必须是恰好 4 个整数")

    expect = obj["expect"]
    if not isinstance(expect, dict):
        errors.append("expect 必须是对象")
    else:
        for key in expect:
            if key not in rules.expect_keys:
                errors.append("expect 出现未知字段 %s" % key)
        if not isinstance(expect.get("notes"), str) or not expect["notes"].strip():
            errors.append("expect.notes 必须写清这个用例要防什么")
        scenarios = expect.get("scenarios")
        if not isinstance(scenarios, list) or not scenarios or not all(isinstance(s, str) for s in scenarios):
            errors.append("expect.scenarios 必须是非空字符串数组")
        else:
            for tag in scenarios:
                if tag not in rules.scenario_rules:
                    errors.append("expect.scenarios 出现未定义场景 %s" % tag)
        for key in ("invalid", "allowOverlap"):
            if key in expect and not isinstance(expect[key], bool):
                errors.append("expect.%s 必须是 JSON 布尔" % key)
        for key in ("invalidReason", "rotationPair"):
            if key in expect and not isinstance(expect[key], str):
                errors.append("expect.%s 必须是字符串" % key)
        for key in ("minUsableWidthPx", "minRowHeightPx", "minTextWidthPx"):
            if key in expect and (not _is_int(expect[key]) or int(expect[key]) <= 0):
                errors.append("expect.%s 必须是正整数" % key)
        oob = expect.get("expectOutOfBounds")
        if oob is not None:
            if not isinstance(oob, list) or not all(isinstance(s, str) for s in oob):
                errors.append("expect.expectOutOfBounds 必须是字符串数组")
            else:
                for cid in oob:
                    if cid not in rules.controls:
                        errors.append("expect.expectOutOfBounds 引用了未知控件 %s" % cid)
        overrides = expect.get("controlOverrides")
        if overrides is not None:
            if not isinstance(overrides, dict):
                errors.append("expect.controlOverrides 必须是对象")
            else:
                for cid, spec in overrides.items():
                    if cid not in rules.controls:
                        errors.append("expect.controlOverrides 引用了未知控件 %s" % cid)
                    elif not isinstance(spec, dict) or not _is_int(spec.get("yTop")) \
                            or not _is_int(spec.get("yBottom")):
                        errors.append("expect.controlOverrides.%s 必须是 {yTop:int,yBottom:int}" % cid)

    for key, value in obj.items():
        if isinstance(value, str) and IP_RE.search(value):
            errors.append("字段 %s 的字符串里出现 IP 样式内容（导出必须脱敏）" % key)

    if errors:
        raise SampleError(errors)

    profile = ScreenProfile(
        width=int(display["physicalWidthPx"]), height=int(display["physicalHeightPx"]),
        rotation=int(display["rotation"]), shape=calibration["shape"],
        left=int(calibration["bounds"]["left"]), top=int(calibration["bounds"]["top"]),
        right=int(calibration["bounds"]["right"]), bottom=int(calibration["bounds"]["bottom"]),
        radii=[int(r) for r in calibration["radii"]])
    return Sample(path=path, name=obj["name"], category=obj["category"], source=obj["source"],
                  device=device, display=display, calibration=calibration, expect=expect,
                  profile=profile)


def load_sample_file(path: str, rules: Rules) -> Sample:
    with open(path, encoding="utf-8") as f:
        obj = json.load(f, parse_constant=_reject_non_finite)
    stem = os.path.splitext(os.path.basename(path))[0]
    parent = os.path.basename(os.path.dirname(path))
    sample = parse_sample(obj, path, rules)
    if sample.name != stem:
        raise SampleError(["name（%s）必须等于文件名（%s）" % (sample.name, stem)])
    if sample.category != parent:
        raise SampleError(["category（%s）必须等于所在目录名（%s）" % (sample.category, parent)])
    return sample


# ---------------------------------------------------------------- 语义与几何检查

@dataclass
class ControlRect:
    id: str
    title: str
    source: str
    page: str
    y_top: int
    y_bottom: int
    x_left: int
    x_right: int
    available_width: int
    overridden: bool = False
    vertical_ok: bool = True


@dataclass
class Violation:
    control: str
    kind: str
    detail: str


def _sorted_page_controls(rules: Rules, page: dict):
    items = [rules.controls[cid] for cid in page["controls"]]
    return sorted(items, key=lambda c: (0 if c.anchor == "top" else 1, c.order))


def layout(profile: ScreenProfile, rules: Rules, expect: dict):
    """按契约 §7 摆放控件：纵向落在 safe() 框内，横向只取一个来源（band 或 safe，不叠加）。"""
    safe = profile.safe(rules.pad)
    safe_top, safe_bottom = safe[1], safe[3]
    safe_h = profile.height - safe_top - safe_bottom
    overrides = dict(expect.get("controlOverrides", {}))
    rects = {}
    for page in rules.pages:
        top_cursor = safe_top
        bottom_cursor = profile.height - safe_bottom
        for ctl in _sorted_page_controls(rules, page):
            height = max(1, min(ctl.height_px, safe_h * ctl.height_frac_max_percent // 100))
            if ctl.anchor == "top":
                y_top, y_bottom = top_cursor, top_cursor + height
                top_cursor = y_bottom
            else:
                y_bottom, y_top = bottom_cursor, bottom_cursor - height
                bottom_cursor = y_top
            if ctl.margin_px:
                if ctl.anchor == "bottom":
                    y_bottom -= ctl.margin_px
                    y_top -= ctl.margin_px
                else:
                    y_top += ctl.margin_px
                    y_bottom += ctl.margin_px
            overridden = ctl.id in overrides
            if overridden:
                y_top = int(overrides[ctl.id]["yTop"])
                y_bottom = int(overrides[ctl.id]["yBottom"])
            # band() 越界不抛异常而是夹取，越界判定交给 containsVertical（契约 §7.3）
            vertical_ok = profile.contains_vertical(y_top, y_bottom)
            if ctl.source == "band":
                ins = profile.band(y_top, y_bottom)
                avail_left, avail_right = ins[0], ins[2]
                x_left, x_right = avail_left, profile.width - avail_right
                available_width = max(0, profile.width - avail_left - avail_right)
            else:
                # 未按 band 适配的控件只吃页面级 safe()，不得再叠加 band
                x_left, x_right = safe[0], profile.width - safe[2]
                available_width = max(0, profile.width - safe[0] - safe[2])
            if ctl.width_px and ctl.align != "fill":
                want = min(ctl.width_px, max(0, x_right - x_left))
                if ctl.align == "end":
                    x_left = x_right - want
                elif ctl.align == "center":
                    x_left = x_left + (x_right - x_left - want) // 2
                x_right = x_left + want
            rect = ControlRect(id=ctl.id, title=ctl.title, source=ctl.source, page=page["id"],
                               y_top=y_top, y_bottom=y_bottom, x_left=x_left, x_right=x_right,
                               available_width=available_width, overridden=overridden,
                               vertical_ok=vertical_ok)
            if ctl.id in rects:
                prev = rects[ctl.id]
                if (prev.y_top, prev.y_bottom, prev.x_left, prev.x_right) != \
                        (rect.y_top, rect.y_bottom, rect.x_left, rect.x_right):
                    raise ValueError("控件 %s 在不同页面算出的矩形不一致，规则文件有误" % ctl.id)
            else:
                rects[ctl.id] = rect
    return rects, safe


def check_geometry(profile: ScreenProfile, rules: Rules, expect: dict):
    rects, safe = layout(profile, rules, expect)
    min_usable, min_row, min_text, text_inset = rules.thresholds(expect)
    violations = []
    for cid, rect in rects.items():
        ctl = rules.controls[cid]
        if not rect.vertical_ok:
            violations.append(Violation(cid, "vertical-out", "纵向 [%d,%d] 越出校准纵向区间 [%d,%d]"
                                        % (rect.y_top, rect.y_bottom, profile.top,
                                           profile.height - profile.bottom)))
        if rect.y_top < safe[1] or rect.y_bottom > profile.height - safe[3]:
            violations.append(Violation(cid, "outside-safe", "纵向 [%d,%d] 越出 safe() 框 [%d,%d]"
                                        % (rect.y_top, rect.y_bottom, safe[1],
                                           profile.height - safe[3])))
        if rect.available_width < min_usable:
            violations.append(Violation(cid, "unusable-width", "可用宽度 %d < 阈值 %d"
                                        % (rect.available_width, min_usable)))
        if rect.available_width <= 0 or rect.y_bottom - rect.y_top <= 0:
            violations.append(Violation(cid, "degenerate", "矩形退化：可用宽度 %d、高度 %d"
                                        % (rect.available_width, rect.y_bottom - rect.y_top)))
        if ctl.source == "band":
            if rect.x_left < profile.left or rect.x_right > profile.width - profile.right:
                violations.append(Violation(cid, "horizontal-out", "横向 [%d,%d] 越出 band 区间"
                                            % (rect.x_left, rect.x_right)))
        if ctl.source == "safe":
            if rect.x_left < safe[0] or rect.x_right > profile.width - safe[2]:
                violations.append(Violation(cid, "horizontal-out", "横向 [%d,%d] 越出 safe() 框"
                                            % (rect.x_left, rect.x_right)))
        if ctl.readable:
            if rect.y_bottom - rect.y_top < min_row:
                violations.append(Violation(cid, "row-too-short", "行高 %d < 最小可读高度 %d"
                                            % (rect.y_bottom - rect.y_top, min_row)))
            text_width = (rect.x_right - rect.x_left) - 2 * text_inset
            if text_width < min_text:
                violations.append(Violation(cid, "text-too-narrow", "文字宽度 %d < 阈值 %d"
                                            % (text_width, min_text)))
            if rect.x_left + text_inset - profile.left < text_inset:
                violations.append(Violation(cid, "text-flush", "文字贴到可视区边缘"))
    if not expect.get("allowOverlap", False):
        expected = set(expect.get("expectOutOfBounds", []))
        for page in rules.pages:
            items = [rects[cid] for cid in page["controls"]]
            items.sort(key=lambda r: (r.y_top, r.y_bottom, r.id))
            for i in range(len(items) - 1):
                a, b = items[i], items[i + 1]
                if a.y_bottom > b.y_top:
                    if a.id in expected and b.id in expected:
                        violations.append(Violation(a.id, "overlap", "与 %s 纵向重叠" % b.id))
                    elif a.id in expected:
                        violations.append(Violation(a.id, "overlap", "与 %s 纵向重叠" % b.id))
                    elif b.id in expected:
                        violations.append(Violation(b.id, "overlap", "与 %s 纵向重叠" % a.id))
                    else:
                        violations.append(Violation(a.id, "overlap", "与 %s 纵向重叠" % b.id))
                        violations.append(Violation(b.id, "overlap", "与 %s 纵向重叠" % a.id))
    return rects, safe, violations


def check_semantics(sample: Sample, rules: Rules):
    """语义层：取值范围、形状一致性、可视区占比、valid() 与 expect.invalid 是否一致。"""
    errors, warnings, notes = [], [], []
    d = sample.display
    c = sample.calibration
    p = sample.profile
    invalid = sample.invalid
    if not invalid:
        if not (16 <= p.width <= 16384 and 16 <= p.height <= 16384):
            errors.append("物理尺寸 %dx%d 超出 16..16384" % (p.width, p.height))
        if not (40 <= int(d["densityDpi"]) <= 1280):
            errors.append("densityDpi %s 超出 40..1280" % d["densityDpi"])
        if not (0.5 <= float(d["fontScale"]) <= 3):
            errors.append("fontScale %s 超出 0.5..3" % d["fontScale"])
        if not (0.25 <= float(d["uiScale"]) <= 4):
            errors.append("uiScale %s 超出 0.25..4" % d["uiScale"])
        if not (0 <= p.rotation <= 3):
            errors.append("rotation %d 超出 0..3" % p.rotation)
        if not (1 <= int(sample.device["sdkInt"]) <= 40):
            errors.append("sdkInt %s 超出 1..40" % sample.device["sdkInt"])
        for side in ("left", "top", "right", "bottom"):
            v = int(d["insets"][side])
            limit = p.width if side in ("left", "right") else p.height
            if v < 0 or v > limit:
                errors.append("insets.%s=%d 超出 0..%d" % (side, v, limit))
            b = int(c["bounds"][side])
            if b < 0 or b >= limit:
                errors.append("bounds.%s=%d 超出 0..%d（不含）" % (side, b, limit))
            if b < v:
                notes.append("bounds.%s=%d 小于 insets.%s=%d（内容可能被系统栏压住）" % (side, b, side, v))
        if p.w < 1 or p.h < 1:
            errors.append("可视区域 %dx%d 至少要 1x1" % (p.w, p.h))
        for i, r in enumerate(p.radii):
            if r < 0 or r > p.max_radius:
                errors.append("radii[%d]=%d 超出 0..%d" % (i, r, p.max_radius))
        if p.shape == "circle" and p.w != p.h:
            warnings.append("shape=circle 但可视区域 %dx%d 不是正方（shape_mismatch）" % (p.w, p.h))
        if p.shape == "rect" and any(r != 0 for r in p.radii):
            warnings.append("shape=rect 但半径非全 0（shape_mismatch）")
        if d["systemReportsRound"] and p.shape not in ("circle", "ellipse"):
            notes.append("系统报告圆屏但校准形状是 %s（以用户校准为准）" % p.shape)
    ratio_issue = None
    if p.w * 2 < p.width or p.h * 2 < p.height:
        ratio_issue = "可视区域不足物理屏的 50%"
    elif p.w * 10 < p.width * 7 or p.h * 10 < p.height * 7:
        ratio_issue = "可视区域不足物理屏的 70%（small_visible）"
    if ratio_issue:
        if invalid:
            notes.append("预期：%s（样本故意如此，valid() 必须拒绝）" % ratio_issue)
        elif p.valid():
            # valid() 已把 70% 当硬下限，合法样本不该走到这里；走到就是主源码与契约 §1.2 不一致
            errors.append("%s，但 valid() 仍为 true（主源码与契约 §1.2 不一致）" % ratio_issue)
        # valid() 为 false 的情况（可视区过小只是原因之一）由下面「expect.invalid 与 valid() 不一致」统一报
    if p.valid() == invalid:
        errors.append("expect.invalid=%s 与 ScreenProfile.valid()=%s 不一致"
                      % (str(invalid).lower(), str(p.valid()).lower()))
    if not invalid and ScreenProfile.decode(p.encode()) != p:
        errors.append("decode(encode()) 往返不一致")
    if invalid and ScreenProfile.decode(p.encode()) is not None:
        errors.append("非法配置竟然能 decode 回来")
    # 主源码镜像（不属于契约 §7）：合法样本不该触发开机自动回退；非法样本必须被判 INVALID。
    reason = rollback_reason(p)
    if invalid:
        if reason != "INVALID":
            errors.append("非法样本的回退原因应为 INVALID，实际 %s" % reason)
    elif reason is not None:
        errors.append("合法样本不应触发自动回退（镜像 CalibrationRecoveryPolicy）：%s" % reason)
    return errors, warnings, notes


def check_scenarios(sample: Sample, rules: Rules):
    """场景语义：每个标签都必须真的具备它声称的特征，防止样本被改坏后仍通过。"""
    errors = []
    p = sample.profile
    d = sample.display
    for tag in sample.scenarios:
        rule = rules.scenario_rules.get(tag)
        if rule is None:
            errors.append("场景 %s 没有定义语义" % tag)
            continue
        for key, want in rule.items():
            ok = _scenario_predicate(key, want, sample, p, d)
            if not ok:
                errors.append("场景 %s 不满足 %s=%r" % (tag, key, want))
    return errors


def _scenario_predicate(key, want, sample: Sample, p: ScreenProfile, d: dict) -> bool:
    if key == "shape":
        return p.shape == want
    if key == "shapeNot":
        return p.shape != want
    if key == "widthPx":
        return p.width == int(want)
    if key == "heightPx":
        return p.height == int(want)
    if key == "maxSidePxMax":
        return max(p.width, p.height) <= int(want)
    if key == "minSidePxMin":
        return min(p.width, p.height) >= int(want)
    if key == "aspectRatioMinPercent":
        return max(p.width, p.height) * 100 >= int(want) * min(p.width, p.height)
    if key == "densityDpiMax":
        return int(d["densityDpi"]) <= int(want)
    if key == "densityDpiMin":
        return int(d["densityDpi"]) >= int(want)
    if key == "fontScaleMin":
        return float(d["fontScale"]) >= float(want)
    if key == "uiScaleNot":
        return float(d["uiScale"]) != float(want)
    if key == "insetsNonZero":
        return any(int(d["insets"][k]) > 0 for k in ("left", "top", "right", "bottom"))
    if key == "boundsAsymmetric":
        return not (p.left == p.right and p.top == p.bottom)
    if key == "radiiUneven":
        return len(set(p.radii)) > 1
    if key == "square":
        return p.width == p.height
    if key == "radiusRatioMinPercent":
        return max(p.radii) * 100 >= int(want) * min(p.w, p.h)
    if key == "rotationPairRequired":
        return bool(sample.expect.get("rotationPair", "").strip())
    if key == "invalid":
        return sample.invalid == bool(want)
    if key == "systemReportsRound":
        return bool(d["systemReportsRound"]) == bool(want)
    if key == "expectOutOfBoundsRequired":
        return bool(sample.expect.get("expectOutOfBounds"))
    raise ValueError("规则文件里出现未知场景谓词 %s" % key)


def needs_band(sample: Sample, rules: Rules) -> bool:
    """不做 band 适配（直接吃校准四边）会不会越出形状——用来证明样本真的在考 band。"""
    p = sample.profile
    if p.shape in ("circle", "ellipse") or any(r > 0 for r in p.radii):
        rects, _ = layout(p, rules, sample.expect)
        return any(r.source == "band" and r.available_width < p.w for r in rects.values())
    return False


def check_sample(sample: Sample, rules: Rules):
    """返回 (errors, warnings, notes, rects, violations)。"""
    errors, warnings, notes = check_semantics(sample, rules)
    errors += check_scenarios(sample, rules)
    rects, violations = {}, []
    if not sample.invalid:
        try:
            rects, _safe, violations = check_geometry(sample.profile, rules, sample.expect)
        except ValueError as exc:
            errors.append("布局计算失败：%s" % exc)
            return errors, warnings, notes, rects, violations
        expected = set(sample.expect_out_of_bounds)
        for v in violations:
            if v.control in expected:
                notes.append("预期越界（已标注）：%s %s —— %s" % (v.control, v.kind, v.detail))
            else:
                errors.append("控件 %s %s：%s" % (v.control, v.kind, v.detail))
        for cid in expected:
            if not any(v.control == cid for v in violations):
                errors.append("expect.expectOutOfBounds 标了 %s，但它并没有越界" % cid)
        if needs_band(sample, rules) is False and (
                sample.profile.shape in ("circle", "ellipse")
                or any(r > 0 for r in sample.profile.radii)):
            errors.append("这个样本声称有形状切割，但没有任何 band 控件需要收进形状（样本失去意义）")
    return errors, warnings, notes, rects, violations


# ---------------------------------------------------------------- 目录级校验

def iter_sample_files(root: str):
    for dirpath, _dirnames, filenames in os.walk(root):
        for name in sorted(filenames):
            if name.endswith(".json") and name != "layout-rules.json":
                yield os.path.join(dirpath, name)


def read_index(root: str):
    path = os.path.join(root, "index.txt")
    if not os.path.exists(path):
        return None
    entries = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("#"):
                entries.append(line.replace("\\", "/"))
    return entries


def check_dir(root: str, rules: Rules):
    problems = []
    samples = []
    names = {}
    for path in sorted(iter_sample_files(root)):
        rel = os.path.relpath(path, root).replace("\\", "/")
        try:
            sample = load_sample_file(path, rules)
        except SampleError as exc:
            problems.append("%s：%s" % (rel, "；".join(exc.errors)))
            continue
        except (OSError, ValueError) as exc:
            problems.append("%s：读不了（%s）" % (rel, exc))
            continue
        if sample.name in names:
            problems.append("%s：name 与 %s 重复" % (rel, names[sample.name]))
        names[sample.name] = rel
        samples.append(sample)

    index = read_index(root)
    actual = sorted(os.path.relpath(p, root).replace("\\", "/") for p in iter_sample_files(root))
    if index is None:
        problems.append("缺 index.txt")
    else:
        if sorted(index) != actual:
            missing = sorted(set(actual) - set(index))
            extra = sorted(set(index) - set(actual))
            if missing:
                problems.append("index.txt 漏了：%s" % "、".join(missing))
            if extra:
                problems.append("index.txt 多列了：%s" % "、".join(extra))

    by_name = {s.name: s for s in samples}
    counts = {c: 0 for c in rules.contract["categories"]}
    tag_counts = {}
    band_needed = 0
    for sample in samples:
        counts[sample.category] = counts.get(sample.category, 0) + 1
        for tag in sample.scenarios:
            tag_counts[tag] = tag_counts.get(tag, 0) + 1
        errors, warnings, notes, _rects, _violations = check_sample(sample, rules)
        rel = os.path.relpath(sample.path, root).replace("\\", "/")
        for e in errors:
            problems.append("%s：%s" % (rel, e))
        for w in warnings:
            print("警告 %s：%s" % (rel, w))
        for n in notes:
            print("备注 %s：%s" % (rel, n))
        pair = sample.expect.get("rotationPair", "").strip()
        if pair:
            other = by_name.get(pair)
            if other is None:
                problems.append("%s：rotationPair 指向不存在的样本 %s" % (rel, pair))
            else:
                if other.expect.get("rotationPair", "").strip() != sample.name:
                    problems.append("%s：rotationPair 必须双向对称（%s 没有指回来）" % (rel, pair))
                if sample.profile.at_rotation(other.profile.rotation) != other.profile:
                    problems.append("%s：atRotation(%d) 与 %s 的几何不一致"
                                    % (rel, other.profile.rotation, pair))
                rotated = _rotate_insets(sample.display["insets"], other.profile.rotation - sample.profile.rotation)
                if rotated != {k: int(v) for k, v in other.display["insets"].items()}:
                    problems.append("%s：与 %s 的 insets 没有按同一旋转换算" % (rel, pair))
        if not sample.invalid and needs_band(sample, rules):
            band_needed += 1

    for category, count in counts.items():
        if count == 0:
            problems.append("目录 %s 一个样本都没有" % category)
    for tag in rules.required_scenarios:
        if tag_counts.get(tag, 0) < 1:
            problems.append("覆盖矩阵缺场景 %s" % tag)
    if len(samples) < 24:
        problems.append("样本只有 %d 个，至少要 24 个" % len(samples))
    if band_needed < 15:
        problems.append("只有 %d 个样本真的需要 band 收进形状，样本矩阵失去意义" % band_needed)
    return problems, samples, tag_counts, band_needed


def _rotate_insets(insets: dict, steps: int) -> dict:
    cur = {k: int(v) for k, v in insets.items()}
    for _ in range(steps % 4):
        cur = {"left": cur["top"], "top": cur["right"], "right": cur["bottom"], "bottom": cur["left"]}
    return cur


# ---------------------------------------------------------------- 渲染

def _rounded_rect_path(x, y, w, h, radii):
    rtl, rtr, rbr, rbl = radii
    return ("M%.2f %.2f H%.2f A%d %d 0 0 1 %.2f %.2f V%.2f A%d %d 0 0 1 %.2f %.2f "
            "H%.2f A%d %d 0 0 1 %.2f %.2f V%.2f A%d %d 0 0 1 %.2f %.2f Z") % (
        x + rtl, y, x + w - rtr, rtr, rtr, x + w, y + rtr,
        y + h - rbr, rbr, rbr, x + w - rbr, y + h,
        x + rbl, rbl, rbl, x, y + h - rbl,
        y + rtl, rtl, rtl, x + rtl, y)


def render_svg(sample: Sample, rules: Rules, rects, safe, violations, scale: int) -> str:
    p = sample.profile
    pad_px = 24
    legend_h = 40 + 18 * (len(rects) + len(violations) + 4)
    width = p.width * scale + pad_px * 2
    height = p.height * scale + pad_px * 2 + legend_h

    def sx(v):
        return pad_px + v * scale

    def sy(v):
        return pad_px + v * scale

    out = []
    out.append('<?xml version="1.0" encoding="UTF-8"?>')
    out.append('<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 %d %d">'
               % (width, height, width, height))
    out.append('<rect x="0" y="0" width="%d" height="%d" fill="#ffffff"/>' % (width, height))
    out.append('<text x="%d" y="16" font-family="monospace" font-size="13">%s（%s，%dx%d，rotation=%d）</text>'
               % (pad_px, _esc(sample.name), p.shape, p.width, p.height, p.rotation))
    out.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" fill="#f2f2f2" stroke="#999999" '
               'stroke-width="1.5"/>' % (sx(0), sy(0), p.width * scale, p.height * scale))
    vx, vy = sx(p.left), sy(p.top)
    vw, vh = p.w * scale, p.h * scale
    if p.shape in ("circle", "ellipse"):
        out.append('<ellipse cx="%.2f" cy="%.2f" rx="%.2f" ry="%.2f" fill="#e8f4ff" stroke="#1f6feb" '
                   'stroke-width="2"/>' % (vx + vw / 2, vy + vh / 2, vw / 2, vh / 2))
    elif p.shape == "rounded":
        out.append('<path d="%s" fill="#e8f4ff" stroke="#1f6feb" stroke-width="2"/>'
                   % _rounded_rect_path(vx, vy, vw, vh, [r * scale for r in p.radii]))
    else:
        out.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" fill="#e8f4ff" stroke="#1f6feb" '
                   'stroke-width="2"/>' % (vx, vy, vw, vh))
    out.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" fill="none" stroke="#2da44e" '
               'stroke-width="1.5" stroke-dasharray="6 4"/>'
               % (sx(safe[0]), sy(safe[1]), (p.width - safe[0] - safe[2]) * scale,
                  (p.height - safe[1] - safe[3]) * scale))
    bad = {v.control for v in violations}
    for cid, rect in rects.items():
        fill = "#ffebe9" if cid in bad else "#fff8c5"
        stroke = "#cf222e" if cid in bad else "#9a6700"
        out.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" fill="%s" fill-opacity="0.75" '
                   'stroke="%s" stroke-width="1.5"/>'
                   % (sx(rect.x_left), sy(rect.y_top), (rect.x_right - rect.x_left) * scale,
                      (rect.y_bottom - rect.y_top) * scale, fill, stroke))
        out.append('<text x="%.2f" y="%.2f" font-family="monospace" font-size="10" fill="%s">%s</text>'
                   % (sx(rect.x_left) + 3, sy(rect.y_top) + 11, stroke, _esc(rect.title)))
    y = p.height * scale + pad_px * 2 + 8
    out.append('<text x="%d" y="%d" font-family="monospace" font-size="11">安全框 left=%d top=%d right=%d '
               'bottom=%d；可视区 %dx%d</text>'
               % (pad_px, y, safe[0], safe[1], safe[2], safe[3], p.w, p.h))
    y += 18
    for cid, rect in rects.items():
        out.append('<text x="%d" y="%d" font-family="monospace" font-size="11" fill="%s">%s [%s] '
                   'x=%d..%d y=%d..%d 可用宽=%d%s</text>'
                   % (pad_px, y, "#cf222e" if cid in bad else "#24292f", _esc(rect.title), rect.source,
                      rect.x_left, rect.x_right, rect.y_top, rect.y_bottom, rect.available_width,
                      "（区间被覆盖）" if rect.overridden else ""))
        y += 18
    for v in violations:
        out.append('<text x="%d" y="%d" font-family="monospace" font-size="11" fill="#cf222e">越界 %s %s：%s</text>'
                   % (pad_px, y, _esc(v.control), v.kind, _esc(v.detail)))
        y += 18
    out.append('</svg>')
    return "\n".join(out) + "\n"


def _esc(text: str) -> str:
    return (text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace('"', "&quot;"))


# ---------------------------------------------------------------- 自检

def selftest() -> int:
    fails = []

    def expect_eq(label, got, want):
        if got != want:
            fails.append("%s：得到 %r，期望 %r" % (label, got, want))

    def expect_true(label, ok):
        if not ok:
            fails.append(label)

    zero = (0, 0, 0)

    # rectangleAndLegacyPadding
    p = ScreenProfile(640, 160, 0, "rect", left=11, right=23, bottom=6)
    expect_eq("rect safe(0)", p.safe(zero), (11, 0, 23, 6))
    expect_eq("rect safe(5,10,0)", p.safe((5, 10, 0)), (32, 16, 32, 6))

    # independentCornersAndRotation
    q = ScreenProfile(390, 450, 0, "rounded", 2, 4, 6, 8, [40, 30, 0, 10])
    expect_eq("rounded band(4,442)", q.band(4, 442), (42, 4, 36, 8))
    rotated = q.at_rotation(1)
    expect_eq("atRotation(1)", rotated.as_tuple(),
              (450, 390, 1, "rounded", 4, 6, 8, 2, (30, 0, 10, 40)))
    expect_eq("atRotation 往返", rotated.at_rotation(0), q)
    expect_eq("decode(encode())", ScreenProfile.decode(q.encode()), q)

    # circleAndEllipseContainWholeBand
    circle = ScreenProfile(466, 466, 0, "circle", 6, 3, 6, 9)
    expect_eq("circle band(230,236)", circle.band(230, 236), (7, 3, 7, 9))
    for profile in (circle, ScreenProfile(378, 496, 0, "ellipse")):
        box = profile.safe(zero)
        x = 1.0 - 2.0 * (box[0] - profile.left) / profile.w
        y = 1.0 - 2.0 * (box[1] - profile.top) / profile.h
        expect_true("safe() 框的角落在圆外：%r" % (profile,), x * x + y * y <= 1.0000001)
        expect_true("safe() 框缩得过小：%r" % (profile,), x > 0.68 and y > 0.68)

    # bandUsesScreenCoordinates
    top_band = circle.band(3, 40)
    mid_band = circle.band(220, 246)
    expect_true("上沿 band 应比中部窄", top_band[0] > mid_band[0] + 50)
    expect_eq("band 返回的 top 是校准上边", top_band[1], circle.top)
    expect_eq("band 返回的 bottom 是校准下边", top_band[3], circle.bottom)

    # bandClampsInsteadOfThrowing
    above = circle.band(-80, -10)
    below = circle.band(500, 700)
    expect_true("夹取后不小于校准左边", above[0] >= circle.left and below[0] >= circle.left)
    expect_true("越界判定（containsVertical）",
                (not circle.contains_vertical(-80, -10)
                 and not circle.contains_vertical(500, 700)
                 and not circle.contains_vertical(200, 100)
                 and circle.contains_vertical(3, 457)))
    expect_eq("夹取等价于夹到上沿", circle.band(3, 3)[0], above[0])
    expect_eq("夹取等价于夹到下沿", circle.band(457, 457)[0], below[0])

    # middleBandIsWiderThanPageSafeBox
    safe_box = circle.safe(zero)
    expect_true("整页安全框应明显比中部 band 窄",
                safe_box[0] >= 60 and mid_band[0] <= 10
                and (safe_box[0] - mid_band[0]) * 2 > 100)

    # asymmetricCornersAndEccentricCircle
    corner = ScreenProfile(400, 400, 0, "rounded", radii=[100, 0, 0, 0])
    corner_band = corner.band(0, 400)
    expect_eq("只有左上角有大圆角：左收右不收",
              (corner_band[0], corner_band[2]), (100, 0))
    eccentric = ScreenProfile(466, 466, 0, "circle", 40, 10, 10, 40)
    expect_true("偏心圆屏应合法", eccentric.valid())
    mid = eccentric.band(213, 223)
    expect_eq("偏心圆屏中部左右内缩不同", (mid[0], mid[2]), (41, 11))

    # bandSurvivesRotation
    expect_eq("p.band(4,442).left", q.band(4, 442)[0], 2 + max(40, 10))
    expect_eq("r.band(6,388).left", rotated.band(6, 388)[0], 4 + max(30, 40))
    expect_eq("p.band(4,442).right", q.band(4, 442)[2], 6 + max(30, 0))
    # 注意：主源码 ScreenProfileTest.bandSurvivesRotation 的第 4 条断言写的是
    # `8 + maxOf(30, 0)` = 38，而按 band 的实现（右边界取 radii[1] 与 radii[2]），
    # 旋转一档后是 max(0, 10) = 10 → 18。这里按**实现**断言，差异已报给 lead / calib。
    expect_eq("r.band(6,388).right", rotated.band(6, 388)[2], 8 + max(0, 10))

    # horizontalFloorIsTheWidestBand
    floor = circle.horizontal_floor(zero)
    expect_eq("horizontalFloor", floor, (6, 6))
    for y in range(0, 466, 20):
        band = circle.band(y, y + 20)
        expect_true("band 不应比下界窄（y=%d）" % y,
                    band[0] >= floor[0] and band[2] >= floor[1])
    expect_eq("用户百分比留白是下限", circle.horizontal_floor((20, 0, 0)), (93, 93))

    # dictionaryPenLandscape
    for pen in (ScreenProfile(640, 160, 0, "rect", 4, 2, 4, 2),
                ScreenProfile(800, 240, 0, "rounded", 4, 2, 4, 2, [30, 30, 30, 30])):
        expect_true("词典笔横屏应合法：%r" % (pen,), pen.valid())
        full = pen.band(pen.top, pen.height - pen.bottom)
        expect_true("整段 band 不小于四边：%r" % (pen,),
                    full[0] >= pen.left and full[2] >= pen.right)
        expect_true("整段 band 不应过窄：%r" % (pen,), full[0] <= pen.left + 30)
    expect_eq("方屏词典笔整段 band 就是四边",
              ScreenProfile(640, 160, 0, "rect", 4, 2, 4, 2).band(2, 158), (4, 2, 4, 2))

    # scaledToKeepsProportions
    tiny = ScreenProfile(240, 240, 0, "rounded", 10, 10, 10, 10, [30, 30, 30, 30])
    scaled = tiny.scaled_to(480, 480)
    expect_true("换算后应合法", scaled is not None)
    if scaled is not None:
        expect_eq("换算宽度", scaled.width, 480)
        expect_eq("换算左边", scaled.left, 20)
        expect_eq("换算半径", scaled.radii, [60, 60, 60, 60])
    expect_eq("同尺寸换算是恒等", tiny.scaled_to(240, 240), tiny)
    tight = ScreenProfile(240, 240, 0, "rounded", 36, 36, 36, 36)
    expect_true("tight 应合法", tight.valid())
    expect_true("换算后不合法应返回 None", tight.scaled_to(90, 90) is None)
    expect_true("非法目标尺寸应返回 None", tiny.scaled_to(0, 0) is None)

    # decodeClassifiesFailures
    base = ScreenProfile(320, 320, 0)
    expect_eq("合法配置 decode(encode()) 往返", ScreenProfile.decode(base.encode()), base)
    expect_eq("空串", ScreenProfile.parse("")[1], "EMPTY")
    expect_eq("空白串", ScreenProfile.parse("   ")[1], "EMPTY")
    for malformed in ("1,2,3", "320,320,0,0,0,0,0,0,0,0,x,0",
                      "320,320,0,9,0,0,0,0,0,0,0,0", "2,320,320,0,0,0,0,0,0,0,0,0,0"):
        expect_eq("应判为串损坏：%s" % malformed,
                  ScreenProfile.parse(malformed)[1], "MALFORMED")
        expect_true("decode 应返回 None：%s" % malformed,
                    ScreenProfile.decode(malformed) is None)
    for invalid in (base.copy(rotation=-1).encode(), base.copy(left=97).encode(),
                    base.copy(right=-1).encode(),
                    base.copy(shape="circle", top=1).encode(),
                    base.copy(radii=[0, 161, 0, 0]).encode()):
        expect_eq("应判为配置不合法：%s" % invalid,
                  ScreenProfile.parse(invalid)[1], "INVALID")
        expect_true("decode 应返回 None：%s" % invalid,
                    ScreenProfile.decode(invalid) is None)
    expect_eq("合法串无错误", ScreenProfile.parse(base.encode())[1], None)

    for label, ok in (("valid 圆形", circle.valid()),
                      ("valid 圆角", q.valid()),
                      ("valid 椭圆", ScreenProfile(378, 496, 0, "ellipse").valid())):
        expect_true("%s 应该是合法的" % label, ok)

    if fails:
        for f in fails:
            print("自检失败：%s" % f)
        return 1
    print("自检通过：几何镜像与 ScreenProfileTest 的向量一致（含 band 屏幕坐标语义与夹取）")
    return 0


# ---------------------------------------------------------------- 入口

def main(argv) -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass
    args = list(argv)
    if not args:
        print(__doc__)
        return 2
    if args[0] in ("-h", "--help"):
        print(__doc__)
        return 0
    rules_path = DEFAULT_RULES
    if "--rules" in args:
        i = args.index("--rules")
        rules_path = args[i + 1]
        del args[i:i + 2]
    try:
        rules = load_rules(rules_path)
    except (OSError, ValueError, KeyError) as exc:
        print("读规则文件失败：%s" % exc)
        return 2

    if args[0] == "--selftest":
        return selftest()

    if args[0] == "--check":
        root = args[1] if len(args) > 1 else DEFAULT_SAMPLES_DIR
        problems, samples, tag_counts, band_needed = check_dir(root, rules)
        print("样本目录：%s" % root)
        print("样本数：%d（其中 %d 个真的需要 band 收进形状）" % (len(samples), band_needed))
        for tag in rules.required_scenarios:
            print("  场景 %-26s %d 个" % (tag, tag_counts.get(tag, 0)))
        if problems:
            print("发现 %d 个问题：" % len(problems))
            for item in problems:
                print("  - %s" % item)
            return 1
        print("全部通过")
        return 0

    path = args[0]
    scale = 4
    out_path = None
    if "--scale" in args:
        i = args.index("--scale")
        scale = int(args[i + 1])
        del args[i:i + 2]
    if "--out" in args:
        i = args.index("--out")
        out_path = args[i + 1]
        del args[i:i + 2]
    if scale < 1 or scale > 32:
        print("--scale 必须在 1..32")
        return 2
    try:
        sample = load_sample_file(path, rules)
    except SampleError as exc:
        print("样本结构不合法：")
        for e in exc.errors:
            print("  - %s" % e)
        return 1
    except (OSError, ValueError) as exc:
        print("读样本失败：%s" % exc)
        return 2

    errors, warnings, notes, rects, violations = check_sample(sample, rules)
    p = sample.profile
    print("样本：%s" % sample.name)
    print("  类别 %s / 来源 %s / 形状 %s / %dx%d rotation=%d"
          % (sample.category, sample.source, p.shape, p.width, p.height, p.rotation))
    print("  校准四边 left=%d top=%d right=%d bottom=%d 半径=%s 可视区 %dx%d"
          % (p.left, p.top, p.right, p.bottom, p.radii, p.w, p.h))
    print("  valid()=%s expect.invalid=%s" % (p.valid(), str(sample.invalid).lower()))
    for n in notes:
        print("  备注：%s" % n)
    for w in warnings:
        print("  警告：%s" % w)
    if rects:
        print("  控件：")
        for cid, rect in rects.items():
            print("    %-20s [%s] x=%d..%d y=%d..%d 可用宽=%d%s"
                  % (rect.title, rect.source, rect.x_left, rect.x_right, rect.y_top, rect.y_bottom,
                     rect.available_width, "（区间被覆盖）" if rect.overridden else ""))
    if violations:
        print("  越界清单：")
        for v in violations:
            print("    %s %s：%s" % (v.control, v.kind, v.detail))
    for e in errors:
        print("  错误：%s" % e)
    if out_path:
        svg = render_svg(sample, rules, rects, sample.profile.safe(rules.pad), violations, scale)
        with open(out_path, "w", encoding="utf-8") as f:
            f.write(svg)
        print("已写出 %s" % out_path)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
