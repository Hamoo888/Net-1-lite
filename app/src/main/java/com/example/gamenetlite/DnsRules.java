package com.example.gamenetlite;

import java.util.Locale;

/**
 * نفس منطق التصنيف اللي في الأصلي (الدالة sl.c): بيحدد هل اسم الدومين
 * اللي اللعبة بتسأل عنه هو سيرفر ماتش (يتحجب) ولا خدمة لازمة (تعدّي).
 */
final class DnsRules {
    private DnsRules() {}

    // دومينات لازمة للعبة وجوجل: ما بتتحجبش أبداً
    static final String[] EXEMPT = {
            "awsglobalaccelerator.com", "konami.net", "google.com", "googleapis.com"
    };

    // بدايات أسماء ELB معروفة إنها خدمات (مش سيرفرات ماتش)
    static final String[] ELB_EXEMPT_PREFIXES = {
            "cfd3958f",
            "563aa7e1",
            "a771eb34",
            "70661ce1",
            "3d3a13bd",
            "6a961ae8",
            "128a715f",
            "14d2d3fa",
            "e85d20f7",
            "f370ddb4",
            "5cd43bb0",
            "a136e732",
            "2367585e",
            "b514e158",
            "d5aa9ab1",
            "e874d3a3",
            "51273b50",
            "5823cf27",
            "16b4e66d",
            "4ddac11e",
            "ab858024",
            "d6402fb4",
            "f2815bec",
            "ba7c4ea3"
    };

    // علامات مناطق ELB المعروفة
    static final String[] ELB_REGIONS = {
            ".eu-south-1.", ".eu-central-2.", ".eu-west-3.", ".eu-south-2.",
            ".eu-west-2.", ".me-central-1.", ".eu-central-1.", ".af-south-1."
    };

    static boolean isMatchServer(String host) {
        if (host == null) return false;
        host = host.trim().toLowerCase(Locale.ROOT);
        if (host.isEmpty()) return false;
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);

        for (String e : EXEMPT) {
            if (host.contains(e)) return false;
        }

        String gcp = ".bc.googleusercontent.com";
        if (host.endsWith(gcp)) {
            String[] p = host.substring(0, host.length() - gcp.length()).split("\\.");
            if (p.length != 4) return false;
            return ipKnown(p[3] + "." + p[2] + "." + p[1] + "." + p[0]);
        }

        if (host.startsWith("ec2-") && host.contains(".compute.amazonaws.com")) {
            int dot = host.indexOf('.');
            if (dot <= 4) return false;
            String[] p = host.substring(4, dot).split("-");
            if (p.length != 4) return false;
            return ipKnown(p[0] + "." + p[1] + "." + p[2] + "." + p[3]);
        }

        if (host.contains(".elb.") && host.endsWith(".amazonaws.com")) {
            for (String pre : ELB_EXEMPT_PREFIXES) {
                int at = host.indexOf(pre);
                if (at >= 0 && at <= 3) return false;
            }
            for (String r : ELB_REGIONS) {
                if (host.contains(r)) return true;
            }
        }
        return false;
    }

    /**
     * الوضع الشديد: أي اسم من اللي اللعبة بتسأل عنه وقت مسح السيرفرات
     * (GCP بالعنوان، EC2، ELB) بيتحجب، من غير شرط إنه "معروف".
     */
    static boolean isStrictServer(String host) {
        if (host == null) return false;
        host = host.trim().toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.isEmpty()) return false;
        for (String e : EXEMPT) {
            if (host.contains(e)) return false;
        }
        String gcp = ".bc.googleusercontent.com";
        if (host.endsWith(gcp)) {
            return host.substring(0, host.length() - gcp.length()).split("\\.").length == 4;
        }
        if (host.startsWith("ec2-") && host.contains(".compute") && host.endsWith(".amazonaws.com")) {
            return true;
        }
        return host.contains(".elb.") && host.endsWith(".amazonaws.com");
    }

    /** هل العنوان جوه أي نطاق من نطاقات السيرفرات المعروفة؟ */
    static boolean ipKnown(String ip) {
        long v = toLong(ip);
        if (v < 0) return false;
        for (String[] group : RegionData.CIDRS) {
            for (String c : group) {
                if (inCidr(v, c)) return true;
            }
        }
        return false;
    }

    static long toLong(String ip) {
        try {
            String[] p = ip.split("\\.");
            if (p.length != 4) return -1;
            long v = 0;
            for (String s : p) {
                int x = Integer.parseInt(s);
                if (x < 0 || x > 255) return -1;
                v = (v << 8) | x;
            }
            return v;
        } catch (Exception e) {
            return -1;
        }
    }

    static boolean inCidr(long ip, String cidr) {
        try {
            int slash = cidr.indexOf('/');
            long base = toLong(slash < 0 ? cidr : cidr.substring(0, slash));
            int bits = slash < 0 ? 32 : Integer.parseInt(cidr.substring(slash + 1));
            if (base < 0 || bits < 0 || bits > 32) return false;
            long mask = bits == 0 ? 0 : (0xFFFFFFFFL << (32 - bits)) & 0xFFFFFFFFL;
            return (ip & mask) == (base & mask);
        } catch (Exception e) {
            return false;
        }
    }
}
