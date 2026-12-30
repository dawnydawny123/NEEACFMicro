package app.quietpomodoro;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Keeps the list of upcoming switches and sets one exact alarm at a time. */
final class Alarms {
  static final String FIRE = "app.quietpomodoro.FIRE", PAUSE = "app.quietpomodoro.PAUSE";
  private static final String CHANNEL = "timer";

  private Alarms() {}

  private static SharedPreferences store(Context c) { return c.getSharedPreferences("alarms", Context.MODE_PRIVATE); }

  /** The page sends this after every start, pause, skip, reset and change of settings. */
  static synchronized void setPlan(Context c, String plan) {
    SharedPreferences p = store(c);
    long t = p.getLong("t", 0), now = System.currentTimeMillis();
    // The page can get here a moment before the alarm for the same switch: never lose that buzz.
    if (t > 0 && t <= now && now - t < 60_000) fire(c, t, p.getString("pattern", "[]"), p.getInt("strength", 110));
    p.edit().putString("plan", plan).commit();
    arm(c);
  }

  /** Pause button on the notification. The page reads the time when it is opened again. */
  static synchronized void pause(Context c) {
    store(c).edit().putString("plan", "{}").putLong("paused", System.currentTimeMillis()).commit();
    arm(c);
  }

  static synchronized long takePause(Context c) {
    long t = store(c).getLong("paused", 0);
    if (t > 0) store(c).edit().putLong("paused", 0).commit();
    return t;
  }

  static synchronized void arm(Context c) {
    SharedPreferences p = store(c);
    AlarmManager am = c.getSystemService(AlarmManager.class);
    NotificationManager nm = c.getSystemService(NotificationManager.class);
    try {
      JSONObject plan = new JSONObject(p.getString("plan", "{}"));
      JSONArray list = plan.optJSONArray("list");
      String label = plan.optString("now", "");
      int strength = plan.optInt("strength", 110);
      long now = System.currentTimeMillis();
      JSONObject next = null, shown = null;
      for (int i = 0; list != null && i < list.length(); i++) {
        JSONObject o = list.getJSONObject(i);
        boolean named = !o.optString("title").isEmpty(); // a one minute warning has no name
        if (o.getLong("t") <= now) { if (named) label = o.getString("title"); continue; }
        if (next == null) next = o;
        if (named) { shown = o; break; }
      }
      if (next == null) {
        am.cancel(pending(c, 0, "", 0));
        p.edit().putLong("t", 0).commit();
        if (list != null && list.length() > 0) note(c, nm, label, null); else nm.cancel(1);
        return;
      }
      long t = next.getLong("t");
      String pattern = next.getJSONArray("pattern").toString();
      p.edit().putLong("t", t).putString("pattern", pattern).putInt("strength", strength).commit();
      PendingIntent fire = pending(c, t, pattern, strength);
      // An alarm clock entry is the one kind that Android always runs on time, also in deep sleep.
      if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setAlarmClock(new AlarmManager.AlarmClockInfo(t, open(c)), fire);
      else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, fire);
      note(c, nm, label, shown);
    } catch (JSONException e) { throw new IllegalStateException("bad plan", e); }
  }

  /** Buzzes once for the switch at time t, whoever gets there first. Returns how long the buzz lasts. */
  static synchronized long fire(Context c, long t, String pattern, int strength) {
    SharedPreferences p = store(c);
    if (t == 0 || p.getLong("fired", 0) == t) return 9_000; // the other caller's buzz may still be running
    p.edit().putLong("fired", t).commit();
    return buzz(c, pattern, strength);
  }

  /** pattern: buzz, pause, buzz ... in ms. strength: 1 to 255. */
  static long buzz(Context c, String pattern, int strength) {
    try {
      JSONArray a = new JSONArray(pattern);
      if (a.length() == 0) return 0;
      long[] times = new long[a.length() + 1];
      int[] power = new int[times.length];
      long sum = 0;
      for (int i = 0; i < a.length(); i++) { times[i + 1] = a.getLong(i); power[i + 1] = i % 2 == 0 ? Math.max(1, Math.min(255, strength)) : 0; sum += times[i + 1]; }
      Log.i("QuietBuzz", "buzz " + pattern + " strength " + strength);
      Vibrator v = c.getSystemService(Vibrator.class);
      // Alarm use: allowed from the background, in Silent mode and in Battery Saver.
      v.vibrate(v.hasAmplitudeControl() ? VibrationEffect.createWaveform(times, power, -1) : VibrationEffect.createWaveform(times, -1),
          new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
      return sum;
    } catch (JSONException e) { throw new IllegalStateException("bad pattern", e); }
  }

  private static PendingIntent pending(Context c, long t, String pattern, int strength) {
    Intent i = new Intent(c, AlarmReceiver.class).setAction(FIRE).putExtra("t", t).putExtra("pattern", pattern).putExtra("strength", strength);
    return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
  }

  private static PendingIntent open(Context c) {
    return PendingIntent.getActivity(c, 2, new Intent(c, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
  }

  /** A silent line on the lock screen with the time left. The buzz never depends on it. */
  private static void note(Context c, NotificationManager nm, String label, JSONObject next) throws JSONException {
    NotificationChannel ch = new NotificationChannel(CHANNEL, "Timer", NotificationManager.IMPORTANCE_LOW);
    ch.enableVibration(false);
    ch.setSound(null, null);
    nm.createNotificationChannel(ch);
    Notification.Builder n = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setColor(c.getColor(R.color.ground))
        .setContentTitle(label).setContentIntent(open(c)).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC);
    if (next != null) n.setContentText(next.getString("title") + " next").setOngoing(true).setShowWhen(true).setWhen(next.getLong("t")).setUsesChronometer(true).setChronometerCountDown(true)
        .addAction(new Notification.Action.Builder(null, "Pause", PendingIntent.getBroadcast(c, 3, new Intent(c, AlarmReceiver.class).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE)).build());
    else n.setContentText("Open the app to start").setAutoCancel(true);
    nm.notify(1, n.build());
  }
}
