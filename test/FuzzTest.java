package app.solominer;

import java.security.MessageDigest;
import java.util.Random;

/** Cross-checks the optimized Java scanner against plain MessageDigest double-SHA256, then benchmarks it. */
public class FuzzTest {
    public static void main(String[] a) throws Exception {
        Random rnd = new Random(20261113);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        Hasher h = new Hasher();
        int headers = 40, span = 150000, candidates = 0;
        for (int t = 0; t < headers; t++) {
            byte[] hdr = new byte[80];
            rnd.nextBytes(hdr);
            int start = rnd.nextInt();
            byte[] h76 = java.util.Arrays.copyOf(hdr, 76);
            h.setHeader(h76);
            int pos = 0; // next offset the scanner has not covered yet
            int next = h.javaScan(start, span);
            for (int i = 0; i < span; i++) {
                int nonce = start + i;
                hdr[76] = (byte) nonce; hdr[77] = (byte) (nonce >>> 8); hdr[78] = (byte) (nonce >>> 16); hdr[79] = (byte) (nonce >>> 24);
                byte[] d = md.digest(md.digest(hdr));
                boolean cand = d[30] == 0 && d[31] == 0;
                boolean scannerSays = next >= 0 && pos + next == i;
                if (cand != scannerSays) { System.out.println("FAIL mismatch at header " + t + " offset " + i); System.exit(1); }
                if (cand) {
                    byte[] rev = new byte[32];
                    for (int k = 0; k < 32; k++) rev[k] = d[31 - k];
                    if (!new java.math.BigInteger(1, rev).equals(h.hashNumber())) { System.out.println("FAIL hash value"); System.exit(1); }
                    candidates++;
                    pos = i + 1;
                    next = h.javaScan(start + pos, span - pos);
                }
            }
        }
        System.out.println("PASS fuzz: " + headers + " random headers x " + span + " nonces, " + candidates
            + " candidates, all identical to MessageDigest (expected about " + (long) headers * span / 65536 + ")");

        // benchmark: warm up, then time full chunks the way the miner calls it
        byte[] h76 = new byte[76];
        rnd.nextBytes(h76);
        h.setHeader(h76);
        long n = 0;
        for (int i = 0; i < 200; i++) drain(h, i << 14);
        long t0 = System.nanoTime();
        for (int i = 0; i < 600; i++) n += drain(h, i << 14);
        double fast = n / ((System.nanoTime() - t0) / 1e9);
        byte[] hdr = new byte[80];
        t0 = System.nanoTime();
        int m = 1500000;
        for (int i = 0; i < m; i++) { hdr[76] = (byte) i; hdr[77] = (byte) (i >>> 8); hdr[78] = (byte) (i >>> 16); md.digest(md.digest(hdr)); }
        double naive = m / ((System.nanoTime() - t0) / 1e9);
        System.out.printf("BENCH java engine (this x86 server, 1 thread): %.2f MH/s; naive MessageDigest loop: %.2f MH/s; ratio %.1fx%n",
            fast / 1e6, naive / 1e6, fast / naive);
    }

    static long drain(Hasher h, int start) {
        int done = 0, n = 1 << 14;
        while (done < n) { int at = h.javaScan(start + done, n - done); if (at < 0) break; done += at + 1; }
        return n;
    }
}
