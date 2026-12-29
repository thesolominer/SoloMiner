package app.solominer;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Live state shared between the service and the screen. */
final class Stats {
    static volatile boolean running;
    // status and pauseReason hold translation KEYS (not resolved text) so the UI follows a live language
    // change; statusArgs are the format args for status, resolved via L.tv at display time.
    static volatile String status = "";
    static volatile Object[] statusArgs;
    static volatile String pauseReason;
    static volatile double hashrate, bestDiff, poolDiff, netDiff, batteryTemp;
    /** Height of the block the current job builds, so the user can watch it change. 0 = none yet. */
    static volatile long blockHeight;
    /** Measured device power draw in milliwatts while mining, or 0 when the phone doesn't report it. */
    static volatile double powerMw;
    /** Calibration mode: 0 = manual, 1 = max speed, 2 = battery efficiency. */
    static volatile int tuneMode;
    /** The minimum share of the reward the user requires (1.0 = the whole reward). */
    static volatile double minShare = 1.0;
    static volatile int activeThreads;
    static volatile boolean blockFound;
    /** Attempts made in earlier runs, and the best result ever; both survive restarts. */
    static volatile long lifetimeBase;
    static volatile double bestEver;
    /** The full hash (64 hex) of the best result ever; survives restarts. */
    static volatile String bestEverHash;
    /** The block behind the all-time record (null until a record is set with v4.1+), and the best block of this run. */
    static volatile BestBlock bestBlock, runBlock;
    /** The latest job from the pool (even one refused by the payout check), for the block screen. */
    static volatile Job lastJob;
    /** The job the threads are actually given (null when refused, broken or disconnected). */
    static volatile Job miningJob;
    /** Jobs received in this run, and when the block height last changed (a new block on the network). */
    static final AtomicInteger jobs = new AtomicInteger();
    static volatile long newBlockAt;
    /** Highest smoothed hashrate ever reached on this device (its optimal rate); survives restarts, only climbs. */
    static volatile double peakRate;
    /** Highest record-notification level already announced (5-bit steps to 45, then per whole bit), pushed once each. */
    static volatile int lastMilestone;
    static volatile long startedAt, lastShareAt;
    /** Where the current job's reward goes, as read from the block the pool asked us to mine. */
    static volatile Payout payout;
    /** How many mining threads currently run each native lane mode (index = lanes: 1, 2 or 3). */
    static final AtomicInteger[] laneThreads = {new AtomicInteger(), new AtomicInteger(), new AtomicInteger(), new AtomicInteger()};
    /** 0 = auto (per-core tuner); 1/2/3 = force that lane mode, for A/B benchmarking. Unsupported modes fall back to auto. */
    static volatile int forcedLanes;

    static long lifetime() { return lifetimeBase + hashes.get(); }
    static final AtomicLong hashes = new AtomicLong();
    static final AtomicInteger accepted = new AtomicInteger(), rejected = new AtomicInteger(), submitted = new AtomicInteger();

    static void reset() {
        status = ""; statusArgs = null; pauseReason = null; hashrate = 0; bestDiff = 0; poolDiff = 0; netDiff = 0; activeThreads = 0; blockHeight = 0; powerMw = 0;
        hashes.set(0); payout = null; lastJob = null; miningJob = null; jobs.set(0); newBlockAt = 0; runBlock = null; lastShareAt = 0; startedAt = System.currentTimeMillis(); accepted.set(0); rejected.set(0); submitted.set(0);
        for (AtomicInteger c : laneThreads) c.set(0);
    }
}
