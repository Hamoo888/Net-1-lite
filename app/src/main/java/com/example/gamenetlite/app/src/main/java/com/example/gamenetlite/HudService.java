package com.example.gamenetlite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

import java.net.InetSocketAddress;
import java.net.Socket;

public class HudService extends Service {

    static volatile boolean running = false;

    WindowManager wm;
    TextView tv;
    Thread t;

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_NOT_STICKY;

        String target = intent != null ? intent.getStringExtra("host") : null;
        if (target == null || target.isEmpty()) target = "1.1.1.1:443";
        int idx = target.lastIndexOf(':');
        final String h = idx > 0 ? target.substring(0, idx) : target;
        int pt = 443;
        if (idx > 0) {
            try {
                pt = Integer.parseInt(target.substring(idx + 1));
            } catch (Exception e) {
                pt = 443;
            }
        }
        final int port = pt;

        NotificationChannel ch = new NotificationChannel("hud", "Ping HUD",
                NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        Notification n = new Notification.Builder(this, "hud")
                .setContentTitle("Ping HUD")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }

        running = true;

        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        tv = new TextView(this);
        tv.setTextColor(Color.GREEN);
        tv.setBackgroundColor(0x99000000);
        tv.setPadding(20, 8, 20, 8);
        tv.setTextSize(14);
        tv.setText("PING ...");

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = 20;
        lp.y = 80;
        wm.addView(tv, lp);

        t = new Thread(() -> {
            long last = -1;
            InetSocketAddress addr = new InetSocketAddress(h, port);
            while (running) {
                long ms = -1;
                try (Socket s = new Socket()) {
                    long t0 = System.nanoTime();
                    s.connect(addr, 2000);
                    ms = (System.nanoTime() - t0) / 1000000;
                } catch (Exception e) {
                }
                final String txt;
                final int color;
                if (ms < 0) {
                    txt = "PING: X";
                    color = Color.RED;
                } else {
                    long jit = last < 0 ? 0 : Math.abs(ms - last);
                    txt = "PING " + ms + "ms | JIT " + jit;
                    color = ms < 60 ? Color.GREEN : (ms < 120 ? Color.YELLOW : Color.RED);
                    last = ms;
                }
                tv.post(() -> {
                    tv.setText(txt);
                    tv.setTextColor(color);
                });
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    break;
                }
            }
        });
        t.start();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (t != null) t.interrupt();
        try {
            if (tv != null && wm != null) wm.removeView(tv);
        } catch (Exception e) {
        }
        super.onDestroy();
    }
                            }
