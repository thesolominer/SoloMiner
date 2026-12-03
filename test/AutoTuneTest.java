package app.solominer;

/**
 * Drives the thread-count tuner with synthetic but realistic phone behaviour and proves it settles on
 * the right number of threads for each goal, and re-adapts when the phone's behaviour changes.
 */
public class AutoTuneTest {
    static int failures = 0;

    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] a) {
        // A typical big.LITTLE phone: rate rises with threads but flattens and then dips as extra
        // (weak) cores add heat more than work; power keeps climbing. Peak raw rate is at 6 threads,
        // but the best hashes-per-watt is lower, because the last cores cost more power than they add.
        final double[] rate = {0, 16, 31, 44, 55, 61, 63, 60, 55}; // MH/s for 0..8 threads (index = threads)
        final double[] power = {0, 900, 1500, 2100, 2700, 3400, 4300, 5400, 6700}; // mW

        int argmaxRate = argmax(rate), argmaxEff = argmaxEff(rate, power);
        check(argmaxRate == 6 && argmaxEff == 3, "test fixture: fastest is 6 threads, most efficient is 3");

        // SPEED goal converges to the fastest count
        AutoTune speed = new AutoTune(8, false, 2);
        drive(speed, rate, power, 400);
        // best() is the converged decision; candidate() is the live probe, which keeps sampling
        // neighbours to catch throttling, so only best() is asserted here.
        check(speed.best() == argmaxRate,
            "SPEED: settles on the fastest thread count (" + argmaxRate + ") -> got " + speed.best());

        // EFFICIENCY goal converges to the most hashes-per-watt count
        AutoTune eff = new AutoTune(8, true, 8);
        drive(eff, rate, power, 400);
        check(eff.best() == argmaxEff,
            "EFFICIENCY: settles on the most efficient thread count (" + argmaxEff + ") -> got " + eff.best());

        // without a power reading, efficiency mode must not stall — it falls back to speed
        AutoTune noPower = new AutoTune(8, true, 1);
        for (int i = 0; i < 400; i++) { int c = noPower.candidate(); noPower.record(rate[c], 0); }
        check(noPower.best() == argmaxRate, "EFFICIENCY without power data falls back to fastest (" + argmaxRate + ")");

        // adapt: the phone heats up so high counts now throttle (their sustained rate collapses).
        // the next full sweep must move the SPEED choice down to the new peak.
        final double[] hot = {0, 16, 31, 44, 55, 52, 40, 30, 22}; // now 4 threads is the sustainable peak
        drive(speed, hot, power, 400);
        check(speed.best() == argmax(hot), "SPEED re-adapts when the phone throttles: new best " + argmax(hot));

        // the tuner spends most of its time at the chosen best, not exploring
        AutoTune steady = new AutoTune(8, false, argmaxRate);
        drive(steady, rate, power, 60); // let it settle
        int atBest = 0, total = 400;
        for (int i = 0; i < total; i++) { int c = steady.candidate(); if (c == steady.best()) atBest++; steady.record(rate[c], power[c]); }
        check(atBest > total / 2, "spends most windows at the best count, not exploring (" + atBest + "/" + total + ")");

        System.out.println(failures == 0 ? "AutoTune OK" : "AutoTune FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static void drive(AutoTune t, double[] rate, double[] power, int windows) {
        for (int i = 0; i < windows; i++) { int c = t.candidate(); t.record(rate[c], power[c]); }
    }

    static int argmax(double[] v) {
        int b = 1;
        for (int n = 1; n < v.length; n++) if (v[n] > v[b]) b = n;
        return b;
    }

    static int argmaxEff(double[] rate, double[] power) {
        int b = 1;
        double bs = -1;
        for (int n = 1; n < rate.length; n++) { double e = rate[n] / power[n]; if (e > bs) { bs = e; b = n; } }
        return b;
    }
}
