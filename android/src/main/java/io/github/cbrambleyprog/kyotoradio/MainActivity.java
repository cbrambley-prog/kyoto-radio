package io.github.cbrambleyprog.kyotoradio;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import com.google.common.util.concurrent.ListenableFuture;
import org.json.JSONException;
import org.json.JSONObject;

/** The sunrise screen. The sound itself lives in PlayerService. */
public class MainActivity extends Activity {
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable tick = this::tick;
  private WebView web;
  private SharedPreferences settings;
  private ListenableFuture<MediaController> connecting;
  private MediaController player;
  private boolean playWhenConnected;
  private boolean hasBeenLive;
  private int top;
  private int bottom;

  @Override
  protected void onCreate(Bundle saved) {
    super.onCreate(saved);
    settings = getSharedPreferences("settings", MODE_PRIVATE);
    playWhenConnected = saved == null && settings.getBoolean("auto", false);

    web = new WebView(this);
    web.setBackgroundColor(Color.rgb(0x13, 0x1c, 0x40));
    web.setVerticalScrollBarEnabled(false);
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setTextZoom(100);
    web.addJavascriptInterface(new Bridge(), "Player");
    web.setWebViewClient(new WebViewClient() {
      @Override
      public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        try {
          startActivity(new Intent(Intent.ACTION_VIEW, request.getUrl()));
        } catch (ActivityNotFoundException ignored) {
          // No browser installed.
        }
        return true;
      }

      @Override
      public void onPageFinished(WebView view, String url) {
        showInsets();
        show();
      }
    });
    setContentView(web);
    getWindow().setDecorFitsSystemWindows(false);
    web.setOnApplyWindowInsetsListener((view, all) -> {
      Insets bars = all.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
      float density = getResources().getDisplayMetrics().density;
      top = Math.round(bars.top / density);
      bottom = Math.round(bars.bottom / density);
      showInsets();
      return WindowInsets.CONSUMED;
    });
    web.loadUrl("file:///android_asset/index.html");
  }

  @Override
  protected void onStart() {
    super.onStart();
    ListenableFuture<MediaController> attempt = new MediaController.Builder(
        this, new SessionToken(this, new ComponentName(this, PlayerService.class))).buildAsync();
    connecting = attempt;
    attempt.addListener(() -> {
      if (attempt != connecting) return;
      try {
        player = attempt.get();
      } catch (Exception e) {
        return;
      }
      player.addListener(new Player.Listener() {
        @Override
        public void onEvents(Player p, Player.Events events) {
          show();
        }
      });
      if (playWhenConnected) play();
      show();
    }, getMainExecutor());
    handler.post(tick);
  }

  @Override
  protected void onStop() {
    handler.removeCallbacks(tick);
    MediaController.releaseFuture(connecting); // the music carries on in PlayerService
    connecting = null;
    player = null;
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    web.destroy();
    super.onDestroy();
  }

  private void play() {
    if (player == null) {
      playWhenConnected = true;
      return;
    }
    playWhenConnected = false;
    if (player.getPlayWhenReady()) return;
    hasBeenLive = false;
    player.prepare();
    player.play();
  }

  private void tick() {
    if (PlayerService.sleepMinutes() > 0) show();
    handler.postDelayed(tick, 1000);
  }

  private void showInsets() {
    web.evaluateJavascript("window.insets&&insets(" + top + "," + bottom + ")", null);
  }

  private void show() {
    boolean on = player != null && player.getPlayWhenReady();
    boolean live = player != null && player.isPlaying();
    if (live) hasBeenLive = true;
    String status;
    if (live) status = "Live";
    else if (!on) status = "Tap the sun to listen";
    else if (player.getPlaybackSuppressionReason() != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
      status = "Waiting for another app to finish";
    else status = hasBeenLive ? "Reconnecting…" : "Connecting…";

    String title = "";
    String artist = "";
    if (on) {
      MediaMetadata now = player.getMediaMetadata();
      if (now.title != null && !PlayerService.NAME.contentEquals(now.title)) {
        title = now.title.toString();
        artist = now.artist == null ? "" : now.artist.toString();
      }
    }
    try {
      JSONObject state = new JSONObject().put("on", on).put("live", live).put("status", status)
          .put("title", title).put("artist", artist)
          .put("sleep", PlayerService.sleepMinutes()).put("left", PlayerService.sleepMinutesLeft());
      web.evaluateJavascript("window.update&&update(" + state + ")", null);
    } catch (JSONException impossible) {
      throw new IllegalStateException(impossible);
    }
    int darkIcons = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
    WindowInsetsController bars = getWindow().getInsetsController();
    if (bars != null) bars.setSystemBarsAppearance(on ? darkIcons : 0, darkIcons);
  }

  /** What the page's buttons can do. */
  private class Bridge {
    @JavascriptInterface
    public void toggle() {
      runOnUiThread(() -> {
        if (player != null && player.getPlayWhenReady()) player.pause();
        else play();
      });
    }

    @JavascriptInterface
    public void sleep(int minutes) {
      runOnUiThread(() -> {
        if (minutes > 0) play();
        PlayerService.setSleep(minutes);
        show();
      });
    }

    @JavascriptInterface
    public boolean isAuto() {
      return settings.getBoolean("auto", false);
    }

    @JavascriptInterface
    public void setAuto(boolean on) {
      settings.edit().putBoolean("auto", on).apply();
    }
  }
}
