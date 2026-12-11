package com.example.gamenetlite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    static final String[][] DNS = {
            {"Cloudflare", "1.1.1.1", "one.one.one.one"},
            {"Google", "8.8.8.8", "dns.google"},
            {"Quad9", "9.9.9.9", "dns.quad9.net"},
            {"AdGuard", "94.140.14.14", "dns.adguard-dns.com"},
    };

    TextView out, status, tips;
    EditText host;
    Button mainBtn, hudBtn, gameBtn, advBtn;
    LinearLayout adv;
    String bestHostname = null;

    SharedPreferences sp() {
        return getSharedPreferences("gnl", MODE_PRIVATE);
    }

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
        title.setTextSize(26);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, p / 2, 0, p / 2);
        root.addView(status);

        root.addView(label("الخطوة 1: اختار لعبتك"));
        gameBtn = btn("", v -> pickGame());
        root.addView(gameBtn);

        root.addView(label("الخطوة 2: اختار الوضع"));
        final RadioGroup rg = new RadioGroup(this);
        final RadioButton rbP2p = new RadioButton(this);
        final RadioButton rbShield = new RadioButton(this);
        rbP2p.setId(View.generateViewId());
        rbShield.setId(View.generateViewId());
        rbP2p.setText("P2P Turbo: يحجب سيرفرات الماتش (للعب أونلاين)");
        rbShield.setText("درع الخلفية: يقفل تطبيقات السوشيال أثناء اللعب");
        rg.addView(rbP2p);
        rg.addView(rbShield);
        if ("shield".equals(sp().getString("mode", "p2p"))) rbShield.setChecked(true);
        else rbP2p.setChecked(true);
        rg.setOnCheckedChangeListener((g, id) -> {
            sp().edit().putString("mode", id == rbShield.getId() ? "shield" : "p2p").apply();
            refresh();
        });
        root.addView(rg);

        root.addView(label("مستوى الحجب (للـ P2P)"));
        final RadioGroup pg = new RadioGroup(this);
        final String[] presetKeys = {"log", "names", "ip", "both", "strict"};
        final String[] presetNames = {
                "1) تسجيل بس (من غير حجب)",
                "2) حجب بالأسماء بس",
                "3) حجب 97 سيرفر بالعنوان بس",
                "4) الاتنين مع بعض",
                "5) شديد: كل سيرفرات اللعبة (جرّبه لو مفيش خصوم)"};
        final int[] presetIds = new int[5];
        String curPreset = sp().getString("preset", "log");
        for (int i = 0; i < 5; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            presetIds[i] = rb.getId();
            rb.setText(presetNames[i]);
            pg.addView(rb);
            if (presetKeys[i].equals(curPreset)) rb.setChecked(true);
        }
        pg.setOnCheckedChangeListener((g, id) -> {
            for (int i = 0; i < 5; i++) {
                if (presetIds[i] == id) sp().edit().putString("preset", presetKeys[i]).apply();
            }
            refresh();
        });
        root.addView(pg);

        root.addView(label("الخطوة 3: شغّل"));
        mainBtn = btn("", v -> startStop());
        mainBtn.setTextSize(20);
        root.addView(mainBtn);

        hudBtn = btn("", v -> toggleHud());
        root.addView(hudBtn);
        root.addView(btn("🔎 فحص الجاهزية (بنج + NAT)", v -> readiness()));
        root.addView(btn("📋 سجل الأسماء (انسخه وابعته لي)", v -> showDnsLog()));

        out = new TextView(this);
        out.setTextSize(15);
        out.setTextIsSelectable(true);
        out.setPadding(0, p / 2, 0, p / 2);
        root.addView(out);

        tips = new TextView(this);
        tips.setTextSize(14);
        tips.setText("💡 نصايح:\n"
                + "• ابدأ بمستوى 1 (تسجيل بس): اللعبة هتشتغل عادي، العب بحث دقيقتين، وبعدين افتح السجل وانسخه وابعته.\n"
                + "• البحث في P2P ممكن ياخد وقت أطول، ده طبيعي (بيدوّر على لاعبين قريبين).\n"
                + "• لو اللعبة مفتحتش أو النت وقع: اضغط وقّف وشغّل تاني.\n"
                + "• الواي فاي أحسن من داتا الموبايل للـ P2P.\n"
                + "• الـ Private DNS في الإعدادات لازم يكون Off أو Automatic.\n"
                + "• الوضعين مش بيشتغلوا مع بعض: لازم تختار واحد.\n"
                + "• قبل اللعب جرّب الفحص عشان تشوف حالة نتك.");
        tips.setPadding(0, p / 2, 0, p / 2);
        root.addView(tips);

        advBtn = btn("⚙ أدوات إضافية ▼", v -> {
            boolean show = adv.getVisibility() != View.VISIBLE;
            adv.setVisibility(show ? View.VISIBLE : View.GONE);
            advBtn.setText(show ? "⚙ أدوات إضافية ▲" : "⚙ أدوات إضافية ▼");
        });
        root.addView(advBtn);

        adv = new LinearLayout(this);
        adv.setOrientation(LinearLayout.VERTICAL);
        adv.setVisibility(View.GONE);
        adv.addView(btn("فتح بورت 3074 على الراوتر (UPnP)", v -> upnpOnly()));
        adv.addView(btn("اختبر أسرع DNS", v -> benchmark()));
        adv.addView(btn("انسخ اسم الـ DNS وافتح الإعدادات", v -> openDns()));
        host = new EditText(this);
        host.setHint("سيرفر للـ ping  مثال: 1.1.1.1:443");
        host.setText("1.1.1.1:443");
        adv.addView(host);
        adv.addView(btn("اختار تطبيقات الدرع اللي تتحجب", v -> pickApps()));
        root.addView(adv);

        setContentView(sv);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setPadding(0, 24, 0, 4);
        return t;
    }

    Button btn(String text, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(text);
        x.setOnClickListener(l);
        return x;
    }

    String gameLabel() {
        String pkg = sp().getString("game_pkg", null);
        if (pkg == null) return null;
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return pkg;
        }
    }

    void refresh() {
        if (status == null) return;
        String st;
        if (RegionService.running) st = "✅ شغّال: P2P Turbo";
        else if (ShieldService.running) st = "✅ شغّال: درع الخلفية";
        else st = "⛔ واقف";
        String g = gameLabel();
        status.setText("الحالة: " + st + "\nاللعبة: " + (g == null ? "لسه ما اخترتش" : g));
        boolean any = RegionService.running || ShieldService.running;
        mainBtn.setText(any ? "■ وقّف" : "▶ شغّل");
        gameBtn.setText(g == null ? "اضغط هنا واختار لعبتك" : g + "  (اضغط للتغيير)");
        hudBtn.setText(HudService.running ? "عداد البنج: شغّال (اضغط للإيقاف)" : "عداد البنج: واقف (اضغط للتشغيل)");
    }

    void refreshLater() {
        new Handler(Looper.getMainLooper()).postDelayed(this::refresh, 900);
    }

    // ================= زرار التشغيل / الإيقاف =================
    void startStop() {
        if (RegionService.running || ShieldService.running) {
            stopService(new Intent(this, RegionService.class));
            stopService(new Intent(this, ShieldService.class));
            Toast.makeText(this, "اتوقّف", Toast.LENGTH_SHORT).show();
            refreshLater();
            return;
        }
        String mode = sp().getString("mode", "p2p");
        if (mode.equals("p2p")) {
            if (sp().getString("game_pkg", null) == null) {
                Toast.makeText(this, "اختار لعبتك الأول (الخطوة 1)", Toast.LENGTH_LONG).show();
                return;
            }
            String pd = Settings.Global.getString(getContentResolver(), "private_dns_mode");
            if ("hostname".equals(pd)) {
                new AlertDialog.Builder(this)
                        .setTitle("لازم تغيّر إعداد")
                        .setMessage("الـ Private DNS عندك على 'اسم مضيف'، وده بيمنع الحجب. غيّره لـ Off أو Automatic من: "
                                + "الإعدادات ← الشبكة ← DNS الخاص، وارجع اضغط شغّل.")
                        .setPositiveButton("افتح الإعدادات", (d, w) -> startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)))
                        .setNegativeButton("إلغاء", null)
                        .show();
                return;
            }
            applyPreset();
        }
        Intent i = VpnService.prepare(this);
        if (i != null) {
            startActivityForResult(i, 1);
        } else {
            launch();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1 && res == RESULT_OK) launch();
    }

    void launch() {
        final boolean p2p = sp().getString("mode", "p2p").equals("p2p");
        startService(new Intent(this, p2p ? RegionService.class : ShieldService.class));
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            boolean ok = p2p ? RegionService.running : ShieldService.running;
            Toast.makeText(this, ok ? "اشتغل ✅ ادخل اللعبة دلوقتي"
                    : (p2p ? "مشتغلش. اتأكد من اختيار اللعبة" : "مشتغلش. اختار تطبيقات الدرع من الأدوات الإضافية"),
                    Toast.LENGTH_LONG).show();
            refresh();
        }, 900);
    }

    void applyPreset() {
        String pr = sp().getString("preset", "log");
        Set<String> ips = new HashSet<>();
        boolean dns = true;
        boolean block = true;
        boolean strict = false;
        if (pr.equals("log")) {
            block = false;
        } else if (pr.equals("ip")) {
            dns = false;
            ips.add("15");
        } else if (pr.equals("both")) {
            ips.add("15");
        } else if (pr.equals("strict")) {
            strict = true;
            ips.add("15");
        }
        sp().edit().putBoolean("p2p_dns", dns).putBoolean("block_names", block)
                .putBoolean("strict_names", strict)
                .putStringSet("blocked_regions", ips).apply();
    }

    // ================= عداد البنج =================
    void toggleHud() {
        if (HudService.running) {
            stopService(new Intent(this, HudService.class));
            refreshLater();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "فعّل 'العرض فوق التطبيقات' وارجع اضغط تاني", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent i = new Intent(this, HudService.class);
        String h = host == null ? "1.1.1.1:443" : host.getText().toString().trim();
        i.putExtra("host", h);
        startForegroundService(i);
        refreshLater();
    }

    // ================= دوال مساعدة وأدوات =================
    void say(String s) {
        runOnUiThread(() -> out.setText(s));
    }

    void readiness() {
        say("بفحص... حوالي 20 ثانية. سيب الشاشة مفتوحة.");
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            List<Long> idle = pingN("1.1.1.1", 443, 12);
            double[] a = stats(idle);
            if (a[0] < 0) {
                say("مفيش نت، أو Cloudflare مش واصل.");
                return;
            }

            final boolean[] stop = {false};
            for (int i = 0; i < 3; i++) {
                new Thread(() -> download(stop)).start();
            }
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
            }
            List<Long> loaded = pingN("1.1.1.1", 443, 12);
            stop[0] = true;
            double[] b = stats(loaded);

            double bloat = b[0] < 0 ? 999 : Math.max(0, b[0] - a[0]);
            String g = grade(a, bloat);

            sb.append("التقييم: ").append(g).append("\n\n");
            sb.append("البنج: ").append((int) a[0]).append(" ms\n");
            sb.append("التذبذب: ").append(String.format(Locale.US, "%.1f", a[1])).append(" ms\n");
            sb.append("أعلى قفزة: ").append((int) a[2]).append(" ms\n");
            sb.append("فقدان: ").append((int) a[3]).append("%\n");
            sb.append("زحمة الراوتر وقت التحميل: +").append((int) bloat).append(" ms\n");
            sb.append("(القياس لسيرفر Cloudflare مش لسيرفر اللعبة)\n");

            sb.append("\n--- الـ NAT ---\n");
            sb.append(natReport()).append("\n");
            String wip = wifiIp();
            if (wip == null) {
                sb.append("إنت على داتا الموبايل: غالباً CGNAT من الشركة وده طبيعي.\n");
            } else {
                sb.append(upnpText(upnp(wip)));
            }
            say(sb.toString());
        }).start();
    }

    static String grade(double[] a, double bloat) {
        double med = a[0], jit = a[1], loss = a[3];
        if (med <= 40 && jit <= 5 && loss == 0 && bloat <= 15) return "S";
        if (med <= 70 && jit <= 10 && loss <= 2 && bloat <= 40) return "A";
        if (med <= 110 && jit <= 20 && loss <= 5 && bloat <= 100) return "B";
        return "C";
    }

    static List<Long> pingN(String h, int port, int n) {
        List<Long> r = new ArrayList<>();
        InetSocketAddress addr = new InetSocketAddress(h, port);
        for (int i = 0; i < n; i++) {
            try (Socket s = new Socket()) {
                long t0 = System.nanoTime();
                s.connect(addr, 1500);
                r.add((System.nanoTime() - t0) / 1000000);
            } catch (Exception e) {
                r.add(-1L);
            }
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
            }
        }
        return r;
    }

    static double[] stats(List<Long> r) {
        List<Long> ok = new ArrayList<>();
        for (Long x : r) {
            if (x >= 0) ok.add(x);
        }
        double loss = r.isEmpty() ? 100 : 100.0 * (r.size() - ok.size()) / r.size();
        if (ok.isEmpty()) return new double[]{-1, 0, 0, 100};
        List<Long> sorted = new ArrayList<>(ok);
        Collections.sort(sorted);
        double med = sorted.get(sorted.size() / 2);
        double jit = 0;
        for (int i = 1; i < ok.size(); i++) {
            jit += Math.abs(ok.get(i) - ok.get(i - 1));
        }
        jit = ok.size() > 1 ? jit / (ok.size() - 1) : 0;
        return new double[]{med, jit, sorted.get(sorted.size() - 1), loss};
    }

    static void download(boolean[] stop) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://speed.cloudflare.com/__down?bytes=50000000").openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            InputStream in = c.getInputStream();
            byte[] buf = new byte[16384];
            while (!stop[0] && in.read(buf) >= 0) {
            }
        } catch (Exception e) {
        } finally {
            if (c != null) c.disconnect();
        }
    }

    String natReport() {
        String m1 = null, m2 = null;
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(2000);
            try {
                m1 = stunMap(s, "stun.l.google.com", 19302);
            } catch (Exception e) {
            }
            try {
                m2 = stunMap(s, "stun.cloudflare.com", 3478);
            } catch (Exception e) {
            }
        } catch (Exception e) {
        }
        if (m1 == null && m2 == null) return "تعذّر فحص الـ NAT (STUN محجوب أو الشبكة IPv6 بس).";
        if (m1 == null || m2 == null) return "الفحص ناقص، سيرفر واحد بس رد. جرّب تاني.";
        if (m1.equals(m2)) {
            return "الـ NAT بيثبّت نفس البورت (" + m1 + ") — شكله مناسب للـ P2P.";
        }
        return "الـ NAT بيغيّر البورت لكل سيرفر (Symmetric) — P2P مع ناس كتير هيبقى صعب وبحث أطول.";
    }

    static String stunMap(DatagramSocket s, String h, int port) throws Exception {
        byte[] req = new byte[20];
        req[1] = 0x01;
        req[4] = 0x21;
        req[5] = 0x12;
        req[6] = (byte) 0xA4;
        req[7] = 0x42;
        byte[] tid = new byte[12];
        new Random().nextBytes(tid);
        System.arraycopy(tid, 0, req, 8, 12);
        s.send(new DatagramPacket(req, 20, InetAddress.getByName(h), port));
        byte[] buf = new byte[512];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        s.receive(p);
        int len = ((buf[2] & 255) << 8) | (buf[3] & 255);
        int o = 20;
        while (o + 4 <= 20 + len && o + 4 <= p.getLength()) {
            int type = ((buf[o] & 255) << 8) | (buf[o + 1] & 255);
            int l = ((buf[o + 2] & 255) << 8) | (buf[o + 3] & 255);
            if (type == 0x0020 && l >= 8 && buf[o + 5] == 1) {
                int mp = (((buf[o + 6] & 255) << 8) | (buf[o + 7] & 255)) ^ 0x2112;
                int i0 = (buf[o + 8] & 255) ^ 0x21;
                int i1 = (buf[o + 9] & 255) ^ 0x12;
                int i2 = (buf[o + 10] & 255) ^ 0xA4;
                int i3 = (buf[o + 11] & 255) ^ 0x42;
                return i0 + "." + i1 + "." + i2 + "." + i3 + ":" + mp;
            }
            o += 4 + ((l + 3) & ~3);
        }
        return null;
    }

    void upnpOnly() {
        say("بدوّر على الراوتر...");
        new Thread(() -> {
            String wip = wifiIp();
            if (wip == null) {
                say("إنت مش على واي فاي. UPnP بيشتغل على الواي فاي بس.");
                return;
            }
            say(upnpText(upnp(wip)));
        }).start();
    }

    static String wifiIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || !ni.getName().startsWith("wlan")) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception e) {
        }
        return null;
    }

    static boolean isPrivate(String ip) {
        try {
            String[] p = ip.split("\\.");
            int a = Integer.parseInt(p[0]);
            int b = Integer.parseInt(p[1]);
            if (a == 10) return true;
            if (a == 172 && b >= 16 && b <= 31) return true;
            if (a == 192 && b == 168) return true;
            if (a == 100 && b >= 64 && b <= 127) return true;
            if (a == 169 && b == 254) return true;
        } catch (Exception e) {
        }
        return false;
    }

    static String upnpText(String[] u) {
        String st = u[0];
        String wan = u[1];
        StringBuilder sb = new StringBuilder();
        if (st.equals("ok")) {
            sb.append("✓ UPnP فتح بورت 3074 UDP على الراوتر.\n");
            if (wan != null) {
                if (isPrivate(wan)) {
                    sb.append("بس عنوان الراوتر العام (").append(wan)
                            .append(") خاص = CGNAT من الشركة، فالفتح مش هيفيد بره.\n");
                } else {
                    sb.append("عنوانك العام ").append(wan).append(" حقيقي، الفتح هيفيد.\n");
                }
            }
        } else if (st.equals("conflict")) {
            sb.append("⚠ جهاز تاني في البيت واخد بورت 3074. اقفل اللعبة عليه أو أعد تشغيل الراوتر.\n");
        } else if (st.equals("nodevice")) {
            sb.append("الراوتر مبيردش على UPnP (غالباً مقفول). فعّله من صفحة الراوتر.\n");
        } else if (st.equals("nowan")) {
            sb.append("لقيت الراوتر بس مفيش فيه خدمة فتح البورتات.\n");
        } else {
            sb.append("الراوتر رفض فتح البورت.\n");
        }
        return sb.toString();
    }

    static String[] upnp(String localIp) {
        String[] res = {"fail", null};
        try {
            String loc = null;
            try (DatagramSocket s = new DatagramSocket()) {
                s.setSoTimeout(2500);
                String msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\n"
                        + "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n";
                byte[] mb = msg.getBytes();
                s.send(new DatagramPacket(mb, mb.length, InetAddress.getByName("239.255.255.250"), 1900));
                byte[] buf = new byte[2048];
                while (loc == null) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    Matcher m = Pattern.compile("(?i)location:\\s*(\\S+)").matcher(new String(buf, 0, p.getLength()));
                    if (m.find()) loc = m.group(1);
                }
            } catch (Exception e) {
                res[0] = "nodevice";
                return res;
            }

            String xml = httpGet(loc);
            Matcher sm = Pattern.compile("(?s)<service>(.*?)</service>").matcher(xml);
            String type = null, ctl = null;
            while (sm.find()) {
                String blk = sm.group(1);
                Matcher tm = Pattern.compile("(?s)<serviceType>(.*?)</serviceType>").matcher(blk);
                if (tm.find() && (tm.group(1).contains("WANIPConnection") || tm.group(1).contains("WANPPPConnection"))) {
                    Matcher cm = Pattern.compile("(?s)<controlURL>(.*?)</controlURL>").matcher(blk);
                    if (cm.find()) {
                        type = tm.group(1).trim();
                        ctl = cm.group(1).trim();
                        break;
                    }
                }
            }
            if (type == null) {
                res[0] = "nowan";
                return res;
            }
            String ctlUrl = new URL(new URL(loc), ctl).toString();

            String args = "<NewRemoteHost></NewRemoteHost><NewExternalPort>3074</NewExternalPort>"
                    + "<NewProtocol>UDP</NewProtocol><NewInternalPort>3074</NewInternalPort>"
                    + "<NewInternalClient>" + localIp + "</NewInternalClient><NewEnabled>1</NewEnabled>"
                    + "<NewPortMappingDescription>GameNet Lite</NewPortMappingDescription>"
                    + "<NewLeaseDuration>";
            try {
                soap(ctlUrl, type, "AddPortMapping", args + "0</NewLeaseDuration>");
                res[0] = "ok";
            } catch (Exception e1) {
                if (String.valueOf(e1.getMessage()).contains("718")) {
                    res[0] = "conflict";
                } else {
                    try {
                        soap(ctlUrl, type, "AddPortMapping", args + "3600</NewLeaseDuration>");
                        res[0] = "ok";
                    } catch (Exception e2) {
                        res[0] = String.valueOf(e2.getMessage()).contains("718") ? "conflict" : "fail";
                    }
                }
            }
            try {
                String r = soap(ctlUrl, type, "GetExternalIPAddress", "");
                Matcher em = Pattern.compile("(?s)<NewExternalIPAddress>(.*?)</NewExternalIPAddress>").matcher(r);
                if (em.find()) res[1] = em.group(1).trim();
            } catch (Exception e) {
            }
        } catch (Exception e) {
        }
        return res;
    }

    static String httpGet(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(3000);
        c.setReadTimeout(3000);
        return readAll(c.getInputStream());
    }

    static String soap(String url, String type, String action, String args) throws Exception {
        String body = "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + action
                + " xmlns:u=\"" + type + "\">" + args + "</u:" + action + "></s:Body></s:Envelope>";
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(3000);
        c.setReadTimeout(3000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
        c.setRequestProperty("SOAPAction", "\"" + type + "#" + action + "\"");
        c.getOutputStream().write(body.getBytes("UTF-8"));
        int code = c.getResponseCode();
        String resp = readAll(code < 400 ? c.getInputStream() : c.getErrorStream());
        if (code >= 400) throw new Exception("HTTP " + code + " " + resp);
        return resp;
    }

    static String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int n;
        while ((n = is.read(b)) >= 0) o.write(b, 0, n);
        return o.toString("UTF-8");
    }

    void benchmark() {
        say("بختبر... استنى ثواني");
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
            bestHostname = bestHost;
            if (bestName == null) {
                sb.append("\nمفيش DNS رد. اتأكد من النت.");
            } else {
                sb.append("\nالأسرع: ").append(bestName)
                        .append("\nاسمه للـ Private DNS: ").append(bestHost);
            }
            String pd = Settings.Global.getString(getContentResolver(), "private_dns_mode");
            sb.append("\n\nالـ Private DNS دلوقتي: ").append(pd == null ? "غير معروف" : pd);
            say(sb.toString());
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
            Toast.makeText(this, "اعمل خطوة 3 الأول", Toast.LENGTH_SHORT).show();
        }
        startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
    }

    void pickApps() {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        Set<String> seen = new LinkedHashSet<>();
        List<String[]> rows = new ArrayList<>();
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            rows.add(new String[]{String.valueOf(ri.loadLabel(pm)), pkg});
        }
        Collections.sort(rows, (x, y) -> x[0].compareToIgnoreCase(y[0]));

        Set<String> cur = getSharedPreferences("gnl", MODE_PRIVATE).getStringSet("shield_apps", null);
        if (cur == null) cur = new HashSet<>(Arrays.asList(ShieldService.APPS));

        final String[] names = new String[rows.size()];
        final String[] pkgs = new String[rows.size()];
        final boolean[] checked = new boolean[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            names[i] = rows.get(i)[0];
            pkgs[i] = rows.get(i)[1];
            checked[i] = cur.contains(pkgs[i]);
        }

        new AlertDialog.Builder(this)
                .setTitle("اختار اللي يتحجب (متختارش لعبتك!)")
                .setMultiChoiceItems(names, checked, (d, i, c) -> checked[i] = c)
                .setPositiveButton("حفظ", (d, w) -> {
                    Set<String> sel = new HashSet<>();
                    for (int i = 0; i < pkgs.length; i++) {
                        if (checked[i]) sel.add(pkgs[i]);
                    }
                    getSharedPreferences("gnl", MODE_PRIVATE).edit().putStringSet("shield_apps", sel).apply();
                    Toast.makeText(this, "اتحفظ: " + sel.size() + " تطبيق. وقّف الدرع وشغّله تاني.", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    List<String[]> launcherApps() {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new LinkedHashSet<>();
        List<String[]> rows = new ArrayList<>();
        for (ResolveInfo ri : pm.queryIntentActivities(main, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            rows.add(new String[]{String.valueOf(ri.loadLabel(pm)), pkg});
        }
        Collections.sort(rows, (x, y) -> x[0].compareToIgnoreCase(y[0]));
        return rows;
    }

    void pickGame() {
        List<String[]> rows = launcherApps();
        final String[] names = new String[rows.size()];
        final String[] pkgs = new String[rows.size()];
        String cur = getSharedPreferences("gnl", MODE_PRIVATE).getString("game_pkg", null);
        final int[] sel = {-1};
        for (int i = 0; i < rows.size(); i++) {
            names[i] = rows.get(i)[0];
            pkgs[i] = rows.get(i)[1];
            if (pkgs[i].equals(cur)) sel[0] = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("اختار اللعبة")
                .setSingleChoiceItems(names, sel[0], (d, i) -> sel[0] = i)
                .setPositiveButton("حفظ", (d, w) -> {
                    if (sel[0] >= 0) {
                        getSharedPreferences("gnl", MODE_PRIVATE).edit()
                                .putString("game_pkg", pkgs[sel[0]]).apply();
                        Toast.makeText(this, "اتحفظت: " + names[sel[0]], Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    void pickRegions() {
        Set<String> cur = getSharedPreferences("gnl", MODE_PRIVATE).getStringSet("blocked_regions", null);
        final boolean[] checked = new boolean[RegionData.NAMES.length];
        for (int i = 0; i < checked.length; i++) {
            checked[i] = cur != null && cur.contains(String.valueOf(i));
        }
        new AlertDialog.Builder(this)
                .setTitle("علّم المناطق اللي تتحجب")
                .setMultiChoiceItems(RegionData.NAMES, checked, (d, i, c) -> checked[i] = c)
                .setPositiveButton("حفظ", (d, w) -> {
                    Set<String> sel = new HashSet<>();
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) sel.add(String.valueOf(i));
                    }
                    getSharedPreferences("gnl", MODE_PRIVATE).edit().putStringSet("blocked_regions", sel).apply();
                    Toast.makeText(this, "اتحفظ: " + sel.size() + " منطقة. وقّف الفلتر وشغّله تاني.", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    void toggleDnsMode() {
        android.content.SharedPreferences sp = getSharedPreferences("gnl", MODE_PRIVATE);
        boolean now = !sp.getBoolean("p2p_dns", true);
        sp.edit().putBoolean("p2p_dns", now).apply();
        Toast.makeText(this, now ? "حجب الأسماء: شغّال" : "حجب الأسماء: مقفول. وقّف الفلتر وشغّله تاني.",
                Toast.LENGTH_LONG).show();
    }

    void showDnsLog() {
        final String text = RegionService.logText();
        new AlertDialog.Builder(this)
                .setTitle("✓ عدّى   ✖ اتحجب")
                .setMessage(text)
                .setPositiveButton("إغلاق", null)
                .setNeutralButton("نسخ", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("dns-log", text));
                    Toast.makeText(this, "اتنسخ", Toast.LENGTH_SHORT).show();
                })
                .show();
    }
}
