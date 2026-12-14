# Agent 工具写法：先定位、少作废、改前先读

> 触发：准备写 run_code / 读文件 / 改文件。依据 26.12.01 复盘（本工作区 98 会话、14242 次调用、失败明细 399 条）。

## 1 先定位，再读

失败最多的一类不是逻辑错，是**路径猜错**（88 次，22%）。

- 不知道文件在哪：先 `glob`（按文件名）或 `grep`（按内容）拿到路径，再 `read` 那个路径。不凭记忆拼
  `.../model/Xxx.kt` 这类路径。
- `AGENTS.md` 的表只回答「读哪一节」，不回答「文件在哪」；接口→文件的映射查
  `docs/architecture-map.md` §9。

## 2 run_code 的四条

脚本自身的语法 / 运行时错是第二大类（124 次，31%）。

- **一次只做一件事**：一个程序要么查、要么改、要么跑构建。别把「读 6 个文件 + 改 3 个 + 跑测试」
  塞进一个脚本——一处错整个作废，还得从头再来。
- **用 `return` 返回结构化值**，别 `console.log` 一大坨再靠肉眼找；确需打印时**截断**
  （`.slice(0, 2000)`），长输出会挤掉后面的读数。
- **不用 `String.raw` / 模板字符串拼长脚本**：反引号、`${` `}`、正则转义叠在多层引号里极易断
  （`Expected ',', got 'ident'` 就是这么来的）。要跑 shell 就直接调 `bash` 传 `command`。
- **不在脚本里 sleep / 轮询**：前台超过 5 秒的等待会被拒。

## 3 改文件：先读，再确认锚点唯一

`old_string was not found` 与 `old_string matched 2 times` 合计 28 次（7%）。

- `edit` 之前必须 `read` 过该文件（哪怕只读要改的那一段）。
- 锚点拿不准唯一就先 `grep` 一次；撞重复就把锚点扩到上下文足够的一整块。
- 新文件用 `write`；已有文件用 `edit` 定点替换，**不整份重写**（整份重写会盖掉同一时间别人的改动）。

## 4 本机不可用的工具

- 本机没装 Tesseract，`android_find_text` / `android_tap_text` / `android_wait_for` **一律失败**
  （无效调用 13 次）。L1 证据改走 `android_ui_tree` / `uiautomator dump` 读 `text=` 与 `bounds=`，
  判据口径见 `docs/agents/testing.md` §1。
- 想恢复 OCR 那条路，得先装 Tesseract 并配语言包。

## 5 长任务一律后台

构建、同步、批量下载都超过 30 秒。

- 用 `bash` + `run_in_background` 起 job，记下 job id；期间去做下一件独立的事；结束前 `job_output`
  把结果收全，不再需要的 `job_kill`。
- 不用前台命令硬等，也不用 sleep 轮询（休眠违规 11 次全出在这里）。
- 起后台 job 前后都要给用户一句话：在跑什么、跑完做什么。
