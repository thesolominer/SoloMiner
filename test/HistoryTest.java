package app.solominer;

import android.content.SharedPreferences;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Hourly history: accumulation, save/load round trip, pruning of old and malformed entries. */
public class HistoryTest {
    public static void main(String[] a) throws Exception {
        final Map<String, Object> store = new HashMap<String, Object>();
        long hour = System.currentTimeMillis() / 3600000L;
        store.put("history", (hour - 400) + ":5:5," + (hour - 3) + ":1000:1800,junk,1:2," + (hour - 30) + ":77:60");
        final Object[] ed = new Object[1];
        ed[0] = Proxy.newProxyInstance(HistoryTest.class.getClassLoader(), new Class<?>[] {SharedPreferences.Editor.class},
            new InvocationHandler() {
                public Object invoke(Object p, Method m, Object[] x) {
                    if (m.getName().startsWith("put")) store.put((String) x[0], x[1]);
                    return m.getReturnType() == boolean.class ? (Object) Boolean.TRUE : m.getReturnType() == void.class ? null : ed[0];
                }
            });
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(HistoryTest.class.getClassLoader(),
            new Class<?>[] {SharedPreferences.class}, new InvocationHandler() {
                public Object invoke(Object p, Method m, Object[] x) {
                    if (m.getName().equals("edit")) return ed[0];
                    Object v = store.get(x[0]);
                    return v != null ? v : x[1];
                }
            });
        for (int i = 0; i < 2000; i++) History.add(prefs, 16384, 2); // more than an hour of 2-second ticks
        long[][] d = History.last24(prefs);
        check(d.length == 24, "24 buckets");
        check(d[20][0] == 1000 && d[20][1] == 1800, "bucket from 3 hours ago loaded");
        check(d[23][0] + d[22][0] == 2000L * 16384, "current hour accumulates attempts");
        check(d[23][1] <= 3600, "active seconds capped at one hour");
        History.save(prefs, prefs.edit());
        String saved = (String) store.get("history");
        check(!saved.contains("junk") && !saved.contains((hour - 400) + ":"), "malformed and week-old entries dropped");
        check(saved.contains((hour - 30) + ":77:60"), "entries inside 7 days kept");
        double[] rates = History.lastHour(prefs);
        double sumRate = 0;
        for (double v : rates) sumRate += v;
        check(rates.length == 60 && rates[30] == 0 && rates[59] > 0, "per-minute rate: current minute filled, idle minutes zero");
        check(sumRate * 60 >= 2000L * 16384 * 0.99, "per-minute rate accounts for every attempt");
        String savedMinutes = (String) store.get("minutes");
        check(savedMinutes != null && savedMinutes.contains(":"), "per-minute history is saved");
        System.out.println("saved history: " + saved);
    }

    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) System.exit(1);
    }
}
