package dev.voidwager.upright;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Talks to AlarmManager. Every alarm owns four slots (request codes id*4 .. id*4+3): its regular
 * time, a snooze or re-ring, the awake check, and a test ring. setAlarmClock is used throughout:
 * it ignores Doze and battery savers, and shows the alarm icon in the status bar.
 */
final class Scheduler {
    static final String FIRE = "dev.voidwager.upright.FIRE", AWAKE = "dev.voidwager.upright.AWAKE";
    static final String X_ID = "id", X_SNOOZE = "snooze", X_BONUS = "bonus", X_TEST = "test";

    private Scheduler() {}

    /** The first time strictly after {@code from} that this alarm should ring. */
    static long next(Alarm a, long from) {
        ZonedDateTime now = Instant.ofEpochMilli(from).atZone(ZoneId.systemDefault());
        ZonedDateTime t = now.withHour(a.hour).withMinute(a.minute).withSecond(0).withNano(0);
        for (int i = 0; i < 8; i++) {
            ZonedDateTime c = t.plusDays(i);
            if (!c.isAfter(now)) continue;
            if (a.days == 0 || (a.days & (1 << (c.getDayOfWeek().getValue() - 1))) != 0) {
                return c.toInstant().toEpochMilli();
            }
        }
        return t.plusDays(1).toInstant().toEpochMilli();
    }

    static void scheduleAll(Context c) {
        for (Alarm a : Store.alarms(c)) schedule(c, a, System.currentTimeMillis());
    }

    static void schedule(Context c, Alarm a) { schedule(c, a, System.currentTimeMillis()); }

    static void schedule(Context c, Alarm a, long from) {
        PendingIntent pi = pi(c, FIRE, a.id, 0, 0, false, a.id * 4);
        if (!a.enabled) {
            am(c).cancel(pi);
            return;
        }
        set(c, next(a, from), pi);
    }

    static void snooze(Context c, int id, int snooze, int bonus, boolean test, long at) {
        set(c, at, pi(c, FIRE, id, snooze, bonus, test, id * 4 + 1));
    }

    static void awake(Context c, int id, long at) {
        set(c, at, pi(c, AWAKE, id, 0, 0, false, id * 4 + 2));
    }

    static void test(Context c, int id, long at) {
        set(c, at, pi(c, FIRE, id, 0, 0, true, id * 4 + 3));
    }

    static void cancelAll(Context c, int id) {
        AlarmManager am = am(c);
        am.cancel(pi(c, FIRE, id, 0, 0, false, id * 4));
        am.cancel(pi(c, FIRE, id, 0, 0, false, id * 4 + 1));
        am.cancel(pi(c, AWAKE, id, 0, 0, false, id * 4 + 2));
        am.cancel(pi(c, FIRE, id, 0, 0, false, id * 4 + 3));
    }

    private static AlarmManager am(Context c) { return c.getSystemService(AlarmManager.class); }

    private static PendingIntent pi(Context c, String action, int id, int snooze, int bonus, boolean test, int req) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(action)
                .putExtra(X_ID, id).putExtra(X_SNOOZE, snooze).putExtra(X_BONUS, bonus).putExtra(X_TEST, test);
        return PendingIntent.getBroadcast(c, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void set(Context c, long at, PendingIntent op) {
        PendingIntent show = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        try {
            am(c).setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), op);
        } catch (SecurityException e) {
            // Exact alarms revoked: better late than never.
            am(c).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op);
        }
    }
}
