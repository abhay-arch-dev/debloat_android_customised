package com.home.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

/** The Arcade section: two big game cards, chosen with Left/Right and opened with OK. */
public class ArcadeActivity extends Activity {
    private HubView hub;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        hub = new HubView(this);
        setContentView(hub);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hub.refreshScores();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return hub.move(-1);
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return hub.move(1);
        if (Ui.isOk(keyCode)) {
            startActivity(new Intent(this, hub.selected == 0 ? SynthwaveActivity.class : SuperOverActivity.class));
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    static final class HubView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private final RectF art = new RectF();
        private final String[] names = {"Synthwave Run", "Super Over"};
        private final String[] blurbs = {"Dodge, jump and race the neon highway", "Six balls. Two wickets. Chase the target."};
        private final String[] best = {"", ""};
        int selected;
        private float focus;                  // animated selection, 0 = first card, 1 = second
        private long last;

        HubView(Context context) {
            super(context);
            setFocusable(true);
            setBackgroundColor(Color.BLACK);
        }

        void refreshScores() {
            SharedPreferences s = Ui.scores(getContext());
            int run = s.getInt("synth_best", 0);
            int wins = s.getInt("over_wins", 0), played = s.getInt("over_played", 0);
            best[0] = run > 0 ? "Best  " + run : "Not played yet";
            best[1] = played > 0 ? "Won " + wins + " of " + played : "Not played yet";
            invalidate();
        }

        boolean move(int d) {
            int next = Math.max(0, Math.min(1, selected + d));
            if (next != selected) {
                selected = next;
                last = 0;
                invalidate();
            }
            return true;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            long now = System.nanoTime();
            float dt = last == 0 ? 0.016f : Math.min(0.05f, (now - last) / 1e9f);
            last = now;
            focus += (selected - focus) * Math.min(1f, dt * 12f);
            boolean moving = Math.abs(selected - focus) > 0.002f;

            // backdrop: deep violet to black, and a soft glow behind the chosen card
            paint.setColor(Color.BLACK);
            paint.setShader(new LinearGradient(0, 0, 0, h, 0xFF14062B, 0xFF000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            float cardW = w * 0.36f, cardH = cardW * 9f / 16f, gap = w * 0.06f;
            float left0 = (w - 2 * cardW - gap) / 2f, top = h * 0.30f;
            float glowX = left0 + cardW / 2f + focus * (cardW + gap);
            int glow = selected == 0 ? 0x66FF2A6D : 0x5531C76A;
            paint.setShader(new RadialGradient(glowX, top + cardH / 2, cardW, glow, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);

            text.setColor(Color.WHITE);
            text.setTypeface(Ui.font(getContext(), 300));
            text.setTextSize(h * 0.085f);
            text.setLetterSpacing(0.25f);
            c.drawText("ARCADE", w * 0.07f, h * 0.15f, text);
            text.setLetterSpacing(0f);
            text.setTypeface(Ui.font(getContext(), 400));
            text.setTextSize(h * 0.028f);
            text.setColor(0x99FFFFFF);
            c.drawText("Left / Right to choose  ·  OK to play  ·  Back to leave", w * 0.07f, h * 0.21f, text);

            for (int i = 0; i < 2; i++) {
                float l = left0 + i * (cardW + gap);
                float amount = 1f - Math.min(1f, Math.abs(focus - i));
                float s = 1f + 0.06f * amount;
                float cx = l + cardW / 2, cy = top + cardH / 2;
                c.save();
                c.scale(s, s, cx, cy);
                rect.set(l, top, l + cardW, top + cardH);
                c.save();
                path.reset();
                path.addRoundRect(rect, h * 0.025f, h * 0.025f, Path.Direction.CW);
                c.clipPath(path);
                paint.setColor(Color.BLACK);
                art.set(rect);
                if (i == 0) drawSynthArt(c, art);
                else drawCricketArt(c, art);
                c.restore();
                if (amount > 0.01f) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(h * 0.006f);
                    paint.setColor(Color.argb((int) (255 * amount), 255, 255, 255));
                    c.drawRoundRect(rect, h * 0.025f, h * 0.025f, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                c.restore();

                text.setTypeface(Ui.font(getContext(), 500));
                text.setColor(Color.argb((int) (140 + 115 * amount), 255, 255, 255));
                text.setTextSize(h * 0.05f);
                text.setTextAlign(Paint.Align.CENTER);
                float below = top + cardH * (1f + 0.03f) + h * 0.075f;
                c.drawText(names[i], cx, below, text);
                text.setTypeface(Ui.font(getContext(), 300));
                text.setTextSize(h * 0.028f);
                text.setColor(Color.argb((int) (90 + 110 * amount), 255, 255, 255));
                c.drawText(blurbs[i], cx, below + h * 0.05f, text);
                text.setColor(i == 0 ? 0xFFFF7AB0 : 0xFF7FE3A0);
                c.drawText(best[i], cx, below + h * 0.095f, text);
                text.setTextAlign(Paint.Align.LEFT);
            }
            if (moving) postInvalidateOnAnimation();
        }

        private void drawSynthArt(Canvas c, RectF r) {
            float w = r.width(), h = r.height(), hz = r.top + h * 0.62f;
            paint.setShader(new LinearGradient(0, r.top, 0, hz, 0xFF1A0440, 0xFFFF2A6D, Shader.TileMode.CLAMP));
            c.drawRect(r.left, r.top, r.right, hz, paint);
            float sr = h * 0.30f, sx = r.centerX(), sy = hz - sr * 0.35f;
            paint.setShader(new LinearGradient(0, sy - sr, 0, sy + sr, 0xFFFFE66D, 0xFFFF2A6D, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, sr, paint);
            paint.setShader(null);
            paint.setColor(0xFF1A0440);
            for (int k = 0; k < 5; k++) {
                float y = sy + sr * (0.05f + k * 0.2f);
                c.drawRect(sx - sr, y, sx + sr, y + sr * (0.04f + k * 0.025f), paint);
            }
            paint.setColor(0xFF0B0221);
            c.drawRect(r.left, hz, r.right, r.bottom, paint);
            paint.setColor(0xFFFF2A9D);
            paint.setStrokeWidth(Math.max(1f, h * 0.008f));
            for (int k = -8; k <= 8; k++) c.drawLine(sx + k * w * 0.02f, hz, sx + k * w * 0.16f, r.bottom, paint);
            for (int k = 1; k < 7; k++) {
                float y = hz + (r.bottom - hz) * (k * k) / 36f;
                c.drawLine(r.left, y, r.right, y, paint);
            }
            paint.setColor(0xFF2DE2E6);
            path.reset();
            float cy = r.bottom - h * 0.12f;
            path.moveTo(sx - w * 0.09f, cy);
            path.lineTo(sx - w * 0.06f, cy - h * 0.09f);
            path.lineTo(sx + w * 0.06f, cy - h * 0.09f);
            path.lineTo(sx + w * 0.09f, cy);
            path.close();
            c.drawPath(path, paint);
        }

        private void drawCricketArt(Canvas c, RectF r) {
            float w = r.width(), h = r.height();
            paint.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0xFF0D2B4A, 0xFF071423, Shader.TileMode.CLAMP));
            c.drawRect(r, paint);
            paint.setShader(new LinearGradient(0, r.top + h * 0.3f, 0, r.bottom, 0xFF2E8B3E, 0xFF145A22, Shader.TileMode.CLAMP));
            c.drawOval(r.left - w * 0.2f, r.top + h * 0.3f, r.right + w * 0.2f, r.bottom + h * 0.8f, paint);
            paint.setShader(null);
            paint.setColor(0xFFCDB78A);
            path.reset();
            path.moveTo(r.centerX() - w * 0.04f, r.top + h * 0.38f);
            path.lineTo(r.centerX() + w * 0.04f, r.top + h * 0.38f);
            path.lineTo(r.centerX() + w * 0.14f, r.bottom);
            path.lineTo(r.centerX() - w * 0.14f, r.bottom);
            path.close();
            c.drawPath(path, paint);
            paint.setColor(0xFFF4E9D0);
            for (int k = -1; k <= 1; k++) c.drawRect(r.centerX() + k * w * 0.025f - w * 0.006f, r.bottom - h * 0.3f,
                    r.centerX() + k * w * 0.025f + w * 0.006f, r.bottom - h * 0.08f, paint);
            for (int k = 0; k < 4; k++) {           // floodlights
                float x = r.left + w * (0.12f + k * 0.25f);
                paint.setShader(new RadialGradient(x, r.top + h * 0.12f, h * 0.18f, 0xAAFFFFE0, 0x00FFFFE0, Shader.TileMode.CLAMP));
                c.drawCircle(x, r.top + h * 0.12f, h * 0.18f, paint);
            }
            paint.setShader(null);
            paint.setColor(0xFFD7263D);
            c.drawCircle(r.centerX() + w * 0.12f, r.top + h * 0.5f, h * 0.045f, paint);
        }
    }
}
