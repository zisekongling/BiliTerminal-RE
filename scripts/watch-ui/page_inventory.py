"""发现拥有页级顶/底栏的候选；源码覆盖检查不能替代设备测试。"""
import argparse
import json
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict

ROOT = Path(__file__).resolve().parents[2]
ANDROID = "{http://schemas.android.com/apk/res/android}"
APP = "{http://schemas.android.com/apk/res-auto}"
TOP_NAMES = {"top", "topbar", "layout_top", "top_control", "shortNewTop"}
BAR_NAMES = {"manageBar", "multiEntryBar", "multiSelectBar", "cache_bottom_bar", "bottom_control",
             "bottomBar", "bottomActions", "bottomControls", "footerBar", "shortNewPanel",
             "btnPick", "btn_download", "write_msg_btn", "cardPanel", "button_container",
             "progress_container"}
SHARED = {"activity_simple_refresh", "activity_simple_main_refresh"}
RESOURCE = re.compile(r'R\.layout\.(\w+)')
VIEW_ID = re.compile(r'R\.id\.(\w+)')
PARENT = re.compile(r'\bclass\s+(\w+)\s*(?::|extends)\s*(\w+)')
COMMENT = re.compile(r'/\*.*?\*/|//[^\n]*', re.S)
# 自绘、多页面或不同控件语义的宿主，不能只通过同文件的 XML id 识别。
SPECIAL = {
    "AudioPlayerActivity": ("activity_audio_player", "page_audio_main_round", "page_audio_main_square"),
    "ShortVideoPlayerActivity": ("fragment_short_video_page", "fragment_short_video_page_new"),
    "PlayerActivity": ("activity_player",),
    "BluetoothDisguiseActivity": ("activity_disguise_bluetooth",),
    "PrivateMsgActivity": ("activity_private_msg",),
    "LocalListActivity": ("activity_simple_refresh",),
}
# 锚到屏底的一整页叠层或滚动内容，不是独立按钮栏；只排除明确审计过的 XML 节点。
NOT_A_FOOTER = {
    "activity_player": {"text_subtitle"},
    "activity_image_viewer": {"text_page"},
}


def id_of(node):
    return node.get(ANDROID + "id", "").split("/")[-1]


def screen_nodes(root, layouts, seen=()):
    # 列表行可由 adapter 动态创建，也可能内嵌到滚动容器；都不是页级栏。
    def visit(node):
        if node.tag in ("include", "ViewStub"):
            attr = "layout" if node.tag == "include" else ANDROID + "layout"
            resource = node.get(attr, "").removeprefix("@layout/")
            if resource and resource not in seen:
                for child in layouts.get(resource, ()):
                    yield from screen_nodes(child, layouts, (*seen, resource))
            return
        yield node
        if re.search(r"(ScrollView|RecyclerView|ListView|ViewPager)", node.tag):
            return
        for child in node:
            yield from visit(child)
    yield from visit(root)


def footer(node):
    key = id_of(node)
    if not key:
        return False
    h = node.get(ANDROID + "layout_height")
    anchored = (node.get(ANDROID + "layout_alignParentBottom") == "true"
                or "bottom" in node.get(ANDROID + "layout_gravity", "").split("|")
                or node.get(APP + "layout_constraintBottom_toBottomOf") == "parent")
    actionable = re.search(r"Button$", node.tag) or any(
        re.search(r"Button$", c.tag) or c.get(ANDROID + "clickable") == "true" for c in node.iter()
    )
    named = key in BAR_NAMES or bool(re.fullmatch(
        r"(bottom|footer)_?(bar|controls?|actions?|toolbar|panel)", key, re.I))
    return named or bool(anchored and actionable and h not in ("match_parent", "fill_parent"))


def discover(repo):
    source = repo / "app/src"
    layouts = defaultdict(list)
    for path in sorted(source.glob("*/res/layout*/*.xml")):
        if path.relative_to(source).parts[0] not in {"test", "androidTest", "debug"}:
            layouts[path.stem].append(ET.parse(path).getroot())
    potential = {}
    for name, variants in layouts.items():
        if name.startswith(("cell_", "item_", "dialog_")):
            continue
        found = set()
        for root in variants:
            nodes = list(screen_nodes(root, layouts, (name,)))
            if any(id_of(n) in TOP_NAMES for n in nodes):
                found.update(id_of(n) for n in nodes if footer(n) and id_of(n) not in NOT_A_FOOTER.get(name, set()))
        if found:
            potential[name] = found

    refs, ids, parents, runtime = {}, {}, {}, set()
    for path in sorted(source.glob("*/java/**/*")):
        if path.suffix not in {".kt", ".java"} or path.relative_to(source).parts[0] in {"test", "androidTest", "debug"}:
            continue
        clean = COMMENT.sub("", path.read_text(encoding="utf-8"))
        refs.setdefault(path.stem, set()).update(RESOURCE.findall(clean))
        ids.setdefault(path.stem, set()).update(VIEW_ID.findall(clean))
        parents.update(PARENT.findall(clean))
        if path.stem.endswith(("Activity", "Fragment")) and re.search(
                r"\bRoundBottomBar\s*\.\s*(?:inset|Overflow\s*\.\s*install)\s*\(", clean):
            runtime.add(path.stem)

    evidence = defaultdict(set)
    for owner, resources in refs.items():
        for name in resources & potential.keys() - SHARED:
            # 单独排除预览/通用控制器：页面注册在对应宿主里，不能把工具文件名计为页面。
            if owner.endswith(("Activity", "Fragment")):
                evidence[owner].add(name)
        for name in resources & SHARED:
            if ids[owner] & potential.get(name, set()) and owner not in {"RefreshListActivity", "RefreshMainActivity"}:
                evidence[owner].add(name)
        if owner.endswith(("Activity", "Fragment")) and ids[owner] & BAR_NAMES:
            parent = parents.get(owner, "")
            for name in refs.get(parent, set()) & SHARED:
                if ids[owner] & potential.get(name, set()):
                    evidence[owner].add(name)

    for owner in runtime:
        evidence[owner].add("runtime:RoundBottomBar")

    for owner, resources in SPECIAL.items():
        if owner in refs and all(name in layouts for name in resources):
            evidence[owner].update(resources)

    # 独立 Activity 复用父页面实现，仍需要自己的测试入口／状态。
    for _ in parents:
        changed = False
        for owner, parent in parents.items():
            if parent in evidence and owner.endswith(("Activity", "Fragment")):
                old = len(evidence[owner])
                evidence[owner].update(evidence[parent])
                changed |= len(evidence[owner]) != old
        if not changed:
            break
    owned = set().union(*evidence.values()) if evidence else set()
    for name in potential.keys() - owned - SHARED:
        evidence[f"layout:{name}"].add(name)
    return {owner: sorted(values) for owner, values in sorted(evidence.items())}


def check(candidates, roster):
    if not isinstance(roster, list):
        raise ValueError("页面覆盖清单必须是数组")
    entries = {}
    for entry in roster:
        if not isinstance(entry, dict):
            raise ValueError("页面条目必须是对象")
        uid = entry.get("id")
        if not isinstance(uid, str) or not uid or uid in entries:
            raise ValueError(f"覆盖清单缺 ID 或重复：{uid}")
        if not entry.get("activity") or not isinstance(entry.get("states"), list) or not entry["states"]:
            raise ValueError(f"覆盖清单缺页面或状态：{uid}")
        choices = [bool(entry.get(key)) for key in ("tests", "blocker", "excluded")]
        if sum(choices) != 1:
            raise ValueError(f"{uid} 必须在 tests、blocker、excluded 中选一个")
        if entry.get("tests") and (not isinstance(entry["tests"], list)
                or any(not isinstance(t, str) or not re.fullmatch(r"[\w.]+#[\w]+", t) for t in entry["tests"])):
            raise ValueError(f"{uid} 的测试名不符合 Class#method")
        entries[uid] = entry
    return sorted(set(candidates) - entries.keys()), sorted(entries.keys() - set(candidates)), entries


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("discover", "check"))
    parser.add_argument("--repo", type=Path, default=ROOT)
    parser.add_argument("--roster", type=Path, default=ROOT / "scripts/watch-ui/page-roster.json")
    parser.add_argument("--require-complete", action="store_true",
                        help="未实现的页面退出 3（覆盖缺口，不是产品断言失败）")
    args = parser.parse_args()
    try:
        candidates = discover(args.repo)
        if args.command == "discover":
            print(json.dumps(candidates, ensure_ascii=False, indent=2))
            return 0
        added, obsolete, entries = check(candidates, json.loads(args.roster.read_text(encoding="utf-8")))
        for item in added:
            print(f"未审查页面：{item}（{', '.join(candidates[item])}）")
        for item in obsolete:
            print(f"待重新核对的清单项：{item}")
        for item, entry in entries.items():
            if entry.get("blocker"):
                print(f"未验证页面：{item}（{entry['blocker']}）")
        if added or obsolete:
            return 2
        return 3 if args.require_complete and any(e.get("blocker") for e in entries.values()) else 0
    except (OSError, ValueError, ET.ParseError) as exc:
        print(f"页面覆盖清单无效：{exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
