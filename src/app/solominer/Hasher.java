package app.solominer;

import java.math.BigInteger;

/** Per-thread double-SHA256 scanner using the midstate of the first 64 header bytes. */
final class Hasher {
    private final int[] mid = new int[8], w = new int[64], h1 = new int[8], h2 = new int[8];
    private int t0, t1, t2;

    /** 1, 2 or 3: how many nonces the native engine hashes side by side. The mining loop picks the fastest. */
    int lanes = 1;

    // Engine-verification results. Written once by selfTest() on a background thread, read everywhere else.
    // They stay false until the self-test finishes, so until then scan() safely uses the pure-Java engine.
    /** True when the native ARM SHA-2 engine loaded and reproduced the Java results. */
    static volatile boolean NATIVE;
    /** True when the two-lane native variant passed the same bit-exact check. */
    static volatile boolean NATIVE2;
    /** True when the three-lane native variant passed the same bit-exact check. */
    static volatile boolean NATIVE3;
    /** Self-test progress for the UI: 0 = not started, 1 = running, 2 = finished. */
    static volatile int testState;

    private static native int nativeScan(int[] mid, int t0, int t1, int t2, int start, int n, int[] out, int lanes);

    /**
     * Verifies the native engine against the Java reference, bit-for-bit, for every lane mode.
     * This is heavy (a known block plus 24 pseudo-random headers per mode), so it MUST run on a
     * background thread — never on the UI thread. Idempotent: the first caller runs it, the rest wait.
     */
    static synchronized void selfTest() {
        if (testState != 0) return;
        testState = 1;
        boolean n1 = false, n2 = false, n3 = false;
        try {
            if (cpuHasSha2()) {
                System.loadLibrary("solominer");
                n1 = agreesWithJava(1);
                if (n1) { n2 = agreesWithJava(2); n3 = agreesWithJava(3); }
            }
        } catch (Throwable t) {
            n1 = n2 = n3 = false;
        }
        // publish 1-lane last so scan() never routes to native before every mode it may pick is verified
        NATIVE2 = n2; NATIVE3 = n3; NATIVE = n1;
        testState = 2;
    }

    private static boolean cpuHasSha2() {
        try {
            // the native code uses the SHA-2 instructions unconditionally, so make sure the CPU has them
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/cpuinfo"));
            try {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.startsWith("Features") && (" " + line + " ").contains(" sha2 ")) return true;
                }
            } finally {
                r.close();
            }
        } catch (Throwable t) {
            // no /proc/cpuinfo (e.g. a JVM test host): treat as no native support
        }
        return false;
    }

    /** Block 1 of the Bitcoin chain: the native engine must match Java on every candidate around its nonce. */
    private static boolean agreesWithJava(int lanes) {
        try {
            // 1) a known block: the native engine must find block 1's nonce with the exact hash
            byte[] b1 = Job.unhex("010000006fe28c0ab6f1b372c1a6a246ae63f74f931e8365e15a089c68d6190000000000"
                + "982051fd1e4ba744bbbe680e1fee14677ba1a3c3540bf7b1cdb606e857233e0e61bc6649ffff001d");
            // find block 1's nonce with the Java reference, then require native==Java with that nonce placed
            // at EVERY lane position (offset 0..lanes-1). For the 3-lane engine this forces the middle lane to
            // be the winning one in one of the cases, so an index-off-by-one there is caught, not left to luck.
            Hasher ref = new Hasher();
            ref.setHeader(b1);
            int base = 0x9962e301 - 20001;
            int rel = ref.javaScan(base, 20011);
            if (rel < 0) return false;
            int n1 = base + rel;
            for (int off = 0; off < lanes; off++) {
                if (!agreeOn(b1, n1 - off, off + 2, lanes, true)) return false;
            }
            // 2) many pseudo-random headers over varied nonce ranges — not just the one known block.
            // Native and Java must agree on every candidate AND every non-candidate across the range.
            long seed = 0x9E3779B97F4A7C15L;
            for (int t = 0; t < 24; t++) {
                byte[] h = new byte[76];
                for (int i = 0; i < 76; i++) { seed ^= seed << 13; seed ^= seed >>> 7; seed ^= seed << 17; h[i] = (byte) (seed >>> 20); }
                int start = (int) (seed * 2654435761L);
                if (t == 0) start = 0xFFFFFF00; // straddle the 32-bit wrap
                if (!agreeOn(h, start, 60000 - (t % 7), lanes, false)) return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Scans [start, start+n) with both engines and requires identical results; checks the hash on every candidate. */
    private static boolean agreeOn(byte[] header76, int start, int n, int lanes, boolean mustFind) {
        Hasher a = new Hasher(), b = new Hasher();
        a.setHeader(header76);
        b.setHeader(header76);
        int pos = start, remaining = n, hits = 0;
        while (remaining > 0) {
            int x = a.javaScan(pos, remaining);
            int y = nativeScan(b.mid, b.t0, b.t1, b.t2, pos, remaining, b.h2, lanes);
            if (x != y) return false;
            if (x < 0) break;
            if (!java.util.Arrays.equals(a.h2, b.h2)) return false;
            hits++;
            pos += x + 1;
            remaining -= x + 1;
        }
        return !mustFind || hits > 0;
    }

    void setHeader(byte[] h76) {
        for (int i = 0; i < 16; i++) w[i] = be(h76, 4 * i);
        Sha256.compress(Sha256.IV, w, mid);
        t0 = be(h76, 64); t1 = be(h76, 68); t2 = be(h76, 72);
    }

    private static int be(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    /**
     * Hashes nonces start..start+n-1. Returns the offset of the first nonce whose hash has at least
     * 16 leading zero bits (a candidate worth an exact check), or -1 if there is none.
     */
    int scan(int start, int n) {
        return NATIVE ? nativeScan(mid, t0, t1, t2, start, n, h2, lanes) : javaScan(start, n);
    }

    int javaScan(int start, int n) {
        final int[] w = this.w, mid = this.mid, h1 = this.h1, h2 = this.h2;
        for (int i = 0; i < n; i++) {
            w[0] = t0; w[1] = t1; w[2] = t2; w[3] = Integer.reverseBytes(start + i);
            w[4] = 0x80000000;
            w[5] = 0; w[6] = 0; w[7] = 0; w[8] = 0; w[9] = 0; w[10] = 0; w[11] = 0; w[12] = 0; w[13] = 0; w[14] = 0;
            w[15] = 640;
            Sha256.compress(mid, w, h1);
            w[0] = h1[0]; w[1] = h1[1]; w[2] = h1[2]; w[3] = h1[3];
            w[4] = h1[4]; w[5] = h1[5]; w[6] = h1[6]; w[7] = h1[7];
            w[8] = 0x80000000;
            w[9] = 0; w[10] = 0; w[11] = 0; w[12] = 0; w[13] = 0; w[14] = 0;
            w[15] = 256;
            Sha256.compress(Sha256.IV, w, h2);
            if ((h2[7] & 0xffff) == 0) return i;
        }
        return -1;
    }

    /** The last candidate's hash as the 256-bit number that is compared against the target. */
    BigInteger hashNumber() {
        byte[] b = new byte[32];
        for (int i = 0; i < 8; i++) {
            int v = Integer.reverseBytes(h2[7 - i]);
            b[4 * i] = (byte) (v >>> 24); b[4 * i + 1] = (byte) (v >>> 16); b[4 * i + 2] = (byte) (v >>> 8); b[4 * i + 3] = (byte) v;
        }
        return new BigInteger(1, b);
    }
}
