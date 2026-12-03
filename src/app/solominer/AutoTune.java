package app.solominer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

/**
 * Chooses how many mining threads to run, by measuring the phone itself. Over repeated windows it
 * tries different thread counts and keeps the one that scores best for the chosen goal:
 *   SPEED      — the highest sustained hash rate.
 *   EFFICIENCY — the most hashes per unit of battery energy (hash rate divided by power draw),
 *                i.e. the most attempts for each percent of battery.
 *
 * "Sustained" matters: a count that overheats spends part of each window paused for cooling, so its
 * measured rate comes out low and it loses on its own. The tuner does a full sweep of every count to
 * find the global best, then exploits it while periodically re-checking its neighbours, and sweeps
 * again from time to time so it adapts as the phone warms, cools or its battery drains. This class is
 * pure — it is driven entirely by record(rate, power) — so its behaviour is unit-tested off-device.
 */
final class AutoTune {
    static final int EXPLOIT = 6;         // windows spent at the best count per local cycle
    static final int CYCLES_PER_SWEEP = 8; // local cycles between full sweeps

    final int maxThreads;
    volatile boolean efficiency;

    private final ArrayDeque<Integer> plan = new ArrayDeque<Integer>();
    private final double[] score;
    private final boolean[] seen;
    private final Random rnd = new Random();
    private int probe, best, cyclesLeft;
    private boolean fullSweep;

    AutoTune(int maxThreads, boolean efficiency, int start) {
        this.maxThreads = Math.max(1, maxThreads);
        this.efficiency = efficiency;
        this.score = new double[this.maxThreads + 1];
        this.seen = new boolean[this.maxThreads + 1];
        this.best = clamp(start);
        planFullSweep();
        probe = plan.peekFirst();
    }

    private int clamp(int n) { return Math.max(1, Math.min(maxThreads, n)); }

    // Each count is measured in a shuffled order so a slow thermal drift during the sweep doesn't
    // systematically favour whichever counts happen to be measured while the phone is still cool.
    private void planFullSweep() {
        ArrayList<Integer> order = new ArrayList<Integer>();
        for (int n = 1; n <= maxThreads; n++) order.add(n);
        Collections.shuffle(order, rnd);
        plan.clear();
        plan.addAll(order);
        cyclesLeft = CYCLES_PER_SWEEP;
        fullSweep = true;
    }

    private void planLocalCycle() {
        ArrayList<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < EXPLOIT; i++) order.add(best); // spend most of the time at the current best
        order.add(clamp(best - 1));                         // then re-check the two neighbours,
        order.add(clamp(best + 1));
        Collections.shuffle(order, rnd);                    // mixed in at random phases
        plan.clear();
        plan.addAll(order);
        fullSweep = false;
    }

    /** The thread count to run during the next window. */
    int candidate() { return probe; }

    /** The count the tuner currently considers best. */
    int best() { return best; }

    double scoreOf(double hashrate, double powerMilliwatts) {
        // efficiency needs a real power reading; without one, fall back to scoring by raw speed
        return efficiency && powerMilliwatts > 0 ? hashrate / powerMilliwatts : hashrate;
    }

    /** Report the result of running candidate() for one full measurement window. */
    void record(double hashrate, double powerMilliwatts) {
        score[probe] = scoreOf(hashrate, powerMilliwatts);
        seen[probe] = true;
        plan.pollFirst();
        if (plan.isEmpty()) {
            best = fullSweep ? globalBest() : localBest();
            if (--cyclesLeft <= 0) planFullSweep(); else planLocalCycle();
        }
        probe = plan.peekFirst();
    }

    private int globalBest() {
        int b = 1;
        double bs = Double.NEGATIVE_INFINITY;
        for (int n = 1; n <= maxThreads; n++) if (seen[n] && score[n] > bs) { bs = score[n]; b = n; }
        return b;
    }

    /** The best of the current best and its two neighbours, from their latest measurements. */
    private int localBest() {
        int b = best;
        double bs = seen[best] ? score[best] : Double.NEGATIVE_INFINITY;
        for (int d = -1; d <= 1; d++) {
            int n = clamp(best + d);
            if (seen[n] && score[n] > bs) { bs = score[n]; b = n; }
        }
        return b;
    }
}
