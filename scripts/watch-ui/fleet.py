"""检查 UI 仪器结果，把覆盖状态按机型逐行还原，不把面板 PPI 或模拟档当成实机档。"""
import argparse
import base64
from collections import Counter, defaultdict
import csv
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import sys

from ci_profiles import SYSTEM_FONT_SCALES
from run_profile import load_profiles, load_required_cases

SCHEMA = 1
SHAPES = {"圆形": "round", "方形": "square", "长方形": "square", "矩形": "square"}
CONFIRMED = {"round", "square"}


def posint(v):
    return type(v) is int and v > 0


def check_catalog(doc):
    if not isinstance(doc, dict) or doc.get("schema") != SCHEMA:
        raise ValueError("机型目录版本不符")
    rows = doc.get("rows")
    if not isinstance(rows, list) or not rows or len(rows) != doc.get("source_rows"):
        raise ValueError("机型目录为空或行数与来源不符")
    if not re.fullmatch(r"[0-9a-f]{64}", str(doc.get("source_sha256"))):
        raise ValueError("缺少机型表来源摘要")
    for row in rows:
        if not isinstance(row, list) or len(row) != 3:
            raise ValueError("无效机型目录行")
        panel, known_apis, exact = row
        if panel is not None:
            if not isinstance(panel, list) or len(panel) != 3 or panel[0] not in CONFIRMED:
                raise ValueError("屏形记录有误")
            if not all(posint(v) for v in panel[1:]):
                raise ValueError("屏幕像素必须为正整数")
        if not isinstance(known_apis, list) or not all(posint(v) for v in known_apis):
            raise ValueError("Android API 列有误")
        if not isinstance(exact, list):
            raise ValueError("实测配置列有误")
        for item in exact:
            if (not isinstance(item, list) or len(item) != 5 or item[0] not in CONFIRMED
                    or not all(posint(v) for v in item[1:])):
                raise ValueError("实测配置列有误")
    return rows


def panel_key(row):
    shape = SHAPES.get(row["屏幕形状"].strip())
    pattern = re.fullmatch(r"(\d+)\s*[xX×*]\s*(\d+)", row["分辨率"].strip())
    if not shape or not pattern:
        return None
    width, height = sorted(map(int, pattern.groups()))
    if min(width, height) <= 0 or (shape == "round" and width != height):
        return None
    return [shape, width, height]


def import_csv(source, supplements=None, measured=None):
    """输入数据不入库。记录公开补据和 ADB 逻辑密度时，两者必须分开。"""
    with source.open(encoding="utf-8-sig", newline="") as f:
        models = list(csv.DictReader(f))
    supplements = supplements or {}
    measured = measured or {}
    rows = []
    for n, row in enumerate(models, 1):
        key = (row["品牌"], row["机型"])
        panel = supplements.get(key, panel_key(row))
        apis = sorted({int(v) for v in re.findall(r"\d+", row["SDK"]) if int(v) > 0})
        rows.append([panel, apis, [list(item) for item in measured.get(n, ())]])
    if any(not 1 <= n <= len(rows) for n in measured):
        raise ValueError("实测表有来源表不存在的行号")
    doc = {"schema": SCHEMA, "source_rows": len(rows),
           "source_sha256": hashlib.sha256(source.read_bytes()).hexdigest(), "rows": rows}
    check_catalog(doc)
    return doc, models


def profile_index(profiles):
    index = defaultdict(list)
    for key, row in profiles.items():
        panel = row["shape"], int(row["width_px"]), int(row["height_px"])
        index[panel].append((key, int(row["density_dpi"])))
    return index


def load_results(root):
    reports = {}
    for file in sorted(root.rglob("profiles-*.json")):
        data = json.loads(file.read_text(encoding="utf-8"))
        if not isinstance(data, dict) or reports.keys() & data.keys():
            raise ValueError("存在重复或无效的 UI 结果")
        reports.update(data)
    return reports


def result_for(results, key, api=None, cases=None):
    row = results.get(key)
    if not isinstance(row, dict) or not posint(row.get("api")) or (api is not None and row["api"] != api):
        return "未跑"
    group = row.get("font_results")
    if not isinstance(group, dict) or set(group) != set(SYSTEM_FONT_SCALES):
        return "未跑"
    if any(type(value) is not int or value not in (0, 1, 2) for value in group.values()):
        return "未跑"
    if cases is not None:
        details = row.get("page_results")
        if not isinstance(details, dict) or set(details) != set(group):
            return "未跑"
        for font, by_case in details.items():
            if (not isinstance(by_case, dict) or set(by_case) != set(cases) or
                    any(type(n) is not int or n not in (0, 1, 2) for n in by_case.values()) or
                    max(by_case.values()) != group[font]):
                return "未跑"
    if 2 in group.values():
        return "环境异常"
    return "界面失败" if 1 in group.values() else "通过"


def cover(rows, profiles, results, cases=None):
    index = profile_index(profiles)
    for n, (panel, apis, checked) in enumerate(rows, 1):
        candidates = index.get(tuple(panel or ()), ())
        simulated = ",".join(name for name, _ in candidates)
        if not checked:
            if not panel:
                yield n, "缺屏形或分辨率", simulated
            else:
                yield n, "缺实测逻辑 DPI/API", simulated
            continue
        # 确认每个上报过的 SDK。多固件在不同屏形、DPI 或分辨率下要分别跑。
        if not apis or not set(apis).issubset({row[4] for row in checked}):
            yield n, "缺部分 SDK 实测配置", simulated
            continue
        statuses, run_ids = [], set()
        for shape, width, height, dpi, api in checked:
            matched = [name for name, d in index.get((shape, width, height), ()) if d == dpi]
            if not matched:
                statuses.append("未配置模拟器档")
                continue
            run_ids.update(matched)
            statuses.extend(result_for(results, name, api, cases) for name in matched)
        status = next((state for state in ("环境异常", "界面失败", "未配置模拟器档", "未跑")
                       if state in statuses), "通过")
        yield n, status, ",".join(sorted(run_ids))


def optional_rows(path, header, item):
    if path is None:
        return
    with path.open(encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        if set(reader.fieldnames or ()) != set(header):
            raise ValueError(f"补充表表头不符，应为 {','.join(header)}")
        yield from (item(row) for row in reader)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    build = sub.add_parser("import", help="由本地机型表生成私密 CI 目录和逐行对照，不打印机型")
    build.add_argument("source", type=Path)
    build.add_argument("--supplements", type=Path)
    build.add_argument("--measured", type=Path)
    build.add_argument("--secret-file", type=Path, required=True)
    build.add_argument("--review", type=Path, required=True)
    check = sub.add_parser("check", help="检查实际 UI 执行结果")
    check.add_argument("--results", type=Path, required=True)
    check.add_argument("--full", action="store_true")
    args = parser.parse_args()
    profiles = load_profiles()

    if args.action == "import":
        supplemental = dict(optional_rows(args.supplements, ("brand", "model", "shape", "width_px", "height_px"),
            lambda r: ((r["brand"], r["model"]), [r["shape"], int(r["width_px"]), int(r["height_px"])])))
        observed = defaultdict(set)
        for number, signature in optional_rows(args.measured, ("row", "shape", "width_px", "height_px", "density_dpi", "api"),
            lambda r: (int(r["row"]), (r["shape"], int(r["width_px"]), int(r["height_px"]),
                                      int(r["density_dpi"]), int(r["api"])))):
            observed[number].add(signature)
        doc, models = import_csv(args.source, supplemental, observed)
        blob = base64.b64encode(gzip.compress(json.dumps(doc, separators=(",", ":")).encode(), mtime=0))
        if len(blob) > 48 * 1024:
            raise ValueError("精简目录超出单个 Actions secret 容量")
        args.secret_file.write_bytes(blob)
        with args.review.open("w", encoding="utf-8-sig", newline="") as f:
            writer = csv.writer(f)
            writer.writerow(["原表数据行", "品牌", "机型", "设备代号", "SDK", "面板屏形",
                             "面板分辨率", "全覆盖状态", "可先跑的几何档"])
            for n, status, geometric in cover(doc["rows"], profiles, {}):
                model, (panel, _, _) = models[n - 1], doc["rows"][n - 1]
                # 防止打开私密 CSV 时让机型文本变成电子表格公式。
                safe = lambda v: "'" + v if v.startswith(("=", "+", "-", "@", "\t", "\r", "\n")) else v
                writer.writerow([n, *(safe(model[k]) for k in ("品牌", "机型", "设备代号", "SDK")),
                                 panel[0] if panel else "", f"{panel[1]}×{panel[2]}" if panel else "",
                                 status, geometric])
        print(f'已录入 {doc["source_rows"]} 行；源表与逐行对照不要提交到公开仓库。')
        return 0

    results = load_results(args.results)
    cases = load_required_cases()
    if not args.full:
        states = {name: result_for(results, name, cases=cases) for name in sorted(profiles)}
        for name, state in states.items():
            print(f"{name}: {state}")
        return int(any(state != "通过" for state in states.values()))
    payload = os.environ.get("WATCH_FLEET_CATALOG")
    if not payload:
        print("全表覆盖失败：未配置 WATCH_FLEET_CATALOG，不允许当成已全测。", file=sys.stderr)
        return 2
    try:
        doc = json.loads(gzip.decompress(base64.b64decode(payload.strip(), validate=True)))
        states = Counter(status for _, status, _ in cover(check_catalog(doc), profiles, results, cases))
    except (ValueError, TypeError, OSError, EOFError) as exc:
        # 不把 secret、机型或 JSON 解析时可能包含的原文写到公开日志。
        print(f"全表覆盖失败：私密目录无效（{type(exc).__name__}）", file=sys.stderr)
        return 2
    if os.environ.get("GITHUB_ACTIONS") == "true":
        unresolved = sorted(status for status in states if status != "通过")
        print("全表覆盖未达标：" + "、".join(unresolved) if unresolved else "全表覆盖通过")
    else:
        print("全表计数：", "；".join(f"{status} {count}" for status, count in sorted(states.items())))
    return int(sum(states.values()) != states["通过"])


if __name__ == "__main__":
    raise SystemExit(main())
