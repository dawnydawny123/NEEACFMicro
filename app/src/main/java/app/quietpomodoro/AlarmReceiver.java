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
    // The service keeps the app alive while the pattern plays. Only without it does this alarm have to wait, and then
    // briefly: the next alarm is not delivered before this one is finished.
    PendingResult hold = goAsync();
    Handler h = new Handler(Looper.getMainLooper());
    h.postDelayed(hold::finish, TimerService.on ? 50 : Math.min(4_000, ms + 300));
    h.postDelayed(() -> { if (awake.isHeld()) awake.release(); }, Math.min(9_500, ms + 300));
  }
}
