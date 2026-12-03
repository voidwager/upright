package dev.voidwager.upright;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Reboots, clock changes and app updates wipe AlarmManager, so everything is booked again here.
 * Rebooting the phone does not get you out of an alarm: one that was ringing rings again.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Scheduler.scheduleAll(c);
        String act = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(act) && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(act)) return;

        Store.Ring r = Store.ring(c);
        if (Store.IDLE.equals(r.mode)) return;
        Alarm a = Store.alarm(c, r.id);
        if (a == null) {
            Store.clearRing(c);
            return;
        }
        long soon = System.currentTimeMillis() + 5_000;
        switch (r.mode) {
            case Store.RINGING:
                Scheduler.snooze(c, r.id, r.snooze, r.bonus, r.test, soon);
                break;
            case Store.CHECK: // skipped the awake check by rebooting: treat it as failed
                Scheduler.snooze(c, r.id, a.snoozes, 1, false, soon);
                break;
            case Store.SNOOZED:
                Scheduler.snooze(c, r.id, r.snooze, r.bonus, r.test, Math.max(r.at, soon));
                break;
            case Store.AWAIT:
                Scheduler.awake(c, r.id, Math.max(r.at, soon));
                break;
            default:
                break;
        }
    }
}
