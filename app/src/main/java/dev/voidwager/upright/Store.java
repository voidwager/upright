package dev.voidwager.upright;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

/**
 * Everything the app keeps. It lives in device-protected storage so alarms still ring before the
 * first unlock after a reboot, and it is written with commit() because a receiver may die right after.
 */
final class Store {
    /** Ring state: nothing / ringing now / snoozed / awake check pending / awake check showing. */
    static final String IDLE = "", RINGING = "ringing", SNOOZED = "snoozed", AWAIT = "await", CHECK = "check";

    static final class Ring {
        String mode = IDLE;
        int id = -1, snooze, bonus;
        boolean test, qrDone;
        /** When this state began (ringing) or is due (snoozed, await). */
        long at;
    }

    private Store() {}

    static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("upright", Context.MODE_PRIVATE);
    }

    static List<Alarm> alarms(Context c) {
        List<Alarm> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("alarms", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Alarm.fromJson(a.getJSONObject(i)));
        } catch (JSONException ignored) {
        }
        out.sort((x, y) -> (x.hour * 60 + x.minute) - (y.hour * 60 + y.minute));
        return out;
    }

    private static void saveAlarms(Context c, List<Alarm> list) {
        JSONArray a = new JSONArray();
        for (Alarm x : list) a.put(x.toJson());
        prefs(c).edit().putString("alarms", a.toString()).commit();
    }

    static Alarm alarm(Context c, int id) {
        for (Alarm a : alarms(c)) if (a.id == id) return a;
        return null;
    }

    /** Inserts or replaces; a new alarm (id 0) gets its id here. */
    static void put(Context c, Alarm a) {
        if (a.id == 0) {
            SharedPreferences p = prefs(c);
            a.id = p.getInt("nextId", 1);
            p.edit().putInt("nextId", a.id + 1).commit();
        }
        List<Alarm> list = alarms(c);
        list.removeIf(x -> x.id == a.id);
        list.add(a);
        saveAlarms(c, list);
    }

    static void delete(Context c, int id) {
        List<Alarm> list = alarms(c);
        list.removeIf(x -> x.id == id);
        saveAlarms(c, list);
    }

    static List<Spot> spots(Context c) {
        List<Spot> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("spots", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Spot.fromJson(a.getJSONObject(i)));
        } catch (JSONException ignored) {
        }
        return out;
    }

    static void saveSpots(Context c, List<Spot> list) {
        JSONArray a = new JSONArray();
        for (Spot s : list) a.put(s.toJson());
        prefs(c).edit().putString("spots", a.toString()).commit();
    }

    static Ring ring(Context c) {
        SharedPreferences p = prefs(c);
        Ring r = new Ring();
        r.mode = p.getString("r.mode", IDLE);
        r.id = p.getInt("r.id", -1);
        r.snooze = p.getInt("r.snooze", 0);
        r.bonus = p.getInt("r.bonus", 0);
        r.test = p.getBoolean("r.test", false);
        r.qrDone = p.getBoolean("r.qr", false);
        r.at = p.getLong("r.at", 0);
        return r;
    }

    static void saveRing(Context c, Ring r) {
        prefs(c).edit().putString("r.mode", r.mode).putInt("r.id", r.id).putInt("r.snooze", r.snooze)
                .putInt("r.bonus", r.bonus).putBoolean("r.test", r.test).putBoolean("r.qr", r.qrDone)
                .putLong("r.at", r.at).commit();
    }

    static void clearRing(Context c) { saveRing(c, new Ring()); }
}
