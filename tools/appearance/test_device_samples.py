"""验证统计归组规则，不依赖本机原始 CSV。"""
import csv
import unittest

from device_samples import collect


class DeviceSamplesTest(unittest.TestCase):
    def test_counts_once(self):
        rows = csv.DictReader([
            "屏幕形状,分辨率,DPI(PPI),SDK,设备数,安装记录数",
            '圆形,466x466,310 PPI,"34,30",7,11',
            '圆形,466x466,310 PPI,"30,34",3,5',
            '圆形,466x466,326 PPI,"30,34",1,2',
            "方形,378x496,326 PPI,30,9,12",
            "未查到,368x448 / 410x502,未查到,33,5,7",
            "未查到,240x284,未查到,25,2,8",
            "未查到,未查到,未查到,19,4,4"
        ])
        groups, weights = collect(rows)
        self.assertEqual(groups, {"已知几何": 20, "候选分辨率": 5, "形状未知": 2, "无分辨率": 4})
        self.assertEqual(weights["round", "466x466", "310", "30,34"], 10)
        self.assertEqual(weights["unknown", "368x448|410x502", "-", "33"], 5)
        self.assertEqual(sum(weights.values()), 27)

    def test_invalid_data(self):
        row = {"屏幕形状": "方形", "分辨率": "372x430", "设备数": "1", "DPI(PPI)": "326 PPI", "SDK": "30"}
        for field, value in [("屏幕形状", "其他"), ("分辨率", "0x430"), ("设备数", "-1"),
                             ("DPI(PPI)", "320 DPI"), ("SDK", "30,")]:
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, "第 2 行"):
                collect([{**row, field: value}])
        with self.assertRaises(ValueError):
            collect([])


if __name__ == "__main__":
    unittest.main()
