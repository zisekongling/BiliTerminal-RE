# menu.surface_v1：用真实菜单数据编写圆屏分页

静态 `radial` 可摆放作者声明的快捷按钮，但不会知道这块手表启用了哪些菜单。动态 `menu.surface` 由宿主喂入当前菜单：顺序、登录过滤、继续播放、用户启用的隐藏项入口、实际跳转以及长按续播详情均沿用原生菜单逻辑。插件不能指定 Activity、Intent、账号或命令。无需修改终端即可编写不同配色、字号、按钮形状、图标显隐、分页容量或激活方式的菜单。

**声明**：manifest.json 的 `requires` 含 `menu.surface_v1`（建议并列 `layout.dsl_v2`），theme.json 的 `layouts` 增加 `"menu.surface":"layouts/navigation.json"`。最小文件：

```json
{
  "dslVersion": 2,
  "target": "menu.surface",
  "root": {
    "type": "radial", "items": "menu.enabled",
    "pageSize": 8, "activation": "doubleTap", "showIcons": false,
    "radiusFraction": 0.96,
    "children": [{"type":"button","bind":"menu.label","width":"42dp","height":"32dp","radiusDp":12}]
  }
}
```

- 首版使用一条完整圆轨，顶部 0°、顺时针，圆弧缩放用 `radiusFraction`。容量可选偶数 4 / 6 / 8，计入翻页键；无上一页或下一页时不占那一格。中间页上下同时保留翻页键时，偶数容量确保等角和正好对置可以同时满足。8 容量下，9 条数据按 7+2 分配，16 条按 7+6+3 分配，绝不重复业务项。
- 单一 `button` 模板使用 `menu.label`，写外观而不写 `action`。模板按钮宽高取 dp，限 24–72dp，默认 44×36dp。`showIcons` 使用该宿主入口原有图标。中心显示按下/悬停/焦点位置的名称；拖过其它按钮可以看名字，松手不跳页。
- `activation` 为 `tap` 或 `doubleTap`。双击仅确认同一页的同一入口；翻页立即响应，读屏/键盘保留原生激活语义。长按不等于普通跳转；宿主原有的长按继续播放详情仍生效。
- 不覆盖系统导航或重写账号策略。本页顶栏、返回与中心「原生菜单」由宿主控制；退出插件显示只对本次菜单有效。非圆、无有效项、渲染失败、空间小到按钮遮挡退路时使用已构建的原生菜单。与 `menu.main` 页面骨架组合时，请给 `menu_items` 槽保留足够空间。
- 独立 SDK 的可打包例子位于 `examples/11-dynamic-menu/`；本协议不等于全局边缘快捷手势、私信输入器或通用弹窗改造。

## 圆表验收

用专用测试手表或圆屏模拟器，不用日常账号。先构建并安装标准版调试包及测试包：

```bash
bash gradlew :app:assembleStandardDebug :app:assembleStandardDebugAndroidTest
adb install -r app/build/outputs/apk/standard/debug/app-standard-universal-debug.apk
adb install -r app/build/outputs/apk/androidTest/standard/debug/app-standard-debug-androidTest.apk
adb shell am instrument -w -e cleanTestDevice yes \
  -e class com.RobinNotBad.BiliClient.uitest.MenuSurfacePointerTest \
  com.RobinNotBad.BiliClient.test/androidx.test.runner.AndroidJUnitRunner
```

该用例导入临时菜单包，用真实 Android View 分发两根手指（分别按住业务项、下一页），断言不会跳转或翻页，再验证松开全部手指后单击仍能翻页、进入新页的正确项。方屏会跳过此用例，不算圆屏通过。

还需实测以下操作；JVM 单测不能替代触控或媒体播放：

1. 从独立 SDK 的 `examples/11-dynamic-menu` 打包、导入并应用示例。启用至少 9 个可见入口，进菜单检查上下翻页、双击同一项进入、滑出再滑回松手不进入，以及中心「原生菜单」可退出。
2. 确认一个不带自定义播放器的主题作为基准，另外导入 `examples/09-orbit-controls`，只选「试用」而不确认。在 15 秒试用结束前，打开准备好的本地视频。
3. 保持播放并显示控制层，跨过试用截止时刻后再次轻触显示控制层。应恢复原生控件，视频画面、声音、时间线保持连续，不重新打开播放器。再测一次：到期时若已锁定，解锁后才更新控件。

## 可选：扇叶菜单

同一组真实入口可以改画成扇叶。在 `requires` 同时声明 `menu.surface_v1`、`menu.fan_v1`，并在菜单根节点设置 `"menuGeometry":"fan"`。旧包不写该字段或使用 `wheel` 仍走原来的按钮轮盘；不支持扇叶的旧终端会明确拒绝要求新能力的包。

- 单指按下即可看到名称，沿扇区跨格只改高亮。长按、移出、跨格再移回、取消和第二指加入都不会触发业务或翻页。短按按 `activation` 选择单击或同一格双击；翻页键始终单击。
- 扇叶在环带内等角排列，上一页在十二点、下一页在六点。中心留给原生退路，窄缝不属于相邻扇区，单项仍是一整环。文字和图标来自真实按钮，扇叶底色用模板单色 `bg`（否则取卡片色），高亮使用主题主色。
- 触摸探索、键盘和辅助服务仍可直接操作按钮节点。普通触摸长按在扇叶模式只预览，不代替宿主的原生长按菜单；中心「原生菜单」随时可用，拥挤到无法留下中心时自动退回。

## menu.wheel_v2：双端分页与选择反馈

此能力只修饰主菜单的 `menu.surface` 布局。主题能控制翻页和外观，但不能增加原生目的地、传递任意动作，或隐藏顶栏与中央「原生菜单」。先在 manifest.json 的 `optional`（希望兼容旧宿主）或 `requires`（必须支持）中声明 `menu.wheel_v2`，再在 theme.json 中添加：

```json
{
  "nativeModules": {
    "menu.wheel_v2": {
      "paging": "fixedPolesCyclic",
      "centerPreview": "label",
      "innerRadiusFraction": 0.4,
      "outerRadiusFraction": 0.95,
      "sectorGapDeg": 4
    }
  }
}
```

- 仅有 `{}` 也是显式启用；整个模块省略时保留旧行为。`paging` 缺省为 `fixedPolesCyclic`：1–8 项均匀摆一圈，不设翻页；超过 8 项时每页固定八个方位（相邻槽 45°），第 0 槽常驻上翻、第 4 槽常驻下翻，末页可以翻回首页，反向也可。末页空位不画、不点击、不被读屏聚焦。9 项是 6+3，14 项是 6+6+2；选择 `adaptive` 则仍按原布局的 `pageSize` 排，比如容量 8 时 9 项仍是 7+2。
- `centerPreview` 缺省为 `label`（轻按、移动预选和键盘焦点显示名称），`page` 则始终保留页码；项目自己的无障碍名称不受影响。划过多个目标再松手不进入，双击仍须在同页同项。翻页键不必双击。
- 两个半径都是相对**菜单区域短边的一半**，与根布局决定按钮中心位置的 `radiusFraction` 分开：`innerRadiusFraction` 范围 0.15–0.65（缺省 0.32），`outerRadiusFraction` 范围 0.70–1（缺省 1），`sectorGapDeg` 范围 0–12 度（缺省 3）。宿主优先保护中央退路；按钮中心放不进有效环带就回到原生列表。扇叶使用绘制区域命中，轮盘还必须点在可见按钮上，空隙不能跳转。
- 模块不改变原生菜单项筛选、用户排序或顶栏。触控探索开启、非适配圆屏或实际空间太小时保留原生菜单；键盘可直接激活原生节点。双指或系统取消会撤销整段手势。

分页对照基于 [原版固定双极规则](https://github.com/qqcumber100/Re-BiliTerminal/blob/ae293c7993dc6b2da025e0d4a111dec028fb95aa/app/src/main/java/com/RobinNotBad/BiliClient/util/QookieWheelPaging.java)；[交互草图](https://github.com/qqcumber100/-UI-/blob/b8742cc4f547808a1a0dfab46757611448b11028/README.md)较早的单翻页键描述不用于覆盖原版，旧主题仍可保留原来的布局。
