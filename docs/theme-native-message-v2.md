# 私信气泡、工具与普通弹层

`message.presentation_v2` 只能给宿主已有控件传尺寸。包既看不到消息、草稿、联系人或图片，也不能配置跳转、发送动作或确认按钮。未声明时走宿主原界面；这个模块和既有的 `message.composer_v1`、`dialog.presentation_v1` 可以单独或组合使用。

在 manifest 的 `optional` 或 `requires` 中声明 `message.presentation_v2`。若旧宿主没有这个模块也能正常使用主题，用 `optional`。以下为 `theme.json` 片段：

```json
{
  "nativeModules": {
    "message.presentation_v2": {
      "bubbleRadiusDp": 16,
      "bubbleInsetDp": 12,
      "rowGapDp": 4,
      "toolColumns": 2,
      "ordinaryDialog": {
        "panelRadiusDp": 20,
        "rowGapDp": 3,
        "rowMinHeightDp": 52
      }
    }
  }
}
```

各字段独立可选，缺省不改宿主对应尺寸。对象不能是空对象，数字必须为 JSON 整数。

| 私信字段 | 范围 | 作用 |
| --- | --- | --- |
| `bubbleRadiusDp` | 0–24 | 一对一聊天的原生文字气泡圆角。图片、视频不裁切。 |
| `bubbleInsetDp` | 4–16 | 文字在气泡内的左右留白，不挤掉纵向行距。 |
| `rowGapDp` | 0–12 | 消息行之间的额外空白，列表首行不加。 |
| `toolColumns` | 1 或 2 | 在原生就地编辑器中排布图片、表情、换行、短语，不改变它们的操作或顺序；宽度不足或大字号时自动单列。 |

只配气泡不会把原写信页替换成就地输入。要调工具顺序、按钮行和收起后的入口，继续用 `message.composer_v1`。有草稿时收起/展开保留文字、光标和已选图片；编辑期间新消息不抢焦点、不主动跳底。普通收件箱、系统会话及粉丝群不受以上聊天字段影响。

`ordinaryDialog` 只调整已有的普通菜单、单选、分享和提示弹层。面板圆角 `panelRadiusDp` 为 0–28；条目间距 `rowGapDp` 为 0–8；条目最小高度 `rowMinHeightDp` 为 48–64，不会压低宿主原有可点区域。弹层仍由宿主决定原文、顺序、取消、点选和窗口安全区。危险菜单、确认、输入、授权和系统通知不开放。高对比度、超大字号或触摸探索优先原生布局；不添加新通知或权限。
