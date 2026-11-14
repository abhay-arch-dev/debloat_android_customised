package com.gathin.tvhome;

import android.app.Activity;
import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.speech.RecognizerIntent;
import android.util.Log;

/**
 * voice_search_pill: starts Google Assistant's search the way Android TV's own home screens do (ACTION_ASSIST with
 * katniss' "search_type" extra: 1 = listen now, 2 = keyboard), then falls back to the generic voice search and the
 * global search box. Nothing here listens itself: the launcher has no microphone or network permission.
 */
final class VoiceSearch {
    private static final String EXTRA_SEARCH_TYPE = "search_type";
    private static final int SEARCH_TYPE_VOICE = 1;
    private static final int SEARCH_TYPE_KEYBOARD = 2;

    private VoiceSearch() {
    }

    private static Intent[] candidates(boolean voice) {
        Intent assist = new Intent(Intent.ACTION_ASSIST)
                .putExtra(EXTRA_SEARCH_TYPE, voice ? SEARCH_TYPE_VOICE : SEARCH_TYPE_KEYBOARD);
        Intent handsFree = new Intent(RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE);
        Intent global = new Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH);
        return voice ? new Intent[]{assist, handsFree, global} : new Intent[]{assist, global};
    }

    /** Whether anything on the TV answers voice search: the pill stays hidden otherwise. */
    static boolean available(Context context) {
        PackageManager pm = context.getPackageManager();
        for (Intent intent : candidates(true)) {
            if (intent.resolveActivity(pm) != null) return true;
        }
        return false;
    }

    /** Starts voice search (or keyboard search); true when something opened. */
    static boolean start(Activity activity, boolean voice) {
        for (Intent intent : candidates(voice)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                activity.startActivity(intent);
                return true;
            } catch (ActivityNotFoundException | SecurityException e) {
                Log.d("TvHome.Voice", "no handler for " + intent.getAction());
            }
        }
        return false;
    }
}
