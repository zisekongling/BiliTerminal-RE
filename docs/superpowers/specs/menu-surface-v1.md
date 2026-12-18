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
