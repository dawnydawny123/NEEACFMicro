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
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Keeps the list of coming switches and sets the next one in the phone's alarm clock.
 *
 * Rules that keep a buzz from getting lost:
 * 1. Every switch has a PendingIntent of its own (its time is part of the address). Setting the next switch can never
 *    change or cancel one that is just being delivered.
 * 2. A switch only counts as done once the vibrator was started for it, and never before its time.
 * 3. Three triggers for each switch, and the first one to arrive buzzes: a timer inside the app (exact, while the phone is
 *    awake), the alarm clock (wakes the phone; Android moves it when set less than 5 seconds ahead), and a second alarm
 *    2 seconds later.
 */
final class Alarms {
  static final String FIRE = "app.quietpomodoro.FIRE", PAUSE = "app.quietpomodoro.PAUSE";
  private static final String CHANNEL = "timer";
  private static final long BACKUP = 2_000;
  private static final Handler main = new Handler(Looper.getMainLooper());
  private static Runnable inside;

  private Alarms() {}

  static SharedPreferences store(Context c) { return c.getSharedPreferences("alarms", Context.MODE_PRIVATE); }

  /** The page sends this after every start, pause, skip, reset, switch and change of settings. */
  static synchronized void setPlan(Context c, String plan) {
    SharedPreferences p = store(c);
    long t = p.getLong("t", 0), now = System.currentTimeMillis();
    boolean due = t > 0 && t <= now && now - t < 60_000 && p.getLong("fired", 0) < t;
    p.edit().putString("plan", plan).commit();
    if (due) {
      // The page noticed the switch a moment before the alarm arrived. The alarm is on its way: leave it alone, and
      // step in only if it has not come after a second.
      JSONObject item = parse(p.getString("item", "{}"));
      main.postDelayed(() -> { fire(c, t, item, "app"); arm(c); }, 1_000);
    }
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

  /** Sets the alarm for the first switch that is still to come. */
  static synchronized void arm(Context c) {
    SharedPreferences p = store(c);
    AlarmManager am = c.getSystemService(AlarmManager.class);
    NotificationManager nm = c.getSystemService(NotificationManager.class);
    try {
      JSONObject plan = new JSONObject(p.getString("plan", "{}"));
      JSONArray list = plan.optJSONArray("list");
      String label = plan.optString("now", "");
      long now = System.currentTimeMillis(), before = p.getLong("t", 0);
      JSONObject next = null, shown = null;
      for (int i = 0; list != null && i < list.length(); i++) {
        JSONObject o = list.getJSONObject(i);
        boolean named = !o.optString("title").isEmpty(); // a one minute warning has no name
        if (o.getLong("t") <= now) { if (named) label = o.getString("title"); continue; }
        if (next == null) next = o.put("strength", plan.optInt("strength", 160));
        if (named) { shown = o; break; }
      }
      long t = next == null ? 0 : next.getLong("t");
      if (before > now && before != t) for (int n = 0; n < 2; n++) am.cancel(pending(c, before, new JSONObject(), n)); // moved or paused
      p.edit().putLong("t", t).putString("item", next == null ? "{}" : next.toString()).commit();
      if (inside != null) main.removeCallbacks(inside);
      PendingIntent v1 = PendingIntent.getBroadcast(c, 1, new Intent(c, AlarmReceiver.class).setAction(FIRE), PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
      if (v1 != null) { am.cancel(v1); v1.cancel(); } // left over from version 1.0
      if (next == null) {
        TimerService.hide();
        if (list != null && list.length() > 0) note(c, nm, label, null); else nm.cancel(2);
        return;
      }
      JSONObject item = next;
      main.postDelayed(inside = () -> { if (System.currentTimeMillis() >= t) fire(c, t, item, "inside"); arm(c); }, t - now + 5);
      boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
      // An alarm clock entry is the one kind that Android always runs on time, also in deep sleep.
      boolean leave = before == t && t - now < 6_000 && PendingIntent.getBroadcast(c, 1, address(c, t, 0), PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE) != null; // setting it again would make it late
      if (exact && !leave) am.setAlarmClock(new AlarmManager.AlarmClockInfo(t, open(c)), pending(c, t, next, 0));
      else if (!exact) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pending(c, t, next, 0));
      if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t + BACKUP, pending(c, t, next, 1));
      note(c, nm, label, shown);
    } catch (JSONException e) { throw new IllegalStateException("bad plan", e); }
  }

  /** Buzzes for the switch at time t unless that was done already. Returns how long the phone has to stay awake for it. */
  static synchronized long fire(Context c, long t, JSONObject item, String from) {
    SharedPreferences p = store(c);
    long now = System.currentTimeMillis();
    if (t == 0 || now < t - 1_000 || item.optJSONArray("pattern") == null || p.getLong("fired", 0) >= t) return Math.max(0, p.getLong("until", 0) - now);
    boolean dark = !c.getSystemService(PowerManager.class).isInteractive();
    long ms = buzz(c, item.optJSONArray("pattern"), item.optInt("strength", 160), dark);
    p.edit().putLong("fired", t).putLong("until", now + ms).commit();
    history(p, t, now, item.optString("title"), from, dark);
    return ms;
  }

  /** pattern: buzz, pause, buzz ... in ms. strength: 1 to 255. again: play it a second time after a short wait. */
  static long buzz(Context c, JSONArray a, int strength, boolean again) {
    if (a == null || a.length() == 0) return 0;
    long once = 0;
    for (int i = 0; i < a.length(); i++) once += a.optLong(i);
    int rounds = again && 2 * once + 2_500 <= 8_500 ? 2 : 1, n = a.length() + 1;
    long[] times = new long[n * rounds];
    int[] power = new int[n * rounds];
    long sum = 0;
    for (int r = 0; r < rounds; r++) {
      times[r * n] = r == 0 ? 0 : 2_500;
      for (int i = 0; i < a.length(); i++) { times[r * n + i + 1] = a.optLong(i); power[r * n + i + 1] = i % 2 == 0 ? Math.max(1, Math.min(255, strength)) : 0; }
    }
    for (long x : times) sum += x;
    Log.i("QuietBuzz", "buzz " + a + " strength " + strength + " x" + rounds);
    Vibrator v = c.getSystemService(Vibrator.class);
    // Alarm use: allowed from the background, in Silent mode and in Battery Saver.
    v.vibrate(v.hasAmplitudeControl() ? VibrationEffect.createWaveform(times, power, -1) : VibrationEffect.createWaveform(times, -1),
        new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
    return sum;
  }

  static JSONObject parse(String s) { try { return new JSONObject(s == null ? "{}" : s); } catch (JSONException e) { return new JSONObject(); } }

  /** The last 40 buzzes, newest first, for the list in the app. */
  private static void history(SharedPreferences p, long due, long at, String title, String from, boolean dark) {
    try {
      JSONArray old = new JSONArray(p.getString("history", "[]")), all = new JSONArray();
      all.put(new JSONObject().put("due", due).put("late", at - due).put("title", title).put("from", from).put("dark", dark));
      for (int i = 0; i < Math.min(39, old.length()); i++) all.put(old.get(i));
      p.edit().putString("history", all.toString()).commit();
      Log.i("QuietFire", due + " late " + (at - due) + " from " + from + (dark ? " dark" : " lit"));
    } catch (JSONException e) { p.edit().remove("history").commit(); }
  }

  private static Intent address(Context c, long t, int which) {
    return new Intent(c, AlarmReceiver.class).setAction(FIRE).setData(Uri.parse("quiet:" + t + "/" + which)).addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
  }

  private static PendingIntent pending(Context c, long t, JSONObject item, int which) {
    Intent i = address(c, t, which).putExtra("t", t).putExtra("item", item.toString()).putExtra("from", which == 0 ? "alarm" : "backup");
    return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
  }

  private static PendingIntent open(Context c) {
    return PendingIntent.getActivity(c, 2, new Intent(c, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
  }

  static Notification plain(Context c) {
    c.getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL, "Timer", NotificationManager.IMPORTANCE_LOW));
    return new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle("Quiet pomodoro").build();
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
    if (next == null) nm.notify(2, n.build());
    else { nm.cancel(2); if (!TimerService.show(c, n.build())) nm.notify(1, n.build()); }
  }
}
