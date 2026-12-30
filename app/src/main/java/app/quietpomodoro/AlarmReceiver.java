package app.quietpomodoro;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

/** Woken by the phone at each switch, even with the screen off or the app closed. */
public class AlarmReceiver extends BroadcastReceiver {
  @Override public void onReceive(Context c, Intent i) {
    if (Alarms.PAUSE.equals(i.getAction())) { Alarms.pause(c); return; }
    if (!Alarms.FIRE.equals(i.getAction())) { Alarms.arm(c); return; }
    PowerManager.WakeLock awake = c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "quiet:buzz");
    awake.acquire(10_000);
    long ms = Alarms.fire(c, i.getLongExtra("t", 0), Alarms.parse(i.getStringExtra("item")), String.valueOf(i.getStringExtra("from")));
    Alarms.arm(c);
    PendingResult hold = goAsync(); // stay alive until the pattern has finished, or the phone cuts it short
    new Handler(Looper.getMainLooper()).postDelayed(() -> { if (awake.isHeld()) awake.release(); hold.finish(); }, Math.min(9_000, ms + 300));
  }
}
