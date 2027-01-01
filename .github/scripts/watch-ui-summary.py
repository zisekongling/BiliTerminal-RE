#!/usr/bin/env python3
"""列出各分片 profiles-*.json 里未通过的「配置档 / 系统字号 / 用例」，写进 Step Summary。

状态语义与 scripts/watch-ui/fleet.py 一致：0 通过；1 界面断言失败；2 环境异常/未完成。
"""
import json
import pathlib
import sys


def main():
    root = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else pathlib.Path("reports/watch-ui")
    rows = []
    for path in sorted(root.rglob("profiles-*.json")):
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        if not isinstance(data, dict):
            continue
        for profile, row in sorted(data.items()):
            if not isinstance(row, dict):
                continue
            fonts = row.get("font_results") or {}
            pages = row.get("page_results") or {}
            for font, state in sorted(fonts.items()):
                if state == 0:
                    continue
                label = "界面断言失败" if state == 1 else "环境异常/未完成（非界面断言）"
                cases = [c for c, v in (pages.get(font) or {}).items() if v == state]
                if not cases:
                    cases = ["（无逐用例明细）"]
                for case in sorted(cases):
                    rows.append(f"- `{profile}` / 字号 `{font}` / **{label}** / `{case}`")
    print("\n".join(rows) if rows else "- 无失败明细")


if __name__ == "__main__":
    main()
