package com.gathin.tvhome;

import android.content.Context;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;

import androidx.recyclerview.widget.RecyclerView;

/**
 * depth_clock: the date and a large, thin clock centred in the upper half of Home, added to the root between the
 * wallpaper and its foreground cut-out (WallpaperPlayer), so the scenery's near hills and trees stand in front of
 * the digits. Text only: no extra bitmap, and it fades out while the grid scrolls up under it.
 */
final class DepthClock {
    /** The cut-out beside each wallpapers/NAME.jpg: wallpapers/NAME.fg.png, left out of the rotation. */
    static final String CUTOUT_SUFFIX = ".fg.png";
    /** Launcher settings' clock size, in percent of the standard size (Config.SETTINGS_NAME prefs). */
    static final String SIZE_KEY = "clock_scale";
    /** 12 is about the date's own size; 100 the standard big clock. */
    static final int[] SIZES = {12, 25, 40, 60, 80, 100, 140};

    /** Launcher settings' Clock position: "left", "center" (default) or "right". */
    static final String ALIGN_KEY = "clock_align";
    static final String[] ALIGNS = {"left", "center", "right"};
    /** Left and right keep the greeting's distance from the screen edge, as a share of its width. */
    static final float SIDE_MARGIN = 0.064f;

    static String align(Context context) {
        String a = context.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE).getString(ALIGN_KEY, "center");
        return "left".equals(a) || "right".equals(a) ? a : "center";
    }

    static int gravity(String align) {
        return "left".equals(align) ? Gravity.START : "right".equals(align) ? Gravity.END : Gravity.CENTER_HORIZONTAL;
    }

    /** Places a date-and-clock block in a frame of the given width: top, then left, centre or right. */
    static void place(LinearLayout block, FrameLayout.LayoutParams params, String align, int frameWidth) {
        int g = gravity(align);
        block.setGravity(g);
        params.gravity = Gravity.TOP | g;
        int side = Math.round(frameWidth * SIDE_MARGIN);
        params.setMarginStart("left".equals(align) ? side : 0);
        params.setMarginEnd("right".equals(align) ? side : 0);
    }

    /** The chosen clock size, 10-160 percent of the standard one. */
    static int size(Context context) {
        int v = context.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE).getInt(SIZE_KEY, 100);
        return Math.max(10, Math.min(160, v));
    }

    private final LinearLayout block;
    private final float fadeDistance;

    private DepthClock(LinearLayout block, float fadeDistance) {
        this.block = block;
        this.fadeDistance = fadeDistance;
    }

    /** Adds the clock at {@code index} of root (just above the wallpaper picture). */
    static DepthClock attach(Context context, FrameLayout root, int index) {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        float height = metrics.heightPixels;
        float scale = size(context) / 100f;

        LinearLayout block = new LinearLayout(context);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setGravity(Gravity.CENTER_HORIZONTAL);
        block.setFocusable(false);
        block.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        // One layer for the fade, instead of each line drawn through its own offscreen buffer.
        block.forceHasOverlappingRendering(false);

        TextClock date = new TextClock(context);
        date.setFormat12Hour("EEEE d MMMM");
        date.setFormat24Hour("EEEE d MMMM");
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, height * 0.040f);
        date.setTextColor(0xE6FFFFFF);
        date.setShadowLayer(height * 0.012f, 0, 0, 0x55000000);
        date.setIncludeFontPadding(false);
        setFont(context, date, R.string.font_regular);

        TextClock clock = new TextClock(context);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, height * 0.40f * scale);
        clock.setTextScaleX(0.86f);            // a little condensed, for tall digits
        clock.setLetterSpacing(-0.02f);
        clock.setIncludeFontPadding(false);
        clock.setTextColor(0xFFFFFFFF);
        clock.setShadowLayer(height * 0.02f, 0, 0, 0x33000000);
        setFont(context, clock, R.string.font_extralight);
        // Bright at the top, softer towards the scenery: one shader on the text paint, no bitmap.
        clock.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t == ob - ot) return;
            clock.getPaint().setShader(new LinearGradient(0, 0, 0, b - t,
                    0xFFFFFFFF, 0xB8FFF4F8, Shader.TileMode.CLAMP));
            clock.invalidate();
        });

        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        block.addView(date, lineParams);
        LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // Outfit's ascender leaves about a third of an em of air above the digits: pull the clock up into it so
        // the date sits just over the numerals (digits at about 25-54% of the screen height).
        clockParams.topMargin = Math.round(height * -0.11f * scale);
        block.addView(clock, clockParams);

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.topMargin = Math.round(height * 0.19f);   // below the top bar's pills
        place(block, params, align(context), metrics.widthPixels);
        root.addView(block, Math.min(index, root.getChildCount()), params);
        return new DepthClock(block, height * 0.22f);
    }

    /** The screensaver's burn-in guard: a slow move of a few pixels, too small to notice. */
    void drift(float dx, float dy) {
        block.animate().translationX(dx).translationY(dy).setDuration(4000).start();
    }

    /** Fades the clock while the grid scrolls up over it, and back in at the dock. */
    void follow(RecyclerView grid) {
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView view, int dx, int dy) {
                float offset = view.computeVerticalScrollOffset();
                block.setAlpha(Math.max(0f, 1f - offset / fadeDistance));
            }
        });
    }

    private static void setFont(Context context, TextClock text, int font) {
        try {
            text.setTypeface(UiFont.get(context, font));
        } catch (Exception ignored) {
            // the system font is fine
        }
    }
}
