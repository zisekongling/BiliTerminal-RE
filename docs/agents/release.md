# 发版与更新检查

> 触发：推 tag / 改 `strings.xml` 的更新日志 / 动更新检查。本册是 Release 正文与发版链路的硬要求；**发版细则先读 `.dsh/skills/rebili-version-release/SKILL.md`**。

## Release 说明必须包含完整的本次更新说明

- 发布说明里要有 `strings.xml` 中 `update_log_current` 的全部条目（去掉 `<item>` 标签、保留「【YY.MM.DD 本次更新】」标题与编号）。**锚点只带日期、不带渠道后缀**：三个通道共用同一份当日日志，`verifyVersionConsistency` 校验的也是这个日期锚点。
- **只留 `### APK 校验值（MD5）` 与 `<!-- update: … -->` 机器元数据不算合格**，拿 GitHub 自动生成的「Full Changelog」commits 摘要顶替也不算。
- 这条已由 `build-release.yml` 保证：手工触发用输入的 `release_body`，**推 tag 时 `inputs.*` 恒空，改由 `.github/scripts/extract_update_log.py` 从 `update_log_current` 自动抽取**，抽不到就 `::error::` + 退出 1、拒绝发版（26.10.05 曾因没有这道兜底而漏掉说明）。**唯一例外是实验版**：`26.11.08` 起 exp 通道抽不到时只 `::warning::` 并用占位说明（见下节）。**别把这段逻辑改回「只取 `inputs.release_body`」**。发完仍要回读 Release 正文确认条数对得上。

## 发版流程与中转

- **发版与更新检查**：推 tag 或手工触发 `.github/workflows/build-release.yml` —— 构建签名 APK → 创建 GitHub Release 并上传全部附件 → **通知中转服务**（地址与共享密钥都在仓库 Secrets：`RELAY_URL` / `RELAY_SECRET`；请求体经 HMAC-SHA256 签名），由中转服务自己去 GitHub 拉附件并同步到 Gitee `zisekongling/bili-terminal-re`。
- **R8 mapping 归档（26.11.01 新增）**：`assembleRelease` 之后有一步把
  `app/build/outputs/mapping/{standardRelease,coexistRelease}/mapping.txt` scp 到 HK 的
  `/opt/rebiliterminal-api/mappings/`，命名 `<version_code>_<flavor>_<variant>_mapping.txt`
  （variant 看有没有注入私有源码），供控制台解混淆崩溃堆栈。需要 `Secrets.HK_SSH_KEY`
  （可选 `HK_HOST` / `HK_USER` / `HK_MAPPING_DIR`），没配就跳过并打印 notice。
  **mapping 含私有类名/方法名，绝不能作为公开仓库的 artifact 上传** —— 只走 scp。
  漏传的版本，控制台会显示「该版本没有 mapping」并回退原始堆栈。
- **Action 侧不要直接访问 Gitee**（网络不通），参见该文件末尾的 Notify relay 步骤；**中转地址与密钥都不要写进代码库或日志**。
- **版本号与强制更新**：`versionCode` / `versionName` 不再从 `build.gradle` 里 grep 字面量（26.11.08 起是派生值），而是工作流 `verify-version` **按 tag 推算**、再经 `-Pchannel` / `-Pseq` 传给 Gradle，构建完用 `aapt2 badging` 复核产物与 tag 一致，最后写进 Release 说明的机器可读元数据。两侧必须一致的原因见 `docs/version-channels.md` §4。
- 客户端更新检查按「Gitee → GitHub」**拉发行版列表**挑本通道最新的稳定版（26.11.08 前是读 `releases/latest`；`/latest` 会排除 prerelease，但两个源的返回顺序相反、Gitee 的 prerelease 语义也没实测过，所以改成自己按 `versionCode` 比，见 `util/UpdateChannel.kt`），**客户端已不再读 config.json**。
- 漏同步时用 `.github/workflows/relay-notify.yml` 重新通知（幂等，重复通知无害）。

## 三通道（稳定 / 测试 / 实验）

> 完整口径（编码公式、Gradle 参数、客户端选版、上报字段、站点过滤）在 [`../version-channels.md`](../version-channels.md)，**这里只列发版时必须照做的部分**。

| 通道 | tag | versionCode | 何时用 |
| --- | --- | --- | --- |
| 稳定 | `26.11.08` / `26.11.08.1` | `26110800` / `26110801` | 给所有人；官网与 `/api/release` 只认这一档 |
| 测试 | `26.11.08-beta.1` | `26110811` | 自己与愿意帮忙的人先装一轮 |
| 实验 | `26.11.08-exp.1` | `26110821` | 完全没测过，出问题预期之内 |

- **tag 就是唯一入口**：`.github/workflows/build-release.yml` 从 tag 后缀解出渠道与序号，`prerelease` 自动设成「非稳定通道」，手工触发时也要按这个格式填 tag。
- **同日重发或换通道要改序号**：`versionCode` 尾两位是「渠道码 × 10 + 当日序号」，客户端判更新是严格 `>`，序号不升就收不到。
- **渠道不会被「降级」**：从 beta 切回 stable 后，装着的 beta 包 `versionCode` 仍更大，只有日期更新的稳定版才会覆盖它——这是刻意的，别试图绕过。
- **实验版允许没有更新日志**：`update_log_current` 抽不到时 exp 只 `::warning::` 并用占位说明，稳定 / 测试仍 `::error::` 拒绝发版。
- **官网只认稳定版**：站点仓库的 `netlify/functions/release.js` 与 `tools/sync-release.py` 已改成「拉列表筛无后缀 tag」，发 beta / 实验不会把首页版本号带跑。改这两处前先读 `docs/version-channels.md` §7。
- **预发布不进 `releases/latest`**：GitHub 天然排除 prerelease；中转服务建 Gitee 发行版时原样透传该字段（`bridge.py` 无需改）。

## 附件名白名单

- **中转服务端有一份附件名白名单（`assets.include`），只同步里面列出的文件名**——新增发行渠道（如 26.10.11 的共存版 `app-coexist-*`）时必须同步把该渠道的 4 个附件名加进白名单并重启中转服务，否则该渠道在 Gitee 上取不到包、只能回落到 GitHub 源（26.10.11 首次发共存版就踩到过）。

## 增量更新补丁（26.11.30 起随版本产出，客户端已消费）

> 目标是「手表上少下几 MB」。26.11.30 起补丁随每个版本挂进 Release，**客户端当天就接上了**：下载新版本时先用补丁在设备本地把新包重组出来，任何一步不成立就静默退回整包下载。

- **谁产**：`build-release.yml` 的「生成增量更新补丁（与本渠道上一版差分）」步骤，位置在生成 `config.json` 之后、建草稿 Release 之前（此时 `steps.tag.outputs.tag` 已可用）。产物写 `app/build/outputs/patch/`，**与 apk 目录分开**，免得被「上传 APK 到 artifact」和直链清单误收。
- **两个脚本**：`.github/scripts/make_delta_patch.py`（差分 + 生成 + **自检**：用补丁把旧包重建成新包、比整包 sha256，不符直接 `::error::`）、`.github/scripts/pick_patch_base.py`（挑差分基座）。
- **基座口径：与本渠道同渠道的上一版**（不是 `UpdateChannel.accepts` 那种「beta 也收稳定版」的放宽）。理由：渠道对应用户手上那台机器装的是什么——beta 用户跟的是上一条 beta，若拿「本渠道收得到的最新一条」（对 beta 常常是后来发的稳定版）当基座，多数用户没有那个包，补丁白产。跨渠道升级拿不到补丁就退回整包，代价只是流量。
- **补丁命名**：`patch-<基座tag>-<abi>.bin`，如 `patch-26.11.23-arm64-v8a.bin`、`patch-26.11.23-coexist-arm64-v8a.bin`。客户端就是按这个名字直推的（`UpdateRelease.patchAssetName`），**不读索引**；`patch-index.json` 是给人看的清单（`format`/`version`/`patches[{file,oldFile,newFile,patchBytes,newBytes,ratio,oldSha256,newSha256}]`）。
- **通用包不产补丁**：`*universal*` 只给「三个 ABI 一个都不匹配」的设备兜底、实际几乎不会被选中，而它最大——先跳过。
- **绝不让发版红掉**：没有基座、上一版没有同名包、生成或自检失败，一律 `::warning::` + 写一份空索引（`{"format":"APKDP1","version":1,"patches":[]}`）+ `exit 0`。补丁是省流量的优化，不是发版的前置条件。
- **中转白名单已覆盖补丁**（26.11.30）：中转服务（HK `154.222.27.216` 的 `/opt/biliterminal-bridge/bridge.py`）原来按**精确文件名**筛 `assets.include`，通配项不生效。当天把 `select_assets` 改成 `fnmatch.fnmatchcase`，并把 `patch-*.bin` 加进白名单（通配项在本版本缺失时**不算缺附件**，不会刷警告）。改完 `systemctl restart biliterminal-bridge`，启动日志里能看到 `patch-*.bin`。改前备份在 `bridge.py.bak-261130` / `config.json.bak-261130`。
  - 注意：Gitee 上**已有**的历史版本不会凭空多出补丁，只有此后新建的发行版才有。
- **客户端怎么用**（`util/UpdateManager.kt` + `util/patch/`）：
  1. `UpdateRelease.pickPatchUrl` 用**当前已安装的 versionName** 当基座名（不是新版本号），按设备 ABI 精确挑 `patch-<基座>-<abi>.bin`；**没有 universal 回落**，挑不到就直接整包。
  2. 补丁写到 `externalCacheDir/update/bili_terminal_update.patch`（与整包缓存分开，避免 Range 续传串包），下完在 `CenterThreadPool` 的线程里用 `ApkPatch` 把**已安装包的 APK 文件**（`PackageManager.getApplicationInfo().sourceDir`）重组成 `bili_terminal_update.apk`。
  3. 三道校验：补丁头的 `oldSha256` 必须等于本机已安装包（防跨版本错配）、重组结果必须等于补丁头的 `newSha256`、最后仍过 `util/ApkVerifier.kt`（包名 + 签名证书）。任一道不过就删掉产物退回整包。
  4. 失败一律静默（`Logu.w` 留一行日志），界面上看不出「补丁坏了」，最坏情况就是回到从前的整包下载。
- **为什么不用重签**：APK 的 v2/v3 签名只覆盖签名块之前的字节，所以补丁把「变化条目的 local header + 数据」重写、把旧包的「签名块 + 中央目录 + EOCD」原样接上即可，产物的签名与官方包**字节相同**（`apksigner verify --print-certs` 实测一致）。
- **谁能用上**：只有装的是**官方原样包**的设备。商店/系统重签过的包（例如华为表上装的应用商店版）`oldSha256` 天然对不上，会一直走整包——这正是 `oldSha256` 这道校验存在的意义。
- **实测体积**（`outputs/26.11.14-exp.1` → 26.11.30 本地包，arm64 普通版）：补丁 2,449,220 字节 = 新包 31.5%；同批 armeabi-v7a 33.5%、x86 31.1%、coexist 两个 31.4% / 33.3%。补丁大小几乎不随 ABI/flavor 变，因为 `lib/` 里的 `.so` 两版完全相同、全走「原样搬原始压缩字节」，真正差的只有 `classes.dex` 与 `resources.arsc`。

## 老客户端迁移（一次性）

> 26.10.02 及更早的客户端只认 123pan 上那份 `config.json`。发版时若把 `emit_config_json` 打开，工作流会额外产出一份**给老客户端**的 `config.json`（`downloadUrl` = Gitee 上 32 位包的直链、`forceUpdate` 与本次一致）并挂到 Release，需人工把它传到 123pan。**它只用于渠道切换那一次**，新客户端不读它。

## 只想拿包、不想发版（build_only）

> 手工触发 `build-release.yml` 时勾选 `build_only`（26.10.17 新增）。它照常跑单测 + `assembleRelease` + 整理发行 APK + 生成 MD5 并上传 artifact `release-apks`，但**跳过**「计算发行 tag 与发布说明」「创建 GitHub Release」「Notify relay」等全部发行动作——不产生 Release、不占 tag（release immutability）、不同步 Gitee，适合传应用商店或自己装。

- 实现上由 job 级 `env.BUILD_ONLY` 归一化（**推 tag 时 `inputs.*` 恒空，必须显式判 `event_name`**），五处步骤条件前置 `env.BUILD_ONLY != 'true'`，并**比较字符串而非布尔**。
- 「tag 留空」不是等价做法：那条路仍会组装发布说明，`update_log_current` 抽不出条目时会 `::error::` 退出。细节见 `docs/review/fix-progress.md` §3.25。

## 本机推不上 github.com 时的推送通道

某些网络下（本机 2026-11-09 实测）`github.com:443` 的 TLS 被拦：`git push` / `git ls-remote`
一律 `Failed to connect to github.com:443 after 21094 ms`，`curl --resolve` 换 IP 也是
`curl: (28) Operation timed out` 或 `schannel: server closed abruptly`（ClientHello 被丢），
而 `api.github.com:443` 正常。

能走的路子只有 SSH：

```bash
# 1) 确认 SSH 通（预期输出 Permission denied (publickey)，说明握手成功）
ssh -p 443 -T git@ssh.github.com

# 2) 把临时公钥加成仓库 Deploy key（勾 write），或账号 SSH key（见下）
# 3) 用它推送；注意 -p 443 与 ssh:// 前缀
GIT_SSH_COMMAND='ssh -i /path/to/key -p 443 -o IdentitiesOnly=yes' \
  git push ssh://git@ssh.github.com:443/<owner>/<repo>.git refs/heads/main:refs/heads/main
```

- 仓库 **Deploy key（write）** 足够推代码和 tag；`push.tags` 走部署密钥也会触发
  `build-release.yml`（只有 `GITHUB_TOKEN` 的 push 才不触发）。
- 加 Deploy key 要仓库 **admin**；只有 push 权限的仓库（例如官网私有仓库）改用账号 SSH key
  `POST /user/keys`（scope `admin:public_key`），推完立刻删掉。
- 用 Aegis 转发时，Body 里带 SSH 公钥会被判成
  `Long base64 string (possible encoded credential)`；临时
  `aegis vault update -n <credential> --body-inspection warn` → 发完改回 `block`。
- 只打 tag 就够：**别**再额外 dispatch `build-release.yml`，tag 推送与 dispatch 的
  `concurrency.group` 不同，会并发跑两个发版。

## 官网静态部分的部署（Netlify）

发版后跑站点仓库的 `python tools/sync-release.py`（`--check` 只看不写），再 push 到
`PurpleEthereality/BiliTerminal-RE_web` 的 `main`，Netlify 自动部署。站点仓库另有
`.github/workflows/sync-release.yml` 每天北京时间 02:20 兜底同步，但它同样只提交仓库、
靠 Netlify 部署，修不好下面这个问题。

**2026-12-01 实测：Netlify 自动部署已停摆**——线上静态页面停在 `26.11.23`，26.11.30 与
26.12.01 两次推送都没生效（`bd4613f` 那次为「触发 Netlify 重新部署」推的空提交同样无效）。
判断口径：线上 `/api/release` 是 Netlify 函数、动态取 GitHub，仍会返回新 tag（26.12.01 那次
就返回了）；而 `changelog.html` / `index.html` 的版本位还是旧版，说明仓库内容没问题，是
Netlify 侧没有部署。

排查顺序：Netlify 面板 → 该站点 → Deploys，看最近几次是否 Build failed、额度是否用完、
仓库连接是否被撤。本机没有 Netlify CLI，也没有登录态与令牌，agent 这边无法自行触发部署。
修好之前发版照常同步站点仓库即可，别再反复推空提交尝试触发。
