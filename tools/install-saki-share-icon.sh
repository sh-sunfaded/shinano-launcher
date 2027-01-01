#!/usr/bin/env bash
set -euo pipefail

# ENG-29: 本体咲季側の非公開アイコン素材(mini-saki-icon/)を
# gitignore 済みの local-assets/mini-saki-icon/ へ配置するヘルパー。
# 公式イラスト由来の画像を公開リポジトリへコミットしないための補助スクリプト。

if [[ $# -lt 1 ]]; then
  echo "使い方: $0 <mini-saki-icon ディレクトリへのパス>" >&2
  echo "例:     $0 /path/to/mini-saki-icon" >&2
  exit 1
fi

SRC_DIR="$1"
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
DST_DIR="$ROOT_DIR/local-assets/mini-saki-icon"

if [[ ! -d "$SRC_DIR" ]]; then
  echo "エラー: ディレクトリが見つかりません: $SRC_DIR" >&2
  exit 1
fi

mkdir -p "$DST_DIR"

COPIED=0
for fname in saki-adaptive-foreground-432.png saki-icon-512.png saki-adaptive-background-432.png background.txt; do
  if [[ -f "$SRC_DIR/$fname" ]]; then
    cp -f "$SRC_DIR/$fname" "$DST_DIR/$fname"
    echo "配置: $DST_DIR/$fname"
    COPIED=$((COPIED + 1))
  fi
done

if [[ "$COPIED" -eq 0 ]]; then
  echo "エラー: saki-adaptive-foreground-432.png または saki-icon-512.png が見つかりませんでした: $SRC_DIR" >&2
  exit 1
fi

if command -v git >/dev/null 2>&1 && git -C "$ROOT_DIR" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  if git -C "$ROOT_DIR" check-ignore -q "$DST_DIR"; then
    echo "OK: local-assets/mini-saki-icon/ は .gitignore 対象です（公開リポジトリには含まれません）。"
  else
    echo "警告: $DST_DIR が .gitignore 対象になっていません！" >&2
    exit 2
  fi
fi

echo "完了: 次のコマンドでビルドすると共有シート専用アイコンが咲季の顔になります。"
echo "  nix develop -c ./gradlew assembleRelease"
