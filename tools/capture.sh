#!/usr/bin/env bash
# Niagara 実機観察用の採取スクリプト(読み取り専用。端末側・PC側のファイルを一切削除/上書きしない)
set -euo pipefail

ADB="${ADB:-adb}"
OUT="${OBS_DIR:-observations/niagara}"

usage() {
  cat <<USAGE
使い方: tools/capture.sh <command> [args]
  info                  端末情報・Niagara のバージョン・現在のホームを記録
  shot <ID>             スクリーンショットを撮る
  ui <ID>               画面の UI 階層(XML)を記録(端末側に一時ファイルを作らない)
  rec <ID> [秒=15]      画面を録画して PC に取り込む(端末側の mp4 は残す。削除は手動)
  mem <ID>              dumpsys meminfo をホームのパッケージに対して記録
  startup <ID> [回数=5] ウォーム起動時間(am start -W)を記録
環境変数: ADB(既定 adb)、OBS_DIR(既定 observations/niagara)
<ID> は docs/OBSERVATION.md の観察 ID(例: B-03)。
USAGE
}

stamp() { date +%Y%m%d-%H%M%S; }

home_pkg() {
  "$ADB" shell cmd package resolve-activity --brief \
    -a android.intent.action.MAIN -c android.intent.category.HOME \
    | tail -n1 | cut -d/ -f1 | tr -d '\r'
}

# 新規ファイルのパスを返す。既存ファイルは決して上書きしない。
newpath() {
  local id="$1" name="$2" ext="$3"
  local dir="$OUT/$id"
  mkdir -p "$dir"
  local p="$dir/$name-$(stamp).$ext"
  if [ -e "$p" ]; then
    echo "既に存在します: $p" >&2
    exit 1
  fi
  printf '%s' "$p"
}

cmd="${1:-}"
case "$cmd" in
  info)
    mkdir -p "$OUT"
    p="$OUT/info-$(stamp).txt"
    [ ! -e "$p" ] || { echo "既に存在します: $p" >&2; exit 1; }
    pkg="$(home_pkg)"
    {
      echo "date: $(date -Is)"
      echo "model: $("$ADB" shell getprop ro.product.model | tr -d '\r')"
      echo "android: $("$ADB" shell getprop ro.build.version.release | tr -d '\r') (SDK $("$ADB" shell getprop ro.build.version.sdk | tr -d '\r'))"
      echo "locale: $("$ADB" shell getprop persist.sys.locale | tr -d '\r')"
      echo "wm size: $("$ADB" shell wm size | tr -d '\r')"
      echo "wm density: $("$ADB" shell wm density | tr -d '\r')"
      echo "font_scale: $("$ADB" shell settings get system font_scale | tr -d '\r')"
      echo "home package: $pkg"
      "$ADB" shell dumpsys package "$pkg" | grep -E 'versionName|versionCode|targetSdk|firstInstallTime|lastUpdateTime' | tr -d '\r' || true
    } > "$p"
    echo "$p"
    ;;
  shot)
    id="${2:?ID が必要です}"
    p="$(newpath "$id" shot png)"
    "$ADB" exec-out screencap -p > "$p"
    echo "$p"
    ;;
  ui)
    id="${2:?ID が必要です}"
    p="$(newpath "$id" ui xml)"
    "$ADB" exec-out uiautomator dump /dev/tty | sed -E 's/UI hier[a-z]*y dumped to:.*$//' | tr -d '\r' > "$p"
    echo "$p"
    ;;
  rec)
    id="${2:?ID が必要です}"
    sec="${3:-15}"
    p="$(newpath "$id" rec mp4)"
    remote="/sdcard/obs-$(stamp)-$id.mp4"
    "$ADB" shell screenrecord --time-limit "$sec" --bit-rate 12000000 "$remote"
    "$ADB" pull "$remote" "$p" > /dev/null
    echo "$p"
    echo "端末側に残っています(削除は手動): $remote" >&2
    ;;
  mem)
    id="${2:?ID が必要です}"
    p="$(newpath "$id" meminfo txt)"
    "$ADB" shell dumpsys meminfo "$(home_pkg)" | tr -d '\r' > "$p"
    echo "$p"
    ;;
  startup)
    id="${2:?ID が必要です}"
    n="${3:-5}"
    p="$(newpath "$id" startup txt)"
    for i in $(seq 1 "$n"); do
      # ホームが既に前面だと TotalTime が 0 になるため、別アプリ(設定)を前面にしてから測る
      "$ADB" shell am start -a android.settings.SETTINGS > /dev/null
      sleep 2
      "$ADB" shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | grep -E 'TotalTime|WaitTime|ThisTime' | sed "s/^/run$i: /"
      sleep 1
    done > "$p"
    echo "$p"
    ;;
  *)
    usage
    exit 1
    ;;
esac
