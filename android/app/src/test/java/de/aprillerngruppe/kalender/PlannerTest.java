package de.aprillerngruppe.kalender;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PlannerTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30); // ein montag

    private static void assertOnlyMeetingDays(Planner.Result r) {
        for (Planner.Item it : r.items) {
            DayOfWeek d = it.date.getDayOfWeek();
            assertTrue(it.title + " liegt auf " + d, d == DayOfWeek.MONDAY || d == DayOfWeek.TUESDAY);
        }
    }

    private static void assertCapacity(Planner.Result r) {
        Map<LocalDate, Integer> units = new HashMap<>();
        for (Planner.Item it : r.items) units.merge(it.date, it.units, Integer::sum);
        for (int u : units.values()) assertTrue(u <= Planner.UNITS_PER_MEETING);
    }

    @Test
    public void farExamUsesOnlyMondaysAndTuesdays() {
        // Klausur am Donnerstag in gut vier Wochen
        Planner.Exam exam = new Planner.Exam(1, 1, "Mathe", LocalDate.of(2026, 12, 31), "Analysis");
        Map<Long, List<String>> topics = new HashMap<>();
        topics.put(1L, Arrays.asList("integrale", "kurvendiskussion"));
        Planner.Result r = Planner.build(Collections.singletonList(exam), topics, TODAY);

        assertOnlyMeetingDays(r);
        assertCapacity(r);
        assertTrue(r.warnings.isEmpty());

        LocalDate lastMeeting = LocalDate.of(2026, 12, 29);  // dienstag vor der klausur
        LocalDate beforeThat = LocalDate.of(2026, 12, 28);   // montag
        boolean lastCheck = false, schreibtag = false;
        int blocks = 0;
        Planner.Item firstBlock = null;
        for (Planner.Item it : r.items) {
            assertTrue(it.date.isBefore(exam.date));
            if (it.kind.equals("wiederholung") && it.date.equals(lastMeeting) && it.title.contains("letzter check")) lastCheck = true;
            if (it.kind.equals("schreibtag")) {
                assertEquals(beforeThat, it.date);
                assertEquals(2, it.units);
                schreibtag = true;
            }
            if (it.kind.equals("lernblock")) {
                blocks++;
                if (firstBlock == null || it.date.isBefore(firstBlock.date)) firstBlock = it;
            }
        }
        assertTrue(lastCheck);
        assertTrue(schreibtag);
        assertEquals(4, blocks);
        assertTrue(firstBlock.title.contains("integrale"));
    }

    @Test
    public void slotsInsideAMeetingDoNotOverlap() {
        Planner.Exam exam = new Planner.Exam(1, 1, "Bio", LocalDate.of(2026, 12, 20), "");
        Planner.Result r = Planner.build(Collections.singletonList(exam), new HashMap<>(), TODAY);
        Map<LocalDate, boolean[]> used = new HashMap<>();
        for (Planner.Item it : r.items) {
            boolean[] u = used.computeIfAbsent(it.date, k -> new boolean[Planner.UNITS_PER_MEETING]);
            for (int s = it.slot; s < it.slot + it.units; s++) {
                assertFalse("doppelt belegt am " + it.date, u[s]);
                u[s] = true;
            }
        }
    }

    @Test
    public void tightExamIsCompressedAndWarns() {
        // Klausur am Mittwoch: nur Montag (heute) und Dienstag sind noch frei
        Planner.Exam exam = new Planner.Exam(1, 1, "Bio", LocalDate.of(2026, 12, 2), "");
        Planner.Result r = Planner.build(Collections.singletonList(exam), new HashMap<>(), TODAY);
        assertFalse(r.warnings.isEmpty());
        assertOnlyMeetingDays(r);
        assertCapacity(r);
        boolean hasLastCheck = false;
        for (Planner.Item it : r.items) {
            if (it.title.contains("letzter check")) hasLastCheck = true;
        }
        assertTrue(hasLastCheck);
    }

    @Test
    public void severalExamsShareMeetings() {
        List<Planner.Exam> exams = Arrays.asList(
                new Planner.Exam(1, 1, "Mathe", LocalDate.of(2026, 12, 17), ""),
                new Planner.Exam(2, 2, "Deutsch", LocalDate.of(2026, 12, 18), ""),
                new Planner.Exam(3, 3, "Englisch", LocalDate.of(2026, 12, 21), ""));
        Planner.Result r = Planner.build(exams, new HashMap<>(), TODAY);
        assertOnlyMeetingDays(r);
        assertCapacity(r);
        for (Planner.Item it : r.items) {
            for (Planner.Exam e : exams) assertFalse(it.date.equals(e.date));
        }
    }

    @Test
    public void examOnAMondayBlocksThatMeeting() {
        Planner.Exam exam = new Planner.Exam(1, 1, "Physik", LocalDate.of(2026, 12, 14), "");
        Planner.Result r = Planner.build(Collections.singletonList(exam), new HashMap<>(), TODAY);
        for (Planner.Item it : r.items) assertTrue(it.date.isBefore(exam.date));
    }

    @Test
    public void pastExamsIgnored() {
        Planner.Exam exam = new Planner.Exam(1, 1, "Mathe", TODAY.minusDays(1), "");
        assertTrue(Planner.build(Collections.singletonList(exam), new HashMap<>(), TODAY).items.isEmpty());
    }

    @Test
    public void keysAreStable() {
        Planner.Exam exam = new Planner.Exam(7, 1, "Mathe", TODAY.plusDays(15), "");
        Planner.Result a = Planner.build(Collections.singletonList(exam), new HashMap<>(), TODAY);
        Planner.Result b = Planner.build(Collections.singletonList(exam), new HashMap<>(), TODAY);
        assertEquals(a.items.size(), b.items.size());
        for (int i = 0; i < a.items.size(); i++) assertEquals(a.items.get(i).key(), b.items.get(i).key());
    }
}
