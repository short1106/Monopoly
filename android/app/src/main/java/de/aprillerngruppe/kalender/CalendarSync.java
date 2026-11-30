package de.aprillerngruppe.kalender;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.util.Log;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Abgleich mit dem Android-Kalender (und damit mit Google Kalender).
 *
 * Richtung App -> Kalender: feste Treffen (Serientermin Mo/Di), Klausuren, Aprils Lernplan.
 * Richtung Kalender -> App: Termine wie "Klausur Mathe" oder "Matheklausur: Analysis", die jemand
 * (zum Beispiel Claude über den Google-Kalender-Connector) einträgt, werden als Klausur übernommen.
 * Verschobene oder gelöschte Klausuren werden übernommen, Lernplan-Termine mit "✓" am Anfang gelten als erledigt.
 */
public final class CalendarSync {

    private static final String TAG = "AprilSync";
    public static final String DONE_MARK = "✓ ";
    static final String DESCRIPTION = "eingetragen von april lerngruppe";

    // "klausur mathe", "klausur: mathe: analysis", "klassenarbeit bio", "prüfung englisch"
    private static final Pattern EXAM_PREFIX = Pattern.compile(
            "^(?:klausur|klassenarbeit|prüfung|pruefung|abiprüfung|abi)\\s*:?\\s+([^:]+?)\\s*(?::\\s*(.*))?$");
    // "matheklausur", "mathe-klausur", "mathe klausur: analysis"
    private static final Pattern EXAM_SUFFIX = Pattern.compile(
            "^([^:]+?)[\\s-]?(?:klausur|klassenarbeit|prüfung|pruefung)\\s*(?::\\s*(.*))?$");
    private static final Pattern TAG_PREFIX = Pattern.compile("^\\[(\\w+)]\\s*");

    private CalendarSync() {
    }

    public static boolean hasPermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                && ctx.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    // ------------------------------------------------------------ Kalenderliste

    public static final class CalendarInfo {
        public final long id;
        public final String name;
        public final String account;
        public final String accountType;

        CalendarInfo(long id, String name, String account, String accountType) {
            this.id = id;
            this.name = name;
            this.account = account;
            this.accountType = accountType;
        }

        public boolean isGoogle() {
            return "com.google".equals(accountType);
        }

        @Override
        public String toString() {
            return name + (account != null && !account.equals(name) ? " (" + account + ")" : "")
                    + (isGoogle() ? "" : " [nur auf dem handy]");
        }
    }

    /** Beschreibbare Kalender, Google-Kalender zuerst. */
    public static List<CalendarInfo> writableCalendars(Context ctx) {
        List<CalendarInfo> out = new ArrayList<>();
        if (!hasPermission(ctx)) return out;
        String[] proj = {Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE};
        String sel = Calendars.CALENDAR_ACCESS_LEVEL + " >= ? AND " + Calendars.VISIBLE + " = 1";
        try (Cursor c = ctx.getContentResolver().query(Calendars.CONTENT_URI, proj, sel,
                new String[]{String.valueOf(Calendars.CAL_ACCESS_CONTRIBUTOR)}, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    out.add(new CalendarInfo(c.getLong(0), c.getString(1), c.getString(2), c.getString(3)));
                }
            }
        }
        out.sort((a, b) -> Boolean.compare(!a.isGoogle(), !b.isGoogle()));
        return out;
    }

    // ------------------------------------------------------------------ Abgleich

    public static final class Report {
        public int created, updated, deleted, imported, markedDone;
        public final List<String> warnings = new ArrayList<>();
        public String error;

        public String summary() {
            if (error != null) return error;
            StringBuilder sb = new StringBuilder("abgeglichen");
            if (imported > 0) sb.append(", ").append(imported).append(" klausur(en) aus dem kalender übernommen");
            if (created > 0) sb.append(", ").append(created).append(" termine neu");
            if (deleted > 0) sb.append(", ").append(deleted).append(" entfernt");
            if (markedDone > 0) sb.append(", ").append(markedDone).append(" im kalender abgehakt");
            return sb.toString();
        }
    }

    /** Kompletter Abgleich. Läuft im Hintergrund, nie auf dem UI-Thread aufrufen. */
    public static synchronized Report sync(Context ctx) {
        Report r = new Report();
        Prefs prefs = new Prefs(ctx);
        if (!prefs.isSetUp()) {
            r.error = "erst einrichten: name und kalender wählen.";
            return r;
        }
        if (!hasPermission(ctx)) {
            r.error = "ohne kalender-berechtigung geht nix. in den einstellungen erlauben.";
            return r;
        }
        try {
            Data db = Data.get(ctx);
            ContentResolver cr = ctx.getContentResolver();
            long cal = prefs.calendarId();
            if (!calendarExists(cr, cal)) {
                r.error = "der gewählte kalender ist weg. in den einstellungen neu wählen.";
                return r;
            }
            LocalDate today = LocalDate.now();

            importExams(cr, db, prefs, cal, today, r);
            pushExams(cr, db, prefs, cal);
            Planner.Result plan = Planner.build(toPlannerExams(db), db.openTopicsBySubject(), today);
            r.warnings.addAll(plan.warnings);
            syncPlan(cr, db, prefs, cal, plan, today, r);
            if (prefs.meetingsEnabled()) {
                ensureMeetings(cr, prefs, cal);
            } else {
                removeMeetings(cr, prefs);
            }
            prefs.setLastSync(System.currentTimeMillis());
            prefs.setLastSyncMessage(r.summary());
        } catch (SecurityException e) {
            r.error = "ohne kalender-berechtigung geht nix. in den einstellungen erlauben.";
        } catch (RuntimeException e) {
            Log.e(TAG, "Abgleich fehlgeschlagen", e);
            r.error = "abgleich hat nicht geklappt: " + e.getMessage();
        }
        if (r.error != null) prefs.setLastSyncMessage(r.error);
        return r;
    }

    static List<Planner.Exam> toPlannerExams(Data db) {
        List<Planner.Exam> out = new ArrayList<>();
        for (Data.ExamRow e : db.exams()) {
            out.add(new Planner.Exam(e.id, e.subjectId, e.subject, e.date, e.title));
        }
        return out;
    }

    private static boolean calendarExists(ContentResolver cr, long cal) {
        try (Cursor c = cr.query(ContentUris.withAppendedId(Calendars.CONTENT_URI, cal),
                new String[]{Calendars._ID}, null, null, null)) {
            return c != null && c.moveToFirst();
        }
    }

    // ------------------------------------------------------ Klausuren übernehmen

    static final class ParsedExam {
        final String subject;
        final String title;

        ParsedExam(String subject, String title) {
            this.subject = subject;
            this.title = title;
        }
    }

    /** Erkennt Klausur-Titel. Gibt null zurück, wenn der Titel keine Klausur ist. */
    static ParsedExam parseExamTitle(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        Matcher tag = TAG_PREFIX.matcher(t);
        if (tag.find()) t = t.substring(tag.end());
        String lower = t.toLowerCase(Locale.GERMAN);
        Matcher m = EXAM_PREFIX.matcher(lower);
        int s, e;
        String title = "";
        if (m.matches()) {
            s = m.start(1);
            e = m.end(1);
            if (m.group(2) != null) title = t.substring(m.start(2), m.end(2));
        } else {
            m = EXAM_SUFFIX.matcher(lower);
            if (!m.matches()) return null;
            s = m.start(1);
            e = m.end(1);
            if (m.group(2) != null) title = t.substring(m.start(2), m.end(2));
        }
        String subject = t.substring(s, e).trim();
        if (subject.isEmpty() || subject.length() > 40) return null;
        subject = Character.toUpperCase(subject.charAt(0)) + subject.substring(1);
        return new ParsedExam(subject, title.trim());
    }

    /** Liest den Tag eines Titels ("[kimmi] ..."), leer wenn keiner da ist. */
    static String titleTag(String raw) {
        if (raw == null) return "";
        Matcher m = TAG_PREFIX.matcher(raw.trim());
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : "";
    }

    private static final class CalEvent {
        final long id;
        final String title;
        final LocalDate date;

        CalEvent(long id, String title, LocalDate date) {
            this.id = id;
            this.title = title;
            this.date = date;
        }
    }

    private static LocalDate eventDate(long dtstart, boolean allDay) {
        ZoneId zone = allDay ? ZoneOffset.UTC : ZoneId.systemDefault();
        return Instant.ofEpochMilli(dtstart).atZone(zone).toLocalDate();
    }

    private static void importExams(ContentResolver cr, Data db, Prefs prefs, long cal, LocalDate today, Report r) {
        long from = today.minusDays(30).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        String[] proj = {Events._ID, Events.TITLE, Events.DTSTART, Events.ALL_DAY};
        String sel = Events.CALENDAR_ID + " = ? AND " + Events.DELETED + " = 0 AND " + Events.DTSTART + " >= ?"
                + " AND " + Events.RRULE + " IS NULL";
        Map<Long, CalEvent> found = new HashMap<>();
        try (Cursor c = cr.query(Events.CONTENT_URI, proj, sel, new String[]{String.valueOf(cal), String.valueOf(from)}, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String title = c.getString(1);
                    if (title == null) continue;
                    found.put(c.getLong(0), new CalEvent(c.getLong(0), title, eventDate(c.getLong(2), c.getInt(3) == 1)));
                }
            }
        }

        Set<Long> planEvents = new HashSet<>();
        for (Data.PlanRow p : db.planFrom(LocalDate.of(2000, 1, 1))) {
            if (p.eventId != null) planEvents.add(p.eventId);
        }
        Map<Long, Data.ExamRow> examsByEvent = new HashMap<>();
        for (Data.ExamRow e : db.exams()) {
            if (e.eventId != null) examsByEvent.put(e.eventId, e);
        }

        String me = prefs.user();
        for (CalEvent ev : found.values()) {
            if (planEvents.contains(ev.id)) continue;
            String tag = titleTag(ev.title);
            if (!tag.isEmpty() && !tag.equals(me)) continue; // gehört der anderen person
            ParsedExam pe = parseExamTitle(ev.title);
            Data.ExamRow known = examsByEvent.get(ev.id);
            if (known != null) {
                if (pe == null) continue;
                long subjectId = db.ensureSubject(pe.subject);
                if (!known.date.equals(ev.date) || known.subjectId != subjectId || !known.title.equals(pe.title)) {
                    db.updateExam(known.id, subjectId, ev.date, pe.title);
                    r.updated++;
                }
                continue;
            }
            if (pe == null || ev.date.isBefore(today)) continue;
            long subjectId = db.ensureSubject(pe.subject);
            db.addExam(subjectId, ev.date, pe.title, ev.id);
            r.imported++;
        }

        // Im Kalender gelöschte Klausuren auch hier löschen (nur zukünftige, die wir im Zeitraum sehen konnten).
        for (Data.ExamRow e : db.exams()) {
            if (e.eventId == null || e.date.isBefore(today.minusDays(30))) continue;
            if (!found.containsKey(e.eventId) && !eventExists(cr, e.eventId)) {
                for (Long id : db.planEventIdsForExam(e.id)) deleteEvent(cr, id);
                db.deletePlanForExam(e.id);
                db.deleteExam(e.id);
                r.deleted++;
            }
        }
    }

    /** Klausuren ohne Kalendertermin (in der App angelegt) in den Kalender schreiben. */
    private static void pushExams(ContentResolver cr, Data db, Prefs prefs, long cal) {
        for (Data.ExamRow e : db.exams()) {
            if (e.eventId != null) continue;
            String title = prefs.tag() + "klausur " + e.subject + (e.title.isEmpty() ? "" : ": " + e.title);
            long id = insertAllDay(cr, cal, title, e.date);
            db.setExamEvent(e.id, id);
        }
    }

    /** Kalendertermin einer Klausur anpassen, nachdem sie in der App bearbeitet wurde. */
    public static void updateExamEvent(Context ctx, Data.ExamRow e) {
        if (e.eventId == null || !hasPermission(ctx)) return;
        Prefs prefs = new Prefs(ctx);
        String title = prefs.tag() + "klausur " + e.subject + (e.title.isEmpty() ? "" : ": " + e.title);
        ContentValues v = allDayValues(title, e.date);
        ctx.getContentResolver().update(ContentUris.withAppendedId(Events.CONTENT_URI, e.eventId), v, null, null);
    }

    public static void deleteExamEverywhere(Context ctx, long examId) {
        Data db = Data.get(ctx);
        if (hasPermission(ctx)) {
            ContentResolver cr = ctx.getContentResolver();
            for (Long id : db.planEventIdsForExam(examId)) deleteEvent(cr, id);
            for (Data.ExamRow e : db.exams()) {
                if (e.id == examId && e.eventId != null) deleteEvent(cr, e.eventId);
            }
        }
        db.deletePlanForExam(examId);
        db.deleteExam(examId);
    }

    // -------------------------------------------------------------- Lernplan

    private static String planTitle(Prefs prefs, String title, boolean done) {
        return (done ? DONE_MARK : "") + prefs.tag() + title;
    }

    private static void syncPlan(ContentResolver cr, Data db, Prefs prefs, long cal, Planner.Result plan,
                                 LocalDate today, Report r) {
        Map<String, Data.PlanRow> existing = new HashMap<>();
        Set<String> doneKeys = new HashSet<>();
        if (prefs.forceRebuild()) {
            // Treffzeit geändert: alle zukünftigen Blöcke mit neuer Uhrzeit neu schreiben, Haken bleiben.
            for (Data.PlanRow p : db.planFrom(today)) {
                if (p.done) doneKeys.add(p.key);
                if (p.eventId != null) deleteEvent(cr, p.eventId);
                db.deletePlan(p.id);
            }
            prefs.setForceRebuild(false);
        }
        for (Data.PlanRow p : db.planFrom(today)) existing.put(p.key, p);

        // 1. Änderungen aus dem Kalender lesen: abgehakt oder gelöscht
        for (Data.PlanRow p : new ArrayList<>(existing.values())) {
            if (p.eventId == null || p.skipped) continue;
            String calTitle = eventTitle(cr, p.eventId);
            if (calTitle == null) {
                db.setPlanSkipped(p.id); // im kalender gelöscht: nicht neu anlegen
                continue;
            }
            boolean calDone = calTitle.startsWith("✓");
            if (calDone && !p.done) {
                db.setPlanDone(p.id, true);
                r.markedDone++;
            }
        }
        existing.clear();
        for (Data.PlanRow p : db.planFrom(today)) existing.put(p.key, p);

        // 2. Neue Planeinträge anlegen
        Set<String> wanted = new HashSet<>();
        for (Planner.Item it : plan.items) {
            wanted.add(it.key());
            Data.PlanRow row = existing.get(it.key());
            if (row == null) {
                boolean done = doneKeys.contains(it.key());
                long ev = insertBlock(cr, prefs, cal, planTitle(prefs, it.title, done), it.date, it.slot, it.units);
                long id = db.insertPlan(it, ev);
                if (done) db.setPlanDone(id, true);
                r.created++;
            } else if (!row.skipped) {
                if (row.eventId == null) {
                    db.setPlanEvent(row.id, insertBlock(cr, prefs, cal, planTitle(prefs, row.title, row.done),
                            row.date, row.slot, row.units));
                    r.created++;
                } else {
                    setEventTitle(cr, row.eventId, planTitle(prefs, row.title, row.done));
                }
            }
        }

        // 3. Was nicht mehr im Plan ist, entfernen
        for (Data.PlanRow p : existing.values()) {
            if (wanted.contains(p.key)) continue;
            if (p.eventId != null) deleteEvent(cr, p.eventId);
            db.deletePlan(p.id);
            r.deleted++;
        }
    }

    /** Abhaken in der App sofort in den Kalender schreiben. */
    public static void setDone(Context ctx, Data.PlanRow p, boolean done) {
        Data.get(ctx).setPlanDone(p.id, done);
        if (p.eventId != null && hasPermission(ctx)) {
            setEventTitle(ctx.getContentResolver(), p.eventId, planTitle(new Prefs(ctx), p.title, done));
        }
    }

    // --------------------------------------------------------------- Treffen

    private static void ensureMeetings(ContentResolver cr, Prefs prefs, long cal) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        long start = LocalDateTime.of(monday, LocalTime.of(prefs.meetingHour(), prefs.meetingMinute()))
                .atZone(zone).toInstant().toEpochMilli();
        ContentValues v = new ContentValues();
        v.put(Events.CALENDAR_ID, cal);
        v.put(Events.TITLE, "april lerngruppe: festes treffen");
        v.put(Events.DESCRIPTION, DESCRIPTION + ". jeden montag und dienstag, egal was.");
        v.put(Events.DTSTART, start);
        v.put(Events.DURATION, "P" + (prefs.meetingDurationMin() * 60) + "S");
        v.put(Events.RRULE, "FREQ=WEEKLY;BYDAY=MO,TU");
        v.put(Events.EVENT_TIMEZONE, zone.getId());
        v.put(Events.HAS_ALARM, 0);

        long id = prefs.meetingEventId();
        if (id >= 0 && eventExists(cr, id)) {
            // Uhrzeit oder Dauer könnten sich geändert haben; Startdatum der Serie bleibt.
            try (Cursor c = cr.query(ContentUris.withAppendedId(Events.CONTENT_URI, id),
                    new String[]{Events.DTSTART}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    LocalDate first = Instant.ofEpochMilli(c.getLong(0)).atZone(zone).toLocalDate();
                    v.put(Events.DTSTART, LocalDateTime.of(first, LocalTime.of(prefs.meetingHour(), prefs.meetingMinute()))
                            .atZone(zone).toInstant().toEpochMilli());
                }
            }
            cr.update(ContentUris.withAppendedId(Events.CONTENT_URI, id), v, null, null);
            return;
        }
        Uri uri = cr.insert(Events.CONTENT_URI, v);
        if (uri != null) prefs.setMeetingEventId(ContentUris.parseId(uri));
    }

    private static void removeMeetings(ContentResolver cr, Prefs prefs) {
        long id = prefs.meetingEventId();
        if (id >= 0) {
            deleteEvent(cr, id);
            prefs.setMeetingEventId(-1);
        }
    }

    // -------------------------------------------------------------- Helfer

    private static ContentValues allDayValues(String title, LocalDate date) {
        ContentValues v = new ContentValues();
        v.put(Events.TITLE, title);
        v.put(Events.DTSTART, date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        v.put(Events.DTEND, date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        v.put(Events.ALL_DAY, 1);
        v.put(Events.EVENT_TIMEZONE, "UTC");
        return v;
    }

    /** Planblock als Uhrzeit-Termin innerhalb des Treffens (erste oder zweite Hälfte). */
    private static long insertBlock(ContentResolver cr, Prefs prefs, long cal, String title, LocalDate date,
                                    int slot, int units) {
        ZoneId zone = ZoneId.systemDefault();
        int half = prefs.meetingDurationMin() / Planner.UNITS_PER_MEETING;
        LocalDateTime start = LocalDateTime.of(date, LocalTime.of(prefs.meetingHour(), prefs.meetingMinute()))
                .plusMinutes((long) half * slot);
        LocalDateTime end = start.plusMinutes((long) half * units);
        ContentValues v = new ContentValues();
        v.put(Events.CALENDAR_ID, cal);
        v.put(Events.TITLE, title);
        v.put(Events.DESCRIPTION, DESCRIPTION);
        v.put(Events.DTSTART, start.atZone(zone).toInstant().toEpochMilli());
        v.put(Events.DTEND, end.atZone(zone).toInstant().toEpochMilli());
        v.put(Events.EVENT_TIMEZONE, zone.getId());
        v.put(Events.HAS_ALARM, 0);
        Uri uri = cr.insert(Events.CONTENT_URI, v);
        if (uri == null) throw new IllegalStateException("kalender hat den termin nicht angenommen");
        return ContentUris.parseId(uri);
    }

    private static long insertAllDay(ContentResolver cr, long cal, String title, LocalDate date) {
        ContentValues v = allDayValues(title, date);
        v.put(Events.CALENDAR_ID, cal);
        v.put(Events.DESCRIPTION, DESCRIPTION);
        v.put(Events.HAS_ALARM, 0);
        v.put(Events.AVAILABILITY, Events.AVAILABILITY_FREE);
        Uri uri = cr.insert(Events.CONTENT_URI, v);
        if (uri == null) throw new IllegalStateException("kalender hat den termin nicht angenommen");
        return ContentUris.parseId(uri);
    }

    private static boolean eventExists(ContentResolver cr, long id) {
        return eventTitle(cr, id) != null;
    }

    /** Titel eines Termins, null wenn er gelöscht ist. */
    private static String eventTitle(ContentResolver cr, long id) {
        try (Cursor c = cr.query(ContentUris.withAppendedId(Events.CONTENT_URI, id),
                new String[]{Events.TITLE, Events.DELETED}, null, null, null)) {
            if (c == null || !c.moveToFirst() || c.getInt(1) == 1) return null;
            String t = c.getString(0);
            return t == null ? "" : t;
        }
    }

    private static void setEventTitle(ContentResolver cr, long id, String title) {
        String current = eventTitle(cr, id);
        if (current == null || current.equals(title)) return;
        ContentValues v = new ContentValues();
        v.put(Events.TITLE, title);
        cr.update(ContentUris.withAppendedId(Events.CONTENT_URI, id), v, null, null);
    }

    private static void deleteEvent(ContentResolver cr, long id) {
        cr.delete(ContentUris.withAppendedId(Events.CONTENT_URI, id), null, null);
    }
}
