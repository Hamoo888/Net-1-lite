package com.example.gamenetlite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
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
        title.setText("GameNet Lite v2");
        title.setTextSize(24);
        root.addView(title);

        root.addView(btn("1) فحص الجاهزية (ping + NAT + bufferbloat)", v -> readiness()));
        root.addView(btn("2) افتح بورت 3074 على الراوتر (UPnP)", v -> upnpOnly()));
        root.addView(btn("3) اختبر أسرع DNS", v -> benchmark()));
        root.addView(btn("    انسخ اسم الـ DNS وافتح الإعدادات", v -> openDns()));

        host = new EditText(this);
        host.setHint("سيرفر للـ ping  مثال: 1.1.1.1:443");
        host.setText("1.1.1.1:443");
        root.addView(host);

        root.addView(btn("4) عداد البنج العائم (شغّل / وقّف)", v -> toggleHud()));
        root.addView(btn("5) اختار التطبيقات اللي تتحجب", v -> pickApps()));
        root.addView(btn("6) الدرع (شغّل / وقّف)", v -> toggleShield()));
        root.addView(btn("7) فلتر المناطق: اختار اللعبة", v -> pickGame()));
        root.addView(btn("8) فلتر المناطق: علّم المناطق اللي تتحجب", v -> pickRegions()));
        root.addView(btn("9) فلتر المناطق (شغّل / وقّف)", v -> toggleRegion()));
        root.addView(btn("10) حجب سيرفرات الماتش بالاسم (P2P Turbo): تفعيل/إلغاء", v -> toggleDnsMode()));
        root.addView(btn("11) سجل الأسماء اللي اللعبة بتسأل عنها", v -> showDnsLog()));

        out = new TextView(this);
        out.setTextSize(15);
        out.setTextIsSelectable(true);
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

    void say(String s) {
        runOnUiThread(() -> out.setText(s));
    }

    // ================= 1) فحص الجاهزية =================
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

    // ================= NAT عن طريق STUN =================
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

    // ================= UPnP =================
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

    // ================= 3) DNS =================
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

    // ================= 4) عداد البنج =================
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

    // ================= 5) اختيار تطبيقات الدرع =================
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

    // ================= 6) الدرع =================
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
        if (req == 2 && res == RESULT_OK) startRegion();
    }

    void startShield() {
        startService(new Intent(this, ShieldService.class));
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (ShieldService.running) {
                Toast.makeText(this, "الدرع اشتغل", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "مفيش تطبيقات مختارة. اختار من زرار 5", Toast.LENGTH_LONG).show();
            }
        }, 800);
    }

    // ================= 7-9) فلتر مناطق السيرفرات =================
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

    void toggleRegion() {
        if (RegionService.running) {
            stopService(new Intent(this, RegionService.class));
            Toast.makeText(this, "الفلتر اتقفل", Toast.LENGTH_SHORT).show();
            return;
        }
        android.content.SharedPreferences sp = getSharedPreferences("gnl", MODE_PRIVATE);
        Set<String> bl = sp.getStringSet("blocked_regions", null);
        if (sp.getString("game_pkg", null) == null) {
            Toast.makeText(this, "اختار اللعبة الأول (زرار 7)", Toast.LENGTH_LONG).show();
            return;
        }
        boolean dnsMode = sp.getBoolean("p2p_dns", true);
        if ((bl == null || bl.isEmpty()) && !dnsMode) {
            Toast.makeText(this, "علّم المناطق (زرار 8) أو فعّل حجب الأسماء (زرار 10)", Toast.LENGTH_LONG).show();
            return;
        }
        String pd = Settings.Global.getString(getContentResolver(), "private_dns_mode");
        if (dnsMode && "hostname".equals(pd)) {
            Toast.makeText(this, "الـ Private DNS لازم يكون Off أو Automatic عشان حجب الأسماء يشتغل", Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = VpnService.prepare(this);
        if (i != null) {
            startActivityForResult(i, 2);
        } else {
            startRegion();
        }
    }

    void startRegion() {
        startService(new Intent(this, RegionService.class));
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (RegionService.running) {
                Toast.makeText(this, "الفلتر اشتغل (الدرع اتقفل لأن VPN واحد بس يشتغل)", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "الفلتر مشتغلش. راجع اللعبة والمناطق", Toast.LENGTH_LONG).show();
            }
        }, 800);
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
        o += 4 + ((l + 3) & ~3);
        }
        return null;
    }

    // ================= UPnP =================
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

    // ================= 3) DNS =================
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

    // ================= 4) عداد البنج =================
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

    // ================= 5) اختيار تطبيقات الدرع =================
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

    // ================= 6) الدرع =================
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
        if (req == 2 && res == RESULT_OK) startRegion();
    }

    void startShield() {
        startService(new Intent(this, ShieldService.class));
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (ShieldService.running) {
                Toast.makeText(this, "الدرع اشتغل", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "مفيش تطبيقات مختارة. اختار من زرار 5", Toast.LENGTH_LONG).show();
            }
        }, 800);
    }

    // ================= 7-9) فلتر مناطق السيرفرات =================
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

    void toggleRegion() {
        if (RegionService.running) {
            stopService(new Intent(this, RegionService.class));
            Toast.makeText(this, "الفلتر اتقفل", Toast.LENGTH_SHORT).show();
            return;
        }
        android.content.SharedPreferences sp = getSharedPreferences("gnl", MODE_PRIVATE);
        Set<String> bl = sp.getStringSet("blocked_regions", null);
        if (sp.getString("game_pkg", null) == null) {
            Toast.makeText(this, "اختار اللعبة الأول (زرار 7)", Toast.LENGTH_LONG).show();
            return;
        }
        if (bl == null || bl.isEmpty()) {
            Toast.makeText(this, "علّم المناطق اللي تتحجب (زرار 8)", Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = VpnService.prepare(this);
        if (i != null) {
            startActivityForResult(i, 2);
        } else {
            startRegion();
        }
    }

    void startRegion() {
        startService(new Intent(this, RegionService.class));
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (RegionService.running) {
                Toast.makeText(this, "الفلتر اشتغل (الدرع اتقفل لأن VPN واحد بس يشتغل)", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "الفلتر مشتغلش. راجع اللعبة والمناطق", Toast.LENGTH_LONG).show();
            }
        }, 800);
    }
}
