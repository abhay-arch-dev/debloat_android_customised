package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Wallpaper picker's rows: a small thumbnail of each picture, its name from wallpapers/captions.txt (or the
 * file name), and a tick on the current choice. Thumbnails are decoded small (about 256 px wide, RGB_565) on one
 * background thread and dropped when the picker closes, so a collection of photos costs well under a megabyte.
 */
final class WallpaperThumbs extends BaseAdapter {
    private final Context context;
    private final List<File> images;
    private final Map<String, String> names;
    private final String noneLabel;
    private final int checked;
    private final SparseArray<Bitmap> cache = new SparseArray<>();
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float dp;
    private boolean closed;

    WallpaperThumbs(Context context, List<File> images, Map<String, String> names, String noneLabel, int checked) {
        this.context = context;
        this.images = images;
        this.names = names;
        this.noneLabel = noneLabel;
        this.checked = checked;
        dp = context.getResources().getDisplayMetrics().density;
    }

    /** The name shown for a picture: its caption, else the file name without the extension. */
    static String label(File image, Map<String, String> names) {
        String caption = names.get(image.getName());
        if (caption != null && !caption.isEmpty()) return caption;
        String n = image.getName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    void close() {
        closed = true;
        decoder.shutdownNow();
        for (int i = 0; i < cache.size(); i++) {
            Bitmap b = cache.valueAt(i);
            if (b != null) b.recycle();
        }
        cache.clear();
    }

    @Override
    public int getCount() {
        return images.size() + 1;
    }

    @Override
    public Object getItem(int position) {
        return position < images.size() ? images.get(position) : null;
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Row row = convertView instanceof LinearLayout && convertView.getTag() instanceof Row
                ? (Row) convertView.getTag() : new Row(context, dp);
        row.position = position;
        boolean none = position >= images.size();
        row.name.setText(none ? noneLabel : label(images.get(position), names));
        row.tick.setVisibility(position == checked ? View.VISIBLE : View.INVISIBLE);
        row.thumb.setImageBitmap(null);
        if (none) {
            row.thumb.setBackgroundColor(Color.BLACK);
        } else {
            row.thumb.setBackgroundColor(0xFF22222A);
            Bitmap ready = cache.get(position);
            if (ready != null) {
                row.thumb.setImageBitmap(ready);
            } else {
                File file = images.get(position);
                decoder.execute(() -> {
                    Bitmap b = decodeSmall(file);
                    main.post(() -> {
                        if (closed) {
                            if (b != null) b.recycle();
                            return;
                        }
                        cache.put(position, b);
                        if (row.position == position) row.thumb.setImageBitmap(b);
                    });
                });
            }
        }
        return row.root;
    }

    private static Bitmap decodeSmall(File file) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 256) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file.getPath(), o);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    /** One row: thumbnail, name, tick. */
    private static final class Row {
        final LinearLayout root;
        final ImageView thumb;
        final TextView name;
        final TextView tick;
        int position;

        Row(Context context, float dp) {
            root = new LinearLayout(context);
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setGravity(Gravity.CENTER_VERTICAL);
            int pad = Math.round(10 * dp);
            root.setPadding(Math.round(20 * dp), pad, Math.round(20 * dp), pad);
            thumb = new ImageView(context);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            float radius = 8 * dp;
            thumb.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            thumb.setClipToOutline(true);
            root.addView(thumb, new LinearLayout.LayoutParams(Math.round(160 * dp), Math.round(90 * dp)));
            name = new TextView(context);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            name.setSingleLine(true);
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            np.setMarginStart(Math.round(18 * dp));
            root.addView(name, np);
            tick = new TextView(context);
            tick.setText("✓");
            tick.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            tick.setGravity(Gravity.CENTER);
            root.addView(tick, new LinearLayout.LayoutParams(Math.round(32 * dp), Math.round(32 * dp)));
            root.setTag(this);
        }
    }
}
