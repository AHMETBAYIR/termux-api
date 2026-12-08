package com.termux.api;

import com.termux.shared.logger.Logger;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

public class TermuxAccessibilityService extends AccessibilityService {

    private static final String LOG_TAG = "AccessibilityService";

    /** Opt-in: press "always" + OK on the USB attach chooser automatically. */
    public static final String PREFS = "termux_api_service";
    public static final String PREF_USB_AUTO_ACCEPT = "usb_auto_accept";

    private static final String SYSTEMUI = "com.android.systemui";

    /** Set while the service is connected; AccessibilityAPI uses it. */
    public static TermuxAccessibilityService instance;

    /**
     * The USB attach chooser is a system dialog: Android asks once per app
     * install which app should handle a device, and this build offers no API to
     * preset that choice (no `cmd package set-preferred-activity`). With this
     * enabled, the accessibility service answers the dialog for the user.
     *
     * <p>Matched on what the dialog actually is, from a captured dump:
     * package {@code com.android.systemui}, checkbox {@code android:id/alwaysUse},
     * positive button {@code android:id/button1}. There is no "usb" in any class
     * name on this ROM, so role and text are what identify it - and the dialog
     * text must mention our app, so unrelated "always use" choosers are left
     * alone.
     */
    private void maybeAutoAcceptUsbDialog(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        if (!SYSTEMUI.contentEquals(event.getPackageName())) return;

        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PREF_USB_AUTO_ACCEPT, false)) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        // Must be our own chooser: the text mentions this app.
        if (!mentionsOurApp(root, 0)) return;

        java.util.List<AccessibilityNodeInfo> always =
                root.findAccessibilityNodeInfosByViewId("android:id/alwaysUse");
        if (always == null || always.isEmpty()) return;
        AccessibilityNodeInfo box = always.get(0);
        if (!box.isChecked()) {
            box.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            Logger.logInfo(LOG_TAG, "usb auto-accept: ticked 'always'");
        }
        java.util.List<AccessibilityNodeInfo> ok =
                root.findAccessibilityNodeInfosByViewId("android:id/button1");
        if (ok != null && !ok.isEmpty()) {
            if (ok.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                Logger.logInfo(LOG_TAG, "usb auto-accept: pressed OK");
            }
        }
    }

    /** True when any visible text node mentions Termux:API. */
    private static boolean mentionsOurApp(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 20) return false;
        CharSequence t = node.getText();
        if (t != null && t.toString().contains("Termux:API")) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            if (mentionsOurApp(node.getChild(i), depth + 1)) return true;
        }
        return false;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        Logger.logDebug(LOG_TAG, "onServiceConnected");
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            maybeAutoAcceptUsbDialog(event);
        } catch (Throwable t) {
            Logger.logError(LOG_TAG, "usb auto-accept failed: " + t);
        }
    }

    @Override
    public void onInterrupt() {}
}
