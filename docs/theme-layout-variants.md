# 同一个包，多套布局

`layout.variants_v1` 让同一个布局目标按设备环境整棵换树，而非仅换颜色。可将圆表上的两栏挪成竖排，在大字模式保留一个大操作键，在省电时留下列表和必要的原生操作。它不改变已经安装、试用或混搭时选中的主题，也不新增页面、权限、动作或插槽。

## 编写

在 `manifest.json` 的 `optional` 声明 `layout.variants_v1`；较旧且支持该目标的 DSL v2 宿主用默认 `root`。只有不接受旧宿主时才放入 `requires`。布局文件示例：

```json
{
  "dslVersion": 2,
  "target": "home.recommend",
  "root": {"type": "column", "children": [{"type": "slot", "slot": "feed_list"}]},
  "variants": [
    {
      "id": "wide",
      "when": {"shape": "rect", "orientation": "landscape"},
      "root": {"type": "row", "children": [
        {"type": "button", "text": "搜索", "action": "@action/open_search"},
        {"type": "slot", "slot": "feed_list", "weight": 1}
      ]}
    }
  ]
}
```

| 条件 | 可用值 | 判定 |
| --- | --- | --- |
| `shape` | `round`、`square`、`rect` | 宿主屏型；未知时不匹配形状条件 |
| `orientation` | `portrait`、`landscape`、`square` | 按当前可用窗口的像素宽高比较，等宽高为 `square`；不使用物理 PPI |
| `text` | `normal`、`large` | 系统字号倍率达到 1.30 即为大字 |
| `power` | `normal`、`saving` | Android 省电模式；API 19–20 视为普通模式。不读取电量百分比 |

同条条件必须全满足；多条匹配时按作者的**声明顺序**取第一条，无匹配用默认 `root`。每文件最多 8 个替代根，ID 只能用 1–32 个小写 ASCII 字母、数字、连字符或下划线，以字母开头；`default` 保留。重复 ID / 条件、空条件、未知字段、丢失默认根原生插槽都不允许。每棵树各自受 80 节点、12 层深度、每节点 32 个子项限制；整个布局文件仍不超过 256 KiB。**所有**分支均在导入时执行同目标的受信动作、设置与原生逃生/操作校验，未匹配的根也不能凭借变体获得额外权限。

配置变化不会改写主题设置。有变体的可见整页只在选中根改变时重挂原生业务插槽；正在编辑时保留到安全重绑。菜单和播放器使用各自的适配门槛；保留播放器原生逃生入口，既不重建视频表面，也不在拖动或锁定中切换 HUD。列表视频卡在新建卡片时选择，不为每张卡监听系统广播，已显示的旧卡不会全部强制重建。无障碍、原生页面豁免和原生播放器限制始终优先。

## 验证

在独立 SDK 仓库根目录运行以下命令，检查同一成品包在两种屏幕上命中的根。输出 `layoutVariants` 给出目标、文件、变体 ID 和根节点类型；无需模拟器，不能代替真机视觉测试。

```sh
rebili-sdk theme build examples/20-layout-variants book.rebtheme --json
rebili-sdk theme inspect book.rebtheme --screen rect_landscape --json
rebili-sdk theme inspect book.rebtheme --screen large_text --json
```
