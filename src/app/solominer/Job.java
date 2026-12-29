package app.solominer;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/** One unit of work received from the pool (Stratum mining.notify). Immutable. (Non-final so a test can observe header building.) */
class Job {
    static final BigInteger DIFF1 = BigInteger.valueOf(0xFFFFL).shiftLeft(208);

    final String jobId, ntimeHex;
    final byte[] coinb1, coinb2, extranonce1;
    final byte[][] branches;
    final int extranonce2Size;
    final byte[] head36 = new byte[36]; // version + previous block hash, in header byte order
    final byte[] tail8 = new byte[8];   // ntime + nbits, in header byte order
    final BigInteger shareTarget, netTarget;
    final double netDiff;
    /** Where the reward of this job goes; checked against the user's address when the job arrives. */
    final Payout payout;
    /** The height of the block this job builds (read from the coinbase, BIP34), or 0 if unreadable. */
    final long height;
    /** For the block screen: the previous block's hash as explorers show it, the raw version and bits, when it arrived. */
    final String prevHashDisplay, versionHex, nbitsHex;
    final long receivedAt = System.currentTimeMillis();
    /** Readable text the pool wrote into the coinbase (its signature), or "" if there is none. */
    final String poolTag;

    Job(String jobId, String prevHash, String coinb1, String coinb2, String[] branches, String version,
        String nbits, String ntime, String extranonce1, int extranonce2Size, double shareDiff, byte[] userScript) {
        // reject an out-of-range extranonce2 size BEFORE anything is allocated from it; real pools use 4-8
        if (extranonce2Size < 0 || extranonce2Size > 64) throw new IllegalArgumentException("extranonce2 size");
        this.jobId = jobId;
        this.ntimeHex = ntime;
        this.coinb1 = unhex(coinb1);
        this.coinb2 = unhex(coinb2);
        this.extranonce1 = unhex(extranonce1);
        this.extranonce2Size = extranonce2Size;
        this.branches = new byte[branches.length][];
        for (int i = 0; i < branches.length; i++) this.branches[i] = unhex(branches[i]);
        System.arraycopy(reverse(unhex(version)), 0, head36, 0, 4);
        byte[] p = unhex(prevHash);
        if (p.length != 32) throw new IllegalArgumentException("prevhash");
        for (int i = 0; i < 32; i++) head36[4 + i] = p[(i & ~3) + 3 - (i & 3)]; // swap each 4-byte word
        System.arraycopy(reverse(unhex(ntime)), 0, tail8, 0, 4);
        byte[] bits = unhex(nbits);
        System.arraycopy(reverse(bits), 0, tail8, 4, 4);
        int exp = bits[0] & 0xff;
        BigInteger mant = BigInteger.valueOf(((bits[1] & 0x7f) << 16) | ((bits[2] & 0xff) << 8) | (bits[3] & 0xff));
        netTarget = exp >= 3 ? mant.shiftLeft(8 * (exp - 3)) : mant.shiftRight(8 * (3 - exp));
        netDiff = netTarget.signum() > 0 ? new BigDecimal(DIFF1).divide(new BigDecimal(netTarget), 4, RoundingMode.DOWN).doubleValue() : 0;
        if (!(shareDiff > 0)) shareDiff = 1;
        shareTarget = new BigDecimal(DIFF1).divide(new BigDecimal(shareDiff), 0, RoundingMode.DOWN).toBigInteger();
        // the reward outputs do not depend on the extranonce, so any value shows where the money goes
        payout = Payout.check(coinbase(new byte[Math.max(0, extranonce2Size)]), userScript);
        height = parseHeight(this.coinb1);
        prevHashDisplay = hex(reverse(java.util.Arrays.copyOfRange(head36, 4, 36)));
        versionHex = version;
        nbitsHex = nbits;
        // the extranonces are blanked first: their bytes may happen to be printable and are not part of the tag
        byte[] blank = new byte[this.coinb1.length + this.extranonce1.length + Math.max(0, extranonce2Size) + this.coinb2.length];
        System.arraycopy(this.coinb1, 0, blank, 0, this.coinb1.length);
        System.arraycopy(this.coinb2, 0, blank, blank.length - this.coinb2.length, this.coinb2.length);
        poolTag = poolTag(blank);
    }

    /** The block's time as Unix seconds (the header's ntime field). */
    long ntimeSeconds() { return Long.parseLong(ntimeHex, 16); }

    /**
     * How many transactions the block holds, as a range: the merkle branch count n tells it lies
     * between 2^(n-1)+1 and 2^n (the reward transaction included). With no branches it is just 1.
     */
    long txMin() { return branches.length == 0 ? 1 : (1L << (branches.length - 1)) + 1; }
    long txMax() { return branches.length == 0 ? 1 : 1L << branches.length; }

    /** The new coins of a block at this height (50 BTC halved every 210,000 blocks), in satoshi. */
    static long subsidy(long height) {
        long halvings = height / 210000;
        return halvings >= 64 ? 0 : 5000000000L >> halvings;
    }

    /**
     * The readable part of the coinbase input script: after the height push, pools write a tag such
     * as "/public-pool.io/". Keeps runs of 3+ printable ASCII characters, at most 60 characters.
     */
    static String poolTag(byte[] tx) {
        try {
            int pos = 4;
            if (tx[4] == 0 && tx[5] == 1) pos = 6;  // witness marker and flag
            pos += 1 + 36;                          // input count (one) and the null prevout
            int len = tx[pos++] & 0xff;
            if (len >= 0xfd || pos + len > tx.length) return "";
            int start = pos, end = pos + len;
            int push = tx[pos] & 0xff;              // skip the BIP34 height push
            if (push >= 1 && push <= 8) start = pos + 1 + push;
            StringBuilder out = new StringBuilder(), run = new StringBuilder();
            for (int i = start; i <= end; i++) {
                int c = i < end ? tx[i] & 0xff : 0;
                if (c >= 0x20 && c < 0x7f) { run.append((char) c); continue; }
                if (run.length() >= 3) { if (out.length() > 0) out.append(' '); out.append(run.toString().trim()); }
                run.setLength(0);
            }
            String r = out.toString().trim();
            return r.length() > 60 ? r.substring(0, 60) : r;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * The block height, which every block since BIP34 carries at the start of the coinbase scriptSig:
     * a push of the height in little-endian. 0 if the coinbase does not begin as expected.
     */
    private static long parseHeight(byte[] cb) {
        // version(4) + input count(1) + prevout hash(32) + prevout index(4) = 41, then scriptSig length
        int pos = 41;
        if (cb.length <= pos || (cb[pos] & 0xff) >= 0xfd) return 0; // single-byte scriptSig length expected
        pos++;
        int push = cb[pos++] & 0xff; // the BIP34 height push opcode: how many bytes of height follow
        if (push < 1 || push > 6 || pos + push > cb.length) return 0;
        long h = 0;
        for (int i = 0; i < push; i++) h |= (long) (cb[pos + i] & 0xff) << (8 * i);
        return h;
    }

    /** The complete coinbase transaction for the given extranonce2. */
    byte[] coinbase(byte[] extranonce2) {
        byte[] cb = new byte[coinb1.length + extranonce1.length + extranonce2.length + coinb2.length];
        int o = 0;
        System.arraycopy(coinb1, 0, cb, o, coinb1.length); o += coinb1.length;
        System.arraycopy(extranonce1, 0, cb, o, extranonce1.length); o += extranonce1.length;
        System.arraycopy(extranonce2, 0, cb, o, extranonce2.length); o += extranonce2.length;
        System.arraycopy(coinb2, 0, cb, o, coinb2.length);
        return cb;
    }

    /** First 76 bytes of the block header for the given extranonce2 (the nonce is appended by the hasher). */
    byte[] header76(byte[] extranonce2) {
        byte[] root = Sha256.sha256d(coinbase(extranonce2));
        byte[] pair = new byte[64];
        for (byte[] br : branches) {
            System.arraycopy(root, 0, pair, 0, 32);
            System.arraycopy(br, 0, pair, 32, 32);
            root = Sha256.sha256d(pair);
        }
        byte[] h = new byte[76];
        System.arraycopy(head36, 0, h, 0, 36);
        System.arraycopy(root, 0, h, 36, 32);
        System.arraycopy(tail8, 0, h, 68, 8);
        return h;
    }

    static byte[] unhex(String s) {
        int n = s.length() / 2;
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return sb.toString();
    }

    static byte[] reverse(byte[] b) {
        byte[] r = new byte[b.length];
        for (int i = 0; i < b.length; i++) r[i] = b[b.length - 1 - i];
        return r;
    }
}
