package app.solominer;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Locale;

/**
 * The full block behind a record hash: the 80-byte header plus the reward transaction and the merkle
 * branches that tie the header to it. From these anyone can recompute the record hash (proof the work
 * was done) and see that the header commits to a reward paying the user (proof it was the user's).
 * Immutable; stored as one line of text in the app's preferences.
 */
final class BestBlock {
    final byte[] header;    // 80 bytes, as hashed
    final byte[] coinbase;  // the reward transaction exactly as mined (with the extranonce)
    final byte[][] branches;
    final long height, foundAt;
    final double diff;
    /** Where the extranonces sit in the coinbase (for the byte view), or -1 when unknown. */
    final int en1Off, en1Len, en2Len;

    BestBlock(byte[] header, byte[] coinbase, byte[][] branches, long height, long foundAt, double diff) {
        this(header, coinbase, branches, height, foundAt, diff, -1, -1, -1);
    }

    BestBlock(byte[] header, byte[] coinbase, byte[][] branches, long height, long foundAt, double diff,
              int en1Off, int en1Len, int en2Len) {
        if (header.length != 80) throw new IllegalArgumentException("header");
        this.en1Off = en1Off;
        this.en1Len = en1Len;
        this.en2Len = en2Len;
        this.header = header;
        this.coinbase = coinbase;
        this.branches = branches;
        this.height = height;
        this.foundAt = foundAt;
        this.diff = diff;
    }

    /** Captures the block of a hash just found: the job's header for this extranonce2 with the nonce appended. */
    static BestBlock of(Job j, byte[] extranonce2, int nonce, double diff) {
        byte[] h = Arrays.copyOf(j.header76(extranonce2), 80);
        // the hasher feeds the nonce as a little-endian 32-bit field (see Hasher: Integer.reverseBytes)
        h[76] = (byte) nonce; h[77] = (byte) (nonce >>> 8); h[78] = (byte) (nonce >>> 16); h[79] = (byte) (nonce >>> 24);
        return new BestBlock(h, j.coinbase(extranonce2), j.branches, j.height, System.currentTimeMillis(), diff,
            j.coinb1.length, j.extranonce1.length, extranonce2.length);
    }

    /** The block hash in display form (64 hex, leading zeros first), recomputed from the header. */
    String hashHex() { return Job.hex(Job.reverse(Sha256.sha256d(header))); }

    String headerHex() { return Job.hex(header); }

    /** The previous block this header builds on, in explorer order. */
    String prevHashDisplay() { return Job.hex(Job.reverse(Arrays.copyOfRange(header, 4, 36))); }

    long timeSeconds() {
        return (header[68] & 0xffL) | (header[69] & 0xffL) << 8 | (header[70] & 0xffL) << 16 | (header[71] & 0xffL) << 24;
    }

    /** Check 1: the stored hash really comes from this header (what the proof line recomputes). */
    boolean hashMatches(String expectedHex) { return expectedHex != null && hashHex().equalsIgnoreCase(expectedHex); }

    /** Check 2: the header's merkle root is built from this reward transaction and the branches. */
    boolean merkleMatches() {
        byte[] root = Sha256.sha256d(coinbase);
        byte[] pair = new byte[64];
        for (byte[] br : branches) {
            System.arraycopy(root, 0, pair, 0, 32);
            System.arraycopy(br, 0, pair, 32, 32);
            root = Sha256.sha256d(pair);
        }
        return Arrays.equals(root, Arrays.copyOfRange(header, 36, 68));
    }

    /** Check 3: the reward transaction in this block pays the given address script. */
    boolean paysTo(byte[] userScript) { return userScript != null && Payout.check(coinbase, userScript).toUser > 0; }

    /** The record in bits, the way the app shows it: 32 + log2(difficulty). */
    double bits() { return diff > 0 ? 32 + Math.log(diff) / Math.log(2) : 0; }

    /** The record as a number, for display: hash value below the target means more leading zeros. */
    BigInteger hashNumber() { return new BigInteger(1, Job.reverse(Sha256.sha256d(header))); }

    String encode() {
        StringBuilder b = new StringBuilder("1|").append(headerHex()).append('|').append(Job.hex(coinbase)).append('|');
        for (int i = 0; i < branches.length; i++) { if (i > 0) b.append(','); b.append(Job.hex(branches[i])); }
        b.append('|').append(height).append('|').append(foundAt).append('|').append(String.format(Locale.US, "%.8f", diff));
        b.append('|').append(en1Off).append('|').append(en1Len).append('|').append(en2Len);
        return b.toString();
    }

    /** Reads a stored record block, or null if the text is missing or damaged. */
    static BestBlock decode(String s) {
        if (s == null) return null;
        try {
            String[] f = s.split("\\|", -1);
            if (f.length != 10 || !f[0].equals("1")) return null;
            byte[][] br = f[3].length() == 0 ? new byte[0][] : hexList(f[3].split(","));
            return new BestBlock(Job.unhex(f[1]), Job.unhex(f[2]), br, Long.parseLong(f[4]), Long.parseLong(f[5]), Double.parseDouble(f[6]),
                Integer.parseInt(f[7]), Integer.parseInt(f[8]), Integer.parseInt(f[9]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static byte[][] hexList(String[] parts) {
        byte[][] r = new byte[parts.length][];
        for (int i = 0; i < parts.length; i++) {
            r[i] = Job.unhex(parts[i]);
            if (r[i].length != 32) throw new IllegalArgumentException("branch");
        }
        return r;
    }
}
