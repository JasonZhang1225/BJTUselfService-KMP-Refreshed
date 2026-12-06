#!/usr/bin/env bash
# 长任务心跳包装器：原样转发子进程输出，同时定期打印一行存活提示。
#
# 为什么需要：iOS 打包曾在 xcodebuild 步骤里静默近两小时后被超时杀掉，
# GitHub 日志只有时间戳、没有心跳，看不出是 Kotlin/Native 链接还是 Swift 编译在卡。
# 有了心跳，日志里最长的一段空白就是卡住的位置。
#
# 用法：run-with-heartbeat.sh <标签> <命令> [参数...]
#   HEARTBEAT_INTERVAL=60  心跳间隔（秒）
# 退出码与子进程一致；心跳行统一以 [heartbeat] 开头，便于过滤。
set -uo pipefail

if [ "$#" -lt 2 ]; then
  echo "usage: $0 <label> <command> [args...]" >&2
  exit 2
fi

label="$1"
shift
interval="${HEARTBEAT_INTERVAL:-60}"
start="$(date +%s)"

(
  while :; do
    sleep "$interval"
    printf '[heartbeat] %s %s still running (%ss)\n' \
      "$(date '+%H:%M:%S')" "$label" "$(( $(date +%s) - start ))"
  done
) &
ticker=$!
trap 'kill "$ticker" 2>/dev/null || true' EXIT

"$@"
rc=$?

kill "$ticker" 2>/dev/null || true
wait "$ticker" 2>/dev/null || true
trap - EXIT

printf '[heartbeat] %s %s finished rc=%s in %ss\n' \
  "$(date '+%H:%M:%S')" "$label" "$rc" "$(( $(date +%s) - start ))"
exit "$rc"
