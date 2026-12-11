package com.example.gamenetlite;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class MainActivity extends Activity {

    static final String[][] DNS = {
            {"Cloudflare", "1.1.1.1", "one.one.one.one"},
            {"Google", "8.8.8.8", "dns.google"},
            {"Quad9", "9.9.9.9", "dns.quad9.net"},
            {"AdGuard", "94.140.14.14", "dns.adguard-dns.com"},
    };

    TextView out;
    EditText host;
    String bestHostname = null;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(p, p, p, p);
        sv.addView(root);

        TextView title = new TextView(this);
        title.setText("GameNet Lite");
        title.setTextSize(24);
        root.addView(title);

        root.addView(btn("1) اختبر أسرع DNS", v -> benchmark()));
        root.addView(btn("2) افتح إعدادات الشبكة (وانسخ اسم الـ DNS)", v -> openDns()));

        host = new EditText(this);
        host.setHint("سيرفر للـ ping  مثال: 1.1.1.1:443");
        host.setText("1.1.1.1:443");
        root.addView(host);

        root.addView(btn("3) شغّل / وقّف عداد البنج العائم", v -> toggleHud()));
        root.addView(btn("4) شغّل / وقّف درع الخلفية", v -> toggleShield()));

        out = new TextView(this);
        out.setTextSize(15);
        out.setPadding(0, p, 0, 0);
        root.addView(out);

        setContentView(sv);
    }

    Button btn(String text, android.view.View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(text);
        x.setOnClickListener(l);
        return x;
    }

    void benchmark() {
        out.setText("بختبر... استنى ثواني");
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            long bestMs = Long.MAX_VALUE;
            String bestName = null;
            String bestHost = null;
            for (String[] d : DNS) {
                long ms = dnsRtt(d[1]);
                sb.append(d[0]).append(" (").append(d[1]).append("): ")
                        .append(ms < 0 ? "فشل" : ms + " ms").append("\n");
                if (ms >= 0 && ms < bestMs) {
                    bestMs = ms;
                    bestName = d[0];
                    bestHost = d[2];
                }
            }
            final String best = bestName == null
                    ? "مفيش DNS رد. اتأكد من النت."
                    : "\nالأسرع: " + bestName + "\nاسمه للـ Private DNS: " + bestHost;
            bestHostname = bestHost;
            final String txt = sb + best;
            runOnUiThread(() -> out.setText(txt));
        }).start();
    }

    static long dnsRtt(String ip) {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(1500);
            InetAddress a = InetAddress.getByName(ip);
            byte[] q = buildQuery();
            List<Long> r = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                try {
                    long t0 = System.nanoTime();
                    s.send(new DatagramPacket(q, q.length, a, 53));
                    byte[] buf = new byte[512];
                    s.receive(new DatagramPacket(buf, buf.length));
                    r.add((System.nanoTime() - t0) / 1000000);
                } catch (Exception e) {
                }
            }
            if (r.isEmpty()) return -1;
            Collections.sort(r);
            return r.get(r.size() / 2);
        } catch (Exception e) {
            return -1;
        }
    }

    static byte[] buildQuery() {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int id = new Random().nextInt(65535);
        o.write(id >> 8);
        o.write(id & 255);
        o.write(1);
        o.write(0);
        o.write(0);
        o.write(1);
        for (int i = 0; i < 6; i++) o.write(0);
        for (String label : new String[]{"example", "com"}) {
            o.write(label.length());
            byte[] bs = label.getBytes();
            o.write(bs, 0, bs.length);
        }
        o.write(0);
        o.write(0);
        o.write(1);
        o.write(0);
        o.write(1);
        return o.toByteArray();
    }

    void openDns() {
        if (bestHostname != null) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("dns", bestHostname));
            Toast.makeText(this, "اتنسخ: " + bestHostname
                    + "\nالصقه في: DNS خاص > اسم مضيف", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "اعمل خطوة 1 الأول", Toast.LENGTH_SHORT).show();
        }
        startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
    }

    void toggleHud() {
        if (HudService.running) {
            stopService(new Intent(this, HudService.class));
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "فعّل 'العرض فوق التطبيقات' وارجع اضغط تاني", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent i = new Intent(this, HudService.class);
        i.putExtra("host", host.getText().toString().trim());
        startForegroundService(i);
    }

    void toggleShield() {
        if (ShieldService.running) {
            stopService(new Intent(this, ShieldService.class));
            Toast.makeText(this, "الدرع اتقفل", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = VpnService.prepare(this);
        if (i != null) {
            startActivityForResult(i, 1);
        } else {
            startShield();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1 && res == RESULT_OK) startShield();
    }

    void startShield() {
        startService(new Intent(this, ShieldService.class));
        Toast.makeText(this, "الدرع اشتغل: التطبيقات اللي في القايمة اتقفلت", Toast.LENGTH_LONG).show();
    }
}
