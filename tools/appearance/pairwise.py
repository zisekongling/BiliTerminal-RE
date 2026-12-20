"""P1 两两组合生成器（IPOG 贪心确定性实现）与高风险组合强插。"""
import itertools
import random

# 除 168 核心矩阵外的正交维度（能量风格已下线，规格：2026-12-15-appearance-audit.md §3.1）
SECONDARY_DIMENSIONS = {
    "cornerRadius": ["square", "rounded"],
    "cardStroke": ["theme", "thin", "bold"],
    "textLineSpacing": ["standard", "compact"],
    "menuStyle": ["follow", "icon", "text"],
    "videoCardStyle": ["compact", "big", "bili"],
    "ambientGlow": [False, True],
    "backgroundImage": [False, True],
    "screenShape": ["round", "square", "rect"],
    "fontScale": [0.5, 1.0, 2.0],
}

# §3.2 必测高风险交互组合（强制追加，不依赖两两随机覆盖）
HIGH_RISK_COMBINATIONS = [
    dict(
        id="HR01_classic_glass_rounded",
        ruleRef="§3.2.1",
        desc="经典 × 玻璃三档 × 圆角",
        cases=[
            dict(uiStyle="classic", glassPreset=preset, cornerRadius="rounded", colorMode="dark")
            for preset in ("balanced", "steady", "crystal")
        ],
    ),
    dict(
        id="HR02_styles_stroke_modes",
        ruleRef="§3.2.2",
        desc="三种风格 × 描边 × 亮暗",
        cases=[
            dict(uiStyle=style, cardStroke=stroke, colorMode=mode)
            for style in ("m3", "classic", "m3_strict")
            for stroke in ("theme", "thin", "bold")
            for mode in ("dark", "light")
        ],
    ),
    dict(
        id="HR03_font_spacing_reuse",
        ruleRef="§3.2.3",
        desc="自定义字体 × 紧凑行距 × 列表复用",
        cases=[dict(customFont=True, textLineSpacing="compact", listReuse=True)],
    ),
    dict(
        id="HR04_classic_menu_switch",
        ruleRef="§3.2.4",
        desc="经典 × 菜单跟随 × 设置开关",
        cases=[
            dict(uiStyle="classic", menuStyle="follow", checkSwitch=True),
            dict(uiStyle="m3", menuStyle="follow", checkSwitch=True),
            dict(uiStyle="classic", menuStyle="icon", checkSwitch=True),
        ],
    ),
    dict(
        id="HR05_round_bigfont_padding",
        ruleRef="§3.2.5",
        desc="圆屏 × 大字体 × 自定义边距",
        cases=[dict(screenShape="round", roundAdapt=True, fontScale=2.0, paddingPercent="5,7,9")],
    ),
    dict(
        id="HR06_light_player_dialog",
        ruleRef="§3.2.6",
        desc="亮色 × 播放器 × 弹窗",
        cases=[dict(colorMode="light", scene="player_and_dialog", expectPlayerDark=True)],
    ),
    dict(
        id="HR07_bg_glow_glass",
        ruleRef="§3.2.7",
        desc="背景 × 氛围光 × 玻璃",
        cases=[
            dict(backgroundImage=True, ambientGlow=True, glassPreset="balanced", colorMode="dark"),
            dict(backgroundImage=True, ambientGlow=True, glassPreset="crystal", colorMode="light"),
        ],
    ),
]


def _default_constraint(combo):
    """默认合法性约束：无互斥项（保留扩展点）。"""
    return True


def all_valid_pairs(dimensions, constraint=None):
    """返回所有合法跨维度值对集合：((dimA, valA), (dimB, valB))。"""
    check = constraint or _default_constraint
    keys = list(dimensions.keys())
    pairs = set()
    for i in range(len(keys)):
        for j in range(i + 1, len(keys)):
            ka, kb = keys[i], keys[j]
            for va in dimensions[ka]:
                for vb in dimensions[kb]:
                    if check({ka: va, kb: vb}):
                        pairs.add(((ka, va), (kb, vb)))
    return pairs


def generate_pairwise(dimensions=None, seed=20261216, constraint=None):
    """确定性贪心两两组合覆盖生成器，返回用例列表与覆盖元信息。"""
    dims = dimensions if dimensions is not None else SECONDARY_DIMENSIONS
    check = constraint or _default_constraint
    keys = list(dims.keys())
    rng = random.Random(seed)
    target_pairs = all_valid_pairs(dims, check)
    uncovered = set(target_pairs)
    rows = []

    while uncovered:
        # 优先选择包含最多未覆盖值对的种子对
        seed_pair = sorted(uncovered, key=lambda p: (p[0][0], str(p[0][1]), p[1][0], str(p[1][1])))[0]
        candidate = {seed_pair[0][0]: seed_pair[0][1], seed_pair[1][0]: seed_pair[1][1]}
        remaining_keys = [k for k in keys if k not in candidate]
        rng.shuffle(remaining_keys)
        feasible = True
        for k in remaining_keys:
            best_val = None
            best_gain = -1
            for val in dims[k]:
                trial = dict(candidate)
                trial[k] = val
                if not check(trial):
                    continue
                gain = sum(
                    1
                    for ek, ev in candidate.items()
                    if (
                        ((ek, ev), (k, val)) in uncovered
                        or ((k, val), (ek, ev)) in uncovered
                    )
                )
                if gain > best_gain:
                    best_gain = gain
                    best_val = val
            if best_val is None:
                feasible = False
                break
            candidate[k] = best_val
        if not feasible:
            # 无法扩展成完整合法行，该 pair 属于全局不可达约束对，跳过并留给 uncovered 报告
            uncovered.discard(seed_pair)
            continue
        rows.append(candidate)
        for i in range(len(keys)):
            for j in range(i + 1, len(keys)):
                ka, kb = keys[i], keys[j]
                uncovered.discard(((ka, candidate[ka]), (kb, candidate[kb])))

    covered_pairs = set()
    for row in rows:
        for i in range(len(keys)):
            for j in range(i + 1, len(keys)):
                ka, kb = keys[i], keys[j]
                covered_pairs.add(((ka, row[ka]), (kb, row[kb])))
    missing = sorted(
        [
            dict(dimA=p[0][0], valA=p[0][1], dimB=p[1][0], valB=p[1][1])
            for p in (target_pairs - covered_pairs)
        ],
        key=lambda x: (x["dimA"], str(x["valA"]), x["dimB"], str(x["valB"])),
    )
    return dict(
        seed=seed,
        dimensions=dims,
        generationOrder=keys,
        totalValidPairs=len(target_pairs),
        coveredValidPairs=len(covered_pairs & target_pairs),
        uncoveredPairs=missing,
        rows=rows,
    )
