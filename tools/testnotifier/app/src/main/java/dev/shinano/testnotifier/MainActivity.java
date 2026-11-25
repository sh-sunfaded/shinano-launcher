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
 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String mode = getIntent().getStringExtra("mode");
        if (mode == null) mode = "ok";
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("t", "test", NotificationManager.IMPORTANCE_DEFAULT));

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
}
