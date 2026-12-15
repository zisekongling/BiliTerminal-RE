import contextlib
import io
import unittest

from run_profile import command_args, load_profiles, result_code, run, wm_value


class WatchProfilesTest(unittest.TestCase):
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
                    ("wm", "density"): "Physical density: 320\n"}.get(args, "OK (1 test)\nINSTRUMENTATION_CODE: -1\n")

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
        self.assertEqual(2, result_code("OK (0 tests)\nINSTRUMENTATION_CODE: -1\n"))
        self.assertEqual(2, result_code("OK (1 test)\n"))
        self.assertEqual(2, result_code("INSTRUMENTATION_STATUS_CODE: -1\nFAILURES!!!\nINSTRUMENTATION_CODE: -1\n"))
        self.assertEqual(2, result_code("java.lang.IllegalStateException: 无法加载测试卡\n"
                                        "FAILURES!!!\nINSTRUMENTATION_CODE: -1\n"))
        self.assertEqual(1, result_code("java.lang.AssertionError: [全展开后放不下一整张卡]\n"
                                        " at com.RobinNotBad.BiliClient.uitest.WatchBarsTest."
                                        "watchTopSelectionAndExpandedCacheBars(WatchBarsTest.java:95)\n"
                                        "FAILURES!!!\nINSTRUMENTATION_CODE: -1\n"))
