package com.termux.api;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;
import android.os.IBinder;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import android.net.LocalServerSocket;
import android.net.LocalSocket;

/**
 * Resident request server: the fast path for API calls.
 *
 * <p>Every {@code termux-*} call today costs an {@code am broadcast} plus a fresh
 * ART start (~28 ms after the native-cmd shim, 155 ms before it). This service
 * starts once and answers newline-delimited JSON over an abstract unix socket,
 * so each call afterwards is a socket round trip (measured ~1-3 ms with the USB
 * bridge's identical design).
 *
 * <p>Started by {@link BridgeReceiver} with a token; the first line a client
 * sends must repeat that token, so an unrelated app cannot attach to a running
 * instance by guessing the socket name. The exposure is the same as Termux:API's
 * own broadcast surface: any app can start its own instance, which is why the
 * socket name carries no authority.
 *
 * <p>Protocol:
 * <pre>
 *   client -> {"token":"..."}                      server -> {"ok":true}
 *   client -> {"method":"BatteryStatus"}           server -> {"result":{...}}
 *   client -> {"method":"ClipboardGet"}            server -> {"result":{"text":...}}
 *   client -> {"method":"ClipboardSet","text":"x"} server -> {"ok":true}
 *   client -> {"method":"Stop"}                    server -> {"ok":true}, exits
 * </pre>
 */
public class BridgeService extends Service {

    private static final String TAG = "termux-api-bridge";
    public static final String ACTION_START = "com.termux.api.BRIDGE_START";
    public static final String EXTRA_TOKEN = "token";
    public static final String SOCKET_NAME = "termux-api-bridge";

    private volatile String token;
    private volatile boolean running;
    private Thread acceptor;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String t = intent != null ? intent.getStringExtra(EXTRA_TOKEN) : null;
        if (t == null || t.isEmpty()) {
            Log.e(TAG, "no token; refusing to start");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running && t.equals(token)) {
            return START_STICKY;   // already serving with this token
        }
        token = t;
        startForegroundNotification();
        if (!running) startServer();
        return START_STICKY;
    }

    /**
     * Android 8+ refuses a background service start, and 12+ kills a resident
     * process without a foreground notification, so the bridge advertises
     * itself. It is the honest signal that something is listening.
     */
    private void startForegroundNotification() {
        String channel = "termux_api_bridge";
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(channel, "Termux:API bridge",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                ? new Notification.Builder(this, channel)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("Termux:API bridge")
                .setContentText("Resident request server is running")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .build();
        startForeground(1, n);
    }

    private void startServer() {
        running = true;
        acceptor = new Thread(this::acceptLoop, "bridge-accept");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    private void acceptLoop() {
        try (LocalServerSocket server = new LocalServerSocket(SOCKET_NAME)) {
            Log.i(TAG, "listening on @" + SOCKET_NAME);
            while (running) {
                LocalSocket client = server.accept();
                Thread t = new Thread(() -> serve(client), "bridge-client");
                t.setDaemon(true);
                t.start();
            }
        } catch (Exception e) {
            Log.e(TAG, "accept loop ended: " + e);
        }
    }

    private void serve(LocalSocket client) {
        try (LocalSocket c = client;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
             Writer out = new OutputStreamWriter(c.getOutputStream(), StandardCharsets.UTF_8)) {

            String first = in.readLine();
            if (first == null || !first.contains(token)) {
                out.write("{\"error\":\"bad token\"}\n");
                out.flush();
                return;
            }
            out.write("{\"ok\":true}\n");
            out.flush();

            String line;
            while ((line = in.readLine()) != null) {
                String reply = handle(line);
                out.write(reply);
                out.write("\n");
                out.flush();
                if (reply.contains("\"stopped\"")) break;
            }
        } catch (Exception e) {
            Log.e(TAG, "client ended: " + e);
        }
    }

    /** Minimal JSON string extraction; the protocol is deliberately tiny. */
    private static String field(String json, String key) {
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return null;
        int c = json.indexOf(':', i + needle.length());
        if (c < 0) return null;
        int q = json.indexOf('"', c + 1);
        if (q < 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int p = q + 1; p < json.length(); p++) {
            char ch = json.charAt(p);
            if (ch == '\\' && p + 1 < json.length()) {
                char n = json.charAt(++p);
                sb.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
            } else if (ch == '"') {
                break;
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                case '\t': sb.append("\\t");  break;
                default:   sb.append(c);
            }
        }
        return sb.toString();
    }

    private String handle(String line) {
        String method = field(line, "method");
        if (method == null) return "{\"error\":\"no method\"}";
        switch (method) {
            case "Ping":
                return "{\"ok\":true}";
            case "UsbAcceptDialog": {
                boolean done = TermuxAccessibilityService.acceptUsbDialogNow();
                return "{\"result\":{\"accepted\":" + done + "}}";
            }
            case "UsbAutoAcceptStatus": {
                boolean on = getSharedPreferences(TermuxAccessibilityService.PREFS,
                        Context.MODE_PRIVATE)
                        .getBoolean(TermuxAccessibilityService.PREF_USB_AUTO_ACCEPT, false);
                return "{\"result\":{\"enabled\":" + on + "}}";
            }
            case "Stop":
                running = false;
                stopSelf();
                return "{\"ok\":true,\"stopped\":true}";
            case "BatteryStatus": {
                BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
                int pct = bm != null
                        ? bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) : -1;
                return "{\"result\":{\"percentage\":" + pct + "}}";
            }
            case "ClipboardGet": {
                ClipboardManager cm =
                        (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null || !cm.hasPrimaryClip()) return "{\"result\":{\"text\":\"\"}}";
                ClipData clip = cm.getPrimaryClip();
                CharSequence text = (clip != null && clip.getItemCount() > 0)
                        ? clip.getItemAt(0).coerceToText(this) : "";
                return "{\"result\":{\"text\":\"" + escape(String.valueOf(text)) + "\"}}";
            }
            case "ClipboardSet": {
                String text = field(line, "text");
                ClipboardManager cm =
                        (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null) return "{\"error\":\"no clipboard service\"}";
                cm.setPrimaryClip(ClipData.newPlainText("termux-api-bridge", text == null ? "" : text));
                return "{\"ok\":true}";
            }
            default:
                return "{\"error\":\"unknown method: " + escape(method) + "\"}";
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
