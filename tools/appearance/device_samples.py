"""从用户提供的机型统计提取匿名测试参数。原始数据、数量和权重只留在本地。"""
import argparse
import csv
import json
import re
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FIXTURE = ROOT / "app/src/test/resources/watch-ui/appearance-samples.tsv"
FIELDS = ("shape", "resolutions_px", "physical_ppi", "sdk_candidates")
SHAPES = {"圆形": "round", "方形": "square", "未查到": "unknown"}


def sample(row):
    shape = SHAPES[row["屏幕形状"].strip()]
    resolution = row["分辨率"].strip()
    if resolution == "未查到":
        return None
    sizes = sorted(set(re.split(r"\s*/\s*", resolution)))
    for size in sizes:
        if not re.fullmatch(r"[1-9]\d{0,4}x[1-9]\d{0,4}", size):
            raise ValueError("分辨率格式异常")
    ppi = row["DPI(PPI)"].strip()
    if ppi != "未查到" and not re.fullmatch(r"[1-9]\d{1,3} PPI", ppi):
        raise ValueError("物理密度格式异常")
    sdks = {value.strip() for value in row["SDK"].split(",")}
    if not all(re.fullmatch(r"[1-9]\d?", sdk) for sdk in sdks):
        raise ValueError("SDK 格式异常")
    return (shape, "|".join(sizes), ppi.split()[0] if ppi != "未查到" else "-",
            ",".join(sorted(sdks, key=int)))


def collect(rows):
    groups, weights = Counter(), Counter()
    for i, row in enumerate(rows, 2):
        try:
            count = int(row["设备数"])
            if count <= 0 or None in row:
                raise ValueError("设备数或列数异常")
            key = sample(row)
        except (ValueError, KeyError, TypeError, AttributeError) as exc:
            raise ValueError(f"第 {i} 行数据异常") from exc
        if key is None:
            groups["无分辨率"] += count
            continue
        category = "候选分辨率" if "|" in key[1] else "形状未知" if key[0] == "unknown" else "已知几何"
        groups[category] += count
        weights[key] += count
    if not weights:
        raise ValueError("缺少屏幕样本")
    return groups, weights


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path)
    parser.add_argument("--update", action="store_true", help="更新匿名单测数据，默认只核对")
    args = parser.parse_args()
    with args.csv.open(encoding="utf-8-sig", newline="") as src:
        groups, weights = collect(csv.DictReader(src))
    content = "".join("\t".join(row) + "\n" for row in [FIELDS, *sorted(weights)])
    if args.update:
        FIXTURE.write_bytes(content.encode())
    out = ROOT / "outputs/theme-audit/device-weights.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    summary = {"设备数合计": sum(groups.values()), "分组": groups,
               "样本权重": [{"参数": key, "设备数": n} for key, n in weights.most_common()]}
    out.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"{len(weights)} 个匿名样本，分组统计见 {out}")
    if FIXTURE.read_text(encoding="utf-8") != content:
        raise SystemExit("与当前单测数据不符，核对后再用 --update 更新")


if __name__ == "__main__":
    main()
