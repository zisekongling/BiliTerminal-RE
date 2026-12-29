import contextlib
import io
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from ci_profiles import check_playback_and_reply, check_typography_matrix

from run_profile import DEFAULT_CASE, case_results, command_args, load_profiles, load_required_cases, result_code, run, wm_value


def event(selector, code, error=""):
    cls, method = selector.split("#")
    stack = f"INSTRUMENTATION_STATUS: stack={error}\n" if error else ""
    return (f"INSTRUMENTATION_STATUS: class={cls}\nINSTRUMENTATION_STATUS: test={method}\n"
            f"{stack}INSTRUMENTATION_STATUS_CODE: {code}\n")


FINAL = "INSTRUMENTATION_CODE: -1\n"


class WatchProfilesTest(unittest.TestCase):
    def test_playback_and_reply_require_every_terminal_event(self):
        import subprocess
        seen_classes = []

        def instrument(*args):
            selector = args[args.index("class") + 1]
            self.assertNotIn(",", selector)
            seen_classes.append(selector)
            return event(selector, 0) + FINAL

        with TemporaryDirectory() as tmp, contextlib.redirect_stdout(io.StringIO()):
            folder = Path(tmp)
            self.assertTrue(check_playback_and_reply(instrument, folder))
            self.assertEqual(5, len(seen_classes))
            self.assertEqual(5, len(set(seen_classes)))
            log = (folder / "playback-reply.log").read_text()
            for selector in seen_classes:
                self.assertIn(f"=== {selector} ===", log)

            def make_bad(transform):
                def _adb(*args):
                    if args[:2] == ("am", "force-stop"):
                        return ""
                    return transform(args[args.index("class") + 1])
                return _adb

            for transform in (
                lambda sel: event(sel.replace("PlayerFrameDeviceTest", "Unknown"), 0) + FINAL,
                lambda sel: event(sel, -3) + FINAL,
                lambda sel: event(sel, 0) * 2 + FINAL,
            ):
                self.assertFalse(check_playback_and_reply(make_bad(transform), folder))

            # 单条超时不应阻止其余用例继续执行，且会 force-stop 清理仪器进程。
            ran, stopped = [], []

            def flaky_instrument(*args):
                if args[:2] == ("am", "force-stop"):
                    stopped.append(args[2])
                    return ""
                selector = args[args.index("class") + 1]
                ran.append(selector)
                if "PlayerFrameDeviceTest" in selector:
                    raise subprocess.TimeoutExpired("instrument", 105, output="partial frame log")
                return event(selector, 0) + FINAL

            self.assertFalse(check_playback_and_reply(flaky_instrument, folder))
            self.assertEqual(5, len(ran))
            self.assertEqual(2, len(stopped))
            partial_log = (folder / "playback-reply.log").read_text()
            self.assertIn("TimeoutExpired", partial_log)
            self.assertIn("partial frame log", partial_log)


    def test_typography_gate_requires_every_instrumented_method(self):
        cls = "com.RobinNotBad.BiliClient.uitest.TypographyRoleDeviceTest"
        methods = ("finalRowSizesMatchTheirOwnRoles", "finalCardTitlesAndDurationsHonorTightCapInEveryStyle",
                   "settingsFormControlsKeepRolesAfterHolderCreation", "dialogAndPlayerChoiceKeepTheirSeparateRoles",
                   "boundSettingsHomeUsesStandardRoles", "boundCacheAndDownloadCardsUseStandardRoles")
        complete = "".join(event(cls + "#" + name, 0) for name in methods) + FINAL
        with TemporaryDirectory() as tmp, contextlib.redirect_stdout(io.StringIO()):
            output = Path(tmp)
            self.assertTrue(check_typography_matrix(lambda *_: complete, output))
            self.assertEqual((output / "typography-roles.log").read_text(), complete)
            self.assertFalse(check_typography_matrix(lambda *_: event(cls + "#" + methods[0], 0) + FINAL, output))
            self.assertFalse(check_typography_matrix(lambda *_: complete.replace("INSTRUMENTATION_STATUS_CODE: 0",
                                                                                "INSTRUMENTATION_STATUS_CODE: -2", 1), output))

    def test_matrix_shape_and_density_are_explicit(self):
        profiles = load_profiles()
        geometries = set()
        for row in profiles.values():
            with self.subTest(profile=row["id"]):
                shape = row["shape"]
                width, height, dpi = (int(row[key]) for key in ("width_px", "height_px", "density_dpi"))
                self.assertGreater(min(width, height, dpi), 0)
                self.assertIn(shape, ("round", "square"))
                self.assertTrue((width == height) if shape == "round" else (width <= height))
                self.assertIn(row["density_basis"], ("reported", "sweep"))
                geometry = (shape, width, height, dpi)
                self.assertNotIn(geometry, geometries)
                geometries.add(geometry)
        self.assertTrue({("round", 466, 466, 320), ("square", 378, 496, 320),
                         ("square", 240, 240, 240)} <= geometries)

    def test_uses_effective_display_and_rejects_unspecified_height(self):
        self.assertEqual("378x496", wm_value("Physical size: 466x466\r\nOverride size: 378x496\r\n", "size"))
        self.assertEqual("320", wm_value("Physical density: 320\n", "density"))
        with self.assertRaises(ValueError):
            wm_value("Physical density: 320\n", "size")

    def test_portrait_rectangle_runs_with_both_dimensions(self):
        calls = []

        def adb(*args):
            calls.append(args)
            return {("wm", "size"): "Physical size: 378x496\n",
                    ("wm", "density"): "Physical density: 320\n"}.get(args, "".join(event(name, 0) for name in load_required_cases()) + FINAL)

        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, run(load_profiles()["square-378x496-320"], adb))
        instrument = calls[-1]
        for key, value in (("watchWidthPx", "378"), ("watchHeightPx", "496"),
                           ("watchWidthDp", "189"), ("watchShape", "square")):
            self.assertEqual(value, instrument[instrument.index(key) + 1])

    def test_incorrect_height_stops_before_instrumentation(self):
        def adb(*args):
            return {("wm", "size"): "Physical size: 378x378\n",
                    ("wm", "density"): "Physical density: 320\n"}[args]

        with self.assertRaisesRegex(ValueError, "378x378"):
            run(load_profiles()["square-378x496-320"], adb)

    def test_same_dp_pair_and_display_density_are_distinct(self):
        profiles = load_profiles()
        hi, lo = (command_args(profiles[name]) for name in ("round-466-320", "round-233-160"))
        self.assertEqual(hi[hi.index("watchWidthDp") + 1], lo[lo.index("watchWidthDp") + 1])
        self.assertNotEqual(hi[hi.index("watchDpi") + 1], lo[lo.index("watchDpi") + 1])

    def test_instrumentation_zero_tests_and_runtime_failure_are_not_green(self):
        self.assertEqual(2, result_code("OK (0 tests)\n" + FINAL))
        self.assertEqual(2, result_code(event(DEFAULT_CASE, 0)))
        self.assertEqual(2, result_code(event(DEFAULT_CASE, -2, "java.lang.IllegalStateException: 无法加载") + FINAL))
        self.assertEqual(1, result_code(event(DEFAULT_CASE, -2, "java.lang.AssertionError: [栏位异常]") + FINAL))

    def test_case_reports_are_attributed_and_never_credit_omitted_or_ignored_methods(self):
        cases = [DEFAULT_CASE, "Example#one", "Example#two", "Example#three"]
        raw = (event(cases[0], 1) + event(cases[0], 0) + event(cases[1], -3)
               + event(cases[2], -2, "java.lang.AssertionError: 唯一失败") + FINAL)
        self.assertEqual(dict(zip(cases, (0, 2, 1, 2))), case_results(raw, cases))
        self.assertEqual(2, case_results(event(cases[0], 0) * 2 + FINAL, [cases[0]])[cases[0]])
