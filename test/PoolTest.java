package app.solominer;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Runs the real StratumClient and MiningLoop (3 threads) against test/mock_pool.py. */
public class PoolTest {
    public static void main(String[] a) throws Exception {
        final long deadline = System.currentTimeMillis() + 150000;
        final AtomicInteger blocks = new AtomicInteger();
        final boolean[] stop = {false};
        Stats.reset();
        final StratumClient pool = new StratumClient("127.0.0.1", Integer.parseInt(a[0]), a[1], 0.5);
        pool.start();
        final AtomicLong en2 = new AtomicLong(0xFFFFFFFFFEL); // crosses a 4-byte wrap on purpose
        MiningLoop.Host host = new MiningLoop.Host() {
            public boolean running() { return !stop[0]; }
            public boolean active(int i) { return true; }
            public void onBlock() { blocks.incrementAndGet(); }
            public void onMilestone(int bits) { }
        };
        Thread[] ts = new Thread[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            ts[i] = new Thread(new Runnable() { public void run() { MiningLoop.run(idx, host, pool, en2); } });
            ts[i].start();
        }
        java.io.File report = new java.io.File(a[2]);
        java.util.TreeSet<String> payouts = new java.util.TreeSet<String>();
        java.util.TreeSet<Long> heights = new java.util.TreeSet<Long>();
        boolean refusedToMine = false;
        while (!report.exists() && System.currentTimeMillis() < deadline) {
            Payout p = Stats.payout;
            if (p != null) payouts.add(!p.parsed ? "unreadable" : Math.round(p.share() * 100) + "%");
            if (p != null && p.parsed && p.toUser == 0 && pool.job == null) refusedToMine = true;
            if (Stats.blockHeight > 0) heights.add(Stats.blockHeight);
            Thread.sleep(20);
        }
        Thread.sleep(500);
        stop[0] = true;
        pool.shutdown();
        for (Thread t : ts) t.join(3000);
        System.out.println("client: submitted=" + Stats.submitted.get() + " accepted=" + Stats.accepted.get()
            + " rejected=" + Stats.rejected.get() + " blocksAnnounced=" + blocks.get()
            + " hashes=" + Stats.hashes.get() + " bestDiff=" + Stats.bestDiff
            + " threadsStopped=" + (!ts[0].isAlive() && !ts[1].isAlive() && !ts[2].isAlive())
            + " finished=" + report.exists());
        System.out.println("payouts the client read from the jobs: " + payouts + ", refused the unpaid job: " + refusedToMine);
        if (!payouts.contains("100%") || !payouts.contains("98%") || !payouts.contains("0%") || payouts.contains("unreadable") || !refusedToMine) {
            System.out.println("FAIL payout verification");
            System.exit(1);
        }
        System.out.println("PASS payout verification");
        System.out.println("block heights read from the jobs: " + heights);
        // the mock pool numbers its blocks from 900001 upward; the client must read several distinct, increasing heights
        if (heights.size() < 2 || heights.first() < 900001 || heights.first() > 900050) {
            System.out.println("FAIL block height");
            System.exit(1);
        }
        System.out.println("PASS block height");
        // the block screen: every job is counted, the latest is kept (even a refused one), and the record
        // block saved during real mining reproduces the run's best hash and commits to a reward paying the user
        Job last = Stats.lastJob;
        BestBlock rb = Stats.runBlock;
        byte[] me = AddressValidator.script(a[1]);
        boolean ok = Stats.jobs.get() >= 5 && last != null && last.prevHashDisplay.length() == 64 && Stats.newBlockAt > 0
            && rb != null && rb.diff == Stats.bestDiff && rb.merkleMatches() && rb.paysTo(me);
        System.out.println("block screen: jobs=" + Stats.jobs.get() + " lastJobHeight=" + (last == null ? 0 : last.height)
            + " runBlock=" + (rb == null ? "none" : rb.hashHex()));
        if (!ok) { System.out.println("FAIL block screen data from a live pool"); System.exit(1); }
        System.out.println("PASS block screen data from a live pool");
    }
}
