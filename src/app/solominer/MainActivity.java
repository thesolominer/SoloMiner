package app.solominer;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;

/* loaded from: classes.dex */
public class MainActivity extends Activity {
    static final String DONATE_ADDRESS = "bc1q33mvewvut6ndnmc8qw8c7y58rntwlfth35pvk4";
    static final String PROJECT_URL = "https://github.com/Thesolominer/SoloMiner";
    static final String DONATE_LIGHTNING = "electricrefrigerator938@cake.cash";
    private EditText address;
    private TextView addressState;
    private TextView batteryLabel;
    private SeekBar batterySeek;
    private CheckBox boost;
    private CheckBox chargingOnly;
    private int cores;
    private EditText host;
    private RadioGroup laneGroup;
    private EditText maxFee;
    private EditText port;
    private SharedPreferences prefs;
    private TextView stats;
    private SeekBar threads;
    private TextView threadsLabel;
    private Button toggle;
    private RadioGroup tuneGroup;
    // text colors of the current theme (dark by default); set by applyTheme() before any view is built
    static int INK = Color.rgb(228, 230, 235);
    static int MUTED = Color.rgb(140, 146, 158);
    static int ACCENT = Color.rgb(240, 160, 80);
    static int GOOD = Color.rgb(90, 200, 120);
    static int BAD = Color.rgb(240, 110, 100);

    /** True when the user picked the light look; the app is dark unless they switch it. */
    static boolean isLight(SharedPreferences p) { return p.getBoolean("lightTheme", false); }

    /**
     * Applies the chosen look to a screen: call first in onCreate, before super.onCreate and before any
     * view exists. Sets the window theme, the text colors, and dark or light system bar icons.
     */
    static void applyTheme(Activity a, SharedPreferences p) {
        boolean light = isLight(p);
        a.setTheme(light ? android.R.style.Theme_DeviceDefault_Light_NoActionBar : android.R.style.Theme_DeviceDefault_NoActionBar);
        if (light) {
            INK = Color.rgb(28, 30, 36); MUTED = Color.rgb(96, 102, 114); ACCENT = Color.rgb(196, 104, 16);
            GOOD = Color.rgb(24, 132, 64); BAD = Color.rgb(196, 52, 44);
        } else {
            INK = Color.rgb(228, 230, 235); MUTED = Color.rgb(140, 146, 158); ACCENT = Color.rgb(240, 160, 80);
            GOOD = Color.rgb(90, 200, 120); BAD = Color.rgb(240, 110, 100);
        }
    }

    /** Dark icons on a light status and navigation bar (and light icons on dark). Call once the window exists. */
    static void applyBars(Activity a, SharedPreferences p) {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            int both = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            a.getWindow().getInsetsController().setSystemBarsAppearance(isLight(p) ? both : 0, both);
        } catch (Exception ignored) { }
    }
    private int[] tuneIds = new int[3];
    private int[] laneIds = new int[4];
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() { // from class: app.solominer.MainActivity.1
        @Override // java.lang.Runnable
        public void run() {
            MainActivity.this.render();
            MainActivity.this.ui.postDelayed(this, 1000L);
        }
    };

    private int dir() {
        return L.rtl() ? 1 : 0;
    }

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        this.prefs = getSharedPreferences("miner", 0);
        applyTheme(this, this.prefs);
        super.onCreate(bundle);
        L.load(this.prefs);
        this.cores = Runtime.getRuntime().availableProcessors();
        int dp = dp(18);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp, dp, dp, dp);
        linearLayout.setLayoutDirection(dir());
        // title row: the app name, then the light/dark switch with a sun on one side and a moon on the other
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(0);
        titleRow.setLayoutDirection(dir());
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        titleRow.addView(text("SoloMiner " + appVersion(), 26, true), new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView sun = text("☀️", 20, false);
        TextView moon = text("🌙", 20, false);
        android.widget.Switch themeSwitch = new android.widget.Switch(this);
        themeSwitch.setChecked(!isLight(this.prefs));   // on = dark (the default)
        themeSwitch.setContentDescription("☀️ / 🌙");
        themeSwitch.setLayoutDirection(0);            // sun always left, moon always right
        themeSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean dark) {
                MainActivity.this.persistForm();
                MainActivity.this.prefs.edit().putBoolean("lightTheme", !dark).apply();
                MainActivity.this.recreate();
            }
        });
        LinearLayout toggle = new LinearLayout(this);
        toggle.setOrientation(0);
        toggle.setLayoutDirection(0);
        toggle.setGravity(android.view.Gravity.CENTER_VERTICAL);
        toggle.addView(sun);
        toggle.addView(themeSwitch);
        toggle.addView(moon);
        titleRow.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
        linearLayout.addView(titleRow);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setLayoutDirection(dir());
        Button button = new Button(this);
        button.setText("🌐 " + L.LANG_NAMES[L.idx()]);
        button.setOnClickListener(new View.OnClickListener() { // from class: app.solominer.MainActivity.2
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.pickLanguage();
            }
        });
        Button button2 = new Button(this);
        button2.setText("📤 " + L.t("share_short"));
        button2.setOnClickListener(new View.OnClickListener() { // from class: app.solominer.MainActivity.3
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.shareResult();
            }
        });
        Button button3 = new Button(this);
        button3.setText("🧡 " + L.t("support_short"));
        button3.setOnClickListener(new View.OnClickListener() { // from class: app.solominer.MainActivity.4
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.showDonate();
            }
        });
        fitTop(button);
        fitTop(button2);
        fitTop(button3);
        linearLayout2.addView(button, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout2.addView(button2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout2.addView(button3, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.addView(linearLayout2);
        linearLayout.addView(text(L.t("tagline"), 14, false));
        linearLayout.addView(label(L.t("label_address")));
        this.address = edit(this.prefs.getString("address", ""), 524289);
        this.address.setHint("bc1q…");
        this.address.setTypeface(Typeface.MONOSPACE);
        linearLayout.addView(this.address);
        this.addressState = text("", 13, false);
        linearLayout.addView(this.addressState);
        this.threadsLabel = label("");
        linearLayout.addView(this.threadsLabel);
        this.threads = new SeekBar(this);
        this.threads.setMax(this.cores - 1);
        this.threads.setProgress(Math.max(1, Math.min(this.cores, this.prefs.getInt("threads", Math.max(1, this.cores / 2)))) - 1);
        this.threads.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() { // from class: app.solominer.MainActivity.5
            @Override // android.widget.SeekBar.OnSeekBarChangeListener
            public void onProgressChanged(SeekBar seekBar, int i, boolean z) {
                MainActivity.this.showThreads();
            }

            @Override // android.widget.SeekBar.OnSeekBarChangeListener
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override // android.widget.SeekBar.OnSeekBarChangeListener
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        linearLayout.addView(this.threads);
        showThreads();
        this.chargingOnly = new CheckBox(this);
        this.chargingOnly.setText(L.t("cb_charging"));
        this.chargingOnly.setChecked(this.prefs.getBoolean("chargingOnly", false));
        linearLayout.addView(this.chargingOnly);
        this.batteryLabel = label("");
        linearLayout.addView(this.batteryLabel);
        this.batterySeek = new SeekBar(this);
        this.batterySeek.setMax(80);
        this.batterySeek.setProgress(Math.max(0, Math.min(80, this.prefs.getInt("minBattery", 15))));
        this.batterySeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() { // from class: app.solominer.MainActivity.6
            @Override // android.widget.SeekBar.OnSeekBarChangeListener
            public void onProgressChanged(SeekBar seekBar, int i, boolean z) {
                MainActivity.this.prefs.edit().putInt("minBattery", i).apply();
                MainActivity.this.showBattery();
            }

            @Override // android.widget.SeekBar.OnSeekBarChangeListener
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override // android.widget.SeekBar.OnSeekBarChangeListener
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        linearLayout.addView(this.batterySeek);
        showBattery();
        this.boost = new CheckBox(this);
        this.boost.setText(L.t("cb_boost"));
        this.boost.setChecked(this.prefs.getBoolean("boost", false));
        linearLayout.addView(this.boost);
        linearLayout.addView(label(L.t("label_tune")));
        this.tuneGroup = new RadioGroup(this);
        this.tuneGroup.setLayoutDirection(dir());
        String[] strArr = {L.t("tune_manual"), L.t("tune_speed"), L.t("tune_eco")};
        for (int i = 0; i < 3; i++) {
            RadioButton radioButton = new RadioButton(this);
            radioButton.setText(strArr[i]);
            radioButton.setId(View.generateViewId());
            this.tuneIds[i] = radioButton.getId();
            this.tuneGroup.addView(radioButton);
        }
        this.tuneGroup.check(this.tuneIds[Math.max(0, Math.min(2, this.prefs.getInt("tuneMode", 0)))]);
        this.tuneGroup.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() { // from class: app.solominer.MainActivity.7
            @Override // android.widget.RadioGroup.OnCheckedChangeListener
            public void onCheckedChanged(RadioGroup radioGroup, int i2) {
                MainActivity.this.showThreads();
            }
        });
        linearLayout.addView(this.tuneGroup);
        linearLayout.addView(text(L.t("tune_help"), 13, false));
        linearLayout.addView(label(L.t("label_engine_mode")));
        this.laneGroup = new RadioGroup(this);
        this.laneGroup.setLayoutDirection(dir());
        String[] strArr2 = {L.t("lane_auto"), L.t("lane_single"), L.t("lane_double"), L.t("lane_triple")};
        for (int i2 = 0; i2 < 4; i2++) {
            RadioButton radioButton2 = new RadioButton(this);
            radioButton2.setText(strArr2[i2]);
            radioButton2.setId(View.generateViewId());
            this.laneIds[i2] = radioButton2.getId();
            this.laneGroup.addView(radioButton2);
        }
        this.laneGroup.check(this.laneIds[Math.max(0, Math.min(3, this.prefs.getInt("laneMode", 0)))]);
        linearLayout.addView(this.laneGroup);
        linearLayout.addView(text(L.t("lane_help"), 13, false));
        linearLayout.addView(label(L.t("label_pool")));
        this.host = edit(this.prefs.getString("host", "public-pool.io"), 17);
        linearLayout.addView(this.host);
        this.port = edit(String.valueOf(this.prefs.getInt("port", 21496)), 2);
        linearLayout.addView(this.port);
        linearLayout.addView(label(L.t("label_fee")));
        this.maxFee = edit(String.valueOf(this.prefs.getInt("maxFeePercent", 2)), 2);
        linearLayout.addView(this.maxFee);
        linearLayout.addView(text(L.t("fee_help"), 13, false));
        this.toggle = new Button(this);
        this.toggle.setTextSize(18.0f);
        this.toggle.setOnClickListener(new View.OnClickListener() { // from class: app.solominer.MainActivity.8
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                if (Stats.running) {
                    MainActivity.this.stop();
                } else {
                    MainActivity.this.start();
                }
            }
        });
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = dp(16);
        linearLayout.addView(this.toggle, layoutParams);
        this.stats = text("", 15, false);
        this.stats.setPadding(0, dp(16), 0, dp(8));
        this.stats.setLineSpacing(dp(4), 1.0f);
        linearLayout.addView(this.stats);
        Button blockButton = new Button(this);
        blockButton.setText("🧱 " + L.t("btn_block"));
        blockButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                MainActivity.this.startActivity(new Intent(MainActivity.this, BlockActivity.class));
            }
        });
        linearLayout.addView(blockButton);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(0);
        linearLayout3.setLayoutDirection(dir());
        Button button4 = new Button(this);
        button4.setText("🔍 " + L.t("btn_check_pool"));
        button4.setOnClickListener(new View.OnClickListener() { // from class: app.solominer.MainActivity.9
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.checkOnPool();
            }
        });
        Button button5 = new Button(this);
        button5.setText("ℹ️");
        button5.setOnClickListener(new View.OnClickListener() { // from class: app.solominer.MainActivity.10
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.showPoolInfo();
            }
        });
        linearLayout3.addView(button4, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout3.addView(button5, new LinearLayout.LayoutParams(-2, -2));
        linearLayout.addView(linearLayout3);
        Button button6 = new Button(this);
        button6.setText("🔋 " + L.t("btn_battery"));
        button6.setOnClickListener(new View.OnClickListener() { // from class: app.solominer.MainActivity.11
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MainActivity.this.askBatteryExemption();
            }
        });
        linearLayout.addView(button6);
        Button button7 = new Button(this);
        button7.setText("➕ " + L.t("btn_widget"));
        button7.setOnClickListener(new View.OnClickListener() { // from class: app.solominer.MainActivity.12
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                AppWidgetManager appWidgetManager = AppWidgetManager.getInstance(MainActivity.this);
                if (appWidgetManager.isRequestPinAppWidgetSupported()) {
                    appWidgetManager.requestPinAppWidget(new ComponentName(MainActivity.this, (Class<?>) StatusWidget.class), null, null);
                } else {
                    Toast.makeText(MainActivity.this, L.t("toast_widget_manual"), 1).show();
                }
            }
        });
        linearLayout.addView(button7);
        linearLayout.addView(text(L.t("footer"), 13, false));
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(linearLayout);
        setContentView(scrollView);
        applyBars(this, this.prefs);
        if (Build.VERSION.SDK_INT >= 30) {
            scrollView.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() { // from class: app.solominer.MainActivity.13
                @Override // android.view.View.OnApplyWindowInsetsListener
                public WindowInsets onApplyWindowInsets(View view, WindowInsets windowInsets) {
                    Insets insets = windowInsets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
                    return windowInsets;
                }
            });
        } else {
            scrollView.setFitsSystemWindows(true);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        if (this.prefs.getString("address", "").length() == 0) {
            askAddress();
        }
    }

    @Override // android.app.Activity
    protected void onResume() {
        super.onResume();
        this.ui.post(this.refresh);
    }

    @Override // android.app.Activity
    protected void onPause() {
        super.onPause();
        this.ui.removeCallbacks(this.refresh);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void pickLanguage() {
        new AlertDialog.Builder(this).setTitle(L.t("label_language")).setItems(L.LANG_NAMES, new DialogInterface.OnClickListener() { // from class: app.solominer.MainActivity.14
            @Override // android.content.DialogInterface.OnClickListener
            public void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.persistForm();
                MainActivity.this.prefs.edit().putString("lang", L.LANGS[i]).apply();
                L.cur = L.LANGS[i];
                // widget + notification drawer + channel names follow the new language immediately
                MinerService.relanguage(MainActivity.this);
                if (Stats.running) {
                    MainActivity.this.startService(new Intent(MainActivity.this, (Class<?>) MinerService.class));
                }
                MainActivity.this.recreate();
            }
        }).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showDonate() {
        // one block per address, each with its own copy button right under it, in reading order
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(1);
        box.setLayoutDirection(dir());
        int p = dp(20);
        box.setPadding(p, dp(8), p, 0);
        box.addView(text(L.t("donate_body"), 15, false));
        addDonateBlock(box, "Bitcoin", DONATE_ADDRESS, L.t("btn_copy_btc"), "bitcoin");
        addDonateBlock(box, "Lightning", DONATE_LIGHTNING, L.t("btn_copy_ln"), "lightning");
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("🧡 " + L.t("hdr_donate")).setView(sv)
            .setNegativeButton(L.t("later"), (DialogInterface.OnClickListener) null).show();
    }

    private void addDonateBlock(LinearLayout box, String name, final String value, String button, final String label) {
        TextView title = text(name, 15, true);
        title.setPadding(0, dp(16), 0, dp(2));
        box.addView(title);
        TextView addr = text(value, 14, false);
        addr.setTypeface(Typeface.MONOSPACE);
        addr.setTextDirection(3); // an address always reads left to right
        addr.setTextIsSelectable(true);
        box.addView(addr);
        Button b = new Button(this);
        b.setText("📋 " + button);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                copy(label, value);
            }
        });
        box.addView(b, new LinearLayout.LayoutParams(-1, -2));
    }

    private void copy(String label, String value) {
        ((ClipboardManager) getSystemService("clipboard")).setPrimaryClip(ClipData.newPlainText(label, value));
        Toast.makeText(this, L.t("toast_copied"), 0).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showPoolInfo() {
        new AlertDialog.Builder(this).setTitle(L.t("hdr_pool_verify")).setMessage(L.t("pool_verify_body")).setPositiveButton(L.t("ok"), (DialogInterface.OnClickListener) null).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void checkOnPool() {
        String trim = this.address.getText().toString().trim();
        if (trim.length() != 0) {
            if (this.host.getText().toString().trim().toLowerCase(Locale.US).contains("public-pool")) {
                open("https://web.public-pool.io/#/app/" + trim);
                return;
            } else {
                Toast.makeText(this, L.t("pool_generic_hint"), 1).show();
                return;
            }
        }
        Toast.makeText(this, L.t("toast_need_address"), 1).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void shareResult() {
        String str = L.t("share_text_fmt", deviceName(), rate(Stats.running ? Stats.peakRate : Double.longBitsToDouble(this.prefs.getLong("peakRate", 0L))), bits(Stats.running ? Stats.bestEver : Double.longBitsToDouble(this.prefs.getLong("bestEver", 0L)), 0.0d)) + "\n" + PROJECT_URL;
        Intent intent = new Intent("android.intent.action.SEND");
        intent.setType("text/plain");
        intent.putExtra("android.intent.extra.TEXT", str);
        startActivity(Intent.createChooser(intent, L.t("share_via")));
    }

    private void open(String str) {
        try {
            startActivity(new Intent("android.intent.action.VIEW", Uri.parse(str)));
        } catch (Exception e) {
        }
    }

    private static String deviceName() {
        String str = Build.MODEL == null ? "" : Build.MODEL;
        String str2 = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        return str.toLowerCase(Locale.US).startsWith(str2.toLowerCase(Locale.US)) ? str : (str2 + " " + str).trim();
    }

    private void askAddress() {
        final EditText edit = edit("", 524289);
        edit.setHint("bc1q…");
        new AlertDialog.Builder(this).setTitle(L.t("dialog_addr_title")).setMessage(L.t("dialog_addr_msg")).setView(edit).setPositiveButton(L.t("ok"), new DialogInterface.OnClickListener() { // from class: app.solominer.MainActivity.16
            @Override // android.content.DialogInterface.OnClickListener
            public void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.address.setText(edit.getText().toString().trim());
                if (AddressValidator.isValid(MainActivity.this.address.getText().toString())) {
                    MainActivity.this.prefs.edit().putString("address", MainActivity.this.address.getText().toString().trim()).apply();
                }
            }
        }).setNegativeButton(L.t("later"), (DialogInterface.OnClickListener) null).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void start() {
        int i;
        int i2;
        String trim = this.address.getText().toString().trim();
        if (!AddressValidator.isValid(trim)) {
            Toast.makeText(this, L.t("toast_addr_invalid"), 1).show();
            return;
        }
        try {
            i = Integer.parseInt(this.port.getText().toString().trim());
        } catch (Exception e) {
            i = 0;
        }
        String trim2 = this.host.getText().toString().trim();
        if (trim2.length() == 0 || i < 1 || i > 65535) {
            Toast.makeText(this, L.t("toast_hostport_invalid"), 1).show();
            return;
        }
        try {
            i2 = Integer.parseInt(this.maxFee.getText().toString().trim());
        } catch (Exception e2) {
            i2 = -1;
        }
        if (i2 < 0 || i2 > 100) {
            Toast.makeText(this, L.t("toast_fee_invalid"), 1).show();
            return;
        }
        this.prefs.edit().putString("address", trim).putString("host", trim2).putInt("port", i).putInt("threads", this.threads.getProgress() + 1).putBoolean("chargingOnly", this.chargingOnly.isChecked()).putBoolean("boost", this.boost.isChecked()).putInt("minBattery", this.batterySeek.getProgress()).putInt("tuneMode", selectedTuneMode()).putInt("maxFeePercent", i2).putInt("laneMode", selectedLaneMode()).putBoolean("enabled", true).apply();
        startForegroundService(new Intent(this, (Class<?>) MinerService.class));
        Stats.running = true;
        render();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void stop() {
        this.prefs.edit().putBoolean("enabled", false).apply();
        stopService(new Intent(this, (Class<?>) MinerService.class));
        Stats.running = false;
        render();
        StatusWidget.refresh(this);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void askBatteryExemption() {
        if (((PowerManager) getSystemService("power")).isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, L.t("toast_battery_already"), 0).show();
            return;
        }
        try {
            startActivity(new Intent("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent("android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"));
            } catch (Exception e2) {
            }
        }
    }

    private int selectedTuneMode() {
        if (this.tuneGroup == null) {
            return this.prefs.getInt("tuneMode", 0);
        }
        int checkedRadioButtonId = this.tuneGroup.getCheckedRadioButtonId();
        for (int i = 0; i < 3; i++) {
            if (this.tuneIds[i] == checkedRadioButtonId) {
                return i;
            }
        }
        return 0;
    }

    private int selectedLaneMode() {
        if (this.laneGroup == null) {
            return this.prefs.getInt("laneMode", 0);
        }
        int checkedRadioButtonId = this.laneGroup.getCheckedRadioButtonId();
        for (int i = 0; i < 4; i++) {
            if (this.laneIds[i] == checkedRadioButtonId) {
                return i;
            }
        }
        return 0;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showThreads() {
        this.threadsLabel.setText(L.t(selectedTuneMode() == 0 ? "threads_manual_fmt" : "threads_max_fmt", Integer.valueOf(this.threads.getProgress() + 1), Integer.valueOf(this.cores)));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showBattery() {
        this.batteryLabel.setText(L.t("min_battery_fmt", Integer.valueOf(this.batterySeek.getProgress())));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void persistForm() {
        SharedPreferences.Editor edit = this.prefs.edit();
        edit.putInt("threads", this.threads.getProgress() + 1);
        edit.putInt("minBattery", this.batterySeek.getProgress());
        edit.putBoolean("chargingOnly", this.chargingOnly.isChecked());
        edit.putBoolean("boost", this.boost.isChecked());
        edit.putInt("tuneMode", selectedTuneMode());
        edit.putInt("laneMode", selectedLaneMode());
        edit.putString("address", this.address.getText().toString().trim());
        edit.putString("host", this.host.getText().toString().trim());
        try {
            edit.putInt("port", Integer.parseInt(this.port.getText().toString().trim()));
        } catch (Exception e) {
        }
        try {
            edit.putInt("maxFeePercent", Integer.parseInt(this.maxFee.getText().toString().trim()));
        } catch (Exception e2) {
        }
        edit.apply();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void render() {
        String t;
        String str;
        int i;
        boolean z = Stats.running;
        this.toggle.setText(z ? "⏹ " + L.t("btn_stop") : "▶ " + L.t("btn_start"));
        this.address.setEnabled(!z);
        this.host.setEnabled(!z);
        this.port.setEnabled(!z);
        this.maxFee.setEnabled(!z);
        this.threads.setEnabled(!z);
        this.chargingOnly.setEnabled(!z);
        this.boost.setEnabled(!z);
        int i2 = 0;
        while (true) {
            int i3 = i2;
            if (i3 >= 3) {
                break;
            }
            this.tuneGroup.findViewById(this.tuneIds[i3]).setEnabled(!z);
            i2 = i3 + 1;
        }
        int i4 = 0;
        while (true) {
            int i5 = i4;
            if (i5 >= 4) {
                break;
            }
            this.laneGroup.findViewById(this.laneIds[i5]).setEnabled(!z);
            i4 = i5 + 1;
        }
        String trim = this.address.getText().toString().trim();
        boolean isValid = AddressValidator.isValid(trim);
        TextView textView = this.addressState;
        if (trim.length() == 0) {
            t = "";
        } else {
            t = isValid ? L.t("addr_valid") : L.t("addr_invalid");
        }
        textView.setText(t);
        this.addressState.setTextColor(isValid ? GOOD : BAD);
        SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder();
        if (this.prefs.getBoolean("blockFound", false)) {
            ap(spannableStringBuilder, L.t("block_found_banner") + "\n", new ForegroundColorSpan(GOOD), new StyleSpan(1), new RelativeSizeSpan(1.1f));
        }
        long lifetime = z ? Stats.lifetime() : this.prefs.getLong("lifetimeHashes", 0L);
        double longBitsToDouble = z ? Stats.bestEver : Double.longBitsToDouble(this.prefs.getLong("bestEver", 0L));
        String string = z ? Stats.bestEverHash : this.prefs.getString("bestEverHash", null);
        double longBitsToDouble2 = z ? Stats.peakRate : Double.longBitsToDouble(this.prefs.getLong("peakRate", 0L));
        if (!z) {
            hdr(spannableStringBuilder, L.t("hdr_records"));
            if (longBitsToDouble2 > 0.0d) {
                big(spannableStringBuilder, L.t("metric_peak"), rate(longBitsToDouble2));
            }
            big(spannableStringBuilder, L.t("metric_closest"), bits(longBitsToDouble, 0.0d));
            row(spannableStringBuilder, L.t("row_attempts_today"), num(lifetime));
            row(spannableStringBuilder, L.t("row_state"), L.t("state_off"));
            if (string != null) {
                hdr(spannableStringBuilder, L.t("hdr_best_hash"));
                mono(spannableStringBuilder, string);
            }
        } else {
            double d = Stats.hashrate;
            double d2 = Stats.netDiff;
            long currentTimeMillis = System.currentTimeMillis();
            hdr(spannableStringBuilder, L.t("hdr_rate"));
            big(spannableStringBuilder, L.t("metric_current_rate"), rate(d));
            String t2 = L.t("active_cores_fmt", Integer.valueOf(Stats.activeThreads));
            if (Stats.tuneMode != 0) {
                t2 = t2 + " · " + L.t("calibrating") + " " + L.t(Stats.tuneMode == 1 ? "speed_word" : "eco_word");
            }
            row(spannableStringBuilder, L.t("row_cores"), t2);
            if (longBitsToDouble2 > 0.0d) {
                big(spannableStringBuilder, L.t("metric_peak"), rate(longBitsToDouble2));
            }
            hdr(spannableStringBuilder, L.t("hdr_status"));
            rowC(spannableStringBuilder, L.t("row_state"), Stats.pauseReason != null ? L.t("paused_fmt", L.t(Stats.pauseReason)) : L.tv(Stats.status, Stats.statusArgs), Stats.pauseReason != null ? ACCENT : INK);
            row(spannableStringBuilder, L.t("row_uptime"), span(currentTimeMillis - Stats.startedAt));
            if (Stats.blockHeight > 0) {
                row(spannableStringBuilder, L.t("row_block"), "#" + String.format(Locale.US, "%,d", Long.valueOf(Stats.blockHeight)));
            }
            if (Hasher.testState == 1) {
                str = L.t("engine_testing");
            } else if (Hasher.NATIVE) {
                StringBuilder sb = new StringBuilder();
                int i6 = Stats.laneThreads[1].get();
                int i7 = Stats.laneThreads[2].get();
                int i8 = Stats.laneThreads[3].get();
                if (i8 > 0) {
                    sb.append(L.t("lane3_fmt", Integer.valueOf(i8)));
                }
                if (i7 > 0) {
                    if (sb.length() > 0) {
                        sb.append(", ");
                    }
                    sb.append(L.t("lane2_fmt", Integer.valueOf(i7)));
                }
                if (i6 > 0) {
                    if (sb.length() > 0) {
                        sb.append(", ");
                    }
                    sb.append(L.t("lane1_fmt", Integer.valueOf(i6)));
                }
                str = sb.length() > 0 ? L.t("engine_sha") + " (" + ((Object) sb) + " " + L.t("cores_word") + ")" : L.t("engine_sha");
            } else {
                str = L.t("engine_java");
            }
            row(spannableStringBuilder, L.t("row_engine"), str);
            boolean z2 = Stats.payout != null && Stats.payout.parsed && Stats.payout.toUser > 0;
            String t3 = L.t("row_reward_target");
            String payoutText = payoutText(Stats.payout);
            if (z2) {
                i = GOOD;
            } else {
                i = Stats.payout == null ? MUTED : BAD;
            }
            rowC(spannableStringBuilder, t3, payoutText, i);
            hdr(spannableStringBuilder, L.t("hdr_lottery"));
            big(spannableStringBuilder, L.t("metric_closest"), bits(longBitsToDouble, d2));
            if (longBitsToDouble > 0.0d && d2 > 0.0d) {
                muted(spannableStringBuilder, L.t("bits_hint"));
            }
            row(spannableStringBuilder, L.t("row_attempts_total"), num(lifetime));
            row(spannableStringBuilder, L.t("row_attempts_run"), String.format(Locale.US, "%,d", Long.valueOf(Stats.hashes.get())));
            String t4 = L.t("shares_fmt", Integer.valueOf(Stats.accepted.get()), Integer.valueOf(Stats.rejected.get()));
            if (Stats.lastShareAt > 0) {
                long ago = currentTimeMillis - Stats.lastShareAt;
                t4 = t4 + (ago < 60000 ? L.t("shares_last_now") : L.t("shares_last_fmt", span(ago)));
            }
            row(spannableStringBuilder, L.t("row_shares"), t4);
            hdr(spannableStringBuilder, L.t("hdr_net_device"));
            if (Stats.powerMw > 0.0d) {
                String format = String.format(Locale.US, "%.0f mW", Double.valueOf(Stats.powerMw));
                if (d > 0.0d) {
                    format = format + L.t("eff_fmt", String.format(Locale.US, "%.2f", Double.valueOf((d / 1000000.0d) / (Stats.powerMw / 1000.0d))));
                }
                muted(spannableStringBuilder, L.t("power_fmt", format));
            }
            muted(spannableStringBuilder, L.t("pool_net_fmt", num(Stats.poolDiff), num(d2)));
            if (d > 0.0d && d2 > 0.0d) {
                muted(spannableStringBuilder, L.t("avg_block_fmt", num(((4.294967296E9d * d2) / d) / 3.15576E7d)));
            }
            muted(spannableStringBuilder, L.t("battery_temp_fmt", String.format(Locale.US, "%.1f", Double.valueOf(Stats.batteryTemp))));
            if (string != null) {
                hdr(spannableStringBuilder, L.t("hdr_best_hash"));
                mono(spannableStringBuilder, string);
            }
        }
        this.stats.setText(spannableStringBuilder);
    }

    static void ap(SpannableStringBuilder spannableStringBuilder, String str, Object... objArr) {
        int length = spannableStringBuilder.length();
        spannableStringBuilder.append((CharSequence) str);
        for (Object obj : objArr) {
            spannableStringBuilder.setSpan(obj, length, spannableStringBuilder.length(), 33);
        }
    }

    static void hdr(SpannableStringBuilder spannableStringBuilder, String str) {
        if (spannableStringBuilder.length() > 0) {
            spannableStringBuilder.append("\n");
        }
        ap(spannableStringBuilder, str + "\n", new ForegroundColorSpan(ACCENT), new StyleSpan(1), new RelativeSizeSpan(0.8f));
    }

    static void big(SpannableStringBuilder spannableStringBuilder, String str, String str2) {
        ap(spannableStringBuilder, str + "\n", new ForegroundColorSpan(MUTED), new RelativeSizeSpan(0.8f));
        ap(spannableStringBuilder, str2 + "\n", new ForegroundColorSpan(INK), new StyleSpan(1), new RelativeSizeSpan(1.4f));
    }

    static void row(SpannableStringBuilder spannableStringBuilder, String str, String str2) {
        rowC(spannableStringBuilder, str, str2, INK);
    }

    static void rowC(SpannableStringBuilder spannableStringBuilder, String str, String str2, int i) {
        ap(spannableStringBuilder, str + ": ", new ForegroundColorSpan(MUTED));
        ap(spannableStringBuilder, str2 + "\n", new ForegroundColorSpan(i));
    }

    static void muted(SpannableStringBuilder spannableStringBuilder, String str) {
        ap(spannableStringBuilder, str + "\n", new ForegroundColorSpan(MUTED), new RelativeSizeSpan(0.85f));
    }

    static void mono(SpannableStringBuilder spannableStringBuilder, String str) {
        ap(spannableStringBuilder, str + "\n", new ForegroundColorSpan(MUTED), new RelativeSizeSpan(0.85f), new TypefaceSpan("monospace"));
    }

    static String payoutText(Payout payout) {
        if (payout == null) {
            return L.t("payout_waiting");
        }
        if (!payout.parsed) {
            return L.t("payout_unverifiable");
        }
        if (payout.toUser == 0) {
            return L.t("payout_not_you");
        }
        double share = payout.share() * 100.0d;
        String t = L.t("payout_amount_fmt", share > 99.995d ? "100%" : String.format(Locale.US, "%.2f%%", Double.valueOf(share)), String.format(Locale.US, "%.4f", Double.valueOf(payout.toUser / 1.0E8d)));
        String format = String.format(Locale.US, "%.0f", Double.valueOf(Stats.minShare * 100.0d));
        if (!payout.meets(Stats.minShare)) {
            return L.t("payout_below_fmt", t, format);
        }
        // at 100% the minimum adds nothing, so the line stays short
        return share > 99.995d ? L.t("payout_verified_full_fmt", t) : L.t("payout_verified_fmt", t, format);
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static String rate(double d) {
        return d >= 1000000.0d ? String.format(Locale.US, "%.2f MH/s", Double.valueOf(d / 1000000.0d)) : d >= 1000.0d ? String.format(Locale.US, "%.1f kH/s", Double.valueOf(d / 1000.0d)) : String.format(Locale.US, "%.0f H/s", Double.valueOf(d));
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static String bits(double d, double d2) {
        if (d <= 0.0d) {
            return "-";
        }
        String a = String.format(Locale.US, "%.1f", Double.valueOf(32.0d + (Math.log(d) / Math.log(2.0d))));
        return d2 > 0.0d ? L.t("bits_pair_fmt", a, String.format(Locale.US, "%.1f", Double.valueOf(32.0d + (Math.log(d2) / Math.log(2.0d))))) : L.t("bits_fmt", a);
    }

    static String span(long j) {
        long max = Math.max(0L, j) / 60000;
        long j2 = max / 60;
        long j3 = j2 / 24;
        return j3 > 0 ? L.t("span_dh", Long.valueOf(j3), Long.valueOf(j2 % 24)) : j2 > 0 ? L.t("span_hm", Long.valueOf(j2), Long.valueOf(max % 60)) : L.t("span_m", Long.valueOf(max));
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static String num(double d) {
        return d == 0.0d ? "-" : d >= 1.0E12d ? String.format(Locale.US, "%.2fT", Double.valueOf(d / 1.0E12d)) : d >= 1.0E9d ? String.format(Locale.US, "%.2fB", Double.valueOf(d / 1.0E9d)) : d >= 1000000.0d ? String.format(Locale.US, "%.2fM", Double.valueOf(d / 1000000.0d)) : d >= 100.0d ? String.format(Locale.US, "%,.0f", Double.valueOf(d)) : String.format(Locale.US, "%.4f", Double.valueOf(d));
    }

    private void fitTop(Button button) {
        button.setSingleLine(true);
        button.setAutoSizeTextTypeUniformWithConfiguration(9, 15, 1, 2);
    }

    private int dp(int i) {
        return (int) ((i * getResources().getDisplayMetrics().density) + 0.5f);
    }

    private String appVersion() {
        try {
            return "v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private TextView text(String str, int i, boolean z) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(i);
        textView.setTextDirection(L.rtl() ? 4 : 3);
        textView.setGravity(8388611);
        if (z) {
            textView.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return textView;
    }

    private TextView label(String str) {
        TextView text = text(str, 14, true);
        text.setPadding(0, dp(16), 0, dp(2));
        return text;
    }

    private EditText edit(String str, int i) {
        EditText editText = new EditText(this);
        editText.setInputType(i);
        editText.setSingleLine(true);
        editText.setText(str);
        editText.setTextDirection(3);
        editText.setGravity(3);
        editText.setTextSize(15.0f);
        return editText;
    }
}
