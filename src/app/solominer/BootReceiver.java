package app.solominer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Resumes mining after a reboot or an app update, if it was on. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (c.getSharedPreferences("miner", 0).getBoolean("enabled", false)) {
            try {
                c.startForegroundService(new Intent(c, MinerService.class));
            } catch (Exception ignored) { }
        }
    }
}
