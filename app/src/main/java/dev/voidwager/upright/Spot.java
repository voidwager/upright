package dev.voidwager.upright;

import org.json.JSONException;
import org.json.JSONObject;

/** A place you have to walk to: the code there (a printed QR, or any barcode already in the room) stops alarms. */
final class Spot {
    String id = "", name = "", code = "";
    /** true = a QR this app generated for printing; false = a barcode that was already there. */
    boolean printed;

    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id).put("name", name).put("code", code).put("printed", printed);
        } catch (JSONException ignored) {
        }
        return o;
    }

    static Spot fromJson(JSONObject o) {
        Spot s = new Spot();
        s.id = o.optString("id");
        s.name = o.optString("name");
        s.code = o.optString("code");
        s.printed = o.optBoolean("printed");
        return s;
    }
}
