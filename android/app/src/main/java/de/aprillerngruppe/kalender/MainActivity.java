package de.aprillerngruppe.kalender;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Startseite: Spruch des Tages, die nächsten 14 Tage, Klausuren. */
public class MainActivity extends Activity {

    private static final int CHECKIN_EARLY_MIN = 15;
    private static final int CHECKIN_GRACE_MIN = 5;
    private static final int COLOR_MEETING = Color.parseColor("#5B3DF5");
    private static final int COLOR_EXAM = Color.parseColor("#D64545");
    private YearMonth month = YearMonth.now();
    private LocalDate selected = LocalDate.now();
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private TextView status;
    private Prefs prefs;
    private Data db;
    private boolean syncing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        db = Data.get(this);
        ScrollView scroll = new ScrollView(this);
        root = Ui.column(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!prefs.isSetUp()) {
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        SyncJobService.schedule(this);
        render();
        runSync(false);
        runUpdateCheck(false);
    }

    @Override
    protected void onDestroy() {
        bg.shutdown();
        super.onDestroy();
    }

    private boolean askedForInstallPermission;

    /** Auto-Update: beim Öffnen höchstens einmal pro Stunde prüfen, laden und installieren. */
    void runUpdateCheck(boolean force) {
        bg.execute(() -> {
            String result = Updater.checkAndInstall(getApplicationContext(), force);
            ui.post(() -> {
                if (isFinishing()) return;
                if ("installing".equals(result)) {
                    Toast.makeText(this, Updater.lastMessage(this), Toast.LENGTH_LONG).show();
                } else if ("permission".equals(result) && !askedForInstallPermission) {
                    askedForInstallPermission = true;
                    new AlertDialog.Builder(this)
                            .setTitle("update da")
                            .setMessage("es gibt eine neue version. erlaub mir einmal, updates zu installieren, "
                                    + "dann aktualisiere ich mich ab jetzt selbst.")
                            .setNegativeButton("später", null)
                            .setPositiveButton("erlauben", (d, w) -> startActivity(new Intent(
                                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    android.net.Uri.parse("package:" + getPackageName()))))
                            .show();
                } else if (force) {
                    Toast.makeText(this, Updater.lastMessage(this), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void runSync(boolean toast) {
        if (syncing) return;
        syncing = true;
        if (status != null) status.setText("gleiche mit dem kalender ab …");
        bg.execute(() -> {
            CalendarSync.Report r = CalendarSync.sync(getApplicationContext());
            ui.post(() -> {
                syncing = false;
                if (isFinishing()) return;
                render();
                if (toast) Toast.makeText(this, r.summary(), Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void render() {
        root.removeAllViews();
        LocalDate today = LocalDate.now();
        setTitle("april kalender · " + prefs.displayName().toLowerCase(Locale.GERMAN));

        renderNextMeeting(today);

        // Monatskopf mit Navigation
        LinearLayout head = Ui.row(this);
        Button prev = Ui.button(this, "‹", v -> { month = month.minusMonths(1); render(); });
        Button next = Ui.button(this, "›", v -> { month = month.plusMonths(1); render(); });
        String mName = month.getMonth().getDisplayName(TextStyle.FULL, Locale.GERMAN).toLowerCase(Locale.GERMAN);
        TextView title = Ui.text(this, mName + " " + month.getYear(), 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(android.view.Gravity.CENTER);
        title.setOnClickListener(v -> { month = YearMonth.now(); selected = today; render(); });
        head.addView(prev);
        head.addView(title, Ui.weight1());
        head.addView(next);
        head.setPadding(0, Ui.dp(this, 10), 0, 0);
        root.addView(head);

        MonthView mv = new MonthView(this);
        LocalDate gridFrom = month.atDay(1).minusDays(7), gridTo = month.atEndOfMonth().plusDays(7);
        mv.setData(month, selected, dotsBetween(gridFrom, gridTo), attendanceMarks(gridFrom, gridTo, today));
        mv.setOnDaySelected(d -> {
            selected = d;
            if (!YearMonth.from(d).equals(month)) month = YearMonth.from(d);
            render();
        });
        root.addView(mv);
        root.addView(legend());

        renderDay(selected, today);

        for (String w : Planner.build(CalendarSync.toPlannerExams(db), db.openTopicsBySubject(), today).warnings) {
            TextView t = Ui.text(this, w, 14);
            t.setTextColor(Ui.WARN);
            root.addView(t);
        }

        LinearLayout actions = Ui.row(this);
        actions.addView(Ui.button(this, "+ klausur", v -> showExamDialog(null)), Ui.weight1());
        actions.addView(Ui.button(this, "fächer & themen", v -> startActivity(new Intent(this, SubjectsActivity.class))), Ui.weight1());
        root.addView(actions);
        LinearLayout actions2 = Ui.row(this);
        actions2.addView(Ui.button(this, "abgleichen", v -> runSync(true)), Ui.weight1());
        actions2.addView(Ui.button(this, "einstellungen", v -> startActivity(new Intent(this, SettingsActivity.class))), Ui.weight1());
        root.addView(actions2);

        renderExams(today);

        TextView spruch = Ui.text(this, Persona.spruch(today), 16);
        spruch.setTypeface(Typeface.DEFAULT_BOLD);
        View card = Ui.card(this, Ui.muted(this, "aprils spruch des tages"), spruch, Ui.muted(this, Persona.fact(today)));
        ((LinearLayout.LayoutParams) card.getLayoutParams()).topMargin = Ui.dp(this, 16);
        root.addView(card);

        status = Ui.muted(this, prefs.lastSyncMessage().isEmpty() ? "noch nicht abgeglichen" : prefs.lastSyncMessage());
        root.addView(status);
        TextView hint = Ui.muted(this, "alles landet in deinem kalender \"" + prefs.calendarName() + "\". claude sieht es über den "
                + "google-kalender-connector. trägt claude dort \"klausur mathe\" ein, plane ich beim nächsten abgleich "
                + "rückwärts, aber nur montags und dienstags.");
        hint.setPadding(0, Ui.dp(this, 8), 0, 0);
        root.addView(hint);
    }

    // ------------------------------------------------------------ Treffen

    private LocalDateTime meetingStart(LocalDate d) {
        return LocalDateTime.of(d, LocalTime.of(prefs.meetingHour(), prefs.meetingMinute()));
    }

    private LocalDateTime meetingEnd(LocalDate d) {
        return meetingStart(d).plusMinutes(prefs.meetingDurationMin());
    }

    private LocalDate nextMeetingDay(LocalDateTime now) {
        LocalDate d = now.toLocalDate();
        while (!(Planner.isMeetingDay(d) && meetingEnd(d).isAfter(now))) d = d.plusDays(1);
        return d;
    }

    private void renderNextMeeting(LocalDate today) {
        LocalDateTime now = LocalDateTime.now();
        LocalDate d = nextMeetingDay(now);
        LocalDateTime start = meetingStart(d);
        String day = d.equals(today) ? "heute" : d.equals(today.plusDays(1)) ? "morgen"
                : d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN).toLowerCase(Locale.GERMAN)
                + " " + d.format(DateTimeFormatter.ofPattern("d.M."));
        TextView big = Ui.text(this, day + ", " + fmtTime(start.toLocalTime()) + " bis " + fmtTime(meetingEnd(d).toLocalTime()), 20);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        List<View> parts = new ArrayList<>();
        parts.add(Ui.muted(this, "nächstes treffen"));
        parts.add(big);

        long mins = java.time.Duration.between(now, start).toMinutes();
        String att = db.attendance(d);
        boolean windowOpen = d.equals(today) && !now.isBefore(start.minusMinutes(CHECKIN_EARLY_MIN)) && now.isBefore(meetingEnd(d));
        if (att != null) {
            TextView t = Ui.text(this, "on_time".equals(att) ? "du bist eingecheckt, pünktlich. slay." : "eingecheckt, aber zu spät.", 15);
            t.setTextColor(Color.parseColor("on_time".equals(att) ? "#1F9D55" : "#C27C0E"));
            parts.add(t);
        } else if (windowOpen) {
            parts.add(Ui.button(this, "ich bin da", v -> {
                LocalDateTime n = LocalDateTime.now();
                String st = n.isAfter(meetingStart(d).plusMinutes(CHECKIN_GRACE_MIN)) ? "late" : "on_time";
                db.checkIn(d, st);
                Toast.makeText(this, "on_time".equals(st) ? "pünktlich, slay." : "da, aber zu spät. nächstes mal früher.",
                        Toast.LENGTH_SHORT).show();
                render();
            }));
        } else if (mins > 0) {
            parts.add(Ui.muted(this, "noch " + (mins >= 1440 ? (mins / 1440) + " tage" : (mins / 60) + " h " + (mins % 60) + " min")
                    + ". einchecken geht ab " + CHECKIN_EARLY_MIN + " minuten vorher."));
        }
        int[] stats = attendanceStats(today);
        if (stats[0] > 0) {
            parts.add(Ui.muted(this, "bisher: " + stats[1] + " von " + stats[0] + " treffen da, davon " + stats[2] + " pünktlich."));
        }
        root.addView(Ui.card(this, parts.toArray(new View[0])));
    }

    /** {vergangene treffen, da, pünktlich} seit Installation. */
    private int[] attendanceStats(LocalDate today) {
        LocalDate from = LocalDate.parse(prefs.startDate());
        Map<LocalDate, String> att = db.attendanceBetween(from, today);
        int total = 0, present = 0, onTime = 0;
        LocalDateTime now = LocalDateTime.now();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            if (!Planner.isMeetingDay(d)) continue;
            String a = att.get(d);
            if (a == null && meetingEnd(d).isAfter(now)) continue; // läuft noch oder kommt noch
            total++;
            if (a != null) present++;
            if ("on_time".equals(a)) onTime++;
        }
        return new int[]{total, present, onTime};
    }

    private Map<LocalDate, Boolean> attendanceMarks(LocalDate from, LocalDate to, LocalDate today) {
        Map<LocalDate, Boolean> out = new HashMap<>();
        LocalDate start = LocalDate.parse(prefs.startDate());
        Map<LocalDate, String> att = db.attendanceBetween(from, to);
        LocalDateTime now = LocalDateTime.now();
        for (LocalDate d = from; !d.isAfter(to) && !d.isAfter(today); d = d.plusDays(1)) {
            if (!Planner.isMeetingDay(d)) continue;
            if (att.containsKey(d)) out.put(d, true);
            else if (!d.isBefore(start) && meetingEnd(d).isBefore(now)) out.put(d, false);
        }
        return out;
    }

    // ------------------------------------------------------------ Kalender-Daten

    private Map<LocalDate, List<Integer>> dotsBetween(LocalDate from, LocalDate to) {
        Map<LocalDate, List<Integer>> out = new HashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (Planner.isMeetingDay(d)) out.computeIfAbsent(d, k -> new ArrayList<>()).add(COLOR_MEETING);
        }
        for (Data.ExamRow e : db.exams()) {
            if (!e.date.isBefore(from) && !e.date.isAfter(to)) {
                out.computeIfAbsent(e.date, k -> new ArrayList<>()).add(0, COLOR_EXAM);
            }
        }
        for (Data.PlanRow p : db.planBetween(from, to)) {
            out.computeIfAbsent(p.date, k -> new ArrayList<>()).add(colorFor(p.kind));
        }
        return out;
    }

    private View legend() {
        LinearLayout l = Ui.row(this);
        l.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        String[] names = {"treffen", "klausur", "lernblock", "schreibtag", "wiederholung"};
        int[] colors = {COLOR_MEETING, COLOR_EXAM, colorFor("lernblock"), colorFor("schreibtag"), colorFor("wiederholung")};
        for (int i = 0; i < names.length; i++) {
            TextView t = Ui.text(this, "● " + names[i] + "  ", 11);
            t.setTextColor(colors[i]);
            l.addView(t);
        }
        return l;
    }

    private void renderDay(LocalDate d, LocalDate today) {
        List<View> parts = new ArrayList<>();
        String day = d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN).toLowerCase(Locale.GERMAN)
                + ", " + d.format(DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMAN)).toLowerCase(Locale.GERMAN);
        TextView head = Ui.text(this, (d.equals(today) ? "heute, " : "") + day, 17);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        parts.add(head);

        boolean any = false;
        for (Data.ExamRow e : db.exams()) {
            if (!e.date.equals(d)) continue;
            parts.add(line("klausur " + e.subject + (e.title.isEmpty() ? "" : ": " + e.title), COLOR_EXAM, true));
            any = true;
        }
        if (Planner.isMeetingDay(d)) {
            any = true;
            String a = db.attendance(d);
            String suffix = a == null ? "" : "on_time".equals(a) ? "  ✓ pünktlich" : "  ✓ zu spät";
            Boolean missed = attendanceMarks(d, d, today).get(d);
            if (a == null && Boolean.FALSE.equals(missed)) suffix = "  ✕ verpasst";
            parts.add(line(fmtTime(meetingStart(d).toLocalTime()) + " bis " + fmtTime(meetingEnd(d).toLocalTime())
                    + "  festes treffen" + suffix, COLOR_MEETING, true));
            int half = prefs.meetingDurationMin() / Planner.UNITS_PER_MEETING;
            for (Data.PlanRow p : db.planBetween(d, d)) {
                LocalTime s = meetingStart(d).toLocalTime().plusMinutes((long) half * p.slot);
                LocalTime e = s.plusMinutes((long) half * p.units);
                CheckBox cb = new CheckBox(this);
                cb.setText(fmtTime(s) + " bis " + fmtTime(e) + "  " + p.title);
                cb.setChecked(p.done);
                cb.setTextColor(colorFor(p.kind));
                cb.setOnCheckedChangeListener((btn, checked) -> bg.execute(() -> CalendarSync.setDone(getApplicationContext(), p, checked)));
                parts.add(cb);
            }
        }
        if (!any) parts.add(Ui.muted(this, "kein treffen, kein plan. trotzdem nicht chillen."));
        View card = Ui.card(this, parts.toArray(new View[0]));
        ((LinearLayout.LayoutParams) card.getLayoutParams()).topMargin = Ui.dp(this, 4);
        root.addView(card);
    }

    private TextView line(String s, int color, boolean bold) {
        TextView t = Ui.text(this, s, 15);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        return t;
    }

    private static String fmtTime(LocalTime t) {
        return String.format(Locale.GERMAN, "%02d:%02d", t.getHour(), t.getMinute());
    }

    private static int colorFor(String kind) {
        switch (kind) {
            case "schreibtag": return Color.parseColor("#E08A00");
            case "wiederholung": return Color.parseColor("#1F9D55");
            default: return Color.parseColor("#2A7BD6");
        }
    }

    private void renderExams(LocalDate today) {
        root.addView(Ui.heading(this, "klausuren"));
        boolean any = false;
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        for (Data.ExamRow e : db.exams()) {
            if (e.date.isBefore(today)) continue;
            any = true;
            long days = java.time.temporal.ChronoUnit.DAYS.between(today, e.date);
            TextView t = Ui.text(this, e.date.format(fmt) + "  " + e.subject + (e.title.isEmpty() ? "" : ": " + e.title)
                    + "  (noch " + days + " tage)", 15);
            t.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            t.setOnClickListener(v -> showExamDialog(e));
            root.addView(t);
        }
        if (!any) root.addView(Ui.muted(this, "keine klausuren eingetragen. ohne klausuren kein plan."));
    }

    // ------------------------------------------------------------ Klausur-Dialog

    private void showExamDialog(Data.ExamRow existing) {
        List<Data.Subject> subjects = db.subjects();
        LinearLayout form = Ui.column(this);

        form.addView(Ui.muted(this, "fach"));
        Spinner spinner = new Spinner(this);
        List<String> names = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < subjects.size(); i++) {
            names.add(subjects.get(i).name);
            if (existing != null && subjects.get(i).id == existing.subjectId) selected = i;
        }
        names.add("neues fach …");
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        spinner.setSelection(selected);
        form.addView(spinner);
        EditText newSubject = new EditText(this);
        newSubject.setHint("neues fach, z. b. mathe");
        newSubject.setVisibility(subjects.isEmpty() ? View.VISIBLE : View.GONE);
        form.addView(newSubject);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                newSubject.setVisibility(pos == subjects.size() ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });

        final LocalDate[] date = {existing != null ? existing.date : LocalDate.now().plusDays(14)};
        Button dateBtn = new Button(this);
        dateBtn.setAllCaps(false);
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        dateBtn.setText("datum: " + date[0].format(fmt));
        dateBtn.setOnClickListener(v -> new DatePickerDialog(this, (picker, y, m, d) -> {
            date[0] = LocalDate.of(y, m + 1, d);
            dateBtn.setText("datum: " + date[0].format(fmt));
        }, date[0].getYear(), date[0].getMonthValue() - 1, date[0].getDayOfMonth()).show());
        form.addView(dateBtn);

        EditText title = new EditText(this);
        title.setHint("stoff, z. b. analysis (optional)");
        title.setInputType(InputType.TYPE_CLASS_TEXT);
        if (existing != null) title.setText(existing.title);
        form.addView(title);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "klausur eintragen" : "klausur bearbeiten")
                .setView(form)
                .setNegativeButton("abbrechen", null)
                .setPositiveButton("speichern", (dlg, which) -> {
                    String subjectName;
                    int pos = spinner.getSelectedItemPosition();
                    if (pos == subjects.size() || subjects.isEmpty()) {
                        subjectName = newSubject.getText().toString().trim();
                    } else {
                        subjectName = subjects.get(pos).name;
                    }
                    if (subjectName.isEmpty()) {
                        Toast.makeText(this, "ein fach brauch ich schon.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String t = title.getText().toString().trim();
                    bg.execute(() -> {
                        long sid = db.ensureSubject(subjectName);
                        if (existing == null) {
                            db.addExam(sid, date[0], t, null);
                        } else {
                            db.updateExam(existing.id, sid, date[0], t);
                            for (Data.ExamRow e : db.exams()) {
                                if (e.id == existing.id) CalendarSync.updateExamEvent(getApplicationContext(), e);
                            }
                        }
                        ui.post(() -> runSync(true));
                    });
                });
        if (existing != null) {
            b.setNeutralButton("löschen", (dlg, which) -> new AlertDialog.Builder(this)
                    .setMessage("klausur und den plan dafür löschen, auch im kalender?")
                    .setNegativeButton("nein", null)
                    .setPositiveButton("löschen", (d2, w2) -> bg.execute(() -> {
                        CalendarSync.deleteExamEverywhere(getApplicationContext(), existing.id);
                        ui.post(() -> runSync(true));
                    }))
                    .show());
        }
        b.show();
    }
}
