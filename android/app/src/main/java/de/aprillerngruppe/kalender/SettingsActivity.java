package de.aprillerngruppe.kalender;

import android.Manifest;
import android.app.Activity;
import android.app.TimePickerDialog;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.text.InputType;
import android.widget.LinearLayout;

import java.util.List;
import java.util.Locale;

/** Einrichtung: wer bin ich, welcher Kalender, Treffen. */
public class SettingsActivity extends Activity {

    private static final int REQ_CAL = 1;
    private Prefs prefs;
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        ScrollView scroll = new ScrollView(this);
        root = Ui.column(this);
        scroll.addView(root);
        setContentView(scroll);
        if (!CalendarSync.hasPermission(this)) {
            requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, REQ_CAL);
        }
        render();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        render();
    }

    private void render() {
        root.removeAllViews();
        root.addView(Ui.text(this, "hey, ich bin april. kurz einrichten, dann wird gelernt.", 17));

        root.addView(Ui.heading(this, "wer bist du?"));
        RadioGroup who = new RadioGroup(this);
        RadioButton shaqy = new RadioButton(this);
        shaqy.setText("shaqy (13. klasse, abitur)");
        shaqy.setId(1);
        RadioButton kimmi = new RadioButton(this);
        kimmi.setText("kimmi (12. klasse)");
        kimmi.setId(2);
        who.addView(shaqy);
        who.addView(kimmi);
        if ("shaqy".equals(prefs.user())) who.check(1);
        if ("kimmi".equals(prefs.user())) who.check(2);
        root.addView(who);

        root.addView(Ui.heading(this, "in welchen kalender?"));
        Spinner calSpinner = new Spinner(this);
        List<CalendarSync.CalendarInfo> cals = CalendarSync.writableCalendars(this);
        if (!CalendarSync.hasPermission(this)) {
            root.addView(Ui.muted(this, "ich brauche zugriff auf deinen kalender, sonst kann ich nichts eintragen."));
            root.addView(Ui.button(this, "kalender-zugriff erlauben", v -> requestPermissions(
                    new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, REQ_CAL)));
        } else if (cals.isEmpty()) {
            root.addView(Ui.muted(this, "kein beschreibbarer kalender gefunden. leg in der google-kalender-app einen an "
                    + "oder füg dein google-konto hinzu."));
        } else {
            calSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, cals));
            for (int i = 0; i < cals.size(); i++) {
                if (cals.get(i).id == prefs.calendarId()) calSpinner.setSelection(i);
            }
            root.addView(calSpinner);
            root.addView(Ui.muted(this, "nimm einen google-kalender, damit claude ihn über den google-kalender-connector sieht. "
                    + "tipp: leg in google kalender einen eigenen kalender \"april lerngruppe\" an und wähl den hier."));
        }

        root.addView(Ui.heading(this, "feste treffen (montag und dienstag)"));
        CheckBox meetings = new CheckBox(this);
        meetings.setText("treffen als serientermin eintragen");
        meetings.setChecked(prefs.meetingsEnabled());
        root.addView(meetings);
        root.addView(Ui.muted(this, "teilt ihr euch einen kalender, sollte das nur eine person anhaken, sonst steht das treffen doppelt drin."));
        final int[] time = {prefs.meetingHour(), prefs.meetingMinute()};
        Button timeBtn = new Button(this);
        timeBtn.setAllCaps(false);
        timeBtn.setText(String.format(Locale.GERMAN, "uhrzeit: %02d:%02d", time[0], time[1]));
        timeBtn.setOnClickListener(v -> new TimePickerDialog(this, (p, h, m) -> {
            time[0] = h;
            time[1] = m;
            timeBtn.setText(String.format(Locale.GERMAN, "uhrzeit: %02d:%02d", h, m));
        }, time[0], time[1], true).show());
        root.addView(timeBtn);
        LinearLayout durRow = Ui.row(this);
        TextView durLabel = Ui.muted(this, "dauer in minuten: ");
        EditText dur = new EditText(this);
        dur.setInputType(InputType.TYPE_CLASS_NUMBER);
        dur.setText(String.valueOf(prefs.meetingDurationMin()));
        durRow.addView(durLabel);
        durRow.addView(dur, Ui.weight1());
        root.addView(durRow);

        Button save = Ui.button(this, "speichern", v -> {
            int checked = who.getCheckedRadioButtonId();
            if (checked != 1 && checked != 2) {
                Toast.makeText(this, "sag mir erst, wer du bist.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (cals.isEmpty() || calSpinner.getSelectedItem() == null) {
                Toast.makeText(this, "ohne kalender geht es nicht.", Toast.LENGTH_SHORT).show();
                return;
            }
            int minutes;
            try {
                minutes = Integer.parseInt(dur.getText().toString().trim());
            } catch (NumberFormatException e) {
                minutes = 90;
            }
            minutes = Math.max(15, Math.min(minutes, 600));
            prefs.setUser(checked == 1 ? "shaqy" : "kimmi");
            CalendarSync.CalendarInfo cal = (CalendarSync.CalendarInfo) calSpinner.getSelectedItem();
            if (cal.id != prefs.calendarId()) prefs.setCalendar(cal.id, cal.name);
            prefs.setMeetingsEnabled(meetings.isChecked());
            if (time[0] != prefs.meetingHour() || time[1] != prefs.meetingMinute()
                    || minutes != prefs.meetingDurationMin()) {
                prefs.setForceRebuild(true);
            }
            prefs.setMeetingTime(time[0], time[1]);
            prefs.setMeetingDurationMin(minutes);
            Toast.makeText(this, "gespeichert. jetzt wird geplant.", Toast.LENGTH_SHORT).show();
            finish();
        });
        root.addView(save);

        root.addView(Ui.heading(this, "app-updates"));
        root.addView(Ui.muted(this, "version " + Updater.currentVersionName(this) + ". ich prüfe automatisch auf github, ob es "
                + "eine neue version gibt, und installiere sie selbst."
                + (Updater.lastMessage(this).isEmpty() ? "" : "\n" + Updater.lastMessage(this))));
        if (!Updater.canInstall(this)) {
            root.addView(Ui.button(this, "updates erlauben", v -> startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:" + getPackageName())))));
        }
        root.addView(Ui.button(this, "jetzt nach updates suchen", v -> {
            Toast.makeText(this, "suche …", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                Updater.checkAndInstall(getApplicationContext(), true);
                runOnUiThread(() -> {
                    Toast.makeText(this, Updater.lastMessage(this), Toast.LENGTH_LONG).show();
                    render();
                });
            }).start();
        }));
    }
}
