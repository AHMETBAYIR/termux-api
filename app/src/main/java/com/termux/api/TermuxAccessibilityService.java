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

    /**
     * The USB attach chooser is a system dialog: it has to be answered once per
     * app install, and Android offers no API to preset the default handler
     * (this build has no {@code cmd package set-preferred-activity}). With this
     * enabled the accessibility service fills it in, so the user never has to.
     *
     * <p>Deliberately narrow: only windows owned by com.android.systemui whose
     * class name mentions Usb, and only when a checkable "always" box and a
     * positive button are both present. Anything else is ignored.
     */
    private void maybeAutoAcceptUsbDialog(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        if (!SYSTEMUI.contentEquals(event.getPackageName())) return;
        CharSequence cls = event.getClassName();
        if (cls == null || !cls.toString().toLowerCase().contains("usb")) return;

        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PREF_USB_AUTO_ACCEPT, false)) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        // 1. tick "always" if there is a checkable node that is not checked yet
        List<AccessibilityNodeInfo> checks = root.findAccessibilityNodeInfosByViewId("");
        AccessibilityNodeInfo always = findCheckable(root, 0);
        if (always != null) {
            if (!always.isChecked()) {
                always.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                Logger.logInfo(LOG_TAG, "usb auto-accept: ticked 'always'");
            }
            // 2. press the positive button: the last enabled clickable Button
            AccessibilityNodeInfo ok = findPositiveButton(root);
            if (ok != null) {
                ok.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                Logger.logInfo(LOG_TAG, "usb auto-accept: pressed OK");
            }
        }
        if (checks != null) checks.clear();
    }

    private static AccessibilityNodeInfo findCheckable(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 20) return null;
        if (node.isCheckable()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo r = findCheckable(node.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    /** The dialog's positive button is the last clickable Button in the tree. */
    private static AccessibilityNodeInfo findPositiveButton(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo result = null;
        result = lastButton(node, 0, result);
        return result;
    }

    private static AccessibilityNodeInfo lastButton(AccessibilityNodeInfo node, int depth,
                                                    AccessibilityNodeInfo best) {
        if (node == null || depth > 20) return best;
        CharSequence cn = node.getClassName();
        if (cn != null && "android.widget.Button".contentEquals(cn)
                && node.isEnabled() && node.isClickable()) {
            best = node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            best = lastButton(node.getChild(i), depth + 1, best);
        }
        return best;
    }

	public static TermuxAccessibilityService instance;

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
