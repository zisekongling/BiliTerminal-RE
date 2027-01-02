# 下载入队与旧库升级回归

从公开仓根目录运行（不需要 B 站账号）：

```sh
./gradlew -I scripts/video-batch/entry.gradle :app:testStandardDebugUnitTest \
  --tests '*DownloadDbUpgradeTest' --tests '*DownloadEnqueueConcurrencyTest'
```

- 升级测试在 API 19、28、29 的 Robolectric 原生 SQLite 模式下使用临时数据库。
  对 v3 和已标 v8 的库分别枚举 7 个历史扩展列的全部 128 种组合：旧任务和已有字段值不变，
  缺失字段取正式默认值，普通单稿能重新入队。分段数据、账号归属和清理触发器也必须保持。
- 刻意制造建分段表冲突，检查新增列及版本号一起回滚；仅在测试夹具内移走冲突后验证下次打开可重试。
  缺少基础字段或应存在的账号归属时不得猜值升级。数据库读写失败不等于需要清除应用数据。
- 原表复测：在**保留应用数据**的测试表上覆盖升级，打开缓存列表，确认旧任务仍在；
  重排一条普通投稿，再次点同一条不重复。若仍失败，记录版本、具体操作、可用空间与脱敏的 SQLite 异常。
  合成库能证明迁移缺陷，不代表已经确认特定用户手表的全部故障原因。

## 缓存页底栏回顶

```sh
./gradlew -I scripts/video-batch/entry.gradle :app:testStandardDebugUnitTest \
  --tests '*LocalCacheSelectionBarMotionTest'
```

API 27、28、34：从缓存底栏原布局的可点击按钮开始，滑动收起，在动画中、冷却期、
冷却后分别回顶停稳。验证无需再次滑动，原坐标仍可点击；列表视口及底部留白不变。
停在内容中段则不能误展开。该夹具不代表特定厂商手表的主题或完整页面。
