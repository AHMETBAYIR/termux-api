package com.termux.api;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Starts {@link BridgeService}. Kept separate from {@code TermuxApiReceiver} so
 * the existing API dispatch is untouched.
 *
 * <p>Exported because {@code am broadcast} runs as the shell, not as this app;
 * the token in the intent is what a client must repeat on the socket, and the
 * socket name carries no authority on its own.
 */
public class BridgeReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !BridgeService.ACTION_START.equals(intent.getAction())) return;
        Intent service = new Intent(context, BridgeService.class);
        service.putExtra(BridgeService.EXTRA_TOKEN, intent.getStringExtra(BridgeService.EXTRA_TOKEN));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(service);
        } else {
            context.startService(service);
        }
    }
}
