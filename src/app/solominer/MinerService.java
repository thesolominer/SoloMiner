package app.solominer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;
import android.service.notification.StatusBarNotification;

import java.security.SecureRandom;
import java.util.concurrent.atomic.AtomicLong;

/** Foreground service that keeps mining in the background at the lowest CPU priority. */
public class MinerService extends Service {
    static final String ACTION_STOP = "app.solominer.STOP";
    private static final String CH_RUN = "quiet", CH_BLOCK = "block", CH_MILE = "milestone";

    private volatile boolean running, paused;
    private volatile int activeThreads;
    private int threads;
    private boolean chargingOnly, hot, boost;
    private int tuneMode;        // 0 = manual, 1 = max speed, 2 = battery efficiency
    private AutoTune tuner;      // null in manual mode
    private volatile int batteryMv;
    private volatile boolean onBattery;
    private StratumClient stratum;
    private Thread monitor;
    private PowerManager pm;
    private BatteryManager bm;
    private PowerManager.WakeLock wakeLock;
    private NotificationManager nm;
    private final AtomicLong extranonce2 = new AtomicLong(new SecureRandom().nextLong());

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        L.load(getSharedPreferences("miner", 0));
        pm = (PowerManager) getSystemService(POWER_SERVICE);
        bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
        nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        // The system requires a visible notification for background work; keep it silent, collapsed and
        // static. All live status goes to the home-screen widget, and the only real alert is a found block.
        nm.deleteNotificationChannel("mining");
        createChannels(nm);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "solominer:mining");
        wakeLock.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            getSharedPreferences("miner", 0).edit().putBoolean("enabled", false).apply();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        L.load(getSharedPreferences("miner", 0)); // keep the notification's language current (e.g. after a language change)
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else
            startForeground(1, buildNotification());
        if (!running) startMining();
        return START_STICKY; // the system restarts the service if it is ever killed
    }

    private void startMining() {
        SharedPreferences p = getSharedPreferences("miner", 0);
        String address = p.getString("address", "");
        if (!AddressValidator.isValid(address)) {
            stopForeground(true);
            stopSelf();
            return;
        }
        int cores = Runtime.getRuntime().availableProcessors();
        threads = Math.max(1, Math.min(cores, p.getInt("threads", Math.max(1, cores / 2))));
        chargingOnly = p.getBoolean("chargingOnly", false);
        boost = p.getBoolean("boost", false);
        tuneMode = p.getInt("tuneMode", 0);
        Stats.forcedLanes = p.getInt("laneMode", 0);
        tuner = tuneMode == 0 ? null : new AutoTune(threads, tuneMode == 2, threads);
        Stats.tuneMode = tuneMode;
        Stats.reset();
        Stats.tuneMode = tuneMode;
        Stats.lifetimeBase = p.getLong("lifetimeHashes", 0);
        Stats.bestEver = Double.longBitsToDouble(p.getLong("bestEver", 0));
        Stats.bestEverHash = p.getString("bestEverHash", null);
        Stats.bestBlock = BestBlock.decode(p.getString("bestBlock", null));
        Stats.peakRate = Double.longBitsToDouble(p.getLong("peakRate", 0));
        // baseline so only levels above the existing record get pushed (no spam for ground already covered)
        int baseBits = Stats.bestEver > 0 ? (int) (32 + Math.log(Stats.bestEver) / Math.log(2)) : 0;
        Stats.lastMilestone = baseBits >= 45 ? baseBits : (baseBits / 5) * 5;
        Stats.running = true;
        running = true;
        paused = true; // the monitor decides on its first pass
        // the user accepts a pool fee up to maxFeePercent; the reward to the user must be at least the rest
        double minShare = Math.max(0.0, Math.min(1.0, 1.0 - p.getInt("maxFeePercent", 2) / 100.0));
        stratum = new StratumClient(p.getString("host", "public-pool.io"), p.getInt("port", 21496), address.trim(), minShare);
        stratum.start();
        // The engine self-test is heavy, so it runs here on a background thread — never on the UI thread —
        // and the miner threads only start once it has verified which native lane modes are safe to use.
        new Thread(new Runnable() { public void run() {
            if (Hasher.testState != 2) { Stats.status = "notif_testing"; Stats.statusArgs = null; }
            Hasher.selfTest();
            if (!running) return;
            for (int i = 0; i < threads; i++) {
                final int index = i;
                new Thread(new Runnable() { public void run() { work(index); } }, "miner-" + i).start();
            }
            monitor = new Thread(new Runnable() { public void run() { monitorLoop(); } }, "monitor");
            monitor.start();
        } }, "engine-init").start();
    }

    /**
     * One mining thread. By default it runs at the lowest priority (nice 19), which Android also
     * treats as background work. The optional boost uses nice 9: still below every normal app
     * thread, but outside the background group, which on some phones is held to slower cores.
     */
    private void work(final int index) {
        Process.setThreadPriority(boost ? Process.THREAD_PRIORITY_BACKGROUND - 1 : Process.THREAD_PRIORITY_LOWEST);
        MiningLoop.run(index, new MiningLoop.Host() {
            public boolean running() { return running; }
            public boolean active(int i) { return !paused && i < activeThreads; }
            public void onBlock() { announceBlock(); }
            public void onMilestone(int bits) { announceMilestone(bits); }
        }, stratum, extranonce2);
    }

    private void announceMilestone(int bits) {
        // remembered so the notification can be re-labelled if the user switches language while it is showing
        getSharedPreferences("miner", 0).edit().putInt("lastMilestoneNotified", bits).apply();
        nm.notify(3, milestoneNotif(this, bits, System.currentTimeMillis(), false));
    }

    private void announceBlock() {
        getSharedPreferences("miner", 0).edit().putBoolean("blockFound", true).apply();
        StatusWidget.refresh(this);
        nm.notify(2, blockNotif(this, System.currentTimeMillis(), false));
    }

    // ---- notifications, built statically so a language change can rebuild them from anywhere ----

    /** Create or rename the channels in the current language (an existing channel keeps its importance). */
    private static void createChannels(NotificationManager nm) {
        NotificationChannel c = new NotificationChannel(CH_RUN, L.t("notif_channel"), NotificationManager.IMPORTANCE_MIN);
        c.setShowBadge(false);
        nm.createNotificationChannel(c);
        nm.createNotificationChannel(new NotificationChannel(CH_BLOCK, L.t("notif_channel_block"), NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel(CH_MILE, L.t("notif_channel_milestone"), NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static PendingIntent openApp(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    static Notification runningNotif(Context c) {
        PendingIntent stop = PendingIntent.getService(c, 1,
            new Intent(c, MinerService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, CH_RUN)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L.t("notif_running"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(c))
            .addAction(new Notification.Action.Builder(null, L.t("notif_stop"), stop).build())
            .build();
    }

    /** silent: re-labelling an already-shown notification must not ring again. */
    static Notification milestoneNotif(Context c, int bits, long when, boolean silent) {
        return new Notification.Builder(c, CH_MILE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L.t("notif_milestone_title"))
            .setContentText(L.t("notif_milestone_fmt", bits))
            .setWhen(when)
            .setOnlyAlertOnce(silent)
            .setAutoCancel(true)
            .setContentIntent(openApp(c))
            .build();
    }

    static Notification blockNotif(Context c, long when, boolean silent) {
        return new Notification.Builder(c, CH_BLOCK)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L.t("notif_block_title"))
            .setContentText(L.t("notif_block_body"))
            .setWhen(when)
            .setOnlyAlertOnce(silent)
            .setAutoCancel(true)
            .setContentIntent(openApp(c))
            .build();
    }

    /**
     * Called right after the user picks a language: renames the channels, rewrites every SoloMiner
     * notification currently in the drawer (silently, keeping its time), and refreshes the widget.
     */
    static void relanguage(Context c) {
        SharedPreferences p = c.getSharedPreferences("miner", 0);
        L.load(p);
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            createChannels(nm);
            for (StatusBarNotification sbn : nm.getActiveNotifications()) {
                long when = sbn.getNotification().when;
                if (sbn.getId() == 1 && Stats.running) nm.notify(1, runningNotif(c));
                else if (sbn.getId() == 2) nm.notify(2, blockNotif(c, when, true));
                else if (sbn.getId() == 3) {
                    int bits = p.getInt("lastMilestoneNotified", 0);
                    if (bits > 0) nm.notify(3, milestoneNotif(c, bits, when, true));
                }
            }
        } catch (RuntimeException ignored) { } // never let a cosmetic refresh crash the language switch
        StatusWidget.refresh(c);
    }

    private static final int TUNE_WARMUP_TICKS = 4;  // ~8 s to settle after a thread-count change, not measured
    private static final int TUNE_WINDOW_TICKS = 30; // ~60 s measured per setting, long enough for heat to show

    private void monitorLoop() {
        long lastHashes = 0, lastTime = System.nanoTime(), lastHashesForHistory = 0;
        int tick = 0;
        String shown = "";
        // accumulators for one autotune measurement window
        int winTicks = 0, warmupLeft = 0, winCandidate = -1;
        long winStartHashes = 0, winStartNs = System.nanoTime();
        double winPowerSum = 0;
        int winPowerN = 0;
        boolean winValid = false;
        while (running) {
            String reason = pauseReason();
            Stats.pauseReason = reason;
            paused = reason != null;
            boolean screenOn = pm.isInteractive();

            // decide how many threads run this tick
            if (tuner == null) {
                // manual: the user's count, halved while the screen is on so the phone stays responsive
                activeThreads = screenOn ? Math.max(1, threads / 2) : threads;
            } else if (screenOn || paused || !onBattery) {
                // not a clean moment to measure: hold a safe count and don't tune
                activeThreads = screenOn ? Math.max(1, Math.min(tuner.best(), threads / 2)) : tuner.best();
            } else {
                // steady background mining on battery: run the count the tuner wants to measure
                activeThreads = tuner.candidate();
            }
            Stats.activeThreads = paused ? 0 : activeThreads;
            try {
                if (!paused && !wakeLock.isHeld()) wakeLock.acquire();
                if (paused && wakeLock.isHeld()) wakeLock.release();
            } catch (Exception ignored) { }

            double powerNow = readPowerMw();
            if (powerNow > 0) Stats.powerMw = Stats.powerMw == 0 ? powerNow : Stats.powerMw * 0.7 + powerNow * 0.3;

            // a window counts toward tuning only if this whole tick was clean (auto, mining, screen off, on battery)
            boolean cleanTick = tuner != null && !paused && !screenOn && onBattery;
            if (cleanTick) {
                int cand = tuner.candidate();
                if (!winValid || cand != winCandidate) {
                    // (re)start a measurement: first warm up, then measure, so the transient right
                    // after a thread-count change is excluded
                    winValid = true; winCandidate = cand; warmupLeft = TUNE_WARMUP_TICKS; winTicks = 0;
                    winStartHashes = Stats.hashes.get(); winStartNs = System.nanoTime(); winPowerSum = 0; winPowerN = 0;
                } else if (warmupLeft > 0) {
                    // during warm-up keep pushing the baseline forward so it isn't counted
                    warmupLeft--;
                    winStartHashes = Stats.hashes.get(); winStartNs = System.nanoTime(); winTicks = 0; winPowerSum = 0; winPowerN = 0;
                } else {
                    winTicks++;
                    if (powerNow > 0) { winPowerSum += powerNow; winPowerN++; }
                }
            } else {
                winValid = false; // state changed mid-window; discard it
            }

            try { Thread.sleep(2000); } catch (InterruptedException e) { return; }

            if (winValid && warmupLeft == 0 && winTicks >= TUNE_WINDOW_TICKS) {
                double dt = (System.nanoTime() - winStartNs) / 1e9;
                double winRate = dt > 0 ? (Stats.hashes.get() - winStartHashes) / dt : 0;
                double winPower = winPowerN > 0 ? winPowerSum / winPowerN : 0;
                if (winRate > 0) tuner.record(winRate, winPower);
                winValid = false;
            }

            long now = System.nanoTime(), total = Stats.hashes.get();
            double rate = (total - lastHashes) / ((now - lastTime) / 1e9);
            Stats.hashrate = Stats.hashrate == 0 || rate == 0 ? rate : Stats.hashrate * 0.7 + rate * 0.3;
            if (Stats.hashrate > Stats.peakRate) Stats.peakRate = Stats.hashrate;
            lastHashes = total;
            lastTime = now;
            SharedPreferences prefs = getSharedPreferences("miner", 0);
            History.add(prefs, total - lastHashesForHistory, !paused && stratum.job != null ? 2 : 0);
            lastHashesForHistory = total;
            // refresh the widget every 30 s, and at once when the state changes
            String state = Stats.pauseReason + "|" + Stats.status;
            boolean changed = !state.equals(shown);
            if (++tick % 15 == 0) saveCounters();
            if ((tick % 15 == 0 || changed) && running) {
                shown = state;
                StatusWidget.refresh(this);
            }
        }
    }

    /** Null while mining may run; otherwise the reason it is on hold. */
    private String pauseReason() {
        int minBat = getSharedPreferences("miner", 0).getInt("minBattery", 15); // read live so it can change without a restart
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            double temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0;
            Stats.batteryTemp = temp;
            boolean plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            onBattery = !plugged;
            batteryMv = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 100), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (temp >= 42) hot = true; else if (temp <= 39) hot = false;
            if (hot) return "pause_battery_hot";
            if (chargingOnly && !plugged) return "pause_need_charger";
            if (!plugged && scale > 0 && level * 100 / scale <= minBat) return "pause_low_battery";
        }
        if (pm.isPowerSaveMode()) return "pause_power_save";
        if (Build.VERSION.SDK_INT >= 29 && pm.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_MODERATE)
            return "pause_device_hot";
        return null;
    }

    /**
     * The phone's instantaneous power draw in milliwatts, from the battery's reported current and
     * voltage, or 0 when the device doesn't expose a usable current reading. Only meaningful while
     * running on the battery (on a charger the current reflects charging, not consumption).
     */
    private double readPowerMw() {
        try {
            if (bm == null || !onBattery || batteryMv <= 0) return 0;
            int uA = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW); // instantaneous, microamps
            if (uA == Integer.MIN_VALUE || uA == 0) return 0;
            double mw = Math.abs((double) uA) * batteryMv * 1e-6; // (|A|) * (V) -> W, then *1000 -> mW
            return mw > 50 && mw < 60000 ? mw : 0; // ignore implausible readings some devices return
        } catch (Exception e) {
            return 0;
        }
    }

    private void saveCounters() {
        SharedPreferences p = getSharedPreferences("miner", 0);
        SharedPreferences.Editor e = p.edit().putLong("lifetimeHashes", Stats.lifetime())
            .putLong("bestEver", Double.doubleToLongBits(Stats.bestEver))
            .putString("bestEverHash", Stats.bestEverHash)
            .putString("bestBlock", Stats.bestBlock == null ? null : Stats.bestBlock.encode())
            .putLong("peakRate", Double.doubleToLongBits(Stats.peakRate));
        History.save(p, e);
        e.apply();
    }

    private Notification buildNotification() { return runningNotif(this); }

    @Override public void onDestroy() {
        if (running) saveCounters();
        running = false;
        Stats.running = false;
        Stats.status = "";
        Stats.hashrate = 0;
        Stats.activeThreads = 0;
        if (stratum != null) stratum.shutdown();
        if (monitor != null) monitor.interrupt();
        try { if (wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) { }
        StatusWidget.refresh(this);
        super.onDestroy();
    }
}
