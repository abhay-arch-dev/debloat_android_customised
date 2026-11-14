package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.File;

/**
 * Launcher settings' Clock size: a small Home preview (the current wallpaper, its depth cut-out, the date and the
 * clock at the size under focus) above four size buttons. Moving between the buttons resizes the preview; OK saves.
 */
final class ClockSizeDialog {
    private ClockSizeDialog() {
    }

    static String label(Activity a, int size) {
        int i = indexOf(size);
        String[] names = {a.getString(R.string.clock_size_date), a.getString(R.string.clock_size_tiny),
                a.getString(R.string.clock_size_xsmall), a.getString(R.string.clock_size_small),
                a.getString(R.string.clock_size_medium), a.getString(R.string.clock_size_standard),
                a.getString(R.string.clock_size_large)};
        return i >= 0 ? names[i] : size + "%";
    }

    private static int indexOf(int size) {
        for (int i = 0; i < DepthClock.SIZES.length; i++) if (DepthClock.SIZES[i] == size) return i;
        return -1;
    }

    static void show(Activity activity, SharedPreferences prefs, Runnable onChanged) {
        float dp = activity.getResources().getDisplayMetrics().density;
        int pw = Math.round(480 * dp), ph = pw * 9 / 16;

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Math.round(20 * dp);
        box.setPadding(pad, pad, pad, Math.round(8 * dp));

        // The preview: wallpaper, clock, cut-out, in Home's order.
        FrameLayout preview = new FrameLayout(activity);
        preview.setBackgroundColor(Color.BLACK);
        float radius = 12 * dp;
        preview.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        preview.setClipToOutline(true);
        File picture = currentWallpaper(activity, prefs);
        Bitmap bg = picture == null ? null : decode(picture, pw);
        Bitmap fg = null;
        if (picture != null) {
            String n = picture.getName();
            int dot = n.lastIndexOf('.');
            File cut = new File(picture.getParentFile(), (dot > 0 ? n.substring(0, dot) : n) + DepthClock.CUTOUT_SUFFIX);
            if (cut.isFile()) fg = decode(cut, pw);
        }
        if (bg != null) preview.addView(image(activity, bg), new FrameLayout.LayoutParams(pw, ph));
        LinearLayout block = new LinearLayout(activity);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setGravity(Gravity.CENTER_HORIZONTAL);
        TextClock date = new TextClock(activity);
        date.setFormat12Hour("EEEE d MMMM");
        date.setFormat24Hour("EEEE d MMMM");
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, ph * 0.040f);
        date.setTextColor(0xE6FFFFFF);
        date.setIncludeFontPadding(false);
        TextClock clock = new TextClock(activity);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextScaleX(0.86f);
        clock.setLetterSpacing(-0.02f);
        clock.setIncludeFontPadding(false);
        clock.setTextColor(Color.WHITE);
        try {
            date.setTypeface(UiFont.get(activity, R.string.font_regular));
            clock.setTypeface(UiFont.get(activity, R.string.font_extralight));
        } catch (Exception ignored) {
            // the system font is fine
        }
        block.addView(date, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        block.addView(clock, clockParams);
        FrameLayout.LayoutParams blockParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        blockParams.topMargin = Math.round(ph * 0.19f);
        DepthClock.place(block, blockParams, DepthClock.align(activity), pw);
        preview.addView(block, blockParams);
        if (fg != null) preview.addView(image(activity, fg), new FrameLayout.LayoutParams(pw, ph));
        box.addView(preview, new LinearLayout.LayoutParams(pw, ph));

        TextView hint = new TextView(activity);
        hint.setText(R.string.clock_size_hint);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setAlpha(0.7f);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.topMargin = Math.round(12 * dp);
        box.addView(hint, hp);

        int current = DepthClock.size(activity);
        // A size saved before this list (75, 120) focuses the nearest button instead of none.
        int nearest = DepthClock.SIZES[0];
        for (int s : DepthClock.SIZES) if (Math.abs(s - current) < Math.abs(nearest - current)) nearest = s;
        LinearLayout row = null;
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.clock_size_label)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        TextView focusFirst = null;
        for (int k = 0; k < DepthClock.SIZES.length; k++) {
            int size = DepthClock.SIZES[k];
            if (k % 4 == 0) {   // four buttons a row, so all seven fit the dialog
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rp.topMargin = Math.round(10 * dp);
                box.addView(row, rp);
            }
            TextView b = new TextView(activity);
            b.setText(label(activity, size));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            b.setGravity(Gravity.CENTER);
            b.setFocusable(true);
            b.setPadding(Math.round(18 * dp), Math.round(10 * dp), Math.round(18 * dp), Math.round(10 * dp));
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(100 * dp);
            b.setBackground(pill);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bp.setMargins(Math.round(6 * dp), 0, Math.round(6 * dp), 0);
            row.addView(b, bp);
            styleButton(b, pill, false, size == current);
            b.setOnFocusChangeListener((v, focused) -> {
                styleButton(b, pill, focused, size == current);
                if (focused) resize(date, clock, clockParams, ph, size);
            });
            b.setOnClickListener(v -> {
                prefs.edit().putInt(DepthClock.SIZE_KEY, size).apply();
                dialog.dismiss();
                onChanged.run();
            });
            if (size == nearest) focusFirst = b;
        }
        resize(date, clock, clockParams, ph, current);
        TextView first = focusFirst;
        Bitmap bgFinal = bg, fgFinal = fg;
        dialog.setOnDismissListener(d -> {
            if (bgFinal != null) bgFinal.recycle();
            if (fgFinal != null) fgFinal.recycle();
        });
        dialog.setOnShowListener(d -> {
            if (first != null) first.requestFocus();
        });
        dialog.show();
    }

    /** The preview's clock at size percent, placed as DepthClock places Home's. */
    private static void resize(TextClock date, TextClock clock, LinearLayout.LayoutParams clockParams, int ph, int size) {
        float s = size / 100f;
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, ph * 0.40f * s);
        clockParams.topMargin = Math.round(ph * -0.11f * s);
        clock.setLayoutParams(clockParams);
    }

    private static void styleButton(TextView b, GradientDrawable pill, boolean focused, boolean chosen) {
        pill.setColor(focused ? 0xFFFFFFFF : chosen ? 0x55FFFFFF : 0x22FFFFFF);
        b.setTextColor(focused ? 0xFF111111 : 0xFFFFFFFF);
    }

    private static ImageView image(Activity a, Bitmap b) {
        ImageView v = new ImageView(a);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setImageBitmap(b);
        return v;
    }

    /** The picture Home shows now: the on-TV pick, else the rotation's current one, else the first. */
    private static File currentWallpaper(Activity a, SharedPreferences prefs) {
        File dir = Config.dir(a);
        if (dir == null) return null;
        File folder = new File(dir, "wallpapers");
        String pick = prefs.getString(Config.WALLPAPER_CHOICE_KEY, null);
        if (pick != null && !"none".equals(pick) && new File(folder, pick).isFile()) return new File(folder, pick);
        String shown = a.getSharedPreferences("wallpaper_rotation", Activity.MODE_PRIVATE).getString("image", null);
        if (shown != null && new File(folder, shown).isFile()) return new File(folder, shown);
        java.util.List<File> all = WallpaperRotation.images(folder);
        return all.isEmpty() ? null : all.get(0);
    }

    private static Bitmap decode(File f, int width) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= width) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }
}
