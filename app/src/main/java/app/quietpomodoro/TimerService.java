package app.quietpomodoro;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Runs while a timer runs. It does nothing by itself: it tells Android not to freeze or stop the app in the middle. */
public class TimerService extends Service {
  static volatile boolean on;
  private static volatile Notification line;

  static boolean show(Context c, Notification n) {
    line = n;
    try { c.startForegroundService(new Intent(c, TimerService.class)); return true; }
    catch (IllegalStateException | SecurityException e) { android.util.Log.w("Quiet", "service not allowed now", e); return false; } // the alarms work without it
  }
  static void hide(Context c) { line = null; c.stopService(new Intent(c, TimerService.class)); }

  @Override public int onStartCommand(Intent i, int flags, int id) {
    Notification n = line;
    if (n == null) { Alarms.arm(this); n = line; } // brought back by Android after a stop
    if (n == null) n = Alarms.plain(this);
    try {
      if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); else startForeground(1, n);
      on = true;
    } catch (IllegalStateException | SecurityException e) { android.util.Log.w("Quiet", "service stays in the background", e); }
    if (line == null) stopSelf();
    return START_STICKY;
  }
  @Override public void onDestroy() { on = false; }
  @Override public IBinder onBind(Intent i) { return null; }
}
