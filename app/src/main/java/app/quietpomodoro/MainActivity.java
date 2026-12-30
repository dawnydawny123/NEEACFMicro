package app.quietpomodoro;

import android.Manifest;
import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.LinearLayout;

/** Shows the pomodoro page and hands every upcoming switch to the phone's own alarm clock. */
public class MainActivity extends Activity {
  private WebView web;
  private View top, bottom;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
    web = new WebView(this);
    web.setBackgroundColor(getColor(R.color.ground));
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setDomStorageEnabled(true);
    web.addJavascriptInterface(new Bridge(), "QuietApp");
    // Colored strips behind the status bar and the navigation bar, with the page between them.
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.addView(top = new View(this), new LinearLayout.LayoutParams(-1, 0));
    root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
    root.addView(bottom = new View(this), new LinearLayout.LayoutParams(-1, 0));
    if (Build.VERSION.SDK_INT >= 30) {
      getWindow().setDecorFitsSystemWindows(false);
      root.setOnApplyWindowInsetsListener((v, in) -> {
        android.graphics.Insets s = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        top.getLayoutParams().height = s.top;
        bottom.getLayoutParams().height = s.bottom;
        v.setPadding(s.left, 0, s.right, 0);
        v.requestLayout();
        return WindowInsets.CONSUMED;
      });
    }
    setContentView(root);
    web.loadUrl("file:///android_asset/index.html");
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
  }

  // Out of sight the page sleeps. The phone's alarms do all the work, so the page can't get in their way.
  @Override protected void onStart() { super.onStart(); web.resumeTimers(); web.onResume(); }
  @Override protected void onStop() { web.onPause(); web.pauseTimers(); super.onStop(); }

  @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

  private void paint(int ground, int paper) {
    top.setBackgroundColor(ground);
    bottom.setBackgroundColor(paper);
    getWindow().setStatusBarColor(ground);
    getWindow().setNavigationBarColor(paper);
    if (Build.VERSION.SDK_INT >= 30) {
      int light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
      getWindow().getInsetsController().setSystemBarsAppearance(Color.luminance(paper) > .5f ? light : 0, light | WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
    }
  }

  private class Bridge {
    @JavascriptInterface public void schedule(String plan) { Alarms.setPlan(getApplicationContext(), plan); }
    @JavascriptInterface public void vibrate(String pattern, int strength) { try { Alarms.buzz(getApplicationContext(), new org.json.JSONArray(pattern), strength, false); } catch (org.json.JSONException e) { throw new IllegalArgumentException(e); } }
    /** Written to the phone at once, so nothing is lost if Android closes the app a second later. */
    @JavascriptInterface public void save(String state) { Alarms.store(getApplicationContext()).edit().putString("state", state).commit(); }
    @JavascriptInterface public String load() { return Alarms.store(getApplicationContext()).getString("state", ""); }
    @JavascriptInterface public String history() { return Alarms.store(getApplicationContext()).getString("history", "[]"); }
    /** Asks once to be left out of battery saving, which some phones use to stop apps. */
    @JavascriptInterface public void keepRunning() {
      android.content.SharedPreferences p = Alarms.store(getApplicationContext());
      if (p.getBoolean("asked", false) || getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) return;
      p.edit().putBoolean("asked", true).commit();
      try { startActivity(new android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:" + getPackageName()))); }
      catch (android.content.ActivityNotFoundException e) { android.util.Log.w("Quiet", "no battery setting on this phone"); }
    }
    /** When the timer was paused from the notification, or 0. */
    @JavascriptInterface public String paused() { return String.valueOf(Alarms.takePause(getApplicationContext())); }
    @JavascriptInterface public void tint(int ground, int paper) { runOnUiThread(() -> { if (!isDestroyed()) paint(ground, paper); }); }
  }
}
