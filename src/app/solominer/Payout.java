package app.solominer;

import java.util.Arrays;

/**
 * Reads the coinbase transaction of a job (the transaction that creates the block reward) and
 * works out how much of the reward it sends to the user's address. The pool builds this
 * transaction, so this is the miner's own check that a found block really pays the user.
 */
final class Payout {
    /** False when the transaction could not be read; the other fields are then meaningless. */
    final boolean parsed;
    /** Satoshi created by the block, and the part of it that goes to the user's address. */
    final long total, toUser;
    /** Every output of the reward transaction, in order: its value in satoshi and its locking script. */
    final long[] values;
    final byte[][] scripts;
    /** For each output, true when it pays the user's address. */
    final boolean[] mine;

    private static final long[] NO_VALUES = new long[0];
    private static final byte[][] NO_SCRIPTS = new byte[0][];
    private static final boolean[] NO_FLAGS = new boolean[0];

    private Payout(boolean parsed, long total, long toUser) {
        this(parsed, total, toUser, NO_VALUES, NO_SCRIPTS, NO_FLAGS);
    }

    private Payout(boolean parsed, long total, long toUser, long[] values, byte[][] scripts, boolean[] mine) {
        this.parsed = parsed;
        this.total = total;
        this.toUser = toUser;
        this.values = values;
        this.scripts = scripts;
        this.mine = mine;
    }

    /** True when output i carries data instead of coins (an OP_RETURN script, such as the witness commitment). */
    boolean isData(int i) { return scripts[i].length > 0 && (scripts[i][0] & 0xff) == 0x6a; }

    boolean paysUser() { return parsed && toUser > 0; }

    double share() { return parsed && total > 0 ? (double) toUser / total : 0; }

    /**
     * True only when the reward was read AND the user's address gets at least minShare of it. Mining
     * is allowed only in this case: if the coinbase cannot be parsed, or the user's share falls below
     * the agreed minimum (set from the pool fee the user accepts), the job is refused. Some of the reward
     * must always go to the user, whatever fee is allowed: even at a 100% fee setting, a block that pays
     * the user nothing is never mined.
     */
    boolean meets(double minShare) { return parsed && toUser > 0 && share() >= minShare; }

    static Payout check(byte[] tx, byte[] userScript) {
        try {
            int[] pos = {4}; // after the version
            boolean witness = tx[4] == 0 && tx[5] == 1;
            if (witness) pos[0] = 6;
            long inputs = varint(tx, pos);
            if (inputs != 1) return new Payout(false, 0, 0); // a coinbase has exactly one input
            pos[0] += 36;
            int scriptLen = (int) checked(varint(tx, pos), tx, pos[0]); // read first: it moves the position
            pos[0] += scriptLen + 4;
            long outputs = varint(tx, pos);
            if (outputs < 1 || outputs > 10000) return new Payout(false, 0, 0);
            long total = 0, toUser = 0;
            int n = (int) outputs;
            long[] values = new long[n];
            byte[][] scripts = new byte[n][];
            boolean[] mine = new boolean[n];
            for (int i = 0; i < n; i++) {
                long value = 0;
                for (int b = 7; b >= 0; b--) value = (value << 8) | (tx[pos[0] + b] & 0xff);
                pos[0] += 8;
                int len = (int) checked(varint(tx, pos), tx, pos[0]);
                if (value < 0) return new Payout(false, 0, 0);
                total += value;
                byte[] script = Arrays.copyOfRange(tx, pos[0], pos[0] + len);
                values[i] = value;
                scripts[i] = script;
                if (userScript != null && Arrays.equals(script, userScript)) { toUser += value; mine[i] = true; }
                pos[0] += len;
            }
            // without witness data only the 4-byte lock time may follow the outputs
            if (!witness && pos[0] + 4 != tx.length) return new Payout(false, 0, 0);
            if (pos[0] + 4 > tx.length) return new Payout(false, 0, 0);
            return new Payout(true, total, toUser, values, scripts, mine);
        } catch (RuntimeException e) {
            return new Payout(false, 0, 0);
        }
    }

    private static long checked(long len, byte[] tx, int at) {
        if (len < 0 || at + len > tx.length) throw new IllegalArgumentException("length");
        return len;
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
