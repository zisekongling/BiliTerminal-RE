"""menu.wheel_v2：只校验主菜单几何、分页与预选，不接受动作或菜单数据。"""

from math import isfinite

_ENUMS = {"paging": ("fixedPolesCyclic", "adaptive"), "centerPreview": ("label", "page")}
_NUMBERS = {"innerRadiusFraction": (0.15, 0.65), "outerRadiusFraction": (0.70, 1.0), "sectorGapDeg": (0, 12)}


def validate(obj: object) -> None:
    if not isinstance(obj, dict):
        raise ValueError("menu.wheel_v2 必须是对象")
    for key, value in obj.items():
        if key in _ENUMS:
            if not isinstance(value, str) or value not in _ENUMS[key]:
                raise ValueError(f"menu.wheel_v2.{key} 选项无效")
        elif key in _NUMBERS:
            low, high = _NUMBERS[key]
            # 先比较范围，超大 JSON 整数也不会因转 float 溢出；布尔值不是几何数值。
            if type(value) not in (int, float) or not low <= value <= high or not isfinite(value):
                raise ValueError(f"menu.wheel_v2.{key} 需要范围 [{low}, {high}] 的有限数值")
        else:
            raise ValueError(f"menu.wheel_v2: 不支持字段 {key}")
