package com.home.arcade;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.KeyEvent;

/** Fonts, saved scores and remote-key helpers shared by the Arcade screen and both games. */
final class Ui {
    private static Typeface light, regular, bold;

    private Ui() {
    }

    static Typeface font(Context context, int weight) {
        Typeface cached = weight <= 300 ? light : weight <= 500 ? regular : bold;
        if (cached != null) return cached;
        Typeface made;
        try {
            made = new Typeface.Builder(context.getAssets(), "outfit.ttf")
                    .setFontVariationSettings("'wght' " + weight).build();
        } catch (RuntimeException e) {
            made = Typeface.DEFAULT;
        }
        if (weight <= 300) light = made;
        else if (weight <= 500) regular = made;
        else bold = made;
        return made;
    }

    static SharedPreferences scores(Context context) {
        return context.getSharedPreferences("scores", Context.MODE_PRIVATE);
    }

    static boolean isOk(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A
                || keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
    }

    static boolean isBack(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B
                || keyCode == KeyEvent.KEYCODE_ESCAPE;
    }

    static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
