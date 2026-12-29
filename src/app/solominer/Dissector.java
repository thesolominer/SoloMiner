package app.solominer;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Splits a block header and a reward (coinbase) transaction into named fields, like a packet
 * dissector: each field has its byte range, a decoded value and a translation key for its name and
 * explanation. Pure Java (no Android), so it is tested off-device.
 */
final class Dissector {
    /** One field: bytes [off, off+len) of the dissected data. */
    static final class Field {
        final String key;       // L keys: "f_" + key is the name, "d_" + key the explanation
        final int off, len;
        final String value;     // decoded value, language-neutral (numbers, hex, dates)
        final String valueKey;  // optional L key shown before the value (e.g. "your address"), or null
        final boolean mine;     // true for the output that pays the user

        Field(String key, int off, int len, String value, String valueKey, boolean mine) {
            this.key = key; this.off = off; this.len = len; this.value = value; this.valueKey = valueKey; this.mine = mine;
        }
    }

    /** The 80-byte header. When live, the nonce is not final yet (the phone is searching it). */
    static List<Field> header(byte[] h, boolean live) {
        if (h.length != 80) throw new IllegalArgumentException("header");
        List<Field> f = new ArrayList<>();
        f.add(new Field("version", 0, 4, String.format(Locale.US, "0x%08x", le32(h, 0)), null, false));
        f.add(new Field("prev", 4, 32, Job.hex(Job.reverse(Arrays.copyOfRange(h, 4, 36))), null, false));
        f.add(new Field("merkle", 36, 32, Job.hex(Job.reverse(Arrays.copyOfRange(h, 36, 68))), null, false));
        long t = le32(h, 68);
        f.add(new Field("time", 68, 4, t + " (" + utc(t) + ")", null, false));
        long bits = le32(h, 72);
        f.add(new Field("bits", 72, 4, String.format(Locale.US, "0x%08x · %s", bits, sci(difficulty(bits))), null, false));
        long n = le32(h, 76);
        f.add(new Field("nonce", 76, 4, live ? "" : String.valueOf(n), live ? "nonce_searching" : null, false));
        return f;
    }

    /**
     * The reward transaction. en1Off/en1Len/en2Len say where the extranonces sit (from the job), or -1
     * when unknown; userScript marks the user's output.
     */
    static List<Field> coinbase(byte[] tx, int en1Off, int en1Len, int en2Len, byte[] userScript) {
        List<Field> f = new ArrayList<>();
        int[] p = {0};
        f.add(new Field("txver", 0, 4, String.valueOf(le32(tx, 0)), null, false));
        p[0] = 4;
        if (tx[4] == 0 && tx[5] == 1) { f.add(new Field("segwit", 4, 2, "00 01", null, false)); p[0] = 6; }
        int at = p[0];
        long ins = varint(tx, p);
        f.add(new Field("incount", at, p[0] - at, String.valueOf(ins), null, false));
        f.add(new Field("prevout", p[0], 36, "0000…0000 : ffffffff", null, false));
        p[0] += 36;
        at = p[0];
        long sl = varint(tx, p);
        f.add(new Field("siglen", at, p[0] - at, sl + " bytes", null, false));
        int s = p[0], e = (int) (s + sl);
        if (e > tx.length) throw new IllegalArgumentException("script");
        scriptSig(f, tx, s, e, en1Off, en1Len, en2Len);
        p[0] = e;
        f.add(new Field("sequence", p[0], 4, String.format(Locale.US, "0x%08x", le32(tx, p[0])), null, false));
        p[0] += 4;
        at = p[0];
        long outs = varint(tx, p);
        f.add(new Field("outcount", at, p[0] - at, String.valueOf(outs), null, false));
        for (long i = 0; i < outs; i++) {
            long v = 0;
            for (int b = 7; b >= 0; b--) v = (v << 8) | (tx[p[0] + b] & 0xff);
            f.add(new Field("value", p[0], 8, String.format(Locale.US, "%,d sat = %.8f BTC", v, v / 1e8), null, false));
            p[0] += 8;
            at = p[0];
            long len = varint(tx, p);
            f.add(new Field("scriptlen", at, p[0] - at, len + " bytes", null, false));
            byte[] sc = Arrays.copyOfRange(tx, p[0], (int) (p[0] + len));
            boolean mine = userScript != null && Arrays.equals(sc, userScript);
            boolean data = sc.length > 0 && (sc[0] & 0xff) == 0x6a;
            f.add(new Field(data ? "commit" : "script", p[0], (int) len, scriptType(sc),
                mine ? "blk_out_you" : data ? null : "blk_out_other", mine));
            p[0] += len;
        }
        if (tx[4] == 0 && tx[5] == 1 && tx.length > p[0] + 4) { // witness data sits between the outputs and the lock time
            f.add(new Field("witness", p[0], tx.length - 4 - p[0], (tx.length - 4 - p[0]) + " bytes", null, false));
            p[0] = tx.length - 4;
        }
        f.add(new Field("locktime", p[0], 4, String.valueOf(le32(tx, p[0])), null, false));
        return f;
    }

    /** The coinbase input script: height push, pool data, extranonce 1 and 2, more pool data. */
    private static void scriptSig(List<Field> f, byte[] tx, int s, int e, int en1Off, int en1Len, int en2Len) {
        int pos = s;
        int push = tx[s] & 0xff;
        if (push >= 1 && push <= 8 && s + 1 + push <= e) {
            long h = 0;
            for (int i = 0; i < push; i++) h |= (long) (tx[s + 1 + i] & 0xff) << (8 * i);
            f.add(new Field("height", s, 1 + push, String.format(Locale.US, "#%,d", h), null, false));
            pos = s + 1 + push;
        }
        boolean known = en1Off >= pos && en1Len >= 0 && en2Len >= 0 && en1Off + en1Len + en2Len <= e;
        if (known) {
            if (en1Off > pos) f.add(new Field("pooldata", pos, en1Off - pos, ascii(tx, pos, en1Off), null, false));
            if (en1Len > 0) f.add(new Field("en1", en1Off, en1Len, Job.hex(Arrays.copyOfRange(tx, en1Off, en1Off + en1Len)), null, false));
            int e2 = en1Off + en1Len;
            if (en2Len > 0) f.add(new Field("en2", e2, en2Len, Job.hex(Arrays.copyOfRange(tx, e2, e2 + en2Len)), null, false));
            pos = e2 + en2Len;
        }
        if (e > pos) f.add(new Field("pooldata", pos, e - pos, ascii(tx, pos, e), null, false));
    }

    static String scriptType(byte[] s) {
        int n = s.length;
        if (n == 22 && s[0] == 0 && s[1] == 20) return "P2WPKH";
        if (n == 34 && s[0] == 0 && s[1] == 32) return "P2WSH";
        if (n == 34 && (s[0] & 0xff) == 0x51 && s[1] == 32) return "P2TR";
        if (n == 25 && (s[0] & 0xff) == 0x76 && (s[1] & 0xff) == 0xa9 && (s[24] & 0xff) == 0xac) return "P2PKH";
        if (n == 23 && (s[0] & 0xff) == 0xa9 && (s[22] & 0xff) == 0x87) return "P2SH";
        if ((n == 35 || n == 67) && (s[n - 1] & 0xff) == 0xac) return "P2PK";
        if (n > 0 && (s[0] & 0xff) == 0x6a) return "OP_RETURN";
        return "script";
    }

    /** The readable characters of a byte range, others shown as dots. */
    static String ascii(byte[] b, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) { int c = b[i] & 0xff; sb.append(c >= 0x20 && c < 0x7f ? (char) c : '·'); }
        return sb.toString();
    }

    static double difficulty(long bits) {
        int exp = (int) (bits >>> 24);
        BigInteger mant = BigInteger.valueOf(bits & 0x7fffff);
        BigInteger target = exp >= 3 ? mant.shiftLeft(8 * (exp - 3)) : mant.shiftRight(8 * (3 - exp));
        if (target.signum() <= 0) return 0;
        return new BigDecimal(Job.DIFF1).divide(new BigDecimal(target), 4, RoundingMode.DOWN).doubleValue();
    }

    private static String sci(double d) {
        return d >= 1e12 ? String.format(Locale.US, "%.2fT", d / 1e12) : d >= 1e9 ? String.format(Locale.US, "%.2fG", d / 1e9)
            : String.format(Locale.US, "%,.2f", d);
    }

    private static String utc(long sec) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(sec * 1000L));
    }

    static long le32(byte[] b, int o) {
        return (b[o] & 0xffL) | (b[o + 1] & 0xffL) << 8 | (b[o + 2] & 0xffL) << 16 | (b[o + 3] & 0xffL) << 24;
    }

    private static long varint(byte[] b, int[] pos) {
        int first = b[pos[0]++] & 0xff;
        if (first < 0xfd) return first;
        int n = first == 0xfd ? 2 : first == 0xfe ? 4 : 8;
        long v = 0;
        for (int i = n - 1; i >= 0; i--) v = (v << 8) | (b[pos[0] + i] & 0xff);
        pos[0] += n;
        return v;
    }
}
