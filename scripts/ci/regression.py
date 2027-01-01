"""核对 Gradle 实际执行的用例，按改动推荐回归范围。建议不裁剪全量测试。"""
import argparse
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = "com.RobinNotBad.BiliClient."
REQUIRED = (
    "player.DashSessionCloseTest#closeCancelsOnlyItsOwnStalledBodyNotOtherClientsRequests",
    "player.NativePrepareSubmissionTest#synchronousNativeAllocationFailureTriggersCleanupNotRetry",
    "player.PlayerSurfaceRebindPolicyTest#reattach_pausedVod_returnsRepaintPaused",
    "player.OverlappingSeekReadbackTest#reverseRejectsNativeOriginAndIntermediatePositions",
    "player.ShortVideoStartupRecoveryTest#sameExpiredResponseDoesNotLoopAndFreshUrlCanPlay",
    "util.live.LiveDanmuDeliveryTest#heartbeatThenTwoEventsShareOneCallback",
    "util.live.LiveDanmuDeliveryTest#leaveDuringRetryOrChangeRoomsInvalidatesLateCallbacks",
    "activity.player.VodRouteQualityTest#missingActualIsShownOnceWithoutInventingUnknownQuality",
    "service.download.DownloadFileArtifactsTest#incompletePairPreservesOldMediaAndResumableTrack",
    "service.download.DownloadResumePolicyTest#总长变了就整份作废",
    "service.download.DownloadSingleFallbackTest#总长变更或错误的区间不能拼接",
    "service.download.LegacyMediaDownloadTest#truncatedPrimaryContinuesAcrossTwoMirrorsAndNeverPromotesAShortFile",
    "service.download.DownloadStreamTransferTest#输出写异常归为文件错误且未计入成功字节",
    "player.MediaClockSyncTest#afterReverseSeekClockFollowsActualKeyframeAtDoubleSpeed",
    "player.PgcResumePolicyTest#switchingEpisodeUsesOnlyItsOwnLocalProgress",
    "ui.appearance.RoundListChangeAnimationTest#圆屏列表开启时关闭参与列表的change动画",
    "ui.appearance.RoundListChangeAnimationTest#评论适配器关闭change动画",
)


def verify(folder, required=REQUIRED):
    passed, seen = set(), set()
    for path in sorted(folder.glob("TEST-*.xml")):
        suite = ET.parse(path).getroot()
        cases = suite.findall("testcase")
        if suite.tag != "testsuite" or not cases or suite.find("testsuite") is not None:
            raise ValueError(f"{path} 为空或不符合 Gradle 单套件格式")
        skipped = 0
        for case in cases:
            name = case.get("name")
            cls = case.get("classname")
            if not cls or not name or (cls, name) in seen:
                raise ValueError(f"{path} 用例身份缺失或重复")
            seen.add((cls, name))
            if case.find("failure") is not None or case.find("error") is not None:
                raise ValueError(f"{path} 出现失败项")
            if case.find("skipped") is not None or case.get("status") == "skipped":
                skipped += 1
            elif case.get("status", "passed") in ("passed", "success") and not len(case):
                passed.add(f"{cls}#{name}")
            else:
                raise ValueError(f"{path} 未知用例状态")
        counts = dict(tests=len(cases), skipped=skipped, errors=0, failures=0)
        if skipped == len(cases) or any(suite.get(key) != str(n) for key, n in counts.items()):
            raise ValueError(f"{path} 全跳过或汇总与用例不符")
    missing = {ROOT + case for case in required} - passed
    if not passed or missing:
        raise ValueError(f"{folder} 缺少成功记录 {sorted(missing)}")
    return len(passed)


def recommend(paths):
    rules = {
        "评论切集与回复目标": r"reply|bangumi|videoinfo",
        "真实画面、前后台、连续跳转与实际画质": r"player|dash|seek|quality|surface",
        "短视频失效线路与手动重试": r"shortvideo|relay",
        "弹幕时钟、直播重连与切房": r"danma|danmu|live|seek|timeline",
        "断点续传、双轨发布与离线播放": r"download|cache|local|dash",
        "圆方屏设备与测试报告校验": r"workflows|scripts/|androidtest|gradle",
    }
    return [name for name, pattern in rules.items() if re.search(pattern, paths, re.I)]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--suggest", action="store_true")
    parser.add_argument("--base", default="")
    parser.add_argument("folders", nargs="*", type=Path)
    args = parser.parse_args()
    if args.suggest:
        base = args.base if re.fullmatch(r"[a-f0-9]{40}", args.base) and args.base != "0" * 40 else "HEAD^"
        diff = subprocess.run(["git", "diff", "--name-only", base, "HEAD"], text=True,
                              stdout=subprocess.PIPE)
        hints = recommend(diff.stdout) if not diff.returncode else []
        print("建议回归：" + "、".join(hints or ["常规全量回归"]))
    elif not args.folders:
        parser.error("需要测试结果目录")
    for folder in args.folders:
        print(f"{folder} 已核对 {verify(folder)} 个通过用例")


if __name__ == "__main__":
    main()
