package app.solominer;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/** The work loop of one mining thread. Plain Java, so it is tested off-device against a mock pool. */
final class MiningLoop {
    interface Host {
        boolean running();
        /** False while this thread should idle (paused, or its core was given back to the user). */
        boolean active(int index);
        void onBlock();
        /** A new personal-best record reached a notification level (5-bit steps up to 45, then each whole bit). */
        void onMilestone(int bits);
    }

    static final int CHUNK = 1 << 14; // hashes between checks for new work

    /** Test-only hook: when set, it is told about every nonce chunk each thread scans. Null in production. */
    interface ChunkObserver {
        void chunk(int threadIndex, long extranonce2, long nonceStart, long nonceCount);
    }

    static volatile ChunkObserver observer;

    /**
     * Picks the faster native variant for the core this thread is actually running on, by timing
     * real work: at the start of every epoch a few chunks run with each variant, the best time of
     * each is compared, and the winner is used until the next epoch. No hashes are wasted on it.
     */
    static final class Tuner {
        static final int EPOCH = 4096, GROUP = 4, PER = 4; // each candidate measured over PER groups of GROUP chunks
        final int[] cand;      // the lane counts to compare, e.g. {1}, {1,2} or {1,2,3}
        final int sample;
        private int chunk, best;
        private final long[] fastest;

        Tuner(int[] cand) {
            this.cand = cand;
            this.sample = cand.length * GROUP * PER;
            this.fastest = new long[cand.length];
        }

        int lanes() {
            int p = chunk % EPOCH;
            return p < sample ? cand[(p / GROUP) % cand.length] : cand[best];
        }

        int bestLanes() { return cand[best]; }

        void record(long nanos) {
            int p = chunk++ % EPOCH;
            if (p == 0) for (int i = 0; i < fastest.length; i++) fastest[i] = Long.MAX_VALUE;
            if (p < sample) {
                int v = (p / GROUP) % cand.length;
                if (nanos < fastest[v]) fastest[v] = nanos; // the best (least-noisy) time for each candidate
            }
            if (p == sample - 1) {
                int b = 0;
                for (int i = 1; i < cand.length; i++) if (fastest[i] < fastest[b]) b = i;
                best = b;
            }
        }
    }

    /** The native lane counts this device can use, fastest-decided per thread at run time. */
    static int[] laneCandidates() {
        if (Hasher.NATIVE3) return new int[] {1, 2, 3};
        if (Hasher.NATIVE2) return new int[] {1, 2};
        return new int[] {1};
    }

    /** True if the engine can actually run this lane mode on this device (1 always; 2 and 3 need verification). */
    static boolean laneSupported(int lanes) {
        return lanes == 1 || (lanes == 2 && Hasher.NATIVE2) || (lanes == 3 && Hasher.NATIVE3);
    }

    static void run(int index, Host host, StratumClient pool, AtomicLong extranonce2) {
        Hasher h = new Hasher();
        int forced = Stats.forcedLanes;
        Tuner tuner;
        int usingLanes;
        if (forced != 0 && laneSupported(forced)) {
            // forced mode for A/B benchmarking: fix the lane count, no tuner, so every core runs the same engine
            tuner = null;
            usingLanes = forced;
            h.lanes = forced;
        } else {
            int[] cand = laneCandidates();
            tuner = cand.length > 1 ? new Tuner(cand) : null;
            usingLanes = cand[0];
        }
        // laneThreads reflects only threads that are ACTUALLY mining right now; a thread the tuner or the
        // thermal/battery monitor has parked is not counted, so the engine readout never shows a parked
        // core as if it were mining in single-lane.
        boolean counted = false;
        try {
            while (host.running()) {
                Job j = pool.job;
                if (j == null || !host.active(index)) {
                    if (counted) { Stats.laneThreads[usingLanes].decrementAndGet(); counted = false; }
                    try { Thread.sleep(500); } catch (InterruptedException e) { return; }
                    continue;
                }
                if (!counted) { Stats.laneThreads[usingLanes].incrementAndGet(); counted = true; }
                // every thread takes its own extranonce2, so no two threads ever hash the same header
                long en2 = extranonce2.getAndIncrement();
                byte[] e2 = new byte[j.extranonce2Size];
                for (int i = 0; i < e2.length && i < 8; i++) e2[e2.length - 1 - i] = (byte) (en2 >>> (8 * i));
                h.setHeader(j.header76(e2));
                long nonce = 0;
                while (nonce < 0x100000000L && host.running() && pool.job == j && host.active(index)) {
                    int n = (int) Math.min(CHUNK, 0x100000000L - nonce);
                    int start = (int) nonce, done = 0;
                    ChunkObserver obs = observer;
                    if (obs != null) obs.chunk(index, en2, nonce, n);
                    long t0 = 0;
                    if (tuner != null) { h.lanes = tuner.lanes(); t0 = System.nanoTime(); }
                    while (done < n) {
                        int at = h.scan(start + done, n - done);
                        if (at < 0) break;
                        candidate(host, pool, j, e2, start + done + at, h.hashNumber());
                        done += at + 1;
                    }
                    if (tuner != null && n == CHUNK) {
                        tuner.record(System.nanoTime() - t0);
                        int chosen = tuner.bestLanes();
                        if (chosen != usingLanes) { // keep the per-lane thread tally in step with the committed choice
                            if (counted) {
                                Stats.laneThreads[usingLanes].decrementAndGet();
                                Stats.laneThreads[chosen].incrementAndGet();
                            }
                            usingLanes = chosen;
                        }
                    }
                    nonce += n;
                    Stats.hashes.addAndGet(n);
                }
            }
        } finally {
            if (counted) Stats.laneThreads[usingLanes].decrementAndGet();
        }
    }

    private static synchronized void record(Host host, Job j, byte[] e2, int nonce, BigInteger hash, double d) {
        if (d > Stats.bestDiff) {
            Stats.bestDiff = d;
            // keep the whole block behind the run's best, so the block screen always has one to verify
            Stats.runBlock = BestBlock.of(j, e2, nonce, d);
        }
        if (d > Stats.bestEver) {
            Stats.bestEver = d;
            // the hash in display form (64 hex, leading zeros and all), so the record can be seen
            Stats.bestEverHash = String.format(Locale.US, "%064x", hash);
            Stats.bestBlock = Stats.runBlock != null && Stats.runBlock.diff == d ? Stats.runBlock : BestBlock.of(j, e2, nonce, d);
            // record notifications: every 5 bits up to 45 (35, 40, 45), then every whole bit above 45 (46, 47, ...)
            // integer bits only, so no decimal-fraction spam
            int b = (int) (32 + Math.log(d) / Math.log(2));
            int level = b >= 45 ? b : (b / 5) * 5;
            if (level >= 35 && level > Stats.lastMilestone) {
                Stats.lastMilestone = level;
                host.onMilestone(level);
            }
        }
    }

    private static void candidate(Host host, StratumClient pool, Job j, byte[] e2, int nonce, BigInteger hash) {
        if (hash.signum() == 0) return;
        double d = new BigDecimal(Job.DIFF1).divide(new BigDecimal(hash), 8, RoundingMode.DOWN).doubleValue();
        boolean block = hash.compareTo(j.netTarget) <= 0;
        // a block-level hash is always sent, whatever the pool's share difficulty happens to be; it goes out
        // first, before any record bookkeeping, so saving a record never delays a share
        if (block || hash.compareTo(j.shareTarget) <= 0) pool.submit(j, Job.hex(e2), String.format(Locale.US, "%08x", nonce));
        // records are rare, so the cheap unsynchronized test filters almost every candidate; the lock then
        // keeps two threads that both beat the record at the same moment from saving a mismatched pair
        if (d > Stats.bestDiff || d > Stats.bestEver) record(host, j, e2, nonce, hash, d);
        if (block) {
            Stats.blockFound = true;
            host.onBlock();
        }
    }
}
