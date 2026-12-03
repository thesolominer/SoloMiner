package app.solominer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Proves, down to the core, that no two mining threads ever work on the same combination.
 *
 * A unit of work is identified by (extranonce2, nonce): the extranonce2 selects a distinct block
 * header, and the nonce is the number scanned inside it. If every (extranonce2, nonce) pair is
 * scanned by at most one core, there is no wasted (overlapping) work. This test checks that at
 * three levels: the extranonce2 allocator under maximum contention, the real mining loop running on
 * many threads, and the nonce tiling inside each work unit.
 */
public class ThreadSafetyTest {
    static int failures = 0;

    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] a) throws Exception {
        extranonceAllocatorIsCollisionFree();
        realLoopHasNoOverlap();
        System.exit(failures == 0 ? 0 : 1);
    }

    /**
     * Every thread claims its extranonce2 with one atomic getAndIncrement on a shared counter — the
     * exact call the mining loop uses. Hammer it from many threads and prove no value is ever handed
     * out twice, and that the whole range is covered with no gaps.
     */
    static void extranonceAllocatorIsCollisionFree() throws Exception {
        final AtomicLong counter = new AtomicLong(0xFFFFFFFFF0L); // starts near a 32-bit boundary, like the real seed
        final int threads = 16, perThread = 1_000_000;
        final long[][] got = new long[threads][perThread];
        Thread[] ts = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            final int id = t;
            ts[t] = new Thread(new Runnable() {
                public void run() {
                    for (int i = 0; i < perThread; i++) got[id][i] = counter.getAndIncrement();
                }
            });
        }
        for (Thread x : ts) x.start();
        for (Thread x : ts) x.join();
        // every value handed out must be unique: collect them all and look for any repeat
        boolean[] seen = new boolean[threads * perThread];
        long base = 0xFFFFFFFFF0L;
        long dup = -1;
        int counted = 0;
        for (int t = 0; t < threads && dup < 0; t++)
            for (int i = 0; i < perThread; i++) {
                long v = got[t][i];
                int idx = (int) (v - base);
                if (idx < 0 || idx >= seen.length || seen[idx]) { dup = v; break; }
                seen[idx] = true;
                counted++;
            }
        boolean full = counted == threads * perThread;
        for (boolean s : seen) if (!s) full = false;
        check(dup < 0, "extranonce2 allocator: " + (threads * perThread) + " claims from " + threads
            + " threads, zero collisions" + (dup < 0 ? "" : " (DUPLICATE at " + dup + ")"));
        check(full, "extranonce2 allocator: the claimed values tile the range with no gaps");
    }

    /**
     * Run the real MiningLoop on several threads against a real job, rotating the job repeatedly so
     * threads keep claiming fresh extranonce2 values. A probe records every nonce chunk each thread
     * scans; afterwards we prove no (extranonce2, nonce) was touched by two threads, and that inside
     * each extranonce2 the nonce ranges tile upward from 0 with no gap and no overlap.
     */
    static void realLoopHasNoOverlap() throws Exception {
        final StratumClient pool = new StratumClient("127.0.0.1", 1, "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq", 0.5);
        pool.job = makeJob("aa");
        final boolean[] stop = {false};
        final MiningLoop.Host host = new MiningLoop.Host() {
            public boolean running() { return !stop[0]; }
            public boolean active(int i) { return true; }
            public void onBlock() { }
            public void onMilestone(int bits) { }
        };
        // every chunk the loop scans is one record; synchronized so the probe itself is race-free
        final List<long[]> chunks = new ArrayList<long[]>();
        MiningLoop.observer = new MiningLoop.ChunkObserver() {
            public synchronized void chunk(int threadIndex, long en2, long start, long count) {
                chunks.add(new long[] {threadIndex, en2, start, count});
            }
        };
        final AtomicLong en2 = new AtomicLong(0xFFFFFFFFFEL); // crosses a 32-bit boundary on purpose
        final int threads = 8;
        final AtomicInteger jobs = new AtomicInteger();
        Thread[] ts = new Thread[threads];
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            ts[i] = new Thread(new Runnable() { public void run() { MiningLoop.run(idx, host, pool, en2); } });
            ts[i].start();
        }
        // rotate the job ~20 times so threads abandon their extranonce2 and claim new ones
        long end = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < end) {
            Thread.sleep(150);
            pool.job = makeJob(Integer.toHexString(0xa0 + jobs.incrementAndGet()));
        }
        stop[0] = true;
        for (Thread x : ts) x.join(3000);
        MiningLoop.observer = null;

        // all threads have stopped, so the records can be read without locking now
        List<long[]> rec = new ArrayList<long[]>(chunks);

        // 1) each extranonce2 is owned by exactly one thread
        Map<Long, Integer> owner = new HashMap<Long, Integer>();
        boolean oneOwner = true;
        for (long[] c : rec) {
            Integer prev = owner.put(c[1], (int) c[0]);
            if (prev != null && prev != (int) c[0]) oneOwner = false;
        }
        check(oneOwner, "real loop: every extranonce2 is scanned by only one thread (no two cores share a header)");

        // 2) inside each extranonce2 the nonce ranges tile upward from 0 — no overlap, no gap
        Map<Long, Long> nextStart = new HashMap<Long, Long>();
        boolean tiled = true, overlap = false;
        for (long[] c : rec) {
            long key = c[1], start = c[2], count = c[3];
            Long expect = nextStart.get(key);
            if (expect == null) {
                if (start != 0) tiled = false; // the first chunk of a work unit must start at nonce 0
            } else {
                if (start < expect) overlap = true;  // would re-scan nonces already done
                if (start != expect) tiled = false;  // a gap or a jump
            }
            nextStart.put(key, start + count);
        }
        check(!overlap, "real loop: no nonce range is ever re-scanned inside an extranonce2 (zero overlap)");
        check(tiled, "real loop: nonce ranges tile each extranonce2 contiguously from 0");

        // 3) global statement of the same fact: no (extranonce2, nonce) pair appears in two chunks
        long totalHashes = 0;
        boolean anyPairOverlap = false;
        Map<Long, List<long[]>> byEn2 = new HashMap<Long, List<long[]>>();
        for (long[] c : rec) {
            totalHashes += c[3];
            List<long[]> l = byEn2.get(c[1]);
            if (l == null) { l = new ArrayList<long[]>(); byEn2.put(c[1], l); }
            for (long[] other : l)
                if (c[2] < other[1] && other[0] < c[2] + c[3]) anyPairOverlap = true; // intervals intersect
            l.add(new long[] {c[2], c[2] + c[3]});
        }
        check(!anyPairOverlap, "real loop: across " + rec.size() + " work chunks over " + byEn2.size()
            + " headers, no (extranonce2, nonce) was scanned twice");
        System.out.println("  (" + jobs.get() + " job rotations, " + String.format("%,d", totalHashes)
            + " hashes scanned across " + threads + " threads, all distinct)");
    }

    /** A valid job with an 8-byte extranonce2; the tag keeps successive jobs distinct. */
    static Job makeJob(String tag) throws Exception {
        String cb = "01000000010000000000000000000000000000000000000000000000000000000000000000ffffffff0704ffff001d0104"
            + tag + "ffffffff0100f2052a01000000434104" + "96b538e853519c726a2c91e61ec11600ae1390813a627c66fb8be794"
            + "7be63c52da7589379515d4e0a604f8141781e62294721166bf621e73a82cbf2342c858eeac00000000";
        String prev = "000000000019d6689c085ae165831e934ff763ae46a2a6c172b3f1b60a8ce26f";
        StringBuilder sp = new StringBuilder();
        for (int i = 7; i >= 0; i--) sp.append(prev, 8 * i, 8 * i + 8);
        int cut = 90;
        return new Job("job" + tag, sp.toString(), cb.substring(0, cut), cb.substring(cut + 8),
            new String[0], "00000001", "1d00ffff", "4966bc61", cb.substring(cut, cut + 8), 8, 1e9, null);
    }
}
