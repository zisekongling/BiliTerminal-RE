import contextlib
import io
import json
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from ci_profiles import DEFAULT_SHARD_COUNTS, run_independent_cases, run_lane, select_shard
from fleet import check_catalog, cover, import_csv, load_results, result_for
from run_profile import load_profiles

PROFILE = {"round-a": {"shape": "round", "width_px": "466", "height_px": "466", "density_dpi": "320"}}


class FleetTest(unittest.TestCase):
    def test_fleet_stops_on_missing_firmware_even_if_panel_profile_is_green(self):
        rows = [[["round", 466, 466], [34], []],
                [["round", 466, 466], [30, 34], [["round", 466, 466, 320, 34]]],
                [None, [27], []]]
        ok = {"round-a": {"api": 34, "font_results": {"default": 0, "large": 0}}}
        states = list(cover(rows, PROFILE, ok))
        self.assertEqual(["缺实测逻辑 DPI/API", "缺部分 SDK 实测配置", "缺屏形或分辨率"],
                         [row[1] for row in states])

    def test_verified_rows_share_result_only_at_matching_api(self):
        row = [["round", 466, 466], [34], [["round", 466, 466, 320, 34]]]
        ok = {"round-a": {"api": 34, "font_results": {"default": 0, "large": 0}}}
        self.assertEqual(["通过", "通过"], [r[1] for r in cover([row, row], PROFILE, ok)])
        ok["round-a"]["api"] = 30
        self.assertEqual("未跑", next(cover([row], PROFILE, ok))[1])

    def test_incomplete_font_lane_does_not_pass(self):
        self.assertEqual("未跑", result_for({"p": {"api": 34, "font_results": {"default": 0}}}, "p"))
        checks = {"p": {"api": 34, "font_results": {"default": 0, "large": 1}}}
        self.assertEqual("界面失败", result_for(checks, "p"))
        checks["p"]["font_results"]["large"] = 2
        self.assertEqual("环境异常", result_for(checks, "p"))

    def test_aggregate_green_without_every_page_report_cannot_pass(self):
        report = {"p": {"api": 34, "font_results": {"default": 0, "large": 0},
                        "page_results": {"default": {"T#one": 0}, "large": {"T#one": 0}}}}
        self.assertEqual("通过", result_for(report, "p", cases=["T#one"]))
        self.assertEqual("未跑", result_for(report, "p", cases=["T#one", "T#two"]))

    def test_original_rows_kept_and_public_ppi_not_used_as_android_dpi(self):
        with TemporaryDirectory() as tmp:
            source = Path(tmp) / "source.csv"
            source.write_text("品牌,机型,屏幕形状,分辨率,SDK,DPI(PPI),设备代号\n"
                              "A,B,长方形,496x378,34,310 PPI,C\n"
                              "D,E,未查到,368x448 / 410x502,\"25,28\",,F\n", encoding="utf-8")
            doc, _ = import_csv(source)
        self.assertEqual([[["square", 378, 496], [34], []], [None, [25, 28], []]], check_catalog(doc))
        doc["source_rows"] = 3
        with self.assertRaises(ValueError):
            check_catalog(doc)

    def test_duplicate_runner_report_is_an_error(self):
        with TemporaryDirectory() as tmp:
            path = Path(tmp)
            for shape in ("round", "square"):
                (path / f"profiles-{shape}.json").write_text(json.dumps({"key": 1}), encoding="utf-8")
            with self.assertRaises(ValueError):
                load_results(path)

    def test_ci_lane_runs_both_system_font_settings_after_red(self):
        fonts = []

        def adb(*args):
            if args[:2] == ("settings", "put"):
                fonts.append(args[-1])
            if args[:2] == ("settings", "get"):
                return fonts[-1]
            if args[:2] == ("pm", "clear"):
                return "Success"
            return ""

        with TemporaryDirectory() as tmp, patch("ci_profiles.wait_for_configuration"), \
                patch("ci_profiles.run_pages", side_effect=[{"T#page": 1}, {"T#page": 0}]) as perform, contextlib.redirect_stdout(io.StringIO()):
            outcome = run_lane(PROFILE, 34, adb, Path(tmp), ["T#page"])
        self.assertEqual(["1.0", "1.30"], fonts)
        self.assertEqual(2, perform.call_count)
        self.assertEqual({"default": 1, "large": 0}, outcome["round-a"]["font_results"])

    def test_stuck_page_is_unverified_and_other_pages_still_run(self):
        calls = []

        def adb(*args):
            calls.append(args)

        with patch("ci_profiles.run_pages", side_effect=[subprocess.TimeoutExpired("instrument", 1), {"T#other": 0}]), \
                contextlib.redirect_stdout(io.StringIO()):
            result = run_independent_cases(next(iter(PROFILE.values())), adb, ["T#stuck", "T#other"], "1.0")
        self.assertEqual({"T#stuck": 2, "T#other": 0}, result)
        self.assertEqual(2, sum(args[:2] == ("am", "force-stop") for args in calls))

    def test_balanced_shards_cover_all_profiles_without_overlap(self):
        profiles = load_profiles()
        for shape, expected_sizes in (("round", [1, 2, 2, 2, 2]), ("square", [3, 4])):
            entries = [(k, v) for k, v in profiles.items() if v["shape"] == shape]
            count = DEFAULT_SHARD_COUNTS[shape]
            shards = [select_shard(entries, idx, count) for idx in range(count)]
            self.assertEqual(expected_sizes, [len(s) for s in shards])
            merged = [k for s in shards for k in s]
            self.assertEqual(len(entries), len(merged))
            self.assertEqual({k for k, _ in entries}, set(merged))
            if shape == "round":
                self.assertIn("round-466-320", shards[0])
        with self.assertRaises(ValueError):
            select_shard(list(profiles.items()), 2, 2)
        with self.assertRaises(ValueError):
            select_shard(list(profiles.items()), 0, 0)
