#!/usr/bin/env sh
# 文件: .github/scripts/complete-module.sh
# 功能: 向已压缩模块内容追加管理器 APK 与 Android 平台辅助程序
# 用法: sh .github/scripts/complete-module.sh <模块包> <NetProxy.apk> <classes.dex>
# 依赖: POSIX sh、7z、dirname、basename

set -eu

seven_zip=7z
if ! command -v 7z >/dev/null 2>&1 && command -v 7zz >/dev/null 2>&1; then
  seven_zip=7zz
fi

test "$#" -eq 3
module="$(CDPATH= cd -- "$(dirname -- "$1")" && pwd)/$(basename -- "$1")"
apk_dir="$(CDPATH= cd -- "$(dirname -- "$2")" && pwd)"
test "$(basename -- "$2")" = NetProxy.apk
test -s "$module"
test -s "$apk_dir/NetProxy.apk"
test -s "$3"
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT HUP INT TERM
mkdir "$stage/bin"
cp "$apk_dir/NetProxy.apk" "$stage/NetProxy.apk"
cp "$3" "$stage/bin/android-platform.dex"
(
  cd "$stage"
  "$seven_zip" a -tzip -mx=0 "$module" NetProxy.apk bin/android-platform.dex
)
"$seven_zip" t "$module"
