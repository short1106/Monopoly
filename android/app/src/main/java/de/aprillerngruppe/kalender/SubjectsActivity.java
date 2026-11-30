package de.aprillerngruppe.kalender;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Fächer, Themen und Schwächen. Daraus verteilt April die Lernblöcke. */
public class SubjectsActivity extends Activity {

    private LinearLayout root;
    private Data db;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = Data.get(this);
        ScrollView scroll = new ScrollView(this);
        root = Ui.column(this);
        scroll.addView(root);
        setContentView(scroll);
        render();
    }

    private void render() {
        root.removeAllViews();
        root.addView(Ui.muted(this, "ehrlich eintragen, auch die schwächen. schwächen kommen in die frühesten lernblöcke, "
                + "damit danach noch zeit zum wiederholen bleibt. tippen = sitzt, lange drücken = löschen."));
        root.addView(Ui.button(this, "+ fach", v -> askText("neues fach", "z. b. mathe", name -> {
            db.ensureSubject(name);
            render();
        })));

        for (Data.Subject s : db.subjects()) {
            root.addView(Ui.heading(this, s.name));
            for (Data.TopicRow t : db.topics(s.id)) {
                TextView tv = Ui.text(this, (t.weak ? "schwäche: " : "thema: ") + t.name + (t.done ? "  (sitzt)" : ""), 15);
                tv.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
                if (t.done) tv.setPaintFlags(tv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                if (t.weak && !t.done) tv.setTextColor(0xFFD64545);
                tv.setOnClickListener(v -> {
                    db.toggleTopicDone(t.id);
                    render();
                });
                tv.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(this).setMessage("\"" + t.name + "\" löschen?")
                            .setNegativeButton("nein", null)
                            .setPositiveButton("löschen", (d, w) -> {
                                db.deleteTopic(t.id);
                                render();
                            }).show();
                    return true;
                });
                root.addView(tv);
            }
            LinearLayout row = Ui.row(this);
            row.addView(Ui.button(this, "+ thema", v -> addTopic(s)), Ui.weight1());
            row.addView(Ui.button(this, "fach löschen", v -> new AlertDialog.Builder(this)
                    .setMessage(s.name + " mit allen themen und klausuren löschen?")
                    .setNegativeButton("nein", null)
                    .setPositiveButton("löschen", (d, w) -> {
                        for (Data.ExamRow e : db.exams()) {
                            if (e.subjectId == s.id) CalendarSync.deleteExamEverywhere(this, e.id);
                        }
                        db.deleteSubject(s.id);
                        render();
                    }).show()), Ui.weight1());
            root.addView(row);
        }
    }

    private void addTopic(Data.Subject s) {
        LinearLayout form = Ui.column(this);
        EditText name = new EditText(this);
        name.setHint("thema, das dran ist");
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        CheckBox weak = new CheckBox(this);
        weak.setText("das ist eine schwäche");
        form.addView(name);
        form.addView(weak);
        new AlertDialog.Builder(this).setTitle("thema für " + s.name).setView(form)
                .setNegativeButton("abbrechen", null)
                .setPositiveButton("hinzufügen", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) {
                        Toast.makeText(this, "thema fehlt.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    db.addTopic(s.id, n, weak.isChecked());
                    render();
                }).show();
    }

    private interface OnText {
        void ok(String s);
    }

    private void askText(String title, String hint, OnText cb) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout box = Ui.column(this);
        box.addView(input);
        new AlertDialog.Builder(this).setTitle(title).setView(box)
                .setNegativeButton("abbrechen", null)
                .setPositiveButton("ok", (d, w) -> {
                    String s = input.getText().toString().trim();
                    if (!s.isEmpty()) cb.ok(s);
                }).show();
    }
}
