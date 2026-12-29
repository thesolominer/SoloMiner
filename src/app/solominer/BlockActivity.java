package app.solominer;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * "The block I'm mining": the block the pool asked this phone to solve, read field by field from the
 * job, plus the full block behind the user's record, which can be opened byte by byte or checked in CyberChef.
 */
public class BlockActivity extends Activity {
    static final String LEARN_URL = "https://learnmeabitcoin.com/technical/block/";

    private SharedPreferences prefs;
    private TextView current, record;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render();
            ui.postDelayed(this, 1000L);
        }
    };

    @Override protected void onCreate(Bundle b) {
        prefs = getSharedPreferences("miner", 0);
        MainActivity.applyTheme(this, prefs);
        super.onCreate(b);
        L.load(prefs);
        int pad = dp(18);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setLayoutDirection(L.rtl() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.addView(text("🧱 " + L.t("blk_title"), 24, true));
        root.addView(text(L.t("blk_intro"), 13, false));

        current = text("", 15, false);
        current.setPadding(0, dp(8), 0, dp(4));
        current.setLineSpacing(dp(3), 1.0f);
        current.setTextIsSelectable(true);
        root.addView(current);
        root.addView(wide(button("📖 " + L.t("btn_learn"), new View.OnClickListener() {
            @Override public void onClick(View v) { open(LEARN_URL); }
        })));
        root.addView(wide(button("🔬 " + L.t("btn_bytes_current"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                Job j = Stats.running ? Stats.lastJob : null;
                if (j == null) { toast(L.t("blk_no_job")); return; }
                // a snapshot of the job: extranonce 2 and nonce at zero, the parts the phone keeps changing
                openBytes(BestBlock.of(j, new byte[j.extranonce2Size], 0, 0), true);
            }
        })));

        record = text("", 15, false);
        record.setPadding(0, dp(12), 0, dp(4));
        record.setLineSpacing(dp(3), 1.0f);
        record.setTextIsSelectable(true);
        root.addView(record);
        root.addView(wide(button("🔬 " + L.t("btn_bytes_record"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                pick();
                if (shown == null) { toast(L.t("blk_record_none")); return; }
                openBytes(shown, false);
            }
        })));
        root.addView(wide(button("🧪 " + L.t("btn_cyberchef"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                pick();
                if (shown == null) { toast(L.t("blk_record_none")); return; }
                open(cyberChefUrl(shown.headerHex()));
            }
        })));
        root.addView(text(L.t("cyberchef_help"), 13, false));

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

    @Override protected void onResume() { super.onResume(); ui.post(refresh); }

    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(refresh); }

    private String address() { return prefs.getString("address", "").trim(); }

    /** The record block on screen and whether it is the all-time one (else the best of this run). Set by pick(). */
    private BestBlock shown;
    private boolean shownAllTime;

    private void pick() {
        BestBlock all = Stats.running ? Stats.bestBlock : BestBlock.decode(prefs.getString("bestBlock", null));
        shownAllTime = all != null;
        shown = all != null ? all : (Stats.running ? Stats.runBlock : null);
    }

    private void render() {
        long now = System.currentTimeMillis();
        SpannableStringBuilder s = new SpannableStringBuilder();
        Job j = Stats.running ? Stats.lastJob : null;
        MainActivity.hdr(s, L.t("blk_hdr_current"));
        if (j == null) {
            MainActivity.muted(s, L.t("blk_no_job"));
        } else {
            // say plainly whether this job is the one being hashed, or only the last one the pool sent
            boolean mined = Stats.miningJob == j && Stats.pauseReason == null;
            String why = Stats.pauseReason != null ? L.t("paused_fmt", L.t(Stats.pauseReason)) : L.tv(Stats.status, Stats.statusArgs);
            MainActivity.ap(s, (mined ? L.t("blk_state_mining") : L.t("blk_state_idle_fmt", why)) + "\n",
                new android.text.style.ForegroundColorSpan(mined ? MainActivity.GOOD : MainActivity.BAD));
            if (j.height > 0) MainActivity.big(s, L.t("blk_height"), "#" + String.format(Locale.US, "%,d", j.height));
            MainActivity.row(s, L.t("blk_prev"), "");
            MainActivity.mono(s, j.prevHashDisplay);
            Payout p = j.payout;
            if (p != null && p.parsed) {
                long sub = Job.subsidy(j.height), fees = p.total - sub;
                String reward = j.height > 0 && fees >= 0 && sub > 0
                    ? L.t("blk_reward_split_fmt", btc(sub), btc(fees)) : btc(p.total) + " BTC";
                MainActivity.row(s, L.t("blk_reward"), reward);
                MainActivity.row(s, L.t("blk_outputs"), "");
                for (int i = 0; i < p.values.length; i++) {
                    String where = p.mine[i] ? L.t("blk_out_you") : p.isData(i) ? L.t("blk_out_data") : L.t("blk_out_other");
                    String line = p.isData(i) && p.values[i] == 0 ? "• " + where : "• " + btc(p.values[i]) + " BTC → " + where;
                    MainActivity.ap(s, line + "\n", new android.text.style.ForegroundColorSpan(
                        p.mine[i] ? MainActivity.GOOD : MainActivity.MUTED));
                }
            } else {
                MainActivity.rowC(s, L.t("blk_reward"), MainActivity.payoutText(p), MainActivity.BAD);
            }
            MainActivity.row(s, L.t("blk_your_addr"), "");
            MainActivity.mono(s, address());
            MainActivity.row(s, L.t("blk_tag"), j.poolTag.length() > 0 ? j.poolTag : "-");
            MainActivity.row(s, L.t("blk_txs"), j.txMin() == j.txMax() ? L.t("blk_txs_one")
                : L.t("blk_txs_fmt", String.format(Locale.US, "%,d", j.txMin()), String.format(Locale.US, "%,d", j.txMax())));
            MainActivity.row(s, L.t("blk_target"), MainActivity.bits(j.netDiff, 0));
            MainActivity.row(s, L.t("blk_netdiff"), MainActivity.num(j.netDiff));
            MainActivity.row(s, L.t("blk_time"), when(j.ntimeSeconds() * 1000L));
            MainActivity.row(s, L.t("blk_version"), "0x" + j.versionHex);
            MainActivity.row(s, L.t("blk_jobs"), L.t("blk_jobs_fmt",
                String.valueOf(Stats.jobs.get()), String.valueOf(Math.max(0, (now - j.receivedAt) / 1000))));
            if (Stats.newBlockAt > 0) MainActivity.row(s, L.t("blk_new_block"), L.t("blk_ago_fmt", MainActivity.span(now - Stats.newBlockAt)));
        }
        current.setText(s);

        SpannableStringBuilder r = new SpannableStringBuilder();
        MainActivity.hdr(r, L.t("blk_hdr_record"));
        pick();
        BestBlock b = shown;
        if (b == null) {
            MainActivity.muted(r, L.t("blk_record_none"));
        } else {
            if (!shownAllTime) MainActivity.muted(r, L.t("blk_record_session"));
            MainActivity.big(r, L.t("metric_closest"), MainActivity.bits(b.diff, 0));
            MainActivity.row(r, L.t("blk_record_hash"), "");
            MainActivity.mono(r, b.hashHex());
            MainActivity.row(r, L.t("blk_found_at"), when(b.foundAt));
            if (b.height > 0) MainActivity.row(r, L.t("blk_height"), "#" + String.format(Locale.US, "%,d", b.height));
            MainActivity.row(r, L.t("blk_header"), "");
            MainActivity.mono(r, b.headerHex());
        }
        record.setText(r);
    }

    /**
     * CyberChef with the header as input and the recipe hex -> SHA-256 -> SHA-256 -> reversed bytes,
     * so the output is the block hash exactly as the app and explorers show it. Input goes base64 in the URL.
     */
    static String cyberChefUrl(String headerHex) {
        String recipe = "From_Hex('Auto')SHA2('256',64,160)From_Hex('Auto')SHA2('256',64,160)From_Hex('Auto')Reverse('Byte')To_Hex('None',0)";
        String input = android.util.Base64.encodeToString(headerHex.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
            android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
        return "https://gchq.github.io/CyberChef/#recipe=" + Uri.encode(recipe) + "&input=" + Uri.encode(input);
    }

    static String btc(long sat) { return String.format(Locale.US, "%.8f", sat / 1e8); }

    private static String when(long ms) {
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, new Locale(L.cur)).format(new Date(ms));
    }

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }

    private void openBytes(BestBlock b, boolean live) {
        BytesActivity.pending = b;
        BytesActivity.pendingLive = live;
        startActivity(new Intent(this, BytesActivity.class));
    }

    private Button wide(Button b) {
        b.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setSingleLine(true);
        b.setAutoSizeTextTypeUniformWithConfiguration(9, 15, 1, 2);
        b.setOnClickListener(l);
        return b;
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
