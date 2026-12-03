package app.solominer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Home-screen widget: state, attempt counters and a 24-hour activity chart. */
public class StatusWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { refresh(c); }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) { refresh(c); }

    static void refresh(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            ComponentName name = new ComponentName(c, StatusWidget.class);
            if (m.getAppWidgetIds(name).length == 0) return;
            SharedPreferences p = c.getSharedPreferences("miner", 0);
            L.load(p);
            boolean on = Stats.running;
            long life = on ? Stats.lifetime() : p.getLong("lifetimeHashes", 0);
            double best = on ? Stats.bestEver : Double.longBitsToDouble(p.getLong("bestEver", 0));

            String status = !on ? L.t("w_off") : Stats.pauseReason != null ? L.t("w_paused") + L.t(Stats.pauseReason)
                : Stats.status.length() > 0 ? L.tv(Stats.status, Stats.statusArgs) : L.t("w_starting");
            if (p.getBoolean("blockFound", false)) status = L.t("w_block");
            String detail = L.t("w_closest") + MainActivity.bits(best, on ? Stats.netDiff : 0);
            if (on && Stats.blockHeight > 0) detail += L.t("w_block_num") + String.format(java.util.Locale.US, "%,d", Stats.blockHeight);
            if (on) detail += "\nShares: " + Stats.accepted.get() + L.t("w_this_run") + MainActivity.num(Stats.hashes.get()) + L.t("w_attempts");

            long[][] h = History.last24(p);
            long activeSec = 0, dayHashes = 0;
            for (long[] v : h) { dayHashes += v[0]; activeSec += v[1]; }

            RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget);
            rv.setTextViewText(R.id.w_status, status);
            rv.setTextViewText(R.id.w_rate, on && Stats.pauseReason == null ? MainActivity.rate(Stats.hashrate) : "");
            rv.setTextViewText(R.id.w_attempts, MainActivity.num(life) + L.t("w_attempts"));
            rv.setTextViewText(R.id.w_detail, detail);
            rv.setTextViewText(R.id.w_active, L.t("w_active_fmt",
                String.format(Locale.US, "%.1f", activeSec / 3600.0), MainActivity.num(dayHashes)));
            rv.setTextViewText(R.id.w_updated, L.t("w_updated") + new SimpleDateFormat("HH:mm", Locale.US).format(new Date()));
            // chart axis labels and accessibility descriptions follow the current language too
            rv.setTextViewText(R.id.w_axis_24h, L.t("w_axis_24h"));
            rv.setTextViewText(R.id.w_axis_now1, L.t("w_axis_now"));
            rv.setTextViewText(R.id.w_axis_1h, L.t("w_axis_1h"));
            rv.setTextViewText(R.id.w_axis_now2, L.t("w_axis_now"));
            rv.setContentDescription(R.id.w_chart, L.t("w_chart_desc"));
            rv.setContentDescription(R.id.w_rate_chart, L.t("w_rate_chart_desc"));
            rv.setImageViewBitmap(R.id.w_chart, chart(h, c.getResources().getDisplayMetrics().density));
            double[] rates = History.lastHour(p);
            double sum = 0, peak = 0;
            int worked = 0;
            for (double v : rates) { if (v > 0) { sum += v; worked++; } peak = Math.max(peak, v); }
            rv.setTextViewText(R.id.w_rate_line, worked == 0 ? L.t("w_rate_none")
                : L.t("w_rate_avg") + MainActivity.rate(sum / worked) + L.t("w_rate_peak") + MainActivity.rate(peak));
            rv.setImageViewBitmap(R.id.w_rate_chart, rateChart(rates, c.getResources().getDisplayMetrics().density));
            rv.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
            m.updateAppWidget(name, rv);
        } catch (Exception ignored) {
            // a widget refresh must never disturb mining
        }
    }

    /** Mining rate per minute over the last hour as a line, oldest on the left; idle minutes sit on the baseline. */
    static Bitmap rateChart(double[] rates, float density) {
        float d = Math.max(1f, Math.min(density, 3f));
        int w = (int) (288 * d), ht = (int) (48 * d);
        Bitmap bmp = Bitmap.createBitmap(w, ht, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float base = ht - d, pad = 2 * d;
        paint.setColor(0x40FFFFFF);
        cv.drawRect(0, base, w, ht, paint); // baseline
        double max = 1;
        for (double v : rates) max = Math.max(max, v);
        Path line = new Path();
        for (int i = 0; i < rates.length; i++) {
            float x = pad + (w - 2 * pad) * i / (rates.length - 1);
            float y = base - (float) (rates[i] / max) * (base - 2 * pad);
            if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
        }
        paint.setColor(0xFFF7931A);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * d);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        cv.drawPath(line, paint);
        return bmp;
    }

    /** Attempts per hour as bars, oldest on the left; hours with no activity show only the baseline. */
    static Bitmap chart(long[][] h, float density) {
        float d = Math.max(1f, Math.min(density, 3f));
        int w = (int) (288 * d), ht = (int) (56 * d);
        Bitmap bmp = Bitmap.createBitmap(w, ht, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        long max = 1;
        for (long[] v : h) max = Math.max(max, v[0]);
        float slot = w / 24f, gap = 2 * d, base = ht - d, r = 2 * d;
        paint.setColor(0x40FFFFFF);
        cv.drawRect(0, base, w, ht, paint); // baseline
        for (int i = 0; i < 24; i++) {
            if (h[i][0] <= 0) continue;
            float bar = Math.max(3 * d, (base - 2 * d) * h[i][0] / max);
            float left = i * slot + gap / 2, right = (i + 1) * slot - gap / 2;
            paint.setColor(i == 23 ? 0xFFFFC266 : 0xFFF7931A); // the hour still in progress is lighter
            cv.drawRoundRect(new RectF(left, base - bar, right, base + r), r, r, paint);
        }
        return bmp;
    }
}
