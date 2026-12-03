package dev.voidwager.upright;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.util.Log;

/**
 * Makes the noise. Alarm volume goes to maximum for as long as it rings (silent mode and the
 * volume keys don't touch the alarm stream), the sound fades up from loud to full over a minute,
 * and the vibration never stops until the challenge is done.
 */
public class AlarmService extends Service {
    static final String RING = "ring", AWAKE = "awake", DISMISS = "dismiss", SNOOZE = "snooze",
            AWAKE_OK = "awake_ok", DUCK = "duck", UNDUCK = "unduck", SHOWN = "shown", HIDDEN = "hidden";
    static final long SNOOZE_MS = 5 * 60_000L;
    // Debug builds shorten the awake check so it can be tested without waiting minutes.
    static final long AWAKE_DELAY_MS = BuildConfig.DEBUG ? 15_000L : 3 * 60_000L;
    static final long AWAKE_WINDOW_MS = BuildConfig.DEBUG ? 30_000L : 60_000L;
    private static final long GIVE_UP_MS = 60 * 60_000L;
    private static final String CH_RING = "ring", CH_QUIET = "ring_quiet", CH_INFO = "info", TAG = "Upright";
    private static final int NOTE = 7, NOTE_MISSED = 8;

    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private ToneGenerator tone;
    private Vibrator vib;
    private PowerManager.WakeLock wake;
    private float level, ceiling = 1f, step;
    private boolean sounding;
    /** The ringing screen is in front: keep the notification quiet so its banner doesn't cover the screen. */
    private boolean onScreen;

    static void start(Context c, String action, int id, int snooze, int bonus, boolean test) {
        Intent i = new Intent(c, AlarmService.class).setAction(action).putExtra(Scheduler.X_ID, id)
                .putExtra(Scheduler.X_SNOOZE, snooze).putExtra(Scheduler.X_BONUS, bonus).putExtra(Scheduler.X_TEST, test);
        try {
            c.startForegroundService(i);
        } catch (RuntimeException e) {
            Log.e(TAG, "could not start the ringing service", e);
        }
    }

    /** Commands from the ringing screen, which is in the foreground when it sends them. */
    static void cmd(Context c, String action) {
        try {
            c.startService(new Intent(c, AlarmService.class).setAction(action));
        } catch (RuntimeException e) {
            Log.e(TAG, "command " + action + " failed", e);
        }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String act = i == null ? null : i.getAction();
        Store.Ring r = Store.ring(this);
        if (act == null) {
            // Restarted after the process was killed mid-ring: carry on ringing.
            if (Store.RINGING.equals(r.mode) || Store.CHECK.equals(r.mode)) {
                try {
                    beginRing(r.id, r.snooze, r.bonus, r.test, r.qrDone);
                    return START_STICKY;
                } catch (RuntimeException e) {
                    Log.e(TAG, "could not resume", e);
                }
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        int id = i.getIntExtra(Scheduler.X_ID, -1);
        switch (act) {
            case RING:
                if (sounding && Store.RINGING.equals(r.mode)) {
                    foreground(r); // a second alarm while one is ringing: the first one still has to be beaten
                } else {
                    beginRing(id, i.getIntExtra(Scheduler.X_SNOOZE, 0), i.getIntExtra(Scheduler.X_BONUS, 0),
                            i.getBooleanExtra(Scheduler.X_TEST, false), false);
                }
                break;
            case AWAKE:
                beginCheck(id);
                break;
            case DISMISS:
                dismiss();
                break;
            case SNOOZE:
                snooze();
                break;
            case AWAKE_OK:
                Log.d(TAG, "awake check passed");
                Store.clearRing(this);
                stopAll();
                break;
            case SHOWN:
            case HIDDEN:
                if (!sounding) {
                    stopSelf();
                    break;
                }
                onScreen = SHOWN.equals(act);
                foreground(r); // left the alarm screen: the loud banner comes back
                break;
            case DUCK:
            case UNDUCK:
                if (!sounding) {
                    stopSelf();
                    break;
                }
                ceiling = DUCK.equals(act) ? 0.3f : 1f;
                if (ceiling < level) {
                    level = ceiling;
                    applyVolume();
                }
                break;
            default:
                break;
        }
        return START_STICKY;
    }

    private void beginRing(int id, int snooze, int bonus, boolean test, boolean qrDone) {
        Store.Ring r = new Store.Ring();
        r.mode = Store.RINGING;
        r.id = id;
        r.snooze = snooze;
        r.bonus = bonus;
        r.test = test;
        r.qrDone = qrDone;
        r.at = System.currentTimeMillis();
        Store.saveRing(this, r);
        onScreen = false;
        foreground(r);
        Log.d(TAG, "ringing alarm " + id + " snooze=" + snooze + " bonus=" + bonus + " test=" + test);

        Alarm a = Store.alarm(this, id);
        stopSound();
        startSound(a == null ? Alarm.SOUND_KLAXON : a.sound, 0.35f, 1f);
        vibrate(true);
        hold();
        h.removeCallbacks(checkFailed);
        h.removeCallbacks(giveUp);
        h.postDelayed(giveUp, GIVE_UP_MS);
        openScreen();
    }

    /** A few minutes after dismissal: a softer ring that only needs a hold to stop, to catch going back to bed. */
    private void beginCheck(int id) {
        Store.Ring r = Store.ring(this);
        r.mode = Store.CHECK;
        r.id = id;
        r.qrDone = false;
        r.at = System.currentTimeMillis();
        Store.saveRing(this, r);
        onScreen = false;
        foreground(r);
        Log.d(TAG, "awake check for alarm " + id);

        Alarm a = Store.alarm(this, id);
        stopSound();
        startSound(a == null ? Alarm.SOUND_KLAXON : a.sound, 0.45f, 0.45f);
        vibrate(false);
        hold();
        h.removeCallbacks(checkFailed);
        h.postDelayed(checkFailed, AWAKE_WINDOW_MS);
        openScreen();
    }

    private final Runnable checkFailed = () -> {
        Store.Ring r = Store.ring(this);
        Alarm a = Store.alarm(this, r.id);
        Log.d(TAG, "awake check missed: back to full ring");
        // Went back to sleep: full alarm again, one step harder, no snoozes left.
        beginRing(r.id, a == null ? 0 : a.snoozes, 1, false, false);
    };

    private final Runnable giveUp = () -> {
        Log.d(TAG, "gave up after an hour");
        Store.clearRing(this);
        stopAll();
        ensureChannels();
        Notification n = new Notification.Builder(this, CH_INFO)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Alarm rang for an hour")
                .setContentText("Nobody stopped it, so Upright switched it off.")
                .setAutoCancel(true)
                .build();
        getSystemService(NotificationManager.class).notify(NOTE_MISSED, n);
    };

    private void dismiss() {
        Store.Ring r = Store.ring(this);
        Alarm a = Store.alarm(this, r.id);
        Log.d(TAG, "dismissed alarm " + r.id);
        boolean check = a != null && a.awakeCheck && !r.test && Store.RINGING.equals(r.mode);
        if (check) {
            r.mode = Store.AWAIT;
            r.at = System.currentTimeMillis() + AWAKE_DELAY_MS;
            Store.saveRing(this, r);
            Scheduler.awake(this, r.id, r.at);
        } else {
            Store.clearRing(this);
        }
        stopAll();
    }

    private void snooze() {
        Store.Ring r = Store.ring(this);
        Alarm a = Store.alarm(this, r.id);
        if (a == null || r.snooze >= a.snoozes) return;
        r.mode = Store.SNOOZED;
        r.snooze++;
        r.qrDone = false;
        r.at = System.currentTimeMillis() + SNOOZE_MS;
        Store.saveRing(this, r);
        Scheduler.snooze(this, r.id, r.snooze, r.bonus, r.test, r.at);
        Log.d(TAG, "snoozed alarm " + r.id + " (" + r.snooze + " used)");
        stopAll();
    }

    private void foreground(Store.Ring r) {
        ensureChannels();
        Alarm a = Store.alarm(this, r.id);
        boolean check = Store.CHECK.equals(r.mode);
        String title = check ? "Still up?"
                : a == null ? "Alarm" : Ui.clock(this, a.hour, a.minute) + (a.label.isEmpty() ? "" : " · " + a.label);
        String text = check ? "Open it and hold the button, or the alarm comes back" : "Open it to turn it off";
        PendingIntent full = PendingIntent.getActivity(this, 1, screenIntent(),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder nb = new Notification.Builder(this, onScreen ? CH_QUIET : CH_RING)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setContentIntent(full)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (!onScreen) {
            nb.setFullScreenIntent(full, true)
                    .addAction(new Notification.Action.Builder(null, "Open", full).build());
        }
        Notification n = nb.build();
        try {
            startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
        } catch (RuntimeException e) {
            Log.w(TAG, "systemExempted refused, using mediaPlayback", e);
            startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        }
    }

    private Intent screenIntent() {
        return new Intent(this, RingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
    }

    /** Works when the phone is locked or the app is visible; otherwise the full-screen notification does it. */
    private void openScreen() {
        try {
            startActivity(screenIntent());
        } catch (RuntimeException ignored) {
        }
    }

    private void ensureChannels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CH_RING) == null) {
            NotificationChannel ch = new NotificationChannel(CH_RING, "Ringing alarm", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null); // the service plays the sound itself, on the alarm stream
            ch.enableVibration(false);
            ch.setBypassDnd(true);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CH_QUIET) == null) {
            NotificationChannel ch = new NotificationChannel(CH_QUIET, "Alarm on screen", NotificationManager.IMPORTANCE_LOW);
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CH_INFO) == null) {
            nm.createNotificationChannel(new NotificationChannel(CH_INFO, "Alarm notices", NotificationManager.IMPORTANCE_DEFAULT));
        }
    }

    private void startSound(String sound, float from, float to) {
        AudioManager am = getSystemService(AudioManager.class);
        SharedPreferences p = Store.prefs(this);
        if (p.getInt("vol.saved", -1) < 0) {
            p.edit().putInt("vol.saved", am.getStreamVolume(AudioManager.STREAM_ALARM)).commit();
        }
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
        } catch (RuntimeException ignored) {
        }
        player = tryPlayer(sound);
        if (player == null && !Alarm.SOUND_KLAXON.equals(sound)) player = tryPlayer(Alarm.SOUND_KLAXON);
        if (player == null) {
            tone = new ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME);
            h.post(beeper);
        }
        level = from;
        ceiling = to;
        step = Math.max(0.05f, (to - from) / 60f);
        sounding = true;
        applyVolume();
        h.removeCallbacks(ramper);
        h.postDelayed(ramper, 1000);
    }

    private MediaPlayer tryPlayer(String sound) {
        MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            if (Alarm.SOUND_KLAXON.equals(sound)) {
                try (AssetFileDescriptor fd = getResources().openRawResourceFd(R.raw.klaxon)) {
                    mp.setDataSource(fd);
                }
            } else {
                Uri u = Alarm.SOUND_PHONE.equals(sound) ? Settings.System.DEFAULT_ALARM_ALERT_URI : Uri.parse(sound);
                mp.setDataSource(this, u);
            }
            mp.setLooping(true);
            mp.prepare();
            mp.start();
            return mp;
        } catch (Exception e) {
            Log.w(TAG, "sound " + sound + " failed", e);
            mp.release();
            return null;
        }
    }

    private final Runnable ramper = new Runnable() {
        @Override public void run() {
            if (!sounding) return;
            if (level < ceiling) level = Math.min(ceiling, level + step);
            else if (level > ceiling) level = ceiling;
            applyVolume();
            h.postDelayed(this, 1000);
        }
    };

    private final Runnable beeper = new Runnable() {
        @Override public void run() {
            if (tone == null) return;
            tone.startTone(ToneGenerator.TONE_CDMA_ABBR_ALERT, 900);
            h.postDelayed(this, 1100);
        }
    };

    private void applyVolume() {
        if (player != null) player.setVolume(level, level);
    }

    private void vibrate(boolean hard) {
        vib = getSystemService(VibratorManager.class).getDefaultVibrator();
        long[] pattern = hard ? new long[]{0, 900, 300, 900, 300, 1400, 600} : new long[]{0, 400, 1200};
        vib.vibrate(VibrationEffect.createWaveform(pattern, 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
    }

    private void hold() {
        if (wake == null) {
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "upright:ring");
            wake.setReferenceCounted(false);
        }
        wake.acquire(GIVE_UP_MS + 60_000);
    }

    private void stopSound() {
        sounding = false;
        h.removeCallbacks(ramper);
        h.removeCallbacks(beeper);
        if (player != null) {
            try {
                player.stop();
            } catch (RuntimeException ignored) {
            }
            player.release();
            player = null;
        }
        if (tone != null) {
            tone.release();
            tone = null;
        }
        if (vib != null) vib.cancel();
        SharedPreferences p = Store.prefs(this);
        int saved = p.getInt("vol.saved", -1);
        if (saved >= 0) {
            try {
                getSystemService(AudioManager.class).setStreamVolume(AudioManager.STREAM_ALARM, saved, 0);
            } catch (RuntimeException ignored) {
            }
            p.edit().remove("vol.saved").commit();
        }
    }

    private void stopAll() {
        stopSound();
        h.removeCallbacksAndMessages(null);
        if (wake != null && wake.isHeld()) wake.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopSound();
        h.removeCallbacksAndMessages(null);
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }
}
