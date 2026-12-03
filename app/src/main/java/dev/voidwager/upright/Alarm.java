package dev.voidwager.upright;

import org.json.JSONException;
import org.json.JSONObject;

/** One alarm and how hard it is to turn off. */
final class Alarm {
    static final int METHOD_QR_PUZZLE = 0, METHOD_QR = 1, METHOD_PUZZLE = 2;
    static final String[] METHOD_NAMES = {"Scan + puzzle", "Scan only", "Puzzles only"};
    static final String[] LEVEL_NAMES = {"Medium", "Hard", "Brutal"};
    static final String SOUND_KLAXON = "klaxon", SOUND_PHONE = "phone";

    int id;
    int hour = 7, minute = 0;
    /** bit 0 = Monday ... bit 6 = Sunday; 0 rings once and then switches itself off. */
    int days;
    String label = "";
    boolean enabled = true;
    int method = METHOD_QR_PUZZLE;
    int level = 1;
    /** Which scan spot stops it; "" = any of them. */
    String spotId = "";
    int snoozes = 1;
    boolean awakeCheck = true;
    /** SOUND_KLAXON, SOUND_PHONE or a content uri from the ringtone picker. */
    String sound = SOUND_KLAXON;

    boolean needsSpot() { return method != METHOD_PUZZLE; }

    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id).put("hour", hour).put("minute", minute).put("days", days).put("label", label)
                    .put("enabled", enabled).put("method", method).put("level", level).put("spot", spotId)
                    .put("snoozes", snoozes).put("awake", awakeCheck).put("sound", sound);
        } catch (JSONException ignored) {
        }
        return o;
    }

    static Alarm fromJson(JSONObject o) {
        Alarm a = new Alarm();
        a.id = o.optInt("id");
        a.hour = o.optInt("hour", 7);
        a.minute = o.optInt("minute");
        a.days = o.optInt("days");
        a.label = o.optString("label");
        a.enabled = o.optBoolean("enabled", true);
        a.method = o.optInt("method", METHOD_QR_PUZZLE);
        a.level = o.optInt("level", 1);
        a.spotId = o.optString("spot");
        a.snoozes = o.optInt("snoozes", 1);
        a.awakeCheck = o.optBoolean("awake", true);
        a.sound = o.optString("sound", SOUND_KLAXON);
        return a;
    }
}
