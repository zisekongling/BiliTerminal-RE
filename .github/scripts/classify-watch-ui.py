#!/usr/bin/env python3
"""读手表 UI 分片产出的 profiles-*.json，区分真实断言失败与环境异常。

font_results 取值语义（与 scripts/watch-ui/fleet.py 一致）：
  0 通过；1 界面断言失败；2 环境异常/未完成/超时。
只要出现 1 就是真实断言红灯（assert）；否则只要出现 2 就是基础设施问题（infra）；
全部为 0 才是 pass；没有任何结果文件时为 unknown（按 infra 处理，避免把没跑出来当断言）。
"""
import json
import pathlib
import sys

root = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else pathlib.Path("reports/watch-ui")
values = []
for path in sorted(root.rglob("profiles-*.json")):
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        continue
    if isinstance(data, dict):
        for row in data.values():
            if isinstance(row, dict):
                values.extend(row.get("font_results", {}).values())

if 1 in values:
    print("assert")
elif 2 in values:
    print("infra")
elif values:
    print("pass")
else:
    print("unknown")
