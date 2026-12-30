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
    @JavascriptInterface public void vibrate(String pattern, int strength) { Alarms.buzz(getApplicationContext(), pattern, strength); }
    /** When the timer was paused from the notification, or 0. */
    @JavascriptInterface public String paused() { return String.valueOf(Alarms.takePause(getApplicationContext())); }
    @JavascriptInterface public void tint(int ground, int paper) { runOnUiThread(() -> { if (!isDestroyed()) paint(ground, paper); }); }
  }
}
