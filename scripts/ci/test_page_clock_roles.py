"""巡检普通页面顶栏的时钟角色；播放状态、时间戳与几何规则不在范围内。"""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET


ANDROID = '{http://schemas.android.com/apk/res/android}'
CLOCK = 'com.RobinNotBad.BiliClient.ui.widget.TextClock'
ROLE = '?attr/reBiliTextSizePageClock'


def clock_fields(root):
    """只认顶栏 top 里面用于显示当前时间的 TextClock，不靠文件名猜。"""
    for layout in sorted(root.glob('layout*/*.xml')):
        tree = ET.parse(layout)
        for top in tree.iter():
            if top.get(ANDROID + 'id') not in ('@id/top', '@+id/top'):
                continue
            for view in top.iter(CLOCK):
                if view.get(ANDROID + 'id') in ('@id/timeText', '@+id/timeText'):
                    yield layout.relative_to(root), view.get(ANDROID + 'textSize')


class PageClockRolesTest(unittest.TestCase):
    def test_each_ordinary_clock_uses_page_clock_size(self):
        src = Path(__file__).resolve().parents[2] / 'app' / 'src'
        clocks = [(res.parent.name, path, size) for res in src.glob('*/res')
                  for path, size in clock_fields(res)]
        self.assertTrue(clocks, '未找到普通页面顶栏时钟')
        self.assertEqual([], [(flavor, str(path), size) for flavor, path, size in clocks
                              if size != ROLE], '须显式复用 PageClock，避免落入 TextView 默认字号')


if __name__ == '__main__':
    unittest.main()
