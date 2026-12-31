package io.github.cbrambleyprog.kyotoradio;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Html;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Metadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.extractor.metadata.icy.IcyInfo;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** Plays the stream. Android keeps this running while the screen is off or another app is open. */
public class PlayerService extends MediaSessionService {
  // The station's own addresses. If they ever move, change these two lines.
  private static final String STREAM = "https://server.laradio.online:59009/live";
  private static final String TRACK_FEED = "https://server.laradio.online:2199/rpc/facundo_arena/streaminfo.get";
  static final String NAME = "The Kyoto Connection";

  private static PlayerService instance;
  private static int sleepMinutes;
  private static long sleepAt;

  private final Handler handler = new Handler(Looper.getMainLooper());
  private final ExecutorService network = Executors.newSingleThreadExecutor();
  private final Runnable restart = this::restart;
  private final Runnable sleepTick = this::sleepTick;
  private final Runnable feedTick = this::feedTick;
  private ExoPlayer player;
  private MediaSession session;
  private byte[] artwork;
  private boolean wasPaused;
  private boolean streamHasTitles;
  private int failures;

  @Override
  public void onCreate() {
    super.onCreate();
    instance = this;
    artwork = drawIcon();

    DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
        .setUserAgent("KyotoRadio (personal Android player)")
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(8000)
        .setReadTimeoutMs(8000);
    // Never give up on a dropped connection: keep retrying, up to 8 seconds apart.
    DefaultLoadErrorHandlingPolicy keepTrying = new DefaultLoadErrorHandlingPolicy() {
      @Override
      public long getRetryDelayMsFor(LoadErrorInfo info) {
        return Math.min(1000L * info.errorCount, 8000L);
      }

      @Override
      public int getMinimumLoadableRetryCount(int dataType) {
        return Integer.MAX_VALUE;
      }
    };
    AudioAttributes music = new AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build();
    player = new ExoPlayer.Builder(this)
        .setMediaSourceFactory(new DefaultMediaSourceFactory(http).setLoadErrorHandlingPolicy(keepTrying))
        .setAudioAttributes(music, true) // pauses for calls and other apps
        .setHandleAudioBecomingNoisy(true) // pauses when headphones are unplugged
        .setWakeMode(C.WAKE_MODE_NETWORK) // keeps the processor and Wi-Fi awake while playing
        .build();
    player.setMediaItem(station());
    player.addListener(new Player.Listener() {
      @Override
      public void onPlayWhenReadyChanged(boolean play, int reason) {
        if (!play) {
          wasPaused = true;
          handler.removeCallbacks(restart);
          setSleep(0);
        } else if (wasPaused) {
          wasPaused = false;
          restart(); // rejoin the live broadcast, not the old buffer
        }
      }

      @Override
      public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_READY) failures = 0;
        if (state == Player.STATE_ENDED && player.getPlayWhenReady()) retry();
      }

      @Override
      public void onIsPlayingChanged(boolean playing) {
        handler.removeCallbacks(feedTick);
        if (playing) handler.postDelayed(feedTick, 5000);
      }

      @Override
      public void onPlayerError(PlaybackException error) {
        if (player.getPlayWhenReady()) retry();
      }

      @Override
      public void onMetadata(Metadata metadata) {
        for (int i = 0; i < metadata.length(); i++) {
          if (metadata.get(i) instanceof IcyInfo) {
            String title = ((IcyInfo) metadata.get(i)).title;
            if (title != null && !title.trim().isEmpty()) {
              streamHasTitles = true;
              showTrack(title, "");
            }
          }
        }
      }
    });

    PendingIntent open = PendingIntent.getActivity(
        this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    session = new MediaSession.Builder(this, player).setSessionActivity(open).build();
  }

  @Override
  public MediaSession onGetSession(MediaSession.ControllerInfo controller) {
    return session;
  }

  @Override
  public void onDestroy() {
    handler.removeCallbacksAndMessages(null);
    network.shutdownNow();
    session.release();
    player.release();
    instance = null;
    sleepAt = 0;
    sleepMinutes = 0;
    super.onDestroy();
  }

  private void retry() {
    handler.removeCallbacks(restart);
    handler.postDelayed(restart, Math.min(500L << Math.min(failures++, 6), 30000L));
  }

  private void restart() {
    handler.removeCallbacks(restart);
    player.setMediaItem(station());
    player.prepare();
  }

  // ---- What's playing ----

  private MediaItem station() {
    return new MediaItem.Builder().setUri(STREAM).setMediaMetadata(describe(NAME, "Live radio")).build();
  }

  private MediaMetadata describe(String title, String artist) {
    return new MediaMetadata.Builder().setTitle(title).setArtist(artist).setStation(NAME)
        .setArtworkData(artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER).build();
  }

  private void showTrack(String title, String artist) {
    title = clean(title);
    artist = clean(artist);
    int dash = title.indexOf(" - ");
    if (artist.isEmpty() && dash > 0) {
      artist = title.substring(0, dash).trim();
      title = title.substring(dash + 3).trim();
    }
    MediaItem now = player.getCurrentMediaItem();
    if (title.isEmpty() || now == null) return;
    if (title.equals(String.valueOf(now.mediaMetadata.title))
        && artist.equals(String.valueOf(now.mediaMetadata.artist))) return;
    player.replaceMediaItem(0, now.buildUpon().setMediaMetadata(describe(title, artist)).build());
  }

  private static String clean(String s) {
    return Html.fromHtml(s.replace("<", "&lt;"), Html.FROM_HTML_MODE_LEGACY).toString().trim();
  }

  /** Only used if the stream itself doesn't carry track names. */
  private void feedTick() {
    if (streamHasTitles || !player.isPlaying()) return;
    network.execute(() -> {
      try {
        HttpURLConnection c = (HttpURLConnection) new URL(TRACK_FEED).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        String text;
        try (InputStream in = c.getInputStream()) {
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          byte[] block = new byte[8192];
          for (int n; (n = in.read(block)) > 0 && out.size() < 500000; ) out.write(block, 0, n);
          text = out.toString("UTF-8");
        } finally {
          c.disconnect();
        }
        JSONObject info = new JSONObject(text).getJSONArray("data").getJSONObject(0);
        JSONObject track = info.optJSONObject("track");
        String title = track == null ? "" : track.optString("title");
        String artist = track == null ? "" : track.optString("artist");
        boolean whole = title.isEmpty();
        String finalTitle = whole ? info.optString("song") : title;
        String finalArtist = whole ? "" : artist;
        handler.post(() -> {
          if (instance == this && !streamHasTitles) showTrack(finalTitle, finalArtist);
        });
      } catch (Exception ignored) {
        // Try again next time.
      }
    });
    handler.postDelayed(feedTick, 20000);
  }

  private byte[] drawIcon() {
    Bitmap picture = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(picture);
    AdaptiveIconDrawable icon = (AdaptiveIconDrawable) getDrawable(R.drawable.icon);
    for (Drawable layer : new Drawable[] {icon.getBackground(), icon.getForeground()}) {
      layer.setBounds(0, 0, 512, 512);
      layer.draw(canvas);
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    picture.compress(Bitmap.CompressFormat.PNG, 100, out);
    return out.toByteArray();
  }

  // ---- Sleep timer: runs here so that it works with the screen off ----

  static void setSleep(int minutes) {
    if (instance == null) return;
    sleepMinutes = minutes;
    sleepAt = minutes == 0 ? 0 : SystemClock.elapsedRealtime() + minutes * 60000L;
    instance.player.setVolume(1);
    instance.handler.removeCallbacks(instance.sleepTick);
    if (minutes > 0) instance.handler.post(instance.sleepTick);
  }

  static int sleepMinutes() {
    return sleepMinutes;
  }

  static int sleepMinutesLeft() {
    return sleepAt == 0 ? 0 : (int) Math.ceil((sleepAt - SystemClock.elapsedRealtime()) / 60000.0);
  }

  private void sleepTick() {
    long left = sleepAt - SystemClock.elapsedRealtime();
    if (left <= 0) {
      player.pause(); // also clears the timer
      return;
    }
    player.setVolume(Math.min(1f, left / 30000f)); // fade over the last 30 seconds
    handler.postDelayed(sleepTick, left > 31000 ? 1000 : 250);
  }
}
