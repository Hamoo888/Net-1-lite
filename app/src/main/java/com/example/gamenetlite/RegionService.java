package com.example.gamenetlite;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;

import java.io.FileInputStream;
import java.util.Set;

/**
 * فلتر مناطق السيرفرات: VPN محلي بيمسك بس اتصالات اللعبة المختارة
 * اللي رايحة لنطاقات المناطق اللي علّمت عليها، ويرميها. باقي النت
 * (واللعبة نفسها لأي مكان تاني) بيعدي طبيعي.
 */
public class RegionService extends VpnService {

    static volatile boolean running = false;

    ParcelFileDescriptor tun;
    Thread t;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_NOT_STICKY;

        SharedPreferences sp = getSharedPreferences("gnl", MODE_PRIVATE);
        String game = sp.getString("game_pkg", null);
        Set<String> blocked = sp.getStringSet("blocked_regions", null);
        if (game == null || blocked == null || blocked.isEmpty()) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Builder b = new Builder()
                .setSession("GameNet Region Filter")
                .addAddress("10.78.0.2", 32);

        int routes = 0;
        for (int i = 0; i < RegionData.NAMES.length; i++) {
            if (!blocked.contains(String.valueOf(i))) continue;
            for (String c : RegionData.CIDRS[i]) {
                try {
                    String[] pr = c.split("/");
                    b.addRoute(pr[0], pr.length > 1 ? Integer.parseInt(pr[1]) : 32);
                    routes++;
                } catch (Exception e) {
                }
            }
        }
        if (routes == 0) {
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            b.addAllowedApplication(game);
        } catch (PackageManager.NameNotFoundException e) {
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
                byte[] buf = new byte[32767];
                while (in.read(buf) >= 0) {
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
