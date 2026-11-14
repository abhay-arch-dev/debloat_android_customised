package com.home.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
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

import java.util.Random;

/**
 * Super Over: chase a target in six balls with two wickets, seen from behind the batter.
 * Left/Right aim the shot (off side, straight, leg side), Up toggles a lofted shot, OK swings.
 * Timing decides the runs; a loft can clear the rope for six or be caught.
 */
public class SuperOverActivity extends Activity {
    private Match match;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        match = new Match(this);
        setContentView(match);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return match.key(keyCode) || super.onKeyDown(keyCode, event);
    }

    static final class Match extends View {
        private static final int INTRO = 0, RUNUP = 1, BALL = 2, RESULT = 3, END = 4;
        private static final float HIT_T = 0.95f;            // the sweet spot, as a fraction of the ball's flight

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private final Random rng = new Random();

        private Bitmap ground;
        private int w, h;
        private float far, near, cx;                          // y of the bowler's crease and the batter's
        private long last;
        private int state = INTRO;
        private float clock;                                  // seconds in the current state

        // match
        private int target, runs, wickets, balls;
        private final String[] marks = new String[6];
        // shot choice
        private int aim;                                      // -1 off side, 0 straight, 1 leg side
        private boolean loft;
        // delivery
        private float flight, bounceAt, line, swingT = -1, ballT;
        private boolean swung, slower;
        // result
        private String banner = "", detail = "";
        private int bannerColor = Color.WHITE;
        private float hitDirX, hitDirY, hitHeight;
        private boolean ballHit;

        Match(Context context) {
            super(context);
            setBackgroundColor(Color.BLACK);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            newMatch();
        }

        private void newMatch() {
            target = 13 + rng.nextInt(10);
            runs = 0;
            wickets = 0;
            balls = 0;
            for (int i = 0; i < 6; i++) marks[i] = null;
            aim = 0;
            loft = false;
        }

        boolean key(int code) {
            if (state == INTRO || state == END) {
                if (Ui.isOk(code)) {
                    if (state == END) newMatch();
                    startRunUp();
                    return true;
                }
                return false;                                 // Back leaves for the Arcade
            }
            if (Ui.isBack(code)) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                aim = Math.max(-1, aim - 1);
            } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                aim = Math.min(1, aim + 1);
            } else if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                loft = !loft;
            } else if (Ui.isOk(code)) {
                if (state == BALL && !swung) {
                    swung = true;
                    swingT = ballT;
                }
            } else {
                return false;
            }
            invalidate();
            return true;
        }

        private void startRunUp() {
            state = RUNUP;
            clock = 0;
            swung = false;
            swingT = -1;
            ballHit = false;
            last = 0;
            slower = rng.nextFloat() < 0.18f;
            flight = slower ? 1.45f : 0.95f + rng.nextFloat() * 0.3f;
            bounceAt = 0.55f + rng.nextFloat() * 0.38f;       // 0.55 short ... 0.93 a yorker
            line = (rng.nextFloat() * 2f - 1f) * 0.32f;        // negative = off side for a right-hander
            invalidate();
        }

        @Override
        protected void onSizeChanged(int nw, int nh, int ow, int oh) {
            w = nw;
            h = nh;
            cx = w / 2f;
            far = h * 0.36f;
            near = h * 0.86f;
            if (ground != null) ground.recycle();
            ground = paintGround(w, h, far, near);
        }

        // ---------------------------------------------------------------- the pitch in perspective

        /** t: 0 at the bowler's end, 1 at the batter. Returns the depth factor (1 near, small far). */
        private float scaleAt(float t) {
            float z = Ui.lerp(5.5f, 1f, t);
            return 1f / z;
        }

        private float groundY(float t) {
            float s = scaleAt(t), s0 = scaleAt(0), s1 = scaleAt(1);
            return far + (near - far) * (s - s0) / (s1 - s0);
        }

        private float screenX(float worldX, float t) {
            return cx + worldX * w * 0.5f * scaleAt(t);
        }

        private float ballHeight(float t) {
            if (t < bounceAt) {
                float k = t / bounceAt;
                return Ui.lerp(2.1f, 0f, k * k);
            }
            float k = (t - bounceAt) / (1.05f - bounceAt);
            return (float) Math.sin(Math.min(1f, k) * Math.PI * 0.5f) * (bounceAt < 0.7f ? 1.3f : 0.75f);
        }

        // ---------------------------------------------------------------- update

        private void step(float dt) {
            clock += dt;
            if (state == RUNUP && clock > 1.3f) {
                state = BALL;
                clock = 0;
            } else if (state == BALL) {
                ballT = clock / flight;
                if (swung && !ballHit && swingT >= 0) judge();
                else if (ballT > 1.08f && !ballHit) judge();
            } else if (state == RESULT && clock > 2.2f) {
                if (runs >= target || wickets >= 2 || balls >= 6) finish();
                else startRunUp();
            }
        }

        /** Decide what happened to this ball. */
        private void judge() {
            boolean straight = Math.abs(line) < 0.11f, full = bounceAt > 0.78f;
            String mark;
            if (!swung || Math.abs(swingT - HIT_T) > 0.13f) {
                // left alone, or swung far too early or late
                if (straight && full && rng.nextFloat() < 0.75f) {
                    out("BOWLED!", swung ? "Swung through the line" : "Left a straight one");
                    mark = "W";
                } else {
                    dot(swung ? "Missed it" : "Left alone");
                    mark = "0";
                }
                record(mark);
                return;
            }
            float q = 1f - Math.abs(swingT - HIT_T) / 0.13f;            // timing, 0..1
            int ballSide = line < -0.11f ? -1 : line > 0.11f ? 1 : 0;
            if (aim != ballSide && aim != 0 && ballSide != 0) q -= 0.30f;    // across the line
            else if (aim != ballSide) q -= 0.12f;
            if (slower) q -= 0.08f;
            q = Ui.clamp(q + (rng.nextFloat() - 0.5f) * 0.12f, 0f, 1f);
            ballHit = true;
            hitDirX = aim == 0 ? (rng.nextFloat() - 0.5f) * 0.4f : aim * (0.6f + rng.nextFloat() * 0.5f);
            hitDirY = -1f;
            int got;
            if (loft) {
                hitHeight = 1f;
                if (q > 0.80f) got = 6;
                else if (q > 0.62f) got = rng.nextFloat() < 0.20f ? -1 : 4;
                else if (q > 0.40f) got = rng.nextFloat() < 0.50f ? -1 : 2;
                else got = rng.nextFloat() < 0.70f ? -1 : 1;
            } else {
                hitHeight = 0.15f;
                if (q > 0.84f) got = 4;
                else if (q > 0.68f) got = rng.nextFloat() < 0.5f ? 3 : 2;
                else if (q > 0.45f) got = rng.nextFloat() < 0.6f ? 1 : 2;
                else if (q > 0.25f) got = rng.nextFloat() < 0.5f ? 1 : 0;
                else got = straight && rng.nextFloat() < 0.35f ? -2 : 0;
            }
            if (got == -1) {
                out("CAUGHT!", "Straight to the fielder");
                mark = "W";
            } else if (got == -2) {
                ballHit = false;
                out("BOWLED!", "An inside edge onto the stumps");
                mark = "W";
            } else {
                runs += got;
                mark = String.valueOf(got);
                if (got == 6) show("SIX!", "Out of the ground", 0xFFFFD166);
                else if (got == 4) show("FOUR!", "Raced to the rope", 0xFF7FE3A0);
                else if (got == 0) show("DOT BALL", "Straight to the fielder", 0xFFCCCCCC);
                else show(got + (got == 1 ? " RUN" : " RUNS"), q > 0.6f ? "Into the gap" : "A thick edge", Color.WHITE);
            }
            record(mark);
        }

        private void out(String b, String d) {
            wickets++;
            show(b, d, 0xFFFF5C6C);
        }

        private void dot(String d) {
            show("DOT BALL", d, 0xFFCCCCCC);
        }

        private void show(String b, String d, int color) {
            banner = b;
            detail = d;
            bannerColor = color;
        }

        private void record(String mark) {
            marks[balls] = mark;
            balls++;
            state = RESULT;
            clock = 0;
        }

        private void finish() {
            state = END;
            clock = 0;
            SharedPreferences s = Ui.scores(getContext());
            SharedPreferences.Editor e = s.edit().putInt("over_played", s.getInt("over_played", 0) + 1);
            if (runs >= target) e.putInt("over_wins", s.getInt("over_wins", 0) + 1);
            e.apply();
        }

        // ---------------------------------------------------------------- draw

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
            if (state == RUNUP || state == BALL || state == RESULT) step(dt);
            c.drawBitmap(ground, 0, 0, null);
            drawBowler(c);
            if (state == BALL || (state == RESULT && !ballHit && clock < 0.4f)) drawBall(c);
            if (state == RESULT && ballHit) drawHitBall(c);
            drawBatter(c);
            drawScoreboard(c);
            if (state == RUNUP || state == BALL) drawAim(c);
            if (state == RESULT) drawBanner(c);
            if (state == INTRO || state == END) drawOverlay(c);
            if (state == RUNUP || state == BALL || state == RESULT) postInvalidateOnAnimation();
        }

        private void drawBowler(Canvas c) {
            float t = 0f, run = state == RUNUP ? Math.min(1f, clock / 1.3f) : 1f;
            float y = groundY(t) - h * 0.005f - (1f - run) * h * 0.06f;
            float s = h * 0.11f * (0.7f + 0.3f * run);
            float x = cx + w * 0.012f;
            float bob = state == RUNUP ? (float) Math.abs(Math.sin(clock * 14)) * s * 0.08f : 0;
            fill.setShader(null);
            fill.setColor(0xFF1E3A8A);                        // shirt
            c.drawRoundRect(x - s * 0.13f, y - s * 0.80f - bob, x + s * 0.13f, y - s * 0.40f - bob, s * 0.05f, s * 0.05f, fill);
            fill.setColor(0xFFF1F5F9);                        // trousers
            c.drawRect(x - s * 0.11f, y - s * 0.42f - bob, x + s * 0.11f, y - bob, fill);
            fill.setColor(0xFF8D5524);
            c.drawCircle(x, y - s * 0.90f - bob, s * 0.09f, fill);
            stroke.setColor(0xFF1E3A8A);
            stroke.setStrokeWidth(s * 0.07f);
            float arm = state == BALL ? -1f : (float) Math.sin(clock * 9);
            c.drawLine(x, y - s * 0.75f - bob, x + s * 0.18f * arm, y - s * 1.10f - bob, stroke);
        }

        private void drawBall(Canvas c) {
            float t = Math.min(ballT, 1.12f);
            float s = scaleAt(Math.min(t, 1f));
            float gx = screenX(line * (0.6f + 0.4f * t), t), gy = groundY(Math.min(t, 1.05f));
            float lift = ballHeight(t) * h * 0.11f * s / scaleAt(1f);
            float r = Math.max(2.5f, h * 0.022f * s / scaleAt(1f));
            fill.setShader(null);
            fill.setColor(0x55000000);                        // shadow on the pitch
            c.drawOval(gx - r * 1.2f, gy - r * 0.35f, gx + r * 1.2f, gy + r * 0.35f, fill);
            shade(new RadialGradient(gx - r * 0.3f, gy - lift - r * 0.3f, r * 1.4f, 0xFFFF6B6B, 0xFFB0122B, Shader.TileMode.CLAMP));
            c.drawCircle(gx, gy - lift, r, fill);
            fill.setShader(null);
            stroke.setColor(0xAAFFFFFF);
            stroke.setStrokeWidth(Math.max(1f, r * 0.15f));
            c.drawLine(gx - r * 0.7f, gy - lift, gx + r * 0.7f, gy - lift, stroke);
        }

        private void drawHitBall(Canvas c) {
            float k = Math.min(1f, clock / 1.1f);
            float sx = screenX(line, 1f), sy = near - h * 0.08f;
            float dist = k * (hitHeight > 0.5f ? 1.1f : 0.9f);
            float x = sx + hitDirX * w * 0.45f * dist;
            float y = sy + hitDirY * h * 0.62f * dist;
            float arc = hitHeight * (float) Math.sin(k * Math.PI) * h * 0.25f;
            float r = Math.max(2f, h * 0.020f * (1f - 0.6f * k) + (hitHeight > 0.5f ? arc / h * 0.04f * h : 0));
            fill.setShader(null);
            fill.setColor(0x44000000);
            c.drawOval(x - r, y - r * 0.3f, x + r, y + r * 0.3f, fill);
            fill.setColor(0xFFE11D48);
            c.drawCircle(x, y - arc, r, fill);
        }

        private void drawBatter(Canvas c) {
            float x = cx - w * 0.035f, y = near + h * 0.035f, s = h * 0.36f;
            // stumps behind the batter
            fill.setShader(null);
            fill.setColor(0xFFF4E9D0);
            float sx = screenX(0, 1f);
            for (int k = -1; k <= 1; k++) c.drawRect(sx + k * w * 0.011f - w * 0.0035f, near - h * 0.13f,
                    sx + k * w * 0.011f + w * 0.0035f, near + h * 0.01f, fill);
            fill.setColor(0xFFF59E0B);
            c.drawRect(sx - w * 0.016f, near - h * 0.137f, sx + w * 0.016f, near - h * 0.128f, fill);
            // the batter, seen from behind: pads, trousers, shirt, helmet
            fill.setColor(0xFFF8FAFC);
            c.drawRoundRect(x - s * 0.10f, y - s * 0.36f, x - s * 0.02f, y, s * 0.02f, s * 0.02f, fill);
            c.drawRoundRect(x + s * 0.02f, y - s * 0.36f, x + s * 0.10f, y, s * 0.02f, s * 0.02f, fill);
            fill.setColor(0xFF1D4ED8);
            c.drawRoundRect(x - s * 0.13f, y - s * 0.72f, x + s * 0.13f, y - s * 0.34f, s * 0.05f, s * 0.05f, fill);
            fill.setColor(0xFFFFD166);
            text.setTypeface(Ui.font(getContext(), 700));
            text.setTextSize(s * 0.10f);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(0xFFFFD166);
            c.drawText("18", x, y - s * 0.50f, text);
            fill.setColor(0xFF0F172A);
            c.drawCircle(x, y - s * 0.80f, s * 0.085f, fill);
            fill.setColor(0xFF1D4ED8);
            c.drawRect(x - s * 0.085f, y - s * 0.80f, x + s * 0.085f, y - s * 0.76f, fill);
            // bat: held down before the ball, swung through on OK
            float swing = 0f;
            if (swung && state == BALL) swing = Math.min(1f, (ballT - swingT) * flight / 0.22f);
            else if (state == RESULT && swingT >= 0) swing = 1f;
            float ang = (float) Math.toRadians(Ui.lerp(200f, 20f, swing) + aim * 12f);
            float hx = x + s * 0.12f, hy = y - s * 0.50f;
            float len = s * 0.42f;
            float ex = hx + (float) Math.cos(ang) * len * 0.35f, ey = hy - (float) Math.sin(ang) * len;
            stroke.setColor(0xFFDDB27C);
            stroke.setStrokeWidth(s * 0.045f);
            c.drawLine(hx, hy, ex, ey, stroke);
            stroke.setColor(0xFF2B2B2B);
            stroke.setStrokeWidth(s * 0.02f);
            c.drawLine(hx, hy, hx + (ex - hx) * 0.3f, hy + (ey - hy) * 0.3f, stroke);
        }

        private void drawAim(Canvas c) {
            float y = h * 0.93f;
            String[] labels = {"OFF SIDE", "STRAIGHT", "LEG SIDE"};
            text.setTypeface(Ui.font(getContext(), 500));
            text.setTextSize(h * 0.026f);
            text.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < 3; i++) {
                float x = cx + (i - 1) * w * 0.13f;
                boolean on = aim == i - 1;
                rect.set(x - w * 0.058f, y - h * 0.035f, x + w * 0.058f, y + h * 0.018f);
                fill.setShader(null);
                fill.setColor(on ? 0xEEFFFFFF : 0x55000000);
                c.drawRoundRect(rect, h * 0.03f, h * 0.03f, fill);
                text.setColor(on ? 0xFF0B1220 : 0xCCFFFFFF);
                c.drawText(labels[i], x, y - h * 0.002f, text);
            }
            float lx = cx + w * 0.30f;
            rect.set(lx - w * 0.06f, y - h * 0.035f, lx + w * 0.06f, y + h * 0.018f);
            fill.setColor(loft ? 0xEEFFD166 : 0x55000000);
            c.drawRoundRect(rect, h * 0.03f, h * 0.03f, fill);
            text.setColor(loft ? 0xFF0B1220 : 0xCCFFFFFF);
            c.drawText(loft ? "LOFT ON" : "LOFT OFF", lx, y - h * 0.002f, text);
            text.setTextSize(h * 0.021f);
            text.setColor(0x99FFFFFF);
            c.drawText("Left / Right aim   ·   Up loft   ·   OK swing", cx - w * 0.30f, y - h * 0.002f, text);
            text.setTextAlign(Paint.Align.LEFT);
        }

        private void drawScoreboard(Canvas c) {
            rect.set(w * 0.04f, h * 0.04f, w * 0.44f, h * 0.19f);
            fill.setShader(null);
            fill.setColor(0xCC0B1220);
            c.drawRoundRect(rect, h * 0.02f, h * 0.02f, fill);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(Ui.font(getContext(), 700));
            text.setTextSize(h * 0.06f);
            text.setColor(Color.WHITE);
            c.drawText(runs + "/" + wickets, w * 0.06f, h * 0.115f, text);
            text.setTypeface(Ui.font(getContext(), 400));
            text.setTextSize(h * 0.026f);
            text.setColor(0xFFFFD166);
            int need = Math.max(0, target - runs), left = 6 - balls;
            String status = state == END ? "Target " + target : need == 0 ? "Target reached" : "Need " + need + " from " + left;
            c.drawText(status, w * 0.06f, h * 0.165f, text);
            for (int i = 0; i < 6; i++) {
                float x = w * 0.24f + i * w * 0.032f, y = h * 0.095f, r = h * 0.022f;
                String m = marks[i];
                fill.setColor(m == null ? 0x33FFFFFF : "W".equals(m) ? 0xFFE11D48 : "6".equals(m) ? 0xFFF59E0B
                        : "4".equals(m) ? 0xFF16A34A : 0xFF334155);
                c.drawCircle(x, y, r, fill);
                if (m != null) {
                    text.setTextAlign(Paint.Align.CENTER);
                    text.setTypeface(Ui.font(getContext(), 700));
                    text.setTextSize(h * 0.024f);
                    text.setColor(Color.WHITE);
                    c.drawText(m, x, y + h * 0.009f, text);
                    text.setTextAlign(Paint.Align.LEFT);
                }
            }
            text.setTypeface(Ui.font(getContext(), 400));
            text.setTextSize(h * 0.022f);
            text.setColor(0x99FFFFFF);
            c.drawText("SUPER OVER  ·  2 wickets", w * 0.24f, h * 0.165f, text);
        }

        private void drawBanner(Canvas c) {
            float k = Math.min(1f, clock / 0.25f);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Ui.font(getContext(), 800));
            text.setTextSize(h * 0.12f * (0.8f + 0.2f * k));
            text.setColor(bannerColor);
            text.setAlpha((int) (255 * k));
            text.setShadowLayer(h * 0.02f, 0, 0, 0xAA000000);
            c.drawText(banner, cx, h * 0.30f, text);
            text.setTypeface(Ui.font(getContext(), 400));
            text.setTextSize(h * 0.034f);
            text.setColor(Color.WHITE);
            text.setAlpha((int) (230 * k));
            c.drawText(detail, cx, h * 0.36f, text);
            text.setShadowLayer(0, 0, 0, 0);
            text.setAlpha(255);
            text.setTextAlign(Paint.Align.LEFT);
        }

        private void drawOverlay(Canvas c) {
            c.drawColor(0xAA000000);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(Color.WHITE);
            text.setTypeface(Ui.font(getContext(), 800));
            text.setTextSize(h * 0.11f);
            String title;
            String sub;
            if (state == INTRO) {
                title = "SUPER OVER";
                sub = "Chase " + target + " in 6 balls with 2 wickets";
            } else if (runs >= target) {
                title = "YOU WON!";
                sub = runs + "/" + wickets + " in " + balls + (balls == 1 ? " ball" : " balls") + "  ·  target " + target;
            } else if (runs == target - 1) {
                title = "TIED!";
                sub = "One short — play another super over";
            } else {
                title = "LOST";
                sub = "Fell " + (target - runs) + " short  ·  " + runs + "/" + wickets;
            }
            text.setColor(state == END && runs >= target ? 0xFFFFD166 : Color.WHITE);
            c.drawText(title, cx, h * 0.38f, text);
            text.setColor(Color.WHITE);
            text.setTypeface(Ui.font(getContext(), 400));
            text.setTextSize(h * 0.04f);
            c.drawText(sub, cx, h * 0.47f, text);
            if (state == INTRO) {
                text.setTextSize(h * 0.03f);
                text.setColor(0xCCFFFFFF);
                c.drawText("Left / Right: aim off side, straight or leg side   ·   Up: loft for six (risky)", cx, h * 0.55f, text);
                c.drawText("Press OK as the ball reaches the bat   ·   Leave a straight full ball and you're bowled", cx, h * 0.60f, text);
            }
            text.setTypeface(Ui.font(getContext(), 600));
            text.setTextSize(h * 0.04f);
            text.setColor(0xFF7FE3A0);
            c.drawText(state == INTRO ? "Press OK to face the first ball" : "OK for a new chase   ·   Back for the Arcade", cx, h * 0.70f, text);
            text.setTextAlign(Paint.Align.LEFT);
        }

        /** Stadium, stands, field and pitch: painted once per size. */
        private static Bitmap paintGround(int w, int h, float far, float near) {
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(0, 0, 0, h * 0.3f, 0xFF050B1A, 0xFF10213F, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            // stands with a crowd of dots
            p.setShader(new LinearGradient(0, h * 0.12f, 0, h * 0.30f, 0xFF1B2335, 0xFF2A3348, Shader.TileMode.CLAMP));
            c.drawRect(0, h * 0.12f, w, h * 0.30f, p);
            p.setShader(null);
            Random r = new Random(3);
            int[] crowd = {0xFF3B82F6, 0xFFF59E0B, 0xFFEF4444, 0xFFF8FAFC, 0xFF22C55E, 0xFFA855F7};
            for (int i = 0; i < 1400; i++) {
                p.setColor(crowd[r.nextInt(crowd.length)]);
                p.setAlpha(90 + r.nextInt(120));
                c.drawCircle(r.nextFloat() * w, h * 0.13f + r.nextFloat() * h * 0.16f, 1f + r.nextFloat() * 1.4f, p);
            }
            p.setAlpha(255);
            // floodlights
            for (int k = 0; k < 4; k++) {
                float x = w * (0.08f + k * 0.28f), y = h * 0.07f;
                p.setShader(new RadialGradient(x, y, h * 0.16f, 0xCCFFFBE6, 0x00FFFBE6, Shader.TileMode.CLAMP));
                c.drawCircle(x, y, h * 0.16f, p);
            }
            p.setShader(null);
            p.setColor(0xFFF8FAFC);
            for (int k = 0; k < 4; k++) c.drawRect(w * (0.08f + k * 0.28f) - w * 0.012f, h * 0.06f,
                    w * (0.08f + k * 0.28f) + w * 0.012f, h * 0.08f, p);
            // boundary rope and the field, mown in stripes
            p.setShader(new LinearGradient(0, h * 0.30f, 0, h, 0xFF2F8F3F, 0xFF166B29, Shader.TileMode.CLAMP));
            c.drawRect(0, h * 0.30f, w, h, p);
            p.setShader(null);
            for (int k = 0; k < 9; k++) {
                float y0 = h * 0.30f + (h * 0.70f) * (k * k) / 81f, y1 = h * 0.30f + (h * 0.70f) * ((k + 0.5f) * (k + 0.5f)) / 81f;
                p.setColor(0x14FFFFFF);
                c.drawRect(0, y0, w, y1, p);
            }
            p.setColor(0xFFF8FAFC);
            c.drawRect(0, h * 0.302f, w, h * 0.306f, p);
            // the pitch, narrowing to the bowler's end
            float cx = w / 2f;
            Path pitch = new Path();
            pitch.moveTo(cx - w * 0.03f, far - h * 0.02f);
            pitch.lineTo(cx + w * 0.03f, far - h * 0.02f);
            pitch.lineTo(cx + w * 0.16f, h);
            pitch.lineTo(cx - w * 0.16f, h);
            pitch.close();
            p.setShader(new LinearGradient(0, far, 0, h, 0xFFC9B38A, 0xFFD9C49A, Shader.TileMode.CLAMP));
            c.drawPath(pitch, p);
            p.setShader(null);
            p.setColor(0xDDFFFFFF);
            c.drawRect(cx - w * 0.045f, far, cx + w * 0.045f, far + h * 0.004f, p);           // bowler's crease
            c.drawRect(cx - w * 0.13f, near - h * 0.004f, cx + w * 0.13f, near + h * 0.003f, p); // popping crease
            for (int k = -1; k <= 1; k++) c.drawRect(cx + k * w * 0.006f - 1.5f, far - h * 0.04f, cx + k * w * 0.006f + 1.5f, far, p);
            return b;
        }
    }
}
