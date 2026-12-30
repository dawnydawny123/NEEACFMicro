package app.quietpomodoro;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Runs while a timer runs. It does nothing by itself: it tells Android not to freeze or stop the app in the middle. */
public class TimerService extends Service {
  static volatile boolean on;
  private static volatile Notification line;
  private static TimerService me;
  private static int last;

  static boolean show(Context c, Notification n) {
    line = n;
    try { c.startForegroundService(new Intent(c, TimerService.class)); return true; }
    catch (IllegalStateException | SecurityException e) { android.util.Log.w("Quiet", "service not allowed now", e); return false; } // the alarms work without it
  }
  /** Ends the service, but never ahead of a start that Android has yet to deliver: that would crash the app. */
  static void hide() {
    line = null;
    new Handler(Looper.getMainLooper()).post(() -> { if (me != null && line == null) me.stopSelf(last); });
  }

  @Override public int onStartCommand(Intent i, int flags, int id) {
    me = this;
    last = id;
    Notification n = line;
    if (n == null) { Alarms.arm(this); n = line; } // brought back by Android after a stop
    if (n == null) n = Alarms.plain(this);
    try {
      if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); else startForeground(1, n);
      on = true;
    } catch (IllegalStateException | SecurityException e) { android.util.Log.w("Quiet", "service stays in the background", e); }
    if (line == null) stopSelf(id);
    return START_STICKY;
  }
  @Override public void onDestroy() { on = false; me = null; }
  @Override public IBinder onBind(Intent i) { return null; }
}
