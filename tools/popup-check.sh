#!/usr/bin/env bash
# キャラクター通知のポップアップが、どこで止まっているかを調べる。
# 端末の設定は変えない。通知の件名・本文・送信者は表示しない(アプリの識別名は表示する)。
# 使い方: スマホを USB でつなぎ、nix develop -c bash tools/popup-check.sh
set -u
PKG=dev.shinano.launcher
WAIT=${WAIT:-60}
sh_() { adb shell "$@" </dev/null 2>/dev/null | tr -d '\r'; }
channels() { sh_ dumpsys notification | grep -oE "mId='persona_[a-z]+'.*mImportance=-?[0-9]+" | sed -E "s/mId='(persona_[a-z]+)'.*mImportance=(-?[0-9]+)/\1=\2/" | sort -u; }

[ "$(adb get-state 2>/dev/null)" = device ] || { echo "スマホが見つかりません。USB の接続と、スマホ側の「USB デバッグを許可」を確認してください。"; exit 1; }

echo "== 1. アプリと端末の状態 =="
pkg=$(sh_ dumpsys package $PKG)
echo "アプリの更新日時: $(grep -m1 -oE 'lastUpdateTime=.*' <<<"$pkg" | cut -d= -f2)"
echo "通知の許可: $(grep -m1 -oE 'POST_NOTIFICATIONS: granted=(true|false)' <<<"$pkg" | cut -d= -f2)"
case "$(sh_ settings get secure enabled_notification_listeners)" in *$PKG/*) access=true ;; *) access=false ;; esac
echo "通知へのアクセス: $access"
ch=$(channels)
echo "チャンネルの重要度(4 でポップアップが出る): $(tr '\n' ' ' <<<"$ch")"
headsup=$(sh_ settings get global heads_up_notifications_enabled)
echo "端末全体のポップアップ(0 ならオフ): $headsup"
zen=$(sh_ settings get global zen_mode)
echo "サイレントモード(0 ならオフ): $zen"

echo
echo "== 2. 通知を 1 件受け取ってください(${WAIT} 秒待ちます) =="
echo "スマホの画面をつけてロックを解除し、「キャラクター通知」にしたアプリの通知を受け取ってください。"
log=$(mktemp)
adb logcat -T 1 -v brief -s NotifEditor </dev/null 2>/dev/null >"$log" &
pid=$!
sleep "$WAIT"
kill $pid 2>/dev/null; wait $pid 2>/dev/null
lines=$(grep -oE '(judged: package=[A-Za-z0-9_.]+ lane=[A-Z_]+ reason=[A-Z_]+ applied=(true|false)|mirror: shown=(true|false) elapsed=[0-9]+ms|failed: [A-Za-z]+ [A-Za-z]+)' "$log")
rm -f "$log"
echo "${lines:-(記録なし)}"
used=$(sh_ dumpsys notification | grep -oE 'channel=persona_[a-z]+' | sort | uniq -c)
echo "表示中のキャラクター通知: ${used:-なし}"
echo "Android の判断(直近):"
sh_ dumpsys activity service com.android.systemui/.SystemUIService NotifInterruptLog | grep -F "|$PKG|" | sed -E "s/[0-9-]+\|$PKG\|.*//" | tail -6

echo
echo "== 3. 判定 =="
if ! grep -q '^persona_popup=' <<<"$ch"; then echo "→ 新しい版が入っていません。"
elif [ "$access" != true ]; then echo "→ 「通知へのアクセス」がオフです。"
elif grep -q 'POST_NOTIFICATIONS: granted=false' <<<"$pkg"; then echo "→ Shinano Launcher の通知が許可されていません。"
elif ! grep -q '^persona_popup=4$' <<<"$ch"; then echo "→ スマホの設定で、「通常の通知」のポップアップがオフになっています。"
elif [ "$headsup" = 0 ]; then echo "→ 端末全体のポップアップがオフになっています。"
elif [ "$zen" != 0 ] && [ "$zen" != null ]; then echo "→ サイレントモードがオンです。"
elif [ -z "$lines" ]; then echo "→ 通知がアプリに届いていないか、「使用する機能」がオフです。"
elif ! grep -q 'lane=REPLACE' <<<"$lines"; then echo "→ 届いた通知は「キャラクター通知」の対象ではありません(上の lane と reason を参照)。"
elif ! grep -q 'lane=REPLACE.*applied=true' <<<"$lines"; then echo "→ キャラクター通知に置き換えられていません(上の applied と failed を参照)。"
elif grep -q 'persona_muted' <<<"$used" && ! grep -qE 'persona_(popup|urgent)' <<<"$used"; then echo "→ 「おやすみ時間」のため、音とポップアップが止まっています。"
else echo "→ アプリ側は正常です。Android かメーカーの設定が止めています(上の「Android の判断」を参照)。"
fi
