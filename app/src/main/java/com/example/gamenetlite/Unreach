package com.example.gamenetlite;

/**
 * بدل ما نرمي الحزمة ونسيب اللعبة تستنى (timeout)، بنرد فوراً
 * برسالة ICMP "الوجهة مش واصلة" فاللعبة تفشل بسرعة وتكمل على P2P.
 */
final class Unreach {
    private Unreach() {}

    static byte[] reply(byte[] p, int len) {
        if (len < 28) return null;
        if (((p[0] >> 4) & 15) != 4) return null; // IPv4 بس
        int ihl = (p[0] & 15) * 4;
        if (ihl < 20 || len < ihl + 8) return null;
        int proto = p[9] & 255;
        if (proto == 1) return null; // ما نردش على ICMP

        int embed = Math.min(len, ihl + 8);
        int icmpLen = 8 + embed;
        int total = 20 + icmpLen;
        byte[] r = new byte[total];

        r[0] = 0x45;
        r[2] = (byte) (total >> 8);
        r[3] = (byte) total;
        r[6] = 0x40;
        r[8] = 64;
        r[9] = 1;
        System.arraycopy(p, 16, r, 12, 4); // المصدر = وجهة الحزمة الأصلية
        System.arraycopy(p, 12, r, 16, 4); // الوجهة = مصدر الحزمة الأصلية
        int s = checksum(r, 0, 20);
        r[10] = (byte) (s >> 8);
        r[11] = (byte) s;

        r[20] = 3;                          // Destination Unreachable
        r[21] = (byte) (proto == 17 ? 3 : 1); // UDP: port unreachable, غيره: host unreachable
        System.arraycopy(p, 0, r, 28, embed);
        int c = checksum(r, 20, icmpLen);
        r[22] = (byte) (c >> 8);
        r[23] = (byte) c;
        return r;
    }

    static int checksum(byte[] b, int off, int len) {
        long sum = 0;
        for (int i = 0; i + 1 < len; i += 2) {
            sum += ((b[off + i] & 255) << 8) | (b[off + i + 1] & 255);
        }
        if ((len & 1) == 1) sum += (b[off + len - 1] & 255) << 8;
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        return (int) (~sum & 0xffff);
    }
}
