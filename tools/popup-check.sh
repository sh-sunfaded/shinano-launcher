#!/usr/bin/env bash
# キャラクター通知のポップアップが、どこで止まっているかを調べる。
# 端末の設定は変えない。通知の件名・本文・送信者は表示しない(アプリの識別名は表示する)。
# 使い方: スマホをつなぎ、nix develop -c bash tools/popup-check.sh
#   --test-app を付けると、確認用アプリ「Reply Test」(tools/testnotifier)を入れて、その通知で調べる。
set -u
PKG=dev.shinano.launcher
TEST=dev.shinano.testnotifier
TEST_APK=tools/testnotifier/app/build/outputs/apk/debug/app-debug.apk
WANT_TEST=${1:-}
WAIT=${WAIT:-60}
sh_() { adb shell "$@" </dev/null 2>/dev/null | tr -d '\r'; }
saved() { adb exec-out run-as $PKG cat "files/datastore/$1.preferences_pb" </dev/null 2>/dev/null | LC_ALL=C tr -cd '\11\12\40-\176'; }
# 記録を取り始める / 止めて、件名などを含まない行だけにする。
start_log() { log=$(mktemp); adb logcat -T 1 -v brief -s NotifEditor NotifBridge </dev/null 2>/dev/null >"$log" & pid=$!; sleep 1; }
stop_log() {
  kill $pid 2>/dev/null; wait $pid 2>/dev/null
  lines=$(grep -oE '(judged: package=[A-Za-z0-9_.]+ lane=[A-Z_]+ reason=[A-Z_]+ applied=(true|false)|mirror: shown=(true|false) elapsed=[0-9]+ms|failed: [A-Za-z]+ [A-Za-z]+)' "$log")
  received=$(grep -c 'state: packages=' "$log")
  rm -f "$log"
}
end() { echo; echo "== 判定 =="; echo "→ $1"; exit 0; }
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

mode=$(saved settings | grep -oE '"notifMode":"[A-Z]+"' | cut -d'"' -f4)
case "$mode" in OFF) m=オフ ;; WATCH) m=履歴のみ ;; REWRITE) m=履歴とキャラクター通知 ;; FULL) m=すべての機能 ;; *) m=読み取れません ;; esac
echo "使用する機能: $m"
config=$(saved notif_editor)
rules=$(grep -oE '"rules":\[.*\],"persona":' <<<"$config" | sed 's/"persona":.*//' | grep -oE '"lane":"REPLACE"' | wc -l | tr -d ' ')
echo "自分で「キャラクター通知」にした設定: $rules 件"
policy=なし; grep -q '"policy":{' <<<"$config" && policy=あり
echo "適用中の Muse の設定: $policy"
grep -q '"quietOn":true' <<<"$config" && echo "おやすみ時間: オン" || echo "おやすみ時間: オフ"

grep -q '^persona_popup=' <<<"$ch" || end "新しい版が入っていません。"
[ "$access" = true ] || end "「通知へのアクセス」がオフです。"
grep -q 'POST_NOTIFICATIONS: granted=false' <<<"$pkg" && end "Shinano Launcher の通知が許可されていません。"
grep -q '^persona_popup=4$' <<<"$ch" || end "スマホの設定で、「通常の通知」のポップアップがオフになっています。"
[ "$headsup" = 0 ] && end "端末全体のポップアップがオフになっています。"
[ "$zen" != 0 ] && [ "$zen" != null ] && end "サイレントモードがオンです。"

echo
echo "== 2. 通知が Shinano Launcher に届くか =="
start_log
sh_ cmd notification post -t Shinano popup-check test >/dev/null
sleep "${STEP:-5}"
stop_log
echo "通知を受け取った回数: $received / 判定した記録: $(grep -c '^judged' <<<"$lines")"
[ "$received" -gt 0 ] || end "通知が Shinano Launcher に届いていません。「通知へのアクセス」を一度オフにし、もう一度オンにしてください。"
[ "$mode" = OFF ] && end "「使用する機能」がオフです。キャラクター通知は出ず、元のアプリの通知がそのまま届きます。"
[ "$mode" = WATCH ] && end "「使用する機能」が「履歴のみ」です。キャラクター通知は出ず、元のアプリの通知がそのまま届きます。"
grep -q '^judged' <<<"$lines" || end "通知は届きましたが、判定されていません(failed の記録: $(grep -m1 '^failed' <<<"$lines" || echo なし))。"
[ "$WANT_TEST" != --test-app ] && [ "$rules" = 0 ] && [ "$policy" = なし ] && end "「キャラクター通知」にしたアプリがありません。元のアプリの通知がそのまま届きます。"

echo
echo "== 3. キャラクター通知が出るか =="
if [ "$WANT_TEST" = --test-app ]; then
  adb install -r --no-streaming "$TEST_APK" </dev/null >/dev/null 2>&1 || end "確認用アプリを入れられませんでした。先に ./gradlew -p tools/testnotifier :app:assembleDebug を実行してください。"
  sh_ pm grant $TEST android.permission.POST_NOTIFICATIONS
  echo "スマホの「通知の管理」でアプリを追加し、「Reply Test」を「キャラクター通知」にしてください。"
  read -r -p "できたら、ロックを解除したままホーム画面に戻し、ここで Enter を押してください: " _
  sh_ am start -n $TEST/.MainActivity --es mode clear >/dev/null
  sleep 1
  start_log
  sh_ am start -n $TEST/.MainActivity --es mode stamina >/dev/null
  sleep "${STEP:-5}"
else
  echo "スマホのロックを解除し、「キャラクター通知」にしたアプリの通知を ${WAIT} 秒以内に受け取ってください。"
  start_log
  sleep "$WAIT"
fi
stop_log
[ "$WANT_TEST" = --test-app ] && lines=$(grep -E "^(mirror|failed)|package=$TEST " <<<"$lines")
echo "${lines:-(記録なし)}"
used=$(sh_ dumpsys notification | grep -oE 'channel=persona_[a-z]+' | sort | uniq -c)
echo "表示中のキャラクター通知: ${used:-なし}"
echo "Android の判断(直近):"
sh_ dumpsys activity service com.android.systemui/.SystemUIService NotifInterruptLog | grep -F "|$PKG|" | grep -v BUBBLE | sed -E "s/[0-9-]+\|$PKG\|.*//" | tail -6

grep -q '^judged' <<<"$lines" || end "待っている間に、対象の通知が届きませんでした。"
grep -q 'lane=REPLACE' <<<"$lines" || end "届いた通知は「キャラクター通知」の対象ではありません(上の lane と reason を参照)。"
grep -q 'lane=REPLACE.*applied=true' <<<"$lines" || end "キャラクター通知に置き換えられていません(上の applied と failed を参照)。"
grep -q 'persona_muted' <<<"$used" && ! grep -qE 'persona_(popup|urgent)' <<<"$used" && end "「おやすみ時間」のため、音とポップアップが止まっています。"
end "アプリは、ポップアップの出る通知を出しています。画面に出なかったなら、Android かメーカーの設定が止めています(上の「Android の判断」を参照)。"
