package com.home.arcade;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Random;

/**
 * Synthwave Run: a neon highway in pseudo-3D. Left/Right change lane, Up jumps, OK starts and pauses.
 * Pink blocks fill a lane (change lane), cyan barriers are low (jump them), gold orbs are points.
 */
public class SynthwaveActivity extends Activity {
    private Game game;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        game = new Game(this);
        setContentView(game);
    }

    @Override
    protected void onPause() {
        super.onPause();
        game.pause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return game.key(keyCode) || super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (!game.back()) super.onBackPressed();
    }

    static final class Game extends View {
        private static final int READY = 0, PLAYING = 1, PAUSED = 2, OVER = 3;
        private static final float PLAYER_Z = 1.7f, FAR_Z = 42f;
        private static final int BLOCK = 0, BARRIER = 1, ORB = 2;

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Random rng = new Random();
        private final ArrayList<float[]> things = new ArrayList<>();   // {lane, z, type, alive}

        private Bitmap sky;
        private int w, h;
        private float horizon, cx;
        private int state = READY;
        private long last;
        private float speed, travel, nextSpawn, laneX, jumpT = -1, crashFlash, time;
        private int lane, score, orbs, best;
        private boolean newBest;

        Game(Context context) {
            super(context);
            setBackgroundColor(Color.BLACK);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeCap(Paint.Cap.ROUND);
            best = Ui.scores(context).getInt("synth_best", 0);
            reset();
        }

        private void reset() {
            things.clear();
            speed = 13f;
            travel = 0;
            nextSpawn = 14f;
            lane = 0;
            laneX = 0;
            jumpT = -1;
            score = 0;
            orbs = 0;
            time = 0;
            newBest = false;
        }

        void pause() {
            if (state == PLAYING) state = PAUSED;
            invalidate();
        }

        boolean back() {
            if (state == PLAYING) {
                state = PAUSED;
                invalidate();
                return true;
            }
            return false;      // ready, paused or over: Back leaves for the Arcade
        }

        boolean key(int code) {
            if (Ui.isOk(code)) {
                if (state == READY || state == OVER) {
                    reset();
                    state = PLAYING;
                } else if (state == PLAYING) {
                    state = PAUSED;
                } else {
                    state = PLAYING;
                }
                last = 0;
                invalidate();
                return true;
            }
            if (state != PLAYING) return code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) lane = Math.max(-1, lane - 1);
            else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) lane = Math.min(1, lane + 1);
            else if (code == KeyEvent.KEYCODE_DPAD_UP && jumpT < 0) jumpT = 0;
            else return code == KeyEvent.KEYCODE_DPAD_DOWN;
            return true;
        }

        @Override
        protected void onSizeChanged(int nw, int nh, int ow, int oh) {
            w = nw;
            h = nh;
            horizon = h * 0.46f;
            cx = w / 2f;
            if (sky != null) sky.recycle();
            sky = paintSky(w, h, horizon);
        }

        // ------------------------------------------------------------- projection

        private float y(float z) {
            return horizon + (h - horizon) * (1f / z);
        }

        private float x(float worldX, float z) {
            return cx + worldX * (w * 0.30f) / z;
        }

        // ------------------------------------------------------------- update

        private void step(float dt) {
            time += dt;
            speed = Math.min(36f, 13f + time * 0.45f);
            float dz = speed * dt;
            travel += dz;
            score = (int) (travel * 1.5f) + orbs * 25;
            laneX += (lane - laneX) * Math.min(1f, dt * 14f);
            if (jumpT >= 0) {
                jumpT += dt / 0.62f;
                if (jumpT >= 1) jumpT = -1;
            }
            nextSpawn -= dz;
            if (nextSpawn <= 0) spawnRow();
            float height = jumpHeight();
            for (int i = things.size() - 1; i >= 0; i--) {
                float[] t = things.get(i);
                t[1] -= dz;
                if (t[1] < 0.6f) {
                    things.remove(i);
                    continue;
                }
                if (t[3] == 0 || Math.abs(t[1] - PLAYER_Z) > 0.45f) continue;
                if (Math.abs(t[0] - laneX) > 0.45f) continue;
                int type = (int) t[2];
                if (type == ORB) {
                    t[3] = 0;
                    orbs++;
                } else if (type == BLOCK || height < 0.35f) {
                    crash();
                    return;
                }
            }
        }

        private void spawnRow() {
            // never block all three lanes: one stays free (or is only a barrier you can jump)
            int free = rng.nextInt(3) - 1;
            float z = FAR_Z;
            int count = 0;
            for (int l = -1; l <= 1; l++) {
                if (l == free) {
                    if (rng.nextFloat() < 0.45f) things.add(new float[]{l, z, ORB, 1});
                    continue;
                }
                float r = rng.nextFloat();
                float hard = Math.min(0.75f, 0.35f + time * 0.01f);
                if (r < hard * 0.6f) {
                    things.add(new float[]{l, z, BLOCK, 1});
                    count++;
                } else if (r < hard) {
                    things.add(new float[]{l, z, BARRIER, 1});
                    count++;
                } else if (r < hard + 0.15f) {
                    things.add(new float[]{l, z, ORB, 1});
                }
            }
            float spacing = Math.max(7f, 15f - time * 0.12f);
            nextSpawn = spacing * (count == 0 ? 0.6f : 1f) + rng.nextFloat() * 4f;
        }

        private float jumpHeight() {
            return jumpT < 0 ? 0 : (float) Math.sin(jumpT * Math.PI);
        }

        private void crash() {
            state = OVER;
            crashFlash = 1f;
            if (score > best) {
                best = score;
                newBest = true;
                Ui.scores(getContext()).edit().putInt("synth_best", best).apply();
            }
        }

        // ------------------------------------------------------------- draw

        /** A gradient fill at full alpha: the alpha of the last setColor (a translucent shadow) would apply too. */
        private void shade(Shader shader) {
            fill.setColor(Color.BLACK);
            fill.setShader(shader);
        }

        @Override
        protected void onDraw(Canvas c) {
            long now = System.nanoTime();
            float dt = last == 0 ? 0f : Math.min(0.05f, (now - last) / 1e9f);
            last = now;
            if (state == PLAYING) step(dt);
            if (crashFlash > 0) crashFlash = Math.max(0, crashFlash - dt * 1.6f);

            c.drawBitmap(sky, 0, 0, null);
            drawGrid(c);
            drawRoad(c);
            for (int i = things.size() - 1; i >= 0; i--) {    // far to near: later spawns are farther
                float[] t = things.get(i);
                if (t[3] == 0) continue;
                drawThing(c, t);
            }
            drawCar(c);
            drawHud(c);
            if (crashFlash > 0) c.drawColor(Color.argb((int) (crashFlash * 150), 255, 42, 109));
            if (state != PLAYING) drawOverlay(c);
            if (state == PLAYING || crashFlash > 0) postInvalidateOnAnimation();
        }

        private void drawGrid(Canvas c) {
            float offset = travel % 2f;
            line.setColor(0x99FF2A9D);
            line.setStrokeWidth(Math.max(1f, h * 0.0022f));
            for (float z = 2f - offset + 1f; z < FAR_Z; z += 2f) {
                float yy = y(z);
                line.setAlpha((int) (200 * Math.min(1f, 6f / z)));
                c.drawLine(0, yy, w, yy, line);
            }
            line.setAlpha(150);
            for (int k = -14; k <= 14; k++) {
                if (Math.abs(k) <= 1) continue;
                c.drawLine(x(k * 1.2f, 1f), h, x(k * 1.2f, FAR_Z), y(FAR_Z), line);
            }
        }

        private void drawRoad(Canvas c) {
            float half = 1.5f;
            path.reset();
            path.moveTo(x(-half, 1f), h);
            path.lineTo(x(-half, FAR_Z), y(FAR_Z));
            path.lineTo(x(half, FAR_Z), y(FAR_Z));
            path.lineTo(x(half, 1f), h);
            path.close();
            fill.setShader(null);
            fill.setColor(0xCC0B0221);
            c.drawPath(path, fill);
            neon(c, x(-half, 1f), h, x(-half, FAR_Z), y(FAR_Z), 0xFF2DE2E6, h * 0.004f);
            neon(c, x(half, 1f), h, x(half, FAR_Z), y(FAR_Z), 0xFF2DE2E6, h * 0.004f);
            // dashed lane lines, moving toward you
            line.setColor(0xCCB967FF);
            line.setStrokeWidth(Math.max(1f, h * 0.003f));
            float dash = 3f, off = travel % (dash * 2);
            for (float z = 1.0f - off; z < FAR_Z; z += dash * 2) {
                float z1 = Math.max(1.0f, z), z2 = Math.min(FAR_Z, z + dash);
                if (z2 <= z1) continue;
                for (int s = -1; s <= 1; s += 2) c.drawLine(x(s * 0.5f, z1), y(z1), x(s * 0.5f, z2), y(z2), line);
            }
        }

        private void neon(Canvas c, float x1, float y1, float x2, float y2, int color, float width) {
            glow.setColor(color);
            glow.setAlpha(70);
            glow.setStrokeWidth(width * 4f);
            c.drawLine(x1, y1, x2, y2, glow);
            line.setColor(color);
            line.setStrokeWidth(width);
            c.drawLine(x1, y1, x2, y2, line);
        }

        private void drawThing(Canvas c, float[] t) {
            float z = t[1];
            if (z > FAR_Z || z < 0.7f) return;
            int type = (int) t[2];
            float base = y(z), px = x(t[0], z), s = (w * 0.30f) / z;
            float fade = Math.min(1f, (FAR_Z - z) / 8f);
            if (type == ORB) {
                float r = s * 0.13f, cy = base - s * 0.28f - (float) Math.sin(time * 5 + t[0]) * s * 0.04f;
                shade(new RadialGradient(px, cy, r * 2.4f, 0x88FFD166, 0x00FFD166, Shader.TileMode.CLAMP));
                c.drawCircle(px, cy, r * 2.4f, fill);
                fill.setShader(null);
                fill.setColor(0xFFFFE08A);
                fill.setAlpha((int) (255 * fade));
                path.reset();
                path.moveTo(px, cy - r);
                path.lineTo(px + r * 0.7f, cy);
                path.lineTo(px, cy + r);
                path.lineTo(px - r * 0.7f, cy);
                path.close();
                c.drawPath(path, fill);
                return;
            }
            float halfW = s * 0.38f;
            float top = type == BLOCK ? s * 0.62f : s * 0.18f;
            int edge = type == BLOCK ? 0xFFFF2A6D : 0xFF2DE2E6;
            int face = type == BLOCK ? 0xFF3A0A2E : 0xFF07303A;
            float depth = s * 0.10f;
            // a box: front face plus a lighter top, edges in neon
            shade(new LinearGradient(0, base - top, 0, base, face, 0xFF120318, Shader.TileMode.CLAMP));
            fill.setAlpha((int) (255 * fade));
            c.drawRect(px - halfW, base - top, px + halfW, base, fill);
            fill.setShader(null);
            fill.setColor(edge);
            fill.setAlpha((int) (90 * fade));
            path.reset();
            path.moveTo(px - halfW, base - top);
            path.lineTo(px - halfW * 0.92f, base - top - depth);
            path.lineTo(px + halfW * 0.92f, base - top - depth);
            path.lineTo(px + halfW, base - top);
            path.close();
            c.drawPath(path, fill);
            line.setColor(edge);
            line.setAlpha((int) (255 * fade));
            line.setStrokeWidth(Math.max(1.5f, s * 0.012f));
            c.drawRect(px - halfW, base - top, px + halfW, base, line);
            if (type == BARRIER) {
                for (int k = 1; k < 4; k++) {
                    float xx = px - halfW + k * halfW / 2f;
                    c.drawLine(xx - s * 0.05f, base, xx + s * 0.05f, base - top, line);
                }
            }
        }

        private void drawCar(Canvas c) {
            float z = PLAYER_Z, base = y(z), s = (w * 0.30f) / z;
            float px = x(laneX, z), lift = jumpHeight() * s * 0.45f;
            // shadow stays on the road while the car is in the air
            fill.setShader(null);
            fill.setColor(0x66000000);
            c.drawOval(px - s * 0.30f, base - s * 0.04f, px + s * 0.30f, base + s * 0.03f, fill);
            float b = base - lift, bw = s * 0.30f, bh = s * 0.11f;
            path.reset();                                        // body
            path.moveTo(px - bw, b);
            path.lineTo(px - bw * 0.95f, b - bh);
            path.lineTo(px + bw * 0.95f, b - bh);
            path.lineTo(px + bw, b);
            path.close();
            shade(new LinearGradient(0, b - bh, 0, b, 0xFF5B2A9E, 0xFF22104A, Shader.TileMode.CLAMP));
            c.drawPath(path, fill);
            fill.setShader(null);
            line.setColor(0xFFFF2A9D);
            line.setAlpha(255);
            line.setStrokeWidth(Math.max(2f, s * 0.010f));
            c.drawPath(path, line);
            path.reset();                                        // cabin
            path.moveTo(px - bw * 0.62f, b - bh);
            path.lineTo(px - bw * 0.42f, b - bh * 2.0f);
            path.lineTo(px + bw * 0.42f, b - bh * 2.0f);
            path.lineTo(px + bw * 0.62f, b - bh);
            path.close();
            fill.setColor(0xFF140530);
            c.drawPath(path, fill);
            line.setColor(0xFF2DE2E6);
            line.setAlpha(255);
            line.setStrokeWidth(Math.max(2f, s * 0.010f));
            c.drawPath(path, line);
            glow.setColor(0xFFFF2A6D);                           // tail light bar
            glow.setAlpha(110);
            glow.setStrokeWidth(bh * 0.9f);
            c.drawLine(px - bw * 0.8f, b - bh * 0.5f, px + bw * 0.8f, b - bh * 0.5f, glow);
            line.setColor(0xFFFF5C8A);
            line.setStrokeWidth(bh * 0.25f);
            c.drawLine(px - bw * 0.8f, b - bh * 0.5f, px + bw * 0.8f, b - bh * 0.5f, line);
        }

        private void drawHud(Canvas c) {
            text.setTypeface(Ui.font(getContext(), 500));
            text.setTextAlign(Paint.Align.LEFT);
            text.setTextSize(h * 0.045f);
            text.setColor(Color.WHITE);
            text.setShadowLayer(h * 0.01f, 0, 0, 0xFFFF2A6D);
            c.drawText(String.valueOf(score), w * 0.05f, h * 0.10f, text);
            text.setTextSize(h * 0.022f);
            text.setTypeface(Ui.font(getContext(), 300));
            text.setColor(0xCCFFFFFF);
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText("BEST " + best, w * 0.95f, h * 0.08f, text);
            c.drawText((int) (speed * 9) + " km/h", w * 0.95f, h * 0.12f, text);
            text.setShadowLayer(0, 0, 0, 0);
        }

        private void drawOverlay(Canvas c) {
            c.drawColor(0x99000000);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(Color.WHITE);
            text.setShadowLayer(h * 0.02f, 0, 0, 0xFFFF2A6D);
            text.setTypeface(Ui.font(getContext(), 700));
            text.setTextSize(h * 0.10f);
            String title = state == READY ? "SYNTHWAVE RUN" : state == PAUSED ? "PAUSED" : "GAME OVER";
            c.drawText(title, cx, h * 0.40f, text);
            text.setShadowLayer(0, 0, 0, 0);
            text.setTypeface(Ui.font(getContext(), 300));
            text.setTextSize(h * 0.034f);
            if (state == OVER) {
                c.drawText("Score " + score + (newBest ? "  ·  New best!" : "  ·  Best " + best), cx, h * 0.50f, text);
            } else if (state == READY) {
                c.drawText("Left / Right  change lane     Up  jump     OK  pause", cx, h * 0.50f, text);
                text.setColor(0xFFFF7AB0);
                c.drawText("Pink blocks: change lane   ·   Cyan barriers: jump   ·   Gold: points", cx, h * 0.56f, text);
                text.setColor(Color.WHITE);
            }
            text.setTypeface(Ui.font(getContext(), 500));
            text.setTextSize(h * 0.038f);
            text.setColor(0xFF2DE2E6);
            String hint = state == PAUSED ? "OK to resume   ·   Back for the Arcade"
                    : state == OVER ? "OK to race again   ·   Back for the Arcade" : "Press OK to start";
            c.drawText(hint, cx, h * 0.66f, text);
            text.setTextAlign(Paint.Align.LEFT);
        }

        /** Sky, striped sun, stars and wireframe mountains: drawn once per size, then one bitmap per frame. */
        private static Bitmap paintSky(int w, int h, float horizon) {
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            c.drawColor(0xFF05010F);
            p.setShader(new LinearGradient(0, 0, 0, horizon, new int[]{0xFF05010F, 0xFF1A0440, 0xFF6A0F6E, 0xFFFF2A6D},
                    new float[]{0f, 0.45f, 0.8f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, horizon, p);
            p.setShader(null);
            Random r = new Random(7);
            p.setColor(Color.WHITE);
            for (int i = 0; i < 140; i++) {
                float yy = r.nextFloat() * horizon * 0.65f;
                p.setAlpha(60 + r.nextInt(170));
                c.drawCircle(r.nextFloat() * w, yy, 0.6f + r.nextFloat() * 1.3f, p);
            }
            p.setAlpha(255);
            float sr = h * 0.22f, sx = w / 2f, sy = horizon - sr * 0.30f;
            p.setShader(new RadialGradient(sx, sy, sr * 2.2f, 0x66FF2A6D, 0x00FF2A6D, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, sr * 2.2f, p);
            p.setShader(new LinearGradient(0, sy - sr, 0, sy + sr, 0xFFFFE66D, 0xFFFF2A6D, Shader.TileMode.CLAMP));
            c.save();
            c.clipRect(0, 0, w, horizon);
            c.drawCircle(sx, sy, sr, p);
            p.setShader(null);
            p.setColor(0xFF6A0F6E);
            for (int k = 0; k < 7; k++) {
                float yy = sy + sr * (-0.05f + k * 0.16f);
                p.setShader(new LinearGradient(0, horizon * 0.55f, 0, horizon, 0xFF3A0A5E, 0xFFFF2A6D, Shader.TileMode.CLAMP));
                c.drawRect(sx - sr, yy, sx + sr, yy + sr * (0.025f + k * 0.018f), p);
            }
            p.setShader(null);
            // two layers of mountains with neon ridgelines
            for (int layer = 0; layer < 2; layer++) {
                Path m = new Path();
                m.moveTo(0, horizon);
                float step = w / 18f;
                for (int i = 0; i <= 18; i++) {
                    float xx = i * step;
                    float centre = Math.abs(xx - sx) / (w / 2f);
                    float peak = (layer == 0 ? 0.20f : 0.11f) * h * (0.35f + 0.65f * centre) * (0.5f + r.nextFloat() * 0.6f);
                    if (centre < 0.25f) peak *= 0.25f;
                    m.lineTo(xx, horizon - peak);
                }
                m.lineTo(w, horizon);
                m.close();
                p.setColor(layer == 0 ? 0xFF14052E : 0xFF0B0221);
                c.drawPath(m, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, h * 0.002f));
                p.setColor(layer == 0 ? 0x992DE2E6 : 0xCCB967FF);
                c.drawPath(m, p);
                p.setStyle(Paint.Style.FILL);
            }
            c.restore();
            p.setColor(0xFF2DE2E6);
            c.drawRect(0, horizon - 1, w, horizon + 1, p);
            p.setColor(0xFF05010F);
            c.drawRect(0, horizon + 1, w, h, p);
            return b;
        }
    }
}
