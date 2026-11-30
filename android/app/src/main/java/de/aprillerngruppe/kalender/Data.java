package de.aprillerngruppe.kalender;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lokale Datenbank: Fächer, Klausuren, Themen und Aprils Planeinträge. */
public final class Data extends SQLiteOpenHelper {

    private static final int VERSION = 2;
    private static Data instance;

    public static synchronized Data get(Context ctx) {
        if (instance == null) {
            instance = new Data(ctx.getApplicationContext());
        }
        return instance;
    }

    private Data(Context ctx) {
        super(ctx, "april.db", null, VERSION);
        // Lesen auf dem UI-Thread wartet so nie auf Schreibvorgänge des Abgleichs im Hintergrund.
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE subjects (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE)");
        db.execSQL("CREATE TABLE exams (id INTEGER PRIMARY KEY, subject_id INTEGER NOT NULL REFERENCES subjects(id) ON DELETE CASCADE,"
                + " exam_date TEXT NOT NULL, title TEXT NOT NULL DEFAULT '', event_id INTEGER)");
        db.execSQL("CREATE TABLE topics (id INTEGER PRIMARY KEY, subject_id INTEGER NOT NULL REFERENCES subjects(id) ON DELETE CASCADE,"
                + " name TEXT NOT NULL, weak INTEGER NOT NULL DEFAULT 0, done INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE plan_items (id INTEGER PRIMARY KEY, item_key TEXT NOT NULL UNIQUE, exam_id INTEGER NOT NULL,"
                + " item_date TEXT NOT NULL, kind TEXT NOT NULL, title TEXT NOT NULL, done INTEGER NOT NULL DEFAULT 0,"
                + " skipped INTEGER NOT NULL DEFAULT 0, event_id INTEGER, slot INTEGER NOT NULL DEFAULT 0,"
                + " units INTEGER NOT NULL DEFAULT 1)");
        db.execSQL("CREATE INDEX idx_plan_date ON plan_items(item_date)");
        createAttendance(db);
    }

    private static void createAttendance(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS attendance (meeting_date TEXT PRIMARY KEY, status TEXT NOT NULL,"
                + " checked_at INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            // Version 1 plante auf alle Wochentage. Die alten Einträge haben andere Schlüssel
            // und werden beim nächsten Abgleich samt Kalendertermin entfernt.
            db.execSQL("ALTER TABLE plan_items ADD COLUMN slot INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE plan_items ADD COLUMN units INTEGER NOT NULL DEFAULT 1");
            createAttendance(db);
        }
    }

    // ------------------------------------------------------------------ Fächer

    public static final class Subject {
        public final long id;
        public final String name;

        Subject(long id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public List<Subject> subjects() {
        List<Subject> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, name FROM subjects ORDER BY name COLLATE NOCASE", null)) {
            while (c.moveToNext()) out.add(new Subject(c.getLong(0), c.getString(1)));
        }
        return out;
    }

    /** Fach anlegen oder vorhandenes (Groß- und Kleinschreibung egal) zurückgeben. */
    public long ensureSubject(String name) {
        name = name.trim();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id FROM subjects WHERE name = ? COLLATE NOCASE", new String[]{name})) {
            if (c.moveToFirst()) return c.getLong(0);
        }
        ContentValues v = new ContentValues();
        v.put("name", name);
        return getWritableDatabase().insertOrThrow("subjects", null, v);
    }

    public void deleteSubject(long id) {
        getWritableDatabase().delete("subjects", "id = ?", new String[]{String.valueOf(id)});
    }

    // ---------------------------------------------------------------- Klausuren

    public static final class ExamRow {
        public final long id;
        public final long subjectId;
        public final String subject;
        public final LocalDate date;
        public final String title;
        public final Long eventId;

        ExamRow(long id, long subjectId, String subject, LocalDate date, String title, Long eventId) {
            this.id = id;
            this.subjectId = subjectId;
            this.subject = subject;
            this.date = date;
            this.title = title;
            this.eventId = eventId;
        }
    }

    public List<ExamRow> exams() {
        List<ExamRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT e.id, e.subject_id, s.name, e.exam_date, e.title, e.event_id FROM exams e"
                        + " JOIN subjects s ON s.id = e.subject_id ORDER BY e.exam_date", null)) {
            while (c.moveToNext()) {
                out.add(new ExamRow(c.getLong(0), c.getLong(1), c.getString(2), LocalDate.parse(c.getString(3)),
                        c.getString(4), c.isNull(5) ? null : c.getLong(5)));
            }
        }
        return out;
    }

    public long addExam(long subjectId, LocalDate date, String title, Long eventId) {
        ContentValues v = new ContentValues();
        v.put("subject_id", subjectId);
        v.put("exam_date", date.toString());
        v.put("title", title == null ? "" : title.trim());
        if (eventId != null) v.put("event_id", eventId);
        return getWritableDatabase().insertOrThrow("exams", null, v);
    }

    public void updateExam(long id, long subjectId, LocalDate date, String title) {
        ContentValues v = new ContentValues();
        v.put("subject_id", subjectId);
        v.put("exam_date", date.toString());
        v.put("title", title == null ? "" : title.trim());
        getWritableDatabase().update("exams", v, "id = ?", new String[]{String.valueOf(id)});
    }

    public void setExamEvent(long id, Long eventId) {
        ContentValues v = new ContentValues();
        if (eventId == null) v.putNull("event_id"); else v.put("event_id", eventId);
        getWritableDatabase().update("exams", v, "id = ?", new String[]{String.valueOf(id)});
    }

    public void deleteExam(long id) {
        getWritableDatabase().delete("exams", "id = ?", new String[]{String.valueOf(id)});
    }

    // ------------------------------------------------------------------ Themen

    public static final class TopicRow {
        public final long id;
        public final long subjectId;
        public final String name;
        public final boolean weak;
        public final boolean done;

        TopicRow(long id, long subjectId, String name, boolean weak, boolean done) {
            this.id = id;
            this.subjectId = subjectId;
            this.name = name;
            this.weak = weak;
            this.done = done;
        }
    }

    public List<TopicRow> topics(long subjectId) {
        List<TopicRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, subject_id, name, weak, done FROM topics WHERE subject_id = ? ORDER BY done, weak DESC, created, id",
                new String[]{String.valueOf(subjectId)})) {
            while (c.moveToNext()) {
                out.add(new TopicRow(c.getLong(0), c.getLong(1), c.getString(2), c.getInt(3) == 1, c.getInt(4) == 1));
            }
        }
        return out;
    }

    /** Offene Themen pro Fach, Schwächen zuerst (Eingabe für den Planer). */
    public Map<Long, List<String>> openTopicsBySubject() {
        Map<Long, List<String>> out = new LinkedHashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT subject_id, name FROM topics WHERE done = 0 ORDER BY weak DESC, created, id", null)) {
            while (c.moveToNext()) {
                out.computeIfAbsent(c.getLong(0), k -> new ArrayList<>()).add(c.getString(1));
            }
        }
        return out;
    }

    public void addTopic(long subjectId, String name, boolean weak) {
        ContentValues v = new ContentValues();
        v.put("subject_id", subjectId);
        v.put("name", name.trim());
        v.put("weak", weak ? 1 : 0);
        v.put("created", System.currentTimeMillis());
        getWritableDatabase().insertOrThrow("topics", null, v);
    }

    public void toggleTopicDone(long id) {
        getWritableDatabase().execSQL("UPDATE topics SET done = 1 - done WHERE id = ?", new Object[]{id});
    }

    public void deleteTopic(long id) {
        getWritableDatabase().delete("topics", "id = ?", new String[]{String.valueOf(id)});
    }

    // ------------------------------------------------------------- Planeinträge

    public static final class PlanRow {
        public final long id;
        public final String key;
        public final long examId;
        public final LocalDate date;
        public final String kind;
        public final String title;
        public final boolean done;
        public final boolean skipped;
        public final Long eventId;
        public final int slot;
        public final int units;

        PlanRow(long id, String key, long examId, LocalDate date, String kind, String title,
                boolean done, boolean skipped, Long eventId, int slot, int units) {
            this.id = id;
            this.key = key;
            this.examId = examId;
            this.date = date;
            this.kind = kind;
            this.title = title;
            this.done = done;
            this.skipped = skipped;
            this.eventId = eventId;
            this.slot = slot;
            this.units = units;
        }
    }

    private static PlanRow planRow(Cursor c) {
        return new PlanRow(c.getLong(0), c.getString(1), c.getLong(2), LocalDate.parse(c.getString(3)), c.getString(4),
                c.getString(5), c.getInt(6) == 1, c.getInt(7) == 1, c.isNull(8) ? null : c.getLong(8), c.getInt(9), c.getInt(10));
    }

    private static final String PLAN_COLS = "id, item_key, exam_id, item_date, kind, title, done, skipped, event_id, slot, units";

    public List<PlanRow> planFrom(LocalDate from) {
        List<PlanRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + PLAN_COLS + " FROM plan_items WHERE item_date >= ? ORDER BY item_date, kind, id",
                new String[]{from.toString()})) {
            while (c.moveToNext()) out.add(planRow(c));
        }
        return out;
    }

    public List<PlanRow> planBetween(LocalDate from, LocalDate to) {
        List<PlanRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + PLAN_COLS + " FROM plan_items WHERE item_date BETWEEN ? AND ? AND skipped = 0"
                        + " ORDER BY item_date, kind, id",
                new String[]{from.toString(), to.toString()})) {
            while (c.moveToNext()) out.add(planRow(c));
        }
        return out;
    }

    public long insertPlan(Planner.Item it, Long eventId) {
        ContentValues v = new ContentValues();
        v.put("item_key", it.key());
        v.put("exam_id", it.examId);
        v.put("item_date", it.date.toString());
        v.put("kind", it.kind);
        v.put("title", it.title);
        v.put("slot", it.slot);
        v.put("units", it.units);
        if (eventId != null) v.put("event_id", eventId);
        return getWritableDatabase().insertOrThrow("plan_items", null, v);
    }

    public void setPlanEvent(long id, Long eventId) {
        ContentValues v = new ContentValues();
        if (eventId == null) v.putNull("event_id"); else v.put("event_id", eventId);
        getWritableDatabase().update("plan_items", v, "id = ?", new String[]{String.valueOf(id)});
    }

    public void setPlanDone(long id, boolean done) {
        ContentValues v = new ContentValues();
        v.put("done", done ? 1 : 0);
        getWritableDatabase().update("plan_items", v, "id = ?", new String[]{String.valueOf(id)});
    }

    public void setPlanSkipped(long id) {
        ContentValues v = new ContentValues();
        v.put("skipped", 1);
        v.putNull("event_id");
        getWritableDatabase().update("plan_items", v, "id = ?", new String[]{String.valueOf(id)});
    }

    public void deletePlan(long id) {
        getWritableDatabase().delete("plan_items", "id = ?", new String[]{String.valueOf(id)});
    }

    public List<Long> planEventIdsForExam(long examId) {
        List<Long> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT event_id FROM plan_items WHERE exam_id = ? AND event_id IS NOT NULL",
                new String[]{String.valueOf(examId)})) {
            while (c.moveToNext()) out.add(c.getLong(0));
        }
        return out;
    }

    public void deletePlanForExam(long examId) {
        getWritableDatabase().delete("plan_items", "exam_id = ?", new String[]{String.valueOf(examId)});
    }

    /** Alle Kalender-IDs, die die App selbst angelegt hat (um sie beim Import zu überspringen). */
    public java.util.Set<Long> ownEventIds() {
        java.util.Set<Long> out = new java.util.HashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT event_id FROM plan_items WHERE event_id IS NOT NULL UNION SELECT event_id FROM exams WHERE event_id IS NOT NULL",
                null)) {
            while (c.moveToNext()) out.add(c.getLong(0));
        }
        return out;
    }

    // -------------------------------------------------------------- Anwesenheit

    /** "on_time" oder "late", null wenn an dem Tag nicht eingecheckt. */
    public String attendance(LocalDate day) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT status FROM attendance WHERE meeting_date = ?",
                new String[]{day.toString()})) {
            return c.moveToFirst() ? c.getString(0) : null;
        }
    }

    public Map<LocalDate, String> attendanceBetween(LocalDate from, LocalDate to) {
        Map<LocalDate, String> out = new java.util.HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT meeting_date, status FROM attendance WHERE meeting_date BETWEEN ? AND ?",
                new String[]{from.toString(), to.toString()})) {
            while (c.moveToNext()) out.put(LocalDate.parse(c.getString(0)), c.getString(1));
        }
        return out;
    }

    public void checkIn(LocalDate day, String status) {
        ContentValues v = new ContentValues();
        v.put("meeting_date", day.toString());
        v.put("status", status);
        v.put("checked_at", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("attendance", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }
}
