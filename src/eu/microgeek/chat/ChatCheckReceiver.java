package eu.microgeek.chat;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Odbiera okresowy alarm i sprawdza czat w wątku roboczym. */
public class ChatCheckReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final PendingResult result = goAsync();
        final Context appContext = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    ChatNotifications.checkNow(appContext);
                } finally {
                    result.finish();
                }
            }
        }, "mchat-check").start();
    }
}
