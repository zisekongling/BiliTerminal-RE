# 屏幕样本服务端部署说明

配套契约：[`display-samples.md`](display-samples.md)。本文只讲怎么把服务端改动落到 HK 生产机，
**不重复契约内容**，也**不含任何密钥**。

## 0. 当前状态

- **已部署**（2026-12-24 22:44 CST，备份标签 `display-1224-2244`）：生产三个文件已覆盖、
  `rebiliterminal-api` 已重启、`PRAGMA user_version` 已到 15、三张新表已建。
- 改动仍保留在隔离工作目录 `/opt/rebiliterminal-api/.work-display/`（未删，便于比对与再次部署）。
- 部署后已按 §5 逐项验证，探针样本与反馈已从生产库删除（`display_sample` / `display_feedback` / `display_preset` 均为 0 行）。
- 下面 §1–§5 是当时实际执行的步骤，保留作复现与二次部署的参照；§4 回滚仍然有效。

## 1. 备份

```bash
cd /opt/rebiliterminal-api
TAG=display-$(date +%m%d-%H%M)
cp -a rebiliterminal_api.py "rebiliterminal_api.py.bak-$TAG"
cp -a console.html          "console.html.bak-$TAG"
cp -a selftest.py           "selftest.py.bak-$TAG"
sqlite3 data.db ".backup data.db.bak-$TAG"
ls -l *".bak-$TAG"
```

`.bak-*` 与原文件同目录，回滚时直接改名即可；`backups/` 目录不动（那是每天 04:07 的定时备份）。

## 2. 覆盖哪几个文件

| 生产文件 | 变化 | 是否需要重启 |
| --- | --- | --- |
| `rebiliterminal_api.py` | 新增三张表 DDL、`SCHEMA_VERSION` 14 → 15、末尾追加屏幕样本模块（客户端 3 个端点 + 管理端 8 个端点 + 保留策略线程） | 是 |
| `console.html` | 新增「屏幕样本」页：导航项、页面容器、筛选 / 分页注册、概览 / 列表 / 详情 / 聚合 / 导出脚本 | 否（按 mtime 缓存，改完即生效） |
| `selftest.py` | 新增第 48 节；两处旧断言更新为新口径（页面数 10 → 11、库版本 14 → 15） | 否 |

```bash
cd /opt/rebiliterminal-api
python3 -c "import py_compile;py_compile.compile('.work-display/rebiliterminal_api.py',doraise=True)"
cp .work-display/rebiliterminal_api.py rebiliterminal_api.py
cp .work-display/console.html          console.html
cp .work-display/selftest.py           selftest.py
systemctl restart rebiliterminal-api
systemctl status rebiliterminal-api --no-pager | head -20
```

nginx **不用改**：客户端接口都在 `^~ /terminal/` 下，管理端在 `^~ /admin` 下，body 上限 4m 已够。

## 3. 迁移行为

- **纯新增表**：`display_sample` / `display_feedback` / `display_preset` 加索引，全部
  `CREATE TABLE / CREATE INDEX IF NOT EXISTS`，写在 `SCHEMA` 常量里。
- `init_db()` 每次启动都会 `executescript(SCHEMA)` 再 `migrate(conn)`；`migrate()` 里**只加了一段
  v15 说明注释，没有任何 `ALTER TABLE`**。所以老库升级不改旧表、旧数据一行不动，重复启动幂等。
- `PRAGMA user_version` 会变成 15。
- 已在临时库验证：连续两次 `init_db()` 不报错（selftest 第 48.11 节）。
- **保留策略**：启动时起一个 daemon 线程，默认每 6 小时跑一次
  （`REBILITERMINAL_DISPLAY_GC_TICK` 单位秒，可调），把 180 天前样本的 `raw` 清空、
  180 天前的反馈整行删除；全程 try/except，出错只记日志、不影响服务。

## 4. 回滚

```bash
cd /opt/rebiliterminal-api
systemctl stop rebiliterminal-api
cp -a "rebiliterminal_api.py.bak-$TAG" rebiliterminal_api.py
cp -a "console.html.bak-$TAG"          console.html
cp -a "selftest.py.bak-$TAG"           selftest.py
# 库：新表是纯新增，删掉即可；user_version 必须写回 14，否则下次升级的迁移判断会错。
sqlite3 data.db "DROP TABLE IF EXISTS display_sample;
                 DROP TABLE IF EXISTS display_feedback;
                 DROP TABLE IF EXISTS display_preset;
                 PRAGMA user_version=14;"
# 只有确实要整库回退时才用（会丢掉备份之后的新数据）：
#   cp -a "data.db.bak-$TAG" data.db
systemctl start rebiliterminal-api
```

旧代码不认识新表，其实留着也无害；删表是为了不留半截状态。

## 5. 验证

2026-12-24 部署后的实测结果（域名 `https://rebiliterminal.zsapp.asia`）：

| 项 | 结果 |
| --- | --- |
| `GET /terminal/health` | `code=0` |
| `GET /terminal/display/presets`（带/不带 brand、model） | `code=0`、`available=false`、`presets=[]` |
| `POST /terminal/display/sample` 同一报文两次 | 第一次 `duplicate=false`，第二次 `duplicate=true` |
| 缺 `schemaVersion` | `code=400`「schemaVersion 必须是 1」 |
| `display.windowWidthPx` 越界 | `code=400`「超出范围 1..16384」 |
| 报文 > 64 KiB | `code=413`（HTTP 仍 200） |
| `POST /terminal/display/feedback` 同一报文两次 | 第一次 `duplicate=false`，第二次 `duplicate=true` |
| `issues` 取值非法 | `code=400` |
| 管理端无 token | `code=403` |
| 管理端 `stats` / `samples` / `review` / `export` | `code=0`；`export?review=test` 为 `count=0` |
| 管理端 `aggregate` / `preset/status` | 缺必填参数时 `code=400`（校验生效） |
| 重启后 `journalctl` | 无 traceback / 500 |

`/admin` 本身是口令页（未带 token 只返回 337 字节的「需要访问口令」），所以控制台「屏幕样本」页
**没有在浏览器里实际点过**，仍是人工验收项。

```bash
# 健康
curl -s https://rebiliterminal.zsapp.asia/terminal/health

# 预设：本阶段固定不下发，必须是 available=false / presets=[]
curl -s "https://rebiliterminal.zsapp.asia/terminal/display/presets?brand=HUAWEI&model=Watch%20GT%204"

# 样本上报：同一份报文连发两次，第二次必须 duplicate=true
curl -s -X POST https://rebiliterminal.zsapp.asia/terminal/display/sample \
  -H 'Content-Type: application/json' --data-binary @sample.json

# 体积上限：> 64 KiB 必须 code=413（HTTP 仍是 200，客户端按 body.code 判断）
python3 -c 'import json;print(json.dumps({"schemaVersion":1,"sampleId":"probe-413","padding":"x"*70000}))' > big.json
curl -s -X POST https://rebiliterminal.zsapp.asia/terminal/display/sample \
  -H 'Content-Type: application/json' --data-binary @big.json

# 管理端：口令走 header，不要写进命令历史
curl -s -H "X-Admin-Token: $REBILITERMINAL_ADMIN_TOKEN" \
  "https://rebiliterminal.zsapp.asia/admin/api/display/stats?days=14"
curl -s -H "X-Admin-Token: $REBILITERMINAL_ADMIN_TOKEN" \
  "https://rebiliterminal.zsapp.asia/admin/api/display/samples?limit=20"
curl -s -H "X-Admin-Token: $REBILITERMINAL_ADMIN_TOKEN" \
  "https://rebiliterminal.zsapp.asia/admin/api/display/export?review=test" | head -c 400
```

控制台页面：`https://rebiliterminal.zsapp.asia/admin#sample`（概览 / 样本列表 / 机型聚合与预设 / 导出）。

## 6. 风险与止损

- **迁移写错会让服务反复重启**。所以先在临时库上验证（已做：selftest 用临时 DB 跑，屏幕样本
  114 项全绿）。部署前可以再跑一遍：

  ```bash
  cd /opt/rebiliterminal-api/.work-display
  PYTHONPATH=/tmp/selftest-deps python3 selftest.py
  ```

  结尾会报 8 项失败，全是「用户追加回复」那一节的旧失败 —— 用生产原文件跑同样失败 8 项，
  与本次改动无关。

- 重启后起不来：先 `journalctl -u rebiliterminal-api -n 50 --no-pager` 看栈，再按 §4 回滚。
- 限流是**进程内**滑动窗口（单 worker），重启会清空计数；样本 6 次/小时、反馈 10 次/小时。
- 客户端接口失败一律 **HTTP 200 + body.code**（400 / 413 / 429），与既有客户端接口一致；
  不要给 `/terminal/display/` 加任何 nginx 规则或改 body 上限。
- 客户端下发仍关闭（`available:false`），`display_preset` 里的草稿不会下发，聚合出来的预设
  只在后台可见。
- IP 只用于限流，**三张表都没有 ip 列**；导出不含 sampleId / raw / result / layout / 百分比边距。

## 7. 本次没有做的部分

- 控制台「屏幕样本」页只做了 HTML 锚点断言与 JS 语法检查，**没有在浏览器里实际点过**
  （L2 人工验收项）。
- 没有用真实设备从客户端走过一遍上传：客户端上报链路的端到端验证要等 PR 合入、真机装包后做。
- 聚合与预设只验证了参数校验，没有用多机型样本跑过真实聚合（当前生产库无样本）。
- 磁盘 `/` 已用 98%（剩约 720 MB），本次备份 `data.db.bak-display-1224-2244` 占 48 MB；
  清理旧 `.bak-*` 需人工决定，未动。
