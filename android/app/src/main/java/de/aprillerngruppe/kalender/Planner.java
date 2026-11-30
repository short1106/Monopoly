package de.aprillerngruppe.kalender;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aprils Rückwärtsplanung, nur an den festen Treffen (Montag und Dienstag).
 *
 * Jedes Treffen hat zwei Hälften. Von jeder Klausur aus wird rückwärts über die Treffen verteilt:
 *   letztes Treffen vor der Klausur: Fehler vom Schreibtag aufarbeiten, letzter Check
 *   Treffen davor: Schreibtag (Probeklausur unter Echtbedingungen, ganzes Treffen)
 *   davor: große Wiederholung und Lernblöcke, die frühesten Lernblöcke bekommen die Schwächen.
 * Andere Wochentage bekommen nie Planeinträge.
 */
public final class Planner {

    /** Hälften pro Treffen. */
    public static final int UNITS_PER_MEETING = 2;
    private static final int MIN_BLOCKS = 3;
    private static final int MAX_BLOCKS = 8;

    private Planner() {
    }

    public static boolean isMeetingDay(LocalDate d) {
        return d.getDayOfWeek() == DayOfWeek.MONDAY || d.getDayOfWeek() == DayOfWeek.TUESDAY;
    }

    public static final class Exam {
        public final long id;
        public final long subjectId;
        public final String subject;
        public final LocalDate date;
        public final String title;

        public Exam(long id, long subjectId, String subject, LocalDate date, String title) {
            this.id = id;
            this.subjectId = subjectId;
            this.subject = subject;
            this.date = date;
            this.title = title == null ? "" : title;
        }
    }

    public static final class Item {
        public final LocalDate date;
        public final String kind;
        public final String title;
        public final long examId;
        /** Erste belegte Hälfte im Treffen (0 oder 1). */
        public final int slot;
        /** Belegte Hälften (1, Schreibtag 2). */
        public final int units;

        Item(LocalDate date, String kind, String title, long examId, int slot, int units) {
            this.date = date;
            this.kind = kind;
            this.title = title;
            this.examId = examId;
            this.slot = slot;
            this.units = units;
        }

        /** Eindeutiger Schlüssel, um Termine beim Neuplanen wiederzuerkennen. */
        public String key() {
            return kind + "|" + examId + "|" + date + "|" + slot + "|" + title;
        }
    }

    public static final class Result {
        public final List<Item> items = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }

    private static final class Wanted {
        final int prio;
        final int index; // gewünschtes Treffen, 0 = letztes vor der Klausur
        final String kind;
        final String title;
        final int units;

        Wanted(int prio, int index, String kind, String title, int units) {
            this.prio = prio;
            this.index = index;
            this.kind = kind;
            this.title = title;
            this.units = units;
        }
    }

    public static Result build(List<Exam> exams, Map<Long, List<String>> topicsBySubject, LocalDate today) {
        Result result = new Result();
        Map<LocalDate, Integer> load = new HashMap<>();
        List<Exam> upcoming = new ArrayList<>();
        Set<LocalDate> examDays = new HashSet<>();
        for (Exam e : exams) {
            if (e.date.isAfter(today)) {
                upcoming.add(e);
                examDays.add(e.date);
            }
        }
        upcoming.sort(Comparator.comparing(e -> e.date));
        DateTimeFormatter dm = DateTimeFormatter.ofPattern("dd.MM.");

        for (Exam exam : upcoming) {
            // Treffen zwischen heute und dem Tag vor der Klausur, nächstes zuerst.
            List<LocalDate> meetings = new ArrayList<>();
            for (LocalDate d = exam.date.minusDays(1); !d.isBefore(today); d = d.minusDays(1)) {
                if (isMeetingDay(d) && !examDays.contains(d)) meetings.add(d);
            }
            List<String> topics = topicsBySubject.getOrDefault(exam.subjectId, Collections.emptyList());
            int nBlocks = Math.max(MIN_BLOCKS, Math.min(MAX_BLOCKS, topics.size() + 2));
            String subj = exam.subject.toLowerCase();

            List<Wanted> wanted = new ArrayList<>();
            wanted.add(new Wanted(0, 0, "wiederholung",
                    "wiederholung " + subj + ": fehler vom schreibtag aufarbeiten, letzter check", 1));
            wanted.add(new Wanted(1, 1, "schreibtag",
                    "schreibtag " + subj + ": probeklausur unter echtbedingungen", 2));
            wanted.add(new Wanted(4, 2, "wiederholung",
                    "wiederholung " + subj + ": große wiederholung, alles einmal durch", 1));
            // Block i = 0 liegt am nächsten zur Klausur. Die frühesten Blöcke bekommen die ersten Themen.
            for (int i = 0; i < nBlocks; i++) {
                int fromEarliest = nBlocks - 1 - i;
                String topic = topics.isEmpty()
                        ? (exam.title.isEmpty() ? "stoff durcharbeiten" : exam.title)
                        : topics.get(fromEarliest % topics.size());
                int index = 2 + (i + 1) / 2; // zwei Blöcke pro Treffen, das erste teilt sich mit der Wiederholung
                int prio = i < 2 ? 3 : 5;
                wanted.add(new Wanted(prio, index, "lernblock", "lernblock " + subj + ": " + topic, 1));
            }
            wanted.sort(Comparator.<Wanted>comparingInt(w -> w.prio).thenComparingInt(w -> w.index));

            int dropped = 0;
            boolean compressed = false;
            for (Wanted w : wanted) {
                if (w.index >= meetings.size()) compressed = true;
                LocalDate slotDay = findMeeting(meetings, w.index, w.units, load);
                if (slotDay == null) {
                    dropped++;
                    continue;
                }
                int used = load.getOrDefault(slotDay, 0);
                load.put(slotDay, used + w.units);
                result.items.add(new Item(slotDay, w.kind, w.title, exam.id, used, w.units));
            }
            if (compressed || dropped > 0) {
                String msg = exam.subject + " am " + exam.date.format(dm) + " ist knapp, bis dahin gibt es nur "
                        + meetings.size() + " treffen";
                if (dropped > 0) msg += ", " + dropped + " termine passen nicht mehr rein";
                result.warnings.add(msg);
            }
        }
        result.items.sort(Comparator.<Item, LocalDate>comparing(i -> i.date).thenComparingInt(i -> i.slot));
        return result;
    }

    /** Sucht ab dem gewünschten Treffen erst weiter zurück (früher), dann näher zur Klausur. */
    static LocalDate findMeeting(List<LocalDate> meetings, int index, int units, Map<LocalDate, Integer> load) {
        if (meetings.isEmpty()) return null;
        int start = Math.min(index, meetings.size() - 1);
        List<Integer> order = new ArrayList<>();
        for (int i = start; i < meetings.size(); i++) order.add(i);
        for (int i = start - 1; i >= 0; i--) order.add(i);
        for (int i : order) {
            LocalDate d = meetings.get(i);
            if (load.getOrDefault(d, 0) + units <= UNITS_PER_MEETING) return d;
        }
        return null;
    }
}
