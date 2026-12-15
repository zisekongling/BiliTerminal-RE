"""P0 公开版静态清单。只记录声明和候选引用，运行时结果由设备另行采集。"""
import hashlib
import itertools
import json
import re
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / "app/src/main"
JAVA = MAIN / "java/com/RobinNotBad/BiliClient"
RES = MAIN / "res"
OUT = ROOT / "outputs/theme-audit/inventory"

# 角色和不应联动的对照属性供采样选点，不能作为实测结论。
ROLES = {
    "color_mode": ("窗口明暗", "标题字号"), "theme_color": ("语义颜色", "正文行距"),
    "ui_style": ("组件样式", "窗口明暗"), "menu_style": ("菜单布局", "下载列表标题"),
    "card_corner": ("卡片与按钮圆角", "文字颜色"), "card_stroke": ("卡片描边", "卡片圆角"),
    "text_spacing": ("正文行距", "按钮行距"), "ambient_glow": ("窗口光晕", "卡片描边"),
    "ambient_source": ("光晕方向", "标题字号"), "glass": ("玻璃背景", "菜单布局"),
    "glass_preset": ("玻璃表面", "正文行距"), "bg_fit": ("背景缩放", "标题字号"),
    "bg_scrim": ("背景遮罩", "卡片圆角"), "font_size_scale": ("文字大小", "卡片底色"),
    "ui_size": ("界面密度", "主题选项"), "ui_density": ("绝对密度", "主题选项"),
    "padding": ("窗口留白", "开关类型"), "video_card_style": ("视频卡布局", "菜单布局"),
    "round": ("圆屏安全区", "配色"), "round_list": ("列表曲率", "顶栏颜色"),
    "landscape": ("屏幕方向", "配色"), "immersive": ("系统栏", "按钮圆角"),
    "topbar_height": ("顶栏高度", "标题颜色"), "island": ("顶栏状态", "卡片圆角"),
    "layout_reset": ("布局默认值", "配色"), "layout_preview": ("预览入口", "存储值"),
    "marquee": ("文字滚动", "卡片圆角"), "dialog_marquee": ("弹窗标题滚动", "列表字号"),
    "load_transition": ("加载渐入", "配色"), "emote": ("表情动画", "配色"),
    "card_duration": ("视频时长角标", "标题颜色"), "dialog_row": ("弹窗操作排列", "菜单布局"),
    "page_motion": ("页面转场", "配色"), "splash_text": ("启动文字", "菜单布局"),
}
for name in ("font_pick", "font_download", "font_restore"):
    ROLES[name] = ("字体选择与恢复", "卡片底色")
for name in ("bg_pick", "bg_manage", "bg_clear"):
    ROLES[name] = ("背景列表", "正文行距")


def values(text, pattern):
    match = re.search(pattern, text, re.S)
    if not match:
        raise ValueError(f"缺失声明 {pattern}")
    return [s.strip() for s in match[1].split(",") if s.strip()]


def matrix(sources):
    settings = sources["activity/settings/SettingGroupActivity.kt"]
    schemes = values(settings, r"Options\.THEME -> listOf\(.*?\) to listOf\((.*?)\)")
    axes = {}
    for module in ("ColorScheme", "UiStyle", "ColorMode", "GlassPreset"):
        text = sources[f"ui/appearance/{module}.kt"]
        names = schemes if module == "ColorScheme" else values(text, r"val VALUES = listOf\((.*?)\)")
        constants = dict(re.findall(r'const val (\w+) = "([^"]+)"', text))
        axis = [constants[name.split(".")[-1]] for name in names]
        if module == "GlassPreset":
            axis.insert(0, "off")
        if not axis or len(axis) != len(set(axis)):
            raise ValueError(f"空轴或重复选项 {module}")
        axes[module] = axis
    return [dict(zip(axes, choices)) for choices in itertools.product(*axes.values())]


def settings_inventory(sources):
    tree = sources["activity/settings/AppearanceTree.kt"]
    constants = {}
    for file, source in sources.items():
        if file.startswith("ui/appearance/") or file in ("util/SettingsKeys.kt", "util/SharedPreferencesUtil.java"):
            for name, value in re.findall(r'(?:const val|final String)\s+(\w+)\s*=\s*("[^"\n]*"|[\w.]+)', source):
                owner = Path(file).stem
                if value.isidentifier() and value.isupper():
                    value = owner + "." + value
                constants[owner + "." + name] = value

    def resolve(key):
        seen = set()
        while key in constants and key not in seen:
            seen.add(key)
            key = constants[key]
        return key.strip('"')

    result = {}
    starts = list(re.finditer(r'\bNode\(\s*"(\w+)",\s*(GROUP_\w+),\s*Kind\.(\w+),', tree))
    for index, node in enumerate(starts):
        name, group, kind = node.groups()
        if kind == "TITLE":
            continue
        if name in result:
            raise ValueError(f"节点重复 {name}")
        stop = starts[index + 1].start() if index + 1 < len(starts) else len(tree)
        block = tree[node.start():stop].split("\n        )", 1)[0]
        keys = re.findall(r'\b(?:SettingsKeys\.\w+|\w+\.KEY\w*|SharedPreferencesUtil\.LOAD_TRANSITION)\b',
                          block.split("default =")[0])
        if name.startswith("bg_") and not keys:
            keys = ["BackgroundImage.KEY_LIST", "BackgroundImage.KEY_PATH"]
        if name.startswith("font_") and not keys:
            keys = ["SettingsKeys.FONT_SIZE_SCALE" if name == "font_size_scale" else "FontStyle.KEY_PATH"]
        default = re.search(r'default = ("[^"]*"|[\w.]+)', block)
        effect = re.search(r'Effect\.(\w+)', block)
        options = re.search(r'Options\.(\w+)', block)
        result[name] = dict(line=tree.count("\n", 0, node.start()) + 1, group=group, kind=kind,
                            keys={k: resolve(k) for k in keys},
                            default=resolve(default[1].removesuffix(".toString")) if default else None,
                            effect=effect[1] if effect else None, options=options[1] if options else None,
                            role=ROLES.get(name, (None, None))[0], control=ROLES.get(name, (None, None))[1])
    if not result or len(starts) != len(re.findall(r'^\s*Node\(', tree, re.M)):
        raise ValueError("节点解析不完整")
    return result


def resources():
    styles, layouts = {}, {}
    for path in sorted(RES.glob("values*/*.xml")):
        for style in ET.parse(path).getroot().findall("style"):
            name = style.get("name")
            styles.setdefault(name, []).append(dict(
                file=path.relative_to(RES).as_posix(), parent=style.get("parent", name.rpartition(".")[0]),
                items={item.get("name"): item.text for item in style.findall("item")}))
    for path in sorted(RES.glob("layout*/*.xml")):
        views = []
        for index, view in enumerate(ET.parse(path).iter()):
            attrs = {key.replace("{http://schemas.android.com/apk/res/android}", "")
                     .replace("{http://schemas.android.com/apk/res-auto}", "app:"): value
                     for key, value in view.attrib.items()}
            views.append(dict(index=index, tag=view.tag, id=attrs.get("id"), style=attrs.get("style"),
                              role=attrs.get("textAppearance"), attrs=attrs,
                              literals=[k for k, v in attrs.items() if re.fullmatch(r"#[0-9a-fA-F]+|\d+(\.\d+)?sp", v)]))
        layouts[path.relative_to(RES).as_posix()] = views
    return styles, layouts


def references(sources):
    pattern = re.compile(r"\b(?:SettingsKeys\.\w+|AppearanceTree\.Effect\.\w+|AppearanceManager\.\w+|"
                         r"R\.layout\.\w+|R\.attr\.\w+|setBackground\w*|setTextColor|setTextSize|"
                         r"(?:UiStyle|CardStyle|CardStrokeStyle|CornerStyle|TextLineSpacing|FontStyle|"
                         r"AmbientGlow|GlassStyle|GlassPreset|BackgroundImage|MenuStyle|ColorScheme|ColorMode)\.\w+|"
                         r"setLineSpacing|setCardBackgroundColor|setOnHierarchyChangeListener|"
                         r"(?:MaterialCardView|MaterialButton|MaterialSwitch|TextView|ImageView)(?=\())\b")
    hits = {}
    for path, source in sources.items():
        for line, text in enumerate(source.splitlines(), 1):
            if text.lstrip().startswith(("//", "*", "/*", "import ")):
                continue
            for token in set(pattern.findall(text)):
                hits.setdefault(token, []).append(f"{path}:{line}")
    return hits


def main():
    sources = {p.relative_to(JAVA).as_posix(): p.read_text(encoding="utf-8")
               for p in sorted(JAVA.rglob("*")) if p.suffix in {".kt", ".java"}}
    settings = settings_inventory(sources)
    styles, layouts = resources()
    plan = matrix(sources)
    hits = references(sources)
    for item in settings.values():
        effect = item["effect"]
        item["branches"] = hits.get(f"AppearanceTree.Effect.{effect}", [])
        modules = {key.split(".")[0] for key in item["keys"] if ".KEY" in key}
        modules.update({"THEME": ["ColorScheme"], "GLASS": ["GlassStyle"],
                        "AMBIENT_GLOW": ["AmbientGlow"]}.get(effect, []))
        item["references"] = sorted(token for token in hits
                                    if token in item["keys"] or token.split(".")[0] in modules)
    missing = [name for name, item in settings.items() if not item["role"]]
    summary = dict(layouts=len(layouts), styles=len(styles), nodes=len(settings), unmapped=missing,
                   configurations=len(plan), titleWithoutSize=sum(
                       v["role"] == "@style/TextAppearance.ReBili.PageTitle" and "textSize" not in v["attrs"]
                       for views in layouts.values() for v in views))
    OUT.mkdir(parents=True, exist_ok=True)
    hashes = {}
    for name, data in dict(settings=settings, styles=styles, layouts=layouts, references=hits, matrix=plan).items():
        raw = json.dumps(data, ensure_ascii=False, indent=2, sort_keys=True).encode()
        (OUT / f"{name}.json").write_bytes(raw)
        hashes[name] = hashlib.sha256(raw).hexdigest()
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    (OUT / "manifest.json").write_text(json.dumps(dict(commit=commit, sha256=hashes, summary=summary),
                                                 ensure_ascii=False, indent=2), encoding="utf-8")
    print(summary)


if __name__ == "__main__":
    main()
