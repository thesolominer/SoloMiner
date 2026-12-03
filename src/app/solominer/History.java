package app.solominer;

import android.content.SharedPreferences;

import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/**
 * Attempts and active seconds per clock hour, kept for the last 7 days, and attempts per clock
 * minute for the last hour. Both feed the widget charts.
 */
final class History {
    private static final TreeMap<Long, long[]> hours = new TreeMap<Long, long[]>();
    private static final TreeMap<Long, Long> minutes = new TreeMap<Long, Long>();
    private static boolean loaded;

    private static void load(SharedPreferences p) {
        if (loaded) return;
        loaded = true;
        for (String part : p.getString("history", "").split(",")) {
            String[] f = part.split(":");
            if (f.length != 3) continue;
            try {
                hours.put(Long.parseLong(f[0]), new long[] {Long.parseLong(f[1]), Long.parseLong(f[2])});
            } catch (NumberFormatException ignored) { }
        }
        for (String part : p.getString("minutes", "").split(",")) {
            String[] f = part.split(":");
            if (f.length != 2) continue;
            try {
                minutes.put(Long.parseLong(f[0]), Long.parseLong(f[1]));
            } catch (NumberFormatException ignored) { }
        }
    }

    static synchronized void add(SharedPreferences p, long hashes, long activeSeconds) {
        load(p);
        long hour = System.currentTimeMillis() / 3600000L;
        long[] v = hours.get(hour);
        if (v == null) {
            v = new long[2];
            hours.put(hour, v);
            for (Iterator<Long> it = hours.keySet().iterator(); it.hasNext(); ) {
                if (it.next() < hour - 168) it.remove(); else break;
            }
        }
        v[0] += hashes;
        v[1] = Math.min(3600, v[1] + activeSeconds);
        long minute = System.currentTimeMillis() / 60000L;
        Long m = minutes.get(minute);
        minutes.put(minute, (m == null ? 0 : m) + hashes);
        while (!minutes.isEmpty() && minutes.firstKey() < minute - 61) minutes.remove(minutes.firstKey());
    }

    /**
     * Mining rate in hashes per second for each of the last 60 clock minutes, oldest first. The
     * minute still in progress is scaled by the seconds that have passed in it; in its first
     * seconds, when that would be too rough, the previous minute's rate is shown instead.
     */
    static synchronized double[] lastHour(SharedPreferences p) {
        load(p);
        long now = System.currentTimeMillis() / 1000L;
        double[] out = new double[60];
        for (int i = 0; i < 60; i++) {
            Long v = minutes.get(now / 60 - 59 + i);
            out[i] = v == null ? 0 : v / 60.0;
        }
        long elapsed = now % 60;
        Long current = minutes.get(now / 60);
        out[59] = elapsed >= 15 || out[58] == 0 ? (current == null ? 0 : current / (double) Math.max(5, elapsed)) : out[58];
        return out;
    }

    static synchronized void save(SharedPreferences p, SharedPreferences.Editor e) {
        load(p);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Long, long[]> en : hours.entrySet()) {
            if (sb.length() > 0) sb.append(',');
            sb.append(en.getKey()).append(':').append(en.getValue()[0]).append(':').append(en.getValue()[1]);
        }
        e.putString("history", sb.toString());
        StringBuilder mb = new StringBuilder();
        for (Map.Entry<Long, Long> en : minutes.entrySet()) {
            if (mb.length() > 0) mb.append(',');
            mb.append(en.getKey()).append(':').append(en.getValue());
        }
        e.putString("minutes", mb.toString());
    }

    /** [24][2]: attempts and active seconds for each of the last 24 clock hours, oldest first. */
    static synchronized long[][] last24(SharedPreferences p) {
        load(p);
        long now = System.currentTimeMillis() / 3600000L;
        long[][] out = new long[24][];
        for (int i = 0; i < 24; i++) {
            long[] v = hours.get(now - 23 + i);
            out[i] = v == null ? new long[2] : new long[] {v[0], v[1]};
        }
        return out;
    }
}
