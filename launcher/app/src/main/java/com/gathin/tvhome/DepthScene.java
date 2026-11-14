package com.gathin.tvhome;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import java.util.Random;

/**
 * screensaver_depth: the screensaver (ClockDream) and idle Home clock (ClockActivity) as Home looks without its
 * buttons and dock: the wallpaper Home is showing, the big date and clock, and the picture's depth cut-out in
 * front. Minimal motion: pictures change on Home's rotation with a slow crossfade, and the clock only drifts a
 * few pixels a minute so a static screen never burns in.
 */
final class DepthScene {
    private static final long TICK_MS = 60_000L;
    private static final int CROSSFADE_MS = 3000;
    /** The screensaver changes picture every minute, whatever Home's Wallpaper change is set to. */
    private static final long PICTURE_MS = 60_000L;
    private static final String PREFS = "wallpaper_rotation_screensaver";

    private final FrameLayout root;
    private final WallpaperPlayer player;
    private final DepthClock clock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final float drift;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            player.update();
            clock.drift((random.nextFloat() * 2 - 1) * drift, (random.nextFloat() * 2 - 1) * drift);
            handler.postDelayed(this, TICK_MS);
        }
    };

    DepthScene(Context context, Config config) {
        root = new FrameLayout(context);
        root.setBackgroundColor(config.backgroundColor);
        // Open on the picture Home is showing; the minute changes start from there.
        String homeImage = context.getSharedPreferences("wallpaper_rotation", Context.MODE_PRIVATE).getString("image", "");
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("image", homeImage)
                .putLong("changed", System.currentTimeMillis()).apply();
        // The whole collection, even when Home is held on one picture picked in Launcher settings.
        java.io.File dir = Config.dir(context);
        java.util.List<java.io.File> all = dir == null ? null
                : WallpaperRotation.images(new java.io.File(dir, "wallpapers"));
        player = new WallpaperPlayer(context, root, config, PREFS, PICTURE_MS, all);
        player.setCrossfade(CROSSFADE_MS);
        clock = DepthClock.attach(context, root, player.clockIndex());
        drift = 6 * context.getResources().getDisplayMetrics().density;
    }

    View view() {
        return root;
    }

    void start() {
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(1500).start();
        player.start();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, TICK_MS);
    }

    void stop() {
        handler.removeCallbacksAndMessages(null);
        root.animate().cancel();
        player.stop();
    }

    void close() {
        stop();
        player.close();
    }
}
