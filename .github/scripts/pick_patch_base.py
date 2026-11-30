#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""从 GitHub Releases 列表里挑出「本渠道上一版」—— 增量补丁的差分基座。

输入：「gh api repos/{owner}/{repo}/releases?per_page=100」的 JSON，走标准输入。
输出：base 的 tag（一行）；挑不出来就输出空行。

**为什么按列表顺序取第一条，而不是比 versionCode**：GitHub 的 /releases 是创建时间倒序，
「上一版」就是最近一次发出去、且**与本渠道同渠道**的那个 Release。若改成从 tag 反推 versionCode，
就得复刻 app/build.gradle / util/UpdateChannel.kt 的派生规则，多一份会漂的重复实现。

渠道口径与 util/UpdateChannel.kt 的 channelOfTag 保持一致：
无后缀 = 稳定版；-beta.N = 测试版；-exp.N = 实验版；其余后缀一律不认。
"""

import argparse
import json
import sys


def channel_of_tag(tag):
    """与 UpdateChannel.channelOfTag 同口径：只认 -beta.N / -exp.N 这种带点的形式。"""
    cleaned = (tag or "").strip()
    if not cleaned:
        return ""
    if "-" not in cleaned:
        return "stable"
    suffix = cleaned.split("-", 1)[1].strip().lower()
    if suffix.startswith("beta."):
        return "beta"
    if suffix.startswith("exp."):
        return "exp"
    return ""


def same_channel(channel, tag):
    """基座必须与本次**同渠道**（不按 UpdateChannel.accepts 那种「beta 也收稳定版」放宽）。

    理由：渠道口径决定「用户手上那台机器上一版装的是什么」。测试版用户跟的是上一条 beta，
    实验版用户跟上一条 exp；若拿「本渠道收得到的最新一条」当基座（对 beta 而言常常是后来
    发的稳定版），多数 beta 用户手上没有那个包，补丁直接作废。跨渠道升级（稳定版 → 测试版）
    属于少数，那种情况拿不到补丁就退回整包下载，代价只是流量。
    """
    tag_channel = channel_of_tag(tag)
    if not tag_channel:
        return False
    return tag_channel == channel


def main():
    ap = argparse.ArgumentParser(description="挑出增量补丁的差分基座（上一版 Release 的 tag）")
    ap.add_argument("--channel", required=True, help="stable / beta / exp")
    ap.add_argument("--current", required=True, help="本次要发的 tag，必须排除掉")
    args = ap.parse_args()

    try:
        releases = json.load(sys.stdin)
    except ValueError as e:
        sys.stderr.write("解析 releases JSON 失败：%s\n" % e)
        return 2
    if not isinstance(releases, list):
        sys.stderr.write("releases JSON 不是数组\n")
        return 2

    channel = (args.channel or "").strip().lower()
    for rel in releases:
        if not isinstance(rel, dict):
            continue
        tag = (rel.get("tag_name") or "").strip()
        if not tag or tag == args.current.strip():
            continue
        if rel.get("draft"):
            continue
        if not same_channel(channel, tag):
            continue
        # 基座必须有 apk 附件，否则下面下载会空手而归。
        names = [(a.get("name") or "") for a in (rel.get("assets") or []) if isinstance(a, dict)]
        if not any(n.endswith(".apk") for n in names):
            continue
        print(tag)
        return 0

    print("")
    return 0


if __name__ == "__main__":
    sys.exit(main())
