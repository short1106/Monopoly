package de.aprillerngruppe.kalender;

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
 * Aprils Rückwärtsplanung, gleiche Regeln wie in der Web-App (app/planner.py).
 * Von jeder Klausur aus rückwärts: Wiederholungen, Schreibtag, Lernblöcke.
 * Höchstens zwei Termine pro Tag, an Klausurtagen keine.
 */
public final class Planner {

    public static final int MAX_PER_DAY = 2;
    private static final int[] LERNBLOCK_OFFSETS = {4, 6, 9, 11, 13, 16, 18, 20};
    private static final int MIN_BLOCKS = 3;

    // {Tage vorher, Priorität} + Art + Text
    private static final int[][] FIXED = {{1, 0}, {3, 1}, {2, 2}, {7, 4}};
    private static final String[] FIXED_KIND = {"wiederholung", "schreibtag", "wiederholung", "wiederholung"};
    private static final String[] FIXED_TEXT = {
            "letzter check, nur noch wiederholen, nix neues",
            "probeklausur unter echtbedingungen schreiben",
            "fehler vom schreibtag aufarbeiten",
            "große wiederholung, alles einmal durch",
    };

    private Planner() {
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

        Item(LocalDate date, String kind, String title, long examId) {
            this.date = date;
            this.kind = kind;
            this.title = title;
            this.examId = examId;
        }

        /** Eindeutiger Schlüssel, um Termine beim Neuplanen wiederzuerkennen. */
        public String key() {
            return kind + "|" + examId + "|" + date + "|" + title;
        }
    }

    public static final class Result {
        public final List<Item> items = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }

    private static final class Wanted {
        final int prio;
        final int offset;
        final String kind;
        final String title;

        Wanted(int prio, int offset, String kind, String title) {
            this.prio = prio;
            this.offset = offset;
            this.kind = kind;
            this.title = title;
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
            LocalDate latest = exam.date.minusDays(1);
            List<String> topics = topicsBySubject.getOrDefault(exam.subjectId, Collections.emptyList());
            int nBlocks = Math.max(MIN_BLOCKS, Math.min(LERNBLOCK_OFFSETS.length, topics.size() + 2));
            String subj = exam.subject.toLowerCase();

            List<Wanted> wanted = new ArrayList<>();
            for (int i = 0; i < FIXED.length; i++) {
                wanted.add(new Wanted(FIXED[i][1], FIXED[i][0], FIXED_KIND[i],
                        FIXED_KIND[i] + " " + subj + ": " + FIXED_TEXT[i]));
            }
            // Früheste Blöcke bekommen die ersten Themen (Schwächen), damit Zeit zum Wiederholen bleibt.
            for (int i = 0; i < nBlocks; i++) {
                int offset = LERNBLOCK_OFFSETS[nBlocks - 1 - i];
                String topic = topics.isEmpty()
                        ? (exam.title.isEmpty() ? "stoff durcharbeiten" : exam.title)
                        : topics.get(i % topics.size());
                int prio = offset <= 6 ? 3 : 5;
                wanted.add(new Wanted(prio, offset, "lernblock", "lernblock " + subj + ": " + topic));
            }
            wanted.sort(Comparator.<Wanted>comparingInt(w -> w.prio).thenComparingInt(w -> w.offset));

            int dropped = 0;
            boolean compressed = false;
            for (Wanted w : wanted) {
                LocalDate desired = exam.date.minusDays(w.offset);
                if (desired.isBefore(today)) {
                    compressed = true;
                }
                LocalDate slot = findSlot(desired, today, latest, load, examDays);
                if (slot == null) {
                    dropped++;
                    continue;
                }
                load.merge(slot, 1, Integer::sum);
                result.items.add(new Item(slot, w.kind, w.title, exam.id));
            }
            if (compressed || dropped > 0) {
                String msg = exam.subject + " am " + exam.date.format(dm) + " ist knapp, plan wurde zusammengeschoben";
                if (dropped > 0) {
                    msg += ", " + dropped + " termine passen nicht mehr rein";
                }
                result.warnings.add(msg);
            }
        }
        result.items.sort(Comparator.<Item, LocalDate>comparing(i -> i.date).thenComparing(i -> i.kind).thenComparing(i -> i.title));
        return result;
    }

    static LocalDate findSlot(LocalDate desired, LocalDate today, LocalDate latest,
                              Map<LocalDate, Integer> load, Set<LocalDate> blocked) {
        if (latest.isBefore(today)) {
            return null;
        }
        LocalDate start = desired.isBefore(today) ? today : desired;
        if (start.isAfter(latest)) {
            start = latest;
        }
        List<LocalDate> candidates = new ArrayList<>();
        // zuerst rückwärts, damit nichts auf den letzten Drücker kommt
        for (LocalDate d = start; !d.isBefore(today); d = d.minusDays(1)) {
            candidates.add(d);
        }
        for (LocalDate d = start.plusDays(1); !d.isAfter(latest); d = d.plusDays(1)) {
            candidates.add(d);
        }
        for (LocalDate c : candidates) {
            if (blocked.contains(c)) {
                continue;
            }
            if (load.getOrDefault(c, 0) < MAX_PER_DAY) {
                return c;
            }
        }
        return null;
    }
}
