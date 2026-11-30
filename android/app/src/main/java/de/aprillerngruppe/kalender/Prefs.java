package de.aprillerngruppe.kalender;

import android.content.Context;
import android.content.SharedPreferences;

/** Einstellungen der App (wer bin ich, welcher Kalender, Treffen). */
public final class Prefs {
    private static final String FILE = "april_prefs";

    private final SharedPreferences sp;

    public Prefs(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** "shaqy" oder "kimmi", leer wenn noch nicht eingerichtet. */
    public String user() { return sp.getString("user", ""); }
    public void setUser(String u) { sp.edit().putString("user", u).apply(); }

    public String displayName() {
        String u = user();
        if ("shaqy".equals(u)) return "Shaqy";
        if ("kimmi".equals(u)) return "Kimmi";
        return "";
    }

    public long calendarId() { return sp.getLong("calendar_id", -1); }
    public String calendarName() { return sp.getString("calendar_name", ""); }
    public void setCalendar(long id, String name) {
        sp.edit().putLong("calendar_id", id).putString("calendar_name", name).remove("meeting_event_id").apply();
    }

    public boolean meetingsEnabled() { return sp.getBoolean("meetings", true); }
    public void setMeetingsEnabled(boolean b) { sp.edit().putBoolean("meetings", b).apply(); }

    public int meetingHour() { return sp.getInt("meeting_hour", 16); }
    public int meetingMinute() { return sp.getInt("meeting_minute", 0); }
    public void setMeetingTime(int h, int m) { sp.edit().putInt("meeting_hour", h).putInt("meeting_minute", m).apply(); }

    public int meetingDurationMin() { return sp.getInt("meeting_duration", 90); }
    public void setMeetingDurationMin(int m) { sp.edit().putInt("meeting_duration", m).apply(); }

    public long meetingEventId() { return sp.getLong("meeting_event_id", -1); }
    public void setMeetingEventId(long id) { sp.edit().putLong("meeting_event_id", id).apply(); }

    public long lastSync() { return sp.getLong("last_sync", 0); }
    public void setLastSync(long t) { sp.edit().putLong("last_sync", t).apply(); }

    public String lastSyncMessage() { return sp.getString("last_sync_msg", ""); }
    public void setLastSyncMessage(String m) { sp.edit().putString("last_sync_msg", m).apply(); }

    /** Nach Änderung von Uhrzeit oder Dauer: alle zukünftigen Planblöcke mit neuer Zeit neu schreiben. */
    public boolean forceRebuild() { return sp.getBoolean("force_rebuild", false); }
    public void setForceRebuild(boolean b) { sp.edit().putBoolean("force_rebuild", b).apply(); }

    /** Ab wann verpasste Treffen zählen (Installationsdatum). */
    public String startDate() {
        String d = sp.getString("start_date", "");
        if (d.isEmpty()) {
            d = java.time.LocalDate.now().toString();
            sp.edit().putString("start_date", d).apply();
        }
        return d;
    }

    public boolean isSetUp() { return !user().isEmpty() && calendarId() >= 0; }

    /** Präfix für Kalendertitel, damit man in einem geteilten Kalender sieht, wem was gehört. */
    public String tag() { return "[" + user() + "] "; }
}
