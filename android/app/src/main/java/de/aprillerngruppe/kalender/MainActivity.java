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

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Startseite: Spruch des Tages, die nächsten 14 Tage, Klausuren. */
public class MainActivity extends Activity {

    private static final int DAYS = 14;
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
    }

    @Override
    protected void onDestroy() {
        bg.shutdown();
        super.onDestroy();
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

        TextView spruch = Ui.text(this, Persona.spruch(today), 18);
        spruch.setTypeface(Typeface.DEFAULT_BOLD);
        TextView fact = Ui.muted(this, Persona.fact(today));
        fact.setPadding(0, Ui.dp(this, 8), 0, 0);
        root.addView(Ui.card(this, Ui.muted(this, "aprils spruch des tages"), spruch, fact));

        status = Ui.muted(this, prefs.lastSyncMessage().isEmpty() ? "noch nicht abgeglichen" : prefs.lastSyncMessage());
        root.addView(status);
        List<Planner.Exam> exams = CalendarSync.toPlannerExams(db);
        for (String w : Planner.build(exams, db.openTopicsBySubject(), today).warnings) {
            TextView t = Ui.text(this, w, 14);
            t.setTextColor(Ui.WARN);
            root.addView(t);
        }

        LinearLayout actions = Ui.row(this);
        Button add = Ui.button(this, "+ klausur", v -> showExamDialog(null));
        Button subjects = Ui.button(this, "fächer & themen", v -> startActivity(new Intent(this, SubjectsActivity.class)));
        actions.addView(add, Ui.weight1());
        actions.addView(subjects, Ui.weight1());
        root.addView(actions);
        LinearLayout actions2 = Ui.row(this);
        actions2.addView(Ui.button(this, "jetzt abgleichen", v -> runSync(true)), Ui.weight1());
        actions2.addView(Ui.button(this, "einstellungen", v -> startActivity(new Intent(this, SettingsActivity.class))), Ui.weight1());
        root.addView(actions2);

        renderDays(today);
        renderExams(today);

        TextView hint = Ui.muted(this, "alles landet in deinem kalender \"" + prefs.calendarName() + "\". claude sieht es über den "
                + "google-kalender-connector. trägt claude dort \"klausur mathe\" ein, plane ich beim nächsten abgleich rückwärts.");
        hint.setPadding(0, Ui.dp(this, 20), 0, 0);
        root.addView(hint);
    }

    private void renderDays(LocalDate today) {
        root.addView(Ui.heading(this, "die nächsten " + DAYS + " tage"));
        LocalDate end = today.plusDays(DAYS - 1);
        List<Data.PlanRow> items = db.planBetween(today, end);
        List<Data.ExamRow> exams = db.exams();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("d.M.");
        String meetingTime = String.format(Locale.GERMAN, "%02d:%02d", prefs.meetingHour(), prefs.meetingMinute());

        for (LocalDate d = today; !d.isAfter(end); d = d.plusDays(1)) {
            List<View> lines = new ArrayList<>();
            boolean meeting = d.getDayOfWeek() == DayOfWeek.MONDAY || d.getDayOfWeek() == DayOfWeek.TUESDAY;
            if (meeting) lines.add(kindLine(meetingTime + " festes treffen", "#5B3DF5"));
            for (Data.ExamRow e : exams) {
                if (e.date.equals(d)) {
                    lines.add(kindLine("klausur " + e.subject + (e.title.isEmpty() ? "" : ": " + e.title), "#D64545"));
                }
            }
            for (Data.PlanRow p : items) {
                if (!p.date.equals(d)) continue;
                CheckBox cb = new CheckBox(this);
                cb.setText(p.title);
                cb.setChecked(p.done);
                cb.setTextColor(colorFor(p.kind));
                cb.setOnCheckedChangeListener((btn, checked) -> bg.execute(() -> CalendarSync.setDone(getApplicationContext(), p, checked)));
                lines.add(cb);
            }
            if (lines.isEmpty()) continue;
            String day = d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN).toLowerCase(Locale.GERMAN);
            TextView head = Ui.text(this, (d.equals(today) ? "heute, " : "") + day + " " + d.format(fmt), 15);
            head.setTypeface(Typeface.DEFAULT_BOLD);
            List<View> all = new ArrayList<>();
            all.add(head);
            all.addAll(lines);
            root.addView(Ui.card(this, all.toArray(new View[0])));
        }
    }

    private TextView kindLine(String s, String color) {
        TextView t = Ui.text(this, s, 15);
        t.setTextColor(Color.parseColor(color));
        t.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        return t;
    }

    private static int colorFor(String kind) {
        switch (kind) {
            case "schreibtag": return Color.parseColor("#C27C0E");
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
