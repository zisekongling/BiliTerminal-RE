#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把服务端 ``/admin/api/display/export`` 导出的屏幕样本落到测试资源里。

用法（Windows 上务必带 ``-X utf8``）::

    python -X utf8 scripts/import_display_samples.py <export.json>
    python -X utf8 scripts/import_display_samples.py <export.json> --dry-run
    python -X utf8 scripts/import_display_samples.py <export.json> --source cloud-approved

输入：导出接口给的 JSON **数组**；也接受 ``{"samples": [...]}`` / ``{"items": [...]}`` /
``{"data": [...]}`` / ``{"records": [...]}`` 这四种包装。

做的事（任何一步不合格，这条样本整条拒绝，不落盘）：

1. **脱敏检查**：整棵 JSON 树里出现禁字段（``sampleId`` / ``raw`` / ``result`` / ``layout`` /
   ``install_id`` / ``uid`` / ``cookie`` / ``token`` …，清单来自 ``layout-rules.json`` 的
   ``contract.forbiddenKeys``）或 IP 样式字符串，就拒绝。
2. **格式检查**：按契约 §6 严格解析（复用 ``display_profile_preview.parse_sample``），字段多一个少一个、
   类型不对、枚举越界都拒绝。
3. **几何与语义检查**：复用 ``display_profile_preview.check_sample``，与 ``--check`` 和 Kotlin 单测同一套规则。
4. **落盘**：按 ``category`` 落到 ``<root>/<category>/<name>.json``；重名（文件或样本名）自动加序号
   ``-2`` / ``-3``……并**同步改写 ``name`` 字段**（Kotlin 加载器要求 ``name`` 必须等于文件名）。
   目标文件已存在且内容完全一致时跳过，不产生重复样本。
5. **重写 ``index.txt``**：保留原有注释行，清单部分按实际文件重新生成（Kotlin 测试与 ``--check`` 都断言两者一致）。
6. **收尾校验**：跑一遍 ``display_profile_preview.check_dir``，有问题就以退出码 1 结束。

规则口径与 Kotlin 测试、预览工具完全一致：都来自 ``docs/display-samples.md`` §7 与
``app/src/test/resources/display-profiles/layout-rules.json``。
**如需改规则，先改 docs/display-samples.md §7。**

退出码：0 全部落盘且目录校验通过；1 有样本被拒绝或目录校验有问题；2 参数或输入本身读不了。
"""

import argparse
import json
import os
import re
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

import display_profile_preview as preview  # noqa: E402  （同目录脚本，直接复用规则与校验）

# 样本名要能直接当文件名：字母数字开头，只含字母数字 . _ -，长度 ≤ 64
NAME_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")

WRAPPER_KEYS = ("samples", "items", "data", "records")

INDEX_HEADER = [
    "# 屏幕样本清单（scripts/import_display_samples.py 生成）",
    "# 每行一个相对 display-profiles/ 的路径，用 / 分隔；# 开头是注释。",
    "# Kotlin 单测与 display_profile_preview.py --check 都要求它与实际文件完全一致。",
]


# ---------------------------------------------------------------- 输入

def iter_entries(payload):
    """从导出结果里取出样本数组。"""
    if isinstance(payload, list):
        return payload
    if isinstance(payload, dict):
        for key in WRAPPER_KEYS:
            value = payload.get(key)
            if isinstance(value, list):
                return value
        raise SystemExit("输入既不是数组，也没有 %s 之一" % "/".join(WRAPPER_KEYS))
    raise SystemExit("输入不是 JSON 数组或对象")


def load_export(path):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except OSError as exc:
        raise SystemExit("读不了导出文件 %s：%s" % (path, exc))
    except ValueError as exc:
        raise SystemExit("导出文件不是合法 JSON：%s" % exc)


# ---------------------------------------------------------------- 脱敏

def scan_forbidden(node, where, forbidden, problems):
    """整棵 JSON 树扫一遍：禁字段 + IP 样式字符串。"""
    if isinstance(node, dict):
        for key, value in node.items():
            if key in forbidden:
                problems.append("%s 出现禁字段 %s（导出必须脱敏）" % (where, key))
            scan_forbidden(value, "%s.%s" % (where, key), forbidden, problems)
    elif isinstance(node, list):
        for index, value in enumerate(node):
            scan_forbidden(value, "%s[%d]" % (where, index), forbidden, problems)
    elif isinstance(node, str):
        if preview.IP_RE.search(node):
            problems.append("%s 的字符串里出现 IP 样式内容（导出必须脱敏）" % where)


# ---------------------------------------------------------------- 命名

def collect_existing(root):
    """已占用的样本名 + 已有内容指纹（去重与重命名都要用）。

    指纹**忽略 name 字段**：重名加序号会改写落盘样本的 name，靠 name 比对会让同一份导出
    第二次导入时又生成一个 ``-3``。
    """
    names = set()
    signatures = {}
    for path in preview.iter_sample_files(root):
        rel = os.path.relpath(path, root).replace("\\", "/")
        stem = os.path.splitext(os.path.basename(path))[0]
        names.add(stem)
        try:
            with open(path, encoding="utf-8") as f:
                obj = json.load(f)
        except (OSError, ValueError):
            continue
        if isinstance(obj, dict):
            if isinstance(obj.get("name"), str):
                names.add(obj["name"])
            signatures[signature(obj)] = rel
    return names, signatures


def pick_name(root, category, name, taken_names):
    """重名加序号：返回 (最终名字, 落盘路径)。"""
    index = 1
    while True:
        candidate = name if index == 1 else "%s-%d" % (name, index)
        path = os.path.join(root, category, candidate + ".json")
        if candidate not in taken_names and not os.path.exists(path):
            return candidate, path
        index += 1
        if index > 999:
            raise SystemExit("重名太多，放弃：%s/%s" % (category, name))


def canonical(obj):
    return json.dumps(obj, sort_keys=True, ensure_ascii=False)


def signature(entry):
    """内容指纹：忽略 name（重命名会改写它），其余字段全部参与。"""
    return canonical({k: v for k, v in entry.items() if k != "name"})


# ---------------------------------------------------------------- 主流程

def main(argv):
    parser = argparse.ArgumentParser(description="导入服务端导出的屏幕样本")
    parser.add_argument("export", help="导出接口给的 JSON 文件")
    parser.add_argument("--root", default=preview.DEFAULT_SAMPLES_DIR,
                        help="样本根目录（默认 app/src/test/resources/display-profiles）")
    parser.add_argument("--rules", default=None,
                        help="规则文件（默认 <root>/layout-rules.json）")
    parser.add_argument("--source", default=None,
                        help="强制改写每条样本的 source（例如 cloud-approved）")
    parser.add_argument("--dry-run", action="store_true", help="只检查不落盘")
    parser.add_argument("--verbose", action="store_true", help="拒绝时展开全部错误")
    args = parser.parse_args(argv)

    root = os.path.abspath(args.root)
    rules_path = args.rules or os.path.join(root, "layout-rules.json")
    if not os.path.exists(rules_path):
        rules_path = preview.DEFAULT_RULES
    rules = preview.load_rules(rules_path)
    forbidden = set(rules.contract["forbiddenKeys"])
    categories = list(rules.contract["categories"])

    entries = iter_entries(load_export(args.export))
    taken_names, signatures = collect_existing(root)

    accepted = []
    rejected = []
    skipped = []

    for index, raw in enumerate(entries):
        label = "#%d" % index
        if not isinstance(raw, dict):
            rejected.append((label, ["样本不是 JSON 对象"]))
            continue
        entry = dict(raw)
        if args.source:
            entry["source"] = args.source

        problems = []
        scan_forbidden(entry, "样本", forbidden, problems)
        if problems:
            rejected.append((label, problems))
            continue

        name = entry.get("name")
        category = entry.get("category")
        if not isinstance(name, str) or not NAME_RE.match(name) or ".." in name:
            rejected.append((label, ["name 必须是能当文件名的字符串（收到 %r）" % (name,)]))
            continue
        if not isinstance(category, str) or category not in categories:
            rejected.append((label, ["category 必须是 %s 之一（收到 %r）"
                                    % ("/".join(categories), category)]))
            continue

        # 内容已经存在（忽略 name，重命名会改写它）→ 跳过，不产生重复样本
        sig = signature(entry)
        if sig in signatures:
            skipped.append(signatures[sig])
            continue

        final_name, path = pick_name(root, category, name, taken_names)
        if final_name != name:
            entry["name"] = final_name
        rel = "%s/%s.json" % (category, final_name)

        # 格式：契约 §6 严格解析
        try:
            sample = preview.parse_sample(entry, rel, rules)
        except preview.SampleError as exc:
            rejected.append((label, exc.errors))
            continue
        except (ValueError, TypeError) as exc:
            rejected.append((label, ["解析失败：%s" % exc]))
            continue

        # 几何与语义：与 --check / Kotlin 单测同一套
        errors, _warnings, _notes, _rects, _violations = preview.check_sample(sample, rules)
        if errors:
            rejected.append((label, errors))
            continue

        taken_names.add(final_name)
        signatures[sig] = rel
        accepted.append((rel, path, entry, name, final_name))

    # ---- 落盘
    written = []
    if not args.dry_run:
        for rel, path, entry, _old, _new in accepted:
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "w", encoding="utf-8", newline="\n") as f:
                f.write(json.dumps(entry, ensure_ascii=False, indent=2) + "\n")
            written.append(rel)
        rebuild_index(root)

    # ---- 汇报
    for rel, _path, _entry, old, new in accepted:
        if old != new:
            print("改名 %s -> %s（重名加序号）" % (old, new))
        print("接受 %s%s" % (rel, "（dry-run，未落盘）" if args.dry_run else ""))
    for rel in skipped:
        print("跳过 %s（已存在且内容一致）" % rel)
    for label, problems in rejected:
        # 一条坏样本可能带几十条几何错误，日志里只留前 3 条，完整清单用 --verbose 看
        head = "；".join(problems[:3])
        if len(problems) > 3:
            head += "；……另有 %d 条%s" % (len(problems) - 3, "（--verbose 展开）" if args.verbose else "")
        print("拒绝 %s：%s" % (label, head))
        if args.verbose:
            for extra in problems[3:]:
                print("    - %s" % extra)

    print("合计：接受 %d、跳过 %d、拒绝 %d" % (len(accepted), len(skipped), len(rejected)))

    # ---- 收尾：目录级校验（dry-run 时也跑一遍，能提前发现问题）
    problems, samples, _tags, band_needed = preview.check_dir(root, rules)
    if problems:
        print("目录校验有问题：")
        for problem in problems:
            print("  " + problem)
    else:
        print("目录校验通过：%d 个样本，其中 %d 个真的需要 band 收进形状"
              % (len(samples), band_needed))

    if rejected or problems:
        return 1
    return 0


def rebuild_index(root):
    """保留原有注释行，清单部分按实际文件重新生成。"""
    index_path = os.path.join(root, "index.txt")
    comments = []
    if os.path.exists(index_path):
        with open(index_path, encoding="utf-8") as f:
            comments = [line.rstrip("\n") for line in f if line.strip().startswith("#")]
    if not comments:
        comments = list(INDEX_HEADER)
    rels = sorted(os.path.relpath(p, root).replace("\\", "/")
                  for p in preview.iter_sample_files(root))
    with open(index_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(comments + rels) + "\n")


if __name__ == "__main__":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except (AttributeError, ValueError):
        pass
    sys.exit(main(sys.argv[1:]))
