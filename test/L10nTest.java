package app.solominer;

import java.lang.reflect.Field;
import java.util.Locale;
import java.util.Map;

/**
 * Translation table checks, run on the JVM: every language resolves every key to its own column,
 * every format string formats without throwing in every language, RTL is set for exactly the RTL
 * languages, the phone-language default maps legacy Android codes, and address validation is
 * immune to the Turkish-locale I/i casing trap.
 */
public class L10nTest {
    static int fails = 0;
    static void check(boolean ok, String what) { if (!ok) { fails++; System.out.println("FAIL " + what); } }

    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        Field f = L.class.getDeclaredField("M");
        f.setAccessible(true);
        Map<String, String[]> m = (Map<String, String[]>) f.get(null);

        check(L.LANGS.length == L.LANG_NAMES.length, "LANGS and LANG_NAMES differ in length");
        check(m.size() > 100, "table unexpectedly small: " + m.size());
        int formatted = 0, resolved = 0;
        for (Map.Entry<String, String[]> e : m.entrySet()) {
            check(e.getValue().length == L.LANGS.length, e.getKey() + " has " + e.getValue().length + " columns, expected " + L.LANGS.length);
        }
        for (int li = 0; li < L.LANGS.length; li++) {
            L.cur = L.LANGS[li];
            check(L.idx() == li, "idx() for " + L.cur);
            boolean rtl = L.cur.equals("he") || L.cur.equals("ar") || L.cur.equals("fa");
            check(L.rtl() == rtl, "rtl() wrong for " + L.cur);
            for (Map.Entry<String, String[]> e : m.entrySet()) {
                String key = e.getKey(), en = e.getValue()[0], v = L.t(key);
                check(v.equals(e.getValue()[li]), L.cur + ":" + key + " did not resolve to its own column");
                check(!v.isEmpty(), L.cur + ":" + key + " empty");
                // a non-English value equal to the key means the lookup fell through untranslated
                // (English may legitimately match, e.g. key "calibrating" -> "calibrating")
                check(li == 0 || !v.equals(key), L.cur + ":" + key + " unresolved");
                resolved++;
                if (en.contains("%s") || en.contains("%%")) {
                    int n = en.split("%s", -1).length - 1;
                    Object[] args = new Object[n];
                    for (int i = 0; i < n; i++) args[i] = "ARG" + i;
                    try {
                        String r = L.t(key, args);
                        check(!r.contains("%s"), L.cur + ":" + key + " left a raw %s");
                        for (int i = 0; i < n; i++) check(r.contains("ARG" + i), L.cur + ":" + key + " dropped argument " + i);
                        formatted++;
                    } catch (RuntimeException ex) {
                        check(false, L.cur + ":" + key + " throws " + ex);
                    }
                }
            }
        }

        // phone-language default, including Android's legacy codes
        String[][] dev = {{"iw", "he"}, {"he", "he"}, {"in", "id"}, {"id", "id"}, {"fa", "fa"}, {"tr", "tr"},
                          {"ja", "ja"}, {"ko", "ko"}, {"hi", "hi"}, {"uk", "uk"}, {"ar", "ar"}, {"xx", "en"}};
        Locale saved = Locale.getDefault();
        for (String[] d : dev) {
            Locale.setDefault(new Locale(d[0]));
            check(L.deviceDefault().equals(d[1]), "deviceDefault for " + d[0] + " gave " + L.deviceDefault() + ", expected " + d[1]);
        }

        // Turkish locale must not break address casing (I -> dotless i)
        Locale.setDefault(new Locale("tr", "TR"));
        String addr = "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq";
        check(AddressValidator.isValid(addr), "lowercase bech32 rejected under tr-TR");
        check(AddressValidator.isValid(addr.toUpperCase(Locale.ROOT)), "uppercase bech32 rejected under tr-TR");
        Locale.setDefault(saved);

        System.out.println(L.LANGS.length + " languages, " + m.size() + " keys: " + resolved + " lookups, " + formatted + " format calls");
        if (fails > 0) { System.out.println(fails + " FAILURES"); System.exit(1); }
        System.out.println("PASS translations");
    }
}
