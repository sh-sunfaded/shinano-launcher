package dev.shinano.testnotifier;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Bundle;

/**
 * Shinano Launcher の返信(M4)確認用。実在の会話には何も送らない。
 * --es mode ok    : 返信が ReplyReceiver に届く通知
 * --es mode fail  : PendingIntent を取り消し済みにした通知(送信が失敗する)
 * --es mode long  : 長い本文つきの通知(3 行の省略記号の確認)
 * --es mode multi : 返信なしの通知 3 件(新しい順・ボタン 2 つ・消去の確認。M11)
 * --es mode conv  : 会話形式(MessagingStyle)の通知 2 件(Reply と Mute chat のボタン。M11)
 * --es mode conv1 : 会話形式の通知 1 件(入力欄が最初から出る。M11)
 * --es mode group : 子の通知 2 件+グループの要約 1 件(最後の 1 件を消すと要約も消える。M11)
 * --es mode many  : 返信なしの通知 6 件(カードが 500 dp を超えるときのスクロール・4 件以上の表示の確認)
 * --es mode clear : このアプリの通知をすべて取り消す
 * --es mode stamina / event / sale : ゲームの回復・イベント終了・セール風(M18)
 * --es mode otp     : 認証コード風(M18。控えに本文が残らないことの確認)
 * --es mode progress: 進捗バーつきの通知(M18)
 * --es mode burst   : 同じ通知を続けて 10 回更新する(M18)
 * --es mode media      : 再生中の MediaSession を作る(M14。前へ・再生/一時停止・次へは logcat -s ReplyTest に出る)
 * --es mode mediapause : その MediaSession を一時停止にする
 * --es mode mediaoff   : その MediaSession を解放する
 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String mode = getIntent().getStringExtra("mode");
        if (mode == null) mode = "ok";
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("t", "test", NotificationManager.IMPORTANCE_DEFAULT));

        if (postM11(nm, mode)) {
            finish();
            return;
        }

        int id = "fail".equals(mode) ? 2 : "long".equals(mode) ? 3 : 1;
        Intent reply = new Intent(this, ReplyReceiver.class).putExtra("mode", mode);
        PendingIntent replyPi = PendingIntent.getBroadcast(this, id, reply, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        RemoteInput ri = new RemoteInput.Builder("reply").setLabel("Reply").build();
        Notification.Action action = new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_send), "Reply", replyPi)
                .addRemoteInput(ri).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build();
        PendingIntent open = PendingIntent.getActivity(this, 100 + id, new Intent(this, MainActivity.class).putExtra("mode", "none"), PendingIntent.FLAG_IMMUTABLE);

        String text = "long".equals(mode)
                ? "This is a very long test notification body used to check that the embedded card shows at most three lines and then an ellipsis. "
                  + "It keeps going with more words so that the text certainly needs more than three lines on a phone screen, "
                  + "which is exactly what the launcher must truncate without showing the full text."
                : "Hello (" + mode + ")";
        if (!"none".equals(mode)) {
            Notification n = new Notification.Builder(this, "t")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Test Taro " + mode)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .addAction(action)
                    .build();
            nm.notify(id, n);
            if ("fail".equals(mode)) replyPi.cancel(); // 通知は残るが、送信は CanceledException になる
        }
        finish();
    }

    private PendingIntent contentFor(int id) {
        return PendingIntent.getActivity(this, 100 + id, new Intent(this, MainActivity.class).putExtra("mode", "none"), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action reply(int id, String label) {
        Intent ri = new Intent(this, ReplyReceiver.class).putExtra("mode", "conv" + id);
        PendingIntent pi = PendingIntent.getBroadcast(this, id, ri, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_send), label, pi)
                .addRemoteInput(new RemoteInput.Builder("reply").setLabel(label).build())
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build();
    }

    private Notification.Action plain(int id, String label) {
        Intent i = new Intent(this, ReplyReceiver.class).putExtra("mode", "action-" + label);
        PendingIntent pi = PendingIntent.getBroadcast(this, 1000 + id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_info_details), label, pi).build();
    }

    // M14: プロセスが生きている間、セッションを持ち続ける(Activity は閉じても、セッションは残る)。
    private static android.media.session.MediaSession session;

    private static void setState(int state) {
        android.media.session.PlaybackState ps = new android.media.session.PlaybackState.Builder()
                .setActions(android.media.session.PlaybackState.ACTION_PLAY | android.media.session.PlaybackState.ACTION_PAUSE
                        | android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT | android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(state, 0, state == android.media.session.PlaybackState.STATE_PLAYING ? 1f : 0f).build();
        session.setPlaybackState(ps);
    }

    private boolean postMedia(String mode) {
        if ("mediaoff".equals(mode)) {
            if (session != null) { session.release(); session = null; }
            return true;
        }
        if ("media".equals(mode)) {
            if (session == null) {
                session = new android.media.session.MediaSession(getApplicationContext(), "testnotifier");
                session.setCallback(new android.media.session.MediaSession.Callback() {
                    @Override public void onPlay() { android.util.Log.i("ReplyTest", "RECEIVED media play"); setState(android.media.session.PlaybackState.STATE_PLAYING); }
                    @Override public void onPause() { android.util.Log.i("ReplyTest", "RECEIVED media pause"); setState(android.media.session.PlaybackState.STATE_PAUSED); }
                    @Override public void onSkipToNext() { android.util.Log.i("ReplyTest", "RECEIVED media next"); }
                    @Override public void onSkipToPrevious() { android.util.Log.i("ReplyTest", "RECEIVED media previous"); }
                });
                session.setMetadata(new android.media.MediaMetadata.Builder()
                        .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, "Test Song Title")
                        .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "Test Artist").build());
            }
            session.setActive(true);
            setState(android.media.session.PlaybackState.STATE_PLAYING);
            return true;
        }
        if ("mediapause".equals(mode)) {
            if (session != null) setState(android.media.session.PlaybackState.STATE_PAUSED);
            return true;
        }
        return false;
    }

    /** M18 用の通知。処理したら true。 */
    private boolean postM18(NotificationManager nm, String mode) {
        if ("stamina".equals(mode)) return simple(nm, 41, "Test Game", "スタミナが全回復しました");
        if ("event".equals(mode)) return simple(nm, 42, "Test Game", "イベント「星の祭り」が本日23:59に終了します");
        if ("sale".equals(mode)) return simple(nm, 43, "Test Shop", "セール開催中! 最大50%OFF");
        if ("otp".equals(mode)) return simple(nm, 44, "Test Service", "認証コードは 123456 です");
        if ("progress".equals(mode)) {
            nm.notify(45, new Notification.Builder(this, "t").setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle("Downloading").setContentText("40%").setProgress(100, 40, false).build());
            return true;
        }
        if ("burst".equals(mode)) {
            for (int i = 0; i < 10; i++) {
                simple(nm, 46, "Test Game", "Same body every time");
                try { Thread.sleep(100); } catch (InterruptedException ignored) { }
            }
            return true;
        }
        return false;
    }

    private boolean simple(NotificationManager nm, int id, String title, String text) {
        nm.notify(id, new Notification.Builder(this, "t").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(text).setContentIntent(contentFor(id)).setAutoCancel(true).build());
        return true;
    }

    /** M11 用の通知。処理したら true。 */
    private boolean postM11(NotificationManager nm, String mode) {
        if (postMedia(mode)) return true;
        if (postM18(nm, mode)) return true;
        if ("clear".equals(mode)) {
            nm.cancelAll();
            return true;
        }
        if ("multi".equals(mode) || "many".equals(mode)) {
            int n = "many".equals(mode) ? 6 : 3;
            for (int i = 1; i <= n; i++) {
                nm.notify(10 + i, new Notification.Builder(this, "t").setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle("Topic " + i).setContentText("Post number " + i + " in a community you follow")
                        .setStyle(new Notification.BigTextStyle().bigText("Post number " + i + " in a community you follow"))
                        .setContentIntent(contentFor(10 + i)).setAutoCancel(true)
                        .addAction(plain(10 + i, "Go to Community")).addAction(plain(10 + i, "Mute Community")).build());
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
            }
            return true;
        }
        if ("conv".equals(mode) || "conv1".equals(mode)) {
            int count = "conv".equals(mode) ? 2 : 1;
            for (int i = 1; i <= count; i++) {
                android.app.Person p = new android.app.Person.Builder().setName("Friend " + i).build();
                Notification.MessagingStyle ms = new Notification.MessagingStyle(new android.app.Person.Builder().setName("Me").build())
                        .addMessage("First message from friend " + i, System.currentTimeMillis() - 5000, p)
                        .addMessage("Are you free tonight? This is a longer message to check how many lines are used.", System.currentTimeMillis(), p);
                nm.notify(20 + i, new Notification.Builder(this, "t").setSmallIcon(android.R.drawable.ic_dialog_email)
                        .setStyle(ms).setContentIntent(contentFor(20 + i)).setAutoCancel(true)
                        .addAction(reply(20 + i, "Reply")).addAction(plain(20 + i, "Mute chat")).build());
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
            }
            return true;
        }
        if ("group".equals(mode)) {
            for (int i = 1; i <= 2; i++) {
                nm.notify(30 + i, new Notification.Builder(this, "t").setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle("Group child " + i).setContentText("Child body " + i).setGroup("g1")
                        .setContentIntent(contentFor(30 + i)).build());
            }
            nm.notify(39, new Notification.Builder(this, "t").setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Group summary").setContentText("2 new").setGroup("g1").setGroupSummary(true).build());
            return true;
        }
        return false;
    }
}
