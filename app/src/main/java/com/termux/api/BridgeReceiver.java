package com.termux.api;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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

    /** Opt-in switch for the accessibility service's USB auto-accept. */
    public static final String ACTION_USB_AUTO_ACCEPT = "com.termux.api.USB_AUTO_ACCEPT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;

        if (ACTION_USB_AUTO_ACCEPT.equals(intent.getAction())) {
            boolean enabled = intent.getBooleanExtra("enabled", false);
            SharedPreferences prefs = context.getSharedPreferences(
                    TermuxAccessibilityService.PREFS, Context.MODE_PRIVATE);
            prefs.edit()
                    .putBoolean(TermuxAccessibilityService.PREF_USB_AUTO_ACCEPT, enabled)
                    .apply();
            return;
        }

        if (!BridgeService.ACTION_START.equals(intent.getAction())) return;
        Intent service = new Intent(context, BridgeService.class);
        service.putExtra(BridgeService.EXTRA_TOKEN, intent.getStringExtra(BridgeService.EXTRA_TOKEN));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(service);
        } else {
            context.startService(service);
        }
    }
}
