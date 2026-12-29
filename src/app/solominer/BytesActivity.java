package app.solominer;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

/**
 * The block byte by byte, like a packet in a network analyzer: the header and the reward transaction
 * as colored hex, with a field list above each. Tapping a field, or any of its bytes, highlights it and
 * opens its details: value, raw bytes, position and a short explanation.
 */
public class BytesActivity extends Activity {
    /** What to show, set by the screen that opens this one: a block, and whether it is the live job. */
    static volatile BestBlock pending;
    static volatile boolean pendingLive;

    // field colors: the same hues for both looks, lighter on the light background so the text stays readable
    private static final int[] PALETTE_DARK = {
        Color.argb(110, 58, 110, 165), Color.argb(110, 165, 102, 58), Color.argb(110, 58, 165, 110),
        Color.argb(110, 150, 70, 160), Color.argb(110, 165, 154, 58), Color.argb(110, 58, 160, 165)};
    private static final int[] PALETTE_LIGHT = {
        Color.argb(70, 58, 110, 165), Color.argb(70, 200, 110, 40), Color.argb(70, 40, 160, 90),
        Color.argb(70, 150, 70, 160), Color.argb(80, 200, 180, 40), Color.argb(70, 40, 160, 170)};
    private int[] PALETTE = PALETTE_DARK;
    private static final int SELECTED = Color.rgb(240, 160, 80);

    private BestBlock block;
    private boolean live;
    private byte[] userScript;
    private List<Dissector.Field> head, tx;
    private TextView headTree, headHex, txTree, txHex;
    private int selSection = -1, selField = -1;

    @Override protected void onCreate(Bundle b) {
        MainActivity.applyTheme(this, getSharedPreferences("miner", 0));
        super.onCreate(b);
        L.load(getSharedPreferences("miner", 0));
        PALETTE = MainActivity.isLight(getSharedPreferences("miner", 0)) ? PALETTE_LIGHT : PALETTE_DARK;
        block = pending;
        live = pendingLive;
        if (block == null) { finish(); return; }
        userScript = AddressValidator.script(getSharedPreferences("miner", 0).getString("address", "").trim());
        head = Dissector.header(block.header, live);
        try {
            tx = Dissector.coinbase(block.coinbase, block.en1Off, block.en1Len, block.en2Len, userScript);
        } catch (RuntimeException e) {
            tx = java.util.Collections.emptyList(); // an unreadable coinbase: show the header only
        }

        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setLayoutDirection(L.rtl() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.addView(text("🔬 " + L.t("view_title"), 22, true));
        root.addView(text(L.t(live ? "view_live_note" : "view_record_note"), 13, false));
        root.addView(text(L.t("view_help"), 13, false));

        root.addView(section(L.t("sec_header")));
        headTree = tree(); root.addView(headTree);
        headHex = hex(); root.addView(headHex);
        if (!tx.isEmpty()) {
            root.addView(section(L.t("sec_coinbase")));
            txTree = tree(); root.addView(txTree);
            txHex = hex(); root.addView(txHex);
        }
        render();

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
        MainActivity.applyBars(this, getSharedPreferences("miner", 0));
        if (Build.VERSION.SDK_INT >= 30) {
            sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets w) {
                    Insets i = w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(i.left, i.top, i.right, i.bottom);
                    return w;
                }
            });
        } else {
            sv.setFitsSystemWindows(true);
        }
    }

    private void render() {
        headTree.setText(treeText(0, head));
        headHex.setText(hexText(0, block.header, head));
        if (txTree != null) {
            txTree.setText(treeText(1, tx));
            txHex.setText(hexText(1, block.coinbase, tx));
        }
    }

    private int color(int section, int i) {
        return section == selSection && i == selField ? SELECTED : PALETTE[i % PALETTE.length];
    }

    private String shown(Dissector.Field f) {
        if (f.valueKey == null) return f.value;
        return f.value.isEmpty() ? L.t(f.valueKey) : L.t(f.valueKey) + " · " + f.value;
    }

    private CharSequence treeText(int section, List<Dissector.Field> fields) {
        SpannableStringBuilder s = new SpannableStringBuilder();
        for (int i = 0; i < fields.size(); i++) {
            Dissector.Field f = fields.get(i);
            int start = s.length();
            MainActivity.ap(s, "■ ", new ForegroundColorSpan(opaque(color(section, i))));
            String v = shown(f);
            if (v.length() > 34) v = v.substring(0, 33) + "…";
            MainActivity.ap(s, L.t("f_" + f.key) + ": ", new ForegroundColorSpan(MainActivity.MUTED));
            MainActivity.ap(s, v + "\n", new ForegroundColorSpan(f.mine ? MainActivity.GOOD : MainActivity.INK));
            if (section == selSection && i == selField) s.setSpan(new StyleSpan(Typeface.BOLD), start, s.length(), 33);
            s.setSpan(click(section, i), start, s.length(), 33);
        }
        return s;
    }

    /** Hex dump, 8 bytes a line, each byte colored by its field and tappable. */
    private CharSequence hexText(int section, byte[] data, List<Dissector.Field> fields) {
        int[] owner = new int[data.length];
        java.util.Arrays.fill(owner, -1);
        for (int i = 0; i < fields.size(); i++) {
            Dissector.Field f = fields.get(i);
            for (int k = f.off; k < f.off + f.len && k < data.length; k++) owner[k] = i;
        }
        SpannableStringBuilder s = new SpannableStringBuilder();
        for (int k = 0; k < data.length; k++) {
            if (k % 8 == 0) {
                if (k > 0) s.append("\n");
                MainActivity.ap(s, String.format(Locale.US, "%04d  ", k), new ForegroundColorSpan(MainActivity.MUTED), new RelativeSizeSpan(0.85f));
            }
            int start = s.length();
            s.append(String.format(Locale.US, "%02x", data[k] & 0xff));
            int o = owner[k];
            if (o >= 0) {
                boolean sel = section == selSection && o == selField;
                s.setSpan(new BackgroundColorSpan(color(section, o)), start, s.length(), 33);
                s.setSpan(new ForegroundColorSpan(sel ? Color.BLACK : MainActivity.INK), start, s.length(), 33);
                s.setSpan(click(section, o), start, s.length(), 33);
            }
            s.append(' ');
        }
        return s;
    }

    private ClickableSpan click(final int section, final int i) {
        return new ClickableSpan() {
            @Override public void onClick(View v) { select(section, i); }
            @Override public void updateDrawState(TextPaint p) { p.setUnderlineText(false); }
        };
    }

    private void select(int section, int i) {
        selSection = section;
        selField = i;
        render();
        Dissector.Field f = (section == 0 ? head : tx).get(i);
        byte[] data = section == 0 ? block.header : block.coinbase;
        StringBuilder raw = new StringBuilder();
        for (int k = f.off; k < f.off + f.len && k < data.length; k++) {
            if (k > f.off) raw.append(' ');
            raw.append(String.format(Locale.US, "%02x", data[k] & 0xff));
        }
        String msg = L.t("detail_value") + ":\n" + shown(f) + "\n\n"
            + L.t("detail_raw") + ":\n" + raw + "\n\n"
            + L.t("detail_offset_fmt", String.valueOf(f.off), String.valueOf(f.off + f.len - 1), String.valueOf(f.len)) + "\n\n"
            + L.t("d_" + f.key);
        new AlertDialog.Builder(this).setTitle(L.t("f_" + f.key)).setMessage(msg).setPositiveButton(L.t("ok"), null).show();
    }

    private static int opaque(int c) { return Color.rgb(Color.red(c), Color.green(c), Color.blue(c)); }

    private TextView section(String title) {
        TextView t = text(title, 15, true);
        t.setTextColor(MainActivity.ACCENT);
        t.setPadding(0, dp(16), 0, dp(4));
        return t;
    }

    private TextView tree() {
        TextView t = text("", 14, false);
        t.setLineSpacing(dp(4), 1.0f);
        t.setMovementMethod(LinkMovementMethod.getInstance());
        t.setHighlightColor(Color.TRANSPARENT);
        return t;
    }

    private TextView hex() {
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(14);
        t.setLineSpacing(dp(3), 1.0f);
        t.setPadding(0, dp(8), 0, dp(4));
        t.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);  // bytes always read left to right
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setGravity(android.view.Gravity.LEFT);
        t.setMovementMethod(LinkMovementMethod.getInstance());
        t.setHighlightColor(Color.TRANSPARENT);
        return t;
    }

    private TextView text(String s, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextDirection(L.rtl() ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        t.setGravity(android.view.Gravity.START);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
