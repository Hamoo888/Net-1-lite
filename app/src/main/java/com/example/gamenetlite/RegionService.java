package com.example.gamenetlite;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * VPN محلي بيمسك اتصالات اللعبة المختارة بس:
 *  1) أي اسم سيرفر ماتش (حسب منطق الأصلي) بيرجعله 0.0.0.0 فوراً.
 *  2) أي اتصال بنطاقات المناطق المعلّمة بيتردّ عليه "مش واصل" فوراً.
 *  3) باقي الأسماء بتتمرّر لسيرفر DNS حقيقي، وباقي النت بيعدي طبيعي.
 */
public class RegionService extends VpnService {

    static volatile boolean running = false;
    static final String FAKE_DNS = "10.79.0.1";
    static final String[] UPSTREAM = {"1.1.1.1", "8.8.8.8"};

    static final ArrayDeque<String> LOG = new ArrayDeque<>();

    static void log(String s) {
        synchronized (LOG) {
            LOG.addLast(s);
            while (LOG.size() > 300) LOG.removeFirst();
        }
    }

    static String logText() {
        synchronized (LOG) {
            if (LOG.isEmpty()) return "مفيش أسماء لسه. شغّل الفلتر وادخل اللعبة.";
            StringBuilder sb = new StringBuilder();
            for (String s : LOG) sb.append(s).append("\n");
            return sb.toString();
        }
    }

    ParcelFileDescriptor tun;
    Thread t;
    FileOutputStream out;
    final Object outLock = new Object();
    ExecutorService exec;
    boolean dnsMode;
    boolean blockNames;
    boolean strictNames;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_NOT_STICKY;

        SharedPreferences sp = getSharedPreferences("gnl", MODE_PRIVATE);
        String game = sp.getString("game_pkg", null);
        Set<String> blocked = sp.getStringSet("blocked_regions", null);
        dnsMode = sp.getBoolean("p2p_dns", true);
        blockNames = sp.getBoolean("block_names", true);
        strictNames = sp.getBoolean("strict_names", false);
        if (game == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Builder b = new Builder()
                .setSession("GameNet P2P Filter")
                .setBlocking(true)
                .addAddress("10.78.0.2", 32);

        int routes = 0;
        if (dnsMode) {
            b.addDnsServer(FAKE_DNS);
            b.addRoute(FAKE_DNS, 32);
            routes++;
        }
        if (blocked != null) {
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
        exec = Executors.newFixedThreadPool(4);

        final ParcelFileDescriptor fd = tun;
        out = new FileOutputStream(fd.getFileDescriptor());
        t = new Thread(() -> {
            try (FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
                byte[] buf = new byte[32767];
                int n;
                while ((n = in.read(buf)) >= 0) {
                    if (n == 0) {
                        Thread.sleep(20);
                        continue;
                    }
                    if (dnsMode && handleDns(buf, n)) continue;
                    byte[] r = Unreach.reply(buf, n);
                    if (r != null) write(r);
                }
            } catch (Exception e) {
            }
        });
        t.start();
        return START_NOT_STICKY;
    }

    void write(byte[] r) {
        try {
            synchronized (outLock) {
                out.write(r);
            }
        } catch (Exception e) {
        }
    }

    // ---------- DNS ----------
    boolean handleDns(byte[] buf, int n) {
        if (n < 28 || ((buf[0] >> 4) & 15) != 4) return false;
        int ihl = (buf[0] & 15) * 4;
        if ((buf[9] & 255) != 17) return false;
        if (buf[16] != 10 || buf[17] != 79 || buf[18] != 0 || buf[19] != 1) return false;
        if (n < ihl + 8) return false;
        int dport = ((buf[ihl + 2] & 255) << 8) | (buf[ihl + 3] & 255);
        if (dport != 53) return false;
        final int sport = ((buf[ihl] & 255) << 8) | (buf[ihl + 1] & 255);
        int udpLen = ((buf[ihl + 4] & 255) << 8) | (buf[ihl + 5] & 255);
        int plen = Math.min(udpLen - 8, n - ihl - 8);
        if (plen < 17) return true;

        final byte[] q = Arrays.copyOfRange(buf, ihl + 8, ihl + 8 + plen);
        final byte[] srcIp = Arrays.copyOfRange(buf, 12, 16);

        int end = nameEnd(q);
        if (end < 0 || end + 4 > q.length) return true;
        String name = readName(q);
        int qtype = ((q[end + 1] & 255) << 8) | (q[end + 2] & 255);

        boolean match = strictNames ? DnsRules.isStrictServer(name) : DnsRules.isMatchServer(name);
        boolean block = match && blockNames;
        if (qtype == 1) {
            String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
            log(ts + (block ? "  ✖ " : (match ? "  ◇ " : "  ✓ ")) + name);
        }

        if (block) {
            sendUdp(srcIp, sport, blockedAnswer(q, end, qtype));
        } else {
            exec.execute(() -> forward(q, srcIp, sport));
        }
        return true;
    }

    // نهاية الاسم في سؤال الـ DNS (index آخر بايت صفر)، أو -1 لو غلط
    static int nameEnd(byte[] q) {
        int o = 12;
        while (o < q.length) {
            int l = q[o] & 255;
            if (l == 0) return o;
            if ((l & 0xC0) != 0) return -1;
            o += 1 + l;
        }
        return -1;
    }

    static String readName(byte[] q) {
        StringBuilder sb = new StringBuilder();
        int o = 12;
        while (o < q.length) {
            int l = q[o] & 255;
            if (l == 0 || (l & 0xC0) != 0 || o + 1 + l > q.length) break;
            if (sb.length() > 0) sb.append('.');
            sb.append(new String(q, o + 1, l, StandardCharsets.ISO_8859_1));
            o += 1 + l;
        }
        return sb.toString();
    }

    // رد جاهز: لـ A بيرجع 0.0.0.0، وللباقي رد فاضي
    static byte[] blockedAnswer(byte[] q, int end, int qtype) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(q[0]);
        o.write(q[1]);
        o.write(0x81);
        o.write(0x80);
        o.write(0);
        o.write(1);
        o.write(0);
        o.write(qtype == 1 ? 1 : 0);
        o.write(0);
        o.write(0);
        o.write(0);
        o.write(0);
        o.write(q, 12, end + 5 - 12);
        if (qtype == 1) {
            o.write(0xC0);
            o.write(0x0C);
            o.write(0);
            o.write(1);
            o.write(0);
            o.write(1);
            o.write(0);
            o.write(0);
            o.write(0);
            o.write(30);
            o.write(0);
            o.write(4);
            o.write(0);
            o.write(0);
            o.write(0);
            o.write(0);
        }
        return o.toByteArray();
    }

    void forward(byte[] q, byte[] srcIp, int sport) {
        try (DatagramSocket s = new DatagramSocket()) {
            protect(s);
            s.setSoTimeout(2500);
            for (String up : UPSTREAM) {
                try {
                    s.send(new DatagramPacket(q, q.length, InetAddress.getByName(up), 53));
                    byte[] rb = new byte[1500];
                    DatagramPacket p = new DatagramPacket(rb, rb.length);
                    s.receive(p);
                    sendUdp(srcIp, sport, Arrays.copyOf(rb, p.getLength()));
                    return;
                } catch (java.net.SocketTimeoutException e) {
                    // جرّب اللي بعده
                }
            }
        } catch (Exception e) {
        }
    }

    void sendUdp(byte[] dstIp, int dport, byte[] payload) {
        int len = 8 + payload.length;
        int total = 20 + len;
        byte[] r = new byte[total];
        r[0] = 0x45;
        r[2] = (byte) (total >> 8);
        r[3] = (byte) total;
        r[6] = 0x40;
        r[8] = 64;
        r[9] = 17;
        r[12] = 10;
        r[13] = 79;
        r[14] = 0;
        r[15] = 1;
        System.arraycopy(dstIp, 0, r, 16, 4);
        int cs = Unreach.checksum(r, 0, 20);
        r[10] = (byte) (cs >> 8);
        r[11] = (byte) cs;
        r[21] = 53;
        r[22] = (byte) (dport >> 8);
        r[23] = (byte) dport;
        r[24] = (byte) (len >> 8);
        r[25] = (byte) len;
        System.arraycopy(payload, 0, r, 28, payload.length);
        write(r);
    }

    @Override
    public void onRevoke() {
        stopSelf();
    }

    @Override
    public void onDestroy() {
        running = false;
        if (exec != null) exec.shutdownNow();
        try {
            if (tun != null) tun.close();
        } catch (Exception e) {
        }
        if (t != null) t.interrupt();
        super.onDestroy();
    }
}
