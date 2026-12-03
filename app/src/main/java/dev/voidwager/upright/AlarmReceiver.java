package dev.voidwager.upright;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** AlarmManager lands here: line up the next occurrence, then hand over to the ringing service. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        int id = i.getIntExtra(Scheduler.X_ID, -1);
        Alarm a = Store.alarm(c, id);
        if (a == null) return;
        if (Scheduler.AWAKE.equals(i.getAction())) {
            AlarmService.start(c, AlarmService.AWAKE, id, 0, 0, false);
            return;
        }
        int snooze = i.getIntExtra(Scheduler.X_SNOOZE, 0), bonus = i.getIntExtra(Scheduler.X_BONUS, 0);
        boolean test = i.getBooleanExtra(Scheduler.X_TEST, false);
        if (snooze == 0 && bonus == 0 && !test) {
            // The regular time: a one-off switches itself off, a repeating one books its next day.
            if (a.days == 0) {
                a.enabled = false;
                Store.put(c, a);
            }
            Scheduler.schedule(c, a, System.currentTimeMillis() + 60_000);
        }
        AlarmService.start(c, AlarmService.RING, id, snooze, bonus, test);
    }
}
