package com.gathin.tvhome;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.os.PowerManager;
import android.util.Log;

/**
 * remote_wake_guard: keeps the Bluetooth remote able to wake the TV after Android's own sleep (the screensaver's
 * sleep timer).
 *
 * On Xiaomi Amlogic firmware (MiTV-AXSO0, Android 9) the power key's standby (goToSleep reason 100, which sets
 * sys.mitv.sysnode=suspend and runs PowerManagerService.enterSTR) turns Bluetooth off before it suspends; the
 * Bluetooth chip then watches for the remote's power key on its own and wakes the TV. Any other sleep keeps
 * Bluetooth on, and the firmware force-suspends the chip 3 s later whatever wake locks are held, so the remote is
 * dead and only the TV's own button works. This does the missing step: when the screen goes off without STR it
 * turns Bluetooth off (holding a short wake lock so that finishes), and turns it back on when the screen comes on.
 */
final class RemoteWakeGuard extends BroadcastReceiver {
    private static final String TAG = "TvHome.RemoteWake";
    /** Long enough for Bluetooth to turn off before the firmware's 3 s force-suspend; released by itself. */
    private static final long HOLD_MS = 5000;
    /**
     * Bluetooth needs several seconds to switch off fully, and the firmware force-suspends the chip 3 s after the
     * screen goes off: a switch-off started at screen-off is frozen half-way and the remote stays dead. So when the
     * screensaver runs, Bluetooth goes off this long before the sleep timer is due, as the firmware's own standby
     * waits for Bluetooth before it suspends.
     */
    private static final long LEAD_MS = 15_000;
    private static RemoteWakeGuard installed;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context app;
    private final Runnable early = this::switchOffBeforeSleep;

    private final PowerManager.WakeLock lock;
    /** This guard turned Bluetooth off, so it turns it back on; Bluetooth the user switched off stays off. */
    private boolean turnedOff;

    private RemoteWakeGuard(Context context) {
        app = context;
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tvhome:remote-wake");
        lock.setReferenceCounted(false);
    }

    /** Registers once for the process, on the application context. */
    static synchronized void install(Context context) {
        // BLUETOOTH_ADMIN covers enable()/disable() up to Android 11; the firmware this is for runs Android 9.
        if (installed != null || Build.VERSION.SDK_INT > Build.VERSION_CODES.R) return;
        Context app = context.getApplicationContext();
        installed = new RemoteWakeGuard(app);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        app.registerReceiver(installed, filter);
    }

    /** From the screensaver as it starts: switch Bluetooth off LEAD_MS before the sleep timer puts the TV to sleep. */
    static synchronized void dreamStarted(Context context) {
        if (installed == null) install(context);
        if (installed == null) return;
        RemoteWakeGuard g = installed;
        g.handler.removeCallbacks(g.early);
        android.content.ContentResolver cr = context.getContentResolver();
        long sleepMs = Settings.Secure.getLong(cr, "sleep_timeout", -1);
        long dreamMs = Settings.System.getLong(cr, Settings.System.SCREEN_OFF_TIMEOUT, -1);
        // The screensaver starts screen_off_timeout after the last key press and the sleep timer fires at
        // sleep_timeout, so the TV sleeps (sleep_timeout - screen_off_timeout) from now.
        if (sleepMs <= 0 || dreamMs <= 0 || sleepMs <= dreamMs) return;
        g.handler.postDelayed(g.early, Math.max(0, sleepMs - dreamMs - LEAD_MS));
    }

    /** From the screensaver as it stops: cancel the early switch-off, and undo it if someone woke the TV up. */
    static synchronized void dreamStopped() {
        if (installed == null) return;
        RemoteWakeGuard g = installed;
        g.handler.removeCallbacks(g.early);
        // Woken before the sleep timer fired: the screen stays on, so no screen-on broadcast will come.
        g.handler.postDelayed(g::restoreIfAwake, 2000);
    }

    @SuppressLint("MissingPermission")
    private void switchOffBeforeSleep() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null || !bt.isEnabled()) return;
        turnedOff = bt.disable();
        Log.i(TAG, "sleep timer due in " + LEAD_MS / 1000 + " s: Bluetooth off early (" + turnedOff + ")");
    }

    @SuppressLint("MissingPermission")
    private void restoreIfAwake() {
        PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (!turnedOff || bt == null || !pm.isInteractive()) return;
        turnedOff = false;
        if (!bt.isEnabled()) bt.enable();
        Log.i(TAG, "woken before the sleep timer: Bluetooth back on");
    }

    @Override
    @SuppressLint("MissingPermission")   // BLUETOOTH_ADMIN, granted at install; install() stops above Android 11
    public void onReceive(Context context, Intent intent) {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) return;
        if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
            if (lock.isHeld()) lock.release();
            if (turnedOff) {
                turnedOff = false;
                // The firmware turns it on again after its own standby; after this one, do it here.
                if (!bt.isEnabled()) bt.enable();
                Log.i(TAG, "screen on: Bluetooth back on");
            }
            return;
        }
        // Xiaomi's STR standby sets this before the screen goes off and handles Bluetooth itself.
        handler.removeCallbacks(early);
        if ("suspend".equals(systemProperty("sys.mitv.sysnode"))) return;
        if (!bt.isEnabled()) return;   // already off: switched off early by the screensaver, or by the user
        // The screen-off broadcast is delivered under the power manager's suspend blocker; this lock covers the
        // time Bluetooth needs to switch off before the firmware forces the chip into suspend.
        lock.acquire(HOLD_MS);
        turnedOff = bt.disable();
        Log.i(TAG, "Android sleep without STR: Bluetooth off so the remote can wake the TV (" + turnedOff + ")");
    }

    private static String systemProperty(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return (String) sp.getMethod("get", String.class).invoke(null, key);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }
}
