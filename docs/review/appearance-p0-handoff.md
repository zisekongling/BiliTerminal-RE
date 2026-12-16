# 主题 P0 交接单（剩余 1 项，约 20 分钟；H01/H02 已随能量风格下线关闭）

## 环境与范围

应用版本 26.12.14，公开版普通 Debug，产品源码基准 `a2a1da4d`，本轮只增加测试和文档。使用本机 `outputs/theme-audit/public-f4f6f36c/app/build/outputs/apk/` 下两份包，产品源码与基准相同。另行构建需包含本单同次提交的仪器用例。

| 文件 | 本机 MD5 |
| --- | --- |
| `standard/debug/app-standard-universal-debug.apk` | `3E98D13A9ED140FD6F7EACE7DBC6ED59` |
| `androidTest/standard/debug/app-standard-debug-androidTest.apk` | `0885AF5105B3FF061D0808390FA6424F` |

用未登录、无个人数据的测试手表，优先 466×466 圆表或 378×496 方表。准备一张本地背景图和一个可用字体。反馈请写编号、型号、系统版本、屏幕尺寸、逻辑 DPI、复现次数和结论。失败附脱敏截图或录屏，日志用 `adb logcat -d -s AppearanceFlow:I WatchBarsTest:I`。不要上传个人信息。

## H01 能量标题的取舍（已关闭 — 2026-12-16）

> **状态**：已关闭。用户拍板直接舍弃内置「能量」界面风格，老存档 `ui_style = "energy"` 静默回落至默认 Material 3，本项不再需要人工判定。

## H02 玻璃效果与组件辨识度（已关闭 — 2026-12-16）

> **状态**：已关闭。原 21 处 Energy × Glass 冲突随能量风格整体移除自然清零，本项不再需要人工判定。

## H03 真机性能基线

- **怎么做**　接入一台实体手表。按[审计规范 §2.3](../superpowers/specs/2026-12-15-appearance-audit.md)记录刷新率、电源、温度和配置。依次测默认、经典、字体加圆角描边行距、玻璃加背景及氛围光。每档做 5 次冷启动、同一设置选项切换和同距离滚动。关闭截图和详细跟踪。另记首帧后何时可以操作。
- **应该看到**　每档留原始样本、次数、中位数和范围。滚动另报可取得的帧数和 P95。使用下列命令时先确认只有一台测试表在线，启动命令会停止当前应用。滚动统计重置后在主题列表上按相同速度往返，再导出。
- **不算 bug**　系统无帧数据、无法测量分段耗时或分配量时写未采集，不填零。模拟器耗时不参与真机对比。
- **AI 半自动**　连接设备后可批量取启动和帧数据。设置点击至回显可在默认描边、标准行距下单独运行下方测试，含等待和定位开销。主观卡顿由人判。交回样本后再检查 P0 退出条件。
- **预计**　约 20 分钟。

```powershell
adb shell am start -S -W -n com.RobinNotBad.BiliClient/.activity.SplashActivity
adb shell dumpsys gfxinfo com.RobinNotBad.BiliClient reset
# 在主题设置列表按约定往返滚动后执行下一行
adb shell dumpsys gfxinfo com.RobinNotBad.BiliClient framestats
adb shell am instrument -w -e cleanTestDevice yes -e class 'com.RobinNotBad.BiliClient.uitest.AppearanceFlowTest#changeAndRestore' com.RobinNotBad.BiliClient.test/androidx.test.runner.AndroidJUnitRunner
```
