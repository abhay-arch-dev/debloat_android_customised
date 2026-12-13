package com.gathin.tvhome;

import android.service.dreams.DreamService;

/**
 * Screensaver: the launcher's thin clock and date on black, over a slow ambient glow (ClockScene).
 * No network, no images: cheap enough for a 1 GB TV.
 */
public class ClockDream extends DreamService {

    private ClockScene scene;
    /** screensaver_depth: Home's wallpaper and big clock instead of the drifting small clock. */
    private DepthScene depth;
    /** remote_wake_guard: tell the guard when the screensaver starts and stops (see RemoteWakeGuard). */
    private boolean remoteWakeGuard;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // the theme's locale, as ClockActivity
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);   // any key wakes the TV back to where it was
        setFullscreen(true);
        Config cfg = Config.load(this);
        remoteWakeGuard = cfg.remoteWakeGuard;
        if (cfg.depthClock && cfg.screensaverDepth) {
            setScreenBright(true);   // a picture to look at, not a dimmed clock
            depth = new DepthScene(this, cfg);
            setContentView(depth.view());
            ClockFormat.apply(getWindow().getDecorView(), cfg.clockFormat);
            return;
        }
        setScreenBright(false);
        setContentView(R.layout.dream_clock);
        ClockFormat.apply(getWindow().getDecorView(), cfg.clockFormat);
        scene = new ClockScene(getWindow().getDecorView());
        scene.useHomeWallpaper(this);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (remoteWakeGuard) RemoteWakeGuard.dreamStarted(this);
        if (depth != null) depth.start();
        else scene.start();
    }

    @Override
    public void onDreamingStopped() {
        if (remoteWakeGuard) RemoteWakeGuard.dreamStopped();
        if (depth != null) depth.stop();
        else scene.stop();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        if (scene != null) scene.stop();
        if (depth != null) depth.close();
        super.onDetachedFromWindow();
    }
}
