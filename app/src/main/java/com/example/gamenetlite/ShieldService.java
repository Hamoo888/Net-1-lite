package com.example.gamenetlite;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Set;

public class ShieldService extends VpnService {

    static volatile boolean running = false;

    static final String[] APPS = {
            "com.facebook.katana",
            "com.facebook.lite",
            "com.facebook.orca",
            "com.instagram.android",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.google.android.youtube",
            "com.snapchat.android",
            "com.twitter.android",
            "com.netflix.mediaclient",
            "org.telegram.messenger",
            "com.whatsapp",
    };

    ParcelFileDescriptor tun;
    Thread t;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_NOT_STICKY;

        Set<String> sel = getSharedPreferences("gnl", MODE_PRIVATE).getStringSet("shield_apps", null);
        String[] list = sel != null ? sel.toArray(new String[0]) : APPS;

        Builder b = new Builder()
                .setSession("GameNet Shield")
                .setBlocking(true)
                .addAddress("10.77.0.2", 32)
                .addRoute("0.0.0.0", 0);
        try {
            b.addAddress("fd77::2", 128);
            b.addRoute("::", 0);
        } catch (Exception e) {
        }

        int n = 0;
        for (String p : list) {
            try {
                b.addAllowedApplication(p);
                n++;
            } catch (PackageManager.NameNotFoundException e) {
            }
        }
        if (n == 0) {
            stopSelf();
            return START_NOT_STICKY;
        }

        tun = b.establish();
        if (tun == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;

        final ParcelFileDescriptor fd = tun;
        t = new Thread(() -> {
            try (FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
                FileOutputStream out = new FileOutputStream(fd.getFileDescriptor());
                byte[] buf = new byte[32767];
                int len;
                while ((len = in.read(buf)) >= 0) {
                    if (len == 0) {
                        Thread.sleep(20);
                        continue;
                    }
                    byte[] r = Unreach.reply(buf, len);
                    if (r != null) out.write(r);
                }
            } catch (Exception e) {
            }
        });
        t.start();
        return START_NOT_STICKY;
    }

    @Override
    public void onRevoke() {
        stopSelf();
    }

    @Override
    public void onDestroy() {
        running = false;
        try {
            if (tun != null) tun.close();
        } catch (Exception e) {
        }
        if (t != null) t.interrupt();
        super.onDestroy();
    }
}
