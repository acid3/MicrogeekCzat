package eu.microgeek.chat;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Po restarcie urządzenia przywraca okresowe sprawdzanie, jeśli było włączone. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            ChatNotifications.schedule(context.getApplicationContext());
        }
    }
}
