package com.termux.api.activities;

import android.app.Activity;
import android.os.Bundle;

/**
 * Headless trampoline for {@code android.hardware.usb.action.USB_DEVICE_ATTACHED}.
 *
 * <p>Declaring that intent filter is what makes Android apply the USB permission
 * grant to this app's UID on attach, without showing the "Allow access to USB
 * device" dialog. Because the filter must live on an activity, a normal activity
 * would open the app's UI every time a device is plugged in. This one has no UI
 * ({@code Theme.NoDisplay}) and finishes immediately.
 *
 * <p>Nothing else is needed here: the system has already granted the device to
 * the shared UID, so {@code termux-usb} and the resident USB bridge open it on
 * demand.
 */
public class UsbAttachActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        finish();
    }
}
