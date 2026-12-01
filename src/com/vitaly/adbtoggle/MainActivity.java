package com.vitaly.adbtoggle;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.text.method.ScrollingMovementMethod;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.InputStreamReader;

/**
 * Toggle adb-over-TCP on Android 4.x, where Settings has no "adb over network"
 * option at all (that only exists from Android 11 wireless debugging).
 *
 * adbd reads service.adb.tcp.port / persist.adb.tcp.port once, in adb_main(),
 * before its event loop starts (AOSP 4.2.1 adb/adb.c:1195-1209), and binds the
 * listener with socket_inaddr_any_server(), i.e. 0.0.0.0. So a change only takes
 * effect after "ctl.restart adbd", and the persist.* copy is what survives a reboot.
 *
 * Everything goes through su: init only honours "ctl.*" property writes from
 * AID_ROOT / AID_SYSTEM (AOSP 4.2.1 init/property_service.c:261 check_control_perms).
 */
public class MainActivity extends Activity {

    private static final String TAG = "AdbToggle";
    private static final int PORT = 5555;
    private static final String PORT_HEX = "15B3"; // 5555

    private TextView mStatus;
    private TextView mLog;
    private Button mOn;
    private Button mOff;
    private Button mWifi;
    private final Handler mUi = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("ADB over Wi-Fi");

        int pad = dp(12);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(0xFFF4F4F4);

        mStatus = new TextView(this);
        mStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mStatus.setTextColor(0xFF101010);
        mStatus.setPadding(0, 0, 0, dp(10));
        root.addView(mStatus, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        mOn = mkButton("ADB ON");
        mOff = mkButton("ADB OFF");
        mWifi = mkButton("Restart\nWi-Fi");
        addWeighted(row, mOn);
        addWeighted(row, mOff);
        addWeighted(row, mWifi);
        root.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setTextColor(0xFF505050);
        hint.setPadding(0, dp(10), 0, dp(6));
        hint.setText("ON  = adb listens on port 5555 now and after every reboot\n"
                + "OFF = no TCP listener; USB is the only way back in\n"
                + "Needs root (su). adbd is restarted, so a USB link may need a replug.");
        root.addView(hint, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        mLog = new TextView(this);
        mLog.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        mLog.setTextColor(0xFF203020);
        mLog.setTypeface(android.graphics.Typeface.MONOSPACE);
        mLog.setMovementMethod(new ScrollingMovementMethod());
        mLog.setBackgroundColor(0xFFE8EDE8);
        mLog.setPadding(dp(6), dp(6), dp(6), dp(6));

        ScrollView sc = new ScrollView(this);
        sc.addView(mLog, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(sc, scLp);

        setContentView(root);

        mOn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doEnable(); }
        });
        mOff.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doDisable(); }
        });
        mWifi.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doWifiReset(); }
        });

        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    // ---------------------------------------------------------------- actions

    private void doEnable() {
        Log.i(TAG, "action=enable");
        log("--- ADB ON ---");
        setButtons(false);
        new Thread(new Runnable() {
            public void run() {
                // keep USB debugging itself enabled, else adbd never starts
                String out = root("setprop persist.service.adb.enable 1\n"
                        + "settings put global adb_enabled 1\n"
                        + "setprop persist.sys.usb.config mtp,adb\n"
                        + "setprop service.adb.tcp.port " + PORT + "\n"
                        + "setprop persist.adb.tcp.port " + PORT + "\n"
                        + "setprop ctl.restart adbd\n");
                final String o = out;
                mUi.postDelayed(new Runnable() {
                    public void run() {
                        log(o);
                        log("props: service=" + getprop("service.adb.tcp.port")
                                + " persist=" + getprop("persist.adb.tcp.port"));
                        refresh();
                        setButtons(true);
                    }
                }, 2500);
            }
        }).start();
    }

    private void doDisable() {
        Log.i(TAG, "action=disable");
        log("--- ADB OFF ---");
        setButtons(false);
        new Thread(new Runnable() {
            public void run() {
                String out = root("setprop service.adb.tcp.port \"\"\n"
                        + "setprop persist.adb.tcp.port \"\"\n"
                        + "setprop ctl.restart adbd\n");
                final String o = out;
                mUi.postDelayed(new Runnable() {
                    public void run() {
                        log(o);
                        log("props: service=" + getprop("service.adb.tcp.port")
                                + " persist=" + getprop("persist.adb.tcp.port"));
                        refresh();
                        setButtons(true);
                    }
                }, 2500);
            }
        }).start();
    }

    private void doWifiReset() {
        Log.i(TAG, "action=wifireset");
        log("--- restart Wi-Fi ---");
        setButtons(false);
        new Thread(new Runnable() {
            public void run() {
                final String o = root("svc wifi disable\nsleep 3\nsvc wifi enable\n");
                mUi.postDelayed(new Runnable() {
                    public void run() {
                        log(o);
                        refresh();
                        setButtons(true);
                    }
                }, 7000);
            }
        }).start();
    }

    // ----------------------------------------------------------------- status

    private void refresh() {
        final String ip = wifiIp();
        final String svc = getprop("service.adb.tcp.port");
        final String per = getprop("persist.adb.tcp.port");
        final int listening = tcpListening(); // 1 up, 0 down, -1 unknown
        final String adbd = getprop("init.svc.adbd");

        String listenTxt = listening == 1 ? "UP" : (listening == 0 ? "down (closed)" : "unknown");
        StringBuilder sb = new StringBuilder();
        sb.append("Wi-Fi IP: ").append(ip == null ? "(not connected)" : ip).append('\n');
        sb.append("Listener tcp/").append(PORT).append(": ").append(listenTxt).append('\n');
        sb.append("adb prop (volatile): ").append(emptyDash(svc)).append('\n');
        sb.append("adb prop (persist):  ").append(emptyDash(per)).append('\n');
        sb.append("adbd service:        ").append(adbd == null ? "unknown" : adbd).append('\n');
        if (listening == 1 && ip != null) {
            sb.append("\nfrom the host:  adb connect ").append(ip).append(':').append(PORT);
        }
        mStatus.setText(sb.toString());
        Log.i(TAG, "status listen=" + listening + " svc=" + svc + " persist=" + per + " adbd=" + adbd + " ip=" + ip);
    }

    private String emptyDash(String s) {
        return (s == null || s.length() == 0) ? "(unset)" : s;
    }

    private String getprop(String name) {
        String v = plain(new String[]{"getprop", name});
        if (v == null) return null;
        v = v.trim();
        return v.length() == 0 ? null : v;
    }

    /** 1 = something is listening on PORT, 0 = nothing, -1 = /proc/net/tcp unreadable. */
    private int tcpListening() {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader("/proc/net/tcp"));
            String line = r.readLine();
            while ((line = r.readLine()) != null) {
                String[] f = line.trim().split("\\s+");
                if (f.length < 4) continue;
                int c = f[1].indexOf(':');
                if (c < 0) continue;
                if (!f[1].substring(c + 1).equalsIgnoreCase(PORT_HEX)) continue;
                if ("0A".equals(f[3])) return 1;
            }
            return 0;
        } catch (Exception e) {
            return -1;
        } finally {
            if (r != null) try { r.close(); } catch (Exception ignored) { }
        }
    }

    private String wifiIp() {
        try {
            WifiManager wm = (WifiManager) getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm.getConnectionInfo();
            int ip = wi.getIpAddress();
            if (ip == 0) return null;
            return (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ shell

    private String root(String script) {
        String out = plain(new String[]{"su", "-c", script});
        Log.i(TAG, "su out=" + (out == null ? "null(no su?)" : out.trim().replace('\n', ' ')));
        if (out == null) return "[su failed: no root?]\n";
        return out.length() == 0 ? "[ok]\n" : out;
    }

    private String plain(String[] cmd) {
        StringBuilder sb = new StringBuilder();
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            p = pb.start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l;
            while ((l = br.readLine()) != null) sb.append(l).append('\n');
            int rc = p.waitFor();
            if (rc != 0) sb.append("[exit ").append(rc).append("]\n");
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (p != null) p.destroy();
        }
    }

    // -------------------------------------------------------------------- ui

    private Button mkButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        return b;
    }

    private void addWeighted(LinearLayout row, Button b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        row.addView(b, lp);
    }

    private void setButtons(boolean enabled) {
        mOn.setEnabled(enabled);
        mOff.setEnabled(enabled);
        mWifi.setEnabled(enabled);
    }

    private void log(final String s) {
        mLog.append(s.endsWith("\n") ? s : s + "\n");
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
