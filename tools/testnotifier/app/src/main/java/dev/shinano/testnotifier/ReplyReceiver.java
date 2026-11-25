package dev.shinano.testnotifier;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

public class ReplyReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Bundle results = RemoteInput.getResultsFromIntent(intent);
        CharSequence text = results == null ? null : results.getCharSequence("reply");
        Log.i("ReplyTest", "RECEIVED mode=" + intent.getStringExtra("mode") + " text=[" + text + "] source="
                + RemoteInput.getResultsSource(intent));
    }
}
