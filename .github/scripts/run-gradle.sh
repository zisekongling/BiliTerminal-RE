#!/usr/bin/env bash
# 运行 Gradle，并把「外部仓库/网络失败」与「真实构建失败」区分开：
#   - 命中 429 / 5xx / 超时 / 连接重置等基础设施错误：最多重试 3 次；
#   - 其余失败（编译错误、单测失败、断言失败）：立刻以原退出码结束，不重试、不掩盖。
# 用法：bash .github/scripts/run-gradle.sh <gradle 参数...>
set -uo pipefail

attempts=3
log="$(mktemp)"

for attempt in $(seq 1 "$attempts"); do
  set +e
  ./gradlew "$@" 2>&1 | tee "$log"
  rc=${PIPESTATUS[0]}
  set -e
  if [ "$rc" -eq 0 ]; then
    exit 0
  fi
  if grep -qiE "status code 429|status code 5[0-9][0-9]|Could not GET 'https?://[^']+'\. Received|Read timed out|Connection reset|Remote host terminated|Temporary failure in name resolution|Connect timed out" "$log"; then
    if [ "$attempt" -lt "$attempts" ]; then
      echo "::warning::Gradle 因外部仓库/网络失败（第 ${attempt}/${attempts} 次尝试，rc=${rc}），$((attempt * 30)) 秒后重试"
      sleep $((attempt * 30))
      continue
    fi
    echo "::warning::外部仓库/网络失败连续 ${attempts} 次，最后一次日志见上"
  fi
  exit "$rc"
done
